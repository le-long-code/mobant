# MOBANT AI Feature Annual Cost Estimation & Optimization Guide

This document evaluates the annual operating cost of adding optional cloud **Gemini AI** capabilities to **MOBANT** via **Firebase AI Logic** (powered by Google AI Studio / Gemini Developer API or Vertex AI), grounded in late-2026 token pricing and multimodal token accounting.

---

## 1. Current Baseline vs. Optional AI-Enabled Scope

| Capability | Execution Mode | Annual Token Cost |
| :--- | :--- | :--- |
| CameraX Photo, Video (`480p`–`4K`) & Camera Stream | 100% On-Device | **$0 / year** |
| Offline QR / DataMatrix / Aztec Decoding (ZXing) | 100% On-Device | **$0 / year** |
| **Image Editor & Batch Image Processor** (recipes, filters, histogram, markup, watermark) | 100% On-Device | **$0 / year** |
| Live Screen Capture, QS Tile, `SmartCaptureConfig` Guardrails & `dHash` / Revisit / Blank / Settle Filters | 100% On-Device | **$0 / year** |
| **Smart Slide Triage** (`RollingSignatureWindow`, burst detection, diff Auto-Spotlight) | 100% On-Device | **$0 / year** |
| **Bundled ML Kit Offline OCR & PII Redaction** (`text-recognition:16.0.1`, regex classifier, Blur Mosaic / Solid Bar) | 100% On-Device | **$0 / year** |
| Video Frame Extractor, Title Cards & PDF / Markdown / ZIP Export | 100% On-Device | **$0 / year** |
| Scoped Workspace + SAF File Manager + Safe ZIP/7Z Extractor (`zip4j`) + Room Index (`v15`, planned `v16`/`v17`) | 100% On-Device | **$0 / year** |
| **Planned Local Multi-User & Multi-Workspace** (Room `v16`, PBKDF2 PIN / Biometric, subfolder isolation) | 100% On-Device | **$0 / year** |
| **Planned Standalone MCP Servers Client** (Streamable HTTP + SSH `stdio`, Inspector & Tool Runner) | Direct Client / User Server | **$0 / year** *(no LLM tokens)* |
| GitHub Releases Updater (direct API check & APK download) | Public GitHub API | **$0 / year** |
| **Planned Cloud AI Features** (SOP Rewriting, Semantic Step Captioning, Doc/QR Summary, Video Audit, Optional Sprint 9A Gemini+MCP loop) | Cloud via `Firebase.ai` | **See scenarios below** |

> **Platform Overhead:** Using the **Firebase AI Logic** SDK and **Firebase App Check** carries **$0 platform markup**—you pay only for underlying Gemini input/output tokens (and optional Firestore sync if enabled later).

---

## 2. Multimodal Token & Workload Assumptions

In the Gemini API, multimodal files convert to tokens billed at standard model rates:
- **CameraX Photo / Tutorial Step Analysis (~1,250 input / ~350 output tokens):** A downscaled tablet image (`<= 768x768` single tile = 258 tokens; up to 4 tiles = 1,032 tokens) plus ~200 prompt tokens, returning structured JSON tags, step title, and action instruction.
- **QR / Markdown / JSON / OCR Text Analysis (~1,500 input / ~400 output tokens):** Locally extracted OCR text or artifact text + schema prompt, returning polished SOP steps, action items, or summaries.
- **Short 15s Video Clip Inspection (~4,200 input / ~450 output tokens):** ~263 tokens/sec × 15s (~3,945 tokens) + prompt.

### Annual Workload Scenarios (300 Active Days / Year)
- **Scenario A — Solo Tablet Operator (15 AI actions/day = 4,500/yr):**
  - 8 photos/steps + 6 docs/QR + 1 short 15s video per day → **6.96M input** + **1.70M output** tokens/year.
- **Scenario B — 5-User Agent-Native Team (100 AI actions/day = 30,000/yr):**
  - 50 photos/steps + 45 docs/QR + 5 short 15s videos per day → **45.30M input** + **11.33M output** tokens/year.
- **Scenario C — 25-User Field Operations Team (500 AI actions/day = 150,000/yr):**
  - 250 photos/steps + 225 docs/QR + 25 short 15s videos per day → **226.50M input** + **56.63M output** tokens/year.

---

## 3. Annual Cost Estimation Matrix

