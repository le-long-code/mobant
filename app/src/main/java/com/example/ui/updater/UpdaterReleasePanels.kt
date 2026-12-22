package com.example.ui.updater

import android.text.format.Formatter
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun UpdateStatusHeroCard(
    updater: UpdaterUiState,
    onUpgradeClick: (GitHubReleaseItem) -> Unit,
    onSaveToWorkspaceClick: (GitHubReleaseItem) -> Unit,
    onOpenDownloadedInFiles: () -> Unit,
    onOpenBrowser: () -> Unit,
) {
    val latest = updater.latestRelease
    val containerColor = when (updater.status) {
        UpdateCheckStatus.UPDATE_AVAILABLE -> MaterialTheme.colorScheme.primaryContainer
        UpdateCheckStatus.UP_TO_DATE -> MaterialTheme.colorScheme.secondaryContainer
        UpdateCheckStatus.ERROR -> MaterialTheme.colorScheme.errorContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val contentColor = when (updater.status) {
        UpdateCheckStatus.UPDATE_AVAILABLE -> MaterialTheme.colorScheme.onPrimaryContainer
        UpdateCheckStatus.UP_TO_DATE -> MaterialTheme.colorScheme.onSecondaryContainer
        UpdateCheckStatus.ERROR -> MaterialTheme.colorScheme.onErrorContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = containerColor, contentColor = contentColor),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = when (updater.status) {
                        UpdateCheckStatus.UPDATE_AVAILABLE -> Icons.Filled.NewReleases
                        UpdateCheckStatus.UP_TO_DATE -> Icons.Filled.CheckCircle
                        UpdateCheckStatus.ERROR -> Icons.Filled.ErrorOutline
                        else -> Icons.Filled.SystemUpdate
                    },
                    contentDescription = null,
                )
                Text(
                    text = when (updater.status) {
                        UpdateCheckStatus.UPDATE_AVAILABLE -> "Upgrade Available"
                        UpdateCheckStatus.UP_TO_DATE -> "Up to Date"
                        UpdateCheckStatus.CHECKING -> "Checking GitHub Releases..."
                        UpdateCheckStatus.ERROR -> "Check Failed"
                        UpdateCheckStatus.UNCONFIGURED -> "Repository Setup Needed"
                        UpdateCheckStatus.IDLE -> "Ready to Check"
                    },
                    style = MaterialTheme.typography.titleMedium,
                )
            }

            Text(
                text = updater.statusMessage ?: when (updater.status) {
                    UpdateCheckStatus.UNCONFIGURED ->
                        "Enter your GitHub repository (owner/repo) on the left to detect new MOBANT APK builds."
                    else ->
                        "Tap Check Now to compare your installed build against GitHub Releases."
                },
                style = MaterialTheme.typography.bodyMedium,
            )

            if (updater.isDownloadingApk) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Downloading APK into /downloads...", style = MaterialTheme.typography.labelMedium)
                    val progress = updater.downloadProgress
                    if (progress != null) {
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            }

            if (updater.status == UpdateCheckStatus.UPDATE_AVAILABLE && latest != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = { onUpgradeClick(latest) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("updater_install_button"),
                    ) {
                        Icon(Icons.Filled.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Download & Install APK")
                    }

                    if (latest.apkAsset != null) {
                        FilledTonalButton(
                            onClick = { onSaveToWorkspaceClick(latest) },
                            enabled = !updater.isDownloadingApk,
                            modifier = Modifier.testTag("updater_save_workspace_button"),
                        ) {
                            Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Save Copy")
                        }
                    }
                }
            } else if (updater.status == UpdateCheckStatus.ERROR && updater.repoSlug.isNotBlank()) {
                OutlinedButton(onClick = onOpenBrowser) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Open Releases in Browser")
                }
            }

            if (updater.lastDownloadedArtifactId != null) {
                TextButton(
                    onClick = onOpenDownloadedInFiles,
                    modifier = Modifier.testTag("updater_open_in_files_button"),
                ) {
                    Icon(Icons.Filled.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("View saved APK in File Manager")
                }
            }
        }
    }
}

@Composable
internal fun ReleaseHistoryListPane(
    updater: UpdaterUiState,
    onSelectRelease: (GitHubReleaseItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Text(
                text = "Release History (${updater.releases.size})",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            )
            HorizontalDivider()
            if (updater.releases.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(20.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(
                        Icons.Filled.SystemUpdate,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(36.dp),
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "No releases loaded yet",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    items(updater.releases, key = { it.id }) { release ->
                        ReleaseRowCard(
                            release = release,
                            isSelected = updater.selectedRelease?.id == release.id,
                            installedVersionCode = updater.installedVersionCode,
                            onClick = { onSelectRelease(release) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun ReleaseRowCard(
    release: GitHubReleaseItem,
    isSelected: Boolean,
    installedVersionCode: Long,
    onClick: () -> Unit,
) {
    val isCurrent = release.remoteVersionCode != null && release.remoteVersionCode == installedVersionCode
    Surface(
        color = if (isSelected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        shape = RoundedCornerShape(14.dp),
        border = if (isSelected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("updater_release_item_${release.tagName}"),
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    release.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    "${release.tagName} • ${release.publishedAt.take(10).ifBlank { "Release" }}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (isCurrent) {
                AssistChip(onClick = onClick, label = { Text("Installed") })
            } else if (release.apkAsset != null) {
                AssistChip(onClick = onClick, label = { Text("APK") })
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReleaseInspectorCard(
    release: GitHubReleaseItem,
    installedVersionCode: Long,
    isDownloadingApk: Boolean,
    downloadProgress: Float?,
    onUpgradeClick: () -> Unit,
    onSaveToWorkspaceClick: () -> Unit,
) {
    val context = LocalContext.current
    val apk = release.apkAsset
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(release.title, style = MaterialTheme.typography.headlineSmall)

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                AssistChip(onClick = {}, label = { Text("Tag: ${release.tagName}") })
                release.remoteVersionCode?.let { code ->
                    val statusLabel = when {
                        code > installedVersionCode -> "Newer (build $code)"
                        code == installedVersionCode -> "Installed (build $code)"
                        else -> "Older (build $code)"
                    }
                    AssistChip(onClick = {}, label = { Text(statusLabel) })
                }
                if (apk != null) {
                    val sizeText = Formatter.formatShortFileSize(context, apk.sizeBytes)
                    AssistChip(onClick = {}, label = { Text("${apk.name} • $sizeText") })
                }
            }

            if (release.publishedAt.isNotBlank()) {
                Text(
                    "Published: ${release.publishedAt.replace("T", " ").removeSuffix("Z")}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            HorizontalDivider()

            Text("Release Notes", style = MaterialTheme.typography.titleSmall)
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = release.body.ifBlank { "No release notes provided for this build." },
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    modifier = Modifier.padding(12.dp),
                )
            }

            if (isDownloadingApk && downloadProgress != null) {
                LinearProgressIndicator(
                    progress = { downloadProgress },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = onUpgradeClick,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Filled.CloudDownload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(if (apk != null) "Download & Install" else "Open Release")
                }

                if (apk != null) {
                    OutlinedButton(
                        onClick = onSaveToWorkspaceClick,
                        enabled = !isDownloadingApk,
                    ) {
                        Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Save to /downloads")
                    }
                }
            }
        }
    }
}
