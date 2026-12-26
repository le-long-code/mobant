package com.example.capture

import android.graphics.Bitmap
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class FrameLayerCategory(val label: String) {
    TRANSFORM("TRANSFORM"),
    GATE("GATE"),
    META("META"),
}

enum class FrameLayerType(
    val label: String,
    val description: String,
    val category: FrameLayerCategory,
    val estimatedCostMs: Int,
    val isCoreDefault: Boolean = false,
) {
    RESIZE_CLAMP(
        label = "Max Resize",
        description = "Downscales large captures before downstream layers.",
        category = FrameLayerCategory.TRANSFORM,
        estimatedCostMs = 15,
    ),
    BORDER_CROP(
        label = "Crop Borders",
        description = "Recursively trims uniform or constant-hue outer margins.",
        category = FrameLayerCategory.TRANSFORM,
        estimatedCostMs = 25,
        isCoreDefault = true,
    ),
    SKIP_BLANK(
        label = "Skip Blanks",
        description = "Drops solid-color or loading frames.",
        category = FrameLayerCategory.GATE,
        estimatedCostMs = 5,
        isCoreDefault = true,
    ),
    SKIP_DUPLICATE(
        label = "Skip Duplicates",
        description = "Drops frames unchanged from the last saved slide (dHash).",
        category = FrameLayerCategory.GATE,
        estimatedCostMs = 5,
        isCoreDefault = true,
    ),
    SKIP_REVISIT(
        label = "Skip Revisits",
        description = "Drops A→B→A screens seen recently in the rolling window.",
        category = FrameLayerCategory.GATE,
        estimatedCostMs = 2,
        isCoreDefault = true,
    ),
    REQUIRE_SETTLE(
        label = "Settle Filter",
        description = "Waits until consecutive frames stop transitioning.",
        category = FrameLayerCategory.GATE,
        estimatedCostMs = 2,
        isCoreDefault = true,
    ),
    BRIGHTNESS_GATE(
        label = "Brightness Gate",
        description = "Skips overly dark or blown-out frames by mean luma.",
        category = FrameLayerCategory.GATE,
        estimatedCostMs = 6,
    ),
    ORIENTATION_GATE(
        label = "Orientation Gate",
        description = "Keeps only portrait or landscape captures.",
        category = FrameLayerCategory.GATE,
        estimatedCostMs = 1,
    ),
    BLUR_GATE(
        label = "Blur Gate",
        description = "Skips smeared motion/scroll frames below sharpness threshold.",
        category = FrameLayerCategory.GATE,
        estimatedCostMs = 10,
    ),
    QR_GATE(
        label = "QR / Barcode",
        description = "Detects QR codes via bundled ZXing to skip, require, or tag.",
        category = FrameLayerCategory.GATE,
        estimatedCostMs = 40,
    ),
    FACE_DETECTION(
        label = "Face Detection",
        description = "Unbundled ML Kit face detector to skip, require, or blur faces.",
        category = FrameLayerCategory.GATE,
        estimatedCostMs = 45,
    ),
    OCR_GATE(
        label = "OCR Text",
        description = "On-device ML Kit text extraction for keyword gates or auto-title.",
        category = FrameLayerCategory.META,
        estimatedCostMs = 220,
    ),
    PII_REDACT(
        label = "PII Auto-Redact",
        description = "Masks emails, tokens, cards, phones, and IPs using cached OCR.",
        category = FrameLayerCategory.TRANSFORM,
        estimatedCostMs = 15,
    ),
    AUTO_SPOTLIGHT(
        label = "Auto-Spotlight",
        description = "Adds normalized spotlight rect around the changed screen region.",
        category = FrameLayerCategory.META,
        estimatedCostMs = 2,
        isCoreDefault = true,
    ),
}

enum class FaceLayerMode(val label: String) {
    SKIP_IF_PRESENT("Skip if face"),
    REQUIRE_PRESENT("Keep only faces"),
    BLUR_FACES("Blur faces"),
}

enum class MatchGateMode(val label: String) {
    SKIP_IF_FOUND("Skip match"),
    REQUIRE_FOUND("Require match"),
    TAG_ONLY("Tag only"),
}

enum class OrientationGateMode(val label: String) {
    ANY("Any"),
    LANDSCAPE_ONLY("Landscape"),
    PORTRAIT_ONLY("Portrait"),
}

