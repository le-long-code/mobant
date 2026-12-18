package com.example.ui.hub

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
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.SyncAlt
import androidx.compose.material.icons.filled.SystemUpdate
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.miniapp.MiniAppDescriptor
import com.example.core.miniapp.MiniAppId
import com.example.core.miniapp.MiniAppRegistry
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
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        // Hero Banner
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
                        .height(230.dp),
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(230.dp)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(
                                    Color(0xFF0E141B).copy(alpha = 0.45f),
                                    Color(0xFF0E141B).copy(alpha = 0.90f),
                                ),
                            ),
                        ),
                )

                IconButton(
                    onClick = { viewModel.toggleDarkTheme(!isDarkTheme) },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp)
                        .testTag("hub_theme_toggle"),
                ) {
                    Icon(
                        imageVector = if (isDarkTheme) Icons.Filled.LightMode else Icons.Filled.DarkMode,
                        contentDescription = "Toggle light or dark theme",
                        tint = Color.White,
                    )
                }

                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "MOBANT COMMAND DECK",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color(0xFF4DD0E1),
                    )
                    Text(
                        text = "Mobile Assistant for Agent Native Teams",
                        style = MaterialTheme.typography.headlineMedium,
                        color = Color.White,
                    )
                    Text(
                        text = "Android 17+ adaptive tablet host connecting CameraX capture, offline QR scanning, and Scoped/SAF file workflows.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.85f),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { viewModel.navigateTo(MiniAppId.CAMERA) },
                            modifier = Modifier.testTag("hub_launch_camera_button"),
                        ) {
                            Icon(Icons.Filled.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Launch Camera")
                        }
                        FilledTonalButton(
                            onClick = { viewModel.navigateTo(MiniAppId.FILES) },
                            modifier = Modifier.testTag("hub_launch_files_button"),
                        ) {
                            Icon(Icons.Filled.Folder, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Open Files")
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
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("hub_update_banner"),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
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
                                "New MOBANT version available: v${latestUpdate.remoteVersionName}",
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                "Installed v${uiState.updater.installedVersionName} (build ${uiState.updater.installedVersionCode}) -> ${latestUpdate.tagName}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(
                            onClick = { viewModel.navigateTo(MiniAppId.UPDATES) },
                            modifier = Modifier.testTag("hub_review_update_button"),
                        ) {
                            Text("Review")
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

        // Workspace Metrics Strip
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

        Text("Embedded Mini-Applications", style = MaterialTheme.typography.titleLarge)

        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val twoColumns = maxWidth >= 700.dp
            if (twoColumns) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    MiniAppRegistry.registeredMiniApps.chunked(2).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            rowItems.forEach { app ->
                                MiniAppTile(
                                    descriptor = app,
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
                    MiniAppRegistry.registeredMiniApps.forEach { app ->
                        MiniAppTile(
                            descriptor = app,
                            onOpen = { viewModel.navigateTo(app.id) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }

        // Recent Cross-App Handoffs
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
private fun MiniAppTile(
    descriptor: MiniAppDescriptor,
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
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = when (descriptor.id) {
                            MiniAppId.CAMERA -> Icons.Filled.CameraAlt
                            MiniAppId.FILES -> Icons.Filled.Folder
                            MiniAppId.TUTORIALS -> Icons.Filled.AutoStories
                            MiniAppId.UPDATES -> Icons.Filled.SystemUpdate
                            else -> Icons.Filled.MenuBook
                        },
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(descriptor.title, style = MaterialTheme.typography.titleLarge)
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
