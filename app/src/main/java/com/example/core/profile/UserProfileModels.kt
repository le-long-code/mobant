package com.example.core.profile

import androidx.compose.runtime.Immutable
import com.example.core.miniapp.MiniAppDescriptor
import com.example.core.miniapp.MiniAppId

enum class UserProfileLevel(
    val displayName: String,
    val shortBadge: String,
    val subtitle: String,
    val summary: String,
) {
    STARTER(
        displayName = "Starter",
        shortBadge = "Starter",
        subtitle = "Calm launcher & essentials",
        summary = "Clean colorful icon grid with no side rail, simplified controls, and live stream capture in Tutorials.",
    ),
    MEMBER(
        displayName = "Member",
        shortBadge = "Member",
        subtitle = "Creator workspace",
        summary = "Adds navigation bar/rail, OCR & triage, tone adjustments, SAF folders, and camera controls.",
    ),
    MASTER(
        displayName = "Master",
        shortBadge = "Master",
        subtitle = "Full command deck",
        summary = "Unlocks all metrics, live RGB histogram, batch tools, dHash capture tuning, raw QR JSON, and dev docs.",
    ),
    ;

    companion object {
        fun fromStored(raw: String?): UserProfileLevel =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: STARTER
    }
}

enum class ProfileFeatureGroup(
    val title: String,
    val description: String,
) {
    SHELL("Home & Navigation", "Control navigation rail visibility and Hub dashboard density."),
    TUTORIALS("Tutorials", "Choose capture sources, triage, OCR, and export tools."),
    FILES("File Manager", "Manage search, tablet SAF folders, archives, and inline editing."),
    IMAGE_EDITOR("Image Editor", "Reveal tone sliders, markup, histogram, and batch export."),
    PDF_EDITOR("PDF Studio", "Unlock annotations, redaction, PDF inspector, and Format Lab."),
    CAMERA("Camera & QR", "Adjust pro controls, stream presets, and raw QR payloads."),
    UPDATES_DOCS("Updates & Docs", "Show repository settings and developer documentation tabs."),
}