enum class FramePipelinePreset(val label: String, val subtitle: String) {
    DEFAULT_TUTORIAL("Tutorial", "Balanced crop + dedup + settle"),
    NO_FACES("No Faces", "Skips slides with faces >= 4%"),
    PRIVACY_SAFE("Privacy Safe", "Blurs faces + redacts PII"),
    FAST_RAW("Fast Raw", "Resize 1280px + duplicate skip"),
}

data class FrameLayerConfig(
    val id: String = UUID.randomUUID().toString().take(8),
    val type: FrameLayerType,
    val enabled: Boolean = true,
    val ignoreSystemBars: Boolean = true,
    val maxEdgePx: Int = DEFAULT_MAX_EDGE_PX,
    val faceMode: FaceLayerMode = FaceLayerMode.SKIP_IF_PRESENT,
    val minFaceAreaPercent: Float = DEFAULT_MIN_FACE_AREA_PERCENT,
    val matchMode: MatchGateMode = MatchGateMode.SKIP_IF_FOUND,
    val keywordFilter: String = "",
    val autoTitleFromOcr: Boolean = false,
    val redactionStyle: RedactionStyle = RedactionStyle.PIXELATE,
    val minLuma: Int = DEFAULT_MIN_LUMA,
    val maxLuma: Int = DEFAULT_MAX_LUMA,
    val minSharpness: Int = DEFAULT_MIN_SHARPNESS,
    val orientationMode: OrientationGateMode = OrientationGateMode.ANY,
) {
    companion object {
        const val DEFAULT_MAX_EDGE_PX = 1600
        const val DEFAULT_MIN_FACE_AREA_PERCENT = 4f
        const val DEFAULT_MIN_LUMA = 18
        const val DEFAULT_MAX_LUMA = 246
        const val DEFAULT_MIN_SHARPNESS = 12

        fun defaultFor(type: FrameLayerType, enabled: Boolean = true): FrameLayerConfig = FrameLayerConfig(
            id = "layer_${type.name.lowercase()}",
            type = type,
            enabled = enabled,
        )

        fun fromJsonObject(obj: JSONObject): FrameLayerConfig? {
            val typeName = obj.optString("type").takeIf { it.isNotBlank() } ?: return null
            val type = runCatching { FrameLayerType.valueOf(typeName) }.getOrNull() ?: return null
            val faceMode = obj.optString("faceMode")
                .let { runCatching { FaceLayerMode.valueOf(it) }.getOrNull() }
                ?: FaceLayerMode.SKIP_IF_PRESENT
            val matchMode = obj.optString("matchMode")
                .let { runCatching { MatchGateMode.valueOf(it) }.getOrNull() }
                ?: MatchGateMode.SKIP_IF_FOUND
            val redactionStyle = obj.optString("redactionStyle")
                .let { runCatching { RedactionStyle.valueOf(it) }.getOrNull() }
                ?: RedactionStyle.PIXELATE
            val orientationMode = obj.optString("orientationMode")
                .let { runCatching { OrientationGateMode.valueOf(it) }.getOrNull() }
                ?: OrientationGateMode.ANY

            return FrameLayerConfig(
                id = obj.optString("id").ifBlank { "layer_${type.name.lowercase()}" },
                type = type,
                enabled = obj.optBoolean("enabled", true),
                ignoreSystemBars = obj.optBoolean("ignoreSystemBars", true),
                maxEdgePx = obj.optInt("maxEdgePx", DEFAULT_MAX_EDGE_PX),
                faceMode = faceMode,
                minFaceAreaPercent = obj.optDouble("minFaceAreaPercent", DEFAULT_MIN_FACE_AREA_PERCENT.toDouble()).toFloat(),
                matchMode = matchMode,
                keywordFilter = obj.optString("keywordFilter", ""),
                autoTitleFromOcr = obj.optBoolean("autoTitleFromOcr", false),
                redactionStyle = redactionStyle,
                minLuma = obj.optInt("minLuma", DEFAULT_MIN_LUMA),
                maxLuma = obj.optInt("maxLuma", DEFAULT_MAX_LUMA),
                minSharpness = obj.optInt("minSharpness", DEFAULT_MIN_SHARPNESS),
                orientationMode = orientationMode,
            ).sanitized()
        }
    }

    fun sanitized(): FrameLayerConfig = copy(
        maxEdgePx = maxEdgePx.coerceIn(720, 2560),
        minFaceAreaPercent = minFaceAreaPercent.coerceIn(0.5f, 80f),
        minLuma = minLuma.coerceIn(0, 255),
        maxLuma = maxLuma.coerceIn(minLuma.coerceIn(0, 255), 255),
        minSharpness = minSharpness.coerceIn(0, 100),
        keywordFilter = keywordFilter.trim().take(120),
    )

    fun activeCategory(): FrameLayerCategory = when (type) {
        FrameLayerType.FACE_DETECTION -> if (faceMode == FaceLayerMode.BLUR_FACES) {
            FrameLayerCategory.TRANSFORM
        } else {
            FrameLayerCategory.GATE
        }
        FrameLayerType.QR_GATE -> if (matchMode == MatchGateMode.TAG_ONLY) {
            FrameLayerCategory.META
        } else {
            FrameLayerCategory.GATE
        }
        FrameLayerType.OCR_GATE -> if (matchMode == MatchGateMode.TAG_ONLY || keywordFilter.isBlank()) {
            FrameLayerCategory.META
        } else {
            FrameLayerCategory.GATE
        }
        else -> type.category
    }

    fun estimatedCostMs(hasPrecedingOcr: Boolean): Int = when (type) {
        FrameLayerType.PII_REDACT -> if (hasPrecedingOcr) 15 else 235
        else -> type.estimatedCostMs
    }

    fun toJsonObject(): JSONObject = JSONObject().apply {
        put("id", id)
        put("type", type.name)
        put("enabled", enabled)
        put("ignoreSystemBars", ignoreSystemBars)
        put("maxEdgePx", maxEdgePx)
        put("faceMode", faceMode.name)
        put("minFaceAreaPercent", minFaceAreaPercent.toDouble())
        put("matchMode", matchMode.name)
        put("keywordFilter", keywordFilter)
        put("autoTitleFromOcr", autoTitleFromOcr)
        put("redactionStyle", redactionStyle.name)
        put("minLuma", minLuma)
        put("maxLuma", maxLuma)
        put("minSharpness", minSharpness)
        put("orientationMode", orientationMode.name)
    }
}

