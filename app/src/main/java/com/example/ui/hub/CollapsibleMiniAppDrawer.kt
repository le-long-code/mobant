package com.example.ui.hub

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.Badge
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.designsystem.MobantSpacing
import com.example.core.miniapp.MiniAppId
import com.example.core.miniapp.MiniAppModule
import com.example.ui.profile.ColorfulAppIconBadge
import com.example.ui.session.LocalSessionUiHost
import com.example.ui.session.SessionSwitcherChip
import com.example.ui.viewmodel.MobantUiState

/**
 * Collapsible left-edge drawer sheet listing Hub, registered mini-apps, All Apps search,
 * and Profile & Settings — replacing the permanent left NavigationRail on medium/expanded screens.
 */
@Composable
internal fun MiniAppDrawerSheetContent(
    uiState: MobantUiState,
    isDarkTheme: Boolean,
    hubModule: MiniAppModule,
    middleModules: List<MiniAppModule>,
    profileSettingsModule: MiniAppModule,
    onSelectMiniApp: (MiniAppId) -> Unit,
    onTogglePin: (MiniAppId) -> Unit,
    onOpenAllApps: () -> Unit,
    onCloseDrawer: () -> Unit,
) {
    ModalDrawerSheet(
        drawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        drawerTonalElevation = 2.dp,
        modifier = Modifier
            .width(292.dp)
            .fillMaxHeight()
            .testTag("miniapp_drawer_sheet"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = MobantSpacing.md, vertical = MobantSpacing.sm),
        ) {
            // Drawer Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = MobantSpacing.sm, bottom = MobantSpacing.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.nav_drawer_subtitle),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(
                    onClick = onCloseDrawer,
                    modifier = Modifier.testTag("miniapp_drawer_close_button"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                        contentDescription = stringResource(R.string.nav_drawer_close_cd),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            val sessionHost = LocalSessionUiHost.current
            if (sessionHost.session.isInitialized) {
                Spacer(Modifier.height(MobantSpacing.sm))
                SessionSwitcherChip(
                    session = sessionHost.session,
                    onClick = {
                        onCloseDrawer()
                        sessionHost.onOpenSwitcherSheet()
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(MobantSpacing.sm))

            // Scrollable navigation list
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                // Hub anchor
                val hubSelected = uiState.currentMiniApp == hubModule.id
                NavigationDrawerItem(
                    selected = hubSelected,
                    onClick = { onSelectMiniApp(hubModule.id) },
                    label = {
                        Text(
                            text = stringResource(hubModule.navLabelRes),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    icon = {
                        Icon(
                            imageVector = if (hubSelected) hubModule.selectedIcon else hubModule.unselectedIcon,
                            contentDescription = null,
                        )
                    },
                    badge = if (hubModule.hasBadge(uiState)) {
                        { Badge() }
                    } else {
                        null
                    },
                    colors = NavigationDrawerItemDefaults.colors(),
                    modifier = Modifier.testTag("nav_${hubModule.id.route}"),
                )

                Spacer(Modifier.height(MobantSpacing.xs))
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                    modifier = Modifier.padding(horizontal = MobantSpacing.sm),
                )
                Spacer(Modifier.height(MobantSpacing.xs))

                // All registered mini-apps with colorful badges and quick pin toggles
                middleModules.forEach { module ->
                    val selected = uiState.currentMiniApp == module.id
                    val isPinned = uiState.profile.pinnedMiniApps.contains(module.id)
                    val title = module.descriptor?.title ?: stringResource(module.navLabelRes)
                    val hasBadge = module.hasBadge(uiState)

                    NavigationDrawerItem(
                        selected = selected,
                        onClick = { onSelectMiniApp(module.id) },
                        label = {
                            Text(
                                text = title,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        },
                        icon = {
                            ColorfulAppIconBadge(
                                id = module.id,
                                icon = if (selected) module.selectedIcon else module.unselectedIcon,
                                isDarkTheme = isDarkTheme,
                                badgeSize = 28.dp,
                                iconSize = 16.dp,
                                cornerRadius = 8.dp,
                                showBadgeDot = hasBadge,
                            )
                        },
                        badge = {
                            IconButton(
                                onClick = { onTogglePin(module.id) },
                                modifier = Modifier.testTag("drawer_pin_${module.id.route}"),
                            ) {
                                Icon(
                                    imageVector = if (isPinned) Icons.Filled.PushPin else Icons.Outlined.PushPin,
                                    contentDescription = stringResource(
                                        if (isPinned) R.string.all_apps_unpin_cd else R.string.all_apps_pin_cd,
                                    ),
                                    tint = if (isPinned) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                                    },
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        },
                        modifier = Modifier.testTag("nav_${module.id.route}"),
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(Modifier.height(MobantSpacing.xs))

            // Quick searchable switcher shortcut
            NavigationDrawerItem(
                selected = false,
                onClick = onOpenAllApps,
                label = {
                    Text(
                        text = stringResource(R.string.nav_drawer_all_apps_action),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                icon = { Icon(Icons.Filled.Apps, contentDescription = null) },
                modifier = Modifier.testTag("nav_all_apps"),
            )

            // Profile / Settings anchor
            val profileSelected = uiState.currentMiniApp == profileSettingsModule.id
            NavigationDrawerItem(
                selected = profileSelected,
                onClick = { onSelectMiniApp(profileSettingsModule.id) },
                label = {
                    Text(
                        text = stringResource(profileSettingsModule.navLabelRes),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                icon = {
                    Icon(
                        imageVector = if (profileSelected) {
                            profileSettingsModule.selectedIcon
                        } else {
                            profileSettingsModule.unselectedIcon
                        },
                        contentDescription = null,
                    )
                },
                badge = if (profileSettingsModule.hasBadge(uiState)) {
                    { Badge() }
                } else {
                    null
                },
                modifier = Modifier.testTag("nav_${profileSettingsModule.id.route}"),
            )
        }
    }
}

/**
 * Slim left-edge floating handle pill used when the mini-app drawer is collapsed.
 * Reclaims the full width previously occupied by the permanent NavigationRail while
 * preserving a >=48dp minimum touch target.
 */
@Composable
internal fun CollapsibleDrawerEdgeHandle(
    hasBadge: Boolean,
    onOpenDrawer: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val handleShape = RoundedCornerShape(topEnd = 16.dp, bottomEnd = 16.dp)
    Surface(
        shape = handleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.92f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 3.dp,
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(handleShape)
            .clickable(onClick = onOpenDrawer)
            .testTag("miniapp_drawer_edge_handle"),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(start = 4.dp, end = 2.dp, top = 10.dp, bottom = 10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Apps,
                    contentDescription = stringResource(R.string.nav_drawer_open_cd),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp),
                )
            }
            if (hasBadge) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.error),
                )
            }
        }
    }
}
