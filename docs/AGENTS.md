# MOBANT AI Agent Specification (`AGENTS.md`)

This document is the authoritative contract for AI coding agents (including Google AI Studio Build agents) reading, modifying, or extending **MOBANT**.

---

## 1. Core Identity & Invariants

- **Project Name:** `MOBANT` (Mobile Assistant for Agent Native Teams)
- **Package Namespace:** `com.example` (DO NOT rename directories or `namespace`)
- **Application ID:** `com.aistudio.mobant.k7vpxm` (DO NOT change once set)
- **Target Platform:** Android 17+ (`compileSdk = 37`, `targetSdk = 37`, `minSdk = 24`)
- **Build Toolchain:** AGP `9.1.1`, Kotlin `2.4.21`, KSP `2.3.14`, Compose BOM `2026.06.01`, Room `2.7.0`, CameraX `1.5.0`, ZXing `3.5.3`, zip4j `2.11.5`, bundled ML Kit Text Recognition `16.0.1`, unbundled ML Kit Subject Segmentation `16.0.0-beta1`, unbundled ML Kit Face Detection `17.1.0`, CI Gradle `9.9.4` (Node.js 24 GitHub Actions)
- **Local Wrapper Note:** Keep `gradle/wrapper/gradle-wrapper.properties` at `9.3.1` inside AI Studio so builds use the pre-cached container distribution; CI pins `gradle-version: "9.9.4"` in `.github/workflows/build-apk.yml`.
- **UI Framework:** Jetpack Compose + Material 3 + `MobantTheme` (Studio Command Deck palette; bundled local fonts `Space Grotesk`, `Plus Jakarta Sans`, `JetBrains Mono` in `res/font/`)
- **Registered Mini-Apps (`MiniAppId`):** `HUB`, `CAMERA`, `FILES`, `IMAGE_EDITOR`, `PDF_EDITOR`, `TEXT_EDITOR`, `REMOTE_SERVERS`, `MCP_SERVERS`, `PAPIHOST_HUB`, `TUTORIALS`, `BROWSER`, `UPDATES`, `DOCS`, `PROFILE_SETTINGS`
- **Agent Hub Repo Manifest:** Keep root `project-manifest.json` (`schema_version: "1.0"`) and `docs/AGENT_HUB_COMPATIBILITY.md` in sync whenever Room schema, toolchain, CI workflows, or `docs/*.md` entrypoints change.

---

## 1b. Agent Collaboration & Questioning Protocol

- **When Asking Questions:** Always present concrete proposed solutions alongside **pros**, **cons**, and an explicit **recommendation** so the user can evaluate trade-offs before deciding.

---

## 2. Architectural Guardrails for Agents

1. **No Broad Storage Permissions:** Never add `READ_EXTERNAL_STORAGE`, `READ_MEDIA_IMAGES`, `READ_MEDIA_VIDEO`, or `MANAGE_EXTERNAL_STORAGE`. Use:
   - `WorkspaceStorageEngine` for app-managed artifacts
   - `ActivityResultContracts.PickVisualMedia` / `PickMultipleVisualMedia` for media imports
   - `SafFolderManager` (`OpenDocumentTree` / `OpenMultipleDocuments` + `DocumentFile`) for tablet directory & file access
