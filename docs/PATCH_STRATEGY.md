# MOBANT Tutorial Patch-Frame Strategy & Benchmarking Guide

This specification documents how MOBANT compresses sequential tutorial screenshots inside round-trip Repo PDFs (`mobant_assets.zip`) using **lossless patch frames**, how it preserves bit-exact round-trip integrity via `pixelSha256`, and how to benchmark all four encoding strategies against real tutorial decks.

---

## 1. Executive Summary & When to Use

MOBANT tutorials support three output surfaces:
1. **Standalone PDF** (human-readable walkthrough with embedded slides, vector text, and spotlight callouts).
2. **Standalone ZIP / Markdown** (portable assets opened by browsers, editors, and external tools — **always kept as full standard images**).
3. **Repo PDF Embedded Payload (`mobant_assets.zip` + `mobant_manifest.json`)** (MOBANT-owned lossless round-trip archive inside the PDF).

Patch-frame encoding applies **exclusively inside the Repo PDF embedded payload**, where MOBANT controls both the encoder (`TutorialExporter`) and the decoder (`TutorialPdfImporter`).

| Strategy | Lossless? | Sharp UI Text & OCR | Mixed Resolutions | Random Access Cost | Typical Best Use Case |
|---|---|---|---|---|---|
| **Full PNG** (`FULL_PNG`) | Yes | Exact | Native per step | 1 file | Maximum portability, API 24+ universal baseline |
| **Full Lossless WebP** (`FULL_WEBP_LOSSLESS`) | Yes | Exact | Native per step | 1 file | Heterogeneous decks, camera photos + screenshots, small walkthroughs (5–15 steps) |
| **Dirty-Rect Patch** (`DIRTY_RECT_PATCH`) | Yes | Exact | Forces keyframe on resize | ≤ 2 files (star topology) | Localized changes (single button, modal, keyboard opening, inline highlight) |
| **Alpha-Masked Patch** (`ALPHA_MASKED_PATCH`) | Yes | Exact | Forces keyframe on resize | ≤ 2 files (star topology) | Sequential UI captures where distant regions change (status bar clock + bottom button) |
| Video (H.264 / HEVC / VP9) | **No** (4:2:0) | Degraded | Requires fixed canvas | Slow seek / GOP chain | One-way share playback only — **not** for Repo round-trip import |

---

## 2. Core Concepts

### 2.1 Star-Topology Keyframes

Instead of chaining patches serially (`step 1 ← step 2 ← step 3 ← ... ← step N`), MOBANT uses a **star topology**:

```text
Keyframe A (Step 1)
 ├── Patch (Step 2)
 ├── Patch (Step 3)
 ├── Patch (Step 4)
 ├── Patch (Step 5)
 └── Patch (Step 6)

Keyframe B (Step 7)  <-- new keyframe every N compatible steps
 ├── Patch (Step 8)
 └── Patch (Step 9)
```

Benefits:
- **Bounded decode cost:** Reconstructing *any* step reads at most **2 images** (its `baseStepUid` keyframe + its own patch).
- **Fault isolation:** A corrupted or missing patch affects only that single step — never downstream steps.
- **Deterministic caching:** Importers only need to keep the active keyframe in memory while iterating steps in order.

Default interval: **6 steps per keyframe group** (`DEFAULT_KEYFRAME_INTERVAL = 6`), matching one keyframe plus up to 5 patches.

### 2.2 Single Bounding-Box (`DIRTY_RECT_PATCH`)

1. Compare `base[y * W + x]` and `current[y * W + x]` across raw `ARGB_8888` pixels.
2. Track the smallest axis-aligned rectangle `(minX, minY, maxX, maxY)` covering every differing pixel.
3. Crop `current` to `(patchX = minX, patchY = minY, patchW, patchH)`.
4. Encode the cropped bitmap with Lossless WebP (API 30+) or PNG (API 24–29).

Strengths: Very fast scan/reconstruct and tiny files when edits are localized (dropdowns, dialogs, text fields).

Weakness (**Bounding-Box Waste**): If the top status bar clock changes at `y = 24` *and* a FAB changes at `y = 2150`, the single bounding box covers nearly the entire screen even though only ~1% of pixels actually changed.

### 2.3 Alpha-Masked Sparse Patch (`ALPHA_MASKED_PATCH`)