data class FramePipelineConfig(
    val layers: List<FrameLayerConfig> = defaultLayers(),
    val schemaVersion: Int = SCHEMA_VERSION,
) {
    fun enabledLayers(): List<FrameLayerConfig> = layers.filter { it.enabled }

    fun estimatedTotalCostMs(): Int {
        var ocrSeen = false
        var total = 0
        for (layer in layers) {
            if (!layer.enabled) continue
            total += layer.estimatedCostMs(hasPrecedingOcr = ocrSeen)
            if (layer.type == FrameLayerType.OCR_GATE || layer.type == FrameLayerType.PII_REDACT) {
                ocrSeen = true
            }
        }
        return total
    }

    fun isEnabled(type: FrameLayerType): Boolean =
        layers.any { it.type == type && it.enabled }

    fun withLegacyFlagsSynced(
        ignoreSystemBars: Boolean,
        detectRevisits: Boolean,
        requireSettleFrame: Boolean,
        skipBlankFrames: Boolean,
        autoSpotlightDiff: Boolean,
        recursiveCropBorders: Boolean,
    ): FramePipelineConfig {
        val updated = layers.map { layer ->
            val syncedBars = layer.copy(ignoreSystemBars = ignoreSystemBars)
            when (layer.type) {
                FrameLayerType.BORDER_CROP -> syncedBars.copy(enabled = recursiveCropBorders)
                FrameLayerType.SKIP_BLANK -> syncedBars.copy(enabled = skipBlankFrames)
                FrameLayerType.SKIP_REVISIT -> syncedBars.copy(enabled = detectRevisits)
                FrameLayerType.REQUIRE_SETTLE -> syncedBars.copy(enabled = requireSettleFrame)
                FrameLayerType.AUTO_SPOTLIGHT -> syncedBars.copy(enabled = autoSpotlightDiff)
                else -> syncedBars
            }
        }.toMutableList()

        // Ensure core legacy layers exist if user toggled them back on via quick chips.
        fun ensurePresent(type: FrameLayerType, enabled: Boolean) {
            if (enabled && updated.none { it.type == type }) {
                updated.add(FrameLayerConfig.defaultFor(type, enabled = true).copy(ignoreSystemBars = ignoreSystemBars))
            }
        }
        ensurePresent(FrameLayerType.BORDER_CROP, recursiveCropBorders)
        ensurePresent(FrameLayerType.SKIP_BLANK, skipBlankFrames)
        ensurePresent(FrameLayerType.SKIP_REVISIT, detectRevisits)
        ensurePresent(FrameLayerType.REQUIRE_SETTLE, requireSettleFrame)
        ensurePresent(FrameLayerType.AUTO_SPOTLIGHT, autoSpotlightDiff)
        return copy(layers = updated)
    }

    fun toJson(): String = JSONObject().apply {
        put("schemaVersion", schemaVersion)
        val arr = JSONArray()
        layers.forEach { arr.put(it.toJsonObject()) }
        put("layers", arr)
    }.toString()

    companion object {
        const val SCHEMA_VERSION = 1

        fun defaultLayers(
            ignoreSystemBars: Boolean = true,
            detectRevisits: Boolean = true,
            requireSettleFrame: Boolean = true,
            skipBlankFrames: Boolean = true,
            autoSpotlightDiff: Boolean = false,
            recursiveCropBorders: Boolean = true,
        ): List<FrameLayerConfig> = listOf(
            FrameLayerConfig.defaultFor(FrameLayerType.BORDER_CROP, enabled = recursiveCropBorders)
                .copy(ignoreSystemBars = ignoreSystemBars),
            FrameLayerConfig.defaultFor(FrameLayerType.SKIP_BLANK, enabled = skipBlankFrames)
                .copy(ignoreSystemBars = ignoreSystemBars),
            FrameLayerConfig.defaultFor(FrameLayerType.SKIP_DUPLICATE, enabled = true)
                .copy(ignoreSystemBars = ignoreSystemBars),
            FrameLayerConfig.defaultFor(FrameLayerType.SKIP_REVISIT, enabled = detectRevisits)
                .copy(ignoreSystemBars = ignoreSystemBars),
            FrameLayerConfig.defaultFor(FrameLayerType.REQUIRE_SETTLE, enabled = requireSettleFrame)
                .copy(ignoreSystemBars = ignoreSystemBars),
            FrameLayerConfig.defaultFor(FrameLayerType.AUTO_SPOTLIGHT, enabled = autoSpotlightDiff)
                .copy(ignoreSystemBars = ignoreSystemBars),
        )

        fun fromPreset(preset: FramePipelinePreset): FramePipelineConfig = when (preset) {
            FramePipelinePreset.DEFAULT_TUTORIAL -> FramePipelineConfig(defaultLayers())
            FramePipelinePreset.NO_FACES -> FramePipelineConfig(
                listOf(
                    FrameLayerConfig.defaultFor(FrameLayerType.RESIZE_CLAMP, enabled = true).copy(maxEdgePx = 1600),
                    FrameLayerConfig.defaultFor(FrameLayerType.BORDER_CROP, enabled = true),
                    FrameLayerConfig.defaultFor(FrameLayerType.SKIP_BLANK, enabled = true),
                    FrameLayerConfig.defaultFor(FrameLayerType.SKIP_DUPLICATE, enabled = true),
                    FrameLayerConfig.defaultFor(FrameLayerType.SKIP_REVISIT, enabled = true),
                    FrameLayerConfig.defaultFor(FrameLayerType.REQUIRE_SETTLE, enabled = true),
                    FrameLayerConfig.defaultFor(FrameLayerType.FACE_DETECTION, enabled = true).copy(
                        faceMode = FaceLayerMode.SKIP_IF_PRESENT,
                        minFaceAreaPercent = 4f,
                    ),
                    FrameLayerConfig.defaultFor(FrameLayerType.AUTO_SPOTLIGHT, enabled = false),
                ),
            )
            FramePipelinePreset.PRIVACY_SAFE -> FramePipelineConfig(
                listOf(
                    FrameLayerConfig.defaultFor(FrameLayerType.BORDER_CROP, enabled = true),
                    FrameLayerConfig.defaultFor(FrameLayerType.SKIP_BLANK, enabled = true),
                    FrameLayerConfig.defaultFor(FrameLayerType.SKIP_DUPLICATE, enabled = true),
                    FrameLayerConfig.defaultFor(FrameLayerType.FACE_DETECTION, enabled = true).copy(
                        faceMode = FaceLayerMode.BLUR_FACES,
                        minFaceAreaPercent = 2f,
                    ),
                    FrameLayerConfig.defaultFor(FrameLayerType.PII_REDACT, enabled = true).copy(
                        redactionStyle = RedactionStyle.PIXELATE,
                    ),
                ),
            )
            FramePipelinePreset.FAST_RAW -> FramePipelineConfig(
                listOf(
                    FrameLayerConfig.defaultFor(FrameLayerType.RESIZE_CLAMP, enabled = true).copy(maxEdgePx = 1280),
                    FrameLayerConfig.defaultFor(FrameLayerType.SKIP_DUPLICATE, enabled = true),
                ),
            )
        }

        fun fromLegacySmartConfig(cfg: SmartCaptureConfig): FramePipelineConfig = FramePipelineConfig(
            layers = defaultLayers(
                ignoreSystemBars = cfg.ignoreSystemBars,
                detectRevisits = cfg.detectRevisits,
                requireSettleFrame = cfg.requireSettleFrame,
                skipBlankFrames = cfg.skipBlankFrames,
                autoSpotlightDiff = cfg.autoSpotlightDiff,
                recursiveCropBorders = cfg.recursiveCropBorders,
            ),
        )

        fun fromJsonOrNull(raw: String?): FramePipelineConfig? {
            if (raw.isNullOrBlank()) return null
            return runCatching {
                val root = JSONObject(raw)
                val schema = root.optInt("schemaVersion", SCHEMA_VERSION)
                val arr = root.optJSONArray("layers") ?: return null
                val parsed = mutableListOf<FrameLayerConfig>()
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    FrameLayerConfig.fromJsonObject(item)?.let(parsed::add)
                }
                if (parsed.isEmpty()) null else FramePipelineConfig(layers = parsed, schemaVersion = schema)
            }.getOrNull()
        }
    }
}

