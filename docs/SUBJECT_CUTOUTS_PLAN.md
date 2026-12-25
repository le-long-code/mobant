# Subject Cutouts & Transparent WebP Export — Agile Implementation Plan (AI Studio Optimized)

This plan documents the approved **Offline Multi-Subject Cutout Layer** design for MOBANT's **Tutorials Mini-App (Slideshow Builder)**, structured as small, verifiable agile sprints optimized for **Google AI Studio Build**.

---

## 1. Approved Architecture Decisions (`1A · 2A · 3A · 4A`)

| # | Decision | Selected Option | Rationale |
| :--- | :--- | :--- | :--- |
| 1 | Zone Storage Model | **1A — Separate cutout layer + zones** | Keeps existing rectangular text-free `safeZone` slots untouched. Persists extracted subject silhouettes as transparent `.webp` files in `mobant_workspace/` plus metadata/polygon JSON in `subjectCutoutsJson` & `subjectCutoutStatus`. |
| 2 | Segmentation Trigger | **2A — Manual single-slide & batch button** | Matches `TutorialTriageOcrDelegate` safe-zone flow; avoids slowing down imports or triggering Play Services downloads unexpectedly during live capture. |
| 3 | Threshold & Edge Filtering | **3A — Slider defaulting to `0.6f` + edge/OCR filter** | Default `0.6f` confidence threshold (`0.40f–0.90f` adjustable) paired with edge-margin suppression, min-area filter, and optional offline ML Kit OCR overlap pruning to drop stray edge text. |
| 4 | Cutout ZIP Export Entry | **4A — Export Options dialog + quick panel button** | Adds `SUBJECT_CUTOUTS_ZIP` ("Cutouts ZIP") to `TutorialExportOptionsDialog` (reusing `TutorialExportReadyDialog`, SAF, Share, and File Manager handoffs) plus a 1-tap shortcut in `SubjectCutoutsPanel`. |

> **Offline & Cost Guarantee:** Uses `com.google.android.gms:play-services-mlkit-subject-segmentation:16.0.0-beta1` (free, unbundled ~200 KB APK wrapper, runs 100% on-device offline after Play Services downloads the model once). Manifest declares `com.google.mlkit.vision.DEPENDENCIES = subject_segmentation` to prefetch on install. Zero cloud API calls or API keys required.

> **Important ML Kit Nuance:** Subject Segmentation detects all salient foreground subjects (people, pets, prominent objects), not exclusively people. Combining `>= 0.6f` mask thresholding, edge-margin rejection, min-area filtering, and OCR word-box overlap pruning keeps extracted cutouts clean and free of stray text near slide edges.

---

## 2. Google AI Studio Agile Sprint Plan

Each sprint is a **vertical, independently testable slice** so `compile_applet` and JVM unit tests remain green between steps:

- **Sprint 0 — Docs & ADR** *(Complete)*
  - Record approved `1A · 2A · 3A · 4A` decisions, Room v14 migration contract, and `mobant.subject_cutouts/v1` archive schema in `docs/SUBJECT_CUTOUTS_PLAN.md` and `docs/AGENTS.md`.
- **Sprint 1 — Pure-Kotlin Cutout Math & Codec (`capture/SubjectCutoutMath.kt`)**
  - Strict confidence thresholding (`FloatArray` mask → alpha bytes + tight bounding box + mean/peak confidence).
  - Stray-edge filter: border-edge margin rejection, minimum area fraction, and OCR text-box overlap pruning (`NormalizedRect`).
  - Simplified normalized contour polygon extraction for rendering detected zone shapes cleanly on Compose `Canvas`.
  - Pure-Kotlin JSON codec (`SubjectCutoutRecord`) and ZIP entry filename sanitizer (`images/step_XX_subject_YY_<name>.webp`).
