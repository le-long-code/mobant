package com.example.ui.pdfeditor

import com.example.capture.RedactionStyle
import com.example.capture.SensitiveKind
import com.example.data.local.PdfEditRecipeEntity
import com.example.data.local.WorkspaceArtifactEntity
import java.util.UUID

enum class PdfWorkspaceMode(val label: String) {
    EDIT("Edit"),
    INSPECT("Inspect"),
    FORMAT_LAB("Format Lab"),
}

enum class PdfEditToolTab(val label: String) {
    PAGES("Pages"),
    ANNOTATE("Annotate"),
    REDACT("Redact"),
    EXPORT("Export"),
}

enum class PdfMarkupTool(val label: String) {
    PAN("Pan"),
    PEN("Pen"),
    HIGHLIGHTER("Highlight"),
    ARROW("Arrow"),
    RECT("Rect"),
    OVAL("Oval"),
    TEXT("Text"),
    REDACT("Redact"),
}

enum class PdfSourceOrigin {
    WORKSPACE,
    SAF,
    LOCAL_FILE,
}

enum class PdfRedactionOrigin {
    MANUAL,
    OCR_AUTO,
}

enum class PdfExportFlattenMode(val label: String, val description: String) {
    HYBRID_REDACT(
        label = "Smart Hybrid",
        description = "Rasterize only redacted pages; keep clean pages lossless vector",
    ),
    FULL_FLATTEN(
        label = "Flatten All",
        description = "Rasterize every page for uniform appearance and zero inherited text",
    ),
}

enum class PdfInspectSection(val label: String) {
    OVERVIEW("Overview"),
    EMBEDDED("Embedded Files"),
    PAGES("Page Anatomy"),
    COS_TREE("COS Tree"),
    DIFF("Compare PDF"),
}

enum class PatchVisualMode(val label: String) {
    RECONSTRUCTED("Final Step"),
    BASE_KEYFRAME("Keyframe"),
    BBOX_OVERLAY("Dirty-Rect"),
    ALPHA_MASK("Alpha Mask"),
}

enum class IntegrityStatus(val label: String) {
    PASS("PASS"),
    WARN("WARN"),
    MISMATCH("MISMATCH"),
    MISSING("MISSING"),
}

enum class PrivacySeverity {
    INFO,
    WARN,
    HIGH,
}

data class PdfNormPoint(
    val x: Float,
    val y: Float,
)

data class PdfNormRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width: Float get() = (right - left).coerceAtLeast(0.001f)
    val height: Float get() = (bottom - top).coerceAtLeast(0.001f)

    fun normalized(): PdfNormRect {
        val l = minOf(left, right).coerceIn(0f, 1f)
        val r = maxOf(left, right).coerceIn(0f, 1f)
        val t = minOf(top, bottom).coerceIn(0f, 1f)
        val b = maxOf(top, bottom).coerceIn(0f, 1f)
        return PdfNormRect(l, t, r, b)
    }
}

data class PdfSourceRef(
    val sourceId: String,
    val origin: PdfSourceOrigin,
    val location: String,
    val displayName: String,
    val pageCount: Int,
    val sizeBytes: Long = 0L,
    val hasManifest: Boolean = false,
)

data class PdfAnnotation(
    val id: String = UUID.randomUUID().toString(),
    val tool: PdfMarkupTool,
    val colorArgb: Int,
    val strokeWidthFraction: Float = 0.008f,
    val points: List<PdfNormPoint> = emptyList(),
    val text: String = "",
    val textSizeFraction: Float = 0.032f,
)

data class PdfRedactionBox(
    val id: String = UUID.randomUUID().toString(),
    val rect: PdfNormRect,
    val style: RedactionStyle = RedactionStyle.SOLID_BAR,
    val origin: PdfRedactionOrigin = PdfRedactionOrigin.MANUAL,
    val sensitiveKind: SensitiveKind? = null,
    val previewLabel: String = "",
)

data class PdfPageEntry(
    val pageUid: String = UUID.randomUUID().toString(),
    val sourceId: String,
    val sourcePageIndex: Int,
    val isBlankPage: Boolean = false,
    val insertedImagePath: String? = null,
    val rotationQuarterTurns: Int = 0, // added rotation in 90 deg steps (0..3)
    val annotations: List<PdfAnnotation> = emptyList(),
    val redactions: List<PdfRedactionBox> = emptyList(),
) {
    val hasRedactions: Boolean get() = redactions.isNotEmpty()
    val hasAnnotations: Boolean get() = annotations.isNotEmpty()
}

