package com.example.core.miniapp

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Hub
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.R
import com.example.core.designsystem.MiniAppAccentPalette
import com.example.core.designsystem.MiniAppAccentTokens
import com.example.core.designsystem.MobantLayoutClass
import com.example.core.designsystem.MobantMiniAppAccents
import com.example.core.profile.ProfileFeatureGroup
import com.example.ui.browser.BrowserMiniAppScreen
import com.example.ui.camera.CameraMiniAppScreen
import com.example.ui.editor.ImageEditorMiniAppScreen
import com.example.ui.files.FileManagerMiniAppScreen
import com.example.ui.hub.GuideDocsMiniAppScreen
import com.example.ui.hub.HubMiniAppScreen
import com.example.ui.mcp.McpServersMiniAppScreen
import com.example.ui.papihost.PapiHostHubMiniAppScreen
import com.example.ui.pdfeditor.PdfEditorMiniAppScreen
import com.example.ui.profile.ProfileSettingsScreen
import com.example.ui.remote.RemoteServersMiniAppScreen
import com.example.ui.texteditor.TextEditorMiniAppScreen
import com.example.ui.tutorials.TutorialsMiniAppScreen
import com.example.ui.updater.UpdaterMiniAppScreen
import com.example.ui.viewmodel.MobantUiState
import com.example.ui.viewmodel.MobantViewModel

/**
 * Runtime context passed to every registered [MiniAppModule] by the host shell.
 * New mini-apps can depend on this contract without modifying [com.example.ui.MobantApp]
 * or [com.example.ui.hub.HubMiniAppScreen].
 */
data class MiniAppHostContext(
    val uiState: MobantUiState,
    val viewModel: MobantViewModel,
    val isDarkTheme: Boolean,
) {
    fun navigateTo(id: MiniAppId) = viewModel.navigateTo(id)
}

/**
 * Single self-contained registration unit for a MOBANT mini-application.
 * Implement this interface and add it to [MiniAppRegistry.modules] to automatically
 * surface the mini-app in Navigation, Hub cards, badges, and screen routing.
 */
/**
 * Logical grouping used by Hub launchers and the All-Apps switcher sheet.
 */
enum class MiniAppCategory(
    val displayTitle: String,
    val sortOrder: Int,
) {
    CAPTURE("Capture & Record", 0),
    STUDIOS("Creative Studios", 1),
    WORKSPACE("Files & Remote", 2),
    SYSTEM("System & Docs", 3),
}

/**
 * Computes capped navigation bar/rail slots so persistent navigation remains clean
 * (max 5 items on phone, 6 on medium, 7 on expanded) regardless of total mini-apps registered.
 */
data class NavSlotAllocation(
    val visibleMiddleModules: List<MiniAppModule>,
    val overflowModules: List<MiniAppModule>,
    val isActiveInOverflow: Boolean,
    val hasOverflowBadge: Boolean,
)

object MiniAppNavigationPolicy {
    fun maxPinnedMiddleSlots(layoutClass: MobantLayoutClass): Int = when (layoutClass) {
        MobantLayoutClass.Compact -> 2   // Hub + 2 + More + Profile = 5 total (M3 max)
        MobantLayoutClass.Medium -> 3    // Hub + 3 + More + Profile = 6 total
        MobantLayoutClass.Expanded -> 4  // Hub + 4 + More + Profile = 7 total
    }

    fun allocateSlots(
        orderedMiddleModules: List<MiniAppModule>,
        layoutClass: MobantLayoutClass,
        activeMiniApp: MiniAppId,
        badgeCheck: (MiniAppModule) -> Boolean = { false },
    ): NavSlotAllocation {
        val maxSlots = maxPinnedMiddleSlots(layoutClass)
        val visible = orderedMiddleModules.take(maxSlots)
        val overflow = orderedMiddleModules.drop(maxSlots)
        val activeInOverflow = overflow.any { it.id == activeMiniApp }
        val overflowBadge = overflow.any(badgeCheck)
        return NavSlotAllocation(
            visibleMiddleModules = visible,
            overflowModules = overflow,
            isActiveInOverflow = activeInOverflow,
            hasOverflowBadge = overflowBadge,
        )
    }
}

