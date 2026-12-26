package com.example.capture

import android.graphics.Bitmap

/**
 * Default built-in [FrameLayer] implementations for [FramePipelineEngine].
 */
object FramePipelineLayers {

    fun defaultRegistry(
        faceDetector: suspend (Bitmap) -> FaceDetectionResult = FramePipelineDetectors::detectFaces,
        ocrExtractor: suspend (Bitmap) -> OcrExtractionResult = OcrAndRedactionEngine::recognizeBitmap,
        qrDetector: (Bitmap) -> String? = FramePipelineDetectors::detectQrPayload,
    ): Map<FrameLayerType, FrameLayer> = mapOf(
        FrameLayerType.RESIZE_CLAMP to FrameLayer { cfg, ctx ->
            val scaled = FramePipelineDetectors.resizeBitmapIfNeeded(ctx.bitmap, cfg.maxEdgePx)
            if (scaled != null) {
                ctx.replaceBitmap(scaled)
                ctx.notes.add("resized-${scaled.width}x${scaled.height}")
            }
            FrameLayerOutcome.Pass
        },

        FrameLayerType.BORDER_CROP to FrameLayer { _, ctx ->
            val cropped = BorderCropFilter.cropBordersOrNull(ctx.bitmap)
            if (cropped != null) {
                ctx.replaceBitmap(cropped)
                ctx.borderCropped = true
                ctx.notes.add("border-cropped")
            }
            FrameLayerOutcome.Pass
        },

        FrameLayerType.SKIP_BLANK to FrameLayer { cfg, ctx ->
            if (ctx.forceCapture) return@FrameLayer FrameLayerOutcome.Pass
            val sig = ctx.getOrComputeSignature(cfg.ignoreSystemBars)
            if (PerceptualFrameHasher.isBlankOrSolidFrame(sig)) {
                FrameLayerOutcome.Skip(
                    reason = "Skipped blank/loading frame (${ctx.triggerLabel})",
                    filterType = FrameLayerType.SKIP_BLANK,
                )
            } else {
                FrameLayerOutcome.Pass
            }
        },

        FrameLayerType.SKIP_DUPLICATE to FrameLayer { cfg, ctx ->
            if (ctx.forceCapture) return@FrameLayer FrameLayerOutcome.Pass
            val sig = ctx.getOrComputeSignature(cfg.ignoreSystemBars)
            val comparison = PerceptualFrameHasher.compare(ctx.sessionState.lastAcceptedSignature, sig)
            if (!comparison.hasChanged) {
                FrameLayerOutcome.Skip(
                    reason = "Skipped duplicate frame (${ctx.triggerLabel}, Δhash=${comparison.hammingDistance})",
                    filterType = FrameLayerType.SKIP_DUPLICATE,
                )
            } else {
                FrameLayerOutcome.Pass
            }
        },

        FrameLayerType.SKIP_REVISIT to FrameLayer { cfg, ctx ->
            if (ctx.forceCapture) return@FrameLayer FrameLayerOutcome.Pass
            val sig = ctx.getOrComputeSignature(cfg.ignoreSystemBars)
            val revisit = ctx.sessionState.recentSignatures.findMatch(sig)
            if (revisit != null) {
                FrameLayerOutcome.Skip(
                    reason = "Skipped revisited screen (Δhash=${revisit.comparison.hammingDistance})",
                    filterType = FrameLayerType.SKIP_REVISIT,
                )
            } else {
                FrameLayerOutcome.Pass
            }
        },

        FrameLayerType.REQUIRE_SETTLE to FrameLayer { cfg, ctx ->
            if (ctx.forceCapture || !ctx.sessionState.hasCapturedAnyInSession) {
                return@FrameLayer FrameLayerOutcome.Pass
            }
            val sig = ctx.getOrComputeSignature(cfg.ignoreSystemBars)
            if (!PerceptualFrameHasher.isStableTransition(ctx.sessionState.previousRawSignature, sig)) {
                FrameLayerOutcome.Skip(
                    reason = "Waiting for screen to settle (${ctx.triggerLabel})",
                    filterType = FrameLayerType.REQUIRE_SETTLE,
                )
            } else {
                FrameLayerOutcome.Pass
            }
        },

        FrameLayerType.BRIGHTNESS_GATE to FrameLayer { cfg, ctx ->
            if (ctx.forceCapture) return@FrameLayer FrameLayerOutcome.Pass
            val luma = FramePipelineDetectors.computeMeanLuma(ctx.bitmap)
            if (luma < cfg.minLuma || luma > cfg.maxLuma) {
                FrameLayerOutcome.Skip(
                    reason = "Skipped brightness=$luma (allowed ${cfg.minLuma}..${cfg.maxLuma})",
                    filterType = FrameLayerType.BRIGHTNESS_GATE,
                )
            } else {
                FrameLayerOutcome.Pass
            }
        },

        FrameLayerType.ORIENTATION_GATE to FrameLayer { cfg, ctx ->
            if (ctx.forceCapture || cfg.orientationMode == OrientationGateMode.ANY) {
                return@FrameLayer FrameLayerOutcome.Pass
            }
            val isLandscape = ctx.bitmap.width >= ctx.bitmap.height
            val ok = when (cfg.orientationMode) {
                OrientationGateMode.ANY -> true
                OrientationGateMode.LANDSCAPE_ONLY -> isLandscape
                OrientationGateMode.PORTRAIT_ONLY -> !isLandscape
            }
            if (!ok) {
                FrameLayerOutcome.Skip(
                    reason = "Skipped orientation (${ctx.bitmap.width}x${ctx.bitmap.height})",
                    filterType = FrameLayerType.ORIENTATION_GATE,
                )
            } else {
                FrameLayerOutcome.Pass
            }
        },

        FrameLayerType.BLUR_GATE to FrameLayer { cfg, ctx ->
            if (ctx.forceCapture) return@FrameLayer FrameLayerOutcome.Pass
            val sharpness = FramePipelineDetectors.computeSharpnessScore(ctx.bitmap)
            if (sharpness < cfg.minSharpness) {
                FrameLayerOutcome.Skip(
                    reason = "Skipped blurry frame (sharpness=$sharpness < ${cfg.minSharpness})",
                    filterType = FrameLayerType.BLUR_GATE,
                )
            } else {
                FrameLayerOutcome.Pass
            }
        },

        FrameLayerType.QR_GATE to FrameLayer { cfg, ctx ->
            val payload = qrDetector(ctx.bitmap)
            val found = !payload.isNullOrBlank()
            if (found) {
                ctx.tags.add("qr")
                ctx.notes.add("qr-detected")
            }
            if (ctx.forceCapture || cfg.matchMode == MatchGateMode.TAG_ONLY) {
                return@FrameLayer FrameLayerOutcome.Pass
            }
            when (cfg.matchMode) {
                MatchGateMode.SKIP_IF_FOUND -> if (found) {
                    FrameLayerOutcome.Skip("Skipped frame with QR code", FrameLayerType.QR_GATE)
                } else {
                    FrameLayerOutcome.Pass
                }
                MatchGateMode.REQUIRE_FOUND -> if (!found) {
                    FrameLayerOutcome.Skip("Skipped frame without QR code", FrameLayerType.QR_GATE)
                } else {
                    FrameLayerOutcome.Pass
                }
                MatchGateMode.TAG_ONLY -> FrameLayerOutcome.Pass
            }
        },

        FrameLayerType.FACE_DETECTION to FrameLayer { cfg, ctx ->
            when (val res = faceDetector(ctx.bitmap)) {
                is FaceDetectionResult.ModelPending -> {
                    ctx.modelPendingNotice = res.message
                    FrameLayerOutcome.PendingPass(res.message)
                }
                is FaceDetectionResult.Failed -> {
                    ctx.notes.add("face-check-skipped")
                    FrameLayerOutcome.Pass
                }
                is FaceDetectionResult.Success -> {
                    val matched = FramePipelineDetectors.filterFacesByArea(res.boxes, cfg.minFaceAreaPercent)
                    ctx.faceBoxes = matched
                    when (cfg.faceMode) {
                        FaceLayerMode.BLUR_FACES -> {
                            if (matched.isNotEmpty()) {
                                val blurred = FramePipelineDetectors.applyFaceBlurBoxes(ctx.bitmap, matched)
                                ctx.replaceBitmap(blurred)
                                ctx.tags.add("face_blurred")
                                ctx.notes.add("${matched.size} face(s) blurred")
                            }
                            FrameLayerOutcome.Pass
                        }
                        FaceLayerMode.SKIP_IF_PRESENT -> {
                            if (!ctx.forceCapture && matched.isNotEmpty()) {
                                FrameLayerOutcome.Skip(
                                    reason = "Skipped ${matched.size} face(s) >= ${cfg.minFaceAreaPercent.toInt()}%",
                                    filterType = FrameLayerType.FACE_DETECTION,
                                )
                            } else {
                                FrameLayerOutcome.Pass
                            }
                        }
                        FaceLayerMode.REQUIRE_PRESENT -> {
                            if (!ctx.forceCapture && matched.isEmpty()) {
                                FrameLayerOutcome.Skip(
                                    reason = "Skipped frame without face >= ${cfg.minFaceAreaPercent.toInt()}%",
                                    filterType = FrameLayerType.FACE_DETECTION,
                                )
                            } else {
                                if (matched.isNotEmpty()) ctx.tags.add("face")
                                FrameLayerOutcome.Pass
                            }
                        }
                    }
                }
            }
        },

        FrameLayerType.OCR_GATE to FrameLayer { cfg, ctx ->
            val ocr = ctx.ocrCache ?: ocrExtractor(ctx.bitmap).also { ctx.ocrCache = it }
            if (!ocr.succeeded) {
                return@FrameLayer FrameLayerOutcome.Pass
            }
            if (cfg.autoTitleFromOcr && !ocr.suggestedHeadline.isNullOrBlank()) {
                ctx.suggestedTitle = ocr.suggestedHeadline
            }
            if (ocr.fullText.isNotBlank()) {
                ctx.tags.add("ocr")
            }
            val keyword = cfg.keywordFilter.trim()
            if (keyword.isBlank() || ctx.forceCapture || cfg.matchMode == MatchGateMode.TAG_ONLY) {
                return@FrameLayer FrameLayerOutcome.Pass
            }
            val regex = runCatching { Regex(keyword, RegexOption.IGNORE_CASE) }.getOrNull()
            val matched = if (regex != null) {
                regex.containsMatchIn(ocr.fullText)
            } else {
                ocr.fullText.contains(keyword, ignoreCase = true)
            }
            when (cfg.matchMode) {
                MatchGateMode.SKIP_IF_FOUND -> if (matched) {
                    FrameLayerOutcome.Skip("Skipped OCR match '$keyword'", FrameLayerType.OCR_GATE)
                } else {
                    FrameLayerOutcome.Pass
                }
                MatchGateMode.REQUIRE_FOUND -> if (!matched) {
                    FrameLayerOutcome.Skip("Skipped frame missing '$keyword'", FrameLayerType.OCR_GATE)
                } else {
                    FrameLayerOutcome.Pass
                }
                MatchGateMode.TAG_ONLY -> FrameLayerOutcome.Pass
            }
        },

        FrameLayerType.PII_REDACT to FrameLayer { cfg, ctx ->
            val ocr = ctx.ocrCache ?: ocrExtractor(ctx.bitmap).also { ctx.ocrCache = it }
            if (ocr.succeeded && ocr.sensitiveMatches.isNotEmpty()) {
                val redacted = OcrAndRedactionEngine.applyRedactionBoxes(
                    source = ctx.bitmap,
                    rects = ocr.sensitiveMatches.map { it.rect },
                    style = cfg.redactionStyle,
                )
                ctx.replaceBitmap(redacted)
                ctx.tags.add("redacted")
                ctx.notes.add("${ocr.sensitiveMatches.size} PII redacted")
            }
            FrameLayerOutcome.Pass
        },

        FrameLayerType.AUTO_SPOTLIGHT to FrameLayer { cfg, ctx ->
            val prev = ctx.sessionState.lastAcceptedSignature
            if (prev != null) {
                val sig = ctx.getOrComputeSignature(cfg.ignoreSystemBars)
                ctx.autoRegion = PerceptualFrameHasher.computeChangedRegion(prev, sig)
                if (ctx.autoRegion != null) {
                    ctx.notes.add("spotlight")
                }
            }
            FrameLayerOutcome.Pass
        },
    )
}
