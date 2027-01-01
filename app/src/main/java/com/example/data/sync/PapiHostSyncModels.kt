package com.example.data.sync

import androidx.compose.runtime.Immutable

enum class SyncItemState(val label: String) {
    LOCAL_ONLY("Local"),
    SYNCED("Synced"),
    OFFLOADED_STUB("Cloud Stub"),
    PENDING_UPLOAD("Pending"),
    CONFLICT("Conflict"),
    SKIPPED_POLICY("Skipped"),
    ERROR("Error"),
}

@Immutable
data class PapiHostSyncPolicy(
    val maxFileBytes: Long = DEFAULT_MAX_FILE_BYTES,
    val defaultShareTtlSeconds: Int = DEFAULT_SHARE_TTL_SECONDS,
    val promptPiiCheckBeforeUpload: Boolean = true,
    val excludeRawVideos: Boolean = true,
    val disallowedExtensions: Set<String> = DEFAULT_DISALLOWED_EXTENSIONS,
) {
    companion object {
        const val DEFAULT_MAX_FILE_BYTES: Long = 5L * 1024L * 1024L // 5 MB default matching live mcp://quotas
        const val DEFAULT_SHARE_TTL_SECONDS: Int = 3600 // 1 hour default share TTL
        val SHARE_TTL_PRESETS_SECONDS = listOf(900, 3600, 86400) // 15m, 1h, 24h
        val DEFAULT_DISALLOWED_EXTENSIONS: Set<String> = setOf(
            "appimage", "asp", "aspx", "bash", "bat", "cjs", "class", "cmd", "com",
            "csh", "deb", "dll", "dylib", "elf", "exe", "hta", "htm", "html", "jar",
            "js", "jsp", "jsx", "ksh", "mht", "mhtml", "mjs", "msi", "phar", "php",
            "php5", "php7", "php8", "phtml", "ps1", "rpm", "scr", "sh", "shtml", "so",
            "svg", "svgz", "swf", "xhtml", "xsl", "xslt", "zsh",
        )
    }
}

@Immutable
data class PapiHostSyncEntry(
    val relativePath: String,
    val remotePath: String,
    val name: String,
    val sizeBytes: Long = 0L,
    val localSha256: String = "",
    val remoteEtag: String = "",
    val state: SyncItemState = SyncItemState.LOCAL_ONLY,
    val isOffloaded: Boolean = false,
    val lastSyncedAtEpochMs: Long = 0L,
    val shareExpiresAtIso: String? = null,
    val lastError: String? = null,
)

@Immutable
data class LocalSyncCandidate(
    val relativePath: String,
    val name: String,
    val mimeType: String,
    val sizeBytes: Long,
    val localSha256: String,
    val isLockedByActiveSession: Boolean = false,
)

enum class SyncPlanAction {
    UPLOAD,
    DOWNLOAD_STUB,
    CONFLICT,
    ALREADY_SYNCED,
    SKIP_TOO_LARGE,
    SKIP_VIDEO,
    SKIP_SECRET,
    SKIP_DISALLOWED_EXTENSION,
}

@Immutable
data class SyncPlanItem(
    val relativePath: String,
    val remotePath: String,
    val action: SyncPlanAction,
    val reason: String,
)

sealed interface OffloadEligibility {
    data object Eligible : OffloadEligibility
    data class Denied(val reason: String) : OffloadEligibility
}

@Immutable
data class PapiHostSyncMetadata(
    val lastVfsCursor: String? = null,
    val cachedRemoteEntries: List<com.example.data.papihost.PapiHostVfsEntry> = emptyList(),
    val activeShares: List<com.example.data.papihost.PapiHostActiveShare> = emptyList(),
    val schemaHashesByServerKey: Map<String, String> = emptyMap(),
)
