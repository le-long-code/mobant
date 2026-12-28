package com.example.mcp

import com.example.data.mcp.McpJsonRpcCodec
import com.example.data.mcp.McpPresetsCodec
import com.example.data.mcp.McpToolAnnotations
import com.example.data.mcp.McpToolDefinition
import com.example.data.mcp.McpToolPreset
import com.example.data.mcp.SendToMcpRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class McpPresetsAndHandoffTest {

    @Test
    fun `encode and parse presets round-trip redacts secrets`() {
        val presets = listOf(
            McpToolPreset(
                id = "p1",
                workspaceId = 7L,
                serverId = 42L,
                serverName = "applh.com",
                toolName = "papihost_server_status",
                title = "Check Status",
                defaultArgsJson = """{"include_quotas":true,"api_key":"super-secret-value","token":"abc123"}""",
                pinToHub = true,
                isReadOnly = true,
                lastRunEpochMs = 1_700_000_000_000L,
            ),
            McpToolPreset(
                id = "p2",
                workspaceId = null,
                serverId = 99L,
                serverName = "Homelab",
                toolName = "ping",
                title = "Ping",
                defaultArgsJson = "{}",
                pinToHub = false,
                isReadOnly = true,
                lastRunEpochMs = 100L,
            ),
        )

        val encoded = McpPresetsCodec.encodePresetsJson(presets)
        assertFalse("Raw secret value must not be persisted", encoded.contains("super-secret-value"))
        assertFalse("Raw token value must not be persisted", encoded.contains("abc123"))

        val parsed = McpPresetsCodec.parsePresetsJson(encoded)
        assertEquals(2, parsed.size)
        val first = parsed.first { it.id == "p1" }
        assertEquals(7L, first.workspaceId)
        assertEquals(42L, first.serverId)
        assertEquals("Check Status", first.title)
        assertTrue(first.pinToHub)
        assertTrue(first.isReadOnly)
        val argsMap = McpJsonRpcCodec.parseObjectMap(first.defaultArgsJson)
        assertNotNull(argsMap)
        assertEquals(true, argsMap?.get("include_quotas"))
        assertEquals("[REDACTED]", argsMap?.get("api_key"))
        assertEquals("[REDACTED]", argsMap?.get("token"))
    }

    @Test
    fun `filterForWorkspace returns workspace plus global presets sorted with pinned first`() {
        val list = listOf(
            McpToolPreset(id = "a", workspaceId = 2L, serverId = 1L, serverName = "S1", toolName = "t1", title = "Other WS", pinToHub = true),
            McpToolPreset(id = "b", workspaceId = 1L, serverId = 1L, serverName = "S1", toolName = "t2", title = "Beta", pinToHub = false, lastRunEpochMs = 10L),
            McpToolPreset(id = "c", workspaceId = null, serverId = 2L, serverName = "S2", toolName = "t3", title = "Global Pinned", pinToHub = true, lastRunEpochMs = 5L),
            McpToolPreset(id = "d", workspaceId = 1L, serverId = 1L, serverName = "S1", toolName = "t4", title = "WS Pinned", pinToHub = true, lastRunEpochMs = 50L),
        )

        val scoped = McpPresetsCodec.filterForWorkspace(list, activeWorkspaceId = 1L)
        assertEquals(listOf("d", "c", "b"), scoped.map { it.id })
    }

    @Test
    fun `suggestMatchingTools prioritizes forms_validate for form json and plugins_validate for plugin files`() {
        val tools = listOf(
            McpToolDefinition(
                name = "papihost_kv_get",
                title = "KV Get",
                description = "Read key value",
                inputSchemaJson = """{"type":"object","properties":{"key":{"type":"string"}}}""",
                annotations = McpToolAnnotations(readOnlyHint = true),
            ),
            McpToolDefinition(
                name = "papihost_forms_validate",
                title = "Validate Form",
                description = "Validate a domain form spec JSON",
                inputSchemaJson = """{"type":"object","properties":{"spec_json":{"type":"string"},"dry_run":{"type":"boolean"}},"required":["spec_json"]}""",
                annotations = McpToolAnnotations(readOnlyHint = true),
            ),
            McpToolDefinition(
                name = "papihost_plugins_validate",
                title = "Validate Plugin",
                description = "Validate a plugin manifest or PHP file",
                inputSchemaJson = """{"type":"object","properties":{"manifest_json":{"type":"string"},"php_code":{"type":"string"}}}""",
                annotations = McpToolAnnotations(readOnlyHint = true),
            ),
            McpToolDefinition(
                name = "fetch_url",
                title = "Fetch URL",
                description = "Inspect HTTP URL",
                inputSchemaJson = """{"type":"object","properties":{"url":{"type":"string"}},"required":["url"]}""",
                annotations = McpToolAnnotations(readOnlyHint = true),
            ),
        )

        val formRequest = SendToMcpRequest(
            sourceMiniApp = "Text Studio",
            label = "contact.form.json",
            fileName = "contact.form.json",
            mimeType = "application/json",
            contentText = """{"title":"Contact","fields":[]}""",
        )
        assertEquals("papihost_forms_validate", McpPresetsCodec.suggestMatchingTools(formRequest, tools).first().name)

        val pluginRequest = SendToMcpRequest(
            sourceMiniApp = "File Manager",
            label = "plugin.json",
            fileName = "plugin.json",
            mimeType = "application/json",
            contentText = """{"id":"my-plugin"}""",
        )
        assertEquals("papihost_plugins_validate", McpPresetsCodec.suggestMatchingTools(pluginRequest, tools).first().name)

        val urlQrRequest = SendToMcpRequest(
            sourceMiniApp = "Camera QR",
            label = "https://applh.com/status",
            contentText = "https://applh.com/status",
        )
        assertEquals("fetch_url", McpPresetsCodec.suggestMatchingTools(urlQrRequest, tools).first().name)
    }

    @Test
    fun `prefillArgumentsJson maps content and filename and defaults dry_run true`() {
        val tool = McpToolDefinition(
            name = "papihost_forms_validate",
            title = "Validate Form",
            description = "Validate form spec",
            inputSchemaJson = """
                {
                  "type": "object",
                  "properties": {
                    "spec_json": {"type": "string"},
                    "filename": {"type": "string"},
                    "dry_run": {"type": "boolean"}
                  },
                  "required": ["spec_json"]
                }
            """.trimIndent(),
            annotations = McpToolAnnotations(readOnlyHint = false),
        )
        val request = SendToMcpRequest(
            sourceMiniApp = "Text Studio",
            label = "signup.form.json",
            fileName = "signup.form.json",
            mimeType = "application/json",
            contentText = """{"fields":[]}""",
        )

        val prefilled = McpPresetsCodec.prefillArgumentsJson(request, tool)
        val parsed = McpJsonRpcCodec.parseObjectMap(prefilled)
        assertNotNull(parsed)
        assertEquals(true, parsed?.get("dry_run"))
        assertEquals("""{"fields":[]}""", parsed?.get("spec_json"))
        assertEquals("signup.form.json", parsed?.get("filename"))
    }
}
