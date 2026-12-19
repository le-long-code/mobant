package com.example.data.repository

import android.content.Context
import android.net.Uri
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.BuildConfig
import com.example.core.miniapp.ArtifactKind
import com.example.core.miniapp.MiniAppId
import com.example.core.profile.ProfileFeatureKey
import com.example.core.profile.ProfileFeatureResolver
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
import com.example.data.storage.ZipArchiveExtractor
import com.example.data.storage.ZipArchiveSummary
import com.example.data.storage.ZipExtractionResult
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

private val Context.mobantPrefsDataStore: DataStore<Preferences> by preferencesDataStore(name = "mobant_prefs")

class MobantRepository(private val context: Context) {

    private val database = MobantDatabase.getInstance(context)
    private val artifactDao = database.artifactDao()
    private val pinnedFolderDao = database.pinnedFolderDao()
    private val handoffEventDao = database.handoffEventDao()
    private val imageEditRecipeDao = database.imageEditRecipeDao()
    private val pdfEditRecipeDao = database.pdfEditRecipeDao()

    val storageEngine = WorkspaceStorageEngine(context)
    val safFolderManager = SafFolderManager(context)

    val artifacts: Flow<List<WorkspaceArtifactEntity>> = artifactDao.observeAll()
    val pinnedFolders: Flow<List<PinnedFolderEntity>> = pinnedFolderDao.observeAll()
    val recentHandoffs: Flow<List<HandoffEventEntity>> = handoffEventDao.observeRecent()
    val editedRecipeKeys: Flow<Set<String>> = imageEditRecipeDao.observeAll().map { list ->
        list.mapTo(HashSet()) { it.sourceKey }
    }
    val pdfEditRecipes: Flow<List<PdfEditRecipeEntity>> = pdfEditRecipeDao.observeAll()

    val activeTargetFolder: Flow<String> = context.mobantPrefsDataStore.data.map { prefs ->
        prefs[KEY_ACTIVE_TARGET_FOLDER] ?: WorkspaceStorageEngine.FOLDER_CAPTURES
    }

    val darkThemePreference: Flow<Boolean?> = context.mobantPrefsDataStore.data.map { prefs ->
        prefs[KEY_DARK_THEME_OVERRIDE]
    }

    val userProfileState: Flow<UserProfileState> = context.mobantPrefsDataStore.data.map { prefs ->
        val base = UserProfileLevel.fromStored(prefs[KEY_PROFILE_BASE])
        val overrides = ProfileFeatureResolver.decodeOverrides(prefs[KEY_PROFILE_OVERRIDES])
        val sortByUsage = prefs[KEY_PROFILE_SORT_BY_USAGE] ?: false
        val pinned = ProfileFeatureResolver.decodePinned(prefs[KEY_PROFILE_PINNED_APPS])
        val counts = ProfileFeatureResolver.decodeLaunchCounts(prefs[KEY_PROFILE_LAUNCH_COUNTS])
        UserProfileState(
            baseProfile = base,
            overrides = overrides,
            features = ProfileFeatureResolver.resolve(base, overrides),
            sortByUsage = sortByUsage,
            pinnedMiniApps = pinned,
            launchCounts = counts,
        )
    }

    val githubRepoSlug: Flow<String> = context.mobantPrefsDataStore.data.map { prefs ->
        prefs[KEY_GITHUB_REPO_SLUG]?.takeIf { it.isNotBlank() } ?: BuildConfig.DEFAULT_GITHUB_REPO
    }

    val autoCheckUpdates: Flow<Boolean> = context.mobantPrefsDataStore.data.map { prefs ->
        prefs[KEY_AUTO_CHECK_UPDATES] ?: true
    }

    val lastUpdateCheckAtMs: Flow<Long?> = context.mobantPrefsDataStore.data.map { prefs ->
        prefs[KEY_LAST_UPDATE_CHECK_MS]
    }

    val videoQualityPreference: Flow<com.example.core.camera.VideoQualityOption> =
        context.mobantPrefsDataStore.data.map { prefs ->
            com.example.core.camera.VideoQualityOption.fromStored(prefs[KEY_CAMERA_VIDEO_QUALITY])
        }

