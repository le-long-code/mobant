package com.example.ui.hub

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.core.miniapp.MiniAppId
import com.example.core.miniapp.MiniAppRegistry
import com.example.core.profile.ProfileFeatureResolver
import com.example.core.profile.UserProfileLevel
import com.example.ui.viewmodel.MobantUiState
import com.example.ui.viewmodel.MobantViewModel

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
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(if (isCompactGrid) 22.dp else 20.dp),
    ) {
        HubHeaderRow(
            profile = profile,
            isCompactGrid = isCompactGrid,
            isDarkTheme = isDarkTheme,
            onToggleTheme = { viewModel.toggleDarkTheme(!isDarkTheme) },
            onOpenProfileSettings = { viewModel.openProfileSettings() },
        )

        AnimatedVisibility(
            visible = features.showHubBanner,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            HubHeroBanner(
                isMaster = profile.baseProfile == UserProfileLevel.MASTER,
                showCameraButton = features.showHubMetrics,
                onNavigate = { viewModel.navigateTo(it) },
            )
        }

        val latestUpdate = uiState.updater.latestRelease
        if (uiState.updater.updateAvailable && latestUpdate != null) {
            HubUpdateBanner(
                latestUpdate = latestUpdate,
                installedVersionName = uiState.updater.installedVersionName,
                isCompactGrid = isCompactGrid,
                onReview = { viewModel.navigateTo(MiniAppId.UPDATES) },
                onUpgrade = { viewModel.launchDirectApkUpgrade(context, latestUpdate) },
            )
        }

        AnimatedVisibility(
            visible = features.showHubMetrics,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            HubMetricsStrip(uiState = uiState)
        }

        HubMcpQuickActionsCard(
            mcpState = uiState.mcpServers,
            isDarkTheme = isDarkTheme,
            canInvokeTool = { risk -> viewModel.mcpServersController.repository.canInvokeTool(risk) },
            onRunPreset = { preset -> viewModel.mcpServersController.runToolPreset(preset, navigateToMcp = true) },
            onOpenMcp = { viewModel.navigateTo(MiniAppId.MCP_SERVERS) },
        )

        if (isCompactGrid) {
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
                val columns = if (maxWidth >= 900.dp) 4 else 2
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

            StarterCustomizeBanner(onClick = { viewModel.openProfileSettings() })
        } else {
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

        AnimatedVisibility(
            visible = features.showHubHandoffLog,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            HubHandoffLogCard(recentHandoffs = uiState.recentHandoffs)
        }
    }
}
