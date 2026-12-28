# MOBANT Developer Guide

This document describes the architecture, Android 17+ (API 37) engineering standards, CI/CD pipeline, and extension points for **MOBANT**.

---

## 1. Platform & Toolchain Baseline

- **Language & UI:** Kotlin `2.4.21` + Jetpack Compose (BOM `2026.06.01`) + Material 3
- **SDK Targets:** `compileSdk = 37` (`minorApiLevel = 0`), `targetSdk = 37` (Android 17+), `minSdk = 24`
- **Key Bundled Libraries (`gradle/libs.versions.toml`):**
  - **Persistence:** Room `2.7.0` (`room-runtime`, `room-ktx`, `room-compiler` via KSP `2.3.14`) + DataStore Preferences
  - **Media & Vision:** CameraX `1.5.0`, ZXing Core `3.5.3` (offline QR/DataMatrix/Aztec), **ML Kit Text Recognition `16.0.1`** (`com.google.mlkit:text-recognition`, bundled Latin model—100% offline, no Play Services download or cloud API key)
  - **Archives:** `zip4j` `2.11.5` (ZIP/7Z inspection & extraction with password and path-traversal protection)
- **Build System:**
  - AGP `9.1.1` (with built-in Kotlin support), Version Catalog (`gradle/libs.versions.toml`), KSP `2.3.14`
  - **CI Gradle Version:** Gradle **`9.9.4`** via `gradle/actions/setup-gradle@v6` (default enhanced caching)
  - **Local Wrapper:** `gradle/wrapper/gradle-wrapper.properties` stays at `9.3.1` for AI Studio container cache compatibility; run `./gradlew :wrapper --gradle-version=9.9.4` when you want local wrapper parity outside AI Studio.
- **Application ID vs Namespace:**
  - `namespace = "com.example"` (keeps `R` class and directory layout intact)
  - `applicationId = "com.aistudio.mobant.k7vpxm"` (unique install identity on tablet)
- **CI BuildConfig Injections (`app/build.gradle.kts`):**
  - `versionCode` / `versionName`: Driven by `GITHUB_RUN_NUMBER` (`1.0.<run>` in CI, `1` / `1.0` locally)
  - `BuildConfig.DEFAULT_GITHUB_REPO`: Driven by `GITHUB_REPOSITORY` for the **Updates** mini-app

---

## 2. Android 17+ (API 37) Best Practices Implemented

1. **Unrestricted Orientation & Resizability:** No locked `screenOrientation` or `resizeableActivity="false"` in `AndroidManifest.xml`. `NavigationSuiteScaffold` switches between `NavigationRail` (tablet) and `NavigationBar` (phone), while `BoxWithConstraints` drives split-pane (`>= 720dp`) layouts across Hub, File Manager, Image Editor, Tutorials, and Updates.
2. **Edge-to-Edge Window Insets:** `MainActivity` calls `enableEdgeToEdge()`, and `MobantApp` wraps content in `Scaffold(contentWindowInsets = WindowInsets.safeDrawing)`.
3. **CameraX Controls & Geometry:**
   - `CameraMiniAppScreen` uses `LifecycleCameraController` with selectable `VideoQualityOption` (`SD`, `HD`, `FHD`, `UHD` via `QualitySelector`), zoom, exposure, flash, and camera switching.
   - `CameraTutorialCaptureDialog` uses `ProcessCameraProvider` + `ImageAnalysis` with `CameraStreamSettings` (`StreamResolutionPreset`, `StreamAspectRatio`, `FrameSensitivity`, `FrameOutputFormat`, `mirrorFrontCamera`).
4. **MediaProjection Foreground Service & Quick Settings Tile:**
   - `TutorialCaptureService` calls `ServiceCompat.startForeground()` with `FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION` **before** `getMediaProjection()`, registers `MediaProjection.Callback` before `createVirtualDisplay()`, and handles `onCapturedContentResize()` / `onCapturedContentVisibilityChanged()` dynamically.
   - Supports live reconfiguration via `ACTION_UPDATE_SMART_CONFIG` (`putSmartConfigExtras` / `readSmartConfigExtras`) so users can toggle smart filters or guardrails mid-session.
   - `TutorialCaptureTileService` (`BIND_QUICK_SETTINGS_TILE`, `TOGGLEABLE_TILE`, `CATEGORY_DISPLAY`) uses `PendingIntent` + `startActivityAndCollapse(PendingIntent)` on Android 14+.
   - `POST_NOTIFICATIONS` is requested at runtime on Android 13+ before initiating consent.
5. **Least-Privilege Storage & Media Access:**
   - Internal structured workspace under `filesDir/mobant_workspace/` (`captures`, `qr_scans`, `notes`, `imports`, `tutorials`)
   - External media import via `ActivityResultContracts.PickVisualMedia` / `PickMultipleVisualMedia` (zero storage permissions)
   - External document/folder access via SAF `OpenMultipleDocuments` / `OpenDocumentTree` + `takePersistableUriPermission` + `DocumentFile`
   - Safe cross-app export/sharing and APK handoff via `FileProvider` (`${applicationId}.fileprovider`)

---

## 3. Architecture Overview

