package com.example.ui.browser

import com.example.data.browser.AutoDomDiffReport
import com.example.data.browser.AutoDomSnapshot
import com.example.data.browser.AutoStep
import com.example.data.browser.BrowserMediaCandidate
import com.example.data.browser.BrowserMediaKind
import com.example.data.browser.BrowserMediaSizeFilter
import com.example.data.browser.BrowserMediaSort
import com.example.data.browser.BrowserMediaSource
import com.example.data.browser.BrowserTiledImageGroup
import com.example.data.browser.BrowserUrlAndMediaUtils
import com.example.data.browser.ConsoleLogEntry
import com.example.data.browser.DomContainerComposition
import com.example.data.browser.DomNodeSummary
import com.example.data.browser.DomStitchProgress
import com.example.data.browser.ManualStitchProgress
import com.example.data.browser.ManualTileComposerSession
import com.example.data.browser.NetworkLogEntry
import com.example.data.browser.PageHealthAudit
import com.example.data.browser.ReferenceMatchProgress
import com.example.data.browser.SavedDomRenderReference
import com.example.data.browser.ScreenDiffReport
import com.example.data.browser.ScreenOcrAuditReport
import com.example.data.browser.TilePatternPreset
import com.example.data.browser.TileStitchProgress
import com.example.data.local.BrowserBookmarkEntity
import com.example.data.local.BrowserDownloadEntity
import com.example.data.local.TutorialStepEntity

enum class BrowserSideTab(val label: String) {
    MEDIA("Media"),
    DOM("DOM"),
    AUTO("Auto"),
    BOOKMARKS("Bookmarks"),
    DOWNLOADS("Downloads"),
}

data class BrowserTabState(
    val id: String,
    val url: String = BrowserUrlAndMediaUtils.DEFAULT_HOME_URL,
    val title: String = "New Tab",
    val isLoading: Boolean = false,
    val progress: Int = 0,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val allowCleartextForTab: Boolean = false,
    val lastError: String? = null,
)

data class BrowserDownloadProgress(
    val downloadedBytes: Long,
    val totalBytes: Long,
)

data class BrowserCaptureFeedback(
    val tutorialId: Long,
    val step: TutorialStepEntity,
    val stepNumber: Int,
    val sensitiveCount: Int,
    val capturedAtMs: Long = System.currentTimeMillis(),
)

data class BrowserPendingUrlCommand(
    val tabId: String,
    val url: String,
    val nonce: Long = System.nanoTime(),
)

enum class BrowserWebAction {
    BACK,
    FORWARD,
    RELOAD,
    STOP,
    SCAN_MEDIA,
    SCAN_TILES,
    DOM_PICK_ENABLE,
    DOM_PICK_POLL,
    DOM_SELECT_PARENT,
    DOM_SELECT_CHILD,
    DOM_AUTO_FIND_CONTAINER,
    DOM_EXTRACT_TILES,
    DOM_CAPTURE_NODE_RENDER,
    DOM_CLEAR_OVERLAY,
    AUTO_SNAPSHOT,
    AUTO_AUDIT,
    AUTO_EXECUTE_JS,
    AUTO_WAIT_CHECK_JS,
    AUTO_CAPTURE_SOM,
    AUTO_CAPTURE_BASELINE,
    AUTO_DIFF_BASELINE,
    AUTO_CAPTURE_OCR_AUDIT,
    CAPTURE_VIEWPORT,
    CAPTURE_AND_SCROLL,
    CLEAR_SESSION,
}

data class BrowserPendingAction(
    val tabId: String,
    val action: BrowserWebAction,
    val nonce: Long = System.nanoTime(),
    val indexArg: Int = 0,
    val scriptArg: String = "",
    val refArg: String = "",
)

