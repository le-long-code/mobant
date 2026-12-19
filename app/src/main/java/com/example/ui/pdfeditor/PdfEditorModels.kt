package com.example.ui.pdfeditor

import com.example.capture.RedactionStyle
import com.example.capture.SensitiveKind
import com.example.data.local.PdfEditRecipeEntity
import com.example.data.local.WorkspaceArtifactEntity
import java.util.UUID
import org.json.JSONArray
import org.json.JSONObject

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

// --- Pure Kotlin Operations (JVM-testable) ---

object PdfPageOps {
    const val MAX_UNDO_DEPTH = 40

    fun pushUndo(stack: List<PdfDraftRecipe>, snapshot: PdfDraftRecipe): List<PdfDraftRecipe> {
        val next = stack + snapshot
        return if (next.size > MAX_UNDO_DEPTH) next.drop(next.size - MAX_UNDO_DEPTH) else next
    }

    fun movePage(pages: List<PdfPageEntry>, fromIndex: Int, toIndex: Int): List<PdfPageEntry> {
        if (fromIndex !in pages.indices || toIndex !in pages.indices || fromIndex == toIndex) return pages
        val mutable = pages.toMutableList()
        val item = mutable.removeAt(fromIndex)
        mutable.add(toIndex, item)
        return mutable
    }

    fun rotatePage(pages: List<PdfPageEntry>, index: Int, deltaTurns: Int = 1): List<PdfPageEntry> {
        if (index !in pages.indices) return pages
        return pages.mapIndexed { i, entry ->
            if (i == index) {
                val turns = ((entry.rotationQuarterTurns + deltaTurns) % 4 + 4) % 4
                entry.copy(rotationQuarterTurns = turns)
            } else entry
        }
    }

    fun duplicatePage(pages: List<PdfPageEntry>, index: Int): List<PdfPageEntry> {
        if (index !in pages.indices) return pages
        val target = pages[index]
        val copy = target.copy(
            pageUid = UUID.randomUUID().toString(),
            annotations = target.annotations.map { it.copy(id = UUID.randomUUID().toString()) },
            redactions = target.redactions.map { it.copy(id = UUID.randomUUID().toString()) },
        )
        return pages.toMutableList().apply { add(index + 1, copy) }
    }

    fun deletePage(pages: List<PdfPageEntry>, index: Int): List<PdfPageEntry> {
        if (pages.size <= 1 || index !in pages.indices) return pages
        return pages.toMutableList().apply { removeAt(index) }
    }

    fun insertBlankPage(pages: List<PdfPageEntry>, afterIndex: Int): List<PdfPageEntry> {
        val blank = PdfPageEntry(
            sourceId = "blank",
            sourcePageIndex = -1,
            isBlankPage = true,
        )
        val insertAt = (afterIndex + 1).coerceIn(0, pages.size)
        return pages.toMutableList().apply { add(insertAt, blank) }
    }

    /**
     * Maps a normalized point from displayed (rotated) view coordinates [0..1]
     * back to canonical unrotated source page coordinates [0..1].
     */
    fun displayToUnrotated(point: PdfNormPoint, quarterTurnsClockwise: Int): PdfNormPoint {
        val x = point.x.coerceIn(0f, 1f)
        val y = point.y.coerceIn(0f, 1f)
        return when (((quarterTurnsClockwise % 4) + 4) % 4) {
            1 -> PdfNormPoint(y, 1f - x)
            2 -> PdfNormPoint(1f - x, 1f - y)
            3 -> PdfNormPoint(1f - y, x)
            else -> PdfNormPoint(x, y)
        }
    }

    /**
     * Maps a normalized point from canonical unrotated source page coordinates [0..1]
     * forward into displayed (rotated) view coordinates [0..1].
     */
    fun unrotatedToDisplay(point: PdfNormPoint, quarterTurnsClockwise: Int): PdfNormPoint {
        val x = point.x.coerceIn(0f, 1f)
        val y = point.y.coerceIn(0f, 1f)
        return when (((quarterTurnsClockwise % 4) + 4) % 4) {
            1 -> PdfNormPoint(1f - y, x)
            2 -> PdfNormPoint(1f - x, 1f - y)
            3 -> PdfNormPoint(y, 1f - x)
            else -> PdfNormPoint(x, y)
        }
    }