data class LayerRunMetric(
    val layerId: String,
    val type: FrameLayerType,
    val outcome: String, // PASS | SKIP | BYPASSED | PENDING
    val durationMs: Long,
)

class FrameContext(
    initialBitmap: Bitmap,
    val triggerLabel: String,
    val forceCapture: Boolean,
    val ignoreSystemBars: Boolean,
    val sessionState: FramePipelineSessionState,
) {
    var bitmap: Bitmap = initialBitmap
        private set
    private var ownsBitmap: Boolean = false

    private var cachedSignature: PerceptualSignature? = null
    private var cachedSignatureBars: Boolean = ignoreSystemBars

    var ocrCache: OcrExtractionResult? = null
    var faceBoxes: List<NormalizedRect> = emptyList()
    var autoRegion: ChangedRegion? = null
    val notes: MutableList<String> = mutableListOf()
    val tags: MutableSet<String> = linkedSetOf()
    var suggestedTitle: String? = null
    var modelPendingNotice: String? = null
    var borderCropped: Boolean = false

    fun replaceBitmap(newBitmap: Bitmap) {
        if (newBitmap === bitmap) return
        if (ownsBitmap && !bitmap.isRecycled) {
            bitmap.recycle()
        }
        bitmap = newBitmap
        ownsBitmap = true
        // Invalidate perceptual & spatial caches after pixel/geometry transforms.
        cachedSignature = null
        ocrCache = null
        faceBoxes = emptyList()
    }

    fun getOrComputeSignature(barsOverride: Boolean = ignoreSystemBars): PerceptualSignature {
        val current = cachedSignature
        if (current != null && cachedSignatureBars == barsOverride) {
            return current
        }
        val computed = PerceptualFrameHasher.computeSignature(
            bitmap = bitmap,
            ignoreSystemBars = barsOverride,
        )
        cachedSignature = computed
        cachedSignatureBars = barsOverride
        return computed
    }

    fun detachOrReleaseIntermediate() {
        if (ownsBitmap && !bitmap.isRecycled) {
            bitmap.recycle()
        }
        ownsBitmap = false
    }
}

