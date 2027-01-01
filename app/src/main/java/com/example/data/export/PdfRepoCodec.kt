package com.example.data.export

import android.content.Context
import com.example.capture.SlideLevel
import com.example.capture.SlideOutline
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
import java.util.Calendar
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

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

    fun sha256Bytes(bytes: ByteArray): String = PdfRepoHashAndJson.sha256Bytes(bytes)

    fun sha256File(file: File): String = PdfRepoHashAndJson.sha256File(file)

    fun round4(value: Float?): String = PdfRepoHashAndJson.round4(value)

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
        spatialDx: Int = com.example.capture.SlideSpatial.DEFAULT,
        spatialDy: Int = com.example.capture.SlideSpatial.DEFAULT,
        spatialDz: Int = com.example.capture.SlideSpatial.DEFAULT,
    ): String = PdfRepoHashAndJson.computeStepHash(
        stepUid = stepUid,
        orderIndex = orderIndex,
        stepTitle = stepTitle,
        actionInstruction = actionInstruction,
        focusX = focusX,
        focusY = focusY,
        focusWidth = focusWidth,
        focusHeight = focusHeight,
        isIncluded = isIncluded,
        ocrText = ocrText,
        assetSha256 = assetSha256,
        level = level,
        outlineLevel = outlineLevel,
        isDivider = isDivider,
        spatialDx = spatialDx,
        spatialDy = spatialDy,
        spatialDz = spatialDz,
    )

    fun computeProjectContentHash(
        title: String,
        targetAppName: String,
        captureIntervalMs: Long,
        stepHashesInOrder: List<String>,
    ): String = PdfRepoHashAndJson.computeProjectContentHash(
        title = title,
        targetAppName = targetAppName,
        captureIntervalMs = captureIntervalMs,
        stepHashesInOrder = stepHashesInOrder,
    )

    fun computeLocalProjectHash(
        project: TutorialProjectEntity,
        steps: List<TutorialStepEntity>,
        resolveFile: (String) -> File?,
    ): String = PdfRepoHashAndJson.computeLocalProjectHash(
        project = project,
        steps = steps,
        resolveFile = resolveFile,
    )

    fun encodeManifest(manifest: TutorialRepoManifest): String =
        PdfRepoHashAndJson.encodeManifest(manifest)

    fun decodeManifest(jsonText: String): TutorialRepoManifest? =
        PdfRepoHashAndJson.decodeManifest(jsonText)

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
                    level = local.level,
                    outlineLevel = local.outlineLevel,
                    isDivider = local.isDivider,
                    spatialDx = local.spatialDx,
                    spatialDy = local.spatialDy,
                    spatialDz = local.spatialDz,
                )
                if (incoming.stepHash.isNotEmpty() && localStepHash == incoming.stepHash) {
                    unchanged++
                } else {
                    // Check without orderIndex noise if text/image/focus/level/outline/spatial all match
                    val semanticSame =
                        local.stepTitle.trim() == incoming.stepTitle.trim() &&
                            local.actionInstruction.trim() == incoming.actionInstruction.trim() &&
                            round4(local.focusX) == round4(incoming.focusX) &&
                            round4(local.focusY) == round4(incoming.focusY) &&
                            round4(local.focusWidth) == round4(incoming.focusWidth) &&
                            round4(local.focusHeight) == round4(incoming.focusHeight) &&
                            local.isIncluded == incoming.isIncluded &&
                            SlideLevel.clamp(local.level) == SlideLevel.clamp(incoming.level) &&
                            SlideOutline.clamp(local.outlineLevel) == SlideOutline.clamp(incoming.outlineLevel) &&
                            local.isDivider == incoming.isDivider &&
                            com.example.capture.SlideSpatial.clamp(local.spatialDx) == com.example.capture.SlideSpatial.clamp(incoming.spatialDx) &&
                            com.example.capture.SlideSpatial.clamp(local.spatialDy) == com.example.capture.SlideSpatial.clamp(incoming.spatialDy) &&
                            com.example.capture.SlideSpatial.clamp(local.spatialDz) == com.example.capture.SlideSpatial.clamp(incoming.spatialDz) &&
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
}