2. **Android 17+ Adaptive UI Mandatory:** Never lock `screenOrientation` or `resizeableActivity="false"` in `AndroidManifest.xml`. Every new mini-app screen must adapt gracefully across Compact (`< 600dp`), Medium (`600dp–839dp`), and Expanded (`>= 840dp`) tablet widths using `BoxWithConstraints` (split-pane at `>= 720dp`) or `WindowSizeClass`.
3. **Plugin Registration via `MiniAppModule`:** Register new mini-apps in `MiniAppRegistry.modules` (`core/miniapp/MiniAppModule.kt`) rather than hardcoding tabs or Hub cards directly in `MobantApp` or `HubMiniAppScreen`.
4. **Cross-Mini-App Handoff Contract:** Mini-apps MUST interact through `MobantViewModel` handoff methods and record events in `HandoffEventEntity` (`fromMiniApp`, `toMiniApp`, `actionLabel`, `artifactName`).
5. **Android 14–17 Foreground Service Safety:** In `TutorialCaptureService`, always call `startForeground()` with `FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION` **before** `getMediaProjection()`, and register `MediaProjection.Callback` before `createVirtualDisplay()`. Request `POST_NOTIFICATIONS` at runtime on API 33+. Keep `ACTION_UPDATE_SMART_CONFIG` extras in sync with `SmartCaptureConfig`.
6. **Room Migration Discipline:** `MobantDatabase` is at **version 18** (`MIGRATION_1_2` through `MIGRATION_17_18`). Never use destructive fallback; always add an explicit `Migration(from, to)` and register it in `MobantDatabase.getInstance(...)`.
6b. **Remote Servers Security Invariants:** Store passwords, SSH private keys, passphrases, and API tokens exclusively inside `RemoteSecretVault` (`AndroidKeyStore` AES-256-GCM, excluded from `backup_rules.xml` and `data_extraction_rules.xml`) — never in Room columns, logs, or `HandoffEventEntity`. Enforce strict TOFU host-key pinning on SSH/SFTP (`evaluateTofuStatus`) and strict TLS verification on HTTPS (cleartext `http://` blocked unless explicitly opted in for trusted LANs).
6c. **Browser Mini-App Security Invariants (`docs/BROWSER_MINI_APP_PLAN.md`, `docs/BROWSER_AUTOMATION_PLAN.md`):** Validate all navigation and download URLs via `BrowserUrlAndMediaUtils` (`https://` default, prompt before cleartext `http://`, block `javascript:`, `data:`, `file:`, `content:`, `intent:`). Keep `allowFileAccess = false`, `allowContentAccess = false`, `mixedContentMode = MIXED_CONTENT_NEVER_ALLOW`, Safe Browsing enabled on API 26+, and zero `@JavascriptInterface` bridges (use one-shot `evaluateJavascript` only, including for `BrowserAutomationUtils` snapshots/actions). Keep Safe Mode confirmation gates active for password/destructive automation actions and redact password values in exported JSON trace bundles. Stream downloads/artifacts into `WorkspaceStorageEngine` `/imports/downloads` with canonical path-traversal checks and 250 MB safety cap; never persist cookies/auth headers in Room or `HandoffEventEntity`.
6d. **Multi-User & Multi-Workspace Invariants (`v16` — `docs/MULTI_USER_WORKSPACE_PLAN.md`):** Keep local-only users in Room (`local_users`) with salted PBKDF2-HMAC-SHA256 PIN hashes (never plaintext). Separate UI tier (`UserProfileLevel`) from workspace RBAC (`OWNER | EDITOR | VIEWER` on `workspace_memberships`). Scope every DAO query and file write to the active `workspaceId`, partition new workspace files under `mobant_workspace/workspaces/<workspaceUid>/` with trailing-separator canonical checks (`startsWith(baseDir + File.separator)`), and namespace `RemoteSecretVault` keys as `u:<userId>:w:<workspaceId>:s:<serverUid>` (or `u:<userId>:global:s:<serverUid>`). Document clearly that local profiles provide workflow isolation, not root/OS-level multi-tenant security.
6e. **MCP Client Security Invariants (`v17` — `docs/MCP_SERVERS_PLAN.md`, Sprints 4–7, 8B, 8C & 8D):** Implement **Streamable HTTP** (single `POST` endpoint supporting JSON + SSE) and **SSH-tunneled `stdio`** (reusing `JSch` TOFU host-key pinning). Enforce `https://` by default (opt-in cleartext only for trusted LANs), block non-HTTP schemes and metadata IPs (`169.254.169.254`), store Bearer/OAuth tokens solely in `RemoteSecretVault`, require OAuth 2.1 **PKCE (`S256`)** + **RFC 9728** discovery + **RFC 8707** resource indicators, and forbid token passthrough. Never interpolate untrusted arguments into SSH shell strings (use separate `executable` + POSIX-quoted `args`). Enforce human-in-the-loop **Safe Mode** confirmation on any tool where `readOnlyHint != true` (defaulting boolean `dry_run` schema params to `true` and preserving one-tap **Dry Run** previews), block mutating calls for `VIEWER`, cap streaming responses (5 MB JSON / 50 MB resources), and redact secrets/auth headers in `mcp_activity_logs`. Persist `initialize.instructions` / `tokenExpiresAtIso` in existing `serverInfoJson` (no Room migration) and keep `X-WS-RateLimit-*` / `X-RateLimit-*` quota telemetry and large-catalog search/prefix filters pure-JVM testable. For Sprint 8C, always redact secret-like JSON keys in `McpPresetStore` (`McpPresetsCodec.sanitizePresetArgsJson`) before persisting, enforce `VIEWER` RBAC and global **Safe Mode** confirmations on Hub-pinned presets, and never auto-execute incoming `HandoffAction.SendToMcpTool` payloads (always route through `McpSendToToolDialog` prefill). For Sprint 8D (`McpEmailComposer.kt` / `McpEmailComposerDialog.kt`), never hardcode vendor email tool names (discover dynamically via JSON Schema), default `sandbox`/`dry_run` to `true` when supported, auto-attach per-draft `idempotency_key`, show non-blocking warnings when secret-like strings appear in message bodies, reuse `McpPresetStore` for email templates (no Room migration), and always route sends through `requestToolInvocation(...)` so `VIEWER` RBAC and Safe Mode are enforced.
6f. **PapiHost Hub & Cloud Sync Invariants (`v18` — `docs/PAPIHOST_HUB_MINI_APP_PLAN.md`, `docs/PAPIHOST_SYNC_AND_SHARING_PLAN.md`):** Build `PapiHostHubMiniAppScreen` strictly as a thin companion over `McpServersController` (never duplicate HTTP, Vault, or Safe Mode logic). Never hardcode `applh.com/mcp` URLs, `member_id`s, or `ph_mcp_*` tokens. Validate tool arguments locally via `PapiHostParsers.validateArgumentsAgainstSchema(...)` before mutating or validator calls (`papihost-php-mcp` v1.7.0 enforces strict `-32602` validation; `papihost_hub_digest` takes no `project` arg). For `PapiHostSyncEngine`, track state in atomic sidecar `mobant_sync_index.json`, exclude sensitive files (`remote_secrets_vault`, keystores, `.env`, `.pem`, SSH keys) and server-disallowed active extensions, enforce a `5 MB` default cap matching `mcp://quotas` with raw videos excluded by default, require Safe Mode confirmation + secret check before uploads, block loopback/private/metadata targets on presigned and OAuth URLs, stream binaries via presigned URLs **without** `Authorization` headers or redirects, verify exact remote SHA-256 ETag matches via `vfs_stat` and session lock state before deleting local bytes into `OFFLOADED_STUB`, and route all Agent Hub mutations (`endorse`, `vote`, etc.) through `requestToolInvocation(...)`.
7. **Offline ML Kit & Redaction Invariants:**
   - Use bundled `com.google.mlkit:text-recognition:16.0.1` (`OcrAndRedactionEngine`) for on-device OCR—never require network access or cloud API keys for baseline OCR or PII redaction.
   - Keep `detectSensitiveRegions` / `classifySensitiveText` pure Kotlin so JVM tests pass without ML Kit native binaries; wrap `TextRecognition.getClient(...)` calls safely so failures degrade cleanly.
   - `TutorialRepository.replaceStepWithRedactedBitmap(...)` writes a **new timestamped PNG** (`redacted_<stepId>_<ts>.png`) so Coil refreshes step thumbnails automatically without needing a cache-bust token.
