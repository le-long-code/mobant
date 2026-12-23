package com.example.ui.tutorials

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import java.io.File
import kotlin.math.hypot

@Composable
fun rememberImageAspectRatio(
    imageFile: File,
    fallback: Float = 16f / 9f,
): Float {
    return remember(imageFile.absolutePath, imageFile.length(), imageFile.lastModified()) {
        if (!imageFile.exists()) {
            fallback
        } else {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(imageFile.absolutePath, opts)
            if (opts.outWidth > 0 && opts.outHeight > 0) {
                (opts.outWidth.toFloat() / opts.outHeight.toFloat()).coerceIn(0.35f, 2.8f)
            } else {
                fallback
            }
        }
    }
}

private enum class DragInteractionMode {
    MOVE,
    RESIZE_HANDLE,
    DRAW_NEW,
}

enum class OverlayVisualStyle {
    SPOTLIGHT,
    SAFE_ZONE,
}

@Composable
fun SpotlightCalloutOverlay(
    focusRect: NormalizedFocusRect?,
    dimmedBackdrop: Boolean,
    interactive: Boolean,
    visualStyle: OverlayVisualStyle = OverlayVisualStyle.SPOTLIGHT,
    onFocusPreviewChange: (NormalizedFocusRect?) -> Unit = {},
    onFocusCommit: (NormalizedFocusRect?) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val accentColor = if (visualStyle == OverlayVisualStyle.SAFE_ZONE) {
        MaterialTheme.colorScheme.secondary
    } else {
        MaterialTheme.colorScheme.primary
    }
    val safeZoneFillColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.24f)
    val handleFillColor = if (visualStyle == OverlayVisualStyle.SAFE_ZONE) {
        MaterialTheme.colorScheme.secondary
    } else {
        MaterialTheme.colorScheme.secondary
    }
    val density = LocalDensity.current
    val handleHitRadiusPx = with(density) { 28.dp.toPx() }
    val handleVisualRadiusPx = with(density) { 7.dp.toPx() }
    val strokeWidthPx = with(density) { 2.5.dp.toPx() }
    val cornerRadiusPx = with(density) { 8.dp.toPx() }
    val dashOnPx = with(density) { 8.dp.toPx() }
    val dashOffPx = with(density) { 5.dp.toPx() }

    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    val latestFocus by rememberUpdatedState(focusRect)
    val latestOnPreview by rememberUpdatedState(onFocusPreviewChange)
    val latestOnCommit by rememberUpdatedState(onFocusCommit)

    val gestureModifier = if (interactive) {
        Modifier
            .pointerInput(Unit) {
                detectTapGestures { tapOffset ->
                    val w = canvasSize.width.toFloat()
                    val h = canvasSize.height.toFloat()
                    if (w <= 1f || h <= 1f) return@detectTapGestures
                    if (latestFocus == null) {
                        val created = NormalizedFocusRect.centeredAt(
                            nx = (tapOffset.x / w).coerceIn(0f, 1f),
                            ny = (tapOffset.y / h).coerceIn(0f, 1f),
                        )
                        latestOnPreview(created)
                        latestOnCommit(created)
                    }
                }
            }
            .pointerInput(Unit) {
                var dragMode: DragInteractionMode? = null
                var activeHandle: SpotlightHandle? = null
                var workingRect: NormalizedFocusRect? = null
                var drawOriginNx = 0f
                var drawOriginNy = 0f
                var currentNx = 0f
                var currentNy = 0f

                detectDragGestures(
                    onDragStart = { startOffset ->
                        val w = canvasSize.width.toFloat()
                        val h = canvasSize.height.toFloat()
                        if (w <= 1f || h <= 1f) return@detectDragGestures

                        val existing = latestFocus
                        if (existing != null) {
                            val leftPx = existing.x * w
                            val topPx = existing.y * h
                            val rightPx = existing.right * w
                            val bottomPx = existing.bottom * h

                            val corners = listOf(
                                SpotlightHandle.TOP_LEFT to Offset(leftPx, topPx),
                                SpotlightHandle.TOP_RIGHT to Offset(rightPx, topPx),
                                SpotlightHandle.BOTTOM_LEFT to Offset(leftPx, bottomPx),
                                SpotlightHandle.BOTTOM_RIGHT to Offset(rightPx, bottomPx),
                            )
                            val hitCorner = corners.minByOrNull { (_, pos) ->
                                hypot(startOffset.x - pos.x, startOffset.y - pos.y)
                            }?.takeIf { (_, pos) ->
                                hypot(startOffset.x - pos.x, startOffset.y - pos.y) <= handleHitRadiusPx
                            }

                            if (hitCorner != null) {
                                dragMode = DragInteractionMode.RESIZE_HANDLE
                                activeHandle = hitCorner.first
                                workingRect = existing
                            } else {
                                val nx = startOffset.x / w
                                val ny = startOffset.y / h
                                if (existing.contains(nx, ny, padding = 0.03f)) {
                                    dragMode = DragInteractionMode.MOVE
                                    activeHandle = null
                                    workingRect = existing
                                } else {
                                    dragMode = DragInteractionMode.DRAW_NEW
                                    drawOriginNx = nx.coerceIn(0f, 1f)
                                    drawOriginNy = ny.coerceIn(0f, 1f)
                                    currentNx = drawOriginNx
                                    currentNy = drawOriginNy
                                    workingRect = NormalizedFocusRect(
                                        x = drawOriginNx,
                                        y = drawOriginNy,
                                        width = NormalizedFocusRect.MIN_SIZE,
                                        height = NormalizedFocusRect.MIN_SIZE,
                                    ).clamped()
                                }
                            }
                        } else {
                            dragMode = DragInteractionMode.DRAW_NEW
                            drawOriginNx = (startOffset.x / w).coerceIn(0f, 1f)
                            drawOriginNy = (startOffset.y / h).coerceIn(0f, 1f)
                            currentNx = drawOriginNx
                            currentNy = drawOriginNy
                            workingRect = NormalizedFocusRect(
                                x = drawOriginNx,
                                y = drawOriginNy,
                                width = NormalizedFocusRect.MIN_SIZE,
                                height = NormalizedFocusRect.MIN_SIZE,
                            ).clamped()
                        }
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        val w = canvasSize.width.toFloat()
                        val h = canvasSize.height.toFloat()
                        if (w <= 1f || h <= 1f) return@detectDragGestures

                        val dxNorm = dragAmount.x / w
                        val dyNorm = dragAmount.y / h

                        val updated = when (dragMode) {
                            DragInteractionMode.MOVE -> {
                                workingRect?.moveBy(dxNorm, dyNorm)
                            }
                            DragInteractionMode.RESIZE_HANDLE -> {
                                val handle = activeHandle
                                if (handle != null) {
                                    workingRect?.resizeHandle(handle, dxNorm, dyNorm)
                                } else {
                                    workingRect
                                }
                            }
                            DragInteractionMode.DRAW_NEW -> {
                                currentNx = (currentNx + dxNorm).coerceIn(0f, 1f)
                                currentNy = (currentNy + dyNorm).coerceIn(0f, 1f)
                                val minX = minOf(drawOriginNx, currentNx)
                                val minY = minOf(drawOriginNy, currentNy)
                                val spanW = kotlin.math.abs(currentNx - drawOriginNx)
                                    .coerceAtLeast(NormalizedFocusRect.MIN_SIZE)
                                val spanH = kotlin.math.abs(currentNy - drawOriginNy)
                                    .coerceAtLeast(NormalizedFocusRect.MIN_SIZE)
                                NormalizedFocusRect(minX, minY, spanW, spanH).clamped()
                            }
                            null -> null
                        }
                        if (updated != null) {
                            workingRect = updated
                            latestOnPreview(updated)
                        }
                    },
                    onDragEnd = {
                        workingRect?.let { latestOnCommit(it) }
                        dragMode = null
                        activeHandle = null
                        workingRect = null
                    },
                    onDragCancel = {
                        workingRect?.let { latestOnCommit(it) }
                        dragMode = null
                        activeHandle = null
                        workingRect = null
                    },
                )
            }
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { canvasSize = it }
            .then(gestureModifier),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val rect = focusRect ?: return@Canvas
            val w = size.width
            val h = size.height
            if (w <= 1f || h <= 1f) return@Canvas

            val left = (rect.x * w).coerceIn(0f, w)
            val top = (rect.y * h).coerceIn(0f, h)
            val right = (rect.right * w).coerceIn(left, w)
            val bottom = (rect.bottom * h).coerceIn(top, h)
            val boxWidth = (right - left).coerceAtLeast(1f)
            val boxHeight = (bottom - top).coerceAtLeast(1f)

            if (visualStyle == OverlayVisualStyle.SPOTLIGHT && dimmedBackdrop) {
                val scrimColor = Color.Black.copy(alpha = 0.58f)
                if (top > 0f) {
                    drawRect(color = scrimColor, topLeft = Offset.Zero, size = Size(w, top))
                }
                if (bottom < h) {
                    drawRect(color = scrimColor, topLeft = Offset(0f, bottom), size = Size(w, h - bottom))
                }
                if (left > 0f) {
                    drawRect(color = scrimColor, topLeft = Offset(0f, top), size = Size(left, boxHeight))
                }
                if (right < w) {
                    drawRect(color = scrimColor, topLeft = Offset(right, top), size = Size(w - right, boxHeight))
                }
            }

            if (visualStyle == OverlayVisualStyle.SAFE_ZONE) {
                // Soft translucent amber fill + dashed border so safe zone stands out from spotlight
                drawRoundRect(
                    color = safeZoneFillColor,
                    topLeft = Offset(left, top),
                    size = Size(boxWidth, boxHeight),
                    cornerRadius = CornerRadius(cornerRadiusPx, cornerRadiusPx),
                )
                drawRoundRect(
                    color = accentColor.copy(alpha = if (interactive) 0.95f else 0.7f),
                    topLeft = Offset(left, top),
                    size = Size(boxWidth, boxHeight),
                    cornerRadius = CornerRadius(cornerRadiusPx, cornerRadiusPx),
                    style = Stroke(
                        width = strokeWidthPx,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(dashOnPx, dashOffPx)),
                    ),
                )
            } else {
                // Outer glow + crisp spotlight border
                drawRoundRect(
                    color = accentColor.copy(alpha = if (interactive) 0.35f else 0.22f),
                    topLeft = Offset(left, top),
                    size = Size(boxWidth, boxHeight),
                    cornerRadius = CornerRadius(cornerRadiusPx, cornerRadiusPx),
                    style = Stroke(width = strokeWidthPx * 2.2f),
                )
                drawRoundRect(
                    color = accentColor.copy(alpha = if (interactive) 1f else 0.72f),
                    topLeft = Offset(left, top),
                    size = Size(boxWidth, boxHeight),
                    cornerRadius = CornerRadius(cornerRadiusPx, cornerRadiusPx),
                    style = Stroke(width = strokeWidthPx),
                )
            }

            if (interactive) {
                val handles = listOf(
                    Offset(left, top),
                    Offset(right, top),
                    Offset(left, bottom),
                    Offset(right, bottom),
                )
                handles.forEach { center ->
                    drawCircle(
                        color = Color.White,
                        radius = handleVisualRadiusPx + 2f,
                        center = center,
                    )
                    drawCircle(
                        color = handleFillColor,
                        radius = handleVisualRadiusPx,
                        center = center,
                    )
                }
            }
        }
    }
}
