package com.example.ui.editor

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.core.miniapp.ArtifactKind
import com.example.data.image.CropAspectRatio
import com.example.data.image.ExportResizePreset
import com.example.data.image.ImageAdjustments
import com.example.data.image.ImageEditRecipe
import com.example.data.image.ImageEditRecipeCodec
import com.example.data.image.ImageEditorSource
import com.example.data.image.ImageExportFormat
import com.example.data.image.ImageFilterPreset
import com.example.data.image.ImageProcessingEngine
import com.example.data.image.ImageTransformState
import com.example.data.image.MarkupStroke
import com.example.data.image.MarkupTool
import com.example.data.image.NormalizedCropRect
import com.example.data.image.NormalizedPoint
import com.example.data.image.TextOverlayItem
import com.example.data.local.ImageEditRecipeEntity
import com.example.data.local.TutorialStepEntity
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.repository.MobantRepository
import com.example.data.repository.TutorialRepository
import com.example.data.storage.WorkspaceStorageEngine
import com.example.ui.viewmodel.UiMessage
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Self-contained state holder & async rendering controller for the Image Editor mini-app.
 * Keeps heavy bitmap work on [Dispatchers.Default] / [Dispatchers.IO] and preserves a
 * clean non-destructive Undo/Redo history of [ImageEditRecipe] snapshots.
 */
