package com.example.data.mcp

import java.io.IOException
import java.net.URI
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/**
 * Modern single-endpoint MCP Streamable HTTP transport backed by OkHttp.
 *
 * Features:
 * - Supports both `application/json` direct responses and request-scoped `text/event-stream` (SSE).
 * - Propagates `Mcp-Session-Id` and `MCP-Protocol-Version` headers per spec.
 * - Strips `Authorization` if a server redirects to a different origin (no token passthrough).
 * - Enforces HTTPS-by-default, cloud metadata IP blocking, and bounded 5 MB response caps.
 * - Surfaces RFC 9728 `WWW-Authenticate` `resource_metadata` URLs on HTTP 401.
 */
class StreamableHttpMcpTransport(
    private val endpointUrl: String,
    private val allowCleartextHttp: Boolean = false,
    private val bearerTokenProvider: () -> String? = { null },
    private val customHeaders: Map<String, String> = emptyMap(),
    private val timeoutSeconds: Int = 30,
    private val clientVersion: String = "1.0.0",
    private val maxResponseBytes: Long = MCP_MAX_TEXT_RESPONSE_BYTES,
    baseClient: OkHttpClient? = null,
    private val onRateLimitUpdated: ((McpRateLimitStatus) -> Unit)? = null,
) : McpTransport {

    private val requestIdCounter = AtomicLong(1L)

    @Volatile
    private var sessionId: String? = null

    @Volatile
    private var negotiatedProtocolVersion: String = MCP_PROTOCOL_VERSION

    @Volatile
    var lastRateLimitStatus: McpRateLimitStatus? = null
        private set

    @Volatile
    private var closed: Boolean = false

    private val canonicalOrigin: String by lazy {
        val uri = URI(endpointUrl.trim())
        val scheme = uri.scheme?.lowercase().orEmpty()
        val host = uri.host?.lowercase().orEmpty()
        val port = if (uri.port > 0) ":${uri.port}" else ""
        "$scheme://$host$port"
    }

    private val client: OkHttpClient by lazy {
        val safeTimeout = timeoutSeconds.coerceIn(5, 180).toLong()
        val builder = (baseClient ?: OkHttpClient()).newBuilder()
            .connectTimeout(safeTimeout, TimeUnit.SECONDS)
            .readTimeout(safeTimeout, TimeUnit.SECONDS)
            .writeTimeout(safeTimeout, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(false)
            .addNetworkInterceptor(noTokenPassthroughInterceptor(canonicalOrigin, allowCleartextHttp))
        builder.build()
    }

    private fun validateEndpoint() {
        val check = McpUrlAndSecurityValidator.validateEndpointUrl(endpointUrl, allowCleartextHttp)
        if (check is McpValidationResult.Invalid) {
            throw McpTransportException.NetworkError(check.reason)
        }
    }

    override suspend fun initialize(): McpServerInfo {
        validateEndpoint()
        val id = nextRequestId()
        val body = McpJsonRpcCodec.buildInitializeRequest(
            id = id,
            clientVersion = clientVersion,
            protocolVersion = MCP_PROTOCOL_VERSION,
        )
        val response = executeJsonRpcPost(requestId = id, payloadJson = body)
        val info = McpJsonRpcCodec.parseInitializeResult(response.resultJson.orEmpty())
        negotiatedProtocolVersion = info.protocolVersion.ifBlank { MCP_PROTOCOL_VERSION }
        // Notify server that initialization finished (best-effort)
        runCatching { sendNotification("notifications/initialized") }
        return info
    }

    override suspend fun listTools(): List<McpToolDefinition> = collectPaginated { cursor ->
        val id = nextRequestId()
        val resp = executeJsonRpcPost(id, McpJsonRpcCodec.buildToolsListRequest(id, cursor))
        McpJsonRpcCodec.parseToolsListResult(resp.resultJson.orEmpty())
    }

    override suspend fun callTool(toolName: String, argumentsJson: String): McpToolCallResult {
        val id = nextRequestId()
        val reqJson = McpJsonRpcCodec.buildToolCallRequest(id, toolName, argumentsJson)
        val resp = executeJsonRpcPost(id, reqJson)
        return McpJsonRpcCodec.parseToolCallResult(resp.resultJson.orEmpty())
    }

    override suspend fun listResources(): List<McpResourceDefinition> = collectPaginated { cursor ->
        val id = nextRequestId()
        val resp = executeJsonRpcPost(id, McpJsonRpcCodec.buildResourcesListRequest(id, cursor))
        McpJsonRpcCodec.parseResourcesListResult(resp.resultJson.orEmpty())
    }

    override suspend fun readResource(uri: String): List<McpResourceContent> {
        val id = nextRequestId()
        val resp = executeJsonRpcPost(id, McpJsonRpcCodec.buildResourceReadRequest(id, uri))
        return McpJsonRpcCodec.parseResourceReadResult(resp.resultJson.orEmpty())
    }

    override suspend fun listPrompts(): List<McpPromptDefinition> = collectPaginated { cursor ->
        val id = nextRequestId()
        val resp = executeJsonRpcPost(id, McpJsonRpcCodec.buildPromptsListRequest(id, cursor))
        McpJsonRpcCodec.parsePromptsListResult(resp.resultJson.orEmpty())
    }

    override suspend fun getPrompt(name: String, arguments: Map<String, String>): McpPromptResult {
        val id = nextRequestId()
        val resp = executeJsonRpcPost(id, McpJsonRpcCodec.buildPromptGetRequest(id, name, arguments))
        return McpJsonRpcCodec.parsePromptGetResult(resp.resultJson.orEmpty())
    }

    override suspend fun sendNotification(method: String, params: Map<String, Any?>?) {
        validateEndpoint()
        val payload = McpJsonRpcCodec.buildNotificationJson(method, params)
        val request = buildPostRequest(payload)
        withContext(Dispatchers.IO) {
            client.newCall(request).execute().use { response ->
                if (response.code == 401) {
                    throw buildAuthRequiredException(response)
                }
                response.header("Mcp-Session-Id")?.takeIf { it.isNotBlank() }?.let { sessionId = it }
            }
        }
    }

    override suspend fun cancelRequest(requestId: String, reason: String) {
        runCatching {
            val payload = McpJsonRpcCodec.buildCancelledNotification(requestId, reason)
            val request = buildPostRequest(payload)
            withContext(Dispatchers.IO) {
                client.newCall(request).execute().close()
            }
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        val activeSession = sessionId
        sessionId = null
        if (!activeSession.isNullOrBlank()) {
            runCatching {
                val reqBuilder = Request.Builder()
                    .url(endpointUrl.trim())
                    .delete()
                    .header("Mcp-Session-Id", activeSession)
                    .header("MCP-Protocol-Version", negotiatedProtocolVersion)
                bearerTokenProvider()?.takeIf { it.isNotBlank() }?.let {
                    reqBuilder.header("Authorization", "Bearer $it")
                }
                client.newCall(reqBuilder.build()).execute().close()
            }
        }
    }

    private suspend fun <T> collectPaginated(
        maxPages: Int = 20,
        fetchPage: suspend (cursor: String?) -> Pair<List<T>, String?>,
    ): List<T> {
        val collected = mutableListOf<T>()
        var cursor: String? = null
        var pages = 0
        while (pages < maxPages) {
            val (items, nextCursor) = fetchPage(cursor)
            collected.addAll(items)
            pages++
            if (nextCursor.isNullOrBlank() || nextCursor == cursor) break
            cursor = nextCursor
        }
        return collected
    }

    private fun nextRequestId(): String = requestIdCounter.getAndIncrement().toString()

    private fun buildPostRequest(payloadJson: String): Request {
        val builder = Request.Builder()
            .url(endpointUrl.trim())
            .post(payloadJson.toRequestBody(JSON_MEDIA_TYPE))
            .header("Accept", "application/json, text/event-stream")
            .header("Content-Type", "application/json")
            .header("MCP-Protocol-Version", negotiatedProtocolVersion)

        sessionId?.takeIf { it.isNotBlank() }?.let {
            builder.header("Mcp-Session-Id", it)
        }
        bearerTokenProvider()?.takeIf { it.isNotBlank() }?.let { token ->
            builder.header("Authorization", "Bearer $token")
        }
        customHeaders.forEach { (key, value) ->
            if (!McpUrlAndSecurityValidator.isSensitiveHeaderName(key) && key.isNotBlank()) {
                builder.header(key.trim(), value)
            }
        }
        return builder.build()
    }

    private suspend fun executeJsonRpcPost(requestId: String, payloadJson: String): JsonRpcResponse {
        validateEndpoint()
        if (closed) throw McpTransportException.Cancelled("Transport is closed.")
        val request = buildPostRequest(payloadJson)
        val call = client.newCall(request)

        return try {
            val response = call.awaitCancellable()
            response.use { resp ->
                resp.header("Mcp-Session-Id")?.takeIf { it.isNotBlank() }?.let { sessionId = it }
                captureRateLimitHeaders(resp)

                if (resp.code == 401) {
                    throw buildAuthRequiredException(resp)
                }
                if (resp.code == 403) {
                    throw McpTransportException.AuthRequired(
                        wwwAuthenticateHeader = resp.header("WWW-Authenticate"),
                        resourceMetadataUrl = null,
                        message = "Server returned 403 Forbidden. Check token scopes or workspace permissions.",
                    )
                }
                if (!resp.isSuccessful) {
                    val bodyPreview = resp.body?.byteStream()?.let { stream ->
                        runCatching { McpSseFrameParser.readBoundedUtf8(stream, 8 * 1024) }.getOrDefault("")
                    }.orEmpty()
                    val safeMsg = McpUrlAndSecurityValidator.redactSensitiveText(bodyPreview, maxChars = 240)
                    throw McpTransportException.NetworkError(
                        "HTTP ${resp.code} ${resp.message}" + if (safeMsg.isNotBlank()) ": $safeMsg" else "",
                    )
                }

                val body = resp.body ?: throw McpTransportException.ProtocolError(null, "Empty response body from server.")
                val contentType = resp.header("Content-Type").orEmpty().lowercase()

                val rpcResponse = withContext(Dispatchers.IO) {
                    if (contentType.contains("text/event-stream")) {
                        readSseJsonRpcResponse(body.byteStream(), requestId)
                    } else {
                        val text = McpSseFrameParser.readBoundedUtf8(body.byteStream(), maxResponseBytes)
                        McpJsonRpcCodec.parseResponse(text)
                            ?: throw McpTransportException.ProtocolError(null, "Invalid JSON-RPC 2.0 response from server.")
                    }
                }

                if (rpcResponse.error != null) {
                    throw McpTransportException.ProtocolError(
                        rpcCode = rpcResponse.error.code,
                        message = "MCP Error (${rpcResponse.error.code}): ${rpcResponse.error.message}",
                    )
                }
                rpcResponse
            }
        } catch (ce: CancellationException) {
            call.cancel()
            throw ce
        } catch (me: McpTransportException) {
            throw me
        } catch (io: IOException) {
            if (call.isCanceled()) throw McpTransportException.Cancelled()
            throw McpTransportException.NetworkError(
                McpUrlAndSecurityValidator.redactSensitiveText(io.message ?: "Network error"),
                io,
            )
        }
    }

    private fun readSseJsonRpcResponse(
        stream: java.io.InputStream,
        expectedId: String,
    ): JsonRpcResponse {
        var matched: JsonRpcResponse? = null
        McpSseFrameParser.parseStream(stream, maxTotalBytes = maxResponseBytes) { event ->
            val data = event.data.trim()
            if (data.isEmpty() || data == "[DONE]") return@parseStream false
            val parsed = McpJsonRpcCodec.parseResponse(data) ?: return@parseStream false
            if (parsed.id == expectedId || parsed.id == null) {
                matched = parsed
                return@parseStream true
            }
            false
        }
        return matched ?: throw McpTransportException.ProtocolError(
            rpcCode = null,
            message = "SSE stream closed before returning a JSON-RPC response for request $expectedId.",
        )
    }

    private fun captureRateLimitHeaders(response: Response) {
        val limit = (response.header("X-WS-RateLimit-Limit") ?: response.header("X-RateLimit-Limit"))
            ?.trim()
            ?.toIntOrNull()
        val remaining = (response.header("X-WS-RateLimit-Remaining") ?: response.header("X-RateLimit-Remaining"))
            ?.trim()
            ?.toIntOrNull()
        val resetRaw = (response.header("X-WS-RateLimit-Reset") ?: response.header("X-RateLimit-Reset"))
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        if (limit != null || remaining != null || resetRaw != null) {
            val status = McpRateLimitStatus(limit = limit, remaining = remaining, resetRaw = resetRaw)
            lastRateLimitStatus = status
            onRateLimitUpdated?.invoke(status)
        }
    }

    private fun buildAuthRequiredException(response: Response): McpTransportException.AuthRequired {
        val header = response.header("WWW-Authenticate")
        val metadataUrl = McpOAuthPkceHelper.parseWwwAuthenticateHeader(header).resourceMetadataUrl
        return McpTransportException.AuthRequired(
            wwwAuthenticateHeader = header,
            resourceMetadataUrl = metadataUrl,
            message = "Server requires authentication (HTTP 401).",
        )
    }

    private suspend fun Call.awaitCancellable(): Response = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { cancel() }
        enqueue(
            object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resumeWithException(e)
                }

                override fun onResponse(call: Call, response: Response) {
                    if (cont.isActive) {
                        cont.resume(response)
                    } else {
                        response.close()
                    }
                }
            },
        )
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        /**
         * Guarantees tokens are never forwarded cross-origin and re-validates redirect
         * destinations against unsafe schemes and cloud metadata endpoints.
         */
        internal fun noTokenPassthroughInterceptor(
            allowedOrigin: String,
            allowCleartextHttp: Boolean = false,
        ): Interceptor = Interceptor { chain ->
            val request = chain.request()
            val url = request.url
            val urlCheck = McpUrlAndSecurityValidator.validateEndpointUrl(
                rawUrl = url.toString(),
                allowCleartextHttp = allowCleartextHttp,
            )
            if (urlCheck is McpValidationResult.Invalid) {
                throw IOException("Blocked unsafe MCP redirect: ${urlCheck.reason}")
            }
            val portPart = if ((url.scheme == "https" && url.port == 443) || (url.scheme == "http" && url.port == 80)) {
                ""
            } else {
                ":${url.port}"
            }
            val currentOrigin = "${url.scheme}://${url.host.lowercase()}$portPart"
            val sanitized = if (currentOrigin != allowedOrigin && request.header("Authorization") != null) {
                request.newBuilder().removeHeader("Authorization").build()
            } else {
                request
            }
            chain.proceed(sanitized)
        }
    }
}
