package com.example.data.repository

import android.content.Context
import android.net.Uri
import com.example.core.camera.CameraStreamSettings
import com.example.core.camera.VideoQualityOption
import com.example.core.miniapp.ArtifactKind
import com.example.core.miniapp.MiniAppId
import com.example.core.profile.ProfileFeatureKey
import com.example.core.profile.UserProfileLevel
import com.example.core.profile.UserProfileState
import com.example.data.local.HandoffEventEntity
import com.example.data.local.ImageEditRecipeEntity
import com.example.data.local.MobantDatabase
import com.example.data.local.PdfEditRecipeEntity
import com.example.data.local.PinnedFolderEntity
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.storage.SafEntry
import com.example.data.storage.SafFolderManager
import com.example.data.storage.WorkspaceStorageEngine
import com.example.data.storage.ZipArchiveSummary
import com.example.data.storage.ZipExtractionResult
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class MobantRepository(private val context: Context) {

    private val database = MobantDatabase.getInstance(context)
    private val artifactDao = database.artifactDao()
    private val pinnedFolderDao = database.pinnedFolderDao()
    private val handoffEventDao = database.handoffEventDao()
    private val imageEditRecipeDao = database.imageEditRecipeDao()
    private val pdfEditRecipeDao = database.pdfEditRecipeDao()

    val storageEngine = WorkspaceStorageEngine(context)
    val safFolderManager = SafFolderManager(context)
    private val prefsStore = MobantPreferencesStore(context)
    private val archiveDelegate = MobantArchiveDelegate(
        context = context,
        artifactDao = artifactDao,
        storageEngine = storageEngine,
    )

    val artifacts: Flow<List<WorkspaceArtifactEntity>> = artifactDao.observeAll()
    val pinnedFolders: Flow<List<PinnedFolderEntity>> = pinnedFolderDao.observeAll()
    val recentHandoffs: Flow<List<HandoffEventEntity>> = handoffEventDao.observeRecent()
    val editedRecipeKeys: Flow<Set<String>> = imageEditRecipeDao.observeAll().map { list ->
        list.mapTo(HashSet()) { it.sourceKey }
    }
    val pdfEditRecipes: Flow<List<PdfEditRecipeEntity>> = pdfEditRecipeDao.observeAll()

    val activeTargetFolder: Flow<String> = prefsStore.activeTargetFolder
    val darkThemePreference: Flow<Boolean?> = prefsStore.darkThemePreference
    val userProfileState: Flow<UserProfileState> = prefsStore.userProfileState
    val githubRepoSlug: Flow<String> = prefsStore.githubRepoSlug
    val autoCheckUpdates: Flow<Boolean> = prefsStore.autoCheckUpdates
    val lastUpdateCheckAtMs: Flow<Long?> = prefsStore.lastUpdateCheckAtMs
    val videoQualityPreference: Flow<VideoQualityOption> = prefsStore.videoQualityPreference
    val cameraStreamSettingsPreference: Flow<CameraStreamSettings> = prefsStore.cameraStreamSettingsPreference

    suspend fun initializeWorkspaceIfNeeded(): List<String> = withContext(Dispatchers.IO) {
        val folders = storageEngine.ensureDefaultFolders()
        val alreadySeeded = prefsStore.isWorkspaceSeeded()
        if (!alreadySeeded && artifactDao.count() == 0) {
            seedStarterArtifacts()
            prefsStore.markWorkspaceSeeded()
        }
        folders
    }

    private suspend fun seedStarterArtifacts() {
        val manifestJson = """
            {
              "workspace": "MOBANT",
              "version": "1.0.0",
              "targetSdk": 37,
              "miniApps": [
                { "id": "camera", "capabilities": ["photo", "video", "qr_decode"] },
                { "id": "files", "capabilities": ["scoped_workspace", "saf_tree", "photo_picker"] },
                { "id": "docs", "capabilities": ["apk_install_guide", "user_docs", "developer_docs", "agent_contract"] }
              ],
              "handoffProtocol": "WorkspaceHandoff/v1"
            }
        """.trimIndent()
        val manifestFile = storageEngine.writeTextFile(
            WorkspaceStorageEngine.FOLDER_NOTES,
            "mobant_manifest.json",
            manifestJson,
        )
        artifactDao.insert(
            WorkspaceArtifactEntity(
                name = manifestFile.name,
                folderName = WorkspaceStorageEngine.FOLDER_NOTES,
                relativePath = storageEngine.relativePathFor(manifestFile),
                kind = ArtifactKind.DOCUMENT.name,
                mimeType = "application/json",
                sizeBytes = manifestFile.length(),
                sourceMiniApp = "SYSTEM",
                metadataSummary = "MOBANT mini-app capability manifest and handoff schema",
                tags = "manifest,agent,schema",
            ),
        )

        val briefMd = """
            # MOBANT Agent-Native Brief

            Welcome to your local **MOBANT Workspace**.
            - Capture photos, videos, or QR payloads in **Camera** and inspect them here immediately.
            - Pin external tablet folders using the **Mount Tablet Folder (SAF)** button.
            - Edit JSON or Markdown files inline, or share them via Android Sharesheet.
        """.trimIndent()
        val briefFile = storageEngine.writeTextFile(
            WorkspaceStorageEngine.FOLDER_NOTES,
            "welcome_agent_brief.md",
            briefMd,
        )
        artifactDao.insert(
            WorkspaceArtifactEntity(
                name = briefFile.name,
                folderName = WorkspaceStorageEngine.FOLDER_NOTES,
                relativePath = storageEngine.relativePathFor(briefFile),
                kind = ArtifactKind.DOCUMENT.name,
                mimeType = "text/markdown",
                sizeBytes = briefFile.length(),
                sourceMiniApp = "SYSTEM",
                metadataSummary = "Quick-start workspace note for tablet operators and AI agents",
                tags = "guide,markdown",
            ),
        )
    }

    suspend fun setActiveTargetFolder(folderName: String) {
        val safe = storageEngine.createFolder(folderName)
        prefsStore.setActiveTargetFolderValue(safe)
    }

    suspend fun setDarkThemeOverride(dark: Boolean?) = prefsStore.setDarkThemeOverride(dark)

    suspend fun setGithubRepoSlug(slug: String) = prefsStore.setGithubRepoSlug(slug)

    suspend fun setAutoCheckUpdates(enabled: Boolean) = prefsStore.setAutoCheckUpdates(enabled)

    suspend fun setLastUpdateCheckAtMs(epochMs: Long) = prefsStore.setLastUpdateCheckAtMs(epochMs)

    suspend fun setVideoQuality(option: VideoQualityOption) = prefsStore.setVideoQuality(option)

    suspend fun setCameraStreamSettings(settings: CameraStreamSettings) =
        prefsStore.setCameraStreamSettings(settings)

    suspend fun registerDownloadedApk(
        file: File,
        folderName: String,
        releaseTag: String,
    ): WorkspaceArtifactEntity = withContext(Dispatchers.IO) {
        val entity = WorkspaceArtifactEntity(
            name = file.name,
            folderName = folderName,
            relativePath = storageEngine.relativePathFor(file),
            kind = ArtifactKind.OTHER.name,
            mimeType = "application/vnd.android.package-archive",
            sizeBytes = file.length(),
            sourceMiniApp = "UPDATES",
            metadataSummary = "GitHub Release APK ($releaseTag)",
            tags = "apk,update,$releaseTag",
        )
        val id = artifactDao.insert(entity)
        entity.copy(id = id)
    }

    suspend fun listWorkspaceFolders(): List<String> = withContext(Dispatchers.IO) {
        storageEngine.listFolders()
    }

    suspend fun createWorkspaceFolder(name: String): String = withContext(Dispatchers.IO) {
        storageEngine.createFolder(name)
    }

    suspend fun createPhotoTargetFile(folderName: String): File = withContext(Dispatchers.IO) {
        val ts = System.currentTimeMillis()
        storageEngine.createTargetFile(folderName, "IMG_$ts.jpg")
    }

    suspend fun createVideoTargetFile(folderName: String): File = withContext(Dispatchers.IO) {
        val ts = System.currentTimeMillis()
        storageEngine.createTargetFile(folderName, "VID_$ts.mp4")
    }

    suspend fun registerCapturedMedia(
        file: File,
        folderName: String,
        kind: ArtifactKind,
        mimeType: String,
        summary: String,
        tags: String,
    ): WorkspaceArtifactEntity = withContext(Dispatchers.IO) {
        val entity = WorkspaceArtifactEntity(
            name = file.name,
            folderName = folderName,
            relativePath = storageEngine.relativePathFor(file),
            kind = kind.name,
            mimeType = mimeType,
            sizeBytes = file.length(),
            sourceMiniApp = "CAMERA",
            metadataSummary = summary,
            tags = tags,
        )
        val id = artifactDao.insert(entity)
        entity.copy(id = id)
    }

    suspend fun registerExistingWorkspaceFile(
        file: File,
        folderName: String,
        kind: ArtifactKind,
        mimeType: String,
        sourceMiniApp: String,
        metadataSummary: String,
        tags: String,
    ): WorkspaceArtifactEntity = withContext(Dispatchers.IO) {
        val relPath = storageEngine.relativePathFor(file)
        val existing = artifactDao.getByRelativePath(relPath)
        val entity = (existing ?: WorkspaceArtifactEntity(
            name = file.name,
            folderName = folderName,
            relativePath = relPath,
            kind = kind.name,
            mimeType = mimeType,
            sizeBytes = file.length(),
            sourceMiniApp = sourceMiniApp,
            metadataSummary = metadataSummary,
            tags = tags,
        )).copy(
            sizeBytes = file.length(),
            metadataSummary = metadataSummary,
            tags = tags,
            updatedAtEpochMs = System.currentTimeMillis(),
        )
        val id = artifactDao.insert(entity)
        entity.copy(id = id)
    }

    suspend fun saveQrArtifact(
        folderName: String,
        rawPayload: String,
        formatName: String,
        payloadType: String,
    ): WorkspaceArtifactEntity = withContext(Dispatchers.IO) {
        val ts = System.currentTimeMillis()
        val escaped = rawPayload
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
        val jsonContent = """
            {
              "schema": "mobant.qr.v1",
              "capturedAtEpochMs": $ts,
              "format": "$formatName",
              "payloadType": "$payloadType",
              "rawPayload": "$escaped"
            }
        """.trimIndent()
        val file = storageEngine.writeTextFile(folderName, "QR_$ts.json", jsonContent)
        val summary = rawPayload.take(120)
        val entity = WorkspaceArtifactEntity(
            name = file.name,
            folderName = folderName,
            relativePath = storageEngine.relativePathFor(file),
            kind = ArtifactKind.QR_ARTIFACT.name,
            mimeType = "application/json",
            sizeBytes = file.length(),
            sourceMiniApp = "CAMERA",
            metadataSummary = summary,
            tags = "qr,$payloadType",
        )
        val id = artifactDao.insert(entity)
        entity.copy(id = id)
    }

    suspend fun createTextArtifact(
        folderName: String,
        fileName: String,
        content: String,
    ): WorkspaceArtifactEntity = withContext(Dispatchers.IO) {
        val normalizedName = if (fileName.contains('.')) fileName else "$fileName.md"
        val mime = when {
            normalizedName.endsWith(".json", ignoreCase = true) -> "application/json"
            normalizedName.endsWith(".md", ignoreCase = true) -> "text/markdown"
            else -> "text/plain"
        }
        val file = storageEngine.writeTextFile(folderName, normalizedName, content)
        val entity = WorkspaceArtifactEntity(
            name = file.name,
            folderName = folderName,
            relativePath = storageEngine.relativePathFor(file),
            kind = ArtifactKind.DOCUMENT.name,
            mimeType = mime,
            sizeBytes = file.length(),
            sourceMiniApp = "FILES",
            metadataSummary = content.lineSequence().firstOrNull()?.take(100) ?: "Text document",
            tags = "doc",
        )
        val id = artifactDao.insert(entity)
        entity.copy(id = id)
    }

    suspend fun importFromUri(sourceUri: Uri, folderName: String): WorkspaceArtifactEntity? = withContext(Dispatchers.IO) {
        val copied = storageEngine.copyFromUri(sourceUri, folderName) ?: return@withContext null
        val kind = when {
            copied.mimeType.startsWith("image/") -> ArtifactKind.PHOTO
            copied.mimeType.startsWith("video/") -> ArtifactKind.VIDEO
            copied.mimeType.startsWith("text/") || copied.mimeType == "application/json" -> ArtifactKind.DOCUMENT
            else -> ArtifactKind.OTHER
        }
        val entity = WorkspaceArtifactEntity(
            name = copied.displayName,
            folderName = folderName,
            relativePath = copied.relativePath,
            kind = kind.name,
            mimeType = copied.mimeType,
            sizeBytes = copied.sizeBytes,
            sourceMiniApp = "IMPORT",
            metadataSummary = "Imported via Android system picker",
            tags = "imported",
        )
        val id = artifactDao.insert(entity)
        entity.copy(id = id)
    }

    suspend fun readWorkspaceText(relativePath: String): String = withContext(Dispatchers.IO) {
        storageEngine.readTextFile(relativePath)
    }

    suspend fun updateWorkspaceText(artifact: WorkspaceArtifactEntity, newContent: String): WorkspaceArtifactEntity =
        withContext(Dispatchers.IO) {
            val file = storageEngine.overwriteTextFile(artifact.relativePath, newContent)
            val updated = artifact.copy(
                sizeBytes = file.length(),
                metadataSummary = newContent.lineSequence().firstOrNull()?.take(100) ?: artifact.metadataSummary,
                updatedAtEpochMs = System.currentTimeMillis(),
            )
            artifactDao.update(updated)
            updated
        }

    suspend fun renameWorkspaceArtifact(artifact: WorkspaceArtifactEntity, newName: String): WorkspaceArtifactEntity? =
        withContext(Dispatchers.IO) {
            val renamed = storageEngine.renameFile(artifact.relativePath, newName) ?: return@withContext null
            val updated = artifact.copy(
                name = renamed.name,
                relativePath = storageEngine.relativePathFor(renamed),
                updatedAtEpochMs = System.currentTimeMillis(),
            )
            artifactDao.update(updated)
            updated
        }

    suspend fun deleteWorkspaceArtifact(artifact: WorkspaceArtifactEntity): Boolean = withContext(Dispatchers.IO) {
        val deleted = storageEngine.deleteFile(artifact.relativePath)
        if (deleted) {
            artifactDao.deleteById(artifact.id)
        }
        deleted
    }

    suspend fun pinSafFolder(treeUri: Uri): PinnedFolderEntity? = withContext(Dispatchers.IO) {
        val persisted = safFolderManager.persistTreePermission(treeUri) ?: return@withContext null
        val entity = PinnedFolderEntity(treeUri = persisted.first, displayName = persisted.second)
        pinnedFolderDao.upsert(entity)
        entity
    }

    suspend fun unpinSafFolder(treeUri: String) = withContext(Dispatchers.IO) {
        safFolderManager.releaseTreePermission(treeUri)
        pinnedFolderDao.deleteByUri(treeUri)
    }

    suspend fun listSafEntries(treeUri: String, subFolderUri: String? = null): List<SafEntry> =
        withContext(Dispatchers.IO) {
            safFolderManager.listChildren(treeUri, subFolderUri)
        }

    suspend fun readSafText(fileUri: String): String = withContext(Dispatchers.IO) {
        safFolderManager.readTextContent(fileUri)
    }

    suspend fun copyArtifactToSafFolder(
        artifact: WorkspaceArtifactEntity,
        targetTreeUri: String,
    ): SafEntry? = withContext(Dispatchers.IO) {
        val file = storageEngine.resolveFile(artifact.relativePath)
        safFolderManager.copyWorkspaceFileIntoSaf(file, targetTreeUri, artifact.name, artifact.mimeType)
    }

    suspend fun deleteSafEntry(fileUri: String): Boolean = withContext(Dispatchers.IO) {
        safFolderManager.deleteDocument(fileUri)
    }

    suspend fun updateArtifactSizeAndTimestamp(
        artifact: WorkspaceArtifactEntity,
        newSizeBytes: Long,
    ): WorkspaceArtifactEntity = withContext(Dispatchers.IO) {
        val updated = artifact.copy(
            sizeBytes = newSizeBytes,
            updatedAtEpochMs = System.currentTimeMillis(),
        )
        artifactDao.update(updated)
        updated
    }

    suspend fun updateArtifactSizeById(artifactId: Long, newSizeBytes: Long) = withContext(Dispatchers.IO) {
        val existing = artifactDao.getById(artifactId) ?: return@withContext
        artifactDao.update(
            existing.copy(
                sizeBytes = newSizeBytes,
                updatedAtEpochMs = System.currentTimeMillis(),
            ),
        )
    }

    suspend fun getImageEditRecipe(sourceKey: String): ImageEditRecipeEntity? = withContext(Dispatchers.IO) {
        imageEditRecipeDao.getBySourceKey(sourceKey)
    }

    suspend fun saveImageEditRecipe(entity: ImageEditRecipeEntity) = withContext(Dispatchers.IO) {
        imageEditRecipeDao.upsert(entity)
    }

    suspend fun deleteImageEditRecipe(sourceKey: String) = withContext(Dispatchers.IO) {
        imageEditRecipeDao.deleteBySourceKey(sourceKey)
    }

    suspend fun getPdfEditRecipe(sourceKey: String): PdfEditRecipeEntity? = withContext(Dispatchers.IO) {
        pdfEditRecipeDao.getBySourceKey(sourceKey)
    }

    suspend fun savePdfEditRecipe(entity: PdfEditRecipeEntity) = withContext(Dispatchers.IO) {
        pdfEditRecipeDao.upsert(entity)
    }

    suspend fun deletePdfEditRecipe(sourceKey: String) = withContext(Dispatchers.IO) {
        pdfEditRecipeDao.deleteBySourceKey(sourceKey)
    }

    suspend fun inspectZipFromUri(zipUri: Uri, archiveFileName: String = "archive.zip"): ZipArchiveSummary? =
        archiveDelegate.inspectZipFromUri(zipUri = zipUri, archiveFileName = archiveFileName)

    suspend fun inspectWorkspaceZip(artifact: WorkspaceArtifactEntity, password: String? = null): ZipArchiveSummary? =
        archiveDelegate.inspectWorkspaceZip(artifact = artifact, password = password)

    suspend fun unzipWorkspaceArtifact(
        artifact: WorkspaceArtifactEntity,
        password: String? = null,
        onProgress: ((Int, String) -> Unit)? = null,
    ): ZipExtractionResult = archiveDelegate.unzipWorkspaceArtifact(
        artifact = artifact,
        password = password,
        onProgress = onProgress,
    )

    suspend fun unzipUriToWorkspace(
        zipUri: Uri,
        archiveFileName: String,
        targetFolderName: String,
        password: String? = null,
        onProgress: ((Int, String) -> Unit)? = null,
    ): ZipExtractionResult = archiveDelegate.unzipUriToWorkspace(
        zipUri = zipUri,
        archiveFileName = archiveFileName,
        targetFolderName = targetFolderName,
        password = password,
        onProgress = onProgress,
    )

    suspend fun unzipUriToSafFolder(
        zipUri: Uri,
        archiveFileName: String,
        destinationTreeUri: Uri,
        password: String? = null,
        onProgress: ((Int, String) -> Unit)? = null,
    ): ZipExtractionResult = archiveDelegate.unzipUriToSafFolder(
        zipUri = zipUri,
        archiveFileName = archiveFileName,
        destinationTreeUri = destinationTreeUri,
        password = password,
        onProgress = onProgress,
    )

    suspend fun recordHandoff(
        fromMiniApp: String,
        toMiniApp: String,
        actionLabel: String,
        artifactName: String,
    ) = withContext(Dispatchers.IO) {
        handoffEventDao.insert(
            HandoffEventEntity(
                fromMiniApp = fromMiniApp,
                toMiniApp = toMiniApp,
                actionLabel = actionLabel,
                artifactName = artifactName,
            ),
        )
    }

    suspend fun setBaseProfile(level: UserProfileLevel, clearOverrides: Boolean = true) =
        prefsStore.setBaseProfile(level = level, clearOverrides = clearOverrides)

    suspend fun restoreProfileSnapshot(
        level: UserProfileLevel,
        overrides: Map<ProfileFeatureKey, Boolean>,
    ) = prefsStore.restoreProfileSnapshot(level = level, overrides = overrides)

    suspend fun setProfileOverride(key: ProfileFeatureKey, value: Boolean) =
        prefsStore.setProfileOverride(key = key, value = value)

    suspend fun resetProfileOverrides() = prefsStore.resetProfileOverrides()

    suspend fun setSortMiniAppsByUsage(enabled: Boolean) = prefsStore.setSortMiniAppsByUsage(enabled)

    suspend fun togglePinnedMiniApp(id: MiniAppId) = prefsStore.togglePinnedMiniApp(id)

    suspend fun incrementMiniAppLaunchCount(id: MiniAppId) = prefsStore.incrementMiniAppLaunchCount(id)
}
