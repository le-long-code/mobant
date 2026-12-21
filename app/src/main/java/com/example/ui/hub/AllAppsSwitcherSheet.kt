package com.example.ui.hub

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.designsystem.MobantPillShape
import com.example.core.designsystem.MobantSpacing
import com.example.core.miniapp.MiniAppCategory
import com.example.core.miniapp.MiniAppId
import com.example.core.miniapp.MiniAppModule
import com.example.core.miniapp.MiniAppRegistry
import com.example.ui.profile.ColorfulAppIconBadge
import com.example.ui.viewmodel.MobantUiState

/**
 * Categorized searchable mini-app switcher sheet surfaced from the capped navigation bar/rail.
 * Lets users launch any registered mini-app and pin/unpin favorites directly into the nav bar.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AllAppsSwitcherSheet(
    uiState: MobantUiState,
    isDarkTheme: Boolean,
    onSelectMiniApp: (MiniAppId) -> Unit,
    onTogglePin: (MiniAppId) -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var searchQuery by remember { mutableStateOf("") }

    val groupedModules = remember(
        searchQuery,
        uiState.profile.pinnedMiniApps,
        uiState.profile.sortByUsage,
        uiState.profile.launchCounts,
    ) {
        val ordered = uiState.profile
            .orderedMiniApps(MiniAppRegistry.registeredMiniApps)
            .map { MiniAppRegistry.moduleFor(it.id) }
        val q = searchQuery.trim()
        val filtered = if (q.isEmpty()) {
            ordered
        } else {
            ordered.filter { module ->
                val desc = module.descriptor ?: return@filter false
                desc.title.contains(q, ignoreCase = true) ||
                    desc.shortDescription.contains(q, ignoreCase = true) ||
                    desc.capabilities.any { it.contains(q, ignoreCase = true) } ||
                    module.category.displayTitle.contains(q, ignoreCase = true)
            }
        }
        MiniAppCategory.entries
            .sortedBy { it.sortOrder }
            .mapNotNull { category ->
                val entries = filtered.filter { it.category == category }
                if (entries.isEmpty()) null else category to entries
            }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        modifier = Modifier.testTag("all_apps_sheet"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = MobantSpacing.lg),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.all_apps_title),
                        style = MaterialTheme.typography.headlineSmall,
                    )
                    Text(
                        text = stringResource(R.string.all_apps_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(
                    onClick = {
                        onDismiss()
                        onOpenSettings()
                    },
                    modifier = Modifier
                        .heightIn(min = MobantSpacing.minTouchTarget)
                        .testTag("all_apps_settings_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Tune,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(MobantSpacing.xs))
                    Text(stringResource(R.string.nav_profile))
                }
            }

            Spacer(Modifier.height(MobantSpacing.md))

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text(stringResource(R.string.all_apps_search_placeholder)) },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { searchQuery = "" },
                            modifier = Modifier.testTag("all_apps_clear_search"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.all_apps_clear_search_cd),
                            )
                        }
                    }
                },
                singleLine = true,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = MobantSpacing.lg)
                    .testTag("all_apps_search"),
            )

            Spacer(Modifier.height(MobantSpacing.sm))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            LazyColumn(
                contentPadding = PaddingValues(
                    horizontal = MobantSpacing.lg,
                    vertical = MobantSpacing.md,
                ),
                verticalArrangement = Arrangement.spacedBy(MobantSpacing.sm),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp),
            ) {
                if (groupedModules.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = MobantSpacing.xxl),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(R.string.all_apps_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                } else {
                    groupedModules.forEach { (category, modules) ->
                        item(key = "header_${category.name}") {
                            Text(
                                text = category.displayTitle,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(
                                    top = MobantSpacing.sm,
                                    bottom = MobantSpacing.xs,
                                ),
                            )
                        }
                        items(modules, key = { it.id.route }) { module ->
                            val isActive = uiState.currentMiniApp == module.id
                            val isPinned = uiState.profile.pinnedMiniApps.contains(module.id)
                            SwitcherMiniAppRow(
                                module = module,
                                isDarkTheme = isDarkTheme,
                                isActive = isActive,
                                isPinned = isPinned,
                                hasBadge = module.hasBadge(uiState),
                                onSelect = {
                                    onDismiss()
                                    onSelectMiniApp(module.id)
                                },
                                onTogglePin = { onTogglePin(module.id) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SwitcherMiniAppRow(
    module: MiniAppModule,
    isDarkTheme: Boolean,
    isActive: Boolean,
    isPinned: Boolean,
    hasBadge: Boolean,
    onSelect: () -> Unit,
    onTogglePin: () -> Unit,
) {
    val descriptor = module.descriptor
    val title = descriptor?.title ?: stringResource(module.navLabelRes)
    val subtitle = descriptor?.shortDescription ?: ""

    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (isActive) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (isActive) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.outlineVariant
            },
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .clickable(onClick = onSelect)
            .testTag("all_apps_item_${module.id.route}"),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = MobantSpacing.md, end = MobantSpacing.xs, top = MobantSpacing.sm, bottom = MobantSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MobantSpacing.md),
        ) {
            ColorfulAppIconBadge(
                id = module.id,
                icon = module.selectedIcon,
                isDarkTheme = isDarkTheme,
                badgeSize = 44.dp,
                iconSize = 22.dp,
                cornerRadius = 14.dp,
                showBadgeDot = hasBadge,
            )
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(MobantSpacing.sm),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (isActive) {
                        Text(
                            text = stringResource(R.string.all_apps_active_label),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier
                                .clip(MobantPillShape)
                                .background(MaterialTheme.colorScheme.primaryContainer)
                                .padding(horizontal = MobantSpacing.sm, vertical = MobantSpacing.xxs),
                        )
                    }
                }
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(
                onClick = onTogglePin,
                modifier = Modifier.testTag("all_apps_pin_${module.id.route}"),
            ) {
                Icon(
                    imageVector = if (isPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                    contentDescription = stringResource(
                        if (isPinned) R.string.all_apps_unpin_cd else R.string.all_apps_pin_cd,
                    ),
                    tint = if (isPinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
