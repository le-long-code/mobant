package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.SystemUpdate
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.core.miniapp.MiniAppId
import com.example.ui.camera.CameraMiniAppScreen
import com.example.ui.files.FileManagerMiniAppScreen
import com.example.ui.hub.GuideDocsMiniAppScreen
import com.example.ui.hub.HubMiniAppScreen
import com.example.ui.tutorials.TutorialSlideshowPlayer
import com.example.ui.tutorials.TutorialsMiniAppScreen
import com.example.ui.updater.UpdaterMiniAppScreen
import com.example.ui.viewmodel.MobantViewModel
import com.example.ui.viewmodel.UiMessage

private data class NavDestinationItem(
    val id: MiniAppId,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
)

private val TopDestinations = listOf(
    NavDestinationItem(MiniAppId.HUB, R.string.nav_hub, Icons.Filled.Dashboard, Icons.Outlined.Dashboard),
    NavDestinationItem(MiniAppId.CAMERA, R.string.nav_camera, Icons.Filled.CameraAlt, Icons.Outlined.CameraAlt),
    NavDestinationItem(MiniAppId.FILES, R.string.nav_files, Icons.Filled.Folder, Icons.Outlined.Folder),
    NavDestinationItem(MiniAppId.TUTORIALS, R.string.nav_tutorials, Icons.Filled.AutoStories, Icons.Outlined.AutoStories),
    NavDestinationItem(MiniAppId.UPDATES, R.string.nav_updates, Icons.Filled.SystemUpdate, Icons.Outlined.SystemUpdate),
    NavDestinationItem(MiniAppId.DOCS, R.string.nav_docs, Icons.Filled.MenuBook, Icons.Outlined.MenuBook),
)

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
                        if (message.targetMiniApp != null) {
                            viewModel.navigateTo(message.targetMiniApp)
                        } else if (message.targetArtifactId != null) {
                            viewModel.handoffOpenArtifactById(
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

    Box(modifier = Modifier.fillMaxSize()) {
        NavigationSuiteScaffold(
            navigationSuiteItems = {
                TopDestinations.forEach { dest ->
                    val selected = uiState.currentMiniApp == dest.id
                    item(
                        selected = selected,
                        onClick = { viewModel.navigateTo(dest.id) },
                        icon = {
                            val showBadge = dest.id == MiniAppId.UPDATES && uiState.updater.updateAvailable
                            BadgedBox(
                                badge = {
                                    if (showBadge) {
                                        Badge()
                                    }
                                },
                            ) {
                                Icon(
                                    imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                    contentDescription = stringResource(dest.labelRes),
                                )
                            }
                        },
                        label = { Text(stringResource(dest.labelRes), maxLines = 1) },
                        modifier = Modifier.testTag("nav_${dest.id.route}"),
                    )
                }
            },
            containerColor = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onBackground,
        ) {
            Scaffold(
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                contentWindowInsets = WindowInsets.safeDrawing,
                containerColor = MaterialTheme.colorScheme.background,
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                ) {
                    Crossfade(targetState = uiState.currentMiniApp, label = "miniapp_switch") { screen ->
                        when (screen) {
                            MiniAppId.HUB -> HubMiniAppScreen(
                                uiState = uiState,
                                viewModel = viewModel,
                                isDarkTheme = isDarkTheme,
                            )
                            MiniAppId.CAMERA -> CameraMiniAppScreen(
                                uiState = uiState,
                                viewModel = viewModel,
                            )
                            MiniAppId.FILES -> FileManagerMiniAppScreen(
                                uiState = uiState,
                                viewModel = viewModel,
                            )
                            MiniAppId.TUTORIALS -> TutorialsMiniAppScreen(
                                uiState = uiState,
                                viewModel = viewModel,
                            )
                            MiniAppId.UPDATES -> UpdaterMiniAppScreen(
                                uiState = uiState,
                                viewModel = viewModel,
                            )
                            MiniAppId.DOCS -> GuideDocsMiniAppScreen()
                        }
                    }
                }
            }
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
                    resolveImageFile = { relPath ->
                        viewModel.tutorialRepository.storageEngine.resolveFile(relPath)
                    },
                    onClose = viewModel::closeSlideshow,
                )
            }
        }
    }
}
