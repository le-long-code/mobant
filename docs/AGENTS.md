# MOBANT AI Agent Specification (`AGENTS.md`)

This document is the authoritative contract for AI coding agents (including Google AI Studio Build agents) reading, modifying, or extending **MOBANT**.

---

## 1. Core Identity & Invariants

- **Project Name:** `MOBANT` (Mobile Assistant for Agent Native Teams)
- **Package Namespace:** `com.example` (DO NOT rename directories or `namespace`)
- **Application ID:** `com.aistudio.mobant.k7vpxm` (DO NOT change once set)
- **Target Platform:** Android 17+ (`compileSdk = 37`, `targetSdk = 37`, `minSdk = 24`)
- **UI Framework:** Jetpack Compose + Material 3 + `MobantTheme` (Studio Command Deck palette; bundled local fonts `Space Grotesk`, `Plus Jakarta Sans`, `JetBrains Mono` in `res/font/`)

---

## 2. Architectural Guardrails for Agents

1. **No Broad Storage Permissions:** Never add `READ_EXTERNAL_STORAGE`, `READ_MEDIA_IMAGES`, `READ_MEDIA_VIDEO`, or `MANAGE_EXTERNAL_STORAGE`. Use:
   - `WorkspaceStorageEngine` for app-managed artifacts
   - `ActivityResultContracts.PickVisualMedia` / `PickMultipleVisualMedia` for media imports
   - `SafFolderManager` (`OpenDocumentTree` + `DocumentFile`) for tablet directory mounting
2. **Android 17+ Adaptive UI Mandatory:** Never lock `screenOrientation` or `resizeableActivity="false"` in `AndroidManifest.xml`. Every new mini-app screen must adapt gracefully across Compact (`< 600dp`), Medium (`600dp–839dp`), and Expanded (`>= 840dp`) tablet widths using `BoxWithConstraints` or `WindowSizeClass`.
3. **Cross-Mini-App Handoff Contract:** Mini-apps MUST interact through `MobantViewModel` handoff methods and record events in `HandoffEventEntity` (`fromMiniApp`, `toMiniApp`, `actionLabel`, `artifactName`).
4. **Keep Files Modular:** Keep Kotlin source files under ~500 lines and split inspector panes or analyzers into dedicated files.
5. **APK Size Discipline:** Keep unused dependencies commented out in `app/build.gradle.kts` unless actively required by a newly added mini-app.

---

## 3. Data & Artifact Schemas

### Workspace Artifact (`WorkspaceArtifactEntity`)
- `folderName`: Workspace folder (`captures`, `qr_scans`, `notes`, `imports`, or custom)
- `relativePath`: Path relative to `filesDir/mobant_workspace/` (validated against path traversal)
- `kind`: `PHOTO | VIDEO | QR_ARTIFACT | DOCUMENT | OTHER`
- `sourceMiniApp`: Originating mini-app (`CAMERA`, `FILES`, `IMPORT`, `SYSTEM`)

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

---

## 4. Recommended Next Optimizations & Cost Guardrails with Google AI Studio

- **Add a Gemini Agent Mini-App (`Firebase AI Logic`):** When ready to analyze captured photos, summarize scanned QR/Markdown documents, or auto-tag workspace artifacts, enable **Firebase AI Logic** (`firebase-integration-android-rpc` + `firebase-ai-logic-android`) and pass `WorkspaceArtifactEntity` images/text directly into `Firebase.ai`—no manual API key packaging required.
- **Estimated Annual AI Budget (300 active days/yr):** Solo prototyping runs **$0/yr** on Google AI Studio Free Tier; production Flash-Lite costs **~$4.30/yr** (solo, 15 ops/day) to **~$28.30/yr** (5-user team, 100 ops/day); Flash/Pro tiers range from **~$12–$227/yr** at team scale (see `docs/COST_ANALYSIS.md`).
- **Agent Cost-Optimization Rules:** Always downscale images sent to `Firebase.ai` (`<= 768x768` = 258 tokens), keep ZXing QR decoding local (`$0`), default to Flash-Lite for tagging/summaries, enforce **Firebase App Check**, and use structured JSON schemas with bounded `maxOutputTokens`.
- **Voice-to-Task / Audio Memo Mini-App:** Reuse `RECORD_AUDIO` + Android `SpeechRecognizer` or Gemini multimodal audio (`~32 tokens/sec`) to turn spoken tablet notes into `.md` artifacts in `/notes`.
- **Cloud Sync (Optional):** When multi-device team collaboration is needed, pair `MobantRepository` with Firebase Firestore + Google Sign-In via `CredentialManager`.
