package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.miniapp.MiniAppHostContext
import com.example.core.miniapp.MiniAppId
import com.example.core.miniapp.MiniAppRegistry
import com.example.core.profile.ProfileFeatureGroup
import com.example.data.remote.BiometricAuthHelper
import com.example.data.remote.BiometricGateResult
import com.example.ui.profile.MiniAppStarterTopBar
import com.example.ui.remote.SendToServerDialog
import com.example.ui.remote.TofuHostKeyDialog
import com.example.ui.tutorials.TutorialSlideshowPlayer
import com.example.ui.viewmodel.MobantViewModel
import com.example.ui.viewmodel.UiMessage

@Composable
fun MobantApp(
    viewModel: MobantViewModel,
    isDarkTheme: Boolean,
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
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

    if (uiState.currentMiniApp != MiniAppId.HUB && !uiState.tutorials.isSlideshowOpen) {
        BackHandler {
            viewModel.navigateTo(MiniAppId.HUB)
        }
    }

    val showNavShell = uiState.profile.features.showNavShell
    val orderedNavModules = remember(
        uiState.profile.sortByUsage,
        uiState.profile.pinnedMiniApps,
        uiState.profile.launchCounts,
    ) {
        val hub = MiniAppRegistry.moduleFor(MiniAppId.HUB)
        val profileSettings = MiniAppRegistry.moduleFor(MiniAppId.PROFILE_SETTINGS)
        val orderedDescriptors = uiState.profile.orderedMiniApps(MiniAppRegistry.registeredMiniApps)
        val middle = orderedDescriptors.map { MiniAppRegistry.moduleFor(it.id) }
        listOf(hub) + middle + listOf(profileSettings)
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
                        featureGroup = featureGroupForMiniApp(currentScreen),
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

    Box(modifier = Modifier.fillMaxSize()) {
        if (showNavShell) {
            NavigationSuiteScaffold(
                navigationSuiteItems = {
                    orderedNavModules.forEach { module ->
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
                },
                containerColor = MaterialTheme.colorScheme.background,
                contentColor = MaterialTheme.colorScheme.onBackground,
            ) {
                hostContent()
            }
        } else {
            hostContent()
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
    }
}

private fun featureGroupForMiniApp(id: MiniAppId): ProfileFeatureGroup = when (id) {
    MiniAppId.TUTORIALS -> ProfileFeatureGroup.TUTORIALS
    MiniAppId.FILES, MiniAppId.TEXT_EDITOR, MiniAppId.REMOTE_SERVERS -> ProfileFeatureGroup.FILES
    MiniAppId.IMAGE_EDITOR -> ProfileFeatureGroup.IMAGE_EDITOR
    MiniAppId.PDF_EDITOR -> ProfileFeatureGroup.PDF_EDITOR
    MiniAppId.CAMERA -> ProfileFeatureGroup.CAMERA
    MiniAppId.UPDATES, MiniAppId.DOCS -> ProfileFeatureGroup.UPDATES_DOCS
    else -> ProfileFeatureGroup.SHELL
}
