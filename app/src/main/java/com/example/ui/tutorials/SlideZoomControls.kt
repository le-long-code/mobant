package com.example.ui.tutorials

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.FitScreen
import androidx.compose.material.icons.filled.PanTool
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.R
import kotlin.math.roundToInt

internal object SlideZoomDefaults {
    const val MIN_ZOOM = 1f
    const val MAX_ZOOM = 4f
    const val ZOOM_STEP = 0.5f
    const val DOUBLE_TAP_ZOOM = 2.2f
    const val MINIMAP_MIN_ZOOM = 2.0f

    fun stepIn(current: Float): Float =
        (current + ZOOM_STEP).coerceAtMost(MAX_ZOOM)

    fun stepOut(current: Float): Float =
        (current - ZOOM_STEP).coerceAtLeast(MIN_ZOOM)

    fun clampOffset(offset: Offset, scale: Float, widthPx: Float, heightPx: Float): Offset {
        if (scale <= 1.01f) return Offset.Zero
        val maxPanX = ((widthPx * (scale - 1f)) / 2f).coerceAtLeast(0f)
        val maxPanY = ((heightPx * (scale - 1f)) / 2f).coerceAtLeast(0f)
        return Offset(
            x = offset.x.coerceIn(-maxPanX, maxPanX),
            y = offset.y.coerceIn(-maxPanY, maxPanY),
        )
    }
}

/**
 * Compact collapsible floating zoom control bar with an optional viewport mini-map
 * shown automatically when zoomed past 200%. Preserves 48dp minimum touch targets.
 */
