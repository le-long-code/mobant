package com.example.ui.editor

import android.app.Application
import android.graphics.Bitmap
import com.example.data.image.CutoutBackdropPreview
import com.example.data.image.ImageAdjustments
import com.example.data.image.ImageCutoutEngine
import com.example.data.image.ImageFilterPreset
import com.example.data.image.ImageLayerCompositor
import com.example.data.image.ImageProcessingEngine
import java.util.concurrent.ConcurrentHashMap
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
 * Owns preview bitmap state, debounced off-main-thread rendering, layer/mask bitmap caches,
 * layer thumbnails, and filter thumbnail generation for [ImageEditorController].
 */
internal class ImageEditorRenderDelegate(
    private val application: Application,
    private val scope: CoroutineScope,
    private val stateFlow: MutableStateFlow<ImageEditorUiState>,
) {
    private val _previewBitmap = MutableStateFlow<Bitmap?>(null)
    val previewBitmap: StateFlow<Bitmap?> = _previewBitmap.asStateFlow()

    private val _preCropBitmap = MutableStateFlow<Bitmap?>(null)
    val preCropBitmap: StateFlow<Bitmap?> = _preCropBitmap.asStateFlow()

    private val _originalBitmap = MutableStateFlow<Bitmap?>(null)
    val originalBitmap: StateFlow<Bitmap?> = _originalBitmap.asStateFlow()

    private val _filterThumbnails = MutableStateFlow<Map<ImageFilterPreset, Bitmap>>(emptyMap())
    val filterThumbnails: StateFlow<Map<ImageFilterPreset, Bitmap>> = _filterThumbnails.asStateFlow()

    private val _layerThumbnails = MutableStateFlow<Map<String, Bitmap>>(emptyMap())
    val layerThumbnails: StateFlow<Map<String, Bitmap>> = _layerThumbnails.asStateFlow()

    var basePreviewBitmap: Bitmap? = null
        private set

    private val layerBitmapCache = ConcurrentHashMap<String, Bitmap>()
    private val maskBitmapCache = ConcurrentHashMap<String, Bitmap>()

    private var renderJob: Job? = null

    fun clear() {
        renderJob?.cancel()
        basePreviewBitmap = null
        _originalBitmap.value = null
        _previewBitmap.value = null
        _preCropBitmap.value = null
        _filterThumbnails.value = emptyMap()
        _layerThumbnails.value = emptyMap()
        layerBitmapCache.clear()
        maskBitmapCache.clear()
    }

    fun setBaseBitmap(bitmap: Bitmap) {
        basePreviewBitmap = bitmap
        _originalBitmap.value = bitmap
    }

    fun cacheMaskBitmap(relativePath: String, bitmap: Bitmap) {
        maskBitmapCache[relativePath] = bitmap
    }

    fun cacheLayerBitmap(relativePath: String, bitmap: Bitmap) {
        layerBitmapCache[relativePath] = bitmap
    }

    fun getOrLoadMaskBitmap(relativePath: String): Bitmap? {
        maskBitmapCache[relativePath]?.takeIf { !it.isRecycled }?.let { return it }
        return ImageCutoutEngine.loadMaskBitmap(application, relativePath)?.also {
            maskBitmapCache[relativePath] = it
        }
    }

    fun getOrLoadLayerBitmap(relativePath: String): Bitmap? {
        layerBitmapCache[relativePath]?.takeIf { !it.isRecycled }?.let { return it }
        return ImageCutoutEngine.loadLayerImageBitmap(application, relativePath)?.also {
            layerBitmapCache[relativePath] = it
        }
    }

    fun scheduleRender(debounceMs: Long) {
        val base = basePreviewBitmap ?: return
        renderJob?.cancel()
        renderJob = scope.launch {
            if (debounceMs > 0L) delay(debounceMs)
            val snapshot = stateFlow.value
            val recipe = snapshot.recipe
            stateFlow.update { it.copy(isProcessingPreview = true) }

            val rendered = withContext(Dispatchers.Default) {
                val preCrop = ImageProcessingEngine.renderPreCropPreview(base, recipe)
                val composited = ImageProcessingEngine.renderFullPipeline(
                    source = base,
                    recipe = recipe,
                    includeOverlays = true,
                    resolveLayerBitmap = ::getOrLoadLayerBitmap,
                    resolveMaskBitmap = ::getOrLoadMaskBitmap,
                )
                val previewWithBackdrop = if (
                    snapshot.activeTab == EditorToolTab.CUTOUT &&
                    snapshot.cutoutBackdropPreview != CutoutBackdropPreview.CHECKER
                ) {
                    ImageCutoutEngine.buildCutoutPreviewWithBackdrop(composited, snapshot.cutoutBackdropPreview)
                } else {
                    composited
                }
                val histogram = if (snapshot.showHistogram) {
                    ImageProcessingEngine.computeHistogram(previewWithBackdrop)
                } else {
                    snapshot.histogram
                }
                val thumbs = if (recipe.layers.isNotEmpty() &&
                    (snapshot.activeTab == EditorToolTab.LAYERS || snapshot.activeTab == EditorToolTab.CUTOUT)
                ) {
                    val map = LinkedHashMap<String, Bitmap>()
                    for (layer in recipe.layers) {
                        map[layer.id] = ImageLayerCompositor.renderLayerThumbnail(
                            layer = layer,
                            gradedBase = preCrop,
                            resolveLayerBitmap = ::getOrLoadLayerBitmap,
                            resolveMaskBitmap = ::getOrLoadMaskBitmap,
                            sizePx = 88,
                        )
                    }
                    map
                } else {
                    null
                }
                RenderResult(preCrop, previewWithBackdrop, histogram, thumbs)
            }

            _preCropBitmap.value = rendered.preCrop
            _previewBitmap.value = rendered.finalPreview
            rendered.layerThumbs?.let { _layerThumbnails.value = it }

            val scaleToOrig = if (base.width > 0) snapshot.originalWidth.toFloat() / base.width.toFloat() else 1f
            val estOutW = (rendered.finalPreview.width * scaleToOrig).toInt().coerceAtLeast(1)
            val estOutH = (rendered.finalPreview.height * scaleToOrig).toInt().coerceAtLeast(1)

            stateFlow.update {
                it.copy(
                    outputWidth = estOutW,
                    outputHeight = estOutH,
                    histogram = rendered.histogram,
                    isProcessingPreview = false,
                )
            }
        }
    }

    fun generateFilterThumbnails(base: Bitmap) {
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

    private data class RenderResult(
        val preCrop: Bitmap,
        val finalPreview: Bitmap,
        val histogram: com.example.data.image.ImageHistogram?,
        val layerThumbs: Map<String, Bitmap>?,
    )
}
