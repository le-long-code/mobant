package com.example.data.repository

import android.content.Context
import android.net.Uri
import com.example.core.miniapp.ArtifactKind
import com.example.data.local.WorkspaceArtifactDao
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.storage.WorkspaceStorageEngine
import com.example.data.storage.ZipArchiveExtractor
import com.example.data.storage.ZipArchiveSummary
import com.example.data.storage.ZipExtractionResult
import java.io.File
import java.io.IOException
import com.example.core.session.SessionDefaults
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class MobantArchiveDelegate(
    private val context: Context,
    private val artifactDao: WorkspaceArtifactDao,
    private val storageEngine: WorkspaceStorageEngine,
    private val workspaceIdProvider: () -> Long = { SessionDefaults.DEFAULT_WORKSPACE_ID },
    private val ownerUserIdProvider: () -> Long = { SessionDefaults.DEFAULT_USER_ID },
) {
    suspend fun inspectZipFromUri(zipUri: Uri, archiveFileName: String = "archive.zip"): ZipArchiveSummary? =
        withContext(Dispatchers.IO) {
            runCatching {
                context.contentResolver.openInputStream(zipUri)?.use { input ->
                    ZipArchiveExtractor.inspectArchive(input, archiveFileName)
                }
            }.getOrNull()
        }

    suspend fun inspectWorkspaceZip(artifact: WorkspaceArtifactEntity, password: String? = null): ZipArchiveSummary? =
        withContext(Dispatchers.IO) {
            runCatching {
                val file = storageEngine.resolveFile(artifact.relativePath)
                if (!file.exists()) return@withContext null
                ZipArchiveExtractor.inspectArchiveFile(file, artifact.name, password)
            }.getOrNull()
        }

    suspend fun unzipWorkspaceArtifact(
        artifact: WorkspaceArtifactEntity,
        password: String? = null,
        onProgress: ((Int, String) -> Unit)? = null,
    ): ZipExtractionResult = withContext(Dispatchers.IO) {
        val archiveFile = storageEngine.resolveFile(artifact.relativePath)
        val parentDir = File(storageEngine.rootDir, artifact.folderName).apply { if (!exists()) mkdirs() }
        val result = ZipArchiveExtractor.extractFileToDirectory(
            archiveFile = archiveFile,
            parentDir = parentDir,
            archiveFileName = artifact.name,
            password = password,
            onProgress = onProgress,
        )
        registerExtractedWorkspaceFiles(result, artifact.folderName, artifact.name, "FILES")
        result
    }

    suspend fun unzipUriToWorkspace(
        zipUri: Uri,
        archiveFileName: String,
        targetFolderName: String,
        password: String? = null,
        onProgress: ((Int, String) -> Unit)? = null,
    ): ZipExtractionResult = withContext(Dispatchers.IO) {
        val safeFolder = storageEngine.createFolder(targetFolderName)
        val parentDir = File(storageEngine.rootDir, safeFolder)
        val input = context.contentResolver.openInputStream(zipUri)
            ?: throw IOException("Unable to open selected archive.")
        val result = input.use { rawIn ->
            ZipArchiveExtractor.extractStreamToDirectory(
                inputStream = rawIn,
                parentDir = parentDir,
                archiveFileName = archiveFileName,
                password = password,
                cacheDir = context.cacheDir,
                onProgress = onProgress,
            )
        }
        registerExtractedWorkspaceFiles(result, safeFolder, archiveFileName, "SAF_UNZIP")
        result
    }

    suspend fun unzipUriToSafFolder(
        zipUri: Uri,
        archiveFileName: String,
        destinationTreeUri: Uri,
        password: String? = null,
        onProgress: ((Int, String) -> Unit)? = null,
    ): ZipExtractionResult = withContext(Dispatchers.IO) {
        ZipArchiveExtractor.extractUriToSafFolder(
            context = context,
            zipUri = zipUri,
            archiveFileName = archiveFileName,
            destinationTreeUri = destinationTreeUri,
            password = password,
            onProgress = onProgress,
        )
    }

    private suspend fun registerExtractedWorkspaceFiles(
        result: ZipExtractionResult,
        folderName: String,
        archiveName: String,
        sourceMiniApp: String,
    ) {
        for (item in result.workspaceFiles) {
            val kind = when {
                item.mimeType.startsWith("image/") -> ArtifactKind.PHOTO
                item.mimeType.startsWith("video/") -> ArtifactKind.VIDEO
                item.mimeType.startsWith("text/") || item.mimeType == "application/json" -> ArtifactKind.DOCUMENT
                else -> ArtifactKind.OTHER
            }
            artifactDao.insert(
                WorkspaceArtifactEntity(
                    workspaceId = workspaceIdProvider(),
                    ownerUserId = ownerUserIdProvider(),
                    name = item.displayName,
                    folderName = folderName,
                    relativePath = storageEngine.relativePathFor(item.file),
                    kind = kind.name,
                    mimeType = item.mimeType,
                    sizeBytes = item.sizeBytes,
                    sourceMiniApp = sourceMiniApp,
                    metadataSummary = "Extracted from $archiveName (${result.extractedFolderName}/)",
                    tags = "unzipped,${result.extractedFolderName}",
                ),
            )
        }
    }
}
