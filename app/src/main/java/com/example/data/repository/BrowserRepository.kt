package com.example.data.repository

import android.content.Context
import com.example.data.browser.BrowserDomInspectorUtils
import com.example.data.browser.BrowserDomTileStitcher
import com.example.data.browser.BrowserDownloadEngine
import com.example.data.browser.BrowserDownloadOutcome
import com.example.data.browser.BrowserManualComposerStitcher
import com.example.data.browser.BrowserTiledImageGroup
import com.example.data.browser.BrowserTiledImageStitcher
import com.example.data.browser.BrowserTiledImageUtils
import com.example.data.browser.BrowserUrlAndMediaUtils
import com.example.data.browser.DomContainerComposition
import com.example.data.browser.DomStitchProgress
import com.example.data.browser.ManualStitchProgress
import com.example.data.browser.ManualTileComposerSession
import com.example.data.browser.TilePatternPreset
import com.example.data.browser.TileStitchOutcome
import com.example.data.browser.TileStitchProgress
import android.graphics.Bitmap
import android.net.Uri
import com.example.data.browser.BrowserTileReferenceMatcher
import com.example.data.browser.ReferenceMatchProgress
import com.example.data.browser.ReferenceMatchResult
import com.example.data.browser.SavedDomRenderReference
import java.io.File
import kotlinx.coroutines.flow.first
import com.example.core.session.SessionDefaults
import com.example.core.session.SessionManager
import com.example.data.local.BrowserBookmarkEntity
import com.example.data.local.BrowserDownloadEntity
import com.example.data.local.MobantDatabase
import com.example.data.storage.WorkspaceStorageEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/**
 * Repository encapsulating Room bookmarks/downloads persistence and OkHttp media streaming
 * for the Browser mini-app.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BrowserRepository(
    context: Context,
    database: MobantDatabase = MobantDatabase.getInstance(context),
    private val sessionManager: SessionManager? = null,
    val storageEngine: WorkspaceStorageEngine = WorkspaceStorageEngine(context) {
        sessionManager?.activeSession?.value?.activeWorkspace?.storageSubdir.orEmpty()
    },
) {
    private val appContext = context.applicationContext
    private val bookmarkDao = database.browserBookmarkDao()
    private val downloadDao = database.browserDownloadDao()
    private val artifactDao = database.artifactDao()

    private fun activeWorkspaceId(): Long =
        sessionManager?.activeSession?.value?.activeWorkspace?.id ?: SessionDefaults.DEFAULT_WORKSPACE_ID

    private fun activeUserId(): Long =
        sessionManager?.activeSession?.value?.activeUser?.id ?: SessionDefaults.DEFAULT_USER_ID

    private val downloadEngine = BrowserDownloadEngine(
        storageEngine = storageEngine,
        artifactDao = artifactDao,
        downloadDao = downloadDao,
        workspaceIdProvider = ::activeWorkspaceId,
        ownerUserIdProvider = ::activeUserId,
    )
    private val tiledImageStitcher = BrowserTiledImageStitcher(
        storageEngine = storageEngine,
        artifactDao = artifactDao,
        downloadDao = downloadDao,
        workspaceIdProvider = ::activeWorkspaceId,
        ownerUserIdProvider = ::activeUserId,
    )
    private val domTileStitcher = BrowserDomTileStitcher(
        storageEngine = storageEngine,
        artifactDao = artifactDao,
        downloadDao = downloadDao,
        workspaceIdProvider = ::activeWorkspaceId,
        ownerUserIdProvider = ::activeUserId,
    )
    private val manualComposerStitcher = BrowserManualComposerStitcher(
        storageEngine = storageEngine,
        artifactDao = artifactDao,
        downloadDao = downloadDao,
        workspaceIdProvider = ::activeWorkspaceId,
        ownerUserIdProvider = ::activeUserId,
    )
    private val preferencesStore = MobantPreferencesStore(context.applicationContext)

    val bookmarks: Flow<List<BrowserBookmarkEntity>> = if (sessionManager == null) {
        bookmarkDao.observeAll()
    } else {
        sessionManager.activeSession
            .map { it.activeWorkspace?.id ?: SessionDefaults.DEFAULT_WORKSPACE_ID }
            .distinctUntilChanged()
            .flatMapLatest { workspaceId -> bookmarkDao.observeForWorkspace(workspaceId) }
    }
    val downloads: Flow<List<BrowserDownloadEntity>> = if (sessionManager == null) {
        downloadDao.observeAll()
    } else {
        sessionManager.activeSession
            .map { it.activeWorkspace?.id ?: SessionDefaults.DEFAULT_WORKSPACE_ID }
            .distinctUntilChanged()
            .flatMapLatest { workspaceId -> downloadDao.observeForWorkspace(workspaceId) }
    }
    val tilePatternPresets: Flow<List<TilePatternPreset>> = preferencesStore.tilePatternPresets

    suspend fun toggleBookmark(url: String, title: String): Boolean = withContext(Dispatchers.IO) {
        val workspaceId = activeWorkspaceId()
        val existing = bookmarkDao.getByUrlInWorkspace(workspaceId, url)
        if (existing != null) {
            bookmarkDao.deleteById(existing.id)
            false
        } else {
            val now = System.currentTimeMillis()
            bookmarkDao.upsert(
                BrowserBookmarkEntity(
                    workspaceId = workspaceId,
                    ownerUserId = activeUserId(),
                    url = url,
                    title = title.trim().ifEmpty { BrowserUrlAndMediaUtils.displayHostFor(url) },
                    createdAtEpochMs = now,
                    updatedAtEpochMs = now,
                ),
            )
            true
        }
    }

    suspend fun saveBookmark(url: String, title: String, folder: String = "General") =
        withContext(Dispatchers.IO) {
            val workspaceId = activeWorkspaceId()
            val existing = bookmarkDao.getByUrlInWorkspace(workspaceId, url)
            val now = System.currentTimeMillis()
            bookmarkDao.upsert(
                BrowserBookmarkEntity(
                    id = existing?.id ?: 0L,
                    workspaceId = workspaceId,
                    ownerUserId = existing?.ownerUserId ?: activeUserId(),
                    url = url,
                    title = title.trim().ifEmpty { BrowserUrlAndMediaUtils.displayHostFor(url) },
                    folder = folder.trim().ifEmpty { "General" },
                    createdAtEpochMs = existing?.createdAtEpochMs ?: now,
                    updatedAtEpochMs = now,
                ),
            )
        }

    suspend fun deleteBookmark(id: Long) = withContext(Dispatchers.IO) {
        bookmarkDao.deleteById(id)
    }

    suspend fun createPendingDownload(
        url: String,
        suggestedFileName: String?,
        contentDisposition: String?,
        mimeTypeHint: String?,
        sourcePageUrl: String,
    ): BrowserDownloadEntity = withContext(Dispatchers.IO) {
        val safeName = BrowserUrlAndMediaUtils.sanitizeDownloadFileName(
            rawName = suggestedFileName,
            contentDisposition = contentDisposition,
            url = url,
            mimeType = mimeTypeHint,
        )
        val (_, resolvedMime) = BrowserUrlAndMediaUtils.inferArtifactKindAndMime(safeName, mimeTypeHint)
        val entity = BrowserDownloadEntity(
            workspaceId = activeWorkspaceId(),
            ownerUserId = activeUserId(),
            url = url,
            fileName = safeName,
            mimeType = resolvedMime,
            status = BrowserDownloadEngine.STATUS_DOWNLOADING,
            sourcePageUrl = sourcePageUrl,
            createdAtEpochMs = System.currentTimeMillis(),
        )
        val id = downloadDao.insert(entity)
        entity.copy(id = id)
    }

    suspend fun runDownload(
        downloadId: Long,
        url: String,
        suggestedFileName: String?,
        contentDisposition: String?,
        mimeTypeHint: String?,
        cookieHeader: String?,
        userAgent: String?,
        sourcePageUrl: String,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
    ): BrowserDownloadOutcome = downloadEngine.executeDownload(
        downloadId = downloadId,
        url = url,
        suggestedFileName = suggestedFileName,
        contentDisposition = contentDisposition,
        mimeTypeHint = mimeTypeHint,
        cookieHeader = cookieHeader,
        userAgent = userAgent,
        sourcePageUrl = sourcePageUrl,
        onProgress = onProgress,
    )

    suspend fun createPendingTileDownload(
        group: BrowserTiledImageGroup,
        sourcePageUrl: String,
    ): BrowserDownloadEntity = withContext(Dispatchers.IO) {
        val suggested = BrowserTiledImageUtils.buildOutputFileName(
            group = group,
            widthPx = group.estimatedWidthPx.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            heightPx = group.estimatedHeightPx.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
        )
        val safeName = BrowserUrlAndMediaUtils.sanitizeDownloadFileName(
            rawName = suggested,
            mimeType = "image/jpeg",
        )
        val entity = BrowserDownloadEntity(
            workspaceId = activeWorkspaceId(),
            ownerUserId = activeUserId(),
            url = group.baseDirUrl,
            fileName = safeName,
            mimeType = "image/jpeg",
            status = BrowserDownloadEngine.STATUS_DOWNLOADING,
            sourcePageUrl = sourcePageUrl,
            createdAtEpochMs = System.currentTimeMillis(),
        )
        val id = downloadDao.insert(entity)
        entity.copy(id = id)
    }

    suspend fun stitchTiledImage(
        downloadId: Long,
        group: BrowserTiledImageGroup,
        cookieHeader: String?,
        userAgent: String?,
        sourcePageUrl: String,
        onProgress: (TileStitchProgress) -> Unit,
    ): TileStitchOutcome = tiledImageStitcher.stitchAndSave(
        downloadId = downloadId,
        group = group,
        cookieHeader = cookieHeader,
        userAgent = userAgent,
        sourcePageUrl = sourcePageUrl,
        onProgress = onProgress,
    )

    suspend fun createPendingDomDownload(
        fileName: String,
        mimeType: String,
        sourceUrl: String,
        sourcePageUrl: String,
    ): BrowserDownloadEntity = withContext(Dispatchers.IO) {
        val safeName = BrowserUrlAndMediaUtils.sanitizeDownloadFileName(
            rawName = fileName,
            mimeType = mimeType,
        )
        val entity = BrowserDownloadEntity(
            workspaceId = activeWorkspaceId(),
            ownerUserId = activeUserId(),
            url = sourceUrl,
            fileName = safeName,
            mimeType = mimeType,
            status = BrowserDownloadEngine.STATUS_DOWNLOADING,
            sourcePageUrl = sourcePageUrl,
            createdAtEpochMs = System.currentTimeMillis(),
        )
        val id = downloadDao.insert(entity)
        entity.copy(id = id)
    }

    suspend fun stitchDomComposition(
        downloadId: Long,
        composition: DomContainerComposition,
        cookieHeader: String?,
        userAgent: String?,
        sourcePageUrl: String,
        onProgress: (DomStitchProgress) -> Unit,
    ): TileStitchOutcome = domTileStitcher.stitchComposition(
        downloadId = downloadId,
        composition = composition,
        cookieHeader = cookieHeader,
        userAgent = userAgent,
        sourcePageUrl = sourcePageUrl,
        onProgress = onProgress,
    )

    suspend fun saveDomNodeRender(
        downloadId: Long,
        bitmap: Bitmap,
        nodeLabel: String,
        sourcePageUrl: String,
    ): TileStitchOutcome = domTileStitcher.saveNodeRenderBitmap(
        downloadId = downloadId,
        bitmap = bitmap,
        nodeLabel = nodeLabel,
        sourcePageUrl = sourcePageUrl,
    )

    suspend fun saveBrowserTextArtifact(
        downloadId: Long,
        fileName: String,
        content: String,
        mimeType: String = "application/json",
        tags: String = "browser,automation,trace,json",
        metadataSummary: String,
    ): TileStitchOutcome = domTileStitcher.saveTextArtifact(
        downloadId = downloadId,
        fileName = fileName,
        content = content,
        mimeType = mimeType,
        tags = tags,
        metadataSummary = metadataSummary,
    )

    suspend fun saveTilePatternPreset(preset: TilePatternPreset) = withContext(Dispatchers.IO) {
        val current = preferencesStore.tilePatternPresets.first()
        val updated = (listOf(preset) + current.filterNot { it.id == preset.id })
            .take(com.example.data.browser.TileComposerMath.MAX_SAVED_PATTERNS)
        preferencesStore.saveTilePatternPresets(updated)
    }

    suspend fun deleteTilePatternPreset(patternId: String) = withContext(Dispatchers.IO) {
        val current = preferencesStore.tilePatternPresets.first()
        preferencesStore.saveTilePatternPresets(current.filterNot { it.id == patternId })
    }

    suspend fun stitchManualComposition(
        downloadId: Long,
        session: ManualTileComposerSession,
        cookieHeader: String?,
        userAgent: String?,
        onProgress: (ManualStitchProgress) -> Unit,
    ): TileStitchOutcome = manualComposerStitcher.stitchSession(
        downloadId = downloadId,
        session = session,
        cookieHeader = cookieHeader,
        userAgent = userAgent,
        onProgress = onProgress,
    )

    fun resolveSafeWorkspaceFile(relativePath: String): File? {
        if (relativePath.isBlank()) return null
        val target = runCatching { storageEngine.resolveFile(relativePath) }.getOrNull() ?: return null
        return target.takeIf { it.exists() && it.isFile }
    }

    suspend fun importReferenceImageFromUri(uri: Uri, sourcePageUrl: String): SavedDomRenderReference? =
        withContext(Dispatchers.IO) {
            runCatching {
                val refDir = File(appContext.cacheDir, "composer_refs").apply { mkdirs() }
                // Keep cache small by clearing older picked refs.
                refDir.listFiles()?.forEach { old -> if (old.isFile) old.delete() }
                val target = File(refDir, "ref_${System.currentTimeMillis()}.img")
                appContext.contentResolver.openInputStream(uri)?.use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                } ?: return@runCatching null

                val opts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                android.graphics.BitmapFactory.decodeFile(target.absolutePath, opts)
                if (opts.outWidth <= 0 || opts.outHeight <= 0) {
                    target.delete()
                    return@runCatching null
                }
                SavedDomRenderReference(
                    absolutePath = target.absolutePath,
                    relativePath = "",
                    fileName = "Reference image",
                    widthPx = opts.outWidth,
                    heightPx = opts.outHeight,
                    sourcePageUrl = sourcePageUrl,
                )
            }.getOrNull()
        }

    suspend fun matchComposerToReference(
        session: ManualTileComposerSession,
        referenceFile: File,
        cookieHeader: String?,
        userAgent: String?,
        onProgress: (ReferenceMatchProgress) -> Unit,
    ): ReferenceMatchResult = BrowserTileReferenceMatcher.matchSessionToReference(
        session = session,
        referenceFile = referenceFile,
        cacheParentDir = appContext.cacheDir,
        cookieHeader = cookieHeader,
        userAgent = userAgent,
        onProgress = onProgress,
    )

    suspend fun deleteDownload(id: Long) = withContext(Dispatchers.IO) {
        downloadDao.deleteById(id)
    }

    suspend fun clearCompletedDownloads() = withContext(Dispatchers.IO) {
        downloadDao.clearCompletedForWorkspace(activeWorkspaceId())
    }
}