enum class ProfileFeatureKey(
    val group: ProfileFeatureGroup,
    val label: String,
    val description: String,
    val starterDefault: Boolean,
    val memberDefault: Boolean,
    val masterDefault: Boolean,
) {
    SHOW_NAV_SHELL(
        group = ProfileFeatureGroup.SHELL,
        label = "Navigation bar & side rail",
        description = "Keep quick switching tabs visible around the screen.",
        starterDefault = false,
        memberDefault = true,
        masterDefault = true,
    ),
    SHOW_HUB_BANNER(
        group = ProfileFeatureGroup.SHELL,
        label = "Hub hero banner",
        description = "Show the featured header banner with quick-launch buttons.",
        starterDefault = false,
        memberDefault = true,
        masterDefault = true,
    ),
    SHOW_HUB_METRICS(
        group = ProfileFeatureGroup.SHELL,
        label = "Workspace metrics strip",
        description = "Display artifact, folder, tutorial, and target folder counts on Hub.",
        starterDefault = false,
        memberDefault = false,
        masterDefault = true,
    ),
    SHOW_HUB_HANDOFF_LOG(
        group = ProfileFeatureGroup.SHELL,
        label = "Cross-app handoff log",
        description = "Show recent mini-app transfer activity on Hub.",
        starterDefault = false,
        memberDefault = false,
        masterDefault = true,
    ),
    SHOW_HUB_CAPABILITY_CHIPS(
        group = ProfileFeatureGroup.SHELL,
        label = "Detailed card descriptions & chips",
        description = "Show capability tags and full descriptions on Hub launcher cards.",
        starterDefault = false,
        memberDefault = true,
        masterDefault = true,
    ),
    TUTORIAL_SCREEN_CAPTURE(
        group = ProfileFeatureGroup.TUTORIALS,
        label = "Live screen capture",
        description = "Enable background MediaProjection tutorial recording.",
        starterDefault = true,
        memberDefault = true,
        masterDefault = true,
    ),
    TUTORIAL_VIDEO_EXTRACT(
        group = ProfileFeatureGroup.TUTORIALS,
        label = "Video & camera frame extraction",
        description = "Extract tutorial slides from video files or live camera stream.",
        starterDefault = true,
        memberDefault = true,
        masterDefault = true,
    ),
    TUTORIAL_SMART_CAPTURE_FILTERS(
        group = ProfileFeatureGroup.TUTORIALS,
        label = "Smart capture & dHash tuning",
        description = "Configure duplicate skip sensitivity, revisit filters, and guardrails.",
        starterDefault = false,
        memberDefault = false,
        masterDefault = true,
    ),
    TUTORIAL_TRIAGE_AND_OCR(
        group = ProfileFeatureGroup.TUTORIALS,
        label = "Slide triage, search & OCR",
        description = "Search steps, scan duplicates/blanks, index text, and redact PII.",
        starterDefault = false,
        memberDefault = true,
        masterDefault = true,
    ),
    TUTORIAL_ADVANCED_EXPORT(
        group = ProfileFeatureGroup.TUTORIALS,
        label = "PDF repository & import tools",
        description = "Browse tablet PDF repositories and import embedded tutorial decks.",
        starterDefault = false,
        memberDefault = false,
        masterDefault = true,
    ),
    FILES_SAF_FOLDERS(
        group = ProfileFeatureGroup.FILES,
        label = "Mounted tablet folders (SAF)",
        description = "Switch between Workspace and external tablet storage trees.",
        starterDefault = false,
        memberDefault = true,
        masterDefault = true,
    ),
    FILES_SEARCH_AND_FILTERS(
        group = ProfileFeatureGroup.FILES,
        label = "Search & category filters",
        description = "Filter files by folder, type chips, and keyword search.",
        starterDefault = false,
        memberDefault = true,
        masterDefault = true,
    ),
    FILES_ARCHIVES_AND_BATCH(
        group = ProfileFeatureGroup.FILES,
        label = "ZIP/7Z extract & batch tools",
        description = "Extract archives and launch multi-image batch editing from Files.",
        starterDefault = false,
        memberDefault = false,
        masterDefault = true,
    ),
    FILES_INLINE_EDIT(
        group = ProfileFeatureGroup.FILES,
        label = "Create folders & inline text edit",
        description = "Add custom folders, create notes, and edit text/JSON inline.",
        starterDefault = false,
        memberDefault = true,
        masterDefault = true,
    ),
    EDITOR_TONE_ADJUSTMENTS(
        group = ProfileFeatureGroup.IMAGE_EDITOR,
        label = "Tone & color adjustment sliders",
        description = "Go beyond presets with brightness, contrast, warmth, and grading.",
        starterDefault = false,
        memberDefault = true,
        masterDefault = true,
    ),
    EDITOR_MARKUP_AND_COMPARE(
        group = ProfileFeatureGroup.IMAGE_EDITOR,
        label = "Markup tools & before/after compare",
        description = "Draw arrows, shapes, text, redactions, and toggle original preview.",
        starterDefault = false,
        memberDefault = true,
        masterDefault = true,
    ),
    EDITOR_HISTOGRAM_AND_BATCH(
        group = ProfileFeatureGroup.IMAGE_EDITOR,
        label = "Live RGB histogram & batch editor",
        description = "Inspect luma/RGB histogram and process multiple photos at once.",
        starterDefault = false,
        memberDefault = false,
        masterDefault = true,
    ),
    EDITOR_ADVANCED_EXPORT(
        group = ProfileFeatureGroup.IMAGE_EDITOR,
        label = "Resize, format & quality export",
        description = "Control PNG/JPEG/WEBP encoding, resize presets, and external save.",
        starterDefault = false,
        memberDefault = false,
        masterDefault = true,
    ),
    PDF_ANNOTATE_AND_REDACT(
        group = ProfileFeatureGroup.PDF_EDITOR,
        label = "Merge, split, markup & manual redaction",
        description = "Combine PDFs, draw callouts/shapes, and apply destructive redaction boxes.",
        starterDefault = false,
        memberDefault = true,
        masterDefault = true,
    ),
    PDF_INSPECTOR_AND_XRAY(
        group = ProfileFeatureGroup.PDF_EDITOR,
        label = "PDF inspector, embedded files & Layer X-Ray",
        description = "Inspect metadata, embedded archives, text extraction, and MOBANT layer diagram.",
        starterDefault = false,
        memberDefault = true,
        masterDefault = true,
    ),
    PDF_FORMAT_LAB_DEEP_TOOLS(
        group = ProfileFeatureGroup.PDF_EDITOR,
        label = "COS tree, patch debugger, OCR PII & diff",
        description = "Explore COS objects, alpha-mask patch diffs, two-PDF compare, and audit reports.",
        starterDefault = false,
        memberDefault = false,
        masterDefault = true,
    ),
    CAMERA_PRO_CONTROLS(
        group = ProfileFeatureGroup.CAMERA,
        label = "Quality, zoom, audio & target folder",
        description = "Pick video quality, adjust zoom/exposure, audio mic, and folder.",
        starterDefault = false,
        memberDefault = true,
        masterDefault = true,
    ),
    CAMERA_STREAM_TUNING(
        group = ProfileFeatureGroup.CAMERA,
        label = "Camera stream preset tuning",
        description = "Expose resolution, aspect ratio, format, and sensitivity presets.",
        starterDefault = false,
        memberDefault = false,
        masterDefault = true,
    ),
    CAMERA_RAW_QR_JSON(
        group = ProfileFeatureGroup.CAMERA,
        label = "QR artifact inspection & payload details",
        description = "Display full payload type classification and quick-open file handoffs.",
        starterDefault = false,
        memberDefault = false,
        masterDefault = true,
    ),
    UPDATES_REPO_CONFIG(
        group = ProfileFeatureGroup.UPDATES_DOCS,
        label = "GitHub repo & build diagnostics",
        description = "Edit update source slug and inspect version code/SemVer details.",
        starterDefault = false,
        memberDefault = false,
        masterDefault = true,
    ),
    DOCS_DEVELOPER_TABS(
        group = ProfileFeatureGroup.UPDATES_DOCS,
        label = "Developer, Agent & Cost docs",
        description = "Show technical architecture, agent contract, and cost analysis tabs.",
        starterDefault = false,
        memberDefault = false,
        masterDefault = true,
    ),
    ;

    fun defaultFor(level: UserProfileLevel): Boolean = when (level) {
        UserProfileLevel.STARTER -> starterDefault
        UserProfileLevel.MEMBER -> memberDefault
        UserProfileLevel.MASTER -> masterDefault
    }
}

