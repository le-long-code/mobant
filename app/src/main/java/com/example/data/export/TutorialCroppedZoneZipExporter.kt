package com.example.data.export

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import com.example.capture.FreeZoneCropMath
import com.example.capture.PixelCropRect
import com.example.capture.SlideLevel
import com.example.data.local.TutorialProjectEntity
import com.example.data.local.TutorialStepEntity
import com.example.ui.tutorials.NormalizedFocusRect
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONObject

data class CroppedZoneExportEntry(
    val entryPath: String,
    val stepUid: String,
    val orderIndex: Int,
    val stepTitle: String,
    val level: Int,
    val safeZoneStatus: String,
    val cropped: Boolean,
    val sourceWidth: Int,
    val sourceHeight: Int,
    val cropRectPx: PixelCropRect,
    val cropRectNormalized: NormalizedFocusRect,
    val zoneIndex: Int = 1,
    val totalZonesForStep: Int = 1,
)

data class CroppedZoneZipSummary(
    val exportedCount: Int,
    val croppedCount: Int,
    val fallbackFullImageCount: Int,
    val skippedNoZoneCount: Int,
    val failedCropCount: Int,
)

/**
 * Streams filtered tutorial slide images cropped to their saved text-free safe-zone
 * rectangle into a standalone subfolder `.zip` archive with an `index.json` metadata sidecar.
 *
 * Processes one bitmap at a time and recycles decoded/cropped bitmaps in `finally` blocks
 * to keep peak memory low on large decks.
 */
object TutorialCroppedZoneZipExporter {

    const val INDEX_SCHEMA_VERSION = "mobant.cropped_zones/v1"
    const val INDEX_ENTRY_NAME = "index.json"

