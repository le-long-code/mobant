package com.example.ui.pdfeditor

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.NoteAdd
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CallSplit
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MergeType
import androidx.compose.material.icons.filled.PanTool
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.capture.RedactionStyle
import com.example.core.profile.EffectiveProfileFeatures
import com.example.data.pdf.PdfRenderPool
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusWarning
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

@Composable
fun PdfPageOrganizerRail(
    draft: PdfDraftRecipe,
    selectedIndex: Int,
    multiSelectedUids: Set<String>,
    renderPool: PdfRenderPool,
    horizontal: Boolean,
    onSelectPage: (Int) -> Unit,
    onToggleMultiSelect: (String) -> Unit,
    onMovePage: (Int, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val sourcesById = remember(draft.sources) { draft.sources.associateBy { it.sourceId } }
    if (horizontal) {
        LazyRow(
            modifier = modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(draft.pages, key = { _, p -> p.pageUid }) { idx, page ->
                PageThumbnailCard(
                    index = idx,
                    total = draft.pages.size,
                    page = page,
                    source = sourcesById[page.sourceId],
                    renderPool = renderPool,
                    selected = idx == selectedIndex,
                    multiSelected = page.pageUid in multiSelectedUids,
                    compact = true,
                    onClick = { onSelectPage(idx) },
                    onToggleMultiSelect = { onToggleMultiSelect(page.pageUid) },
                    onMovePrev = if (idx > 0) ({ onMovePage(idx, idx - 1) }) else null,
                    onMoveNext = if (idx < draft.pages.lastIndex) ({ onMovePage(idx, idx + 1) }) else null,
                )
            }
        }
    } else {
        LazyColumn(
            modifier = modifier.fillMaxSize(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Text(
                    text = "PAGES (${draft.pages.size})",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 2.dp),
                )
            }
            itemsIndexed(draft.pages, key = { _, p -> p.pageUid }) { idx, page ->
                PageThumbnailCard(
                    index = idx,
                    total = draft.pages.size,
                    page = page,
                    source = sourcesById[page.sourceId],
                    renderPool = renderPool,
                    selected = idx == selectedIndex,
                    multiSelected = page.pageUid in multiSelectedUids,
                    compact = false,
                    onClick = { onSelectPage(idx) },
                    onToggleMultiSelect = { onToggleMultiSelect(page.pageUid) },
                    onMovePrev = if (idx > 0) ({ onMovePage(idx, idx - 1) }) else null,
                    onMoveNext = if (idx < draft.pages.lastIndex) ({ onMovePage(idx, idx + 1) }) else null,
                )
            }
        }
    }
}