    val cameraStreamSettingsPreference: Flow<com.example.core.camera.CameraStreamSettings> =
        context.mobantPrefsDataStore.data.map { prefs ->
            com.example.core.camera.CameraStreamSettings(
                resolution = prefs[KEY_STREAM_RESOLUTION]?.let { raw ->
                    com.example.core.camera.StreamResolutionPreset.entries.firstOrNull { it.name == raw }
                } ?: com.example.core.camera.StreamResolutionPreset.HD_720P,
                aspectRatio = prefs[KEY_STREAM_ASPECT_RATIO]?.let { raw ->
                    com.example.core.camera.StreamAspectRatio.entries.firstOrNull { it.name == raw }
                } ?: com.example.core.camera.StreamAspectRatio.RATIO_16_9,
                sensitivity = com.example.core.camera.FrameSensitivity.fromStored(prefs[KEY_STREAM_SENSITIVITY]),
                outputFormat = com.example.core.camera.FrameOutputFormat.fromStored(prefs[KEY_STREAM_FORMAT]),
                mirrorFrontCamera = prefs[KEY_STREAM_MIRROR_FRONT] ?: true,
            )
        }

    suspend fun initializeWorkspaceIfNeeded(): List<String> = withContext(Dispatchers.IO) {
        val folders = storageEngine.ensureDefaultFolders()
        val prefs = context.mobantPrefsDataStore.data.first()
        val alreadySeeded = prefs[KEY_WORKSPACE_SEEDED] == true
        if (!alreadySeeded && artifactDao.count() == 0) {
            seedStarterArtifacts()
            context.mobantPrefsDataStore.edit { it[KEY_WORKSPACE_SEEDED] = true }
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
        context.mobantPrefsDataStore.edit { it[KEY_ACTIVE_TARGET_FOLDER] = safe }
    }

    suspend fun setDarkThemeOverride(dark: Boolean?) {
        context.mobantPrefsDataStore.edit { prefs ->
            if (dark == null) {
                prefs.remove(KEY_DARK_THEME_OVERRIDE)
            } else {
                prefs[KEY_DARK_THEME_OVERRIDE] = dark
            }
        }
    }

    suspend fun setGithubRepoSlug(slug: String) {
        context.mobantPrefsDataStore.edit { prefs ->
            if (slug.isBlank()) {
                prefs.remove(KEY_GITHUB_REPO_SLUG)
            } else {
                prefs[KEY_GITHUB_REPO_SLUG] = slug.trim()
            }
        }
    }

    suspend fun setAutoCheckUpdates(enabled: Boolean) {
        context.mobantPrefsDataStore.edit { prefs ->
            prefs[KEY_AUTO_CHECK_UPDATES] = enabled
        }
    }

    suspend fun setLastUpdateCheckAtMs(epochMs: Long) {
        context.mobantPrefsDataStore.edit { prefs ->
            prefs[KEY_LAST_UPDATE_CHECK_MS] = epochMs
        }
    }

    suspend fun setVideoQuality(option: com.example.core.camera.VideoQualityOption) {
        context.mobantPrefsDataStore.edit { prefs ->
            prefs[KEY_CAMERA_VIDEO_QUALITY] = option.name
        }
    }

    suspend fun setCameraStreamSettings(settings: com.example.core.camera.CameraStreamSettings) {
        context.mobantPrefsDataStore.edit { prefs ->
            prefs[KEY_STREAM_RESOLUTION] = settings.resolution.name
            prefs[KEY_STREAM_ASPECT_RATIO] = settings.aspectRatio.name
            prefs[KEY_STREAM_SENSITIVITY] = settings.sensitivity.name
            prefs[KEY_STREAM_FORMAT] = settings.outputFormat.name
            prefs[KEY_STREAM_MIRROR_FRONT] = settings.mirrorFrontCamera
        }
    }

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
            ?: throw java.io.IOException("Unable to open selected archive.")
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

    suspend fun setBaseProfile(level: UserProfileLevel, clearOverrides: Boolean = true) {
        context.mobantPrefsDataStore.edit { prefs ->
            prefs[KEY_PROFILE_BASE] = level.name
            if (clearOverrides) {
                prefs.remove(KEY_PROFILE_OVERRIDES)
            }
        }
    }

    suspend fun restoreProfileSnapshot(
        level: UserProfileLevel,
        overrides: Map<ProfileFeatureKey, Boolean>,
    ) {
        context.mobantPrefsDataStore.edit { prefs ->
            prefs[KEY_PROFILE_BASE] = level.name
            if (overrides.isEmpty()) {
                prefs.remove(KEY_PROFILE_OVERRIDES)
            } else {
                prefs[KEY_PROFILE_OVERRIDES] = ProfileFeatureResolver.encodeOverrides(overrides)
            }
        }
    }

    suspend fun setProfileOverride(key: ProfileFeatureKey, value: Boolean) {
        context.mobantPrefsDataStore.edit { prefs ->
            val base = UserProfileLevel.fromStored(prefs[KEY_PROFILE_BASE])
            val current = ProfileFeatureResolver.decodeOverrides(prefs[KEY_PROFILE_OVERRIDES]).toMutableMap()
            if (value == key.defaultFor(base)) {
                current.remove(key)
            } else {
                current[key] = value
            }
            if (current.isEmpty()) {
                prefs.remove(KEY_PROFILE_OVERRIDES)
            } else {
                prefs[KEY_PROFILE_OVERRIDES] = ProfileFeatureResolver.encodeOverrides(current)
            }
        }
    }

    suspend fun resetProfileOverrides() {
        context.mobantPrefsDataStore.edit { prefs ->
            prefs.remove(KEY_PROFILE_OVERRIDES)
        }
    }

    suspend fun setSortMiniAppsByUsage(enabled: Boolean) {
        context.mobantPrefsDataStore.edit { prefs ->
            prefs[KEY_PROFILE_SORT_BY_USAGE] = enabled
        }
    }

    suspend fun togglePinnedMiniApp(id: MiniAppId) {
        context.mobantPrefsDataStore.edit { prefs ->
            val current = ProfileFeatureResolver.decodePinned(prefs[KEY_PROFILE_PINNED_APPS]).toMutableSet()
            if (!current.add(id)) {
                current.remove(id)
            }
            if (current.isEmpty()) {
                prefs.remove(KEY_PROFILE_PINNED_APPS)
            } else {
                prefs[KEY_PROFILE_PINNED_APPS] = ProfileFeatureResolver.encodePinned(current)
            }
        }
    }

    suspend fun incrementMiniAppLaunchCount(id: MiniAppId) {
        if (id == MiniAppId.HUB || id == MiniAppId.PROFILE_SETTINGS) return
        context.mobantPrefsDataStore.edit { prefs ->
            val current = ProfileFeatureResolver.decodeLaunchCounts(prefs[KEY_PROFILE_LAUNCH_COUNTS]).toMutableMap()
            current[id] = (current[id] ?: 0) + 1
            prefs[KEY_PROFILE_LAUNCH_COUNTS] = ProfileFeatureResolver.encodeLaunchCounts(current)
        }
    }

    companion object {
        private val KEY_WORKSPACE_SEEDED = booleanPreferencesKey("workspace_seeded_v1")
        private val KEY_ACTIVE_TARGET_FOLDER = stringPreferencesKey("active_target_folder")
        private val KEY_DARK_THEME_OVERRIDE = booleanPreferencesKey("dark_theme_override")
        private val KEY_GITHUB_REPO_SLUG = stringPreferencesKey("github_repo_slug")
        private val KEY_AUTO_CHECK_UPDATES = booleanPreferencesKey("auto_check_updates")
        private val KEY_LAST_UPDATE_CHECK_MS = longPreferencesKey("last_update_check_ms")
        private val KEY_CAMERA_VIDEO_QUALITY = stringPreferencesKey("camera_video_quality")
        private val KEY_STREAM_RESOLUTION = stringPreferencesKey("stream_resolution")
        private val KEY_STREAM_ASPECT_RATIO = stringPreferencesKey("stream_aspect_ratio")
        private val KEY_STREAM_SENSITIVITY = stringPreferencesKey("stream_sensitivity")
        private val KEY_STREAM_FORMAT = stringPreferencesKey("stream_format")
        private val KEY_STREAM_MIRROR_FRONT = booleanPreferencesKey("stream_mirror_front")
        private val KEY_PROFILE_BASE = stringPreferencesKey("profile_base_level")
        private val KEY_PROFILE_OVERRIDES = stringPreferencesKey("profile_overrides_kv")
        private val KEY_PROFILE_SORT_BY_USAGE = booleanPreferencesKey("profile_sort_by_usage")
        private val KEY_PROFILE_PINNED_APPS = stringPreferencesKey("profile_pinned_apps")
        private val KEY_PROFILE_LAUNCH_COUNTS = stringPreferencesKey("profile_launch_counts")
    }
}
