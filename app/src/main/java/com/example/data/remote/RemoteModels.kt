package com.example.data.remote

import androidx.compose.runtime.Immutable

enum class RemoteProtocolMode(val label: String) {
    SSH_SFTP("SSH / SFTP"),
    HTTPS("HTTPS"),
    COMBINED("SSH + HTTPS");

    val supportsSsh: Boolean get() = this == SSH_SFTP || this == COMBINED
    val supportsHttps: Boolean get() = this == HTTPS || this == COMBINED

    companion object {
        fun fromStored(raw: String): RemoteProtocolMode =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: COMBINED
    }
}

enum class RemoteAuthMethod(val label: String) {
    SSH_KEY("SSH Key (Ed25519 / RSA)"),
    PASSWORD("Password"),
    BEARER_TOKEN("Bearer Token"),
    BASIC_AUTH("Basic Auth"),
    NONE("No Auth");

    companion object {
        fun fromStored(raw: String): RemoteAuthMethod =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: SSH_KEY
    }
}

enum class RemoteHttpsMethod(val label: String) {
    GET("GET"),
    POST("POST"),
    PUT("PUT"),
    HEAD("HEAD");

    val acceptsBody: Boolean get() = this == POST || this == PUT

    companion object {
        fun fromStored(raw: String): RemoteHttpsMethod =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: GET
    }
}

enum class TofuStatus {
    NEW_HOST,
    MATCH,
    MISMATCH,
}

@Immutable
data class RemoteHostKeyInfo(
    val hostPortKey: String,
    val host: String,
    val port: Int,
    val algorithm: String,
    val fingerprintSha256: String,
    val publicKeyBase64: String,
)

@Immutable
data class TofuPromptState(
    val serverId: Long,
    val serverName: String,
    val status: TofuStatus,
    val incoming: RemoteHostKeyInfo,
    val pinnedFingerprint: String? = null,
    val pinnedAlgorithm: String? = null,
)

@Immutable
data class RemoteSecretPayload(
    val password: String = "",
    val privateKeyPem: String = "",
    val keyPassphrase: String = "",
    val bearerToken: String = "",
    val basicPassword: String = "",
) {
    fun hasAnySecret(): Boolean =
        password.isNotEmpty() ||
            privateKeyPem.isNotEmpty() ||
            keyPassphrase.isNotEmpty() ||
            bearerToken.isNotEmpty() ||
            basicPassword.isNotEmpty()

    fun summaryBadge(): String = when {
        privateKeyPem.isNotBlank() && keyPassphrase.isNotBlank() -> "SSH Key + Passphrase"
        privateKeyPem.isNotBlank() -> "SSH Key Stored"
        password.isNotBlank() -> "Password Stored"
        bearerToken.isNotBlank() -> "Token Stored"
        basicPassword.isNotBlank() -> "Basic Auth Stored"
        else -> "No Secret Saved"
    }
}

@Immutable
data class RemoteFileEntry(
    val name: String,
    val fullPath: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val modifiedAtEpochMs: Long,
    val permissionsString: String,
)

@Immutable
data class SshExecutionResult(
    val command: String,
    val exitStatus: Int,
    val stdout: String,
    val stderr: String,
    val durationMs: Long,
    val truncated: Boolean,
)

@Immutable
data class HttpsResponseResult(
    val method: String,
    val url: String,
    val statusCode: Int,
    val statusMessage: String,
    val durationMs: Long,
    val headers: Map<String, String>,
    val body: String,
    val truncated: Boolean,
    val isSuccess: Boolean,
)

@Immutable
data class RemoteTransferProgress(
    val label: String,
    val fileName: String,
    val bytesTransferred: Long,
    val totalBytes: Long,
    val isUpload: Boolean,
) {
    val fraction: Float
        get() = if (totalBytes > 0L) (bytesTransferred.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

@Immutable
data class GeneratedKeyPair(
    val algorithm: String,
    val privateKeyPem: String,
    val openSshPublicKey: String,
    val fingerprintSha256: String,
)

@Immutable
data class RemoteServerDraft(
    val existingId: Long? = null,
    val existingSecretAlias: String = "",
    val name: String = "",
    val host: String = "",
    val sshPortText: String = "22",
    val protocolMode: RemoteProtocolMode = RemoteProtocolMode.COMBINED,
    val username: String = "",
    val authMethod: RemoteAuthMethod = RemoteAuthMethod.SSH_KEY,
    val baseRemotePath: String = "/",
    val httpsBaseUrl: String = "",
    val allowCleartextHttp: Boolean = false,
    val requireBiometric: Boolean = true,
    val isPinned: Boolean = false,
    val passwordInput: String = "",
    val privateKeyPemInput: String = "",
    val keyPassphraseInput: String = "",
    val bearerTokenInput: String = "",
    val basicPasswordInput: String = "",
    val keepExistingSecret: Boolean = false,
)

@Immutable
data class RemoteServerValidationResult(
    val isValid: Boolean,
    val errors: Map<String, String> = emptyMap(),
)

sealed interface RemoteConnectOutcome<out T> {
    data class Success<T>(val value: T, val latencyMs: Long = 0L) : RemoteConnectOutcome<T>
    data class HostKeyPrompt(val prompt: TofuPromptState) : RemoteConnectOutcome<Nothing>
    data class Failure(val message: String, val isAuthError: Boolean = false) : RemoteConnectOutcome<Nothing>
}