    fun displayRectToUnrotated(rect: PdfNormRect, quarterTurnsClockwise: Int): PdfNormRect {
        val p1 = displayToUnrotated(PdfNormPoint(rect.left, rect.top), quarterTurnsClockwise)
        val p2 = displayToUnrotated(PdfNormPoint(rect.right, rect.bottom), quarterTurnsClockwise)
        return PdfNormRect(p1.x, p1.y, p2.x, p2.y).normalized()
    }

    fun unrotatedRectToDisplay(rect: PdfNormRect, quarterTurnsClockwise: Int): PdfNormRect {
        val p1 = unrotatedToDisplay(PdfNormPoint(rect.left, rect.top), quarterTurnsClockwise)
        val p2 = unrotatedToDisplay(PdfNormPoint(rect.right, rect.bottom), quarterTurnsClockwise)
        return PdfNormRect(p1.x, p1.y, p2.x, p2.y).normalized()
    }
}

object PdfRecipeCodec {
    fun encode(recipe: PdfDraftRecipe): String {
        val root = JSONObject()
        root.put("schemaVersion", recipe.schemaVersion)
        root.put("primarySourceKey", recipe.primarySourceKey)
        root.put("displayName", recipe.displayName)
        root.put("updatedAtEpochMs", recipe.updatedAtEpochMs)

        val sourcesArr = JSONArray()
        recipe.sources.forEach { src ->
            sourcesArr.put(
                JSONObject()
                    .put("sourceId", src.sourceId)
                    .put("origin", src.origin.name)
                    .put("location", src.location)
                    .put("displayName", src.displayName)
                    .put("pageCount", src.pageCount)
                    .put("sizeBytes", src.sizeBytes)
                    .put("hasManifest", src.hasManifest),
            )
        }
        root.put("sources", sourcesArr)

        val pagesArr = JSONArray()
        recipe.pages.forEach { p ->
            val pObj = JSONObject()
                .put("pageUid", p.pageUid)
                .put("sourceId", p.sourceId)
                .put("sourcePageIndex", p.sourcePageIndex)
                .put("isBlankPage", p.isBlankPage)
                .put("insertedImagePath", p.insertedImagePath ?: JSONObject.NULL)
                .put("rotationQuarterTurns", p.rotationQuarterTurns)

            val annArr = JSONArray()
            p.annotations.forEach { ann ->
                val pts = JSONArray()
                ann.points.forEach { pt ->
                    pts.put(JSONObject().put("x", pt.x.toDouble()).put("y", pt.y.toDouble()))
                }
                annArr.put(
                    JSONObject()
                        .put("id", ann.id)
                        .put("tool", ann.tool.name)
                        .put("colorArgb", ann.colorArgb)
                        .put("strokeWidthFraction", ann.strokeWidthFraction.toDouble())
                        .put("text", ann.text)
                        .put("textSizeFraction", ann.textSizeFraction.toDouble())
                        .put("points", pts),
                )
            }
            pObj.put("annotations", annArr)

            val redArr = JSONArray()
            p.redactions.forEach { r ->
                redArr.put(
                    JSONObject()
                        .put("id", r.id)
                        .put("left", r.rect.left.toDouble())
                        .put("top", r.rect.top.toDouble())
                        .put("right", r.rect.right.toDouble())
                        .put("bottom", r.rect.bottom.toDouble())
                        .put("style", r.style.name)
                        .put("origin", r.origin.name)
                        .put("sensitiveKind", r.sensitiveKind?.name ?: JSONObject.NULL)
                        .put("previewLabel", r.previewLabel),
                )
            }
            pObj.put("redactions", redArr)
            pagesArr.put(pObj)
        }
        root.put("pages", pagesArr)
        return root.toString()
    }