```text
MainActivity (enableEdgeToEdge + MobantTheme + Intent deep-link routing)
  └── MobantApp (NavigationSuiteScaffold + BackHandler + Cross-App Snackbar)
        └── MiniAppRegistry (core/miniapp/MiniAppContracts.kt + MiniAppModule.kt)
              ├── HubMiniAppModule         -> HubMiniAppScreen
              ├── CameraMiniAppModule      -> CameraMiniAppScreen (CameraX + QrCodeAnalyzer)
              ├── FilesMiniAppModule       -> FileManagerMiniAppScreen (List-Detail + ArtifactInspectorPane)
              ├── ImageEditorMiniAppModule -> ImageEditorMiniAppScreen (ImageEditorController,
              │                               ImageProcessingEngine, ImageEditRecipeCodec,
              │                               BatchImageEditorDialog, ImageBatchProcessor)
              ├── TutorialsMiniAppModule   -> TutorialsMiniAppScreen (Record/Edit mode switcher,
              │                               TutorialRecordingPanel, StepEditorPane,
              │                               TutorialSlideshowPlayer + SlideshowOverlays,
              │                               CameraTutorialCaptureDialog, VideoFrameExtractorDialog,
              │                               LiveCaptureControlCard, TutorialTriageDialog,
              │                               SpotlightCalloutOverlay)
              ├── BrowserMiniAppModule     -> BrowserMiniAppScreen (BrowserController,
              │                               BrowserAutomationDelegate, BrowserWebViewHost,
              │                               BrowserSidePane, BrowserAutomateTab, BrowserToolbars)
              ├── UpdatesMiniAppModule     -> UpdaterMiniAppScreen (badge via hasBadge(), UpdaterController)
              └── DocsMiniAppModule        -> GuideDocsMiniAppScreen
                    ▲
                    │ StateFlow<MobantUiState> / SharedFlow<UiMessage>
              MobantViewModel
                    ▲
      ┌─────────────┼──────────────────────┬─────────────────────────────────┐
MobantRepository  TutorialRepository   BrowserRepository      Capture, Triage & OCR Pipeline
  ├── MobantDatabase (Room v17 + KSP)  ├── BrowserDownloadEng.├── TutorialCaptureService
  │   ├── workspace_artifacts          │   (OkHttp -> /imports├── TutorialCaptureTileService
  │   ├── pinned_folders               │    /downloads)       ├── TutorialCaptureController
  │   ├── handoff_events               └── browser_bookmarks  ├── PerceptualFrameHasher (dHash + mask)
  │   ├── tutorial_projects (v2->v3, v6)   browser_downloads  ├── RollingSignatureWindow (A->B->A)
  │   ├── tutorial_steps (v4->v5, v9->v14)                    ├── TutorialSlideTriage (batch analysis)
  │   ├── image_edit_recipes (v3->v4)                         ├── OcrAndRedactionEngine (ML Kit 16.0.1)
  │   ├── pdf_edit_recipes (v6->v7)                           ├── TextFreeSafeZoneSolver + SlideLevel
  │   ├── text_documents (v7->v8)                             ├── VideoFrameExtractor
  │   └── remote_* tables (v8->v9)                            └── TitleCardGenerator (1280×720)
  ├── WorkspaceStorageEngine (filesDir/mobant_workspace)
  ├── SafFolderManager (DocumentFile + persistable URIs)
  ├── ZipArchiveExtractor (zip4j safe ZIP/7Z extraction)
  ├── TutorialExporter (PdfDocument + Markdown + ZIP + CroppedZoneZipExporter)
  └── DataStore Preferences (activeTargetFolder, darkThemeOverride, repo prefs)
```

---

## 4. Database Schema & Migrations (`MobantDatabase`, v17)

