# Browser Mini-App Implementation Plan (`docs/BROWSER_MINI_APP_PLAN.md`)

Status: **Implemented (v1 — Room v15)**  
Mini-App ID: `MiniAppId.BROWSER` (`route = "browser"`)  
Category: `MiniAppCategory.CAPTURE`  

## 1. Goals & Approved Decisions

Add a focused, secure, zero-APK-bloat **Internet Browser** mini-app inside MOBANT serving two core workflows:

1. **Save webpage screenshots directly to Tutorial slides** (with optional scroll-step capture, duplicate filtering, source attribution, and offline PII checking).
2. **Download multimedia from pages or links** (images, videos, audio, and direct files) directly into the MOBANT Workspace with zero broad storage permissions.

| Decision | Chosen Option | Key Rationale |
| :--- | :--- | :--- |
| **Q1. Screenshot Mode** | **Viewport + "Snap & Scroll" series** | Fits 16:9/A4 slide aspect ratios, avoids giant-bitmap OOM and sticky-header glitches, and captures long docs as sequential slides. |
| **Q2. Media Detection** | **`DownloadListener` + long-press + on-demand "Find Media" sheet** | One-shot user-triggered DOM scan (`evaluateJavascript`) avoids permanent JS bridges while supporting batch download of `<img>`, `<video>`, `<audio>`, `<source>`, and media links. |
| **Q3. Download Destination** | **Internal Workspace (`/imports/downloads`)** | Zero extra Android permissions; registers `WorkspaceArtifactEntity` rows immediately usable in **File Manager**, **Image Editor**, and **Tutorials**. |
| **Q4. State & Tabs** | **Lightweight tabs (max 3) + Room Bookmarks & Downloads** | Balances tablet multitasking with low `WebView` RAM usage; persists bookmarks and download history via explicit Room `MIGRATION_14_15`. |
| **Q5. Tutorial Integration** | **Pinned "Active Tutorial" Quick-Snap bar** | 1-tap capture straight into the active deck with `#N` counter chip, optional source attribution, and post-capture shortcuts (**Edit Image**, **View Slide**, **Blur PII**). |

## 2. Architecture & Module Layout

- **Pure-Kotlin Logic & Security (`data/browser/BrowserUrlAndMediaUtils.kt`)**
  - URL normalization & validation (`https://` default, explicit prompt before cleartext `http://`, blocks `javascript:`, `data:`, `file:`, `content:`, `intent:` schemes).
  - Download filename sanitization (strips traversal segments, control chars, adds safe extension from MIME).
  - Safe one-shot `MEDIA_SCAN_JAVASCRIPT` and JSON parser (`parseMediaCandidatesJson`) deduplicating `http`/`https` media URLs.
  - Pure Kotlin source-attribution formatting so core logic is covered by fast JVM unit tests.
- **Download Engine (`data/browser/BrowserDownloadEngine.kt`)**
  - Reuses existing `OkHttp` client (0 MB added APK weight).
  - Forwards active `WebView` `CookieManager` cookie header and `User-Agent` in memory (never persisted to Room or handoff logs).
  - Streams to `/imports/downloads` inside `WorkspaceStorageEngine` with canonical path-traversal check, 250 MB safety cap, progress callbacks, and cooperative cancellation.
  - Registers completed files as `WorkspaceArtifactEntity` (`sourceMiniApp = "BROWSER"`).
- **Persistence (`data/local/`, Room `v14 → v15`)**
  - `BrowserBookmarkEntity` (`browser_bookmarks`) — unique index on `url`.
  - `BrowserDownloadEntity` (`browser_downloads`) — tracks `DOWNLOADING | COMPLETED | FAILED | CANCELLED`, size, MIME, `artifactId`, `relativePath`, and `sourcePageUrl`.
  - Explicit `MIGRATION_14_15` registered in `MobantDatabase.getInstance(...)`.
- **Repository (`data/repository/BrowserRepository.kt`)**
  - Wired through `AppContainer` (`browserRepository`).
- **UI & State (`ui/browser/`)**
  - `BrowserUiState.kt` — tabs (up to 3), loading/progress, UA/privacy toggles, quick-snap state, media scan candidates, side-pane tab.
  - `BrowserController.kt` — URL routing, tab management, bookmarks CRUD, download queue & cancel/retry, media scan handling, screenshot-to-tutorial capture (with optional `PerceptualFrameHasher` dedup & offline `OcrAndRedactionEngine` PII check).
  - `BrowserToolbars.kt` — address bar, tab strip, collapsible Active Tutorial Quick-Snap bar, post-capture action banner.
  - `BrowserWebViewHost.kt` — `WebView` lifecycle wrapper, safe `WebSettings`, `DownloadListener`, long-press `HitTestResult` context menu, viewport capture & scroll-by-viewport capture.
  - `BrowserSidePane.kt` — adaptive **Media / Bookmarks / Downloads** panel (`>= 720dp` side pane, `< 720dp` modal bottom sheet).
  - `BrowserMiniAppScreen.kt` — adaptive `BoxWithConstraints` host, `BackHandler`, cleartext prompt dialog, bookmark dialog.

## 3. Cross-Mini-App Handoffs

- **QR / External → Browser:** `HandoffAction.OpenUrlInBrowser` (`MobantViewModel.handoffOpenUrlInBrowser(...)`) opens valid `http`/`https` URLs directly in the Browser mini-app.
- **Browser → Tutorials:** Captures append directly to the selected `TutorialProjectEntity` with page title & URL saved in `actionInstruction` (when attribution is enabled).
- **Browser → Image Editor:** Post-capture **Edit** action and completed image downloads hand off via `handoffEditWorkspaceImage`.
- **Browser → File Manager:** Completed downloads hand off via `handoffOpenArtifactInFiles`.
- **Browser → PDF Studio / Text Studio:** Completed PDF or text downloads can route directly via `handoffOpenDownloadedBrowserArtifact`.

## 4. Security & Policy Safeguards

- Zero new Android permissions (`INTERNET` is already declared; no `READ_MEDIA_*` / `WRITE_EXTERNAL_STORAGE`).
- `allowFileAccess = false`, `allowContentAccess = false`, `allowFileAccessFromFileURLs = false`, `allowUniversalAccessFromFileURLs = false`.
- `mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW` unless cleartext is explicitly approved for the current page.
- Safe Browsing enabled on API 26+.
- No `@JavascriptInterface` bridge exposed to arbitrary web content.
- Optional **Privacy Mode** (ephemeral cookies/cache toggle) + 1-tap **Clear Session / Cookies** control.
- Clean DRM / `blob:` messaging instead of unsupported stream extraction.

## 5. Verification

- JVM unit tests in `app/src/test/java/com/example/browser/BrowserUrlAndMediaUtilsTest.kt`.
- Full debug build verification via `compile_applet`.

## 6. v2 Extension — Automation, DOM Snapshots & Screen Analysis

See [`docs/BROWSER_AUTOMATION_PLAN.md`](BROWSER_AUTOMATION_PLAN.md) for the Playwright-inspired **Auto** tab added inside `BrowserInspectorPanel` (structured interactive DOM snapshot with Shadow DOM / same-origin iframe traversal, ranked locators, Set-of-Mark PNG capture, page health audit, baseline visual diff, OCR/PII scan, safe-mode playbook runner, console/network diagnostics, and redacted JSON trace export — zero `@JavascriptInterface` bridges, zero new permissions, zero Room schema bump).