@Composable
internal fun SlideZoomControlBar(
    zoomScale: Float,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onResetZoom: () -> Unit,
    darkSurface: Boolean = true,
    showPanToggle: Boolean = false,
    isPanMode: Boolean = false,
    onTogglePanMode: () -> Unit = {},
    panOffset: Offset = Offset.Zero,
    stageSize: IntSize = IntSize.Zero,
    tagPrefix: String = "slide_zoom",
    modifier: Modifier = Modifier,
) {
    val canZoomOut = zoomScale > SlideZoomDefaults.MIN_ZOOM + 0.02f
    val canZoomIn = zoomScale < SlideZoomDefaults.MAX_ZOOM - 0.02f
    val pct = (zoomScale * 100f).roundToInt().coerceIn(100, 400)

    var expanded by remember { mutableStateOf(false) }
    var prevZoomed by remember { mutableStateOf(canZoomOut) }
    LaunchedEffect(canZoomOut) {
        if (canZoomOut && !prevZoomed) {
            expanded = true
        } else if (!canZoomOut && prevZoomed) {
            expanded = false
        }
        prevZoomed = canZoomOut
    }

    val containerColor = if (darkSurface) {
        Color(0xD9101720)
    } else {
        MaterialTheme.colorScheme.surface.copy(alpha = 0.92f)
    }
    val borderColor = if (darkSurface) {
        Color.White.copy(alpha = 0.18f)
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }
    val fgActive = if (darkSurface) Color.White else MaterialTheme.colorScheme.onSurface
    val fgDisabled = fgActive.copy(alpha = 0.34f)
    val accent = MaterialTheme.colorScheme.secondary

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        AnimatedVisibility(
            visible = zoomScale >= SlideZoomDefaults.MINIMAP_MIN_ZOOM && stageSize.width > 1 && stageSize.height > 1,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            SlideViewportMiniMap(
                zoomScale = zoomScale,
                panOffset = panOffset,
                stageSize = stageSize,
                containerColor = containerColor,
                borderColor = borderColor,
                accentColor = accent,
                modifier = Modifier.testTag("${tagPrefix}_minimap"),
            )
        }

        Surface(
            shape = RoundedCornerShape(24.dp),
            color = containerColor,
            border = BorderStroke(1.dp, borderColor),
            contentColor = fgActive,
            modifier = Modifier.testTag("${tagPrefix}_bar"),
        ) {
            if (!expanded) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(24.dp))
                        .clickable { expanded = true }
                        .padding(horizontal = if (canZoomOut) 10.dp else 0.dp)
                        .testTag("${tagPrefix}_toggle_button"),
                ) {
                    if (canZoomOut) {
                        Icon(
                            imageVector = Icons.Filled.Search,
                            contentDescription = stringResource(R.string.slide_zoom_expand_cd),
                            tint = accent,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = " $pct%",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = accent,
                            maxLines = 1,
                        )
                    } else {
                        IconButton(
                            onClick = { expanded = true },
                            modifier = Modifier.testTag("${tagPrefix}_expand_icon_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Search,
                                contentDescription = stringResource(R.string.slide_zoom_expand_cd),
                                tint = fgActive,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(0.dp),
                    modifier = Modifier.padding(horizontal = 2.dp),
                ) {
                    if (showPanToggle) {
                        IconButton(
                            onClick = onTogglePanMode,
                            modifier = Modifier.testTag("${tagPrefix}_pan_toggle_button"),
                        ) {
                            Icon(
                                imageVector = if (isPanMode) Icons.Filled.PanTool else Icons.Filled.TouchApp,
                                contentDescription = stringResource(
                                    if (isPanMode) R.string.slide_pan_mode_active_cd else R.string.slide_pan_mode_toggle_cd,
                                ),
                                tint = if (isPanMode) accent else fgActive,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    IconButton(
                        onClick = onZoomOut,
                        enabled = canZoomOut,
                        modifier = Modifier.testTag("${tagPrefix}_out_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Remove,
                            contentDescription = stringResource(R.string.slide_zoom_out_cd),
                            tint = if (canZoomOut) fgActive else fgDisabled,
                            modifier = Modifier.size(18.dp),
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (canZoomOut) accent.copy(alpha = 0.22f) else Color.Transparent,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(enabled = canZoomOut, onClick = onResetZoom)
                            .testTag("${tagPrefix}_percent_button"),
                    ) {
                        Text(
                            text = "$pct%",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = if (canZoomOut) accent else fgActive.copy(alpha = 0.85f),
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                        )
                    }

                    IconButton(
                        onClick = onZoomIn,
                        enabled = canZoomIn,
                        modifier = Modifier.testTag("${tagPrefix}_in_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = stringResource(R.string.slide_zoom_in_cd),
                            tint = if (canZoomIn) fgActive else fgDisabled,
                            modifier = Modifier.size(18.dp),
                        )
                    }

                    if (canZoomOut) {
                        IconButton(
                            onClick = onResetZoom,
                            modifier = Modifier.testTag("${tagPrefix}_fit_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.FitScreen,
                                contentDescription = stringResource(R.string.slide_zoom_fit_cd),
                                tint = accent,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    IconButton(
                        onClick = { expanded = false },
                        modifier = Modifier.testTag("${tagPrefix}_collapse_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ChevronRight,
                            contentDescription = stringResource(R.string.slide_zoom_collapse_cd),
                            tint = fgActive.copy(alpha = 0.78f),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SlideViewportMiniMap(
    zoomScale: Float,
    panOffset: Offset,
    stageSize: IntSize,
    containerColor: Color,
    borderColor: Color,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    val safeScale = zoomScale.coerceAtLeast(1f)
    val stageW = stageSize.width.toFloat().coerceAtLeast(1f)
    val stageH = stageSize.height.toFloat().coerceAtLeast(1f)
    val maxPanX = ((stageW * (safeScale - 1f)) / 2f).coerceAtLeast(1f)
    val maxPanY = ((stageH * (safeScale - 1f)) / 2f).coerceAtLeast(1f)
    val normPanX = if (safeScale <= 1.01f) 0f else (-panOffset.x / maxPanX).coerceIn(-1f, 1f)
    val normPanY = if (safeScale <= 1.01f) 0f else (-panOffset.y / maxPanY).coerceIn(-1f, 1f)

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier,
    ) {
        Canvas(
            modifier = Modifier
                .size(width = 68.dp, height = 44.dp)
                .padding(4.dp),
        ) {
            val w = size.width
            val h = size.height
            drawRoundRect(
                color = borderColor.copy(alpha = 0.55f),
                topLeft = Offset.Zero,
                size = Size(w, h),
                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx()),
                style = Stroke(width = 1.dp.toPx()),
            )
            val vpW = (w / safeScale).coerceIn(6f, w)
            val vpH = (h / safeScale).coerceIn(6f, h)
            val freeX = (w - vpW).coerceAtLeast(0f)
            val freeY = (h - vpH).coerceAtLeast(0f)
            val left = (freeX / 2f) + (normPanX * freeX / 2f)
            val top = (freeY / 2f) + (normPanY * freeY / 2f)
            drawRoundRect(
                color = accentColor.copy(alpha = 0.28f),
                topLeft = Offset(left, top),
                size = Size(vpW, vpH),
                cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
            )
            drawRoundRect(
                color = accentColor,
                topLeft = Offset(left, top),
                size = Size(vpW, vpH),
                cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx()),
                style = Stroke(width = 1.5.dp.toPx()),
            )
        }
    }
}
