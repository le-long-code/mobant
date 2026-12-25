package com.example.data.repository

import android.content.Context
import com.example.data.browser.BrowserDownloadEngine
import com.example.data.browser.BrowserDownloadOutcome
import com.example.data.browser.BrowserUrlAndMediaUtils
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

    val bookmarks: Flow<List<BrowserBookmarkEntity>> = bookmarkDao.observeAll()
    val downloads: Flow<List<BrowserDownloadEntity>> = downloadDao.observeAll()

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

    suspend fun deleteDownload(id: Long) = withContext(Dispatchers.IO) {
        downloadDao.deleteById(id)
    }

    suspend fun clearCompletedDownloads() = withContext(Dispatchers.IO) {
        downloadDao.clearCompleted()
    }
}
