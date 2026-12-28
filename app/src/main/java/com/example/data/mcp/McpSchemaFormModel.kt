package com.example.data.mcp

import androidx.compose.runtime.Immutable

enum class McpSchemaFieldType {
    STRING,
    INTEGER,
    NUMBER,
    BOOLEAN,
    ENUM,
    JSON_RAW,
}

@Immutable
data class McpSchemaField(
    val name: String,
    val type: McpSchemaFieldType,
    val description: String,
    val required: Boolean,
    val defaultValue: String = "",
    val enumOptions: List<String> = emptyList(),
    val isUntypedJson: Boolean = false,
)

data class McpSchemaValidationResult(
    val errors: Map<String, String>,
    val argumentsJson: String?,
) {
    val isValid: Boolean
        get() = errors.isEmpty() && argumentsJson != null
}

/**
 * Converts an MCP tool's JSON Schema (`type: object`) into structured form fields,
 * validates user inputs client-side, and serializes back to a JSON arguments object.
 */
object McpSchemaFormModel {

    fun parseSchemaFields(inputSchemaJson: String): List<McpSchemaField> {
        val root = McpJsonRpcCodec.parseObjectMap(inputSchemaJson) ?: return emptyList()
        val properties = root["properties"] as? Map<*, *> ?: return emptyList()
        val requiredSet = (root["required"] as? List<*>).orEmpty()
            .mapNotNull { it as? String }
            .toSet()

        return properties.entries.mapNotNull { (keyObj, defObj) ->
            val name = keyObj as? String ?: return@mapNotNull null
            val def = defObj as? Map<*, *> ?: emptyMap<String, Any?>()
            val desc = (def["description"] as? String).orEmpty()
            val enumValues = (def["enum"] as? List<*>).orEmpty().mapNotNull { it?.toString() }
            val rawType = (def["type"] as? String)?.lowercase().orEmpty()
            val isUntyped = enumValues.isEmpty() && rawType.isEmpty()
            val fieldType = when {
                enumValues.isNotEmpty() -> McpSchemaFieldType.ENUM
                rawType == "string" -> McpSchemaFieldType.STRING
                rawType == "integer" -> McpSchemaFieldType.INTEGER
                rawType == "number" -> McpSchemaFieldType.NUMBER
                rawType == "boolean" -> McpSchemaFieldType.BOOLEAN
                else -> McpSchemaFieldType.JSON_RAW
            }
            val defaultVal = when (val d = def["default"]) {
                null -> when {
                    fieldType == McpSchemaFieldType.BOOLEAN && name == "dry_run" -> "true"
                    fieldType == McpSchemaFieldType.BOOLEAN -> "false"
                    else -> ""
                }
                is Boolean -> d.toString()
                is Number -> if (fieldType == McpSchemaFieldType.INTEGER) d.toLong().toString() else d.toString()
                is String -> d
                else -> McpJsonRpcCodec.toJson(d)
            }
            McpSchemaField(
                name = name,
                type = fieldType,
                description = desc,
                required = name in requiredSet,
                defaultValue = defaultVal,
                enumOptions = enumValues,
                isUntypedJson = isUntyped,
            )
        }
    }

    /**
     * Returns true when a tool schema exposes a boolean `dry_run` parameter.
     */
    fun hasDryRunParameter(inputSchemaJson: String): Boolean {
        val root = McpJsonRpcCodec.parseObjectMap(inputSchemaJson) ?: return false
        val properties = root["properties"] as? Map<*, *> ?: return false
        val dryRunDef = properties["dry_run"] as? Map<*, *> ?: return false
        val rawType = (dryRunDef["type"] as? String)?.lowercase().orEmpty()
        return rawType == "boolean" || rawType.isEmpty()
    }

    /**
     * Injects or overrides `"dry_run": <enabled>` in a JSON arguments object string.
     */
    fun injectDryRunFlag(argumentsJson: String, enabled: Boolean): String {
        val parsed = McpJsonRpcCodec.parseObjectMap(argumentsJson)?.toMutableMap() ?: linkedMapOf()
        parsed["dry_run"] = enabled
        return McpJsonRpcCodec.toJson(parsed)
    }

