package com.example.ui.tutorials

import android.graphics.BitmapFactory
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.capture.FreeZoneManager
import java.io.File
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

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
    DRAW_NEW_ZONE,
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
    secondaryRects: List<NormalizedFocusRect> = emptyList(),
    selectedZoneIndex: Int = 0,
    overlappingZoneIndices: Set<Int> = emptySet(),
    maxManualZones: Int = FreeZoneManager.MAX_MANUAL_ZONES,
    zoomScale: Float = 1f,
    onSelectZone: (Int) -> Unit = {},
    onZonePreviewChange: (index: Int, updated: NormalizedFocusRect) -> Unit = { _, _ -> },
    onZoneCommit: (index: Int, committed: NormalizedFocusRect) -> Unit = { _, _ -> },
    onAddZoneByDraw: (NormalizedFocusRect) -> Unit = {},
    onFocusPreviewChange: (NormalizedFocusRect?) -> Unit = {},
    onFocusCommit: (NormalizedFocusRect?) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val safeZoom = zoomScale.coerceIn(1f, 6f)
    val invZoom = 1f / safeZoom
    val zoneStrokePalette = listOf(
        MaterialTheme.colorScheme.secondary,
        MaterialTheme.colorScheme.tertiary,
        MaterialTheme.colorScheme.primary,
    )
    val zoneFillPalette = listOf(
        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.24f),
        MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.22f),
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.20f),
    )
    val zoneBadgeContentPalette = listOf(
        MaterialTheme.colorScheme.onSecondary,
        MaterialTheme.colorScheme.onTertiary,
        MaterialTheme.colorScheme.onPrimary,
    )
    val spotlightAccent = MaterialTheme.colorScheme.primary
    val errorColor = MaterialTheme.colorScheme.error
    val errorFillColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.26f)
    val onErrorColor = MaterialTheme.colorScheme.onError

    val density = LocalDensity.current
    val handleHitRadiusPx = with(density) { 28.dp.toPx() } * invZoom
    val handleVisualRadiusPx = with(density) { 7.dp.toPx() } * invZoom
    val strokeWidthPx = with(density) { 2.5.dp.toPx() } * invZoom
    val cornerRadiusPx = with(density) { 8.dp.toPx() } * invZoom
    val dashOnPx = with(density) { 8.dp.toPx() } * invZoom
    val dashOffPx = with(density) { 5.dp.toPx() } * invZoom

    val allZones = remember(focusRect, secondaryRects, visualStyle) {
        if (visualStyle == OverlayVisualStyle.SAFE_ZONE) {
            buildList {
                if (focusRect != null) add(focusRect)
                addAll(secondaryRects)
            }
        } else {
            if (focusRect != null) listOf(focusRect) else emptyList()
        }
    }
    val clampedSelectedIndex = if (allZones.isEmpty()) 0 else selectedZoneIndex.coerceIn(0, allZones.lastIndex)

    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var pendingDrawnRect by remember { mutableStateOf<NormalizedFocusRect?>(null) }
    var activeVerticalGuide by remember { mutableStateOf<Float?>(null) }
    var activeHorizontalGuide by remember { mutableStateOf<Float?>(null) }

    val latestStyle by rememberUpdatedState(visualStyle)
    val latestFocus by rememberUpdatedState(focusRect)
    val latestAllZones by rememberUpdatedState(allZones)
    val latestSelectedIdx by rememberUpdatedState(clampedSelectedIndex)
    val latestMaxZones by rememberUpdatedState(maxManualZones)
    val latestOnSelectZone by rememberUpdatedState(onSelectZone)
    val latestOnZonePreview by rememberUpdatedState(onZonePreviewChange)
    val latestOnZoneCommit by rememberUpdatedState(onZoneCommit)
    val latestOnAddZoneByDraw by rememberUpdatedState(onAddZoneByDraw)
    val latestOnPreview by rememberUpdatedState(onFocusPreviewChange)
    val latestOnCommit by rememberUpdatedState(onFocusCommit)
    val latestHandleHitRadiusPx by rememberUpdatedState(handleHitRadiusPx)

    val gestureModifier = if (interactive) {
        Modifier
            .pointerInput(Unit) {
                detectTapGestures { tapOffset ->
                    val w = canvasSize.width.toFloat()
                    val h = canvasSize.height.toFloat()
                    if (w <= 1f || h <= 1f) return@detectTapGestures
                    val nx = (tapOffset.x / w).coerceIn(0f, 1f)
                    val ny = (tapOffset.y / h).coerceIn(0f, 1f)

                    if (latestStyle == OverlayVisualStyle.SAFE_ZONE) {
                        val zones = latestAllZones
                        if (zones.isEmpty()) {
                            val created = NormalizedFocusRect.centeredAt(nx, ny)
                            latestOnAddZoneByDraw(created)
                        } else {
                            val sel = latestSelectedIdx.coerceIn(0, zones.lastIndex)
                            val hitIdx = if (zones[sel].contains(nx, ny, padding = 0.02f)) {
                                sel
                            } else {
                                (zones.lastIndex downTo 0).firstOrNull { zones[it].contains(nx, ny, padding = 0.02f) }
                            }
                            if (hitIdx != null) {
                                latestOnSelectZone(hitIdx)
                            }
                        }
                    } else if (latestFocus == null) {
                        val created = NormalizedFocusRect.centeredAt(nx, ny)
                        latestOnPreview(created)
                        latestOnCommit(created)
                    }
                }
            }
            .pointerInput(Unit) {
                var dragMode: DragInteractionMode? = null
                var activeZoneIdx = 0
                var activeHandle: SpotlightHandle? = null
                var workingRect: NormalizedFocusRect? = null
                var drawOriginNx = 0f
                var drawOriginNy = 0f
                var currentNx = 0f
                var currentNy = 0f

                fun hitCornerOn(rect: NormalizedFocusRect, offset: Offset, w: Float, h: Float): SpotlightHandle? {
                    val leftPx = rect.x * w
                    val topPx = rect.y * h
                    val rightPx = rect.right * w
                    val bottomPx = rect.bottom * h
                    val corners = listOf(
                        SpotlightHandle.TOP_LEFT to Offset(leftPx, topPx),
                        SpotlightHandle.TOP_RIGHT to Offset(rightPx, topPx),
                        SpotlightHandle.BOTTOM_LEFT to Offset(leftPx, bottomPx),
                        SpotlightHandle.BOTTOM_RIGHT to Offset(rightPx, bottomPx),
                    )
                    return corners.minByOrNull { (_, pos) ->
                        hypot(offset.x - pos.x, offset.y - pos.y)
                    }?.takeIf { (_, pos) ->
                        hypot(offset.x - pos.x, offset.y - pos.y) <= latestHandleHitRadiusPx
                    }?.first
                }

                fun initDrawRect(nx: Float, ny: Float): NormalizedFocusRect {
                    drawOriginNx = nx.coerceIn(0f, 1f)
                    drawOriginNy = ny.coerceIn(0f, 1f)
                    currentNx = drawOriginNx
                    currentNy = drawOriginNy
                    return NormalizedFocusRect(
                        x = drawOriginNx,
                        y = drawOriginNy,
                        width = NormalizedFocusRect.MIN_SIZE,
                        height = NormalizedFocusRect.MIN_SIZE,
                    ).clamped()
                }

                detectDragGestures(
                    onDragStart = { startOffset ->
                        val w = canvasSize.width.toFloat()
                        val h = canvasSize.height.toFloat()
                        if (w <= 1f || h <= 1f) return@detectDragGestures
                        val nx = startOffset.x / w
                        val ny = startOffset.y / h

                        if (latestStyle == OverlayVisualStyle.SAFE_ZONE) {
                            val zones = latestAllZones
                            if (zones.isNotEmpty()) {
                                val sel = latestSelectedIdx.coerceIn(0, zones.lastIndex)
                                val hitCorner = hitCornerOn(zones[sel], startOffset, w, h)
                                if (hitCorner != null) {
                                    dragMode = DragInteractionMode.RESIZE_HANDLE
                                    activeZoneIdx = sel
                                    activeHandle = hitCorner
                                    workingRect = zones[sel]
                                } else {
                                    val hitIdx = if (zones[sel].contains(nx, ny, padding = 0.02f)) {
                                        sel
                                    } else {
                                        (zones.lastIndex downTo 0).firstOrNull {
                                            zones[it].contains(nx, ny, padding = 0.02f)
                                        }
                                    }
                                    if (hitIdx != null) {
                                        dragMode = DragInteractionMode.MOVE
                                        activeZoneIdx = hitIdx
                                        activeHandle = null
                                        workingRect = zones[hitIdx]
                                        if (hitIdx != sel) latestOnSelectZone(hitIdx)
                                    } else if (zones.size < latestMaxZones) {
                                        dragMode = DragInteractionMode.DRAW_NEW_ZONE
                                        workingRect = initDrawRect(nx, ny)
                                        pendingDrawnRect = workingRect
                                    } else {
                                        dragMode = DragInteractionMode.DRAW_NEW
                                        activeZoneIdx = sel
                                        workingRect = initDrawRect(nx, ny)
                                    }
                                }
                            } else {
                                dragMode = DragInteractionMode.DRAW_NEW_ZONE
                                workingRect = initDrawRect(nx, ny)
                                pendingDrawnRect = workingRect
                            }
                        } else {
                            val existing = latestFocus
                            if (existing != null) {
                                val hitCorner = hitCornerOn(existing, startOffset, w, h)
                                if (hitCorner != null) {
                                    dragMode = DragInteractionMode.RESIZE_HANDLE
                                    activeHandle = hitCorner
                                    workingRect = existing
                                } else if (existing.contains(nx, ny, padding = 0.03f)) {
                                    dragMode = DragInteractionMode.MOVE
                                    activeHandle = null
                                    workingRect = existing
                                } else {
                                    dragMode = DragInteractionMode.DRAW_NEW
                                    workingRect = initDrawRect(nx, ny)
                                }
                            } else {
                                dragMode = DragInteractionMode.DRAW_NEW
                                workingRect = initDrawRect(nx, ny)
                            }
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
                                val moved = workingRect?.moveBy(dxNorm, dyNorm)
                                if (moved != null && latestStyle == OverlayVisualStyle.SAFE_ZONE) {
                                    val siblings = latestAllZones.filterIndexed { i, _ -> i != activeZoneIdx }
                                    val snapped = FreeZoneSnapMath.snapMove(moved, siblings)
                                    activeVerticalGuide = snapped.verticalGuideNorm
                                    activeHorizontalGuide = snapped.horizontalGuideNorm
                                    snapped.rect
                                } else {
                                    activeVerticalGuide = null
                                    activeHorizontalGuide = null
                                    moved
                                }
                            }
                            DragInteractionMode.RESIZE_HANDLE -> {
                                activeVerticalGuide = null
                                activeHorizontalGuide = null
                                val handle = activeHandle
                                if (handle != null) workingRect?.resizeHandle(handle, dxNorm, dyNorm) else workingRect
                            }
                            DragInteractionMode.DRAW_NEW, DragInteractionMode.DRAW_NEW_ZONE -> {
                                activeVerticalGuide = null
                                activeHorizontalGuide = null
                                currentNx = (currentNx + dxNorm).coerceIn(0f, 1f)
                                currentNy = (currentNy + dyNorm).coerceIn(0f, 1f)
                                val minX = minOf(drawOriginNx, currentNx)
                                val minY = minOf(drawOriginNy, currentNy)
                                val spanW = abs(currentNx - drawOriginNx).coerceAtLeast(NormalizedFocusRect.MIN_SIZE)
                                val spanH = abs(currentNy - drawOriginNy).coerceAtLeast(NormalizedFocusRect.MIN_SIZE)
                                NormalizedFocusRect(minX, minY, spanW, spanH).clamped()
                            }
                            null -> null
                        }
                        if (updated != null) {
                            workingRect = updated
                            if (latestStyle == OverlayVisualStyle.SAFE_ZONE) {
                                if (dragMode == DragInteractionMode.DRAW_NEW_ZONE) {
                                    pendingDrawnRect = updated
                                } else {
                                    latestOnZonePreview(activeZoneIdx, updated)
                                }
                            } else {
                                latestOnPreview(updated)
                            }
                        }
                    },
                    onDragEnd = {
                        val finalRect = workingRect
                        if (finalRect != null) {
                            if (latestStyle == OverlayVisualStyle.SAFE_ZONE) {
                                if (dragMode == DragInteractionMode.DRAW_NEW_ZONE) {
                                    latestOnAddZoneByDraw(finalRect)
                                } else {
                                    latestOnZoneCommit(activeZoneIdx, finalRect)
                                }
                            } else {
                                latestOnCommit(finalRect)
                            }
                        }
                        pendingDrawnRect = null
                        activeVerticalGuide = null
                        activeHorizontalGuide = null
                        dragMode = null
                        activeHandle = null
                        workingRect = null
                    },
                    onDragCancel = {
                        val finalRect = workingRect
                        if (finalRect != null && dragMode != DragInteractionMode.DRAW_NEW_ZONE) {
                            if (latestStyle == OverlayVisualStyle.SAFE_ZONE) {
                                latestOnZoneCommit(activeZoneIdx, finalRect)
                            } else {
                                latestOnCommit(finalRect)
                            }
                        }
                        pendingDrawnRect = null
                        activeVerticalGuide = null
                        activeHorizontalGuide = null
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
            val w = size.width
            val h = size.height
            if (w <= 1f || h <= 1f) return@Canvas

            val dashEffect = PathEffect.dashPathEffect(floatArrayOf(dashOnPx, dashOffPx))

            if (visualStyle == OverlayVisualStyle.SAFE_ZONE) {
                allZones.forEachIndexed { idx, zoneRect ->
                    val zLeft = (zoneRect.x * w).coerceIn(0f, w)
                    val zTop = (zoneRect.y * h).coerceIn(0f, h)
                    val zRight = (zoneRect.right * w).coerceIn(zLeft, w)
                    val zBottom = (zoneRect.bottom * h).coerceIn(zTop, h)
                    val zW = (zRight - zLeft).coerceAtLeast(1f)
                    val zH = (zBottom - zTop).coerceAtLeast(1f)

                    val isSelected = interactive && idx == clampedSelectedIndex
                    val isOverlapping = idx in overlappingZoneIndices
                    val baseStroke = if (isOverlapping) errorColor else zoneStrokePalette[idx % zoneStrokePalette.size]
                    val fillColor = if (isOverlapping) errorFillColor else zoneFillPalette[idx % zoneFillPalette.size]

                    drawRoundRect(
                        color = fillColor,
                        topLeft = Offset(zLeft, zTop),
                        size = Size(zW, zH),
                        cornerRadius = CornerRadius(cornerRadiusPx, cornerRadiusPx),
                    )
                    if (isSelected) {
                        drawRoundRect(
                            color = baseStroke.copy(alpha = 0.28f),
                            topLeft = Offset(zLeft, zTop),
                            size = Size(zW, zH),
                            cornerRadius = CornerRadius(cornerRadiusPx, cornerRadiusPx),
                            style = Stroke(width = strokeWidthPx * 2.1f),
                        )
                    }
                    drawRoundRect(
                        color = baseStroke.copy(alpha = if (isSelected) 1f else if (interactive) 0.85f else 0.76f),
                        topLeft = Offset(zLeft, zTop),
                        size = Size(zW, zH),
                        cornerRadius = CornerRadius(cornerRadiusPx, cornerRadiusPx),
                        style = Stroke(
                            width = if (isSelected) strokeWidthPx * 1.1f else strokeWidthPx * 0.9f,
                            pathEffect = if (isSelected) null else dashEffect,
                        ),
                    )

                    if (isSelected) {
                        val handles = listOf(
                            Offset(zLeft, zTop),
                            Offset(zRight, zTop),
                            Offset(zLeft, zBottom),
                            Offset(zRight, zBottom),
                        )
                        handles.forEach { center ->
                            drawCircle(color = Color.White, radius = handleVisualRadiusPx + (2f * invZoom), center = center)
                            drawCircle(color = baseStroke, radius = handleVisualRadiusPx, center = center)
                        }
                    }
                }

                // Live preview box while drawing a new free zone
                pendingDrawnRect?.let { preview ->
                    val pLeft = (preview.x * w).coerceIn(0f, w)
                    val pTop = (preview.y * h).coerceIn(0f, h)
                    val pW = ((preview.right * w).coerceIn(pLeft, w) - pLeft).coerceAtLeast(1f)
                    val pH = ((preview.bottom * h).coerceIn(pTop, h) - pTop).coerceAtLeast(1f)
                    val previewColor = zoneStrokePalette[allZones.size % zoneStrokePalette.size]
                    drawRoundRect(
                        color = previewColor.copy(alpha = 0.22f),
                        topLeft = Offset(pLeft, pTop),
                        size = Size(pW, pH),
                        cornerRadius = CornerRadius(cornerRadiusPx, cornerRadiusPx),
                    )
                    drawRoundRect(
                        color = previewColor,
                        topLeft = Offset(pLeft, pTop),
                        size = Size(pW, pH),
                        cornerRadius = CornerRadius(cornerRadiusPx, cornerRadiusPx),
                        style = Stroke(width = strokeWidthPx, pathEffect = dashEffect),
                    )
                }

                // Hairline snap-to-edge alignment guides during drag
                val guideStroke = with(density) { 1.dp.toPx() } * invZoom
                val guideColor = Color.White.copy(alpha = 0.85f)
                activeVerticalGuide?.let { gx ->
                    val x = (gx * w).coerceIn(0f, w)
                    drawLine(
                        color = guideColor,
                        start = Offset(x, 0f),
                        end = Offset(x, h),
                        strokeWidth = guideStroke,
                        pathEffect = dashEffect,
                    )
                }
                activeHorizontalGuide?.let { gy ->
                    val y = (gy * h).coerceIn(0f, h)
                    drawLine(
                        color = guideColor,
                        start = Offset(0f, y),
                        end = Offset(w, y),
                        strokeWidth = guideStroke,
                        pathEffect = dashEffect,
                    )
                }
            } else {
                val rect = focusRect ?: return@Canvas
                val left = (rect.x * w).coerceIn(0f, w)
                val top = (rect.y * h).coerceIn(0f, h)
                val right = (rect.right * w).coerceIn(left, w)
                val bottom = (rect.bottom * h).coerceIn(top, h)
                val boxWidth = (right - left).coerceAtLeast(1f)
                val boxHeight = (bottom - top).coerceAtLeast(1f)

                if (dimmedBackdrop) {
                    val scrimColor = Color.Black.copy(alpha = 0.58f)
                    if (top > 0f) drawRect(scrimColor, Offset.Zero, Size(w, top))
                    if (bottom < h) drawRect(scrimColor, Offset(0f, bottom), Size(w, h - bottom))
                    if (left > 0f) drawRect(scrimColor, Offset(0f, top), Size(left, boxHeight))
                    if (right < w) drawRect(scrimColor, Offset(right, top), Size(w - right, boxHeight))
                }

                drawRoundRect(
                    color = spotlightAccent.copy(alpha = if (interactive) 0.35f else 0.22f),
                    topLeft = Offset(left, top),
                    size = Size(boxWidth, boxHeight),
                    cornerRadius = CornerRadius(cornerRadiusPx, cornerRadiusPx),
                    style = Stroke(width = strokeWidthPx * 2.2f),
                )
                drawRoundRect(
                    color = spotlightAccent.copy(alpha = if (interactive) 1f else 0.72f),
                    topLeft = Offset(left, top),
                    size = Size(boxWidth, boxHeight),
                    cornerRadius = CornerRadius(cornerRadiusPx, cornerRadiusPx),
                    style = Stroke(width = strokeWidthPx),
                )

                if (interactive) {
                    listOf(
                        Offset(left, top),
                        Offset(right, top),
                        Offset(left, bottom),
                        Offset(right, bottom),
                    ).forEach { center ->
                        drawCircle(color = Color.White, radius = handleVisualRadiusPx + (2f * invZoom), center = center)
                        drawCircle(color = spotlightAccent, radius = handleVisualRadiusPx, center = center)
                    }
                }
            }
        }

        if (visualStyle == OverlayVisualStyle.SAFE_ZONE && canvasSize.width > 1 && canvasSize.height > 1) {
            val w = canvasSize.width.toFloat()
            val h = canvasSize.height.toFloat()
            val badgePadPx = with(density) { 4.dp.toPx() } * invZoom
            val badgeW = with(density) { 64.dp.toPx() } * invZoom
            val badgeH = with(density) { 22.dp.toPx() } * invZoom
            val maxBadgeX = (canvasSize.width - badgeW.roundToInt()).coerceAtLeast(0)
            val maxBadgeY = (canvasSize.height - badgeH.roundToInt()).coerceAtLeast(0)
            allZones.forEachIndexed { idx, zoneRect ->
                val isSelected = interactive && idx == clampedSelectedIndex
                val isOverlapping = idx in overlappingZoneIndices
                val bg = if (isOverlapping) errorColor else zoneStrokePalette[idx % zoneStrokePalette.size]
                val fg = if (isOverlapping) onErrorColor else zoneBadgeContentPalette[idx % zoneBadgeContentPalette.size]
                val areaPct = (zoneRect.width * zoneRect.height * 100f).roundToInt().coerceIn(0, 100)
                val xPx = (zoneRect.x * w + badgePadPx).roundToInt().coerceIn(0, maxBadgeX)
                val yPx = (zoneRect.y * h + badgePadPx).roundToInt().coerceAtLeast(0).coerceAtMost(maxBadgeY)
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = bg.copy(alpha = if (isSelected) 1f else 0.86f),
                    border = if (isSelected) BorderStroke(1.dp, Color.White) else null,
                    modifier = Modifier
                        .offset { IntOffset(xPx, yPx) }
                        .graphicsLayer {
                            scaleX = invZoom
                            scaleY = invZoom
                            transformOrigin = TransformOrigin(0f, 0f)
                        },
                ) {
                    Text(
                        text = "#${idx + 1} · $areaPct%",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = fg,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                    )
                }
            }
        }
    }
}
