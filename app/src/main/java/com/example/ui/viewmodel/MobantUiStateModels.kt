package com.example.ui.viewmodel

import android.net.Uri
import com.example.core.miniapp.ArtifactKind
import com.example.core.miniapp.MiniAppId
import com.example.core.profile.UserProfileState
import com.example.data.image.BatchEditProgress
import com.example.data.local.HandoffEventEntity
import com.example.data.local.PinnedFolderEntity
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.storage.SafEntry
import com.example.data.storage.WorkspaceStorageEngine
import com.example.ui.editor.BatchOperationsUiState
import com.example.ui.files.ArchiveUiState
import com.example.ui.files.SafFilesUiState
import com.example.ui.mcp.McpServersUiState
import com.example.ui.papihost.PapiHostHubUiState
import com.example.ui.remote.RemoteServersUiState
import com.example.ui.updater.UpdaterUiState

enum class FileSourceMode {
    WORKSPACE,
    SAF_TREE,
}

enum class ArtifactFilter(val label: String) {
    ALL("All"),
    PHOTOS("Photos"),
    VIDEOS("Videos"),
    QR("QR Scans"),
    DOCS("Docs"),
}

data class QrDetectionState(
    val rawValue: String,
    val payloadType: String,
    val detectedAtMs: Long,
)

data class MobantUiState(
    val currentMiniApp: MiniAppId = MiniAppId.HUB,
    val workspaceFolders: List<String> = WorkspaceStorageEngine.DEFAULT_FOLDERS,
    val activeTargetFolder: String = WorkspaceStorageEngine.FOLDER_CAPTURES,
    val selectedWorkspaceFolderFilter: String? = null,
    val artifactFilter: ArtifactFilter = ArtifactFilter.ALL,
    val searchQuery: String = "",
    val artifacts: List<WorkspaceArtifactEntity> = emptyList(),
    val filteredArtifacts: List<WorkspaceArtifactEntity> = emptyList(),
    val selectedArtifact: WorkspaceArtifactEntity? = null,
    val selectedArtifactText: String = "",
    val isEditingText: Boolean = false,
    val fileSourceMode: FileSourceMode = FileSourceMode.WORKSPACE,
    val pinnedFolders: List<PinnedFolderEntity> = emptyList(),
    val selectedSafTree: PinnedFolderEntity? = null,
    val safBreadcrumb: List<SafEntry> = emptyList(),
    val safEntries: List<SafEntry> = emptyList(),
    val selectedSafEntry: SafEntry? = null,
    val selectedSafText: String = "",
    val isSafLoading: Boolean = false,
    val recentHandoffs: List<HandoffEventEntity> = emptyList(),
    val lastCapturedArtifact: WorkspaceArtifactEntity? = null,
    val latestQrDetection: QrDetectionState? = null,
    val darkThemeOverride: Boolean? = null,
    val tutorials: TutorialUiState = TutorialUiState(),
    val updater: UpdaterUiState = UpdaterUiState(),
    val isUnzipping: Boolean = false,
    val unzipStatusLabel: String = "",
    val imageCacheBustToken: Long = 0L,
    val editedRecipeKeys: Set<String> = emptySet(),
    val archivePasswordRequest: ArchivePasswordRequest? = null,
    val isBatchProcessing: Boolean = false,
    val batchProgress: BatchEditProgress? = null,
    val profile: UserProfileState = UserProfileState(),
    val remoteServers: RemoteServersUiState = RemoteServersUiState(),
    val mcpServers: McpServersUiState = McpServersUiState(),
    val papiHostHub: PapiHostHubUiState = PapiHostHubUiState(),
)

sealed interface ArchivePasswordTarget {
    data class WorkspaceToWorkspace(val artifact: WorkspaceArtifactEntity) : ArchivePasswordTarget
    data class WorkspaceToSaf(val artifact: WorkspaceArtifactEntity, val destinationTreeUri: Uri) : ArchivePasswordTarget
    data class UriToSaf(val zipUri: Uri, val archiveName: String, val destinationTreeUri: Uri) : ArchivePasswordTarget
    data class UriToWorkspace(val zipUri: Uri, val archiveName: String, val targetFolderName: String) : ArchivePasswordTarget
}

data class ArchivePasswordRequest(
    val archiveName: String,
    val target: ArchivePasswordTarget,
    val errorMessage: String? = null,
)

sealed interface UiMessage {
    data class Snackbar(
        val text: String,
        val actionLabel: String? = null,
        val targetArtifactId: Long? = null,
        val targetFolder: String? = null,
        val targetMiniApp: MiniAppId? = null,
        val onAction: (() -> Unit)? = null,
    ) : UiMessage
}

