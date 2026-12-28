package com.example.data.mcp

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Immutable
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import java.util.UUID

/**
 * Saved, reusable invocation preset for any MCP tool.
 * Stored per workspace (or null for personal/global scope) inside SharedPreferences
 * so zero Room schema migration is required. Secret-like keys inside [defaultArgsJson]
 * are redacted via [McpUrlAndSecurityValidator.redactJsonForLog] before persistence.
 */
@Immutable
data class McpToolPreset(
    val id: String = UUID.randomUUID().toString(),
    val workspaceId: Long?,
    val serverId: Long,
    val serverName: String,
    val toolName: String,
    val title: String,
    val defaultArgsJson: String = "{}",
    val pinToHub: Boolean = false,
    val isReadOnly: Boolean = false,
    val lastRunEpochMs: Long = 0L,
)

/**
 * Cross-mini-app handoff payload sent from Files, Text Studio, or Camera QR
 * into the non-auto-executing "Send to MCP" target picker sheet.
 */
@Immutable
data class SendToMcpRequest(
    val sourceMiniApp: String,
    val label: String,
    val contentText: String,
    val fileName: String? = null,
    val mimeType: String? = null,
    val suggestedToolHint: String? = null,
)

/**
 * Pure-JVM codec and smart tool-matching/prefill heuristics for MCP presets
 * and cross-app "Send to MCP" handoffs.
 */
object McpPresetsCodec {
    private val moshi = Moshi.Builder().build()
    private val listType = Types.newParameterizedType(List::class.java, Map::class.java)
    private val listAdapter = moshi.adapter<List<Map<String, Any?>>>(listType)

    private const val MAX_PRESET_ARGS_CHARS = 8_000

    /**
     * Redacts secret-like keys and values before persisting preset arguments.
     * Falls back to `{}` if the input JSON is invalid or blank.
     */
    fun sanitizePresetArgsJson(rawArgsJson: String): String {
        val trimmed = rawArgsJson.trim()
        if (trimmed.isEmpty()) return "{}"
        val parsed = McpJsonRpcCodec.parseObjectMap(trimmed) ?: return "{}"
        val canonical = McpJsonRpcCodec.toJson(parsed)
        val redacted = McpUrlAndSecurityValidator.redactJsonForLog(canonical, MAX_PRESET_ARGS_CHARS)
        return if (McpJsonRpcCodec.parseObjectMap(redacted) != null) redacted else "{}"
    }

    fun encodePresetsJson(presets: List<McpToolPreset>): String {
        val rows = presets.map { p ->
            mapOf(
                "id" to p.id,
                "workspaceId" to p.workspaceId,
                "serverId" to p.serverId,
                "serverName" to p.serverName,
                "toolName" to p.toolName,
                "title" to p.title,
                "defaultArgsJson" to sanitizePresetArgsJson(p.defaultArgsJson),
                "pinToHub" to p.pinToHub,
                "isReadOnly" to p.isReadOnly,
                "lastRunEpochMs" to p.lastRunEpochMs,
            )
        }
        return listAdapter.toJson(rows)
    }

    fun parsePresetsJson(rawJson: String?): List<McpToolPreset> {
        if (rawJson.isNullOrBlank()) return emptyList()
        val rows = runCatching { listAdapter.fromJson(rawJson) }.getOrNull() ?: return emptyList()
        return rows.mapNotNull { row ->
            val serverId = (row["serverId"] as? Number)?.toLong() ?: return@mapNotNull null
            val toolName = (row["toolName"] as? String)?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val id = (row["id"] as? String)?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()
            val workspaceId = (row["workspaceId"] as? Number)?.toLong()
            val serverName = (row["serverName"] as? String).orEmpty()
            val title = (row["title"] as? String)?.takeIf { it.isNotBlank() } ?: toolName
            val defaultArgsJson = (row["defaultArgsJson"] as? String)?.takeIf { it.isNotBlank() } ?: "{}"
            val pinToHub = row["pinToHub"] as? Boolean ?: false
            val isReadOnly = row["isReadOnly"] as? Boolean ?: false
            val lastRunEpochMs = (row["lastRunEpochMs"] as? Number)?.toLong() ?: 0L
            McpToolPreset(
                id = id,
                workspaceId = workspaceId,
                serverId = serverId,
                serverName = serverName,
                toolName = toolName,
                title = title,
                defaultArgsJson = defaultArgsJson,
                pinToHub = pinToHub,
                isReadOnly = isReadOnly,
                lastRunEpochMs = lastRunEpochMs,
            )
        }
    }

