package com.example.ui.browser

import android.graphics.Bitmap
import android.net.Uri
import android.webkit.CookieManager
import com.example.capture.OcrAndRedactionEngine
import com.example.capture.PerceptualFrameHasher
import com.example.capture.PerceptualSignature
import com.example.core.camera.FrameOutputFormat
import com.example.data.browser.BrowserDomInspectorUtils
import com.example.data.browser.BrowserDownloadEngine
import com.example.data.browser.BrowserMediaCandidate
import com.example.data.browser.BrowserMediaKind
import com.example.data.browser.BrowserMediaMetadataProbe
import com.example.data.browser.BrowserMediaSizeFilter
import com.example.data.browser.BrowserMediaSort
import com.example.data.browser.BrowserMediaSource
import com.example.data.browser.BrowserTileEntry
import com.example.data.browser.BrowserTiledImageGroup
import com.example.data.browser.BrowserTiledImageUtils
import com.example.data.browser.BrowserUrlAndMediaUtils
import com.example.data.browser.DomContainerComposition
import com.example.data.browser.DomNodeSummary
import com.example.data.browser.ManualTileComposerSession
import com.example.data.browser.SavedDomRenderReference
import com.example.data.browser.TileAxisOrder
import com.example.data.browser.TileComposerMath
import com.example.data.browser.TileFillDirection
import com.example.data.browser.TilePatternPreset
import com.example.data.browser.TileSortMode
import com.example.data.browser.UrlValidationResult
import java.io.File
import com.example.data.local.BrowserDownloadEntity
import com.example.data.local.TutorialStepEntity
import com.example.data.repository.BrowserRepository
import com.example.data.repository.TutorialRepository
import com.example.ui.viewmodel.UiMessage
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * Orchestrates Browser mini-app tabs, safe URL validation, bookmarks, on-demand DOM media scanning,
 * OkHttp downloads into /imports/downloads, and 1-tap webpage screenshot captures to Tutorial slides.
 */
