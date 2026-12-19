package com.example.data.export

import android.os.Build
import com.example.data.local.TutorialProjectEntity
import com.example.data.local.TutorialStepEntity
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class PatchBenchmarkStepMetric(
    val stepIndex: Int,
    val stepUid: String,
    val stepTitle: String,
    val width: Int,
    val height: Int,
    val role: PatchStepRole,
    val stepEncoding: StepAssetEncoding,
    val baseStepUid: String?,
    val dirtyPixelRatio: Float,
    val bboxAreaRatio: Float,
    val fullEncodedBytes: Int,
    val patchCandidateBytes: Int?,
    val storedBytes: Int,
    val encodeMs: Long,
    val decodeMs: Long,
    val hashVerified: Boolean,
)

data class PatchBenchmarkStrategyResult(
    val strategy: RepoAssetEncoding,
    val actualCodecLabel: String,
    val totalRawEntryBytes: Long,
    val totalArchiveBytes: Long,
    val savedBytesVsPng: Long,
    val savingsPercentVsPng: Double,
    val encodeTotalMs: Long,
    val decodeTotalMs: Long,
    val keyframeCount: Int,
    val patchCount: Int,
    val fallbackDimCount: Int,
    val fallbackGateCount: Int,
    val fallbackNoiseCount: Int,
    val fallbackAlphaCollisionCount: Int,
    val verifiedStepCount: Int,
    val totalStepCount: Int,
    val stepMetrics: List<PatchBenchmarkStepMetric>,
) {
    val allVerified: Boolean get() = totalStepCount > 0 && verifiedStepCount == totalStepCount
    val totalFallbackCount: Int
        get() = fallbackDimCount + fallbackGateCount + fallbackNoiseCount + fallbackAlphaCollisionCount
}

data class TutorialPatchBenchmarkReport(
    val schemaVersion: String = SCHEMA_VERSION,
    val tutorialUid: String,
    val projectTitle: String,
    val totalSteps: Int,
    val includedSteps: Int,
    val resolutionSummary: String,
    val deviceSdkInt: Int,
    val keyframeInterval: Int,
    val minSavingsRatio: Double,
    val generatedAtEpochMs: Long,
    val strategies: List<PatchBenchmarkStrategyResult>,
) {
    val winningStrategy: PatchBenchmarkStrategyResult?
        get() = strategies
            .filter { it.allVerified }
            .minByOrNull { it.totalArchiveBytes }
            ?: strategies.minByOrNull { it.totalArchiveBytes }

    val baselinePngBytes: Long
        get() = strategies.firstOrNull { it.strategy == RepoAssetEncoding.FULL_PNG }?.totalArchiveBytes ?: 0L

    companion object {
        const val SCHEMA_VERSION = "mobant.patch_benchmark/v1"
    }
}

object TutorialPatchBenchmark {

