# MOBANT — Mobile Assistant for Agent Native Teams

**MOBANT** is an Android 17+ (API 37) adaptive tablet-first application built with Jetpack Compose and Material 3 that embeds modular, interacting mini-applications inside a single Command Deck.

## Included Mini-Applications

1. **Hub** — Live Workspace metrics, registered mini-app launcher cards, cross-app handoff log, and Studio Light/Dark theme toggle.
2. **Camera & QR** — CameraX Photo & Video capture with selectable video quality (`480p`–`4K`), zoom/exposure controls, flash/camera switch, opt-in microphone audio, target folder routing, and offline ZXing live QR/DataMatrix/Aztec decoding into `mobant.qr.v1` JSON artifacts.
3. **File Manager** — Adaptive List-Detail split-pane browser for the internal **MOBANT Workspace** (`/captures`, `/qr_scans`, `/notes`, `/imports`, `/tutorials`, plus custom folders), zero-permission **Android Photo Picker** imports, persistent **Storage Access Framework (SAF)** tablet folder mounting, safe **ZIP / 7Z archive inspection & extraction** (`zip4j` with password & path-traversal protection), inline text/JSON/Markdown editing, and `FileProvider` sharing/exporting.
4. **Image Editor** — Non-destructive photo & screenshot editor backed by persistent Room edit recipes (`image_edit_recipes`) featuring:
   - **Adjust, Filters & Live Histogram:** 14 tone/color adjustments (exposure, brightness, contrast, saturation, vibrance, warmth, tint, highlights, shadows, sharpen, blur, vignette, fade, grain), 10 filter presets with intensity, before/after compare, and live RGB/luma histogram.
   - **Crop, Transform & Markup:** Free or locked aspect ratios, 90° rotate/straighten/flip, Pen/Highlight/Arrow/Rect/Oval/Redact/Text overlays, full Undo/Redo, and PNG/JPEG/WEBP export with resize presets.
   - **Batch Image Editor:** Process multiple Workspace images at once with current recipe or filter preset, resize, format/quality, watermark placement, internal or SAF output folder, and optional **Redact Sensitive Text** (`Blur Mosaic` or `Solid Bar`).
5. **Tutorials** — Step-by-step **Tutorial Slideshow Builder** featuring:
   - **9 Input Sources:** Live Screen Capture (`MediaProjection` foreground service + **Quick Settings Tile**), Camera Video Stream (`CameraX` `ImageAnalysis` with configurable resolution/aspect/format/mirroring), Extract from Video File (Photo Picker), Workspace Videos, Import Photos/Screenshots, Workspace Photos, Paste from Clipboard, Documents/SAF Picker, and Blank Title/Section Cards (`1280×720` with 3 styles).
   - **Smart Capture Filters & Guardrails (On-Device):** Configurable sampling interval (`0.1s`–`60s`, default `10s`) and perceptual `dHash` duplicate skip (`High`, `Balanced`, `Low`), plus **Mask Status Bar**, **Skip Revisits** (A→B→A rolling window), **Settle Filter**, **Skip Blanks**, optional diff **Auto-Spotlight**, **Soft Step Cap** (`50`/`100`/`200`/`Off`), and **Idle Auto-Pause** (`2m`/`3m`/`5m`/`Off`).
   - **Smart Slide Triage:** Scans decks for `BLANK`, `DUP`, `REVISIT`, and `BURST` frames; supports non-destructive **Exclude Selected** with an **Undo** banner, **Restore** / confirmed **Purge**, batch **Auto-Focus** spotlight suggestions, and bulk **Index Text (OCR)**.
   - **Offline OCR Search & PII Redaction:** Bundled **ML Kit Text Recognition (`16.0.1`)** indexes screenshots 100% on-device. Search the filmstrip by title, notes, or OCR text; generate headline suggestions (`Use as Title`); copy text; and redact emails, API keys/tokens, card numbers, phone numbers, and IPv4 addresses with **Blur Mosaic** or **Solid Bar**.
   - **Step Editor, Player & Export:** Reorder/toggle steps, draw normalized spotlight callouts (or compute **Auto-Focus** from diff), present full-screen slideshows, and export **PDF & MD**, **ZIP Archive**, or **PDF, MD & ZIP** (`Full Walkthrough` or `Images Only`, `Auto / Portrait / Landscape`, `A4 / US Letter / 1080p Slide / Native Image`) into `/tutorials`.
6. **Updates** — Built-in **GitHub Releases Updater** that reads `DEFAULT_GITHUB_REPO` (injected during CI), detects newer builds via version code or SemVer comparison, surfaces a navigation badge, displays release notes, saves APKs to the Workspace, and launches 1-tap APK upgrades (or opens Releases in browser).
7. **Guide & Docs** — Built-in offline documentation tabs covering tablet APK install, User Guide, Developer Guide, AI Agent Spec, and AI Cost Analysis.

## CI/CD & Build Toolchain

- **Android Toolchain:** AGP `9.1.1`, Kotlin `2.4.21`, KSP `2.3.14`, Compose BOM `2026.06.01`, Room `2.7.0`, CameraX `1.5.0`, ZXing `3.5.3`, zip4j `2.11.5`, bundled ML Kit Text Recognition `16.0.1`, `compileSdk = 37`, `targetSdk = 37`, `minSdk = 24`.
- **GitHub Actions (`.github/workflows/build-apk.yml`):** Upgraded to Node.js 24-native actions (`actions/checkout@v7`, `actions/setup-java@v6`, `actions/cache@v6`, `gradle/actions/setup-gradle@v6`, `actions/upload-artifact@v7`) running **Gradle `9.9.4`**. Builds a download-optimized **`arm64-v8a` APK (`~34 MB`, down from `~69 MB`)** via `-PmobantAbiFilters=arm64-v8a -PmobantCompressNativeLibs=true`, signs `mobant.apk` consistently with `debug.keystore.base64`, and publishes directly to **GitHub Releases** for in-place tablet updates.
- **Local Wrapper Note:** `gradle/wrapper/gradle-wrapper.properties` remains pinned to `9.3.1` for AI Studio container cache compatibility; run `./gradlew :wrapper --gradle-version=9.9.4` if you want local wrapper parity outside AI Studio.

## Documentation Suite

- **[User Guide & Tablet APK Install](docs/USER_GUIDE.md)** — Tablet APK install/auto-update workflows plus complete walkthroughs for Hub, Camera & QR, File Manager, Image Editor, Tutorials (Smart Capture, Triage, OCR & Redaction), and Updates.
- **[Developer Guide](docs/DEVELOPER_GUIDE.md)** — Architecture, `MiniAppModule` plugin contract, Android 17+ adaptive & MediaProjection rules, Room schema (`v5`), Smart Capture / Triage / OCR pipelines, **APK size & download optimization strategies**, CI/CD workflow, and build/test commands.
- **[AI Agent Specification](docs/AGENTS.md)** — Authoritative contract, invariants, data schemas (`v5`), APK size guardrails, offline ML Kit rules, permissions, and cost guardrails for AI coding agents extending MOBANT.
- **[AI Cost Analysis](docs/COST_ANALYSIS.md)** — Annual Gemini API / Firebase AI Logic cost estimation across solo and team scales, provider trade-offs, and pre-filtering/token optimizations.