*Representative rates per 1M tokens (late-2026 baseline; "thinking tokens" count toward output tokens when reasoning is enabled):*
- **Google AI Studio Free Tier (Spark Plan):** **$0** (strict RPM/RPD limits; inputs/outputs may be used to improve Google products).
- **Flash-Lite Paid Tier (e.g., Gemini 3.1 / `gemini-3.5-flash-lite` fallback):** **~$0.25** input / **~$1.50** output per 1M tokens *(legacy 2.5 Flash-Lite: $0.10 / $0.40)*.
- **Flash / Primary Paid Tier (e.g., `gemini-3.8-flash` / `gemini-4-hydrogen`):** **~$0.75** input / **~$3.75** output intro promo (**~$1.50** / **$7.50** standard; confirm exact current SKU pricing in billing console).
- **Pro Paid Tier (e.g., Gemini 3.1 Pro, `<=200K` context):** **~$2.00** input / **~$12.00** output per 1M tokens.

| Scenario (Annual Volume) | AI Studio Free Tier | Flash-Lite (Paid) | Flash (Promo / Standard) | Pro (Paid) |
| :--- | :--- | :--- | :--- | :--- |
| **A: Solo Operator** (4.5K ops/yr) | **$0 / yr** *(Rate-limited)* | **$4.29 / yr** | **$11.60** / **$23.19 / yr** | **$34.32 / yr** |
| **B: 5-User Team** (30K ops/yr) | Not suited *(RPD limits)* | **$28.33 / yr** | **$76.47** / **$152.93 / yr** | **$226.56 / yr** |
| **C: 25-User Team** (150K ops/yr) | Not suited *(RPD limits)* | **$141.63 / yr** | **$382.34** / **$764.66 / yr** | **$1,132.56 / yr** |

---

## 4. Provider Choice: Developer API vs. Vertex AI

| Option | Pros | Cons | Recommendation |
| :--- | :--- | :--- | :--- |
| **Gemini Developer API (Free Tier)** | $0 cost, zero Cloud billing setup, ideal for solo tablet prototyping. | Lower RPM/RPD; data may be used for model improvement. | Use during early solo prototyping only. |
| **Gemini Developer API (Paid Tier)** | Low token cost, high limits, data **not** used for training, 50% Batch discount. | Cloud free-trial credits cannot be applied directly. | **Recommended** for solo/team production in AI Studio. |
| **Vertex AI via Firebase AI Logic** | Enterprise governance, regional endpoints (~10% regional uplift if non-global), provisioned throughput. | Requires Google Cloud Blaze billing & project setup. | Choose if strict enterprise compliance/residency is required. |

---

## 5. Best-Practice Cost Optimizations for MOBANT

1. **Pre-Filter With Local Smart Capture & `TutorialSlideTriage` (`$0`):** MOBANT already skips blanks, status-bar jitter, mid-animation bursts, duplicates, and `A → B → A` revisits on-device (`PerceptualFrameHasher` + `RollingSignatureWindow`), dramatically reducing redundant slides before any optional cloud batch.
2. **Redact PII & Extract OCR Locally First (`$0`):** Run bundled ML Kit OCR (`OcrAndRedactionEngine`) on-device to extract searchable text and mask emails, secrets/tokens, cards, phones, and IPv4s **before** sending images or text to `Firebase.ai`—improving privacy and allowing cheaper text-only SOP rewrites when screenshots aren't needed.
3. **Resize Photos & Tutorial Slides Before Upload (Up to 75% Savings):** Downscale upload copies to `<= 768x768` (1 tile = **258 tokens**) before calling `Firebase.ai`, while retaining full-resolution originals in `mobant_workspace/`.
4. **Keep Editing, QR, PDF/ZIP & Metadata Indexing On-Device:** Continue running Image Editor/Batch processing, ZXing QR decoding, `zip4j` archive handling, PDF/ZIP exports, and Room v5 indexing locally (`$0`).
5. **Model Tier Routing & Thinking Budget:** Route primary multimodal/SOP generation to **`gemini-4-hydrogen`** (`ThinkingLevel.LOW`) and high-volume tagging/fallback to **`gemini-3.5-flash-lite`** (`ThinkingLevel.MINIMAL`); reserve Pro-tier reasoning only for complex multi-artifact audits.
6. **Enforce Firebase App Check & Structured Output:** App Check carries zero platform fee and blocks unauthorized callers. Use Batch API (50% discount for async deck polish), context caching, and `Schema.obj(...)` with bounded `maxOutputTokens` to prevent runaway output/thinking token spend.
7. **Bound MCP Tool-Schema Tokens (Optional Sprint 9A Gemini + MCP):** When adding agentic tool calling on top of cached MCP servers, attach only the **user-selected server(s)** and relevant tool subset per turn (typical tool definition costs ~80–250 input tokens; attaching 40+ unused tools adds ~4,000–10,000 input tokens per request). Use **Safe Mode** confirmations and cap max tool-call iterations per user prompt.
