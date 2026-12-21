package com.example.ui.texteditor

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.ClickableText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.outlined.CheckBoxOutlineBlank
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.text.MarkdownBlock
import com.example.data.text.MarkdownInline
import com.example.data.text.TextDocumentFormat
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.PlusJakartaSansFontFamily
import com.example.ui.theme.SpaceGroteskFontFamily

@Composable
fun MarkdownPreviewPane(
    format: TextDocumentFormat,
    rawText: String,
    blocks: List<MarkdownBlock>,
    fontSizeSp: Float,
    modifier: Modifier = Modifier,
) {
    val paper = LocalEditorialPaperColors.current
    val context = LocalContext.current
    var pendingExternalUrl by remember { mutableStateOf<String?>(null) }

    Surface(
        modifier = modifier
            .fillMaxSize()
            .testTag("text_editor_preview_pane"),
        color = paper.paperSheet,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, paper.ruleBorder),
    ) {
        if (rawText.isBlank()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (format == TextDocumentFormat.MARKDOWN) {
                        "Start typing Markdown to see your live editorial preview here."
                    } else {
                        "Empty plain text document."
                    },
                    style = TextStyle(
                        fontFamily = PlusJakartaSansFontFamily,
                        fontSize = 14.sp,
                        lineHeight = 22.sp,
                        color = paper.inkMuted,
                    ),
                )
            }
        } else if (format == TextDocumentFormat.PLAIN_TEXT) {
            SelectionContainer {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 24.dp, vertical = 22.dp),
                ) {
                    item {
                        Text(
                            text = rawText,
                            style = TextStyle(
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = fontSizeSp.sp,
                                lineHeight = (fontSizeSp * 1.6f).sp,
                                color = paper.ink,
                            ),
                        )
                    }
                }
            }
        } else {
            SelectionContainer {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 24.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    itemsIndexed(blocks, key = { index, block -> "${index}_${block::class.simpleName}" }) { _, block ->
                        MarkdownBlockView(
                            block = block,
                            paper = paper,
                            bodyFontSizeSp = fontSizeSp,
                            onLinkClick = { url -> pendingExternalUrl = url },
                        )
                    }
                }
            }
        }
    }

    pendingExternalUrl?.let { url ->
        AlertDialog(
            onDismissRequest = { pendingExternalUrl = null },
            title = { Text("Open External Link?") },
            text = {
                Text(
                    text = url,
                    style = TextStyle(fontFamily = JetBrainsMonoFontFamily, fontSize = 13.sp),
                )
            },
            confirmButton = {
                Button(onClick = {
                    pendingExternalUrl = null
                    if (url.startsWith("http://") || url.startsWith("https://") || url.startsWith("mailto:")) {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                        }
                    }
                }) {
                    Text("Open")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingExternalUrl = null }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun MarkdownBlockView(
    block: MarkdownBlock,
    paper: EditorialPaperColors,
    bodyFontSizeSp: Float,
    onLinkClick: (String) -> Unit,
) {
    when (block) {
        is MarkdownBlock.Heading -> {
            val size = when (block.level) {
                1 -> bodyFontSizeSp + 11f
                2 -> bodyFontSizeSp + 7f
                3 -> bodyFontSizeSp + 4f
                4 -> bodyFontSizeSp + 2f
                else -> bodyFontSizeSp + 1f
            }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                RichInlineText(
                    spans = block.spans,
                    paper = paper,
                    baseStyle = TextStyle(
                        fontFamily = SpaceGroteskFontFamily,
                        fontWeight = if (block.level <= 2) FontWeight.Bold else FontWeight.SemiBold,
                        fontSize = size.sp,
                        lineHeight = (size * 1.28f).sp,
                        color = paper.ink,
                    ),
                    onLinkClick = onLinkClick,
                )
                if (block.level <= 2) {
                    HorizontalDivider(color = paper.ruleBorder, thickness = 1.dp)
                }
            }
        }

        is MarkdownBlock.Paragraph -> {
            RichInlineText(
                spans = block.spans,
                paper = paper,
                baseStyle = TextStyle(
                    fontFamily = PlusJakartaSansFontFamily,
                    fontSize = bodyFontSizeSp.sp,
                    lineHeight = (bodyFontSizeSp * 1.6f).sp,
                    color = paper.ink,
                ),
                onLinkClick = onLinkClick,
            )
        }

        is MarkdownBlock.BlockQuote -> {
            val quoteBarColor = paper.quoteBar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(paper.paperElevated.copy(alpha = 0.6f), RoundedCornerShape(topEnd = 8.dp, bottomEnd = 8.dp))
                    .drawBehind {
                        drawLine(
                            color = quoteBarColor,
                            start = Offset(0f, 0f),
                            end = Offset(0f, size.height),
                            strokeWidth = 4.dp.toPx(),
                        )
                    }
                    .padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
            ) {
                RichInlineText(
                    spans = block.spans,
                    paper = paper,
                    baseStyle = TextStyle(
                        fontFamily = PlusJakartaSansFontFamily,
                        fontStyle = FontStyle.Italic,
                        fontSize = bodyFontSizeSp.sp,
                        lineHeight = (bodyFontSizeSp * 1.55f).sp,
                        color = paper.inkMuted,
                    ),
                    onLinkClick = onLinkClick,
                )
            }
        }

        is MarkdownBlock.CodeBlock -> {
            Surface(
                color = paper.codeBackground,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, paper.ruleBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (block.language.isNotBlank()) {
                        Surface(
                            color = paper.accentContainer,
                            shape = RoundedCornerShape(6.dp),
                        ) {
                            Text(
                                text = block.language.uppercase(),
                                style = TextStyle(
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = paper.onAccentContainer,
                                ),
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Box(modifier = Modifier.horizontalScroll(rememberScrollState())) {
                        Text(
                            text = block.code.ifEmpty { " " },
                            style = TextStyle(
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = (bodyFontSizeSp - 1.5f).coerceAtLeast(11f).sp,
                                lineHeight = (bodyFontSizeSp * 1.48f).sp,
                                color = paper.ink,
                            ),
                        )
                    }
                }
            }
        }

        is MarkdownBlock.BulletItem -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = (block.indentLevel * 18).dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Text(
                    text = "•",
                    style = TextStyle(
                        fontFamily = PlusJakartaSansFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = (bodyFontSizeSp + 1f).sp,
                        color = paper.accent,
                    ),
                )
                RichInlineText(
                    spans = block.spans,
                    paper = paper,
                    baseStyle = TextStyle(
                        fontFamily = PlusJakartaSansFontFamily,
                        fontSize = bodyFontSizeSp.sp,
                        lineHeight = (bodyFontSizeSp * 1.55f).sp,
                        color = paper.ink,
                    ),
                    onLinkClick = onLinkClick,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        is MarkdownBlock.NumberedItem -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = (block.indentLevel * 18).dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Text(
                    text = "${block.number}.",
                    style = TextStyle(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = (bodyFontSizeSp - 0.5f).sp,
                        lineHeight = (bodyFontSizeSp * 1.55f).sp,
                        color = paper.accent,
                    ),
                )
                RichInlineText(
                    spans = block.spans,
                    paper = paper,
                    baseStyle = TextStyle(
                        fontFamily = PlusJakartaSansFontFamily,
                        fontSize = bodyFontSizeSp.sp,
                        lineHeight = (bodyFontSizeSp * 1.55f).sp,
                        color = paper.ink,
                    ),
                    onLinkClick = onLinkClick,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        is MarkdownBlock.TaskItem -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = (block.indentLevel * 18).dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Icon(
                    imageVector = if (block.checked) Icons.Filled.CheckBox else Icons.Outlined.CheckBoxOutlineBlank,
                    contentDescription = if (block.checked) "Completed task" else "Incomplete task",
                    tint = if (block.checked) paper.savedSage else paper.inkMuted,
                    modifier = Modifier
                        .padding(top = 2.dp)
                        .size(18.dp),
                )
                RichInlineText(
                    spans = block.spans,
                    paper = paper,
                    baseStyle = TextStyle(
                        fontFamily = PlusJakartaSansFontFamily,
                        fontSize = bodyFontSizeSp.sp,
                        lineHeight = (bodyFontSizeSp * 1.55f).sp,
                        color = if (block.checked) paper.inkMuted else paper.ink,
                        textDecoration = if (block.checked) TextDecoration.LineThrough else TextDecoration.None,
                    ),
                    onLinkClick = onLinkClick,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        is MarkdownBlock.Table -> {
            Surface(
                color = paper.paperElevated.copy(alpha = 0.45f),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, paper.ruleBorder),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    // Header row
                    Row(
                        modifier = Modifier
                            .background(paper.paperElevated)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        block.headers.forEach { cell ->
                            RichInlineText(
                                spans = cell,
                                paper = paper,
                                baseStyle = TextStyle(
                                    fontFamily = PlusJakartaSansFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = (bodyFontSizeSp - 1f).sp,
                                    color = paper.ink,
                                ),
                                onLinkClick = onLinkClick,
                                modifier = Modifier.width(128.dp),
                            )
                        }
                    }
                    HorizontalDivider(color = paper.ruleBorder)
                    block.rows.forEachIndexed { rowIdx, row ->
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            block.headers.indices.forEach { colIdx ->
                                val cell = row.getOrNull(colIdx).orEmpty()
                                RichInlineText(
                                    spans = cell,
                                    paper = paper,
                                    baseStyle = TextStyle(
                                        fontFamily = PlusJakartaSansFontFamily,
                                        fontSize = (bodyFontSizeSp - 1f).sp,
                                        color = paper.ink,
                                    ),
                                    onLinkClick = onLinkClick,
                                    modifier = Modifier.width(128.dp),
                                )
                            }
                        }
                        if (rowIdx < block.rows.lastIndex) {
                            HorizontalDivider(color = paper.ruleBorder.copy(alpha = 0.6f))
                        }
                    }
                }
            }
        }

        MarkdownBlock.HorizontalRule -> {
            Spacer(Modifier.height(4.dp))
            HorizontalDivider(color = paper.ruleBorder, thickness = 1.5.dp)
            Spacer(Modifier.height(4.dp))
        }
    }
}

@Composable
private fun RichInlineText(
    spans: List<MarkdownInline>,
    paper: EditorialPaperColors,
    baseStyle: TextStyle,
    onLinkClick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val annotated = remember(spans, paper) {
        buildAnnotatedString {
            appendInlineSpans(spans, paper)
        }
    }
    val hasLinks = remember(annotated) {
        annotated.getStringAnnotations(tag = LINK_ANNOTATION_TAG, start = 0, end = annotated.length).isNotEmpty()
    }
    if (hasLinks) {
        @Suppress("DEPRECATION")
        ClickableText(
            text = annotated,
            style = baseStyle,
            modifier = modifier,
            onClick = { offset ->
                annotated.getStringAnnotations(tag = LINK_ANNOTATION_TAG, start = offset, end = offset)
                    .firstOrNull()
                    ?.let { onLinkClick(it.item) }
            },
        )
    } else {
        Text(text = annotated, style = baseStyle, modifier = modifier)
    }
}

private fun AnnotatedString.Builder.appendInlineSpans(
    spans: List<MarkdownInline>,
    paper: EditorialPaperColors,
) {
    for (span in spans) {
        when (span) {
            is MarkdownInline.Plain -> append(span.text)
            is MarkdownInline.Bold -> {
                val start = length
                appendInlineSpans(span.children, paper)
                addStyle(SpanStyle(fontWeight = FontWeight.Bold), start, length)
            }
            is MarkdownInline.Italic -> {
                val start = length
                appendInlineSpans(span.children, paper)
                addStyle(SpanStyle(fontStyle = FontStyle.Italic), start, length)
            }
            is MarkdownInline.BoldItalic -> {
                val start = length
                appendInlineSpans(span.children, paper)
                addStyle(SpanStyle(fontWeight = FontWeight.Bold, fontStyle = FontStyle.Italic), start, length)
            }
            is MarkdownInline.Strikethrough -> {
                val start = length
                appendInlineSpans(span.children, paper)
                addStyle(SpanStyle(textDecoration = TextDecoration.LineThrough, color = paper.inkMuted), start, length)
            }
            is MarkdownInline.Code -> {
                val start = length
                append(" ${span.text} ")
                addStyle(
                    SpanStyle(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 0.9.emOrDefault(),
                        background = paper.codeBackground,
                        color = paper.accent,
                    ),
                    start,
                    length,
                )
            }
            is MarkdownInline.Link -> {
                val start = length
                append(span.label)
                addStyle(
                    SpanStyle(
                        color = paper.accent,
                        textDecoration = TextDecoration.Underline,
                        fontWeight = FontWeight.Medium,
                    ),
                    start,
                    length,
                )
                addStringAnnotation(tag = LINK_ANNOTATION_TAG, annotation = span.url, start = start, end = length)
            }
        }
    }
}

private fun Double.emOrDefault() = (this * 14f).sp

private const val LINK_ANNOTATION_TAG = "md_link"
