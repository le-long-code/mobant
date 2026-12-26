package com.example.ui.editor

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import com.example.data.image.CutoutBackdropPreview
import com.example.data.image.CutoutBrushConfig
import com.example.data.image.CutoutEngineStatus
import com.example.data.image.CutoutExportOptions
import com.example.data.image.CutoutRefineConfig
import com.example.data.image.CutoutToolMode
import com.example.data.image.CutoutWandConfig
import com.example.data.image.EditorCachedSegmentation
import com.example.data.image.EditorLayer
import com.example.data.image.EditorLayerType
import com.example.data.image.ImageCutoutEngine
import com.example.data.image.ImageEditRecipe
import com.example.data.image.ImageEditorSource
import com.example.data.image.ImageLayerCompositor
import com.example.data.image.ImageProcessingEngine
import com.example.data.image.LayerBlendMode
import com.example.data.image.NormalizedPoint
import com.example.data.storage.ContentUriUtils
import com.example.ui.viewmodel.UiMessage
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Delegate owning all asynchronous cutout segmentation, mask brush/wand editing,
 * subject toggling, layer stack CRUD/reordering/transforming, image-layer importing,
 * and flatten-visible operations for [ImageEditorController].
 */
internal class ImageEditorLayerCutoutDelegate(
    private val application: Application,
    private val scope: CoroutineScope,
    private val stateFlow: MutableStateFlow<ImageEditorUiState>,
    private val renderDelegate: ImageEditorRenderDelegate,
    private val emitMessage: (UiMessage) -> Unit,
    private val updateRecipe: (pushUndo: Boolean, transform: (ImageEditRecipe) -> ImageEditRecipe) -> Unit,
) {
    private var cachedSegmentation: EditorCachedSegmentation? = null

    fun resetSessionCache() {
        cachedSegmentation = null
        stateFlow.update {
            it.copy(
                cutoutStatus = CutoutEngineStatus.IDLE,
                cutoutStatusMessage = null,
                cutoutCandidates = emptyList(),
                isCutoutBusy = false,
            )
        }
    }

    fun ensureDefaultLayersInitialized() {
        val state = stateFlow.value
        val source = state.source ?: return
        if (state.recipe.layers.isNotEmpty()) return
        val defaults = ImageLayerCompositor.buildDefaultLayers(
            baseName = source.displayName,
            hasMarkup = state.recipe.strokes.isNotEmpty(),
            legacyTextOverlays = state.recipe.textOverlays,
        )
        val defaultActiveId = defaults.firstOrNull { it.isBaseImage }?.id ?: defaults.lastOrNull()?.id
        updateRecipe(false) {
            it.copy(layers = defaults, activeLayerId = defaultActiveId)
        }
    }

    private fun ensureActiveImageLayerId(): String? {
        ensureDefaultLayersInitialized()
        val state = stateFlow.value
        val active = state.activeLayer
        if (active != null && active.type == EditorLayerType.IMAGE) return active.id
        return state.recipe.layers.lastOrNull { it.type == EditorLayerType.IMAGE }?.id
    }

    fun setCutoutToolMode(mode: CutoutToolMode) {
        stateFlow.update { it.copy(cutoutToolMode = mode) }
    }

    fun setCutoutBackdropPreview(backdrop: CutoutBackdropPreview) {
        stateFlow.update { it.copy(cutoutBackdropPreview = backdrop) }
        renderDelegate.scheduleRender(debounceMs = 0L)
    }

    fun updateBrushConfig(config: CutoutBrushConfig) {
        stateFlow.update { it.copy(cutoutBrushConfig = config.clamped()) }
    }

    fun updateWandConfig(config: CutoutWandConfig) {
        stateFlow.update { it.copy(cutoutWandConfig = config.clamped()) }
    }

    fun updateCutoutExportOptions(options: CutoutExportOptions) {
        stateFlow.update { it.copy(cutoutExportOptions = options) }
    }

    fun runAutoSubjectCutout() {
        ensureDefaultLayersInitialized()
        val targetLayerId = ensureActiveImageLayerId() ?: return
        val targetLayer = stateFlow.value.recipe.layers.firstOrNull { it.id == targetLayerId } ?: return
        val sourceBmp = resolveRawLayerBitmap(targetLayer) ?: return
        val refine = stateFlow.value.cutoutRefineConfig

        scope.launch {
            stateFlow.update {
                it.copy(
                    isCutoutBusy = true,
                    cutoutStatus = CutoutEngineStatus.DETECTING,
                    cutoutStatusMessage = "Analyzing subjects on-device…",
                )
            }
            val result = ImageCutoutEngine.runAutoSubjectCutout(sourceBmp, refine)
            if (result.status == CutoutEngineStatus.READY && result.maskBitmap != null) {
                cachedSegmentation = result.segmentation
                val maskPath = ImageCutoutEngine.saveMaskBitmap(application, result.maskBitmap, "auto_mask")
                renderDelegate.cacheMaskBitmap(maskPath, result.maskBitmap)
                updateRecipe(true) { recipe ->
                    recipe.copy(
                        layers = recipe.layers.map { l ->
                            if (l.id == targetLayerId) {
                                l.copy(maskRelativePath = maskPath, maskEnabled = true, maskInverted = false)
                            } else l
                        },
                        activeLayerId = targetLayerId,
                    )
                }
                stateFlow.update {
                    it.copy(
                        isCutoutBusy = false,
                        cutoutStatus = CutoutEngineStatus.READY,
                        cutoutCandidates = result.candidates,
                        cutoutStatusMessage = "Found ${result.candidates.size} subject(s). Refine with brush or export cutout.",
                    )
                }
                emitMessage(UiMessage.Snackbar("Cutout ready (${result.candidates.size} subject${if (result.candidates.size == 1) "" else "s"})"))
            } else {
                stateFlow.update {
                    it.copy(
                        isCutoutBusy = false,
                        cutoutStatus = result.status,
                        cutoutStatusMessage = result.errorMessage,
                    )
                }
                result.errorMessage?.let { emitMessage(UiMessage.Snackbar(it)) }
            }
        }
    }

    fun toggleSubjectCandidate(rawIndex: Int) {
        val seg = cachedSegmentation ?: return
        val current = stateFlow.value.cutoutCandidates
        if (current.isEmpty()) return
        val updated = current.map { c ->
            if (c.rawIndex == rawIndex) c.copy(selected = !c.selected) else c
        }
        val selectedIndices = updated.filter { it.selected }.map { it.rawIndex }.toSet()
        if (selectedIndices.isEmpty()) return
        stateFlow.update { it.copy(cutoutCandidates = updated) }
        rebuildMaskFromCache(seg, selectedIndices, stateFlow.value.cutoutRefineConfig)
    }

    fun updateRefineConfig(config: CutoutRefineConfig, commit: Boolean) {
        val clamped = config.clamped()
        stateFlow.update { it.copy(cutoutRefineConfig = clamped) }
        if (!commit) return
        val seg = cachedSegmentation ?: return
        val selectedIndices = stateFlow.value.cutoutCandidates.filter { it.selected }.map { it.rawIndex }.toSet()
        if (selectedIndices.isEmpty()) return
        rebuildMaskFromCache(seg, selectedIndices, clamped)
    }

    private fun rebuildMaskFromCache(
        seg: EditorCachedSegmentation,
        selectedIndices: Set<Int>,
        refine: CutoutRefineConfig,
    ) {
        val targetLayerId = ensureActiveImageLayerId() ?: return
        scope.launch {
            stateFlow.update { it.copy(isCutoutBusy = true) }
            val newMask = withContext(Dispatchers.Default) {
                ImageCutoutEngine.buildMaskFromSegmentation(seg, selectedIndices, refine)
            }
            val maskPath = ImageCutoutEngine.saveMaskBitmap(application, newMask, "refine_mask")
            renderDelegate.cacheMaskBitmap(maskPath, newMask)
            updateRecipe(true) { recipe ->
                recipe.copy(
                    layers = recipe.layers.map { l ->
                        if (l.id == targetLayerId) l.copy(maskRelativePath = maskPath, maskEnabled = true) else l
                    },
                )
            }
            stateFlow.update { it.copy(isCutoutBusy = false) }
        }
    }

    fun applyCutoutBrushStroke(points: List<NormalizedPoint>, isErase: Boolean) {
        if (points.isEmpty()) return
        ensureDefaultLayersInitialized()
        val targetLayerId = ensureActiveImageLayerId() ?: return
        val targetLayer = stateFlow.value.recipe.layers.firstOrNull { it.id == targetLayerId } ?: return
        val sourceBmp = resolveRawLayerBitmap(targetLayer) ?: return
        val brush = stateFlow.value.cutoutBrushConfig

        scope.launch {
            stateFlow.update { it.copy(isCutoutBusy = true) }
            val existingMask = targetLayer.maskRelativePath?.let { renderDelegate.getOrLoadMaskBitmap(it) }
                ?: ImageCutoutEngine.createOpaqueMask(sourceBmp.width, sourceBmp.height)
            val updatedMask = withContext(Dispatchers.Default) {
                // Convert normalized points if mask is inverted so user's visual Keep/Erase stays intuitive
                val effectiveErase = if (targetLayer.maskInverted) !isErase else isErase
                ImageCutoutEngine.applyBrushStrokeToMask(
                    existingMask = existingMask,
                    points = points,
                    brush = brush,
                    isErase = effectiveErase,
                )
            }
            val maskPath = ImageCutoutEngine.saveMaskBitmap(application, updatedMask, "brush_mask")
            renderDelegate.cacheMaskBitmap(maskPath, updatedMask)
            updateRecipe(true) { recipe ->
                recipe.copy(
                    layers = recipe.layers.map { l ->
                        if (l.id == targetLayerId) l.copy(maskRelativePath = maskPath, maskEnabled = true) else l
                    },
                    activeLayerId = targetLayerId,
                )
            }
            stateFlow.update {
                it.copy(
                    isCutoutBusy = false,
                    cutoutStatus = CutoutEngineStatus.READY,
                    cutoutStatusMessage = if (isErase) "Erased area from cutout mask" else "Restored area to cutout mask",
                )
            }
        }
    }

    fun applyMagicWandTap(normX: Float, normY: Float) {
        ensureDefaultLayersInitialized()
        val targetLayerId = ensureActiveImageLayerId() ?: return
        val targetLayer = stateFlow.value.recipe.layers.firstOrNull { it.id == targetLayerId } ?: return
        val sourceBmp = resolveRawLayerBitmap(targetLayer) ?: return
        val wandCfg = stateFlow.value.cutoutWandConfig

        scope.launch {
            stateFlow.update { it.copy(isCutoutBusy = true) }
            val existingMask = targetLayer.maskRelativePath?.let { renderDelegate.getOrLoadMaskBitmap(it) }
            val updatedMask = withContext(Dispatchers.Default) {
                ImageCutoutEngine.applyMagicWandToMask(
                    source = sourceBmp,
                    existingMask = existingMask,
                    normX = normX,
                    normY = normY,
                    config = wandCfg,
                )
            }
            val maskPath = ImageCutoutEngine.saveMaskBitmap(application, updatedMask, "wand_mask")
            renderDelegate.cacheMaskBitmap(maskPath, updatedMask)
            updateRecipe(true) { recipe ->
                recipe.copy(
                    layers = recipe.layers.map { l ->
                        if (l.id == targetLayerId) {
                            l.copy(maskRelativePath = maskPath, maskEnabled = true, maskInverted = false)
                        } else l
                    },
                    activeLayerId = targetLayerId,
                )
            }
            stateFlow.update {
                it.copy(
                    isCutoutBusy = false,
                    cutoutStatus = CutoutEngineStatus.READY,
                    cutoutStatusMessage = "Removed matching background color (Tol ${(wandCfg.tolerance * 100).toInt()}%)",
                )
            }
        }
    }

    fun invertActiveMask() {
        val targetLayerId = ensureActiveImageLayerId() ?: return
        val targetLayer = stateFlow.value.recipe.layers.firstOrNull { it.id == targetLayerId } ?: return
        if (targetLayer.maskRelativePath.isNullOrBlank()) return
        updateRecipe(true) { recipe ->
            recipe.copy(
                layers = recipe.layers.map { l ->
                    if (l.id == targetLayerId) l.copy(maskInverted = !l.maskInverted, maskEnabled = true) else l
                },
            )
        }
    }

    fun toggleActiveMaskEnabled() {
        val targetLayerId = ensureActiveImageLayerId() ?: return
        updateRecipe(true) { recipe ->
            recipe.copy(
                layers = recipe.layers.map { l ->
                    if (l.id == targetLayerId && !l.maskRelativePath.isNullOrBlank()) {
                        l.copy(maskEnabled = !l.maskEnabled)
                    } else l
                },
            )
        }
    }

    fun clearActiveMask() {
        val targetLayerId = ensureActiveImageLayerId() ?: return
        updateRecipe(true) { recipe ->
            recipe.copy(
                layers = recipe.layers.map { l ->
                    if (l.id == targetLayerId) {
                        l.copy(maskRelativePath = null, maskInverted = false, maskEnabled = true)
                    } else l
                },
            )
        }
        stateFlow.update {
            it.copy(
                cutoutStatus = CutoutEngineStatus.IDLE,
                cutoutCandidates = emptyList(),
                cutoutStatusMessage = null,
            )
        }
    }

    /**
     * Promotes the current cutout into its own movable/scalable layer above an intact copy
     * of the original image so the user can swap backgrounds, blur the backdrop, or arrange layers.
     */
    fun extractCutoutToNewLayer() {
        ensureDefaultLayersInitialized()
        val state = stateFlow.value
        val sourceLayer = state.activeLayer?.takeIf { it.type == EditorLayerType.IMAGE && it.hasCutoutMask }
            ?: state.recipe.layers.lastOrNull { it.type == EditorLayerType.IMAGE && it.hasCutoutMask }
            ?: return
        val sourceBmp = resolveRawLayerBitmap(sourceLayer) ?: return
        val maskBmp = sourceLayer.maskRelativePath?.let { renderDelegate.getOrLoadMaskBitmap(it) } ?: return

        scope.launch {
            stateFlow.update { it.copy(isCutoutBusy = true) }
            val savedPath = withContext(Dispatchers.Default) {
                val cutout = ImageCutoutEngine.applyMaskToBitmap(sourceBmp, maskBmp, invert = sourceLayer.maskInverted)
                val path = ImageCutoutEngine.saveLayerImageBitmap(application, cutout, "cutout_layer")
                renderDelegate.cacheLayerBitmap(path, cutout)
                path
            }
            val newId = "cutout_${UUID.randomUUID().toString().take(8)}"
            val newLayer = EditorLayer(
                id = newId,
                name = "${sourceLayer.name} Cutout",
                type = EditorLayerType.IMAGE,
                isBaseImage = false,
                sourceRelativePath = savedPath,
            )
            updateRecipe(true) { recipe ->
                val clearedBase = recipe.layers.map { l ->
                    if (l.id == sourceLayer.id && l.isBaseImage) {
                        l.copy(maskRelativePath = null, maskInverted = false)
                    } else l
                }
                recipe.copy(
                    layers = clearedBase + newLayer,
                    activeLayerId = newId,
                )
            }
            stateFlow.update { it.copy(isCutoutBusy = false, activeTab = EditorToolTab.LAYERS) }
            emitMessage(UiMessage.Snackbar("Extracted cutout to new layer"))
        }
    }

    // ---- Layer CRUD & Management ----

    fun selectLayer(layerId: String) {
        updateRecipe(false) { it.copy(activeLayerId = layerId) }
    }

    fun toggleLayerVisibility(layerId: String) {
        updateRecipe(true) { recipe ->
            recipe.copy(
                layers = recipe.layers.map { l ->
                    if (l.id == layerId) l.copy(visible = !l.visible) else l
                },
            )
        }
    }

    fun toggleLayerLock(layerId: String) {
        updateRecipe(true) { recipe ->
            recipe.copy(
                layers = recipe.layers.map { l ->
                    if (l.id == layerId) l.copy(locked = !l.locked) else l
                },
            )
        }
    }

    fun updateLayerOpacity(layerId: String, opacity: Float, pushUndo: Boolean = false) {
        updateRecipe(pushUndo) { recipe ->
            recipe.copy(
                layers = recipe.layers.map { l ->
                    if (l.id == layerId) l.copy(opacity = opacity.coerceIn(0f, 1f)) else l
                },
            )
        }
    }

    fun updateLayerBlendMode(layerId: String, blendMode: LayerBlendMode) {
        updateRecipe(true) { recipe ->
            recipe.copy(
                layers = recipe.layers.map { l ->
                    if (l.id == layerId) l.copy(blendMode = blendMode) else l
                },
            )
        }
    }

    fun updateLayerTransform(
        layerId: String,
        offsetX: Float? = null,
        offsetY: Float? = null,
        scale: Float? = null,
        rotationDegrees: Float? = null,
        flipHorizontal: Boolean? = null,
        pushUndo: Boolean = false,
    ) {
        updateRecipe(pushUndo) { recipe ->
            recipe.copy(
                layers = recipe.layers.map { l ->
                    if (l.id == layerId && !l.locked) {
                        l.copy(
                            offsetX = (offsetX ?: l.offsetX).coerceIn(-1.2f, 1.2f),
                            offsetY = (offsetY ?: l.offsetY).coerceIn(-1.2f, 1.2f),
                            scale = (scale ?: l.scale).coerceIn(0.15f, 4f),
                            rotationDegrees = (rotationDegrees ?: l.rotationDegrees).coerceIn(-180f, 180f),
                            flipHorizontal = flipHorizontal ?: l.flipHorizontal,
                        )
                    } else l
                },
            )
        }
    }

    fun resetLayerTransform(layerId: String) {
        updateLayerTransform(
            layerId = layerId,
            offsetX = 0f,
            offsetY = 0f,
            scale = 1f,
            rotationDegrees = 0f,
            flipHorizontal = false,
            pushUndo = true,
        )
    }

    fun renameLayer(layerId: String, newName: String) {
        val clean = newName.trim().take(32)
        if (clean.isEmpty()) return
        updateRecipe(true) { recipe ->
            recipe.copy(
                layers = recipe.layers.map { l ->
                    if (l.id == layerId) l.copy(name = clean) else l
                },
            )
        }
    }

    fun moveLayerUp(layerId: String) {
        updateRecipe(true) { recipe ->
            val idx = recipe.layers.indexOfFirst { it.id == layerId }
            if (idx < 0 || idx >= recipe.layers.lastIndex) return@updateRecipe recipe
            val mutable = recipe.layers.toMutableList()
            val item = mutable.removeAt(idx)
            mutable.add(idx + 1, item)
            recipe.copy(layers = mutable)
        }
    }

    fun moveLayerDown(layerId: String) {
        updateRecipe(true) { recipe ->
            val idx = recipe.layers.indexOfFirst { it.id == layerId }
            if (idx <= 0) return@updateRecipe recipe
            val mutable = recipe.layers.toMutableList()
            val item = mutable.removeAt(idx)
            mutable.add(idx - 1, item)
            recipe.copy(layers = mutable)
        }
    }

    fun duplicateLayer(layerId: String) {
        updateRecipe(true) { recipe ->
            val idx = recipe.layers.indexOfFirst { it.id == layerId }
            if (idx < 0) return@updateRecipe recipe
            val orig = recipe.layers[idx]
            val copy = orig.copy(
                id = "layer_${UUID.randomUUID().toString().take(8)}",
                name = "${orig.name} Copy",
                isBaseImage = orig.isBaseImage,
                offsetX = if (orig.isBaseImage) orig.offsetX else (orig.offsetX + 0.04f).coerceIn(-1f, 1f),
                offsetY = if (orig.isBaseImage) orig.offsetY else (orig.offsetY + 0.04f).coerceIn(-1f, 1f),
            )
            val mutable = recipe.layers.toMutableList()
            mutable.add(idx + 1, copy)
            recipe.copy(layers = mutable, activeLayerId = copy.id)
        }
    }

    fun deleteLayer(layerId: String) {
        updateRecipe(true) { recipe ->
            if (recipe.layers.size <= 1) return@updateRecipe recipe
            val remaining = recipe.layers.filterNot { it.id == layerId }
            val nextActive = if (recipe.activeLayerId == layerId) remaining.lastOrNull()?.id else recipe.activeLayerId
            recipe.copy(layers = remaining, activeLayerId = nextActive)
        }
    }

    fun addSolidColorLayer(colorArgb: Int, placeBehind: Boolean = true, label: String = "Color Backdrop") {
        ensureDefaultLayersInitialized()
        val newLayer = EditorLayer(
            id = "bg_${UUID.randomUUID().toString().take(8)}",
            name = label,
            type = EditorLayerType.SOLID_COLOR,
            solidColorArgb = colorArgb,
        )
        updateRecipe(true) { recipe ->
            val next = if (placeBehind) listOf(newLayer) + recipe.layers else recipe.layers + newLayer
            recipe.copy(layers = next, activeLayerId = newLayer.id)
        }
    }

    fun addGradientLayer(
        startColorArgb: Int,
        endColorArgb: Int,
        angleDeg: Float = 135f,
        placeBehind: Boolean = true,
        label: String = "Gradient Backdrop",
    ) {
        ensureDefaultLayersInitialized()
        val newLayer = EditorLayer(
            id = "grad_${UUID.randomUUID().toString().take(8)}",
            name = label,
            type = EditorLayerType.GRADIENT,
            solidColorArgb = startColorArgb,
            gradientEndColorArgb = endColorArgb,
            gradientAngleDeg = angleDeg,
        )
        updateRecipe(true) { recipe ->
            val next = if (placeBehind) listOf(newLayer) + recipe.layers else recipe.layers + newLayer
            recipe.copy(layers = next, activeLayerId = newLayer.id)
        }
    }

    fun updateLayerColors(layerId: String, primaryArgb: Int, endArgb: Int? = null, angleDeg: Float? = null) {
        updateRecipe(true) { recipe ->
            recipe.copy(
                layers = recipe.layers.map { l ->
                    if (l.id == layerId) {
                        l.copy(
                            solidColorArgb = primaryArgb,
                            gradientEndColorArgb = endArgb ?: l.gradientEndColorArgb,
                            gradientAngleDeg = angleDeg ?: l.gradientAngleDeg,
                        )
                    } else l
                },
            )
        }
    }

    fun addTextLayer(text: String, colorArgb: Int, withBackground: Boolean) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        ensureDefaultLayersInitialized()
        val newLayer = EditorLayer(
            id = "txt_${UUID.randomUUID().toString().take(8)}",
            name = clean.take(20),
            type = EditorLayerType.TEXT,
            textContent = clean,
            textColorArgb = colorArgb,
            textWithBackground = withBackground,
        )
        updateRecipe(true) { recipe ->
            recipe.copy(layers = recipe.layers + newLayer, activeLayerId = newLayer.id)
        }
    }

    fun importImageUriAsLayer(uri: Uri) {
        ensureDefaultLayersInitialized()
        scope.launch {
            stateFlow.update { it.copy(isSaving = true) }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val name = ContentUriUtils.queryDisplayName(application, uri) ?: "Image Layer"
                    val tempSource = ImageEditorSource.ExternalUri(uri, name, "Layer Import")
                    val bmp = ImageProcessingEngine.loadBitmap(application, tempSource, ImageProcessingEngine.PREVIEW_MAX_EDGE)
                        ?: error("Unable to decode selected image")
                    val path = ImageCutoutEngine.saveLayerImageBitmap(application, bmp, "import_layer")
                    renderDelegate.cacheLayerBitmap(path, bmp)
                    name.substringBeforeLast('.', name).take(22) to path
                }
            }
            stateFlow.update { it.copy(isSaving = false) }
            result.onSuccess { (label, path) ->
                val newLayer = EditorLayer(
                    id = "img_${UUID.randomUUID().toString().take(8)}",
                    name = label.ifBlank { "Image Layer" },
                    type = EditorLayerType.IMAGE,
                    sourceRelativePath = path,
                )
                updateRecipe(true) { recipe ->
                    recipe.copy(layers = recipe.layers + newLayer, activeLayerId = newLayer.id)
                }
                emitMessage(UiMessage.Snackbar("Added layer '$label'"))
            }.onFailure { err ->
                emitMessage(UiMessage.Snackbar("Import failed: ${err.message ?: "error"}"))
            }
        }
    }

    fun importWorkspaceSourceAsLayer(source: ImageEditorSource) {
        ensureDefaultLayersInitialized()
        scope.launch {
            stateFlow.update { it.copy(isSaving = true) }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val bmp = ImageProcessingEngine.loadBitmap(application, source, ImageProcessingEngine.PREVIEW_MAX_EDGE)
                        ?: error("Unable to decode image")
                    val path = ImageCutoutEngine.saveLayerImageBitmap(application, bmp, "ws_layer")
                    renderDelegate.cacheLayerBitmap(path, bmp)
                    source.displayName.substringBeforeLast('.', source.displayName).take(22) to path
                }
            }
            stateFlow.update { it.copy(isSaving = false) }
            result.onSuccess { (label, path) ->
                val newLayer = EditorLayer(
                    id = "img_${UUID.randomUUID().toString().take(8)}",
                    name = label.ifBlank { "Image Layer" },
                    type = EditorLayerType.IMAGE,
                    sourceRelativePath = path,
                )
                updateRecipe(true) { recipe ->
                    recipe.copy(layers = recipe.layers + newLayer, activeLayerId = newLayer.id)
                }
                emitMessage(UiMessage.Snackbar("Added layer '$label'"))
            }.onFailure { err ->
                emitMessage(UiMessage.Snackbar("Import failed: ${err.message ?: "error"}"))
            }
        }
    }

    fun flattenVisibleLayers() {
        val state = stateFlow.value
        val base = renderDelegate.basePreviewBitmap ?: return
        if (state.recipe.layers.size <= 1) return
        scope.launch {
            stateFlow.update { it.copy(isSaving = true) }
            val flattenedPath = withContext(Dispatchers.Default) {
                val composited = ImageProcessingEngine.renderFullPipeline(
                    source = base,
                    recipe = state.recipe,
                    includeOverlays = true,
                    resolveLayerBitmap = renderDelegate::getOrLoadLayerBitmap,
                    resolveMaskBitmap = renderDelegate::getOrLoadMaskBitmap,
                )
                val path = ImageCutoutEngine.saveLayerImageBitmap(application, composited, "flattened")
                renderDelegate.cacheLayerBitmap(path, composited)
                path
            }
            val flatLayer = EditorLayer(
                id = "flat_${UUID.randomUUID().toString().take(8)}",
                name = "Flattened Layer",
                type = EditorLayerType.IMAGE,
                isBaseImage = false,
                sourceRelativePath = flattenedPath,
            )
            updateRecipe(true) { recipe ->
                recipe.copy(
                    layers = listOf(flatLayer),
                    activeLayerId = flatLayer.id,
                    strokes = emptyList(),
                    textOverlays = emptyList(),
                )
            }
            stateFlow.update { it.copy(isSaving = false) }
            emitMessage(UiMessage.Snackbar("Flattened visible layers"))
        }
    }

    private fun resolveRawLayerBitmap(layer: EditorLayer): Bitmap? {
        return when {
            layer.isBaseImage -> renderDelegate.preCropBitmap.value ?: renderDelegate.basePreviewBitmap
            !layer.sourceRelativePath.isNullOrBlank() -> renderDelegate.getOrLoadLayerBitmap(layer.sourceRelativePath)
            else -> null
        }
    }
}