    suspend fun runBenchmark(
        project: TutorialProjectEntity,
        allSteps: List<TutorialStepEntity>,
        resolveFile: (String) -> File?,
        keyframeInterval: Int = TutorialPatchCodec.DEFAULT_KEYFRAME_INTERVAL,
        minSavingsRatio: Double = TutorialPatchCodec.DEFAULT_MIN_SAVINGS_RATIO,
        onProgress: (String) -> Unit = {},
    ): TutorialPatchBenchmarkReport = withContext(Dispatchers.IO) {
        val orderedSteps = allSteps.sortedBy { it.orderIndex }
        val loadedSteps = orderedSteps.mapNotNull { step ->
            val file = runCatching { resolveFile(step.imageRelativePath) }.getOrNull()
                ?.takeIf { it.exists() && it.isFile } ?: return@mapNotNull null
            val frame = TutorialPatchCodec.loadRawPixelFrame(file) ?: return@mapNotNull null
            val rawBytes = runCatching { file.readBytes() }.getOrNull() ?: return@mapNotNull null
            val pixelHash = TutorialPatchCodec.computePixelSha256(frame.width, frame.height, frame.pixels)
            val ext = file.extension.lowercase(Locale.US).ifEmpty { "png" }
            val mime = when (ext) {
                "jpg", "jpeg" -> "image/jpeg"
                "webp" -> "image/webp"
                else -> "image/png"
            }
            LoadedBenchmarkStep(
                step = step,
                frame = frame,
                rawBytes = rawBytes,
                ext = ext,
                mimeType = mime,
                pixelSha256 = pixelHash,
            )
        }

        require(loadedSteps.isNotEmpty()) {
            "No readable slide images were found to benchmark."
        }

        val resolutionSummary = loadedSteps
            .map { "${it.frame.width}×${it.frame.height}" }
            .distinct()
            .let { dims ->
                if (dims.size == 1) dims.first() else "${dims.size} sizes (${dims.take(2).joinToString(", ")})"
            }

        val rawResults = mutableListOf<PatchBenchmarkStrategyResult>()
        val strategies = RepoAssetEncoding.entries

        strategies.forEachIndexed { stratIdx, strategy ->
            onProgress("Benchmarking ${strategy.label} (${stratIdx + 1}/${strategies.size})…")
            val result = evaluateStrategy(
                strategy = strategy,
                loadedSteps = loadedSteps,
                keyframeInterval = keyframeInterval,
                minSavingsRatio = minSavingsRatio,
                onStepProgress = { stepIdx ->
                    onProgress("${strategy.label}: step ${stepIdx + 1}/${loadedSteps.size}…")
                },
            )
            rawResults.add(result)
        }

        val baselineBytes = rawResults
            .firstOrNull { it.strategy == RepoAssetEncoding.FULL_PNG }
            ?.totalArchiveBytes ?: 0L

        val finalized = rawResults.map { res ->
            val saved = baselineBytes - res.totalArchiveBytes
            val pct = if (baselineBytes > 0L) (saved.toDouble() / baselineBytes.toDouble()) * 100.0 else 0.0
            res.copy(
                savedBytesVsPng = saved,
                savingsPercentVsPng = pct,
            )
        }

        TutorialPatchBenchmarkReport(
            tutorialUid = project.tutorialUid,
            projectTitle = project.title,
            totalSteps = loadedSteps.size,
            includedSteps = loadedSteps.count { it.step.isIncluded },
            resolutionSummary = resolutionSummary,
            deviceSdkInt = Build.VERSION.SDK_INT,
            keyframeInterval = keyframeInterval,
            minSavingsRatio = minSavingsRatio,
            generatedAtEpochMs = System.currentTimeMillis(),
            strategies = finalized,
        )
    }

