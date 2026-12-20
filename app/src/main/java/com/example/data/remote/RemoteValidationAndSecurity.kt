package com.example.data.remote

import com.example.data.local.TrustedHostKeyEntity
import java.net.URI
import java.security.MessageDigest
import org.bouncycastle.util.encoders.Base64

object RemoteValidationAndSecurity {

    private val HOST_REGEX = Regex("^[a-zA-Z0-9._:\\[\\]-]+$")
    private val SENSITIVE_HEADER_KEYS = setOf(
        "authorization",
        "proxy-authorization",
        "x-api-key",
        "api-key",
        "x-auth-token",
        "cookie",
        "set-cookie",
    )

    fun validateServerDraft(draft: RemoteServerDraft): RemoteServerValidationResult {
        val errors = LinkedHashMap<String, String>()

        if (draft.name.trim().isEmpty()) {
            errors["name"] = "Server name is required."
        }

        if (draft.protocolMode.supportsSsh) {
            val host = draft.host.trim()
            if (host.isEmpty()) {
                errors["host"] = "SSH hostname or IP address is required."
            } else if (!HOST_REGEX.matches(host) || host.contains("..")) {
                errors["host"] = "Enter a valid hostname or IP address without schemes or spaces."
            }

            val port = draft.sshPortText.trim().toIntOrNull()
            if (port == null || port !in 1..65535) {
                errors["sshPort"] = "Port must be between 1 and 65535."
            }

            if (draft.username.trim().isEmpty()) {
                errors["username"] = "SSH username is required."
            }

            if (!draft.keepExistingSecret) {
                when (draft.authMethod) {
                    RemoteAuthMethod.SSH_KEY -> {
                        if (draft.privateKeyPemInput.trim().isEmpty()) {
                            errors["secret"] = "Generate or paste/import an SSH private key."
                        } else if (!draft.privateKeyPemInput.contains("PRIVATE KEY")) {
                            errors["secret"] = "Private key must be in PEM or OpenSSH format."
                        }
                    }
                    RemoteAuthMethod.PASSWORD -> {
                        if (draft.passwordInput.isEmpty()) {
                            errors["secret"] = "Password is required for password authentication."
                        }
                    }
                    else -> Unit
                }
            }
        }

        if (draft.protocolMode.supportsHttps) {
            val rawUrl = draft.httpsBaseUrl.trim()
            if (rawUrl.isEmpty()) {
                errors["httpsBaseUrl"] = "Base URL is required for HTTPS mode."
            } else {
                val urlError = validateBaseUrl(rawUrl, allowCleartextHttp = draft.allowCleartextHttp)
                if (urlError != null) {
                    errors["httpsBaseUrl"] = urlError
                }
            }

            if (!draft.keepExistingSecret && draft.protocolMode == RemoteProtocolMode.HTTPS) {
                when (draft.authMethod) {
                    RemoteAuthMethod.BEARER_TOKEN -> {
                        if (draft.bearerTokenInput.trim().isEmpty()) {
                            errors["secret"] = "Bearer token is required."
                        }
                    }
                    RemoteAuthMethod.BASIC_AUTH -> {
                        if (draft.username.trim().isEmpty()) {
                            errors["username"] = "Username is required for Basic Auth."
                        }
                        if (draft.basicPasswordInput.isEmpty()) {
                            errors["secret"] = "Password is required for Basic Auth."
                        }
                    }
                    else -> Unit
                }
            }
        }

        return RemoteServerValidationResult(isValid = errors.isEmpty(), errors = errors)
    }

    fun validateBaseUrl(rawUrl: String, allowCleartextHttp: Boolean): String? {
        return try {
            val uri = URI(rawUrl.trim())
            val scheme = uri.scheme?.lowercase() ?: return "URL must start with https://"
            if (scheme != "https" && scheme != "http") {
                return "Only https:// (or opt-in LAN http://) URLs are allowed."
            }
            if (scheme == "http" && !allowCleartextHttp) {
                return "Cleartext http:// is blocked by default. Use https:// or enable the LAN override."
            }
            if (uri.host.isNullOrBlank()) {
                return "URL must include a valid host."
            }
            if (uri.userInfo != null) {
                return "Do not embed credentials inside the URL. Use the Auth section instead."
            }
            null
        } catch (_: Exception) {
            "Enter a valid URL (for example, https://api.example.com)."
        }
    }

    fun buildHttpsUrl(baseUrl: String, relativePath: String, allowCleartextHttp: Boolean): String? {
        if (validateBaseUrl(baseUrl, allowCleartextHttp) != null) return null
        val trimmedBase = baseUrl.trim().trimEnd('/')
        val trimmedRel = relativePath.trim()
        if (trimmedRel.isEmpty()) return trimmedBase
        if (trimmedRel.startsWith("http://", ignoreCase = true) || trimmedRel.startsWith("https://", ignoreCase = true)) {
            return if (validateBaseUrl(trimmedRel, allowCleartextHttp) == null) trimmedRel else null
        }
        val normalizedRel = if (trimmedRel.startsWith("/")) trimmedRel else "/$trimmedRel"
        return "$trimmedBase$normalizedRel"
    }

