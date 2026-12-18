# MOBANT — Mobile Assistant for Agent Native Teams

**MOBANT** is an Android 17+ (API 37) adaptive tablet-first application built with Jetpack Compose and Material 3 that embeds modular, interacting mini-applications inside a single Command Deck.

## Included Mini-Applications

1. **Hub** — Live Workspace metrics, registered mini-app launcher cards, cross-app handoff log, and Studio Light/Dark theme toggle.
2. **Camera & QR** — CameraX Photo & Video capture with selectable video quality (`480p`–`4K`), zoom/exposure controls, flash/camera switch, opt-in microphone audio, target folder routing, and offline ZXing live QR/DataMatrix/Aztec decoding into `mobant.qr.v1` JSON artifacts.
3. **File Manager** — Adaptive List-Detail split-pane browser for the internal **MOBANT Workspace** (`/captures`, `/qr_scans`, `/notes`, `/imports`, `/tutorials`, plus custom folders), zero-permission **Android Photo Picker** imports, persistent **Storage Access Framework (SAF)** tablet folder mounting, inline text/JSON/Markdown editing, and `FileProvider` sharing/exporting.
4. **Tutorials** — Step-by-step **Tutorial Slideshow Builder** featuring:
   - **9 Input Sources:** Live Screen Capture (`MediaProjection` foreground service + **Quick Settings Tile**), Camera Video Stream (`CameraX` `ImageAnalysis` with configurable resolution/aspect/format/mirroring), Extract from Video File (Photo Picker), Workspace Videos, Import Photos/Screenshots, Workspace Photos, Paste from Clipboard, Documents/SAF Picker, and Blank Title/Section Cards (`1280×720` with 3 styles).
   - **Smart Capture Engine:** Configurable sampling interval (`0.1s`–`60s`, default `10s`) and perceptual `dHash` duplicate-frame skipping with sensitivity presets (`High`, `Balanced`, `Low`).
   - **Step Editor & Player:** Reorder/toggle steps, normalized spotlight callout boxes, inline title/action instructions, and interactive slideshow playback.
   - **PDF & Markdown Export:** Exports both a Markdown walkthrough and a printable PDF with **Full Walkthrough** or **Images Only** modes, **Auto / Portrait / Landscape** orientation, and **A4 / US Letter / 1080p Slide / Native Image** presets into `/tutorials`.
5. **Updates** — Built-in **GitHub Releases Updater** that reads `DEFAULT_GITHUB_REPO` (injected during CI), detects newer builds via version code or SemVer comparison, surfaces a navigation badge, displays release notes, saves APKs to the Workspace, and launches 1-tap APK upgrades (or opens Releases in browser).
6. **Guide & Docs** — Built-in offline documentation tabs covering tablet APK install, User Guide, Developer Guide, AI Agent Spec, and AI Cost Analysis.

## CI/CD & Build Toolchain

- **Android Toolchain:** AGP `9.1.1`, Kotlin `2.4.21`, KSP `2.3.14`, Compose BOM `2026.06.01`, `compileSdk = 37`, `targetSdk = 37`, `minSdk = 24`.
- **GitHub Actions (`.github/workflows/build-apk.yml`):** Upgraded to Node.js 24-native actions (`actions/checkout@v7`, `actions/setup-java@v6`, `actions/cache@v6`, `gradle/actions/setup-gradle@v6`, `actions/upload-artifact@v7`) running **Gradle `9.9.4`** (`cache-provider: basic`). The workflow signs `mobant.apk` consistently with `debug.keystore.base64` and publishes directly to **GitHub Releases** for in-place tablet updates.
- **Local Wrapper Note:** `gradle/wrapper/gradle-wrapper.properties` remains pinned to `9.3.1` for AI Studio container cache compatibility; run `./gradlew :wrapper --gradle-version=9.9.4` if you want local wrapper parity outside AI Studio.

## Documentation Suite

- **[User Guide & Tablet APK Install](docs/USER_GUIDE.md)** — Tablet APK install/auto-update workflows plus complete walkthroughs for Hub, Camera & QR, File Manager, Tutorials, and Updates.
- **[Developer Guide](docs/DEVELOPER_GUIDE.md)** — Architecture, `MiniAppModule` plugin contract, Android 17+ adaptive & MediaProjection rules, Room schema (`v3`), CI/CD pipeline, and build commands.
- **[AI Agent Specification](docs/AGENTS.md)** — Authoritative contract, invariants, data schemas, permissions, and cost guardrails for AI coding agents extending MOBANT.
- **[AI Cost Analysis](docs/COST_ANALYSIS.md)** — Annual Gemini API / Firebase AI Logic cost estimation across solo and team scales, provider trade-offs, and token optimizations.