data class BrowserUiState(
    val tabs: List<BrowserTabState> = listOf(BrowserTabState(id = "tab_1")),
    val activeTabId: String = "tab_1",
    val addressBarText: String = BrowserUrlAndMediaUtils.DEFAULT_HOME_URL,
    val isAddressFocused: Boolean = false,
    val isDesktopMode: Boolean = false,
    val isPrivacyMode: Boolean = false,
    val appendSourceAttribution: Boolean = true,
    val skipDuplicateScreenshots: Boolean = true,
    val checkSensitiveTextOnCapture: Boolean = true,
    val showQuickSnapBar: Boolean = true,
    val selectedTutorialId: Long? = null,
    val isCapturing: Boolean = false,
    val lastCaptureFeedback: BrowserCaptureFeedback? = null,
    val bookmarks: List<BrowserBookmarkEntity> = emptyList(),
    val downloads: List<BrowserDownloadEntity> = emptyList(),
    val downloadProgress: Map<Long, BrowserDownloadProgress> = emptyMap(),
    val mediaCandidates: List<BrowserMediaCandidate> = emptyList(),
    val selectedMediaUrls: Set<String> = emptySet(),
    val mediaFilterKind: BrowserMediaKind? = null,
    val mediaSearchQuery: String = "",
    val mediaSort: BrowserMediaSort = BrowserMediaSort.DOM_ORDER,
    val mediaSizeFilter: BrowserMediaSizeFilter = BrowserMediaSizeFilter.ALL,
    val mediaHostFilter: String? = null,
    val mediaExtensionFilter: String? = null,
    val mediaSourceFilter: BrowserMediaSource? = null,
    val hideStreamSegments: Boolean = false,
    val mediaSelectedOnly: Boolean = false,
    val isMediaFiltersExpanded: Boolean = false,
    val isLiveMediaMonitorEnabled: Boolean = false,
    val isAutoTileScanEnabled: Boolean = true,
    val tiledImageGroups: List<BrowserTiledImageGroup> = emptyList(),
    val tileStitchProgress: Map<String, TileStitchProgress> = emptyMap(),
    val isDomPickActive: Boolean = false,
    val isDomBusy: Boolean = false,
    val selectedDomNode: DomNodeSummary? = null,
    val domComposition: DomContainerComposition? = null,
    val domStitchProgress: DomStitchProgress? = null,
    val savedTilePatterns: List<TilePatternPreset> = emptyList(),
    val lastSavedDomRender: SavedDomRenderReference? = null,
    val composerSession: ManualTileComposerSession? = null,
    val manualStitchProgress: ManualStitchProgress? = null,
    val referenceMatchProgress: ReferenceMatchProgress? = null,
    val autoSnapshot: AutoDomSnapshot? = null,
    val autoDomDiff: AutoDomDiffReport? = null,
    val autoAudit: PageHealthAudit? = null,
    val autoOcrReport: ScreenOcrAuditReport? = null,
    val autoDiffReport: ScreenDiffReport? = null,
    val hasAutoBaseline: Boolean = false,
    val autoBaselineLabel: String = "",
    val autoSteps: List<AutoStep> = emptyList(),
    val autoSafeModeEnabled: Boolean = true,
    val isAutoBusy: Boolean = false,
    val isAutoRunningFlow: Boolean = false,
    val pendingConfirmStepId: String? = null,
    val autoConsoleLogs: List<ConsoleLogEntry> = emptyList(),
    val autoNetworkLogs: List<NetworkLogEntry> = emptyList(),
    val lastNetworkActivityEpochMs: Long = 0L,
    val isProbingMetadata: Boolean = false,
    val probingMediaUrls: Set<String> = emptySet(),
    val isScanningMedia: Boolean = false,
    val isPanelOpen: Boolean = false,
    val activeSideTab: BrowserSideTab = BrowserSideTab.MEDIA,
    val pendingCleartextUrl: String? = null,
    val pendingUrlCommand: BrowserPendingUrlCommand? = null,
    val pendingAction: BrowserPendingAction? = null,
    val pendingLinkMenuUrl: String? = null,
    val pendingLinkMenuLabel: String? = null,
    val pendingLinkIsImage: Boolean = false,
    val showBookmarkDialog: Boolean = false,
    val sessionClearToken: Long = 0L,
) {
    val activeTab: BrowserTabState
        get() = tabs.firstOrNull { it.id == activeTabId } ?: tabs.first()

    val isCurrentUrlBookmarked: Boolean
        get() = bookmarks.any { it.url == activeTab.url }

    val activeDownloadsCount: Int
        get() = downloads.count { it.status == "DOWNLOADING" }

    val filteredMediaCandidates: List<BrowserMediaCandidate>
        get() = BrowserUrlAndMediaUtils.filterAndSortMediaCandidates(
            candidates = mediaCandidates,
            kindFilter = mediaFilterKind,
            query = mediaSearchQuery,
            sizeFilter = mediaSizeFilter,
            hostFilter = mediaHostFilter,
            extensionFilter = mediaExtensionFilter,
            sourceFilter = mediaSourceFilter,
            hideStreamSegments = hideStreamSegments,
            selectedOnly = mediaSelectedOnly,
            selectedUrls = selectedMediaUrls,
            sort = mediaSort,
        )

    val streamSegmentCount: Int
        get() = mediaCandidates.count { it.isStreamSegment }

    val liveMediaCount: Int
        get() = mediaCandidates.count { it.source != BrowserMediaSource.DOM }

    val activeAdvancedMediaFilterCount: Int
        get() = listOf(
            mediaSizeFilter != BrowserMediaSizeFilter.ALL,
            !mediaHostFilter.isNullOrBlank(),
            !mediaExtensionFilter.isNullOrBlank(),
            mediaSourceFilter != null,
            hideStreamSegments,
            mediaSelectedOnly,
        ).count { it }

    val hasAnyMediaFilter: Boolean
        get() = mediaFilterKind != null ||
            mediaSearchQuery.isNotBlank() ||
            activeAdvancedMediaFilterCount > 0
}
