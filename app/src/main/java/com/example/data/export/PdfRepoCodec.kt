package com.example.data.export

import android.content.Context
import com.example.data.local.TutorialProjectEntity
import com.example.data.local.TutorialStepEntity
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDDocumentNameDictionary
import com.tom_roush.pdfbox.pdmodel.PDEmbeddedFilesNameTreeNode
import com.tom_roush.pdfbox.pdmodel.common.filespecification.PDComplexFileSpecification
import com.tom_roush.pdfbox.pdmodel.common.filespecification.PDEmbeddedFile
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.Calendar
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONObject

data class TutorialRepoStepManifest(
    val stepUid: String,
    val orderIndex: Int,
    val stepTitle: String,
    val actionInstruction: String,
    val focusX: Float?,
    val focusY: Float?,
    val focusWidth: Float?,
    val focusHeight: Float?,
    val isIncluded: Boolean,
    val ocrText: String,
    val ocrStatus: String,
    val assetEntryName: String,
    val assetSha256: String,
    val assetMimeType: String,
    val stepHash: String,
    val assetEncoding: String = StepAssetEncoding.FULL.name,
    val baseStepUid: String? = null,
    val patchX: Int? = null,
    val patchY: Int? = null,
    val patchW: Int? = null,
    val patchH: Int? = null,
    val pixelWidth: Int? = null,
    val pixelHeight: Int? = null,
    val pixelSha256: String = "",
)

data class TutorialRepoManifest(
    val schemaVersion: String = SCHEMA_VERSION,
    val tutorialUid: String,
    val revision: Int,
    val parentRevision: Int,
    val contentHash: String,
    val title: String,
    val targetAppName: String,
    val captureIntervalMs: Long,
    val renderedSlideCount: Int,
    val exportedAtEpochMs: Long,
    val exportOptionsSummary: String,
    val steps: List<TutorialRepoStepManifest>,
    val repoAssetEncoding: String = RepoAssetEncoding.FULL_PNG.name,
    val keyframeInterval: Int = TutorialPatchCodec.DEFAULT_KEYFRAME_INTERVAL,
    val minPatchSavingsRatio: Double = TutorialPatchCodec.DEFAULT_MIN_SAVINGS_RATIO,
) {
    companion object {
        const val SCHEMA_VERSION = "mobant.tutorial.manifest/v1"
        const val SCHEMA_VERSION_V2 = "mobant.tutorial.manifest/v2"
        const val MANIFEST_ENTRY_NAME = "mobant_manifest.json"
        const val ASSETS_ZIP_ENTRY_NAME = "mobant_assets.zip"

        const val INFO_KEY_SCHEMA = "MOBANT-Schema"
        const val INFO_KEY_UID = "MOBANT-UID"
        const val INFO_KEY_REVISION = "MOBANT-Revision"
        const val INFO_KEY_HASH = "MOBANT-ContentHash"
        const val INFO_KEY_SLIDE_COUNT = "MOBANT-SlideCount"
        const val INFO_KEY_TITLE = "MOBANT-Title"
    }
}

data class PdfManifestHeader(
    val tutorialUid: String,
    val revision: Int,
    val contentHash: String,
    val slideCount: Int,
    val title: String,
    val schemaVersion: String,
    val pageCount: Int,
)

data class TutorialManifestDiff(
    val addedCount: Int,
    val modifiedCount: Int,
    val removedCount: Int,
    val unchangedCount: Int,
    val metadataChanged: Boolean,
) {
    val hasChanges: Boolean
        get() = addedCount > 0 || modifiedCount > 0 || removedCount > 0 || metadataChanged
}

enum class RepoSyncStatus(val label: String) {
    IN_SYNC("In Sync"),
    LOCAL_CHANGES("Local Changes"),
    PDF_NEWER("PDF Newer"),
    DIVERGED("Diverged"),
    NOT_IMPORTED("Round-Trip Ready"),
    EXTERNAL("External PDF"),
}

enum class RepoSourceKind {
    WORKSPACE,
    SAF,
}

data class PdfRepoEntry(
    val id: String,
    val sourceKind: RepoSourceKind,
    val displayName: String,
    val locationLabel: String,
    val relativePath: String? = null,
    val uriString: String? = null,
    val artifactId: Long? = null,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val header: PdfManifestHeader? = null,
    val matchedProjectId: Long? = null,
    val matchedProjectTitle: String? = null,
    val syncStatus: RepoSyncStatus = RepoSyncStatus.EXTERNAL,
    val localRevision: Int? = null,
)

data class EmbeddedEmbedResult(
    val embeddedAssetCount: Int,
    val verifiedManifestBytes: Int,
)

object PdfRepoCodec {

    @Volatile
    private var pdfBoxInitialized = false