    /**
     * Extracts readable namespace prefix chips for large catalogs (>= 8 tools),
     * preferring 2-segment prefixes like `papihost_workspace` when >= 2 tools match.
     */
    fun extractToolPrefixes(toolNames: List<String>, minCatalogSize: Int = 8, maxPrefixes: Int = 8): List<String> {
        if (toolNames.size < minCatalogSize) return emptyList()
        val counts = linkedMapOf<String, Int>()
        for (name in toolNames) {
            val parts = name.split('_', ':', '.', '/').filter { it.isNotBlank() }
            if (parts.size >= 3) {
                val twoSeg = "${parts[0]}_${parts[1]}"
                counts[twoSeg] = (counts[twoSeg] ?: 0) + 1
            } else if (parts.size == 2) {
                counts[parts[0]] = (counts[parts[0]] ?: 0) + 1
            }
        }
        return counts.entries
            .filter { it.value >= 2 }
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .take(maxPrefixes)
            .map { it.key }
    }

    fun initialValuesFor(fields: List<McpSchemaField>): Map<String, String> =
        fields.associate { field ->
            field.name to when {
                field.defaultValue.isNotEmpty() -> field.defaultValue
                field.type == McpSchemaFieldType.BOOLEAN -> "false"
                field.type == McpSchemaFieldType.ENUM && field.required -> field.enumOptions.firstOrNull().orEmpty()
                else -> ""
            }
        }

    fun buildAndValidate(
        fields: List<McpSchemaField>,
        values: Map<String, String>,
    ): McpSchemaValidationResult {
        val errors = linkedMapOf<String, String>()
        val resultMap = linkedMapOf<String, Any?>()

        for (field in fields) {
            val raw = values[field.name].orEmpty()
            val trimmed = raw.trim()

            if (field.type == McpSchemaFieldType.BOOLEAN) {
                if (trimmed.isEmpty()) {
                    if (field.required) errors[field.name] = "Required"
                } else {
                    resultMap[field.name] = trimmed.equals("true", ignoreCase = true)
                }
                continue
            }

            if (trimmed.isEmpty()) {
                if (field.required) {
                    errors[field.name] = "Required field"
                }
                continue
            }

            when (field.type) {
                McpSchemaFieldType.STRING -> resultMap[field.name] = raw
                McpSchemaFieldType.ENUM -> {
                    if (field.enumOptions.isNotEmpty() && raw !in field.enumOptions) {
                        errors[field.name] = "Must be one of: ${field.enumOptions.joinToString(", ")}"
                    } else {
                        resultMap[field.name] = raw
                    }
                }
                McpSchemaFieldType.INTEGER -> {
                    val parsed = trimmed.toLongOrNull()
                    if (parsed == null) {
                        errors[field.name] = "Must be a whole number"
                    } else {
                        resultMap[field.name] = parsed
                    }
                }
                McpSchemaFieldType.NUMBER -> {
                    val parsed = trimmed.toDoubleOrNull()
                    if (parsed == null || parsed.isNaN() || parsed.isInfinite()) {
                        errors[field.name] = "Must be a valid number"
                    } else {
                        resultMap[field.name] = parsed
                    }
                }
                McpSchemaFieldType.JSON_RAW -> {
                    val parsed = runCatching {
                        val wrapped = McpJsonRpcCodec.parseObjectMap("{\"v\":$trimmed}")
                        if (wrapped == null || !wrapped.containsKey("v")) error("Invalid JSON")
                        wrapped["v"]
                    }
                    if (parsed.isFailure) {
                        errors[field.name] = "Must be valid JSON"
                    } else {
                        resultMap[field.name] = parsed.getOrNull()
                    }
                }
                McpSchemaFieldType.BOOLEAN -> Unit
            }
        }

        val json = if (errors.isEmpty()) McpJsonRpcCodec.toJson(resultMap) else null
        return McpSchemaValidationResult(errors = errors, argumentsJson = json)
    }
}
