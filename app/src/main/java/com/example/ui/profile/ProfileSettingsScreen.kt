package com.example.ui.profile

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.ManageAccounts
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.miniapp.MiniAppId
import com.example.core.miniapp.MiniAppRegistry
import com.example.core.profile.ProfileFeatureGroup
import com.example.core.profile.ProfileFeatureKey
import com.example.core.profile.ProfileFeatureResolver
import com.example.core.profile.UserProfileLevel
import com.example.ui.session.LocalSessionUiHost
import com.example.ui.session.UserAvatarCircle
import com.example.ui.session.WorkspaceRoleBadge
import com.example.ui.viewmodel.MobantUiState
import com.example.ui.viewmodel.MobantViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileSettingsScreen(
    uiState: MobantUiState,
    viewModel: MobantViewModel,
    modifier: Modifier = Modifier,
) {
    val profile = uiState.profile
    val expandedGroups = remember {
        mutableStateMapOf<ProfileFeatureGroup, Boolean>().apply {
            put(profile.focusedSettingsGroup ?: ProfileFeatureGroup.SHELL, true)
        }
    }

    LaunchedEffect(profile.focusedSettingsGroup) {
        val focus = profile.focusedSettingsGroup
        if (focus != null) {
            expandedGroups[focus] = true
        }
    }

    BackHandler {
        viewModel.navigateTo(MiniAppId.HUB)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 920.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    IconButton(
                        onClick = { viewModel.navigateTo(MiniAppId.HUB) },
                        modifier = Modifier.testTag("profile_settings_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back to Home",
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    Column {
                        Text(
                            text = "Profile & Experience",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                        )
                        val customText = if (profile.customizedCount > 0) {
                            " · ${profile.customizedCount} customized"
                        } else {
                            " · Preset defaults"
                        }
                        Text(
                            text = "Base: ${profile.baseProfile.displayName}$customText",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                if (profile.customizedCount > 0) {
                    OutlinedButton(
                        onClick = { viewModel.resetProfileOverrides() },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("profile_reset_preset_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.RestartAlt,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Reset")
                    }
                }
            }

            // 0. Users & Workspaces Card
            val sessionHost = LocalSessionUiHost.current
            if (sessionHost.session.isInitialized) {
                val activeUser = sessionHost.session.activeUser
                val activeWs = sessionHost.session.activeWorkspace
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            UserAvatarCircle(
                                initials = activeUser?.initials ?: "U",
                                colorKey = activeUser?.avatarColorKey ?: "teal",
                                size = 40.dp,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = activeUser?.displayName ?: "Default Operator",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "Workspace: ${activeWs?.name ?: "Personal"} · Local-only profile",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            WorkspaceRoleBadge(role = sessionHost.session.activeRole)
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = sessionHost.onOpenUsersAndWorkspaces,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("profile_manage_users_workspaces_button"),
                            ) {
                                Icon(Icons.Filled.ManageAccounts, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Manage Users & Workspaces")
                            }
                            if (activeUser?.hasPin == true || activeUser?.biometricEnabled == true) {
                                OutlinedButton(
                                    onClick = sessionHost.onLockNow,
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("profile_lock_now_button"),
                                ) {
                                    Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Lock Now")
                                }
                            }
                        }
                    }
                }
            }

            // 1. Base Preset Picker
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Choose a base profile",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = "Pick your starting complexity level, then customize individual options below. Switching profiles never deletes or hides your files or projects.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val horizontal = maxWidth >= 700.dp
                    if (horizontal) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            UserProfileLevel.entries.forEach { level ->
                                PresetLevelCard(
                                    level = level,
                                    selected = profile.baseProfile == level,
                                    hasCustomizations = profile.baseProfile == level && profile.customizedCount > 0,
                                    onSelect = { viewModel.setBaseProfile(level) },
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            UserProfileLevel.entries.forEach { level ->
                                PresetLevelCard(
                                    level = level,
                                    selected = profile.baseProfile == level,
                                    hasCustomizations = profile.baseProfile == level && profile.customizedCount > 0,
                                    onSelect = { viewModel.setBaseProfile(level) },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }

            // 2. Launcher Order & Pinning
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("App Launch Order", style = MaterialTheme.typography.titleMedium)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { viewModel.setSortMiniAppsByUsage(!profile.sortByUsage) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text("Sort by most used", style = MaterialTheme.typography.bodyLarge)
                            Text(
                                text = "Default order is Tutorials, File Manager, Image Editor, Camera, then secondary tools. Enable to rank by your launch history.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = profile.sortByUsage,
                            onCheckedChange = { viewModel.setSortMiniAppsByUsage(it) },
                            modifier = Modifier.testTag("profile_sort_by_usage_switch"),
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

                    Text(
                        text = "Pin favorites to the front",
                        style = MaterialTheme.typography.labelLarge,
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ProfileFeatureResolver.DEFAULT_LAUNCH_ORDER.forEach { appId ->
                            val descriptor = MiniAppRegistry.moduleFor(appId).descriptor ?: return@forEach
                            val isPinned = appId in profile.pinnedMiniApps
                            val count = profile.launchCounts[appId] ?: 0
                            val label = if (count > 0) "${descriptor.title} ($count)" else descriptor.title
                            FilterChip(
                                selected = isPinned,
                                onClick = { viewModel.togglePinnedMiniApp(appId) },
                                label = { Text(label) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = if (isPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("profile_pin_${appId.route}"),
                            )
                        }
                    }
                }
            }

            // 3. Customize Individual Options
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Customize options", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "Toggle any feature independently. Options that differ from ${profile.baseProfile.displayName} defaults are marked Customized.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                ProfileFeatureGroup.entries.forEach { group ->
                    val groupKeys = ProfileFeatureKey.entries.filter { it.group == group }
                    val customInGroup = groupKeys.count { profile.isCustomized(it) }
                    val isExpanded = expandedGroups[group] == true
                    val isFocused = profile.focusedSettingsGroup == group

                    FeatureGroupCard(
                        group = group,
                        keys = groupKeys,
                        profile = profile,
                        customCount = customInGroup,
                        isExpanded = isExpanded,
                        isFocused = isFocused,
                        onToggleExpand = { expandedGroups[group] = !isExpanded },
                        onToggleFeature = { key, enabled ->
                            viewModel.setProfileFeatureOverride(key, enabled)
                        },
                    )
                }
            }
        }
    }
}
