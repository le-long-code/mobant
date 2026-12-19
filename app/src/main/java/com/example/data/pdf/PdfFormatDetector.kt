package com.example.data.pdf

import com.example.data.export.TutorialRepoManifest
import com.example.ui.pdfeditor.DetectedFormatBadge

/**
 * Pluggable detector contract for inspecting standard and custom PDF format hacks
 * (custom Info dictionary keys, embedded JSON manifests, embedded ZIP assets).
 */
interface PdfFormatDetector {
    val id: String
    val displayName: String
    val isMobantBuiltIn: Boolean

    fun detect(
        infoStandard: Map<String, String>,
        infoCustom: Map<String, String>,
        embeddedFileNames: List<String>,
        manifestSchema: String?,
    ): DetectedFormatBadge?
}

object MobantTutorialV2Detector : PdfFormatDetector {
    override val id = "mobant_tutorial_v2"
    override val displayName = "MOBANT Tutorial Repo v2"
    override val isMobantBuiltIn = true

    override fun detect(
        infoStandard: Map<String, String>,
        infoCustom: Map<String, String>,
        embeddedFileNames: List<String>,
        manifestSchema: String?,
    ): DetectedFormatBadge? {
        val schema = manifestSchema ?: infoCustom[TutorialRepoManifest.INFO_KEY_SCHEMA]
        val isV2 = schema == TutorialRepoManifest.SCHEMA_VERSION_V2
        if (!isV2) return null
        return DetectedFormatBadge(
            detectorId = id,
            label = displayName,
            schemaVersion = TutorialRepoManifest.SCHEMA_VERSION_V2,
            description = "Star-topology keyframe & lossless patch-frame tutorial repo embedded inside /Names/EmbeddedFiles with pixelSha256 verification.",
            isMobantFormat = true,
            customFieldsSummary = infoCustom.filterKeys { it.startsWith("MOBANT-") },
        )
    }
}

object MobantTutorialV1Detector : PdfFormatDetector {
    override val id = "mobant_tutorial_v1"
    override val displayName = "MOBANT Tutorial Repo v1"
    override val isMobantBuiltIn = true

    override fun detect(
        infoStandard: Map<String, String>,
        infoCustom: Map<String, String>,
        embeddedFileNames: List<String>,
        manifestSchema: String?,
    ): DetectedFormatBadge? {
        val schema = manifestSchema ?: infoCustom[TutorialRepoManifest.INFO_KEY_SCHEMA]
        val hasManifestFile = embeddedFileNames.any { it.equals(TutorialRepoManifest.MANIFEST_ENTRY_NAME, true) }
        val isV1 = schema == TutorialRepoManifest.SCHEMA_VERSION ||
            (schema == null && hasManifestFile)
        if (!isV1) return null
        return DetectedFormatBadge(
            detectorId = id,
            label = displayName,
            schemaVersion = schema ?: TutorialRepoManifest.SCHEMA_VERSION,
            description = "Lossless full-image tutorial repo embedded via mobant_manifest.json and mobant_assets.zip with MOBANT-* Info header keys.",
            isMobantFormat = true,
            customFieldsSummary = infoCustom.filterKeys { it.startsWith("MOBANT-") },
        )
    }
}

object CustomEmbeddedFormatDetector : PdfFormatDetector {
    override val id = "custom_embedded_format"
    override val displayName = "Custom PDF Extension"
    override val isMobantBuiltIn = false

    override fun detect(
        infoStandard: Map<String, String>,
        infoCustom: Map<String, String>,
        embeddedFileNames: List<String>,
        manifestSchema: String?,
    ): DetectedFormatBadge? {
        val nonMobantCustomKeys = infoCustom.filterKeys { !it.startsWith("MOBANT-") }
        val customJsonFiles = embeddedFileNames.filter {
            it.endsWith(".json", ignoreCase = true) &&
                !it.equals(TutorialRepoManifest.MANIFEST_ENTRY_NAME, true)
        }
        if (nonMobantCustomKeys.isEmpty() && customJsonFiles.isEmpty()) return null
        return DetectedFormatBadge(
            detectorId = id,
            label = displayName,
            schemaVersion = "Custom (${nonMobantCustomKeys.size} keys, ${customJsonFiles.size} JSON)",
            description = "Detected non-standard Info dictionary keys or embedded JSON payload(s) outside the core MOBANT tutorial schema.",
            isMobantFormat = false,
            customFieldsSummary = nonMobantCustomKeys +
                customJsonFiles.associate { "Embedded JSON" to it },
        )
    }
}

object StandardPdfFallbackDetector : PdfFormatDetector {
    override val id = "standard_pdf"
    override val displayName = "Standard PDF"
    override val isMobantBuiltIn = false

    override fun detect(
        infoStandard: Map<String, String>,
        infoCustom: Map<String, String>,
        embeddedFileNames: List<String>,
        manifestSchema: String?,
    ): DetectedFormatBadge = DetectedFormatBadge(
        detectorId = id,
        label = displayName,
        schemaVersion = "ISO 32000",
        description = "Standard portable document with no custom MOBANT tutorial manifest detected.",
        isMobantFormat = false,
        customFieldsSummary = emptyMap(),
    )
}

object PdfFormatDetectorRegistry {
    private val detectors = mutableListOf<PdfFormatDetector>(
        MobantTutorialV2Detector,
        MobantTutorialV1Detector,
        CustomEmbeddedFormatDetector,
    )

    fun registeredDetectors(): List<PdfFormatDetector> = detectors.toList() + StandardPdfFallbackDetector

    fun register(detector: PdfFormatDetector) {
        if (detectors.none { it.id == detector.id }) {
            detectors.add(detector)
        }
    }

    fun detectAll(
        infoStandard: Map<String, String>,
        infoCustom: Map<String, String>,
        embeddedFileNames: List<String>,
        manifestSchema: String? = null,
    ): List<DetectedFormatBadge> {
        val matches = detectors.mapNotNull {
            it.detect(infoStandard, infoCustom, embeddedFileNames, manifestSchema)
        }
        return if (matches.isNotEmpty()) {
            matches
        } else {
            listOf(
                StandardPdfFallbackDetector.detect(
                    infoStandard,
                    infoCustom,
                    embeddedFileNames,
                    manifestSchema,
                ),
            )
        }
    }
}