interface MiniAppModule {
    val id: MiniAppId
    @get:StringRes val navLabelRes: Int
    val selectedIcon: ImageVector
    val unselectedIcon: ImageVector
    val descriptor: MiniAppDescriptor?
        get() = null
    val showInNavigation: Boolean
        get() = true
    val featureGroup: ProfileFeatureGroup
        get() = ProfileFeatureGroup.SHELL
    val category: MiniAppCategory
        get() = MiniAppCategory.SYSTEM
    val accentPalette: MiniAppAccentPalette?
        get() = null

    fun hasBadge(uiState: MobantUiState): Boolean = false

    @Composable
    fun accent(isDarkTheme: Boolean): MiniAppAccentTokens =
        accentPalette?.resolve(isDarkTheme) ?: MiniAppAccentTokens(
            containerStart = MaterialTheme.colorScheme.primary,
            containerEnd = MaterialTheme.colorScheme.tertiary,
            iconTint = MaterialTheme.colorScheme.onPrimary,
            softChipBg = MaterialTheme.colorScheme.surfaceVariant,
            shortLabel = descriptor?.title ?: "MOBANT",
        )

    @Composable
    fun Content(hostContext: MiniAppHostContext, modifier: Modifier)
}

object HubMiniAppModule : MiniAppModule {
    override val id = MiniAppId.HUB
    override val navLabelRes = R.string.nav_hub
    override val selectedIcon = Icons.Filled.Dashboard
    override val unselectedIcon = Icons.Outlined.Dashboard

    @Composable
    override fun Content(hostContext: MiniAppHostContext, modifier: Modifier) {
        HubMiniAppScreen(
            uiState = hostContext.uiState,
            viewModel = hostContext.viewModel,
            isDarkTheme = hostContext.isDarkTheme,
            modifier = modifier,
        )
    }
}

object CameraMiniAppModule : MiniAppModule {
    override val id = MiniAppId.CAMERA
    override val navLabelRes = R.string.nav_camera
    override val selectedIcon = Icons.Filled.CameraAlt
    override val unselectedIcon = Icons.Outlined.CameraAlt
    override val featureGroup = ProfileFeatureGroup.CAMERA
    override val category = MiniAppCategory.CAPTURE
    override val accentPalette = MobantMiniAppAccents.Camera
    override val descriptor = MiniAppDescriptor(
        id = MiniAppId.CAMERA,
        title = "Camera & QR",
        shortDescription = "CameraX photo/video capture with selectable quality, zoom, focus, and offline QR decoding.",
        capabilities = listOf("Photo & Video Quality", "Zoom & Focus", "Live QR Scan", "Folder Targeting"),
    )

    @Composable
    override fun Content(hostContext: MiniAppHostContext, modifier: Modifier) {
        CameraMiniAppScreen(
            uiState = hostContext.uiState,
            viewModel = hostContext.viewModel,
            modifier = modifier,
        )
    }
}

object FilesMiniAppModule : MiniAppModule {
    override val id = MiniAppId.FILES
    override val navLabelRes = R.string.nav_files
    override val selectedIcon = Icons.Filled.Folder
    override val unselectedIcon = Icons.Outlined.Folder
    override val featureGroup = ProfileFeatureGroup.FILES
    override val category = MiniAppCategory.WORKSPACE
    override val accentPalette = MobantMiniAppAccents.Files
    override val descriptor = MiniAppDescriptor(
        id = MiniAppId.FILES,
        title = "File Manager",
        shortDescription = "Adaptive split-pane Workspace browser, SAF tablet folder mounter, inline editor, and Photo Picker importer.",
        capabilities = listOf("Workspace Tree", "SAF Folders", "Inline Preview & Edit", "Share & Export"),
    )

    @Composable
    override fun Content(hostContext: MiniAppHostContext, modifier: Modifier) {
        FileManagerMiniAppScreen(
            uiState = hostContext.uiState,
            viewModel = hostContext.viewModel,
            modifier = modifier,
        )
    }
}