    fun decode(json: String): PdfDraftRecipe? = runCatching {
        val root = JSONObject(json)
        val sources = mutableListOf<PdfSourceRef>()
        val sourcesArr = root.optJSONArray("sources") ?: JSONArray()
        for (i in 0 until sourcesArr.length()) {
            val o = sourcesArr.getJSONObject(i)
            sources.add(
                PdfSourceRef(
                    sourceId = o.getString("sourceId"),
                    origin = PdfSourceOrigin.entries.firstOrNull { it.name == o.optString("origin") }
                        ?: PdfSourceOrigin.WORKSPACE,
                    location = o.getString("location"),
                    displayName = o.getString("displayName"),
                    pageCount = o.optInt("pageCount", 0),
                    sizeBytes = o.optLong("sizeBytes", 0L),
                    hasManifest = o.optBoolean("hasManifest", false),
                ),
            )
        }

        val pages = mutableListOf<PdfPageEntry>()
        val pagesArr = root.optJSONArray("pages") ?: JSONArray()
        for (i in 0 until pagesArr.length()) {
            val o = pagesArr.getJSONObject(i)
            val anns = mutableListOf<PdfAnnotation>()
            val annArr = o.optJSONArray("annotations") ?: JSONArray()
            for (j in 0 until annArr.length()) {
                val ao = annArr.getJSONObject(j)
                val pts = mutableListOf<PdfNormPoint>()
                val ptsArr = ao.optJSONArray("points") ?: JSONArray()
                for (k in 0 until ptsArr.length()) {
                    val po = ptsArr.getJSONObject(k)
                    pts.add(PdfNormPoint(po.getDouble("x").toFloat(), po.getDouble("y").toFloat()))
                }
                val tool = PdfMarkupTool.entries.firstOrNull { it.name == ao.optString("tool") }
                    ?: PdfMarkupTool.PEN
                anns.add(
                    PdfAnnotation(
                        id = ao.optString("id", UUID.randomUUID().toString()),
                        tool = tool,
                        colorArgb = ao.optInt("colorArgb", 0xFFEF5350.toInt()),
                        strokeWidthFraction = ao.optDouble("strokeWidthFraction", 0.008).toFloat(),
                        points = pts,
                        text = ao.optString("text", ""),
                        textSizeFraction = ao.optDouble("textSizeFraction", 0.032).toFloat(),
                    ),
                )
            }
            val reds = mutableListOf<PdfRedactionBox>()
            val redArr = o.optJSONArray("redactions") ?: JSONArray()
            for (j in 0 until redArr.length()) {
                val ro = redArr.getJSONObject(j)
                val style = RedactionStyle.entries.firstOrNull { it.name == ro.optString("style") }
                    ?: RedactionStyle.SOLID_BAR
                val origin = PdfRedactionOrigin.entries.firstOrNull { it.name == ro.optString("origin") }
                    ?: PdfRedactionOrigin.MANUAL
                val kindRaw = if (ro.isNull("sensitiveKind")) null else ro.optString("sensitiveKind")
                val kind = SensitiveKind.entries.firstOrNull { it.name == kindRaw }
                reds.add(
                    PdfRedactionBox(
                        id = ro.optString("id", UUID.randomUUID().toString()),
                        rect = PdfNormRect(
                            left = ro.getDouble("left").toFloat(),
                            top = ro.getDouble("top").toFloat(),
                            right = ro.getDouble("right").toFloat(),
                            bottom = ro.getDouble("bottom").toFloat(),
                        ).normalized(),
                        style = style,
                        origin = origin,
                        sensitiveKind = kind,
                        previewLabel = ro.optString("previewLabel", ""),
                    ),
                )
            }
            val insertedPath = if (o.isNull("insertedImagePath")) null else o.optString("insertedImagePath")
            pages.add(
                PdfPageEntry(
                    pageUid = o.optString("pageUid", UUID.randomUUID().toString()),
                    sourceId = o.getString("sourceId"),
                    sourcePageIndex = o.optInt("sourcePageIndex", 0),
                    isBlankPage = o.optBoolean("isBlankPage", false),
                    insertedImagePath = insertedPath,
                    rotationQuarterTurns = o.optInt("rotationQuarterTurns", 0),
                    annotations = anns,
                    redactions = reds,
                ),
            )
        }

        PdfDraftRecipe(
            schemaVersion = root.optInt("schemaVersion", 1),
            primarySourceKey = root.getString("primarySourceKey"),
            displayName = root.getString("displayName"),
            sources = sources,
            pages = pages,
            updatedAtEpochMs = root.optLong("updatedAtEpochMs", System.currentTimeMillis()),
        )
    }.getOrNull()
}
