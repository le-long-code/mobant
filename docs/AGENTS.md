# MOBANT AI Agent Specification (`AGENTS.md`)

This document is the authoritative contract for AI coding agents (including Google AI Studio Build agents) reading, modifying, or extending **MOBANT**.

---

## 1. Core Identity & Invariants

- **Project Name:** `MOBANT` (Mobile Assistant for Agent Native Teams)
- **Package Namespace:** `com.example` (DO NOT rename directories or `namespace`)
- **Application ID:** `com.aistudio.mobant.k7vpxm` (DO NOT change once set)
- **Target Platform:** Android 17+ (`compileSdk = 37`, `targetSdk = 37`, `minSdk = 24`)
- **Build Toolchain:** AGP `9.1.1`, Kotlin `2.4.21`, KSP `2.3.14`, Compose BOM `2026.06.01`, CI Gradle `9.9.4` (Node.js 24 GitHub Actions)
- **Local Wrapper Note:** Keep `gradle/wrapper/gradle-wrapper.properties` at `9.3.1` inside AI Studio so builds use the pre-cached container distribution; CI pins `gradle-version: "9.9.4"` in `.github/workflows/build-apk.yml`.
- **UI Framework:** Jetpack Compose + Material 3 + `MobantTheme` (Studio Command Deck palette; bundled local fonts `Space Grotesk`, `Plus Jakarta Sans`, `JetBrains Mono` in `res/font/`)

---

## 2. Architectural Guardrails for Agents

1. **No Broad Storage Permissions:** Never add `READ_EXTERNAL_STORAGE`, `READ_MEDIA_IMAGES`, `READ_MEDIA_VIDEO`, or `MANAGE_EXTERNAL_STORAGE`. Use:
   - `WorkspaceStorageEngine` for app-managed artifacts
   - `ActivityResultContracts.PickVisualMedia` / `PickMultipleVisualMedia` for media imports
   - `SafFolderManager` (`OpenDocumentTree` / `OpenMultipleDocuments` + `DocumentFile`) for tablet directory & file access
2. **Android 17+ Adaptive UI Mandatory:** Never lock `screenOrientation` or `resizeableActivity="false"` in `AndroidManifest.xml`. Every new mini-app screen must adapt gracefully across Compact (`< 600dp`), Medium (`600dp–839dp`), and Expanded (`>= 840dp`) tablet widths using `BoxWithConstraints` (split-pane at `>= 720dp`) or `WindowSizeClass`.
3. **Plugin Registration via `MiniAppModule`:** Register new mini-apps in `MiniAppRegistry.modules` (`core/miniapp/MiniAppModule.kt`) rather than hardcoding tabs or Hub cards directly in `MobantApp` or `HubMiniAppScreen`.
4. **Cross-Mini-App Handoff Contract:** Mini-apps MUST interact through `MobantViewModel` handoff methods and record events in `HandoffEventEntity` (`fromMiniApp`, `toMiniApp`, `actionLabel`, `artifactName`).
5. **Android 14–17 Foreground Service Safety:** In `TutorialCaptureService`, always call `startForeground()` with `FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION` **before** `getMediaProjection()`, and register `MediaProjection.Callback` before `createVirtualDisplay()`. Request `POST_NOTIFICATIONS` at runtime on API 33+.
6. **Room Migration Discipline:** `MobantDatabase` is at **version 3**. Never use destructive fallback; always add an explicit `Migration(from, to)`.
7. **GitHub Actions Currency:** Keep all workflow actions in `.github/workflows/build-apk.yml` on **Node.js 24-native** major tags (`actions/checkout@v7`, `actions/setup-java@v6`, `actions/cache@v6`, `gradle/actions/setup-gradle@v6`, `actions/upload-artifact@v7`).
8. **Keep Files Modular & APK Lean:** Keep new Kotlin source files focused (~under 500 lines), preserve `signingConfigs` in `app/build.gradle.kts`, and keep unused dependencies commented out.

---

## 3. Data, Artifact & Settings Schemas

### Workspace Folders (`WorkspaceStorageEngine.DEFAULT_FOLDERS`)
`captures`, `qr_scans`, `notes`, `imports`, `tutorials` (plus user-created sanitized folders). All paths are resolved relative to `filesDir/mobant_workspace/` with canonical path-traversal validation.