object ImageEditorMiniAppModule : MiniAppModule {
    override val id = MiniAppId.IMAGE_EDITOR
    override val navLabelRes = R.string.nav_image_editor
    override val selectedIcon = Icons.Filled.AutoFixHigh
    override val unselectedIcon = Icons.Outlined.AutoFixHigh
    override val featureGroup = ProfileFeatureGroup.IMAGE_EDITOR
    override val category = MiniAppCategory.STUDIOS
    override val accentPalette = MobantMiniAppAccents.ImageEditor
    override val descriptor = MiniAppDescriptor(
        id = MiniAppId.IMAGE_EDITOR,
        title = "Image Editor",
        shortDescription = "Expert non-destructive photo manipulation with exposure/color grading, film presets, live RGB histogram, crop/straighten, redaction markup, and multi-format export.",
        capabilities = listOf("Tone & Color Grading", "10 Filter Presets", "Crop & Transform", "Markup & Redact"),
    )

    @Composable
    override fun Content(hostContext: MiniAppHostContext, modifier: Modifier) {
        ImageEditorMiniAppScreen(
            uiState = hostContext.uiState,
            viewModel = hostContext.viewModel,
            modifier = modifier,
        )
    }
}

object PdfEditorMiniAppModule : MiniAppModule {
    override val id = MiniAppId.PDF_EDITOR
    override val navLabelRes = R.string.nav_pdf_editor
    override val selectedIcon = Icons.Filled.PictureAsPdf
    override val unselectedIcon = Icons.Outlined.PictureAsPdf
    override val featureGroup = ProfileFeatureGroup.PDF_EDITOR
    override val category = MiniAppCategory.STUDIOS
    override val accentPalette = MobantMiniAppAccents.PdfEditor
    override val descriptor = MiniAppDescriptor(
        id = MiniAppId.PDF_EDITOR,
        title = "PDF Studio",
        shortDescription = "Organize, annotate, destructively redact, inspect COS internals, and audit custom MOBANT tutorial PDF formats offline.",
        capabilities = listOf("Page Organizer & Redact", "COS & Privacy Inspector", "Layer X-Ray & Patch Lab", "2-PDF Diff & Reports"),
    )

    @Composable
    override fun Content(hostContext: MiniAppHostContext, modifier: Modifier) {
        PdfEditorMiniAppScreen(
            uiState = hostContext.uiState,
            viewModel = hostContext.viewModel,
            modifier = modifier,
        )
    }
}

object TextEditorMiniAppModule : MiniAppModule {
    override val id = MiniAppId.TEXT_EDITOR
    override val navLabelRes = R.string.nav_text_editor
    override val selectedIcon = Icons.Filled.EditNote
    override val unselectedIcon = Icons.Outlined.EditNote
    override val featureGroup = ProfileFeatureGroup.FILES
    override val category = MiniAppCategory.STUDIOS
    override val accentPalette = MobantMiniAppAccents.TextEditor
    override val descriptor = MiniAppDescriptor(
        id = MiniAppId.TEXT_EDITOR,
        title = "Text Studio",
        shortDescription = "Warm editorial Markdown & plain text editor with live Compose preview, format bar, find & replace, word stats, and SAF device access.",
        capabilities = listOf("Live Markdown Preview", "SAF & Local Library", "Find & Replace", "Draft Recovery"),
    )

    @Composable
    override fun Content(hostContext: MiniAppHostContext, modifier: Modifier) {
        TextEditorMiniAppScreen(
            viewModel = hostContext.viewModel,
            isDarkTheme = hostContext.isDarkTheme,
            modifier = modifier,
        )
    }
}

object RemoteServersMiniAppModule : MiniAppModule {
    override val id = MiniAppId.REMOTE_SERVERS
    override val navLabelRes = R.string.nav_remote_servers
    override val selectedIcon = Icons.Filled.Dns
    override val unselectedIcon = Icons.Outlined.Dns
    override val featureGroup = ProfileFeatureGroup.FILES
    override val category = MiniAppCategory.WORKSPACE
    override val accentPalette = MobantMiniAppAccents.RemoteServers
    override val descriptor = MiniAppDescriptor(
        id = MiniAppId.REMOTE_SERVERS,
        title = "Remote Servers",
        shortDescription = "Connect to remote servers via SFTP, SSH, and HTTPS with Keystore-encrypted keys, biometric unlock, and TOFU host-key pinning.",
        capabilities = listOf("SFTP File Bridge", "SSH Snippets", "HTTPS Probes", "Keystore & TOFU"),
    )

