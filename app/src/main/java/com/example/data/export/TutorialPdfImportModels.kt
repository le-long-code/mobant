package com.example.data.export

import com.example.data.local.TutorialProjectEntity
import java.util.UUID

enum class PdfExtractionMode(val label: String, val description: String) {
    SMART_HYBRID(
        label = "Smart Hybrid",
        description = "Extracts real vector text & clean images when present; falls back to rendered page + OCR for scans",
    ),
    RENDER_AND_OCR(
        label = "Rendered Pages + OCR",
        description = "Renders every page as a faithful slide image and extracts text via offline ML Kit OCR",
    ),
    EMBEDDED_ONLY(
        label = "Embedded Text & Images",
        description = "Extracts raw embedded figures and vector text only (skips OCR fallback)",
    ),
}

enum class PdfImportConflictResolution(val label: String, val description: String) {
    REPLACE(
        label = "Replace in Place",
        description = "Sync the matching tutorial to match this PDF snapshot exactly",
    ),
    MERGE(
        label = "Merge Changes",
        description = "Update matching steps, add new ones, and keep local-only steps",
    ),
    NEW_COPY(
        label = "Save as New Copy",
        description = "Import as a separate tutorial with a fresh UID",
    ),
}

data class PdfPreviewItem(
    val id: String = UUID.randomUUID().toString(),
    val pageNumber: Int,
    val stepUid: String = UUID.randomUUID().toString(),
    val title: String,
    val instruction: String,
    val ocrText: String = "",
    val ocrStatus: String = "",
    val usedOcrFallback: Boolean = false,
    val extractedFromEmbeddedImage: Boolean = false,
    val isIncluded: Boolean = true,
    val selectedForImport: Boolean = true,
    val focusX: Float? = null,
    val focusY: Float? = null,
    val focusWidth: Float? = null,
    val focusHeight: Float? = null,
    val level: Int = 0,
    val outlineLevel: Int = 0,
    val isDivider: Boolean = false,
    val spatialDx: Int = 0,
    val spatialDy: Int = 0,
    val spatialDz: Int = 0,
    val assetFilePath: String,
    val assetMimeType: String = "image/png",
    val assetSha256: String = "",
)

data class PdfImportInspection(
    val sourceDisplayName: String,
    val sourcePdfFilePath: String,
    val sourceRelativePath: String? = null,
    val sourceUriString: String? = null,
    val tempWorkDirPath: String,
    val isMobantRepoPdf: Boolean,
    val manifest: TutorialRepoManifest? = null,
    val pageCount: Int,
    val extractionMode: PdfExtractionMode,
    val items: List<PdfPreviewItem>,
    val matchedLocalProject: TutorialProjectEntity? = null,
    val conflictDiff: TutorialManifestDiff? = null,
    val suggestedTitle: String,
    val suggestedTargetApp: String,
    val warningMessage: String? = null,
)