data class PdfDraftRecipe(
    val schemaVersion: Int = 1,
    val primarySourceKey: String,
    val displayName: String,
    val sources: List<PdfSourceRef>,
    val pages: List<PdfPageEntry>,
    val updatedAtEpochMs: Long = System.currentTimeMillis(),
) {
    val totalRedactionCount: Int get() = pages.sumOf { it.redactions.size }
    val totalAnnotationCount: Int get() = pages.sumOf { it.annotations.size }
    val hasAnyRedaction: Boolean get() = totalRedactionCount > 0
}

data class PdfExportOptions(
    val outputName: String = "",
    val flattenMode: PdfExportFlattenMode = PdfExportFlattenMode.HYBRID_REDACT,
    val redactDpi: Int = 180,
    val addPageNumbers: Boolean = false,
    val stripMetadataOnRedact: Boolean = true,
    val saveToExternalSaf: Boolean = false,
)

data class OcrCandidateRedaction(
    val id: String = UUID.randomUUID().toString(),
    val pageIndex: Int,
    val rect: PdfNormRect,
    val kind: SensitiveKind,
    val matchedText: String,
    val selected: Boolean = true,
)

// --- Inspection Models ---

data class PdfPageBoxInfo(
    val label: String,
    val left: Float,
    val bottom: Float,
    val right: Float,
    val top: Float,
) {
    val widthPt: Float get() = (right - left).coerceAtLeast(0f)
    val heightPt: Float get() = (top - bottom).coerceAtLeast(0f)
    val widthMm: Float get() = widthPt * 25.4f / 72f
    val heightMm: Float get() = heightPt * 25.4f / 72f
}

data class PdfImageXObjectInfo(
    val name: String,
    val widthPx: Int,
    val heightPx: Int,
    val colorSpace: String,
    val bitsPerComponent: Int,
    val filters: String,
    val estimatedBytes: Long,
)

data class PdfFontInfo(
    val name: String,
    val subType: String,
    val isEmbedded: Boolean,
    val isSubset: Boolean,
)

data class PdfPageAnatomy(
    val pageIndex: Int,
    val rotationDeg: Int,
    val mediaBox: PdfPageBoxInfo,
    val cropBox: PdfPageBoxInfo?,
    val bleedBox: PdfPageBoxInfo?,
    val trimBox: PdfPageBoxInfo?,
    val artBox: PdfPageBoxInfo?,
    val images: List<PdfImageXObjectInfo>,
    val fonts: List<PdfFontInfo>,
    val formXObjectCount: Int,
    val annotationCount: Int,
    val annotationSubtypes: List<String>,
    val contentStreamBytes: Long,
    val contentStreamSnippet: String,
    val extractedText: String,
    val hasDarkFillOperators: Boolean,
)

data class ZipEntryInfo(
    val name: String,
    val compressedBytes: Long,
    val uncompressedBytes: Long,
    val sha256: String,
    val isImage: Boolean,
)

data class PdfEmbeddedFileInfo(
    val name: String,
    val mimeType: String,
    val compressedBytes: Long,
    val uncompressedBytes: Long,
    val sha256: String,
    val textPreview: String? = null,
    val zipEntries: List<ZipEntryInfo> = emptyList(),
)

data class PdfCosNode(
    val path: String,
    val key: String,
    val typeLabel: String,
    val summary: String,
    val objectRef: String = "",
    val streamBytes: Long? = null,
    val streamPreview: String? = null,
    val children: List<PdfCosNode> = emptyList(),
    val isTruncatedCycle: Boolean = false,
)

data class PrivacyFinding(
    val code: String,
    val title: String,
    val detail: String,
    val severity: PrivacySeverity,
)

data class ByteBreakdownBucket(
    val label: String,
    val bytes: Long,
)

data class PdfInspectionReport(
    val fileName: String,
    val fileSizeBytes: Long,
    val pdfVersion: String,
    val pageCount: Int,
    val isEncrypted: Boolean,
    val permissionSummary: String,
    val eofMarkerCount: Int,
    val hasIncrementalUpdates: Boolean,
    val infoStandard: Map<String, String>,
    val infoCustom: Map<String, String>,
    val xmpMetadataXml: String?,
    val embeddedFiles: List<PdfEmbeddedFileInfo>,
    val pages: List<PdfPageAnatomy>,
    val byteBreakdown: List<ByteBreakdownBucket>,
    val privacyFindings: List<PrivacyFinding>,
    val cosRoot: PdfCosNode?,
    val detectedFormatIds: List<String>,
    val inspectedAtEpochMs: Long = System.currentTimeMillis(),
)

// --- Format Lab Models ---

data class DetectedFormatBadge(
    val detectorId: String,
    val label: String,
    val schemaVersion: String,
    val description: String,
    val isMobantFormat: Boolean,
    val customFieldsSummary: Map<String, String> = emptyMap(),
)

