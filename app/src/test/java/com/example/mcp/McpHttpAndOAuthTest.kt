package com.example.mcp

import com.example.data.mcp.AuthorizationServerMetadata
import com.example.data.mcp.McpOAuthPkceHelper
import com.example.data.mcp.McpRateLimitStatus
import com.example.data.mcp.McpSseEvent
import com.example.data.mcp.McpSseFrameParser
import com.example.data.mcp.McpToolRisk
import com.example.data.mcp.McpTransportException
import com.example.data.mcp.PkcePair
import com.example.data.mcp.StreamableHttpMcpTransport
import com.sun.net.httpserver.HttpServer
import java.io.ByteArrayInputStream
import java.net.InetSocketAddress
import java.nio.charset.StandardCharsets
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class McpHttpAndOAuthTest {

    @Test
    fun sseParserHandlesMultilineCommentsAndPrematureEof(): Unit {
        val sample = """
            : heartbeat comment

            event: notification
            id: evt-1
            data: {"jsonrpc":"2.0",
            data: "method":"notifications/progress"}

            data: {"jsonrpc":"2.0","id":1,"result":{"ok":true}}
        """.trimIndent()

        val events = mutableListOf<McpSseEvent>()
        McpSseFrameParser.parseStream(ByteArrayInputStream(sample.toByteArray(StandardCharsets.UTF_8))) { ev ->
            events.add(ev)
            false
        }

        assertEquals(2, events.size)
        assertEquals("notification", events[0].event)
        assertEquals("evt-1", events[0].id)
        assertEquals("{\"jsonrpc\":\"2.0\",\n\"method\":\"notifications/progress\"}", events[0].data)
        assertEquals("message", events[1].event)
        assertEquals("{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":{\"ok\":true}}", events[1].data)
    }

    @Test
    fun sseParserEnforcesByteCap(): Unit {
        val large = "data: " + "A".repeat(200) + "\n\n"
        try {
            McpSseFrameParser.parseStream(
                inputStream = ByteArrayInputStream(large.toByteArray(StandardCharsets.UTF_8)),
                maxTotalBytes = 64L,
            ) { false }
            fail("Expected ResponseTooLarge exception")
        } catch (expected: McpTransportException.ResponseTooLarge) {
            assertEquals(64L, expected.maxBytes)
        }
    }

    @Test
    fun streamableHttpHandlesJsonAndSseAndSessionId(): Unit = runBlocking {
        var seenSessionIdOnToolsList: String? = null
        var seenAuthHeader: String? = null
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port

        server.createContext("/mcp") { exchange ->
            seenAuthHeader = exchange.requestHeaders.getFirst("Authorization")
            val bodyText = exchange.requestBody.readBytes().toString(StandardCharsets.UTF_8)
            when {
                bodyText.contains("\"method\":\"initialize\"") -> {
                    val resp = """{"jsonrpc":"2.0","id":1,"result":{"protocolVersion":"2025-03-26","capabilities":{"tools":{}},"serverInfo":{"name":"loopback-mcp","version":"1.0"}}}"""
                    exchange.responseHeaders.add("Content-Type", "application/json")
                    exchange.responseHeaders.add("Mcp-Session-Id", "sess-xyz-123")
                    exchange.responseHeaders.add("X-WS-RateLimit-Limit", "1000")
                    exchange.responseHeaders.add("X-WS-RateLimit-Remaining", "999")
                    val bytes = resp.toByteArray(StandardCharsets.UTF_8)
                    exchange.sendResponseHeaders(200, bytes.size.toLong())
                    exchange.responseBody.use { it.write(bytes) }
                }
                bodyText.contains("\"method\":\"notifications/initialized\"") -> {
                    exchange.sendResponseHeaders(202, -1)
                    exchange.close()
                }
                bodyText.contains("\"method\":\"tools/list\"") -> {
                    seenSessionIdOnToolsList = exchange.requestHeaders.getFirst("Mcp-Session-Id")
                    val sse = buildString {
                        append(": keepalive\n\n")
                        append("data: {\"jsonrpc\":\"2.0\",\"method\":\"notifications/message\",\"params\":{\"level\":\"info\"}}\n\n")
                        append("data: {\"jsonrpc\":\"2.0\",\"id\":2,\"result\":{\"tools\":[{\"name\":\"echo\",\"description\":\"Echo text\",\"inputSchema\":{\"type\":\"object\",\"properties\":{\"text\":{\"type\":\"string\"}}},\"annotations\":{\"readOnlyHint\":true}}]}}\n\n")
                    }
                    exchange.responseHeaders.add("Content-Type", "text/event-stream")
                    val bytes = sse.toByteArray(StandardCharsets.UTF_8)
                    exchange.sendResponseHeaders(200, bytes.size.toLong())
                    exchange.responseBody.use { it.write(bytes) }
                }
                bodyText.contains("\"method\":\"tools/call\"") -> {
                    val resp = """{"jsonrpc":"2.0","id":3,"result":{"content":[{"type":"text","text":"hello world"}],"isError":false}}"""
                    exchange.responseHeaders.add("Content-Type", "application/json")
                    val bytes = resp.toByteArray(StandardCharsets.UTF_8)
                    exchange.sendResponseHeaders(200, bytes.size.toLong())
                    exchange.responseBody.use { it.write(bytes) }
                }
                exchange.requestMethod == "DELETE" -> {
                    exchange.sendResponseHeaders(204, -1)
                    exchange.close()
                }
                else -> {
                    exchange.sendResponseHeaders(400, -1)
                    exchange.close()
                }
            }
        }
        server.start()

        try {
            var seenRateLimit: McpRateLimitStatus? = null
            val transport = StreamableHttpMcpTransport(
                endpointUrl = "http://127.0.0.1:$port/mcp",
                allowCleartextHttp = true,
                bearerTokenProvider = { "my-bearer-token" },
                timeoutSeconds = 10,
                onRateLimitUpdated = { seenRateLimit = it },
            )
            transport.use { client ->
                val info = client.initialize()
                assertEquals("loopback-mcp", info.name)
                assertTrue(info.supportsTools)
                assertEquals("Bearer my-bearer-token", seenAuthHeader)
                assertEquals(1000, seenRateLimit?.limit)
                assertEquals(999, seenRateLimit?.remaining)
                assertEquals(999, client.lastRateLimitStatus?.remaining)

                val tools = client.listTools()
                assertEquals("sess-xyz-123", seenSessionIdOnToolsList)
                assertEquals(1, tools.size)
                assertEquals("echo", tools[0].name)
                assertEquals(McpToolRisk.READ_ONLY, tools[0].risk)

                val result = client.callTool("echo", "{\"text\":\"hello world\"}")
                assertEquals("hello world", result.combinedText())
            }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun streamableHttpParses401Rfc9728Metadata(): Unit = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        server.createContext("/mcp") { exchange ->
            exchange.responseHeaders.add(
                "WWW-Authenticate",
                "Bearer realm=\"mobant\", resource_metadata=\"https://auth.example.com/.well-known/oauth-protected-resource\"",
            )
            exchange.sendResponseHeaders(401, -1)
            exchange.close()
        }
        server.start()

        try {
            val transport = StreamableHttpMcpTransport(
                endpointUrl = "http://127.0.0.1:$port/mcp",
                allowCleartextHttp = true,
                timeoutSeconds = 5,
            )
            try {
                transport.initialize()
                fail("Expected AuthRequired")
            } catch (auth: McpTransportException.AuthRequired) {
                assertEquals(
                    "https://auth.example.com/.well-known/oauth-protected-resource",
                    auth.resourceMetadataUrl,
                )
            }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun oauthPkceS256MatchesRfc7636VectorAndEnforcesS256AndState(): Unit {
        // RFC 7636 Appendix B standard test vector
        val verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
        val expectedChallenge = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"
        assertEquals(expectedChallenge, McpOAuthPkceHelper.computeS256Challenge(verifier))

        val www = McpOAuthPkceHelper.parseWwwAuthenticateHeader(
            """Bearer realm="mcp", resource_metadata="https://srv.example/.well-known/oauth-protected-resource", scope="tools:read"""",
        )
        assertEquals("Bearer", www.scheme)
        assertEquals("https://srv.example/.well-known/oauth-protected-resource", www.resourceMetadataUrl)
        assertEquals("tools:read", www.scope)

        val validMeta = McpOAuthPkceHelper.parseAuthorizationServerMetadata(
            """{"issuer":"https://auth.example","authorization_endpoint":"https://auth.example/authorize","token_endpoint":"https://auth.example/token","code_challenge_methods_supported":["S256"]}""",
        )
        assertNotNull(validMeta)
        assertTrue(validMeta!!.supportsS256)

        val url = McpOAuthPkceHelper.buildAuthorizationUrl(
            metadata = validMeta,
            clientId = "mobant-android",
            redirectUri = "mobant://oauth/callback",
            pkce = PkcePair(verifier, expectedChallenge),
            state = "csrf123",
            canonicalResourceUrl = "https://mcp.example.com/mcp",
            scopes = listOf("mcp:read"),
        )
        assertTrue(url.contains("code_challenge_method=S256"))
        assertTrue(url.contains("resource=https%3A%2F%2Fmcp.example.com%2Fmcp"))
        assertTrue(url.contains("state=csrf123"))

        // Reject auth server omitting S256
        val plainOnly = AuthorizationServerMetadata(
            issuer = "https://weak.example",
            authorizationEndpoint = "https://weak.example/auth",
            tokenEndpoint = "https://weak.example/token",
            codeChallengeMethodsSupported = listOf("plain"),
        )
        try {
            McpOAuthPkceHelper.buildAuthorizationUrl(
                metadata = plainOnly,
                clientId = "mobant",
                redirectUri = "mobant://oauth/callback",
                pkce = PkcePair(verifier, expectedChallenge),
                state = "s1",
                canonicalResourceUrl = "https://mcp.example.com/mcp",
            )
            fail("Expected IllegalArgumentException when S256 is omitted")
        } catch (_: IllegalArgumentException) {
            // Expected
        }

        val okCallback = McpOAuthPkceHelper.parseRedirectCallback(
            "mobant://oauth/callback?code=authcode99&state=csrf123",
            expectedState = "csrf123",
        )
        assertEquals("authcode99", okCallback.code)
        assertNull(okCallback.error)

        val badState = McpOAuthPkceHelper.parseRedirectCallback(
            "mobant://oauth/callback?code=authcode99&state=wrong",
            expectedState = "csrf123",
        )
        assertEquals("state_mismatch", badState.error)
        assertNull(badState.code)
    }
}