    private fun evaluateStrategy(
        strategy: RepoAssetEncoding,
        loadedSteps: List<LoadedBenchmarkStep>,
        keyframeInterval: Int,
        minSavingsRatio: Double,
        onStepProgress: (Int) -> Unit,
    ): PatchBenchmarkStrategyResult {
        val zipOut = ByteArrayOutputStream()
        var activeKeyframe: DecodedPixelFrame? = null
        var activeKeyframeUid: String? = null
        var stepsSinceKeyframe = 0

        var totalRawEntryBytes = 0L
        var encodeTotalMs = 0L
        var decodeTotalMs = 0L
        var keyframeCount = 0
        var patchCount = 0
        var fallbackDimCount = 0
        var fallbackGateCount = 0
        var fallbackNoiseCount = 0
        var fallbackAlphaCount = 0
        var verifiedCount = 0
        var lastCodecLabel = TutorialPatchCodec.actualCodecLabel(strategy)

        val stepMetrics = mutableListOf<PatchBenchmarkStepMetric>()
        val decodedKeyframeCache = mutableMapOf<String, DecodedPixelFrame>()

        ZipOutputStream(zipOut).use { zos ->
            loadedSteps.forEachIndexed { idx, loaded ->
                onStepProgress(idx)
                val encStartNs = System.nanoTime()
                val encoded = TutorialPatchCodec.encodeStepAsset(
                    strategy = strategy,
                    currentFrame = loaded.frame,
                    currentPixelSha256 = loaded.pixelSha256,
                    activeKeyframe = activeKeyframe,
                    activeKeyframeStepUid = activeKeyframeUid,
                    stepsSinceKeyframe = stepsSinceKeyframe,
                    keyframeInterval = keyframeInterval,
                    minSavingsRatio = minSavingsRatio,
                    rawSourceFileBytes = if (strategy == RepoAssetEncoding.FULL_PNG) loaded.rawBytes else null,
                    rawSourceMimeType = loaded.mimeType,
                    rawSourceExtension = loaded.ext,
                )
                val encMs = ((System.nanoTime() - encStartNs) / 1_000_000L).coerceAtLeast(0L)
                encodeTotalMs += encMs
                lastCodecLabel = encoded.codecLabel

                val entryName = String.format(Locale.US, "step_%03d.%s", idx + 1, encoded.extension)
                zos.putNextEntry(ZipEntry(entryName))
                zos.write(encoded.entryBytes)
                zos.closeEntry()
                totalRawEntryBytes += encoded.entryBytes.size.toLong()

                when (encoded.role) {
                    PatchStepRole.KEYFRAME -> keyframeCount++
                    PatchStepRole.PATCH -> patchCount++
                    PatchStepRole.FALLBACK_DIM -> fallbackDimCount++
                    PatchStepRole.FALLBACK_GATE -> fallbackGateCount++
                    PatchStepRole.FALLBACK_NOISE -> fallbackNoiseCount++
                    PatchStepRole.FALLBACK_ALPHA_COLLISION -> fallbackAlphaCount++
                }

                // Update star-topology keyframe anchor when emitting any FULL frame.
                if (encoded.stepEncoding == StepAssetEncoding.FULL) {
                    activeKeyframe = loaded.frame
                    activeKeyframeUid = loaded.step.stepUid
                    stepsSinceKeyframe = 1
                } else {
                    stepsSinceKeyframe++
                }

                // Decode + reconstruct + verify canonical pixelSha256.
                val decStartNs = System.nanoTime()
                val decodedFrame: DecodedPixelFrame? = if (encoded.stepEncoding == StepAssetEncoding.FULL) {
                    val full = TutorialPatchCodec.decodeRawPixelFrame(encoded.entryBytes)
                    if (full != null) {
                        decodedKeyframeCache[loaded.step.stepUid] = full
                    }
                    full
                } else {
                    val base = decodedKeyframeCache[encoded.baseStepUid]
                    val patchFrame = TutorialPatchCodec.decodeRawPixelFrame(encoded.entryBytes)
                    if (base != null && patchFrame != null &&
                        encoded.patchX != null && encoded.patchY != null &&
                        encoded.patchW != null && encoded.patchH != null
                    ) {
                        runCatching {
                            TutorialPatchCodec.reconstructPatchFrame(
                                baseFrame = base,
                                patchFrame = patchFrame,
                                encoding = encoded.stepEncoding,
                                patchX = encoded.patchX,
                                patchY = encoded.patchY,
                                patchW = encoded.patchW,
                                patchH = encoded.patchH,
                            )
                        }.getOrNull()
                    } else {
                        null
                    }
                }
                val hashOk = decodedFrame != null &&
                    TutorialPatchCodec.computePixelSha256(
                        decodedFrame.width,
                        decodedFrame.height,
                        decodedFrame.pixels,
                    ) == loaded.pixelSha256
                val decMs = ((System.nanoTime() - decStartNs) / 1_000_000L).coerceAtLeast(0L)
                decodeTotalMs += decMs
                if (hashOk) verifiedCount++

                stepMetrics.add(
                    PatchBenchmarkStepMetric(
                        stepIndex = idx,
                        stepUid = loaded.step.stepUid,
                        stepTitle = loaded.step.stepTitle,
                        width = loaded.frame.width,
                        height = loaded.frame.height,
                        role = encoded.role,
                        stepEncoding = encoded.stepEncoding,
                        baseStepUid = encoded.baseStepUid,
                        dirtyPixelRatio = encoded.dirtyPixelRatio,
                        bboxAreaRatio = encoded.bboxAreaRatio,
                        fullEncodedBytes = encoded.fullEncodedBytes,
                        patchCandidateBytes = encoded.patchCandidateBytes,
                        storedBytes = encoded.storedBytes,
                        encodeMs = encMs,
                        decodeMs = decMs,
                        hashVerified = hashOk,
                    ),
                )
            }
        }

        return PatchBenchmarkStrategyResult(
            strategy = strategy,
            actualCodecLabel = lastCodecLabel,
            totalRawEntryBytes = totalRawEntryBytes,
            totalArchiveBytes = zipOut.size().toLong(),
            savedBytesVsPng = 0L,
            savingsPercentVsPng = 0.0,
            encodeTotalMs = encodeTotalMs,
            decodeTotalMs = decodeTotalMs,
            keyframeCount = keyframeCount,
            patchCount = patchCount,
            fallbackDimCount = fallbackDimCount,
            fallbackGateCount = fallbackGateCount,
            fallbackNoiseCount = fallbackNoiseCount,
            fallbackAlphaCollisionCount = fallbackAlphaCount,
            verifiedStepCount = verifiedCount,
            totalStepCount = loadedSteps.size,
            stepMetrics = stepMetrics,
        )
    }

