package com.example.ui.mcp

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Http
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.core.designsystem.MobantBreakpoints
import com.example.core.designsystem.MobantMiniAppAccents
import com.example.core.designsystem.MobantPillShape
import com.example.core.designsystem.MobantSpacing
import com.example.data.local.McpServerEntity
import com.example.data.mcp.McpEmailDraft
import com.example.data.mcp.McpServerStatus
import com.example.data.mcp.McpTransportType
import com.example.ui.remote.TofuHostKeyDialog
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.StatusError
import com.example.ui.theme.StatusSuccess
import com.example.ui.theme.StatusWarning
import com.example.ui.viewmodel.MobantUiState
import com.example.ui.viewmodel.MobantViewModel

@Composable
fun McpServersMiniAppScreen(
    uiState: MobantUiState,
    viewModel: MobantViewModel,
    isDarkTheme: Boolean,
    modifier: Modifier = Modifier,
) {
    val controller = viewModel.mcpServersController
    val mcpState = uiState.mcpServers
    val session by viewModel.sessionState.collectAsStateWithLifecycle()
    val activeWorkspaceName = session.activeWorkspace?.name ?: "Personal"
    val accents = remember(isDarkTheme) { MobantMiniAppAccents.McpServers.resolve(isDarkTheme) }

    var showServerEditor by remember { mutableStateOf(false) }
    var serverToEdit by remember { mutableStateOf<McpServerEntity?>(null) }
    var serverToDelete by remember { mutableStateOf<McpServerEntity?>(null) }
    var presetDraft by remember { mutableStateOf<Triple<McpServerEntity, com.example.data.mcp.McpToolDefinition, String>?>(null) }
    var compactShowingDetail by remember { mutableStateOf(false) }

    Box(modifier = modifier.fillMaxSize()) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isSplitPane = MobantBreakpoints.isSplitPane(maxWidth)

            if (mcpState.servers.isEmpty()) {
                McpEmptyServersState(
                    accentsStart = accents.containerStart,
                    accentsEnd = accents.containerEnd,
                    onAddServer = {
                        serverToEdit = null
                        showServerEditor = true
                    },
                )
            } else if (isSplitPane) {
                Row(
                    modifier = Modifier.fillMaxSize().padding(MobantSpacing.lg),
                    horizontalArrangement = Arrangement.spacedBy(MobantSpacing.lg),
                ) {
                    McpServerListPane(
                        servers = mcpState.servers,
                        state = mcpState,
                        activeWorkspaceName = activeWorkspaceName,
                        onSelect = { controller.selectServer(it) },
                        modifier = Modifier.width(300.dp),
                    )
                    mcpState.selectedServer?.let { server ->
                        McpServerDetailPane(
                            server = server,
                            state = mcpState,
                            canInvokeTool = { controller.repository.canInvokeTool(it) },
                            showBackButton = false,
                            onBack = {},
                            onConnectOrRefresh = { controller.connectAndDiscover(server) },
                            onDisconnect = { controller.disconnectServer(server) },
                            onEdit = {
                                serverToEdit = server
                                showServerEditor = true
                            },
                            onDelete = { serverToDelete = server },
                            onSelectTab = { controller.selectTab(it) },
                            onSearchQueryChange = { controller.updateSearchQuery(it) },
                            onRiskFilterChange = { controller.updateToolRiskFilter(it) },
                            onPrefixFilterChange = { controller.updateToolPrefixFilter(it) },
                            onClearToolFilters = { controller.clearToolFilters() },
                            onSelectTool = { controller.selectTool(it) },
                            onRunTool = { tool, args -> controller.requestToolInvocation(server, tool, args) },
                            onCancelRequest = { controller.cancelActiveRequest() },
                            onReadResource = { uri -> controller.readResource(server, uri) },
                            onFetchPrompt = { name, args -> controller.fetchPrompt(server, name, args) },
                            onSaveOutput = { out, openEditor -> controller.saveOutputToWorkspace(out, openEditor) },
                            onClearLogs = { controller.clearActivityLogs() },
                            onCopiedNotice = { viewModel.showNotice(it) },
                            onConsumePrefill = { controller.consumePendingToolPrefill() },
                            onRequestSavePreset = { tool, argsJson -> presetDraft = Triple(server, tool, argsJson) },
                            onRunPreset = { preset -> controller.runToolPreset(preset, navigateToMcp = false) },
                            onLoadPreset = { preset -> controller.loadPresetIntoRunner(preset) },
                            onTogglePresetPin = { id -> controller.togglePresetPinToHub(id) },
                            onDeletePreset = { id -> controller.deleteToolPreset(id) },
                            onComposeEmail = {
                                controller.openEmailComposer(McpEmailDraft(sourceMiniApp = "MCP Servers"))
                            },
                            onEmailOutput = { out ->
                                controller.openEmailComposer(
                                    McpEmailDraft(
                                        sourceMiniApp = "MCP Servers",
                                        subject = out.title,
                                        body = out.textOnly.ifBlank { out.text },
                                    ),
                                )
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            } else if (compactShowingDetail && mcpState.selectedServer != null) {
                BackHandler { compactShowingDetail = false }
                val server = mcpState.selectedServer!!
                McpServerDetailPane(
                    server = server,
                    state = mcpState,
                    canInvokeTool = { controller.repository.canInvokeTool(it) },
                    showBackButton = true,
                    onBack = { compactShowingDetail = false },
                    onConnectOrRefresh = { controller.connectAndDiscover(server) },
                    onDisconnect = { controller.disconnectServer(server) },
                    onEdit = {
                        serverToEdit = server
                        showServerEditor = true
                    },
                    onDelete = { serverToDelete = server },
                    onSelectTab = { controller.selectTab(it) },
                    onSearchQueryChange = { controller.updateSearchQuery(it) },
                    onRiskFilterChange = { controller.updateToolRiskFilter(it) },
                    onPrefixFilterChange = { controller.updateToolPrefixFilter(it) },
                    onClearToolFilters = { controller.clearToolFilters() },
                    onSelectTool = { controller.selectTool(it) },
                    onRunTool = { tool, args -> controller.requestToolInvocation(server, tool, args) },
                    onCancelRequest = { controller.cancelActiveRequest() },
                    onReadResource = { uri -> controller.readResource(server, uri) },
                    onFetchPrompt = { name, args -> controller.fetchPrompt(server, name, args) },
                    onSaveOutput = { out, openEditor -> controller.saveOutputToWorkspace(out, openEditor) },
                    onClearLogs = { controller.clearActivityLogs() },
                    onCopiedNotice = { viewModel.showNotice(it) },
                    onConsumePrefill = { controller.consumePendingToolPrefill() },
                    onRequestSavePreset = { tool, argsJson -> presetDraft = Triple(server, tool, argsJson) },
                    onRunPreset = { preset -> controller.runToolPreset(preset, navigateToMcp = false) },
                    onLoadPreset = { preset -> controller.loadPresetIntoRunner(preset) },
                    onTogglePresetPin = { id -> controller.togglePresetPinToHub(id) },
                    onDeletePreset = { id -> controller.deleteToolPreset(id) },
                    onComposeEmail = {
                        controller.openEmailComposer(McpEmailDraft(sourceMiniApp = "MCP Servers"))
                    },
                    onEmailOutput = { out ->
                        controller.openEmailComposer(
                            McpEmailDraft(
                                sourceMiniApp = "MCP Servers",
                                subject = out.title,
                                body = out.textOnly.ifBlank { out.text },
                            ),
                        )
                    },
                    modifier = Modifier.fillMaxSize().padding(MobantSpacing.md),
                )
            } else {
                McpServerListPane(
                    servers = mcpState.servers,
                    state = mcpState,
                    activeWorkspaceName = activeWorkspaceName,
                    onSelect = {
                        controller.selectServer(it)
                        compactShowingDetail = true
                    },
                    modifier = Modifier.fillMaxSize().padding(MobantSpacing.md),
                )
            }
        }

        if (mcpState.servers.isNotEmpty()) {
            FloatingActionButton(
                onClick = {
                    serverToEdit = null
                    showServerEditor = true
                },
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(18.dp)
                    .testTag("mcp_add_server_fab"),
            ) {
                Icon(Icons.Filled.Add, contentDescription = stringResource(R.string.mcp_add_server_cd))
            }
        }
    }

    if (showServerEditor) {
        McpServerFormDialog(
            initialServer = serverToEdit,
            remoteSshServers = mcpState.remoteSshServers,
            hasExistingToken = serverToEdit?.let { controller.hasStoredToken(it) } ?: false,
            activeWorkspaceName = activeWorkspaceName,
            onSave = { draft ->
                controller.saveServer(draft) {
                    showServerEditor = false
                    serverToEdit = null
                }
            },
            onDismiss = {
                showServerEditor = false
                serverToEdit = null
            },
        )
    }

    serverToDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { serverToDelete = null },
            title = { Text("Delete ${target.name}?") },
            text = {
                Text("This removes the server configuration, cached capabilities, and wipes any stored OAuth/Bearer token from the Android Keystore.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        controller.deleteServer(target)
                        serverToDelete = null
                        compactShowingDetail = false
                    },
                    modifier = Modifier.testTag("mcp_confirm_delete_button"),
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { serverToDelete = null }) { Text("Cancel") }
            },
        )
    }

    mcpState.pendingSafeModeConfirm?.let { confirmReq ->
        McpSafeModeConfirmDialog(
            request = confirmReq,
            onConfirm = { controller.confirmSafeModeInvocation() },
            onDryRun = if (confirmReq.tool.supportsDryRun) {
                { controller.runDryRunFromSafeMode() }
            } else {
                null
            },
            onCancel = { controller.dismissSafeModeConfirm() },
        )
    }

    mcpState.pendingOAuthPrompt?.let { oauthPrompt ->
        McpOAuthSignInDialog(
            prompt = oauthPrompt,
            onLaunchBrowser = { clientId -> controller.startOAuthSignIn(oauthPrompt.server, clientId) },
            onDismiss = { controller.dismissOAuthPrompt() },
        )
    }

    mcpState.pendingTofuPrompt?.let { tofuPrompt ->
        TofuHostKeyDialog(
            prompt = tofuPrompt,
            onTrustAndPin = { controller.acceptTofuPromptAndRetry() },
            onCancel = { controller.dismissTofuPrompt() },
        )
    }

    presetDraft?.let { (srv, tool, rawArgsJson) ->
        McpSavePresetDialog(
            serverName = srv.name,
            toolName = tool.name,
            initialTitle = tool.title.ifBlank { tool.name },
            rawArgsJson = rawArgsJson,
            onSave = { title, pinToHub ->
                controller.saveToolPreset(srv, tool, title, rawArgsJson, pinToHub)
                presetDraft = null
            },
            onDismiss = { presetDraft = null },
        )
    }
}