    fun writeCroppedZonesZip(
        project: TutorialProjectEntity,
        filteredSteps: List<TutorialStepEntity>,
        options: TutorialPdfExportOptions,
        resolveFile: (String) -> File?,
        zipFile: File,
        rootFolderName: String,
        exportedAtMs: Long,
    ): CroppedZoneZipSummary {
        val (minLvl, maxLvl) = SlideLevel.normalizeRange(options.minLevel, options.maxLevel)
        val format = options.cropImageFormat
        val compressFormat = when (format) {
            CropImageFormat.PNG -> Bitmap.CompressFormat.PNG
            CropImageFormat.JPEG -> Bitmap.CompressFormat.JPEG
        }

        val entries = mutableListOf<CroppedZoneExportEntry>()
        var croppedCount = 0
        var fallbackCount = 0
        var skippedNoZoneCount = 0
        var failedCount = 0

        ZipOutputStream(zipFile.outputStream().buffered()).use { zos ->
            // Explicit top-level folder so all archive extractors unpack cleanly into a subfolder.
            zos.putNextEntry(ZipEntry("$rootFolderName/"))
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("$rootFolderName/images/"))
            zos.closeEntry()

            filteredSteps.forEachIndexed { idx, step ->
                val allZones = NormalizedFocusRect.allSafeZonesFromStep(step)
                if (allZones.isEmpty() && !options.includeUnzonedFallback) {
                    skippedNoZoneCount++
                    return@forEachIndexed
                }

                val sourceFile = runCatching { resolveFile(step.imageRelativePath) }.getOrNull()
                if (sourceFile == null || !sourceFile.exists() || !sourceFile.isFile) {
                    failedCount++
                    return@forEachIndexed
                }

                val sourceBitmap = decodeOrientedBitmap(sourceFile)
                if (sourceBitmap == null) {
                    failedCount++
                    return@forEachIndexed
                }

                try {
                    val srcW = sourceBitmap.width
                    val srcH = sourceBitmap.height

                    if (allZones.isNotEmpty()) {
                        allZones.forEachIndexed { zIdx, zoneRect ->
                            val pixelCrop = FreeZoneCropMath.computeSafePixelCropRect(
                                normX = zoneRect.x,
                                normY = zoneRect.y,
                                normWidth = zoneRect.width,
                                normHeight = zoneRect.height,
                                bitmapWidth = srcW,
                                bitmapHeight = srcH,
                            )
                            if (pixelCrop == null) {
                                failedCount++
                                return@forEachIndexed
                            }

                            var cropBitmap: Bitmap? = null
                            try {
                                cropBitmap = Bitmap.createBitmap(
                                    sourceBitmap,
                                    pixelCrop.left,
                                    pixelCrop.top,
                                    pixelCrop.width,
                                    pixelCrop.height,
                                )
                                val encodedBytes = ByteArrayOutputStream().use { out ->
                                    if (!cropBitmap.compress(compressFormat, format.quality, out)) {
                                        failedCount++
                                        return@forEachIndexed
                                    }
                                    out.toByteArray()
                                }
                                val entryPath = FreeZoneCropMath.sanitizeCropEntryName(
                                    displayNumber = idx + 1,
                                    sourceNameWithoutExtension = sourceFile.nameWithoutExtension,
                                    extension = format.extension,
                                    isCropped = true,
                                    zoneIndex = zIdx + 1,
                                )
                                zos.putNextEntry(ZipEntry("$rootFolderName/$entryPath"))
                                zos.write(encodedBytes)
                                zos.closeEntry()

                                entries.add(
                                    CroppedZoneExportEntry(
                                        entryPath = entryPath,
                                        stepUid = step.stepUid,
                                        orderIndex = step.orderIndex,
                                        stepTitle = step.stepTitle,
                                        level = SlideLevel.clamp(step.level),
                                        safeZoneStatus = step.safeZoneStatus,
                                        cropped = true,
                                        sourceWidth = srcW,
                                        sourceHeight = srcH,
                                        cropRectPx = pixelCrop,
                                        cropRectNormalized = zoneRect,
                                        zoneIndex = zIdx + 1,
                                        totalZonesForStep = allZones.size,
                                    ),
                                )
                                croppedCount++
                            } finally {
                                if (cropBitmap != null && cropBitmap !== sourceBitmap && !cropBitmap.isRecycled) {
                                    cropBitmap.recycle()
                                }
                            }
                        }
                    } else {
                        val pixelCrop = PixelCropRect(0, 0, srcW, srcH)
                        val recordedNorm = NormalizedFocusRect(0f, 0f, 1f, 1f)
                        val encodedBytes = ByteArrayOutputStream().use { out ->
                            if (!sourceBitmap.compress(compressFormat, format.quality, out)) {
                                failedCount++
                                return@forEachIndexed
                            }
                            out.toByteArray()
                        }
                        val entryPath = FreeZoneCropMath.sanitizeCropEntryName(
                            displayNumber = idx + 1,
                            sourceNameWithoutExtension = sourceFile.nameWithoutExtension,
                            extension = format.extension,
                            isCropped = false,
                        )
                        zos.putNextEntry(ZipEntry("$rootFolderName/$entryPath"))
                        zos.write(encodedBytes)
                        zos.closeEntry()

                        entries.add(
                            CroppedZoneExportEntry(
                                entryPath = entryPath,
                                stepUid = step.stepUid,
                                orderIndex = step.orderIndex,
                                stepTitle = step.stepTitle,
                                level = SlideLevel.clamp(step.level),
                                safeZoneStatus = step.safeZoneStatus,
                                cropped = false,
                                sourceWidth = srcW,
                                sourceHeight = srcH,
                                cropRectPx = pixelCrop,
                                cropRectNormalized = recordedNorm,
                                zoneIndex = 0,
                                totalZonesForStep = 0,
                            ),
                        )
                        fallbackCount++
                    }
                } finally {
                    if (!sourceBitmap.isRecycled) {
                        sourceBitmap.recycle()
                    }
                }
            }

            val summary = CroppedZoneZipSummary(
                exportedCount = entries.size,
                croppedCount = croppedCount,
                fallbackFullImageCount = fallbackCount,
                skippedNoZoneCount = skippedNoZoneCount,
                failedCropCount = failedCount,
            )
            val indexJson = buildIndexJson(
                tutorialTitle = project.title,
                targetAppName = project.targetAppName,
                exportedAtMs = exportedAtMs,
                minLevel = minLvl,
                maxLevel = maxLvl,
                cropImageFormat = format,
                includeUnzonedFallback = options.includeUnzonedFallback,
                summary = summary,
                entries = entries,
            )
            zos.putNextEntry(ZipEntry("$rootFolderName/$INDEX_ENTRY_NAME"))
            zos.write(indexJson.toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            return summary
        }
    }