1. Find the same dirty bounding box `(patchX, patchY, patchW, patchH)`.
2. For each pixel inside that box:
   - If `current == base`, write `0x00000000` (fully transparent sentinel).
   - If `current != base`, keep the exact `current` ARGB pixel.
3. Wait — **what if a real pixel in `current` legitimately equals `0x00000000`?**
   - Android screenshots are opaque (`alpha == 0xFF`), so `0x00000000` never collides with opaque UI pixels.
   - To remain mathematically lossless even for images containing real transparent pixels, any candidate step with `alpha != 0xFF` on a changed pixel that equals `0x00000000` automatically falls back to `DIRTY_RECT_PATCH` or `FULL`.
4. Encode the sparse masked bitmap with Lossless WebP or PNG. Runs of `0x00000000` compress to nearly zero bytes, eliminating bounding-box waste when distant regions change simultaneously.

### 2.4 Size-Gate Automatic Fallback

Patches are **never forced**. For every candidate patch step:

```text
keepPatch = patchBytes.size < fullBytes.size * (1.0 - minSavingsRatio)
```

With the default `minSavingsRatio = 0.20` (20% minimum savings):
- If the patch saves at least 20% compared to encoding that frame as `FULL`, store the patch pointing to the current keyframe.
- Otherwise, store the frame as `FULL` and promote it to become the **new active keyframe** for subsequent steps (reason: `FALLBACK_GATE`).

Additional automatic fallbacks:
- **`FALLBACK_DIM`**: Step width or height differs from the active keyframe (e.g., portrait ↔ landscape switch or cropped camera image). Forces `FULL` and starts a new keyframe group.
- **`FALLBACK_NOISE`**: Measured `dirtyPixelRatio > 0.85` (e.g., camera photos, sensor noise, or a completely new screen). Skips unnecessary patch encoding overhead and immediately emits `FULL`, starting a new keyframe group.
- **`FALLBACK_ALPHA_COLLISION`**: Rare edge case where a changed pixel in `current` literally equals `0x00000000` (transparent black) and cannot be unambiguously distinguished from the unchanged mask sentinel in `ALPHA_MASKED_PATCH`.
- **`KEYFRAME`**: First step, or the keyframe group interval (`6`) has been reached.

---

## 3. Pixel Integrity & Hashing Invariants

### 3.1 The PNG Re-Encode Byte-Hash Trap

A file-level SHA-256 hash (`assetSha256` computed over raw `.png` bytes) is only stable when the exact compressed file is copied byte-for-byte.

If a patch is decoded into a `Bitmap`, reconstructed, and re-saved as a `.png` file, the resulting file bytes can differ across zlib versions, compression flags, or metadata chunks **even when every single pixel is identical**.

### 3.2 Canonical `pixelSha256`

To verify patch reconstruction deterministically without false mismatches:

```text
pixelSha256 = SHA-256(
    width_be32  ||
    height_be32 ||
    argb_pixel_0_be32 ||
    argb_pixel_1_be32 ||
    ...
    argb_pixel_(W*H-1)_be32
)
```

Invariants:
- Computed directly from `Bitmap.getPixels(...)` (`ARGB_8888`, non-premultiplied logical comparison).
- **Exact bit-for-bit equality:** During import, MOBANT reconstructs the step on an `IntArray` buffer (not `Canvas.drawBitmap` with premultiplied alpha blending), avoiding rounding drift on translucent edges.
- **Compatibility with `v1` sync/diff:**
  - `assetSha256` remains in `mobant_manifest.json` so `v1` readers and existing `stepHash` formulas keep working.
  - For `FULL` entries copied directly from disk, `assetSha256` is the source file's SHA-256.
  - For `PATCH` entries reconstructed from pixels, `TutorialPdfImporter` validates `pixelSha256` against the manifest; if verification fails or the base keyframe is missing, it falls back cleanly to rendering the corresponding PDF page and logs a warning in the inspection summary.

---

## 4. Manifest v2 Specification (`mobant.tutorial.manifest/v2`)

`PdfRepoCodec` writes `schemaVersion = "mobant.tutorial.manifest/v2"` when patch encoding or pixel hashing metadata is emitted, while `decodeManifest()` accepts **both `v1` and `v2`** seamlessly.