sealed interface FrameLayerOutcome {
    data object Pass : FrameLayerOutcome
    data class PendingPass(val notice: String) : FrameLayerOutcome
    data class Skip(val reason: String, val filterType: FrameLayerType) : FrameLayerOutcome
}

fun interface FrameLayer {
    suspend fun process(config: FrameLayerConfig, ctx: FrameContext): FrameLayerOutcome
}

sealed interface FramePipelineResult {
    data class Accepted(
        val finalBitmap: Bitmap,
        val ownsBitmap: Boolean,
        val rawSignature: PerceptualSignature,
        val autoRegion: ChangedRegion?,
        val borderCropped: Boolean,
        val notes: List<String>,
        val tags: List<String>,
        val suggestedTitle: String?,
        val modelPendingNotice: String?,
        val totalDurationMs: Long,
        val metrics: List<LayerRunMetric>,
    ) : FramePipelineResult {
        fun releaseIfOwned(sourceBitmap: Bitmap) {
            if (ownsBitmap && finalBitmap !== sourceBitmap && !finalBitmap.isRecycled) {
                finalBitmap.recycle()
            }
        }
    }

    data class Skipped(
        val layerType: FrameLayerType,
        val summary: String,
        val totalDurationMs: Long,
        val metrics: List<LayerRunMetric>,
        val modelPendingNotice: String? = null,
    ) : FramePipelineResult
}