class BrowserController(
    private val scope: CoroutineScope,
    private val browserRepository: BrowserRepository,
    private val tutorialRepository: TutorialRepository,
    private val onOpenTutorialStep: (tutorialId: Long, stepId: Long) -> Unit,
    private val onEditTutorialStep: (TutorialStepEntity) -> Unit,
    private val onOpenDownloadedArtifact: (artifactId: Long, folderName: String, mimeType: String?) -> Unit,
    private val emitMessage: (UiMessage) -> Unit,
) {
    private val _state = MutableStateFlow(BrowserUiState())
    val state: StateFlow<BrowserUiState> = _state.asStateFlow()

    private val tabCounter = AtomicInteger(1)
    private val activeDownloadJobs = ConcurrentHashMap<Long, Job>()
    private val lastCapturedSignatureByTutorial = ConcurrentHashMap<Long, PerceptualSignature>()
    private val pendingLiveRequests = ConcurrentLinkedQueue<BrowserMediaCandidate>()
    private val seenLiveUrlsForSession = ConcurrentHashMap.newKeySet<String>()
    private val pendingLiveTiles = ConcurrentLinkedQueue<BrowserTileEntry>()
    private val seenLiveTileUrlsForSession = ConcurrentHashMap.newKeySet<String>()
    private val notifiedTileGroupIds = ConcurrentHashMap.newKeySet<String>()
    private val activeTileStitchJobs = ConcurrentHashMap<String, Job>()
    private var domPickPollJob: Job? = null
    private var activeDomStitchJob: Job? = null
    private var activeManualStitchJob: Job? = null
    private var activeReferenceMatchJob: Job? = null
    private var liveFlushJob: Job? = null
    private var tileFlushJob: Job? = null
    private var metadataProbeJob: Job? = null

    val automation = BrowserAutomationDelegate(
        scope = scope,
        state = _state,
        browserRepository = browserRepository,
        submitUrl = ::submitUrl,
        onOpenDownloadedArtifact = onOpenDownloadedArtifact,
        emitMessage = emitMessage,
    )

    init {
        scope.launch {
            browserRepository.bookmarks.collect { bookmarks ->
                _state.update { it.copy(bookmarks = bookmarks) }
            }
        }
        scope.launch {
            browserRepository.downloads.collect { downloads ->
                _state.update { it.copy(downloads = downloads) }
            }
        }
        scope.launch {
            browserRepository.tilePatternPresets.collect { patterns ->
                _state.update { it.copy(savedTilePatterns = patterns) }
            }
        }
    }

    fun syncSelectedTutorialFallback(availableTutorialIds: List<Long>) {
        _state.update { current ->
            val currentId = current.selectedTutorialId
            if (currentId != null && currentId in availableTutorialIds) {
                current
            } else {
                current.copy(selectedTutorialId = availableTutorialIds.firstOrNull())
            }
        }
    }

    fun selectTutorialTarget(tutorialId: Long?) {
        _state.update { it.copy(selectedTutorialId = tutorialId) }
    }

    fun onAddressBarChanged(text: String) {
        _state.update { it.copy(addressBarText = text) }
    }

    fun onAddressFocusChanged(focused: Boolean) {
        _state.update { current ->
            current.copy(
                isAddressFocused = focused,
                addressBarText = if (!focused) current.activeTab.url else current.addressBarText,
            )
        }
    }

    fun submitUrl(rawInput: String, allowCleartext: Boolean = false) {
        val current = _state.value
        val activeId = current.activeTabId
        val tabAllowCleartext = allowCleartext || current.activeTab.allowCleartextForTab

        when (val result = BrowserUrlAndMediaUtils.normalizeAndValidateUrl(rawInput, tabAllowCleartext)) {
            is UrlValidationResult.Valid -> {
                _state.update { state ->
                    state.copy(
                        addressBarText = result.normalizedUrl,
                        isAddressFocused = false,
                        pendingCleartextUrl = null,
                        tabs = state.tabs.map { tab ->
                            if (tab.id == activeId) {
                                tab.copy(
                                    url = result.normalizedUrl,
                                    allowCleartextForTab = tab.allowCleartextForTab || result.isCleartextHttp,
                                    lastError = null,
                                )
                            } else {
                                tab
                            }
                        },
                        pendingUrlCommand = BrowserPendingUrlCommand(tabId = activeId, url = result.normalizedUrl),
                    )
                }
            }
            is UrlValidationResult.CleartextConfirmationRequired -> {
                _state.update { it.copy(pendingCleartextUrl = result.normalizedUrl) }
            }
            is UrlValidationResult.Blocked -> {
                emitMessage(UiMessage.Snackbar(result.reason))
            }
        }
    }

    fun confirmCleartextLoad() {
        val url = _state.value.pendingCleartextUrl ?: return
        submitUrl(url, allowCleartext = true)
    }

    fun dismissCleartextDialog() {
        _state.update { it.copy(pendingCleartextUrl = null) }
    }

    fun openExternalUrlInBrowser(rawUrl: String) {
        when (val result = BrowserUrlAndMediaUtils.normalizeAndValidateUrl(rawUrl, allowCleartextHttp = false)) {
            is UrlValidationResult.Valid -> {
                val activeId = _state.value.activeTabId
                _state.update { state ->
                    state.copy(
                        addressBarText = result.normalizedUrl,
                        tabs = state.tabs.map { tab ->
                            if (tab.id == activeId) tab.copy(url = result.normalizedUrl, lastError = null) else tab
                        },
                        pendingUrlCommand = BrowserPendingUrlCommand(tabId = activeId, url = result.normalizedUrl),
                    )
                }
            }
            is UrlValidationResult.CleartextConfirmationRequired -> {
                _state.update { it.copy(pendingCleartextUrl = result.normalizedUrl) }
            }
            is UrlValidationResult.Blocked -> emitMessage(UiMessage.Snackbar(result.reason))
        }
    }

    fun consumePendingUrlCommand(nonce: Long) {
        _state.update { current ->
            if (current.pendingUrlCommand?.nonce == nonce) current.copy(pendingUrlCommand = null) else current
        }
    }

    fun triggerAction(action: BrowserWebAction) {
        val tabId = _state.value.activeTabId
        if (action == BrowserWebAction.SCAN_MEDIA) {
            _state.update {
                it.copy(
                    isScanningMedia = true,
                    isPanelOpen = true,
                    activeSideTab = BrowserSideTab.MEDIA,
                    pendingAction = BrowserPendingAction(tabId = tabId, action = action),
                )
            }
            return
        }
        if (action == BrowserWebAction.CAPTURE_VIEWPORT || action == BrowserWebAction.CAPTURE_AND_SCROLL) {
            if (_state.value.isCapturing) return
            _state.update {
                it.copy(
                    isCapturing = true,
                    pendingAction = BrowserPendingAction(tabId = tabId, action = action),
                )
            }
            return
        }
        _state.update { it.copy(pendingAction = BrowserPendingAction(tabId = tabId, action = action)) }
    }

    fun consumePendingAction(nonce: Long) {
        _state.update { current ->
            if (current.pendingAction?.nonce == nonce) current.copy(pendingAction = null) else current
        }
    }

    fun newTab(initialUrl: String = BrowserUrlAndMediaUtils.DEFAULT_HOME_URL) {
        val current = _state.value
        if (current.tabs.size >= BrowserUrlAndMediaUtils.MAX_TABS) {
            emitMessage(UiMessage.Snackbar("Max ${BrowserUrlAndMediaUtils.MAX_TABS} lightweight tabs open."))
            return
        }
        val validated = BrowserUrlAndMediaUtils.normalizeAndValidateUrl(initialUrl, allowCleartextHttp = false)
        val safeUrl = when (validated) {
            is UrlValidationResult.Valid -> validated.normalizedUrl
            else -> BrowserUrlAndMediaUtils.DEFAULT_HOME_URL
        }
        val id = "tab_${tabCounter.incrementAndGet()}"
        val tab = BrowserTabState(id = id, url = safeUrl, title = "New Tab")
        resetLiveAndProbeState()
        _state.update { state ->
            state.copy(
                tabs = state.tabs + tab,
                activeTabId = id,
                addressBarText = safeUrl,
                mediaCandidates = emptyList(),
                tiledImageGroups = emptyList(),
                tileStitchProgress = emptyMap(),
                isDomPickActive = false,
                isDomBusy = false,
                selectedDomNode = null,
                domComposition = null,
                domStitchProgress = null,
                selectedMediaUrls = emptySet(),
                mediaFilterKind = null,
                mediaSearchQuery = "",
                mediaHostFilter = null,
                mediaExtensionFilter = null,
                mediaSourceFilter = null,
                mediaSelectedOnly = false,
                isProbingMetadata = false,
                probingMediaUrls = emptySet(),
                pendingUrlCommand = BrowserPendingUrlCommand(tabId = id, url = safeUrl),
            )
        }
    }

    fun selectTab(tabId: String) {
        resetLiveAndProbeState()
        _state.update { state ->
            val tab = state.tabs.firstOrNull { it.id == tabId } ?: return@update state
            state.copy(
                activeTabId = tabId,
                addressBarText = tab.url,
                isAddressFocused = false,
                mediaCandidates = emptyList(),
                tiledImageGroups = emptyList(),
                tileStitchProgress = emptyMap(),
                isDomPickActive = false,
                isDomBusy = false,
                selectedDomNode = null,
                domComposition = null,
                domStitchProgress = null,
                selectedMediaUrls = emptySet(),
                mediaFilterKind = null,
                mediaSearchQuery = "",
                mediaHostFilter = null,
                mediaExtensionFilter = null,
                mediaSourceFilter = null,
                mediaSelectedOnly = false,
                isProbingMetadata = false,
                probingMediaUrls = emptySet(),
            )
        }
    }

    fun closeTab(tabId: String) {
        _state.update { state ->
            if (state.tabs.size <= 1) {
                val reset = BrowserTabState(id = state.activeTabId)
                return@update state.copy(
                    tabs = listOf(reset),
                    addressBarText = reset.url,
                    pendingUrlCommand = BrowserPendingUrlCommand(tabId = reset.id, url = reset.url),
                )
            }
            val remaining = state.tabs.filterNot { it.id == tabId }
            val nextActive = if (state.activeTabId == tabId) remaining.last() else remaining.first { it.id == state.activeTabId }
            state.copy(
                tabs = remaining,
                activeTabId = nextActive.id,
                addressBarText = nextActive.url,
            )
        }
    }

    fun updateTabState(
        tabId: String,
        url: String? = null,
        title: String? = null,
        isLoading: Boolean? = null,
        progress: Int? = null,
        canGoBack: Boolean? = null,
        canGoForward: Boolean? = null,
        error: String? = null,
        clearError: Boolean = false,
    ) {
        _state.update { state ->
            val updatedTabs = state.tabs.map { tab ->
                if (tab.id != tabId) return@map tab
                tab.copy(
                    url = url ?: tab.url,
                    title = title?.takeIf { it.isNotBlank() } ?: tab.title,
                    isLoading = isLoading ?: tab.isLoading,
                    progress = progress ?: tab.progress,
                    canGoBack = canGoBack ?: tab.canGoBack,
                    canGoForward = canGoForward ?: tab.canGoForward,
                    lastError = if (clearError) null else (error ?: tab.lastError),
                )
            }
            val newAddress = if (tabId == state.activeTabId && !state.isAddressFocused && url != null) {
                url
            } else {
                state.addressBarText
            }
            state.copy(tabs = updatedTabs, addressBarText = newAddress)
        }
    }

    fun toggleDesktopMode() {
        _state.update {
            val next = !it.isDesktopMode
            it.copy(
                isDesktopMode = next,
                pendingAction = BrowserPendingAction(it.activeTabId, BrowserWebAction.RELOAD),
            )
        }
    }

    fun togglePrivacyMode() {
        _state.update { current ->
            val next = !current.isPrivacyMode
            emitMessage(
                UiMessage.Snackbar(
                    if (next) "Privacy mode on: cookies & cache cleared for session." else "Privacy mode off.",
                ),
            )
            current.copy(
                isPrivacyMode = next,
                sessionClearToken = if (next) current.sessionClearToken + 1 else current.sessionClearToken,
            )
        }
    }

    fun clearSessionCookiesAndCache() {
        runCatching {
            CookieManager.getInstance().removeAllCookies(null)
            CookieManager.getInstance().flush()
        }
        _state.update {
            it.copy(
                sessionClearToken = it.sessionClearToken + 1,
                pendingAction = BrowserPendingAction(it.activeTabId, BrowserWebAction.CLEAR_SESSION),
            )
        }
        emitMessage(UiMessage.Snackbar("Cleared browser cookies and cache."))
    }

    fun toggleQuickSnapBar() = _state.update { it.copy(showQuickSnapBar = !it.showQuickSnapBar) }
    fun toggleSourceAttribution() = _state.update { it.copy(appendSourceAttribution = !it.appendSourceAttribution) }
    fun toggleSkipDuplicates() = _state.update { it.copy(skipDuplicateScreenshots = !it.skipDuplicateScreenshots) }
    fun toggleCheckSensitiveText() = _state.update { it.copy(checkSensitiveTextOnCapture = !it.checkSensitiveTextOnCapture) }

    fun setPanelOpen(open: Boolean, tab: BrowserSideTab? = null) {
        _state.update { current ->
            current.copy(
                isPanelOpen = open,
                activeSideTab = tab ?: current.activeSideTab,
            )
        }
    }

    fun selectSideTab(tab: BrowserSideTab) {
        _state.update { it.copy(activeSideTab = tab, isPanelOpen = true) }
    }

    // --- Bookmarks ---

    fun toggleBookmarkForCurrentPage() {
        val tab = _state.value.activeTab
        if (!BrowserUrlAndMediaUtils.isSafeWebScheme(tab.url)) {
            emitMessage(UiMessage.Snackbar("Only http/https pages can be bookmarked."))
            return
        }
        scope.launch {
            val added = browserRepository.toggleBookmark(tab.url, tab.title)
            emitMessage(UiMessage.Snackbar(if (added) "Bookmark saved." else "Bookmark removed."))
        }
    }

    fun openBookmarkDialog() = _state.update { it.copy(showBookmarkDialog = true) }
    fun dismissBookmarkDialog() = _state.update { it.copy(showBookmarkDialog = false) }

    fun saveCustomBookmark(title: String, url: String, folder: String) {
        when (val result = BrowserUrlAndMediaUtils.normalizeAndValidateUrl(url, allowCleartextHttp = true)) {
            is UrlValidationResult.Valid -> {
                scope.launch {
                    browserRepository.saveBookmark(result.normalizedUrl, title, folder)
                    _state.update { it.copy(showBookmarkDialog = false) }
                    emitMessage(UiMessage.Snackbar("Bookmark saved."))
                }
            }
            is UrlValidationResult.CleartextConfirmationRequired -> {
                scope.launch {
                    browserRepository.saveBookmark(result.normalizedUrl, title, folder)
                    _state.update { it.copy(showBookmarkDialog = false) }
                    emitMessage(UiMessage.Snackbar("Bookmark saved."))
                }
            }
            is UrlValidationResult.Blocked -> emitMessage(UiMessage.Snackbar(result.reason))
        }
    }

    fun deleteBookmark(id: Long) {
        scope.launch { browserRepository.deleteBookmark(id) }
    }

    // --- Media Scan & Downloads ---

    private fun resetLiveAndProbeState() {
        pendingLiveRequests.clear()
        seenLiveUrlsForSession.clear()
        pendingLiveTiles.clear()
        seenLiveTileUrlsForSession.clear()
        notifiedTileGroupIds.clear()
        activeTileStitchJobs.values.forEach { it.cancel() }
        activeTileStitchJobs.clear()
        domPickPollJob?.cancel()
        domPickPollJob = null
        activeDomStitchJob?.cancel()
        activeDomStitchJob = null
        activeManualStitchJob?.cancel()
        activeManualStitchJob = null
        activeReferenceMatchJob?.cancel()
        activeReferenceMatchJob = null
        liveFlushJob?.cancel()
        liveFlushJob = null
        tileFlushJob?.cancel()
        tileFlushJob = null
        metadataProbeJob?.cancel()
        metadataProbeJob = null
        automation.resetOnTabSwitch()
    }

    // --- DOM Inspector & Tile Container Extractor ---

    fun toggleDomPickMode() {
        val nextActive = !_state.value.isDomPickActive
        val tabId = _state.value.activeTabId
        domPickPollJob?.cancel()
        domPickPollJob = null
        if (nextActive) {
            _state.update {
                it.copy(
                    isDomPickActive = true,
                    pendingAction = BrowserPendingAction(tabId = tabId, action = BrowserWebAction.DOM_PICK_ENABLE),
                )
            }
            emitMessage(UiMessage.Snackbar("Tap any tile or element on the page to inspect it."))
            domPickPollJob = scope.launch {
                while (true) {
                    delay(320L)
                    if (!_state.value.isDomPickActive) break
                    _state.update {
                        if (it.pendingAction == null) {
                            it.copy(pendingAction = BrowserPendingAction(tabId = it.activeTabId, action = BrowserWebAction.DOM_PICK_POLL))
                        } else {
                            it
                        }
                    }
                }
            }
        } else {
            _state.update {
                it.copy(
                    isDomPickActive = false,
                    pendingAction = BrowserPendingAction(tabId = tabId, action = BrowserWebAction.DOM_CLEAR_OVERLAY),
                )
            }
        }
    }

    fun onDomPickPollResult(rawResult: String) {
        val unwrapped = BrowserUrlAndMediaUtils.unwrapEvaluateJsString(rawResult) ?: return
        if (unwrapped == "WAITING" || unwrapped == "null" || unwrapped.isBlank()) return
        domPickPollJob?.cancel()
        domPickPollJob = null
        val node = BrowserDomInspectorUtils.parseDomNodeJson(rawResult)
        if (node != null) {
            _state.update {
                it.copy(
                    isDomPickActive = false,
                    selectedDomNode = node,
                    isPanelOpen = true,
                    activeSideTab = BrowserSideTab.DOM,
                    pendingAction = BrowserPendingAction(tabId = it.activeTabId, action = BrowserWebAction.DOM_EXTRACT_TILES),
                )
            }
        } else {
            _state.update { it.copy(isDomPickActive = false) }
        }
    }

    fun selectDomParent() {
        val tabId = _state.value.activeTabId
        _state.update {
            it.copy(
                isDomBusy = true,
                pendingAction = BrowserPendingAction(tabId = tabId, action = BrowserWebAction.DOM_SELECT_PARENT),
            )
        }
    }

    fun selectDomChild(index: Int) {
        val tabId = _state.value.activeTabId
        _state.update {
            it.copy(
                isDomBusy = true,
                pendingAction = BrowserPendingAction(
                    tabId = tabId,
                    action = BrowserWebAction.DOM_SELECT_CHILD,
                    indexArg = index,
                ),
            )
        }
    }

    fun autoFindDomTileContainer() {
        domPickPollJob?.cancel()
        domPickPollJob = null
        val tabId = _state.value.activeTabId
        _state.update {
            it.copy(
                isDomPickActive = false,
                isDomBusy = true,
                isPanelOpen = true,
                activeSideTab = BrowserSideTab.DOM,
                pendingAction = BrowserPendingAction(tabId = tabId, action = BrowserWebAction.DOM_AUTO_FIND_CONTAINER),
            )
        }
    }

    fun refreshDomComposition() {
        val tabId = _state.value.activeTabId
        _state.update {
            it.copy(
                isDomBusy = true,
                pendingAction = BrowserPendingAction(tabId = tabId, action = BrowserWebAction.DOM_EXTRACT_TILES),
            )
        }
    }

    fun clearDomSelection() {
        domPickPollJob?.cancel()
        domPickPollJob = null
        activeDomStitchJob?.cancel()
        activeDomStitchJob = null
        val tabId = _state.value.activeTabId
        _state.update {
            it.copy(
                isDomPickActive = false,
                isDomBusy = false,
                selectedDomNode = null,
                domComposition = null,
                domStitchProgress = null,
                pendingAction = BrowserPendingAction(tabId = tabId, action = BrowserWebAction.DOM_CLEAR_OVERLAY),
            )
        }
    }

    fun onDomNodeResult(rawResult: String) {
        val node = BrowserDomInspectorUtils.parseDomNodeJson(rawResult)
        if (node == null) {
            _state.update { it.copy(isDomBusy = false) }
            emitMessage(UiMessage.Snackbar("No multi-tile container found on this page yet."))
            return
        }
        _state.update {
            it.copy(
                selectedDomNode = node,
                isDomBusy = false,
                pendingAction = BrowserPendingAction(tabId = it.activeTabId, action = BrowserWebAction.DOM_EXTRACT_TILES),
            )
        }
    }

    fun onDomCompositionResult(rawResult: String) {
        val comp = BrowserDomInspectorUtils.parseDomCompositionJson(rawResult)
        _state.update {
            it.copy(
                domComposition = comp,
                isDomBusy = false,
            )
        }
    }

    fun cancelDomStitch() {
        activeDomStitchJob?.cancel()
    }

    fun stitchSelectedDomComposition(userAgent: String?) {
        val comp = _state.value.domComposition ?: return
        if (activeDomStitchJob?.isActive == true) {
            emitMessage(UiMessage.Snackbar("Already recomposing DOM tiles…"))
            return
        }
        val activeTab = _state.value.activeTab
        val cookieHeader = if (_state.value.isPrivacyMode) {
            null
        } else {
            runCatching { CookieManager.getInstance().getCookie(comp.representativeTileUrl) }.getOrNull()
        }
        val suggested = BrowserDomInspectorUtils.buildOutputFileName(
            composition = comp,
            widthPx = comp.estimatedFullWidthPx,
            heightPx = comp.estimatedFullHeightPx,
        )
        val job = scope.launch {
            val pending = browserRepository.createPendingDomDownload(
                fileName = suggested,
                mimeType = "image/jpeg",
                sourceUrl = activeTab.url,
                sourcePageUrl = activeTab.url,
            )
            activeDownloadJobs[pending.id] = currentCoroutineContext()[Job]!!
            try {
                val outcome = browserRepository.stitchDomComposition(
                    downloadId = pending.id,
                    composition = comp,
                    cookieHeader = cookieHeader,
                    userAgent = userAgent,
                    sourcePageUrl = activeTab.url,
                    onProgress = { progress ->
                        _state.update { it.copy(domStitchProgress = progress) }
                    },
                )
                if (outcome.status == BrowserDownloadEngine.STATUS_COMPLETED && outcome.artifactId != null) {
                    val scaleNote = if (outcome.wasScaled) " (auto-scaled)" else ""
                    emitMessage(
                        UiMessage.Snackbar(
                            text = "Saved DOM image ${outcome.widthPx}×${outcome.heightPx} (${outcome.stitchedTiles}/${outcome.totalTiles} tiles)$scaleNote",
                            actionLabel = "Open",
                            onAction = {
                                onOpenDownloadedArtifact(
                                    outcome.artifactId,
                                    BrowserUrlAndMediaUtils.DOWNLOAD_FOLDER_NAME,
                                    outcome.mimeType,
                                )
                            },
                        ),
                    )
                } else if (outcome.status == BrowserDownloadEngine.STATUS_FAILED) {
                    emitMessage(UiMessage.Snackbar("DOM recompose failed: ${outcome.errorMessage}"))
                }
            } catch (_: CancellationException) {
                emitMessage(UiMessage.Snackbar("DOM tile recomposition cancelled."))
            } finally {
                activeDownloadJobs.remove(pending.id)
                activeDomStitchJob = null
                _state.update { it.copy(domStitchProgress = null) }
            }
        }
        activeDomStitchJob = job
    }

    fun requestCaptureSelectedDomNodeRender() {
        val node = _state.value.selectedDomNode ?: return
        val tabId = _state.value.activeTabId
        _state.update {
            it.copy(
                isDomBusy = true,
                pendingAction = BrowserPendingAction(tabId = tabId, action = BrowserWebAction.DOM_CAPTURE_NODE_RENDER),
            )
        }
        emitMessage(UiMessage.Snackbar("Capturing rendered <${node.tagName}> region…"))
    }

    fun onDomNodeRenderCaptured(bitmap: Bitmap?, pageUrl: String) {
        val nodeLabel = _state.value.selectedDomNode?.displayTitle ?: "dom_node"
        if (bitmap == null) {
            _state.update { it.copy(isDomBusy = false) }
            emitMessage(UiMessage.Snackbar("Could not capture DOM node render (node may be off-screen)."))
            return
        }
        scope.launch {
            try {
                val pending = browserRepository.createPendingDomDownload(
                    fileName = "${nodeLabel.replace(Regex("[^A-Za-z0-9._-]+"), "_")}_${bitmap.width}x${bitmap.height}.png",
                    mimeType = "image/png",
                    sourceUrl = pageUrl,
                    sourcePageUrl = pageUrl,
                )
                val outcome = browserRepository.saveDomNodeRender(
                    downloadId = pending.id,
                    bitmap = bitmap,
                    nodeLabel = nodeLabel,
                    sourcePageUrl = pageUrl,
                )
                if (outcome.status == BrowserDownloadEngine.STATUS_COMPLETED && outcome.artifactId != null) {
                    val refFile = browserRepository.resolveSafeWorkspaceFile(outcome.relativePath)
                    if (refFile != null) {
                        val refInfo = SavedDomRenderReference(
                            absolutePath = refFile.absolutePath,
                            relativePath = outcome.relativePath,
                            fileName = outcome.fileName,
                            widthPx = outcome.widthPx,
                            heightPx = outcome.heightPx,
                            sourcePageUrl = pageUrl,
                        )
                        _state.update { it.copy(lastSavedDomRender = refInfo) }
                    }
                    emitMessage(
                        UiMessage.Snackbar(
                            text = "Saved node render ${outcome.widthPx}×${outcome.heightPx}",
                            actionLabel = "Open",
                            onAction = {
                                onOpenDownloadedArtifact(
                                    outcome.artifactId,
                                    BrowserUrlAndMediaUtils.DOWNLOAD_FOLDER_NAME,
                                    outcome.mimeType,
                                )
                            },
                        ),
                    )
                } else {
                    emitMessage(UiMessage.Snackbar("Failed to save node render: ${outcome.errorMessage}"))
                }
            } finally {
                if (!bitmap.isRecycled) bitmap.recycle()
                _state.update { it.copy(isDomBusy = false) }
            }
        }
    }

    // --- Manual Tile Composer & Saved Pattern Presets ---

    private fun attachLatestDomRenderIfAvailable(session: ManualTileComposerSession): ManualTileComposerSession {
        val saved = _state.value.lastSavedDomRender ?: return session
        val file = File(saved.absolutePath)
        if (!file.exists() || !file.isFile) return session
        return session.copy(
            referenceImagePath = file.absolutePath,
            referenceImageLabel = saved.fileName,
            referenceWidthPx = saved.widthPx,
            referenceHeightPx = saved.heightPx,
        )
    }

    fun openTileComposerForGroup(group: BrowserTiledImageGroup) {
        val session = attachLatestDomRenderIfAvailable(
            TileComposerMath.fromTiledImageGroup(group, _state.value.activeTab.url),
        )
        _state.update { it.copy(composerSession = session, manualStitchProgress = null, referenceMatchProgress = null) }
    }

    fun openTileComposerForDomComposition() {
        val comp = _state.value.domComposition ?: return
        val session = attachLatestDomRenderIfAvailable(
            TileComposerMath.fromDomComposition(comp, _state.value.activeTab.url),
        )
        _state.update { it.copy(composerSession = session, manualStitchProgress = null, referenceMatchProgress = null) }
    }

    fun openTileComposerForSelectedMedia() {
        val current = _state.value
        val selected = current.mediaCandidates.filter { it.url in current.selectedMediaUrls && it.kind == BrowserMediaKind.IMAGE }
        if (selected.size < 2) {
            emitMessage(UiMessage.Snackbar("Select at least 2 images to compose a tile grid."))
            return
        }
        val session = attachLatestDomRenderIfAvailable(
            TileComposerMath.fromMediaCandidates(selected, current.activeTab.url),
        )
        _state.update { it.copy(composerSession = session, manualStitchProgress = null, referenceMatchProgress = null) }
    }

    fun closeTileComposer() {
        activeManualStitchJob?.cancel()
        activeManualStitchJob = null
        activeReferenceMatchJob?.cancel()
        activeReferenceMatchJob = null
        _state.update {
            it.copy(
                composerSession = null,
                manualStitchProgress = null,
                referenceMatchProgress = null,
            )
        }
    }

    fun importComposerReferenceFromUri(uri: Uri) {
        val pageUrl = _state.value.activeTab.url
        scope.launch {
            val imported = browserRepository.importReferenceImageFromUri(uri, pageUrl)
            if (imported == null) {
                emitMessage(UiMessage.Snackbar("Could not load the selected reference image."))
                return@launch
            }
            _state.update { state ->
                state.copy(
                    lastSavedDomRender = imported,
                    composerSession = state.composerSession?.copy(
                        referenceImagePath = imported.absolutePath,
                        referenceImageLabel = imported.fileName,
                        referenceWidthPx = imported.widthPx,
                        referenceHeightPx = imported.heightPx,
                        lastMatchConfidence = null,
                    ),
                )
            }
        }
    }

    fun clearComposerReference() {
        activeReferenceMatchJob?.cancel()
        activeReferenceMatchJob = null
        _state.update { state ->
            state.copy(
                referenceMatchProgress = null,
                composerSession = state.composerSession?.copy(
                    referenceImagePath = null,
                    referenceImageLabel = null,
                    referenceWidthPx = 0,
                    referenceHeightPx = 0,
                    lastMatchConfidence = null,
                ),
            )
        }
    }

    fun cancelReferenceMatch() {
        activeReferenceMatchJob?.cancel()
    }

    fun autoMatchComposerToReference(userAgent: String?) {
        val session = _state.value.composerSession ?: return
        if (activeReferenceMatchJob?.isActive == true || activeManualStitchJob?.isActive == true) return
        val refPath = session.referenceImagePath
        val refFile = refPath?.let { File(it) }
        if (refFile == null || !refFile.exists() || !refFile.isFile) {
            emitMessage(UiMessage.Snackbar("Save a DOM render or pick a reference image first."))
            return
        }
        val firstUrl = session.sourceTiles.firstOrNull()?.url.orEmpty()
        val cookieHeader = if (_state.value.isPrivacyMode || firstUrl.isBlank()) {
            null
        } else {
            runCatching { CookieManager.getInstance().getCookie(firstUrl) }.getOrNull()
        }
        val job = scope.launch {
            try {
                val result = browserRepository.matchComposerToReference(
                    session = session,
                    referenceFile = refFile,
                    cookieHeader = cookieHeader,
                    userAgent = userAgent,
                    onProgress = { progress ->
                        _state.update { it.copy(referenceMatchProgress = progress) }
                    },
                )
                val assignment = result.assignment
                if (assignment == null || assignment.matchedCells == 0) {
                    emitMessage(UiMessage.Snackbar(result.errorMessage.ifBlank { "No matching tiles found." }))
                } else {
                    val pct = (assignment.averageConfidence * 100f).toInt().coerceIn(0, 100)
                    _state.update { state ->
                        val current = state.composerSession ?: return@update state
                        if (current.sessionId != session.sessionId) return@update state
                        val totalCells = current.gridCols * current.gridRows
                        if (assignment.cellToTileIndex.size != totalCells) return@update state
                        state.copy(
                            composerSession = current.copy(
                                cellToTileIndex = assignment.cellToTileIndex,
                                cellRotationDeg = assignment.cellRotationDeg,
                                cellFlipH = assignment.cellFlipH,
                                cellFlipV = List(totalCells) { false },
                                globalTileRotationDeg = 0,
                                outputRotationDeg = 0,
                                sortMode = TileSortMode.CUSTOM_ORDER,
                                selectedCellIndex = null,
                                activePatternId = null,
                                activePatternName = null,
                                lastMatchConfidence = assignment.averageConfidence,
                            ),
                        )
                    }
                    emitMessage(UiMessage.Snackbar("Auto-matched ${assignment.matchedCells} tile(s) to render ($pct% confidence)."))
                }
            } catch (_: CancellationException) {
                emitMessage(UiMessage.Snackbar("Auto-match cancelled."))
            } finally {
                activeReferenceMatchJob = null
                _state.update { it.copy(referenceMatchProgress = null) }
            }
        }
        activeReferenceMatchJob = job
    }

    fun onComposerCellTapped(cellIndex: Int) {
        _state.update { state ->
            val session = state.composerSession ?: return@update state
            val selected = session.selectedCellIndex
            val updated = if (selected == null) {
                session.copy(selectedCellIndex = cellIndex)
            } else {
                TileComposerMath.swapCells(session, selected, cellIndex)
            }
            state.copy(composerSession = updated)
        }
    }

    fun setComposerGridSize(cols: Int, rows: Int) {
        _state.update { state ->
            val session = state.composerSession ?: return@update state
            state.copy(
                composerSession = TileComposerMath.recomputeCells(
                    session.copy(
                        gridCols = cols.coerceIn(TileComposerMath.MIN_GRID_SIDE, TileComposerMath.MAX_GRID_SIDE),
                        gridRows = rows.coerceIn(TileComposerMath.MIN_GRID_SIDE, TileComposerMath.MAX_GRID_SIDE),
                        sortMode = if (session.sortMode == TileSortMode.CUSTOM_ORDER) TileSortMode.COORDS_ROW_COL else session.sortMode,
                        activePatternId = null,
                        activePatternName = null,
                    ),
                ),
            )
        }
    }

    fun setComposerSortMode(sortMode: TileSortMode) {
        _state.update { state ->
            val session = state.composerSession ?: return@update state
            state.copy(
                composerSession = TileComposerMath.recomputeCells(
                    session.copy(sortMode = sortMode, activePatternId = null, activePatternName = null),
                ),
            )
        }
    }

    fun setComposerFillDirection(direction: TileFillDirection) {
        _state.update { state ->
            val session = state.composerSession ?: return@update state
            val nextSort = if (session.sortMode == TileSortMode.CUSTOM_ORDER) TileSortMode.COORDS_ROW_COL else session.sortMode
            state.copy(
                composerSession = TileComposerMath.recomputeCells(
                    session.copy(
                        sortMode = nextSort,
                        fillDirection = direction,
                        activePatternId = null,
                        activePatternName = null,
                    ),
                ),
            )
        }
    }

    fun toggleComposerFlipH() {
        _state.update { state ->
            val session = state.composerSession ?: return@update state
            val nextSort = if (session.sortMode == TileSortMode.CUSTOM_ORDER) TileSortMode.COORDS_ROW_COL else session.sortMode
            state.copy(
                composerSession = TileComposerMath.recomputeCells(
                    session.copy(
                        sortMode = nextSort,
                        flipHorizontal = !session.flipHorizontal,
                        activePatternId = null,
                        activePatternName = null,
                    ),
                ),
            )
        }
    }

    fun toggleComposerFlipV() {
        _state.update { state ->
            val session = state.composerSession ?: return@update state
            val nextSort = if (session.sortMode == TileSortMode.CUSTOM_ORDER) TileSortMode.COORDS_ROW_COL else session.sortMode
            state.copy(
                composerSession = TileComposerMath.recomputeCells(
                    session.copy(
                        sortMode = nextSort,
                        flipVertical = !session.flipVertical,
                        activePatternId = null,
                        activePatternName = null,
                    ),
                ),
            )
        }
    }

    fun toggleComposerReverse() {
        _state.update { state ->
            val session = state.composerSession ?: return@update state
            val nextSort = if (session.sortMode == TileSortMode.CUSTOM_ORDER) TileSortMode.COORDS_ROW_COL else session.sortMode
            state.copy(
                composerSession = TileComposerMath.recomputeCells(
                    session.copy(
                        sortMode = nextSort,
                        reverseSequence = !session.reverseSequence,
                        activePatternId = null,
                        activePatternName = null,
                    ),
                ),
            )
        }
    }

    fun setComposerTileSize(widthPx: Int, heightPx: Int) {
        _state.update { state ->
            val session = state.composerSession ?: return@update state
            state.copy(
                composerSession = session.copy(
                    tileWidthPx = widthPx.coerceIn(16, 4096),
                    tileHeightPx = heightPx.coerceIn(16, 4096),
                ),
            )
        }
    }

    fun setComposerGapOrOverlap(gapPx: Int) {
        _state.update { state ->
            val session = state.composerSession ?: return@update state
            state.copy(composerSession = session.copy(gapOrOverlapPx = gapPx.coerceIn(-100, 100)))
        }
    }

    fun rotateSelectedComposerCell(deltaDeg: Int = 90) {
        _state.update { state ->
            val session = state.composerSession ?: return@update state
            val selected = session.selectedCellIndex ?: return@update state
            state.copy(composerSession = TileComposerMath.rotateCell(session, selected, deltaDeg))
        }
    }

    fun toggleSelectedComposerCellFlipH() {
        _state.update { state ->
            val session = state.composerSession ?: return@update state
            val selected = session.selectedCellIndex ?: return@update state
            state.copy(composerSession = TileComposerMath.toggleCellFlipH(session, selected))
        }
    }

    fun toggleSelectedComposerCellFlipV() {
        _state.update { state ->
            val session = state.composerSession ?: return@update state
            val selected = session.selectedCellIndex ?: return@update state
            state.copy(composerSession = TileComposerMath.toggleCellFlipV(session, selected))
        }
    }

    fun rotateAllComposerTiles(deltaDeg: Int = 90) {
        _state.update { state ->
            val session = state.composerSession ?: return@update state
            state.copy(composerSession = TileComposerMath.rotateAllTiles(session, deltaDeg))
        }
    }

    fun rotateComposerOutput(deltaDeg: Int = 90) {
        _state.update { state ->
            val session = state.composerSession ?: return@update state
            state.copy(composerSession = TileComposerMath.rotateOutput(session, deltaDeg))
        }
    }

    fun resetComposerOrder() {
        _state.update { state ->
            val session = state.composerSession ?: return@update state
            state.copy(
                composerSession = TileComposerMath.recomputeCells(
                    session.copy(
                        sortMode = TileSortMode.DOM_ORDER,
                        fillDirection = TileFillDirection.ROW_MAJOR,
                        flipHorizontal = false,
                        flipVertical = false,
                        reverseSequence = false,
                        gapOrOverlapPx = 0,
                        globalTileRotationDeg = 0,
                        outputRotationDeg = 0,
                        cellRotationDeg = emptyList(),
                        cellFlipH = emptyList(),
                        cellFlipV = emptyList(),
                        activePatternId = null,
                        activePatternName = null,
                    ),
                ),
            )
        }
    }

    fun applyTilePatternToComposer(pattern: TilePatternPreset) {
        _state.update { state ->
            val session = state.composerSession ?: return@update state
            state.copy(composerSession = TileComposerMath.applyPattern(session, pattern))
        }
        emitMessage(UiMessage.Snackbar("Applied pattern \"${pattern.name}\""))
    }

    fun saveCurrentComposerPattern(name: String, hostHint: String, saveExactSlotOrder: Boolean) {
        val session = _state.value.composerSession ?: return
        val preset = TileComposerMath.buildPatternFromSession(
            session = session,
            name = name,
            hostHint = hostHint,
            saveExactSlotOrder = saveExactSlotOrder,
        )
        scope.launch {
            browserRepository.saveTilePatternPreset(preset)
            _state.update { state ->
                state.copy(
                    composerSession = state.composerSession?.copy(
                        activePatternId = preset.id,
                        activePatternName = preset.name,
                    ),
                )
            }
            emitMessage(UiMessage.Snackbar("Saved tile pattern \"${preset.name}\""))
        }
    }

    fun deleteSavedTilePattern(patternId: String) {
        scope.launch {
            browserRepository.deleteTilePatternPreset(patternId)
            _state.update { state ->
                val session = state.composerSession
                if (session?.activePatternId == patternId) {
                    state.copy(composerSession = session.copy(activePatternId = null, activePatternName = null))
                } else {
                    state
                }
            }
            emitMessage(UiMessage.Snackbar("Deleted saved pattern."))
        }
    }

    fun cancelManualTileStitch() {
        activeManualStitchJob?.cancel()
    }

    fun stitchManualComposerSession(userAgent: String?) {
        val session = _state.value.composerSession ?: return
        if (activeManualStitchJob?.isActive == true) return
        val firstUrl = session.resolveCellUrls().firstOrNull { !it.isNullOrBlank() }.orEmpty()
        val cookieHeader = if (_state.value.isPrivacyMode || firstUrl.isBlank()) {
            null
        } else {
            runCatching { CookieManager.getInstance().getCookie(firstUrl) }.getOrNull()
        }
        val job = scope.launch {
            val pending = browserRepository.createPendingDomDownload(
                fileName = session.toOutputFileName(),
                mimeType = "image/jpeg",
                sourceUrl = session.sourcePageUrl,
                sourcePageUrl = session.sourcePageUrl,
            )
            activeDownloadJobs[pending.id] = currentCoroutineContext()[Job]!!
            try {
                val outcome = browserRepository.stitchManualComposition(
                    downloadId = pending.id,
                    session = session,
                    cookieHeader = cookieHeader,
                    userAgent = userAgent,
                    onProgress = { progress ->
                        _state.update { it.copy(manualStitchProgress = progress) }
                    },
                )
                if (outcome.status == BrowserDownloadEngine.STATUS_COMPLETED && outcome.artifactId != null) {
                    val scaleNote = if (outcome.wasScaled) " (auto-scaled)" else ""
                    emitMessage(
                        UiMessage.Snackbar(
                            text = "Saved composed ${outcome.widthPx}×${outcome.heightPx} (${outcome.stitchedTiles} tiles)$scaleNote",
                            actionLabel = "Open",
                            onAction = {
                                onOpenDownloadedArtifact(
                                    outcome.artifactId,
                                    BrowserUrlAndMediaUtils.DOWNLOAD_FOLDER_NAME,
                                    outcome.mimeType,
                                )
                            },
                        ),
                    )
                    _state.update { it.copy(composerSession = null, manualStitchProgress = null) }
                } else if (outcome.status == BrowserDownloadEngine.STATUS_FAILED) {
                    emitMessage(UiMessage.Snackbar("Composition stitch failed: ${outcome.errorMessage}"))
                }
            } catch (_: CancellationException) {
                emitMessage(UiMessage.Snackbar("Manual tile stitching cancelled."))
            } finally {
                activeDownloadJobs.remove(pending.id)
                activeManualStitchJob = null
                _state.update { it.copy(manualStitchProgress = null) }
            }
        }
        activeManualStitchJob = job
    }

    fun toggleAutoTileScan() {
        val nextEnabled = !_state.value.isAutoTileScanEnabled
        _state.update { it.copy(isAutoTileScanEnabled = nextEnabled) }
        if (nextEnabled) {
            triggerAction(BrowserWebAction.SCAN_TILES)
            emitMessage(UiMessage.Snackbar("Auto tile scan ON: detecting tile_NNxNN_NNNNN images automatically."))
        } else {
            pendingLiveTiles.clear()
            tileFlushJob?.cancel()
            tileFlushJob = null
            emitMessage(UiMessage.Snackbar("Auto tile scan paused."))
        }
    }

    fun onLiveTileRequest(url: String) {
        if (!_state.value.isAutoTileScanEnabled) return
        if (pendingLiveTiles.size >= BrowserTiledImageUtils.MAX_TOTAL_BUFFERED_TILES) return
        if (url in seenLiveTileUrlsForSession) return
        val tile = BrowserTiledImageUtils.parseTileUrl(
            url = url,
            source = BrowserMediaSource.LIVE,
        ) ?: return
        if (!seenLiveTileUrlsForSession.add(tile.url)) return
        pendingLiveTiles.add(tile)
        scheduleTileFlush()
    }

    fun onTileScanResult(rawJsResult: String) {
        val parsedCandidates = BrowserUrlAndMediaUtils.parseMediaCandidatesJson(rawJsResult)
        if (parsedCandidates.isEmpty()) return
        val tiles = parsedCandidates.mapNotNull { candidate ->
            BrowserTiledImageUtils.parseTileUrl(
                url = candidate.url,
                source = BrowserMediaSource.DOM,
                nowMs = candidate.discoveredAtMs,
            )
        }
        if (tiles.isEmpty()) return
        tiles.forEach { seenLiveTileUrlsForSession.add(it.url) }
        mergeIncomingTiles(tiles, notifyIfPanelClosed = _state.value.isAutoTileScanEnabled)
    }

    private fun scheduleTileFlush() {
        if (tileFlushJob?.isActive == true) return
        tileFlushJob = scope.launch {
            delay(250L)
            val batch = mutableListOf<BrowserTileEntry>()
            while (batch.size < 160) {
                val next = pendingLiveTiles.poll() ?: break
                batch.add(next)
            }
            if (batch.isNotEmpty()) {
                mergeIncomingTiles(batch, notifyIfPanelClosed = true)
            }
            tileFlushJob = null
            if (pendingLiveTiles.isNotEmpty()) {
                scheduleTileFlush()
            }
        }
    }

    private fun mergeIncomingTiles(
        incoming: List<BrowserTileEntry>,
        notifyIfPanelClosed: Boolean,
    ) {
        var newlyDiscovered: BrowserTiledImageGroup? = null
        _state.update { state ->
            val previousIds = state.tiledImageGroups.map { it.groupId }.toSet()
            val merged = BrowserTiledImageUtils.mergeTilesIntoGroups(
                existingGroups = state.tiledImageGroups,
                incomingTiles = incoming,
            )
            if (notifyIfPanelClosed && !state.isPanelOpen) {
                newlyDiscovered = merged.firstOrNull {
                    it.groupId !in previousIds && notifiedTileGroupIds.add(it.groupId)
                }
            } else {
                merged.forEach { notifiedTileGroupIds.add(it.groupId) }
            }
            state.copy(tiledImageGroups = merged)
        }
        newlyDiscovered?.let { group ->
            val tileLabel = if (group.tiles.size == 1) "1 tile" else "${group.tiles.size} tiles"
            emitMessage(
                UiMessage.Snackbar(
                    text = "Detected tiled image ($tileLabel, ${group.gridCols}×${group.gridRows})",
                    actionLabel = "Open",
                    onAction = { setPanelOpen(true, BrowserSideTab.MEDIA) },
                ),
            )
        }
    }

    fun toggleTiledImageAxisOrder(groupId: String) {
        _state.update { state ->
            state.copy(
                tiledImageGroups = state.tiledImageGroups.map { group ->
                    if (group.groupId == groupId) {
                        group.copy(axisOrder = group.axisOrder.toggle())
                    } else {
                        group
                    }
                },
            )
        }
    }

    fun removeTiledImageGroup(groupId: String) {
        activeTileStitchJobs.remove(groupId)?.cancel()
        _state.update { state ->
            val target = state.tiledImageGroups.firstOrNull { it.groupId == groupId }
            target?.tiles?.forEach { seenLiveTileUrlsForSession.remove(it.url) }
            notifiedTileGroupIds.remove(groupId)
            state.copy(
                tiledImageGroups = state.tiledImageGroups.filterNot { it.groupId == groupId },
                tileStitchProgress = state.tileStitchProgress - groupId,
            )
        }
    }

    fun cancelTileStitch(groupId: String) {
        activeTileStitchJobs[groupId]?.cancel()
    }

    fun stitchTiledImage(group: BrowserTiledImageGroup, userAgent: String?) {
        if (activeTileStitchJobs[group.groupId]?.isActive == true) {
            emitMessage(UiMessage.Snackbar("Already stitching this image…"))
            return
        }
        val activeTab = _state.value.activeTab
        val cookieHeader = if (_state.value.isPrivacyMode) {
            null
        } else {
            runCatching { CookieManager.getInstance().getCookie(group.representativeTileUrl) }.getOrNull()
        }

        val job = scope.launch {
            val pending = browserRepository.createPendingTileDownload(
                group = group,
                sourcePageUrl = activeTab.url,
            )
            activeDownloadJobs[pending.id] = currentCoroutineContext()[Job]!!
            try {
                val outcome = browserRepository.stitchTiledImage(
                    downloadId = pending.id,
                    group = group,
                    cookieHeader = cookieHeader,
                    userAgent = userAgent,
                    sourcePageUrl = activeTab.url,
                    onProgress = { progress ->
                        _state.update { state ->
                            state.copy(
                                tileStitchProgress = state.tileStitchProgress + (group.groupId to progress),
                            )
                        }
                    },
                )
                if (outcome.status == BrowserDownloadEngine.STATUS_COMPLETED && outcome.artifactId != null) {
                    val scaleNote = if (outcome.wasScaled) " (scaled)" else ""
                    emitMessage(
                        UiMessage.Snackbar(
                            text = "Saved ${outcome.widthPx}×${outcome.heightPx} (${outcome.stitchedTiles}/${outcome.totalTiles} tiles)$scaleNote",
                            actionLabel = "Open",
                            onAction = {
                                onOpenDownloadedArtifact(
                                    outcome.artifactId,
                                    BrowserUrlAndMediaUtils.DOWNLOAD_FOLDER_NAME,
                                    outcome.mimeType,
                                )
                            },
                        ),
                    )
                } else if (outcome.status == BrowserDownloadEngine.STATUS_FAILED) {
                    emitMessage(UiMessage.Snackbar("Tile stitch failed: ${outcome.errorMessage}"))
                }
            } catch (_: CancellationException) {
                emitMessage(UiMessage.Snackbar("Tile stitching cancelled."))
            } finally {
                activeDownloadJobs.remove(pending.id)
                activeTileStitchJobs.remove(group.groupId)
                _state.update { state ->
                    state.copy(tileStitchProgress = state.tileStitchProgress - group.groupId)
                }
            }
        }
        activeTileStitchJobs[group.groupId] = job
    }

    fun toggleLiveMediaMonitor() {
        val nextEnabled = !_state.value.isLiveMediaMonitorEnabled
        _state.update { it.copy(isLiveMediaMonitorEnabled = nextEnabled) }
        if (nextEnabled) {
            seenLiveUrlsForSession.clear()
            _state.value.mediaCandidates.forEach { seenLiveUrlsForSession.add(it.url) }
            // Pair live interception with an immediate DOM scan so already-loaded items show right away.
            triggerAction(BrowserWebAction.SCAN_MEDIA)
            emitMessage(UiMessage.Snackbar("Live monitor active: capturing new media requests as the page loads."))
        } else {
            pendingLiveRequests.clear()
            liveFlushJob?.cancel()
            liveFlushJob = null
            emitMessage(UiMessage.Snackbar("Live monitor paused."))
        }
    }

    fun onLiveMediaRequest(url: String, method: String?, acceptHeader: String?) {
        // Route matching tile requests into the dedicated grouped tile queue before the 400-item cap.
        if (_state.value.isAutoTileScanEnabled && url.contains("tile_", ignoreCase = true)) {
            val tile = BrowserTiledImageUtils.parseTileUrl(url, BrowserMediaSource.LIVE)
            if (tile != null) {
                onLiveTileRequest(url)
                return
            }
        }
        val current = _state.value
        if (!current.isLiveMediaMonitorEnabled) return
        if (current.mediaCandidates.size + pendingLiveRequests.size >= BrowserUrlAndMediaUtils.MAX_MEDIA_CANDIDATES) return
        if (url in seenLiveUrlsForSession) return

        val candidate = BrowserUrlAndMediaUtils.classifyLiveRequest(
            url = url,
            method = method,
            acceptHeader = acceptHeader,
        ) ?: return
        if (!seenLiveUrlsForSession.add(candidate.url)) return

        pendingLiveRequests.add(candidate)
        scheduleLiveFlush()
    }

    private fun scheduleLiveFlush() {
        if (liveFlushJob?.isActive == true) return
        liveFlushJob = scope.launch {
            delay(250L)
            val batch = mutableListOf<BrowserMediaCandidate>()
            while (batch.size < 60) {
                val next = pendingLiveRequests.poll() ?: break
                batch.add(next)
            }
            if (batch.isNotEmpty()) {
                _state.update { state ->
                    state.copy(
                        mediaCandidates = BrowserUrlAndMediaUtils.mergeMediaCandidates(
                            existing = state.mediaCandidates,
                            incoming = batch,
                        ),
                    )
                }
            }
            liveFlushJob = null
            if (pendingLiveRequests.isNotEmpty()) {
                scheduleLiveFlush()
            }
        }
    }

    fun clearMediaCandidates() {
        resetLiveAndProbeState()
        _state.update {
            it.copy(
                mediaCandidates = emptyList(),
                tiledImageGroups = emptyList(),
                tileStitchProgress = emptyMap(),
                selectedMediaUrls = emptySet(),
                mediaFilterKind = null,
                mediaSearchQuery = "",
                mediaHostFilter = null,
                mediaExtensionFilter = null,
                mediaSourceFilter = null,
                mediaSelectedOnly = false,
                isProbingMetadata = false,
                probingMediaUrls = emptySet(),
            )
        }
    }

    fun onMediaScanResult(rawJsResult: String) {
        val allCandidates = BrowserUrlAndMediaUtils.parseMediaCandidatesJson(rawJsResult)
        val tileEntries = mutableListOf<BrowserTileEntry>()
        val candidates = mutableListOf<BrowserMediaCandidate>()
        for (item in allCandidates) {
            val tile = if (item.url.contains("tile_", ignoreCase = true)) {
                BrowserTiledImageUtils.parseTileUrl(item.url, BrowserMediaSource.DOM, item.discoveredAtMs)
            } else {
                null
            }
            if (tile != null) {
                tileEntries.add(tile)
                seenLiveTileUrlsForSession.add(tile.url)
            } else {
                candidates.add(item)
            }
        }
        if (tileEntries.isNotEmpty()) {
            mergeIncomingTiles(tileEntries, notifyIfPanelClosed = false)
        }
        candidates.forEach { seenLiveUrlsForSession.add(it.url) }
        _state.update { state ->
            val baseList = if (state.isLiveMediaMonitorEnabled) {
                state.mediaCandidates
            } else {
                state.mediaCandidates.filter { it.source != BrowserMediaSource.DOM }
            }
            val merged = BrowserUrlAndMediaUtils.mergeMediaCandidates(
                existing = baseList,
                incoming = candidates,
            )
            state.copy(
                isScanningMedia = false,
                mediaCandidates = merged,
                selectedMediaUrls = state.selectedMediaUrls.intersect(merged.map { it.url }.toSet()),
            )
        }
        if (candidates.isEmpty() && tileEntries.isEmpty() &&
            _state.value.mediaCandidates.isEmpty() && _state.value.tiledImageGroups.isEmpty()
        ) {
            emitMessage(UiMessage.Snackbar("No downloadable media links found on this page."))
        }
    }

    fun probeSingleMediaMetadata(candidate: BrowserMediaCandidate, userAgent: String?) {
        probeMetadataForUrls(listOf(candidate.url), userAgent)
    }

    fun probeSelectedOrFilteredMetadata(userAgent: String?) {
        val snapshot = _state.value
        val targets = if (snapshot.selectedMediaUrls.isNotEmpty()) {
            snapshot.mediaCandidates
                .filter { it.url in snapshot.selectedMediaUrls }
                .map { it.url }
        } else {
            snapshot.filteredMediaCandidates
                .filterNot { it.metadataChecked }
                .take(MAX_BULK_PROBE_COUNT)
                .map { it.url }
        }
        if (targets.isEmpty()) {
            emitMessage(UiMessage.Snackbar("All visible items already checked."))
            return
        }
        probeMetadataForUrls(targets, userAgent)
    }

    private fun probeMetadataForUrls(urls: List<String>, userAgent: String?) {
        val uniqueUrls = urls.distinct().filter { BrowserUrlAndMediaUtils.isSafeWebScheme(it) }
        if (uniqueUrls.isEmpty()) return

        metadataProbeJob?.cancel()
        val referer = _state.value.activeTab.url
        val isPrivacy = _state.value.isPrivacyMode

        metadataProbeJob = scope.launch {
            _state.update {
                it.copy(
                    isProbingMetadata = true,
                    probingMediaUrls = it.probingMediaUrls + uniqueUrls,
                )
            }
            val semaphore = Semaphore(4)
            var updatedCount = 0
            try {
                coroutineScope {
                    uniqueUrls.map { url ->
                        async {
                            semaphore.withPermit {
                                val cookieHeader = if (isPrivacy) {
                                    null
                                } else {
                                    runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()
                                }
                                val result = BrowserMediaMetadataProbe.probe(
                                    url = url,
                                    refererUrl = referer,
                                    cookieHeader = cookieHeader,
                                    userAgent = userAgent,
                                )
                                _state.update { state ->
                                    state.copy(
                                        mediaCandidates = state.mediaCandidates.map { item ->
                                            if (item.url == result.url) {
                                                BrowserUrlAndMediaUtils.applyMetadataProbe(
                                                    candidate = item,
                                                    statusCode = result.statusCode,
                                                    contentTypeHeader = result.contentType,
                                                    contentLengthBytes = result.contentLengthBytes,
                                                )
                                            } else {
                                                item
                                            }
                                        },
                                        probingMediaUrls = state.probingMediaUrls - result.url,
                                    )
                                }
                                if (result.statusCode != null) {
                                    updatedCount++
                                }
                            }
                        }
                    }.awaitAll()
                }
                emitMessage(UiMessage.Snackbar("Checked info for $updatedCount of ${uniqueUrls.size} URL(s)."))
            } finally {
                _state.update {
                    it.copy(
                        isProbingMetadata = false,
                        probingMediaUrls = it.probingMediaUrls - uniqueUrls.toSet(),
                    )
                }
            }
        }
    }

    fun setMediaFilter(kind: BrowserMediaKind?) {
        _state.update { it.copy(mediaFilterKind = kind) }
    }

    fun setMediaSearchQuery(query: String) {
        _state.update { it.copy(mediaSearchQuery = query) }
    }

    fun setMediaSort(sort: BrowserMediaSort) {
        _state.update { it.copy(mediaSort = sort) }
    }

    fun setMediaSizeFilter(sizeFilter: BrowserMediaSizeFilter) {
        _state.update { it.copy(mediaSizeFilter = sizeFilter) }
    }

    fun setMediaHostFilter(host: String?) {
        _state.update { it.copy(mediaHostFilter = host) }
    }

    fun setMediaExtensionFilter(ext: String?) {
        _state.update { it.copy(mediaExtensionFilter = ext) }
    }

    fun setMediaSourceFilter(source: BrowserMediaSource?) {
        _state.update { it.copy(mediaSourceFilter = source) }
    }

    fun toggleHideStreamSegments() {
        _state.update { it.copy(hideStreamSegments = !it.hideStreamSegments) }
    }

    fun toggleMediaSelectedOnly() {
        _state.update { it.copy(mediaSelectedOnly = !it.mediaSelectedOnly) }
    }

    fun toggleMediaFiltersExpanded() {
        _state.update { it.copy(isMediaFiltersExpanded = !it.isMediaFiltersExpanded) }
    }

    fun clearMediaFilters() {
        _state.update {
            it.copy(
                mediaFilterKind = null,
                mediaSearchQuery = "",
                mediaSizeFilter = BrowserMediaSizeFilter.ALL,
                mediaHostFilter = null,
                mediaExtensionFilter = null,
                mediaSourceFilter = null,
                hideStreamSegments = false,
                mediaSelectedOnly = false,
            )
        }
    }

    fun toggleMediaSelection(url: String) {
        _state.update { current ->
            val next = current.selectedMediaUrls.toMutableSet()
            if (!next.add(url)) next.remove(url)
            current.copy(
                selectedMediaUrls = next,
                mediaSelectedOnly = if (next.isEmpty()) false else current.mediaSelectedOnly,
            )
        }
    }

    fun selectAllFilteredMedia() {
        _state.update { current ->
            val allUrls = current.filteredMediaCandidates.map { it.url }.toSet()
            val next = if (current.selectedMediaUrls.containsAll(allUrls) && allUrls.isNotEmpty()) {
                current.selectedMediaUrls - allUrls
            } else {
                current.selectedMediaUrls + allUrls
            }
            current.copy(selectedMediaUrls = next)
        }
    }

    fun showLinkContextMenu(url: String, isImage: Boolean, label: String? = null) {
        if (!BrowserUrlAndMediaUtils.isSafeWebScheme(url)) {
            if (BrowserUrlAndMediaUtils.isDownloadableBlobOrData(url)) {
                emitMessage(UiMessage.Snackbar("Embedded blob:/data: media cannot be downloaded directly."))
            }
            return
        }
        _state.update {
            it.copy(
                pendingLinkMenuUrl = url,
                pendingLinkMenuLabel = label,
                pendingLinkIsImage = isImage,
            )
        }
    }

    fun dismissLinkContextMenu() {
        _state.update { it.copy(pendingLinkMenuUrl = null, pendingLinkMenuLabel = null) }
    }

    fun downloadSelectedMedia(userAgent: String?) {
        val current = _state.value
        val targets = current.mediaCandidates.filter { it.url in current.selectedMediaUrls }
        if (targets.isEmpty()) return
        targets.forEach { candidate ->
            enqueueDownload(
                url = candidate.url,
                suggestedFileName = null,
                contentDisposition = null,
                mimeTypeHint = candidate.mimeHint.ifBlank { null },
                userAgent = userAgent,
            )
        }
        _state.update { it.copy(selectedMediaUrls = emptySet(), activeSideTab = BrowserSideTab.DOWNLOADS) }
        emitMessage(UiMessage.Snackbar("Started ${targets.size} download(s) to /imports/downloads."))
    }

    fun enqueueDownload(
        url: String,
        suggestedFileName: String?,
        contentDisposition: String?,
        mimeTypeHint: String?,
        userAgent: String?,
    ) {
        if (BrowserUrlAndMediaUtils.isDownloadableBlobOrData(url)) {
            emitMessage(UiMessage.Snackbar("Embedded blob:/data: downloads aren't supported here yet."))
            return
        }
        if (!BrowserUrlAndMediaUtils.isSafeWebScheme(url)) {
            emitMessage(UiMessage.Snackbar("Blocked unsupported download link."))
            return
        }
        val activeTab = _state.value.activeTab
        val cookieHeader = if (_state.value.isPrivacyMode) {
            null
        } else {
            runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()
        }

        scope.launch {
            val pending = browserRepository.createPendingDownload(
                url = url,
                suggestedFileName = suggestedFileName,
                contentDisposition = contentDisposition,
                mimeTypeHint = mimeTypeHint,
                sourcePageUrl = activeTab.url,
            )
            val currentJob = currentCoroutineContext()[Job]
            if (currentJob != null) {
                activeDownloadJobs[pending.id] = currentJob
            }
            _state.update { it.copy(activeSideTab = BrowserSideTab.DOWNLOADS) }
            try {
                val outcome = browserRepository.runDownload(
                    downloadId = pending.id,
                    url = url,
                    suggestedFileName = pending.fileName,
                    contentDisposition = contentDisposition,
                    mimeTypeHint = pending.mimeType,
                    cookieHeader = cookieHeader,
                    userAgent = userAgent,
                    sourcePageUrl = activeTab.url,
                    onProgress = { downloaded, total ->
                        _state.update { state ->
                            state.copy(
                                downloadProgress = state.downloadProgress + (
                                    pending.id to BrowserDownloadProgress(downloaded, total)
                                ),
                            )
                        }
                    },
                )
                if (outcome.status == BrowserDownloadEngine.STATUS_COMPLETED && outcome.artifactId != null) {
                    emitMessage(
                        UiMessage.Snackbar(
                            text = "Saved ${outcome.fileName}",
                            actionLabel = "Open",
                            onAction = {
                                onOpenDownloadedArtifact(
                                    outcome.artifactId,
                                    BrowserUrlAndMediaUtils.DOWNLOAD_FOLDER_NAME,
                                    outcome.mimeType,
                                )
                            },
                        ),
                    )
                } else if (outcome.status == BrowserDownloadEngine.STATUS_FAILED) {
                    emitMessage(UiMessage.Snackbar("Download failed: ${outcome.errorMessage}"))
                }
            } catch (_: CancellationException) {
                emitMessage(UiMessage.Snackbar("Download cancelled."))
            } finally {
                activeDownloadJobs.remove(pending.id)
                _state.update { state ->
                    state.copy(downloadProgress = state.downloadProgress - pending.id)
                }
            }
        }
    }

    fun cancelDownload(downloadId: Long) {
        activeDownloadJobs[downloadId]?.cancel()
    }

    fun retryDownload(item: BrowserDownloadEntity, userAgent: String?) {
        enqueueDownload(
            url = item.url,
            suggestedFileName = item.fileName,
            contentDisposition = null,
            mimeTypeHint = item.mimeType,
            userAgent = userAgent,
        )
    }

    fun deleteDownload(downloadId: Long) {
        activeDownloadJobs.remove(downloadId)?.cancel()
        scope.launch { browserRepository.deleteDownload(downloadId) }
    }

    fun clearCompletedDownloads() {
        scope.launch { browserRepository.clearCompletedDownloads() }
    }

    fun openDownloadArtifact(item: BrowserDownloadEntity) {
        val artifactId = item.artifactId ?: return
        onOpenDownloadedArtifact(
            artifactId,
            BrowserUrlAndMediaUtils.DOWNLOAD_FOLDER_NAME,
            item.mimeType,
        )
    }

    // --- Webpage Screenshot to Tutorial Slides ---

    fun onViewportCaptured(
        bitmap: Bitmap?,
        pageTitle: String,
        pageUrl: String,
        wasScrollCapture: Boolean,
    ) {
        if (bitmap == null) {
            _state.update { it.copy(isCapturing = false) }
            emitMessage(UiMessage.Snackbar("Could not capture webpage frame. Wait for page load and retry."))
            return
        }

        val snapshot = _state.value
        scope.launch {
            try {
                val targetProject = tutorialRepository.getOrCreateLiveCaptureProject(
                    preferredTutorialId = snapshot.selectedTutorialId,
                )
                val targetId = targetProject.id

                if (snapshot.skipDuplicateScreenshots) {
                    val signature = withContext(Dispatchers.Default) {
                        PerceptualFrameHasher.computeSignature(bitmap)
                    }
                    val prev = lastCapturedSignatureByTutorial[targetId]
                    val change = PerceptualFrameHasher.compare(prev, signature)
                    if (prev != null && !change.hasChanged) {
                        emitMessage(UiMessage.Snackbar("Skipped duplicate screenshot (scroll or change page first)."))
                        return@launch
                    }
                    lastCapturedSignatureByTutorial[targetId] = signature
                }

                val sensitiveCount = if (snapshot.checkSensitiveTextOnCapture) {
                    runCatching {
                        val ocr = OcrAndRedactionEngine.recognizeBitmap(bitmap)
                        if (ocr.succeeded) ocr.sensitiveMatches.size else 0
                    }.getOrDefault(0)
                } else {
                    0
                }

                val attribution = if (snapshot.appendSourceAttribution) {
                    BrowserUrlAndMediaUtils.formatSourceAttribution(pageTitle, pageUrl)
                } else {
                    ""
                }
                val hostLabel = BrowserUrlAndMediaUtils.displayHostFor(pageUrl)
                val stepTitle = pageTitle.trim().take(48).ifEmpty { hostLabel.ifEmpty { "Webpage Capture" } }

                val created = tutorialRepository.addCapturedFrameStep(
                    tutorialId = targetId,
                    bitmap = bitmap,
                    captureNote = attribution,
                    sourceMiniApp = "BROWSER",
                    sourceTag = "browser_capture",
                    metadataLabel = "Webpage screenshot ($hostLabel)",
                    filePrefix = "web",
                    customStepTitle = stepTitle,
                    outputFormat = FrameOutputFormat.PNG,
                )

                if (created != null) {
                    val stepNumber = created.orderIndex + 1
                    _state.update {
                        it.copy(
                            selectedTutorialId = targetId,
                            lastCaptureFeedback = BrowserCaptureFeedback(
                                tutorialId = targetId,
                                step = created,
                                stepNumber = stepNumber,
                                sensitiveCount = sensitiveCount,
                            ),
                        )
                    }
                    val suffix = if (wasScrollCapture) " & scrolled" else ""
                    val warn = if (sensitiveCount > 0) " • $sensitiveCount sensitive item(s) detected" else ""
                    emitMessage(UiMessage.Snackbar("Saved slide #$stepNumber to ${targetProject.title}$suffix$warn"))
                } else {
                    emitMessage(UiMessage.Snackbar("Failed to save screenshot to tutorial."))
                }
            } finally {
                if (!bitmap.isRecycled) bitmap.recycle()
                _state.update { it.copy(isCapturing = false) }
            }
        }
    }

    fun dismissCaptureFeedback() {
        _state.update { it.copy(lastCaptureFeedback = null) }
    }

    fun openCapturedSlideInTutorials() {
        val feedback = _state.value.lastCaptureFeedback ?: return
        onOpenTutorialStep(feedback.tutorialId, feedback.step.id)
    }

    fun editCapturedSlideInImageEditor() {
        val feedback = _state.value.lastCaptureFeedback ?: return
        onEditTutorialStep(feedback.step)
    }

    companion object {
        private const val MAX_BULK_PROBE_COUNT = 25
    }
}
