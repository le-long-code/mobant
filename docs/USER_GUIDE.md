# MOBANT User Guide & Tablet APK Installation

Welcome to **MOBANT** (*Mobile Assistant for Agent Native Teams*). This guide explains how to download and install the MOBANT APK onto your Android tablet directly from Google AI Studio, and how to use the embedded **Camera & QR** and **File Manager** mini-apps.

---

## 1. Downloading & Installing the APK on Your Tablet

Because you use Google AI Studio directly from your tablet, you do not need Android Studio or a PC:

1. **Generate & Download the APK in Google AI Studio**
   - Open the **Settings / Export** menu in your Google AI Studio workspace.
   - Select **Generate APK** (or **Download APK**) and wait for the cloud build to finish.
   - Download the `.apk` file to your tablet's **Downloads** folder.
2. **Allow Sideloading on Your Tablet (One-Time Per Browser/File App)**
   - Open your tablet's **Files** app (or tap the completed download notification) and tap the MOBANT `.apk` file.
   - If Android displays *"For your security, your tablet isn't allowed to install unknown apps from this source"*:
     - Tap **Settings**.
     - Toggle **Allow from this source** to **On**.
     - Navigate back.
3. **Install & Launch**
   - Tap **Install**, then **Open**.
   - You can also read this entire guide offline inside the app under the **Guide & Docs** tab!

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