    fun filterForWorkspace(presets: List<McpToolPreset>, activeWorkspaceId: Long?): List<McpToolPreset> =
        presets.filter { it.workspaceId == null || it.workspaceId == activeWorkspaceId }
            .sortedWith(
                compareByDescending<McpToolPreset> { it.pinToHub }
                    .thenByDescending { it.lastRunEpochMs }
                    .thenBy { it.title.lowercase() },
            )

    /**
     * Ranks discovered tools so the most relevant validation/inspection/action tool
     * appears first for the incoming [request] (works for `applh.com/mcp` and any generic server).
     */
    fun suggestMatchingTools(
        request: SendToMcpRequest,
        tools: List<McpToolDefinition>,
    ): List<McpToolDefinition> {
        if (tools.isEmpty()) return emptyList()
        val lowerFile = request.fileName.orEmpty().lowercase()
        val lowerHint = request.suggestedToolHint.orEmpty().lowercase()
        val trimmedContent = request.contentText.trim()
        val isUrl = trimmedContent.startsWith("http://", ignoreCase = true) ||
            trimmedContent.startsWith("https://", ignoreCase = true)
        val isJsonContent = trimmedContent.startsWith("{") || trimmedContent.startsWith("[") ||
            request.mimeType?.contains("json", ignoreCase = true) == true ||
            lowerFile.endsWith(".json")
        val isFormSpec = lowerFile.endsWith("form.json") || lowerFile.contains("form_spec") ||
            (isJsonContent && trimmedContent.contains("\"fields\""))
        val isPluginFile = lowerFile.endsWith("plugin.json") || lowerFile.endsWith("plugin.php") ||
            lowerFile.contains("manifest") || lowerFile.endsWith(".php")

        fun score(tool: McpToolDefinition): Int {
            val name = tool.name.lowercase()
            val desc = tool.description.lowercase()
            var s = 0
            if (lowerHint.isNotBlank() && name.contains(lowerHint)) s += 100
            if (isFormSpec && name.contains("form") && name.contains("validat")) s += 90
            if (isFormSpec && name.contains("form")) s += 40
            if (isPluginFile && name.contains("plugin") && name.contains("validat")) s += 90
            if (isPluginFile && name.contains("plugin")) s += 40
            if (isUrl && (name.contains("url") || name.contains("fetch") || name.contains("http") || name.contains("inspect"))) s += 65
            if (isJsonContent && (name.contains("validat") || name.contains("json") || name.contains("lint"))) s += 45
            if (lowerFile.isNotBlank() && (name.contains("file") || name.contains("vfs") || name.contains("write") || name.contains("upload"))) s += 20
            if (tool.supportsDryRun) s += 10
            if (tool.risk == McpToolRisk.READ_ONLY) s += 12
            if (desc.contains("validate") && (isJsonContent || isPluginFile)) s += 15
            return s
        }

        return tools.sortedWith(
            compareByDescending<McpToolDefinition> { score(it) }
                .thenBy { if (it.risk == McpToolRisk.READ_ONLY) 0 else if (it.risk == McpToolRisk.MUTATING) 1 else 2 }
                .thenBy { it.name.lowercase() },
        )
    }

    /**
     * Prefills the best-matching argument key in [tool]'s JSON Schema from [request].
     * Defaults `dry_run` to `true` when the tool exposes a boolean `dry_run` parameter.
     */
    fun prefillArgumentsJson(
        request: SendToMcpRequest,
        tool: McpToolDefinition,
    ): String {
        val fields = McpSchemaFormModel.parseSchemaFields(tool.inputSchemaJson)
        val args = linkedMapOf<String, Any?>()

        // Seed safe dry_run default whenever present.
        if (fields.any { it.name == "dry_run" && it.type == McpSchemaFieldType.BOOLEAN }) {
            args["dry_run"] = true
        }

        val trimmed = request.contentText.trim()
        val isUrl = trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)

