package com.example.ui.tutorials

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Title
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.capture.OcrAndRedactionEngine
import com.example.capture.RedactionStyle
import com.example.capture.SafeZoneStatus
import com.example.data.local.TutorialStepEntity
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning

@Composable
internal fun NoStepSelectedCard(
    onPickMoreScreenshots: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxSize(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(
                imageVector = Icons.Filled.PhotoLibrary,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(44.dp),
            )
            Spacer(Modifier.height(12.dp))
            Text("No Step Selected", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(6.dp))
            Text(
                "Import screenshots from your tablet or Workspace captures to start building steps.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = onPickMoreScreenshots,
                modifier = Modifier.testTag("tutorial_empty_import_button"),
            ) {
                Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Import Screenshots")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SpotlightControlsPanel(
    focusRect: NormalizedFocusRect?,
    dimmedBackdropPreview: Boolean,
    canAutoFocus: Boolean,
    onAddSpotlight: () -> Unit,
    onAutoFocus: () -> Unit,
    onToggleDimmedBackdrop: () -> Unit,
    onClearFocus: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (focusRect == null) {
                        "Spotlight: Tap or drag on screenshot to highlight a control"
                    } else {
                        "Spotlight: ${(focusRect.x * 100).toInt()}%, ${(focusRect.y * 100).toInt()}% • " +
                            "${(focusRect.width * 100).toInt()}% × ${(focusRect.height * 100).toInt()}% (drag box or corners)"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (focusRect == null) {
                    OutlinedButton(
                        onClick = onAddSpotlight,
                        modifier = Modifier.testTag("tutorial_add_focus_button"),
                    ) {
                        Icon(Icons.Filled.CenterFocusStrong, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Add Spotlight")
                    }
                }

                OutlinedButton(
                    onClick = onAutoFocus,
                    enabled = canAutoFocus,
                    modifier = Modifier.testTag("tutorial_auto_focus_button"),
                ) {
                    Icon(Icons.Filled.CenterFocusStrong, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Auto-Focus")
                }

                FilterChip(
                    selected = dimmedBackdropPreview,
                    onClick = onToggleDimmedBackdrop,
                    enabled = focusRect != null,
                    label = { Text("Dimmed Backdrop") },
                    leadingIcon = {
                        Icon(Icons.Filled.Visibility, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    modifier = Modifier.testTag("tutorial_dimmed_preview_chip"),
                )

                OutlinedButton(
                    onClick = onClearFocus,
                    enabled = focusRect != null,
                    modifier = Modifier.testTag("tutorial_clear_focus_button"),
                ) {
                    Icon(Icons.Filled.Clear, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Clear Focus")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SafeZoneControlsPanel(
    safeZoneRect: NormalizedFocusRect?,
    safeZoneStatus: String,
    isDetecting: Boolean,
    onDetectSafeZone: () -> Unit,
    onAddCenterFallback: () -> Unit,
    onClearSafeZone: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.28f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val areaPct = if (safeZoneRect != null) (safeZoneRect.width * safeZoneRect.height * 100).toInt() else 0
                Text(
                    text = when {
                        safeZoneRect != null ->
                            "Safe Zone: ${(safeZoneRect.x * 100).toInt()}%, ${(safeZoneRect.y * 100).toInt()}% • " +
                                "${(safeZoneRect.width * 100).toInt()}% × ${(safeZoneRect.height * 100).toInt()}% ($areaPct% open)"
                        safeZoneStatus == SafeZoneStatus.CROWDED ->
                            "Safe Zone: Screen crowded — adjust manually or retry"
                        else ->
                            "Safe Zone: Tap Detect or drag on screenshot to reserve open space"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                val badge = when (safeZoneStatus) {
                    SafeZoneStatus.AUTO -> "AUTO" to StatusSuccess
                    SafeZoneStatus.MANUAL -> "MANUAL" to MaterialTheme.colorScheme.secondary
                    SafeZoneStatus.CROWDED -> "FULL" to StatusWarning
                    else -> null
                }
                if (badge != null) {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = badge.second.copy(alpha = 0.18f),
                    ) {
                        Text(
                            text = badge.first,
                            style = MaterialTheme.typography.labelSmall,
                            color = badge.second,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FilledTonalButton(
                    onClick = onDetectSafeZone,
                    enabled = !isDetecting,
                    modifier = Modifier.testTag("tutorial_detect_safe_zone_button"),
                ) {
                    Icon(Icons.Filled.CropFree, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        when {
                            isDetecting -> "Detecting…"
                            safeZoneRect != null -> "Re-detect"
                            else -> "Detect Safe Zone"
                        },
                    )
                }

                if (safeZoneRect == null) {
                    OutlinedButton(
                        onClick = onAddCenterFallback,
                        enabled = !isDetecting,
                        modifier = Modifier.testTag("tutorial_add_safe_zone_button"),
                    ) {
                        Text("Center Fallback")
                    }
                }

                OutlinedButton(
                    onClick = onClearSafeZone,
                    enabled = !isDetecting && (safeZoneRect != null || safeZoneStatus.isNotEmpty()),
                    modifier = Modifier.testTag("tutorial_clear_safe_zone_button"),
                ) {
                    Icon(Icons.Filled.Clear, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Clear Safe Zone")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StepOcrPrivacyPanel(
    step: TutorialStepEntity,
    redactionStyle: RedactionStyle,
    onRedactionStyleChange: (RedactionStyle) -> Unit,
    onScanOcr: () -> Unit,
    onUseSuggestedTitle: (String) -> Unit,
    onCopyOcrText: (String) -> Unit,
    onRedactPii: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.DocumentScanner,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text("Offline OCR & Privacy", style = MaterialTheme.typography.titleSmall)
                }
                if (step.ocrStatus == "DONE") {
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Text(
                            text = "INDEXED",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        )
                    }
                }
            }

            if (step.ocrText.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = step.ocrText.take(280) + if (step.ocrText.length > 280) "…" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            } else {
                Text(
                    text = if (step.ocrStatus == "EMPTY") {
                        "No readable text found on this slide."
                    } else {
                        "Scan text offline to make this slide searchable, suggest a headline, or blur sensitive data."
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FilledTonalButton(
                    onClick = onScanOcr,
                    modifier = Modifier.testTag("tutorial_scan_ocr_button"),
                ) {
                    Icon(Icons.Filled.DocumentScanner, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (step.ocrText.isBlank()) "Scan Text" else "Re-scan")
                }

                if (step.ocrText.isNotBlank()) {
                    val suggested = remember(step.ocrText) {
                        OcrAndRedactionEngine.suggestHeadlineFromOcr(step.ocrText)
                    }
                    if (!suggested.isNullOrBlank()) {
                        OutlinedButton(
                            onClick = { onUseSuggestedTitle(suggested) },
                            modifier = Modifier.testTag("tutorial_use_ocr_title_button"),
                        ) {
                            Icon(Icons.Filled.Title, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Use as Title")
                        }
                    }
                    OutlinedButton(
                        onClick = { onCopyOcrText(step.ocrText) },
                        modifier = Modifier.testTag("tutorial_copy_ocr_button"),
                    ) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Copy Text")
                    }
                }

                OutlinedButton(
                    onClick = onRedactPii,
                    modifier = Modifier.testTag("tutorial_redact_pii_button"),
                ) {
                    Icon(Icons.Filled.PrivacyTip, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Redact PII")
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                RedactionStyle.entries.forEach { style ->
                    FilterChip(
                        selected = redactionStyle == style,
                        onClick = { onRedactionStyleChange(style) },
                        label = { Text(style.label) },
                        modifier = Modifier.testTag("step_redact_style_${style.name.lowercase()}"),
                    )
                }
            }
        }
    }
}
