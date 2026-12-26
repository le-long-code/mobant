package com.example.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.example.data.image.CutoutBrushConfig
import com.example.data.image.CutoutToolMode
import com.example.data.image.EditorLayer
import com.example.data.image.NormalizedPoint
import kotlin.math.max

@Composable
internal fun CutoutInteractiveOverlay(
    mode: CutoutToolMode,
    brushConfig: CutoutBrushConfig,
    enabled: Boolean,
    onBrushStrokeComplete: (List<NormalizedPoint>, isErase: Boolean) -> Unit,
    onWandTap: (Float, Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    var activePoints by remember(mode) { mutableStateOf<List<NormalizedPoint>>(emptyList()) }
    var cursorPos by remember { mutableStateOf<Offset?>(null) }
    var wandPulseCenter by remember { mutableStateOf<Offset?>(null) }

    val strokeModifier = when {
        !enabled -> modifier
        mode == CutoutToolMode.KEEP || mode == CutoutToolMode.ERASE -> {
            modifier.pointerInput(mode, brushConfig) {
                detectDragGestures(
                    onDragStart = { start ->
                        cursorPos = start
                        val nx = (start.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                        val ny = (start.y / size.height.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                        activePoints = listOf(NormalizedPoint(nx, ny))
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        cursorPos = change.position
                        val nx = (change.position.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                        val ny = (change.position.y / size.height.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                        activePoints = activePoints + NormalizedPoint(nx, ny)
                    },
                    onDragEnd = {
                        if (activePoints.isNotEmpty()) {
                            onBrushStrokeComplete(activePoints, mode == CutoutToolMode.ERASE)
                        }
                        activePoints = emptyList()
                        cursorPos = null
                    },
                    onDragCancel = {
                        activePoints = emptyList()
                        cursorPos = null
                    },
                )
            }
        }
        mode == CutoutToolMode.WAND -> {
            modifier.pointerInput(mode) {
                detectTapGestures { pos ->
                    wandPulseCenter = pos
                    val nx = (pos.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                    val ny = (pos.y / size.height.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                    onWandTap(nx, ny)
                }
            }
        }
        else -> modifier
    }

    Canvas(modifier = strokeModifier) {
        val w = size.width
        val h = size.height
        val radiusPx = (brushConfig.radiusFraction * max(w, h)).coerceAtLeast(10f)

        if (activePoints.isNotEmpty()) {
            val path = Path().apply {
                moveTo(activePoints.first().x * w, activePoints.first().y * h)
                activePoints.drop(1).forEach { lineTo(it.x * w, it.y * h) }
            }
            val color = if (mode == CutoutToolMode.ERASE) {
                Color(0xFFEF5350).copy(alpha = 0.55f)
            } else {
                Color(0xFF26A69A).copy(alpha = 0.55f)
            }
            drawPath(
                path = path,
                color = color,
                style = Stroke(
                    width = radiusPx * 2f,
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round,
                ),
            )
        }

        cursorPos?.let { pos ->
            drawCircle(
                color = Color.White,
                radius = radiusPx,
                center = pos,
                style = Stroke(width = 2.dp.toPx()),
            )
            drawCircle(
                color = if (mode == CutoutToolMode.ERASE) Color(0xFFEF5350) else Color(0xFF4DD0E1),
                radius = radiusPx,
                center = pos,
                style = Stroke(
                    width = 1.5.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)),
                ),
            )
        }

        if (mode == CutoutToolMode.WAND) {
            wandPulseCenter?.let { c ->
                val arm = 12.dp.toPx()
                drawCircle(
                    color = Color(0xFFFFCA28),
                    radius = 16.dp.toPx(),
                    center = c,
                    style = Stroke(width = 2.dp.toPx()),
                )
                drawLine(Color(0xFFFFCA28), Offset(c.x - arm, c.y), Offset(c.x + arm, c.y), strokeWidth = 2.dp.toPx())
                drawLine(Color(0xFFFFCA28), Offset(c.x, c.y - arm), Offset(c.x, c.y + arm), strokeWidth = 2.dp.toPx())
            }
        }
    }
}

@Composable
internal fun ActiveLayerDragOverlay(
    activeLayer: EditorLayer?,
    onDragLayer: (dxNorm: Float, dyNorm: Float, commit: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val canDrag = activeLayer != null && !activeLayer.locked && activeLayer.visible
    Canvas(
        modifier = modifier.pointerInput(activeLayer?.id, activeLayer?.locked, activeLayer?.visible) {
            if (!canDrag) return@pointerInput
            detectDragGestures(
                onDrag = { change, dragAmount ->
                    change.consume()
                    val dx = dragAmount.x / size.width.toFloat().coerceAtLeast(1f)
                    val dy = dragAmount.y / size.height.toFloat().coerceAtLeast(1f)
                    onDragLayer(dx, dy, false)
                },
                onDragEnd = { onDragLayer(0f, 0f, true) },
                onDragCancel = { onDragLayer(0f, 0f, true) },
            )
        },
    ) {
        if (activeLayer == null || !activeLayer.visible) return@Canvas
        val w = size.width
        val h = size.height
        val pad = 4.dp.toPx()
        val accent = if (activeLayer.locked) Color(0xFFFFCA28) else Color(0xFF4DD0E1)
        val dash = PathEffect.dashPathEffect(floatArrayOf(14f, 10f))
        if (activeLayer.isBaseImage && !activeLayer.hasAnyTransform) {
            drawRect(
                color = accent.copy(alpha = 0.7f),
                topLeft = Offset(pad, pad),
                size = Size(w - pad * 2f, h - pad * 2f),
                style = Stroke(width = 2.dp.toPx(), pathEffect = dash),
            )
        } else {
            val cx = w * (0.5f + activeLayer.offsetX)
            val cy = h * (0.5f + activeLayer.offsetY)
            drawCircle(
                color = accent,
                radius = 7.dp.toPx(),
                center = Offset(cx, cy),
                style = Stroke(width = 2.dp.toPx()),
            )
            drawCircle(
                color = accent.copy(alpha = 0.35f),
                radius = 3.dp.toPx(),
                center = Offset(cx, cy),
            )
            val lineLen = 14.dp.toPx()
            drawLine(accent, Offset(cx - lineLen, cy), Offset(cx + lineLen, cy), strokeWidth = 1.5.dp.toPx())
            drawLine(accent, Offset(cx, cy - lineLen), Offset(cx, cy + lineLen), strokeWidth = 1.5.dp.toPx())
        }
    }
}
