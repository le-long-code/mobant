package com.example.data.mcp

import java.io.BufferedReader
import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets

sealed class McpTransportException(message: String, cause: Throwable? = null) : IOException(message, cause) {
    class AuthRequired(
        val wwwAuthenticateHeader: String?,
        val resourceMetadataUrl: String?,
        message: String = "Authentication required by MCP server.",
    ) : McpTransportException(message)

    class ProtocolError(
        val rpcCode: Int?,
        message: String,
    ) : McpTransportException(message)

    class NetworkError(
        message: String,
        cause: Throwable? = null,
    ) : McpTransportException(message, cause)

    class ResponseTooLarge(
        val maxBytes: Long,
        message: String = "MCP response exceeded the ${maxBytes / (1024 * 1024)} MB safety limit.",
    ) : McpTransportException(message)

    class Cancelled(
        message: String = "MCP request was cancelled.",
    ) : McpTransportException(message)

    class HostKeyVerificationRequired(
        val prompt: com.example.data.remote.TofuPromptState,
        message: String = "SSH host key verification required for ${prompt.incoming.hostPortKey}.",
    ) : McpTransportException(message)
}

/**
 * Common coroutine interface implemented by both Streamable HTTP and SSH-tunneled stdio transports.
 */
interface McpTransport : Closeable {
    suspend fun initialize(): McpServerInfo
    suspend fun listTools(): List<McpToolDefinition>
    suspend fun callTool(toolName: String, argumentsJson: String): McpToolCallResult
    suspend fun listResources(): List<McpResourceDefinition>
    suspend fun readResource(uri: String): List<McpResourceContent>
    suspend fun listPrompts(): List<McpPromptDefinition>
    suspend fun getPrompt(name: String, arguments: Map<String, String> = emptyMap()): McpPromptResult
    suspend fun sendNotification(method: String, params: Map<String, Any?>? = null)
    suspend fun cancelRequest(requestId: String, reason: String = "Cancelled by user")
}

data class McpSseEvent(
    val event: String = "message",
    val id: String? = null,
    val data: String,
)

/**
 * Bounded, incremental Server-Sent Events (SSE) parser for MCP Streamable HTTP responses.
 * Handles multi-line `data:` concatenation, `:comment` heartbeats, `event:`/`id:` fields,
 * premature EOF, and enforces a strict byte cap against unbounded streams.
 */
object McpSseFrameParser {

    fun parseStream(
        inputStream: InputStream,
        maxTotalBytes: Long = MCP_MAX_TEXT_RESPONSE_BYTES,
        onEvent: (McpSseEvent) -> Boolean,
    ) {
        val reader = BufferedReader(InputStreamReader(inputStream, StandardCharsets.UTF_8))
        var eventName = "message"
        var eventId: String? = null
        val dataLines = mutableListOf<String>()
        var totalBytesRead = 0L

        fun dispatchCurrent(): Boolean {
            if (dataLines.isEmpty()) {
                eventName = "message"
                eventId = null
                return false
            }
            val event = McpSseEvent(
                event = eventName,
                id = eventId,
                data = dataLines.joinToString("\n"),
            )
            eventName = "message"
            eventId = null
            dataLines.clear()
            return onEvent(event)
        }

        while (true) {
            val line = reader.readLine() ?: break
            totalBytesRead += line.toByteArray(StandardCharsets.UTF_8).size + 1L
            if (totalBytesRead > maxTotalBytes) {
                throw McpTransportException.ResponseTooLarge(maxTotalBytes)
            }

            if (line.isEmpty()) {
                if (dispatchCurrent()) return
                continue
            }
            if (line.startsWith(":")) {
                // SSE comment / heartbeat
                continue
            }

            val colonIndex = line.indexOf(':')
            val field: String
            val value: String
            if (colonIndex < 0) {
                field = line
                value = ""
            } else {
                field = line.substring(0, colonIndex)
                val afterColon = line.substring(colonIndex + 1)
                value = if (afterColon.startsWith(" ")) afterColon.substring(1) else afterColon
            }

            when (field) {
                "event" -> eventName = value.ifBlank { "message" }
                "id" -> eventId = value.takeIf { it.isNotEmpty() }
                "data" -> dataLines.add(value)
                else -> Unit // ignore retry or extension fields
            }
        }

        // Handle servers that close stream right after final `data:` line without a trailing blank line.
        if (dataLines.isNotEmpty()) {
            dispatchCurrent()
        }
    }

    /**
     * Reads a non-streaming response body up to [maxBytes], throwing [McpTransportException.ResponseTooLarge]
     * if exceeded.
     */
    fun readBoundedUtf8(inputStream: InputStream, maxBytes: Long = MCP_MAX_TEXT_RESPONSE_BYTES): String {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        var total = 0L
        while (true) {
            val read = inputStream.read(buffer)
            if (read == -1) break
            total += read
            if (total > maxBytes) {
                throw McpTransportException.ResponseTooLarge(maxBytes)
            }
            out.write(buffer, 0, read)
        }
        return out.toString(StandardCharsets.UTF_8.name())
    }
}
