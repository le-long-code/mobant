# MOBANT — Mobile Assistant for Agent Native Teams

**MOBANT** is an Android 17+ (API 37) adaptive tablet-first application built with Jetpack Compose and Material 3 that embeds modular, interacting mini-applications inside a single Command Deck.

## Included Mini-Applications

1. **Hub & Guide** — Workspace metrics, mini-app launcher, live cross-app handoff log, theme toggle, and built-in offline documentation.
2. **Camera & QR** — CameraX Photo Capture, Video Capture (with opt-in microphone audio), and offline ZXing Live QR Scanner writing directly into MOBANT Workspace folders.
3. **File Manager** — Adaptive List-Detail split-pane browser for the internal **MOBANT Workspace**, zero-permission **Android Photo Picker** media imports, persistent **Storage Access Framework (SAF)** tablet folder mounting, inline text/JSON/Markdown editing, and `FileProvider` sharing/exporting.

## Documentation Suite

- **[User Guide & Tablet APK Install](docs/USER_GUIDE.md)** — How to download/build the APK for your Android tablet and use Camera + File Manager workflows.
- **[Developer Guide](docs/DEVELOPER_GUIDE.md)** — Architecture, Android 17+ adaptive rules, CameraX/SAF/Room implementation, and how to register new mini-apps.
- **[AI Agent Specification](docs/AGENTS.md)** — Contract, invariants, schemas, and Google AI Studio best practices for AI agents extending MOBANT.
- **[AI Cost Analysis](docs/COST_ANALYSIS.md)** — Annual Gemini API / Firebase AI Logic cost estimation across solo and team scales, provider trade-offs, and token optimizations.
