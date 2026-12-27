package com.example.data.mcp

import java.io.BufferedWriter
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * Pure-Kotlin newline-delimited JSON-RPC 2.0 MCP session over raw stdin/stdout/stderr streams.
 *
 * Used by [SshStdioMcpTransport] and directly unit-testable with piped streams on the JVM.
 */
class StdioJsonRpcSession(
    private val stdoutStream: InputStream,
    stdinStream: OutputStream,
    private val stderrStream: InputStream? = null,
    private val timeoutSeconds: Int = 30,
    private val clientVersion: String = "1.0.0",
    private val maxLineBytes: Long = MCP_MAX_TEXT_RESPONSE_BYTES,
    private val maxStderrChars: Int = 8_192,
    private val onClose: () -> Unit = {},
) : McpTransport {

    private val writerLock = Any()
    private val writer = BufferedWriter(OutputStreamWriter(stdinStream, StandardCharsets.UTF_8))
    private val requestIdCounter = AtomicLong(1L)
    private val pending = ConcurrentHashMap<String, CompletableDeferred<JsonRpcResponse>>()
    private val closed = AtomicBoolean(false)

    private val stderrLock = Any()
    private val stderrBuffer = StringBuilder()

    @Volatile
    private var readerThread: Thread? = null

    @Volatile
    private var stderrThread: Thread? = null

    @Volatile
    private var negotiatedProtocolVersion: String = MCP_PROTOCOL_VERSION

    init {
        startReaderThreads()
    }

    private fun startReaderThreads() {
        stderrStream?.let { err ->
            stderrThread = Thread(
                {
                    val tmp = ByteArray(2048)
                    try {
                        while (!closed.get()) {
                            val read = err.read(tmp)
                            if (read == -1) break
                            val chunk = String(tmp, 0, read, StandardCharsets.UTF_8)
                            synchronized(stderrLock) {
                                stderrBuffer.append(chunk)
                                if (stderrBuffer.length > maxStderrChars) {
                                    stderrBuffer.delete(0, stderrBuffer.length - maxStderrChars)
                                }
                            }
                        }
                    } catch (_: IOException) {
                        // Stream closed during teardown
                    }
                },
                "mobant-mcp-stderr",
            ).apply {
                isDaemon = true
                start()
            }
        }

        readerThread = Thread(
            {
                try {
                    while (!closed.get()) {
                        val line = readBoundedLine(stdoutStream, maxLineBytes) ?: break
                        val trimmed = line.trim()
                        if (trimmed.isEmpty()) continue
                        val parsed = McpJsonRpcCodec.parseResponse(trimmed) ?: continue
                        val key = parsed.id
                        if (key != null) {
                            pending.remove(key)?.complete(parsed)
                        }
                    }
                    failAllPending(
                        McpTransportException.NetworkError(
                            buildClosedMessage("MCP stdio stream closed unexpectedly."),
                        ),
                    )
                } catch (tooLarge: McpTransportException.ResponseTooLarge) {
                    failAllPending(tooLarge)
                } catch (io: IOException) {
                    if (!closed.get()) {
                        failAllPending(
                            McpTransportException.NetworkError(
                                buildClosedMessage(io.message ?: "SSH stdio read error."),
                                io,
                            ),
                        )
                    }
                }
            },
            "mobant-mcp-stdout",
        ).apply {
            isDaemon = true
            start()
        }
    }

    fun stderrSnippet(): String = synchronized(stderrLock) {
        McpUrlAndSecurityValidator.redactSensitiveText(stderrBuffer.toString().trim(), maxChars = 400)
    }

    override suspend fun initialize(): McpServerInfo {
        val id = nextRequestId()
        val req = McpJsonRpcCodec.buildInitializeRequest(
            id = id,
            clientVersion = clientVersion,
            protocolVersion = MCP_PROTOCOL_VERSION,
        )
        val resp = sendRequest(id, req)
        val info = McpJsonRpcCodec.parseInitializeResult(resp.resultJson.orEmpty())
        negotiatedProtocolVersion = info.protocolVersion.ifBlank { MCP_PROTOCOL_VERSION }
        runCatching { sendNotification("notifications/initialized") }
        return info
    }

    override suspend fun listTools(): List<McpToolDefinition> = collectPaginated { cursor ->
        val id = nextRequestId()
        val resp = sendRequest(id, McpJsonRpcCodec.buildToolsListRequest(id, cursor))
        McpJsonRpcCodec.parseToolsListResult(resp.resultJson.orEmpty())
    }

    override suspend fun callTool(toolName: String, argumentsJson: String): McpToolCallResult {
        val id = nextRequestId()
        val resp = sendRequest(id, McpJsonRpcCodec.buildToolCallRequest(id, toolName, argumentsJson))
        return McpJsonRpcCodec.parseToolCallResult(resp.resultJson.orEmpty())
    }

    override suspend fun listResources(): List<McpResourceDefinition> = collectPaginated { cursor ->
        val id = nextRequestId()
        val resp = sendRequest(id, McpJsonRpcCodec.buildResourcesListRequest(id, cursor))
        McpJsonRpcCodec.parseResourcesListResult(resp.resultJson.orEmpty())
    }

    override suspend fun readResource(uri: String): List<McpResourceContent> {
        val id = nextRequestId()
        val resp = sendRequest(id, McpJsonRpcCodec.buildResourceReadRequest(id, uri))
        return McpJsonRpcCodec.parseResourceReadResult(resp.resultJson.orEmpty())
    }

    override suspend fun listPrompts(): List<McpPromptDefinition> = collectPaginated { cursor ->
        val id = nextRequestId()
        val resp = sendRequest(id, McpJsonRpcCodec.buildPromptsListRequest(id, cursor))
        McpJsonRpcCodec.parsePromptsListResult(resp.resultJson.orEmpty())
    }

    override suspend fun getPrompt(name: String, arguments: Map<String, String>): McpPromptResult {
        val id = nextRequestId()
        val resp = sendRequest(id, McpJsonRpcCodec.buildPromptGetRequest(id, name, arguments))
        return McpJsonRpcCodec.parsePromptGetResult(resp.resultJson.orEmpty())
    }

    override suspend fun sendNotification(method: String, params: Map<String, Any?>?) {
        if (closed.get()) return
        val json = McpJsonRpcCodec.buildNotificationJson(method, params)
        withContext(Dispatchers.IO) { writeLine(json) }
    }

    override suspend fun cancelRequest(requestId: String, reason: String) {
        pending.remove(requestId)?.completeExceptionally(McpTransportException.Cancelled(reason))
        runCatching {
            val json = McpJsonRpcCodec.buildCancelledNotification(requestId, reason)
            withContext(Dispatchers.IO) { writeLine(json) }
        }
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        failAllPending(McpTransportException.Cancelled("SSH stdio session closed."))
        runCatching { writer.close() }
        runCatching { stdoutStream.close() }
        runCatching { stderrStream?.close() }
        runCatching { onClose() }
    }

    private suspend fun sendRequest(id: String, jsonLine: String): JsonRpcResponse {
        if (closed.get()) throw McpTransportException.Cancelled("SSH stdio session is closed.")
        val deferred = CompletableDeferred<JsonRpcResponse>()
        pending[id] = deferred

        return try {
            withContext(Dispatchers.IO) { writeLine(jsonLine) }
            val timeoutMs = timeoutSeconds.coerceIn(5, 180) * 1000L
            val response = withTimeout(timeoutMs) { deferred.await() }
            if (response.error != null) {
                throw McpTransportException.ProtocolError(
                    rpcCode = response.error.code,
                    message = "MCP Error (${response.error.code}): ${response.error.message}",
                )
            }
            response
        } catch (ce: CancellationException) {
            pending.remove(id)
            runCatching {
                val cancelJson = McpJsonRpcCodec.buildCancelledNotification(id, "Cancelled by client")
                writeLine(cancelJson)
            }
            throw ce
        } catch (e: IOException) {
            pending.remove(id)
            if (e is McpTransportException) throw e
            throw McpTransportException.NetworkError(
                buildClosedMessage(e.message ?: "Failed writing to SSH stdio stream."),
                e,
            )
        } finally {
            pending.remove(id)
        }
    }

    private fun writeLine(json: String) {
        val singleLine = json.replace("\n", "").replace("\r", "")
        synchronized(writerLock) {
            writer.write(singleLine)
            writer.write("\n")
            writer.flush()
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

    private fun failAllPending(ex: Throwable) {
        val keys = pending.keys.toList()
        for (key in keys) {
            pending.remove(key)?.completeExceptionally(ex)
        }
    }

    private fun buildClosedMessage(base: String): String {
        val err = stderrSnippet()
        return if (err.isNotEmpty()) "$base Stderr: $err" else base
    }

    companion object {
        internal fun readBoundedLine(input: InputStream, maxBytes: Long): String? {
            val out = ByteArrayOutputStream()
            var readAny = false
            var count = 0L
            while (true) {
                val b = input.read()
                if (b == -1) {
                    return if (readAny) out.toString(StandardCharsets.UTF_8.name()) else null
                }
                readAny = true
                if (b == '\n'.code) {
                    return out.toString(StandardCharsets.UTF_8.name())
                }
                if (b != '\r'.code) {
                    count++
                    if (count > maxBytes) {
                        throw McpTransportException.ResponseTooLarge(maxBytes)
                    }
                    out.write(b)
                }
            }
        }
    }
}
