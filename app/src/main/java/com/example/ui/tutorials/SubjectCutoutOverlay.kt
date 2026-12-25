package com.example.ui.tutorials

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.capture.CutoutPoint
import com.example.capture.RejectedCutoutCandidate
import com.example.capture.SubjectCutoutRecord
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Interactive multi-subject cutout overlay rendering:
 * - Accurate Moore-neighbor silhouette contours + padded crop boxes + label/confidence pills
 * - Tap-to-select active cutout directly on the canvas
 * - Optional ghost outlines for rejected candidates with 1-tap restore
 * - Optional Solo Cutout mode over a crisp transparency checkerboard
 * - Zoom-aware Keep / Erase brush stroke preview & commit
 */
@Composable
internal fun SubjectCutoutOverlay(
    cutouts: List<SubjectCutoutRecord>,
    selectedCutoutId: String?,
    rejectedCandidates: List<RejectedCutoutCandidate> = emptyList(),
    showRejectedGhosts: Boolean = false,
    soloMode: Boolean = false,
    soloCutoutFile: File? = null,
    interactive: Boolean = false,
    brushMode: CutoutBrushMode = CutoutBrushMode.NONE,
    brushRadiusNorm: Float = CutoutBrushSize.MEDIUM.radiusNorm,
    zoomScale: Float = 1f,
    onSelectCutout: ((String) -> Unit)? = null,
    onRestoreRejected: ((Int) -> Unit)? = null,
    onBrushStrokeCommit: ((cutoutId: String, points: List<CutoutPoint>, radiusNorm: Float, isErase: Boolean) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val activeSelected = cutouts.firstOrNull { it.id == selectedCutoutId } ?: cutouts.firstOrNull()
    if (cutouts.isEmpty() && (!showRejectedGhosts || rejectedCandidates.isEmpty())) return

    val textMeasurer = rememberTextMeasurer()
    val accentPrimary = MaterialTheme.colorScheme.tertiary
    val accentSelected = MaterialTheme.colorScheme.primary
    val badgeTextColor = MaterialTheme.colorScheme.onPrimary
    val warningColor = StatusWarning
    val keepStrokeColor = StatusSuccess
    val eraseStrokeColor = MaterialTheme.colorScheme.error
    val safeZoom = zoomScale.coerceIn(1f, 6f)
    val invZoom = 1f / safeZoom

    val activeStrokePoints = remember { mutableStateListOf<CutoutPoint>() }
    var activeCursor by remember { mutableStateOf<Offset?>(null) }

    BoxWithConstraints(modifier = modifier) {
        val boxW = constraints.maxWidth.toFloat()
        val boxH = constraints.maxHeight.toFloat()

        // Solo Cutout checkerboard inspection layer renders the selected transparent WebP isolated.
        if (soloMode && activeSelected != null && soloCutoutFile != null && soloCutoutFile.exists() && boxW > 1f && boxH > 1f) {
            val b = activeSelected.normBounds
            val leftPx = (b.left * boxW).roundToInt()
            val topPx = (b.top * boxH).roundToInt()
            val widthDp = with(androidx.compose.ui.platform.LocalDensity.current) { (b.width * boxW).toDp() }
            val heightDp = with(androidx.compose.ui.platform.LocalDensity.current) { (b.height * boxH).toDp() }

            androidx.compose.foundation.layout.Box(
                modifier = Modifier
                    .fillMaxSize()
                    .transparencyCheckerboard(cellSize = 10.dp),
            )
            AsyncImage(
                model = soloCutoutFile,
                contentDescription = "Solo transparent cutout preview",
                contentScale = ContentScale.FillBounds,
                modifier = Modifier
                    .offset { IntOffset(leftPx, topPx) }
                    .size(width = widthDp, height = heightDp),
            )
        }

        val pointerMod = when {
            interactive && brushMode != CutoutBrushMode.NONE && activeSelected != null && onBrushStrokeCommit != null -> {
                Modifier.pointerInput(activeSelected.id, brushMode, brushRadiusNorm) {
                    detectDragGestures(
                        onDragStart = { start ->
                            activeStrokePoints.clear()
                            activeCursor = start
                            val nx = (start.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                            val ny = (start.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                            activeStrokePoints.add(CutoutPoint(nx, ny))
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            val p = change.position
                            activeCursor = p
                            val nx = (p.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                            val ny = (p.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                            activeStrokePoints.add(CutoutPoint(nx, ny))
                        },
                        onDragEnd = {
                            val committed = activeStrokePoints.toList()
                            activeStrokePoints.clear()
                            activeCursor = null
                            if (committed.isNotEmpty()) {
                                onBrushStrokeCommit(
                                    activeSelected.id,
                                    committed,
                                    brushRadiusNorm,
                                    brushMode == CutoutBrushMode.ERASE,
                                )
                            }
                        },
                        onDragCancel = {
                            activeStrokePoints.clear()
                            activeCursor = null
                        },
                    )
                }
            }
            interactive && (onSelectCutout != null || onRestoreRejected != null) -> {
                Modifier.pointerInput(cutouts, rejectedCandidates, showRejectedGhosts) {
                    detectTapGestures { offset ->
                        val nx = offset.x / size.width.coerceAtLeast(1)
                        val ny = offset.y / size.height.coerceAtLeast(1)
                        // Check smallest enclosing active cutout first.
                        val hitActive = cutouts
                            .filter { rec ->
                                val b = rec.normBounds
                                nx in b.left..b.right && ny in b.top..b.bottom
                            }
                            .minByOrNull { it.normBounds.width * it.normBounds.height }
                        if (hitActive != null && onSelectCutout != null) {
                            onSelectCutout(hitActive.id)
                            return@detectTapGestures
                        }
                        if (showRejectedGhosts && onRestoreRejected != null) {
                            val hitGhost = rejectedCandidates
                                .filter { rej ->
                                    val b = rej.normBounds
                                    nx in b.left..b.right && ny in b.top..b.bottom
                                }
                                .minByOrNull { it.normBounds.width * it.normBounds.height }
                            if (hitGhost != null) {
                                onRestoreRejected(hitGhost.rawIndex)
                            }
                        }
                    }
                }
            }
            else -> Modifier
        }

        Canvas(modifier = Modifier.fillMaxSize().then(pointerMod)) {
            val w = size.width
            val h = size.height
            if (w <= 1f || h <= 1f) return@Canvas

            // 1. Optional rejected candidate ghost outlines (1-tap restore)
            if (showRejectedGhosts) {
                rejectedCandidates.forEach { rej ->
                    val b = rej.normBounds
                    val left = b.left * w
                    val top = b.top * h
                    val rectW = (b.width * w).coerceAtLeast(1f)
                    val rectH = (b.height * h).coerceAtLeast(1f)

                    if (rej.contourPoints.size >= 3) {
                        val path = Path().apply {
                            val first = rej.contourPoints.first()
                            moveTo(first.x * w, first.y * h)
                            for (i in 1 until rej.contourPoints.size) {
                                val pt = rej.contourPoints[i]
                                lineTo(pt.x * w, pt.y * h)
                            }
                            close()
                        }
                        drawPath(path = path, color = warningColor.copy(alpha = 0.08f))
                        drawPath(
                            path = path,
                            color = warningColor.copy(alpha = 0.78f),
                            style = Stroke(
                                width = 1.5.dp.toPx() * invZoom,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f * invZoom, 5f * invZoom)),
                            ),
                        )
                    } else {
                        drawRect(
                            color = warningColor.copy(alpha = 0.78f),
                            topLeft = Offset(left, top),
                            size = Size(rectW, rectH),
                            style = Stroke(
                                width = 1.5.dp.toPx() * invZoom,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f * invZoom, 5f * invZoom)),
                            ),
                        )
                    }

                    val shortReason = when (rej.rejectReason) {
                        "stray_edge" -> "edge"
                        "too_small" -> "small"
                        "ocr_text_overlap" -> "text"
                        else -> "filtered"
                    }
                    val layout = textMeasurer.measure(
                        text = "+ $shortReason",
                        style = TextStyle(
                            color = badgeTextColor,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                    val padX = 5.dp.toPx() * invZoom
                    val padY = 2.dp.toPx() * invZoom
                    val pillW = layout.size.width + padX * 2f
                    val pillH = layout.size.height + padY * 2f
                    val pillX = left.coerceIn(0f, (w - pillW).coerceAtLeast(0f))
                    val pillY = top.coerceIn(0f, (h - pillH).coerceAtLeast(0f))
                    drawRect(
                        color = warningColor.copy(alpha = 0.90f),
                        topLeft = Offset(pillX, pillY),
                        size = Size(pillW, pillH),
                    )
                    drawText(layout, topLeft = Offset(pillX + padX, pillY + padY))
                }
            }

            // 2. Active extracted cutout silhouettes + crop boxes + label pills
            cutouts.forEachIndexed { idx, rec ->
                val isSelected = rec.id == activeSelected?.id
                val strokeColor = if (isSelected) accentSelected else accentPrimary
                val fillAlpha = when {
                    soloMode -> 0f
                    isSelected -> 0.22f
                    else -> 0.12f
                }
                val strokePx = (if (isSelected) 2.4.dp.toPx() else 1.6.dp.toPx()) * invZoom

                if (rec.contourPoints.size >= 3) {
                    val path = Path().apply {
                        val first = rec.contourPoints.first()
                        moveTo(first.x * w, first.y * h)
                        for (pIdx in 1 until rec.contourPoints.size) {
                            val pt = rec.contourPoints[pIdx]
                            lineTo(pt.x * w, pt.y * h)
                        }
                        close()
                    }
                    if (fillAlpha > 0f) {
                        drawPath(path = path, color = strokeColor.copy(alpha = fillAlpha))
                    }
                    drawPath(
                        path = path,
                        color = strokeColor,
                        style = Stroke(width = strokePx),
                    )
                }

                val b = rec.normBounds
                val left = b.left * w
                val top = b.top * h
                val rectW = (b.width * w).coerceAtLeast(1f)
                val rectH = (b.height * h).coerceAtLeast(1f)
                drawRect(
                    color = strokeColor.copy(alpha = 0.65f),
                    topLeft = Offset(left, top),
                    size = Size(rectW, rectH),
                    style = Stroke(
                        width = (1.dp.toPx() * invZoom),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f * invZoom, 6f * invZoom)),
                    ),
                )

                val confPct = (rec.meanConfidence * 100f).roundToInt().coerceIn(0, 100)
                val titlePart = rec.label.ifBlank { "#${idx + 1}" }
                val label = "$titlePart · $confPct%"
                val layout = textMeasurer.measure(
                    text = label,
                    style = TextStyle(
                        color = badgeTextColor,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                )
                val padX = 5.dp.toPx() * invZoom
                val padY = 2.dp.toPx() * invZoom
                val pillW = layout.size.width + padX * 2f
                val pillH = layout.size.height + padY * 2f
                val pillX = left.coerceIn(0f, (w - pillW).coerceAtLeast(0f))
                val pillY = (top - pillH - 2.dp.toPx() * invZoom).coerceAtLeast(0f)
                drawRect(
                    color = strokeColor.copy(alpha = 0.92f),
                    topLeft = Offset(pillX, pillY),
                    size = Size(pillW, pillH),
                )
                drawText(layout, topLeft = Offset(pillX + padX, pillY + padY))
            }

            // 3. Live Keep / Erase brush stroke preview + cursor ring
            if (activeStrokePoints.isNotEmpty() && brushMode != CutoutBrushMode.NONE) {
                val strokeColor = if (brushMode == CutoutBrushMode.ERASE) eraseStrokeColor else keepStrokeColor
                val strokeW = (brushRadiusNorm * max(w, h) * 2f).coerceAtLeast(6f)
                val path = Path().apply {
                    val first = activeStrokePoints.first()
                    moveTo(first.x * w, first.y * h)
                    for (i in 1 until activeStrokePoints.size) {
                        val pt = activeStrokePoints[i]
                        lineTo(pt.x * w, pt.y * h)
                    }
                }
                drawPath(
                    path = path,
                    color = strokeColor.copy(alpha = 0.45f),
                    style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
                activeCursor?.let { cursor ->
                    drawCircle(
                        color = strokeColor,
                        radius = strokeW * 0.5f,
                        center = cursor,
                        style = Stroke(width = 1.5.dp.toPx() * invZoom),
                    )
                }
            }
        }
    }
}