8. **GitHub Actions Currency & Fail-Closed Signing:** Keep all workflow actions in `.github/workflows/build-apk.yml` on **Node.js 24-native** major tags (`actions/checkout@v7`, `actions/setup-java@v6`, `actions/cache@v6`, `gradle/actions/setup-gradle@v6`, `actions/upload-artifact@v7`). Keep `DEBUG_KEYSTORE_BASE64` (Repository secret, passed via `env:`) as the primary signing source with `debug.keystore.base64` file fallback, `keytool` `SHA256` verification, and `exit 1` when missing—never reintroduce silent random keystore generation. Never modify local `debug.keystore` or `debug.keystore.base64`, and never paste keystore contents into chat or docs.
9. **Keep Files Modular & APK Download Lean:** Keep new Kotlin source files focused (~under 500 lines), preserve `signingConfigs` in `app/build.gradle.kts`, and keep unused dependencies commented out (`firebase-ai`, `firebase-bom`, `firebase-appcheck-*` remain commented until explicitly requested). Preserve the opt-in `-PmobantAbiFilters` and `-PmobantCompressNativeLibs` Gradle properties used by `.github/workflows/build-apk.yml` so GitHub Release downloads stay minimized (`~34 MB` `arm64-v8a` with compressed native libs) while AI Studio emulator builds remain universal (`x86_64`). See `docs/DEVELOPER_GUIDE.md` Section 8 before adding large native SDKs or toggling R8 / unbundled ML Kit.

