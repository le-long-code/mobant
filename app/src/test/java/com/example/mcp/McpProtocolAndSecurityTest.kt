package com.example.mcp

import com.example.data.mcp.MCP_PROTOCOL_VERSION
import com.example.data.mcp.McpJsonRpcCodec
import com.example.data.mcp.McpSchemaFieldType
import com.example.data.mcp.McpSchemaFormModel
import com.example.data.mcp.McpToolAnnotations
import com.example.data.mcp.McpToolRisk
import com.example.data.mcp.McpUrlAndSecurityValidator
import com.example.data.mcp.McpValidationResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class McpProtocolAndSecurityTest {

    @Test
    fun initializeAndToolsRoundTripParsing(): Unit {
        val initReq = McpJsonRpcCodec.buildInitializeRequest(id = "1")
        assertTrue(initReq.contains("\"jsonrpc\":\"2.0\""))
        assertTrue(initReq.contains("\"method\":\"initialize\""))
        assertTrue(initReq.contains(MCP_PROTOCOL_VERSION))

        val initResp = McpJsonRpcCodec.parseResponse(
            """
            {"jsonrpc":"2.0","id":1,"result":{"protocolVersion":"2025-03-26","capabilities":{"tools":{},"resources":{}},"serverInfo":{"name":"homelab-mcp","version":"2.1.0"}}}
            """.trimIndent(),
        )
        assertNotNull(initResp)
        assertTrue(initResp!!.isSuccess)
        val serverInfo = McpJsonRpcCodec.parseInitializeResult(initResp.resultJson!!)
        assertEquals("homelab-mcp", serverInfo.name)
        assertEquals("2.1.0", serverInfo.version)
        assertTrue(serverInfo.supportsTools)
        assertTrue(serverInfo.supportsResources)
        assertFalse(serverInfo.supportsPrompts)

        val toolsPayload = """
            {"tools":[
              {"name":"list_files","description":"List folder","inputSchema":{"type":"object","properties":{"path":{"type":"string"}},"required":["path"]},"annotations":{"readOnlyHint":true}},
              {"name":"delete_file","description":"Delete file","inputSchema":{"type":"object","properties":{"path":{"type":"string"}},"required":["path"]},"annotations":{"destructiveHint":true}}
            ],"nextCursor":"page2"}
        """.trimIndent()
        val (tools, cursor) = McpJsonRpcCodec.parseToolsListResult(toolsPayload)
        assertEquals(2, tools.size)
        assertEquals("page2", cursor)
        assertEquals(McpToolRisk.READ_ONLY, tools[0].risk)
        assertEquals(McpToolRisk.DESTRUCTIVE, tools[1].risk)
    }

    @Test
    fun jsonRpcErrorAndMalformedPayloadsHandledCleanly(): Unit {
        val errResp = McpJsonRpcCodec.parseResponse(
            """{"jsonrpc":"2.0","id":"abc","error":{"code":-32601,"message":"Method not found"}}""",
        )
        assertNotNull(errResp)
        assertFalse(errResp!!.isSuccess)
        assertEquals(-32601, errResp.error?.code)
        assertEquals("Method not found", errResp.error?.message)

        assertNull(McpJsonRpcCodec.parseResponse("not-json"))
        assertNull(McpJsonRpcCodec.parseResponse("""{"jsonrpc":"1.0","id":1,"result":{}}"""))
        assertNull(McpJsonRpcCodec.parseResponse("""{"jsonrpc":"2.0","id":1}"""))
    }

    @Test
    fun urlValidationBlocksDangerousSchemesCleartextAndMetadataIps(): Unit {
        assertTrue(
            McpUrlAndSecurityValidator.validateEndpointUrl("https://mcp.example.com/mcp", false)
                is McpValidationResult.Valid,
        )
        assertTrue(
            McpUrlAndSecurityValidator.validateEndpointUrl("http://192.168.1.20:8080/mcp", false)
                is McpValidationResult.Invalid,
        )
        assertTrue(
            McpUrlAndSecurityValidator.validateEndpointUrl("http://192.168.1.20:8080/mcp", true)
                is McpValidationResult.Valid,
        )
        for (bad in listOf(
            "file:///etc/passwd",
            "javascript:alert(1)",
            "data:text/plain,hi",
            "content://media/external",
            "intent://scan",
            "https://169.254.169.254/latest/meta-data/",
            "http://metadata.google.internal/computeMetadata/v1/",
            "",
        )) {
            assertTrue(
                "Expected invalid for $bad",
                McpUrlAndSecurityValidator.validateEndpointUrl(bad, allowCleartextHttp = true)
                    is McpValidationResult.Invalid,
            )
        }
    }

    @Test
    fun posixQuotingPreventsShellInjection(): Unit {
        val cmd = McpUrlAndSecurityValidator.buildPosixCommand(
            executable = "/usr/local/bin/mcp-server",
            args = listOf("--root", "/tmp/it's safe; rm -rf /", "$(whoami)"),
        )
        assertEquals(
            "'/usr/local/bin/mcp-server' '--root' '/tmp/it'\\''s safe; rm -rf /' '\$(whoami)'",
            cmd,
        )
        assertTrue(
            McpUrlAndSecurityValidator.validateSshStdioConfig("mcp\nrm -rf /", emptyList())
                is McpValidationResult.Invalid,
        )
    }

    @Test
    fun toolRiskClassificationDefaultsToMutating(): Unit {
        assertEquals(McpToolRisk.MUTATING, McpUrlAndSecurityValidator.classifyToolRisk(McpToolAnnotations()))
        assertEquals(
            McpToolRisk.READ_ONLY,
            McpUrlAndSecurityValidator.classifyToolRisk(McpToolAnnotations(readOnlyHint = true)),
        )
        assertEquals(
            McpToolRisk.DESTRUCTIVE,
            McpUrlAndSecurityValidator.classifyToolRisk(
                McpToolAnnotations(readOnlyHint = true, destructiveHint = true),
            ),
        )
    }

    @Test
    fun redactionStripsSecretsFromHeadersAndJson(): Unit {
        val headers = McpUrlAndSecurityValidator.redactHeaders(
            mapOf(
                "Authorization" to "Bearer sk-live-secret-12345",
                "X-Api-Key" to "abc123",
                "Accept" to "application/json",
            ),
        )
        assertEquals("[REDACTED]", headers["Authorization"])
        assertEquals("[REDACTED]", headers["X-Api-Key"])
        assertEquals("application/json", headers["Accept"])

        val redactedJson = McpUrlAndSecurityValidator.redactJsonForLog(
            """{"query":"hello","apiKey":"supersecret","nested":{"token":"xyz987"},"note":"Bearer tok_123"}""",
        )
        assertFalse(redactedJson.contains("supersecret"))
        assertFalse(redactedJson.contains("xyz987"))
        assertFalse(redactedJson.contains("tok_123"))
        assertTrue(redactedJson.contains("hello"))
        assertTrue(redactedJson.contains("[REDACTED]"))
    }

    @Test
    fun schemaFormGeneratesFieldsAndValidatesInputs(): Unit {
        val schema = """
            {
              "type": "object",
              "properties": {
                "path": {"type": "string", "description": "Target path"},
                "limit": {"type": "integer", "default": 10},
                "ratio": {"type": "number"},
                "recursive": {"type": "boolean"},
                "mode": {"type": "string", "enum": ["fast", "deep"]}
              },
              "required": ["path", "mode"]
            }
        """.trimIndent()

        val fields = McpSchemaFormModel.parseSchemaFields(schema)
        assertEquals(5, fields.size)
        assertEquals(McpSchemaFieldType.ENUM, fields.first { it.name == "mode" }.type)
        assertEquals("10", fields.first { it.name == "limit" }.defaultValue)

        val missing = McpSchemaFormModel.buildAndValidate(fields, mapOf("limit" to "abc"))
        assertFalse(missing.isValid)
        assertTrue(missing.errors.containsKey("path"))
        assertTrue(missing.errors.containsKey("mode"))
        assertTrue(missing.errors.containsKey("limit"))

        val valid = McpSchemaFormModel.buildAndValidate(
            fields,
            mapOf(
                "path" to "/docs",
                "limit" to "25",
                "ratio" to "0.75",
                "recursive" to "true",
                "mode" to "fast",
            ),
        )
        assertTrue(valid.isValid)
        val parsed = McpJsonRpcCodec.parseObjectMap(valid.argumentsJson)!!
        assertEquals("/docs", parsed["path"])
        assertEquals(25.0, (parsed["limit"] as Number).toDouble(), 0.001)
        assertEquals(0.75, (parsed["ratio"] as Number).toDouble(), 0.001)
        assertEquals(true, parsed["recursive"])
        assertEquals("fast", parsed["mode"])
    }
}
