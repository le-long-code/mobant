package com.example.ui.hub

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Android
import androidx.compose.material.icons.filled.AttachMoney
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.example.core.profile.ProfileFeatureGroup
import com.example.ui.profile.ProfileUpgradeHintPill
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.viewmodel.MobantUiState
import com.example.ui.viewmodel.MobantViewModel

@Composable
fun GuideDocsMiniAppScreen(
    uiState: MobantUiState,
    viewModel: MobantViewModel,
    modifier: Modifier = Modifier,
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    val clipboard = LocalClipboardManager.current
    val showDevTabs = uiState.profile.features.docsDeveloperTabs

    val tabs = if (showDevTabs) {
        listOf(
            "Tablet APK Install" to Icons.Filled.Android,
            "User Guide" to Icons.Filled.MenuBook,
            "Developer Guide" to Icons.Filled.Code,
            "AI Agent Spec" to Icons.Filled.SmartToy,
            "AI Cost Analysis" to Icons.Filled.AttachMoney,
            "Patch Strategy" to Icons.Filled.Layers,
        )
    } else {
        listOf(
            "Quick Start" to Icons.Filled.Android,
            "User Guide" to Icons.Filled.MenuBook,
        )
    }
    val safeTab = selectedTab.coerceIn(0, tabs.lastIndex)

    Column(modifier = modifier.fillMaxSize()) {
        PrimaryScrollableTabRow(
            selectedTabIndex = safeTab,
            edgePadding = 12.dp,
        ) {
            tabs.forEachIndexed { index, (title, icon) ->
                Tab(
                    selected = safeTab == index,
                    onClick = { selectedTab = index },
                    text = { Text(title, maxLines = 1) },
                    icon = { Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    modifier = Modifier.testTag("docs_tab_$index"),
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when (safeTab) {
                0 -> TabletApkInstallGuideSection(onCopy = { clipboard.setText(AnnotatedString(it)) })
                1 -> UserGuideSection()
                2 -> DeveloperGuideSection()
                3 -> AgentContractSection()
                4 -> CostAnalysisSection()
                else -> PatchStrategySection(onCopy = { clipboard.setText(AnnotatedString(it)) })
            }

            if (!showDevTabs) {
                ProfileUpgradeHintPill(
                    text = "Developer Guide, AI Agent Spec, Cost Analysis, and Patch Strategy are hidden on this profile.",
                    onAction = { viewModel.openProfileSettings(ProfileFeatureGroup.UPDATES_DOCS) },
                )
            }
        }
    }
}

@Composable
private fun TabletApkInstallGuideSection(onCopy: (String) -> Unit) {
    DocSectionCard(
        title = "1. Get & Update MOBANT on Your Tablet",
        bullets = listOf(
            "Push to GitHub (Recommended): .github/workflows/build-apk.yml runs Node.js 24 actions and Gradle 9.9.4 to compile a download-optimized arm64-v8a mobant.apk (~34 MB, down from ~69 MB), sign it consistently from the DEBUG_KEYSTORE_BASE64 Repository secret (with debug.keystore.base64 fallback and SHA256 verification), bump version (1.0.<run>), and publish directly to GitHub Releases.",
            "In-App Updates Mini-App: Automatically checks your GitHub repo releases, compares installed version code/SemVer, shows release notes, and saves APKs to Workspace (open via Files, Downloads, or Obtainium).",
            "Direct Browser / Obtainium: Bookmark /releases/latest/download/mobant.apk or add the repo URL in Obtainium for automatic updates.",
            "AI Studio Downloads: Enable 'Desktop site' on tablet to reveal Settings -> APK/AAB, Download ZIP, or WebUSB. Note: debug.keystore.base64 is hidden in AI Studio and omitted from ZIP exports, and AI Studio builds stay at versionCode 1.",
        ),
    )

    DocSectionCard(
        title = "2. Sideload, Update & Troubleshooting",
        bullets = listOf(
            "Tap mobant.apk in Files, browser Downloads, or Obtainium. If prompted about unknown apps, tap Settings -> Allow from this source -> go back -> Install.",
            "Play Protect or Samsung Auto Blocker: Tap More details -> Install anyway for Play Protect, or temporarily pause Settings -> Security and privacy -> Auto Blocker on Galaxy Tabs.",
            "Forced uninstall on update: Check that DEBUG_KEYSTORE_BASE64 is a Repository secret (not Environment secret) and SHA256 matches in Actions logs. Also avoid downgrading from GitHub (1.0.<run>) to AI Studio (versionCode 1).",
            "Consistent CI signing lets future GitHub Releases update in place without losing Workspace files, SAF folder pins, image edit recipes, or Tutorial projects.",
            "Optional local build commands:",
        ),
    )

    CodeSnippetCard(
        code = "./gradlew :app:assembleDebug\nadb install -r app/build/outputs/apk/debug/app-debug.apk",
        onCopy = { onCopy("./gradlew :app:assembleDebug && adb install -r app/build/outputs/apk/debug/app-debug.apk") },
    )

    DocSectionCard(
        title = "3. Android 17+ Tablet Behavior Checklist",
        bullets = listOf(
            "No locked portrait orientation: Rotate freely or run MOBANT in split-screen / desktop windowing.",
            "No broad storage prompts: Uses Scoped Workspace, SAF Folder Picker, and zero-permission Photo Picker.",
            "Repository reference: Full guide lives at docs/USER_GUIDE.md.",
        ),
    )
}

@Composable
private fun UserGuideSection() {
    DocSectionCard(
        title = "Camera & QR Mini-App",
        bullets = listOf(
            "Photo Mode: Captures full JPEGs with flash, camera switch, zoom, and exposure controls straight into the active Workspace folder.",
            "Video Mode: Records MP4 clips with selectable quality (480p SD, 720p HD, 1080p FHD, 4K UHD) and opt-in microphone audio.",
            "QR Scan Mode: Decodes QR/DataMatrix/Aztec payloads completely offline and saves structured mobant.qr.v1 JSON files.",
            "Cross-App Handoff: Tap 'Open in Files' or the Latest Artifact pill to inspect, edit, or share immediately.",
        ),
    )

    DocSectionCard(
        title = "File Manager Mini-App",
        bullets = listOf(
            "Workspace Tab: Browse /captures, /qr_scans, /notes, /imports, /tutorials, or create custom folders.",
            "Tablet Folders (SAF) Tab: Pin Downloads, Documents, or SD/USB folders persistently across restarts.",
            "Archives (ZIP / 7Z): Safely inspect and extract archives (including password-protected files with path-traversal protection) into Workspace or SAF folders.",
            "Inline Inspector: Preview photos, open videos/PDFs, edit Markdown/JSON/Text inline, rename, delete, or share via FileProvider.",
            "Capture Here: Jump from any File Manager folder straight into Camera pre-targeted to that folder.",
        ),
    )

    DocSectionCard(
        title = "Image Editor & Batch Image Editor",
        bullets = listOf(
            "Non-Destructive Editing (Room v4+): Saves adjustments, 10 filter presets, crops, transforms, markup strokes, and text overlays in image_edit_recipes with Undo/Redo and Compare Original.",
            "Live Histogram & Export: Toggle RGB/luma histogram and export PNG, JPEG, or WEBP across resize presets (Original up to 800 px).",
            "Batch Processor: Apply current recipe or filter preset, resize, format/quality, watermarks, and Workspace/SAF output to multiple images at once.",
            "Batch Redact Sensitive Text: Toggle offline ML Kit OCR redaction (Blur Mosaic or Solid Bar) to mask emails, secrets/tokens, cards, phones, and IPv4 addresses.",
        ),
    )

    DocSectionCard(
        title = "Tutorials Mini-App (Slideshow Builder)",
        bullets = listOf(
            "Dedicated Record & Edit Panels: Auto-opens Record mode during live capture with a large latest-screenshot preview, #index-only thumbnails (tap to pin + LIVE #N return), Hide/Delete quick actions, and pinned Snap/Pause/Stop controls.",
            "Split-Screen Sidebar (< 360dp): Collapses secondary chrome into a vertical 1–2 column thumbnail grid with icon-only 48dp transport buttons; Edit mode tucks reorder arrows behind a Reorder toggle chip and keeps a live return banner when recording.",
            "9 Input Sources: Live Screen Capture (MediaProjection + Quick Settings tile), Camera Video Stream, Video File Extractor, Workspace Videos, Photo Picker, Workspace Photos, Clipboard Paste, SAF Documents, and 1280x720 Title Cards.",
            "Smart Capture Filters & Guardrails: Tap 'Smart' for Mask Status Bar, Skip Revisits (A→B→A), Settle Filter, Skip Blanks, Auto-Spotlight, Soft Step Cap (50/100/200/Off), and Idle Auto-Pause (2m/3m/5m/Off).",
            "Smart Slide Triage: Scan decks for BLANK, DUP, REVISIT, and BURST slides; non-destructively Exclude Selected (with Undo banner), Restore/Purge, apply batch Auto-Focus, and bulk Index Text (OCR).",
            "Offline OCR Search & Privacy: Bundled ML Kit (16.0.1) powers filmstrip search (OCR badge), Auto-Focus diff callouts, headline suggestions (Use as Title), Copy Text, and Redact PII (Blur Mosaic or Solid Bar).",
            "Slideshow Player & Fullscreen Mode: Interactive seek scrubber with live #index preview, collapsible filmstrip, searchable Overview Grid (G/O, filter by Spotlight/Notes/OCR/#number and Level 0–100), pinch/double-tap zoom, Auto-Play (2s–10s + loop, P), Spotlight toggle (S), and true immersive Fullscreen Presentation Mode (F) hiding system bars and keeping the screen awake.",
            "Slide Levels (0–100) & Filters: Default 0; batch/single Safe Zones sets rounded free-zone area % (CROWDED sets 0, failures unchanged), plus manual Step Editor slider (0/25/50/75/100 presets & Match Zone). Filter independently by level range in the Filmstrip, Overview Grid, and Export Dialog (with Use Filmstrip Range shortcut).",
            "Slide Tree Hierarchy (H1–H6): Organize decks with H1–H6 heading levels and chapter dividers, capped indentation, collapse/expand, Tree/Flat view, Branch Scope filtering in Filmstrip & Overview Grid, subtree move, and safe promote-vs-delete prompts.",
            "Subject Cutouts (Transparent WebP): Manually extract foreground subject silhouettes on-device via unbundled ML Kit Subject Segmentation (adjustable confidence threshold, edge-margin & OCR pruning), inspect contour overlays, and export Cutouts ZIP (LOSSLESS/LOSSY_90/LOSSY_80).",
            "PDF, Markdown, ZIP, Cropped ZIP & Cutouts ZIP Export: Export PDF & MD, ZIP Archive, PDF, MD & ZIP, Cropped ZIP (free-zone cropped PNG/JPEG images + index.json sidecar), or Cutouts ZIP (transparent WebP silhouettes + mobant.subject_cutouts/v1 index.json). All formats filter by level range and record level metadata in Markdown and embedded repo manifests.",
        ),
    )

    DocSectionCard(
        title = "Browser Mini-App (Web Capture & Media Downloads)",
        bullets = listOf(
            "Snap to Tutorials: Pinned Active Tutorial Quick-Snap bar saves viewport PNGs (Snap) or sequential sections (Snap & Scroll) with optional URL attribution, duplicate skip, and offline PII checks.",
            "Media Scanner & Downloads: Tap Find Media to batch-download images, video, audio, or file links via OkHttp straight into /imports/downloads, or long-press any image/link.",
            "Safe Browsing & Privacy: HTTPS-first URL guard, cleartext HTTP prompt, up to 3 lightweight tabs, Room bookmarks & download history, Desktop View toggle, Privacy Mode, and 1-tap Clear Cookies.",
        ),
    )

    DocSectionCard(
        title = "Updates Mini-App (GitHub Releases)",
        bullets = listOf(
            "Auto-configured from DEFAULT_GITHUB_REPO in CI builds, or set any public owner/repo URL manually.",
            "Navigation badge alerts you when a newer GitHub Release is available; download to Workspace, launch 1-tap upgrade, or open Releases in browser.",
        ),
    )
}

@Composable
private fun DeveloperGuideSection() {
    DocSectionCard(
        title = "Architecture & Android 17+ (API 37) Compliance",
        bullets = listOf(
            "Plugin Registry: Registered MiniAppModule entries (including BrowserMiniAppModule) auto-wire navigation, Hub cards, badges, and routing.",
            "Adaptive UI: NavigationSuiteScaffold + BoxWithConstraints split-pane (>=720dp) and sidebar (<360dp) layouts support Android 17+ unrestricted resizability.",
            "Browser Mini-App (0 MB APK Added): Built-in WebView with strict WebSettings (no file/content access, no JS bridge, Safe Browsing on API 26+), pure-Kotlin BrowserUrlAndMediaUtils, one-shot DOM media scan, and OkHttp downloads to /imports/downloads.",
            "Tutorials UX & Immersive Player: TutorialWorkspaceMode switches between TutorialRecordingPanel and Edit mode; TutorialSlideshowPlayer + TutorialSlideshowOverlays combine instant far-jumps, scrubber, Overview Grid, zoom gestures, WindowInsetsControllerCompat fullscreen, and FLAG_KEEP_SCREEN_ON with DisposableEffect cleanup.",
            "Smart Capture Pipeline: TutorialCaptureService handles ACTION_UPDATE_SMART_CONFIG live, running PerceptualFrameHasher (system-bar mask, blank/settle/diff) + RollingSignatureWindow (A→B→A revisit detection).",
            "Triage & Offline OCR: TutorialSlideTriage runs two-pass slide analysis; OcrAndRedactionEngine wraps bundled ML Kit Text Recognition 16.0.1 + pure-Kotlin regex PII classifier and redactor (reused by ImageBatchProcessor).",
            "Persistence (Room v18 + KSP): MIGRATION_14_15 added browser_bookmarks and browser_downloads; MIGRATION_15_16 added local_users, workspaces, workspace_memberships, and workspaceId scoping; MIGRATION_16_17 added mcp_servers, mcp_cached_capabilities, and mcp_activity_logs; MIGRATION_17_18 added spatialDx/spatialDy/spatialDz to tutorial_steps.",
            "Slide Levels & Cropped Free-Zone ZIP: SlideLevel & FreeZoneCropMath centralize rounding, clamping, and >=1x1 safe crop bounds; TutorialCroppedZoneZipExporter streams EXIF-aware PNG/JPEG crops + mobant.cropped_zones/v1 index.json with immediate bitmap recycling; PdfRepoHashAndJson appends |L<n> only when level != 0 for backward-compatible hashes.",
            "CI/CD & Testing: .github/workflows/build-apk.yml runs Node.js 24 actions, Gradle 9.9.4, and fail-closed DEBUG_KEYSTORE_BASE64 signing (keytool SHA256 verification; fails instead of random key generation). Full JVM + Robolectric test suite covers migrations through v18, RBAC, storage isolation, MCP codec/security/HTTP/OAuth/stdio, and PapiHost Hub sync.",
            "Multi-User Workspaces (v16) & MCP Client (v17): Local-only profiles (PBKDF2 PIN/biometric, RBAC roles separate from UI tier, workspaceId scoping + subfolders) and standalone MCP client (Streamable HTTP + OAuth 2.1 PKCE S256 + SSH-tunneled stdio via JSch, Safe Mode, redacted logs, ~0 MB native growth).",
            "Full documentation: See docs/DEVELOPER_GUIDE.md, docs/MULTI_USER_WORKSPACE_PLAN.md, docs/MCP_SERVERS_PLAN.md, and docs/BROWSER_MINI_APP_PLAN.md in the repository.",
        ),
    )

    DocSectionCard(
        title = "APK Size & GitHub Release Strategies",
        bullets = listOf(
            "Why Universal Debug Grew (~69 MB): Bundled ML Kit OCR (16.0.1) adds uncompressed libmlkit_google_ocr_pipeline.so across 4 ABIs (~39.4 MB) plus models (~1.2 MB); unminified debug DEX is ~24.7 MB.",
            "Active Rapid-Dev CI Build (~34 MB, -51%): CI passes -PmobantAbiFilters=arm64-v8a and -PmobantCompressNativeLibs=true (useLegacyPackaging) while keeping AI Studio local emulator builds universal and fast.",
            "Further Reduction Options: Convert large drawables to WebP (~1.5 MB saved), enable R8 + resource shrinking on release builds (~13–16 MB total offline), or switch to unbundled Play Services ML Kit (~6–10 MB total, requires Play Services).",
            "Older 32-bit Tablets & Play Store: Pass arm64-v8a,armeabi-v7a in CI if needed (+~3.3 MB), or publish an .aab bundle on Google Play for per-device ABI delivery.",
        ),
    )
}

@Composable
private fun AgentContractSection() {
    DocSectionCard(
        title = "AI Agent Native Specification (docs/AGENTS.md)",
        bullets = listOf(
            "App Identity: MOBANT (applicationId com.aistudio.mobant.k7vpxm, namespace com.example).",
            "Plugin & Handoff Protocol: Register new mini-apps via MiniAppModule; route cross-app jumps through MobantViewModel and log HandoffEventEntity.",
            "Storage, FGS & Migration Invariants: Never request MANAGE_EXTERNAL_STORAGE or READ_MEDIA_*; keep startForeground() before getMediaProjection(); Room is at v18 (MIGRATION_1_2..MIGRATION_17_18) with explicit migrations only.",
            "Browser Security: Enforce HTTPS-first validation, disable file/content access and JS bridges in WebView, and confine OkHttp downloads inside /imports/downloads.",
            "Offline ML Kit & Redaction: Use bundled text-recognition:16.0.1 locally; keep PII regex helpers pure Kotlin; Redact writes a new timestamped PNG so Coil reloads automatically.",
            "CI & APK Size Guardrails: Keep GitHub Actions on Node.js 24 tags, local gradle-wrapper.properties at 9.3.1, and preserve opt-in -PmobantAbiFilters / -PmobantCompressNativeLibs flags (CI ~34 MB arm64-v8a; local universal).",
            "Multi-User & MCP Guardrails (v16/v17): Scope DAO queries & files by workspaceId with trailing-separator checks; separate UI tier from RBAC (OWNER/EDITOR/VIEWER); keep Bearer/OAuth tokens in RemoteSecretVault (PKCE S256 + RFC 9728/8707, no passthrough); POSIX-quote SSH stdio args; enforce Safe Mode for non-read-only tools and redact mcp_activity_logs.",
            "Optional Cloud AI Extension: When requested, use Firebase AI Logic (Firebase.ai) + App Check with gemini-4-hydrogen (ThinkingLevel.LOW) and gemini-3.5-flash-lite fallback after local triage & redaction.",
        ),
    )
}

@Composable
private fun CostAnalysisSection() {
    DocSectionCard(
        title = "Annual AI Cost Estimation (300 Active Days/Yr)",
        bullets = listOf(
            "Current On-Device Baseline (CameraX, ZXing QR, Browser, Image Editor & Batch Processor, Smart Capture/Triage, Bundled ML Kit OCR & PII Redaction, zip4j, PDF/ZIP/Cropped-Zone Export, Room v18, Multi-User Workspaces, Standalone MCP Client, PapiHost Hub, Updater): $0 / year.",
            "Firebase AI Logic SDK + App Check: $0 platform markup (pay only for underlying Gemini tokens).",
            "Solo Operator (15 AI ops/day = 4,500/yr): $0/yr on AI Studio Free Tier, ~$4.29/yr on Flash-Lite, ~$11.60-$23.19/yr on Flash, ~$34.32/yr on Pro.",
            "5-User Team (100 AI ops/day = 30,000/yr): ~$28.33/yr on Flash-Lite, ~$76.47-$152.93/yr on Flash, ~$226.56/yr on Pro.",
            "25-User Field Team (500 AI ops/day = 150,000/yr): ~$141.63/yr on Flash-Lite, ~$382-$765/yr on Flash, ~$1,133/yr on Pro.",
        ),
    )

    DocSectionCard(
        title = "Token Optimization & Provider Best Practices",
        bullets = listOf(
            "Pre-filter locally with Smart Capture & TutorialSlideTriage (dHash, blank, burst, settle, revisit) before any AI upload ($0).",
            "Run bundled ML Kit OCR & PII redaction locally first so secrets never leave the device and text-only SOP rewrites cost less.",
            "Downscale upload copies of photos/slides to <=768x768 (258 tokens/tile) while keeping full resolution locally.",
            "Route primary reasoning to gemini-4-hydrogen (ThinkingLevel.LOW) and high-volume tagging/fallback to gemini-3.5-flash-lite (ThinkingLevel.MINIMAL).",
            "Enable Firebase App Check and bounded Schema.obj(...) JSON outputs to block abuse and cap token spend.",
            "Local Multi-User & Standalone MCP Client (Implemented): $0 / year (no LLM tokens). If Sprint 9A adds Gemini + MCP tool calling, attach only selected servers/tools per turn to avoid 4K–10K extra input tokens.",
            "Full breakdown & Vertex AI vs Developer API comparison: See docs/COST_ANALYSIS.md.",
        ),
    )
}

@Composable
private fun PatchStrategySection(onCopy: (String) -> Unit) {
    DocSectionCard(
        title = "Lossless Patch-Frame Strategy (docs/PATCH_STRATEGY.md)",
        bullets = listOf(
            "Scope: Applies strictly inside Repo PDF embedded assets (mobant_assets.zip). Standalone ZIP & Markdown exports always remain plain full images for universal portability.",
            "Star-Topology Keyframes: Anchors patches directly to periodic keyframes (default every 6 compatible steps). Decoding any step reads at most 2 images and isolates corruption.",
            "4 Benchmarked Modes: Full PNG baseline, Full Lossless WebP (API 30+ / PNG fallback on API 24–29), Single Dirty-Rect Bounding Box, and Alpha-Masked Sparse Patch.",
            "Alpha-Masked Patch Advantage: Zeroes unchanged pixels inside the bounding box to ARGB(0,0,0,0) so distant changes (e.g., top status bar clock + bottom button) still compress tightly.",
            "Automatic Guardrails: Forces FULL on dimension mismatch (FALLBACK_DIM), >85% dirty ratio (FALLBACK_NOISE), transparent-black pixel collision (FALLBACK_ALPHA_COLLISION), or <20% savings vs FULL (FALLBACK_GATE).",
        ),
    )

    DocSectionCard(
        title = "Pixel Integrity & Manifest v2 Invariants",
        bullets = listOf(
            "Why pixelSha256 Exists: Re-encoding a reconstructed Bitmap to PNG/WebP can yield different file bytes (zlib/metadata) even for identical pixels. Hashing raw ARGB_8888 pixels guarantees deterministic round-trip checks.",
            "No Premultiplied Drift: TutorialPatchCodec decodes with inPremultiplied = false and composites directly on IntArray buffers instead of Canvas blending.",
            "Backward Compatibility: PdfRepoCodec writes mobant.tutorial.manifest/v2 for non-PNG modes and reads both v1 and v2 seamlessly (missing fields default to FULL).",
        ),
    )

    CodeSnippetCard(
        code = "pixelSha256 = SHA-256(width_be32 || height_be32 || argb_pixels_be32...)\nkeepPatch   = patchBytes.size < fullBytes.size * (1.0 - 0.20)\nkeyframe    = every 6 compatible steps (star topology)",
        onCopy = {
            onCopy("pixelSha256 = SHA-256(width_be32 || height_be32 || argb_pixels_be32...)\nkeepPatch = patchBytes.size < fullBytes.size * (1.0 - 0.20)\nkeyframe = every 6 compatible steps (star topology)")
        },
    )

    DocSectionCard(
        title = "Opportunity Matrix & Benchmark Tips",
        bullets = listOf(
            "High dirty ratio (>60%): Photos or unrelated screens — Full Lossless WebP usually wins.",
            "Low dirty ratio (<15%) + high bbox ratio (>65%): Status bar clock + bottom action — Alpha-Masked Patch dramatically beats Dirty-Rect.",
            "Low dirty ratio (<15%) + low bbox ratio (<30%): Localized modal/toggle — Dirty-Rect and Alpha Patch perform similarly; compare encode/decode ms in the Benchmark dialog.",
            "Exportable Reports: Run 'Benchmark All 4 Strategies' from the Export Tutorial dialog and save JSON (mobant.patch_benchmark/v1) or CSV directly into /tutorials.",
        ),
    )
}

@Composable
private fun DocSectionCard(
    title: String,
    bullets: List<String>,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            bullets.forEach { bullet ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Text("•", color = MaterialTheme.colorScheme.primary)
                    Text(bullet, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
private fun CodeSnippetCard(
    code: String,
    onCopy: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = code,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFontFamily),
            )
            OutlinedButton(onClick = onCopy) {
                Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Copy Command")
            }
        }
    }
}