data class XRayLayerInfo(
    val layerNumber: Int,
    val title: String,
    val subtitle: String,
    val pdfLocation: String,
    val byteEstimate: Long,
    val keyDetails: List<Pair<String, String>>,
    val sampleSnippet: String,
    val isPresent: Boolean,
)

data class IntegrityCheckItem(
    val label: String,
    val expected: String,
    val actual: String,
    val status: IntegrityStatus,
    val note: String = "",
)

data class StepPatchAudit(
    val stepUid: String,
    val orderIndex: Int,
    val stepTitle: String,
    val assetEntryName: String,
    val encoding: String,
    val baseStepUid: String?,
    val patchX: Int?,
    val patchY: Int?,
    val patchW: Int?,
    val patchH: Int?,
    val pixelWidth: Int?,
    val pixelHeight: Int?,
    val storedBytes: Long,
    val uncompressedBytes: Long,
    val assetSha256Status: IntegrityStatus,
    val assetSha256Actual: String,
    val pixelSha256Status: IntegrityStatus,
    val pixelSha256Actual: String,
    val fallbackHint: String,
    val isKeyframe: Boolean,
)

data class FormatAuditResult(
    val detectedFormats: List<DetectedFormatBadge>,
    val layers: List<XRayLayerInfo>,
    val checks: List<IntegrityCheckItem>,
    val manifestJsonPretty: String?,
    val schemaVersion: String?,
    val repoAssetEncoding: String?,
    val keyframeInterval: Int,
    val totalEmbeddedAssetBytes: Long,
    val keyframeCount: Int,
    val patchCount: Int,
    val stepAudits: List<StepPatchAudit>,
    val checksumsVerified: Boolean,
)

data class PdfDiffResult(
    val leftName: String,
    val rightName: String,
    val leftSizeBytes: Long,
    val rightSizeBytes: Long,
    val leftPages: Int,
    val rightPages: Int,
    val leftFormat: String,
    val rightFormat: String,
    val infoDiffs: List<Triple<String, String, String>>, // key, left, right
    val embeddedDiffs: List<Triple<String, String, String>>,
    val manifestDiffSummary: String?,
    val addedSteps: Int = 0,
    val modifiedSteps: Int = 0,
    val removedSteps: Int = 0,
    val unchangedSteps: Int = 0,
    val byteDelta: Long = rightSizeBytes - leftSizeBytes,
)

data class PdfEditorUiState(
    val workspaceMode: PdfWorkspaceMode = PdfWorkspaceMode.EDIT,
    val activeEditTab: PdfEditToolTab = PdfEditToolTab.PAGES,
    val activeInspectSection: PdfInspectSection = PdfInspectSection.OVERVIEW,
    val activeMarkupTool: PdfMarkupTool = PdfMarkupTool.PAN,
    val activeMarkupColorArgb: Int = 0xFFEF5350.toInt(),
    val activeStrokeWidthFraction: Float = 0.008f,
    val draft: PdfDraftRecipe? = null,
    val undoStack: List<PdfDraftRecipe> = emptyList(),
    val redoStack: List<PdfDraftRecipe> = emptyList(),
    val selectedPageIndex: Int = 0,
    val multiSelectedPageUids: Set<String> = emptySet(),
    val zoomScale: Float = 1f,
    val exportOptions: PdfExportOptions = PdfExportOptions(),
    val savedRecipes: List<PdfEditRecipeEntity> = emptyList(),
    val workspacePdfArtifacts: List<WorkspaceArtifactEntity> = emptyList(),
    val isLoading: Boolean = false,
    val statusText: String = "",
    val exportProgress: Float? = null,
    val errorMessage: String? = null,
    val ocrCandidates: List<OcrCandidateRedaction> = emptyList(),
    val isScanningOcr: Boolean = false,
    val isInspecting: Boolean = false,
    val inspectionReport: PdfInspectionReport? = null,
    val isAuditingFormat: Boolean = false,
    val formatAudit: FormatAuditResult? = null,
    val selectedXRayLayer: Int = 0,
    val selectedPatchStepUid: String? = null,
    val patchVisualMode: PatchVisualMode = PatchVisualMode.ALPHA_MASK,
    val isDiffing: Boolean = false,
    val diffResult: PdfDiffResult? = null,
    val manifestWarningDismissed: Boolean = false,
    val showDiscardDialog: Boolean = false,
    val isDirty: Boolean = false,
    val cacheBustToken: Long = 0L,
) {
    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()
    val selectedPage: PdfPageEntry?
        get() = draft?.pages?.getOrNull(selectedPageIndex)
}

fun isPdfFile(mimeType: String, name: String): Boolean {
    val m = mimeType.lowercase()
    if (m == "application/pdf") return true
    return name.lowercase().endsWith(".pdf")
}
