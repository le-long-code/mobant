package com.example.ui.editor

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.core.miniapp.ArtifactKind
import com.example.data.image.ImageEditRecipeCodec
import com.example.data.image.ImageEditorSource
import com.example.data.image.ImageProcessingEngine
import com.example.data.local.ImageEditRecipeEntity
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.repository.MobantRepository
import com.example.data.storage.WorkspaceStorageEngine
import com.example.ui.viewmodel.UiMessage
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Internal delegate owning recipe persistence, workspace save/overwrite, SAF export,
 * sharing, and incoming temp-bitmap handoff for [ImageEditorController].
 */
internal class ImageEditorExportDelegate(
    private val application: Application,
    private val repository: MobantRepository,
    private val scope: CoroutineScope,
    private val stateFlow: MutableStateFlow<ImageEditorUiState>,
    private val emitMessage: (UiMessage) -> Unit,
    private val reopenSource: (source: ImageEditorSource, fromMiniApp: String, restoreSavedRecipe: Boolean) -> Unit,
) {
    private var autoSaveRecipeJob: Job? = null

    fun cancelAutoSave() {
        autoSaveRecipeJob?.cancel()
    }

    fun scheduleAutoSaveRecipe() {
        val state = stateFlow.value
        val source = state.source ?: return
        autoSaveRecipeJob?.cancel()
        autoSaveRecipeJob = scope.launch {
            delay(700L)
            persistRecipeNow(source, stateFlow.value)
        }
    }

    fun saveRecipeOnly(showSnackbar: Boolean = true) {
        val state = stateFlow.value
        val source = state.source ?: return
        scope.launch {
            persistRecipeNow(source, state)
            if (showSnackbar) {
                emitMessage(UiMessage.Snackbar("Saved non-destructive recipe for ${source.displayName}"))
            }
        }
    }

    fun clearSavedRecipe(showSnackbar: Boolean = true) {
        val source = stateFlow.value.source ?: return
        autoSaveRecipeJob?.cancel()
        scope.launch {
            repository.deleteImageEditRecipe(ImageEditorController.sourceKeyFor(source))
            stateFlow.update { it.copy(hasSavedRecipe = false, recipeSavedAtEpochMs = null) }
            if (showSnackbar) {
                emitMessage(UiMessage.Snackbar("Cleared saved recipe for ${source.displayName}"))
            }
        }
    }

    fun saveAsNewWorkspaceCopy(
        targetFolder: String = WorkspaceStorageEngine.FOLDER_CAPTURES,
        onSaved: ((WorkspaceArtifactEntity) -> Unit)? = null,
    ) {
        val state = stateFlow.value
        val source = state.source ?: return
        scope.launch {
            stateFlow.update { it.copy(isSaving = true) }
            val result = runCatching {
                val bytes = renderExportBytes(source, state)
                val baseName = source.displayName.substringBeforeLast('.', source.displayName)
                    .replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
                    .take(36)
                    .ifEmpty { "edited" }
                val outName = "${baseName}_edited.${state.exportFormat.extension}"
                val file = withContext(Dispatchers.IO) {
                    val target = repository.storageEngine.createTargetFile(targetFolder, outName)
                    target.writeBytes(bytes)
                    target
                }
                val artifact = repository.registerCapturedMedia(
                    file = file,
                    folderName = targetFolder,
                    kind = ArtifactKind.PHOTO,
                    mimeType = state.exportFormat.mimeType,
                    summary = "Edited in Image Editor from ${source.displayName}",
                    tags = "edited,image_editor",
                )
                repository.recordHandoff(
                    fromMiniApp = "Image Editor",
                    toMiniApp = "File Manager",
                    actionLabel = "Save edited image",
                    artifactName = artifact.name,
                )
                artifact
            }
            stateFlow.update { it.copy(isSaving = false) }
            result.onSuccess { artifact ->
                onSaved?.invoke(artifact)
                emitMessage(
                    UiMessage.Snackbar(
                        text = "Saved ${artifact.name} to /$targetFolder",
                        actionLabel = "Open in Files",
                        targetArtifactId = artifact.id,
                        targetFolder = artifact.folderName,
                    ),
                )
            }.onFailure { err ->
                emitMessage(UiMessage.Snackbar("Save failed: ${err.message ?: "error"}"))
            }
        }
    }

    fun overwriteSource(onComplete: (() -> Unit)? = null) {
        val state = stateFlow.value
        val source = state.source ?: return
        if (!source.canOverwrite) {
            saveAsNewWorkspaceCopy()
            return
        }
        scope.launch {
            stateFlow.update { it.copy(isSaving = true) }
            val outcome = runCatching {
                val bytes = renderExportBytes(source, state)
                withContext(Dispatchers.IO) {
                    when (source) {
                        is ImageEditorSource.WorkspaceArtifact -> {
                            source.file.writeBytes(bytes)
                            repository.updateArtifactSizeAndTimestamp(source.artifact, source.file.length())
                            repository.recordHandoff(
                                fromMiniApp = "Image Editor",
                                toMiniApp = "File Manager",
                                actionLabel = "Update image in place",
                                artifactName = source.artifact.name,
                            )
                        }
                        is ImageEditorSource.TutorialStep -> {
                            source.file.writeBytes(bytes)
                            source.step.artifactId?.let { artId ->
                                repository.updateArtifactSizeById(artId, source.file.length())
                            }
                            repository.recordHandoff(
                                fromMiniApp = "Image Editor",
                                toMiniApp = "Tutorials",
                                actionLabel = "Update step screenshot",
                                artifactName = source.step.stepTitle,
                            )
                        }
                        is ImageEditorSource.SafImage -> {
                            val uri = Uri.parse(source.entry.uriString)
                            val out = application.contentResolver.openOutputStream(uri, "wt")
                                ?: application.contentResolver.openOutputStream(uri)
                                ?: throw IllegalStateException("File is read-only")
                            out.use { it.write(bytes) }
                        }
                        else -> throw IllegalStateException("Source cannot be overwritten")
                    }
                }
            }
            stateFlow.update {
                it.copy(
                    isSaving = false,
                    cacheBustToken = if (outcome.isSuccess) System.currentTimeMillis() else it.cacheBustToken,
                )
            }
            outcome.onSuccess {
                // Baked into the source image, so clear the stored recipe to avoid double-applying edits later
                repository.deleteImageEditRecipe(ImageEditorController.sourceKeyFor(source))
                reopenSource(source, "", false)
                emitMessage(UiMessage.Snackbar("Updated ${source.displayName}"))
                onComplete?.invoke()
            }.onFailure { err ->
                emitMessage(UiMessage.Snackbar("Overwrite failed: ${err.message ?: "error"}"))
            }
        }
    }

    fun exportToUri(destinationUri: Uri) {
        val state = stateFlow.value
        val source = state.source ?: return
        scope.launch {
            stateFlow.update { it.copy(isSaving = true) }
            val outcome = runCatching {
                val bytes = renderExportBytes(source, state)
                withContext(Dispatchers.IO) {
                    val out = application.contentResolver.openOutputStream(destinationUri)
                        ?: throw IllegalStateException("Unable to open destination URI")
                    out.use { it.write(bytes) }
                }
            }
            stateFlow.update { it.copy(isSaving = false) }
            outcome.onSuccess {
                emitMessage(UiMessage.Snackbar("Exported edited image to tablet storage"))
            }.onFailure { err ->
                emitMessage(UiMessage.Snackbar("Export failed: ${err.message ?: "error"}"))
            }
        }
    }

    fun shareEditedImage() {
        val state = stateFlow.value
        val source = state.source ?: return
        scope.launch {
            stateFlow.update { it.copy(isSaving = true) }
            val outcome = runCatching {
                val bytes = renderExportBytes(source, state)
                withContext(Dispatchers.IO) {
                    val shareDir = File(application.cacheDir, "editor_shares").apply { mkdirs() }
                    val baseName = source.displayName.substringBeforeLast('.', "mobant_edit")
                        .replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
                    val shareFile = File(shareDir, "${baseName}_edited.${state.exportFormat.extension}")
                    shareFile.writeBytes(bytes)
                    FileProvider.getUriForFile(
                        application,
                        "${application.packageName}.fileprovider",
                        shareFile,
                    )
                }
            }
            stateFlow.update { it.copy(isSaving = false) }
            outcome.onSuccess { uri ->
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = state.exportFormat.mimeType
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                val chooser = Intent.createChooser(intent, "Share Edited Image").apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                application.startActivity(chooser)
            }.onFailure { err ->
                emitMessage(UiMessage.Snackbar("Share failed: ${err.message ?: "error"}"))
            }
        }
    }

    fun saveTempBitmapAndOpen(bitmap: Bitmap, label: String, fromMiniApp: String) {
        scope.launch {
            val file = withContext(Dispatchers.IO) {
                val dir = File(application.cacheDir, "editor_incoming").apply { mkdirs() }
                val clean = label.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(32).ifEmpty { "frame" }
                val out = File(dir, "${clean}_${System.currentTimeMillis()}.png")
                out.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                out
            }
            reopenSource(
                ImageEditorSource.LocalFile(
                    file = file,
                    displayName = "$label.png",
                    originLabel = fromMiniApp,
                ),
                fromMiniApp,
                true,
            )
        }
    }

    private suspend fun persistRecipeNow(source: ImageEditorSource, state: ImageEditorUiState) {
        val key = ImageEditorController.sourceKeyFor(source)
        if (state.recipe.isPristine) {
            repository.deleteImageEditRecipe(key)
            stateFlow.update { it.copy(hasSavedRecipe = false, recipeSavedAtEpochMs = null) }
            return
        }
        val now = System.currentTimeMillis()
        repository.saveImageEditRecipe(
            ImageEditRecipeEntity(
                sourceKey = key,
                displayName = source.displayName,
                recipeJson = ImageEditRecipeCodec.encode(state.recipe),
                exportFormat = state.exportFormat.name,
                exportQuality = state.exportQuality,
                exportResize = state.exportResize.name,
                updatedAtEpochMs = now,
            ),
        )
        stateFlow.update { it.copy(hasSavedRecipe = true, recipeSavedAtEpochMs = now) }
    }

    private suspend fun renderExportBytes(source: ImageEditorSource, state: ImageEditorUiState): ByteArray {
        return withContext(Dispatchers.Default) {
            val fullRes = ImageProcessingEngine.loadBitmap(
                context = application,
                source = source,
                maxEdge = ImageProcessingEngine.EXPORT_MAX_EDGE,
            ) ?: throw IllegalStateException("Unable to decode full-resolution source")

            val rendered = ImageProcessingEngine.renderFullPipeline(
                source = fullRes,
                recipe = state.recipe,
                includeOverlays = true,
            )
            val bytes = ImageProcessingEngine.encodeBitmap(
                bitmap = rendered,
                format = state.exportFormat,
                quality = state.exportQuality,
                resizePreset = state.exportResize,
            )
            if (rendered !== fullRes && !rendered.isRecycled) rendered.recycle()
            if (!fullRes.isRecycled) fullRes.recycle()
            bytes
        }
    }
}
