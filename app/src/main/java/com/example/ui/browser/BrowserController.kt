package com.example.ui.browser

import android.graphics.Bitmap
import android.webkit.CookieManager
import com.example.capture.OcrAndRedactionEngine
import com.example.capture.PerceptualFrameHasher
import com.example.capture.PerceptualSignature
import com.example.core.camera.FrameOutputFormat
import com.example.data.browser.BrowserDownloadEngine
import com.example.data.browser.BrowserMediaCandidate
import com.example.data.browser.BrowserMediaKind
import com.example.data.browser.BrowserMediaMetadataProbe
import com.example.data.browser.BrowserMediaSizeFilter
import com.example.data.browser.BrowserMediaSort
import com.example.data.browser.BrowserMediaSource
import com.example.data.browser.BrowserUrlAndMediaUtils
import com.example.data.browser.UrlValidationResult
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
    private var liveFlushJob: Job? = null
    private var metadataProbeJob: Job? = null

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
        liveFlushJob?.cancel()
        liveFlushJob = null
        metadataProbeJob?.cancel()
        metadataProbeJob = null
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
        val candidates = BrowserUrlAndMediaUtils.parseMediaCandidatesJson(rawJsResult)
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
        if (candidates.isEmpty() && _state.value.mediaCandidates.isEmpty()) {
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
