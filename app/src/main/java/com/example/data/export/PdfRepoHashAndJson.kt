package com.example.data.export

import com.example.capture.SlideLevel
import com.example.capture.SlideOutline
import com.example.capture.SlideSpatial
import com.example.data.local.TutorialProjectEntity
import com.example.data.local.TutorialStepEntity
import java.io.File
import java.security.MessageDigest
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

internal object PdfRepoHashAndJson {

    fun sha256Bytes(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.toHexStringCompat()
    }

    fun sha256File(file: File): String {
        if (!file.exists() || !file.isFile) return ""
        val md = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(8192)
        file.inputStream().buffered().use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                md.update(buffer, 0, read)
            }
        }
        return md.digest().toHexStringCompat()
    }

    fun round4(value: Float?): String {
        if (value == null) return "null"
        return String.format(Locale.US, "%.4f", value)
    }

    fun computeStepHash(
        stepUid: String,
        orderIndex: Int,
        stepTitle: String,
        actionInstruction: String,
        focusX: Float?,
        focusY: Float?,
        focusWidth: Float?,
        focusHeight: Float?,
        isIncluded: Boolean,
        ocrText: String,
        assetSha256: String,
        level: Int = SlideLevel.DEFAULT,
        outlineLevel: Int = SlideOutline.BODY_LEVEL,
        isDivider: Boolean = false,
        spatialDx: Int = SlideSpatial.DEFAULT,
        spatialDy: Int = SlideSpatial.DEFAULT,
        spatialDz: Int = SlideSpatial.DEFAULT,
    ): String {
        val canonical = buildString {
            append(stepUid).append('|')
            append(orderIndex).append('|')
            append(stepTitle.trim()).append('|')
            append(actionInstruction.trim()).append('|')
            append(round4(focusX)).append(',')
            append(round4(focusY)).append(',')
            append(round4(focusWidth)).append(',')
            append(round4(focusHeight)).append('|')
            append(if (isIncluded) '1' else '0').append('|')
            append(ocrText.trim()).append('|')
            append(assetSha256)
            val clampedLevel = SlideLevel.clamp(level)
            if (clampedLevel != SlideLevel.DEFAULT) {
                append("|L").append(clampedLevel)
            }
            val clampedOutline = SlideOutline.clamp(outlineLevel)
            if (clampedOutline != SlideOutline.BODY_LEVEL) {
                append("|H").append(clampedOutline)
            }
            if (isDivider) {
                append("|D1")
            }
            val cdx = SlideSpatial.clamp(spatialDx)
            val cdy = SlideSpatial.clamp(spatialDy)
            val cdz = SlideSpatial.clamp(spatialDz)
            if (cdx != 0 || cdy != 0 || cdz != 0) {
                append("|P").append(cdx).append(',').append(cdy).append(',').append(cdz)
            }
        }
        return sha256Bytes(canonical.toByteArray(Charsets.UTF_8))
    }

    fun computeProjectContentHash(
        title: String,
        targetAppName: String,
        captureIntervalMs: Long,
        stepHashesInOrder: List<String>,
    ): String {
        val canonical = buildString {
            append("v1|")
            append(title.trim()).append('|')
            append(targetAppName.trim()).append('|')
            append(captureIntervalMs).append('|')
            stepHashesInOrder.forEach { h ->
                append(h).append(';')
            }
        }
        return sha256Bytes(canonical.toByteArray(Charsets.UTF_8))
    }

    fun computeLocalProjectHash(
        project: TutorialProjectEntity,
        steps: List<TutorialStepEntity>,
        resolveFile: (String) -> File?,
    ): String {
        val sorted = steps.sortedBy { it.orderIndex }
        val stepHashes = sorted.mapIndexed { idx, step ->
            val file = runCatching { resolveFile(step.imageRelativePath) }.getOrNull()
            val assetHash = if (file != null && file.exists()) sha256File(file) else step.sourceContentHash
            computeStepHash(
                stepUid = step.stepUid,
                orderIndex = idx,
                stepTitle = step.stepTitle,
                actionInstruction = step.actionInstruction,
                focusX = step.focusX,
                focusY = step.focusY,
                focusWidth = step.focusWidth,
                focusHeight = step.focusHeight,
                isIncluded = step.isIncluded,
                ocrText = step.ocrText,
                assetSha256 = assetHash,
                level = step.level,
                outlineLevel = step.outlineLevel,
                isDivider = step.isDivider,
                spatialDx = step.spatialDx,
                spatialDy = step.spatialDy,
                spatialDz = step.spatialDz,
            )
        }
        return computeProjectContentHash(
            title = project.title,
            targetAppName = project.targetAppName,
            captureIntervalMs = project.captureIntervalMs,
            stepHashesInOrder = stepHashes,
        )
    }

    fun encodeManifest(manifest: TutorialRepoManifest): String {
        val root = JSONObject().apply {
            put("schemaVersion", manifest.schemaVersion)
            put("tutorialUid", manifest.tutorialUid)
            put("revision", manifest.revision)
            put("parentRevision", manifest.parentRevision)
            put("contentHash", manifest.contentHash)
            put("title", manifest.title)
            put("targetAppName", manifest.targetAppName)
            put("captureIntervalMs", manifest.captureIntervalMs)
            put("renderedSlideCount", manifest.renderedSlideCount)
            put("exportedAtEpochMs", manifest.exportedAtEpochMs)
            put("exportOptionsSummary", manifest.exportOptionsSummary)
            put("repoAssetEncoding", manifest.repoAssetEncoding)
            put("keyframeInterval", manifest.keyframeInterval)
            put("minPatchSavingsRatio", manifest.minPatchSavingsRatio)
            val stepsArr = JSONArray()
            manifest.steps.forEach { step ->
                stepsArr.put(
                    JSONObject().apply {
                        put("stepUid", step.stepUid)
                        put("orderIndex", step.orderIndex)
                        put("stepTitle", step.stepTitle)
                        put("actionInstruction", step.actionInstruction)
                        if (step.focusX != null) put("focusX", step.focusX.toDouble()) else put("focusX", JSONObject.NULL)
                        if (step.focusY != null) put("focusY", step.focusY.toDouble()) else put("focusY", JSONObject.NULL)
                        if (step.focusWidth != null) put("focusWidth", step.focusWidth.toDouble()) else put("focusWidth", JSONObject.NULL)
                        if (step.focusHeight != null) put("focusHeight", step.focusHeight.toDouble()) else put("focusHeight", JSONObject.NULL)
                        put("isIncluded", step.isIncluded)
                        put("ocrText", step.ocrText)
                        put("ocrStatus", step.ocrStatus)
                        put("assetEntryName", step.assetEntryName)
                        put("assetSha256", step.assetSha256)
                        put("assetMimeType", step.assetMimeType)
                        put("stepHash", step.stepHash)
                        put("assetEncoding", step.assetEncoding)
                        if (step.baseStepUid != null) put("baseStepUid", step.baseStepUid) else put("baseStepUid", JSONObject.NULL)
                        if (step.patchX != null) put("patchX", step.patchX) else put("patchX", JSONObject.NULL)
                        if (step.patchY != null) put("patchY", step.patchY) else put("patchY", JSONObject.NULL)
                        if (step.patchW != null) put("patchW", step.patchW) else put("patchW", JSONObject.NULL)
                        if (step.patchH != null) put("patchH", step.patchH) else put("patchH", JSONObject.NULL)
                        if (step.pixelWidth != null) put("pixelWidth", step.pixelWidth) else put("pixelWidth", JSONObject.NULL)
                        if (step.pixelHeight != null) put("pixelHeight", step.pixelHeight) else put("pixelHeight", JSONObject.NULL)
                        if (step.pixelSha256.isNotEmpty()) put("pixelSha256", step.pixelSha256)
                        put("level", SlideLevel.clamp(step.level))
                        put("outlineLevel", SlideOutline.clamp(step.outlineLevel))
                        put("isDivider", step.isDivider)
                        val cdx = SlideSpatial.clamp(step.spatialDx)
                        val cdy = SlideSpatial.clamp(step.spatialDy)
                        val cdz = SlideSpatial.clamp(step.spatialDz)
                        if (cdx != 0 || cdy != 0 || cdz != 0) {
                            put("spatialDx", cdx)
                            put("spatialDy", cdy)
                            put("spatialDz", cdz)
                        }
                    },
                )
            }
            put("steps", stepsArr)
        }
        return root.toString(2)
    }

    fun decodeManifest(jsonText: String): TutorialRepoManifest? = runCatching {
        val root = JSONObject(jsonText)
        val schema = root.optString("schemaVersion", "")
        if (!schema.startsWith("mobant.tutorial.manifest/")) return null
        val tutorialUid = root.optString("tutorialUid", "").ifBlank { return null }
        val stepsArr = root.optJSONArray("steps") ?: JSONArray()
        val parsedSteps = buildList {
            for (i in 0 until stepsArr.length()) {
                val obj = stepsArr.getJSONObject(i)
                add(
                    TutorialRepoStepManifest(
                        stepUid = obj.optString("stepUid", ""),
                        orderIndex = obj.optInt("orderIndex", i),
                        stepTitle = obj.optString("stepTitle", "Step ${i + 1}"),
                        actionInstruction = obj.optString("actionInstruction", ""),
                        focusX = obj.optNullableFloat("focusX"),
                        focusY = obj.optNullableFloat("focusY"),
                        focusWidth = obj.optNullableFloat("focusWidth"),
                        focusHeight = obj.optNullableFloat("focusHeight"),
                        isIncluded = obj.optBoolean("isIncluded", true),
                        ocrText = obj.optString("ocrText", ""),
                        ocrStatus = obj.optString("ocrStatus", ""),
                        assetEntryName = obj.optString("assetEntryName", ""),
                        assetSha256 = obj.optString("assetSha256", ""),
                        assetMimeType = obj.optString("assetMimeType", "image/png"),
                        stepHash = obj.optString("stepHash", ""),
                        assetEncoding = obj.optString("assetEncoding", StepAssetEncoding.FULL.name)
                            .ifBlank { StepAssetEncoding.FULL.name },
                        baseStepUid = obj.optNullableString("baseStepUid"),
                        patchX = obj.optNullableInt("patchX"),
                        patchY = obj.optNullableInt("patchY"),
                        patchW = obj.optNullableInt("patchW"),
                        patchH = obj.optNullableInt("patchH"),
                        pixelWidth = obj.optNullableInt("pixelWidth"),
                        pixelHeight = obj.optNullableInt("pixelHeight"),
                        pixelSha256 = obj.optString("pixelSha256", ""),
                        level = SlideLevel.clamp(obj.optInt("level", SlideLevel.DEFAULT)),
                        outlineLevel = SlideOutline.clamp(obj.optInt("outlineLevel", SlideOutline.BODY_LEVEL)),
                        isDivider = obj.optBoolean("isDivider", false),
                        spatialDx = SlideSpatial.clamp(obj.optInt("spatialDx", SlideSpatial.DEFAULT)),
                        spatialDy = SlideSpatial.clamp(obj.optInt("spatialDy", SlideSpatial.DEFAULT)),
                        spatialDz = SlideSpatial.clamp(obj.optInt("spatialDz", SlideSpatial.DEFAULT)),
                    ),
                )
            }
        }
        TutorialRepoManifest(
            schemaVersion = schema,
            tutorialUid = tutorialUid,
            revision = root.optInt("revision", 1),
            parentRevision = root.optInt("parentRevision", 0),
            contentHash = root.optString("contentHash", ""),
            title = root.optString("title", "Imported Tutorial"),
            targetAppName = root.optString("targetAppName", ""),
            captureIntervalMs = root.optLong("captureIntervalMs", TutorialProjectEntity.DEFAULT_CAPTURE_INTERVAL_MS),
            renderedSlideCount = root.optInt("renderedSlideCount", parsedSteps.count { it.isIncluded }),
            exportedAtEpochMs = root.optLong("exportedAtEpochMs", 0L),
            exportOptionsSummary = root.optString("exportOptionsSummary", ""),
            steps = parsedSteps.sortedBy { it.orderIndex },
            repoAssetEncoding = root.optString("repoAssetEncoding", RepoAssetEncoding.FULL_PNG.name)
                .ifBlank { RepoAssetEncoding.FULL_PNG.name },
            keyframeInterval = root.optInt("keyframeInterval", TutorialPatchCodec.DEFAULT_KEYFRAME_INTERVAL),
            minPatchSavingsRatio = root.optDouble("minPatchSavingsRatio", TutorialPatchCodec.DEFAULT_MIN_SAVINGS_RATIO),
        )
    }.getOrNull()

    private fun JSONObject.optNullableFloat(key: String): Float? {
        if (!has(key) || isNull(key)) return null
        val d = optDouble(key, Double.NaN)
        return if (d.isNaN()) null else d.toFloat()
    }

    private fun JSONObject.optNullableInt(key: String): Int? {
        if (!has(key) || isNull(key)) return null
        return optInt(key)
    }

    private fun JSONObject.optNullableString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        return optString(key).takeIf { it.isNotBlank() }
    }

    private fun ByteArray.toHexStringCompat(): String {
        val hexChars = CharArray(size * 2)
        val digits = "0123456789abcdef"
        for (i in indices) {
            val v = this[i].toInt() and 0xFF
            hexChars[i * 2] = digits[v ushr 4]
            hexChars[i * 2 + 1] = digits[v and 0x0F]
        }
        return String(hexChars)
    }
}