    fun sanitizeRemotePath(rawPath: String): String {
        val cleaned = rawPath.trim().replace('\\', '/')
        if (cleaned.isEmpty() || cleaned == "/") return "/"
        val isAbsolute = cleaned.startsWith("/")
        val segments = ArrayDeque<String>()
        for (part in cleaned.split('/')) {
            when {
                part.isEmpty() || part == "." -> continue
                part == ".." -> if (segments.isNotEmpty()) segments.removeLast()
                else -> segments.addLast(part)
            }
        }
        return if (isAbsolute) {
            if (segments.isEmpty()) "/" else "/" + segments.joinToString("/")
        } else {
            segments.joinToString("/").ifEmpty { "/" }
        }
    }

    fun joinRemotePath(basePath: String, childName: String): String {
        val safeChild = childName.trim().replace('\\', '/').trim('/').split('/').lastOrNull {
            it.isNotEmpty() && it != "." && it != ".."
        } ?: return sanitizeRemotePath(basePath)
        val safeBase = sanitizeRemotePath(basePath)
        return if (safeBase == "/") "/$safeChild" else "${safeBase.trimEnd('/')}/$safeChild"
    }

    fun parentRemotePath(path: String): String {
        val safe = sanitizeRemotePath(path)
        if (safe == "/") return "/"
        val idx = safe.lastIndexOf('/')
        return if (idx <= 0) "/" else safe.substring(0, idx)
    }

    fun sanitizeDownloadFilename(rawName: String): String {
        val base = rawName.trim()
            .replace('\\', '/')
            .substringAfterLast('/')
            .replace(Regex("[\\u0000-\\u001F:*?\"<>|]"), "_")
            .trim()
        val safe = if (base == "." || base == ".." || base.isEmpty()) {
            "remote_file_${System.currentTimeMillis()}"
        } else {
            base
        }
        return safe.take(180)
    }

    fun hostPortKey(host: String, port: Int): String = "${host.trim().lowercase()}:$port"

    fun formatSha256Fingerprint(publicKeyBytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(publicKeyBytes)
        val encoded = Base64.toBase64String(digest).trimEnd('=')
        return "SHA256:$encoded"
    }

    fun evaluateTofuStatus(
        pinned: TrustedHostKeyEntity?,
        incomingFingerprintSha256: String,
    ): TofuStatus {
        return when {
            pinned == null -> TofuStatus.NEW_HOST
            pinned.fingerprintSha256 == incomingFingerprintSha256 -> TofuStatus.MATCH
            else -> TofuStatus.MISMATCH
        }
    }

    fun redactSensitiveHeaders(headers: Map<String, String>): Map<String, String> {
        return headers.mapValues { (key, value) ->
            if (key.lowercase() in SENSITIVE_HEADER_KEYS) "•••••••• (redacted)" else value
        }
    }

    fun redactSecretsInText(text: String, secretsToMask: List<String>): String {
        var result = text
        secretsToMask.filter { it.length >= 4 }.forEach { secret ->
            result = result.replace(secret, "[REDACTED]")
        }
        return result
    }

    fun formatPermissions(isDir: Boolean, octalPermissions: Int): String {
        val p = octalPermissions and 0b111_111_111
        val flags = charArrayOf(
            if (isDir) 'd' else '-',
            if ((p and 0b100_000_000) != 0) 'r' else '-',
            if ((p and 0b010_000_000) != 0) 'w' else '-',
            if ((p and 0b001_000_000) != 0) 'x' else '-',
            if ((p and 0b000_100_000) != 0) 'r' else '-',
            if ((p and 0b000_010_000) != 0) 'w' else '-',
            if ((p and 0b000_001_000) != 0) 'x' else '-',
            if ((p and 0b000_000_100) != 0) 'r' else '-',
            if ((p and 0b000_000_010) != 0) 'w' else '-',
            if ((p and 0b000_000_001) != 0) 'x' else '-',
        )
        return String(flags)
    }

    fun parseSimpleHeadersJson(raw: String): Map<String, String> {
        if (raw.isBlank() || raw.trim() == "{}") return emptyMap()
        return try {
            val obj = org.json.JSONObject(raw)
            val map = LinkedHashMap<String, String>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next().trim()
                if (key.isNotEmpty()) {
                    map[key] = obj.optString(key, "")
                }
            }
            map
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun encodeSimpleHeadersJson(headers: Map<String, String>): String {
        val obj = org.json.JSONObject()
        headers.forEach { (k, v) ->
            if (k.isNotBlank()) obj.put(k.trim(), v)
        }
        return obj.toString()
    }
}
