# MOBANT User Guide & Tablet APK Installation

Welcome to **MOBANT** (*Mobile Assistant for Agent Native Teams*). This guide explains how to download and install the MOBANT APK onto your Android tablet directly from Google AI Studio, and how to use the embedded **Camera & QR** and **File Manager** mini-apps.

---

## 1. Getting the APK onto Your Tablet from Google AI Studio

Google AI Studio runs your Android preview in a cloud emulator and does **not** always show a direct one-click "Download APK" button—especially in tablet mobile browsers where toolbar icons can be hidden. Use one of these 3 current workflows:

1. **Method A — Push to GitHub + Direct APK Release (Recommended for Tablets)**
   - Push this project to GitHub using the **GitHub** workspace action in Google AI Studio.
   - `.github/workflows/build-apk.yml` automatically compiles `mobant.apk`, signs it consistently using `debug.keystore.base64`, increments the version (`1.0.<run>`), and publishes it directly to **GitHub Releases** (no `.zip` unzipping needed).
   - **Browser 1-Tap Bookmark:** On your tablet, bookmark `https://github.com/<your-user>/<your-repo>/releases/latest/download/mobant.apk` to download the latest APK directly.
   - **Obtainium 1-Tap Auto-Updater:** Install [Obtainium](https://obtainium.im/) on your tablet and add your GitHub repository URL to check and install updates in one tap.
2. **Method B — Publish / Google Play Internal Testing**
   - Use the **Publish** panel in Google AI Studio to check Google Play Internal Testing or deployment tracks available for your account.
3. **Method C — Desktop Site / WebUSB / Export ZIP**
   - If toolbar icons are hidden on your tablet, enable **Desktop site** in Chrome/Edge to reveal the top-right project menu (**Download ZIP** or **Install on Device** via USB debugging).

### Sideloading & Updating `mobant.apk` on Your Tablet
1. Tap the downloaded `mobant.apk` (or tap **Update** in Obtainium).
2. If Android displays *"For your security, your tablet isn't allowed to install unknown apps from this source"*, tap **Settings** -> toggle **Allow from this source** -> go back.
3. Tap **Install** (or **Update**). Because CI builds use a persistent signing key, future builds update **in place** without uninstalling or losing your workspace data.

> **Note on Permissions:** MOBANT follows Android 17+ least-privilege rules. It does **not** ask for invasive "All files access" or broad media-library permissions. It only asks for **Camera** when you open the Camera mini-app (and **Microphone** only if you enable audio in Video mode).

---

## 2. Using the Hub

- **Hero Command Deck:** Quick-launch **Camera** or **Files**, or switch between **Light** and **Dark** Studio themes via the top-right moon/sun icon.
- **Live Metrics:** View total Workspace artifacts, mounted tablet SAF folders, and the currently targeted capture folder.
- **Cross-Mini-App Handoff Log:** Tracks every jump between Camera and File Manager so you can trace recent workflows.

---

## 3. Using the Camera & QR Mini-App

- **Switch Capture Modes:** Choose **Photo**, **Video**, or **QR Scan** from the mode selector.
- **Target Folder Chip (`Save -> /captures`):** Choose which MOBANT Workspace folder receives your next capture or QR artifact.
- **Photo Mode:** Tap the shutter button to capture a full-resolution JPEG into the active folder. Tap **Open in Files** in the snackbar (or the **Latest Artifact** card) to inspect immediately.
- **Video Mode:** Tap the shutter button to start/stop MP4 recording. Audio is muted by default; tap the microphone toggle to grant `RECORD_AUDIO` and record sound.
- **QR Scan Mode:** Point your tablet camera at any QR, Data Matrix, or Aztec code. Decoded payloads appear immediately with:
  - **Copy:** Copies raw text/URL/JSON to the tablet clipboard.
  - **Save & Open:** Saves a structured `mobant.qr.v1` `.json` file into `/qr_scans` and opens it in the File Manager inspector.

---

## 4. Using the File Manager Mini-App

On tablets (`>= 720dp` width), File Manager opens in a **split-pane List-Detail view**:

- **Workspace Tab:** Browse `/captures`, `/qr_scans`, `/notes`, `/imports`, or create custom folders with **Folder**. Search by filename, summary, or tags, and filter by artifact type (`All`, `Photos`, `Videos`, `QR Scans`, `Docs`).
- **Tablet Folders (SAF) Tab:** Tap **Mount Tablet Folder** to pick any folder on your tablet (e.g., `Downloads`, `Documents`, or USB/SD storage) using Android's system picker. Mounted folders stay pinned across restarts.
- **Import Media:** Uses Android's zero-permission **Photo Picker** to copy photos or videos into your MOBANT Workspace.
- **Inline Inspector & Actions:**
  - Preview photos and inspect/edit `.json`, `.md`, and `.txt` files inline.
  - Tap **Capture into /<folder>** to launch Camera targeted straight into the current folder.
  - Tap **Share** (Android Sharesheet via `FileProvider`), **Save to Tablet** (`CreateDocument`), or **Copy to Mounted Folder** (copies directly into any pinned SAF directory).