@Immutable
data class EffectiveProfileFeatures(
    val showNavShell: Boolean,
    val showHubBanner: Boolean,
    val showHubMetrics: Boolean,
    val showHubHandoffLog: Boolean,
    val showHubCapabilityChips: Boolean,
    val tutorialScreenCapture: Boolean,
    val tutorialVideoExtract: Boolean,
    val tutorialSmartCaptureFilters: Boolean,
    val tutorialTriageAndOcr: Boolean,
    val tutorialAdvancedExport: Boolean,
    val filesSafFolders: Boolean,
    val filesSearchAndFilters: Boolean,
    val filesArchivesAndBatch: Boolean,
    val filesInlineEdit: Boolean,
    val editorToneAdjustments: Boolean,
    val editorMarkupAndCompare: Boolean,
    val editorHistogramAndBatch: Boolean,
    val editorAdvancedExport: Boolean,
    val pdfAnnotateAndRedact: Boolean,
    val pdfInspectorAndXray: Boolean,
    val pdfFormatLabDeepTools: Boolean,
    val cameraProControls: Boolean,
    val cameraStreamTuning: Boolean,
    val cameraRawQrJson: Boolean,
    val updatesRepoConfig: Boolean,
    val docsDeveloperTabs: Boolean,
) {
    fun valueOf(key: ProfileFeatureKey): Boolean = when (key) {
        ProfileFeatureKey.SHOW_NAV_SHELL -> showNavShell
        ProfileFeatureKey.SHOW_HUB_BANNER -> showHubBanner
        ProfileFeatureKey.SHOW_HUB_METRICS -> showHubMetrics
        ProfileFeatureKey.SHOW_HUB_HANDOFF_LOG -> showHubHandoffLog
        ProfileFeatureKey.SHOW_HUB_CAPABILITY_CHIPS -> showHubCapabilityChips
        ProfileFeatureKey.TUTORIAL_SCREEN_CAPTURE -> tutorialScreenCapture
        ProfileFeatureKey.TUTORIAL_VIDEO_EXTRACT -> tutorialVideoExtract
        ProfileFeatureKey.TUTORIAL_SMART_CAPTURE_FILTERS -> tutorialSmartCaptureFilters
        ProfileFeatureKey.TUTORIAL_TRIAGE_AND_OCR -> tutorialTriageAndOcr
        ProfileFeatureKey.TUTORIAL_ADVANCED_EXPORT -> tutorialAdvancedExport
        ProfileFeatureKey.FILES_SAF_FOLDERS -> filesSafFolders
        ProfileFeatureKey.FILES_SEARCH_AND_FILTERS -> filesSearchAndFilters
        ProfileFeatureKey.FILES_ARCHIVES_AND_BATCH -> filesArchivesAndBatch
        ProfileFeatureKey.FILES_INLINE_EDIT -> filesInlineEdit
        ProfileFeatureKey.EDITOR_TONE_ADJUSTMENTS -> editorToneAdjustments
        ProfileFeatureKey.EDITOR_MARKUP_AND_COMPARE -> editorMarkupAndCompare
        ProfileFeatureKey.EDITOR_HISTOGRAM_AND_BATCH -> editorHistogramAndBatch
        ProfileFeatureKey.EDITOR_ADVANCED_EXPORT -> editorAdvancedExport
        ProfileFeatureKey.PDF_ANNOTATE_AND_REDACT -> pdfAnnotateAndRedact
        ProfileFeatureKey.PDF_INSPECTOR_AND_XRAY -> pdfInspectorAndXray
        ProfileFeatureKey.PDF_FORMAT_LAB_DEEP_TOOLS -> pdfFormatLabDeepTools
        ProfileFeatureKey.CAMERA_PRO_CONTROLS -> cameraProControls
        ProfileFeatureKey.CAMERA_STREAM_TUNING -> cameraStreamTuning
        ProfileFeatureKey.CAMERA_RAW_QR_JSON -> cameraRawQrJson
        ProfileFeatureKey.UPDATES_REPO_CONFIG -> updatesRepoConfig
        ProfileFeatureKey.DOCS_DEVELOPER_TABS -> docsDeveloperTabs
    }
}