---

## 3. Data, Artifact & Settings Schemas

### Workspace Folders (`WorkspaceStorageEngine.DEFAULT_FOLDERS`)
`captures`, `qr_scans`, `notes`, `imports`, `tutorials` (plus user-created sanitized folders). All paths are resolved relative to `filesDir/mobant_workspace/` with canonical path-traversal validation (including `ZipArchiveExtractor` for `ZIP`/`7Z` archives).

### Room Entities (`MobantDatabase`, v18)
- **`WorkspaceArtifactEntity` (`workspace_artifacts`):** `name`, `folderName`, `relativePath`, `kind` (`PHOTO | VIDEO | QR_ARTIFACT | DOCUMENT | OTHER`), `mimeType`, `sizeBytes`, `sourceMiniApp` (e.g., `CAMERA | FILES | IMPORT | SAF_IMPORT | TUTORIALS | BROWSER | CAMERA_STREAM | VIDEO_FRAME | TITLE_CARD | REDACTION | PDF_STUDIO | REMOTE_SERVERS | UPDATES | SYSTEM`), `metadataSummary`, `tags`.
- **`PinnedFolderEntity` (`pinned_folders`):** `treeUri`, `displayName`, `pinnedAtEpochMs`.
- **`HandoffEventEntity` (`handoff_events`):** `fromMiniApp`, `toMiniApp`, `actionLabel`, `artifactName`, `timestampEpochMs`.
- **`TutorialProjectEntity` (`tutorial_projects`):** `title`, `targetAppName`, `sessionFolder`, `status` (`DRAFT | CAPTURING | PAUSED`), `captureIntervalMs` (`100L..60_000L`, default `10_000L`), `tutorialUid`, `revision`, `lastSyncedHash`, `lastSyncedRevision`, `lastSyncedPdfPath`.
- **`TutorialStepEntity` (`tutorial_steps`):** FK `tutorialId` (`ON DELETE CASCADE`), `orderIndex`, `artifactId`, `imageRelativePath`, `stepTitle`, `actionInstruction`, normalized spotlight (`focusX`, `focusY`, `focusWidth`, `focusHeight`), `isIncluded`, `ocrText` (v5), `ocrStatus` (v5), `stepUid` (v6), `sourceContentHash` (v6), normalized safe-zone (`safeZoneX`, `safeZoneY`, `safeZoneWidth`, `safeZoneHeight`, `safeZoneStatus`, v10), `level` (`0..100`, default `0`, v11), `extraSafeZonesJson` (v12), `outlineLevel` (`0..6`, `0` = body slide, `1..6` = `H1..H6`, v13), `isDivider` (chapter cover flag, v13), `subjectCutoutsJson` (separate ML Kit cutout layer metadata + polygon contours, v14), `subjectCutoutStatus` (`"" | "DONE" | "EMPTY" | "MODEL_PENDING" | "FAILED"`, v14), `spatialDx`, `spatialDy`, `spatialDz` (v18).
- **`ImageEditRecipeEntity` (`image_edit_recipes`, v4):** `sourceKey` (PK), `displayName`, `recipeJson`, `exportFormat` (`PNG | JPEG | WEBP`), `exportQuality`, `exportResize`, `updatedAtEpochMs`.
- **`PdfEditRecipeEntity` (`pdf_edit_recipes`, v7):** `sourceKey` (PK), `displayName`, `recipeJson`, `exportPreset`, `hasEmbeddedManifest`, `pageCount`, `updatedAtEpochMs`.
- **`TextDocumentEntity` (`text_documents`, v8):** `sourceKey` (PK), `sourceType`, `uriOrPath`, `displayName`, `format`, `isPinned`, `contentHash`, `sizeBytes`, `lineEnding`, `hasBom`, `lastCursorIndex`, `isReadOnly`, `lastOpenedAtEpochMs`, `draftText`, `updatedAtEpochMs`.
- **`RemoteServers` (v9, no plaintext secrets):** `remote_servers` (`RemoteServerEntity`), `remote_host_keys` (`TrustedHostKeyEntity`), `remote_ssh_snippets` (`SshSnippetEntity`), `remote_https_presets` (`HttpsPresetEntity`), `remote_activity_logs` (`RemoteActivityLogEntity`).
- **`Browser` (v15):** `browser_bookmarks` (`BrowserBookmarkEntity`, composite unique index on `(workspaceId, url)` since `v16`) and `browser_downloads` (`BrowserDownloadEntity`, status `DOWNLOADING | COMPLETED | FAILED | CANCELLED`, linked to `artifactId`).
- **`Multi-User & Workspaces` (v16 — `docs/MULTI_USER_WORKSPACE_PLAN.md`):** `local_users`, `workspaces`, `workspace_memberships` (`OWNER | EDITOR | VIEWER`), plus indexed `workspaceId` (default `1`) across scoped tables backfilled to `"Default Operator"` / `"Personal"`.
- **`MCP Servers` (v17 — `docs/MCP_SERVERS_PLAN.md`):** `mcp_servers` (Streamable HTTP / SSH `stdio`, `workspaceId` nullable for personal/global scope, `secretKeyAlias` in `RemoteSecretVault`), `mcp_cached_capabilities` (`TOOL | RESOURCE | PROMPT`), and `mcp_activity_logs` (redacted).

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

