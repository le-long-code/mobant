# Live Screenshot Frame Pipeline (`FramePipelineEngine`) — Implementation Plan

Status: **Approved & Implemented**  
Scope: Tutorials Live Screen Capture (`MediaProjection` → `FramePipelineEngine` → `TutorialStepEntity`)

---

## 1. Goals & Design Decisions

Refactor the hardcoded `BorderCropFilter → TutorialCaptureFrameFilter` path inside `TutorialCaptureSessionHelper.evaluateAndSaveFrame()` into a modular, ordered **Layer Pipeline** inspired by Blender Geometry Nodes and n8n flows.

### Approved Decisions
1. **Execution Model — Ordered Linear Stack (`Option A`)**:
   - Each layer receives a typed `FrameContext` and returns either `FrameLayerOutcome.Pass` (optionally transforming the bitmap or attaching metadata/cached ML results) or `FrameLayerOutcome.Skip(reason)` (short-circuiting immediately).
   - Designed with flat JSON serialization (`schemaVersion = 1`) and typed `FrameContext` so composite `ALL`/`ANY` rule groups or a tablet node-graph view can be layered on later without rewriting the engine.
2. **ML Kit Face Detection — Unbundled (`play-services-mlkit-face-detection:17.1.0`)**:
   - Adds ~800 KB APK size (vs. ~6.9 MB bundled), preserving MOBANT's lean GitHub Release APK budget (`~34–35 MB` `arm64-v8a` with compressed native libs).
   - Uses `PERFORMANCE_MODE_FAST` with landmarks, contours, and classification disabled on a downscaled copy (max edge `720 px`) for low per-frame latency (~30–60 ms).
   - Fails open (`Pass` + `modelPendingNotice`) when Google Play Services has not finished downloading the model yet.
3. **Standalone Interface**:
   - `FramePipelineEngine` lives inside `com.example.capture` with zero dependency on `TutorialCaptureService`, wired into live screen capture first so Camera Stream, Video Extract, and Photo Import can reuse it in a follow-up pass.
4. **Unified `FACE_DETECTION` Layer**:
   - One configurable layer supporting three modes via `FaceLayerMode`:
     - `SKIP_IF_PRESENT` — Skip frame if any face covers `>= minAreaPercent` of the frame.
     - `REQUIRE_PRESENT` — Keep frame only if at least one face covers `>= minAreaPercent`.
     - `BLUR_FACES` — Pixelate/mosaic matching face regions before saving.

---

## 2. Layer Catalog

| Layer Type | Category | Engine / Cost | Key Parameters |
| --- | --- | --- | --- |
| `RESIZE_CLAMP` | Transform | Bitmap scale (~5–25 ms) | `maxEdgePx` (`720..2560`, default `1600`) |
| `BORDER_CROP` | Transform | `BorderCropFilter` (~10–40 ms) | Existing recursive uniform/hue peel |
| `SKIP_BLANK` | Gate | `PerceptualFrameHasher` (~5 ms) | `ignoreSystemBars` |
| `SKIP_DUPLICATE` | Gate | `PerceptualFrameHasher` (~5 ms) | `ignoreSystemBars` |
| `SKIP_REVISIT` | Gate | `RollingSignatureWindow` (~2 ms) | Rolling A→B→A window |
| `REQUIRE_SETTLE` | Gate | `PerceptualFrameHasher` (~2 ms) | Stability vs. previous raw frame |
| `BRIGHTNESS_GATE` | Gate | Pure Kotlin coarse luma (~3–10 ms) | `minLuma` (`0..255`), `maxLuma` (`0..255`) |
| `ORIENTATION_GATE` | Gate | Pure Kotlin dimensions (< 1 ms) | `ANY` / `LANDSCAPE_ONLY` / `PORTRAIT_ONLY` |
| `BLUR_GATE` | Gate | Pure Kotlin gradient variance (~5–15 ms) | `minSharpness` (`0..100`) |
| `QR_GATE` | Gate / Meta | Bundled `ZXing` (~20–60 ms) | `SKIP_IF_FOUND` / `REQUIRE_FOUND` / `TAG_ONLY` |
| `FACE_DETECTION` | Gate / Transform | Unbundled ML Kit Face Detection (~30–60 ms) | `mode`, `minAreaPercent` (default `4%`) |
| `OCR_GATE` | Gate / Meta | Bundled ML Kit Text Recognition (~100–350 ms) | `mode`, `keywordFilter`, `autoTitle` |
| `PII_REDACT` | Transform | Cached OCR + `detectSensitiveRegions` (~10 ms if cached) | `redactionStyle` (`PIXELATE` / `SOLID_BAR`) |
| `AUTO_SPOTLIGHT` | Meta | `PerceptualFrameHasher.computeChangedRegion` (~2 ms) | Emits normalized `focusX/Y/W/H` |

