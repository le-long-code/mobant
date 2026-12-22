package com.example.ui.editor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.example.data.image.ImageHistogram
import com.example.data.image.MarkupTool
import com.example.data.image.NormalizedCropRect
import com.example.data.image.NormalizedPoint
import com.example.data.image.TextOverlayItem
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

private enum class CropHandle {
    TOP_LEFT,
    TOP_RIGHT,
    BOTTOM_LEFT,
    BOTTOM_RIGHT,
    MOVE,
}

@Composable
internal fun CropOverlayLayer(
    cropRect: NormalizedCropRect,
    aspectRatioLock: Float?,
    imageAspectRatio: Float,
    onCropChange: (NormalizedCropRect, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var activeHandle by remember { mutableStateOf<CropHandle?>(null) }
    var draftRect by remember(cropRect) { mutableStateOf(cropRect) }
    val primaryColor = Color(0xFF4DD0E1)

    Canvas(
        modifier = modifier
            .pointerInput(aspectRatioLock, imageAspectRatio) {
                detectDragGestures(
                    onDragStart = { start ->
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        val h = size.height.toFloat().coerceAtLeast(1f)
                        val nx = start.x / w
                        val ny = start.y / h
                        val threshold = 0.11f
                        activeHandle = when {
                            hypot(nx - draftRect.left, ny - draftRect.top) < threshold -> CropHandle.TOP_LEFT
                            hypot(nx - draftRect.right, ny - draftRect.top) < threshold -> CropHandle.TOP_RIGHT
                            hypot(nx - draftRect.left, ny - draftRect.bottom) < threshold -> CropHandle.BOTTOM_LEFT
                            hypot(nx - draftRect.right, ny - draftRect.bottom) < threshold -> CropHandle.BOTTOM_RIGHT
                            nx in draftRect.left..draftRect.right && ny in draftRect.top..draftRect.bottom -> CropHandle.MOVE
                            else -> null
                        }
                    },
                    onDrag = { change, dragAmount ->
                        val handle = activeHandle ?: return@detectDragGestures
                        change.consume()
                        val dx = dragAmount.x / size.width.toFloat().coerceAtLeast(1f)
                        val dy = dragAmount.y / size.height.toFloat().coerceAtLeast(1f)
                        val next = when (handle) {
                            CropHandle.TOP_LEFT -> draftRect.copy(left = draftRect.left + dx, top = draftRect.top + dy).clamped()
                            CropHandle.TOP_RIGHT -> draftRect.copy(right = draftRect.right + dx, top = draftRect.top + dy).clamped()
                            CropHandle.BOTTOM_LEFT -> draftRect.copy(left = draftRect.left + dx, bottom = draftRect.bottom + dy).clamped()
                            CropHandle.BOTTOM_RIGHT -> draftRect.copy(right = draftRect.right + dx, bottom = draftRect.bottom + dy).clamped()
                            CropHandle.MOVE -> {
                                val rw = draftRect.width
                                val rh = draftRect.height
                                val nl = (draftRect.left + dx).coerceIn(0f, 1f - rw)
                                val nt = (draftRect.top + dy).coerceIn(0f, 1f - rh)
                                NormalizedCropRect(nl, nt, nl + rw, nt + rh)
                            }
                        }
                        draftRect = if (aspectRatioLock != null && handle != CropHandle.MOVE) {
                            next.fitAspectRatio(aspectRatioLock, imageAspectRatio)
                        } else {
                            next
                        }
                        onCropChange(draftRect, false)
                    },
                    onDragEnd = {
                        if (activeHandle != null) {
                            onCropChange(draftRect, true)
                        }
                        activeHandle = null
                    },
                    onDragCancel = { activeHandle = null },
                )
            },
    ) {
        val w = size.width
        val h = size.height
        val l = draftRect.left * w
        val t = draftRect.top * h
        val r = draftRect.right * w
        val b = draftRect.bottom * h
        val dimColor = Color.Black.copy(alpha = 0.56f)

        // Dim outer frame
        drawRect(dimColor, Offset(0f, 0f), Size(w, t))
        drawRect(dimColor, Offset(0f, b), Size(w, h - b))
        drawRect(dimColor, Offset(0f, t), Size(l, b - t))
        drawRect(dimColor, Offset(r, t), Size(w - r, b - t))

        // Border
        drawRect(
            color = primaryColor,
            topLeft = Offset(l, t),
            size = Size(r - l, b - t),
            style = Stroke(width = 2.dp.toPx()),
        )

        // Rule of thirds grid
        val thirdColor = Color.White.copy(alpha = 0.42f)
        val gridStroke = 1.dp.toPx()
        for (i in 1..2) {
            val gx = l + (r - l) * (i / 3f)
            val gy = t + (b - t) * (i / 3f)
            drawLine(thirdColor, Offset(gx, t), Offset(gx, b), strokeWidth = gridStroke)
            drawLine(thirdColor, Offset(l, gy), Offset(r, gy), strokeWidth = gridStroke)
        }

        // Corner L-brackets
        val arm = 22.dp.toPx()
        val thick = 4.dp.toPx()
        drawLine(Color.White, Offset(l, t), Offset(l + arm, t), strokeWidth = thick, cap = StrokeCap.Round)
        drawLine(Color.White, Offset(l, t), Offset(l, t + arm), strokeWidth = thick, cap = StrokeCap.Round)
        drawLine(Color.White, Offset(r, t), Offset(r - arm, t), strokeWidth = thick, cap = StrokeCap.Round)
        drawLine(Color.White, Offset(r, t), Offset(r, t + arm), strokeWidth = thick, cap = StrokeCap.Round)
        drawLine(Color.White, Offset(l, b), Offset(l + arm, b), strokeWidth = thick, cap = StrokeCap.Round)
        drawLine(Color.White, Offset(l, b), Offset(l, b - arm), strokeWidth = thick, cap = StrokeCap.Round)
        drawLine(Color.White, Offset(r, b), Offset(r - arm, b), strokeWidth = thick, cap = StrokeCap.Round)
        drawLine(Color.White, Offset(r, b), Offset(r, b - arm), strokeWidth = thick, cap = StrokeCap.Round)
    }
}

@Composable
internal fun MarkupDrawingLayer(
    activeTool: MarkupTool,
    activeColorArgb: Int,
    activeStrokeFraction: Float,
    textOverlays: List<TextOverlayItem>,
    onAddStroke: (MarkupTool, Int, Float, List<NormalizedPoint>) -> Unit,
    onTapForText: () -> Unit,
    onMoveTextOverlay: (Long, Float, Float, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    var activePoints by remember { mutableStateOf<List<NormalizedPoint>>(emptyList()) }
    var draggingTextId by remember { mutableStateOf<Long?>(null) }

    Canvas(
        modifier = modifier
            .pointerInput(activeTool, activeColorArgb, activeStrokeFraction, textOverlays) {
                detectDragGestures(
                    onDragStart = { start ->
                        val nx = (start.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                        val ny = (start.y / size.height.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                        if (activeTool == MarkupTool.TEXT) {
                            val hit = textOverlays.lastOrNull { item ->
                                abs(item.x - nx) < 0.14f && abs(item.y - ny) < 0.08f
                            }
                            if (hit != null) {
                                draggingTextId = hit.id
                            } else {
                                onTapForText()
                            }
                        } else {
                            activePoints = listOf(NormalizedPoint(nx, ny))
                        }
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        val nx = (change.position.x / size.width.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                        val ny = (change.position.y / size.height.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
                        val textId = draggingTextId
                        if (textId != null) {
                            onMoveTextOverlay(textId, nx, ny, false)
                        } else if (activePoints.isNotEmpty()) {
                            activePoints = if (activeTool == MarkupTool.PEN || activeTool == MarkupTool.HIGHLIGHTER) {
                                activePoints + NormalizedPoint(nx, ny)
                            } else {
                                listOf(activePoints.first(), NormalizedPoint(nx, ny))
                            }
                        }
                    },
                    onDragEnd = {
                        val textId = draggingTextId
                        if (textId != null) {
                            draggingTextId = null
                        } else if (activePoints.isNotEmpty()) {
                            onAddStroke(activeTool, activeColorArgb, activeStrokeFraction, activePoints)
                            activePoints = emptyList()
                        }
                    },
                    onDragCancel = {
                        draggingTextId = null
                        activePoints = emptyList()
                    },
                )
            },
    ) {
        if (activePoints.isEmpty()) return@Canvas
        val w = size.width
        val h = size.height
        val minDim = min(w, h).coerceAtLeast(1f)
        val strokePx = (activeStrokeFraction * minDim).coerceAtLeast(2f)
        val drawColor = Color(activeColorArgb)

        when (activeTool) {
            MarkupTool.PEN, MarkupTool.HIGHLIGHTER -> {
                val path = Path().apply {
                    moveTo(activePoints.first().x * w, activePoints.first().y * h)
                    activePoints.drop(1).forEach { lineTo(it.x * w, it.y * h) }
                }
                drawPath(
                    path = path,
                    color = if (activeTool == MarkupTool.HIGHLIGHTER) drawColor.copy(alpha = 0.45f) else drawColor,
                    style = Stroke(
                        width = if (activeTool == MarkupTool.HIGHLIGHTER) strokePx * 2.4f else strokePx,
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round,
                    ),
                )
            }
            MarkupTool.ARROW -> {
                val s = activePoints.first()
                val e = activePoints.last()
                drawLine(drawColor, Offset(s.x * w, s.y * h), Offset(e.x * w, e.y * h), strokeWidth = strokePx, cap = StrokeCap.Round)
            }
            MarkupTool.RECT, MarkupTool.REDACT -> {
                val s = activePoints.first()
                val e = activePoints.last()
                val tl = Offset(min(s.x, e.x) * w, min(s.y, e.y) * h)
                val sz = Size(max(1f, abs(e.x - s.x) * w), max(1f, abs(e.y - s.y) * h))
                if (activeTool == MarkupTool.REDACT) {
                    drawRect(Color.White.copy(alpha = 0.35f), tl, sz)
                    drawRect(Color.White, tl, sz, style = Stroke(width = 2.dp.toPx()))
                } else {
                    drawRect(drawColor, tl, sz, style = Stroke(width = strokePx))
                }
            }
            MarkupTool.OVAL -> {
                val s = activePoints.first()
                val e = activePoints.last()
                val tl = Offset(min(s.x, e.x) * w, min(s.y, e.y) * h)
                val sz = Size(max(1f, abs(e.x - s.x) * w), max(1f, abs(e.y - s.y) * h))
                drawOval(drawColor, tl, sz, style = Stroke(width = strokePx))
            }
            MarkupTool.TEXT -> Unit
        }
    }
}

@Composable
internal fun HistogramOverlayCard(
    histogram: ImageHistogram,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier
            .width(156.dp)
            .height(66.dp),
        shape = RoundedCornerShape(12.dp),
        color = Color(0xCC0D131C),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 6.dp, vertical = 6.dp),
        ) {
            val w = size.width
            val h = size.height
            fun drawChannel(bins: FloatArray, color: Color) {
                val path = Path()
                path.moveTo(0f, h)
                val stepX = w / (bins.size - 1).coerceAtLeast(1)
                bins.forEachIndexed { idx, value ->
                    path.lineTo(idx * stepX, h - value * h)
                }
                path.lineTo(w, h)
                path.close()
                drawPath(path, color.copy(alpha = 0.35f))
                drawPath(path, color.copy(alpha = 0.85f), style = Stroke(width = 1.dp.toPx()))
            }
            drawChannel(histogram.red, Color(0xFFEF5350))
            drawChannel(histogram.green, Color(0xFF66BB6A))
            drawChannel(histogram.blue, Color(0xFF42A5F5))
            drawChannel(histogram.luma, Color.White)
        }
    }
}
