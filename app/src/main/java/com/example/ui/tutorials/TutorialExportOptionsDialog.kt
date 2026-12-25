package com.example.ui.tutorials

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.CropLandscape
import androidx.compose.material.icons.filled.CropPortrait
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PersonSearch
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.StayCurrentPortrait
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.capture.SlideLevel
import com.example.data.export.CropImageFormat
import com.example.data.export.PdfContentMode
import com.example.data.export.PdfPageOrientation
import com.example.data.export.PdfPageSizePreset
import com.example.data.export.RepoAssetEncoding
import com.example.data.export.TutorialExportFormat
import com.example.data.export.TutorialPdfExportOptions
import com.example.data.local.TutorialStepEntity

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TutorialExportOptionsDialog(
    projectTitle: String,
    slideCount: Int,
    totalStepCount: Int = slideCount,
    steps: List<TutorialStepEntity> = emptyList(),
    filmstripLevelMin: Int = SlideLevel.MIN,
    filmstripLevelMax: Int = SlideLevel.MAX,
    initialOptions: TutorialPdfExportOptions,
    onDismiss: () -> Unit,
    onRunBenchmark: () -> Unit = {},
    onConfirmExport: (TutorialPdfExportOptions) -> Unit,
) {
    var contentMode by remember(initialOptions) { mutableStateOf(initialOptions.contentMode) }
    var pageSizePreset by remember(initialOptions) { mutableStateOf(initialOptions.pageSizePreset) }
    var orientation by remember(initialOptions) { mutableStateOf(initialOptions.orientation) }
    var exportFormat by remember(initialOptions) { mutableStateOf(initialOptions.exportFormat) }
    var embedRepoPayload by remember(initialOptions) { mutableStateOf(initialOptions.embedRepoPayload) }
    var repoAssetEncoding by remember(initialOptions) { mutableStateOf(initialOptions.repoAssetEncoding) }
    val (initMin, initMax) = SlideLevel.normalizeRange(initialOptions.minLevel, initialOptions.maxLevel)
    var minLevel by remember(initialOptions) { mutableIntStateOf(initMin) }
    var maxLevel by remember(initialOptions) { mutableIntStateOf(initMax) }
    var cropImageFormat by remember(initialOptions) { mutableStateOf(initialOptions.cropImageFormat) }
    var includeUnzonedFallback by remember(initialOptions) { mutableStateOf(initialOptions.includeUnzonedFallback) }
    var cutoutWebpMode by remember(initialOptions) { mutableStateOf(initialOptions.cutoutWebpMode) }

    val isCroppedZip = exportFormat == TutorialExportFormat.CROPPED_IMAGES_ZIP
    val isCutoutsZip = exportFormat == TutorialExportFormat.SUBJECT_CUTOUTS_ZIP
    val isAnyAssetZip = isCroppedZip || isCutoutsZip
    val activeSteps = remember(steps) { steps.filter { it.isIncluded } }
    val matchingSteps = remember(activeSteps, minLevel, maxLevel) {
        activeSteps.filter { SlideLevel.matchesRange(it.level, minLevel, maxLevel) }
    }
    val matchingWithZoneCount = remember(matchingSteps) {
        matchingSteps.count { NormalizedFocusRect.fromStepSafeZone(it) != null }
    }
    val matchingZoneCropCount = remember(matchingSteps) {
        matchingSteps.sumOf { NormalizedFocusRect.allSafeZonesFromStep(it).size }
    }
    val matchingWithCutoutSlideCount = remember(matchingSteps) {
        matchingSteps.count { com.example.capture.SubjectCutoutMath.decodeCutoutRecords(it.subjectCutoutsJson).isNotEmpty() }
    }
    val matchingCutoutCount = remember(matchingSteps) {
        matchingSteps.sumOf { com.example.capture.SubjectCutoutMath.decodeCutoutRecords(it.subjectCutoutsJson).size }
    }
    val matchingUnzonedCount = (matchingSteps.size - matchingWithZoneCount).coerceAtLeast(0)
    val effectiveTotalActive = if (steps.isNotEmpty()) activeSteps.size else slideCount
    val matchingCount = if (steps.isNotEmpty()) matchingSteps.size else slideCount
    val qualifyingCount = when {
        steps.isEmpty() -> slideCount
        isCutoutsZip -> matchingCutoutCount
        isCroppedZip && !includeUnzonedFallback -> matchingZoneCropCount
        isCroppedZip && includeUnzonedFallback -> matchingZoneCropCount + matchingUnzonedCount
        else -> matchingCount
    }
    val filmstripFilterActive = SlideLevel.isRangeActive(filmstripLevelMin, filmstripLevelMax)
    val filmstripDiffers = filmstripLevelMin != minLevel || filmstripLevelMax != maxLevel

    val previewSlug = remember(projectTitle) {
        projectTitle
            .trim()
            .lowercase()
            .replace(Regex("[^a-z0-9_\\-]"), "_")
            .trim('_')
            .take(28)
            .ifEmpty { "tutorial" }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Export Tutorial") },
        text = {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .testTag("tutorial_export_options_dialog"),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Configure output & PDF layout for \"$projectTitle\" ($slideCount active slide(s)).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                // Output Format
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Export Format", style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        TutorialExportFormat.entries.forEach { format ->
                            FilterChip(
                                selected = exportFormat == format,
                                onClick = { exportFormat = format },
                                label = { Text(format.label) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = when (format) {
                                            TutorialExportFormat.PDF_AND_MD -> Icons.Filled.PictureAsPdf
                                            TutorialExportFormat.ZIP_ARCHIVE -> Icons.Filled.FolderZip
                                            TutorialExportFormat.PDF_MD_AND_ZIP -> Icons.Filled.FolderZip
                                            TutorialExportFormat.CROPPED_IMAGES_ZIP -> Icons.Filled.Crop
                                            TutorialExportFormat.SUBJECT_CUTOUTS_ZIP -> Icons.Filled.PersonSearch
                                        },
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                },
                                modifier = Modifier.testTag("export_format_${format.name}"),
                            )
                        }
                    }
                    Text(
                        text = exportFormat.description,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (exportFormat != TutorialExportFormat.PDF_AND_MD) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("export_zip_structure_preview"),
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Icon(
                                    imageVector = when {
                                        isCutoutsZip -> Icons.Filled.PersonSearch
                                        isCroppedZip -> Icons.Filled.Crop
                                        else -> Icons.Filled.FolderZip
                                    },
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.size(18.dp),
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = when {
                                            isCutoutsZip -> "Unzips into subfolder: ${previewSlug}_cutouts_xxxxx/"
                                            isCroppedZip -> "Unzips into subfolder: ${previewSlug}_crops_xxxxx/"
                                            else -> "Unzips into subfolder: ${previewSlug}_xxxxx/"
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    )
                                    Text(
                                        text = when {
                                            isCutoutsZip -> "Contains images/ (transparent .webp cutouts) & index.json polygons"
                                            isCroppedZip -> "Contains images/ (free-zone crops) & index.json metadata"
                                            else -> "Contains PDF, Markdown (portable links) & images/"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                                    )
                                }
                            }
                        }
                    }
                }

                // Level Range Filter (applies to all export formats)
                SlideLevelRangeFilterPanel(
                    minLevel = minLevel,
                    maxLevel = maxLevel,
                    matchedCount = matchingCount,
                    totalCount = effectiveTotalActive,
                    onRangeChange = { lo, hi ->
                        minLevel = lo
                        maxLevel = hi
                    },
                    title = "Export Level Range",
                    tagPrefix = "export_level_filter",
                    extraFooter = {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (isCutoutsZip && steps.isNotEmpty()) {
                                Text(
                                    text = "$matchingWithCutoutSlideCount of $matchingCount matching slide(s) have $matchingCutoutCount transparent WebP cutout(s).",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (matchingCutoutCount == 0) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.testTag("export_cutouts_match_text"),
                                )
                            } else if (isCroppedZip && steps.isNotEmpty()) {
                                Text(
                                    text = "$matchingWithZoneCount of $matchingCount matching slide(s) have $matchingZoneCropCount free-zone crop(s).",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (matchingWithZoneCount == 0 && !includeUnzonedFallback) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.testTag("export_crop_zone_match_text"),
                                )
                            }
                            if (filmstripFilterActive && filmstripDiffers) {
                                OutlinedButton(
                                    onClick = {
                                        val (fLo, fHi) = SlideLevel.normalizeRange(filmstripLevelMin, filmstripLevelMax)
                                        minLevel = fLo
                                        maxLevel = fHi
                                    },
                                    modifier = Modifier.testTag("export_use_filmstrip_range_button"),
                                ) {
                                    Text("Use Filmstrip Range (${SlideLevel.formatRangeLabel(filmstripLevelMin, filmstripLevelMax)})")
                                }
                            }
                        }
                    },
                )

                // Cropped Free-Zone ZIP Options
                AnimatedVisibility(visible = isCroppedZip) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("Crop Image Format", style = MaterialTheme.typography.labelLarge)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            CropImageFormat.entries.forEach { fmt ->
                                FilterChip(
                                    selected = cropImageFormat == fmt,
                                    onClick = { cropImageFormat = fmt },
                                    label = { Text(fmt.label) },
                                    modifier = Modifier.testTag("export_crop_format_${fmt.name}"),
                                )
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Include slides without free zone",
                                        style = MaterialTheme.typography.labelLarge,
                                    )
                                    Text(
                                        text = "Off skips unzoned slides. On exports the full original image as fallback.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Switch(
                                    checked = includeUnzonedFallback,
                                    onCheckedChange = { includeUnzonedFallback = it },
                                    modifier = Modifier.testTag("export_include_unzoned_switch"),
                                )
                            }
                        }
                    }
                }

                // Transparent WebP Subject Cutouts Options
                AnimatedVisibility(visible = isCutoutsZip) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("Transparent WebP Encoding", style = MaterialTheme.typography.labelLarge)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            com.example.capture.CutoutWebpMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = cutoutWebpMode == mode,
                                    onClick = { cutoutWebpMode = mode },
                                    label = { Text(mode.label) },
                                    modifier = Modifier.testTag("export_cutout_webp_${mode.name}"),
                                )
                            }
                        }
                        Text(
                            text = "Preserves alpha transparency in every cutout image alongside polygon contours in index.json.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // PDF / Walkthrough Options (hidden for Cropped ZIP and Cutouts ZIP)
                AnimatedVisibility(visible = !isAnyAssetZip) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {

                // Content Mode
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("PDF Content", style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        PdfContentMode.entries.forEach { mode ->
                            FilterChip(
                                selected = contentMode == mode,
                                onClick = { contentMode = mode },
                                label = { Text(mode.label) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (mode == PdfContentMode.IMAGES_ONLY) {
                                            Icons.Filled.Image
                                        } else {
                                            Icons.Filled.PictureAsPdf
                                        },
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                },
                                modifier = Modifier.testTag("export_mode_${mode.name}"),
                            )
                        }
                    }
                    Text(
                        text = contentMode.description,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                // Page Resolution / Size Preset
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Page Size / Resolution", style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        PdfPageSizePreset.entries.forEach { preset ->
                            FilterChip(
                                selected = pageSizePreset == preset,
                                onClick = { pageSizePreset = preset },
                                label = { Text(preset.label) },
                                modifier = Modifier.testTag("export_size_${preset.name}"),
                            )
                        }
                    }
                    Text(
                        text = pageSizePreset.detail,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                // Page Orientation
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Orientation", style = MaterialTheme.typography.labelLarge)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        PdfPageOrientation.entries.forEach { orient ->
                            FilterChip(
                                selected = orientation == orient,
                                onClick = { orientation = orient },
                                label = { Text(orient.label) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = when (orient) {
                                            PdfPageOrientation.AUTO -> Icons.Filled.StayCurrentPortrait
                                            PdfPageOrientation.PORTRAIT -> Icons.Filled.CropPortrait
                                            PdfPageOrientation.LANDSCAPE -> Icons.Filled.CropLandscape
                                        },
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                },
                                modifier = Modifier.testTag("export_orientation_${orient.name}"),
                            )
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (embedRepoPayload) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("export_embed_repo_card"),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Verified,
                            contentDescription = null,
                            tint = if (embedRepoPayload) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(20.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Embed Repo Data (Round-Trip)",
                                style = MaterialTheme.typography.labelLarge,
                            )
                            Text(
                                text = "Stores manifest & clean original slide images inside the PDF for lossless re-import.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = embedRepoPayload,
                            onCheckedChange = { embedRepoPayload = it },
                            modifier = Modifier.testTag("export_embed_repo_switch"),
                        )
                    }
                }

                AnimatedVisibility(visible = embedRepoPayload) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text("Repo Asset Encoding", style = MaterialTheme.typography.labelLarge)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            RepoAssetEncoding.entries.forEach { encoding ->
                                FilterChip(
                                    selected = repoAssetEncoding == encoding,
                                    onClick = { repoAssetEncoding = encoding },
                                    label = { Text(encoding.label) },
                                    modifier = Modifier.testTag("export_repo_encoding_${encoding.name}"),
                                )
                            }
                        }
                        Text(
                            text = repoAssetEncoding.description,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        OutlinedButton(
                            onClick = onRunBenchmark,
                            enabled = totalStepCount >= 2,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("export_run_benchmark_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Analytics,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (totalStepCount >= 2) {
                                    "Benchmark All 4 Strategies"
                                } else {
                                    "Need 2+ steps to benchmark patches"
                                },
                            )
                        }
                    }
                }
                    }
                } // end !isCroppedZip AnimatedVisibility

                if (qualifyingCount == 0 && steps.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("export_zero_match_warning"),
                    ) {
                        Text(
                            text = when {
                                isCutoutsZip ->
                                    "No matching slides have extracted subject cutouts yet. Run Subject Cutouts in the Cutouts tab or Smart Slide Triage first."
                                isCroppedZip && matchingCount > 0 && !includeUnzonedFallback ->
                                    "No matching slides have a saved free-zone rectangle. Run Safe Zones in Triage or toggle full-image fallback above."
                                else ->
                                    "No active slides match level range $minLevel–$maxLevel. Widen the range to export."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    val rangeSummary = SlideLevel.formatRangeLabel(minLevel, maxLevel)
                    Text(
                        text = when {
                            isCutoutsZip ->
                                "Output: Cutouts ZIP • ${cutoutWebpMode.label} • $rangeSummary • $qualifyingCount WebP cutout(s)"
                            isCroppedZip ->
                                "Output: Cropped ZIP • ${cropImageFormat.label} • $rangeSummary • $qualifyingCount file(s)" +
                                    if (includeUnzonedFallback) " (full-img fallback on)" else " (skip unzoned)"
                            else ->
                                "Output: ${exportFormat.label} • ${contentMode.label} • ${pageSizePreset.label} • ${orientation.label} • $rangeSummary ($qualifyingCount)" +
                                    if (embedRepoPayload) " • Repo (${repoAssetEncoding.shortLabel})" else ""
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }
        },
        confirmButton = {
            Button(
                enabled = qualifyingCount > 0,
                onClick = {
                    onConfirmExport(
                        TutorialPdfExportOptions(
                            contentMode = contentMode,
                            orientation = orientation,
                            pageSizePreset = pageSizePreset,
                            exportFormat = exportFormat,
                            embedRepoPayload = embedRepoPayload,
                            repoAssetEncoding = repoAssetEncoding,
                            minLevel = minLevel,
                            maxLevel = maxLevel,
                            cropImageFormat = cropImageFormat,
                            includeUnzonedFallback = includeUnzonedFallback,
                            cutoutWebpMode = cutoutWebpMode,
                            cutoutConfidenceThreshold = initialOptions.cutoutConfidenceThreshold,
                        ),
                    )
                },
                modifier = Modifier.testTag("tutorial_export_confirm_button"),
            ) {
                Icon(
                    imageVector = when (exportFormat) {
                        TutorialExportFormat.PDF_AND_MD -> Icons.Filled.PictureAsPdf
                        TutorialExportFormat.CROPPED_IMAGES_ZIP -> Icons.Filled.Crop
                        TutorialExportFormat.SUBJECT_CUTOUTS_ZIP -> Icons.Filled.PersonSearch
                        else -> Icons.Filled.FolderZip
                    },
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    when (exportFormat) {
                        TutorialExportFormat.PDF_AND_MD -> "Export PDF & MD"
                        TutorialExportFormat.ZIP_ARCHIVE -> "Export ZIP"
                        TutorialExportFormat.PDF_MD_AND_ZIP -> "Export All + ZIP"
                        TutorialExportFormat.CROPPED_IMAGES_ZIP -> "Export Cropped ZIP ($qualifyingCount)"
                        TutorialExportFormat.SUBJECT_CUTOUTS_ZIP -> "Export Cutouts ZIP ($qualifyingCount)"
                    },
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}
