package com.example.ui.browser

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import coil.compose.AsyncImage
import com.example.core.designsystem.LocalMobantExtendedColors
import com.example.core.designsystem.MobantPillShape
import com.example.core.designsystem.MobantSpacing
import com.example.data.browser.BrowserMediaCandidate
import com.example.data.browser.BrowserMediaKind
import com.example.data.browser.BrowserMediaSource
import com.example.data.browser.BrowserUrlAndMediaUtils
import java.util.Locale

@Composable
internal fun MediaCandidateCard(
    candidate: BrowserMediaCandidate,
    selected: Boolean,
    isProbing: Boolean,
    onToggleSelect: () -> Unit,
    onDownloadSingle: () -> Unit,
    onProbeMetadata: () -> Unit,
    onCopyUrl: () -> Unit,
    onCopyLabelAndUrl: () -> Unit,
    onOpenInNewTab: () -> Unit,
) {
    var itemMenuExpanded by remember { mutableStateOf(false) }
    val extended = LocalMobantExtendedColors.current

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = MobantSpacing.md)
            .clickable(onClick = onToggleSelect),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 2.dp, top = MobantSpacing.xs, bottom = MobantSpacing.xs, end = 0.dp),
        ) {
            Checkbox(
                checked = selected,
                onCheckedChange = { onToggleSelect() },
            )
            if (candidate.kind == BrowserMediaKind.IMAGE) {
                AsyncImage(
                    model = candidate.url,
                    contentDescription = candidate.label,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(8.dp)),
                )
            } else {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier.size(44.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = when (candidate.kind) {
                                BrowserMediaKind.VIDEO -> Icons.Filled.VideoFile
                                BrowserMediaKind.AUDIO -> Icons.Filled.AudioFile
                                else -> Icons.Filled.InsertDriveFile
                            },
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.width(MobantSpacing.sm))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = candidate.label,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (candidate.source != BrowserMediaSource.DOM) {
                        Surface(
                            shape = MobantPillShape,
                            color = if (candidate.source == BrowserMediaSource.BOTH) {
                                MaterialTheme.colorScheme.tertiaryContainer
                            } else {
                                MaterialTheme.colorScheme.primaryContainer
                            },
                        ) {
                            Text(
                                text = if (candidate.source == BrowserMediaSource.BOTH) "BOTH" else "LIVE",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (candidate.source == BrowserMediaSource.BOTH) {
                                    MaterialTheme.colorScheme.onTertiaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                },
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                        }
                    }
                    if (candidate.isStreamSegment) {
                        Surface(
                            shape = MobantPillShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        ) {
                            Text(
                                text = "SEG",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                            )
                        }
                    }
                }
                val extLabel = remember(candidate.url) {
                    BrowserUrlAndMediaUtils.extractExtension(candidate.url).uppercase(Locale.ROOT)
                }
                val dimLabel = if (candidate.widthPx > 0 && candidate.heightPx > 0) {
                    " • ${candidate.widthPx}×${candidate.heightPx}"
                } else {
                    ""
                }
                val extPart = if (extLabel.isNotEmpty()) " • $extLabel" else ""
                Text(
                    text = "${candidate.kind.label}$extPart$dimLabel • ${BrowserUrlAndMediaUtils.displayHostFor(candidate.url)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (isProbing || candidate.metadataChecked) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (isProbing) {
                            CircularProgressIndicator(strokeWidth = 1.5.dp, modifier = Modifier.size(11.dp))
                            Text(
                                text = "Checking…",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            candidate.httpStatusCode?.let { code ->
                                val statusColor = when (code) {
                                    in 200..299 -> extended.success
                                    in 400..599 -> extended.error
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                }
                                Text(
                                    text = "HTTP $code",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = statusColor,
                                )
                            }
                            candidate.contentLengthBytes?.let { bytes ->
                                Text(
                                    text = BrowserUrlAndMediaUtils.formatFileSize(bytes),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            if (candidate.mimeHint.isNotBlank()) {
                                Text(
                                    text = candidate.mimeHint,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            } else if (candidate.httpStatusCode == null && candidate.contentLengthBytes == null) {
                                Text(
                                    text = "Metadata unavailable",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
            IconButton(onClick = onDownloadSingle) {
                Icon(
                    imageVector = Icons.Filled.Download,
                    contentDescription = "Download ${candidate.label}",
                    modifier = Modifier.size(19.dp),
                )
            }
            Box {
                IconButton(
                    onClick = { itemMenuExpanded = true },
                    modifier = Modifier.testTag("browser_media_item_menu_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.MoreVert,
                        contentDescription = "More options for ${candidate.label}",
                        modifier = Modifier.size(19.dp),
                    )
                }
                DropdownMenu(
                    expanded = itemMenuExpanded,
                    onDismissRequest = { itemMenuExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text("Copy URL") },
                        leadingIcon = { Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        onClick = {
                            itemMenuExpanded = false
                            onCopyUrl()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Copy Name & URL") },
                        leadingIcon = { Icon(Icons.Filled.InsertDriveFile, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        onClick = {
                            itemMenuExpanded = false
                            onCopyLabelAndUrl()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Check Info (HEAD)") },
                        leadingIcon = { Icon(Icons.Filled.Info, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        onClick = {
                            itemMenuExpanded = false
                            onProbeMetadata()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Open in New Tab") },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        onClick = {
                            itemMenuExpanded = false
                            onOpenInNewTab()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Download") },
                        leadingIcon = { Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        onClick = {
                            itemMenuExpanded = false
                            onDownloadSingle()
                        },
                    )
                }
            }
        }
    }
}
