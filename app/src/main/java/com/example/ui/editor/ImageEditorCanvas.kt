package com.example.ui.editor

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.data.image.CutoutToolMode
import com.example.data.image.MarkupTool
import com.example.data.image.NormalizedCropRect
import com.example.data.image.NormalizedPoint

@Composable
fun ImageEditorCanvasStage(
    editorState: ImageEditorUiState,
    previewBitmap: Bitmap?,
    preCropBitmap: Bitmap?,
    originalBitmap: Bitmap?,
    onCropRectChange: (NormalizedCropRect, Boolean) -> Unit,
    onAddStroke: (MarkupTool, Int, Float, List<NormalizedPoint>) -> Unit,
    onTapForText: () -> Unit,
    onMoveTextOverlay: (Long, Float, Float, Boolean) -> Unit,
    onCutoutBrushStroke: (List<NormalizedPoint>, Boolean) -> Unit,
    onCutoutWandTap: (Float, Float) -> Unit,
    onDragActiveLayer: (Float, Float, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeTab = editorState.activeTab
    val showingCrop = activeTab == EditorToolTab.CROP && !editorState.compareOriginal
    val showingMarkup = activeTab == EditorToolTab.MARKUP && !editorState.compareOriginal
    val showingCutout = activeTab == EditorToolTab.CUTOUT && !editorState.compareOriginal
    val showingLayers = activeTab == EditorToolTab.LAYERS && !editorState.compareOriginal
    val disablePinchZoom = showingCrop || showingMarkup || showingCutout || showingLayers

    val displayBitmap = when {
        editorState.compareOriginal && originalBitmap != null -> originalBitmap
        showingCrop && preCropBitmap != null -> preCropBitmap
        else -> previewBitmap ?: originalBitmap
    }

    var zoomScale by remember(editorState.source) { mutableFloatStateOf(1f) }
    var panOffset by remember(editorState.source) { mutableStateOf(Offset.Zero) }

    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(22.dp))
            .testTag("editor_canvas_stage"),
        color = Color(0xFF0A0F16),
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            // Subtle darkroom checkerboard backdrop
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cell = 18.dp.toPx()
                val cols = (size.width / cell).toInt() + 1
                val rows = (size.height / cell).toInt() + 1
                val c1 = Color(0xFF101722)
                val c2 = Color(0xFF151E2C)
                for (r in 0..rows) {
                    for (c in 0..cols) {
                        if ((r + c) % 2 == 0) {
                            drawRect(
                                color = c1,
                                topLeft = Offset(c * cell, r * cell),
                                size = Size(cell, cell),
                            )
                        } else {
                            drawRect(
                                color = c2,
                                topLeft = Offset(c * cell, r * cell),
                                size = Size(cell, cell),
                            )
                        }
                    }
                }
            }

            if (displayBitmap != null && !displayBitmap.isRecycled) {
                val bmpAspect = displayBitmap.width.toFloat() / displayBitmap.height.coerceAtLeast(1).toFloat()

                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(14.dp)
                        .pointerInput(disablePinchZoom) {
                            if (!disablePinchZoom) {
                                detectTransformGestures { _, pan, zoom, _ ->
                                    val newScale = (zoomScale * zoom).coerceIn(1f, 4f)
                                    zoomScale = newScale
                                    panOffset = if (newScale > 1.02f) {
                                        Offset(
                                            x = (panOffset.x + pan.x).coerceIn(-600f, 600f),
                                            y = (panOffset.y + pan.y).coerceIn(-600f, 600f),
                                        )
                                    } else {
                                        Offset.Zero
                                    }
                                }
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (maxWidth > 0.dp && maxHeight > 0.dp) {
                        val containerRatio = maxWidth.value / maxHeight.value
                        val imageBoxMod = if (bmpAspect >= containerRatio) {
                            Modifier
                                .fillMaxWidth()
                                .aspectRatio(bmpAspect)
                        } else {
                            Modifier
                                .height(maxHeight)
                                .aspectRatio(bmpAspect)
                        }
                        val imageBitmap = remember(displayBitmap) { displayBitmap.asImageBitmap() }

                        Box(
                            modifier = imageBoxMod.graphicsLayer {
                                if (!disablePinchZoom) {
                                    scaleX = zoomScale
                                    scaleY = zoomScale
                                    translationX = panOffset.x
                                    translationY = panOffset.y
                                }
                            },
                        ) {
                            Image(
                                bitmap = imageBitmap,
                                contentDescription = "Edited image preview for ${editorState.source?.displayName.orEmpty()}",
                                contentScale = ContentScale.FillBounds,
                                modifier = Modifier.fillMaxSize(),
                            )

                            if (showingCrop) {
                                CropOverlayLayer(
                                    cropRect = editorState.recipe.cropRect,
                                    aspectRatioLock = editorState.recipe.cropAspectRatio.ratio,
                                    imageAspectRatio = bmpAspect,
                                    onCropChange = onCropRectChange,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }

                            if (showingMarkup) {
                                MarkupDrawingLayer(
                                    activeTool = editorState.activeMarkupTool,
                                    activeColorArgb = editorState.activeMarkupColorArgb,
                                    activeStrokeFraction = editorState.activeStrokeWidthFraction,
                                    textOverlays = editorState.recipe.textOverlays,
                                    onAddStroke = onAddStroke,
                                    onTapForText = onTapForText,
                                    onMoveTextOverlay = onMoveTextOverlay,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }

                            if (showingCutout) {
                                CutoutInteractiveOverlay(
                                    mode = editorState.cutoutToolMode,
                                    brushConfig = editorState.cutoutBrushConfig,
                                    enabled = !editorState.isCutoutBusy,
                                    onBrushStrokeComplete = onCutoutBrushStroke,
                                    onWandTap = onCutoutWandTap,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }

                            if (showingLayers) {
                                ActiveLayerDragOverlay(
                                    activeLayer = editorState.activeLayer,
                                    onDragLayer = onDragActiveLayer,
                                    modifier = Modifier.fillMaxSize(),
                                )
                            }
                        }
                    }
                }
            } else if (!editorState.isLoadingSource && editorState.errorMessage != null) {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp)
                        .testTag("editor_canvas_error"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.BrokenImage,
                        contentDescription = "Image failed to load",
                        tint = Color(0xFFEF5350),
                        modifier = Modifier.size(40.dp),
                    )
                    Text(
                        text = editorState.errorMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.9f),
                        textAlign = TextAlign.Center,
                    )
                }
            }

            // Status HUD pill (top-left)
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Color.Black.copy(alpha = 0.68f),
                ) {
                    Text(
                        text = when {
                            editorState.compareOriginal -> "ORIGINAL"
                            editorState.isLoadingSource && editorState.outputWidth == 0 -> "Loading…"
                            editorState.errorMessage != null && displayBitmap == null -> "Unavailable"
                            else -> "${editorState.outputWidth} × ${editorState.outputHeight}"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = when {
                            editorState.compareOriginal -> Color(0xFFFFCA28)
                            editorState.errorMessage != null && displayBitmap == null -> Color(0xFFEF9A9A)
                            else -> Color.White
                        },
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
                if (editorState.isProcessingPreview || editorState.isLoadingSource) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = Color.Black.copy(alpha = 0.68f),
                    ) {
                        Box(modifier = Modifier.padding(6.dp)) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                color = Color(0xFF4DD0E1),
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }
            }

            // Live RGB + Luma Histogram overlay (top-right)
            val hist = editorState.histogram
            if (editorState.showHistogram && hist != null) {
                HistogramOverlayCard(
                    histogram = hist,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp)
                        .testTag("editor_histogram_overlay"),
                )
            }

            // Hint pill (bottom-center) when in Crop / Markup / Cutout / Layers mode
            if (showingCrop || showingMarkup || showingCutout || showingLayers) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Color.Black.copy(alpha = 0.68f),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(12.dp),
                ) {
                    Text(
                        text = when {
                            showingCrop -> "Drag corners to crop • Drag inside to reposition"
                            showingMarkup -> "Active tool: ${editorState.activeMarkupTool.label} — draw directly on image"
                            showingCutout -> when (editorState.cutoutToolMode) {
                                CutoutToolMode.AUTO -> "Tap Auto Remove Background or switch to Brush / Wand"
                                CutoutToolMode.KEEP -> "Paint over hidden regions to restore them"
                                CutoutToolMode.ERASE -> "Paint over background regions to erase them"
                                CutoutToolMode.WAND -> "Tap any color on the image to remove matching background"
                            }
                            else -> {
                                val layerName = editorState.activeLayer?.name ?: "Layer"
                                if (editorState.activeLayer?.locked == true) {
                                    "$layerName is locked — unlock to move"
                                } else {
                                    "Drag canvas to move '$layerName'"
                                }
                            }
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.92f),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                    )
                }
            }
        }
    }
}
