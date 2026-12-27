package com.example.ui.browser

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.designsystem.LocalMobantExtendedColors
import com.example.core.designsystem.MobantBreakpoints
import com.example.core.designsystem.MobantSpacing
import com.example.data.browser.BrowserUrlAndMediaUtils
import com.example.ui.viewmodel.MobantUiState
import com.example.ui.viewmodel.MobantViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BrowserMiniAppScreen(
    uiState: MobantUiState,
    viewModel: MobantViewModel,
    modifier: Modifier = Modifier,
) {
    val controller = viewModel.browserController
    val browserState by controller.state.collectAsStateWithLifecycle()
    val focusManager = LocalFocusManager.current
    val clipboard = LocalClipboardManager.current

    val projects = uiState.tutorials.projects
    val projectIds = remember(projects) { projects.map { it.id } }
    LaunchedEffect(projectIds) {
        controller.syncSelectedTutorialFallback(projectIds)
    }

    val selectedTutorialStepsCount = remember(browserState.selectedTutorialId, uiState.tutorials.allSteps) {
        val targetId = browserState.selectedTutorialId ?: return@remember 0
        uiState.tutorials.allSteps.count { it.tutorialId == targetId }
    }

    val activeTab = browserState.activeTab
    BackHandler(enabled = activeTab.canGoBack) {
        controller.triggerAction(BrowserWebAction.BACK)
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val isSplitPane = MobantBreakpoints.isSplitPane(maxWidth)
        val showNavArrows = maxWidth >= 420.dp

        Column(modifier = Modifier.fillMaxSize()) {
            BrowserAddressToolbar(
                state = browserState,
                onBack = { controller.triggerAction(BrowserWebAction.BACK) },
                onForward = { controller.triggerAction(BrowserWebAction.FORWARD) },
                onReloadOrStop = {
                    controller.triggerAction(
                        if (activeTab.isLoading) BrowserWebAction.STOP else BrowserWebAction.RELOAD,
                    )
                },
                onAddressChange = controller::onAddressBarChanged,
                onAddressFocusChange = controller::onAddressFocusChanged,
                onSubmitUrl = {
                    focusManager.clearFocus()
                    controller.submitUrl(browserState.addressBarText)
                },
                onFindMedia = { controller.triggerAction(BrowserWebAction.SCAN_MEDIA) },
                onTogglePanel = { controller.setPanelOpen(!browserState.isPanelOpen) },
                onToggleBookmark = controller::toggleBookmarkForCurrentPage,
                onToggleDesktopMode = controller::toggleDesktopMode,
                onTogglePrivacyMode = controller::togglePrivacyMode,
                onToggleQuickSnapBar = controller::toggleQuickSnapBar,
                onClearSession = controller::clearSessionCookiesAndCache,
                onOpenBookmarksTab = { controller.selectSideTab(BrowserSideTab.BOOKMARKS) },
                onOpenDownloadsTab = { controller.selectSideTab(BrowserSideTab.DOWNLOADS) },
                onOpenBookmarkDialog = controller::openBookmarkDialog,
                showNavArrows = showNavArrows,
            )

            BrowserTabStrip(
                tabs = browserState.tabs,
                activeTabId = browserState.activeTabId,
                onSelectTab = controller::selectTab,
                onCloseTab = controller::closeTab,
                onNewTab = { controller.newTab() },
            )

            AnimatedVisibility(visible = browserState.showQuickSnapBar) {
                BrowserQuickSnapBar(
                    state = browserState,
                    projects = projects,
                    stepCountForSelected = selectedTutorialStepsCount,
                    onSelectTutorial = controller::selectTutorialTarget,
                    onSnapViewport = { controller.triggerAction(BrowserWebAction.CAPTURE_VIEWPORT) },
                    onSnapAndScroll = { controller.triggerAction(BrowserWebAction.CAPTURE_AND_SCROLL) },
                    onToggleAttribution = controller::toggleSourceAttribution,
                )
            }

            BrowserCaptureFeedbackBanner(
                feedback = browserState.lastCaptureFeedback,
                onViewSlide = controller::openCapturedSlideInTutorials,
                onEditImage = controller::editCapturedSlideInImageEditor,
                onDismiss = controller::dismissCaptureFeedback,
            )

            HorizontalDivider()

            Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    key(activeTab.id) {
                        BrowserWebViewHost(
                            tab = activeTab,
                            isDesktopMode = browserState.isDesktopMode,
                            isPrivacyMode = browserState.isPrivacyMode,
                            sessionClearToken = browserState.sessionClearToken,
                            pendingUrlCommand = browserState.pendingUrlCommand,
                            pendingAction = browserState.pendingAction,
                            onUrlCommandConsumed = controller::consumePendingUrlCommand,
                            onActionConsumed = controller::consumePendingAction,
                            onTabStateUpdate = { tabId, url, title, isLoading, progress, canGoBack, canGoForward, error, clearError ->
                                controller.updateTabState(
                                    tabId = tabId,
                                    url = url,
                                    title = title,
                                    isLoading = isLoading,
                                    progress = progress,
                                    canGoBack = canGoBack,
                                    canGoForward = canGoForward,
                                    error = error,
                                    clearError = clearError,
                                )
                            },
                            onCleartextBlocked = { blockedUrl ->
                                controller.submitUrl(blockedUrl, allowCleartext = false)
                            },
                            onUnsafeSchemeBlocked = { reason ->
                                viewModel.showNotice(reason)
                            },
                            onDownloadRequested = { url, disposition, mime, ua ->
                                controller.enqueueDownload(
                                    url = url,
                                    suggestedFileName = null,
                                    contentDisposition = disposition,
                                    mimeTypeHint = mime,
                                    userAgent = ua,
                                )
                            },
                            onLinkLongPress = { url, isImage ->
                                controller.showLinkContextMenu(url = url, isImage = isImage)
                            },
                            onMediaScanResult = controller::onMediaScanResult,
                            onTileScanResult = controller::onTileScanResult,
                            onDomNodeResult = controller::onDomNodeResult,
                            onDomPickPollResult = controller::onDomPickPollResult,
                            onDomCompositionResult = controller::onDomCompositionResult,
                            onDomNodeRenderCaptured = controller::onDomNodeRenderCaptured,
                            onAutoSnapshotResult = controller.automation::onSnapshotResult,
                            onAutoAuditResult = controller.automation::onAuditResult,
                            onAutoActionJsResult = controller.automation::onAutoActionJsResult,
                            onAutoWaitCheckJsResult = controller.automation::onAutoWaitCheckJsResult,
                            onAutoSetOfMarkCaptured = controller.automation::onSetOfMarkCaptured,
                            onAutoBaselineCaptured = controller.automation::onBaselineCaptured,
                            onAutoDiffCaptured = controller.automation::onDiffCaptured,
                            onAutoOcrAuditCaptured = controller.automation::onOcrAuditCaptured,
                            onConsoleLog = controller.automation::recordConsoleMessage,
                            onNetworkLog = controller.automation::recordNetworkRequest,
                            isLiveMediaMonitorEnabled = browserState.isLiveMediaMonitorEnabled,
                            isAutoTileScanEnabled = browserState.isAutoTileScanEnabled,
                            onLiveMediaRequest = controller::onLiveMediaRequest,
                            onLiveTileRequest = controller::onLiveTileRequest,
                            onViewportCaptured = controller::onViewportCaptured,
                            modifier = Modifier.fillMaxSize().testTag("browser_webview"),
                        )
                    }

                    activeTab.lastError?.let { errorText ->
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .padding(MobantSpacing.md),
                            shape = MaterialTheme.shapes.medium,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(MobantSpacing.md),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Warning,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                )
                                Spacer(Modifier.width(MobantSpacing.sm))
                                Text(
                                    text = errorText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(onClick = { controller.triggerAction(BrowserWebAction.RELOAD) }) {
                                    Text("Retry")
                                }
                            }
                        }
                    }
                }

                if (isSplitPane && browserState.isPanelOpen) {
                    VerticalDivider()
                    val userAgent = if (browserState.isDesktopMode) BrowserUrlAndMediaUtils.DESKTOP_USER_AGENT else null
                    BrowserInspectorPanel(
                        state = browserState,
                        onSelectTab = controller::selectSideTab,
                        onClose = { controller.setPanelOpen(false) },
                        onRescanMedia = { controller.triggerAction(BrowserWebAction.SCAN_MEDIA) },
                        onToggleLiveMonitor = controller::toggleLiveMediaMonitor,
                        onToggleAutoTileScan = controller::toggleAutoTileScan,
                        onToggleTileAxisOrder = controller::toggleTiledImageAxisOrder,
                        onOpenTileComposerForGroup = controller::openTileComposerForGroup,
                        onOpenMediaTileComposer = controller::openTileComposerForSelectedMedia,
                        onOpenDomTileComposer = controller::openTileComposerForDomComposition,
                        onStitchTiledImage = { group -> controller.stitchTiledImage(group, userAgent) },
                        onCancelTileStitch = controller::cancelTileStitch,
                        onRemoveTileGroup = controller::removeTiledImageGroup,
                        onToggleDomPickMode = controller::toggleDomPickMode,
                        onAutoFindDomTileContainer = controller::autoFindDomTileContainer,
                        onSelectDomParent = controller::selectDomParent,
                        onSelectDomChild = controller::selectDomChild,
                        onRefreshDomComposition = controller::refreshDomComposition,
                        onClearDomSelection = controller::clearDomSelection,
                        onStitchDomComposition = { controller.stitchSelectedDomComposition(userAgent) },
                        onCancelDomStitch = controller::cancelDomStitch,
                        onCaptureDomNodeRender = controller::requestCaptureSelectedDomNodeRender,
                        onClearMediaList = controller::clearMediaCandidates,
                        onSetMediaFilter = controller::setMediaFilter,
                        onMediaSearchQueryChange = controller::setMediaSearchQuery,
                        onSetMediaSort = controller::setMediaSort,
                        onSetMediaSizeFilter = controller::setMediaSizeFilter,
                        onSetMediaHostFilter = controller::setMediaHostFilter,
                        onSetMediaExtensionFilter = controller::setMediaExtensionFilter,
                        onSetMediaSourceFilter = controller::setMediaSourceFilter,
                        onToggleHideStreamSegments = controller::toggleHideStreamSegments,
                        onToggleMediaSelectedOnly = controller::toggleMediaSelectedOnly,
                        onToggleMediaFiltersExpanded = controller::toggleMediaFiltersExpanded,
                        onClearMediaFilters = controller::clearMediaFilters,
                        onToggleMediaSelection = controller::toggleMediaSelection,
                        onToggleSelectAllMedia = controller::selectAllFilteredMedia,
                        onDownloadSelectedMedia = { controller.downloadSelectedMedia(userAgent) },
                        onDownloadSingleMedia = { candidate ->
                            controller.enqueueDownload(
                                url = candidate.url,
                                suggestedFileName = null,
                                contentDisposition = null,
                                mimeTypeHint = candidate.mimeHint.ifBlank { null },
                                userAgent = userAgent,
                            )
                        },
                        onProbeSingleMetadata = { candidate ->
                            controller.probeSingleMediaMetadata(candidate, userAgent)
                        },
                        onProbeBulkMetadata = {
                            controller.probeSelectedOrFilteredMetadata(userAgent)
                        },
                        onCopyText = { text, notice ->
                            clipboard.setText(AnnotatedString(text))
                            viewModel.showNotice(notice)
                        },
                        onOpenUrlInNewTab = { url -> controller.newTab(url) },
                        onOpenBookmark = { bm -> controller.submitUrl(bm.url) },
                        onDeleteBookmark = controller::deleteBookmark,
                        onAddBookmark = controller::openBookmarkDialog,
                        onCancelDownload = controller::cancelDownload,
                        onRetryDownload = { item -> controller.retryDownload(item, userAgent) },
                        onOpenDownloadArtifact = controller::openDownloadArtifact,
                        onDeleteDownload = controller::deleteDownload,
                        onClearCompletedDownloads = controller::clearCompletedDownloads,
                        onAutoRequestSnapshot = controller.automation::requestSnapshot,
                        onAutoRequestAudit = controller.automation::requestPageAudit,
                        onAutoRequestSomCapture = controller.automation::requestSetOfMarkCapture,
                        onAutoRequestCaptureBaseline = controller.automation::requestCaptureBaseline,
                        onAutoRequestDiffBaseline = controller.automation::requestDiffAgainstBaseline,
                        onAutoRequestOcrAudit = controller.automation::requestOcrAudit,
                        onAutoHighlightRef = controller.automation::highlightElement,
                        onAutoQuickAction = controller.automation::quickExecuteElement,
                        onAutoAddStep = controller.automation::addStep,
                        onAutoRemoveStep = controller.automation::removeStep,
                        onAutoClearSteps = controller.automation::clearSteps,
                        onAutoResetStepStatuses = controller.automation::resetStepStatuses,
                        onAutoRunAllSteps = controller.automation::runAllSteps,
                        onAutoRunSingleStep = { id -> controller.automation.runSingleStepById(id) },
                        onAutoStopFlow = controller.automation::stopFlow,
                        onAutoApprovePendingStep = controller.automation::approvePendingStepAndContinue,
                        onAutoCancelPendingStep = controller.automation::cancelPendingStep,
                        onAutoToggleSafeMode = controller.automation::toggleSafeMode,
                        onAutoExportTrace = controller.automation::exportTraceBundle,
                        onAutoClearLogs = controller.automation::clearLogs,
                        modifier = Modifier.width(360.dp).fillMaxHeight(),
                    )
                }
            }
        }

        if (!isSplitPane && browserState.isPanelOpen) {
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            val userAgent = if (browserState.isDesktopMode) BrowserUrlAndMediaUtils.DESKTOP_USER_AGENT else null
            ModalBottomSheet(
                onDismissRequest = { controller.setPanelOpen(false) },
                sheetState = sheetState,
            ) {
                Box(modifier = Modifier.fillMaxWidth().fillMaxHeight(0.82f)) {
                    BrowserInspectorPanel(
                        state = browserState,
                        onSelectTab = controller::selectSideTab,
                        onClose = { controller.setPanelOpen(false) },
                        onRescanMedia = { controller.triggerAction(BrowserWebAction.SCAN_MEDIA) },
                        onToggleLiveMonitor = controller::toggleLiveMediaMonitor,
                        onToggleAutoTileScan = controller::toggleAutoTileScan,
                        onToggleTileAxisOrder = controller::toggleTiledImageAxisOrder,
                        onOpenTileComposerForGroup = { group ->
                            controller.setPanelOpen(false)
                            controller.openTileComposerForGroup(group)
                        },
                        onOpenMediaTileComposer = {
                            controller.setPanelOpen(false)
                            controller.openTileComposerForSelectedMedia()
                        },
                        onOpenDomTileComposer = {
                            controller.setPanelOpen(false)
                            controller.openTileComposerForDomComposition()
                        },
                        onStitchTiledImage = { group -> controller.stitchTiledImage(group, userAgent) },
                        onCancelTileStitch = controller::cancelTileStitch,
                        onRemoveTileGroup = controller::removeTiledImageGroup,
                        onToggleDomPickMode = {
                            controller.setPanelOpen(false)
                            controller.toggleDomPickMode()
                        },
                        onAutoFindDomTileContainer = controller::autoFindDomTileContainer,
                        onSelectDomParent = controller::selectDomParent,
                        onSelectDomChild = controller::selectDomChild,
                        onRefreshDomComposition = controller::refreshDomComposition,
                        onClearDomSelection = controller::clearDomSelection,
                        onStitchDomComposition = { controller.stitchSelectedDomComposition(userAgent) },
                        onCancelDomStitch = controller::cancelDomStitch,
                        onCaptureDomNodeRender = controller::requestCaptureSelectedDomNodeRender,
                        onClearMediaList = controller::clearMediaCandidates,
                        onSetMediaFilter = controller::setMediaFilter,
                        onMediaSearchQueryChange = controller::setMediaSearchQuery,
                        onSetMediaSort = controller::setMediaSort,
                        onSetMediaSizeFilter = controller::setMediaSizeFilter,
                        onSetMediaHostFilter = controller::setMediaHostFilter,
                        onSetMediaExtensionFilter = controller::setMediaExtensionFilter,
                        onSetMediaSourceFilter = controller::setMediaSourceFilter,
                        onToggleHideStreamSegments = controller::toggleHideStreamSegments,
                        onToggleMediaSelectedOnly = controller::toggleMediaSelectedOnly,
                        onToggleMediaFiltersExpanded = controller::toggleMediaFiltersExpanded,
                        onClearMediaFilters = controller::clearMediaFilters,
                        onToggleMediaSelection = controller::toggleMediaSelection,
                        onToggleSelectAllMedia = controller::selectAllFilteredMedia,
                        onDownloadSelectedMedia = { controller.downloadSelectedMedia(userAgent) },
                        onDownloadSingleMedia = { candidate ->
                            controller.enqueueDownload(
                                url = candidate.url,
                                suggestedFileName = null,
                                contentDisposition = null,
                                mimeTypeHint = candidate.mimeHint.ifBlank { null },
                                userAgent = userAgent,
                            )
                        },
                        onProbeSingleMetadata = { candidate ->
                            controller.probeSingleMediaMetadata(candidate, userAgent)
                        },
                        onProbeBulkMetadata = {
                            controller.probeSelectedOrFilteredMetadata(userAgent)
                        },
                        onCopyText = { text, notice ->
                            clipboard.setText(AnnotatedString(text))
                            viewModel.showNotice(notice)
                        },
                        onOpenUrlInNewTab = { url ->
                            controller.setPanelOpen(false)
                            controller.newTab(url)
                        },
                        onOpenBookmark = { bm ->
                            controller.submitUrl(bm.url)
                            controller.setPanelOpen(false)
                        },
                        onDeleteBookmark = controller::deleteBookmark,
                        onAddBookmark = controller::openBookmarkDialog,
                        onCancelDownload = controller::cancelDownload,
                        onRetryDownload = { item -> controller.retryDownload(item, userAgent) },
                        onOpenDownloadArtifact = { item ->
                            controller.setPanelOpen(false)
                            controller.openDownloadArtifact(item)
                        },
                        onDeleteDownload = controller::deleteDownload,
                        onClearCompletedDownloads = controller::clearCompletedDownloads,
                        onAutoRequestSnapshot = controller.automation::requestSnapshot,
                        onAutoRequestAudit = controller.automation::requestPageAudit,
                        onAutoRequestSomCapture = controller.automation::requestSetOfMarkCapture,
                        onAutoRequestCaptureBaseline = controller.automation::requestCaptureBaseline,
                        onAutoRequestDiffBaseline = controller.automation::requestDiffAgainstBaseline,
                        onAutoRequestOcrAudit = controller.automation::requestOcrAudit,
                        onAutoHighlightRef = { refId ->
                            controller.setPanelOpen(false)
                            controller.automation.highlightElement(refId)
                        },
                        onAutoQuickAction = controller.automation::quickExecuteElement,
                        onAutoAddStep = controller.automation::addStep,
                        onAutoRemoveStep = controller.automation::removeStep,
                        onAutoClearSteps = controller.automation::clearSteps,
                        onAutoResetStepStatuses = controller.automation::resetStepStatuses,
                        onAutoRunAllSteps = controller.automation::runAllSteps,
                        onAutoRunSingleStep = { id -> controller.automation.runSingleStepById(id) },
                        onAutoStopFlow = controller.automation::stopFlow,
                        onAutoApprovePendingStep = controller.automation::approvePendingStepAndContinue,
                        onAutoCancelPendingStep = controller.automation::cancelPendingStep,
                        onAutoToggleSafeMode = controller.automation::toggleSafeMode,
                        onAutoExportTrace = controller.automation::exportTraceBundle,
                        onAutoClearLogs = controller.automation::clearLogs,
                    )
                }
            }
        }
    }

    // Cleartext HTTP confirmation dialog
    browserState.pendingCleartextUrl?.let { httpUrl ->
        val extended = LocalMobantExtendedColors.current
        AlertDialog(
            onDismissRequest = controller::dismissCleartextDialog,
            icon = { Icon(Icons.Filled.Warning, contentDescription = null, tint = extended.warning) },
            title = { Text("Open Unencrypted HTTP Link?") },
            text = {
                Text("This address uses http:// instead of https://. Only continue if you trust the network and site:\n\n$httpUrl")
            },
            confirmButton = {
                TextButton(
                    onClick = controller::confirmCleartextLoad,
                    modifier = Modifier.testTag("browser_confirm_http_button"),
                ) {
                    Text("Open Anyway")
                }
            },
            dismissButton = {
                TextButton(onClick = controller::dismissCleartextDialog) {
                    Text("Cancel")
                }
            },
        )
    }

    // Long-press link/image context dialog
    browserState.pendingLinkMenuUrl?.let { targetUrl ->
        val userAgent = if (browserState.isDesktopMode) BrowserUrlAndMediaUtils.DESKTOP_USER_AGENT else null
        AlertDialog(
            onDismissRequest = controller::dismissLinkContextMenu,
            title = { Text(if (browserState.pendingLinkIsImage) "Image Options" else "Link Options") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(MobantSpacing.xs)) {
                    Text(
                        text = targetUrl,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                    )
                    Spacer(Modifier.height(MobantSpacing.xs))
                    TextButton(
                        onClick = {
                            controller.dismissLinkContextMenu()
                            controller.enqueueDownload(
                                url = targetUrl,
                                suggestedFileName = null,
                                contentDisposition = null,
                                mimeTypeHint = if (browserState.pendingLinkIsImage) "image/*" else null,
                                userAgent = userAgent,
                            )
                            controller.setPanelOpen(true, BrowserSideTab.DOWNLOADS)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Filled.Download, contentDescription = null)
                        Spacer(Modifier.width(MobantSpacing.sm))
                        Text(if (browserState.pendingLinkIsImage) "Download Image to Workspace" else "Download Linked File")
                    }
                    TextButton(
                        onClick = {
                            controller.dismissLinkContextMenu()
                            controller.newTab(targetUrl)
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Filled.OpenInNew, contentDescription = null)
                        Spacer(Modifier.width(MobantSpacing.sm))
                        Text("Open in New Tab")
                    }
                    TextButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(targetUrl))
                            controller.dismissLinkContextMenu()
                            viewModel.showNotice("Link copied to clipboard.")
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(Icons.Filled.ContentCopy, contentDescription = null)
                        Spacer(Modifier.width(MobantSpacing.sm))
                        Text("Copy Link")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = controller::dismissLinkContextMenu) {
                    Text("Close")
                }
            },
        )
    }

    // Add Bookmark dialog
    if (browserState.showBookmarkDialog) {
        var bmTitle by remember(activeTab.url, activeTab.title) { mutableStateOf(activeTab.title) }
        var bmUrl by remember(activeTab.url) { mutableStateOf(activeTab.url) }
        var bmFolder by remember { mutableStateOf("General") }
        AlertDialog(
            onDismissRequest = controller::dismissBookmarkDialog,
            title = { Text("Save Bookmark") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(MobantSpacing.sm)) {
                    OutlinedTextField(
                        value = bmTitle,
                        onValueChange = { bmTitle = it },
                        label = { Text("Title") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("browser_bookmark_title_input"),
                    )
                    OutlinedTextField(
                        value = bmUrl,
                        onValueChange = { bmUrl = it },
                        label = { Text("URL") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("browser_bookmark_url_input"),
                    )
                    OutlinedTextField(
                        value = bmFolder,
                        onValueChange = { bmFolder = it },
                        label = { Text("Folder") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { controller.saveCustomBookmark(bmTitle, bmUrl, bmFolder) },
                    modifier = Modifier.testTag("browser_bookmark_save_button"),
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = controller::dismissBookmarkDialog) {
                    Text("Cancel")
                }
            },
        )
    }

    // Manual Tile Composer sheet
    browserState.composerSession?.let { session ->
        val userAgent = if (browserState.isDesktopMode) BrowserUrlAndMediaUtils.DESKTOP_USER_AGENT else null
        BrowserTileComposerSheet(
            session = session,
            savedPatterns = browserState.savedTilePatterns,
            stitchProgress = browserState.manualStitchProgress,
            matchProgress = browserState.referenceMatchProgress,
            onDismiss = controller::closeTileComposer,
            onCellTapped = controller::onComposerCellTapped,
            onSetGridSize = controller::setComposerGridSize,
            onSetSortMode = controller::setComposerSortMode,
            onSetFillDirection = controller::setComposerFillDirection,
            onToggleFlipH = controller::toggleComposerFlipH,
            onToggleFlipV = controller::toggleComposerFlipV,
            onToggleReverse = controller::toggleComposerReverse,
            onRotateSelectedCell = controller::rotateSelectedComposerCell,
            onToggleSelectedCellFlipH = controller::toggleSelectedComposerCellFlipH,
            onToggleSelectedCellFlipV = controller::toggleSelectedComposerCellFlipV,
            onRotateAllTiles = controller::rotateAllComposerTiles,
            onRotateOutput = controller::rotateComposerOutput,
            onSetTileSize = controller::setComposerTileSize,
            onSetGapOrOverlap = controller::setComposerGapOrOverlap,
            onResetOrder = controller::resetComposerOrder,
            onApplyPattern = controller::applyTilePatternToComposer,
            onSavePattern = controller::saveCurrentComposerPattern,
            onDeletePattern = controller::deleteSavedTilePattern,
            onPickReferenceUri = controller::importComposerReferenceFromUri,
            onClearReference = controller::clearComposerReference,
            onAutoMatchReference = { controller.autoMatchComposerToReference(userAgent) },
            onCancelAutoMatch = controller::cancelReferenceMatch,
            onStitchAndSave = { controller.stitchManualComposerSession(userAgent) },
            onCancelStitch = controller::cancelManualTileStitch,
        )
    }
}