    fun ensurePdfBoxInit(context: Context) {
        if (!pdfBoxInitialized) {
            synchronized(this) {
                if (!pdfBoxInitialized) {
                    runCatching {
                        PDFBoxResourceLoader.init(context.applicationContext)
                    }
                    pdfBoxInitialized = true
                }
            }
        }
    }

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

    fun diffManifestAgainstLocal(
        manifest: TutorialRepoManifest,
        localProject: TutorialProjectEntity,
        localSteps: List<TutorialStepEntity>,
        resolveFile: (String) -> File?,
    ): TutorialManifestDiff {
        val localByUid = localSteps.associateBy { it.stepUid }
        val incomingUids = manifest.steps.map { it.stepUid }.toSet()

        var added = 0
        var modified = 0
        var unchanged = 0

        for (incoming in manifest.steps) {
            val local = localByUid[incoming.stepUid]
            if (local == null) {
                added++
            } else {
                val file = runCatching { resolveFile(local.imageRelativePath) }.getOrNull()
                val localAssetHash = if (file != null && file.exists()) sha256File(file) else local.sourceContentHash
                val localStepHash = computeStepHash(
                    stepUid = local.stepUid,
                    orderIndex = local.orderIndex,
                    stepTitle = local.stepTitle,
                    actionInstruction = local.actionInstruction,
                    focusX = local.focusX,
                    focusY = local.focusY,
                    focusWidth = local.focusWidth,
                    focusHeight = local.focusHeight,
                    isIncluded = local.isIncluded,
                    ocrText = local.ocrText,
                    assetSha256 = localAssetHash,
                )
                if (incoming.stepHash.isNotEmpty() && localStepHash == incoming.stepHash) {
                    unchanged++
                } else {
                    // Check without orderIndex noise if text/image/focus all match
                    val semanticSame =
                        local.stepTitle.trim() == incoming.stepTitle.trim() &&
                            local.actionInstruction.trim() == incoming.actionInstruction.trim() &&
                            round4(local.focusX) == round4(incoming.focusX) &&
                            round4(local.focusY) == round4(incoming.focusY) &&
                            round4(local.focusWidth) == round4(incoming.focusWidth) &&
                            round4(local.focusHeight) == round4(incoming.focusHeight) &&
                            local.isIncluded == incoming.isIncluded &&
                            localAssetHash == incoming.assetSha256
                    if (semanticSame && local.orderIndex == incoming.orderIndex) {
                        unchanged++
                    } else {
                        modified++
                    }
                }
            }
        }

        val removed = localSteps.count { it.stepUid !in incomingUids }
        val metaChanged =
            localProject.title.trim() != manifest.title.trim() ||
                localProject.targetAppName.trim() != manifest.targetAppName.trim()

        return TutorialManifestDiff(
            addedCount = added,
            modifiedCount = modified,
            removedCount = removed,
            unchangedCount = unchanged,
            metadataChanged = metaChanged,
        )
    }

    fun computeSyncStatus(
        header: PdfManifestHeader?,
        localProject: TutorialProjectEntity?,
        localCurrentHash: String?,
    ): RepoSyncStatus {
        if (header == null) return RepoSyncStatus.EXTERNAL
        if (localProject == null) return RepoSyncStatus.NOT_IMPORTED
        if (!localCurrentHash.isNullOrBlank() && header.contentHash == localCurrentHash) {
            return RepoSyncStatus.IN_SYNC
        }
        val localDirty = localProject.lastSyncedHash.isNotBlank() &&
            !localCurrentHash.isNullOrBlank() &&
            localCurrentHash != localProject.lastSyncedHash
        val pdfAhead = header.revision > localProject.revision ||
            (header.revision > localProject.lastSyncedRevision && header.contentHash != localProject.lastSyncedHash)
        return when {
            pdfAhead && localDirty -> RepoSyncStatus.DIVERGED
            pdfAhead -> RepoSyncStatus.PDF_NEWER
            localDirty -> RepoSyncStatus.LOCAL_CHANGES
            header.revision < localProject.revision -> RepoSyncStatus.LOCAL_CHANGES
            else -> RepoSyncStatus.DIVERGED
        }
    }