class ImageEditorController(
    private val application: Application,
    private val repository: MobantRepository,
    private val tutorialRepository: TutorialRepository,
    private val scope: CoroutineScope,
    private val emitMessage: (UiMessage) -> Unit,
) : com.example.core.miniapp.MiniAppController<ImageEditorUiState> {
    private val _stateFlow = MutableStateFlow(ImageEditorUiState())
    val stateFlow: StateFlow<ImageEditorUiState> = _stateFlow.asStateFlow()
    override val uiState: StateFlow<ImageEditorUiState> get() = stateFlow

    private val _previewBitmap = MutableStateFlow<Bitmap?>(null)
    val previewBitmap: StateFlow<Bitmap?> = _previewBitmap.asStateFlow()

    private val _preCropBitmap = MutableStateFlow<Bitmap?>(null)
    val preCropBitmap: StateFlow<Bitmap?> = _preCropBitmap.asStateFlow()

    private val _originalBitmap = MutableStateFlow<Bitmap?>(null)
    val originalBitmap: StateFlow<Bitmap?> = _originalBitmap.asStateFlow()

    private val _filterThumbnails = MutableStateFlow<Map<ImageFilterPreset, Bitmap>>(emptyMap())
    val filterThumbnails: StateFlow<Map<ImageFilterPreset, Bitmap>> = _filterThumbnails.asStateFlow()

    private var basePreviewBitmap: Bitmap? = null
    private var loadSourceJob: Job? = null
    private var renderJob: Job? = null
    private var autoSaveRecipeJob: Job? = null
    private var nextOverlayId = System.currentTimeMillis()

    fun openSource(source: ImageEditorSource, fromMiniApp: String, restoreSavedRecipe: Boolean = true) {
        autoSaveRecipeJob?.cancel()
        renderJob?.cancel()
        loadSourceJob?.cancel()
        basePreviewBitmap = null
        _originalBitmap.value = null
        _previewBitmap.value = null
        _preCropBitmap.value = null
        _filterThumbnails.value = emptyMap()
        loadSourceJob = scope.launch {
            _stateFlow.update {
                it.copy(
                    source = source,
                    originalWidth = 0,
                    originalHeight = 0,
                    outputWidth = 0,
                    outputHeight = 0,
                    histogram = null,
                    isLoadingSource = true,
                    isProcessingPreview = false,
                    errorMessage = null,
                    recipe = ImageEditRecipe(),
                    undoStack = emptyList(),
                    redoStack = emptyList(),
                    compareOriginal = false,
                    hasSavedRecipe = false,
                    recipeSavedAtEpochMs = null,
                )
            }
            val (origDims, loaded) = withContext(Dispatchers.IO) {
                val dims = ImageProcessingEngine.readOriginalDimensions(application, source)
                val bmp = ImageProcessingEngine.loadBitmap(
                    context = application,
                    source = source,
                    maxEdge = ImageProcessingEngine.PREVIEW_MAX_EDGE,
                )
                dims to bmp
            }

            if (loaded == null) {
                _stateFlow.update {
                    it.copy(
                        originalWidth = 0,
                        originalHeight = 0,
                        outputWidth = 0,
                        outputHeight = 0,
                        histogram = null,
                        isLoadingSource = false,
                        isProcessingPreview = false,
                        errorMessage = "Could not load image '${source.displayName}'.",
                    )
                }
                return@launch
            }

            val savedEntity = if (restoreSavedRecipe) {
                repository.getImageEditRecipe(sourceKeyFor(source))
            } else {
                null
            }
            val restoredRecipe = savedEntity?.let { ImageEditRecipeCodec.decode(it.recipeJson) } ?: ImageEditRecipe()
            val inferredFormat = savedEntity?.exportFormat
                ?.let { name -> ImageExportFormat.entries.firstOrNull { it.name == name } }
                ?: inferFormat(source.displayName)
            val restoredQuality = savedEntity?.exportQuality?.coerceIn(10, 100) ?: 92
            val restoredResize = savedEntity?.exportResize
                ?.let { name -> ExportResizePreset.entries.firstOrNull { it.name == name } }
                ?: ExportResizePreset.ORIGINAL

            basePreviewBitmap = loaded
            _originalBitmap.value = loaded
            _stateFlow.update {
                it.copy(
                    originalWidth = if (origDims.first > 0) origDims.first else loaded.width,
                    originalHeight = if (origDims.second > 0) origDims.second else loaded.height,
                    outputWidth = if (origDims.first > 0) origDims.first else loaded.width,
                    outputHeight = if (origDims.second > 0) origDims.second else loaded.height,
                    recipe = restoredRecipe,
                    exportFormat = inferredFormat,
                    exportQuality = restoredQuality,
                    exportResize = restoredResize,
                    isLoadingSource = false,
                    errorMessage = null,
                    hasSavedRecipe = savedEntity != null && !restoredRecipe.isPristine,
                    recipeSavedAtEpochMs = savedEntity?.updatedAtEpochMs,
                )
            }
            generateFilterThumbnails(loaded)
            scheduleRender(debounceMs = 0L)

            if (savedEntity != null && !restoredRecipe.isPristine) {
                emitMessage(UiMessage.Snackbar("Restored saved edits for ${source.displayName}"))
            }

            if (fromMiniApp.isNotBlank()) {
                repository.recordHandoff(
                    fromMiniApp = fromMiniApp,
                    toMiniApp = "Image Editor",
                    actionLabel = "Edit image",
                    artifactName = source.displayName,
                )
            }
        }
    }

    fun selectTab(tab: EditorToolTab) {
        _stateFlow.update { it.copy(activeTab = tab) }
        if (tab == EditorToolTab.CROP) {
            scheduleRender(debounceMs = 0L)
        }
    }

    fun toggleHistogram() {
        _stateFlow.update { it.copy(showHistogram = !it.showHistogram) }
        if (_stateFlow.value.showHistogram && _stateFlow.value.histogram == null) {
            scheduleRender(debounceMs = 0L)
        }
    }

    fun setCompareOriginal(compare: Boolean) {
        _stateFlow.update { it.copy(compareOriginal = compare) }
    }

    fun setActiveMarkupTool(tool: MarkupTool) {
        _stateFlow.update { it.copy(activeMarkupTool = tool) }
    }

    fun setActiveMarkupColor(colorArgb: Int) {
        _stateFlow.update { it.copy(activeMarkupColorArgb = colorArgb) }
    }

    fun setActiveStrokeWidth(fraction: Float) {
        _stateFlow.update { it.copy(activeStrokeWidthFraction = fraction.coerceIn(0.004f, 0.045f)) }
    }

    fun setExportFormat(format: ImageExportFormat) {
        _stateFlow.update { it.copy(exportFormat = format) }
        scheduleAutoSaveRecipe()
    }

    fun setExportQuality(quality: Int) {
        _stateFlow.update { it.copy(exportQuality = quality.coerceIn(10, 100)) }
        scheduleAutoSaveRecipe()
    }

    fun setExportResize(preset: ExportResizePreset) {
        _stateFlow.update { it.copy(exportResize = preset) }
        scheduleAutoSaveRecipe()
    }

    fun updateAdjustments(transform: (ImageAdjustments) -> ImageAdjustments, pushUndo: Boolean = false) {
        updateRecipe(pushUndo = pushUndo) { it.copy(adjustments = transform(it.adjustments)) }
    }

    fun commitUndoSnapshot(previousRecipe: ImageEditRecipe) {
        val current = _stateFlow.value.recipe
        if (previousRecipe == current) return
        _stateFlow.update { state ->
            state.copy(
                undoStack = (state.undoStack + previousRecipe).takeLast(MAX_UNDO_STEPS),
                redoStack = emptyList(),
            )
        }
    }

    fun applyAutoEnhance() {
        val base = basePreviewBitmap ?: return
        scope.launch {
            val suggested = withContext(Dispatchers.Default) {
                ImageProcessingEngine.autoEnhanceAdjustments(base)
            }
            updateRecipe(pushUndo = true) { it.copy(adjustments = suggested) }
            emitMessage(UiMessage.Snackbar("Applied auto-enhance balance"))
        }
    }

    fun resetAdjustments() {
        updateRecipe(pushUndo = true) { it.copy(adjustments = ImageAdjustments()) }
    }

    fun selectFilterPreset(preset: ImageFilterPreset) {
        updateRecipe(pushUndo = true) {
            it.copy(
                filterPreset = preset,
                filterIntensity = if (preset == ImageFilterPreset.ORIGINAL) 1f else it.filterIntensity.coerceAtLeast(0.2f),
            )
        }
    }

    fun updateFilterIntensity(intensity: Float) {
        updateRecipe(pushUndo = false) { it.copy(filterIntensity = intensity.coerceIn(0f, 1f)) }
    }

    fun rotateLeft90() {
        updateRecipe(pushUndo = true) {
            val turns = (it.transform.rotationQuarterTurns + 3) % 4
            it.copy(
                transform = it.transform.copy(rotationQuarterTurns = turns),
                cropRect = NormalizedCropRect(),
            )
        }
    }

    fun rotateRight90() {
        updateRecipe(pushUndo = true) {
            val turns = (it.transform.rotationQuarterTurns + 1) % 4
            it.copy(
                transform = it.transform.copy(rotationQuarterTurns = turns),
                cropRect = NormalizedCropRect(),
            )
        }
    }

    fun flipHorizontal() {
        updateRecipe(pushUndo = true) {
            it.copy(transform = it.transform.copy(flipHorizontal = !it.transform.flipHorizontal))
        }
    }

    fun flipVertical() {
        updateRecipe(pushUndo = true) {
            it.copy(transform = it.transform.copy(flipVertical = !it.transform.flipVertical))
        }
    }

    fun setStraightenDegrees(degrees: Float, pushUndo: Boolean = false) {
        updateRecipe(pushUndo = pushUndo) {
            it.copy(transform = it.transform.copy(straightenDegrees = degrees.coerceIn(-45f, 45f)))
        }
    }

    fun resetTransform() {
        updateRecipe(pushUndo = true) {
            it.copy(transform = ImageTransformState(), cropRect = NormalizedCropRect())
        }
    }

    fun selectCropAspectRatio(ratio: CropAspectRatio) {
        val pre = _preCropBitmap.value ?: basePreviewBitmap ?: return
        val imageAspect = pre.width.toFloat() / pre.height.coerceAtLeast(1).toFloat()
        updateRecipe(pushUndo = true) { recipe ->
            val newRect = if (ratio.ratio == null) {
                recipe.cropRect
            } else {
                recipe.cropRect.fitAspectRatio(ratio.ratio, imageAspect)
            }
            recipe.copy(cropAspectRatio = ratio, cropRect = newRect)
        }
    }

    fun updateCropRect(rect: NormalizedCropRect, pushUndo: Boolean = false) {
        updateRecipe(pushUndo = pushUndo) { it.copy(cropRect = rect.clamped()) }
    }

    fun resetCrop() {
        updateRecipe(pushUndo = true) {
            it.copy(cropRect = NormalizedCropRect(), cropAspectRatio = CropAspectRatio.FREE)
        }
    }

    fun addMarkupStroke(tool: MarkupTool, colorArgb: Int, strokeWidthFraction: Float, points: List<NormalizedPoint>) {
        if (points.isEmpty()) return
        val stroke = MarkupStroke(
            id = ++nextOverlayId,
            tool = tool,
            colorArgb = colorArgb,
            strokeWidthFraction = strokeWidthFraction,
            points = points,
        )
        updateRecipe(pushUndo = true) { it.copy(strokes = it.strokes + stroke) }
    }

    fun addTextOverlay(text: String, withBackground: Boolean = true) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val state = _stateFlow.value
        val item = TextOverlayItem(
            id = ++nextOverlayId,
            text = clean,
            x = 0.5f,
            y = 0.5f,
            colorArgb = state.activeMarkupColorArgb,
            sizeFraction = 0.068f,
            withBackground = withBackground,
        )
        updateRecipe(pushUndo = true) { it.copy(textOverlays = it.textOverlays + item) }
    }

    fun moveTextOverlay(id: Long, normX: Float, normY: Float, pushUndo: Boolean = false) {
        updateRecipe(pushUndo = pushUndo) { recipe ->
            recipe.copy(
                textOverlays = recipe.textOverlays.map { item ->
                    if (item.id == id) {
                        item.copy(x = normX.coerceIn(0.05f, 0.95f), y = normY.coerceIn(0.05f, 0.95f))
                    } else {
                        item
                    }
                },
            )
        }
    }

    fun clearMarkup() {
        updateRecipe(pushUndo = true) { it.copy(strokes = emptyList(), textOverlays = emptyList()) }
    }

    fun undo() {
        _stateFlow.update { state ->
            if (state.undoStack.isEmpty()) return@update state
            val prev = state.undoStack.last()
            state.copy(
                recipe = prev,
                undoStack = state.undoStack.dropLast(1),
                redoStack = (state.redoStack + state.recipe).takeLast(MAX_UNDO_STEPS),
            )
        }
        scheduleRender(debounceMs = 0L)
        scheduleAutoSaveRecipe()
    }

    fun redo() {
        _stateFlow.update { state ->
            if (state.redoStack.isEmpty()) return@update state
            val next = state.redoStack.last()
            state.copy(
                recipe = next,
                redoStack = state.redoStack.dropLast(1),
                undoStack = (state.undoStack + state.recipe).takeLast(MAX_UNDO_STEPS),
            )
        }
        scheduleRender(debounceMs = 0L)
        scheduleAutoSaveRecipe()
    }

    fun resetAll() {
        updateRecipe(pushUndo = true) { ImageEditRecipe() }
        clearSavedRecipe(showSnackbar = false)
    }

    fun saveRecipeOnly(showSnackbar: Boolean = true) {
        val state = _stateFlow.value
        val source = state.source ?: return
        scope.launch {
            persistRecipeNow(source, state)
            if (showSnackbar) {
                emitMessage(UiMessage.Snackbar("Saved non-destructive recipe for ${source.displayName}"))
            }
        }
    }

    fun clearSavedRecipe(showSnackbar: Boolean = true) {
        val source = _stateFlow.value.source ?: return
        autoSaveRecipeJob?.cancel()
        scope.launch {
            repository.deleteImageEditRecipe(sourceKeyFor(source))
            _stateFlow.update { it.copy(hasSavedRecipe = false, recipeSavedAtEpochMs = null) }
            if (showSnackbar) {
                emitMessage(UiMessage.Snackbar("Cleared saved recipe for ${source.displayName}"))
            }
        }
    }

    fun saveAsNewWorkspaceCopy(
        targetFolder: String = WorkspaceStorageEngine.FOLDER_CAPTURES,
        onSaved: ((WorkspaceArtifactEntity) -> Unit)? = null,
    ) {
        val state = _stateFlow.value
        val source = state.source ?: return
        scope.launch {
            _stateFlow.update { it.copy(isSaving = true) }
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
            _stateFlow.update { it.copy(isSaving = false) }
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
        val state = _stateFlow.value
        val source = state.source ?: return
        if (!source.canOverwrite) {
            saveAsNewWorkspaceCopy()
            return
        }
        scope.launch {
            _stateFlow.update { it.copy(isSaving = true) }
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
            _stateFlow.update {
                it.copy(
                    isSaving = false,
                    cacheBustToken = if (outcome.isSuccess) System.currentTimeMillis() else it.cacheBustToken,
                )
            }
            outcome.onSuccess {
                // Baked into the source image, so clear the stored recipe to avoid double-applying edits later
                repository.deleteImageEditRecipe(sourceKeyFor(source))
                openSource(source, fromMiniApp = "", restoreSavedRecipe = false)
                emitMessage(UiMessage.Snackbar("Updated ${source.displayName}"))
                onComplete?.invoke()
            }.onFailure { err ->
                emitMessage(UiMessage.Snackbar("Overwrite failed: ${err.message ?: "error"}"))
            }
        }
    }

    fun exportToUri(destinationUri: Uri) {
        val state = _stateFlow.value
        val source = state.source ?: return
        scope.launch {
            _stateFlow.update { it.copy(isSaving = true) }
            val outcome = runCatching {
                val bytes = renderExportBytes(source, state)
                withContext(Dispatchers.IO) {
                    val out = application.contentResolver.openOutputStream(destinationUri)
                        ?: throw IllegalStateException("Unable to open destination URI")
                    out.use { it.write(bytes) }
                }
            }
            _stateFlow.update { it.copy(isSaving = false) }
            outcome.onSuccess {
                emitMessage(UiMessage.Snackbar("Exported edited image to tablet storage"))
            }.onFailure { err ->
                emitMessage(UiMessage.Snackbar("Export failed: ${err.message ?: "error"}"))
            }
        }
    }

    fun shareEditedImage() {
        val state = _stateFlow.value
        val source = state.source ?: return
        scope.launch {
            _stateFlow.update { it.copy(isSaving = true) }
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
            _stateFlow.update { it.copy(isSaving = false) }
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

    fun getOriginalPreviewBitmap(): Bitmap? = basePreviewBitmap

    fun saveTempBitmapAndOpen(bitmap: Bitmap, label: String, fromMiniApp: String) {
        scope.launch {
            val file = withContext(Dispatchers.IO) {
                val dir = File(application.cacheDir, "editor_incoming").apply { mkdirs() }
                val clean = label.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(32).ifEmpty { "frame" }
                val out = File(dir, "${clean}_${System.currentTimeMillis()}.png")
                out.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
                out
            }
            openSource(
                source = ImageEditorSource.LocalFile(
                    file = file,
                    displayName = "$label.png",
                    originLabel = fromMiniApp,
                ),
                fromMiniApp = fromMiniApp,
            )
        }
    }

    private fun updateRecipe(pushUndo: Boolean, transform: (ImageEditRecipe) -> ImageEditRecipe) {
        _stateFlow.update { state ->
            val updated = transform(state.recipe)
            if (updated == state.recipe) return@update state
            state.copy(
                recipe = updated,
                undoStack = if (pushUndo) (state.undoStack + state.recipe).takeLast(MAX_UNDO_STEPS) else state.undoStack,
                redoStack = if (pushUndo) emptyList() else state.redoStack,
            )
        }
        scheduleRender(debounceMs = if (pushUndo) 0L else 45L)
        scheduleAutoSaveRecipe()
    }

    private fun scheduleAutoSaveRecipe() {
        val state = _stateFlow.value
        val source = state.source ?: return
        autoSaveRecipeJob?.cancel()
        autoSaveRecipeJob = scope.launch {
            delay(700L)
            persistRecipeNow(source, _stateFlow.value)
        }
    }

    private suspend fun persistRecipeNow(source: ImageEditorSource, state: ImageEditorUiState) {
        val key = sourceKeyFor(source)
        if (state.recipe.isPristine) {
            repository.deleteImageEditRecipe(key)
            _stateFlow.update { it.copy(hasSavedRecipe = false, recipeSavedAtEpochMs = null) }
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
        _stateFlow.update { it.copy(hasSavedRecipe = true, recipeSavedAtEpochMs = now) }
    }

    private fun scheduleRender(debounceMs: Long) {
        val base = basePreviewBitmap ?: return
        renderJob?.cancel()
        renderJob = scope.launch {
            if (debounceMs > 0L) delay(debounceMs)
            val snapshot = _stateFlow.value
            val recipe = snapshot.recipe
            _stateFlow.update { it.copy(isProcessingPreview = true) }

            val rendered = withContext(Dispatchers.Default) {
                val preCrop = ImageProcessingEngine.renderPreCropPreview(base, recipe)
                val finalPreview = ImageProcessingEngine.renderFullPipeline(base, recipe, includeOverlays = true)
                val histogram = if (snapshot.showHistogram) {
                    ImageProcessingEngine.computeHistogram(finalPreview)
                } else {
                    snapshot.histogram
                }
                Triple(preCrop, finalPreview, histogram)
            }

            _preCropBitmap.value = rendered.first
            _previewBitmap.value = rendered.second

            val scaleToOrig = if (base.width > 0) snapshot.originalWidth.toFloat() / base.width.toFloat() else 1f
            val estOutW = (rendered.second.width * scaleToOrig).toInt().coerceAtLeast(1)
            val estOutH = (rendered.second.height * scaleToOrig).toInt().coerceAtLeast(1)

            _stateFlow.update {
                it.copy(
                    outputWidth = estOutW,
                    outputHeight = estOutH,
                    histogram = rendered.third,
                    isProcessingPreview = false,
                )
            }
        }
    }

    private fun generateFilterThumbnails(base: Bitmap) {
        scope.launch(Dispatchers.Default) {
            val tiny = ImageProcessingEngine.scaleDownIfNeeded(base, 140)
            val map = LinkedHashMap<ImageFilterPreset, Bitmap>()
            for (preset in ImageFilterPreset.entries) {
                map[preset] = if (preset == ImageFilterPreset.ORIGINAL) {
                    tiny
                } else {
                    ImageProcessingEngine.applyColorAndEffects(
                        source = tiny,
                        adjustments = ImageAdjustments(),
                        preset = preset,
                        presetIntensity = 1f,
                    )
                }
            }
            _filterThumbnails.value = map
        }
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

    private fun inferFormat(name: String): ImageExportFormat {
        val lower = name.lowercase()
        return when {
            lower.endsWith(".jpg") || lower.endsWith(".jpeg") -> ImageExportFormat.JPEG
            lower.endsWith(".webp") -> ImageExportFormat.WEBP
            else -> ImageExportFormat.PNG
        }
    }

    companion object {
        private const val MAX_UNDO_STEPS = 30

        fun sourceKeyFor(source: ImageEditorSource): String = when (source) {
            is ImageEditorSource.WorkspaceArtifact -> "artifact:${source.artifact.id}"
            is ImageEditorSource.TutorialStep -> "step:${source.step.id}"
            is ImageEditorSource.SafImage -> "saf:${source.entry.uriString}"
            is ImageEditorSource.ExternalUri -> "uri:${source.uri}"
            is ImageEditorSource.LocalFile -> "file:${source.file.absolutePath}"
        }
    }
}