### Room Entities (`MobantDatabase`, v3)
- **`WorkspaceArtifactEntity` (`workspace_artifacts`):** `name`, `folderName`, `relativePath`, `kind` (`PHOTO | VIDEO | QR_ARTIFACT | DOCUMENT | OTHER`), `mimeType`, `sizeBytes`, `sourceMiniApp` (`CAMERA | FILES | IMPORT | TUTORIALS | UPDATES | SYSTEM`), `metadataSummary`, `tags`.
- **`PinnedFolderEntity` (`pinned_folders`):** `treeUri`, `displayName`, `pinnedAtEpochMs`.
- **`HandoffEventEntity` (`handoff_events`):** `fromMiniApp`, `toMiniApp`, `actionLabel`, `artifactName`, `timestampEpochMs`.
- **`TutorialProjectEntity` (`tutorial_projects`):** `title`, `targetAppName`, `sessionFolder`, `status` (`DRAFT | CAPTURING | PAUSED`), `captureIntervalMs` (`100L..60_000L`, default `10_000L`).
- **`TutorialStepEntity` (`tutorial_steps`):** FK `tutorialId` (`ON DELETE CASCADE`), `orderIndex`, `artifactId`, `imageRelativePath`, `stepTitle`, `actionInstruction`, normalized spotlight (`focusX`, `focusY`, `focusWidth`, `focusHeight`), `isIncluded`.

### QR Artifact JSON Schema (`mobant.qr.v1`)
```json
{
  "schema": "mobant.qr.v1",
  "capturedAtEpochMs": 1797585540000,
  "format": "QR_CODE",
  "payloadType": "url | json | wifi | vcard | text",
  "rawPayload": "..."
}
```

### Tutorial Export Options (`TutorialPdfExportOptions`)
- **`PdfContentMode`:** `FULL_WALKTHROUGH` | `IMAGES_ONLY`
- **`PdfPageOrientation`:** `AUTO` | `PORTRAIT` | `LANDSCAPE`
- **`PdfPageSizePreset`:** `A4` (`595×842 pt`) | `LETTER` (`612×792 pt`) | `SCREEN_1080P` (`1080×1920 px`) | `NATIVE_IMAGE` (source dimensions, capped at `2048 px` long edge)

### Capture & Frame-Deduplication Contracts (`core/camera/CaptureSettings.kt`)
- **`VideoQualityOption`:** `SD` | `HD` | `FHD` | `UHD`
- **`StreamResolutionPreset`:** `AUTO` | `SD_480P` | `HD_720P` | `FHD_1080P` (`16:9` or `4:3`)
- **`FrameSensitivity`:** `HIGH` | `BALANCED` | `LOW` (drives `PerceptualFrameHasher` `dHash` / cell ratio / mean luma thresholds)
- **`FrameOutputFormat`:** `PNG` | `JPEG_92` | `JPEG_80`
- **`VideoMaxResolution`:** `P720` | `P1080` | `ORIGINAL`
- **`TitleCardStyle`:** `STUDIO_DARK` | `BLUEPRINT_TEAL` | `WARM_LIGHT` (`1280×720`)

---

## 4. Recommended Next Optimizations & Cost Guardrails with Google AI Studio

- **Add a Gemini Agent Mini-App (`Firebase AI Logic`):** Register a new `MiniAppModule` backed by **Firebase AI Logic** (`firebase-integration-android-rpc` + `firebase-ai-logic-android`) to auto-caption `TutorialStepEntity` screenshots, suggest spotlight callout descriptions, summarize scanned QR/Markdown artifacts, or auto-tag workspace media—no manual API key packaging required.
- **Estimated Annual AI Budget (300 active days/yr):** Solo prototyping runs **$0/yr** on Google AI Studio Free Tier; production Flash-Lite runs **~$4.30/yr** (solo, 15 ops/day) to **~$28.30/yr** (5-user team, 100 ops/day); Flash/Pro tiers range from **~$12–$227/yr** at team scale (see `docs/COST_ANALYSIS.md`).
- **Agent Cost-Optimization Rules:** Always downscale images sent to `Firebase.ai` (`<= 768x768` = 258 tokens), keep ZXing QR decoding, perceptual `dHash` deduplication, PDF rendering, and video frame extraction local (`$0`), default to Flash-Lite for step captioning/tagging, enforce **Firebase App Check**, and use structured JSON schemas with bounded `maxOutputTokens`.
- **Cloud Sync (Optional):** When multi-device team collaboration is needed, pair `MobantRepository` / `TutorialRepository` with Firebase Firestore + Google Sign-In via `CredentialManager`.