    fun embedRepoPayload(
        context: Context,
        pdfFile: File,
        manifest: TutorialRepoManifest,
        assetFilesByEntryName: Map<String, File>,
    ): EmbeddedEmbedResult {
        ensurePdfBoxInit(context)
        val manifestBytes = encodeManifest(manifest).toByteArray(Charsets.UTF_8)
        val tempAssetsZip = File.createTempFile("mobant_assets_", ".zip", context.cacheDir)
        val tempOutPdf = File.createTempFile("mobant_sealed_", ".pdf", context.cacheDir)
        var embeddedCount = 0

        try {
            ZipOutputStream(tempAssetsZip.outputStream().buffered()).use { zos ->
                assetFilesByEntryName.toSortedMap().forEach { (entryName, file) ->
                    if (file.exists() && file.isFile) {
                        zos.putNextEntry(ZipEntry(entryName))
                        file.inputStream().buffered().use { it.copyTo(zos) }
                        zos.closeEntry()
                        embeddedCount++
                    }
                }
            }

            PDDocument.load(pdfFile).use { document ->
                val info = document.documentInformation
                info.title = manifest.title
                info.creator = "MOBANT Tutorial Slideshow Builder"
                info.subject = "MOBANT Tutorial Repo Package (v${manifest.revision})"
                info.keywords = "mobant,tutorial,repo,uid:${manifest.tutorialUid},rev:${manifest.revision}"
                info.setCustomMetadataValue(TutorialRepoManifest.INFO_KEY_SCHEMA, manifest.schemaVersion)
                info.setCustomMetadataValue(TutorialRepoManifest.INFO_KEY_UID, manifest.tutorialUid)
                info.setCustomMetadataValue(TutorialRepoManifest.INFO_KEY_REVISION, manifest.revision.toString())
                info.setCustomMetadataValue(TutorialRepoManifest.INFO_KEY_HASH, manifest.contentHash)
                info.setCustomMetadataValue(TutorialRepoManifest.INFO_KEY_SLIDE_COUNT, manifest.steps.size.toString())
                info.setCustomMetadataValue(TutorialRepoManifest.INFO_KEY_TITLE, manifest.title)
                document.documentInformation = info

                val namesDict = PDDocumentNameDictionary(document.documentCatalog)
                val efTree = PDEmbeddedFilesNameTreeNode()
                val attachments = linkedMapOf<String, PDComplexFileSpecification>()

                // 1. Embed manifest JSON
                val manifestSpec = PDComplexFileSpecification().apply {
                    file = TutorialRepoManifest.MANIFEST_ENTRY_NAME
                    fileUnicode = TutorialRepoManifest.MANIFEST_ENTRY_NAME
                    val embedded = PDEmbeddedFile(document, ByteArrayInputStream(manifestBytes))
                    embedded.subtype = "application/json"
                    embedded.size = manifestBytes.size
                    embedded.creationDate = Calendar.getInstance()
                    embedded.modDate = Calendar.getInstance()
                    embeddedFile = embedded
                    embeddedFileUnicode = embedded
                    fileDescription = "MOBANT Tutorial Round-Trip Manifest"
                }
                attachments[TutorialRepoManifest.MANIFEST_ENTRY_NAME] = manifestSpec

                // 2. Embed raw lossless slide images zip
                tempAssetsZip.inputStream().buffered().use { zipIn ->
                    val assetsSpec = PDComplexFileSpecification().apply {
                        file = TutorialRepoManifest.ASSETS_ZIP_ENTRY_NAME
                        fileUnicode = TutorialRepoManifest.ASSETS_ZIP_ENTRY_NAME
                        val embedded = PDEmbeddedFile(document, zipIn)
                        embedded.subtype = "application/zip"
                        embedded.size = tempAssetsZip.length().toInt().coerceAtLeast(0)
                        embedded.creationDate = Calendar.getInstance()
                        embedded.modDate = Calendar.getInstance()
                        embeddedFile = embedded
                        embeddedFileUnicode = embedded
                        fileDescription = "MOBANT Original Slide Images Archive"
                    }
                    attachments[TutorialRepoManifest.ASSETS_ZIP_ENTRY_NAME] = assetsSpec

                    efTree.names = attachments
                    namesDict.embeddedFiles = efTree
                    document.documentCatalog.names = namesDict
                    document.save(tempOutPdf)
                }
            }

            if (tempOutPdf.exists() && tempOutPdf.length() > 0L) {
                tempOutPdf.copyTo(pdfFile, overwrite = true)
            }
        } finally {
            tempAssetsZip.delete()
            tempOutPdf.delete()
        }

        return EmbeddedEmbedResult(
            embeddedAssetCount = embeddedCount,
            verifiedManifestBytes = manifestBytes.size,
        )
    }

    fun peekHeader(context: Context, pdfFile: File): PdfManifestHeader? {
        if (!pdfFile.exists() || !pdfFile.isFile) return null
        ensurePdfBoxInit(context)
        return runCatching {
            PDDocument.load(pdfFile).use { doc ->
                extractHeaderFromDoc(doc)
            }
        }.getOrNull()
    }

    fun peekHeaderFromStream(context: Context, inputStream: InputStream): PdfManifestHeader? {
        ensurePdfBoxInit(context)
        return runCatching {
            PDDocument.load(inputStream).use { doc ->
                extractHeaderFromDoc(doc)
            }
        }.getOrNull()
    }

