package com.example.ui.hub

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.NewReleases
import androidx.compose.material.icons.filled.SyncAlt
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.miniapp.MiniAppId
import com.example.core.profile.UserProfileLevel
import com.example.core.profile.UserProfileState
import com.example.data.local.HandoffEventEntity
import com.example.ui.profile.ProfileBadgeChip
import com.example.ui.session.LocalSessionUiHost
import com.example.ui.session.SessionSwitcherChip
import com.example.ui.updater.GitHubReleaseItem
import com.example.ui.viewmodel.MobantUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HubHeaderRow(
    profile: UserProfileState,
    isCompactGrid: Boolean,
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit,
    onOpenProfileSettings: () -> Unit,
) {
    val sessionHost = LocalSessionUiHost.current
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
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
                    onClick = onToggleTheme,
                    modifier = Modifier.testTag("hub_theme_toggle"),
                ) {
                    Icon(
                        imageVector = if (isDarkTheme) Icons.Filled.LightMode else Icons.Filled.DarkMode,
                        contentDescription = "Toggle light or dark theme",
                    )
                }
                ProfileBadgeChip(
                    profile = profile,
                    onClick = onOpenProfileSettings,
                )
            }
        }

        if (sessionHost.session.isInitialized) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SessionSwitcherChip(
                    session = sessionHost.session,
                    onClick = sessionHost.onOpenSwitcherSheet,
                )
            }
        }
    }
}

@Composable
internal fun HubHeroBanner(
    isMaster: Boolean,
    showCameraButton: Boolean,
    onNavigate: (MiniAppId) -> Unit,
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
                    text = if (isMaster) "MOBANT COMMAND DECK" else "MOBANT WORKSPACE",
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
                        onClick = { onNavigate(MiniAppId.TUTORIALS) },
                        modifier = Modifier.testTag("hub_launch_tutorials_button"),
                    ) {
                        Icon(Icons.Filled.AutoStories, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Tutorials")
                    }
                    FilledTonalButton(
                        onClick = { onNavigate(MiniAppId.FILES) },
                        modifier = Modifier.testTag("hub_launch_files_button"),
                    ) {
                        Icon(Icons.Filled.Folder, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Files")
                    }
                    if (showCameraButton) {
                        FilledTonalButton(
                            onClick = { onNavigate(MiniAppId.CAMERA) },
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

@Composable
internal fun HubUpdateBanner(
    latestUpdate: GitHubReleaseItem,
    installedVersionName: String,
    isCompactGrid: Boolean,
    onReview: () -> Unit,
    onUpgrade: () -> Unit,
) {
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
                            "Installed v$installedVersionName -> ${latestUpdate.tagName}",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!isCompactGrid) {
                    FilledTonalButton(
                        onClick = onReview,
                        modifier = Modifier.testTag("hub_review_update_button"),
                    ) {
                        Text("Review")
                    }
                }
                Button(
                    onClick = onUpgrade,
                    modifier = Modifier.testTag("hub_upgrade_now_button"),
                ) {
                    Text("Upgrade")
                }
            }
        }
    }
}

@Composable
internal fun HubMetricsStrip(uiState: MobantUiState) {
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

@Composable
internal fun StarterCustomizeBanner(onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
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
}

@Composable
internal fun HubHandoffLogCard(recentHandoffs: List<HandoffEventEntity>) {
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

            if (recentHandoffs.isEmpty()) {
                Text(
                    "No handoffs yet. Capture a photo/QR code and tap 'Open in Files', or tap 'Capture Here' inside File Manager.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                val formatter = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
                recentHandoffs.take(6).forEach { event ->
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
