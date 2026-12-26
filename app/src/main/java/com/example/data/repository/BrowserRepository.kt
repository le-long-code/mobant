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
import kotlinx.coroutines.flow.first
import com.example.data.local.BrowserBookmarkEntity
import com.example.data.local.BrowserDownloadEntity
import com.example.data.local.MobantDatabase
import com.example.data.storage.WorkspaceStorageEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

/**
 * Repository encapsulating Room bookmarks/downloads persistence and OkHttp media streaming
 * for the Browser mini-app.
 */
class BrowserRepository(
    context: Context,
    database: MobantDatabase = MobantDatabase.getInstance(context),
    val storageEngine: WorkspaceStorageEngine = WorkspaceStorageEngine(context),
) {
    private val bookmarkDao = database.browserBookmarkDao()
    private val downloadDao = database.browserDownloadDao()
    private val artifactDao = database.artifactDao()
    private val downloadEngine = BrowserDownloadEngine(
        storageEngine = storageEngine,
        artifactDao = artifactDao,
        downloadDao = downloadDao,
    )
    private val tiledImageStitcher = BrowserTiledImageStitcher(
        storageEngine = storageEngine,
        artifactDao = artifactDao,
        downloadDao = downloadDao,
    )
    private val domTileStitcher = BrowserDomTileStitcher(
        storageEngine = storageEngine,
        artifactDao = artifactDao,
        downloadDao = downloadDao,
    )
    private val manualComposerStitcher = BrowserManualComposerStitcher(
        storageEngine = storageEngine,
        artifactDao = artifactDao,
        downloadDao = downloadDao,
    )
    private val preferencesStore = MobantPreferencesStore(context.applicationContext)

    val bookmarks: Flow<List<BrowserBookmarkEntity>> = bookmarkDao.observeAll()
    val downloads: Flow<List<BrowserDownloadEntity>> = downloadDao.observeAll()
    val tilePatternPresets: Flow<List<TilePatternPreset>> = preferencesStore.tilePatternPresets

    suspend fun toggleBookmark(url: String, title: String): Boolean = withContext(Dispatchers.IO) {
        val existing = bookmarkDao.getByUrl(url)
        if (existing != null) {
            bookmarkDao.deleteById(existing.id)
            false
        } else {
            val now = System.currentTimeMillis()
            bookmarkDao.upsert(
                BrowserBookmarkEntity(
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
            val existing = bookmarkDao.getByUrl(url)
            val now = System.currentTimeMillis()
            bookmarkDao.upsert(
                BrowserBookmarkEntity(
                    id = existing?.id ?: 0L,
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

    suspend fun deleteDownload(id: Long) = withContext(Dispatchers.IO) {
        downloadDao.deleteById(id)
    }

    suspend fun clearCompletedDownloads() = withContext(Dispatchers.IO) {
        downloadDao.clearCompleted()
    }
}
