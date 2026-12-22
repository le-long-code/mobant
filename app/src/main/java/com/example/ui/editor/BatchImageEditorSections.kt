package com.example.ui.editor

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.capture.RedactionStyle
import com.example.data.image.WatermarkPosition
import com.example.data.local.WorkspaceArtifactEntity
import java.io.File
import kotlin.math.roundToInt

@Composable
internal fun BatchImageSelectionSection(
    images: List<WorkspaceArtifactEntity>,
    selectedIds: Set<Long>,
    isRunning: Boolean,
    resolveFile: (String) -> File,
    onSelectedIdsChange: (Set<Long>) -> Unit,
) {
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
                onClick = { onSelectedIdsChange(images.map { it.id }.toSet()) },
                enabled = !isRunning,
            ) { Text("All") }
            TextButton(
                onClick = { onSelectedIdsChange(emptySet()) },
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
                            onSelectedIdsChange(if (checked) selectedIds - artifact.id else selectedIds + artifact.id)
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
                                onSelectedIdsChange(if (isChecked) selectedIds + artifact.id else selectedIds - artifact.id)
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
}

@Composable
internal fun BatchWatermarkSection(
    enabled: Boolean,
    text: String,
    position: WatermarkPosition,
    opacity: Float,
    isRunning: Boolean,
    onEnabledChange: (Boolean) -> Unit,
    onTextChange: (String) -> Unit,
    onPositionChange: (WatermarkPosition) -> Unit,
    onOpacityChange: (Float) -> Unit,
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
                Text("Text Watermark", style = MaterialTheme.typography.titleSmall)
                Switch(
                    checked = enabled,
                    onCheckedChange = onEnabledChange,
                    enabled = !isRunning,
                    modifier = Modifier.testTag("batch_watermark_switch"),
                )
            }
            if (enabled) {
                OutlinedTextField(
                    value = text,
                    onValueChange = onTextChange,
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
                            selected = position == pos,
                            onClick = { onPositionChange(pos) },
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
                        "Opacity ${(opacity * 100).roundToInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                    )
                    Slider(
                        value = opacity,
                        onValueChange = onOpacityChange,
                        valueRange = 0.15f..1f,
                        enabled = !isRunning,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
internal fun BatchPrivacyRedactionSection(
    enabled: Boolean,
    style: RedactionStyle,
    isRunning: Boolean,
    onEnabledChange: (Boolean) -> Unit,
    onStyleChange: (RedactionStyle) -> Unit,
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
                Column(modifier = Modifier.weight(1f)) {
                    Text("Redact Sensitive Text", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Offline OCR blurs emails, API keys, card numbers & phones",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = enabled,
                    onCheckedChange = onEnabledChange,
                    enabled = !isRunning,
                    modifier = Modifier.testTag("batch_redact_pii_switch"),
                )
            }
            if (enabled) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    RedactionStyle.entries.forEach { option ->
                        FilterChip(
                            selected = style == option,
                            onClick = { onStyleChange(option) },
                            enabled = !isRunning,
                            label = { Text(option.label) },
                            modifier = Modifier.testTag("batch_redact_style_${option.name.lowercase()}"),
                        )
                    }
                }
            }
        }
    }
}
