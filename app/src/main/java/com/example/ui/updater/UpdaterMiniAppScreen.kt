package com.example.ui.updater

import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.miniapp.MiniAppId
import com.example.ui.viewmodel.MobantUiState
import com.example.ui.viewmodel.MobantViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun UpdaterMiniAppScreen(
    uiState: MobantUiState,
    viewModel: MobantViewModel,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val updater = uiState.updater
    var repoInput by rememberSaveable(updater.repoSlug) { mutableStateOf(updater.repoSlug) }
    var showRepoEditor by rememberSaveable(updater.repoSlug) {
        mutableStateOf(updater.repoSlug.isBlank())
    }
    var compactShowingDetail by rememberSaveable { mutableStateOf(false) }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val isSplitPane = maxWidth >= 720.dp

        if (!isSplitPane && compactShowingDetail) {
            BackHandler { compactShowingDetail = false }
        }

        if (isSplitPane) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Column(
                    modifier = Modifier
                        .weight(0.45f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    InstalledAndConfigCard(
                        updater = updater,
                        showRepoConfig = uiState.profile.features.updatesRepoConfig,
                        repoInput = repoInput,
                        onRepoInputChange = { repoInput = it },
                        showRepoEditor = showRepoEditor,
                        onToggleRepoEditor = { showRepoEditor = !showRepoEditor },
                        onSaveRepo = {
                            viewModel.saveGithubRepo(repoInput)
                            showRepoEditor = false
                        },
                        onCheckNow = viewModel::checkForUpdates,
                        onToggleAutoCheck = viewModel::setAutoCheckUpdates,
                        onOpenBrowser = { viewModel.openReleasesInBrowser(context) },
                    )

                    ReleaseHistoryListPane(
                        updater = updater,
                        onSelectRelease = { viewModel.selectRelease(it) },
                        modifier = Modifier.weight(1f),
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(0.55f)
                        .fillMaxHeight()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    UpdateStatusHeroCard(
                        updater = updater,
                        onUpgradeClick = { release -> viewModel.launchDirectApkUpgrade(context, release) },
                        onSaveToWorkspaceClick = viewModel::downloadReleaseApkToWorkspace,
                        onOpenDownloadedInFiles = { viewModel.navigateTo(MiniAppId.FILES) },
                        onOpenBrowser = { viewModel.openReleasesInBrowser(context) },
                    )

                    val selected = updater.selectedRelease
                    if (selected != null) {
                        ReleaseInspectorCard(
                            release = selected,
                            installedVersionCode = updater.installedVersionCode,
                            isDownloadingApk = updater.isDownloadingApk,
                            downloadProgress = updater.downloadProgress,
                            onUpgradeClick = { viewModel.launchDirectApkUpgrade(context, selected) },
                            onSaveToWorkspaceClick = { viewModel.downloadReleaseApkToWorkspace(selected) },
                        )
                    }
                }
            }
        } else {
            if (compactShowingDetail && updater.selectedRelease != null) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = { compactShowingDetail = false },
                            modifier = Modifier.testTag("updater_back_button"),
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to releases")
                        }
                        Text("Release Details", style = MaterialTheme.typography.titleLarge)
                    }
                    ReleaseInspectorCard(
                        release = updater.selectedRelease,
                        installedVersionCode = updater.installedVersionCode,
                        isDownloadingApk = updater.isDownloadingApk,
                        downloadProgress = updater.downloadProgress,
                        onUpgradeClick = { viewModel.launchDirectApkUpgrade(context, updater.selectedRelease) },
                        onSaveToWorkspaceClick = { viewModel.downloadReleaseApkToWorkspace(updater.selectedRelease) },
                    )
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(16.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    InstalledAndConfigCard(
                        updater = updater,
                        showRepoConfig = uiState.profile.features.updatesRepoConfig,
                        repoInput = repoInput,
                        onRepoInputChange = { repoInput = it },
                        showRepoEditor = showRepoEditor,
                        onToggleRepoEditor = { showRepoEditor = !showRepoEditor },
                        onSaveRepo = {
                            viewModel.saveGithubRepo(repoInput)
                            showRepoEditor = false
                        },
                        onCheckNow = viewModel::checkForUpdates,
                        onToggleAutoCheck = viewModel::setAutoCheckUpdates,
                        onOpenBrowser = { viewModel.openReleasesInBrowser(context) },
                    )

                    UpdateStatusHeroCard(
                        updater = updater,
                        onUpgradeClick = { release -> viewModel.launchDirectApkUpgrade(context, release) },
                        onSaveToWorkspaceClick = viewModel::downloadReleaseApkToWorkspace,
                        onOpenDownloadedInFiles = { viewModel.navigateTo(MiniAppId.FILES) },
                        onOpenBrowser = { viewModel.openReleasesInBrowser(context) },
                    )

                    if (updater.releases.isNotEmpty()) {
                        Text("Available GitHub Releases", style = MaterialTheme.typography.titleMedium)
                        updater.releases.forEach { release ->
                            ReleaseRowCard(
                                release = release,
                                isSelected = updater.selectedRelease?.id == release.id,
                                installedVersionCode = updater.installedVersionCode,
                                onClick = {
                                    viewModel.selectRelease(release)
                                    compactShowingDetail = true
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InstalledAndConfigCard(
    updater: UpdaterUiState,
    showRepoConfig: Boolean,
    repoInput: String,
    onRepoInputChange: (String) -> Unit,
    showRepoEditor: Boolean,
    onToggleRepoEditor: () -> Unit,
    onSaveRepo: () -> Unit,
    onCheckNow: () -> Unit,
    onToggleAutoCheck: (Boolean) -> Unit,
    onOpenBrowser: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Filled.SystemUpdate,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Column {
                        Text("App Updater", style = MaterialTheme.typography.titleLarge)
                        Text(
                            if (showRepoConfig) {
                                "Installed: v${updater.installedVersionName} (build ${updater.installedVersionCode})"
                            } else {
                                "Version ${updater.installedVersionName}"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (showRepoConfig || updater.repoSlug.isBlank()) {
                    IconButton(
                        onClick = onToggleRepoEditor,
                        modifier = Modifier.testTag("updater_toggle_repo_editor"),
                    ) {
                        Icon(Icons.Filled.Settings, contentDescription = "Configure GitHub repository")
                    }
                }
            }

            if (showRepoConfig || updater.repoSlug.isBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Release Source", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                text = updater.repoSlug.ifBlank { "Not configured (enter owner/repo)" },
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (updater.lastCheckedAtMs != null) {
                            val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
                            Text(
                                "Checked ${fmt.format(Date(updater.lastCheckedAtMs))}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            AnimatedVisibility(visible = (showRepoConfig || updater.repoSlug.isBlank()) && showRepoEditor) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = repoInput,
                        onValueChange = onRepoInputChange,
                        label = { Text("GitHub Repository (owner/repo or URL)") },
                        placeholder = { Text("username/mobant") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("updater_repo_input"),
                    )
                    Text(
                        "CI-built APKs pre-fill this automatically. For local AI Studio builds, paste your GitHub repo once.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onSaveRepo,
                            modifier = Modifier.testTag("updater_save_repo_button"),
                        ) {
                            Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Save & Check")
                        }
                        if (updater.repoSlug.isNotBlank()) {
                            TextButton(onClick = onToggleRepoEditor) {
                                Text("Cancel")
                            }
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
                    Text("Auto-check on launch", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Propose upgrades automatically when a newer build is released",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = updater.autoCheckEnabled,
                    onCheckedChange = onToggleAutoCheck,
                    modifier = Modifier.testTag("updater_auto_check_switch"),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onCheckNow,
                    enabled = updater.status != UpdateCheckStatus.CHECKING,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("updater_check_button"),
                ) {
                    if (updater.status == UpdateCheckStatus.CHECKING) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    } else {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(if (updater.status == UpdateCheckStatus.CHECKING) "Checking..." else "Check Now")
                }

                OutlinedButton(
                    onClick = onOpenBrowser,
                    enabled = updater.repoSlug.isNotBlank(),
                    modifier = Modifier.testTag("updater_open_browser_button"),
                ) {
                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Releases")
                }
            }
        }
    }
}

@Composable
private fun UpdateStatusHeroCard(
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
private fun ReleaseHistoryListPane(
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
private fun ReleaseRowCard(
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
private fun ReleaseInspectorCard(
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
