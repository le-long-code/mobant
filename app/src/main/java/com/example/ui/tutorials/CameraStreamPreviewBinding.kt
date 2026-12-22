package com.example.ui.tutorials

import android.content.Context
import android.graphics.Bitmap
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.example.core.camera.CameraStreamSettings
import java.util.concurrent.ExecutorService
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Rebinds CameraX [Preview] and [ImageAnalysis] whenever the camera lens, resolution preset,
 * or aspect ratio changes, and safely caches rotated frames for manual snaps or auto-capture.
 */
@Composable
internal fun CameraStreamBindingEffect(
    context: Context,
    lifecycleOwner: LifecycleOwner,
    previewView: PreviewView,
    analysisExecutor: ExecutorService,
    useFrontCamera: Boolean,
    streamSettings: CameraStreamSettings,
    frameLock: Any,
    latestFrameRef: Array<Bitmap?>,
    lastCacheTimeRef: LongArray,
    snapRequested: AtomicBoolean,
    scope: CoroutineScope,
    onFrameDims: (String) -> Unit,
    onSnapFrameReady: suspend () -> Unit,
    onCameraBound: (Camera) -> Unit,
    onCameraCleared: () -> Unit,
    onCameraError: (String?) -> Unit,
) {
    DisposableEffect(
        lifecycleOwner,
        useFrontCamera,
        streamSettings.resolution,
        streamSettings.aspectRatio,
    ) {
        val providerFuture = ProcessCameraProvider.getInstance(context)
        val listener = Runnable {
            runCatching {
                val cameraProvider = providerFuture.get()
                val resolutionSelector = streamSettings.resolution.toResolutionSelector(streamSettings.aspectRatio)
                val preview = Preview.Builder()
                    .setResolutionSelector(resolutionSelector)
                    .build()
                    .also { it.surfaceProvider = previewView.surfaceProvider }

                val imageAnalysis = ImageAnalysis.Builder()
                    .setResolutionSelector(resolutionSelector)
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()

                imageAnalysis.setAnalyzer(analysisExecutor) { imageProxy ->
                    try {
                        val now = System.currentTimeMillis()
                        val needImmediate = snapRequested.get()
                        val hasCached = synchronized(frameLock) { latestFrameRef[0] != null }
                        if (!hasCached || needImmediate || now - lastCacheTimeRef[0] >= 250L) {
                            val shouldMirror = useFrontCamera && streamSettings.mirrorFrontCamera
                            val rotated = imageProxyToRotatedBitmap(imageProxy, mirrorHorizontal = shouldMirror)
                            if (rotated != null) {
                                onFrameDims("${rotated.width}×${rotated.height}")
                                synchronized(frameLock) {
                                    latestFrameRef[0]?.let { old -> if (!old.isRecycled) old.recycle() }
                                    latestFrameRef[0] = rotated
                                    lastCacheTimeRef[0] = now
                                }
                                if (snapRequested.compareAndSet(true, false)) {
                                    scope.launch { onSnapFrameReady() }
                                }
                            }
                        }
                    } finally {
                        imageProxy.close()
                    }
                }

                val selector = if (useFrontCamera) {
                    CameraSelector.DEFAULT_FRONT_CAMERA
                } else {
                    CameraSelector.DEFAULT_BACK_CAMERA
                }
                cameraProvider.unbindAll()
                val cam = cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    selector,
                    preview,
                    imageAnalysis,
                )
                onCameraBound(cam)
                onCameraError(null)
            }.onFailure { err ->
                onCameraError(err.message ?: "Unable to start CameraX preview")
            }
        }
        providerFuture.addListener(listener, ContextCompat.getMainExecutor(context))

        onDispose {
            runCatching {
                if (providerFuture.isDone) {
                    providerFuture.get().unbindAll()
                }
            }
            onCameraCleared()
        }
    }
}