        val candidateNames = buildList {
            if (isUrl) {
                add("url")
                add("endpoint")
                add("uri")
            }
            add("spec_json")
            add("manifest_json")
            add("form_json")
            add("php_code")
            add("content")
            add("code")
            add("body")
            add("text")
            add("data")
            add("value")
            add("payload")
            add("json")
            add("spec")
            add("manifest")
            add("query")
            add("input")
            add("message")
        }

        val targetField = candidateNames.firstNotNullOfOrNull { key ->
            fields.firstOrNull { it.name.equals(key, ignoreCase = true) }
        } ?: fields.firstOrNull {
            it.required && it.name != "dry_run" &&
                (it.type == McpSchemaFieldType.STRING || it.type == McpSchemaFieldType.JSON_RAW)
        } ?: fields.firstOrNull {
            it.name != "dry_run" &&
                (it.type == McpSchemaFieldType.STRING || it.type == McpSchemaFieldType.JSON_RAW)
        }

        if (targetField != null) {
            args[targetField.name] = parseFieldValue(targetField, request.contentText)
        }

        // Also map filename into a path/name field if distinct and not already filled.
        val fileName = request.fileName?.takeIf { it.isNotBlank() }
        if (fileName != null) {
            val pathField = fields.firstOrNull {
                it.name != targetField?.name && (
                    it.name.equals("path", ignoreCase = true) ||
                        it.name.equals("filename", ignoreCase = true) ||
                        it.name.equals("file_name", ignoreCase = true) ||
                        it.name.equals("name", ignoreCase = true)
                    )
            }
            if (pathField != null && !args.containsKey(pathField.name)) {
                args[pathField.name] = fileName
            }
        }

        return McpJsonRpcCodec.prettyPrintJson(McpJsonRpcCodec.toJson(args))
    }

    private fun parseFieldValue(field: McpSchemaField, rawContent: String): Any? {
        if (field.type == McpSchemaFieldType.JSON_RAW) {
            val parsedObj = McpJsonRpcCodec.parseObjectMap(rawContent.trim())
            if (parsedObj != null) return parsedObj
        }
        return rawContent
    }
}

/**
 * Lightweight SharedPreferences-backed store for workspace-scoped [McpToolPreset] items.
 * Never stores tokens or unredacted secrets.
 */
class McpPresetStore(
    private val prefs: SharedPreferences,
) {
    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
    )

    fun loadAll(): List<McpToolPreset> =
        McpPresetsCodec.parsePresetsJson(prefs.getString(KEY_PRESETS, null))

    fun loadForWorkspace(workspaceId: Long?): List<McpToolPreset> =
        McpPresetsCodec.filterForWorkspace(loadAll(), workspaceId)

    fun upsert(preset: McpToolPreset): List<McpToolPreset> {
        val sanitized = preset.copy(
            defaultArgsJson = McpPresetsCodec.sanitizePresetArgsJson(preset.defaultArgsJson),
        )
        val existing = loadAll().toMutableList()
        val index = existing.indexOfFirst { it.id == sanitized.id }
        if (index >= 0) {
            existing[index] = sanitized
        } else {
            existing.add(0, sanitized)
        }
        saveAll(existing)
        return existing
    }

    fun delete(presetId: String): List<McpToolPreset> {
        val updated = loadAll().filterNot { it.id == presetId }
        saveAll(updated)
        return updated
    }

    fun deleteForServer(serverId: Long): List<McpToolPreset> {
        val updated = loadAll().filterNot { it.serverId == serverId }
        saveAll(updated)
        return updated
    }

    fun togglePinToHub(presetId: String): List<McpToolPreset> {
        val updated = loadAll().map { preset ->
            if (preset.id == presetId) preset.copy(pinToHub = !preset.pinToHub) else preset
        }
        saveAll(updated)
        return updated
    }

    fun markLastRun(presetId: String, epochMs: Long = System.currentTimeMillis()): List<McpToolPreset> {
        val updated = loadAll().map { preset ->
            if (preset.id == presetId) preset.copy(lastRunEpochMs = epochMs) else preset
        }
        saveAll(updated)
        return updated
    }

    private fun saveAll(presets: List<McpToolPreset>) {
        prefs.edit().putString(KEY_PRESETS, McpPresetsCodec.encodePresetsJson(presets)).apply()
    }

    companion object {
        const val PREFS_NAME = "mobant_mcp_presets"
        private const val KEY_PRESETS = "presets_json"
    }
}
