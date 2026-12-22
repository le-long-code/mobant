package com.example.ui.viewmodel

import com.example.core.miniapp.ArtifactKind
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.repository.MobantRepository
import com.example.data.storage.WorkspaceStorageEngine
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Owns CameraX photo/video capture registration and live QR scan state for [MobantViewModel].
 */
internal class MobantCameraCaptureDelegate(
    private val scope: CoroutineScope,
    private val repository: MobantRepository,
    private val activeTargetFolderProvider: () -> String,
    private val onOpenArtifactInFiles: (WorkspaceArtifactEntity, String) -> Unit,
    private val emitMessage: (UiMessage) -> Unit,
) {
    private val _lastCapturedArtifact = MutableStateFlow<WorkspaceArtifactEntity?>(null)
    private val _latestQrDetection = MutableStateFlow<QrDetectionState?>(null)

    val captureSnapshotFlow: Flow<Pair<WorkspaceArtifactEntity?, QrDetectionState?>> = combine(
        _lastCapturedArtifact,
        _latestQrDetection,
    ) { lastCaptured, latestQr ->
        lastCaptured to latestQr
    }

    suspend fun allocatePhotoFile(): Pair<File, String> {
        val folder = activeTargetFolderProvider()
        return repository.createPhotoTargetFile(folder) to folder
    }

    suspend fun allocateVideoFile(): Pair<File, String> {
        val folder = activeTargetFolderProvider()
        return repository.createVideoTargetFile(folder) to folder
    }

    fun onPhotoSaved(file: File, folderName: String) {
        scope.launch {
            val artifact = repository.registerCapturedMedia(
                file = file,
                folderName = folderName,
                kind = ArtifactKind.PHOTO,
                mimeType = "image/jpeg",
                summary = "CameraX photo capture in /$folderName",
                tags = "camera,photo",
            )
            _lastCapturedArtifact.value = artifact
            emitMessage(
                UiMessage.Snackbar(
                    text = "Photo saved: ${artifact.name}",
                    actionLabel = "Open in Files",
                    targetArtifactId = artifact.id,
                    targetFolder = artifact.folderName,
                ),
            )
        }
    }

    fun onVideoSaved(file: File, folderName: String, hasAudio: Boolean) {
        scope.launch {
            val artifact = repository.registerCapturedMedia(
                file = file,
                folderName = folderName,
                kind = ArtifactKind.VIDEO,
                mimeType = "video/mp4",
                summary = if (hasAudio) "CameraX video with audio" else "CameraX silent video",
                tags = "camera,video",
            )
            _lastCapturedArtifact.value = artifact
            emitMessage(
                UiMessage.Snackbar(
                    text = "Video saved: ${artifact.name}",
                    actionLabel = "Open in Files",
                    targetArtifactId = artifact.id,
                    targetFolder = artifact.folderName,
                ),
            )
        }
    }

    fun onQrDecoded(rawValue: String) {
        val now = System.currentTimeMillis()
        val existing = _latestQrDetection.value
        if (existing != null && existing.rawValue == rawValue && now - existing.detectedAtMs < 2_500L) {
            return
        }
        val payloadType = classifyQrPayload(rawValue)
        _latestQrDetection.value = QrDetectionState(
            rawValue = rawValue,
            payloadType = payloadType,
            detectedAtMs = now,
        )
    }

    fun clearQrDetection() {
        _latestQrDetection.value = null
    }

    fun saveLatestQrToWorkspace(openAfterSave: Boolean = false) {
        val detection = _latestQrDetection.value ?: return
        scope.launch {
            val targetFolder = WorkspaceStorageEngine.FOLDER_QR_SCANS
            val artifact = repository.saveQrArtifact(
                folderName = targetFolder,
                rawPayload = detection.rawValue,
                formatName = "QR_CODE",
                payloadType = detection.payloadType,
            )
            _lastCapturedArtifact.value = artifact
            if (openAfterSave) {
                onOpenArtifactInFiles(artifact, "Camera QR")
            } else {
                emitMessage(
                    UiMessage.Snackbar(
                        text = "QR artifact saved to /$targetFolder",
                        actionLabel = "Open in Files",
                        targetArtifactId = artifact.id,
                        targetFolder = artifact.folderName,
                    ),
                )
            }
        }
    }

    private fun classifyQrPayload(raw: String): String {
        val trimmed = raw.trim()
        return when {
            trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true) -> "url"
            trimmed.startsWith("{") || trimmed.startsWith("[") -> "json"
            trimmed.startsWith("WIFI:", ignoreCase = true) -> "wifi"
            trimmed.startsWith("BEGIN:VCARD", ignoreCase = true) -> "vcard"
            else -> "text"
        }
    }
}
