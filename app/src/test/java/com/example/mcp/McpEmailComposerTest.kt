package com.example.mcp

import com.example.data.mcp.McpEmailDraft
import com.example.data.mcp.McpEmailHelper
import com.example.data.mcp.McpJsonRpcCodec
import com.example.data.mcp.McpToolAnnotations
import com.example.data.mcp.McpToolDefinition
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class McpEmailComposerTest {

    private fun emailTool(
        name: String,
        description: String,
        schema: String,
        readOnly: Boolean = false,
    ) = McpToolDefinition(
        name = name,
        title = name,
        description = description,
        inputSchemaJson = schema,
        annotations = McpToolAnnotations(readOnlyHint = readOnly),
    )

    @Test
    fun `findEmailTools ranks send email tool with sandbox and idempotency first and ignores inbox ops`() {
        val listInbox = emailTool(
            name = "list_inbox_emails",
            description = "List recent inbox emails",
            schema = """{"type":"object","properties":{"limit":{"type":"integer"}}}""",
            readOnly = true,
        )
        val deleteEmail = emailTool(
            name = "delete_email",
            description = "Delete an email by ID",
            schema = """{"type":"object","properties":{"id":{"type":"string"}}}""",
        )
        val basicSend = emailTool(
            name = "mailer_send_email",
            description = "Send an email message",
            schema = """{"type":"object","properties":{"to":{"type":"string"},"subject":{"type":"string"},"body":{"type":"string"}}}""",
        )
        val richSend = emailTool(
            name = "papihost_email_send",
            description = "Send an email with sandbox preview and idempotency key",
            schema = """{"type":"object","properties":{"to":{"type":"array","items":{"type":"string"}},"cc":{"type":"array","items":{"type":"string"}},"subject":{"type":"string"},"body":{"type":"string"},"html_body":{"type":"string"},"dry_run":{"type":"boolean"},"idempotency_key":{"type":"string"}}}""",
        )

        val discovered = McpEmailHelper.findEmailTools(listOf(listInbox, deleteEmail, basicSend, richSend))
        assertEquals(listOf("papihost_email_send", "mailer_send_email"), discovered.map { it.name })
    }

    @Test
    fun `inspectSchema detects array vs string recipients sandbox dry_run idempotency and html_body`() {
        val arrayTool = emailTool(
            name = "send_email",
            description = "Send email",
            schema = """{"type":"object","properties":{"to":{"type":"array"},"cc":{"type":"array"},"subject":{"type":"string"},"body":{"type":"string"},"html_body":{"type":"string"},"sandbox":{"type":"boolean"},"dry_run":{"type":"boolean"},"idempotency_key":{"type":"string"}}}""",
        )
        val arrayMapping = McpEmailHelper.inspectSchema(arrayTool)
        assertEquals("to", arrayMapping.toField)
        assertTrue(arrayMapping.toIsArray)
        assertEquals("cc", arrayMapping.ccField)
        assertTrue(arrayMapping.ccIsArray)
        assertEquals("subject", arrayMapping.subjectField)
        assertEquals("body", arrayMapping.bodyField)
        assertEquals("html_body", arrayMapping.htmlBodyField)
        assertEquals("sandbox", arrayMapping.sandboxField)
        assertEquals("dry_run", arrayMapping.dryRunField)
        assertEquals("idempotency_key", arrayMapping.idempotencyField)
        assertTrue(arrayMapping.supportsSandboxOrDryRun)
        assertTrue(arrayMapping.supportsIdempotency)

        val stringTool = emailTool(
            name = "smtp_dispatch_mail",
            description = "Dispatch email",
            schema = """{"type":"object","properties":{"recipient":{"type":"string"},"title":{"type":"string"},"message":{"type":"string"}}}""",
        )
        val stringMapping = McpEmailHelper.inspectSchema(stringTool)
        assertEquals("recipient", stringMapping.toField)
        assertFalse(stringMapping.toIsArray)
        assertEquals("title", stringMapping.subjectField)
        assertEquals("message", stringMapping.bodyField)
        assertFalse(stringMapping.supportsSandboxOrDryRun)
        assertFalse(stringMapping.supportsIdempotency)
    }

    @Test
    fun `parseRecipients and validateDraft catch invalid emails and missing fields`() {
        val parsed = McpEmailHelper.parseRecipients("alice@example.com, not-an-email; bob@example.org\nalice@example.com")
        assertEquals(listOf("alice@example.com", "bob@example.org"), parsed.valid)
        assertEquals(listOf("not-an-email"), parsed.invalid)

        val invalidDraft = McpEmailDraft(to = "bad@", cc = "oops", subject = "  ", body = "")
        val errors = McpEmailHelper.validateDraft(invalidDraft)
        assertTrue(errors.containsKey("to"))
        assertTrue(errors.containsKey("cc"))
        assertTrue(errors.containsKey("subject"))
        assertTrue(errors.containsKey("body"))

        val validDraft = McpEmailDraft(
            to = "alice@example.com, bob@example.org",
            cc = "cc@example.com",
            subject = "Status Report",
            body = "All systems operational.",
        )
        assertTrue(McpEmailHelper.validateDraft(validDraft).isEmpty())
    }

    @Test
    fun `buildEmailArgumentsJson formats recipients attaches idempotency_key and defaults sandbox true`() {
        val arrayTool = emailTool(
            name = "send_email",
            description = "Send email",
            schema = """{"type":"object","properties":{"to":{"type":"array"},"cc":{"type":"array"},"subject":{"type":"string"},"body":{"type":"string"},"html_body":{"type":"string"},"sandbox":{"type":"boolean"},"dry_run":{"type":"boolean"},"idempotency_key":{"type":"string"}}}""",
        )
        val draft = McpEmailDraft(
            to = "alice@example.com, bob@example.org",
            cc = "lead@example.com",
            subject = "  Weekly Note  ",
            body = "<p>Hello</p>",
            isHtml = true,
            idempotencyKey = "",
        )
        val json = McpEmailHelper.buildEmailArgumentsJson(draft, McpEmailHelper.inspectSchema(arrayTool))
        val map = McpJsonRpcCodec.parseObjectMap(json)
        assertNotNull(map)
        assertEquals(listOf("alice@example.com", "bob@example.org"), map?.get("to"))
        assertEquals(listOf("lead@example.com"), map?.get("cc"))
        assertEquals("Weekly Note", map?.get("subject"))
        assertEquals("<p>Hello</p>", map?.get("html_body"))
        assertEquals(true, map?.get("sandbox"))
        assertEquals(true, map?.get("dry_run"))
        val generatedKey = map?.get("idempotency_key") as? String
        assertTrue(!generatedKey.isNullOrBlank() && generatedKey.startsWith("mobant-"))

        val stringTool = emailTool(
            name = "send_mail",
            description = "Send mail",
            schema = """{"type":"object","properties":{"to":{"type":"string"},"subject":{"type":"string"},"body":{"type":"string"}}}""",
        )
        val stringJson = McpEmailHelper.buildEmailArgumentsJson(draft, McpEmailHelper.inspectSchema(stringTool))
        val stringMap = McpJsonRpcCodec.parseObjectMap(stringJson)
        assertEquals("alice@example.com, bob@example.org", stringMap?.get("to"))
    }

    @Test
    fun `detectPotentialSecrets flags tokens and passwords while allowing normal text`() {
        assertTrue(McpEmailHelper.detectPotentialSecrets("Token: ph_mcp_0123456789abcdef0123456789abcdef0123456789ab").isNotEmpty())
        assertTrue(McpEmailHelper.detectPotentialSecrets("Use sk-1234567890abcdefghijklmnop for access").isNotEmpty())
        assertTrue(McpEmailHelper.detectPotentialSecrets("Authorization: Bearer abcdefghijklmnopqrstuvwx").isNotEmpty())
        assertTrue(McpEmailHelper.detectPotentialSecrets("password=supersecretvalue123").isNotEmpty())
        assertTrue(McpEmailHelper.detectPotentialSecrets("Meeting notes from Tuesday sprint review attached.").isEmpty())
    }
}
