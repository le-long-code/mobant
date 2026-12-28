package com.example.ui.mcp

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.designsystem.MobantPillShape
import com.example.data.mcp.McpJsonRpcCodec
import com.example.data.mcp.McpRateLimitStatus
import com.example.data.mcp.McpServerInfo
import com.example.data.mcp.McpTokenExpiryLevel
import com.example.data.mcp.McpToolDefinition
import com.example.data.mcp.McpToolRisk
import com.example.data.mcp.McpToolRiskFilter
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning

@Composable
fun McpServerTelemetryStrip(
    serverInfo: McpServerInfo?,
    rateLimit: McpRateLimitStatus?,
    modifier: Modifier = Modifier,
) {
    val expiry = remember(serverInfo?.tokenExpiresAtIso) {
        McpJsonRpcCodec.evaluateTokenExpiry(serverInfo?.tokenExpiresAtIso)
    }
    var instructionsExpanded by remember(serverInfo?.instructions) { mutableStateOf(false) }

    val hasPills = serverInfo != null || expiry != null || (rateLimit?.formatLabel()?.isNotBlank() == true)
    if (!hasPills && serverInfo?.instructions.isNullOrBlank()) return

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (hasPills) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                serverInfo?.let { info ->
                    val versionPart = if (info.version.isNotBlank()) " v${info.version}" else ""
                    Surface(
                        shape = MobantPillShape,
                        color = MaterialTheme.colorScheme.surfaceVariant,
                    ) {
                        Text(
                            text = "${info.name}$versionPart · ${info.protocolVersion}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
                expiry?.let { status ->
                    val tint = when (status.level) {
                        McpTokenExpiryLevel.ACTIVE -> StatusSuccess
                        McpTokenExpiryLevel.EXPIRING_SOON -> StatusWarning
                        McpTokenExpiryLevel.EXPIRED -> StatusError
                    }
                    Surface(
                        shape = MobantPillShape,
                        color = tint.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, tint.copy(alpha = 0.4f)),
                        modifier = Modifier.testTag("mcp_token_expiry_badge"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Filled.Schedule,
                                contentDescription = null,
                                tint = tint,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = status.label,
                                style = MaterialTheme.typography.labelSmall,
                                color = tint,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
                rateLimit?.formatLabel()?.takeIf { it.isNotBlank() }?.let { quotaText ->
                    val tint = if (rateLimit.isLowQuota) StatusWarning else MaterialTheme.colorScheme.primary
                    Surface(
                        shape = MobantPillShape,
                        color = tint.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, tint.copy(alpha = 0.35f)),
                        modifier = Modifier.testTag("mcp_rate_limit_badge"),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                Icons.Filled.Speed,
                                contentDescription = null,
                                tint = tint,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = quotaText,
                                style = MaterialTheme.typography.labelSmall,
                                color = tint,
                                fontWeight = FontWeight.Medium,
                            )
                        }
                    }
                }
            }
        }

        val instructions = serverInfo?.instructions.orEmpty()
        if (instructions.isNotBlank()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { instructionsExpanded = !instructionsExpanded }
                    .testTag("mcp_server_instructions_banner"),
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                Icons.Filled.Info,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = stringResource(R.string.mcp_server_instructions_title),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Icon(
                            imageVector = if (instructionsExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            contentDescription = if (instructionsExpanded) "Collapse instructions" else "Expand instructions",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    AnimatedVisibility(visible = instructionsExpanded) {
                        Text(
                            text = instructions,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                    if (!instructionsExpanded) {
                        Text(
                            text = instructions,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun McpToolCapabilityMicroBadges(
    tool: McpToolDefinition,
    modifier: Modifier = Modifier,
) {
    val badges = buildList {
        if (tool.supportsDryRun) add("DRY-RUN" to MaterialTheme.colorScheme.primary)
        if (tool.isIdempotent) add("IDEM" to MaterialTheme.colorScheme.secondary)
        if (tool.isOpenWorld) add("OPEN" to StatusWarning)
    }
    if (badges.isEmpty()) return
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        badges.forEach { (label, tint) ->
            Surface(
                shape = MobantPillShape,
                color = tint.copy(alpha = 0.14f),
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = tint,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
    }
}

@Composable
fun McpToolFilterBar(
    totalCount: Int,
    filteredCount: Int,
    searchQuery: String,
    riskFilter: McpToolRiskFilter,
    availablePrefixes: List<String>,
    selectedPrefix: String?,
    onSearchQueryChange: (String) -> Unit,
    onRiskFilterChange: (McpToolRiskFilter) -> Unit,
    onPrefixFilterChange: (String?) -> Unit,
    onClearFilters: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val hasActiveFilter = searchQuery.isNotBlank() || riskFilter != McpToolRiskFilter.ALL || selectedPrefix != null
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchQueryChange,
            placeholder = { Text(stringResource(R.string.mcp_tool_search_placeholder), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
            trailingIcon = if (searchQuery.isNotEmpty()) {
                {
                    IconButton(
                        onClick = { onSearchQueryChange("") },
                        modifier = Modifier.testTag("mcp_clear_tool_search_button"),
                    ) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = stringResource(R.string.mcp_clear_search_cd),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            } else {
                null
            },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("mcp_tool_search_input"),
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            McpToolRiskFilter.entries.forEach { filter ->
                FilterChip(
                    selected = riskFilter == filter,
                    onClick = { onRiskFilterChange(filter) },
                    label = { Text(filter.label, maxLines = 1) },
                    modifier = Modifier.testTag("mcp_risk_filter_${filter.name.lowercase()}"),
                )
            }
        }

        if (availablePrefixes.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                availablePrefixes.forEach { prefix ->
                    FilterChip(
                        selected = selectedPrefix == prefix,
                        onClick = { onPrefixFilterChange(prefix) },
                        label = {
                            Text(
                                text = prefix,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                maxLines = 1,
                            )
                        },
                        modifier = Modifier.testTag("mcp_prefix_filter_$prefix"),
                    )
                }
            }
        }

        if (hasActiveFilter) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Showing $filteredCount of $totalCount tools",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(
                    onClick = onClearFilters,
                    modifier = Modifier.testTag("mcp_clear_tool_filters_button"),
                ) {
                    Text(stringResource(R.string.mcp_clear_filters))
                }
            }
        }
    }
}

@Composable
fun McpToolCatalogList(
    tools: List<McpToolDefinition>,
    selectedToolName: String?,
    onSelectTool: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val maxListHeight = if (tools.size > 5) 220.dp else 180.dp
    Surface(
        shape = RoundedCornerShape(14.dp),
        tonalElevation = 1.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = maxListHeight)
                .verticalScroll(rememberScrollState())
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            tools.forEach { tool ->
                val isSelected = selectedToolName == tool.name
                val riskDotTint = when (tool.risk) {
                    McpToolRisk.READ_ONLY -> StatusSuccess
                    McpToolRisk.MUTATING -> StatusWarning
                    McpToolRisk.DESTRUCTIVE -> StatusError
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.surface
                    },
                    border = BorderStroke(
                        1.dp,
                        if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelectTool(tool.name) }
                        .testTag("mcp_tool_chip_${tool.name}"),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = tool.name,
                                style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = tool.risk.displayName,
                                style = MaterialTheme.typography.labelSmall,
                                color = riskDotTint,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        if (tool.description.isNotBlank()) {
                            Text(
                                text = tool.description.lineSequence().firstOrNull().orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        McpToolCapabilityMicroBadges(tool = tool)
                    }
                }
            }
        }
    }
}
