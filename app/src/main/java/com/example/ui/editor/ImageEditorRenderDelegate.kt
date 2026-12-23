package com.example.ui.editor

import android.graphics.Bitmap
import com.example.data.image.ImageAdjustments
import com.example.data.image.ImageFilterPreset
import com.example.data.image.ImageProcessingEngine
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
 * Owns preview bitmap state, debounced off-main-thread rendering, and filter thumbnail
 * generation for [ImageEditorController].
 */
internal class ImageEditorRenderDelegate(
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

    var basePreviewBitmap: Bitmap? = null
        private set

    private var renderJob: Job? = null

    fun clear() {
        renderJob?.cancel()
        basePreviewBitmap = null
        _originalBitmap.value = null
        _previewBitmap.value = null
        _preCropBitmap.value = null
        _filterThumbnails.value = emptyMap()
    }

    fun setBaseBitmap(bitmap: Bitmap) {
        basePreviewBitmap = bitmap
        _originalBitmap.value = bitmap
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

            stateFlow.update {
                it.copy(
                    outputWidth = estOutW,
                    outputHeight = estOutH,
                    histogram = rendered.third,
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
}
