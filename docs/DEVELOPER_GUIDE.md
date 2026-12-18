# MOBANT Developer Guide

This document describes the architecture, Android 17+ (API 37) engineering standards, CI/CD pipeline, and extension points for **MOBANT**.

---

## 1. Platform & Toolchain Baseline

- **Language & UI:** Kotlin `2.4.21` + Jetpack Compose (BOM `2026.06.01`) + Material 3
- **SDK Targets:** `compileSdk = 37` (`minorApiLevel = 0`), `targetSdk = 37` (Android 17+), `minSdk = 24`
- **Build System:**
  - AGP `9.1.1` (with built-in Kotlin support), Version Catalog (`gradle/libs.versions.toml`), KSP `2.3.14`
  - **CI Gradle Version:** Gradle **`9.9.4`** via `gradle/actions/setup-gradle@v6` (`cache-provider: basic`)
  - **Local Wrapper:** `gradle/wrapper/gradle-wrapper.properties` currently stays at `9.3.1` for AI Studio container cache compatibility; run `./gradlew :wrapper --gradle-version=9.9.4` when you want local wrapper parity outside AI Studio.
- **Application ID vs Namespace:**
  - `namespace = "com.example"` (keeps `R` class and directory layout intact)
  - `applicationId = "com.aistudio.mobant.k7vpxm"` (unique install identity on tablet)
- **CI BuildConfig Injections (`app/build.gradle.kts`):**
  - `versionCode` / `versionName`: Driven by `GITHUB_RUN_NUMBER` (`1.0.<run>` in CI, `1` / `1.0` locally)
  - `BuildConfig.DEFAULT_GITHUB_REPO`: Driven by `GITHUB_REPOSITORY` for the **Updates** mini-app

---

## 2. Android 17+ (API 37) Best Practices Implemented

1. **Unrestricted Orientation & Resizability:** No locked `screenOrientation` or `resizeableActivity="false"` in `AndroidManifest.xml`. `NavigationSuiteScaffold` switches between `NavigationRail` (tablet) and `NavigationBar` (phone), while `BoxWithConstraints` drives split-pane (`>= 720dp`) layouts across Hub, File Manager, Tutorials, and Updates.
2. **Edge-to-Edge Window Insets:** `MainActivity` calls `enableEdgeToEdge()`, and `MobantApp` wraps content in `Scaffold(contentWindowInsets = WindowInsets.safeDrawing)`.
3. **CameraX Controls & Geometry:**
   - `CameraMiniAppScreen` uses `LifecycleCameraController` with selectable `VideoQualityOption` (`SD`, `HD`, `FHD`, `UHD` via `QualitySelector`), zoom, exposure, flash, and camera switching.
   - `CameraTutorialCaptureDialog` uses `ProcessCameraProvider` + `ImageAnalysis` with `CameraStreamSettings` (`StreamResolutionPreset`, `StreamAspectRatio`, `FrameSensitivity`, `FrameOutputFormat`, `mirrorFrontCamera`).
4. **MediaProjection Foreground Service & Quick Settings Tile:**
   - `TutorialCaptureService` calls `ServiceCompat.startForeground()` with `FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION` **before** `getMediaProjection()`, registers `MediaProjection.Callback` before `createVirtualDisplay()`, and handles `onCapturedContentResize()` / `onCapturedContentVisibilityChanged()` dynamically.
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
              ├── HubMiniAppModule       -> HubMiniAppScreen
              ├── CameraMiniAppModule    -> CameraMiniAppScreen (CameraX + QrCodeAnalyzer + CameraControlsShared)
              ├── FilesMiniAppModule     -> FileManagerMiniAppScreen (List-Detail + ArtifactInspectorPane)
              ├── TutorialsMiniAppModule -> TutorialsMiniAppScreen (9 sources, StepEditor, SlideshowPlayer,
              │                             CameraTutorialCaptureDialog, VideoFrameExtractorDialog,
              │                             LiveCaptureControlCard, SpotlightCalloutOverlay)
              ├── UpdatesMiniAppModule   -> UpdaterMiniAppScreen (badge via hasBadge(), UpdaterController)
              └── DocsMiniAppModule      -> GuideDocsMiniAppScreen
                    ▲
                    │ StateFlow<MobantUiState> / SharedFlow<UiMessage>
              MobantViewModel
                    ▲
      ┌─────────────┼──────────────────────┬───────────────────────────┐