### Caching & Manual Snap Semantics
- **Shared `FrameContext` caches:** `PerceptualSignature` is computed once on demand and invalidated whenever a bitmap-resizing/cropping layer mutates the image. `OcrExtractionResult` is cached inside `FrameContext` so `OCR_GATE` + `PII_REDACT` run ML Kit OCR **at most once** per frame.
- **Memory safety:** `FrameContext.replaceBitmap()` recycles intermediate owned bitmaps immediately; `FramePipelineEngine.evaluate()` wraps execution in `try/finally` safety.
- **Manual `Snap Now` (`forceCapture = true`):** Bypasses gate skips (`SKIP_*`, `REQUIRE_*`, `BRIGHTNESS`, `ORIENTATION`, `BLUR`, and `SKIP_IF_FOUND`/`REQUIRE_FOUND` modes) while still executing enabled **transforms** (`RESIZE_CLAMP`, `BORDER_CROP`, `FACE_DETECTION` in `BLUR_FACES` mode, `PII_REDACT`, and `AUTO_SPOTLIGHT`).

---

## 3. Built-In Presets
- **`DEFAULT_TUTORIAL`:** `BORDER_CROP` → `SKIP_BLANK` → `SKIP_DUPLICATE` → `SKIP_REVISIT` → `REQUIRE_SETTLE` → `AUTO_SPOTLIGHT` (off by default).
- **`NO_FACES`:** `RESIZE_CLAMP` → `BORDER_CROP` → `SKIP_BLANK` → `SKIP_DUPLICATE` → `SKIP_REVISIT` → `REQUIRE_SETTLE` → `FACE_DETECTION` (`SKIP_IF_PRESENT`, `4%`).
- **`PRIVACY_SAFE`:** `BORDER_CROP` → `SKIP_BLANK` → `SKIP_DUPLICATE` → `FACE_DETECTION` (`BLUR_FACES`, `2%`) → `PII_REDACT` (`PIXELATE`).
- **`FAST_RAW`:** `RESIZE_CLAMP` (`1280px`) → `SKIP_DUPLICATE`.

---

## 4. State, IPC & Backward Compatibility
- `SmartCaptureConfig` retains all legacy boolean flags (`ignoreSystemBars`, `detectRevisits`, `requireSettleFrame`, `skipBlankFrames`, `autoSpotlightDiff`, `recursiveCropBorders`, `maxSessionSteps`, `idleAutoPauseMs`) and adds `pipelineConfig: FramePipelineConfig`.
- Updating legacy quick-filter chips syncs the corresponding layers in `pipelineConfig`; editing the pipeline stack syncs the legacy flags back so existing callers, intent extras, and `MobantSmartCapturePhase12Test` remain 100% compatible.
- `TutorialCaptureIntentHelper` serializes `EXTRA_PIPELINE_CONFIG_JSON` (compact `org.json` format, typically `< 1 KB`) with safe fallback to legacy boolean flags when omitted.
- `LiveCaptureState` adds `skippedLayerCount`, `lastPipelineMetrics`, `lastPipelineDurationMs`, and `modelPendingNotice`.

---

## 5. UI Design (`FramePipelineEditorSheet`)
- Compact entry chip inside `SmartCaptureFiltersPanel` showing active layer count + last frame duration (e.g., `Layers (5) • 28 ms`).
- M3 `ModalBottomSheet` featuring:
  - Flow header (`RAW → N Layers → SLIDE`) with estimated latency badge and warning when estimated cost approaches/exceeds the active capture interval.
  - Preset chips (`Tutorial`, `No Faces`, `Privacy Safe`, `Fast Raw`).
  - Ordered layer cards with step index, category pill (`TRANSFORM` / `GATE` / `META`), enable `Switch`, 48dp Up/Down reorder buttons, delete button (optional layers), last-frame timing/outcome badge, and expandable per-layer parameter controls.
  - `+ Add Layer` chip palette for inactive layer types.

---

## 6. Verification & Follow-Up Roadmap
- **JVM / Robolectric tests (`FramePipelineEngineTest.kt`):** JSON round-trip, legacy flag synchronization, short-circuit execution order, `forceCapture` transform-vs-gate semantics, pure-Kotlin brightness/orientation/blur/face-area/face-blur helpers, and bitmap ownership/cleanup.
- **Future enhancements (out of scope for v1):**
  1. Reuse `FramePipelineEngine` in Camera Stream, Video Frame Extractor, and Photo Import.
  2. Persist custom user-named presets in DataStore / Room.
  3. Add composite `ALL` / `ANY` rule groups or an optional Expanded-tablet 2D node view.
