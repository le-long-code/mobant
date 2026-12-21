package com.example.ui.pdfeditor

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.example.capture.RedactionStyle
import com.example.data.pdf.PdfRenderPool
import com.example.ui.theme.StatusError
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

@Composable
fun PdfEditCanvasPane(
    state: PdfEditorUiState,
    renderPool: PdfRenderPool,
    onAddAnnotation: (PdfAnnotation) -> Unit,
    onAddRedaction: (PdfRedactionBox) -> Unit,
    onZoomChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val draft = state.draft ?: return
    val page = state.selectedPage ?: return
    val source = remember(draft.sources, page.sourceId) {
        draft.sources.firstOrNull { it.sourceId == page.sourceId }
    }

    var pageBitmap by remember(page.pageUid, page.rotationQuarterTurns, source?.location) {
        mutableStateOf<Bitmap?>(null)
    }
    var isDecoding by remember(page.pageUid, page.rotationQuarterTurns) { mutableStateOf(true) }
    var panOffset by remember(page.pageUid) { mutableStateOf(Offset.Zero) }

    val draftPoints = remember { mutableStateListOf<PdfNormPoint>() }
    var pendingTextPoint by remember { mutableStateOf<PdfNormPoint?>(null) }
    var pendingTextValue by remember { mutableStateOf("") }

    LaunchedEffect(page.pageUid, page.rotationQuarterTurns, source?.location, state.zoomScale > 1.6f) {
        isDecoding = true
        val targetEdge = if (state.zoomScale > 1.6f) 2200 else 1500
        pageBitmap = renderPool.renderActivePage(source, page, maxLongEdgePx = targetEdge)
        isDecoding = false
    }

    val aspect = remember(pageBitmap) {
        val b = pageBitmap
        if (b != null && b.height > 0) b.width.toFloat() / b.height.toFloat() else 595f / 842f
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .clip(RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center,
    ) {
        val bmp = pageBitmap
        if (isDecoding && bmp == null) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator()
                Spacer(Modifier.height(8.dp))
                Text("Rendering page ${state.selectedPageIndex + 1}…", style = MaterialTheme.typography.bodySmall)
            }
        } else if (bmp != null && !bmp.isRecycled) {
            val isPanMode = state.activeMarkupTool == PdfMarkupTool.PAN
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp)
                    .graphicsLayer(
                        scaleX = state.zoomScale,
                        scaleY = state.zoomScale,
                        translationX = panOffset.x,
                        translationY = panOffset.y,
                    )
                    .pointerInput(isPanMode, state.zoomScale) {
                        if (isPanMode) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                onZoomChange((state.zoomScale * zoom).coerceIn(0.75f, 3.5f))
                                panOffset += pan
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .aspectRatio(aspect)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        .background(Color.White)
                        .pointerInput(state.activeMarkupTool, state.activeMarkupColorArgb, page.pageUid, page.rotationQuarterTurns) {
                            if (state.activeMarkupTool == PdfMarkupTool.PAN) return@pointerInput
                            detectDragGestures(
                                onDragStart = { start ->
                                    val nx = (start.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                    val ny = (start.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                    if (state.activeMarkupTool == PdfMarkupTool.TEXT) {
                                        pendingTextPoint = PdfPageOps.displayToUnrotated(
                                            PdfNormPoint(nx, ny),
                                            page.rotationQuarterTurns,
                                        )
                                        pendingTextValue = ""
                                    } else {
                                        draftPoints.clear()
                                        draftPoints.add(PdfNormPoint(nx, ny))
                                    }
                                },
                                onDrag = { change, _ ->
                                    if (state.activeMarkupTool == PdfMarkupTool.TEXT) return@detectDragGestures
                                    change.consume()
                                    val nx = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                    val ny = (change.position.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                    draftPoints.add(PdfNormPoint(nx, ny))
                                },
                                onDragEnd = {
                                    if (state.activeMarkupTool == PdfMarkupTool.TEXT || draftPoints.size < 2) {
                                        draftPoints.clear()
                                        return@detectDragGestures
                                    }
                                    val rawPts = draftPoints.toList()
                                    draftPoints.clear()
                                    if (state.activeMarkupTool == PdfMarkupTool.REDACT) {
                                        val s = rawPts.first()
                                        val e = rawPts.last()
                                        val unrot = PdfPageOps.displayRectToUnrotated(
                                            PdfNormRect(s.x, s.y, e.x, e.y).normalized(),
                                            page.rotationQuarterTurns,
                                        )
                                        onAddRedaction(
                                            PdfRedactionBox(
                                                rect = unrot,
                                                style = RedactionStyle.SOLID_BAR,
                                                origin = PdfRedactionOrigin.MANUAL,
                                                previewLabel = "Manual redaction",
                                            ),
                                        )
                                    } else {
                                        val pts = when (state.activeMarkupTool) {
                                            PdfMarkupTool.PEN, PdfMarkupTool.HIGHLIGHTER -> rawPts
                                            else -> listOf(rawPts.first(), rawPts.last())
                                        }.map { PdfPageOps.displayToUnrotated(it, page.rotationQuarterTurns) }
                                        onAddAnnotation(
                                            PdfAnnotation(
                                                tool = state.activeMarkupTool,
                                                colorArgb = state.activeMarkupColorArgb,
                                                strokeWidthFraction = state.activeStrokeWidthFraction,
                                                points = pts,
                                            ),
                                        )
                                    }
                                },
                                onDragCancel = { draftPoints.clear() },
                            )
                        },
                ) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "PDF page ${state.selectedPageIndex + 1}",
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val w = size.width
                        val h = size.height
                        val minDim = min(w, h)

                        // Existing annotations
                        page.annotations.forEach { ann ->
                            val pts = ann.points.map { PdfPageOps.unrotatedToDisplay(it, page.rotationQuarterTurns) }
                            val c = Color(ann.colorArgb)
                            val sw = (ann.strokeWidthFraction * minDim).coerceAtLeast(2f)
                            drawPdfAnnotationPreview(ann.tool, pts, c, sw, w, h)
                        }

                        // Existing redaction boxes
                        page.redactions.forEach { r ->
                            val disp = PdfPageOps.unrotatedRectToDisplay(r.rect, page.rotationQuarterTurns)
                            val left = disp.left * w
                            val top = disp.top * h
                            val rw = disp.width * w
                            val rh = disp.height * h
                            drawRect(
                                color = if (r.style == RedactionStyle.SOLID_BAR) Color.Black else Color.DarkGray.copy(alpha = 0.88f),
                                topLeft = Offset(left, top),
                                size = Size(rw, rh),
                            )
                            drawRect(
                                color = StatusError,
                                topLeft = Offset(left, top),
                                size = Size(rw, rh),
                                style = Stroke(width = 2.5f),
                            )
                        }

                        // Live gesture preview
                        if (draftPoints.size >= 2) {
                            if (state.activeMarkupTool == PdfMarkupTool.REDACT) {
                                val s = draftPoints.first()
                                val e = draftPoints.last()
                                drawRect(
                                    color = StatusError.copy(alpha = 0.35f),
                                    topLeft = Offset(min(s.x, e.x) * w, min(s.y, e.y) * h),
                                    size = Size(abs(e.x - s.x) * w, abs(e.y - s.y) * h),
                                )
                            } else {
                                drawPdfAnnotationPreview(
                                    tool = state.activeMarkupTool,
                                    pts = draftPoints,
                                    color = Color(state.activeMarkupColorArgb),
                                    sw = (state.activeStrokeWidthFraction * minDim).coerceAtLeast(2f),
                                    w = w,
                                    h = h,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Floating zoom pill
        Surface(
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
            shape = RoundedCornerShape(999.dp),
            tonalElevation = 4.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 8.dp)) {
                Text(
                    text = "Page ${state.selectedPageIndex + 1}/${draft.pages.size}",
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
                TextButton(onClick = { onZoomChange(1f); panOffset = Offset.Zero }) {
                    Text("${(state.zoomScale * 100).toInt()}%", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }

    if (pendingTextPoint != null) {
        AlertDialog(
            onDismissRequest = { pendingTextPoint = null },
            title = { Text("Add Text Callout") },
            text = {
                OutlinedTextField(
                    value = pendingTextValue,
                    onValueChange = { pendingTextValue = it },
                    label = { Text("Callout text") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val pt = pendingTextPoint
                        if (pt != null && pendingTextValue.isNotBlank()) {
                            onAddAnnotation(
                                PdfAnnotation(
                                    tool = PdfMarkupTool.TEXT,
                                    colorArgb = state.activeMarkupColorArgb,
                                    points = listOf(pt),
                                    text = pendingTextValue.trim(),
                                ),
                            )
                        }
                        pendingTextPoint = null
                    },
                ) { Text("Place") }
            },
            dismissButton = {
                TextButton(onClick = { pendingTextPoint = null }) { Text("Cancel") }
            },
        )
    }
}

private fun DrawScope.drawPdfAnnotationPreview(
    tool: PdfMarkupTool,
    pts: List<PdfNormPoint>,
    color: Color,
    sw: Float,
    w: Float,
    h: Float,
) {
    if (pts.isEmpty()) return
    when (tool) {
        PdfMarkupTool.PEN, PdfMarkupTool.HIGHLIGHTER -> if (pts.size >= 2) {
            val path = Path().apply {
                pts.forEachIndexed { idx, p ->
                    if (idx == 0) moveTo(p.x * w, p.y * h) else lineTo(p.x * w, p.y * h)
                }
            }
            drawPath(
                path = path,
                color = if (tool == PdfMarkupTool.HIGHLIGHTER) color.copy(alpha = 0.35f) else color,
                style = Stroke(width = if (tool == PdfMarkupTool.HIGHLIGHTER) sw * 2.4f else sw),
            )
        }
        PdfMarkupTool.RECT -> if (pts.size >= 2) {
            val s = pts.first()
            val e = pts.last()
            drawRect(
                color = color,
                topLeft = Offset(min(s.x, e.x) * w, min(s.y, e.y) * h),
                size = Size(abs(e.x - s.x) * w, abs(e.y - s.y) * h),
                style = Stroke(width = sw),
            )
        }
        PdfMarkupTool.OVAL -> if (pts.size >= 2) {
            val s = pts.first()
            val e = pts.last()
            drawOval(
                color = color,
                topLeft = Offset(min(s.x, e.x) * w, min(s.y, e.y) * h),
                size = Size(abs(e.x - s.x) * w, abs(e.y - s.y) * h),
                style = Stroke(width = sw),
            )
        }
        PdfMarkupTool.ARROW -> if (pts.size >= 2) {
            val s = pts.first()
            val e = pts.last()
            val x1 = s.x * w
            val y1 = s.y * h
            val x2 = e.x * w
            val y2 = e.y * h
            drawLine(color, Offset(x1, y1), Offset(x2, y2), strokeWidth = sw)
            val angle = atan2((y2 - y1).toDouble(), (x2 - x1).toDouble())
            val head = sw * 4.5f
            drawLine(
                color,
                Offset(x2, y2),
                Offset((x2 - head * cos(angle - 0.5)).toFloat(), (y2 - head * sin(angle - 0.5)).toFloat()),
                strokeWidth = sw,
            )
            drawLine(
                color,
                Offset(x2, y2),
                Offset((x2 - head * cos(angle + 0.5)).toFloat(), (y2 - head * sin(angle + 0.5)).toFloat()),
                strokeWidth = sw,
            )
        }
        PdfMarkupTool.TEXT -> {
            val p = pts.first()
            drawCircle(color = color, radius = 8f, center = Offset(p.x * w, p.y * h))
        }
        PdfMarkupTool.PAN, PdfMarkupTool.REDACT -> Unit
    }
}
