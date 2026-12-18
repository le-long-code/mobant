# MOBANT User Guide & Tablet APK Installation

Welcome to **MOBANT** (*Mobile Assistant for Agent Native Teams*). This guide explains how to install and update the MOBANT APK on your Android tablet and how to use all embedded mini-apps: **Hub**, **Camera & QR**, **File Manager**, **Tutorials**, **Updates**, and **Guide & Docs**.

---

## 1. Getting & Updating the APK on Your Tablet

Google AI Studio previews Android apps in a cloud emulator and does not always show a one-click "Download APK" button—especially in mobile tablet browsers. Use one of these workflows:

1. **Method A — Push to GitHub + Direct APK Release (Recommended for Tablets)**
   - Push this project to GitHub using the **GitHub** workspace action in Google AI Studio.
   - `.github/workflows/build-apk.yml` automatically builds `mobant.apk` with **Gradle 9.9.4** and Node.js 24-native GitHub Actions, signs it consistently using `debug.keystore.base64`, increments the version (`1.0.<run>`), embeds `DEFAULT_GITHUB_REPO`, and publishes directly to **GitHub Releases**.
   - **In-App Updates:** Open the **Updates** mini-app inside MOBANT to automatically detect new releases, read release notes, and launch 1-tap upgrades.
   - **Browser 1-Tap Bookmark:** Bookmark `https://github.com/<your-user>/<your-repo>/releases/latest/download/mobant.apk` on your tablet to fetch the newest build directly.
   - **Obtainium Auto-Updater:** Install [Obtainium](https://obtainium.im/) and add your GitHub repository URL for automatic release checks.
2. **Method B — Publish / Google Play Internal Testing**
   - Use the **Publish** panel in Google AI Studio to check available deployment tracks.
3. **Method C — Desktop Site / WebUSB / Export ZIP**
   - Enable **Desktop site** in Chrome/Edge on your tablet if toolbar icons are hidden, exposing **Download ZIP** and **Install on Device** (WebUSB).

### Sideloading & Updating `mobant.apk`
1. Tap the downloaded `mobant.apk` (or start the upgrade from **Updates** / Obtainium).
2. If prompted with *"For your security, your tablet isn't allowed to install unknown apps from this source"*, tap **Settings** → toggle **Allow from this source** → return.
3. Tap **Install** (or **Update**). Consistent CI signing lets future versions update **in place** without losing Workspace files, SAF folder pins, or Tutorial projects.

> **Least-Privilege Permissions:** MOBANT never requests invasive "All files access" or broad media-library permissions. It asks for **Camera** only when opening Camera/Camera Stream, **Microphone** only when enabling audio in Video mode, and **Notifications** only when starting live screen capture so you can access Snap Now / Pause / Stop controls.

---

## 2. Hub Mini-App

- **Hero Command Deck:** Quick-launch **Camera**, **Files**, or other registered mini-apps, and toggle **Light / Dark** Studio themes from the top-right button.
- **Live Metrics:** Tracks total Workspace artifacts, mounted tablet SAF folders, and the active target folder for new captures.
- **Mini-App Launcher Cards:** Dynamically populated from `MiniAppRegistry` so every registered module (including **Tutorials**, **Updates**, and **Guide & Docs**) is accessible in one tap.
- **Cross-Mini-App Handoff Log:** Records every handoff across mini-apps (e.g., Camera → Files, Tutorials → Files) for quick workflow tracing.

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
- **Import Media:** Uses Android's zero-permission **Photo Picker** to copy images/videos into the Workspace.
- **Inline Inspector & Actions:**
  - Preview photos, open videos/PDFs, and edit `.json`, `.md`, and `.txt` files inline.
  - Tap **Capture into /<folder>** to launch Camera targeted directly into the active folder.
  - Tap **Share** (`FileProvider` Sharesheet), **Save to Tablet** (`CreateDocument`), or **Copy to Mounted Folder** (copies directly into any pinned SAF directory).

---

## 5. Tutorials Mini-App (Slideshow Builder)

Build clean step-by-step guides, SOPs, and training decks entirely on-device:

### Creating a Project & Choosing Input Sources
Tap **New Tutorial** (or select an existing project), then tap **Add Step / Sources** to choose from **9 input sources**:
1. **Live Screen Capture** — Uses Android `MediaProjection` to capture either a **Single App or Full Screen** (`USER_CHOICE`) or **Full Screen** (`FULL_SCREEN_ONLY`). Runs a foreground notification with **Snap Now**, **Pause/Resume**, and **Stop** actions.
   - **Quick Settings Tile:** Tap **Pin Quick Tile** to add **Tutorial Capture** to your tablet's Quick Settings shade so you can start/stop captures while inside another app.
   - **Configurable Interval & Duplicate Skip:** Tune auto-capture intervals from **0.1s to 60s** (default `10s`). Perceptual `dHash` comparison skips unchanged screens automatically.
2. **Camera Video Stream** — Point CameraX at a physical device, whiteboard, or hardware rig to snap tutorial steps live. Configure resolution (`Auto`, `480p`, `720p`, `1080p`), aspect ratio (`16:9`, `4:3`), sensitivity (`High`, `Balanced`, `Low`), output format (`PNG`, `JPEG 92%`, `JPEG 80%`), front-camera mirroring, flash, zoom, and exposure.
3. **Extract from Video File** — Pick any video via Photo Picker, scrub frames manually, or run **Auto-Extract** with configurable max resolution (`720p`, `1080p`, `Original`), output format, sensitivity, interval (`1s`–`10s`), and max frame cap (`15`, `30`, `60`).
4. **Workspace Videos** — Run the same frame extractor directly against videos already recorded in MOBANT `/captures`.
5. **Import Photos / Screenshots** — Multi-select up to 20 images via the zero-permission Photo Picker.
6. **Workspace Photos** — Attach existing photos already saved inside your MOBANT Workspace.
7. **Paste from Clipboard** — Insert a copied screenshot or image URI as a step.
8. **Documents / SAF Picker** — Browse `Downloads`, USB drives, or cloud document providers for images or videos.
9. **Blank Title / Section Card** — Generate crisp `1280×720` intro, prerequisite, warning, or recap cards in **Studio Dark**, **Blueprint Teal**, or **Clean Light** styles.

### Editing, Playing & Exporting
- **Step Editor:** Update step titles, action instructions, include/exclude toggle, reorder steps up/down, delete steps, and draw normalized **Spotlight Callout** rectangles that dim surrounding pixels.
- **Slideshow Player:** Present included steps full-screen with spotlight highlights right on your tablet.
- **Export PDF & Markdown:** Generates both a printable `.pdf` and a companion `.md` walkthrough inside `/tutorials` (and logs the handoff to File Manager):
  - **Content Mode:** `Full Walkthrough` (screenshot, spotlight, title, instructions, header/footer) or `Images Only` (clean screenshots only).
  - **Orientation:** `Auto`, `Portrait`, or `Landscape`.
  - **Page Size Preset:** `A4`, `US Letter`, `1080p Slide`, or `Native Image`.

---

## 6. Updates Mini-App (GitHub Releases)

- **Repository Tracking:** Auto-populated from `BuildConfig.DEFAULT_GITHUB_REPO` on CI builds, or enter any public `owner/repo` slug / GitHub URL manually.
- **Auto-Check & Navigation Badge:** Compares installed version code / SemVer against the latest GitHub Release (ignoring drafts) and shows a badge on the **Updates** nav item when a newer build is ready.
- **Upgrade Options:** Inspect release notes per version, download `mobant.apk` directly with progress tracking, save a copy into the Workspace, launch **1-tap APK upgrade**, or open Releases in your browser (useful for private repos or API rate limits).
