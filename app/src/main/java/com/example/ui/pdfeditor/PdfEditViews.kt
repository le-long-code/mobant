package com.example.ui.pdfeditor

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.pdf.PdfRenderPool
import com.example.ui.theme.StatusError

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