    fun toJson(report: TutorialPatchBenchmarkReport): String {
        val root = JSONObject().apply {
            put("schemaVersion", report.schemaVersion)
            put("tutorialUid", report.tutorialUid)
            put("projectTitle", report.projectTitle)
            put("totalSteps", report.totalSteps)
            put("includedSteps", report.includedSteps)
            put("resolutionSummary", report.resolutionSummary)
            put("deviceSdkInt", report.deviceSdkInt)
            put("keyframeInterval", report.keyframeInterval)
            put("minSavingsRatio", report.minSavingsRatio)
            put("generatedAtEpochMs", report.generatedAtEpochMs)
            put("winningStrategy", report.winningStrategy?.strategy?.name ?: "")
            val stratArr = JSONArray()
            report.strategies.forEach { s ->
                stratArr.put(
                    JSONObject().apply {
                        put("strategy", s.strategy.name)
                        put("label", s.strategy.label)
                        put("actualCodec", s.actualCodecLabel)
                        put("totalRawEntryBytes", s.totalRawEntryBytes)
                        put("totalArchiveBytes", s.totalArchiveBytes)
                        put("savedBytesVsPng", s.savedBytesVsPng)
                        put("savingsPercentVsPng", round2(s.savingsPercentVsPng))
                        put("encodeTotalMs", s.encodeTotalMs)
                        put("decodeTotalMs", s.decodeTotalMs)
                        put("keyframeCount", s.keyframeCount)
                        put("patchCount", s.patchCount)
                        put("fallbackDimCount", s.fallbackDimCount)
                        put("fallbackGateCount", s.fallbackGateCount)
                        put("fallbackNoiseCount", s.fallbackNoiseCount)
                        put("fallbackAlphaCollisionCount", s.fallbackAlphaCollisionCount)
                        put("verifiedStepCount", s.verifiedStepCount)
                        put("totalStepCount", s.totalStepCount)
                        val stepsArr = JSONArray()
                        s.stepMetrics.forEach { m ->
                            stepsArr.put(
                                JSONObject().apply {
                                    put("stepIndex", m.stepIndex)
                                    put("stepUid", m.stepUid)
                                    put("stepTitle", m.stepTitle)
                                    put("width", m.width)
                                    put("height", m.height)
                                    put("role", m.role.name)
                                    put("stepEncoding", m.stepEncoding.name)
                                    if (m.baseStepUid != null) put("baseStepUid", m.baseStepUid) else put("baseStepUid", JSONObject.NULL)
                                    put("dirtyPixelRatio", round4(m.dirtyPixelRatio.toDouble()))
                                    put("bboxAreaRatio", round4(m.bboxAreaRatio.toDouble()))
                                    put("fullEncodedBytes", m.fullEncodedBytes)
                                    if (m.patchCandidateBytes != null) put("patchCandidateBytes", m.patchCandidateBytes) else put("patchCandidateBytes", JSONObject.NULL)
                                    put("storedBytes", m.storedBytes)
                                    put("encodeMs", m.encodeMs)
                                    put("decodeMs", m.decodeMs)
                                    put("hashVerified", m.hashVerified)
                                },
                            )
                        }
                        put("steps", stepsArr)
                    },
                )
            }
            put("strategies", stratArr)
        }
        return root.toString(2)
    }