- **v1 → v2 (`MIGRATION_1_2`):** Added `tutorial_projects` and `tutorial_steps` (with `FOREIGN KEY ... ON DELETE CASCADE` and index on `tutorialId`).
- **v2 → v3 (`MIGRATION_2_3`):** Added `captureIntervalMs` (`INTEGER NOT NULL DEFAULT 10000`, clamped to `100L..60_000L`) to `tutorial_projects`.
- **v3 → v4 (`MIGRATION_3_4`):** Added `image_edit_recipes` (`sourceKey` PK, `displayName`, `recipeJson`, `exportFormat`, `exportQuality`, `exportResize`, `updatedAtEpochMs`) to persist non-destructive Image Editor recipes.
- **v4 → v5 (`MIGRATION_4_5`):** Added `ocrText` (`TEXT NOT NULL DEFAULT ''`) and `ocrStatus` (`TEXT NOT NULL DEFAULT ''`) to `tutorial_steps` for offline ML Kit OCR search & status tracking.
- **v5 → v6 (`MIGRATION_5_6`):** Added round-trip repo sync columns (`tutorialUid`, `revision`, `lastSyncedHash`, `lastSyncedRevision`, `lastSyncedPdfPath` on `tutorial_projects`; `stepUid`, `sourceContentHash` on `tutorial_steps`) with UUID backfills.
- **v6 → v7 (`MIGRATION_6_7`):** Added `pdf_edit_recipes`.
- **v7 → v8 (`MIGRATION_7_8`):** Added `text_documents`.
- **v8 → v9 (`MIGRATION_8_9`):** Added `remote_servers`, `remote_host_keys`, `remote_ssh_snippets`, `remote_https_presets`, and `remote_activity_logs`.
- **v9 → v10 (`MIGRATION_9_10`):** Added normalized text-free safe-zone columns (`safeZoneX`, `safeZoneY`, `safeZoneWidth`, `safeZoneHeight`, `safeZoneStatus`) to `tutorial_steps`.
- **v10 → v11 (`MIGRATION_10_11`):** Added `level` (`INTEGER NOT NULL DEFAULT 0`) to `tutorial_steps` to persist each slide's `0–100` open-surface score.
- **v11 → v12 (`MIGRATION_11_12`):** Added `extraSafeZonesJson` (`TEXT NOT NULL DEFAULT ''`) to `tutorial_steps` for multi-zone safe rectangles.
- **v12 → v13 (`MIGRATION_12_13`):** Added `outlineLevel` (`INTEGER NOT NULL DEFAULT 0`, clamped `0..6`) and `isDivider` (`INTEGER NOT NULL DEFAULT 0`) to `tutorial_steps` for implicit slide tree hierarchy and chapter cover dividers.
- **v13 → v14 (`MIGRATION_13_14`):** Added `subjectCutoutsJson` and `subjectCutoutStatus` to `tutorial_steps` for extracted subject cutout silhouettes.
- **v14 → v15 (`MIGRATION_14_15`):** Added `browser_bookmarks` (unique index on `url`) and `browser_downloads` to support the built-in **Browser** mini-app (`BrowserRepository` + `BrowserDownloadEngine`).
- **v15 → v16 (`MIGRATION_15_16` — [MULTI_USER_WORKSPACE_PLAN.md](MULTI_USER_WORKSPACE_PLAN.md)):** Adds `local_users`, `workspaces`, and `workspace_memberships`; adds indexed `workspaceId` (default `1`) across scoped tables backfilled to `"Default Operator"` / `"Personal"`; upgrades `browser_bookmarks` uniqueness to composite `(workspaceId, url)`.
- **v16 → v17 (`MIGRATION_16_17` — [MCP_SERVERS_PLAN.md](MCP_SERVERS_PLAN.md)):** Adds `mcp_servers`, `mcp_cached_capabilities`, and `mcp_activity_logs` (zero plaintext secrets in Room).
- **Key DAO / Repository Additions:**
  - `BrowserBookmarkDao` / `BrowserDownloadDao` & `BrowserRepository` (wired via `AppContainer.browserRepository`): reactive bookmark & download history, safe URL normalization (`BrowserUrlAndMediaUtils`), one-shot DOM media scan parser, and OkHttp streaming to `/imports/downloads` with canonical path-traversal checks and 250 MB safety cap.
  - `TutorialDao`: `deleteStepsByIds(stepIds)`, `updateStepsIncluded(stepIds, isIncluded)`, `updateStepOcr(stepId, ocrText, ocrStatus)`, `updateStepSafeZoneAndLevel(...)`, `updateStepLevel(...)`, `updateStepOutline(...)`
  - `TutorialRepository`: `addCapturedFrameStep(...)` (optional `focusX/Y/Width/Height`), `setStepsIncluded(...)`, `deleteStepsByIds(...)` (with re-indexing), `updateStepOcr(...)`, `applyAutoFocusSuggestions(...)`, `replaceStepWithRedactedBitmap(...)` (writes a new timestamped `redacted_<stepId>_<ts>.png` so Coil reloads cleanly without cache-bust tokens, resetting `level = 0`), clamped `updateStep(..., level, outlineLevel, isDivider)`, `updateStepSafeZoneAndLevel(...)`, `updateStepLevel(...)`, `updateStepOutline(...)`, `moveStepSubtree(...)`, `deleteHeadingKeepSlides(...)`, `deleteSubtree(...)`, `setSubtreeIncluded(...)`, and `shiftSubtreeOutlineLevel(...)`.
- **Rule:** Never fall back to destructive migrations—always add an explicit `Migration(x, y)` and register it in `.addMigrations(...)`.

---

## 5. Smart Capture, Triage, OCR & Redaction Pipelines

### `PerceptualFrameHasher` & `SmartCaptureConfig`
- **System-Bar Mask:** When `ignoreSystemBars = true`, `computeSignature` crops top `6%` (`SYSTEM_STATUS_BAR_FRACTION`) and bottom `4%` (`SYSTEM_NAV_BAR_FRACTION`) so ticking clocks and nav bars do not produce false positives.
- **Blank Detection:** `isBlankOrSolidFrame` rejects frames whose luma standard deviation is below `BLANK_LUMA_STD_DEV_THRESHOLD` (`5.5`).
- **Revisit Detection:** `RollingSignatureWindow` (`DEFAULT_REVISIT_WINDOW = 12`) detects `A → B → A` revisits during live capture and post-capture triage.
- **Settle Filter:** `isStableTransition` prevents capturing mid-scroll or animation transition frames.
- **Auto-Spotlight Diff:** `computeChangedRegion` returns `ChangedRegion(x, y, width, height, changedCellRatio)` used both during live capture (`autoSpotlightDiff`) and on-demand in `TutorialStepEditorPane` / `TutorialSlideTriage`.
- **Session Guardrails:** `SmartCaptureConfig` enforces `maxSessionSteps` (`50`, `100`, `200`, or `0` = off; default `100`) and `idleAutoPauseMs` (`2m`, `3m`, `5m`, or `0` = off; default `3m`), surfacing `autoPausedReason` in UI and notification state.

