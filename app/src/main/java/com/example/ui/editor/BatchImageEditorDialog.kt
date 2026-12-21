package com.example.ui.editor

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesomeMotion
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.capture.RedactionStyle
import com.example.data.image.BatchEditConfig
import com.example.data.image.BatchEditProgress
import com.example.data.image.ExportResizePreset
import com.example.data.image.ImageExportFormat
import com.example.data.image.ImageFilterPreset
import com.example.data.image.WatermarkPosition
import com.example.data.local.WorkspaceArtifactEntity
import java.io.File
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BatchImageEditorDialog(
    images: List<WorkspaceArtifactEntity>,
    workspaceFolders: List<String>,
    defaultOutputFolder: String,
    hasActiveEditorRecipe: Boolean,
    isRunning: Boolean,
    progress: BatchEditProgress?,
    resolveFile: (String) -> File,
    onStartBatch: (List<WorkspaceArtifactEntity>, BatchEditConfig) -> Unit,
    onDismiss: () -> Unit,
) {
    var selectedIds by remember(images) { mutableStateOf(images.map { it.id }.toSet()) }
    var applyCurrentRecipe by remember { mutableStateOf(hasActiveEditorRecipe) }
    var selectedPreset by remember { mutableStateOf(ImageFilterPreset.ORIGINAL) }
    var selectedResize by remember { mutableStateOf(ExportResizePreset.PX_1920) }
    var selectedFormat by remember { mutableStateOf(ImageExportFormat.JPEG) }
    var quality by remember { mutableStateOf(90f) }
    var watermarkEnabled by remember { mutableStateOf(false) }
    var watermarkText by remember { mutableStateOf("MOBANT") }
    var watermarkPosition by remember { mutableStateOf(WatermarkPosition.BOTTOM_RIGHT) }
    var watermarkOpacity by remember { mutableStateOf(0.75f) }
    var outputFolder by remember(defaultOutputFolder) { mutableStateOf(defaultOutputFolder) }
    var filenameSuffix by remember { mutableStateOf("_batch") }
    var safTreeUri by remember { mutableStateOf<Uri?>(null) }
    var redactSensitiveText by remember { mutableStateOf(false) }
    var redactionStyle by remember { mutableStateOf(RedactionStyle.PIXELATE) }

    val safFolderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) safTreeUri = uri
    }

    val selectedArtifacts = remember(images, selectedIds) {
        images.filter { it.id in selectedIds }
    }

    Dialog(
        onDismissRequest = { if (!isRunning) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .heightIn(max = 760.dp),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AutoAwesomeMotion,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Column {
                            Text("Batch Image Editor", style = MaterialTheme.typography.titleLarge)
                            Text(
                                "Resize, convert, filter, or watermark multiple images at once",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    IconButton(
                        onClick = onDismiss,
                        enabled = !isRunning,
                        modifier = Modifier.testTag("batch_dialog_close_button"),
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "Close batch editor")
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    // Image Selection
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Images (${selectedIds.size}/${images.size} selected)",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton(
                                onClick = { selectedIds = images.map { it.id }.toSet() },
                                enabled = !isRunning,
                            ) { Text("All") }
                            TextButton(
                                onClick = { selectedIds = emptySet() },
                                enabled = !isRunning,
                            ) { Text("None") }
                        }
                    }

                    if (images.isEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "No editable images found in your Workspace yet. Capture photos or import images first.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(14.dp),
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 180.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            items(images, key = { it.id }) { artifact ->
                                val checked = artifact.id in selectedIds
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (checked) {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(enabled = !isRunning) {
                                            selectedIds = if (checked) selectedIds - artifact.id else selectedIds + artifact.id
                                        },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Checkbox(
                                            checked = checked,
                                            enabled = !isRunning,
                                            onCheckedChange = { isChecked ->
                                                selectedIds = if (isChecked) selectedIds + artifact.id else selectedIds - artifact.id
                                            },
                                        )
                                        AsyncImage(
                                            model = resolveFile(artifact.relativePath),
                                            contentDescription = artifact.name,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .size(40.dp)
                                                .clip(RoundedCornerShape(8.dp)),
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                artifact.name,
                                                style = MaterialTheme.typography.bodyMedium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                "/${artifact.folderName}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Format & Resize
                    Text("Output Format & Resize", style = MaterialTheme.typography.titleSmall)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ImageExportFormat.entries.forEach { fmt ->
                            FilterChip(
                                selected = selectedFormat == fmt,
                                onClick = { selectedFormat = fmt },
                                enabled = !isRunning,
                                label = { Text(fmt.label) },
                                modifier = Modifier.testTag("batch_format_${fmt.name.lowercase()}"),
                            )
                        }
                    }

                    if (selectedFormat.supportsQuality) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text("Quality ${quality.roundToInt()}%", style = MaterialTheme.typography.labelMedium)
                            Slider(
                                value = quality,
                                onValueChange = { quality = it },
                                valueRange = 20f..100f,
                                enabled = !isRunning,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ExportResizePreset.entries.forEach { preset ->
                            FilterChip(
                                selected = selectedResize == preset,
                                onClick = { selectedResize = preset },
                                enabled = !isRunning,
                                label = { Text(preset.label) },
                            )
                        }
                    }

                    // Filter / Recipe
                    if (hasActiveEditorRecipe) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Apply current editor look", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Applies your active adjustments, filter, crop & markup to every image",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = applyCurrentRecipe,
                                onCheckedChange = { applyCurrentRecipe = it },
                                enabled = !isRunning,
                                modifier = Modifier.testTag("batch_apply_recipe_switch"),
                            )
                        }
                    }

                    if (!applyCurrentRecipe) {
                        Text("Filter Preset", style = MaterialTheme.typography.titleSmall)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            ImageFilterPreset.entries.forEach { preset ->
                                FilterChip(
                                    selected = selectedPreset == preset,
                                    onClick = { selectedPreset = preset },
                                    enabled = !isRunning,
                                    label = { Text(preset.label) },
                                )
                            }
                        }
                    }

                    // Watermark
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
                                Text("Text Watermark", style = MaterialTheme.typography.titleSmall)
                                Switch(
                                    checked = watermarkEnabled,
                                    onCheckedChange = { watermarkEnabled = it },
                                    enabled = !isRunning,
                                    modifier = Modifier.testTag("batch_watermark_switch"),
                                )
                            }
                            if (watermarkEnabled) {
                                OutlinedTextField(
                                    value = watermarkText,
                                    onValueChange = { watermarkText = it },
                                    singleLine = true,
                                    enabled = !isRunning,
                                    label = { Text("Watermark label") },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("batch_watermark_input"),
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    WatermarkPosition.entries.forEach { pos ->
                                        FilterChip(
                                            selected = watermarkPosition == pos,
                                            onClick = { watermarkPosition = pos },
                                            enabled = !isRunning,
                                            label = { Text(pos.label) },
                                        )
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Text(
                                        "Opacity ${(watermarkOpacity * 100).roundToInt()}%",
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                    Slider(
                                        value = watermarkOpacity,
                                        onValueChange = { watermarkOpacity = it },
                                        valueRange = 0.15f..1f,
                                        enabled = !isRunning,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }

                    // Offline OCR Privacy Redaction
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
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Redact Sensitive Text", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        "Offline OCR blurs emails, API keys, card numbers & phones",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Switch(
                                    checked = redactSensitiveText,
                                    onCheckedChange = { redactSensitiveText = it },
                                    enabled = !isRunning,
                                    modifier = Modifier.testTag("batch_redact_pii_switch"),
                                )
                            }
                            if (redactSensitiveText) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    RedactionStyle.entries.forEach { style ->
                                        FilterChip(
                                            selected = redactionStyle == style,
                                            onClick = { redactionStyle = style },
                                            enabled = !isRunning,
                                            label = { Text(style.label) },
                                            modifier = Modifier.testTag("batch_redact_style_${style.name.lowercase()}"),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Destination
                    Text("Output Destination", style = MaterialTheme.typography.titleSmall)
                    OutlinedTextField(
                        value = filenameSuffix,
                        onValueChange = { filenameSuffix = it },
                        singleLine = true,
                        enabled = !isRunning,
                        label = { Text("Filename suffix (e.g. _batch, _web)") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        workspaceFolders.forEach { folder ->
                            FilterChip(
                                selected = safTreeUri == null && outputFolder == folder,
                                onClick = {
                                    safTreeUri = null
                                    outputFolder = folder
                                },
                                enabled = !isRunning,
                                label = { Text("/$folder") },
                            )
                        }
                        OutlinedButton(
                            onClick = { safFolderLauncher.launch(null) },
                            enabled = !isRunning,
                            modifier = Modifier.testTag("batch_pick_tablet_folder_button"),
                        ) {
                            Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (safTreeUri != null) "Tablet Folder Selected" else "Tablet Folder…")
                        }
                    }
                }

                if (isRunning && progress != null) {
                    val frac = if (progress.totalCount > 0) {
                        progress.completedCount.toFloat() / progress.totalCount.toFloat()
                    } else 0f
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        LinearProgressIndicator(
                            progress = { frac.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            text = "Processing ${progress.completedCount}/${progress.totalCount}: ${progress.currentFileName}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onDismiss, enabled = !isRunning) {
                        Text("Cancel")
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            onStartBatch(
                                selectedArtifacts,
                                BatchEditConfig(
                                    applyCurrentRecipe = applyCurrentRecipe && hasActiveEditorRecipe,
                                    filterPreset = selectedPreset,
                                    resizePreset = selectedResize,
                                    exportFormat = selectedFormat,
                                    exportQuality = quality.roundToInt(),
                                    watermarkEnabled = watermarkEnabled,
                                    watermarkText = watermarkText.trim(),
                                    watermarkPosition = watermarkPosition,
                                    watermarkOpacity = watermarkOpacity,
                                    outputFolder = outputFolder,
                                    filenameSuffix = filenameSuffix,
                                    safDestinationTreeUri = safTreeUri,
                                    redactSensitiveText = redactSensitiveText,
                                    redactionStyle = redactionStyle,
                                ),
                            )
                        },
                        enabled = !isRunning && selectedArtifacts.isNotEmpty(),
                        modifier = Modifier.testTag("batch_start_button"),
                    ) {
                        Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Run Batch (${selectedArtifacts.size})")
                    }
                }
            }
        }
    }
}