### Tutorial Export Options (`TutorialExporter`, `TutorialCroppedZoneZipExporter` & `TutorialCutoutZipExporter`)
- **`TutorialExportFormat`:** `PDF_AND_MD` | `ZIP_ARCHIVE` | `PDF_MD_AND_ZIP` | `CROPPED_IMAGES_ZIP` | `SUBJECT_CUTOUTS_ZIP`
- **`CropImageFormat`:** `PNG` | `JPEG` (used by `CROPPED_IMAGES_ZIP` with `includeUnzonedFallback = false` default)
- **`CutoutWebpMode`:** `LOSSLESS` | `LOSSY_90` | `LOSSY_80` (used by `SUBJECT_CUTOUTS_ZIP` with transparent WebP assets)
- **Level Range Filter (`minLevel..maxLevel`):** Applied to visual outputs across all formats; Markdown writes `Level Filter` (when filtered) and `- **Level:** N/100` per step. Embedded `mobant_manifest.json` saves `"level"` clamped `0..100` (`optInt("level", 0)` fallback) and `computeStepHash` appends `"|L<n>"` only when `n != 0` to keep legacy level-0 deck hashes invariant.
- **Slide Outline Hierarchy (`docs/SLIDE_HIERARCHY_PLAN.md`):** Pure-Kotlin `SlideOutlineTree` derives implicit HTML-style hierarchy from `orderIndex` + `outlineLevel` (`0` = body, `1..6` = `H1..H6`) with capped indent (`4` steps), ancestor-preserving & branch-scope filtering, subtree move, and safe promote-vs-delete dialog. Manifest saves `"outlineLevel"` (`0..6`) and `"isDivider"` (`false` default), conditionally hashing `"|H<n>"` and `"|D1"` only when non-default. Markdown exports `outlineLevel 1..6` as native `#..######` headings.
- **Cropped Free-Zone Archive (`mobant.cropped_zones/v1`):** Writes `<rootFolder>/images/step_XX_<name>_{crop|full}.{png|jpg}` and `<rootFolder>/index.json` using EXIF-aware streaming bitmap crop + `recycle()` in `finally`. Keep crop math pure Kotlin inside `SlideLevelAndCropMath.kt` (`>= 1x1` in-bounds clamping).
- **Subject Cutouts Archive (`mobant.subject_cutouts/v1`, `docs/SUBJECT_CUTOUTS_PLAN.md`):** Stores extracted multi-subject silhouettes separately from `safeZone` rects (`subjectCutoutsJson` + `<sessionFolder>/cutouts/*.webp`). Exports `<rootFolder>/images/step_XX_subject_YY_<name>.webp` + `<rootFolder>/index.json` with threshold (`0.6f` default), edge-margin/OCR filter config, pixel & normalized bounds, confidence stats, and simplified contour polygons. Keep mask math pure Kotlin inside `capture/SubjectCutoutMath.kt`.
- **`PdfContentMode`:** `FULL_WALKTHROUGH` | `IMAGES_ONLY`
- **`PdfPageOrientation`:** `AUTO` | `PORTRAIT` | `LANDSCAPE`
- **`PdfPageSizePreset`:** `A4` (`595×842 pt`) | `LETTER` (`612×792 pt`) | `SCREEN_1080P` (`1080×1920 px`) | `NATIVE_IMAGE` (source dimensions, capped at `2048 px` long edge)