### `FramePipelineEngine` (Ordered Live-Capture Layer Stack — [FRAME_PIPELINE_PLAN.md](FRAME_PIPELINE_PLAN.md))
- **Pipeline Contract (`capture/FramePipelineModels.kt`, `FramePipelineEngine.kt`, `FramePipelineLayers.kt`):** Replaces the hardcoded `BorderCropFilter → TutorialCaptureFrameFilter` chain in `TutorialCaptureSessionHelper.evaluateAndSaveFrame()` with an ordered sequence of `FrameLayer` nodes operating on a shared `FrameContext`. Any `FrameLayerOutcome.Skip` short-circuits immediately so expensive downstream ML layers never run.
- **Caching & Memory Safety:** `FrameContext` lazily caches both `PerceptualSignature` (invalidated on geometry/pixel transforms) and `OcrExtractionResult` (so `OCR_GATE` + `PII_REDACT` execute ML Kit OCR at most once per frame). Intermediate owned bitmaps are recycled on replacement and in `finally` blocks.
- **Unbundled ML Kit Face Detection (`capture/FramePipelineDetectors.kt`):** Uses `play-services-mlkit-face-detection:17.1.0` (~800 KB APK impact) configured with `PERFORMANCE_MODE_FAST` and landmarks/contours/classification disabled on a `<= 720 px` downscaled copy. Supports `SKIP_IF_PRESENT`, `REQUIRE_PRESENT`, and `BLUR_FACES` with a `minFaceAreaPercent` threshold (default `4%`) and fails open (`PENDING` pass + notice) while Google Play Services downloads the model.
- **Manual `Snap Now` Semantics:** `forceCapture = true` bypasses gate checks (`BYPASSED` metric) while still executing enabled **transforms** (`RESIZE_CLAMP`, `BORDER_CROP`, `BLUR_FACES`, `PII_REDACT`, and `AUTO_SPOTLIGHT`).
- **IPC & Legacy Parity:** `FramePipelineConfig` serializes via compact `org.json` inside `EXTRA_PIPELINE_CONFIG_JSON` and stays synchronized with `SmartCaptureConfig` boolean toggles (`withPipelineConfig` / `syncedFromLegacyToggles`).

### `TutorialSlideTriage`
- Two-pass on-device analyzer producing `TutorialTriageReport`:
  - Pass 1 flags `BLANK`, `DUPLICATE`, and `REVISIT` slides and computes `suggestedFocusRect` diffs between consecutive accepted frames.
  - Pass 2 flags `BURST_INTERMEDIATE` frames inside tight time/distance windows while skipping slides already flagged (`nextItem.flagReason != null`).
- Supports non-destructive bulk exclusion with single-step undo (`lastExcludedStepIdsForUndo`), restore-all, and confirmed purge.

### `OcrAndRedactionEngine` & Batch Redaction
- **Bundled ML Kit Latin Recognizer:** `recognizeFromFile` / `recognizeBitmap` runs 100% on-device via `TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)` and degrades gracefully when native binaries are unavailable (e.g., JVM unit tests).
- **Pure-Kotlin PII Classifier:** `detectSensitiveRegions` / `classifySensitiveText` matches `EMAIL`, `API_KEY_OR_TOKEN`, `CARD_NUMBER`, `PHONE`, and `IPV4` regexes against OCR line bounding boxes.
- **Headline Suggestion:** `suggestHeadlineFromOcr` filters clock/noise lines to propose concise step headlines (`Use as Title`).
- **Redaction Renderer:** `applyRedactionBoxes` draws either `RedactionStyle.PIXELATE` (`Blur Mosaic`) or `RedactionStyle.SOLID_BAR` (`Solid Bar`). Reused by both `TutorialStepEditorPane` (`Redact PII`) and `ImageBatchProcessor` (`BatchEditConfig.redactSensitiveText`, appending `"redacted"` tag and incrementing `redactedItemCount`).

### Tutorials Dual-Panel & Slideshow Player Architecture
- **Mode Switching (`TutorialWorkspaceMode`):** `TutorialsMiniAppScreen` uses `rememberSaveable` to switch cleanly between `RECORD` (`TutorialRecordingPanel`) and `EDIT` (`TutorialProjectAndFilmstripPane` + `TutorialStepEditorPane`), auto-entering `RECORD` when `liveCapture.isActive` transitions to `true` while preserving manual peeking into `EDIT` with a return banner.
- **3 Adaptive Width Tiers (`BoxWithConstraints`):** `isWide` (`>= 720dp`) renders side-by-side panes; `isMedium` (`360–719dp`) stacks hero preview + horizontal thumbnail strip; `isSidebar` (`< 360dp`) drops secondary chrome, switches past captures to a vertical 1–2 column `#index`-only grid (`1` col `< 250dp`), uses icon-first `48dp` transport buttons, and hides Edit-mode reorder arrows behind a `Reorder` toggle chip.
- **Slideshow Navigation & Zoom (`TutorialSlideshowPlayer` + `TutorialSlideshowOverlays`):** Uses `HorizontalPager(beyondViewportPageCount = 1, userScrollEnabled = !isZoomed)` with instant `scrollToPage` for jumps `> 3` slides, interactive `SlideshowScrubberBar`, auto-tracking `SlideshowFilmstripRibbon`, searchable/filterable `SlideshowOverviewGridSheet`, and `awaitEachGesture` pinch/pan/double-tap zoom (consuming pan only when `pointerCount >= 2 || scale > 1.01f` so single-finger swiping stays intact at `1×`).
- **Immersive Fullscreen Presentation Mode:** `DisposableEffect` manages `WindowInsetsControllerCompat` (`BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE`, `hide/show(WindowInsetsCompat.Type.systemBars())`) and `WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON` (active during fullscreen or auto-play), always restoring both in `onDispose`. Back/Esc unwinds cleanly: Overview Grid → Reset Zoom → Exit Fullscreen → Close Player.

