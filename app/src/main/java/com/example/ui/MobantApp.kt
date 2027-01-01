package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.core.designsystem.MobantBreakpoints
import com.example.core.designsystem.MobantLayoutClass
import com.example.core.miniapp.MiniAppHostContext
import com.example.core.miniapp.MiniAppId
import com.example.core.miniapp.MiniAppNavigationPolicy
import com.example.core.miniapp.MiniAppRegistry
import com.example.data.remote.BiometricAuthHelper
import com.example.data.remote.BiometricGateResult
import com.example.ui.hub.AllAppsSwitcherSheet
import com.example.ui.hub.CollapsibleDrawerEdgeHandle
import com.example.ui.hub.MiniAppDrawerSheetContent
import com.example.ui.profile.MiniAppStarterTopBar
import androidx.compose.runtime.CompositionLocalProvider
import com.example.core.session.LocalUserSummary
import com.example.ui.mcp.McpEmailComposerDialog
import com.example.ui.mcp.McpSafeModeConfirmDialog
import com.example.ui.mcp.McpSavePresetDialog
import com.example.ui.mcp.McpSendToToolDialog
import com.example.ui.remote.SendToServerDialog
import com.example.ui.remote.TofuHostKeyDialog
import com.example.ui.session.LocalSessionUiHost
import com.example.ui.session.PinPromptDialog
import com.example.ui.session.SessionLockOverlay
import com.example.ui.session.SessionSwitcherSheet
import com.example.ui.session.SessionUiHost
import com.example.ui.session.UsersAndWorkspacesScreen
import com.example.ui.tutorials.TutorialSlideshowPlayer
import com.example.ui.viewmodel.MobantViewModel
import com.example.ui.viewmodel.UiMessage
import kotlinx.coroutines.launch