### Top-Level Fields
All `v1` fields are preserved (`tutorialUid`, `revision`, `parentRevision`, `contentHash`, `title`, `targetAppName`, `captureIntervalMs`, `renderedSlideCount`, `exportedAtEpochMs`, `exportOptionsSummary`, `steps`), plus optional:

| Field | Type | Description |
|---|---|---|
| `repoAssetEncoding` | String | Export strategy used (`FULL_PNG`, `FULL_WEBP_LOSSLESS`, `DIRTY_RECT_PATCH`, `ALPHA_MASKED_PATCH`) |
| `keyframeInterval` | Int | Star-topology group size used during export (default `6`) |
| `minPatchSavingsRatio` | Double | Size-gate threshold used (default `0.20`) |

### Per-Step Fields (Added in v2)

| Field | Type | Default (`v1`) | Description |
|---|---|---|---|
| `assetEncoding` | String | `"FULL"` | `"FULL"`, `"DIRTY_RECT"`, or `"ALPHA_PATCH"` |
| `baseStepUid` | String? | `null` | `stepUid` of the keyframe entry required to reconstruct this patch |
| `patchX` | Int? | `null` | Left coordinate of patch rectangle in pixels |
| `patchY` | Int? | `null` | Top coordinate of patch rectangle in pixels |
| `patchW` | Int? | `null` | Width of patch rectangle in pixels |
| `patchH` | Int? | `null` | Height of patch rectangle in pixels |
| `pixelWidth` | Int? | `null` | Full reconstructed image width in pixels |
| `pixelHeight` | Int? | `null` | Full reconstructed image height in pixels |
| `pixelSha256` | String | `""` | Canonical `SHA-256` of width, height, and raw ARGB pixel words |

### Example Manifest Step Pair

```json
{
  "stepUid": "step-001",
  "orderIndex": 0,
  "assetEntryName": "step_001_step-001.webp",
  "assetMimeType": "image/webp",
  "assetEncoding": "FULL",
  "pixelWidth": 1080,
  "pixelHeight": 2400,
  "pixelSha256": "84ab10...",
  "assetSha256": "f921cd..."
}
```

```json
{
  "stepUid": "step-003",
  "orderIndex": 2,
  "assetEntryName": "step_003_step-003_alpha.webp",
  "assetMimeType": "image/webp",
  "assetEncoding": "ALPHA_PATCH",
  "baseStepUid": "step-001",
  "patchX": 0,
  "patchY": 48,
  "patchW": 1080,
  "patchH": 2290,
  "pixelWidth": 1080,
  "pixelHeight": 2400,
  "pixelSha256": "a9f4c2...",
  "assetSha256": "a9f4c2..."
}
```

### Backward Compatibility Rules
- **Reading `v1` PDFs:** Missing `assetEncoding` defaults to `"FULL"`; files are extracted directly with zero patch reconstruction.
- **Included & excluded steps:** `mobant_assets.zip` packages **all** ordered steps (including `isIncluded = false`) so a `baseStepUid` pointer never dangles.

---

## 5. Android Codec & Compatibility Matrix

MOBANT targets `minSdk = 24` through `targetSdk = 37`.

| Android Version | Lossless WebP Encode (`Bitmap.CompressFormat.WEBP_LOSSLESS`) | Runtime Behavior in `TutorialPatchCodec` |
|---|---|---|
| **API 30+ (Android 11–17+)** | Native framework support | Uses `WEBP_LOSSLESS` (`quality = 100`) for WebP, Dirty-Rect, and Alpha-Patch modes |
| **API 24–29 (Android 7–10)** | Not available (`WEBP` at quality 100 can be lossy on older codecs) | Automatically falls back to `Bitmap.CompressFormat.PNG` (`quality = 100`) and reports actual codec used (`PNG (API<30 fallback)`) |

### Memory Safety
- At most two full decoded `ARGB_8888` bitmaps + `IntArray` buffers (`base` and `current`) are held in memory during encoding (plus one compact patch bitmap).
- For a 1080×2400 frame, one `IntArray` is ~10.4 MB. Two buffers peak around ~21 MB transiently during export/benchmark and are released immediately after each step completes.
- Decoded images exceeding safety bounds are processed sequentially on `Dispatchers.IO`, never in parallel across steps.

---

## 6. Edge Cases & Guardrails

