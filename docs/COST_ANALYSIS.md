# MOBANT AI Feature Annual Cost Estimation & Optimization Guide

This document evaluates the annual operating cost of adding cloud **Gemini AI** capabilities to **MOBANT** via **Firebase AI Logic** (powered by Google AI Studio / Gemini Developer API or Vertex AI), grounded in late-2026 token pricing and multimodal token accounting.

---

## 1. Current Baseline vs. AI-Enabled Scope

| Capability | Execution Mode | Annual Token Cost |
| :--- | :--- | :--- |
| CameraX Photo, Video (`480p`–`4K`) & Camera Stream | 100% On-Device | **$0 / year** |
| Offline QR / DataMatrix / Aztec Decoding (ZXing) | 100% On-Device | **$0 / year** |
| Live Screen Capture, QS Tile & Perceptual `dHash` Deduplication | 100% On-Device | **$0 / year** |
| Video Frame Extractor, Title Cards & PDF/Markdown Export | 100% On-Device | **$0 / year** |
| Scoped Workspace + SAF File Manager + Room v3 Index | 100% On-Device | **$0 / year** |
| GitHub Releases Updater (direct API check & APK download) | Public GitHub API | **$0 / year** |
| **Planned AI Features** (Photo/Step Captioning, Doc/QR Summary, Video Audit) | Cloud via `Firebase.ai` | **See scenarios below** |

> **Platform Overhead:** Using the **Firebase AI Logic** SDK and **Firebase App Check** carries **$0 platform markup**—you pay only for underlying Gemini input/output tokens (and optional Firestore sync if enabled later).

---

## 2. Multimodal Token & Workload Assumptions

In the Gemini API, multimodal files convert to tokens billed at standard model rates:
- **CameraX Photo / Tutorial Step Analysis (~1,250 input / ~350 output tokens):** A downscaled tablet image (`<= 768x768` single tile = 258 tokens; up to 4 tiles = 1,032 tokens) plus ~200 prompt tokens, returning structured JSON tags, step title, and action instruction.
- **QR / Markdown / JSON Analysis (~1,500 input / ~400 output tokens):** Artifact text + schema prompt, returning action items or summaries.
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
- **Flash-Lite Paid Tier (e.g., Gemini 3.1 Flash-Lite):** **~$0.25** input / **~$1.50** output per 1M tokens *(legacy 2.5 Flash-Lite: $0.10 / $0.40)*.
- **Flash Paid Tier (e.g., Gemini 3.6/3.8 Flash):** **~$0.75** input / **~$3.75** output intro promo (**~$1.50** / **$7.50** standard).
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

1. **Pre-Filter With Local `dHash` & Video Frame Extractor:** MOBANT already deduplicates screen/camera/video frames on-device using `PerceptualFrameHasher` (`$0`), drastically cutting the number of redundant images ever sent to Gemini.
2. **Resize Photos & Tutorial Slides Before Upload (Up to 75% Savings):** Downscale upload copies to `<= 768x768` (1 tile = **258 tokens**) before calling `Firebase.ai`, while retaining full-resolution files locally in `mobant_workspace/captures/` and `tutorials/`.
3. **Keep QR, PDF & Metadata Indexing On-Device:** Continue decoding QR codes with offline ZXing, generating PDFs via `PdfDocument`, and indexing via Room v3 (`$0`), invoking Gemini only when the user taps **"Analyze"**, **"Auto-Caption"**, or **"Summarize"**.
4. **Model Tier Routing:** Default to **Flash-Lite** for tagging, OCR, and step captioning (`~$4–$28/yr`) and escalate to **Flash** or **Pro** only for deep multi-file reasoning.
5. **Enforce Firebase App Check:** Zero platform fee, and blocks unauthorized callers from draining your token budget.
6. **Use Batch API, Context Caching & Bounded Output:** Async tutorial/workspace audits qualify for a **50% Batch API discount**; cache repeated system prompts and set structured JSON schemas (`maxOutputTokens`) to prevent runaway thinking/output token spend.
