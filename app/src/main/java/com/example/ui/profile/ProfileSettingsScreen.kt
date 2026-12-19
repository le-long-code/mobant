package com.example.ui.profile

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.RocketLaunch
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.miniapp.MiniAppId
import com.example.core.miniapp.MiniAppRegistry
import com.example.core.profile.ProfileFeatureGroup
import com.example.core.profile.ProfileFeatureKey
import com.example.core.profile.ProfileFeatureResolver
import com.example.core.profile.UserProfileLevel
import com.example.core.profile.UserProfileState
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

@Composable
private fun PresetLevelCard(
    level: UserProfileLevel,
    selected: Boolean,
    hasCustomizations: Boolean,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val icon: ImageVector = when (level) {
        UserProfileLevel.STARTER -> Icons.Filled.RocketLaunch
        UserProfileLevel.MEMBER -> Icons.Filled.Layers
        UserProfileLevel.MASTER -> Icons.Filled.Tune
    }
    val containerColor = if (selected) {
        when (level) {
            UserProfileLevel.STARTER -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
            UserProfileLevel.MEMBER -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
            UserProfileLevel.MASTER -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f)
        }
    } else {
        MaterialTheme.colorScheme.surface
    }
    val borderColor = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(if (selected) 2.dp else 1.dp, borderColor),
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onSelect)
            .testTag("profile_preset_${level.name.lowercase()}"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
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
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = level.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
                if (selected) {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = "Active profile",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }

            Text(
                text = level.subtitle,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = level.summary,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (hasCustomizations) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ) {
                    Text(
                        text = "Customized",
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun FeatureGroupCard(
    group: ProfileFeatureGroup,
    keys: List<ProfileFeatureKey>,
    profile: UserProfileState,
    customCount: Int,
    isExpanded: Boolean,
    isFocused: Boolean,
    onToggleExpand: () -> Unit,
    onToggleFeature: (ProfileFeatureKey, Boolean) -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = if (isFocused) 1.5.dp else 1.dp,
            color = if (isFocused) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpand)
                    .padding(horizontal = 18.dp, vertical = 14.dp)
                    .testTag("profile_group_${group.name.lowercase()}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = group.title,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        if (customCount > 0) {
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            ) {
                                Text(
                                    text = "$customCount custom",
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                    Text(
                        text = group.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Icon(
                    imageVector = if (isExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    contentDescription = if (isExpanded) "Collapse ${group.title}" else "Expand ${group.title}",
                )
            }

            AnimatedVisibility(
                visible = isExpanded,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 18.dp, bottom = 12.dp),
                ) {
                    keys.forEachIndexed { index, key ->
                        if (index > 0) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
                            )
                        }
                        val enabled = profile.features.valueOf(key)
                        val customized = profile.isCustomized(key)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onToggleFeature(key, !enabled) }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = key.label,
                                        style = MaterialTheme.typography.bodyLarge,
                                    )
                                    if (customized) {
                                        Text(
                                            text = "Customized",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                                Text(
                                    text = key.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = enabled,
                                onCheckedChange = { onToggleFeature(key, it) },
                                modifier = Modifier.testTag("profile_toggle_${key.name.lowercase()}"),
                            )
                        }
                    }
                }
            }
        }
    }
}