@Composable
private fun McpEmptyServersState(
    accentsStart: androidx.compose.ui.graphics.Color,
    accentsEnd: androidx.compose.ui.graphics.Color,
    onAddServer: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(72.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(Brush.linearGradient(listOf(accentsStart, accentsEnd))),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.Extension,
                contentDescription = null,
                tint = androidx.compose.ui.graphics.Color.White,
                modifier = Modifier.size(36.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = stringResource(R.string.mcp_empty_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.mcp_empty_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = onAddServer,
            modifier = Modifier.testTag("mcp_empty_add_button"),
        ) {
            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.mcp_add_server))
        }
    }
}

@Composable
private fun McpServerListPane(
    servers: List<McpServerEntity>,
    state: McpServersUiState,
    activeWorkspaceName: String,
    onSelect: (McpServerEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = stringResource(R.string.mcp_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "Workspace: $activeWorkspaceName · ${servers.size} server(s)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(servers, key = { it.id }) { server ->
                val isSelected = state.selectedServer?.id == server.id
                val status = state.statusFor(server)
                val transport = McpTransportType.fromStored(server.transportType)
                val statusColor = statusColor(status)

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    tonalElevation = if (isSelected) 4.dp else 1.dp,
                    border = BorderStroke(
                        1.dp,
                        if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelect(server) }
                        .testTag("mcp_server_card_${server.id}"),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(statusColor),
                                )
                                Text(
                                    text = server.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Surface(
                                shape = MobantPillShape,
                                color = MaterialTheme.colorScheme.surfaceVariant,
                            ) {
                                Text(
                                    text = if (server.workspaceId == null) {
                                        stringResource(R.string.mcp_personal_global_badge)
                                    } else {
                                        stringResource(R.string.mcp_workspace_badge)
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                )
                            }
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = if (transport == McpTransportType.SSH_STDIO) Icons.Filled.Terminal else Icons.Filled.Http,
                                contentDescription = null,
                                modifier = Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = if (transport == McpTransportType.SSH_STDIO) {
                                    "SSH stdio · ${server.stdioCommand}"
                                } else {
                                    server.endpointUrl
                                },
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun McpServerDetailPane(
    server: McpServerEntity,
    state: McpServersUiState,
    canInvokeTool: (com.example.data.mcp.McpToolRisk) -> Boolean,
    showBackButton: Boolean,
    onBack: () -> Unit,
    onConnectOrRefresh: () -> Unit,
    onDisconnect: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onSelectTab: (McpDetailTab) -> Unit,
    onSearchQueryChange: (String) -> Unit,
    onRiskFilterChange: (com.example.data.mcp.McpToolRiskFilter) -> Unit,
    onPrefixFilterChange: (String?) -> Unit,
    onClearToolFilters: () -> Unit,
    onSelectTool: (String) -> Unit,
    onRunTool: (com.example.data.mcp.McpToolDefinition, String) -> Unit,
    onCancelRequest: () -> Unit,
    onReadResource: (String) -> Unit,
    onFetchPrompt: (String, Map<String, String>) -> Unit,
    onSaveOutput: (McpOutputPayload, Boolean) -> Unit,
    onClearLogs: () -> Unit,
    onCopiedNotice: (String) -> Unit,
    onConsumePrefill: () -> Unit = {},
    onRequestSavePreset: (com.example.data.mcp.McpToolDefinition, String) -> Unit = { _, _ -> },
    onRunPreset: (com.example.data.mcp.McpToolPreset) -> Unit = {},
    onLoadPreset: (com.example.data.mcp.McpToolPreset) -> Unit = {},
    onTogglePresetPin: (String) -> Unit = {},
    onDeletePreset: (String) -> Unit = {},
    onComposeEmail: () -> Unit = {},
    onEmailOutput: ((McpOutputPayload) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val status = state.statusFor(server)
    val isConnected = status == McpServerStatus.CONNECTED
    val statusTint = statusColor(status)

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Header card
        Surface(
            shape = RoundedCornerShape(16.dp),
            tonalElevation = 2.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        if (showBackButton) {
                            IconButton(
                                onClick = onBack,
                                modifier = Modifier.testTag("mcp_back_button"),
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = stringResource(R.string.mcp_back_cd),
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = server.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Surface(
                                    shape = MobantPillShape,
                                    color = statusTint.copy(alpha = 0.16f),
                                ) {
                                    Text(
                                        text = status.displayName,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = statusTint,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    )
                                }
                            }
                            Text(
                                text = if (McpTransportType.fromStored(server.transportType) == McpTransportType.SSH_STDIO) {
                                    "SSH stdio: ${server.stdioCommand}"
                                } else {
                                    server.endpointUrl
                                },
                                style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Row {
                        if (server.safeModeEnabled) {
                            Icon(
                                Icons.Filled.Shield,
                                contentDescription = "Safe Mode enabled",
                                tint = StatusSuccess,
                                modifier = Modifier.padding(12.dp).size(18.dp),
                            )
                        }
                        IconButton(onClick = onEdit, modifier = Modifier.testTag("mcp_edit_server_button")) {
                            Icon(Icons.Filled.Edit, contentDescription = stringResource(R.string.mcp_edit_server))
                        }
                        IconButton(onClick = onDelete, modifier = Modifier.testTag("mcp_delete_server_button")) {
                            Icon(Icons.Filled.Delete, contentDescription = stringResource(R.string.mcp_delete_server))
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        enabled = !state.isConnecting,
                        onClick = onConnectOrRefresh,
                        modifier = Modifier.testTag("mcp_connect_refresh_button"),
                    ) {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            when {
                                state.isConnecting -> "Connecting…"
                                isConnected -> stringResource(R.string.mcp_refresh)
                                else -> stringResource(R.string.mcp_connect)
                            },
                        )
                    }
                    if (isConnected) {
                        OutlinedButton(
                            onClick = onDisconnect,
                            modifier = Modifier.testTag("mcp_disconnect_button"),
                        ) {
                            Icon(Icons.Filled.LinkOff, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.mcp_disconnect))
                        }
                    }
                    if (state.selectedServerEmailTools.isNotEmpty()) {
                        OutlinedButton(
                            onClick = onComposeEmail,
                            modifier = Modifier.testTag("mcp_compose_email_button"),
                        ) {
                            Icon(Icons.Filled.Email, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.mcp_compose_email))
                        }
                    }
                }

                McpServerTelemetryStrip(
                    serverInfo = state.selectedServerInfo,
                    rateLimit = state.selectedServerRateLimit,
                )

                if (state.isConnecting || state.isRefreshing) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                state.connectionError?.let { err ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = StatusError.copy(alpha = 0.14f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = StatusError,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
            }
        }

        // Tabs
        val tabs = McpDetailTab.entries
        PrimaryTabRow(selectedTabIndex = tabs.indexOf(state.activeTab)) {
            tabs.forEach { tab ->
                val count = when (tab) {
                    McpDetailTab.TOOLS -> state.tools.size
                    McpDetailTab.RESOURCES -> state.resources.size
                    McpDetailTab.PROMPTS -> state.prompts.size
                    McpDetailTab.ACTIVITY -> state.activityLogs.size
                }
                Tab(
                    selected = state.activeTab == tab,
                    onClick = { onSelectTab(tab) },
                    text = {
                        Text(
                            text = if (count > 0) "${tab.label} ($count)" else tab.label,
                            maxLines = 1,
                        )
                    },
                    modifier = Modifier.testTag("mcp_tab_${tab.name.lowercase()}"),
                )
            }
        }

        // Tab content
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 84.dp),
        ) {
            when (state.activeTab) {
                McpDetailTab.TOOLS -> McpToolsTabPane(
                    server = server,
                    tools = state.tools,
                    filteredTools = state.filteredTools,
                    searchQuery = state.searchQuery,
                    riskFilter = state.toolRiskFilter,
                    availablePrefixes = state.availableToolPrefixes,
                    selectedPrefix = state.toolPrefixFilter,
                    selectedTool = state.selectedTool,
                    presets = state.selectedServerPresets,
                    pendingToolPrefill = state.pendingToolPrefill,
                    canInvokeTool = canInvokeTool,
                    isRunning = state.isRunningRequest,
                    activeRequestLabel = state.activeRequestLabel,
                    lastOutput = state.lastOutput,
                    onSearchQueryChange = onSearchQueryChange,
                    onRiskFilterChange = onRiskFilterChange,
                    onPrefixFilterChange = onPrefixFilterChange,
                    onClearFilters = onClearToolFilters,
                    onSelectTool = onSelectTool,
                    onRunTool = onRunTool,
                    onCancelRequest = onCancelRequest,
                    onSaveOutput = onSaveOutput,
                    onCopiedNotice = onCopiedNotice,
                    onConsumePrefill = onConsumePrefill,
                    onRequestSavePreset = onRequestSavePreset,
                    onRunPreset = onRunPreset,
                    onLoadPreset = onLoadPreset,
                    onTogglePresetPin = onTogglePresetPin,
                    onDeletePreset = onDeletePreset,
                    onEmailOutput = onEmailOutput,
                )
                McpDetailTab.RESOURCES -> McpResourcesTabPane(
                    server = server,
                    resources = state.resources,
                    selectedResourceUri = state.selectedResourceUri,
                    isRunning = state.isRunningRequest,
                    lastOutput = state.lastOutput,
                    onReadResource = onReadResource,
                    onSaveOutput = onSaveOutput,
                    onCopiedNotice = onCopiedNotice,
                )
                McpDetailTab.PROMPTS -> McpPromptsTabPane(
                    server = server,
                    prompts = state.prompts,
                    isRunning = state.isRunningRequest,
                    lastOutput = state.lastOutput,
                    onFetchPrompt = onFetchPrompt,
                    onSaveOutput = onSaveOutput,
                    onCopiedNotice = onCopiedNotice,
                )
                McpDetailTab.ACTIVITY -> McpActivityTabPane(
                    logs = state.activityLogs,
                    onClearLogs = onClearLogs,
                )
            }
        }
    }
}

@Composable
private fun statusColor(status: McpServerStatus) = when (status) {
    McpServerStatus.CONNECTED -> StatusSuccess
    McpServerStatus.AUTH_REQUIRED -> StatusWarning
    McpServerStatus.FAILED -> StatusError
    McpServerStatus.IDLE -> MaterialTheme.colorScheme.outline
}