1. **Mixed orientations / resolutions:** Rotation or attaching a cropped camera photo triggers `FALLBACK_DIM` and resets the active keyframe.
2. **Camera photos / sensor noise:** Slight per-pixel grain yields high dirty ratios (`> 0.85`), triggering `FALLBACK_NOISE` immediately without wasting CPU encoding a doomed patch.
3. **Status bar clock & battery icon drift:** Causes top-row changes alongside bottom UI interactions. `DIRTY_RECT_PATCH` suffers bbox waste here; `ALPHA_MASKED_PATCH` handles it efficiently by zeroing unchanged middle rows.
4. **Premultiplied alpha drift:** When loading/saving Android bitmaps, `BitmapFactory.Options().inPremultiplied = false` is set for raw pixel diffing and reconstruction, and patched pixels are written directly into `IntArray` buffers.
5. **Missing or tampered base keyframe on import:** Detected immediately via missing entry or `pixelSha256` mismatch; MOBANT falls back to rendering the visible PDF page via `PdfRenderer` and surfaces a warning count in the import review sheet.
6. **External ZIP & Markdown exports:** Always remain plain full images so any file manager, browser, Git host, or Markdown preview renders them out of the box.

---

## 7. Benchmarking Methodology & Opportunity Analysis

MOBANT's built-in **4-Way Benchmark Runner** (`TutorialPatchBenchmark`) executes all four strategies over the exact same ordered step list on the current device and records:

- **Total compressed payload bytes** (the exact ZIP entry bytes stored inside `mobant_assets.zip`).
- **Bytes saved & savings %** relative to the `FULL_PNG` baseline.
- **Encode time (ms)** (pixel diff scan + patch buffer build + codec compression + ZIP framing).
- **Decode + reconstruct time (ms)** (reading keyframe/patch + `IntArray` composite + `pixelSha256` hash verification).
- **Counts:** `keyframeCount`, `patchCount`, `fallbackDimCount`, `fallbackGateCount`, `fallbackNoiseCount`.
- **Verification status:** `verifiedStepCount / totalStepCount` matching `pixelSha256`.
- **Per-step diagnostics:** `dirtyPixelRatio`, `bboxAreaRatio`, `fullBytes`, `patchBytes`, `storedBytes`, role, and per-step timing.

### Interpreting the Metrics

- **High `dirtyPixelRatio` (> 0.60):** Screens are visually unrelated (photos or rapid navigation across different apps) → **Full Lossless WebP** usually wins.
- **Low `dirtyPixelRatio` (< 0.15) + High `bboxAreaRatio` (> 0.65):** Classic status-bar-clock / dual-region change pattern → **Alpha-Masked Patch** dramatically beats Dirty-Rect.
- **Low `dirtyPixelRatio` (< 0.15) + Low `bboxAreaRatio` (< 0.30):** Localized edit (modal, toggle, highlight) → **Dirty-Rect** and **Alpha-Masked Patch** perform similarly, with Dirty-Rect slightly faster to encode.
- **Decode cost vs. size:** Check `decodeMs` on low-end tablets; if a patch mode saves < 15% over Full Lossless WebP while doubling decode time, prefer Full Lossless WebP.

### Exportable Reports
Benchmark runs can be exported directly into `/tutorials` (indexed in File Manager, shareable via `FileProvider`, or saveable via SAF):
- **JSON (`mobant.patch_benchmark/v1`)**: Full machine-readable summary + per-step array for automated regression comparisons or AI analysis.
- **CSV**: Spreadsheet-ready summary rows and per-step table for charting across multiple tutorial archetypes.

---

## 8. Future Opportunities

1. **Content-addressed SHA-256 deduplication:** Key `mobant_assets.zip` entries by `pixelSha256` (or `assetSha256`) so repeated identical screenshots are stored once at zero extra bytes.
2. **Adaptive Auto-Selection:** Run a lightweight fast-pass heuristic (e.g., first 5 transitions) to automatically pick between `FULL_WEBP_LOSSLESS` and `ALPHA_MASKED_PATCH` during export.
3. **ROI / System-Bar Masking (opt-in non-archival mode):** Mask out the changing status bar clock/battery strip before diffing for even smaller share bundles where exact clock timestamps aren't required.
4. **Multi-Rect Patch Tiles:** Partition frames into fixed `128×128` tiles and store only dirty tiles—combines fast scan speed with zero bbox waste across sparse layouts.