    fun buildIndexJson(
        tutorialTitle: String,
        targetAppName: String,
        exportedAtMs: Long,
        minLevel: Int,
        maxLevel: Int,
        cropImageFormat: CropImageFormat,
        includeUnzonedFallback: Boolean,
        summary: CroppedZoneZipSummary,
        entries: List<CroppedZoneExportEntry>,
    ): String {
        val (lo, hi) = SlideLevel.normalizeRange(minLevel, maxLevel)
        val root = JSONObject().apply {
            put("schema", INDEX_SCHEMA_VERSION)
            put("tutorialTitle", tutorialTitle)
            put("targetAppName", targetAppName)
            put("exportedAtEpochMs", exportedAtMs)
            put("levelFilterMin", lo)
            put("levelFilterMax", hi)
            put("cropImageFormat", cropImageFormat.name)
            put("includeUnzonedFallback", includeUnzonedFallback)
            put("exportedCount", summary.exportedCount)
            put("croppedCount", summary.croppedCount)
            put("fallbackCount", summary.fallbackFullImageCount)
            put("skippedNoZoneCount", summary.skippedNoZoneCount)
            put("failedCount", summary.failedCropCount)
            val itemsArr = JSONArray()
            entries.forEach { entry ->
                itemsArr.put(
                    JSONObject().apply {
                        put("entryPath", entry.entryPath)
                        put("stepUid", entry.stepUid)
                        put("orderIndex", entry.orderIndex)
                        put("stepTitle", entry.stepTitle)
                        put("level", SlideLevel.clamp(entry.level))
                        put("safeZoneStatus", entry.safeZoneStatus)
                        put("zoneIndex", entry.zoneIndex)
                        put("totalZonesForStep", entry.totalZonesForStep)
                        put("cropped", entry.cropped)
                        put("sourceWidth", entry.sourceWidth)
                        put("sourceHeight", entry.sourceHeight)
                        put(
                            "cropRectPx",
                            JSONObject().apply {
                                put("left", entry.cropRectPx.left)
                                put("top", entry.cropRectPx.top)
                                put("width", entry.cropRectPx.width)
                                put("height", entry.cropRectPx.height)
                            },
                        )
                        put(
                            "cropRectNormalized",
                            JSONObject().apply {
                                put("x", entry.cropRectNormalized.x.toDouble())
                                put("y", entry.cropRectNormalized.y.toDouble())
                                put("width", entry.cropRectNormalized.width.toDouble())
                                put("height", entry.cropRectNormalized.height.toDouble())
                            },
                        )
                    },
                )
            }
            put("items", itemsArr)
        }
        return root.toString(2)
    }

    private fun decodeOrientedBitmap(file: File): Bitmap? {
        val raw = runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull() ?: return null
        val orientation = runCatching {
            ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.preScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.preScale(-1f, 1f)
            }
            else -> return raw
        }

        return try {
            val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
            if (rotated !== raw && !raw.isRecycled) {
                raw.recycle()
            }
            rotated
        } catch (_: Throwable) {
            raw
        }
    }
}