### Slide Levels (`0–100`), Range Filtering & Cropped Free-Zone ZIP Export
- **Pure-Kotlin Math (`capture/SlideLevelAndCropMath.kt`):**
  - `SlideLevel` centralizes `MIN = 0`, `MAX = 100`, `DEFAULT = 0`, `clamp`, `normalizeRange`, `fromAreaFraction` (`roundToInt().coerceIn(0, 100)`, finite check), `matchesRange`, `isRangeActive`, and `formatRangeLabel`.
  - `FreeZoneCropMath.computeSafePixelCropRect` converts normalized `[0f..1f]` safe-zone coordinates into strictly in-bounds `>= 1x1` pixel rects (`roundToInt()` to avoid 1px float drift on exact decimal ratios), and `sanitizeCropEntryName` generates deterministic `images/step_XX_<name>_{crop|full}.{ext}` ZIP entry paths.
- **Authoring Rules (`TutorialTriageOcrDelegate` + `SlideLevelComponents.kt`):**
  - Batch & single safe-zone detection writes `Found` → `SlideLevel.fromAreaFraction(outcome.areaFraction)`, `Crowded` → `0`, and leaves existing levels untouched on OCR/IO failures. `SafeZoneBatchSummary.averageLevel` surfaces in the Triage dialog.
  - `StepLevelEditorPanel` commits slider changes only on `onValueChangeFinished` (preventing Room write storms), offers `0/25/50/75/100` presets and **Match Zone (`N%`)**. Manually dragging a safe-zone rectangle does not overwrite a manual level.
- **Independent Multi-Surface Range Filters:** `SlideLevelRangeFilterPanel` (dual-thumb `RangeSlider`, presets `All`, `Crowded (0)`, `Open (25+)`, `Spacious (50+)`, light/dark modes, `48.dp` touch targets) powers **Filmstrip** (`TutorialFilmstripPane`), **Slideshow Overview Grid** (`TutorialSlideshowOverviewSheet`), and **Export Dialog** (`TutorialExportOptionsDialog`, with 1-tap **Use Filmstrip Range**).
- **Walkthrough Export Filtering & Manifest Parity (`PdfRepoHashAndJson`, `TutorialExporter`):**
  - Visual exports (PDF pages, Markdown entries, ZIP `images/`, and Cropped ZIP) filter by `[minLevel..maxLevel]`. Markdown adds a `Level Filter` header (when active) and per-step `- **Level:** N/100`. Visual PDF pages stay uncluttered.
  - `embedTutorialRepoPayload` still embeds `allSteps` with `"level"` (decoded with `optInt("level", 0)` clamped `0..100`). `computeStepHash` appends `"|L$clampedLevel"` **only** when `clampedLevel != 0` so legacy `level = 0` manifests keep identical SHA-256 hashes while non-zero level edits flag local changes.
- **Cropped Free-Zone Images ZIP (`data/export/TutorialCroppedZoneZipExporter.kt`):**
  - Triggered by `TutorialExportFormat.CROPPED_IMAGES_ZIP`, outputting `<slug>_crops_xxxxx.zip` (`<rootFolder>/images/...` + `<rootFolder>/index.json` with `schema: "mobant.cropped_zones/v1"`).
  - Supports **PNG** / **JPEG**, skips unzoned slides by default, and offers opt-in `includeUnzonedFallback` to include full original images.
  - Uses platform `android.media.ExifInterface` (no extra dependency) to normalize orientation before cropping, processes **one bitmap at a time**, and calls `recycle()` in `finally` blocks.
- **Engineering Best Practices Summary:** Single-source-of-truth pure-Kotlin math, rounding over truncation, strict `>= 1x1` bounds clamping, streaming EXIF-aware bitmap recycling, non-destructive Room migrations, debounced slider commits, backward-compatible manifest defaults with conditional hashing, and `48.dp` minimum touch targets.

### Slide Tree Hierarchy (`capture/SlideOutlineTree.kt` — [SLIDE_HIERARCHY_PLAN.md](SLIDE_HIERARCHY_PLAN.md))
- **Implicit HTML-Style Depth:** Derived in `O(n)` from `orderIndex`-sorted slides using `outlineLevel` (`0` = body slide, `1..6` = `H1..H6`) plus optional `isDivider` flag for chapter covers. Skipped levels attach to the nearest preceding smaller heading with zero phantom nodes; visual indent caps at `MAX_VISUAL_INDENT = 4`.
- **Ancestor-Preserving & Branch-Scope Filtering:** Shared across `TutorialFilmstripPane` and `SlideshowOverviewGridSheet`, keeping ancestor headings visible as muted context rows when descendants match (with `matched/total` badges), auto-expanding matching branches, and offering a `Tree / Flat` toggle plus single-branch scope filter.
- **Safe Branch Mutations:** Moving a heading shifts its contiguous subtree block (with optional single-slide mode); deleting a non-empty heading opens `DeleteHeadingBranchDialog` (**Keep Slides / Promote** vs **Delete Branch**).
- **Round-Trip Manifest Parity:** `PdfRepoHashAndJson` persists `outlineLevel` and `isDivider` and conditionally hashes `"|H<n>"` / `"|D1"` only when non-default; `TutorialExporter.buildMarkdownWalkthrough` maps `H1..H6` to native Markdown headings.

---

## 6. Adding a New Mini-App (`MiniAppModule` Plugin Pattern)

