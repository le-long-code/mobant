package com.example.ui.hub

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.miniapp.MiniAppDescriptor
import com.example.core.miniapp.MiniAppRegistry
import com.example.ui.profile.ColorfulAppIconBadge
import com.example.ui.profile.miniAppAccentFor

@Composable
internal fun StarterQuickLaunchTile(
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
internal fun SecondaryQuickLaunchPill(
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
internal fun MetricTile(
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
internal fun DetailedMiniAppTile(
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
