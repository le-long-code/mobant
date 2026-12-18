# MOBANT Developer Guide

This document describes the architecture, Android 17+ (API 37) engineering standards, and extension points for **MOBANT**.

---

## 1. Platform & Toolchain Baseline

- **Language:** Kotlin 2.4.21 + Jetpack Compose (BOM `2026.06.01`)
- **SDK Targets:** `compileSdk = 37`, `targetSdk = 37` (Android 17+), `minSdk = 24`
- **Build System:** Gradle Kotlin DSL + Version Catalog (`gradle/libs.versions.toml`) + KSP (`2.3.14`)
- **Application ID vs Namespace:**
  - `namespace = "com.example"` (keeps `R` class and directory layout intact)
  - `applicationId = "com.aistudio.mobant.k7vpxm"` (unique install identity on tablet)

---

## 2. Android 17+ (API 37) Best Practices Implemented

1. **Unrestricted Orientation & Resizability:** Android 17 ignores manifest orientation and aspect-ratio locks on displays `sw >= 600dp`. MOBANT uses `NavigationSuiteScaffold` (`NavigationRail` on tablet / `NavigationBar` on phone) and `BoxWithConstraints` responsive layouts (`CameraMiniAppScreen`, `FileManagerMiniAppScreen`, `HubMiniAppScreen`) so portrait, landscape, split-screen, and desktop windowing all render cleanly.
2. **Edge-to-Edge Window Insets:** `MainActivity` calls `enableEdgeToEdge()`, and `MobantApp` wraps content in `Scaffold(contentWindowInsets = WindowInsets.safeDrawing)`.
3. **Camera Preview Geometry:** `CameraMiniAppScreen` uses CameraX `LifecycleCameraController` bound to `PreviewView`, preventing stretched or misrotated viewfinders during tablet rotation or multi-window resizing.
4. **Least-Privilege Storage & Media Access:**
   - Internal structured workspace under `filesDir/mobant_workspace/`
   - External media import via `ActivityResultContracts.PickMultipleVisualMedia` (zero permissions)
   - External tablet directory access via SAF `ActivityResultContracts.OpenDocumentTree` + `takePersistableUriPermission` + `DocumentFile`
   - Safe cross-app export/sharing via `FileProvider` (`${applicationId}.fileprovider`)

---

## 3. Architecture Overview

```text
MainActivity (enableEdgeToEdge + MobantTheme)
  └── MobantApp (NavigationSuiteScaffold + BackHandler + Cross-App Snackbar)
        ├── HubMiniAppScreen
        ├── CameraMiniAppScreen (CameraX + QrCodeAnalyzer)
        ├── FileManagerMiniAppScreen (List-Detail + WorkspaceArtifactInspector / SafEntryInspector)
        └── GuideDocsMiniAppScreen
              ▲
              │ StateFlow<MobantUiState> / SharedFlow<UiMessage>
        MobantViewModel
              ▲
        MobantRepository
          ├── MobantDatabase (Room + KSP: WorkspaceArtifactEntity, PinnedFolderEntity, HandoffEventEntity)
          ├── WorkspaceStorageEngine (filesDir/mobant_workspace + FileProvider)
          ├── SafFolderManager (DocumentFile + persistable URI permissions)
          └── DataStore Preferences (activeTargetFolder, darkThemeOverride)
```

---

## 4. Adding a New Mini-App

1. Add a new enum entry to `MiniAppId` and register a `MiniAppDescriptor` in `MiniAppRegistry` (`core/miniapp/MiniAppContracts.kt`).
2. Add any cross-app handoff methods to `MobantViewModel` and log transitions via `repository.recordHandoff(...)` so the Hub's Handoff Log stays accurate.
3. Add the destination icon/label to `TopDestinations` and route it inside `MobantApp.kt`.
4. Ensure all interactive controls set `Modifier.testTag("snake_case_tag")`, use `48.dp+` touch targets, and support `BoxWithConstraints` tablet layouts.
5. **Cost-Aware AI Mini-Apps:** Before sending CameraX photos to `Firebase.ai`, downscale an upload copy to `<= 768x768` (258 tokens/image) while retaining full resolution in `WorkspaceStorageEngine`, route simple tagging to **Flash-Lite**, and enable **Firebase App Check**. See [COST_ANALYSIS.md](COST_ANALYSIS.md) for full annual estimates.

---

## 5. Local Build & Test Commands

```bash
# Compile debug APK
./gradlew :app:assembleDebug

# Run local JVM & Robolectric unit tests
./gradlew :app:testDebugUnitTest
```
