package com.example.ui.hub

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.example.core.designsystem.MobantMiniAppAccents
import com.example.core.designsystem.MobantPillShape
import com.example.data.mcp.McpJsonRpcCodec
import com.example.data.mcp.McpTokenExpiryLevel
import com.example.data.mcp.McpToolPreset
import com.example.data.mcp.McpToolRisk
import com.example.ui.mcp.McpServersUiState
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning

/**
 * Compact read-safe Hub status & quick-actions card for MCP Servers.
 * Renders active workspace server count, connected count, quota/expiry pills,
 * and one-tap pinned tool preset buttons (respecting RBAC & Safe Mode).
 */
@Composable
fun HubMcpQuickActionsCard(
    mcpState: McpServersUiState,
    isDarkTheme: Boolean,
    canInvokeTool: (McpToolRisk) -> Boolean,
    onRunPreset: (McpToolPreset) -> Unit,
    onOpenMcp: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (mcpState.servers.isEmpty() && mcpState.hubPinnedPresets.isEmpty()) return

    val accent = MobantMiniAppAccents.McpServers.resolve(isDarkTheme)
    val connectedCount = mcpState.servers.count { it.id in mcpState.connectedServerIds }
    val selectedRateLimit = mcpState.selectedServerRateLimit
    val selectedExpiry = McpJsonRpcCodec.evaluateTokenExpiry(mcpState.selectedServerInfo?.tokenExpiresAtIso)

    Surface(
        shape = RoundedCornerShape(18.dp),
        tonalElevation = 1.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
            .fillMaxWidth()
            .testTag("hub_mcp_quick_actions_card"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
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
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(accent.containerStart.copy(alpha = 0.2f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Extension,
                            contentDescription = null,
                            tint = accent.containerEnd,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Column {
                        Text(
                            text = stringResource(R.string.mcp_hub_card_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(if (connectedCount > 0) StatusSuccess else MaterialTheme.colorScheme.outline),
                            )
                            Text(
                                text = "$connectedCount/${mcpState.servers.size} connected",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                TextButton(
                    onClick = onOpenMcp,
                    modifier = Modifier.testTag("hub_mcp_open_button"),
                ) {
                    Text(stringResource(R.string.mcp_hub_open_action))
                }
            }

            if (selectedRateLimit != null || (selectedExpiry != null && selectedExpiry.level != McpTokenExpiryLevel.ACTIVE)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    selectedRateLimit?.let { rl ->
                        val tint = if (rl.isLowQuota) StatusWarning else MaterialTheme.colorScheme.onSurfaceVariant
                        Surface(
                            shape = MobantPillShape,
                            color = tint.copy(alpha = 0.14f),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Filled.Speed, contentDescription = null, tint = tint, modifier = Modifier.size(14.dp))
                                Text(
                                    text = rl.formatLabel(),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = tint,
                                )
                            }
                        }
                    }
                    selectedExpiry?.takeIf { it.level != McpTokenExpiryLevel.ACTIVE }?.let { exp ->
                        val tint = if (exp.level == McpTokenExpiryLevel.EXPIRED) StatusError else StatusWarning
                        Surface(
                            shape = MobantPillShape,
                            color = tint.copy(alpha = 0.14f),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Filled.Schedule, contentDescription = null, tint = tint, modifier = Modifier.size(14.dp))
                                Text(
                                    text = exp.label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = tint,
                                )
                            }
                        }
                    }
                }
            }

            if (mcpState.hubPinnedPresets.isNotEmpty()) {
                Text(
                    text = stringResource(R.string.mcp_hub_pinned_header),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    mcpState.hubPinnedPresets.forEach { preset ->
                        val requiredRisk = if (preset.isReadOnly) McpToolRisk.READ_ONLY else McpToolRisk.MUTATING
                        val allowed = canInvokeTool(requiredRisk)
                        AssistChip(
                            enabled = allowed,
                            onClick = { onRunPreset(preset) },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (allowed) Icons.Filled.PlayArrow else Icons.Filled.Lock,
                                    contentDescription = null,
                                    tint = when {
                                        !allowed -> MaterialTheme.colorScheme.onSurfaceVariant
                                        preset.isReadOnly -> StatusSuccess
                                        else -> StatusWarning
                                    },
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            label = {
                                Text(
                                    text = preset.title,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            modifier = Modifier.testTag("hub_mcp_preset_chip_${preset.id}"),
                        )
                    }
                }
            } else {
                Text(
                    text = stringResource(R.string.mcp_hub_no_pinned_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
