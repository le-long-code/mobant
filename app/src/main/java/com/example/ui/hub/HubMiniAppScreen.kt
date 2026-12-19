package com.example.ui.hub

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.SyncAlt
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.miniapp.MiniAppDescriptor
import com.example.core.miniapp.MiniAppId
import com.example.core.miniapp.MiniAppRegistry
import com.example.core.profile.ProfileFeatureResolver
import com.example.core.profile.UserProfileLevel
import com.example.ui.profile.ColorfulAppIconBadge
import com.example.ui.profile.ProfileBadgeChip
import com.example.ui.profile.miniAppAccentFor
import com.example.ui.viewmodel.MobantUiState
import com.example.ui.viewmodel.MobantViewModel
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HubMiniAppScreen(
    uiState: MobantUiState,
    viewModel: MobantViewModel,
    isDarkTheme: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val profile = uiState.profile
    val features = profile.features
    val isCompactGrid = !features.showHubCapabilityChips

    val orderedApps = remember(
        profile.sortByUsage,
        profile.pinnedMiniApps,
        profile.launchCounts,
    ) {
        profile.orderedMiniApps(MiniAppRegistry.registeredMiniApps)
    }

    val primaryStarterApps = remember(orderedApps, profile.pinnedMiniApps) {
        orderedApps.filter { it.id in ProfileFeatureResolver.PRIMARY_STARTER_APPS || it.id in profile.pinnedMiniApps }
    }
    val secondaryStarterApps = remember(orderedApps, primaryStarterApps) {
        val primaryIds = primaryStarterApps.mapTo(HashSet()) { it.id }
        orderedApps.filter { it.id !in primaryIds }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(if (isCompactGrid) 20.dp else 20.dp),
        verticalArrangement = Arrangement.spacedBy(if (isCompactGrid) 22.dp else 20.dp),
    ) {
        // Clean Top Header (Always present so Profile Badge & Theme toggle are one tap away)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "MOBANT",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = when {
                        isCompactGrid -> "Pick a tool to get started"
                        profile.baseProfile == UserProfileLevel.MASTER -> "Command Deck · Full Controls"
                        else -> "Creator Workspace"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                IconButton(
                    onClick = { viewModel.toggleDarkTheme(!isDarkTheme) },
                    modifier = Modifier.testTag("hub_theme_toggle"),
                ) {
                    Icon(
                        imageVector = if (isDarkTheme) Icons.Filled.LightMode else Icons.Filled.DarkMode,
                        contentDescription = "Toggle light or dark theme",
                    )
                }
                ProfileBadgeChip(
                    profile = profile,
                    onClick = { viewModel.openProfileSettings() },
                )
            }
        }

        // Optional Hero Banner (Member / Master or customized Starter)
        AnimatedVisibility(
            visible = features.showHubBanner,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    Image(
                        painter = painterResource(id = R.drawable.img_hub_banner_1797585541950),
                        contentDescription = "MOBANT Studio Command Deck banner",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(210.dp),
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(210.dp)
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        Color(0xFF0E141B).copy(alpha = 0.40f),
                                        Color(0xFF0E141B).copy(alpha = 0.90f),
                                    ),
                                ),
                            ),
                    )

                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(22.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = if (profile.baseProfile == UserProfileLevel.MASTER) {
                                "MOBANT COMMAND DECK"
                            } else {
                                "MOBANT WORKSPACE"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = Color(0xFF4DD0E1),
                        )
                        Text(
                            text = "Mobile Assistant for Agent Native Teams",
                            style = MaterialTheme.typography.headlineSmall,
                            color = Color.White,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = { viewModel.navigateTo(MiniAppId.TUTORIALS) },
                                modifier = Modifier.testTag("hub_launch_tutorials_button"),
                            ) {
                                Icon(Icons.Filled.AutoStories, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Tutorials")
                            }
                            FilledTonalButton(
                                onClick = { viewModel.navigateTo(MiniAppId.FILES) },
                                modifier = Modifier.testTag("hub_launch_files_button"),
                            ) {
                                Icon(Icons.Filled.Folder, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Files")
                            }
                            if (features.showHubMetrics) {
                                FilledTonalButton(
                                    onClick = { viewModel.navigateTo(MiniAppId.CAMERA) },
                                    modifier = Modifier.testTag("hub_launch_camera_button"),
                                ) {
                                    Icon(Icons.Filled.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text("Camera")
                                }
                            }
                        }
                    }
                }
            }
        }

        // Automatic Update Proposal Banner
        val latestUpdate = uiState.updater.latestRelease
        if (uiState.updater.updateAvailable && latestUpdate != null) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("hub_update_banner"),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Filled.NewReleases, contentDescription = null)
                        Column {
                            Text(
                                "Update available: v${latestUpdate.remoteVersionName}",
                                style = MaterialTheme.typography.titleSmall,
                            )
                            if (!isCompactGrid) {
                                Text(
                                    "Installed v${uiState.updater.installedVersionName} -> ${latestUpdate.tagName}",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!isCompactGrid) {
                            FilledTonalButton(
                                onClick = { viewModel.navigateTo(MiniAppId.UPDATES) },
                                modifier = Modifier.testTag("hub_review_update_button"),
                            ) {
                                Text("Review")
                            }
                        }
                        Button(
                            onClick = { viewModel.launchDirectApkUpgrade(context, latestUpdate) },
                            modifier = Modifier.testTag("hub_upgrade_now_button"),
                        ) {
                            Text("Upgrade")
                        }
                    }
                }
            }
        }

        // Optional Workspace Metrics Strip (Master by default)
        AnimatedVisibility(
            visible = features.showHubMetrics,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                MetricTile(
                    label = "Workspace Artifacts",
                    value = uiState.artifacts.size.toString(),
                    modifier = Modifier.weight(1f),
                )
                MetricTile(
                    label = "Mounted SAF Folders",
                    value = uiState.pinnedFolders.size.toString(),
                    modifier = Modifier.weight(1f),
                )
                MetricTile(
                    label = "Tutorial Projects",
                    value = uiState.tutorials.projects.size.toString(),
                    modifier = Modifier.weight(1f),
                )
                MetricTile(
                    label = "Active Capture Target",
                    value = "/${uiState.activeTargetFolder}",
                    modifier = Modifier.weight(1f),
                )
            }
        }

        if (isCompactGrid) {
            // Starter Quick-Launch Colorful Tile Grid
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (profile.sortByUsage) "Quick Launch · Most used" else "Quick Launch",
                    style = MaterialTheme.typography.titleLarge,
                )
            }

            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val columns = when {
                    maxWidth >= 900.dp -> 4
                    maxWidth >= 600.dp -> 2
                    else -> 2
                }
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    primaryStarterApps.chunked(columns).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            rowItems.forEach { app ->
                                val isPinned = app.id in profile.pinnedMiniApps
                                val count = profile.launchCounts[app.id] ?: 0
                                StarterQuickLaunchTile(
                                    descriptor = app,
                                    isDarkTheme = isDarkTheme,
                                    isPinned = isPinned,
                                    launchCount = if (profile.sortByUsage && count > 0) count else null,
                                    hasUpdateBadge = app.id == MiniAppId.UPDATES && uiState.updater.updateAvailable,
                                    onOpen = { viewModel.navigateTo(app.id) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            repeat(columns - rowItems.size) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }

            if (secondaryStarterApps.isNotEmpty()) {
                Text(
                    text = "More",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    secondaryStarterApps.forEach { app ->
                        SecondaryQuickLaunchPill(
                            descriptor = app,
                            isDarkTheme = isDarkTheme,
                            hasBadge = app.id == MiniAppId.UPDATES && uiState.updater.updateAvailable,
                            onOpen = { viewModel.navigateTo(app.id) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            // Quiet discoverability footer for beginners
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .clickable { viewModel.openProfileSettings() }
                    .testTag("starter_customize_banner"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Want more tools or side navigation?",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = "Switch to Member or Master, or customize individual options.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = "Open profile settings",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        } else {
            // Member / Master Detailed Cards
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (profile.sortByUsage) "Mini-Applications · Most used" else "Mini-Applications",
                    style = MaterialTheme.typography.titleLarge,
                )
            }

            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val twoColumns = maxWidth >= 700.dp
                if (twoColumns) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        orderedApps.chunked(2).forEach { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                rowItems.forEach { app ->
                                    DetailedMiniAppTile(
                                        descriptor = app,
                                        isDarkTheme = isDarkTheme,
                                        isPinned = app.id in profile.pinnedMiniApps,
                                        launchCount = if (profile.baseProfile == UserProfileLevel.MASTER || profile.sortByUsage) {
                                            profile.launchCounts[app.id] ?: 0
                                        } else {
                                            null
                                        },
                                        hasBadge = app.id == MiniAppId.UPDATES && uiState.updater.updateAvailable,
                                        onOpen = { viewModel.navigateTo(app.id) },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                if (rowItems.size == 1) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        orderedApps.forEach { app ->
                            DetailedMiniAppTile(
                                descriptor = app,
                                isDarkTheme = isDarkTheme,
                                isPinned = app.id in profile.pinnedMiniApps,
                                launchCount = if (profile.baseProfile == UserProfileLevel.MASTER || profile.sortByUsage) {
                                    profile.launchCounts[app.id] ?: 0
                                } else {
                                    null
                                },
                                hasBadge = app.id == MiniAppId.UPDATES && uiState.updater.updateAvailable,
                                onOpen = { viewModel.navigateTo(app.id) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
            }
        }

        // Optional Recent Cross-App Handoffs (Master by default)
        AnimatedVisibility(
            visible = features.showHubHandoffLog,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Filled.SyncAlt, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                        Text("Cross-Mini-App Handoff Log", style = MaterialTheme.typography.titleMedium)
                    }

                    if (uiState.recentHandoffs.isEmpty()) {
                        Text(
                            "No handoffs yet. Capture a photo/QR code and tap 'Open in Files', or tap 'Capture Here' inside File Manager.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    } else {
                        val formatter = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
                        uiState.recentHandoffs.take(6).forEach { event ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        "${event.fromMiniApp} -> ${event.toMiniApp}: ${event.actionLabel} (${event.artifactName})",
                                        style = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        formatter.format(Date(event.timestampEpochMs)),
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
    }
}

@Composable
private fun StarterQuickLaunchTile(
    descriptor: MiniAppDescriptor,
    isDarkTheme: Boolean,
    isPinned: Boolean,
    launchCount: Int?,
    hasUpdateBadge: Boolean,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = miniAppAccentFor(descriptor.id, isDarkTheme)
    val module = MiniAppRegistry.moduleFor(descriptor.id)

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        tonalElevation = 1.dp,
        modifier = modifier
            .heightIn(min = 148.dp)
            .clip(RoundedCornerShape(24.dp))
            .clickable(onClick = onOpen)
            .testTag("miniapp_card_${descriptor.id.route}"),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(
                            accent.softChipBg.copy(alpha = 0.55f),
                            MaterialTheme.colorScheme.surface,
                        ),
                    ),
                )
                .padding(horizontal = 16.dp, vertical = 20.dp),
        ) {
            if (isPinned || launchCount != null) {
                Row(
                    modifier = Modifier.align(Alignment.TopEnd),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (launchCount != null) {
                        Text(
                            text = "${launchCount}×",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (isPinned) {
                        Icon(
                            imageVector = Icons.Filled.PushPin,
                            contentDescription = "Pinned",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ColorfulAppIconBadge(
                    id = descriptor.id,
                    icon = module.selectedIcon,
                    isDarkTheme = isDarkTheme,
                    badgeSize = 68.dp,
                    iconSize = 34.dp,
                    cornerRadius = 22.dp,
                    showBadgeDot = hasUpdateBadge,
                )
                Text(
                    text = accent.shortLabel,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun SecondaryQuickLaunchPill(
    descriptor: MiniAppDescriptor,
    isDarkTheme: Boolean,
    hasBadge: Boolean,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val accent = miniAppAccentFor(descriptor.id, isDarkTheme)
    val module = MiniAppRegistry.moduleFor(descriptor.id)

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        modifier = modifier
            .heightIn(min = 64.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onOpen)
            .testTag("miniapp_card_${descriptor.id.route}"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ColorfulAppIconBadge(
                id = descriptor.id,
                icon = module.selectedIcon,
                isDarkTheme = isDarkTheme,
                badgeSize = 40.dp,
                iconSize = 20.dp,
                cornerRadius = 12.dp,
                showBadgeDot = hasBadge,
            )
            Text(
                text = accent.shortLabel,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun MetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DetailedMiniAppTile(
    descriptor: MiniAppDescriptor,
    isDarkTheme: Boolean,
    isPinned: Boolean,
    launchCount: Int?,
    hasBadge: Boolean,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onOpen)
            .testTag("miniapp_card_${descriptor.id.route}"),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    ColorfulAppIconBadge(
                        id = descriptor.id,
                        icon = MiniAppRegistry.moduleFor(descriptor.id).selectedIcon,
                        isDarkTheme = isDarkTheme,
                        badgeSize = 44.dp,
                        iconSize = 22.dp,
                        cornerRadius = 14.dp,
                        showBadgeDot = hasBadge,
                    )
                    Column {
                        Text(descriptor.title, style = MaterialTheme.typography.titleLarge)
                        if (isPinned || (launchCount != null && launchCount > 0)) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (isPinned) {
                                    Text(
                                        text = "Pinned",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                if (launchCount != null && launchCount > 0) {
                                    Text(
                                        text = "$launchCount opens",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
                Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "Open ${descriptor.title}")
            }

            Text(
                descriptor.shortDescription,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                descriptor.capabilities.forEach { cap ->
                    AssistChip(onClick = onOpen, label = { Text(cap) })
                }
            }
        }
    }
}
