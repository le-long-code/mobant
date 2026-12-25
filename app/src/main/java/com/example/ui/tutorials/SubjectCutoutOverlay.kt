package com.example.ui.tutorials

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.MaterialTheme
import com.example.capture.SubjectCutoutRecord
import kotlin.math.roundToInt

/**
 * Renders extracted multi-subject cutout zone shapes (simplified silhouette contour polygons
 * + bounding boxes + confidence badges) directly over the tutorial step image canvas.
 */
@Composable
internal fun SubjectCutoutOverlay(
    cutouts: List<SubjectCutoutRecord>,
    selectedCutoutId: String?,
    zoomScale: Float = 1f,
    modifier: Modifier = Modifier,
) {
    if (cutouts.isEmpty()) return
    val textMeasurer = rememberTextMeasurer()
    val accentPrimary = MaterialTheme.colorScheme.tertiary
    val accentSelected = MaterialTheme.colorScheme.primary
    val badgeTextColor = MaterialTheme.colorScheme.onPrimary
    val safeZoom = zoomScale.coerceIn(1f, 6f)
    val invZoom = 1f / safeZoom

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 1f || h <= 1f) return@Canvas

        cutouts.forEachIndexed { idx, rec ->
            val isSelected = rec.id == selectedCutoutId || (selectedCutoutId == null && idx == 0)
            val strokeColor = if (isSelected) accentSelected else accentPrimary
            val fillAlpha = if (isSelected) 0.24f else 0.14f
            val strokePx = (if (isSelected) 2.5.dp.toPx() else 1.75.dp.toPx()) * invZoom

            // Draw simplified silhouette contour polygon when available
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
                drawPath(path = path, color = strokeColor.copy(alpha = fillAlpha))
                drawPath(
                    path = path,
                    color = strokeColor,
                    style = Stroke(width = strokePx),
                )
            }

            // Subtle dashed bounding box around exact tight pixel crop region
            val b = rec.normBounds
            val left = b.left * w
            val top = b.top * h
            val boxW = (b.width * w).coerceAtLeast(1f)
            val boxH = (b.height * h).coerceAtLeast(1f)
            drawRect(
                color = strokeColor.copy(alpha = 0.65f),
                topLeft = Offset(left, top),
                size = Size(boxW, boxH),
                style = Stroke(
                    width = (1.dp.toPx() * invZoom),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f * invZoom, 6f * invZoom)),
                ),
            )

            // Compact label pill ("#1 · 84%")
            val confPct = (rec.meanConfidence * 100f).roundToInt().coerceIn(0, 100)
            val label = "#${idx + 1} · $confPct%"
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
            drawText(
                textLayoutResult = layout,
                topLeft = Offset(pillX + padX, pillY + padY),
            )
        }
    }
}
