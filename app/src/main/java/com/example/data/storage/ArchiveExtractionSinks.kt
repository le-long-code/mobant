package com.example.data.storage

import android.content.Context
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.io.IOException
import java.io.InputStream

internal const val ARCHIVE_IO_BUFFER_SIZE = 16 * 1024

internal interface ExtractionSink {
    fun ensureDirectory(segments: List<String>): Boolean
    fun writeFile(segments: List<String>, inputStream: InputStream, currentTotalBytes: Long): Long
}

internal class LocalDirectorySink(targetRoot: File) : ExtractionSink {
    private val canonicalRoot = targetRoot.canonicalFile
    private val rootPrefix = canonicalRoot.path + File.separator
    private val buffer = ByteArray(ARCHIVE_IO_BUFFER_SIZE)
    val extractedFiles = mutableListOf<ExtractedWorkspaceFile>()

    override fun ensureDirectory(segments: List<String>): Boolean {
        val target = resolveSafe(segments)
        return !target.exists() && target.mkdirs()
    }

    override fun writeFile(segments: List<String>, inputStream: InputStream, currentTotalBytes: Long): Long {
        val target = resolveSafe(segments)
        target.parentFile?.mkdirs()
        var entryBytes = 0L
        target.outputStream().buffered().use { out ->
            while (true) {
                val read = inputStream.read(buffer)
                if (read <= 0) break
                entryBytes += read
                if (entryBytes > ZipArchiveExtractor.MAX_SINGLE_FILE_BYTES) {
                    throw IOException("Entry '${segments.joinToString("/")}' exceeds single-file limit (128 MB).")
                }
                if (currentTotalBytes + entryBytes > ZipArchiveExtractor.MAX_TOTAL_BYTES) {
                    throw IOException("Archive exceeds maximum extracted size limit (512 MB).")
                }
                out.write(buffer, 0, read)
            }
        }
        extractedFiles.add(
            ExtractedWorkspaceFile(
                file = target,
                relativePathFromDest = segments.joinToString("/"),
                displayName = target.name,
                mimeType = ZipArchiveExtractor.guessMimeType(target.name),
                sizeBytes = entryBytes,
            ),
        )
        return entryBytes
    }

    private fun resolveSafe(segments: List<String>): File {
        val candidate = File(canonicalRoot, segments.joinToString(File.separator)).canonicalFile
        val inside = candidate.path == canonicalRoot.path || candidate.path.startsWith(rootPrefix)
        if (!inside) {
            throw SecurityException("Blocked unsafe archive path traversal: ${segments.joinToString("/")}")
        }
        return candidate
    }
}

internal class SafDirectorySink(
    private val context: Context,
    parentDoc: DocumentFile,
    baseFolderName: String,
) : ExtractionSink {
    val rootFolderName: String
    private val targetRootDoc: DocumentFile
    private val dirCache = mutableMapOf<String, DocumentFile>()
    private val buffer = ByteArray(ARCHIVE_IO_BUFFER_SIZE)
    private var createdAnyFile = false

    init {
        var folderName = baseFolderName
        var counter = 1
        while (parentDoc.findFile(folderName) != null) {
            folderName = "${baseFolderName}_$counter"
            counter++
        }
        rootFolderName = folderName
        targetRootDoc = parentDoc.createDirectory(folderName)
            ?: throw IOException("Could not create folder '$folderName' in tablet storage.")
        dirCache[""] = targetRootDoc
    }

    override fun ensureDirectory(segments: List<String>): Boolean {
        if (segments.isEmpty()) return false
        var currentPath = ""
        var currentDoc = targetRootDoc
        var createdAny = false
        for (segment in segments) {
            currentPath = if (currentPath.isEmpty()) segment else "$currentPath/$segment"
            val cached = dirCache[currentPath]
            if (cached != null) {
                currentDoc = cached
            } else {
                val existing = currentDoc.findFile(segment)?.takeIf { it.isDirectory }
                val created = existing ?: currentDoc.createDirectory(segment)
                    ?: throw IOException("Could not create subfolder '$currentPath'")
                if (existing == null) createdAny = true
                dirCache[currentPath] = created
                currentDoc = created
            }
        }
        return createdAny
    }

    override fun writeFile(segments: List<String>, inputStream: InputStream, currentTotalBytes: Long): Long {
        val parentSegments = segments.dropLast(1)
        val fileName = segments.last()
        ensureDirectory(parentSegments)
        val parentDoc = dirCache[parentSegments.joinToString("/")] ?: targetRootDoc
        val mimeType = ZipArchiveExtractor.guessMimeType(fileName)

        val createdFile = parentDoc.createFile(mimeType, fileName)
            ?: throw IOException("Could not create file '${segments.joinToString("/")}'")

        var entryBytes = 0L
        try {
            val out = context.contentResolver.openOutputStream(createdFile.uri)
                ?: throw IOException("Unable to write to '$fileName'")
            out.buffered().use { bufferedOut ->
                while (true) {
                    val read = inputStream.read(buffer)
                    if (read <= 0) break
                    entryBytes += read
                    if (entryBytes > ZipArchiveExtractor.MAX_SINGLE_FILE_BYTES) {
                        throw IOException("Entry '${segments.joinToString("/")}' exceeds single-file limit (128 MB).")
                    }
                    if (currentTotalBytes + entryBytes > ZipArchiveExtractor.MAX_TOTAL_BYTES) {
                        throw IOException("Archive exceeds maximum extracted size limit (512 MB).")
                    }
                    bufferedOut.write(buffer, 0, read)
                }
            }
            createdAnyFile = true
        } catch (e: Exception) {
            createdFile.delete()
            throw e
        }
        return entryBytes
    }

    fun cleanupOnFailure() {
        if (!createdAnyFile) {
            runCatching { targetRootDoc.delete() }
        }
    }
}
