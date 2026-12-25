package com.example.ui.tutorials

import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.example.capture.TitleCardStyle
import com.example.capture.formatVideoTimestamp
import com.example.core.camera.FrameOutputFormat
import com.example.data.local.TutorialStepEntity
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.repository.MobantRepository
import com.example.data.repository.TutorialRepository
import com.example.ui.viewmodel.UiMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

internal class TutorialMediaImportDelegate(
    private val scope: CoroutineScope,
    private val repository: MobantRepository,
    private val tutorialRepository: TutorialRepository,
    private val onSelectedStepIdChanged: (Long) -> Unit,
    private val emitMessage: (UiMessage) -> Unit,
) {
    private val _isImporting = MutableStateFlow(false)
    val isImporting: StateFlow<Boolean> = _isImporting

    fun importTutorialScreenshots(tutorialId: Long, uris: List<Uri>) {
        if (uris.isEmpty()) return
        scope.launch {
            _isImporting.value = true
            val added = tutorialRepository.importScreenshots(tutorialId, uris)
            _isImporting.value = false
            if (added.isNotEmpty()) {
                onSelectedStepIdChanged(added.first().id)
                emitMessage(UiMessage.Snackbar("Added ${added.size} screenshot step(s)"))
            } else {
                emitMessage(UiMessage.Snackbar("Could not import selected screenshots"))
            }
        }
    }

    fun addWorkspaceArtifactToTutorial(tutorialId: Long, artifact: WorkspaceArtifactEntity) {
        scope.launch {
            val added = tutorialRepository.addWorkspacePhotoStep(tutorialId, artifact)
            if (added != null) {
                onSelectedStepIdChanged(added.id)
                repository.recordHandoff(
                    fromMiniApp = "File Manager",
                    toMiniApp = "Tutorials",
                    actionLabel = "Attach step screenshot",
                    artifactName = artifact.name,
                )
                emitMessage(UiMessage.Snackbar("Added ${artifact.name} as Step ${added.orderIndex + 1}"))
            } else {
                emitMessage(UiMessage.Snackbar("Select a photo artifact to add as a step"))
            }
        }
    }

    suspend fun saveCameraStreamFrameStep(
        tutorialId: Long,
        bitmap: Bitmap,
        note: String,
        outputFormat: FrameOutputFormat = FrameOutputFormat.PNG,
    ): TutorialStepEntity? {
        val cropped = if (com.example.capture.TutorialCaptureController.state.value.smartConfig.recursiveCropBorders) {
            com.example.capture.BorderCropFilter.cropBordersOrNull(bitmap)
        } else {
            null
        }
        val added = try {
            tutorialRepository.addCapturedFrameStep(
                tutorialId = tutorialId,
                bitmap = cropped ?: bitmap,
                captureNote = if (cropped != null) "$note • border-cropped" else note,
                sourceMiniApp = "CAMERA_STREAM",
                sourceTag = "camera_video_frame",
                metadataLabel = "CameraX live stream frame (${outputFormat.extension.uppercase()})",
                filePrefix = "cam",
                outputFormat = outputFormat,
            )
        } finally {
            if (cropped != null && !cropped.isRecycled) cropped.recycle()
        }
        if (added != null) {
            onSelectedStepIdChanged(added.id)
        }
        return added
    }

    suspend fun saveVideoFrameStep(
        tutorialId: Long,
        bitmap: Bitmap,
        timestampMs: Long,
        videoName: String,
        outputFormat: FrameOutputFormat = FrameOutputFormat.PNG,
    ): TutorialStepEntity? {
        val timestampLabel = formatVideoTimestamp(timestampMs)
        val cropped = if (com.example.capture.TutorialCaptureController.state.value.smartConfig.recursiveCropBorders) {
            com.example.capture.BorderCropFilter.cropBordersOrNull(bitmap)
        } else {
            null
        }
        val added = try {
            val baseNote = "Extracted from $videoName at $timestampLabel"
            tutorialRepository.addCapturedFrameStep(
                tutorialId = tutorialId,
                bitmap = cropped ?: bitmap,
                captureNote = if (cropped != null) "$baseNote • border-cropped" else baseNote,
                sourceMiniApp = "VIDEO_FRAME",
                sourceTag = "video_frame",
                metadataLabel = "Video frame ($timestampLabel, ${outputFormat.extension.uppercase()})",
                filePrefix = "vframe",
                outputFormat = outputFormat,
            )
        } finally {
            if (cropped != null && !cropped.isRecycled) cropped.recycle()
        }
        if (added != null) {
            onSelectedStepIdChanged(added.id)
        }
        return added
    }

    fun recordInputSourceHandoff(sourceLabel: String, actionLabel: String, artifactName: String) {
        scope.launch {
            repository.recordHandoff(
                fromMiniApp = sourceLabel,
                toMiniApp = "Tutorials",
                actionLabel = actionLabel,
                artifactName = artifactName,
            )
        }
    }

    fun importTutorialSafImages(tutorialId: Long, uris: List<Uri>) {
        if (uris.isEmpty()) return
        scope.launch {
            _isImporting.value = true
            val added = tutorialRepository.importScreenshots(
                tutorialId = tutorialId,
                uris = uris,
                sourceMiniApp = "SAF_IMPORT",
                sourceTag = "saf_document",
                sourceSummaryLabel = "SAF document import",
            )
            _isImporting.value = false
            if (added.isNotEmpty()) {
                onSelectedStepIdChanged(added.first().id)
                repository.recordHandoff(
                    fromMiniApp = "SAF Files",
                    toMiniApp = "Tutorials",
                    actionLabel = "Import ${added.size} image(s)",
                    artifactName = "${added.size} file(s)",
                )
                emitMessage(UiMessage.Snackbar("Imported ${added.size} step(s) from Documents"))
            } else {
                emitMessage(UiMessage.Snackbar("No supported images found in selection"))
            }
        }
    }

    fun pasteClipboardImageIntoTutorial(context: Context, tutorialId: Long) {
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        val clip = clipboard?.primaryClip
        if (clip == null || clip.itemCount == 0) {
            emitMessage(UiMessage.Snackbar("Clipboard is empty. Copy an image first."))
            return
        }
        val imageUris = mutableListOf<Uri>()
        val resolver = context.contentResolver
        for (i in 0 until clip.itemCount) {
            val uri = clip.getItemAt(i).uri ?: continue
            val mime = resolver.getType(uri).orEmpty()
            if (mime.startsWith("image/") || uri.toString().lowercase().let {
                    it.endsWith(".png") || it.endsWith(".jpg") || it.endsWith(".jpeg") || it.endsWith(".webp")
                }
            ) {
                imageUris.add(uri)
            }
        }
        if (imageUris.isEmpty()) {
            emitMessage(UiMessage.Snackbar("No image found on clipboard. Copy a screenshot or image."))
            return
        }
        scope.launch {
            _isImporting.value = true
            val added = tutorialRepository.importScreenshots(
                tutorialId = tutorialId,
                uris = imageUris,
                sourceMiniApp = "CLIPBOARD",
                sourceTag = "clipboard_image",
                sourceSummaryLabel = "Clipboard pasted image",
            )
            _isImporting.value = false
            if (added.isNotEmpty()) {
                onSelectedStepIdChanged(added.first().id)
                repository.recordHandoff(
                    fromMiniApp = "Clipboard",
                    toMiniApp = "Tutorials",
                    actionLabel = "Paste ${added.size} image(s)",
                    artifactName = "${added.size} clipboard item(s)",
                )
                emitMessage(UiMessage.Snackbar("Pasted ${added.size} image step(s) from clipboard"))
            } else {
                emitMessage(UiMessage.Snackbar("Unable to read image from clipboard"))
            }
        }
    }

    fun addTitleCardToTutorial(
        tutorialId: Long,
        headline: String,
        body: String,
        badgeLabel: String,
        style: TitleCardStyle,
        outlineLevel: Int = 0,
        isDivider: Boolean = false,
    ) {
        scope.launch {
            _isImporting.value = true
            val added = tutorialRepository.addTitleCardStep(
                tutorialId = tutorialId,
                headline = headline,
                body = body,
                badgeLabel = badgeLabel,
                style = style,
                outlineLevel = outlineLevel,
                isDivider = isDivider,
            )
            _isImporting.value = false
            if (added != null) {
                onSelectedStepIdChanged(added.id)
                repository.recordHandoff(
                    fromMiniApp = "Title Card",
                    toMiniApp = "Tutorials",
                    actionLabel = "Create section card",
                    artifactName = added.stepTitle,
                )
                emitMessage(UiMessage.Snackbar("Added card: ${added.stepTitle}"))
            } else {
                emitMessage(UiMessage.Snackbar("Could not render section card"))
            }
        }
    }
}