@Composable
private fun PageThumbnailCard(
    index: Int,
    total: Int,
    page: PdfPageEntry,
    source: PdfSourceRef?,
    renderPool: PdfRenderPool,
    selected: Boolean,
    multiSelected: Boolean,
    compact: Boolean,
    onClick: () -> Unit,
    onToggleMultiSelect: () -> Unit,
    onMovePrev: (() -> Unit)?,
    onMoveNext: (() -> Unit)?,
) {
    var thumb by remember(page.pageUid, page.rotationQuarterTurns) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(page.pageUid, page.rotationQuarterTurns, source?.location) {
        thumb = renderPool.renderThumbnail(source, page, maxLongEdgePx = 220)
    }

    val borderColor = when {
        selected -> MaterialTheme.colorScheme.primary
        multiSelected -> MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.outlineVariant
    }

    Surface(
        shape = MaterialTheme.shapes.small,
        tonalElevation = if (selected) 4.dp else 1.dp,
        border = BorderStroke(if (selected || multiSelected) 2.dp else 1.dp, borderColor),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f) else MaterialTheme.colorScheme.surface,
        modifier = (if (compact) Modifier.width(104.dp) else Modifier.fillMaxWidth())
            .clickable(onClick = onClick)
            .testTag("pdf_page_thumb_$index"),
    ) {
        Column(modifier = Modifier.padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(if (compact) 84.dp else 112.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.White),
                contentAlignment = Alignment.Center,
            ) {
                val bmp = thumb
                if (bmp != null && !bmp.isRecycled) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "Page ${index + 1} thumbnail",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                }
                if (page.hasRedactions || page.hasAnnotations) {
                    Surface(
                        color = if (page.hasRedactions) StatusError else MaterialTheme.colorScheme.secondary,
                        shape = RoundedCornerShape(4.dp),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(4.dp),
                    ) {
                        Text(
                            text = if (page.hasRedactions) "R:${page.redactions.size}" else "A:${page.annotations.size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "${index + 1}/$total" + if (page.rotationQuarterTurns > 0) " · ${page.rotationQuarterTurns * 90}°" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                )
                IconButton(
                    onClick = onToggleMultiSelect,
                    modifier = Modifier.testTag("pdf_page_multiselect_$index"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = "Select page ${index + 1} for split",
                        tint = if (multiSelected) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.outlineVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            if (!compact) {
                Row(
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    IconButton(
                        onClick = { onMovePrev?.invoke() },
                        enabled = onMovePrev != null,
                    ) {
                        Icon(Icons.Filled.ArrowUpward, contentDescription = "Move page up", modifier = Modifier.size(18.dp))
                    }
                    IconButton(
                        onClick = { onMoveNext?.invoke() },
                        enabled = onMoveNext != null,
                    ) {
                        Icon(Icons.Filled.ArrowDownward, contentDescription = "Move page down", modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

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
                                    size = Size(kotlin.math.abs(e.x - s.x) * w, kotlin.math.abs(e.y - s.y) * h),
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

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawPdfAnnotationPreview(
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
                size = Size(kotlin.math.abs(e.x - s.x) * w, kotlin.math.abs(e.y - s.y) * h),
                style = Stroke(width = sw),
            )
        }
        PdfMarkupTool.OVAL -> if (pts.size >= 2) {
            val s = pts.first()
            val e = pts.last()
            drawOval(
                color = color,
                topLeft = Offset(min(s.x, e.x) * w, min(s.y, e.y) * h),
                size = Size(kotlin.math.abs(e.x - s.x) * w, kotlin.math.abs(e.y - s.y) * h),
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

@Composable
fun PdfEditToolPanel(
    state: PdfEditorUiState,
    features: EffectiveProfileFeatures,
    controller: PdfEditorController,
    onMergeSafClick: () -> Unit,
    onExportSafClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val draft = state.draft ?: return
    val visibleTabs = remember(features.pdfAnnotateAndRedact) {
        if (features.pdfAnnotateAndRedact) {
            PdfEditToolTab.entries
        } else {
            listOf(PdfEditToolTab.PAGES, PdfEditToolTab.EXPORT)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Tab switcher
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            itemsIndexed(visibleTabs) { _, tab ->
                FilterChip(
                    selected = state.activeEditTab == tab,
                    onClick = { controller.setEditToolTab(tab) },
                    label = { Text(tab.label, maxLines = 1) },
                    modifier = Modifier.testTag("pdf_edit_tab_${tab.name.lowercase()}"),
                )
            }
        }

        when (state.activeEditTab) {
            PdfEditToolTab.PAGES -> {
                Text("Page Operations", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = { controller.rotateSelectedPage(1) }, modifier = Modifier.weight(1f)) {
                        Icon(Icons.AutoMirrored.Filled.RotateRight, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Rotate")
                    }
                    OutlinedButton(onClick = controller::duplicateSelectedPage, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Copy")
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = controller::insertBlankPage, modifier = Modifier.weight(1f)) {
                        Icon(Icons.AutoMirrored.Filled.NoteAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Blank")
                    }
                    OutlinedButton(onClick = controller::deleteSelectedPage, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Delete")
                    }
                }
                if (features.pdfAnnotateAndRedact) {
                    Button(
                        onClick = onMergeSafClick,
                        modifier = Modifier.fillMaxWidth().testTag("pdf_merge_saf_button"),
                    ) {
                        Icon(Icons.Filled.MergeType, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Merge Another PDF (SAF)")
                    }
                    if (state.multiSelectedPageUids.isNotEmpty()) {
                        OutlinedButton(
                            onClick = { controller.exportCopy(splitSelectedOnly = true) },
                            modifier = Modifier.fillMaxWidth().testTag("pdf_split_export_button"),
                        ) {
                            Icon(Icons.Filled.CallSplit, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Split ${state.multiSelectedPageUids.size} Selected Pages")
                        }
                    }
                    OutlinedButton(
                        onClick = controller::sendSelectedPageToImageEditor,
                        modifier = Modifier.fillMaxWidth().testTag("pdf_send_to_image_editor"),
                    ) {
                        Icon(Icons.Filled.AutoFixHigh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Send Page to Image Editor")
                    }
                }
                Text(
                    text = "Tip: Use the checkmark on thumbnails to multi-select pages for Split export, or Up/Down arrows to reorder.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            PdfEditToolTab.ANNOTATE -> {
                Text("Markup Tool", style = MaterialTheme.typography.titleSmall)
                val tools = listOf(
                    PdfMarkupTool.PAN to Icons.Filled.PanTool,
                    PdfMarkupTool.PEN to Icons.Filled.Draw,
                    PdfMarkupTool.HIGHLIGHTER to Icons.Filled.Layers,
                    PdfMarkupTool.ARROW to Icons.AutoMirrored.Filled.ArrowForward,
                    PdfMarkupTool.RECT to Icons.Filled.Add,
                    PdfMarkupTool.OVAL to Icons.Filled.CheckCircle,
                    PdfMarkupTool.TEXT to Icons.Filled.TextFields,
                )
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    tools.chunked(3).forEach { rowTools ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                            rowTools.forEach { (tool, icon) ->
                                FilterChip(
                                    selected = state.activeMarkupTool == tool,
                                    onClick = { controller.setMarkupTool(tool) },
                                    leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                    label = { Text(tool.label, maxLines = 1) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
                Text("Ink Color", style = MaterialTheme.typography.labelLarge)
                val swatches = listOf(
                    0xFFEF5350.toInt(),
                    0xFFFFCA28.toInt(),
                    0xFF4DD0E1.toInt(),
                    0xFF26A69A.toInt(),
                    0xFF1E5F9B.toInt(),
                    0xFF101820.toInt(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    swatches.forEach { argb ->
                        val active = state.activeMarkupColorArgb == argb
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clickable { controller.setMarkupColor(argb) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(if (active) 34.dp else 26.dp)
                                    .clip(CircleShape)
                                    .background(Color(argb))
                                    .border(
                                        width = if (active) 2.5.dp else 1.dp,
                                        color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant,
                                        shape = CircleShape,
                                    ),
                            )
                        }
                    }
                }
                Text(
                    "Stroke Width ${(state.activeStrokeWidthFraction * 1000).toInt() / 10f}%",
                    style = MaterialTheme.typography.labelMedium,
                )
                Slider(
                    value = state.activeStrokeWidthFraction,
                    onValueChange = controller::setStrokeWidth,
                    valueRange = 0.003f..0.024f,
                )
                OutlinedButton(
                    onClick = controller::clearAnnotationsOnSelectedPage,
                    enabled = state.selectedPage?.hasAnnotations == true,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Clear Annotations on Page")
                }
            }

            PdfEditToolTab.REDACT -> {
                Text("True Destructive Redaction", style = MaterialTheme.typography.titleSmall)
                Text(
                    "Redacted pages are rasterized on export so underlying pixels & text streams are physically destroyed (never just covered by a black box).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Button(
                    onClick = { controller.setMarkupTool(PdfMarkupTool.REDACT) },
                    modifier = Modifier.fillMaxWidth().testTag("pdf_redact_draw_mode"),
                ) {
                    Icon(Icons.Filled.Block, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (state.activeMarkupTool == PdfMarkupTool.REDACT) "Drawing Redact Boxes…" else "Draw Redaction Box")
                }
                if (features.pdfFormatLabDeepTools) {
                    OutlinedButton(
                        onClick = controller::scanSelectedPageForPii,
                        enabled = !state.isScanningOcr,
                        modifier = Modifier.fillMaxWidth().testTag("pdf_ocr_scan_pii"),
                    ) {
                        Icon(Icons.Filled.DocumentScanner, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (state.isScanningOcr) "Scanning Page…" else "Scan Page for PII (Offline OCR)")
                    }
                }
                val pageReds = state.selectedPage?.redactions.orEmpty()
                if (pageReds.isNotEmpty()) {
                    Text("Queued on Page ${state.selectedPageIndex + 1} (${pageReds.size})", style = MaterialTheme.typography.labelLarge)
                    pageReds.forEach { red ->
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = red.sensitiveKind?.label ?: "Manual Box",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = StatusError,
                                    )
                                    Text(
                                        text = red.previewLabel.ifBlank { red.style.label },
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                IconButton(onClick = { controller.removeRedaction(state.selectedPageIndex, red.id) }) {
                                    Icon(Icons.Filled.Delete, contentDescription = "Remove redaction box", modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }
            }

            PdfEditToolTab.EXPORT -> {
                Text("Export Copy (Non-Destructive)", style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(
                    value = state.exportOptions.outputName,
                    onValueChange = { name -> controller.updateExportOptions { it.copy(outputName = name) } },
                    label = { Text("Output filename") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text("Flatten Strategy", style = MaterialTheme.typography.labelLarge)
                PdfExportFlattenMode.entries.forEach { mode ->
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        border = BorderStroke(
                            if (state.exportOptions.flattenMode == mode) 2.dp else 1.dp,
                            if (state.exportOptions.flattenMode == mode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { controller.updateExportOptions { it.copy(flattenMode = mode) } },
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(mode.label, style = MaterialTheme.typography.labelLarge)
                            Text(mode.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Add page numbers", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = state.exportOptions.addPageNumbers,
                        onCheckedChange = { v -> controller.updateExportOptions { it.copy(addPageNumbers = v) } },
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Strip Info metadata if redacted", style = MaterialTheme.typography.bodyMedium)
                    Switch(
                        checked = state.exportOptions.stripMetadataOnRedact,
                        onCheckedChange = { v -> controller.updateExportOptions { it.copy(stripMetadataOnRedact = v) } },
                    )
                }
                if (draft.hasAnyRedaction) {
                    Surface(
                        color = StatusWarning.copy(alpha = 0.14f),
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "${draft.totalRedactionCount} redaction(s) queued. Affected pages will be rasterized cleanly with zero selectable text.",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
                Button(
                    onClick = { controller.exportCopy() },
                    enabled = state.exportProgress == null,
                    modifier = Modifier.fillMaxWidth().testTag("pdf_export_workspace_button"),
                ) {
                    Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Export Copy to Workspace")
                }
                OutlinedButton(
                    onClick = onExportSafClick,
                    enabled = state.exportProgress == null,
                    modifier = Modifier.fillMaxWidth().testTag("pdf_export_saf_button"),
                ) {
                    Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Save Copy to Tablet (SAF)")
                }
            }
        }
    }
}

@Composable
fun OcrPiiCandidatesDialog(
    candidates: List<OcrCandidateRedaction>,
    onToggle: (String) -> Unit,
    onApply: (RedactionStyle) -> Unit,
    onDismiss: () -> Unit,
) {
    var style by remember { mutableStateOf(RedactionStyle.SOLID_BAR) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Review Detected PII (${candidates.size})") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "Nothing is redacted automatically. Choose which items to queue as destructive redaction boxes:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RedactionStyle.entries.forEach { option ->
                        FilterChip(
                            selected = style == option,
                            onClick = { style = option },
                            label = { Text(option.label) },
                        )
                    }
                }
                candidates.forEach { c ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onToggle(c.id) },
                    ) {
                        Checkbox(checked = c.selected, onCheckedChange = { onToggle(c.id) })
                        Column(modifier = Modifier.weight(1f)) {
                            Text(c.kind.label, style = MaterialTheme.typography.labelMedium, color = StatusError)
                            Text(c.matchedText, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { onApply(style) }) {
                Text("Queue Selected")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
