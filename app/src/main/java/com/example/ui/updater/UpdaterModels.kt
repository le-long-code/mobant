package com.example.ui.updater

import com.example.BuildConfig

data class GitHubApkAsset(
    val name: String,
    val downloadUrl: String,
    val sizeBytes: Long,
)

data class GitHubReleaseItem(
    val id: Long,
    val tagName: String,
    val title: String,
    val body: String,
    val publishedAt: String,
    val htmlUrl: String,
    val isPrerelease: Boolean,
    val remoteVersionCode: Long?,
    val remoteVersionName: String,
    val apkAsset: GitHubApkAsset?,
)

enum class UpdateCheckStatus {
    IDLE,
    UNCONFIGURED,
    CHECKING,
    UP_TO_DATE,
    UPDATE_AVAILABLE,
    ERROR,
}

data class UpdaterUiState(
    val installedVersionCode: Long = BuildConfig.VERSION_CODE.toLong(),
    val installedVersionName: String = BuildConfig.VERSION_NAME,
    val applicationId: String = BuildConfig.APPLICATION_ID,
    val repoSlug: String = BuildConfig.DEFAULT_GITHUB_REPO,
    val autoCheckEnabled: Boolean = true,
    val status: UpdateCheckStatus = if (BuildConfig.DEFAULT_GITHUB_REPO.isBlank()) {
        UpdateCheckStatus.UNCONFIGURED
    } else {
        UpdateCheckStatus.IDLE
    },
    val statusMessage: String? = null,
    val isDownloadingApk: Boolean = false,
    val downloadProgress: Float? = null,
    val lastDownloadedArtifactId: Long? = null,
    val lastCheckedAtMs: Long? = null,
    val releases: List<GitHubReleaseItem> = emptyList(),
    val latestRelease: GitHubReleaseItem? = null,
    val selectedRelease: GitHubReleaseItem? = null,
) {
    val updateAvailable: Boolean
        get() = status == UpdateCheckStatus.UPDATE_AVAILABLE && latestRelease != null
}
