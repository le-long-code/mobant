package com.example.data.export

import android.graphics.BitmapFactory
import com.example.capture.CutoutWebpMode
import com.example.capture.SlideLevel
import com.example.capture.SubjectCutoutMath
import com.example.capture.SubjectCutoutRecord
import com.example.capture.SubjectSegmentationEngine
import com.example.data.local.TutorialProjectEntity
import com.example.data.local.TutorialStepEntity
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONObject

data class CutoutZipEntryMeta(
    val entryPath: String,
    val stepUid: String,
    val orderIndex: Int,
    val stepTitle: String,
    val level: Int,
    val record: SubjectCutoutRecord,
)

data class CutoutZipSummary(
    val exportedCutoutCount: Int,
    val slidesWithCutouts: Int,
    val skippedNoCutoutCount: Int,
    val failedCount: Int,
)

/**
 * Streams extracted transparent WebP subject cutouts into a portable subfolder `.zip` archive
 * alongside an `index.json` (`mobant.subject_cutouts/v1`) metadata sidecar containing normalized
 * bounds, pixel crop coordinates, confidence stats, threshold used, and silhouette contour points.
 *
 * Copies already-encoded lossless WebP bytes directly when matching the requested mode, or
 * re-encodes one bitmap at a time when a lossy WebP preset is requested (recycling immediately).
 */
object TutorialCutoutZipExporter {

    const val INDEX_SCHEMA_VERSION = "mobant.subject_cutouts/v1"
    const val INDEX_ENTRY_NAME = "index.json"

    fun writeCutoutsZip(
        project: TutorialProjectEntity,
        filteredSteps: List<TutorialStepEntity>,
        options: TutorialPdfExportOptions,
        resolveFile: (String) -> File?,
        zipFile: File,
        rootFolderName: String,
        exportedAtMs: Long,
    ): CutoutZipSummary {
        val (minLvl, maxLvl) = SlideLevel.normalizeRange(options.minLevel, options.maxLevel)
        val webpMode = options.cutoutWebpMode
        val entries = mutableListOf<CutoutZipEntryMeta>()
        var slidesWithCutouts = 0
        var skippedNoCutoutCount = 0
        var failedCount = 0

        ZipOutputStream(zipFile.outputStream().buffered()).use { zos ->
            zos.putNextEntry(ZipEntry("$rootFolderName/"))
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("$rootFolderName/images/"))
            zos.closeEntry()

            filteredSteps.forEachIndexed { slideIdx, step ->
                val cutouts = SubjectCutoutMath.decodeCutoutRecords(step.subjectCutoutsJson)
                if (cutouts.isEmpty()) {
                    skippedNoCutoutCount++
                    return@forEachIndexed
                }

                var slideExportedAny = false
                cutouts.forEachIndexed { cIdx, rec ->
                    val file = runCatching { resolveFile(rec.imageRelativePath) }.getOrNull()
                    if (file == null || !file.exists() || !file.isFile) {
                        failedCount++
                        return@forEachIndexed
                    }

                    val sourceBytes = readOrReencodeWebp(file, webpMode)
                    if (sourceBytes == null || sourceBytes.isEmpty()) {
                        failedCount++
                        return@forEachIndexed
                    }

                    val slideFileBase = runCatching {
                        resolveFile(step.imageRelativePath)?.nameWithoutExtension
                    }.getOrNull().orEmpty().ifBlank { "slide_${slideIdx + 1}" }

                    val entryPath = SubjectCutoutMath.sanitizeCutoutEntryName(
                        displayNumber = slideIdx + 1,
                        subjectNumber = cIdx + 1,
                        sourceNameWithoutExtension = slideFileBase,
                    )
                    zos.putNextEntry(ZipEntry("$rootFolderName/$entryPath"))
                    zos.write(sourceBytes)
                    zos.closeEntry()

                    entries.add(
                        CutoutZipEntryMeta(
                            entryPath = entryPath,
                            stepUid = step.stepUid,
                            orderIndex = step.orderIndex,
                            stepTitle = step.stepTitle,
                            level = SlideLevel.clamp(step.level),
                            record = rec,
                        ),
                    )
                    slideExportedAny = true
                }
                if (slideExportedAny) {
                    slidesWithCutouts++
                }
            }

            val summary = CutoutZipSummary(
                exportedCutoutCount = entries.size,
                slidesWithCutouts = slidesWithCutouts,
                skippedNoCutoutCount = skippedNoCutoutCount,
                failedCount = failedCount,
            )
            val indexJson = buildIndexJson(
                tutorialTitle = project.title,
                targetAppName = project.targetAppName,
                exportedAtMs = exportedAtMs,
                minLevel = minLvl,
                maxLevel = maxLvl,
                webpMode = webpMode,
                confidenceThreshold = options.cutoutConfidenceThreshold,
                cutoutConfig = options.cutoutConfig.normalized(),
                summary = summary,
                entries = entries,
            )
            zos.putNextEntry(ZipEntry("$rootFolderName/$INDEX_ENTRY_NAME"))
            zos.write(indexJson.toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            return summary
        }
    }