1. Add a new entry to `MiniAppId` (`core/miniapp/MiniAppContracts.kt`).
2. Implement `MiniAppModule` (`core/miniapp/MiniAppModule.kt`):
   - Define `id`, `navLabelRes`, `selectedIcon`, `unselectedIcon`, and `descriptor`
   - Optionally override `showInNavigation` and `hasBadge(uiState)`
   - Render your screen inside `@Composable fun Content(hostContext: MiniAppHostContext, modifier: Modifier)`
3. Append the module object to `MiniAppRegistry.modules`. Navigation, Hub launcher cards, badges, and routing update automatically without editing `MobantApp` or `HubMiniAppScreen`.
4. Add any cross-app handoff methods to `MobantViewModel` and log transitions via `recordHandoff(...)`.
5. Enforce `Modifier.testTag("snake_case_tag")`, `48.dp+` touch targets, and `BoxWithConstraints` tablet layouts.
6. **Cost-Aware AI Mini-Apps (Optional Future Extension):** Add **Firebase AI Logic** (`Firebase.ai`) + **Firebase App Check** (no API key packaging required). Pre-filter slides via `TutorialSlideTriage`, redact sensitive data locally via `OcrAndRedactionEngine`, downscale images to `<= 768x768` (258 tokens/image), route routine captioning/tagging to **`gemini-3.5-flash-lite`** (`ThinkingLevel.MINIMAL`) or primary **`gemini-4-hydrogen`** (`ThinkingLevel.LOW`), and keep full-resolution originals in `WorkspaceStorageEngine`. See [COST_ANALYSIS.md](COST_ANALYSIS.md).

---

## 7. GitHub Actions CI/CD (`.github/workflows/build-apk.yml`)

All actions run natively on **Node.js 24** (no Node.js 20 deprecation warnings):

| Step | Action / Tool | Version |
| :--- | :--- | :--- |
| Checkout | `actions/checkout` | `@v7` |
| JDK 21 (Temurin) | `actions/setup-java` | `@v6` |
| Android 17 SDK Cache | `actions/cache` | `@v6` |
| Gradle Setup & Cache | `gradle/actions/setup-gradle` | `@v6` (`gradle-version: "9.9.4"`) |
| APK Artifact Upload | `actions/upload-artifact` | `@v7` |
| Release Publish | GitHub CLI (`gh release`) | Runner pre-installed |

### Consistent APK Signing (`DEBUG_KEYSTORE_BASE64`)

`.github/workflows/build-apk.yml` restores `debug.keystore` using this strict precedence order and **fails loudly** instead of generating a random throwaway key (which breaks in-place tablet updates):

1. **`secrets.DEBUG_KEYSTORE_BASE64` (recommended, Repository secret)** — passed via `env:`, stripped of whitespace (`tr -d '[:space:]'`), and base64-decoded to `debug.keystore`.
2. **`debug.keystore.base64` file at repo root** — fallback if present (note: AI Studio hides this file in the UI and omits it from ZIP exports).
3. **Existing `debug.keystore` on disk** — retained if already present.
4. **Hard error (`exit 1`)** — stops the build with setup instructions if no keystore source is found.

After restoring, the workflow runs `keytool -list -v` and prints only `Alias name:` and the public `SHA256:` fingerprint so you can verify every release shares the exact same signing identity.

> **Repository Secret vs. Environment Secret:** Store `DEBUG_KEYSTORE_BASE64` under **Settings → Secrets and variables → Actions → Repository secrets**—*not* Environment secrets. The `build-apk` job does not declare `environment:`, so Environment secrets resolve to empty strings.

#### One-Time Setup via GitHub Codespaces (Works from a Tablet)

1. Open your repo on GitHub → **Code → Codespaces → Create codespace on main**.
2. Generate a permanent debug keystore:
   ```bash
   keytool -genkeypair -keystore /tmp/debug.keystore \
     -storepass android -alias androiddebugkey -keypass android \
     -keyalg RSA -keysize 2048 -validity 10000 \
     -dname "CN=Android Debug,O=Android,C=US"
   ```
3. Save it to **`DEBUG_KEYSTORE_BASE64`** using either method:
   - **Copy & paste via editor (most reliable):**
     ```bash
     base64 -w 0 /tmp/debug.keystore > /tmp/debug.keystore.b64 && code /tmp/debug.keystore.b64
     ```
     Select all, copy, and paste into **Settings → Secrets and variables → Actions → Repository secrets → `DEBUG_KEYSTORE_BASE64`**.
   - **Upload via `gh` CLI:** Codespaces injects a restricted `GITHUB_TOKEN` that fails with `failed to fetch public key` when writing secrets. Unset it first so `gh` uses your own login:
     ```bash
     unset GITHUB_TOKEN
     gh auth login
     base64 -w 0 /tmp/debug.keystore | gh secret set DEBUG_KEYSTORE_BASE64 --repo <owner>/<repo>
     ```
4. Clean up temporary files (`rm -f /tmp/debug.keystore /tmp/debug.keystore.b64`) and delete the Codespace. Never commit the keystore to a public repo or paste its raw base64 contents into chat logs.
5. Uninstall any older APK signed with a different key **once**; all subsequent GitHub Releases will update in place.

> **Versioning & Cross-Source Caveat:** `app/build.gradle.kts` sets `versionCode = GITHUB_RUN_NUMBER` on GitHub Actions (`1.0.<run>`) and defaults to `1` (`1.0`) in AI Studio builds. Android blocks downgrades, so an AI Studio APK cannot update over a higher-numbered GitHub Release without uninstalling first, and moving to a brand-new GitHub repo resets `GITHUB_RUN_NUMBER` to `1`. Never commit or modify the local `debug.keystore` or `debug.keystore.base64` managed by AI Studio.

