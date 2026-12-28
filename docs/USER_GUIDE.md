# MOBANT User Guide & Tablet APK Installation

Welcome to **MOBANT** (*Mobile Assistant for Agent Native Teams*). This guide explains how to install and update the MOBANT APK on your Android tablet and how to use all embedded mini-apps: **Hub**, **Camera & QR**, **File Manager**, **Image Editor**, **Tutorials**, **Browser**, **Updates**, and **Guide & Docs**.

---

## 1. Getting & Updating the APK on Your Tablet

Google AI Studio previews Android apps in a cloud emulator and does not always show a one-click "Download APK" button—especially in mobile tablet browsers. Use one of these workflows:

1. **Method A — Push to GitHub + Direct APK Release (Recommended for Tablets)**
   - Push this project to GitHub using the **GitHub** workspace action in Google AI Studio.
   - Add a **Repository secret** (not an Environment secret) named **`DEBUG_KEYSTORE_BASE64`** under **Settings → Secrets and variables → Actions → Repository secrets**. See [Developer Guide §7](DEVELOPER_GUIDE.md#7-github-actions-cicd-githubworkflowsbuild-apkyml) for the one-time setup command.
   - `.github/workflows/build-apk.yml` automatically builds a download-optimized **`arm64-v8a` `mobant.apk` (~34 MB, compressed native libs + offline ML Kit OCR included)** with **Gradle 9.9.4** and Node.js 24-native GitHub Actions, signs it consistently from `DEBUG_KEYSTORE_BASE64` (falling back to `debug.keystore.base64` if present, and failing clearly instead of generating a random key), increments the version (`1.0.<run>`), embeds `DEFAULT_GITHUB_REPO`, prints the `SHA256` fingerprint in the build log, and publishes directly to **GitHub Releases**. *(For older 32-bit `armeabi-v7a` tablets, see the ABI note in `docs/DEVELOPER_GUIDE.md`.)*
   - **Browser 1-Tap Bookmark:** Bookmark `https://github.com/<your-user>/<your-repo>/releases/latest/download/mobant.apk` on your tablet to fetch the newest build directly.
   - **Obtainium Auto-Updater:** Install [Obtainium](https://obtainium.im/) and add your GitHub repository URL for automatic release checks.
2. **Method B — Publish / Google Play Internal Testing**
   - Use the **Publish** panel in Google AI Studio to check available deployment tracks.
3. **Method C — Google AI Studio Settings Menu / Desktop Site / WebUSB**
   - Enable **Desktop site** in Chrome/Edge on your tablet if toolbar icons are hidden, then open **Settings** to generate an **APK/AAB**, **Download ZIP**, or **Install on Device** (WebUSB).
   - **Note:** AI Studio hides `debug.keystore.base64` from the file explorer and omits it from ZIP exports. Also, AI Studio builds always use `versionCode = 1` (`1.0`), so they cannot update over a higher-numbered GitHub Release (`1.0.<run>`) without uninstalling first.

### Sideloading & Updating `mobant.apk`
1. Tap the downloaded `mobant.apk` from **Files**, browser **Downloads**, or **Obtainium**.
2. If prompted with *"For your security, your tablet isn't allowed to install unknown apps from this source"*, tap **Settings** → toggle **Allow from this source** → return.
3. Tap **Install** (or **Update**). Consistent CI signing lets future GitHub Releases update **in place** without losing Workspace files, SAF folder pins, saved image edit recipes, or Tutorial projects.

### Troubleshooting Blocked Installs & Forced Uninstalls
- **Unknown apps blocked:** Go to **Settings → Apps → Special app access → Install unknown apps** and enable it for the app opening the APK (Chrome, Files, Obtainium, etc.).
- **Google Play Protect warning:** Tap **More details** → **Install anyway**. If blocked outright, temporarily disable **Play Store → Profile → Play Protect → Settings → Scan apps with Play Protect**, install, then re-enable it.
- **Samsung Auto Blocker (Galaxy Tabs):** Temporarily turn off **Settings → Security and privacy → Auto Blocker**, install the APK, then turn it back on.
- **Can't update without uninstalling ("package conflicts with an existing package" / "App not installed"):**
  - **Different signing key:** Verify the **Restore consistent debug.keystore for debugConfig signing** step in your GitHub Actions run says `Restoring debug.keystore from DEBUG_KEYSTORE_BASE64 secret...` and prints the same `SHA256` fingerprint on every build. After switching to a consistent secret, uninstall the old copy **once** (export anything you want to keep first); all future updates will install in place.
  - **Version downgrade:** Android blocks installing a lower `versionCode` over a higher one (for example, an AI Studio build at `1` over a GitHub Release at `5`, or moving to a fresh repo where run numbers reset to `1`).
- **Incompatible tablet:** The GitHub Release `mobant.apk` targets 64-bit **`arm64-v8a`** tablets; older 32-bit tablets will reject it. Also confirm the download finished completely.
- **Installing from inside MOBANT:** MOBANT does not currently declare `REQUEST_INSTALL_PACKAGES`, so launch downloaded APKs from **Files**, browser **Downloads**, or **Obtainium**.

> **Least-Privilege Permissions:** MOBANT never requests invasive "All files access" or broad media-library permissions. It asks for **Camera** only when opening Camera/Camera Stream, **Microphone** only when enabling audio in Video mode, and **Notifications** only when starting live screen capture so you can access Snap Now / Pause / Stop controls.

---

## 2. Hub Mini-App

- **Hero Command Deck:** Quick-launch **Camera**, **Files**, **Image Editor**, or other registered mini-apps, and toggle **Light / Dark** Studio themes from the top-right button.
- **Live Metrics:** Tracks total Workspace artifacts, mounted tablet SAF folders, and the active target folder for new captures.
- **Mini-App Launcher Cards:** Dynamically populated from `MiniAppRegistry` so every registered module (**Camera & QR**, **File Manager**, **Image Editor**, **Tutorials**, **Updates**, and **Guide & Docs**) is accessible in one tap.
- **Cross-Mini-App Handoff Log:** Records every handoff across mini-apps (e.g., Camera → Files, Tutorials → Files, Tutorials → Image Editor) for quick workflow tracing.

---

## 3. Camera & QR Mini-App

- **Capture Modes:** Switch between **Photo**, **Video**, and **QR Scan**.
- **Target Folder Chip (`Save → /captures`):** Route new captures directly to any MOBANT Workspace folder.
- **Photo Mode:** Captures full-resolution JPEGs with flash toggle, camera switch, zoom, and exposure controls. Tap **Open in Files** or the **Latest Artifact** card to inspect immediately.
- **Video Mode:** Records MP4 clips with selectable **Video Quality** (`480p SD`, `720p HD`, `1080p FHD`, `4K UHD` with automatic device fallback). Audio is muted by default; toggle the microphone button to grant `RECORD_AUDIO`.
- **QR Scan Mode:** Offline ZXing scanner decodes QR, Data Matrix, and Aztec codes with zero network calls:
  - **Copy:** Copies raw payload text to clipboard.
  - **Save & Open:** Stores a structured `mobant.qr.v1` `.json` artifact in `/qr_scans` and opens it in File Manager.

---

## 4. File Manager Mini-App

On tablets (`>= 720dp` width), File Manager opens in a **split-pane List-Detail view**:

- **Workspace Tab:** Browse `/captures`, `/qr_scans`, `/notes`, `/imports`, `/tutorials`, or create custom folders. Search by filename/summary/tags and filter by type (`All`, `Photos`, `Videos`, `QR Scans`, `Docs`).
- **Tablet Folders (SAF) Tab:** Tap **Mount Tablet Folder** to persistently pin `Downloads`, `Documents`, SD cards, or USB folders using Android's system picker.
- **Import Media & Archives:** Uses Android's zero-permission **Photo Picker** to import images/videos into the Workspace, and supports inspecting and extracting **ZIP / 7Z archives** (including password-protected archives with path-traversal protection) into Workspace subfolders or pinned SAF directories.
- **Inline Inspector & Actions:**
  - Preview photos, open videos/PDFs/archives, and edit `.json`, `.md`, and `.txt` files inline.
  - Tap **Capture into /<folder>** to launch Camera targeted directly into the active folder.
  - Tap **Share** (`FileProvider` Sharesheet), **Save to Tablet** (`CreateDocument`), or **Copy to Mounted Folder** (copies directly into any pinned SAF directory).

---

## 5. Image Editor & Batch Image Editor

Open **Image Editor** directly from navigation/Hub, or hand off an image from File Manager or a Tutorial step:

- **Non-Destructive Recipes (Room v4+):** All adjustments, filter presets, crops, transforms, markup strokes, and text overlays are saved automatically in `image_edit_recipes` so you can reopen and refine edits later with full **Undo / Redo** and **Compare Original** support.
- **Tool Tabs:**
  - **Adjust:** Exposure, Brightness, Contrast, Saturation, Vibrance, Warmth, Tint, Highlights, Shadows, Sharpen, Blur, Vignette, Fade, and Grain, plus a toggleable live **RGB & Luma Histogram**.
  - **Filters:** 10 presets (`Original`, `Vivid`, `Noir`, `Warm Film`, `Cool Cyber`, `Crisp B&W`, `Cinema`, `Faded`, `Golden`, `Slate`) with intensity slider.
  - **Crop & Transform:** `Free`, `1:1`, `4:3`, `16:9`, `3:2`, `4:5`, and `9:16` crop ratios; 90° rotate, `-45°..45°` straighten, and horizontal/vertical flip.
  - **Markup:** `Pen`, `Highlight`, `Arrow`, `Rect`, `Oval`, `Redact`, and `Text` overlays with customizable color and stroke weight.
  - **Export:** Save as **PNG**, **JPEG**, or **WEBP** with configurable quality and resize presets (`Original`, `2048 px`, `1920 px`, `1280 px`, `800 px`).
- **Batch Image Editor:** Process multiple Workspace images in a single run:
  - Toggle **Apply current editor recipe** or choose a filter preset across all selected images.
  - Set resize preset, export format/quality, filename suffix (`_batch`), and optional **Watermark** (text, position, opacity).
  - Route output to any Workspace folder or a tablet **SAF folder**.
  - Enable **Redact Sensitive Text** to run offline ML Kit OCR across the batch and automatically mask emails, API keys/tokens, card numbers, phone numbers, and IPv4 addresses using **Blur Mosaic** or **Solid Bar**.

---

## 6. Tutorials Mini-App (Slideshow Builder)

Build clean step-by-step guides, SOPs, and training decks entirely on-device—even from long, high-volume timer capture sessions:

### Creating a Project & Choosing Input Sources
Tap **New Tutorial** (or select an existing project), then tap **Add Step / Sources** to choose from **9 input sources**:
1. **Live Screen Capture** — Uses Android `MediaProjection` to capture either a **Single App or Full Screen** (`USER_CHOICE`) or **Full Screen** (`FULL_SCREEN_ONLY`). Runs a foreground notification with **Snap Now**, **Pause/Resume**, and **Stop** actions.
   - **Quick Settings Tile:** Tap **Pin Quick Tile** to add **Tutorial Capture** to your tablet's Quick Settings shade so you can start/stop captures while inside another app.
   - **Configurable Interval & Duplicate Skip:** Tune auto-capture intervals from **0.1s to 60s** (default `10s`). Perceptual `dHash` comparison skips unchanged screens automatically (`High`, `Balanced`, `Low`).
2. **Camera Video Stream** — Point CameraX at a physical device, whiteboard, or hardware rig to snap tutorial steps live. Configure resolution (`Auto`, `480p`, `720p`, `1080p`), aspect ratio (`16:9`, `4:3`), sensitivity (`High`, `Balanced`, `Low`), output format (`PNG`, `JPEG 92%`, `JPEG 80%`), front-camera mirroring, flash, zoom, and exposure.
3. **Extract from Video File** — Pick any video via Photo Picker, scrub frames manually, or run **Auto-Extract** with configurable max resolution (`720p`, `1080p`, `Original`), output format, sensitivity, interval (`1s`–`10s`), and max frame cap (`15`, `30`, `60`).
4. **Workspace Videos** — Run the same frame extractor directly against videos already recorded in MOBANT `/captures`.
5. **Import Photos / Screenshots** — Multi-select up to 20 images via the zero-permission Photo Picker.
6. **Workspace Photos** — Attach existing photos already saved inside your MOBANT Workspace.
7. **Paste from Clipboard** — Insert a copied screenshot or image URI as a step.
8. **Documents / SAF Picker** — Browse `Downloads`, USB drives, or cloud document providers for images or videos.
9. **Blank Title / Section Card** — Generate crisp `1280×720` intro, prerequisite, warning, or recap cards in **Studio Dark**, **Blueprint Teal**, or **Clean Light** styles.

### Smart Capture Filters & Guardrails
Tap the **Smart** chip on the **Live Capture** card to open on-device filters before or during a session:
- **Mask Status Bar:** Ignores the top clock/status strip and bottom navigation bar during frame comparison so ticking minutes or notification icons do not trigger false captures.
- **Skip Revisits:** Uses a rolling signature window to skip repeated `A → B → A` screens you already captured earlier in the session.
- **Settle Filter:** Drops mid-animation or scrolling transition frames so only settled screens are saved.
- **Skip Blanks:** Skips solid-color, black, or blank loading screens automatically.
- **Auto-Spotlight:** Optionally computes a spotlight callout rectangle around the changed region between consecutive captured frames.
- **Frame Layer Pipeline (`Layers` Chip):** Opens the ordered layer stack editor (`RAW → N Layers → SLIDE`) with live per-layer millisecond timings and an estimated latency budget warning:
  - **Presets:** One-tap **Tutorial**, **No Faces** (skips frames with faces `>= 4%`), **Privacy Safe** (blurs faces + redacts PII), and **Fast Raw** (`1280px` resize + duplicate skip).
  - **Reorder & Configure:** Toggle any layer on/off, move layers up/down so cheap gates run before ML layers, and tune inline settings.
  - **Available Optional Layers:** **Max Resize** (`1080–2048px`), **Face Detection** (`Skip if face`, `Keep only faces`, or `Blur faces` with area % slider — downloads ~0.8 MB via Play Services on first use and passes frames while downloading), **OCR Text** (keyword/regex gate + auto-title), **PII Auto-Redact** (`Blur Mosaic` / `Solid Bar`), **QR / Barcode** gate, **Brightness Gate**, **Blur Gate**, and **Orientation Gate**.
  - **Manual `Snap Now`:** Always saves the frame by bypassing skip gates, while still applying active transforms like **Crop Borders**, **Blur faces**, and **PII Auto-Redact**.
- **Soft Step Cap (`50`, `100`, `200`, `Off`) & Idle Auto-Pause (`2m`, `3m`, `5m`, `Off`):** Prevents runaway timer sessions from flooding your deck; live status badges show **Captured**, **Skipped**, **Revisit**, **Blank**, and any auto-pause reason.

### Smart Slide Triage (`Triage` Chip)
Tap **Triage** above the step filmstrip to clean up large decks without risking accidental data loss:
- **Scan Slides / Re-scan:** Analyzes every slide on-device and flags `BLANK`, `DUP` (near-duplicate), `REVISIT` (earlier match), and `BURST` (intermediate burst frame) slides.
- **Non-Destructive Exclude + Undo:** Select flagged slides and tap **Exclude Selected** to hide them from exports and playback. An **Undo** banner appears immediately after bulk exclusions.
- **Restore & Purge:** Tap **Restore** to re-include all excluded slides, or **Purge** (with confirmation) to permanently remove excluded steps and re-index the remaining sequence.
- **Auto-Focus, Safe Zones & Bulk OCR:** Apply suggested **Auto-Focus** spotlight boxes to steps without manual callouts, run batch **Safe Zones** (text-free rectangle detection) to find open areas and automatically score each slide's `0–100` level (with **Avg L&lt;N&gt;** and **Crowded (L0)** summary pills), or tap **Index Text (OCR)** to extract searchable text across all unindexed slides.

### Offline OCR Search, Auto-Focus & Privacy Redaction
Powered by bundled **ML Kit Text Recognition (`16.0.1`)**, running 100% offline with zero cloud cost:
- **Filmstrip Search:** Filter steps instantly by step title, action instruction, or indexed OCR text. Indexed steps display an **OCR** badge.
- **Step Editor — Auto-Focus:** Computes a spotlight rectangle from the visual difference against the previous step in one tap.
- **Step Editor — Offline OCR & Privacy Card:**
  - **Scan Text / Re-scan:** Extracts on-screen text locally into the step record.
  - **Use as Title:** Applies a cleaned headline suggestion derived from the extracted text.
  - **Copy Text:** Copies the full OCR text to the clipboard.
  - **Redact PII:** Detects emails, API keys/tokens, credit card numbers, phone numbers, and IPv4 addresses and writes a new redacted PNG using either **Blur Mosaic** or **Solid Bar** while refreshing the preview automatically.

### Record & Edit Mode Panels (Split-Screen Friendly)
A segmented **Record / Edit** toggle at the top separates capture monitoring from slide authoring:
- **Record Panel (Auto-opens when live capture starts):**
  - **Latest-Screenshot Monitor:** Shows the newest captured frame as the largest element with a brief flash border on each new shot. Tap any past thumbnail to pin it in the preview without stopping capture, then tap **LIVE `#N`** to jump back.
  - **Zero-Noise Thumbnail Gallery:** Displays visual thumbnails with monospace **`#index`** badges only—no generated titles, notes, or reorder arrows while recording.
  - **Quick Actions & Pinned Transport:** Toggle **Hide/Include** or **Delete** directly on the inspected frame; **Snap / Pause / Stop** stay pinned at the bottom, and timer interval / smart filters collapse behind header chips.
  - **Split-Screen Sidebar (`< 360dp`):** Automatically drops secondary metadata, switches past thumbnails to a vertical 1–2 column grid, and uses icon-only `48dp` transport controls so recording stays usable in a narrow side-by-side window.
- **Edit Panel:**
  - Keeps project controls, source pickers, OCR search, Triage, Spotlight callouts, and export tools.
  - When returning to **Edit** mid-recording, a slim top banner (`Recording live • N saved`) jumps back to **Record** in one tap.
  - On compact/sidebar widths, move up/down arrows stay tucked behind a **Reorder** toggle chip, search collapses to an icon toggle, and the step editor header uses compact icon actions.

### Slide Levels (`0–100`) & Range Filtering
Every tutorial slide stores an open-surface **level** from `0` to `100` (displayed as an **`L<N>`** badge in the Filmstrip and Overview Grid):
- **Default & Batch Rules:** New slides start at **`0`**. Running batch (or single-step) **Safe Zones** sets the level to the rounded percentage of the detected text-free rectangle surface relative to the full image surface. Slides marked **`CROWDED`** are set to **`0`**; failed OCR/IO scans leave the existing level unchanged.
- **Manual Editing:** In the **Step Editor**, adjust the slide level with the slider (commits on release), tap quick presets (`0`, `25`, `50`, `75`, `100`), or tap **Match Zone (`N%`)** to sync with the saved safe-zone rectangle. Dragging the safe-zone rectangle manually does **not** overwrite a manual level.
- **Independent Range Filters (`All`, `Crowded (0)`, `Open (25+)`, `Spacious (50+)`, `Reset`):**
  - **Filmstrip:** Tap the **Level** chip to expand the dual-thumb `0–100` range slider (combines with search; shows **Reset Filters** when empty).
  - **Slideshow Overview Grid:** Independent **Level** filter chip and range slider scoped to the overview sheet.
  - **Export Dialog:** Dedicated **Export Level Range** slider with live match/zone counts and a 1-tap **Use Filmstrip Range** shortcut when the Filmstrip filter is active and differs.

### Slide Tree Hierarchy & Outline Filtering (`H1–H6`)
Organize large tutorial decks into collapsible sections using HTML-style implicit depth (`outlineLevel` `0` = Slide, `1..6` = `H1..H6`):
- **Heading Levels & Chapter Dividers:** In the **Step Editor**, mark any slide as `H1..H6` (or toggle **Divider** for chapter covers). When creating a **Section / Title Card**, you can also pick a heading level and mark it as a chapter divider immediately.
- **Filmstrip Tree View:** Headings show `H1..H6` badges, collapse/expand chevrons, capped visual indentation, and **match/total** counters. Use the **Tree / Flat** chip when searching or filtering, **Collapse / Expand** all headings, or tap a heading's **scope icon** to focus the list on that single branch.
- **Subtree Reorder & Safe Delete:** With **Reorder** active, heading arrows move the entire contiguous branch up or down (toggle **Subtree / Single** to move only the row). Deleting a heading that contains slides prompts **Keep Slides (Promote)** vs **Delete Branch (N slides)**.
- **Slideshow Overview Grid:** Filter the fullscreen grid by any section branch, toggle **Context / Flat** matching, view `H1..H6` badges and divider tiles, and see ancestor breadcrumbs on nested slides.
- **Markdown & Round-Trip PDF Manifest:** Exporting Markdown maps `H1..H6` to native `#..######` headings, and embedded PDF manifests preserve `outlineLevel` and `isDivider` across imports.

### Editing, Slideshow Player & Exporting
- **Step Editor:** Update step titles, action instructions, include/exclude toggle, slide **Level (`0–100`)**, reorder steps up/down, delete steps, and draw normalized **Spotlight Callout** or text-free safe-zone rectangles with dimmed backdrops.
- **Slideshow Player (Built for Large Decks):**
  - **Interactive Scrubber & Filmstrip:** Drag the seek slider for instant positioning with a live **`#index` + title** preview pill, or browse the toggleable thumbnail filmstrip (far jumps snap immediately without long animations).
  - **Overview Grid (`SLIDE X / Y` chip or `G` / `O`):** Open a responsive contact sheet of all slides with **First / Last** jumps, search by title/note/OCR/`#number`, **All / Spotlight / Notes / OCR** chips, the **Level (`0–100`)** range filter, and **`L<N>`** badges on each tile.
  - **Zoom & Spotlight Toggle:** Pinch to zoom/pan or double-tap (`1×` / `2.2×`) to inspect small UI details (pager swiping pauses automatically while zoomed), and toggle Spotlight dimming on/off (**`S`**).
  - **Hands-Free Auto-Play:** Play/pause with a linear progress bar, cycle intervals (`2s`, `4s`, `6s`, `10s`), and toggle **Loop** (**`P`**).
  - **Fullscreen Presentation Mode (`F` or fullscreen icon):** Hides Android status and navigation bars in immersive mode (swipe edge to peek bars), spans edge-to-edge, hides overlays (tap center to show/hide controls without leaving fullscreen), and keeps the screen awake (also kept awake during auto-play). Exit with **Back**, **Esc**, **F**, or closing the player to restore system bars cleanly.
  - **Keyboard Shortcuts:** `← / → / Space / Enter / PgUp / PgDn` navigate, `Home / End` jump first/last, `F` fullscreen, `G / O` overview grid, `P` auto-play, `S` spotlight toggle, `R / Z` reset zoom, and `Esc` steps back cleanly (Grid → Reset Zoom → Exit Fullscreen → Close).
- **Export PDF, Markdown, ZIP & Cropped Free-Zone ZIP:** Choose **PDF & MD**, **ZIP Archive** (single `.zip` containing PDF, Markdown, and images), **PDF, MD & ZIP**, or **Cropped ZIP** into `/tutorials` (and logs the handoff to File Manager):
  - **Level Range Filtering (All Formats):** Every format filters exported slides to your chosen `[minLevel..maxLevel]` range (confirm disables if zero slides qualify). Markdown records the `Level Filter` header (when active) and `- **Level:** N/100` per step; visual PDF pages stay uncluttered, while embedded round-trip manifests store every step's `level`.
  - **Cropped Free-Zone Images ZIP (`Cropped ZIP`):** Packs filtered slide images cropped to each slide's saved text-free rectangle into `<slug>_crops_xxxxx/` containing `images/step_XX_<name>_{crop|full}.{png|jpg}` and `index.json` metadata. Choose **PNG** or **JPEG**, and optionally toggle **Include slides without free zone** (off by default to skip unzoned slides; on exports full original images as fallback).
  - **Walkthrough Layout Options:** `Full Walkthrough` or `Images Only`; Orientation `Auto`, `Portrait`, or `Landscape`; Page Size `A4`, `US Letter`, `1080p Slide`, or `Native Image`.

---

## 7. Updates Mini-App (GitHub Releases)

- **Repository Tracking:** Auto-populated from `BuildConfig.DEFAULT_GITHUB_REPO` on CI builds, or enter any public `owner/repo` slug / GitHub URL manually.
- **Auto-Check & Navigation Badge:** Compares installed version code / SemVer against the latest GitHub Release (ignoring drafts) and shows a badge on the **Updates** nav item when a newer build is ready.
- **Upgrade Options:** Inspect release notes per version, download `mobant.apk` directly with progress tracking, save a copy into the Workspace, launch **1-tap APK upgrade**, or open Releases in your browser (useful for private repos or API rate limits).

---

## 8. Browser Mini-App (Web Capture & Media Downloads)

- **Safe Browsing & Lightweight Tabs:** Opens `https://` pages by default (with a confirmation dialog before unencrypted `http://` links) and blocks unsafe external/script schemes. Keep up to **3 lightweight tabs** open simultaneously to conserve tablet RAM.
- **Snap Webpages Directly to Tutorial Slides:** Use the pinned **Active Tutorial Quick-Snap Bar** to pick a target deck (or auto-create one), see the current `#N` step count, and tap:
  - **Snap** — Saves the current viewport as a PNG slide in the deck.
  - **Snap & Scroll** — Captures the viewport and scrolls down automatically for multi-step documentation pages.
  - **URL Note Toggle** — Appends `Source: <Title> (<URL>)` to slide notes when enabled.
  - **Duplicate & PII Checks:** Skips accidental duplicate snaps using `PerceptualFrameHasher` and runs an offline sensitive-text check with a post-capture banner to **Edit** or **View** the new slide.
- **Download Multimedia from Pages & Links:**
  - **Direct Links & Long-Press:** Tap file download links or long-press any image/link to download directly into `/imports/downloads` (zero extra storage permissions needed).
  - **Find Media Scanner:** Tap the **Media** icon to run an on-demand page scan listing `<img>`, `<video>`, `<audio>`, `<source>`, and media anchor links. Filter by type, multi-select, and batch-download straight to the Workspace.
  - **Automatic Artifact Registration:** Completed downloads appear immediately in **File Manager**, and tapping **Open** routes images to **Image Editor**, PDFs to **PDF Studio**, and text files to **Text Studio**.
- **Bookmarks, Desktop View & Privacy Mode:** Save/manage bookmarks in the **Inspector Panel** (split-pane on tablets `>= 720dp`, bottom sheet on phones), toggle **Desktop Site View** for wide dashboards, enable **Privacy Mode** to disable cookies, or tap **Clear Cookies & Cache** in one click.
- **Automation, DOM Snapshots & Screen Analysis (`Auto` Tab):**
  - **Snapshot:** Build a Playwright-style list of visible interactive elements (`e1`, `e2`, … across open Shadow DOM and same-origin iframes), copy resilient locators (`data-testid`, `getByRole`, CSS, XPath), highlight elements on the page, or run **Click** / **Fill** actions directly.
  - **Set-of-Mark (SoM) PNG:** Save a viewport screenshot stamped with numbered element badges aligned to the current DOM snapshot into `/imports/downloads`.
  - **Audit, Baseline Diff & OCR/PII:** Flag broken images, missing `alt`, unlabeled inputs, horizontal overflow, and JS errors; save a **Baseline** frame to run perceptual **Diff** checks; and scan the screen offline with **OCR/PII**.
  - **Flow Runner & Trace Export:** Queue **Click**, **Fill**, **Go To**, **Wait Text**, **Reload**, and **Back** steps with step-by-step or full replay. **Safe Mode** pauses for approval on password fields and sensitive actions (e.g., Pay/Checkout/Delete), and **Trace** exports a redacted JSON bundle (steps, snapshot, audit, console, network).
  - **Logs:** Inspect real-time **Console** errors/warnings and the passive **Network** request timeline with idle status.
- **QR Code Handoff:** When scanning a URL QR code in **Camera & QR**, tap **Browser** to open it directly inside MOBANT.

---

## 9. Multi-User & Multi-Workspace

Full design spec: [`docs/MULTI_USER_WORKSPACE_PLAN.md`](MULTI_USER_WORKSPACE_PLAN.md).

- **Local Operator Profiles (No Cloud Account Required):** Share one tablet safely across multiple local profiles (`Default Operator` inherits all existing Room `v15` data inside the `"Personal"` workspace automatically).
- **Isolated Workspaces:** Keep client projects, captures, tutorials, bookmarks, downloads, recipes, and server configurations separated by workspace. Use explicit **Copy to Workspace...** or **Move to Workspace...** actions when transferring artifacts.
- **Quick Switcher & Roles:** Tap the **User / Workspace pill** in the top bar (or navigation rail on tablets) to switch profiles or workspaces. Access roles (`OWNER`, `EDITOR`, `VIEWER`) are independent from your UI complexity preset (`Starter`, `Member`, `Master`).
- **Optional PIN & Biometric Lock:** Enable a local PIN and/or `BiometricPrompt` lock plus idle auto-lock (`Off / 5m / 15m / 30m`) per profile. *(Note: local profiles keep workflows organized on one device; for strict OS-level separation between untrusted users, use Android's built-in Multiple Users.)*

---

## 10. MCP Servers Client

Full design spec: [`docs/MCP_SERVERS_PLAN.md`](MCP_SERVERS_PLAN.md).

- **Connect Real MCP Servers (Zero Cloud LLM Cost):** Register either:
  - **Streamable HTTP** endpoints (HTTPS by default; Bearer token or OAuth 2.1 PKCE `S256` stored securely inside `AndroidKeyStore`), or
  - **SSH-Tunneled `stdio`** servers linked to an existing **Remote Servers** host with strict host-key verification.
- **Scope Per Workspace or Personal:** Keep project MCP tools isolated to one workspace or mark personal dev tools visible across all workspaces owned by your local profile. *(Best practice: connect shared hosts with least-privilege, short-lived, read-only or member-scoped tokens.)*
- **Server Telemetry & Instructions:** View the server's `initialize` instructions banner, parsed **token expiration status** (`EXPIRING SOON` / `EXPIRED` warnings when exposed by the server), and live HTTP **rate-limit quota** (`Quota remaining/limit`) right in the server header.
- **Large-Catalog Tool Browser:** When a server exposes 5+ tools, search by name or description, filter by risk/capability chips (`All`, `Read-Only`, `Mutating`, `Destructive`, `Dry-Run`), and narrow by auto-grouped namespace prefixes. Micro-badges highlight `DRY-RUN`, `IDEM`, and `OPEN` tools.
- **Safe Tool Runner & `dry_run` Previews:** Tapping any tool generates an input form directly from its JSON schema (with a Raw JSON toggle, untyped JSON hints, and collapsible optional parameters for large forms). Tools exposing a boolean `dry_run` parameter default it to `true` and offer one-tap **Preview (Dry Run)** both in the runner and inside the **Safe Mode confirmation prompt** (`VIEWER` roles stay read-only).
- **Text vs. Structured JSON Output:** When a tool returns `structuredContent`, switch cleanly between **Text** and **Structured JSON** views; **Copy**, **Save to `/mcp`**, and **Text Studio** handoffs stay one tap away.
- **Saved Tool Presets & Hub Quick Actions:** Tap **Save Preset** inside any tool runner to save redacted default arguments for reuse (and optionally **Pin to Hub Quick Actions**). When your workspace has configured MCP servers or pinned presets, the **Hub** displays a compact MCP status card with connected count, quota/expiry pills, and one-tap preset chips (still enforcing `VIEWER` RBAC and **Safe Mode** confirmations).
- **Cross-App "Send to MCP" Handoff:** Send files from **File Manager** (`Send to MCP`), active documents from **Text Studio** (overflow menu → `Send to MCP`), or decoded payloads from **Camera QR** (`MCP`) into a non-auto-executing target picker sheet. MOBANT ranks matching tools automatically (for example, `forms_validate` for `*.form.json`, `plugins_validate` for `plugin.json` / `plugin.php`, and URL/JSON tools for generic servers), prefills arguments with `dry_run: true` when available, and lets you choose **Open in Runner** or **Run Now** (with Safe Mode intact).
- **Send Email via MCP Composer:** Whenever an MCP server exposes an outbound email tool (such as servers with an `allow_email` token scope), open the guided composer from **MCP Servers** (**Compose Email** or **Email** on any tool output), **File Manager** (`Email (MCP)`), or **Text Studio** (overflow menu → `Email via MCP`). Recipients (`To`/`CC`), subject, body, and optional HTML mode map automatically to the server's JSON schema, **`sandbox` / `dry_run` preview defaults ON**, an **`idempotency_key`** is auto-attached per draft (with regenerate button), secret-like text in message bodies triggers a non-blocking warning, reusable email templates save into **Saved Tool Presets**, and live sends always require **Safe Mode** confirmation (`VIEWER` roles stay blocked).
- **Scoped Token Hygiene:** Never paste long-lived `admin` tokens into shared chats or source files. Store least-privilege, short-lived Bearer tokens (for example, a dedicated `allow_email`-scoped token) exclusively inside `RemoteSecretVault` (`AndroidKeyStore`).
