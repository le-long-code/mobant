package com.example.ui.editor

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.core.miniapp.ArtifactKind
import com.example.data.image.CutoutExportMode
import com.example.data.image.CutoutExportOptions
import com.example.data.image.ImageCutoutEngine
import com.example.data.image.ImageEditRecipeCodec
import com.example.data.image.ImageEditorSource
import com.example.data.image.ImageExportFormat
import com.example.data.image.ImageProcessingEngine
import com.example.data.image.imageFormatLosslessWebpOrFallback
import com.example.data.image.supportsAlphaExport
import com.example.data.local.ImageEditRecipeEntity
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.repository.MobantRepository
import com.example.data.storage.WorkspaceStorageEngine
import com.example.ui.viewmodel.UiMessage
import java.io.ByteArrayOutputStream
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
 * transparent cutout export, sharing, and incoming temp-bitmap handoff for [ImageEditorController].
 */
internal class ImageEditorExportDelegate(
    private val application: Application,
    private val repository: MobantRepository,
    private val scope: CoroutineScope,
    private val stateFlow: MutableStateFlow<ImageEditorUiState>,
    private val renderDelegate: ImageEditorRenderDelegate,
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
                val baseName = safeBaseName(source.displayName)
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
                    tags = if (state.hasAnyCutout) "edited,cutout,image_editor" else "edited,image_editor",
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

    fun saveCutoutToWorkspace(
        options: CutoutExportOptions,
        targetFolder: String = WorkspaceStorageEngine.FOLDER_CAPTURES,
        onSaved: ((WorkspaceArtifactEntity) -> Unit)? = null,
    ) {
        val state = stateFlow.value
        val source = state.source ?: return
        scope.launch {
            stateFlow.update { it.copy(isSaving = true) }
            val result = runCatching {
                val bytes = renderCutoutExportBytes(source, state, options)
                val baseName = safeBaseName(source.displayName)
                val suffix = if (options.mode == CutoutExportMode.CUTOUT_ONLY) "cutout" else "composite"
                val outName = "${baseName}_${suffix}.${options.format.extension}"
                val file = withContext(Dispatchers.IO) {
                    val target = repository.storageEngine.createTargetFile(targetFolder, outName)
                    target.writeBytes(bytes)
                    target
                }
                val artifact = repository.registerCapturedMedia(
                    file = file,
                    folderName = targetFolder,
                    kind = ArtifactKind.PHOTO,
                    mimeType = options.format.mimeType,
                    summary = "Cutout exported from ${source.displayName} (${options.format.label})",
                    tags = "cutout,transparent,image_editor",
                )
                repository.recordHandoff(
                    fromMiniApp = "Image Editor",
                    toMiniApp = "File Manager",
                    actionLabel = "Export cutout image",
                    artifactName = artifact.name,
                )
                artifact
            }
            stateFlow.update { it.copy(isSaving = false) }
            result.onSuccess { artifact ->
                onSaved?.invoke(artifact)
                emitMessage(
                    UiMessage.Snackbar(
                        text = "Exported cutout ${artifact.name} to /$targetFolder",
                        actionLabel = "Open in Files",
                        targetArtifactId = artifact.id,
                        targetFolder = artifact.folderName,
                    ),
                )
            }.onFailure { err ->
                emitMessage(UiMessage.Snackbar("Cutout export failed: ${err.message ?: "error"}"))
            }
        }
    }

    fun exportCutoutToUri(destinationUri: Uri, options: CutoutExportOptions) {
        val state = stateFlow.value
        val source = state.source ?: return
        scope.launch {
            stateFlow.update { it.copy(isSaving = true) }
            val outcome = runCatching {
                val bytes = renderCutoutExportBytes(source, state, options)
                withContext(Dispatchers.IO) {
                    val out = application.contentResolver.openOutputStream(destinationUri)
                        ?: throw IllegalStateException("Unable to open destination URI")
                    out.use { it.write(bytes) }
                }
            }
            stateFlow.update { it.copy(isSaving = false) }
            outcome.onSuccess {
                emitMessage(UiMessage.Snackbar("Exported cutout (${options.format.label}) to tablet storage"))
            }.onFailure { err ->
                emitMessage(UiMessage.Snackbar("Cutout export failed: ${err.message ?: "error"}"))
            }
        }
    }

    fun shareCutoutImage(options: CutoutExportOptions) {
        val state = stateFlow.value
        val source = state.source ?: return
        scope.launch {
            stateFlow.update { it.copy(isSaving = true) }
            val outcome = runCatching {
                val bytes = renderCutoutExportBytes(source, state, options)
                withContext(Dispatchers.IO) {
                    val shareDir = File(application.cacheDir, "editor_shares").apply { mkdirs() }
                    val baseName = safeBaseName(source.displayName)
                    val shareFile = File(shareDir, "${baseName}_cutout.${options.format.extension}")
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
                    type = options.format.mimeType
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                val chooser = Intent.createChooser(intent, "Share Cutout Image").apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                application.startActivity(chooser)
            }.onFailure { err ->
                emitMessage(UiMessage.Snackbar("Share failed: ${err.message ?: "error"}"))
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
                    val baseName = safeBaseName(source.displayName)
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
                resolveLayerBitmap = renderDelegate::getOrLoadLayerBitmap,
                resolveMaskBitmap = renderDelegate::getOrLoadMaskBitmap,
            )
            val finalBmp = if (!supportsAlphaExport(state.exportFormat) && state.hasAnyCutout) {
                ImageCutoutEngine.flattenOntoColor(rendered, state.cutoutExportOptions.matteColorArgb)
            } else {
                rendered
            }
            val bytes = ImageProcessingEngine.encodeBitmap(
                bitmap = finalBmp,
                format = state.exportFormat,
                quality = state.exportQuality,
                resizePreset = state.exportResize,
            )
            if (finalBmp !== rendered && !finalBmp.isRecycled) finalBmp.recycle()
            if (rendered !== fullRes && !rendered.isRecycled) rendered.recycle()
            if (!fullRes.isRecycled) fullRes.recycle()
            bytes
        }
    }

    private suspend fun renderCutoutExportBytes(
        source: ImageEditorSource,
        state: ImageEditorUiState,
        options: CutoutExportOptions,
    ): ByteArray = withContext(Dispatchers.Default) {
        val fullRes = ImageProcessingEngine.loadBitmap(
            context = application,
            source = source,
            maxEdge = ImageProcessingEngine.EXPORT_MAX_EDGE,
        ) ?: throw IllegalStateException("Unable to decode full-resolution source")

        val isolateId = if (options.mode == CutoutExportMode.CUTOUT_ONLY) {
            val active = state.activeLayer
            when {
                active != null && active.hasCutoutMask -> active.id
                else -> state.recipe.layers.lastOrNull { it.hasCutoutMask }?.id ?: active?.id
            }
        } else {
            null
        }

        val rendered = ImageProcessingEngine.renderFullPipeline(
            source = fullRes,
            recipe = state.recipe,
            includeOverlays = options.mode == CutoutExportMode.COMPOSITE,
            resolveLayerBitmap = renderDelegate::getOrLoadLayerBitmap,
            resolveMaskBitmap = renderDelegate::getOrLoadMaskBitmap,
            isolateLayerId = isolateId,
        )

        val trimmed = if (options.trimToBounds && options.mode == CutoutExportMode.CUTOUT_ONLY) {
            ImageCutoutEngine.trimTransparentBounds(rendered, options.paddingPx)
        } else {
            rendered
        }

        val resized = options.resizePreset.maxLongEdge?.let {
            ImageProcessingEngine.scaleDownIfNeeded(trimmed, it)
        } ?: trimmed

        val finalBmp = if (!supportsAlphaExport(options.format)) {
            ImageCutoutEngine.flattenOntoColor(resized, options.matteColorArgb)
        } else {
            resized
        }

        val compressFormat = if (options.format == ImageExportFormat.WEBP && options.quality >= 100) {
            imageFormatLosslessWebpOrFallback(ImageExportFormat.WEBP)
        } else {
            options.format.toCompressFormat()
        }
        val out = ByteArrayOutputStream()
        finalBmp.compress(compressFormat, options.quality.coerceIn(10, 100), out)

        if (finalBmp !== resized && !finalBmp.isRecycled) finalBmp.recycle()
        if (resized !== trimmed && !resized.isRecycled) resized.recycle()
        if (trimmed !== rendered && !trimmed.isRecycled) trimmed.recycle()
        if (rendered !== fullRes && !rendered.isRecycled) rendered.recycle()
        if (!fullRes.isRecycled) fullRes.recycle()
        out.toByteArray()
    }

    private fun safeBaseName(name: String): String = name.substringBeforeLast('.', name)
        .replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
        .take(36)
        .ifEmpty { "mobant" }
}
