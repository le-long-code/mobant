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
import com.example.core.session.SessionDefaults
import com.example.core.session.SessionManager
import com.example.core.session.WorkspaceSummary
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

@OptIn(ExperimentalCoroutinesApi::class)
class MobantRepository(
    private val context: Context,
    val sessionManager: SessionManager? = null,
) {

    private val database = MobantDatabase.getInstance(context)
    private val artifactDao = database.artifactDao()
    private val pinnedFolderDao = database.pinnedFolderDao()
    private val handoffEventDao = database.handoffEventDao()
    private val imageEditRecipeDao = database.imageEditRecipeDao()
    private val pdfEditRecipeDao = database.pdfEditRecipeDao()

    val storageEngine = WorkspaceStorageEngine(context) {
        sessionManager?.activeSession?.value?.activeWorkspace?.storageSubdir.orEmpty()
    }
    val safFolderManager = SafFolderManager(context)
    private val prefsStore = MobantPreferencesStore(context)
    private val archiveDelegate = MobantArchiveDelegate(
        context = context,
        artifactDao = artifactDao,
        storageEngine = storageEngine,
        workspaceIdProvider = ::activeWorkspaceId,
        ownerUserIdProvider = ::activeUserId,
    )

    val activeWorkspaceIdFlow: Flow<Long> = sessionManager?.activeSession
        ?.map { it.activeWorkspace?.id ?: SessionDefaults.DEFAULT_WORKSPACE_ID }
        ?.distinctUntilChanged()
        ?: flowOf(SessionDefaults.DEFAULT_WORKSPACE_ID)

    fun activeWorkspaceId(): Long =
        sessionManager?.activeSession?.value?.activeWorkspace?.id ?: SessionDefaults.DEFAULT_WORKSPACE_ID

    fun activeUserId(): Long =
        sessionManager?.activeSession?.value?.activeUser?.id ?: SessionDefaults.DEFAULT_USER_ID

    val artifacts: Flow<List<WorkspaceArtifactEntity>> = if (sessionManager == null) {
        artifactDao.observeAll()
    } else {
        activeWorkspaceIdFlow.flatMapLatest { workspaceId ->
            artifactDao.observeForWorkspace(workspaceId)
        }
    }
    val pinnedFolders: Flow<List<PinnedFolderEntity>> = if (sessionManager == null) {
        pinnedFolderDao.observeAll()
    } else {
        activeWorkspaceIdFlow.flatMapLatest { workspaceId ->
            pinnedFolderDao.observeForWorkspace(workspaceId)
        }
    }
    val recentHandoffs: Flow<List<HandoffEventEntity>> = if (sessionManager == null) {
        handoffEventDao.observeRecent()
    } else {
        activeWorkspaceIdFlow.flatMapLatest { workspaceId ->
            handoffEventDao.observeRecentForWorkspace(workspaceId)
        }
    }
    val editedRecipeKeys: Flow<Set<String>> = (if (sessionManager == null) {
        imageEditRecipeDao.observeAll()
    } else {
        activeWorkspaceIdFlow.flatMapLatest { workspaceId ->
            imageEditRecipeDao.observeForWorkspace(workspaceId)
        }
    }).map { list ->
        list.mapTo(HashSet()) { it.sourceKey }
    }
    val pdfEditRecipes: Flow<List<PdfEditRecipeEntity>> = if (sessionManager == null) {
        pdfEditRecipeDao.observeAll()
    } else {
        activeWorkspaceIdFlow.flatMapLatest { workspaceId ->
            pdfEditRecipeDao.observeForWorkspace(workspaceId)
        }
    }

    val activeTargetFolder: Flow<String> = prefsStore.activeTargetFolder
    val darkThemePreference: Flow<Boolean?> = prefsStore.darkThemePreference
    val userProfileState: Flow<UserProfileState> = prefsStore.userProfileState
    val githubRepoSlug: Flow<String> = prefsStore.githubRepoSlug
    val autoCheckUpdates: Flow<Boolean> = prefsStore.autoCheckUpdates
    val lastUpdateCheckAtMs: Flow<Long?> = prefsStore.lastUpdateCheckAtMs
    val videoQualityPreference: Flow<VideoQualityOption> = prefsStore.videoQualityPreference
    val cameraStreamSettingsPreference: Flow<CameraStreamSettings> = prefsStore.cameraStreamSettingsPreference
    val subjectCutoutConfigPreference: Flow<com.example.capture.SubjectCutoutConfig> =
        prefsStore.subjectCutoutConfigPreference

    suspend fun initializeWorkspaceIfNeeded(): List<String> = withContext(Dispatchers.IO) {
        val folders = storageEngine.ensureDefaultFolders()
        val workspaceId = activeWorkspaceId()
        val alreadySeeded = prefsStore.isWorkspaceSeeded()
        if (workspaceId == SessionDefaults.DEFAULT_WORKSPACE_ID &&
            !alreadySeeded &&
            artifactDao.countForWorkspace(workspaceId) == 0
        ) {
            seedMobantStarterArtifacts(artifactDao = artifactDao, storageEngine = storageEngine)
            prefsStore.markWorkspaceSeeded()
        }
        folders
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

    suspend fun setSubjectCutoutConfig(config: com.example.capture.SubjectCutoutConfig) =
        prefsStore.setSubjectCutoutConfig(config)

    suspend fun registerDownloadedApk(
        file: File,
        folderName: String,
        releaseTag: String,
    ): WorkspaceArtifactEntity = withContext(Dispatchers.IO) {
        val entity = WorkspaceArtifactEntity(
            workspaceId = activeWorkspaceId(),
            ownerUserId = activeUserId(),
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
            workspaceId = activeWorkspaceId(),
            ownerUserId = activeUserId(),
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
        val workspaceId = activeWorkspaceId()
        val relPath = storageEngine.relativePathFor(file)
        val existing = artifactDao.getByWorkspaceAndRelativePath(workspaceId, relPath)
        val entity = (existing ?: WorkspaceArtifactEntity(
            workspaceId = workspaceId,
            ownerUserId = activeUserId(),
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
            workspaceId = activeWorkspaceId(),
            ownerUserId = activeUserId(),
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
            workspaceId = activeWorkspaceId(),
            ownerUserId = activeUserId(),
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
            workspaceId = activeWorkspaceId(),
            ownerUserId = activeUserId(),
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
        val entity = PinnedFolderEntity(
            treeUri = persisted.first,
            workspaceId = activeWorkspaceId(),
            displayName = persisted.second,
        )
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
        imageEditRecipeDao.upsert(entity.copy(workspaceId = activeWorkspaceId()))
    }

    suspend fun deleteImageEditRecipe(sourceKey: String) = withContext(Dispatchers.IO) {
        imageEditRecipeDao.deleteBySourceKey(sourceKey)
    }

    suspend fun getPdfEditRecipe(sourceKey: String): PdfEditRecipeEntity? = withContext(Dispatchers.IO) {
        pdfEditRecipeDao.getBySourceKey(sourceKey)
    }

    suspend fun savePdfEditRecipe(entity: PdfEditRecipeEntity) = withContext(Dispatchers.IO) {
        pdfEditRecipeDao.upsert(entity.copy(workspaceId = activeWorkspaceId()))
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

    suspend fun copyArtifactToWorkspace(
        artifact: WorkspaceArtifactEntity,
        targetWorkspace: WorkspaceSummary,
    ): WorkspaceArtifactEntity? = withContext(Dispatchers.IO) {
        val copied = storageEngine.copyFileBetweenWorkspaces(
            sourceRelativePath = artifact.relativePath,
            targetStorageSubdir = targetWorkspace.storageSubdir,
            targetFolderName = artifact.folderName,
        ) ?: return@withContext null
        val now = System.currentTimeMillis()
        val copiedEntity = artifact.copy(
            id = 0L,
            workspaceId = targetWorkspace.id,
            ownerUserId = activeUserId(),
            name = copied.displayName,
            relativePath = copied.relativePath,
            sizeBytes = copied.sizeBytes,
            createdAtEpochMs = now,
            updatedAtEpochMs = now,
        )
        val newId = artifactDao.insert(copiedEntity)
        handoffEventDao.insert(
            HandoffEventEntity(
                workspaceId = targetWorkspace.id,
                ownerUserId = activeUserId(),
                fromMiniApp = "File Manager",
                toMiniApp = targetWorkspace.name,
                actionLabel = "Copied from another workspace",
                artifactName = copied.displayName,
                timestampEpochMs = now,
            ),
        )
        copiedEntity.copy(id = newId)
    }

    suspend fun moveArtifactToWorkspace(
        artifact: WorkspaceArtifactEntity,
        targetWorkspace: WorkspaceSummary,
    ): WorkspaceArtifactEntity? = withContext(Dispatchers.IO) {
        if (artifact.workspaceId == targetWorkspace.id) return@withContext artifact
        val moved = storageEngine.moveFileBetweenWorkspaces(
            sourceRelativePath = artifact.relativePath,
            targetStorageSubdir = targetWorkspace.storageSubdir,
            targetFolderName = artifact.folderName,
        ) ?: return@withContext null
        val now = System.currentTimeMillis()
        val movedEntity = artifact.copy(
            workspaceId = targetWorkspace.id,
            ownerUserId = activeUserId(),
            name = moved.displayName,
            relativePath = moved.relativePath,
            sizeBytes = moved.sizeBytes,
            updatedAtEpochMs = now,
        )
        artifactDao.update(movedEntity)
        handoffEventDao.insert(
            HandoffEventEntity(
                workspaceId = targetWorkspace.id,
                ownerUserId = activeUserId(),
                fromMiniApp = "File Manager",
                toMiniApp = targetWorkspace.name,
                actionLabel = "Moved from another workspace",
                artifactName = moved.displayName,
                timestampEpochMs = now,
            ),
        )
        movedEntity
    }

    suspend fun recordHandoff(
        fromMiniApp: String,
        toMiniApp: String,
        actionLabel: String,
        artifactName: String,
    ) = withContext(Dispatchers.IO) {
        handoffEventDao.insert(
            HandoffEventEntity(
                workspaceId = activeWorkspaceId(),
                ownerUserId = activeUserId(),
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