    @Composable
    override fun Content(hostContext: MiniAppHostContext, modifier: Modifier) {
        RemoteServersMiniAppScreen(
            uiState = hostContext.uiState,
            viewModel = hostContext.viewModel,
            modifier = modifier,
        )
    }
}

object McpServersMiniAppModule : MiniAppModule {
    override val id = MiniAppId.MCP_SERVERS
    override val navLabelRes = R.string.nav_mcp_servers
    override val selectedIcon = Icons.Filled.Extension
    override val unselectedIcon = Icons.Outlined.Extension
    override val featureGroup = ProfileFeatureGroup.FILES
    override val category = MiniAppCategory.WORKSPACE
    override val accentPalette = MobantMiniAppAccents.McpServers
    override val descriptor = MiniAppDescriptor(
        id = MiniAppId.MCP_SERVERS,
        title = "MCP Servers",
        shortDescription = "Model Context Protocol client for Streamable HTTP and SSH-tunneled stdio servers with Safe Mode, OAuth 2.1 PKCE, and TOFU pinning.",
        capabilities = listOf("Tool Inspector", "Resources & Prompts", "Safe Mode Guard", "HTTP & SSH stdio"),
    )

    override fun hasBadge(uiState: MobantUiState): Boolean =
        uiState.mcpServers.servers.any {
            it.status == com.example.data.mcp.McpServerStatus.AUTH_REQUIRED.name ||
                it.status == com.example.data.mcp.McpServerStatus.FAILED.name
        }

    @Composable
    override fun Content(hostContext: MiniAppHostContext, modifier: Modifier) {
        McpServersMiniAppScreen(
            uiState = hostContext.uiState,
            viewModel = hostContext.viewModel,
            isDarkTheme = hostContext.isDarkTheme,
            modifier = modifier,
        )
    }
}

object PapiHostHubMiniAppModule : MiniAppModule {
    override val id = MiniAppId.PAPIHOST_HUB
    override val navLabelRes = R.string.nav_papihost_hub
    override val selectedIcon = Icons.Filled.Hub
    override val unselectedIcon = Icons.Outlined.Hub
    override val featureGroup = ProfileFeatureGroup.FILES
    override val category = MiniAppCategory.WORKSPACE
    override val accentPalette = MobantMiniAppAccents.PapiHostHub
    override val descriptor = MiniAppDescriptor(
        id = MiniAppId.PAPIHOST_HUB,
        title = "PapiHost Hub",
        shortDescription = "Dedicated Agent Hub companion for applh.com/mcp: standards KB, roadmap, AGENTS.md export, safe workspace sync, cloud stubs, and signed share links.",
        capabilities = listOf("Standards KB", "Roadmap & Votes", "Cloud Sync & Offload", "Signed Share Links"),
    )

    override fun hasBadge(uiState: MobantUiState): Boolean =
        (uiState.papiHostHub.digest?.pendingReviewCount ?: 0) > 0

    @Composable
    override fun Content(hostContext: MiniAppHostContext, modifier: Modifier) {
        PapiHostHubMiniAppScreen(
            uiState = hostContext.uiState,
            viewModel = hostContext.viewModel,
            modifier = modifier,
        )
    }
}

object TutorialsMiniAppModule : MiniAppModule {
    override val id = MiniAppId.TUTORIALS
    override val navLabelRes = R.string.nav_tutorials
    override val selectedIcon = Icons.Filled.AutoStories
    override val unselectedIcon = Icons.Outlined.AutoStories
    override val featureGroup = ProfileFeatureGroup.TUTORIALS
    override val category = MiniAppCategory.CAPTURE
    override val accentPalette = MobantMiniAppAccents.Tutorials
    override val descriptor = MiniAppDescriptor(
        id = MiniAppId.TUTORIALS,
        title = "Tutorials",
        shortDescription = "Step-by-step tutorial slideshow builder with live screen capture, configurable camera video streams, video frame extraction, and PDF/Markdown export.",
        capabilities = listOf("Screen & Camera Capture", "Video Frame Extractor", "Spotlight Callouts", "PDF & Markdown Export"),
    )

