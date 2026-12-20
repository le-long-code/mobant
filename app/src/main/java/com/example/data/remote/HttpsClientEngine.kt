package com.example.data.remote

import com.example.data.local.RemoteServerEntity
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink

class HttpsClientEngine {

    private val baseClient: OkHttpClient = OkHttpClient.Builder()
        .followRedirects(true)
        .followSslRedirects(false)
        .retryOnConnectionFailure(true)
        .build()

    suspend fun executeRequest(
        server: RemoteServerEntity,
        secret: RemoteSecretPayload?,
        method: RemoteHttpsMethod,
        relativePath: String,
        headersJson: String = "{}",
        bodyTemplate: String = "",
        timeoutSeconds: Int = 20,
        maxResponseBytes: Int = MAX_RESPONSE_BYTES,
    ): RemoteConnectOutcome<HttpsResponseResult> = withContext(Dispatchers.IO) {
        val url = RemoteValidationAndSecurity.buildHttpsUrl(
            baseUrl = server.httpsBaseUrl,
            relativePath = relativePath,
            allowCleartextHttp = server.allowCleartextHttp,
        ) ?: return@withContext RemoteConnectOutcome.Failure(
            message = "Invalid or blocked URL. Verify https:// scheme and base URL.",
        )

        val timeout = timeoutSeconds.coerceIn(5, 120).toLong()
        val client = baseClient.newBuilder()
            .connectTimeout(timeout, TimeUnit.SECONDS)
            .readTimeout(timeout, TimeUnit.SECONDS)
            .writeTimeout(timeout, TimeUnit.SECONDS)
            .build()

        val requestBuilder = Request.Builder().url(url)
        val parsedHeaders = RemoteValidationAndSecurity.parseSimpleHeadersJson(headersJson)
        parsedHeaders.forEach { (k, v) ->
            if (k.isNotBlank()) requestBuilder.header(k, v)
        }
        applyAuthHeader(requestBuilder, server, secret)

        val requestBody: RequestBody? = when {
            !method.acceptsBody -> null
            bodyTemplate.isBlank() -> "".toRequestBody("application/json; charset=utf-8".toMediaTypeOrNull())
            bodyTemplate.trimStart().startsWith("{") || bodyTemplate.trimStart().startsWith("[") ->
                bodyTemplate.toRequestBody("application/json; charset=utf-8".toMediaTypeOrNull())
            else -> bodyTemplate.toRequestBody("text/plain; charset=utf-8".toMediaTypeOrNull())
        }

        requestBuilder.method(method.label, requestBody)

        val startMs = System.currentTimeMillis()
        try {
            client.newCall(requestBuilder.build()).execute().use { response ->
                val durationMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                val out = ByteArrayOutputStream()
                var truncated = false
                response.body?.byteStream()?.use { input ->
                    val buffer = ByteArray(4096)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        if (out.size() < maxResponseBytes) {
                            val allowed = minOf(read, maxResponseBytes - out.size())
                            out.write(buffer, 0, allowed)
                            if (allowed < read) truncated = true
                        } else {
                            truncated = true
                            break
                        }
                    }
                }
                val rawHeaders = LinkedHashMap<String, String>()
                response.headers.names().forEach { name ->
                    rawHeaders[name] = response.headers.values(name).joinToString(", ")
                }
                val redactedHeaders = RemoteValidationAndSecurity.redactSensitiveHeaders(rawHeaders)
                val rawBody = out.toString(Charsets.UTF_8.name())
                val prettyBody = tryPrettyJson(rawBody)

                RemoteConnectOutcome.Success(
                    value = HttpsResponseResult(
                        method = method.label,
                        url = url,
                        statusCode = response.code,
                        statusMessage = response.message.ifBlank { if (response.isSuccessful) "OK" else "Error" },
                        durationMs = durationMs,
                        headers = redactedHeaders,
                        body = prettyBody,
                        truncated = truncated,
                        isSuccess = response.isSuccessful,
                    ),
                    latencyMs = durationMs,
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: IOException) {
            RemoteConnectOutcome.Failure(
                message = "HTTPS request failed: ${e.message ?: "Network error"}",
            )
        } catch (e: Exception) {
            RemoteConnectOutcome.Failure(
                message = e.message ?: "Unexpected HTTPS error.",
            )
        }
    }

    suspend fun uploadFile(
        server: RemoteServerEntity,
        secret: RemoteSecretPayload?,
        file: File,
        mimeType: String,
        relativePath: String,
        useMultipartPost: Boolean = true,
        onProgress: (Long, Long) -> Unit = { _, _ -> },
    ): RemoteConnectOutcome<HttpsResponseResult> = withContext(Dispatchers.IO) {
        val url = RemoteValidationAndSecurity.buildHttpsUrl(
            baseUrl = server.httpsBaseUrl,
            relativePath = relativePath,
            allowCleartextHttp = server.allowCleartextHttp,
        ) ?: return@withContext RemoteConnectOutcome.Failure(
            message = "Invalid or blocked HTTPS upload URL.",
        )

        val mediaType = mimeType.ifBlank { "application/octet-stream" }.toMediaTypeOrNull()
        val totalBytes = file.length().coerceAtLeast(0L)
        val rawBody = file.asRequestBody(mediaType)
        val progressBody = object : RequestBody() {
            override fun contentType() = rawBody.contentType()
            override fun contentLength(): Long = totalBytes
            override fun writeTo(sink: BufferedSink) {
                var written = 0L
                file.inputStream().use { input ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        sink.write(buffer, 0, read)
                        written += read
                        onProgress(written, totalBytes)
                    }
                }
            }
        }

        val requestBody: RequestBody = if (useMultipartPost) {
            MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("file", file.name, progressBody)
                .build()
        } else {
            progressBody
        }

        val methodLabel = if (useMultipartPost) "POST" else "PUT"
        val requestBuilder = Request.Builder()
            .url(url)
            .method(methodLabel, requestBody)
        applyAuthHeader(requestBuilder, server, secret)

        val client = baseClient.newBuilder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()

        val startMs = System.currentTimeMillis()
        try {
            client.newCall(requestBuilder.build()).execute().use { response ->
                val durationMs = (System.currentTimeMillis() - startMs).coerceAtLeast(1L)
                val bodyText = response.body?.string()?.take(64_000).orEmpty()
                val rawHeaders = LinkedHashMap<String, String>()
                response.headers.names().forEach { name ->
                    rawHeaders[name] = response.headers.values(name).joinToString(", ")
                }
                RemoteConnectOutcome.Success(
                    value = HttpsResponseResult(
                        method = methodLabel,
                        url = url,
                        statusCode = response.code,
                        statusMessage = response.message.ifBlank { if (response.isSuccessful) "OK" else "Error" },
                        durationMs = durationMs,
                        headers = RemoteValidationAndSecurity.redactSensitiveHeaders(rawHeaders),
                        body = tryPrettyJson(bodyText),
                        truncated = false,
                        isSuccess = response.isSuccessful,
                    ),
                    latencyMs = durationMs,
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            RemoteConnectOutcome.Failure(
                message = "HTTPS upload failed: ${e.message ?: "Network error"}",
            )
        }
    }

    private fun applyAuthHeader(
        builder: Request.Builder,
        server: RemoteServerEntity,
        secret: RemoteSecretPayload?,
    ) {
        if (secret == null) return
        when (RemoteAuthMethod.fromStored(server.authMethod)) {
            RemoteAuthMethod.BEARER_TOKEN -> {
                if (secret.bearerToken.isNotBlank()) {
                    builder.header("Authorization", "Bearer ${secret.bearerToken.trim()}")
                }
            }
            RemoteAuthMethod.BASIC_AUTH -> {
                if (server.username.isNotBlank() && secret.basicPassword.isNotEmpty()) {
                    builder.header("Authorization", Credentials.basic(server.username, secret.basicPassword))
                }
            }
            else -> {
                // Combined servers may store a Bearer token alongside SSH credentials
                if (secret.bearerToken.isNotBlank()) {
                    builder.header("Authorization", "Bearer ${secret.bearerToken.trim()}")
                }
            }
        }
    }

    private fun tryPrettyJson(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        return try {
            when {
                trimmed.startsWith("{") -> org.json.JSONObject(trimmed).toString(2)
                trimmed.startsWith("[") -> org.json.JSONArray(trimmed).toString(2)
                else -> raw
            }
        } catch (_: Exception) {
            raw
        }
    }

    companion object {
        const val MAX_RESPONSE_BYTES = 512 * 1024
    }
}