@Composable
fun MobantApp(
    viewModel: MobantViewModel,
    isDarkTheme: Boolean,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val sessionState by viewModel.sessionState.collectAsStateWithLifecycle()
    val localUsers by viewModel.localUsers.collectAsStateWithLifecycle()
    val allWorkspaces by viewModel.allWorkspaces.collectAsStateWithLifecycle()
    val accessibleWorkspaces by viewModel.accessibleWorkspaces.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        viewModel.messages.collect { message ->
            when (message) {
                is UiMessage.Snackbar -> {
                    val result = snackbarHostState.showSnackbar(
                        message = message.text,
                        actionLabel = message.actionLabel,
                        duration = SnackbarDuration.Short,
                    )
                    if (result == SnackbarResult.ActionPerformed) {
                        when {
                            message.onAction != null -> message.onAction.invoke()
                            message.targetMiniApp != null -> viewModel.navigateTo(message.targetMiniApp)
                            message.targetArtifactId != null -> viewModel.handoffOpenArtifactById(
                                artifactId = message.targetArtifactId,
                                folderName = message.targetFolder ?: uiState.activeTargetFolder,
                            )
                        }
                    }
                }
            }
        }
    }

    val showNavShell = uiState.profile.features.showNavShell
    var showAllAppsSheet by remember { mutableStateOf(false) }
    var showSessionSwitcherSheet by remember { mutableStateOf(false) }
    var showUsersAndWorkspaces by remember { mutableStateOf(false) }
    var pendingPinSwitchUser by remember { mutableStateOf<LocalUserSummary?>(null) }
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val drawerScope = rememberCoroutineScope()

    val requestSwitchUser: (LocalUserSummary) -> Unit = { target ->
        if (target.hasPin) {
            pendingPinSwitchUser = target
        } else {
            viewModel.switchUser(target.id)
        }
    }

    val sessionUiHost = remember(sessionState) {
        SessionUiHost(
            session = sessionState,
            onOpenSwitcherSheet = { showSessionSwitcherSheet = true },
            onOpenUsersAndWorkspaces = { showUsersAndWorkspaces = true },
            onLockNow = { viewModel.lockSession() },
        )
    }

    if (drawerState.isOpen && !uiState.tutorials.isSlideshowOpen && !showUsersAndWorkspaces && !sessionState.isLocked) {
        BackHandler {
            drawerScope.launch { drawerState.close() }
        }
    } else if (uiState.currentMiniApp != MiniAppId.HUB && !uiState.tutorials.isSlideshowOpen && !showUsersAndWorkspaces && !sessionState.isLocked) {
        BackHandler {
            viewModel.navigateTo(MiniAppId.HUB)
        }
    }

    val hubModule = remember { MiniAppRegistry.moduleFor(MiniAppId.HUB) }
    val profileSettingsModule = remember { MiniAppRegistry.moduleFor(MiniAppId.PROFILE_SETTINGS) }
    val middleModules = remember(
        uiState.profile.sortByUsage,
        uiState.profile.pinnedMiniApps,
        uiState.profile.launchCounts,
    ) {
        uiState.profile.orderedMiniApps(MiniAppRegistry.registeredMiniApps)
            .map { MiniAppRegistry.moduleFor(it.id) }
    }

    val hostContent: @Composable () -> Unit = {
        Scaffold(
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background,
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                val currentScreen = uiState.currentMiniApp
                val showStarterBar = !showNavShell &&
                    currentScreen != MiniAppId.HUB &&
                    currentScreen != MiniAppId.PROFILE_SETTINGS

                if (showStarterBar) {
                    val module = MiniAppRegistry.moduleFor(currentScreen)
                    MiniAppStarterTopBar(
                        title = module.descriptor?.title ?: stringResource(module.navLabelRes),
                        profile = uiState.profile,
                        onBackHome = { viewModel.navigateTo(MiniAppId.HUB) },
                        onOpenCustomize = { group -> viewModel.openProfileSettings(group) },
                        featureGroup = module.featureGroup,
                    )
                }

                Box(modifier = Modifier.weight(1f)) {
                    val hostContext = MiniAppHostContext(
                        uiState = uiState,
                        viewModel = viewModel,
                        isDarkTheme = isDarkTheme,
                    )
                    Crossfade(targetState = currentScreen, label = "miniapp_switch") { screen ->
                        MiniAppRegistry.moduleFor(screen).Content(
                            hostContext = hostContext,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
        }
    }

    CompositionLocalProvider(LocalSessionUiHost provides sessionUiHost) {
    Box(modifier = Modifier.fillMaxSize()) {
        if (showNavShell) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val layoutClass = MobantBreakpoints.layoutClassFor(maxWidth)
                if (layoutClass != MobantLayoutClass.Compact) {
                    val hasAnyNavBadge = remember(uiState, hubModule, middleModules, profileSettingsModule) {
                        hubModule.hasBadge(uiState) ||
                            profileSettingsModule.hasBadge(uiState) ||
                            middleModules.any { it.hasBadge(uiState) }
                    }
                    ModalNavigationDrawer(
                        drawerState = drawerState,
                        gesturesEnabled = drawerState.isOpen || uiState.currentMiniApp == MiniAppId.HUB,
                        drawerContent = {
                            MiniAppDrawerSheetContent(
                                uiState = uiState,
                                isDarkTheme = isDarkTheme,
                                hubModule = hubModule,
                                middleModules = middleModules,
                                profileSettingsModule = profileSettingsModule,
                                onSelectMiniApp = { id ->
                                    drawerScope.launch { drawerState.close() }
                                    viewModel.navigateTo(id)
                                },
                                onTogglePin = { id -> viewModel.togglePinnedMiniApp(id) },
                                onOpenAllApps = {
                                    drawerScope.launch { drawerState.close() }
                                    showAllAppsSheet = true
                                },
                                onCloseDrawer = { drawerScope.launch { drawerState.close() } },
                            )
                        },
                    ) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            hostContent()
                            AnimatedVisibility(
                                visible = !drawerState.isOpen && !uiState.tutorials.isSlideshowOpen,
                                enter = fadeIn(),
                                exit = fadeOut(),
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .windowInsetsPadding(WindowInsets.safeDrawing)
                                    .padding(bottom = 16.dp),
                            ) {
                                CollapsibleDrawerEdgeHandle(
                                    hasBadge = hasAnyNavBadge,
                                    onOpenDrawer = { drawerScope.launch { drawerState.open() } },
                                )
                            }
                        }
                    }
                } else {
                    val allocation = MiniAppNavigationPolicy.allocateSlots(
                        orderedMiddleModules = middleModules,
                        layoutClass = layoutClass,
                        activeMiniApp = uiState.currentMiniApp,
                        badgeCheck = { it.hasBadge(uiState) },
                    )

                    NavigationSuiteScaffold(
                        navigationSuiteItems = {
                            // Hub anchor
                            run {
                                val selected = uiState.currentMiniApp == hubModule.id
                                item(
                                    selected = selected,
                                    onClick = { viewModel.navigateTo(hubModule.id) },
                                    icon = {
                                        val showBadge = hubModule.hasBadge(uiState)
                                        BadgedBox(
                                            badge = {
                                                if (showBadge) {
                                                    Badge()
                                                }
                                            },
                                        ) {
                                            Icon(
                                                imageVector = if (selected) hubModule.selectedIcon else hubModule.unselectedIcon,
                                                contentDescription = stringResource(hubModule.navLabelRes),
                                            )
                                        }
                                    },
                                    label = { Text(stringResource(hubModule.navLabelRes), maxLines = 1) },
                                    modifier = Modifier.testTag("nav_${hubModule.id.route}"),
                                )
                            }

                            // Pinned/top middle mini-apps capped by layout class
                            allocation.visibleMiddleModules.forEach { module ->
                                val selected = uiState.currentMiniApp == module.id
                                item(
                                    selected = selected,
                                    onClick = { viewModel.navigateTo(module.id) },
                                    icon = {
                                        val showBadge = module.hasBadge(uiState)
                                        BadgedBox(
                                            badge = {
                                                if (showBadge) {
                                                    Badge()
                                                }
                                            },
                                        ) {
                                            Icon(
                                                imageVector = if (selected) module.selectedIcon else module.unselectedIcon,
                                                contentDescription = stringResource(module.navLabelRes),
                                            )
                                        }
                                    },
                                    label = { Text(stringResource(module.navLabelRes), maxLines = 1) },
                                    modifier = Modifier.testTag("nav_${module.id.route}"),
                                )
                            }

                            // Overflow switcher trigger
                            if (allocation.overflowModules.isNotEmpty()) {
                                val selected = allocation.isActiveInOverflow
                                item(
                                    selected = selected,
                                    onClick = { showAllAppsSheet = true },
                                    icon = {
                                        BadgedBox(
                                            badge = {
                                                if (allocation.hasOverflowBadge) {
                                                    Badge()
                                                }
                                            },
                                        ) {
                                            Icon(
                                                imageVector = if (selected) Icons.Filled.Apps else Icons.Outlined.Apps,
                                                contentDescription = stringResource(R.string.nav_all_apps),
                                            )
                                        }
                                    },
                                    label = { Text(stringResource(R.string.nav_all_apps), maxLines = 1) },
                                    modifier = Modifier.testTag("nav_all_apps"),
                                )
                            }

                            // Profile / Settings anchor
                            run {
                                val selected = uiState.currentMiniApp == profileSettingsModule.id
                                item(
                                    selected = selected,
                                    onClick = { viewModel.navigateTo(profileSettingsModule.id) },
                                    icon = {
                                        val showBadge = profileSettingsModule.hasBadge(uiState)
                                        BadgedBox(
                                            badge = {
                                                if (showBadge) {
                                                    Badge()
                                                }
                                            },
                                        ) {
                                            Icon(
                                                imageVector = if (selected) {
                                                    profileSettingsModule.selectedIcon
                                                } else {
                                                    profileSettingsModule.unselectedIcon
                                                },
                                                contentDescription = stringResource(profileSettingsModule.navLabelRes),
                                            )
                                        }
                                    },
                                    label = { Text(stringResource(profileSettingsModule.navLabelRes), maxLines = 1) },
                                    modifier = Modifier.testTag("nav_${profileSettingsModule.id.route}"),
                                )
                            }
                        },
                        containerColor = MaterialTheme.colorScheme.background,
                        contentColor = MaterialTheme.colorScheme.onBackground,
                    ) {
                        hostContent()
                    }
                }
            }
        } else {
            hostContent()
        }

        if (showAllAppsSheet) {
            AllAppsSwitcherSheet(
                uiState = uiState,
                isDarkTheme = isDarkTheme,
                onSelectMiniApp = { id ->
                    showAllAppsSheet = false
                    viewModel.navigateTo(id)
                },
                onTogglePin = { id -> viewModel.togglePinnedMiniApp(id) },
                onOpenSettings = {
                    showAllAppsSheet = false
                    viewModel.navigateTo(MiniAppId.PROFILE_SETTINGS)
                },
                onDismiss = { showAllAppsSheet = false },
            )
        }

        val slideshowProject = uiState.tutorials.selectedProject
        AnimatedVisibility(
            visible = uiState.tutorials.isSlideshowOpen && slideshowProject != null,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            if (slideshowProject != null) {
                TutorialSlideshowPlayer(
                    project = slideshowProject,
                    steps = uiState.tutorials.selectedProjectSteps,
                    cacheBustToken = uiState.imageCacheBustToken,
                    resolveImageFile = { relPath ->
                        viewModel.tutorialRepository.storageEngine.resolveFile(relPath)
                    },
                    onEditStep = { step ->
                        viewModel.handoffEditTutorialStepImage(step, fromMiniApp = "Slideshow Player")
                    },
                    isDetectingSafeZones = uiState.tutorials.isDetectingSafeZones,
                    isCroppingBorders = uiState.tutorials.isCroppingBorders,
                    onUpdateStepSafeZones = { step, primary, extras ->
                        viewModel.updateTutorialStepSafeZone(step, primary, extras, filterOverlaps = false)
                    },
                    onDetectStepSafeZones = viewModel::detectSafeZoneForStep,
                    onCropStepBorders = viewModel::cropBordersForStep,
                    initialOverview3D = uiState.tutorials.openSlideshowIn3D,
                    onUpdateStepSpatial = { step, dx, dy, dz ->
                        viewModel.updateTutorialStepSpatial(step, dx, dy, dz)
                    },
                    onResetAllSpatialOffsets = {
                        viewModel.resetProjectSpatialOffsets(slideshowProject.id)
                    },
                    onClose = viewModel::closeSlideshow,
                )
            }
        }

        val context = LocalContext.current
        uiState.remoteServers.sendToServerRequest?.let { sendRequest ->
            SendToServerDialog(
                request = sendRequest,
                servers = uiState.remoteServers.servers,
                transferProgress = uiState.remoteServers.transferProgress,
                isSending = uiState.remoteServers.isSendingArtifact,
                errorMessage = uiState.remoteServers.sendError,
                onSend = { server, useHttps, remotePath, useMultipart ->
                    val controller = viewModel.remoteServersController
                    val proceed = {
                        controller.executeSendToServer(server, useHttps, remotePath, useMultipart)
                    }
                    if (uiState.remoteServers.isServerUnlocked(server)) {
                        proceed()
                    } else {
                        val activity = context as? FragmentActivity
                        if (activity == null) {
                            controller.markServerUnlocked(server.id)
                            proceed()
                        } else {
                            BiometricAuthHelper.authenticate(
                                activity = activity,
                                title = "Unlock ${server.name}",
                                subtitle = "Confirm identity before uploading ${sendRequest.fileName}",
                            ) { authResult ->
                                when (authResult) {
                                    BiometricGateResult.Success,
                                    BiometricGateResult.UnavailableFallbackAllowed -> {
                                        controller.markServerUnlocked(server.id)
                                        proceed()
                                    }
                                    is BiometricGateResult.CancelledOrFailed -> {
                                        viewModel.showNotice(authResult.message)
                                    }
                                }
                            }
                        }
                    }
                },
                onAddServerRequested = {
                    viewModel.remoteServersController.dismissSendToServerDialog()
                    viewModel.navigateTo(MiniAppId.REMOTE_SERVERS)
                },
                onDismiss = { viewModel.remoteServersController.dismissSendToServerDialog() },
            )
            uiState.remoteServers.pendingTofuPrompt?.let { prompt ->
                if (uiState.currentMiniApp != MiniAppId.REMOTE_SERVERS) {
                    TofuHostKeyDialog(
                        prompt = prompt,
                        onTrustAndPin = { viewModel.remoteServersController.acceptTofuPromptAndRetry() },
                        onCancel = { viewModel.remoteServersController.dismissTofuPrompt() },
                    )
                }
            }
        }

        uiState.mcpServers.pendingSendToMcp?.let { sendMcpRequest ->
            val mcpController = viewModel.mcpServersController
            McpSendToToolDialog(
                request = sendMcpRequest,
                servers = uiState.mcpServers.servers,
                selectedServerId = uiState.mcpServers.sendToMcpTargetServerId,
                toolsForServer = uiState.mcpServers.sendToMcpTools,
                canInvokeTool = { risk -> mcpController.repository.canInvokeTool(risk) },
                onSelectServer = { mcpController.selectSendToMcpServer(it) },
                onOpenInRunner = { srv, tool, argsJson ->
                    mcpController.openSendToMcpInRunner(srv, tool, argsJson)
                },
                onRunNow = { srv, tool, argsJson ->
                    mcpController.runSendToMcpNow(srv, tool, argsJson)
                },
                onOpenMcpApp = {
                    mcpController.dismissSendToMcp()
                    viewModel.navigateTo(MiniAppId.MCP_SERVERS)
                },
                onDismiss = { mcpController.dismissSendToMcp() },
            )
        }

        if (uiState.currentMiniApp != MiniAppId.MCP_SERVERS) {
            uiState.mcpServers.pendingSafeModeConfirm?.let { confirmReq ->
                val mcpController = viewModel.mcpServersController
                McpSafeModeConfirmDialog(
                    request = confirmReq,
                    onConfirm = {
                        viewModel.navigateTo(MiniAppId.MCP_SERVERS)
                        mcpController.confirmSafeModeInvocation()
                    },
                    onDryRun = if (confirmReq.tool.supportsDryRun) {
                        {
                            viewModel.navigateTo(MiniAppId.MCP_SERVERS)
                            mcpController.runDryRunFromSafeMode()
                        }
                    } else {
                        null
                    },
                    onCancel = { mcpController.dismissSafeModeConfirm() },
                )
            }
        }

        var emailTemplateDraft by remember {
            mutableStateOf<Triple<com.example.data.local.McpServerEntity, com.example.data.mcp.McpToolDefinition, Pair<String, String>>?>(null)
        }

        uiState.mcpServers.pendingEmailDraft?.let { emailDraft ->
            val mcpController = viewModel.mcpServersController
            McpEmailComposerDialog(
                initialDraft = emailDraft,
                servers = uiState.mcpServers.servers,
                selectedServerId = uiState.mcpServers.emailTargetServerId,
                emailToolsForServer = uiState.mcpServers.emailToolsForServer,
                canInvokeTool = { risk -> mcpController.repository.canInvokeTool(risk) },
                onSelectServer = { mcpController.selectEmailServer(it) },
                onSend = { srv, tool, argsJson ->
                    mcpController.sendEmailFromComposer(srv, tool, argsJson)
                },
                onRequestSaveTemplate = { srv, tool, suggestedTitle, argsJson ->
                    emailTemplateDraft = Triple(srv, tool, suggestedTitle to argsJson)
                },
                onOpenMcpApp = {
                    mcpController.dismissEmailComposer()
                    viewModel.navigateTo(MiniAppId.MCP_SERVERS)
                },
                onDismiss = { mcpController.dismissEmailComposer() },
            )
        }

        emailTemplateDraft?.let { (srv, tool, titleAndArgs) ->
            val (suggestedTitle, argsJson) = titleAndArgs
            McpSavePresetDialog(
                serverName = srv.name,
                toolName = tool.name,
                initialTitle = suggestedTitle,
                rawArgsJson = argsJson,
                onSave = { title, pinToHub ->
                    viewModel.mcpServersController.saveEmailTemplatePreset(srv, tool, title, argsJson, pinToHub)
                    emailTemplateDraft = null
                },
                onDismiss = { emailTemplateDraft = null },
            )
        }

        AnimatedVisibility(
            visible = showUsersAndWorkspaces && !sessionState.isLocked,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            UsersAndWorkspacesScreen(
                session = sessionState,
                localUsers = localUsers,
                allWorkspaces = allWorkspaces,
                accessibleWorkspaces = accessibleWorkspaces,
                viewModel = viewModel,
                onClose = { showUsersAndWorkspaces = false },
                onRequestSwitchUser = requestSwitchUser,
            )
        }

        if (showSessionSwitcherSheet) {
            SessionSwitcherSheet(
                session = sessionState,
                localUsers = localUsers,
                accessibleWorkspaces = accessibleWorkspaces,
                onSwitchWorkspace = { viewModel.switchWorkspace(it) },
                onRequestSwitchUser = requestSwitchUser,
                onLockNow = { viewModel.lockSession() },
                onOpenManageScreen = { showUsersAndWorkspaces = true },
                onDismiss = { showSessionSwitcherSheet = false },
            )
        }

        pendingPinSwitchUser?.let { target ->
            PinPromptDialog(
                targetUser = target,
                onSubmitPin = { pin, onError ->
                    viewModel.switchUser(target.id, pin, onError)
                },
                onDismiss = { pendingPinSwitchUser = null },
            )
        }

        val activeUserForLock = sessionState.activeUser
        if (sessionState.isLocked && activeUserForLock != null) {
            val canUseBio = remember(context) { BiometricAuthHelper.canAuthenticate(context) }
            SessionLockOverlay(
                activeUser = activeUserForLock,
                canUseBiometric = canUseBio,
                hasOtherUsers = localUsers.size > 1,
                onUnlockWithPin = { pin, onError ->
                    viewModel.unlockWithPin(pin, onError)
                },
                onBiometricUnlockRequested = {
                    val activity = context as? FragmentActivity
                    if (activity == null) {
                        viewModel.showNotice("Biometric prompt requires an active screen.")
                    } else {
                        BiometricAuthHelper.authenticate(
                            activity = activity,
                            title = "Unlock ${activeUserForLock.displayName}",
                            subtitle = "Verify identity to resume MOBANT",
                        ) { authResult ->
                            when (authResult) {
                                BiometricGateResult.Success -> viewModel.unlockViaBiometric()
                                BiometricGateResult.UnavailableFallbackAllowed -> {
                                    viewModel.showNotice("Biometrics unavailable. Enter your PIN.")
                                }
                                is BiometricGateResult.CancelledOrFailed -> {
                                    viewModel.showNotice(authResult.message)
                                }
                            }
                        }
                    }
                },
                onOpenSwitchUser = { showSessionSwitcherSheet = true },
            )
        }
    }
    }
}