@Immutable
data class UserProfileState(
    val baseProfile: UserProfileLevel = UserProfileLevel.STARTER,
    val overrides: Map<ProfileFeatureKey, Boolean> = emptyMap(),
    val features: EffectiveProfileFeatures = ProfileFeatureResolver.resolve(
        UserProfileLevel.STARTER,
        emptyMap(),
    ),
    val sortByUsage: Boolean = false,
    val pinnedMiniApps: Set<MiniAppId> = emptySet(),
    val launchCounts: Map<MiniAppId, Int> = emptyMap(),
    val focusedSettingsGroup: ProfileFeatureGroup? = null,
) {
    val customizedCount: Int
        get() = overrides.count { (key, value) -> value != key.defaultFor(baseProfile) }

    fun isCustomized(key: ProfileFeatureKey): Boolean =
        overrides[key]?.let { it != key.defaultFor(baseProfile) } == true

    fun orderedMiniApps(apps: List<MiniAppDescriptor>): List<MiniAppDescriptor> =
        ProfileFeatureResolver.orderMiniApps(
            apps = apps,
            sortByUsage = sortByUsage,
            pinned = pinnedMiniApps,
            launchCounts = launchCounts,
        )
}

object ProfileFeatureResolver {
    /**
     * Default beginner-friendly order on fresh install:
     * Tutorials -> File Manager -> Image Editor -> Camera -> Updates -> Guide & Docs
     */
    val DEFAULT_LAUNCH_ORDER: List<MiniAppId> = listOf(
        MiniAppId.TUTORIALS,
        MiniAppId.BROWSER,
        MiniAppId.FILES,
        MiniAppId.TEXT_EDITOR,
        MiniAppId.IMAGE_EDITOR,
        MiniAppId.PDF_EDITOR,
        MiniAppId.REMOTE_SERVERS,
        MiniAppId.MCP_SERVERS,
        MiniAppId.CAMERA,
        MiniAppId.UPDATES,
        MiniAppId.DOCS,
    )

    val PRIMARY_STARTER_APPS: Set<MiniAppId> = setOf(
        MiniAppId.TUTORIALS,
        MiniAppId.FILES,
        MiniAppId.TEXT_EDITOR,
        MiniAppId.IMAGE_EDITOR,
        MiniAppId.PDF_EDITOR,
        MiniAppId.CAMERA,
    )