### Local Build & Test Commands

```bash
# Compile universal debug APK (default, keeps x86_64 for emulators)
./gradlew :app:assembleDebug

# Compile download-optimized GitHub Release APK (~34 MB, arm64-v8a + compressed native libs)
./gradlew :app:assembleDebug -PmobantAbiFilters=arm64-v8a -PmobantCompressNativeLibs=true

# Run local JVM & Robolectric unit tests (including Phase 1 & 2 Smart Capture suite)
./gradlew :app:testDebugUnitTest

# Run only Smart Capture, Triage, OCR & Redaction tests
./gradlew :app:testDebugUnitTest --tests "com.example.MobantSmartCapturePhase12Test"

# Run slide levels, range filtering, manifest hash & Cropped ZIP unit tests
./gradlew :app:testDebugUnitTest --tests "com.example.SlideLevelAndCropExportTest" --tests "com.example.data.export.PdfRepoCodecTest"

# Check for Gradle deprecation warnings
./gradlew :app:assembleDebug --warning-mode=all

# Optional: bump local Gradle wrapper to match CI (outside AI Studio)
./gradlew :wrapper --gradle-version=9.9.4
```

> **Robolectric Graphics Note:** Tests touching `Canvas.drawRoundRect`, crop/scale, or pixel sampling (like `MobantSmartCapturePhase12Test`) annotate with `@GraphicsMode(GraphicsMode.Mode.NATIVE)` so bitmap assertions reflect real Android rendering behavior.

---

## 8. APK Size & GitHub Release Download Strategies

Bundling offline **ML Kit Text Recognition (`16.0.1`)** raised the universal debug APK from ~28 MB to **~69 MB** (`68.41 MB` compressed / `120.67 MB` uncompressed) because `libmlkit_google_ocr_pipeline.so` is packaged **uncompressed across all 4 CPU ABIs** (`x86_64` 11.16 MB, `x86` 11.08 MB, `arm64-v8a` 10.60 MB, `armeabi-v7a` 6.51 MB) plus `assets/mlkit-google-ocr-models` (1.22 MB).

### Measured APK Composition (Before vs. Active Rapid-Dev CI Build)

| Component | Universal Debug APK (AI Studio) | Active CI `mobant.apk` (`arm64-v8a` + Compressed) |
| :--- | :---: | :---: |
| `dex` (unminified debug bytecode, 14 dex files) | **24.65 MB** | **24.65 MB** |
| `lib/` (native `.so` libs, ML Kit OCR) | **39.35 MB** (4 ABIs, stored) | **4.50 MB** (`arm64-v8a`, deflated) |
| `res/drawable` (`mobant_icon_clean.png` + 2 JPG banners) | **1.94 MB** | **1.94 MB** |
| `assets/mlkit-google-ocr-models` | **1.22 MB** | **1.22 MB** |
| `resources.arsc` + misc | **1.25 MB** | **1.25 MB** |
| **Total APK Download Size** | **~69 MB** (`68.41 MB`) | **~34 MB** (`33.56 MB`, **-51%**) |

### Active Rapid-Development Strategy (Implemented in CI)

Two **opt-in Gradle properties** in `app/build.gradle.kts` keep AI Studio emulator builds universal while minimizing GitHub Release downloads during rapid iteration:
- **`-PmobantAbiFilters=arm64-v8a`**: Strips `x86`, `x86_64`, and `armeabi-v7a` from the CI tablet APK. *(Pass `arm64-v8a,armeabi-v7a` if older 32-bit tablets are needed; adds ~3.3 MB compressed.)*
- **`-PmobantCompressNativeLibs=true`**: Enables `packaging.jniLibs.useLegacyPackaging = true`, deflating `libmlkit_google_ocr_pipeline.so` from `10.55 MB` down to `4.19 MB` (trade-off: Android extracts `.so` files during install, slightly increasing installed storage).
- **Zero R8 Risk & Fast Builds:** Leaves `debug` unminified and preserves `debugConfig` signing for seamless in-place tablet updates and fast CI turnaround.

### Further Optimization Roadmap (For Smaller Production Releases)

| Strategy | Estimated APK Size | Trade-Offs |
| :--- | :---: | :--- |
| **Current rapid-dev CI (`arm64-v8a` + compressed libs)** | **~34 MB** | 100% offline ML Kit, fast builds, zero R8 risk *(active)* |
| + **Convert large drawables to WebP** (`mobant_icon_clean.png`, banner JPGs) | **~32 MB** | ~1.5 MB saved with negligible visual difference |
| + **R8 Shrinking (`isMinifyEnabled = true` + `isShrinkResources = true`)** | **~13–16 MB** | Strips unused `material-icons-extended` & archive libs; requires Room/Moshi/ML Kit ProGuard keep rules and slower release builds |
| **Unbundled Play Services ML Kit (`play-services-mlkit-text-recognition`)** + R8 + WebP | **~6–10 MB** | Requires Google Play Services & one-time model download on first OCR run |
| **Android App Bundle (`.aab`)** (Google Play distribution) | **Per-device ABI** | Automatic per-ABI & density delivery; not directly sideloadable from GitHub Releases |