    private fun readOrReencodeWebp(file: File, targetMode: CutoutWebpMode): ByteArray? {
        if (targetMode.isLossless) {
            return runCatching { file.readBytes() }.getOrNull()
        }
        val bmp = runCatching {
            BitmapFactory.decodeFile(file.absolutePath)
        }.getOrNull() ?: return runCatching { file.readBytes() }.getOrNull()
        return try {
            SubjectSegmentationEngine.encodeTransparentWebp(bmp, targetMode)
                ?: runCatching { file.readBytes() }.getOrNull()
        } finally {
            if (!bmp.isRecycled) bmp.recycle()
        }
    }

    private fun buildIndexJson(
        tutorialTitle: String,
        targetAppName: String,
        exportedAtMs: Long,
        minLevel: Int,
        maxLevel: Int,
        webpMode: CutoutWebpMode,
        confidenceThreshold: Float,
        cutoutConfig: com.example.capture.SubjectCutoutConfig,
        summary: CutoutZipSummary,
        entries: List<CutoutZipEntryMeta>,
    ): String {
        val (lo, hi) = SlideLevel.normalizeRange(minLevel, maxLevel)
        val root = JSONObject().apply {
            put("schema", INDEX_SCHEMA_VERSION)
            put("tutorialTitle", tutorialTitle)
            put("targetAppName", targetAppName)
            put("exportedAtEpochMs", exportedAtMs)
            put("levelFilterMin", lo)
            put("levelFilterMax", hi)
            put("format", "image/webp")
            put("webpMode", webpMode.name)
            put("webpQuality", webpMode.quality)
            put("losslessMaster", true)
            put("transparent", true)
            put("defaultConfidenceThreshold", confidenceThreshold.toDouble())
            put(
                "filterConfig",
                JSONObject().apply {
                    put("confidenceThreshold", cutoutConfig.confidenceThreshold.toDouble())
                    put("dropStrayEdgeSubjects", cutoutConfig.dropStrayEdgeSubjects)
                    put("edgeMarginFraction", cutoutConfig.edgeMarginFraction.toDouble())
                    put("minAreaFraction", cutoutConfig.minAreaFraction.toDouble())
                    put("pruneOcrTextOverlap", cutoutConfig.pruneOcrTextOverlap)
                    put("maxOcrOverlapFraction", cutoutConfig.maxOcrOverlapFraction.toDouble())
                    put("cropPaddingPx", cutoutConfig.cropPaddingPx)
                    put("featherRange", cutoutConfig.featherRange.toDouble())
                    put("erodeIterations", cutoutConfig.erodeIterations)
                    put("despeckle", cutoutConfig.despeckle)
                },
            )
            put("exportedCutoutCount", summary.exportedCutoutCount)
            put("slidesWithCutouts", summary.slidesWithCutouts)
            put("skippedNoCutoutCount", summary.skippedNoCutoutCount)
            put("failedCount", summary.failedCount)

            val itemsArr = JSONArray()
            entries.forEach { item ->
                val rec = item.record
                itemsArr.put(
                    JSONObject().apply {
                        put("entryPath", item.entryPath)
                        put("cutoutId", rec.id)
                        put("label", rec.label)
                        put("stepUid", item.stepUid)
                        put("orderIndex", item.orderIndex)
                        put("stepTitle", item.stepTitle)
                        put("level", item.level)
                        put("subjectIndex", rec.subjectIndex)
                        put("sourceWidth", rec.sourceWidth)
                        put("sourceHeight", rec.sourceHeight)
                        put("originalWidth", rec.originalWidth)
                        put("originalHeight", rec.originalHeight)
                        put("scaleToOriginal", rec.scaleToOriginal.toDouble())
                        put("cropPaddingPx", rec.cropPaddingPx)
                        put("areaFraction", rec.areaFraction.toDouble())
                        put("meanConfidence", rec.meanConfidence.toDouble())
                        put("peakConfidence", rec.peakConfidence.toDouble())
                        put("thresholdUsed", rec.thresholdUsed.toDouble())
                        put(
                            "cropRectPx",
                            JSONObject().apply {
                                put("left", rec.cropRectPx.left)
                                put("top", rec.cropRectPx.top)
                                put("width", rec.cropRectPx.width)
                                put("height", rec.cropRectPx.height)
                            },
                        )
                        put(
                            "normBounds",
                            JSONObject().apply {
                                put("left", rec.normBounds.left.toDouble())
                                put("top", rec.normBounds.top.toDouble())
                                put("right", rec.normBounds.right.toDouble())
                                put("bottom", rec.normBounds.bottom.toDouble())
                            },
                        )
                        val contourArr = JSONArray()
                        rec.contourPoints.forEach { pt ->
                            contourArr.put(
                                JSONObject().apply {
                                    put("x", pt.x.toDouble())
                                    put("y", pt.y.toDouble())
                                },
                            )
                        }
                        put("contourPolygon", contourArr)
                    },
                )
            }
            put("items", itemsArr)
        }
        return root.toString(2)
    }
}