    fun resolve(
        level: UserProfileLevel,
        overrides: Map<ProfileFeatureKey, Boolean>,
    ): EffectiveProfileFeatures {
        fun flag(key: ProfileFeatureKey): Boolean = overrides[key] ?: key.defaultFor(level)
        return EffectiveProfileFeatures(
            showNavShell = flag(ProfileFeatureKey.SHOW_NAV_SHELL),
            showHubBanner = flag(ProfileFeatureKey.SHOW_HUB_BANNER),
            showHubMetrics = flag(ProfileFeatureKey.SHOW_HUB_METRICS),
            showHubHandoffLog = flag(ProfileFeatureKey.SHOW_HUB_HANDOFF_LOG),
            showHubCapabilityChips = flag(ProfileFeatureKey.SHOW_HUB_CAPABILITY_CHIPS),
            tutorialScreenCapture = flag(ProfileFeatureKey.TUTORIAL_SCREEN_CAPTURE),
            tutorialVideoExtract = flag(ProfileFeatureKey.TUTORIAL_VIDEO_EXTRACT),
            tutorialSmartCaptureFilters = flag(ProfileFeatureKey.TUTORIAL_SMART_CAPTURE_FILTERS),
            tutorialTriageAndOcr = flag(ProfileFeatureKey.TUTORIAL_TRIAGE_AND_OCR),
            tutorialAdvancedExport = flag(ProfileFeatureKey.TUTORIAL_ADVANCED_EXPORT),
            filesSafFolders = flag(ProfileFeatureKey.FILES_SAF_FOLDERS),
            filesSearchAndFilters = flag(ProfileFeatureKey.FILES_SEARCH_AND_FILTERS),
            filesArchivesAndBatch = flag(ProfileFeatureKey.FILES_ARCHIVES_AND_BATCH),
            filesInlineEdit = flag(ProfileFeatureKey.FILES_INLINE_EDIT),
            editorToneAdjustments = flag(ProfileFeatureKey.EDITOR_TONE_ADJUSTMENTS),
            editorMarkupAndCompare = flag(ProfileFeatureKey.EDITOR_MARKUP_AND_COMPARE),
            editorHistogramAndBatch = flag(ProfileFeatureKey.EDITOR_HISTOGRAM_AND_BATCH),
            editorAdvancedExport = flag(ProfileFeatureKey.EDITOR_ADVANCED_EXPORT),
            pdfAnnotateAndRedact = flag(ProfileFeatureKey.PDF_ANNOTATE_AND_REDACT),
            pdfInspectorAndXray = flag(ProfileFeatureKey.PDF_INSPECTOR_AND_XRAY),
            pdfFormatLabDeepTools = flag(ProfileFeatureKey.PDF_FORMAT_LAB_DEEP_TOOLS),
            cameraProControls = flag(ProfileFeatureKey.CAMERA_PRO_CONTROLS),
            cameraStreamTuning = flag(ProfileFeatureKey.CAMERA_STREAM_TUNING),
            cameraRawQrJson = flag(ProfileFeatureKey.CAMERA_RAW_QR_JSON),
            updatesRepoConfig = flag(ProfileFeatureKey.UPDATES_REPO_CONFIG),
            docsDeveloperTabs = flag(ProfileFeatureKey.DOCS_DEVELOPER_TABS),
        )
    }

    fun orderMiniApps(
        apps: List<MiniAppDescriptor>,
        sortByUsage: Boolean,
        pinned: Set<MiniAppId>,
        launchCounts: Map<MiniAppId, Int>,
    ): List<MiniAppDescriptor> {
        val defaultIndex = DEFAULT_LAUNCH_ORDER.withIndex().associate { it.value to it.index }
        return apps.sortedWith(
            compareByDescending<MiniAppDescriptor> { it.id in pinned }
                .thenByDescending { if (sortByUsage) launchCounts[it.id] ?: 0 else 0 }
                .thenBy { defaultIndex[it.id] ?: Int.MAX_VALUE },
        )
    }

    fun encodeOverrides(map: Map<ProfileFeatureKey, Boolean>): String =
        map.entries.joinToString(";") { "${it.key.name}=${it.value}" }

    fun decodeOverrides(raw: String?): Map<ProfileFeatureKey, Boolean> {
        if (raw.isNullOrBlank()) return emptyMap()
        val out = LinkedHashMap<ProfileFeatureKey, Boolean>()
        raw.split(';').forEach { token ->
            val parts = token.split('=')
            if (parts.size == 2) {
                val key = ProfileFeatureKey.entries.firstOrNull { it.name == parts[0].trim() }
                val value = parts[1].trim().toBooleanStrictOrNull()
                if (key != null && value != null) {
                    out[key] = value
                }
            }
        }
        return out
    }

    fun encodeLaunchCounts(map: Map<MiniAppId, Int>): String =
        map.entries.filter { it.value > 0 }.joinToString(";") { "${it.key.name}=${it.value}" }

    fun decodeLaunchCounts(raw: String?): Map<MiniAppId, Int> {
        if (raw.isNullOrBlank()) return emptyMap()
        val out = LinkedHashMap<MiniAppId, Int>()
        raw.split(';').forEach { token ->
            val parts = token.split('=')
            if (parts.size == 2) {
                val id = MiniAppId.entries.firstOrNull { it.name == parts[0].trim() }
                val count = parts[1].trim().toIntOrNull()
                if (id != null && count != null && count >= 0) {
                    out[id] = count
                }
            }
        }
        return out
    }

    fun encodePinned(set: Set<MiniAppId>): String =
        set.joinToString(",") { it.name }

    fun decodePinned(raw: String?): Set<MiniAppId> {
        if (raw.isNullOrBlank()) return emptySet()
        return raw.split(',')
            .mapNotNull { token -> MiniAppId.entries.firstOrNull { it.name == token.trim() } }
            .toSet()
    }
}
