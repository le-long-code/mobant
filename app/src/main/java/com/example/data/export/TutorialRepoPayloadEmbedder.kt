package com.example.data.export

import android.content.Context
import com.example.data.local.TutorialProjectEntity
import com.example.data.local.TutorialStepEntity
import com.example.data.storage.WorkspaceStorageEngine
import java.io.File
import java.util.Locale

internal data class RepoEmbedSummary(
    val repoVerified: Boolean,
    val repoRevision: Int,
    val repoContentHash: String,
    val repoEmbeddedAssetCount: Int,
    val repoKeyframeCount: Int,
    val repoPatchCount: Int,
    val repoFallbackCount: Int,
    val repoAssetsBytes: Long,
)

internal fun embedTutorialRepoPayload(
    context: Context,
    storageEngine: WorkspaceStorageEngine,
    project: TutorialProjectEntity,
    allSteps: List<TutorialStepEntity>,
    includedStepCount: Int,
    pdfFile: File,
    timestamp: Long,
    modeSummary: String,
    options: TutorialPdfExportOptions,
): RepoEmbedSummary {
    var repoKeyframeCount = 0
    var repoPatchCount = 0
    var repoFallbackCount = 0
    var repoAssetsBytes = 0L

    val orderedAllSteps = allSteps.sortedBy { it.orderIndex }
    val useV2Encoding = options.repoAssetEncoding != RepoAssetEncoding.FULL_PNG
    val tempPatchDir = if (useV2Encoding) {
        File(context.cacheDir, "mobant_patch_export_$timestamp").apply { mkdirs() }
    } else {
        null
    }
    val assetFilesByEntry = linkedMapOf<String, File>()
    var activeKeyframe: DecodedPixelFrame? = null
    var activeKeyframeUid: String? = null
    var stepsSinceKeyframe = 0

    val stepManifests = orderedAllSteps.mapIndexed { idx, step ->
        val sourceFile = runCatching { storageEngine.resolveFile(step.imageRelativePath) }.getOrNull()
        val exists = sourceFile != null && sourceFile.exists() && sourceFile.isFile
        val sourceExt = sourceFile?.extension?.lowercase(Locale.US)?.ifEmpty { "png" } ?: "png"
        val sourceHash = if (exists && sourceFile != null) {
            PdfRepoCodec.sha256File(sourceFile)
        } else {
            step.sourceContentHash
        }

        var entryName = String.format(Locale.US, "step_%03d_%s.%s", idx + 1, step.stepUid.take(8), sourceExt)
        var mime = when (sourceExt) {
            "jpg", "jpeg" -> "image/jpeg"
            "webp" -> "image/webp"
            else -> "image/png"
        }
        var stepEncoding = StepAssetEncoding.FULL.name
        var baseStepUid: String? = null
        var patchX: Int? = null
        var patchY: Int? = null
        var patchW: Int? = null
        var patchH: Int? = null
        var pixelWidth: Int? = null
        var pixelHeight: Int? = null
        var pixelSha256 = ""

        if (useV2Encoding && exists && sourceFile != null && tempPatchDir != null) {
            val rawFrame = TutorialPatchCodec.loadRawPixelFrame(sourceFile)
            if (rawFrame != null) {
                pixelSha256 = TutorialPatchCodec.computePixelSha256(
                    rawFrame.width,
                    rawFrame.height,
                    rawFrame.pixels,
                )
                pixelWidth = rawFrame.width
                pixelHeight = rawFrame.height
                val encoded = TutorialPatchCodec.encodeStepAsset(
                    strategy = options.repoAssetEncoding,
                    currentFrame = rawFrame,
                    currentPixelSha256 = pixelSha256,
                    activeKeyframe = activeKeyframe,
                    activeKeyframeStepUid = activeKeyframeUid,
                    stepsSinceKeyframe = stepsSinceKeyframe,
                )
                val tag = when (encoded.stepEncoding) {
                    StepAssetEncoding.ALPHA_PATCH -> "_alpha"
                    StepAssetEncoding.DIRTY_RECT -> "_rect"
                    StepAssetEncoding.FULL -> ""
                }
                entryName = String.format(
                    Locale.US,
                    "step_%03d_%s%s.%s",
                    idx + 1,
                    step.stepUid.take(8),
                    tag,
                    encoded.extension,
                )
                val outAssetFile = File(tempPatchDir, entryName)
                outAssetFile.writeBytes(encoded.entryBytes)
                assetFilesByEntry[entryName] = outAssetFile
                repoAssetsBytes += encoded.entryBytes.size.toLong()
                mime = encoded.mimeType
                stepEncoding = encoded.stepEncoding.name
                baseStepUid = encoded.baseStepUid
                patchX = encoded.patchX
                patchY = encoded.patchY
                patchW = encoded.patchW
                patchH = encoded.patchH

                when (encoded.role) {
                    PatchStepRole.KEYFRAME -> repoKeyframeCount++
                    PatchStepRole.PATCH -> repoPatchCount++
                    PatchStepRole.FALLBACK_DIM,
                    PatchStepRole.FALLBACK_GATE,
                    PatchStepRole.FALLBACK_NOISE,
                    PatchStepRole.FALLBACK_ALPHA_COLLISION,
                    -> repoFallbackCount++
                }

                if (encoded.stepEncoding == StepAssetEncoding.FULL) {
                    activeKeyframe = rawFrame
                    activeKeyframeUid = step.stepUid
                    stepsSinceKeyframe = 1
                } else {
                    stepsSinceKeyframe++
                }
            } else {
                assetFilesByEntry[entryName] = sourceFile
                repoAssetsBytes += sourceFile.length()
                repoKeyframeCount++
            }
        } else if (exists && sourceFile != null) {
            assetFilesByEntry[entryName] = sourceFile
            repoAssetsBytes += sourceFile.length()
            repoKeyframeCount++
        }

        val stepHash = PdfRepoCodec.computeStepHash(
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
            assetSha256 = sourceHash,
            level = step.level,
            outlineLevel = step.outlineLevel,
            isDivider = step.isDivider,
            spatialDx = step.spatialDx,
            spatialDy = step.spatialDy,
            spatialDz = step.spatialDz,
        )
        TutorialRepoStepManifest(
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
            ocrStatus = step.ocrStatus,
            assetEntryName = entryName,
            assetSha256 = sourceHash,
            assetMimeType = mime,
            stepHash = stepHash,
            assetEncoding = stepEncoding,
            baseStepUid = baseStepUid,
            patchX = patchX,
            patchY = patchY,
            patchW = patchW,
            patchH = patchH,
            pixelWidth = pixelWidth,
            pixelHeight = pixelHeight,
            pixelSha256 = pixelSha256,
            level = com.example.capture.SlideLevel.clamp(step.level),
            outlineLevel = com.example.capture.SlideOutline.clamp(step.outlineLevel),
            isDivider = step.isDivider,
            spatialDx = com.example.capture.SlideSpatial.clamp(step.spatialDx),
            spatialDy = com.example.capture.SlideSpatial.clamp(step.spatialDy),
            spatialDz = com.example.capture.SlideSpatial.clamp(step.spatialDz),
        )
    }

    val contentHash = PdfRepoCodec.computeProjectContentHash(
        title = project.title,
        targetAppName = project.targetAppName,
        captureIntervalMs = project.captureIntervalMs,
        stepHashesInOrder = stepManifests.map { it.stepHash },
    )
    val nextRevision = if (project.lastSyncedHash.isNotBlank() && contentHash != project.lastSyncedHash) {
        maxOf(project.revision, project.lastSyncedRevision) + 1
    } else {
        maxOf(project.revision, 1)
    }
    val manifest = TutorialRepoManifest(
        schemaVersion = if (useV2Encoding) {
            TutorialRepoManifest.SCHEMA_VERSION_V2
        } else {
            TutorialRepoManifest.SCHEMA_VERSION
        },
        tutorialUid = project.tutorialUid,
        revision = nextRevision,
        parentRevision = project.lastSyncedRevision,
        contentHash = contentHash,
        title = project.title,
        targetAppName = project.targetAppName,
        captureIntervalMs = project.captureIntervalMs,
        renderedSlideCount = includedStepCount,
        exportedAtEpochMs = timestamp,
        exportOptionsSummary = modeSummary,
        steps = stepManifests,
        repoAssetEncoding = options.repoAssetEncoding.name,
        keyframeInterval = TutorialPatchCodec.DEFAULT_KEYFRAME_INTERVAL,
        minPatchSavingsRatio = TutorialPatchCodec.DEFAULT_MIN_SAVINGS_RATIO,
    )
    val embedOutcome = try {
        runCatching {
            PdfRepoCodec.embedRepoPayload(
                context = context,
                pdfFile = pdfFile,
                manifest = manifest,
                assetFilesByEntryName = assetFilesByEntry,
            )
        }.getOrNull()
    } finally {
        tempPatchDir?.deleteRecursively()
    }

    return RepoEmbedSummary(
        repoVerified = embedOutcome != null,
        repoRevision = if (embedOutcome != null) nextRevision else project.revision,
        repoContentHash = if (embedOutcome != null) contentHash else "",
        repoEmbeddedAssetCount = embedOutcome?.embeddedAssetCount ?: 0,
        repoKeyframeCount = repoKeyframeCount,
        repoPatchCount = repoPatchCount,
        repoFallbackCount = repoFallbackCount,
        repoAssetsBytes = repoAssetsBytes,
    )
}