### Capture, Triage, OCR & Image Editor Contracts
- **`VideoQualityOption`:** `SD` | `HD` | `FHD` | `UHD`
- **`StreamResolutionPreset`:** `AUTO` | `SD_480P` | `HD_720P` | `FHD_1080P` (`16:9` or `4:3`)
- **`FrameSensitivity`:** `HIGH` | `BALANCED` | `LOW` (drives `PerceptualFrameHasher` `dHash` / cell ratio / mean luma thresholds)
- **`FrameOutputFormat`:** `PNG` | `JPEG_92` | `JPEG_80`
- **`VideoMaxResolution`:** `P720` | `P1080` | `ORIGINAL`
- **`TitleCardStyle`:** `STUDIO_DARK` | `BLUEPRINT_TEAL` | `WARM_LIGHT` (`1280×720`)
- **`SmartCaptureConfig` (`capture/TutorialCaptureState.kt`):** `ignoreSystemBars`, `detectRevisits`, `requireSettleFrame`, `skipBlankFrames`, `autoSpotlightDiff`, `recursiveCropBorders`, `maxSessionSteps` (`100` default; `0` = off), `idleAutoPauseMs` (`180_000L` default; `0` = off), `pipelineConfig` (`FramePipelineConfig`, synced via `withPipelineConfig(...)` / `syncedFromLegacyToggles()` and serialized via `EXTRA_PIPELINE_CONFIG_JSON`).
- **`FramePipelineEngine` (`capture/FramePipeline*.kt`, `docs/FRAME_PIPELINE_PLAN.md`):** Ordered linear layer stack (`RESIZE_CLAMP`, `BORDER_CROP`, `SKIP_BLANK`, `SKIP_DUPLICATE`, `SKIP_REVISIT`, `REQUIRE_SETTLE`, `BRIGHTNESS_GATE`, `ORIENTATION_GATE`, `BLUR_GATE`, `QR_GATE`, `FACE_DETECTION`, `OCR_GATE`, `PII_REDACT`, `AUTO_SPOTLIGHT`) with presets (`DEFAULT_TUTORIAL`, `NO_FACES`, `PRIVACY_SAFE`, `FAST_RAW`). Uses unbundled ML Kit Face Detection (`PERFORMANCE_MODE_FAST`, fail-open `ModelPending`), caches OCR per frame inside `FrameContext`, recycles intermediate bitmaps immediately, and bypasses gates (while keeping transforms) on manual `Snap Now`.
- **`TriageFlagReason` (`capture/TutorialSlideTriage.kt`):** `BLANK` | `DUPLICATE` | `REVISIT` | `BURST_INTERMEDIATE`
- **`RedactionStyle` (`capture/OcrAndRedactionEngine.kt`):** `PIXELATE` (`Blur Mosaic`) | `SOLID_BAR` (`Solid Bar`)
- **`SensitiveKind` (`capture/OcrAndRedactionEngine.kt`):** `EMAIL` | `API_KEY_OR_TOKEN` | `CARD_NUMBER` | `PHONE` | `IPV4`
- **`ImageEditor` (`ui/editor/ImageEditorModels.kt`):** `EditorToolTab` (`ADJUST | FILTERS | CROP | TRANSFORM | MARKUP | EXPORT`), `ImageFilterPreset` (10 presets), `MarkupTool` (`PEN | HIGHLIGHTER | ARROW | RECT | OVAL | REDACT | TEXT`), `ImageExportFormat` (`PNG | JPEG | WEBP`), `ExportResizePreset` (`ORIGINAL | PX_2048 | PX_1920 | PX_1280 | PX_800`)
- **`Tutorials Workspace & Slideshow` (`ui/tutorials/`):** `TutorialWorkspaceMode` (`RECORD | EDIT`) keeps `TutorialRecordingPanel` focused on index-only thumbnails, hero preview, and quick capture controls (with `< 360dp` split-screen sidebar and `< 250dp` 1-col grid layouts, `>= 720dp` split-pane). `TutorialSlideshowPlayer` + `TutorialSlideshowOverlays` must restore system bars (`WindowInsetsControllerCompat`) and `FLAG_KEEP_SCREEN_ON` in `onDispose`, preserve `slideshow_counter_text` on the clickable counter `Surface` for Compose semantics, and only intercept single-finger pan when zoomed (`scale > 1.01f`).