- **Sprint 2 — ML Kit Dependency & Offline Segmenter (`capture/SubjectSegmentationEngine.kt`)**
  - Add `play-services-mlkit-subject-segmentation:16.0.0-beta1` to `gradle/libs.versions.toml` and `app/build.gradle.kts`.
  - Add `com.google.mlkit.vision.DEPENDENCIES` (`subject_segmentation`) metadata in `AndroidManifest.xml`.
  - Implement multi-subject segmentation with confidence masks inside a cancellable coroutine wrapper, optional OCR overlap pass via `OcrAndRedactionEngine`, graceful unavailable/model-download error reporting, and API-aware transparent WebP encoding (`WEBP_LOSSLESS` / `WEBP_LOSSY` on API 30+, `WEBP` fallback on API 24–29).
- **Sprint 3 — Room Schema v14 & Repository Persistence**
  - Add `subjectCutoutsJson: String = ""` and `subjectCutoutStatus: String = ""` to `TutorialStepEntity`.
  - Add non-destructive `MIGRATION_13_14` in `MobantDatabase` (`version = 13 → 14`).
  - Add `updateStepSubjectCutouts` in `TutorialDao`, `TutorialStepOperationsDelegate`, and `TutorialRepository`.
  - Persist transparent cutout files inside `<sessionFolder>/cutouts/step_<id>_subject_<nn>.webp` via `WorkspaceStorageEngine`.
- **Sprint 4 — Transparent WebP Cutout ZIP Exporter (`data/export/TutorialCutoutZipExporter.kt`)**
  - Add `TutorialExportFormat.SUBJECT_CUTOUTS_ZIP` and `CutoutWebpMode` (`LOSSLESS`, `LOSSY_90`, `LOSSY_80`).
  - Stream each cutout `.webp` into `<rootFolder>/images/` + `<rootFolder>/index.json` (`mobant.subject_cutouts/v1`) with metadata, threshold/filter config, pixel/normalized bounds, confidence metrics, and contour points.
  - Wire into `TutorialExporter`, `TutorialExportBenchmarkDelegate`, `TutorialExportOptionsDialog`, and `TutorialExportReadyDialog`.
- **Sprint 5 — Controller Batch Loop & Adaptive UI**
  - Add single-slide + cancellable deck-wide coroutine loop in `TutorialTriageOcrDelegate` (`ensureActive()`, live `k/N` progress, cancel button, summary snackbar).
  - Add `SubjectCutoutsPanel.kt` with `0.40f..0.90f` confidence slider (`0.60f` default), edge-margin & OCR-pruning toggles, WebP mode chips, per-cutout delete/preview chips, and quick **Export Cutouts ZIP** button.
  - Add **Cutouts** overlay chip & translucent silhouette/contour canvas overlay in `TutorialStepEditorPane.kt`.
  - Add batch **Subject Cutouts** card and progress bar inside `TutorialTriageDialog.kt`.
- **Sprint 6 — JVM Unit Tests & Verification**
  - Add `SubjectCutoutMathTest.kt` verifying threshold math (`0.6f`), stray-edge rejection, OCR overlap pruning, min-area dropping, tight bounding-box math, contour sampling, JSON round-trip, and entry filename sanitization.
  - Verify via `./gradlew :app:testDebugUnitTest --tests "com.example.SubjectCutoutMathTest"` and `compile_applet`.

---

## 3. AI Studio Optimization Checklist

1. **Pure Kotlin first:** Keep thresholding, filtering, polygon sampling, and JSON serialization Android-free in `capture/SubjectCutoutMath.kt` for instant JVM tests.
2. **One ML Kit client per batch:** Reuse the `SubjectSegmenter` instance across a coroutine deck loop and always `close()` in `finally` to prevent native memory leaks.
3. **Recycle bitmaps deterministically:** Recycle decoded slide bitmaps and intermediate cutout bitmaps inside `finally` blocks.
4. **Never break Room or signing:** Non-destructive `MIGRATION_13_14` only; keep `signingConfigs` and `local.properties` untouched.
5. **UI accessibility & conventions:** Enforce `48.dp` touch targets, `Modifier.testTag("snake_case")`, `MaterialTheme.colorScheme` tokens, and `< 500`-line modular files.