MobantRepository  TutorialRepository   AppUpdateManager       Capture Pipeline
  ├── MobantDatabase (Room v3 + KSP)   ├── GitHub Releases    ├── TutorialCaptureService
  │   ├── workspace_artifacts          │   API + SemVer/code  ├── TutorialCaptureTileService
  │   ├── pinned_folders               ├── Streaming APK dl   ├── TutorialCaptureController
  │   ├── handoff_events               └── FileProvider handoff├── PerceptualFrameHasher (dHash)
  │   ├── tutorial_projects (v2->v3)                          ├── VideoFrameExtractor
  │   └── tutorial_steps (CASCADE)                            └── TitleCardGenerator (1280×720)
  ├── WorkspaceStorageEngine (filesDir/mobant_workspace)
  ├── SafFolderManager (DocumentFile + persistable URIs)
  ├── TutorialExporter (PdfDocument + Markdown walkthrough)
  └── DataStore Preferences (activeTargetFolder, darkThemeOverride, repo prefs)
```

---

## 4. Database Schema & Migrations (`MobantDatabase`, v3)

- **v1 → v2 (`MIGRATION_1_2`):** Added `tutorial_projects` and `tutorial_steps` (with `FOREIGN KEY ... ON DELETE CASCADE` and index on `tutorialId`).
- **v2 → v3 (`MIGRATION_2_3`):** Added `captureIntervalMs` (`INTEGER NOT NULL DEFAULT 10000`, clamped to `100L..60_000L`) to `tutorial_projects`.
- **Rule:** Never fall back to destructive migrations—always add an explicit `Migration(x, y)` when changing Room entities.

---

## 5. Adding a New Mini-App (`MiniAppModule` Plugin Pattern)

1. Add a new entry to `MiniAppId` (`core/miniapp/MiniAppContracts.kt`).
2. Implement `MiniAppModule` (`core/miniapp/MiniAppModule.kt`):
   - Define `id`, `navLabelRes`, `selectedIcon`, `unselectedIcon`, and `descriptor`
   - Optionally override `showInNavigation` and `hasBadge(uiState)`
   - Render your screen inside `@Composable fun Content(hostContext: MiniAppHostContext, modifier: Modifier)`
3. Append the module object to `MiniAppRegistry.modules`. Navigation, Hub launcher cards, badges, and routing update automatically without editing `MobantApp` or `HubMiniAppScreen`.
4. Add any cross-app handoff methods to `MobantViewModel` and log transitions via `recordHandoff(...)`.
5. Enforce `Modifier.testTag("snake_case_tag")`, `48.dp+` touch targets, and `BoxWithConstraints` tablet layouts.
6. **Cost-Aware AI Mini-Apps:** Before sending CameraX/tutorial images to `Firebase.ai`, downscale upload copies to `<= 768x768` (258 tokens/image) while retaining full resolution in `WorkspaceStorageEngine`, route simple tagging to **Flash-Lite**, and enable **Firebase App Check**. See [COST_ANALYSIS.md](COST_ANALYSIS.md).

---

## 6. GitHub Actions CI/CD (`.github/workflows/build-apk.yml`)

All actions run natively on **Node.js 24** (no Node.js 20 deprecation warnings):

| Step | Action / Tool | Version |
| :--- | :--- | :--- |
| Checkout | `actions/checkout` | `@v7` |
| JDK 21 (Temurin) | `actions/setup-java` | `@v6` |
| Android 17 SDK Cache | `actions/cache` | `@v6` |
| Gradle Setup & Cache | `gradle/actions/setup-gradle` | `@v6` (`gradle-version: "9.9.4"`, `cache-provider: basic`) |
| APK Artifact Upload | `actions/upload-artifact` | `@v7` |
| Release Publish | GitHub CLI (`gh release`) | Runner pre-installed |

### Local Build & Test Commands

```bash
# Compile debug APK (uses local Gradle wrapper)
./gradlew :app:assembleDebug

# Run local JVM & Robolectric unit tests
./gradlew :app:testDebugUnitTest

# Check for Gradle deprecation warnings
./gradlew :app:assembleDebug --warning-mode=all

# Optional: bump local Gradle wrapper to match CI (outside AI Studio)
./gradlew :wrapper --gradle-version=9.9.4
```
