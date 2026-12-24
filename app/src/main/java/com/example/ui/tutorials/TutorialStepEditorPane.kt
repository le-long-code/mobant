package com.example.ui.tutorials

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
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
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.capture.FreeZoneManager
import com.example.capture.RedactionStyle
import com.example.capture.SlideLevel
import com.example.data.local.TutorialStepEntity
import com.example.ui.viewmodel.MobantViewModel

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
        NoStepSelectedCard(
            onPickMoreScreenshots = onPickMoreScreenshots,
            modifier = modifier,
        )
        return
    }

    var titleDraft by remember(step.id, step.stepTitle) { mutableStateOf(step.stepTitle) }
    var instructionDraft by remember(step.id, step.actionInstruction) { mutableStateOf(step.actionInstruction) }
    var includedDraft by remember(step.id, step.isIncluded) { mutableStateOf(step.isIncluded) }
    var focusRectDraft by remember(step.id, step.focusX, step.focusY, step.focusWidth, step.focusHeight) {
        mutableStateOf(NormalizedFocusRect.fromStep(step))
    }
    var freeZonesDraft by remember(
        step.id,
        step.safeZoneX,
        step.safeZoneY,
        step.safeZoneWidth,
        step.safeZoneHeight,
        step.extraSafeZonesJson,
    ) {
        mutableStateOf(NormalizedFocusRect.allSafeZonesFromStep(step))
    }
    var selectedZoneIndex by remember(step.id) { mutableIntStateOf(0) }
    var levelDraft by remember(step.id, step.level) { mutableStateOf(SlideLevel.clamp(step.level)) }
    var activeOverlayLayer by remember(step.id) { mutableStateOf(OverlayVisualStyle.SAFE_ZONE) }
    var dimmedBackdropPreview by remember(step.id) { mutableStateOf(true) }
    val tutorialUiState by viewModel.tutorialsController.uiState.collectAsStateWithLifecycle()
    val overlappingIndices = remember(freeZonesDraft) { FreeZoneManager.overlappingIndices(freeZonesDraft) }
    val clampedSelectedZoneIndex = if (freeZonesDraft.isEmpty()) 0 else selectedZoneIndex.coerceIn(0, freeZonesDraft.lastIndex)

    LaunchedEffect(step.id) {
        titleDraft = step.stepTitle
        instructionDraft = step.actionInstruction
        includedDraft = step.isIncluded
        focusRectDraft = NormalizedFocusRect.fromStep(step)
        freeZonesDraft = NormalizedFocusRect.allSafeZonesFromStep(step)
        selectedZoneIndex = 0
        levelDraft = SlideLevel.clamp(step.level)
    }

    LaunchedEffect(freeZonesDraft.size) {
        if (freeZonesDraft.isEmpty()) {
            selectedZoneIndex = 0
        } else if (selectedZoneIndex > freeZonesDraft.lastIndex) {
            selectedZoneIndex = freeZonesDraft.lastIndex
        }
    }

    fun commitZones(updatedZones: List<NormalizedFocusRect>, activeIdx: Int) {
        val (sorted, newActive) = FreeZoneManager.sortByAreaDescending(updatedZones, activeIdx)
        freeZonesDraft = sorted
        selectedZoneIndex = newActive
        viewModel.updateTutorialStepSafeZone(
            step = step,
            safeZone = sorted.firstOrNull(),
            extraSafeZones = if (sorted.size > 1) sorted.drop(1) else emptyList(),
            filterOverlaps = false,
        )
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
                        dimmedBackdrop = dimmedBackdropPreview && activeOverlayLayer == OverlayVisualStyle.SPOTLIGHT,
                        interactive = activeOverlayLayer == OverlayVisualStyle.SPOTLIGHT,
                        visualStyle = OverlayVisualStyle.SPOTLIGHT,
                        onFocusPreviewChange = { updated -> focusRectDraft = updated },
                        onFocusCommit = { committed ->
                            focusRectDraft = committed
                            viewModel.updateTutorialStepFocus(step, committed)
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                    SpotlightCalloutOverlay(
                        focusRect = freeZonesDraft.firstOrNull(),
                        secondaryRects = if (freeZonesDraft.size > 1) freeZonesDraft.drop(1) else emptyList(),
                        dimmedBackdrop = false,
                        interactive = activeOverlayLayer == OverlayVisualStyle.SAFE_ZONE,
                        visualStyle = OverlayVisualStyle.SAFE_ZONE,
                        selectedZoneIndex = clampedSelectedZoneIndex,
                        overlappingZoneIndices = overlappingIndices,
                        onSelectZone = { idx -> selectedZoneIndex = idx },
                        onZonePreviewChange = { idx, updated ->
                            if (idx in freeZonesDraft.indices) {
                                freeZonesDraft = freeZonesDraft.toMutableList().apply { set(idx, updated) }
                            }
                        },
                        onZoneCommit = { idx, committed ->
                            if (idx in freeZonesDraft.indices) {
                                val nextList = freeZonesDraft.toMutableList().apply { set(idx, committed) }
                                commitZones(nextList, idx)
                            } else {
                                commitZones(freeZonesDraft + committed, freeZonesDraft.size)
                            }
                        },
                        onAddZoneByDraw = { drawn ->
                            if (freeZonesDraft.size < FreeZoneManager.MAX_MANUAL_ZONES) {
                                commitZones(freeZonesDraft + drawn, freeZonesDraft.size)
                            } else {
                                viewModel.emitTutorialSnackbar("Max ${FreeZoneManager.MAX_MANUAL_ZONES} free zones per slide")
                            }
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            // Overlay Layer Switcher (Free Zones shown first and active by default)
            val zoneCount = freeZonesDraft.size
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip(
                    selected = activeOverlayLayer == OverlayVisualStyle.SAFE_ZONE,
                    onClick = { activeOverlayLayer = OverlayVisualStyle.SAFE_ZONE },
                    label = { Text(if (zoneCount > 0) "Free Zones ($zoneCount)" else "Free Zones") },
                    leadingIcon = {
                        Icon(Icons.Filled.CropFree, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    modifier = Modifier.testTag("tutorial_layer_safe_zone_chip"),
                )
                FilterChip(
                    selected = activeOverlayLayer == OverlayVisualStyle.SPOTLIGHT,
                    onClick = { activeOverlayLayer = OverlayVisualStyle.SPOTLIGHT },
                    label = { Text("Spotlight") },
                    leadingIcon = {
                        Icon(Icons.Filled.CenterFocusStrong, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                    modifier = Modifier.testTag("tutorial_layer_spotlight_chip"),
                )
            }

            if (activeOverlayLayer == OverlayVisualStyle.SPOTLIGHT) {
                SpotlightControlsPanel(
                    focusRect = focusRectDraft,
                    dimmedBackdropPreview = dimmedBackdropPreview,
                    canAutoFocus = step.orderIndex > 0,
                    onAddSpotlight = {
                        val defaultRect = NormalizedFocusRect.defaultCenter()
                        focusRectDraft = defaultRect
                        viewModel.updateTutorialStepFocus(step, defaultRect)
                    },
                    onAutoFocus = { viewModel.computeAutoFocusForStep(step) },
                    onToggleDimmedBackdrop = { dimmedBackdropPreview = !dimmedBackdropPreview },
                    onClearFocus = {
                        focusRectDraft = null
                        viewModel.updateTutorialStepFocus(step, null)
                    },
                )
            } else {
                FreeZoneManagerPanel(
                    zones = freeZonesDraft,
                    selectedZoneIndex = clampedSelectedZoneIndex,
                    safeZoneStatus = step.safeZoneStatus,
                    isDetecting = tutorialUiState.isDetectingSafeZones,
                    isCroppingBorders = tutorialUiState.isCroppingBorders,
                    onSelectZone = { idx -> selectedZoneIndex = idx },
                    onAddZone = {
                        val candidate = FreeZoneManager.findNextNonOverlappingZone(freeZonesDraft)
                        if (candidate != null) {
                            commitZones(freeZonesDraft + candidate, freeZonesDraft.size)
                        } else {
                            viewModel.emitTutorialSnackbar(
                                if (freeZonesDraft.size >= FreeZoneManager.MAX_MANUAL_ZONES) {
                                    "Max ${FreeZoneManager.MAX_MANUAL_ZONES} free zones reached"
                                } else {
                                    "No open space left — remove or shrink a zone first"
                                },
                            )
                        }
                    },
                    onRemoveSelectedZone = {
                        val (remaining, nextActive) = FreeZoneManager.removeZoneAt(freeZonesDraft, clampedSelectedZoneIndex)
                        commitZones(remaining, nextActive)
                    },
                    onScaleSelectedZone = { factor ->
                        val current = freeZonesDraft.getOrNull(clampedSelectedZoneIndex) ?: return@FreeZoneManagerPanel
                        val scaled = FreeZoneManager.scaleAroundCenter(current, factor)
                        val nextList = freeZonesDraft.toMutableList().apply { set(clampedSelectedZoneIndex, scaled) }
                        commitZones(nextList, clampedSelectedZoneIndex)
                    },
                    onFixOverlaps = {
                        val fixed = FreeZoneManager.removeOverlapsKeepingLargest(freeZonesDraft)
                        commitZones(fixed, 0)
                    },
                    onDetectAuto = { viewModel.detectSafeZoneForStep(step) },
                    onCropBorders = { viewModel.cropBordersForStep(step) },
                    onClearAll = { commitZones(emptyList(), 0) },
                )
            }

            StepLevelEditorPanel(
                level = levelDraft,
                safeZoneAreaPct = FreeZoneManager.largestAreaFraction(freeZonesDraft)?.let {
                    SlideLevel.fromAreaFraction(it)
                },
                onLevelCommit = { updatedLevel ->
                    levelDraft = updatedLevel
                    viewModel.updateTutorialStepLevel(step, updatedLevel)
                },
            )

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
            StepOcrPrivacyPanel(
                step = step,
                redactionStyle = redactionStyle,
                onRedactionStyleChange = { redactionStyle = it },
                onScanOcr = { viewModel.scanOcrForStep(step) },
                onUseSuggestedTitle = { titleDraft = it },
                onCopyOcrText = { text ->
                    clipboard.setText(AnnotatedString(text))
                    viewModel.emitTutorialSnackbar("Copied OCR text to clipboard")
                },
                onRedactPii = { viewModel.redactSensitiveTextOnStep(step, redactionStyle) },
            )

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
                            level = levelDraft,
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