    fun toCsv(report: TutorialPatchBenchmarkReport): String = buildString {
        appendLine("row_type,strategy,actual_codec,step_index,step_uid,step_title,width,height,role,step_encoding,base_step_uid,dirty_ratio,bbox_ratio,full_bytes,patch_candidate_bytes,stored_bytes,saved_vs_png_bytes,savings_vs_png_pct,encode_ms,decode_ms,verified")
        report.strategies.forEach { s ->
            appendLine(
                listOf(
                    "SUMMARY",
                    s.strategy.name,
                    csvEscape(s.actualCodecLabel),
                    "",
                    "",
                    csvEscape(report.projectTitle),
                    "",
                    "",
                    "",
                    "",
                    "",
                    "",
                    "",
                    "",
                    "",
                    s.totalArchiveBytes.toString(),
                    s.savedBytesVsPng.toString(),
                    String.format(Locale.US, "%.2f", s.savingsPercentVsPng),
                    s.encodeTotalMs.toString(),
                    s.decodeTotalMs.toString(),
                    "${s.verifiedStepCount}/${s.totalStepCount}",
                ).joinToString(","),
            )
            s.stepMetrics.forEach { m ->
                appendLine(
                    listOf(
                        "STEP",
                        s.strategy.name,
                        csvEscape(s.actualCodecLabel),
                        (m.stepIndex + 1).toString(),
                        csvEscape(m.stepUid),
                        csvEscape(m.stepTitle),
                        m.width.toString(),
                        m.height.toString(),
                        m.role.name,
                        m.stepEncoding.name,
                        csvEscape(m.baseStepUid.orEmpty()),
                        String.format(Locale.US, "%.4f", m.dirtyPixelRatio),
                        String.format(Locale.US, "%.4f", m.bboxAreaRatio),
                        m.fullEncodedBytes.toString(),
                        m.patchCandidateBytes?.toString().orEmpty(),
                        m.storedBytes.toString(),
                        "",
                        "",
                        m.encodeMs.toString(),
                        m.decodeMs.toString(),
                        m.hashVerified.toString(),
                    ).joinToString(","),
                )
            }
        }
    }

    private fun csvEscape(value: String): String {
        val clean = value.replace("\r", " ").replace("\n", " ")
        return if (clean.contains(',') || clean.contains('"')) {
            "\"${clean.replace("\"", "\"\"")}\""
        } else {
            clean
        }
    }

    private fun round2(v: Double): Double = String.format(Locale.US, "%.2f", v).toDouble()
    private fun round4(v: Double): Double = String.format(Locale.US, "%.4f", v).toDouble()

    private data class LoadedBenchmarkStep(
        val step: TutorialStepEntity,
        val frame: DecodedPixelFrame,
        val rawBytes: ByteArray,
        val ext: String,
        val mimeType: String,
        val pixelSha256: String,
    )
}
