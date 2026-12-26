package com.example.ui.editor

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import com.example.data.image.CropAspectRatio
import com.example.data.image.CutoutBackdropPreview
import com.example.data.image.CutoutBrushConfig
import com.example.data.image.CutoutExportOptions
import com.example.data.image.CutoutRefineConfig
import com.example.data.image.CutoutToolMode
import com.example.data.image.CutoutWandConfig
import com.example.data.image.ExportResizePreset
import com.example.data.image.ImageAdjustments
import com.example.data.image.ImageEditRecipe
import com.example.data.image.ImageEditRecipeCodec
import com.example.data.image.ImageEditorSource
import com.example.data.image.ImageExportFormat
import com.example.data.image.ImageFilterPreset
import com.example.data.image.ImageProcessingEngine
import com.example.data.image.ImageTransformState
import com.example.data.image.LayerBlendMode
import com.example.data.image.MarkupStroke
import com.example.data.image.MarkupTool
import com.example.data.image.NormalizedCropRect
import com.example.data.image.NormalizedPoint
import com.example.data.image.TextOverlayItem
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.repository.MobantRepository
import com.example.data.repository.TutorialRepository
import com.example.data.storage.WorkspaceStorageEngine
import com.example.ui.viewmodel.UiMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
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

    private val renderDelegate: ImageEditorRenderDelegate = ImageEditorRenderDelegate(
        application = application,
        scope = scope,
        stateFlow = _stateFlow,
    )

    val previewBitmap: StateFlow<Bitmap?> get() = renderDelegate.previewBitmap
    val preCropBitmap: StateFlow<Bitmap?> get() = renderDelegate.preCropBitmap
    val originalBitmap: StateFlow<Bitmap?> get() = renderDelegate.originalBitmap
    val filterThumbnails: StateFlow<Map<ImageFilterPreset, Bitmap>> get() = renderDelegate.filterThumbnails
    val layerThumbnails: StateFlow<Map<String, Bitmap>> get() = renderDelegate.layerThumbnails

    private var loadSourceJob: Job? = null
    private var nextOverlayId = System.currentTimeMillis()

    private val exportDelegate: ImageEditorExportDelegate = ImageEditorExportDelegate(
        application = application,
        repository = repository,
        scope = scope,
        stateFlow = _stateFlow,
        renderDelegate = renderDelegate,
        emitMessage = emitMessage,
        reopenSource = { source, fromMiniApp, restore ->
            openSource(source, fromMiniApp = fromMiniApp, restoreSavedRecipe = restore)
        },
    )

    private val layerCutoutDelegate: ImageEditorLayerCutoutDelegate = ImageEditorLayerCutoutDelegate(
        application = application,
        scope = scope,
        stateFlow = _stateFlow,
        renderDelegate = renderDelegate,
        emitMessage = emitMessage,
        updateRecipe = { pushUndo, transform -> updateRecipe(pushUndo, transform) },
    )

    fun openSource(source: ImageEditorSource, fromMiniApp: String, restoreSavedRecipe: Boolean = true) {
        exportDelegate.cancelAutoSave()
        loadSourceJob?.cancel()
        renderDelegate.clear()
        layerCutoutDelegate.resetSessionCache()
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

            renderDelegate.setBaseBitmap(loaded)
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
            renderDelegate.generateFilterThumbnails(loaded)
            renderDelegate.scheduleRender(debounceMs = 0L)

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
        if (tab == EditorToolTab.CUTOUT || tab == EditorToolTab.LAYERS) {
            layerCutoutDelegate.ensureDefaultLayersInitialized()
        }
        if (tab == EditorToolTab.CROP || tab == EditorToolTab.CUTOUT || tab == EditorToolTab.LAYERS) {
            renderDelegate.scheduleRender(debounceMs = 0L)
        }
    }

    fun toggleHistogram() {
        _stateFlow.update { it.copy(showHistogram = !it.showHistogram) }
        if (_stateFlow.value.showHistogram && _stateFlow.value.histogram == null) {
            renderDelegate.scheduleRender(debounceMs = 0L)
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
        exportDelegate.scheduleAutoSaveRecipe()
    }

    fun setExportQuality(quality: Int) {
        _stateFlow.update { it.copy(exportQuality = quality.coerceIn(10, 100)) }
        exportDelegate.scheduleAutoSaveRecipe()
    }

    fun setExportResize(preset: ExportResizePreset) {
        _stateFlow.update { it.copy(exportResize = preset) }
        exportDelegate.scheduleAutoSaveRecipe()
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
        val base = renderDelegate.basePreviewBitmap ?: return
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
        val pre = preCropBitmap.value ?: renderDelegate.basePreviewBitmap ?: return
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
        renderDelegate.scheduleRender(debounceMs = 0L)
        exportDelegate.scheduleAutoSaveRecipe()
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
        renderDelegate.scheduleRender(debounceMs = 0L)
        exportDelegate.scheduleAutoSaveRecipe()
    }

    fun resetAll() {
        updateRecipe(pushUndo = true) { ImageEditRecipe() }
        clearSavedRecipe(showSnackbar = false)
    }

    fun saveRecipeOnly(showSnackbar: Boolean = true) =
        exportDelegate.saveRecipeOnly(showSnackbar)

    fun clearSavedRecipe(showSnackbar: Boolean = true) =
        exportDelegate.clearSavedRecipe(showSnackbar)

    fun saveAsNewWorkspaceCopy(
        targetFolder: String = WorkspaceStorageEngine.FOLDER_CAPTURES,
        onSaved: ((WorkspaceArtifactEntity) -> Unit)? = null,
    ) = exportDelegate.saveAsNewWorkspaceCopy(targetFolder, onSaved)

    fun overwriteSource(onComplete: (() -> Unit)? = null) =
        exportDelegate.overwriteSource(onComplete)

    fun exportToUri(destinationUri: Uri) =
        exportDelegate.exportToUri(destinationUri)

    fun shareEditedImage() =
        exportDelegate.shareEditedImage()

    fun getOriginalPreviewBitmap(): Bitmap? = renderDelegate.basePreviewBitmap

    fun saveTempBitmapAndOpen(bitmap: Bitmap, label: String, fromMiniApp: String) =
        exportDelegate.saveTempBitmapAndOpen(bitmap, label, fromMiniApp)

    // ---- Cutout & Layer Delegation ----

    fun setCutoutToolMode(mode: CutoutToolMode) = layerCutoutDelegate.setCutoutToolMode(mode)
    fun setCutoutBackdropPreview(backdrop: CutoutBackdropPreview) = layerCutoutDelegate.setCutoutBackdropPreview(backdrop)
    fun updateCutoutBrushConfig(config: CutoutBrushConfig) = layerCutoutDelegate.updateBrushConfig(config)
    fun updateCutoutWandConfig(config: CutoutWandConfig) = layerCutoutDelegate.updateWandConfig(config)
    fun updateCutoutRefineConfig(config: CutoutRefineConfig, commit: Boolean) = layerCutoutDelegate.updateRefineConfig(config, commit)
    fun updateCutoutExportOptions(options: CutoutExportOptions) = layerCutoutDelegate.updateCutoutExportOptions(options)
    fun runAutoSubjectCutout() = layerCutoutDelegate.runAutoSubjectCutout()
    fun toggleSubjectCandidate(rawIndex: Int) = layerCutoutDelegate.toggleSubjectCandidate(rawIndex)
    fun applyCutoutBrushStroke(points: List<NormalizedPoint>, isErase: Boolean) = layerCutoutDelegate.applyCutoutBrushStroke(points, isErase)
    fun applyMagicWandTap(normX: Float, normY: Float) = layerCutoutDelegate.applyMagicWandTap(normX, normY)
    fun invertActiveMask() = layerCutoutDelegate.invertActiveMask()
    fun toggleActiveMaskEnabled() = layerCutoutDelegate.toggleActiveMaskEnabled()
    fun clearActiveMask() = layerCutoutDelegate.clearActiveMask()
    fun extractCutoutToNewLayer() = layerCutoutDelegate.extractCutoutToNewLayer()

    fun selectLayer(layerId: String) = layerCutoutDelegate.selectLayer(layerId)
    fun toggleLayerVisibility(layerId: String) = layerCutoutDelegate.toggleLayerVisibility(layerId)
    fun toggleLayerLock(layerId: String) = layerCutoutDelegate.toggleLayerLock(layerId)
    fun updateLayerOpacity(layerId: String, opacity: Float, pushUndo: Boolean = false) = layerCutoutDelegate.updateLayerOpacity(layerId, opacity, pushUndo)
    fun updateLayerBlendMode(layerId: String, blendMode: LayerBlendMode) = layerCutoutDelegate.updateLayerBlendMode(layerId, blendMode)
    fun updateLayerTransform(
        layerId: String,
        offsetX: Float? = null,
        offsetY: Float? = null,
        scale: Float? = null,
        rotationDegrees: Float? = null,
        flipHorizontal: Boolean? = null,
        pushUndo: Boolean = false,
    ) = layerCutoutDelegate.updateLayerTransform(layerId, offsetX, offsetY, scale, rotationDegrees, flipHorizontal, pushUndo)
    fun resetLayerTransform(layerId: String) = layerCutoutDelegate.resetLayerTransform(layerId)
    fun renameLayer(layerId: String, newName: String) = layerCutoutDelegate.renameLayer(layerId, newName)
    fun moveLayerUp(layerId: String) = layerCutoutDelegate.moveLayerUp(layerId)
    fun moveLayerDown(layerId: String) = layerCutoutDelegate.moveLayerDown(layerId)
    fun duplicateLayer(layerId: String) = layerCutoutDelegate.duplicateLayer(layerId)
    fun deleteLayer(layerId: String) = layerCutoutDelegate.deleteLayer(layerId)
    fun addSolidColorLayer(colorArgb: Int, placeBehind: Boolean = true, label: String = "Color Backdrop") =
        layerCutoutDelegate.addSolidColorLayer(colorArgb, placeBehind, label)
    fun addGradientLayer(startColorArgb: Int, endColorArgb: Int, angleDeg: Float = 135f, placeBehind: Boolean = true, label: String = "Gradient Backdrop") =
        layerCutoutDelegate.addGradientLayer(startColorArgb, endColorArgb, angleDeg, placeBehind, label)
    fun updateLayerColors(layerId: String, primaryArgb: Int, endArgb: Int? = null, angleDeg: Float? = null) =
        layerCutoutDelegate.updateLayerColors(layerId, primaryArgb, endArgb, angleDeg)
    fun addTextLayer(text: String, colorArgb: Int, withBackground: Boolean) =
        layerCutoutDelegate.addTextLayer(text, colorArgb, withBackground)
    fun importImageUriAsLayer(uri: Uri) = layerCutoutDelegate.importImageUriAsLayer(uri)
    fun importWorkspaceSourceAsLayer(source: ImageEditorSource) = layerCutoutDelegate.importWorkspaceSourceAsLayer(source)
    fun flattenVisibleLayers() = layerCutoutDelegate.flattenVisibleLayers()

    fun saveCutoutToWorkspace(
        options: CutoutExportOptions = _stateFlow.value.cutoutExportOptions,
        targetFolder: String = WorkspaceStorageEngine.FOLDER_CAPTURES,
        onSaved: ((WorkspaceArtifactEntity) -> Unit)? = null,
    ) = exportDelegate.saveCutoutToWorkspace(options, targetFolder, onSaved)

    fun exportCutoutToUri(destinationUri: Uri, options: CutoutExportOptions = _stateFlow.value.cutoutExportOptions) =
        exportDelegate.exportCutoutToUri(destinationUri, options)

    fun shareCutoutImage(options: CutoutExportOptions = _stateFlow.value.cutoutExportOptions) =
        exportDelegate.shareCutoutImage(options)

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
        renderDelegate.scheduleRender(debounceMs = if (pushUndo) 0L else 45L)
        exportDelegate.scheduleAutoSaveRecipe()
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
