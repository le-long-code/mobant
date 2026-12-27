package com.example.data.browser

import com.example.data.local.BrowserDownloadDao
import com.example.data.local.WorkspaceArtifactDao
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.storage.WorkspaceStorageEngine
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import com.example.core.session.SessionDefaults
import okhttp3.OkHttpClient
import okhttp3.Request

data class BrowserDownloadOutcome(
    val downloadId: Long,
    val status: String,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val artifactId: Long?,
    val relativePath: String,
    val errorMessage: String = "",
)

/**
 * Streams multimedia/file downloads directly into MOBANT's internal Workspace (/imports/downloads)
 * reusing OkHttp with strict scheme checks, canonical path confinement, and size caps.
 */
class BrowserDownloadEngine(
    private val storageEngine: WorkspaceStorageEngine,
    private val artifactDao: WorkspaceArtifactDao,
    private val downloadDao: BrowserDownloadDao,
    private val client: OkHttpClient = defaultClient(),
    private val workspaceIdProvider: () -> Long = { SessionDefaults.DEFAULT_WORKSPACE_ID },
    private val ownerUserIdProvider: () -> Long = { SessionDefaults.DEFAULT_USER_ID },
) {
    suspend fun executeDownload(
        downloadId: Long,
        url: String,
        suggestedFileName: String?,
        contentDisposition: String?,
        mimeTypeHint: String?,
        cookieHeader: String?,
        userAgent: String?,
        sourcePageUrl: String,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): BrowserDownloadOutcome = withContext(Dispatchers.IO) {
        if (!BrowserUrlAndMediaUtils.isSafeWebScheme(url)) {
            val msg = "Unsupported download link scheme."
            downloadDao.updateCompletion(
                id = downloadId,
                status = STATUS_FAILED,
                sizeBytes = 0L,
                mimeType = mimeTypeHint.orEmpty(),
                fileName = suggestedFileName.orEmpty().ifBlank { "download" },
                artifactId = null,
                relativePath = "",
                errorMessage = msg,
                completedAtEpochMs = System.currentTimeMillis(),
            )
            return@withContext BrowserDownloadOutcome(
                downloadId = downloadId,
                status = STATUS_FAILED,
                fileName = suggestedFileName.orEmpty(),
                mimeType = mimeTypeHint.orEmpty(),
                sizeBytes = 0L,
                artifactId = null,
                relativePath = "",
                errorMessage = msg,
            )
        }

        var tempFile: File? = null
        val call = client.newCall(
            Request.Builder()
                .url(url)
                .apply {
                    if (!userAgent.isNullOrBlank()) header("User-Agent", userAgent)
                    if (!cookieHeader.isNullOrBlank()) header("Cookie", cookieHeader)
                    if (BrowserUrlAndMediaUtils.isSafeWebScheme(sourcePageUrl)) {
                        header("Referer", sourcePageUrl)
                    }
                }
                .build(),
        )

        try {
            call.execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("Server returned HTTP ${response.code}")
                }
                val body = response.body ?: throw IOException("Empty download response")
                val declaredLength = body.contentLength()
                if (declaredLength > BrowserUrlAndMediaUtils.MAX_DOWNLOAD_BYTES) {
                    throw IOException("File exceeds ${BrowserUrlAndMediaUtils.formatFileSize(BrowserUrlAndMediaUtils.MAX_DOWNLOAD_BYTES)} safety limit.")
                }

                val responseDisposition = response.header("Content-Disposition") ?: contentDisposition
                val responseMime = response.header("Content-Type") ?: mimeTypeHint
                val safeName = BrowserUrlAndMediaUtils.sanitizeDownloadFileName(
                    rawName = suggestedFileName,
                    contentDisposition = responseDisposition,
                    url = url,
                    mimeType = responseMime,
                )
                val (artifactKind, resolvedMime) = BrowserUrlAndMediaUtils.inferArtifactKindAndMime(
                    fileName = safeName,
                    headerMime = responseMime,
                )

                val importsRoot = File(storageEngine.rootDir, BrowserUrlAndMediaUtils.DOWNLOAD_FOLDER_NAME)
                val downloadsDir = File(importsRoot, BrowserUrlAndMediaUtils.DOWNLOAD_SUBFOLDER_NAME)
                if (!downloadsDir.exists()) downloadsDir.mkdirs()

                val targetFile = uniqueFileIn(downloadsDir, safeName)
                val canonicalRoot = storageEngine.rootDir.canonicalFile
                require(targetFile.canonicalFile.path.startsWith(canonicalRoot.path + File.separator)) {
                    "Download path escaped workspace root."
                }

                tempFile = File(downloadsDir, ".${targetFile.name}.${System.nanoTime()}.part")
                var bytesWritten = 0L
                val buffer = ByteArray(16 * 1024)
                var lastReportMs = 0L

                body.byteStream().use { input ->
                    tempFile!!.outputStream().use { output ->
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            bytesWritten += read
                            if (bytesWritten > BrowserUrlAndMediaUtils.MAX_DOWNLOAD_BYTES) {
                                throw IOException("Download exceeded safety size limit.")
                            }
                            output.write(buffer, 0, read)
                            val now = System.currentTimeMillis()
                            if (now - lastReportMs >= 120L) {
                                lastReportMs = now
                                onProgress(bytesWritten, declaredLength)
                            }
                        }
                        output.flush()
                    }
                }

                if (!tempFile!!.renameTo(targetFile)) {
                    tempFile!!.copyTo(targetFile, overwrite = true)
                    tempFile!!.delete()
                }
                tempFile = null

                val relPath = storageEngine.relativePathFor(targetFile)
                val hostLabel = BrowserUrlAndMediaUtils.displayHostFor(sourcePageUrl.ifBlank { url })
                val artifactId = artifactDao.insert(
                    WorkspaceArtifactEntity(
                        workspaceId = workspaceIdProvider(),
                        ownerUserId = ownerUserIdProvider(),
                        name = targetFile.name,
                        folderName = BrowserUrlAndMediaUtils.DOWNLOAD_FOLDER_NAME,
                        relativePath = relPath,
                        kind = artifactKind.name,
                        mimeType = resolvedMime,
                        sizeBytes = bytesWritten,
                        sourceMiniApp = "BROWSER",
                        metadataSummary = "Downloaded from $hostLabel",
                        tags = "browser,download,${artifactKind.name.lowercase()}",
                    ),
                )

                val completedAt = System.currentTimeMillis()
                downloadDao.updateCompletion(
                    id = downloadId,
                    status = STATUS_COMPLETED,
                    sizeBytes = bytesWritten,
                    mimeType = resolvedMime,
                    fileName = targetFile.name,
                    artifactId = artifactId,
                    relativePath = relPath,
                    errorMessage = "",
                    completedAtEpochMs = completedAt,
                )
                onProgress(bytesWritten, bytesWritten)

                BrowserDownloadOutcome(
                    downloadId = downloadId,
                    status = STATUS_COMPLETED,
                    fileName = targetFile.name,
                    mimeType = resolvedMime,
                    sizeBytes = bytesWritten,
                    artifactId = artifactId,
                    relativePath = relPath,
                )
            }
        } catch (ce: CancellationException) {
            call.cancel()
            tempFile?.delete()
            downloadDao.updateCompletion(
                id = downloadId,
                status = STATUS_CANCELLED,
                sizeBytes = 0L,
                mimeType = mimeTypeHint.orEmpty(),
                fileName = suggestedFileName.orEmpty().ifBlank { "download" },
                artifactId = null,
                relativePath = "",
                errorMessage = "Cancelled by user",
                completedAtEpochMs = System.currentTimeMillis(),
            )
            throw ce
        } catch (t: Throwable) {
            tempFile?.delete()
            val message = t.message?.take(180).orEmpty().ifBlank { "Download failed." }
            downloadDao.updateCompletion(
                id = downloadId,
                status = STATUS_FAILED,
                sizeBytes = 0L,
                mimeType = mimeTypeHint.orEmpty(),
                fileName = suggestedFileName.orEmpty().ifBlank { "download" },
                artifactId = null,
                relativePath = "",
                errorMessage = message,
                completedAtEpochMs = System.currentTimeMillis(),
            )
            BrowserDownloadOutcome(
                downloadId = downloadId,
                status = STATUS_FAILED,
                fileName = suggestedFileName.orEmpty(),
                mimeType = mimeTypeHint.orEmpty(),
                sizeBytes = 0L,
                artifactId = null,
                relativePath = "",
                errorMessage = message,
            )
        }
    }

    private fun uniqueFileIn(dir: File, safeName: String): File {
        var candidate = File(dir, safeName)
        if (!candidate.exists()) return candidate
        val stem = safeName.substringBeforeLast('.', safeName)
        val ext = safeName.substringAfterLast('.', "")
        val suffix = System.currentTimeMillis().toString().takeLast(5)
        val nextName = if (ext.isNotEmpty() && stem != safeName) "${stem}_$suffix.$ext" else "${safeName}_$suffix"
        candidate = File(dir, nextName)
        return candidate
    }

    companion object {
        const val STATUS_DOWNLOADING = "DOWNLOADING"
        const val STATUS_COMPLETED = "COMPLETED"
        const val STATUS_FAILED = "FAILED"
        const val STATUS_CANCELLED = "CANCELLED"

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
}