    private fun extractHeaderFromDoc(doc: PDDocument): PdfManifestHeader? {
        val info = doc.documentInformation
        val schema = info.getCustomMetadataValue(TutorialRepoManifest.INFO_KEY_SCHEMA).orEmpty()
        val uid = info.getCustomMetadataValue(TutorialRepoManifest.INFO_KEY_UID).orEmpty()
        if (schema.startsWith("mobant.tutorial.manifest/") && uid.isNotBlank()) {
            return PdfManifestHeader(
                tutorialUid = uid,
                revision = info.getCustomMetadataValue(TutorialRepoManifest.INFO_KEY_REVISION)?.toIntOrNull() ?: 1,
                contentHash = info.getCustomMetadataValue(TutorialRepoManifest.INFO_KEY_HASH).orEmpty(),
                slideCount = info.getCustomMetadataValue(TutorialRepoManifest.INFO_KEY_SLIDE_COUNT)?.toIntOrNull()
                    ?: doc.numberOfPages,
                title = info.getCustomMetadataValue(TutorialRepoManifest.INFO_KEY_TITLE)
                    ?.takeIf { it.isNotBlank() } ?: info.title.orEmpty(),
                schemaVersion = schema,
                pageCount = doc.numberOfPages,
            )
        }
        // Fallback: inspect embedded manifest attachment directly in case metadata was stripped.
        val manifest = readManifestFromDoc(doc) ?: return null
        return PdfManifestHeader(
            tutorialUid = manifest.tutorialUid,
            revision = manifest.revision,
            contentHash = manifest.contentHash,
            slideCount = manifest.steps.size,
            title = manifest.title,
            schemaVersion = manifest.schemaVersion,
            pageCount = doc.numberOfPages,
        )
    }

    fun readEmbeddedManifest(context: Context, pdfFile: File): TutorialRepoManifest? {
        ensurePdfBoxInit(context)
        return runCatching {
            PDDocument.load(pdfFile).use { doc ->
                readManifestFromDoc(doc)
            }
        }.getOrNull()
    }

    fun readManifestFromDoc(doc: PDDocument): TutorialRepoManifest? {
        val namesDict = doc.documentCatalog.names ?: return null
        val efTree = namesDict.embeddedFiles ?: return null
        val fileSpec = findEmbeddedSpec(efTree, TutorialRepoManifest.MANIFEST_ENTRY_NAME) ?: return null
        val embedded = fileSpec.embeddedFileUnicode ?: fileSpec.embeddedFile ?: return null
        val json = embedded.createInputStream().use { it.readBytes().toString(Charsets.UTF_8) }
        return decodeManifest(json)
    }

    fun extractEmbeddedAssetsToDir(
        context: Context,
        pdfFile: File,
        destDir: File,
    ): Map<String, File> {
        ensurePdfBoxInit(context)
        destDir.mkdirs()
        val extracted = mutableMapOf<String, File>()
        val destCanonical = destDir.canonicalFile

        PDDocument.load(pdfFile).use { doc ->
            val namesDict = doc.documentCatalog.names ?: return emptyMap()
            val efTree = namesDict.embeddedFiles ?: return emptyMap()
            val fileSpec = findEmbeddedSpec(efTree, TutorialRepoManifest.ASSETS_ZIP_ENTRY_NAME)
                ?: return emptyMap()
            val embedded = fileSpec.embeddedFileUnicode ?: fileSpec.embeddedFile ?: return emptyMap()

            embedded.createInputStream().buffered().use { rawIn ->
                ZipInputStream(rawIn).use { zis ->
                    while (true) {
                        val entry = zis.nextEntry ?: break
                        if (entry.isDirectory) {
                            zis.closeEntry()
                            continue
                        }
                        val cleanName = entry.name.replace('\\', '/').trimStart('/')
                        if (cleanName.isBlank() || cleanName.contains("..")) {
                            zis.closeEntry()
                            continue
                        }
                        val outFile = File(destDir, cleanName).canonicalFile
                        if (!outFile.path.startsWith(destCanonical.path)) {
                            zis.closeEntry()
                            continue
                        }
                        outFile.parentFile?.mkdirs()
                        outFile.outputStream().buffered().use { out ->
                            zis.copyTo(out)
                        }
                        extracted[cleanName] = outFile
                        zis.closeEntry()
                    }
                }
            }
        }
        return extracted
    }

    private fun findEmbeddedSpec(
        node: PDEmbeddedFilesNameTreeNode,
        targetName: String,
    ): PDComplexFileSpecification? {
        runCatching {
            val map = node.names
            if (map != null && map.containsKey(targetName)) {
                return map[targetName]
            }
            node.kids?.forEach { kid ->
                if (kid is PDEmbeddedFilesNameTreeNode) {
                    findEmbeddedSpec(kid, targetName)?.let { return it }
                }
            }
        }
        return null
    }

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