> **Rule of Thumb:** During rapid development, keep the active **`arm64-v8a` + compressed native libs** CI flags (`~34 MB`, 100% offline). When ready for stable public releases, layer **WebP drawables** and **R8 shrinking** (with verified keep rules) to reach **`~13–16 MB`**—or switch to **unbundled Play Services ML Kit** only if devices always have Google Play Services and initial connectivity.

---

## 9. Multi-User Workspaces & MCP Servers (Implemented)

Detailed specs live in [`MULTI_USER_WORKSPACE_PLAN.md`](MULTI_USER_WORKSPACE_PLAN.md) and [`MCP_SERVERS_PLAN.md`](MCP_SERVERS_PLAN.md). Key engineering best practices enforced across Sprints 1–8:

### Multi-User & Multi-Workspace Best Practices (Sprints 1–3, Room `v16`)
- **Local-Only Realism:** Local operator switching provides workflow hygiene and accidental-leak protection—document Android OS **Multiple Users / Managed Profiles** (or optional Sprint 9B Firebase cloud sync) for strict multi-tenant security boundaries.
- **Role vs. UI Tier Separation:** Keep `UserProfileLevel` (`STARTER | MEMBER | MASTER`) independent from `WorkspaceRole` (`OWNER | EDITOR | VIEWER`) so UI simplicity never overrides write permissions.
- **Crypto Hygiene:** Hash optional PINs with salted `PBKDF2WithHmacSHA256`, compare hashes in constant time, and namespace secrets in `RemoteSecretVault` by `u:<userId>:w:<workspaceId>:s:<serverUid>`.
- **Storage Confinement & Reactive Scoping:** Partition new files under `mobant_workspace/workspaces/<workspaceUid>/`, validate canonical paths with a trailing `File.separator`, preserve legacy `"Personal"` root resolution for zero data loss, and cancel/re-subscribe workspace-bound `Flow`s and active streams via `SessionManager` on switch.

### MCP Client Best Practices (Sprints 4–7, 8B, 8C & 8D, Room `v17`)
- **Zero Native SDK Bloat:** Reuse `OkHttp` (Streamable HTTP) and `JSch` (SSH-tunneled `stdio`) so APK size stays essentially unchanged (`~0 MB` native additions).
- **Modern Spec Alignment:** Target single-endpoint **Streamable HTTP** (`POST` returning JSON or request-scoped SSE), **OAuth 2.1 PKCE (`S256`)**, **RFC 9728** Protected Resource Metadata (`401 WWW-Authenticate`), and **RFC 8707** `resource` indicators; forbid token passthrough.
- **Transport & Shell Safety:** Enforce HTTPS by default (explicit opt-in for LAN cleartext), block unsafe schemes & cloud metadata IPs (`169.254.169.254`), enforce streaming response caps (5 MB JSON / 50 MB resources), and POSIX-quote separate `executable` + `args` fields over TOFU-pinned SSH `ChannelExec`.
- **Safe Mode, `dry_run` & Redaction:** Treat every tool with `readOnlyHint != true` as mutating requiring human approval (blocked entirely for `VIEWER`). Default schema `dry_run` booleans to `true`, offer one-tap **Dry Run** previews in the runner and Safe Mode dialog, and scrub `Authorization`, `Cookie`, API keys, and password-like values before writing `mcp_activity_logs`.
- **Telemetry & Large-Catalog UX (Sprint 8B, No Migration):** Persist `initialize.instructions` and extracted ISO-8601 `tokenExpiresAtIso` inside existing `mcp_servers.serverInfoJson` (with API 24+ pure-JVM UTC expiry classification), track `X-WS-RateLimit-*` / `X-RateLimit-*` headers in `StreamableHttpMcpTransport`, parse `outputSchema`, keep `structuredContent` toggleable vs. text, auto-collapse optional params when forms exceed 5 fields, and provide searchable risk/prefix filtering (`McpToolBrowserComponents.kt`).
- **Saved Presets, Hub Card & Cross-App Handoff Bus (Sprint 8C, No Migration):** `McpPresetStore` (`data/mcp/McpPresetsAndHandoff.kt`) persists workspace-scoped `McpToolPreset` items in `SharedPreferences` (`mobant_mcp_presets`) after redacting secret-like JSON keys via `McpPresetsCodec.sanitizePresetArgsJson`. `HubMcpQuickActionsCard` surfaces status telemetry and one-tap pinned presets while delegating execution through `McpServersController.requestToolInvocation(...)` (with global `McpSafeModeConfirmDialog` in `MobantApp.kt`). `HandoffAction.SendToMcpTool` routes Files, Text Studio, and Camera QR payloads into `McpSendToToolDialog` with pure-JVM tool ranking (`suggestMatchingTools`) and parameter prefill (`prefillArgumentsJson`) — never auto-executing tool calls.
- **Schema-Driven "Send Email via MCP" Composer (Sprint 8D, No Migration):** `McpEmailHelper` (`data/mcp/McpEmailComposer.kt`) dynamically discovers outbound email tools across any MCP server without hardcoding vendor tool names, maps `to`/`cc` (array or comma-separated string), `subject`, `body`, `html_body`, `sandbox`/`dry_run`, and `idempotency_key` from JSON Schema, defaults `sandboxMode = true`, generates `mobant-<uuid>` idempotency keys, and runs non-blocking secret-in-body detection. `McpEmailComposerDialog` reuses `McpPresetStore` for email templates and always routes sends through `McpServersController.sendEmailFromComposer(...)` → `requestToolInvocation(...)` so `VIEWER` RBAC and Safe Mode cannot be bypassed.

