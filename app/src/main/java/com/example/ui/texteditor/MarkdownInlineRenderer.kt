package com.example.ui.texteditor

import androidx.compose.foundation.text.ClickableText
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.sp
import com.example.data.text.MarkdownInline
import com.example.ui.theme.JetBrainsMonoFontFamily

@Composable
internal fun RichInlineText(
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
