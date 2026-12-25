package com.example.ui.browser

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PermMedia
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.SwipeDown
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.LocalMobantExtendedColors
import com.example.core.designsystem.MobantPillShape
import com.example.core.designsystem.MobantSpacing
import com.example.data.browser.BrowserUrlAndMediaUtils
import com.example.data.local.TutorialProjectEntity

@Composable
fun BrowserAddressToolbar(
    state: BrowserUiState,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onReloadOrStop: () -> Unit,
    onAddressChange: (String) -> Unit,
    onAddressFocusChange: (Boolean) -> Unit,
    onSubmitUrl: () -> Unit,
    onFindMedia: () -> Unit,
    onTogglePanel: () -> Unit,
    onToggleBookmark: () -> Unit,
    onToggleDesktopMode: () -> Unit,
    onTogglePrivacyMode: () -> Unit,
    onToggleQuickSnapBar: () -> Unit,
    onClearSession: () -> Unit,
    onOpenBookmarksTab: () -> Unit,
    onOpenDownloadsTab: () -> Unit,
    onOpenBookmarkDialog: () -> Unit,
    showNavArrows: Boolean,
    modifier: Modifier = Modifier,
) {
    val activeTab = state.activeTab
    val extendedColors = LocalMobantExtendedColors.current
    val isCleartext = BrowserUrlAndMediaUtils.isCleartextHttp(activeTab.url)
    var menuExpanded by remember { mutableStateOf(false) }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        tonalElevation = 2.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = MobantSpacing.xs, vertical = MobantSpacing.xs),
            ) {
                if (showNavArrows) {
                    IconButton(
                        onClick = onBack,
                        enabled = activeTab.canGoBack,
                        modifier = Modifier.testTag("browser_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    IconButton(
                        onClick = onForward,
                        enabled = activeTab.canGoForward,
                        modifier = Modifier.testTag("browser_forward_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = "Forward",
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                IconButton(
                    onClick = onReloadOrStop,
                    modifier = Modifier.testTag("browser_reload_button"),
                ) {
                    Icon(
                        imageVector = if (activeTab.isLoading) Icons.Filled.Close else Icons.Filled.Refresh,
                        contentDescription = if (activeTab.isLoading) "Stop loading" else "Reload",
                        modifier = Modifier.size(20.dp),
                    )
                }

                Surface(
                    shape = MobantPillShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    border = BorderStroke(
                        1.dp,
                        if (state.isAddressFocused) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.outlineVariant,
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(44.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = MobantSpacing.md),
                    ) {
                        Icon(
                            imageVector = when {
                                state.isPrivacyMode -> Icons.Filled.Shield
                                isCleartext -> Icons.Filled.Warning
                                else -> Icons.Filled.Lock
                            },
                            contentDescription = when {
                                state.isPrivacyMode -> "Privacy mode active"
                                isCleartext -> "Unencrypted HTTP connection"
                                else -> "Secure HTTPS connection"
                            },
                            tint = when {
                                state.isPrivacyMode -> MaterialTheme.colorScheme.tertiary
                                isCleartext -> extendedColors.warning
                                else -> extendedColors.success
                            },
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(MobantSpacing.sm))
                        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            BasicTextField(
                                value = state.addressBarText,
                                onValueChange = onAddressChange,
                                singleLine = true,
                                textStyle = TextStyle(
                                    color = MaterialTheme.colorScheme.onSurface,
                                    fontSize = MaterialTheme.typography.bodyMedium.fontSize,
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Uri,
                                    imeAction = ImeAction.Go,
                                ),
                                keyboardActions = KeyboardActions(
                                    onGo = { onSubmitUrl() },
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .onFocusChanged { onAddressFocusChange(it.isFocused) }
                                    .testTag("browser_url_input"),
                            )
                            if (state.addressBarText.isEmpty()) {
                                Text(
                                    text = "Enter https:// URL or search…",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (state.isAddressFocused && state.addressBarText.isNotEmpty()) {
                            IconButton(
                                onClick = { onAddressChange("") },
                                modifier = Modifier.testTag("browser_clear_url_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Clear address",
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }

                IconButton(
                    onClick = onFindMedia,
                    modifier = Modifier.testTag("browser_find_media_button"),
                ) {
                    BadgedBox(
                        badge = {
                            if (state.mediaCandidates.isNotEmpty()) {
                                Badge { Text("${state.mediaCandidates.size}") }
                            }
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PermMedia,
                            contentDescription = "Find media on page",
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                IconButton(
                    onClick = onTogglePanel,
                    modifier = Modifier.testTag("browser_downloads_button"),
                ) {
                    BadgedBox(
                        badge = {
                            if (state.activeDownloadsCount > 0) {
                                Badge { Text("${state.activeDownloadsCount}") }
                            }
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Download,
                            contentDescription = "Open media, bookmarks, and downloads panel",
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.testTag("browser_more_menu_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = "Browser menu",
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text(if (state.isCurrentUrlBookmarked) "Remove Bookmark" else "Bookmark Page") },
                            leadingIcon = {
                                Icon(
                                    if (state.isCurrentUrlBookmarked) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                                    contentDescription = null,
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onToggleBookmark()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Add Custom Bookmark…") },
                            leadingIcon = { Icon(Icons.Filled.Add, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onOpenBookmarkDialog()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Bookmarks (${state.bookmarks.size})") },
                            leadingIcon = { Icon(Icons.Filled.Bookmark, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onOpenBookmarksTab()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Downloads (${state.downloads.size})") },
                            leadingIcon = { Icon(Icons.Filled.Download, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onOpenDownloadsTab()
                            },
                        )
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text(if (state.isDesktopMode) "Switch to Mobile View" else "Desktop Site View") },
                            leadingIcon = {
                                Icon(
                                    if (state.isDesktopMode) Icons.Filled.Smartphone else Icons.Filled.DesktopWindows,
                                    contentDescription = null,
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onToggleDesktopMode()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(if (state.isPrivacyMode) "Privacy Mode: ON" else "Privacy Mode: OFF") },
                            leadingIcon = { Icon(Icons.Filled.Shield, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onTogglePrivacyMode()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(if (state.showQuickSnapBar) "Hide Tutorial Snap Bar" else "Show Tutorial Snap Bar") },
                            leadingIcon = { Icon(Icons.Filled.AutoStories, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onToggleQuickSnapBar()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Clear Cookies & Cache") },
                            leadingIcon = { Icon(Icons.Filled.DeleteSweep, contentDescription = null) },
                            onClick = {
                                menuExpanded = false
                                onClearSession()
                            },
                        )
                    }
                }
            }

            if (activeTab.isLoading) {
                LinearProgressIndicator(
                    progress = { (activeTab.progress.coerceIn(5, 100)) / 100f },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
fun BrowserTabStrip(
    tabs: List<BrowserTabState>,
    activeTabId: String,
    onSelectTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onNewTab: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MobantSpacing.xs),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = MobantSpacing.sm, vertical = MobantSpacing.xs),
        ) {
            tabs.forEach { tab ->
                val isActive = tab.id == activeTabId
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (isActive) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    border = if (isActive) {
                        BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
                    } else {
                        null
                    },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .widthIn(min = 110.dp, max = 200.dp)
                        .clickable { onSelectTab(tab.id) }
                        .testTag("browser_tab_${tab.id}"),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(start = MobantSpacing.sm, end = 2.dp),
                    ) {
                        Text(
                            text = tab.title.ifBlank { BrowserUrlAndMediaUtils.displayHostFor(tab.url) },
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isActive) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            onClick = { onCloseTab(tab.id) },
                            modifier = Modifier.testTag("browser_close_tab_${tab.id}"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Close tab",
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                }
            }

            if (tabs.size < BrowserUrlAndMediaUtils.MAX_TABS) {
                IconButton(
                    onClick = onNewTab,
                    modifier = Modifier.testTag("browser_new_tab_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = "New tab",
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
fun BrowserQuickSnapBar(
    state: BrowserUiState,
    projects: List<TutorialProjectEntity>,
    stepCountForSelected: Int,
    onSelectTutorial: (Long) -> Unit,
    onSnapViewport: () -> Unit,
    onSnapAndScroll: () -> Unit,
    onToggleAttribution: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var pickerExpanded by remember { mutableStateOf(false) }
    val selectedProject = projects.firstOrNull { it.id == state.selectedTutorialId }

    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(MobantSpacing.sm),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = MobantSpacing.sm, vertical = MobantSpacing.xs),
        ) {
            Box {
                Surface(
                    shape = MobantPillShape,
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clickable { pickerExpanded = true }
                        .testTag("browser_tutorial_picker_chip"),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(horizontal = MobantSpacing.md, vertical = MobantSpacing.xs),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.AutoStories,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(MobantSpacing.xs))
                        Text(
                            text = selectedProject?.title ?: "New Tutorial",
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 150.dp),
                        )
                        Spacer(Modifier.width(MobantSpacing.xs))
                        Surface(
                            shape = MobantPillShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                        ) {
                            Text(
                                text = "#$stepCountForSelected",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
                DropdownMenu(
                    expanded = pickerExpanded,
                    onDismissRequest = { pickerExpanded = false },
                ) {
                    if (projects.isEmpty()) {
                        DropdownMenuItem(
                            text = { Text("A tutorial deck will be created automatically") },
                            onClick = { pickerExpanded = false },
                            enabled = false,
                        )
                    } else {
                        projects.forEach { proj ->
                            DropdownMenuItem(
                                text = { Text(proj.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                onClick = {
                                    pickerExpanded = false
                                    onSelectTutorial(proj.id)
                                },
                            )
                        }
                    }
                }
            }

            FilledTonalButton(
                onClick = onSnapViewport,
                enabled = !state.isCapturing,
                modifier = Modifier.testTag("browser_snap_button"),
            ) {
                if (state.isCapturing) {
                    CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                } else {
                    Icon(Icons.Filled.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                }
                Spacer(Modifier.width(6.dp))
                Text("Snap")
            }

            FilledTonalButton(
                onClick = onSnapAndScroll,
                enabled = !state.isCapturing,
                modifier = Modifier.testTag("browser_snap_scroll_button"),
            ) {
                Icon(Icons.Filled.SwipeDown, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Snap & Scroll")
            }

            Surface(
                shape = MobantPillShape,
                color = if (state.appendSourceAttribution) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surface
                },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clickable { onToggleAttribution() }
                    .testTag("browser_attribution_toggle"),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = MobantSpacing.md, vertical = MobantSpacing.xs),
                ) {
                    Icon(
                        imageVector = Icons.Filled.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(MobantSpacing.xs))
                    Text(
                        text = if (state.appendSourceAttribution) "URL Note: ON" else "URL Note: OFF",
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
        }
    }
}

@Composable
fun BrowserCaptureFeedbackBanner(
    feedback: BrowserCaptureFeedback?,
    onViewSlide: () -> Unit,
    onEditImage: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extended = LocalMobantExtendedColors.current
    AnimatedVisibility(visible = feedback != null, modifier = modifier) {
        if (feedback != null) {
            Surface(
                color = if (feedback.sensitiveCount > 0) extended.warningContainer else extended.successContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = MobantSpacing.md, vertical = MobantSpacing.xs),
                ) {
                    Icon(
                        imageVector = if (feedback.sensitiveCount > 0) Icons.Filled.Warning else Icons.Filled.AutoStories,
                        contentDescription = null,
                        tint = if (feedback.sensitiveCount > 0) extended.warning else extended.success,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(MobantSpacing.sm))
                    Text(
                        text = if (feedback.sensitiveCount > 0) {
                            "Saved #${feedback.stepNumber} • ${feedback.sensitiveCount} sensitive item(s)"
                        } else {
                            "Saved slide #${feedback.stepNumber}"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    TextButton(
                        onClick = onEditImage,
                        modifier = Modifier.testTag("browser_feedback_edit_button"),
                    ) {
                        Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Edit")
                    }
                    TextButton(
                        onClick = onViewSlide,
                        modifier = Modifier.testTag("browser_feedback_view_button"),
                    ) {
                        Text("View")
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, contentDescription = "Dismiss banner", modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}
