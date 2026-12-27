package com.example.mcp

import com.example.data.local.RemoteServerEntity
import com.example.data.mcp.McpJsonRpcCodec
import com.example.data.mcp.McpToolRisk
import com.example.data.mcp.McpTransportException
import com.example.data.mcp.SshStdioMcpTransport
import com.example.data.mcp.StdioJsonRpcSession
import com.example.data.remote.RemoteSecretPayload
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class McpStdioTransportTest {

    private class PipeHarness(
        timeoutSeconds: Int = 10,
        maxLineBytes: Long = 5 * 1024 * 1024L,
    ) : AutoCloseable {
        val clientToServerOut = PipedOutputStream()
        val clientToServerIn = PipedInputStream(clientToServerOut, 64 * 1024)

        val serverToClientOut = PipedOutputStream()
        val serverToClientIn = PipedInputStream(serverToClientOut, 64 * 1024)

        val stderrOut = PipedOutputStream()
        val stderrIn = PipedInputStream(stderrOut, 16 * 1024)

        val session = StdioJsonRpcSession(
            stdoutStream = serverToClientIn,
            stdinStream = clientToServerOut,
            stderrStream = stderrIn,
            timeoutSeconds = timeoutSeconds,
            maxLineBytes = maxLineBytes,
        )

        val serverWriter = BufferedWriter(OutputStreamWriter(serverToClientOut, StandardCharsets.UTF_8))
        val stderrWriter = BufferedWriter(OutputStreamWriter(stderrOut, StandardCharsets.UTF_8))

        fun startServerLoop(handler: (line: String, writer: BufferedWriter, errWriter: BufferedWriter) -> Unit): Thread {
            return Thread(
                {
                    val reader = BufferedReader(InputStreamReader(clientToServerIn, StandardCharsets.UTF_8))
                    try {
                        while (true) {
                            val line = reader.readLine() ?: break
                            handler(line, serverWriter, stderrWriter)
                        }
                    } catch (_: Exception) {
                        // Pipe closed during teardown
                    }
                },
                "test-mcp-stdio-server",
            ).apply {
                isDaemon = true
                start()
            }
        }

        override fun close() {
            runCatching { session.close() }
            runCatching { serverWriter.close() }
            runCatching { stderrWriter.close() }
            runCatching { clientToServerIn.close() }
        }
    }

    private fun extractId(jsonLine: String): String {
        val map = McpJsonRpcCodec.parseObjectMap(jsonLine) ?: error("Invalid JSON request: $jsonLine")
        val raw = map["id"] ?: error("Missing id in request: $jsonLine")
        return if (raw is Number) raw.toLong().toString() else "\"$raw\""
    }

    private fun writeJsonLine(writer: BufferedWriter, json: String) {
        writer.write(json)
        writer.write("\n")
        writer.flush()
    }

    @Test
    fun fullStdioRoundTripCoversToolsResourcesAndPrompts(): Unit = runBlocking {
        val receivedMethods = CopyOnWriteArrayList<String>()

        PipeHarness().use { harness ->
            val serverThread = harness.startServerLoop { line, out, _ ->
                val map = McpJsonRpcCodec.parseObjectMap(line) ?: return@startServerLoop
                val method = map["method"]?.toString().orEmpty()
                receivedMethods.add(method)
                when (method) {
                    "initialize" -> {
                        val id = extractId(line)
                        writeJsonLine(
                            out,
                            """{"jsonrpc":"2.0","id":$id,"result":{"protocolVersion":"2025-03-26","capabilities":{"tools":{},"resources":{},"prompts":{}},"serverInfo":{"name":"stdio-mock","version":"2.1"}}}""",
                        )
                    }
                    "notifications/initialized" -> Unit
                    "tools/list" -> {
                        val id = extractId(line)
                        val cursor = (map["params"] as? Map<*, *>)?.get("cursor")?.toString()
                        if (cursor == null) {
                            writeJsonLine(
                                out,
                                """{"jsonrpc":"2.0","id":$id,"result":{"tools":[{"name":"read_file","description":"Read file","inputSchema":{"type":"object","properties":{"path":{"type":"string"}},"required":["path"]},"annotations":{"readOnlyHint":true}}],"nextCursor":"page-2"}}""",
                            )
                        } else {
                            writeJsonLine(
                                out,
                                """{"jsonrpc":"2.0","id":$id,"result":{"tools":[{"name":"delete_file","description":"Delete file","inputSchema":{"type":"object"},"annotations":{"destructiveHint":true}}]}}""",
                            )
                        }
                    }
                    "tools/call" -> {
                        val id = extractId(line)
                        writeJsonLine(
                            out,
                            """{"jsonrpc":"2.0","id":$id,"result":{"content":[{"type":"text","text":"file contents ok"}],"isError":false}}""",
                        )
                    }
                    "resources/list" -> {
                        val id = extractId(line)
                        writeJsonLine(
                            out,
                            """{"jsonrpc":"2.0","id":$id,"result":{"resources":[{"uri":"file:///tmp/demo.txt","name":"demo.txt","mimeType":"text/plain"}]}}""",
                        )
                    }
                    "resources/read" -> {
                        val id = extractId(line)
                        writeJsonLine(
                            out,
                            """{"jsonrpc":"2.0","id":$id,"result":{"contents":[{"uri":"file:///tmp/demo.txt","mimeType":"text/plain","text":"resource body"}]}}""",
                        )
                    }
                    "prompts/list" -> {
                        val id = extractId(line)
                        writeJsonLine(
                            out,
                            """{"jsonrpc":"2.0","id":$id,"result":{"prompts":[{"name":"summarize","description":"Summarize text","arguments":[{"name":"topic","required":true}]}]}}""",
                        )
                    }
                    "prompts/get" -> {
                        val id = extractId(line)
                        writeJsonLine(
                            out,
                            """{"jsonrpc":"2.0","id":$id,"result":{"description":"Summary prompt","messages":[{"role":"user","content":{"type":"text","text":"Summarize MOBANT"}}]}}""",
                        )
                    }
                }
            }

            val info = harness.session.initialize()
            assertEquals("stdio-mock", info.name)
            assertEquals("2.1", info.version)
            assertTrue(info.supportsTools)
            assertTrue(info.supportsResources)
            assertTrue(info.supportsPrompts)

            val tools = harness.session.listTools()
            assertEquals(2, tools.size)
            assertEquals("read_file", tools[0].name)
            assertEquals(McpToolRisk.READ_ONLY, tools[0].risk)
            assertEquals("delete_file", tools[1].name)
            assertEquals(McpToolRisk.DESTRUCTIVE, tools[1].risk)

            val callResult = harness.session.callTool("read_file", """{"path":"/tmp/demo.txt"}""")
            assertFalse(callResult.isError)
            assertEquals("file contents ok", callResult.combinedText())

            val resources = harness.session.listResources()
            assertEquals(1, resources.size)
            assertEquals("file:///tmp/demo.txt", resources[0].uri)

            val contents = harness.session.readResource("file:///tmp/demo.txt")
            assertEquals(1, contents.size)
            assertEquals("resource body", contents[0].text)

            val prompts = harness.session.listPrompts()
            assertEquals(1, prompts.size)
            assertEquals("summarize", prompts[0].name)

            val prompt = harness.session.getPrompt("summarize", mapOf("topic" to "MOBANT"))
            assertEquals("Summary prompt", prompt.description)
            assertEquals(1, prompt.messages.size)
            assertEquals("Summarize MOBANT", prompt.messages[0].text)

            // Wait briefly for server to finish recording notifications/initialized
            serverThread.join(150)
            assertTrue(receivedMethods.contains("notifications/initialized"))
        }
    }

    @Test
    fun ignoresNonJsonNoiseAndInterleavedServerNotifications(): Unit = runBlocking {
        PipeHarness().use { harness ->
            harness.startServerLoop { line, out, _ ->
                val id = extractId(line)
                // Emit blank lines, stdout banner noise, and an unrelated notification before the response.
                out.write("\n")
                out.write("[warn] server starting banner...\n")
                out.write("""{"jsonrpc":"2.0","method":"notifications/message","params":{"level":"info","data":"ready"}}""" + "\n")
                out.write("""{"jsonrpc":"2.0","id":$id,"result":{"protocolVersion":"2025-03-26","capabilities":{"tools":{}},"serverInfo":{"name":"noisy-server","version":"1.0"}}}""" + "\n")
                out.flush()
            }

            val info = harness.session.initialize()
            assertEquals("noisy-server", info.name)
        }
    }

    @Test
    fun capturesAndRedactsStderrWhenStdoutClosesUnexpectedly(): Unit = runBlocking {
        PipeHarness().use { harness ->
            harness.startServerLoop { _, out, err ->
                err.write("Fatal: Bearer super-secret-token-123 failed startup\n")
                err.flush()
                Thread.sleep(60)
                out.close()
            }

            try {
                harness.session.initialize()
                fail("Expected NetworkError on unexpected EOF")
            } catch (ex: McpTransportException.NetworkError) {
                val msg = ex.message.orEmpty()
                assertTrue("Expected stderr to be included, got: $msg", msg.contains("Stderr:"))
                assertTrue("Expected Bearer token redaction, got: $msg", msg.contains("[REDACTED]"))
                assertFalse("Secret token must never leak in error message: $msg", msg.contains("super-secret-token-123"))
            }
        }
    }

    @Test
    fun enforcesMaxLineBytesCap(): Unit = runBlocking {
        PipeHarness(maxLineBytes = 128L).use { harness ->
            harness.startServerLoop { line, out, _ ->
                val id = extractId(line)
                val huge = "X".repeat(512)
                writeJsonLine(out, """{"jsonrpc":"2.0","id":$id,"result":{"pad":"$huge"}}""")
            }

            try {
                harness.session.initialize()
                fail("Expected ResponseTooLarge exception")
            } catch (ex: McpTransportException.ResponseTooLarge) {
                assertEquals(128L, ex.maxBytes)
            }
        }
    }

    @Test
    fun handlesJsonRpcErrorEnvelopesCleanly(): Unit = runBlocking {
        PipeHarness().use { harness ->
            harness.startServerLoop { line, out, _ ->
                val id = extractId(line)
                writeJsonLine(
                    out,
                    """{"jsonrpc":"2.0","id":$id,"error":{"code":-32601,"message":"Method not found"}}""",
                )
            }

            try {
                harness.session.listTools()
                fail("Expected ProtocolError exception")
            } catch (ex: McpTransportException.ProtocolError) {
                assertEquals(-32601, ex.rpcCode)
                assertTrue(ex.message.orEmpty().contains("Method not found"))
            }
        }
    }

    @Test
    fun sshStdioRejectsInvalidCommandBeforeConnecting(): Unit = runBlocking {
        val fakeServer = RemoteServerEntity(
            id = 1L,
            name = "Unreachable",
            host = "192.0.2.1",
            sshPort = 22,
            username = "dev",
            authMethod = "SSH_KEY",
            secretKeyAlias = "remote_1",
            createdAtEpochMs = 0L,
            updatedAtEpochMs = 0L,
        )
        val badTransport = SshStdioMcpTransport(
            remoteServer = fakeServer,
            secret = RemoteSecretPayload(),
            pinnedHostKey = null,
            executable = "mcp-server\nrm -rf /",
            args = emptyList(),
            timeoutSeconds = 5,
        )

        try {
            badTransport.use { it.initialize() }
            fail("Expected NetworkError for newline in executable")
        } catch (ex: McpTransportException.NetworkError) {
            assertTrue(ex.message.orEmpty().contains("newline", ignoreCase = true))
        }

        val blankExeTransport = SshStdioMcpTransport(
            remoteServer = fakeServer,
            secret = RemoteSecretPayload(),
            pinnedHostKey = null,
            executable = "   ",
            args = listOf("--flag"),
            timeoutSeconds = 5,
        )
        try {
            blankExeTransport.use { it.initialize() }
            fail("Expected NetworkError for blank executable")
        } catch (ex: McpTransportException.NetworkError) {
            assertTrue(ex.message.orEmpty().contains("empty", ignoreCase = true))
        }
    }
}