internal data class ShellSnapshot(
    val currentMiniApp: MiniAppId,
    val darkThemeOverride: Boolean?,
    val profile: UserProfileState,
    val lastCapturedArtifact: WorkspaceArtifactEntity?,
    val latestQrDetection: QrDetectionState?,
    val recentHandoffs: List<HandoffEventEntity>,
)

internal data class WorkspaceFilterSnapshot(
    val workspaceFolders: List<String>,
    val activeTargetFolder: String,
    val selectedFolderFilter: String?,
    val artifactFilter: ArtifactFilter,
    val searchQuery: String,
)

internal data class WorkspaceSelectionSnapshot(
    val artifacts: List<WorkspaceArtifactEntity>,
    val selectedArtifactId: Long?,
    val selectedArtifactText: String,
    val isEditingText: Boolean,
    val fileSourceMode: FileSourceMode,
)

internal data class WorkspaceSnapshot(
    val filter: WorkspaceFilterSnapshot,
    val selection: WorkspaceSelectionSnapshot,
    val editedRecipeKeys: Set<String>,
)

internal data class OperationsSnapshot(
    val archive: ArchiveUiState,
    val batch: BatchOperationsUiState,
    val imageCacheBustToken: Long,
)

internal data class FeatureStatesSnapshot(
    val tutorials: TutorialUiState,
    val updater: UpdaterUiState,
    val remoteServers: RemoteServersUiState,
    val mcpServers: McpServersUiState,
    val papiHostHub: PapiHostHubUiState,
)

internal fun composeMobantUiState(
    shell: ShellSnapshot,
    ws: WorkspaceSnapshot,
    saf: SafFilesUiState,
    ops: OperationsSnapshot,
    features: FeatureStatesSnapshot,
): MobantUiState {
    val folderFilter = ws.filter.selectedFolderFilter
    val filter = ws.filter.artifactFilter
    val query = ws.filter.searchQuery
    val allArtifacts = ws.selection.artifacts

    val filtered = allArtifacts.filter { item ->
        val matchesFolder = folderFilter == null || item.folderName == folderFilter
        val matchesKind = when (filter) {
            ArtifactFilter.ALL -> true
            ArtifactFilter.PHOTOS -> item.kind == ArtifactKind.PHOTO.name
            ArtifactFilter.VIDEOS -> item.kind == ArtifactKind.VIDEO.name
            ArtifactFilter.QR -> item.kind == ArtifactKind.QR_ARTIFACT.name
            ArtifactFilter.DOCS -> item.kind == ArtifactKind.DOCUMENT.name || item.kind == ArtifactKind.OTHER.name
        }
        val matchesQuery = query.isBlank() ||
            item.name.contains(query, ignoreCase = true) ||
            item.metadataSummary.contains(query, ignoreCase = true) ||
            item.tags.contains(query, ignoreCase = true)
        matchesFolder && matchesKind && matchesQuery
    }

    val selected = allArtifacts.firstOrNull { it.id == ws.selection.selectedArtifactId } ?: filtered.firstOrNull()

    return MobantUiState(
        currentMiniApp = shell.currentMiniApp,
        workspaceFolders = ws.filter.workspaceFolders,
        activeTargetFolder = ws.filter.activeTargetFolder,
        selectedWorkspaceFolderFilter = folderFilter,
        artifactFilter = filter,
        searchQuery = query,
        artifacts = allArtifacts,
        filteredArtifacts = filtered,
        selectedArtifact = selected,
        selectedArtifactText = ws.selection.selectedArtifactText,
        isEditingText = ws.selection.isEditingText,
        fileSourceMode = ws.selection.fileSourceMode,
        pinnedFolders = saf.pinnedFolders,
        selectedSafTree = saf.selectedSafTree,
        safBreadcrumb = saf.safBreadcrumb,
        safEntries = saf.safEntries,
        selectedSafEntry = saf.selectedSafEntry,
        selectedSafText = saf.selectedSafText,
        isSafLoading = saf.isSafLoading,
        recentHandoffs = shell.recentHandoffs,
        lastCapturedArtifact = shell.lastCapturedArtifact,
        latestQrDetection = shell.latestQrDetection,
        darkThemeOverride = shell.darkThemeOverride,
        tutorials = features.tutorials,
        updater = features.updater,
        isUnzipping = ops.archive.isUnzipping,
        unzipStatusLabel = ops.archive.statusLabel,
        imageCacheBustToken = ops.imageCacheBustToken,
        editedRecipeKeys = ws.editedRecipeKeys,
        archivePasswordRequest = ops.archive.passwordRequest,
        isBatchProcessing = ops.batch.isBatchProcessing,
        batchProgress = ops.batch.progress,
        profile = shell.profile,
        remoteServers = features.remoteServers,
        mcpServers = features.mcpServers,
        papiHostHub = features.papiHostHub,
    )
}