---

## 4. Recommended Next Optimizations & Cost Guardrails with Google AI Studio

- **Optional Cloud AI Mini-App (`Firebase AI Logic`):** When requested by the user, provision **Firebase AI Logic** (`firebase-integration-android-rpc` + `firebase-ai-logic-android`) with **Firebase App Check** (no API key packaging required) to add higher-level cloud reasoning on top of MOBANT's local pipeline (e.g., rewriting raw OCR text into polished SOP steps, summarizing decks, or Q&A across workspace artifacts).
- **Recommended Models & Failover:** Use **`gemini-4-hydrogen`** (`ThinkingLevel.LOW`) as primary with **`gemini-3.5-flash-lite`** (`ThinkingLevel.MINIMAL`) fallback for high-volume tagging/captioning, and enforce structured JSON output (`Schema.obj(...)`) with bounded `maxOutputTokens`.
- **Pre-Filtering & Privacy Rules Before Any Cloud Call:**
  1. Run `TutorialSlideTriage` / `PerceptualFrameHasher` locally first (`$0`) so duplicate, blank, revisited, and burst slides are never uploaded.
  2. Offer local `OcrAndRedactionEngine` PII redaction prior to upload so secrets, emails, cards, phones, and IPs never leave the tablet.
  3. Downscale upload copies to `<= 768x768` (258 tokens/image) while keeping full resolution locally in `mobant_workspace/`.
  4. Keep ZXing QR decoding, bundled ML Kit OCR, perceptual `dHash` deduplication, Image Editor rendering, PDF/ZIP export, and video frame extraction 100% on-device (`$0`).
- **Cloud Sync (Optional Sprint 9B):** Local-only multi-user & multi-workspace is the approved v1 target (`v16`). When cross-device team collaboration is explicitly requested later, pair `workspaceUid` / `userUid` records with Firebase Firestore + Google Sign-In via `CredentialManager`.
- **Agentic MCP Loop (Optional Sprint 9A):** Once the standalone MCP Client (`v17`) is shipped, optionally bind cached MCP tool schemas to **Firebase AI Logic** (`Firebase.ai`) while keeping prompt-token caps, local PII redaction, and Safe Mode human approval gates active.
