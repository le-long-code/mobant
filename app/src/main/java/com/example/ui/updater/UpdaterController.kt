package com.example.ui.updater

import android.app.Application
import android.content.Context
import com.example.core.miniapp.MiniAppController
import com.example.core.miniapp.MiniAppId
import com.example.data.repository.MobantRepository
import com.example.data.updater.AppUpdateManager
import com.example.data.updater.ReleaseFetchResult
import com.example.ui.viewmodel.UiMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class UpdaterController(
    private val application: Application,
    private val repository: MobantRepository,
    private val scope: CoroutineScope,
    private val emitMessage: (UiMessage) -> Unit,
) : MiniAppController<UpdaterUiState> {
    private val installedInfo = AppUpdateManager.readInstalledBuildInfo(application)

    private val _status = MutableStateFlow(UpdateCheckStatus.IDLE)
    private val _statusMessage = MutableStateFlow<String?>(null)
    private val _releases = MutableStateFlow<List<GitHubReleaseItem>>(emptyList())
    private val _selectedReleaseId = MutableStateFlow<Long?>(null)
    private val _isDownloadingApk = MutableStateFlow(false)
    private val _downloadProgress = MutableStateFlow<Float?>(null)
    private val _lastDownloadedArtifactId = MutableStateFlow<Long?>(null)

    private var hasNotifiedStartupUpdate = false

    private val fetchSnapshotFlow = combine(
        _status,
        _statusMessage,
        _releases,
        _selectedReleaseId,
    ) { status, message, releases, selectedId ->
        FetchSnapshot(
            status = status,
            statusMessage = message,
            releases = releases,
            selectedId = selectedId,
        )
    }

    private val downloadSnapshotFlow = combine(
        _isDownloadingApk,
        _downloadProgress,
        _lastDownloadedArtifactId,
    ) { isDownloading, progress, artifactId ->
        DownloadSnapshot(
            isDownloading = isDownloading,
            progress = progress,
            artifactId = artifactId,
        )
    }

    val stateFlow: StateFlow<UpdaterUiState> = combine(
        repository.githubRepoSlug,
        repository.autoCheckUpdates,
        repository.lastUpdateCheckAtMs,
        fetchSnapshotFlow,
        downloadSnapshotFlow,
    ) { repoSlug, autoCheck, lastCheckedAtMs, fetch, download ->
        val normalizedSlug = AppUpdateManager.normalizeRepoSlug(repoSlug)
        val latest = fetch.releases.firstOrNull()
        val selected = fetch.releases.firstOrNull { it.id == fetch.selectedId } ?: latest
        val effectiveStatus = if (normalizedSlug.isBlank() && fetch.status == UpdateCheckStatus.IDLE) {
            UpdateCheckStatus.UNCONFIGURED
        } else {
            fetch.status
        }
        UpdaterUiState(
            installedVersionCode = installedInfo.versionCode,
            installedVersionName = installedInfo.versionName,
            applicationId = installedInfo.applicationId,
            repoSlug = normalizedSlug,
            autoCheckEnabled = autoCheck,
            status = effectiveStatus,
            statusMessage = fetch.statusMessage,
            isDownloadingApk = download.isDownloading,
            downloadProgress = download.progress,
            lastDownloadedArtifactId = download.artifactId,
            lastCheckedAtMs = lastCheckedAtMs,
            releases = fetch.releases,
            latestRelease = latest,
            selectedRelease = selected,
        )
    }.stateIn(
        scope = scope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = UpdaterUiState(
            installedVersionCode = installedInfo.versionCode,
            installedVersionName = installedInfo.versionName,
            applicationId = installedInfo.applicationId,
        ),
    )

    override val uiState: StateFlow<UpdaterUiState> get() = stateFlow

    fun startAutoCheckIfEnabled() {
        scope.launch {
            val autoEnabled = repository.autoCheckUpdates.first()
            val slug = AppUpdateManager.normalizeRepoSlug(repository.githubRepoSlug.first())
            if (autoEnabled && slug.isNotBlank()) {
                checkForUpdates(silent = true)
            } else if (slug.isBlank()) {
                _status.value = UpdateCheckStatus.UNCONFIGURED
            }
        }
    }

    fun saveGithubRepo(rawInput: String) {
        val normalized = AppUpdateManager.normalizeRepoSlug(rawInput)
        if (normalized.isBlank()) {
            _status.value = UpdateCheckStatus.ERROR
            _statusMessage.value = "Invalid repository format. Use owner/repo or a https://github.com/owner/repo URL."
            emitMessage(UiMessage.Snackbar("Enter a valid GitHub repo (owner/repo)"))
            return
        }
        scope.launch {
            repository.setGithubRepoSlug(normalized)
            emitMessage(UiMessage.Snackbar("Saved GitHub repo: $normalized"))
            checkForUpdates(silent = false)
        }
    }

    fun setAutoCheckUpdates(enabled: Boolean) {
        scope.launch {
            repository.setAutoCheckUpdates(enabled)
        }
    }

    fun selectRelease(release: GitHubReleaseItem) {
        _selectedReleaseId.value = release.id
    }

    fun checkForUpdates(silent: Boolean = false) {
        if (_status.value == UpdateCheckStatus.CHECKING) return
        scope.launch {
            val slug = AppUpdateManager.normalizeRepoSlug(repository.githubRepoSlug.first())
            if (slug.isBlank()) {
                _status.value = UpdateCheckStatus.UNCONFIGURED
                _statusMessage.value = "Enter your GitHub repository (owner/repo) to check for MOBANT releases."
                if (!silent) {
                    emitMessage(UiMessage.Snackbar("Configure your GitHub repository first"))
                }
                return@launch
            }

            _status.value = UpdateCheckStatus.CHECKING
            _statusMessage.value = "Checking GitHub Releases for $slug..."

            when (val result = AppUpdateManager.fetchReleases(slug)) {
                is ReleaseFetchResult.Success -> {
                    val now = System.currentTimeMillis()
                    repository.setLastUpdateCheckAtMs(now)
                    _releases.value = result.releases
                    val latest = result.releases.firstOrNull()
                    if (latest == null) {
                        _status.value = UpdateCheckStatus.UP_TO_DATE
                        _statusMessage.value = "No published GitHub Releases found yet for $slug."
                        if (!silent) {
                            emitMessage(UiMessage.Snackbar("No GitHub Releases published yet"))
                        }
                    } else {
                        _selectedReleaseId.value = latest.id
                        val isNewer = AppUpdateManager.isRemoteNewer(
                            remote = latest,
                            installedVersionCode = installedInfo.versionCode,
                            installedVersionName = installedInfo.versionName,
                        )
                        if (isNewer) {
                            _status.value = UpdateCheckStatus.UPDATE_AVAILABLE
                            val buildLabel = latest.remoteVersionCode?.let { "build $it" } ?: latest.tagName
                            _statusMessage.value = "New version ${latest.remoteVersionName} ($buildLabel) is ready to install."
                            if (!silent || !hasNotifiedStartupUpdate) {
                                hasNotifiedStartupUpdate = true
                                emitMessage(
                                    UiMessage.Snackbar(
                                        text = "MOBANT update available: v${latest.remoteVersionName}",
                                        actionLabel = "Review",
                                        targetMiniApp = MiniAppId.UPDATES,
                                    ),
                                )
                            }
                        } else {
                            _status.value = UpdateCheckStatus.UP_TO_DATE
                            _statusMessage.value = "You are on the latest build (v${installedInfo.versionName}, build ${installedInfo.versionCode})."
                            if (!silent) {
                                emitMessage(UiMessage.Snackbar("MOBANT is up to date"))
                            }
                        }
                    }
                }

                is ReleaseFetchResult.Failure -> {
                    _status.value = UpdateCheckStatus.ERROR
                    _statusMessage.value = result.message
                    if (!silent) {
                        emitMessage(UiMessage.Snackbar(result.message))
                    }
                }
            }
        }
    }

    fun launchDirectApkUpgrade(context: Context, release: GitHubReleaseItem) {
        scope.launch {
            val slug = AppUpdateManager.normalizeRepoSlug(repository.githubRepoSlug.first())
            val targetUrl = release.apkAsset?.downloadUrl
                ?: release.htmlUrl.takeIf { it.isNotBlank() }
                ?: AppUpdateManager.directLatestApkUrl(slug)
                ?: return@launch

            val opened = AppUpdateManager.openExternalUrl(context, targetUrl)
            repository.recordHandoff(
                fromMiniApp = "Updates",
                toMiniApp = "Browser Installer",
                actionLabel = if (release.apkAsset != null) "Download ${release.apkAsset.name}" else "Open release",
                artifactName = release.tagName,
            )
            if (opened) {
                emitMessage(
                    UiMessage.Snackbar("Downloading ${release.apkAsset?.name ?: "release"} in browser — tap notification to update"),
                )
            } else {
                emitMessage(UiMessage.Snackbar("No browser app available to open release URL"))
            }
        }
    }

    fun openReleasesInBrowser(context: Context, repoSlug: String) {
        val url = AppUpdateManager.releasesPageUrl(repoSlug)
        if (!AppUpdateManager.openExternalUrl(context, url)) {
            emitMessage(UiMessage.Snackbar("Could not open browser for $url"))
        }
    }

    fun downloadReleaseApkToWorkspace(release: GitHubReleaseItem) {
        if (_isDownloadingApk.value) return
        val asset = release.apkAsset
        if (asset == null) {
            emitMessage(UiMessage.Snackbar("No .apk asset attached to ${release.tagName}"))
            return
        }
        scope.launch {
            _isDownloadingApk.value = true
            _downloadProgress.value = 0f
            val folderName = "downloads"
            val fileName = "mobant_${release.tagName}_${asset.name}"
            val targetFile = repository.storageEngine.createTargetFile(folderName, fileName)
            val ok = AppUpdateManager.downloadApkToFile(
                downloadUrl = asset.downloadUrl,
                targetFile = targetFile,
                onProgress = { progress -> _downloadProgress.value = progress },
            )
            _isDownloadingApk.value = false
            _downloadProgress.value = null
            if (ok) {
                val artifact = repository.registerDownloadedApk(
                    file = targetFile,
                    folderName = folderName,
                    releaseTag = release.tagName,
                )
                _lastDownloadedArtifactId.value = artifact.id
                repository.recordHandoff(
                    fromMiniApp = "Updates",
                    toMiniApp = "File Manager",
                    actionLabel = "Saved release APK",
                    artifactName = artifact.name,
                )
                emitMessage(
                    UiMessage.Snackbar(
                        text = "Saved ${artifact.name} to /$folderName",
                        actionLabel = "Open in Files",
                        targetArtifactId = artifact.id,
                        targetFolder = artifact.folderName,
                    ),
                )
            } else {
                emitMessage(UiMessage.Snackbar("Download failed. Try 'Download & Install APK' via browser instead."))
            }
        }
    }

    private data class FetchSnapshot(
        val status: UpdateCheckStatus,
        val statusMessage: String?,
        val releases: List<GitHubReleaseItem>,
        val selectedId: Long?,
    )

    private data class DownloadSnapshot(
        val isDownloading: Boolean,
        val progress: Float?,
        val artifactId: Long?,
    )
}