    @Composable
    override fun Content(hostContext: MiniAppHostContext, modifier: Modifier) {
        TutorialsMiniAppScreen(
            uiState = hostContext.uiState,
            viewModel = hostContext.viewModel,
            modifier = modifier,
        )
    }
}

object BrowserMiniAppModule : MiniAppModule {
    override val id = MiniAppId.BROWSER
    override val navLabelRes = R.string.nav_browser
    override val selectedIcon = Icons.Filled.Public
    override val unselectedIcon = Icons.Outlined.Public
    override val featureGroup = ProfileFeatureGroup.TUTORIALS
    override val category = MiniAppCategory.CAPTURE
    override val accentPalette = MobantMiniAppAccents.Browser
    override val descriptor = MiniAppDescriptor(
        id = MiniAppId.BROWSER,
        title = "Browser",
        shortDescription = "Built-in WebView browser to snap webpage screenshots directly into Tutorials and download multimedia links to the Workspace.",
        capabilities = listOf("Snap to Tutorial", "Snap & Scroll", "Find Media & Batch Download", "Bookmarks & Privacy"),
    )

    @Composable
    override fun Content(hostContext: MiniAppHostContext, modifier: Modifier) {
        BrowserMiniAppScreen(
            uiState = hostContext.uiState,
            viewModel = hostContext.viewModel,
            modifier = modifier,
        )
    }
}

object UpdatesMiniAppModule : MiniAppModule {
    override val id = MiniAppId.UPDATES
    override val navLabelRes = R.string.nav_updates
    override val selectedIcon = Icons.Filled.SystemUpdate
    override val unselectedIcon = Icons.Outlined.SystemUpdate
    override val featureGroup = ProfileFeatureGroup.UPDATES_DOCS
    override val accentPalette = MobantMiniAppAccents.Updates
    override val descriptor = MiniAppDescriptor(
        id = MiniAppId.UPDATES,
        title = "Updates",
        shortDescription = "Detects new GitHub Release builds automatically, compares installed versions, and launches 1-tap APK upgrades.",
        capabilities = listOf("Auto Version Check", "Release Notes", "1-Tap APK Upgrade", "Workspace Save"),
    )

    override fun hasBadge(uiState: MobantUiState): Boolean = uiState.updater.updateAvailable

    @Composable
    override fun Content(hostContext: MiniAppHostContext, modifier: Modifier) {
        UpdaterMiniAppScreen(
            uiState = hostContext.uiState,
            viewModel = hostContext.viewModel,
            modifier = modifier,
        )
    }
}

object DocsMiniAppModule : MiniAppModule {
    override val id = MiniAppId.DOCS
    override val navLabelRes = R.string.nav_docs
    override val selectedIcon = Icons.Filled.MenuBook
    override val unselectedIcon = Icons.Outlined.MenuBook
    override val featureGroup = ProfileFeatureGroup.UPDATES_DOCS
    override val accentPalette = MobantMiniAppAccents.Docs
    override val descriptor = MiniAppDescriptor(
        id = MiniAppId.DOCS,
        title = "Guide & Docs",
        shortDescription = "Tablet APK install walkthrough plus live User, Developer, and AI Agent specifications.",
        capabilities = listOf("APK Install Guide", "User Manual", "Developer Spec", "Agent Contract"),
    )

    @Composable
    override fun Content(hostContext: MiniAppHostContext, modifier: Modifier) {
        GuideDocsMiniAppScreen(
            uiState = hostContext.uiState,
            viewModel = hostContext.viewModel,
            modifier = modifier,
        )
    }
}

object ProfileSettingsMiniAppModule : MiniAppModule {
    override val id = MiniAppId.PROFILE_SETTINGS
    override val navLabelRes = R.string.nav_profile
    override val selectedIcon = Icons.Filled.Tune
    override val unselectedIcon = Icons.Outlined.Tune
    override val showInNavigation: Boolean = true

    override fun hasBadge(uiState: MobantUiState): Boolean = uiState.profile.customizedCount > 0

    @Composable
    override fun Content(hostContext: MiniAppHostContext, modifier: Modifier) {
        ProfileSettingsScreen(
            uiState = hostContext.uiState,
            viewModel = hostContext.viewModel,
            modifier = modifier,
        )
    }
}
