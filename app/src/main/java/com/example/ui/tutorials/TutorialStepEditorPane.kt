package com.example.ui.tutorials

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DocumentScanner
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Title
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.capture.OcrAndRedactionEngine
import com.example.capture.RedactionStyle
import com.example.data.local.TutorialStepEntity
import com.example.ui.viewmodel.MobantViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TutorialStepEditorPane(
    step: TutorialStepEntity?,
    totalSteps: Int,
    viewModel: MobantViewModel,
    showBackButton: Boolean,
    onBack: () -> Unit,
    onPickMoreScreenshots: () -> Unit,
    cacheBustToken: Long = 0L,
    modifier: Modifier = Modifier,
) {
    if (step == null) {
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
        return
    }

    var titleDraft by remember(step.id, step.stepTitle) { mutableStateOf(step.stepTitle) }
    var instructionDraft by remember(step.id, step.actionInstruction) { mutableStateOf(step.actionInstruction) }
    var includedDraft by remember(step.id, step.isIncluded) { mutableStateOf(step.isIncluded) }
    var focusRectDraft by remember(step.id, step.focusX, step.focusY, step.focusWidth, step.focusHeight) {
        mutableStateOf(NormalizedFocusRect.fromStep(step))
    }
    var dimmedBackdropPreview by remember(step.id) { mutableStateOf(true) }

    LaunchedEffect(step.id) {
        titleDraft = step.stepTitle
        instructionDraft = step.actionInstruction
        includedDraft = step.isIncluded
        focusRectDraft = NormalizedFocusRect.fromStep(step)
    }

    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var redactionStyle by remember { mutableStateOf(RedactionStyle.PIXELATE) }
    val imageFile = remember(step.imageRelativePath) {
        viewModel.tutorialRepository.storageEngine.resolveFile(step.imageRelativePath)
    }
    val imageAspectRatio = rememberImageAspectRatio(imageFile)
    val imageRequest = remember(imageFile, step.id, cacheBustToken) {
        ImageRequest.Builder(context)
            .data(imageFile)
            .memoryCacheKey("${imageFile.absolutePath}_${step.id}_$cacheBustToken")
            .diskCacheKey("${imageFile.absolutePath}_${step.id}_$cacheBustToken")
            .build()
    }

    Card(
        modifier = modifier.fillMaxSize(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val compactHeader = maxWidth < 420.dp
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(if (compactHeader) 4.dp else 8.dp),
                    ) {
                        if (showBackButton) {
                            IconButton(
                                onClick = onBack,
                                modifier = Modifier.testTag("tutorial_step_back_button"),
                            ) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to step list")
                            }
                        }
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Text(
                                text = if (compactHeader) {
                                    "#${step.orderIndex + 1}/$totalSteps"
                                } else {
                                    "STEP ${step.orderIndex + 1} / $totalSteps"
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = if (compactHeader) 8.dp else 10.dp, vertical = 5.dp),
                            )
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(if (compactHeader) 0.dp else 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (compactHeader) {
                            IconButton(
                                onClick = { viewModel.handoffEditTutorialStepImage(step, fromMiniApp = "Tutorials") },
                                modifier = Modifier.testTag("tutorial_edit_image_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.AutoFixHigh,
                                    contentDescription = "Edit Image",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            if (step.artifactId != null) {
                                IconButton(
                                    onClick = { viewModel.handoffOpenTutorialStepInFiles(step) },
                                    modifier = Modifier.testTag("tutorial_inspect_in_files_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.FolderOpen,
                                        contentDescription = "Open in Files",
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        } else {
                            FilledTonalButton(
                                onClick = { viewModel.handoffEditTutorialStepImage(step, fromMiniApp = "Tutorials") },
                                modifier = Modifier.testTag("tutorial_edit_image_button"),
                            ) {
                                Icon(Icons.Filled.AutoFixHigh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Edit Image")
                            }
                            if (step.artifactId != null) {
                                OutlinedButton(
                                    onClick = { viewModel.handoffOpenTutorialStepInFiles(step) },
                                    modifier = Modifier.testTag("tutorial_inspect_in_files_button"),
                                ) {
                                    Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Open in Files")
                                }
                            }
                        }
                        IconButton(
                            onClick = { viewModel.deleteTutorialStep(step) },
                            modifier = Modifier.testTag("tutorial_delete_step_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Delete,
                                contentDescription = "Delete step",
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }

            // Interactive Spotlight / Callout Canvas over Screenshot
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 210.dp, max = 360.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                val frameHeight = if (maxHeight < 360.dp) maxHeight else 360.dp
                val fitWidth = frameHeight * imageAspectRatio
                val imageBoxModifier = if (fitWidth <= maxWidth) {
                    Modifier
                        .height(frameHeight)
                        .aspectRatio(imageAspectRatio)
                } else {
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(imageAspectRatio)
                }

                Box(
                    modifier = imageBoxModifier
                        .clip(RoundedCornerShape(10.dp))
                        .testTag("tutorial_spotlight_canvas"),
                ) {
                    AsyncImage(
                        model = imageRequest,
                        contentDescription = "Screenshot for ${step.stepTitle}",
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier.fillMaxSize(),
                    )
                    SpotlightCalloutOverlay(
                        focusRect = focusRectDraft,
                        dimmedBackdrop = dimmedBackdropPreview,
                        interactive = true,
                        onFocusPreviewChange = { updated -> focusRectDraft = updated },
                        onFocusCommit = { committed ->
                            focusRectDraft = committed
                            viewModel.updateTutorialStepFocus(step, committed)
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            // Spotlight Controls Row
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
                        val activeRect = focusRectDraft
                        Text(
                            text = if (activeRect == null) {
                                "Spotlight: Tap or drag on screenshot to highlight a control"
                            } else {
                                "Spotlight: ${(activeRect.x * 100).toInt()}%, ${(activeRect.y * 100).toInt()}% • " +
                                    "${(activeRect.width * 100).toInt()}% × ${(activeRect.height * 100).toInt()}% (drag box or corners)"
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
                        if (focusRectDraft == null) {
                            OutlinedButton(
                                onClick = {
                                    val defaultRect = NormalizedFocusRect.defaultCenter()
                                    focusRectDraft = defaultRect
                                    viewModel.updateTutorialStepFocus(step, defaultRect)
                                },
                                modifier = Modifier.testTag("tutorial_add_focus_button"),
                            ) {
                                Icon(Icons.Filled.CenterFocusStrong, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Add Spotlight")
                            }
                        }

                        OutlinedButton(
                            onClick = { viewModel.computeAutoFocusForStep(step) },
                            enabled = step.orderIndex > 0,
                            modifier = Modifier.testTag("tutorial_auto_focus_button"),
                        ) {
                            Icon(Icons.Filled.CenterFocusStrong, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Auto-Focus")
                        }

                        FilterChip(
                            selected = dimmedBackdropPreview,
                            onClick = { dimmedBackdropPreview = !dimmedBackdropPreview },
                            enabled = focusRectDraft != null,
                            label = { Text("Dimmed Backdrop") },
                            leadingIcon = {
                                Icon(Icons.Filled.Visibility, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            modifier = Modifier.testTag("tutorial_dimmed_preview_chip"),
                        )

                        OutlinedButton(
                            onClick = {
                                focusRectDraft = null
                                viewModel.updateTutorialStepFocus(step, null)
                            },
                            enabled = focusRectDraft != null,
                            modifier = Modifier.testTag("tutorial_clear_focus_button"),
                        ) {
                            Icon(Icons.Filled.Clear, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Clear Focus")
                        }
                    }
                }
            }

            OutlinedTextField(
                value = titleDraft,
                onValueChange = { titleDraft = it },
                label = { Text("Step Headline") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("tutorial_step_title_input"),
            )

            OutlinedTextField(
                value = instructionDraft,
                onValueChange = { instructionDraft = it },
                label = { Text("Action Instruction") },
                placeholder = { Text("Describe the tap, input, or action the user should take...") },
                minLines = 3,
                maxLines = 6,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("tutorial_step_instruction_input"),
            )

            // Offline OCR & Privacy Redaction Panel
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
                            onClick = { viewModel.scanOcrForStep(step) },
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
                                    onClick = { titleDraft = suggested },
                                    modifier = Modifier.testTag("tutorial_use_ocr_title_button"),
                                ) {
                                    Icon(Icons.Filled.Title, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Use as Title")
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    clipboard.setText(AnnotatedString(step.ocrText))
                                    viewModel.emitTutorialSnackbar("Copied OCR text to clipboard")
                                },
                                modifier = Modifier.testTag("tutorial_copy_ocr_button"),
                            ) {
                                Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Copy Text")
                            }
                        }

                        OutlinedButton(
                            onClick = { viewModel.redactSensitiveTextOnStep(step, redactionStyle) },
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
                                onClick = { redactionStyle = style },
                                label = { Text(style.label) },
                                modifier = Modifier.testTag("step_redact_style_${style.name.lowercase()}"),
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Include in Slideshow", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Toggle off to keep this frame as reference without showing it in exports.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = includedDraft,
                    onCheckedChange = { includedDraft = it },
                    modifier = Modifier.testTag("tutorial_step_include_switch"),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                Button(
                    onClick = {
                        viewModel.saveTutorialStep(
                            step = step,
                            stepTitle = titleDraft,
                            actionInstruction = instructionDraft,
                            isIncluded = includedDraft,
                            focusRect = focusRectDraft,
                        )
                    },
                    modifier = Modifier.testTag("tutorial_save_step_button"),
                ) {
                    Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Save Step")
                }
            }
        }
    }
}
