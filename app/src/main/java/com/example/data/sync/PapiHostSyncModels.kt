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
) {
    companion object {
        const val DEFAULT_MAX_FILE_BYTES: Long = 20L * 1024L * 1024L // 20 MB smart cap for workspace.zip
        const val DEFAULT_SHARE_TTL_SECONDS: Int = 3600 // 1 hour default share TTL
        val SHARE_TTL_PRESETS_SECONDS = listOf(900, 3600, 86400) // 15m, 1h, 24h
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
