package com.example.data.storage

import android.content.Context
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.documentfile.provider.DocumentFile
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream

data class ZipArchiveSummary(
    val fileCount: Int,
    val directoryCount: Int,
    val totalUncompressedBytes: Long,
    val sampleEntries: List<String>,
)

data class ExtractedWorkspaceFile(
    val file: File,
    val relativePathFromDest: String,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
)

data class ZipExtractionResult(
    val destinationLabel: String,
    val extractedFolderName: String,
    val extractedFileCount: Int,
    val extractedDirCount: Int,
    val totalBytesExtracted: Long,
    val skippedCount: Int,
    val workspaceFiles: List<ExtractedWorkspaceFile> = emptyList(),
)

/**
 * Security-hardened ZIP extractor supporting both scoped MOBANT workspace folders
 * and Android Storage Access Framework (SAF) tablet directories.
 *
 * Protects against:
 * - Zip Slip (path traversal via `../` or absolute paths)
 * - Zip bombs (entry count, single-file size, and total uncompressed byte caps)
 * - Empty/corrupt entries and macOS metadata noise (`__MACOSX/`, `._*`)
 */
object ZipArchiveExtractor {

    const val MAX_ENTRIES = 2_000
    const val MAX_SINGLE_FILE_BYTES = 128L * 1024L * 1024L // 128 MB
    const val MAX_TOTAL_BYTES = 512L * 1024L * 1024L // 512 MB
    private const val BUFFER_SIZE = 16 * 1024

    fun isZipArchive(mimeType: String, name: String): Boolean {
        val lowerName = name.lowercase()
        val lowerMime = mimeType.lowercase()
        return lowerName.endsWith(".zip") ||
            lowerMime == "application/zip" ||
            lowerMime == "application/x-zip-compressed" ||
            lowerMime == "application/x-zip"
    }

    fun folderNameForArchive(archiveFileName: String): String {
        val stripped = archiveFileName
            .substringBeforeLast('.', archiveFileName)
            .ifBlank { "extracted_archive" }
        return stripped
            .trim()
            .replace(Regex("[^a-zA-Z0-9._\\- ]"), "_")
            .trim(' ', '.', '_')
            .ifEmpty { "extracted_archive" }
    }

    fun guessMimeType(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        if (ext.isEmpty()) return "application/octet-stream"
        return when (ext) {
            "md", "markdown" -> "text/markdown"
            "json" -> "application/json"
            "txt", "log", "csv", "yaml", "yml", "xml", "kt", "java", "py", "js", "ts", "html", "css" ->
                MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "text/plain"
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "bmp" -> "image/bmp"
            "mp4" -> "video/mp4"
            "pdf" -> "application/pdf"
            "zip" -> "application/zip"
            else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
        }
    }

    /**
     * Normalizes a raw ZIP entry path into safe relative segments, or returns null
     * if the entry should be rejected (traversal attempt) or ignored (macOS metadata).
     */
    fun sanitizeEntrySegments(rawEntryName: String, skipMacOsMetadata: Boolean = true): List<String>? {
        val normalized = rawEntryName.replace('\\', '/')
        if (normalized.isBlank() || normalized.startsWith('/')) return null
        if (Regex("^[a-zA-Z]:").containsMatchIn(normalized)) return null

        val rawParts = normalized.split('/').filter { it.isNotEmpty() && it != "." }
        if (rawParts.isEmpty()) return null
        if (rawParts.any { it == ".." || it.contains('\u0000') }) return null

        if (skipMacOsMetadata) {
            if (rawParts.first().equals("__MACOSX", ignoreCase = true)) return null
            if (rawParts.last().startsWith("._")) return null
            if (rawParts.last().equals(".DS_Store", ignoreCase = true)) return null
        }

        return rawParts.map { part ->
            part.replace(Regex("[:*?\"<>|]"), "_").trim()
        }.takeIf { parts -> parts.all { it.isNotEmpty() && it != "." && it != ".." } }
    }

    fun inspectArchive(inputStream: InputStream): ZipArchiveSummary {
        var fileCount = 0
        var dirCount = 0
        var totalBytes = 0L
        val samples = mutableListOf<String>()

        ZipInputStream(BufferedInputStream(inputStream)).use { zis ->
            var entry: ZipEntry? = zis.nextEntry
            var inspected = 0
            while (entry != null && inspected < MAX_ENTRIES) {
                inspected++
                val segments = sanitizeEntrySegments(entry.name)
                if (segments != null) {
                    val cleanPath = segments.joinToString("/")
                    if (entry.isDirectory) {
                        dirCount++
                    } else {
                        fileCount++
                        if (entry.size > 0L) {
                            totalBytes += entry.size
                        }
                        if (samples.size < 12) {
                            samples.add(cleanPath)
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        return ZipArchiveSummary(
            fileCount = fileCount,
            directoryCount = dirCount,
            totalUncompressedBytes = totalBytes,
            sampleEntries = samples,
        )
    }

    fun extractStreamToDirectory(
        inputStream: InputStream,
        parentDir: File,
        archiveFileName: String,
        onProgress: ((extractedFiles: Int, currentEntry: String) -> Unit)? = null,
    ): ZipExtractionResult {
        if (!parentDir.exists()) parentDir.mkdirs()
        val baseFolderName = folderNameForArchive(archiveFileName)
        var targetRoot = File(parentDir, baseFolderName)
        if (targetRoot.exists()) {
            var counter = 1
            while (File(parentDir, "${baseFolderName}_$counter").exists()) {
                counter++
            }
            targetRoot = File(parentDir, "${baseFolderName}_$counter")
        }
        targetRoot.mkdirs()
        val canonicalRoot = targetRoot.canonicalFile
        val rootPrefix = canonicalRoot.path + File.separator

        val extractedFiles = mutableListOf<ExtractedWorkspaceFile>()
        var dirCount = 0
        var totalBytes = 0L
        var skipped = 0
        var entryCounter = 0
        val buffer = ByteArray(BUFFER_SIZE)

        ZipInputStream(BufferedInputStream(inputStream)).use { zis ->
            var entry: ZipEntry? = zis.nextEntry
            while (entry != null) {
                entryCounter++
                if (entryCounter > MAX_ENTRIES) {
                    throw IOException("Archive exceeds safety limit of $MAX_ENTRIES entries.")
                }

                val segments = sanitizeEntrySegments(entry.name)
                if (segments == null) {
                    skipped++
                    zis.closeEntry()
                    entry = zis.nextEntry
                    continue
                }

                val targetFile = File(canonicalRoot, segments.joinToString(File.separator)).canonicalFile
                val isInsideRoot = targetFile.path == canonicalRoot.path || targetFile.path.startsWith(rootPrefix)
                if (!isInsideRoot) {
                    throw SecurityException("Blocked unsafe ZIP path traversal: ${entry.name}")
                }

                if (entry.isDirectory) {
                    if (!targetFile.exists() && targetFile.mkdirs()) {
                        dirCount++
                    }
                } else {
                    targetFile.parentFile?.mkdirs()
                    var entryBytes = 0L
                    targetFile.outputStream().buffered().use { out ->
                        while (true) {
                            val read = zis.read(buffer)
                            if (read <= 0) break
                            entryBytes += read
                            totalBytes += read
                            if (entryBytes > MAX_SINGLE_FILE_BYTES) {
                                throw IOException("Entry '${entry.name}' exceeds single-file limit (128 MB).")
                            }
                            if (totalBytes > MAX_TOTAL_BYTES) {
                                throw IOException("Archive exceeds maximum extracted size limit (512 MB).")
                            }
                            out.write(buffer, 0, read)
                        }
                    }
                    val displayName = targetFile.name
                    val relFromDest = segments.joinToString("/")
                    extractedFiles.add(
                        ExtractedWorkspaceFile(
                            file = targetFile,
                            relativePathFromDest = relFromDest,
                            displayName = displayName,
                            mimeType = guessMimeType(displayName),
                            sizeBytes = entryBytes,
                        ),
                    )
                    onProgress?.invoke(extractedFiles.size, relFromDest)
                }

                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        return ZipExtractionResult(
            destinationLabel = targetRoot.name,
            extractedFolderName = targetRoot.name,
            extractedFileCount = extractedFiles.size,
            extractedDirCount = dirCount,
            totalBytesExtracted = totalBytes,
            skippedCount = skipped,
            workspaceFiles = extractedFiles,
        )
    }

    /**
     * Extracts a ZIP archive (from any SAF/content URI or local File URI) directly into a
     * writable Android tablet SAF folder ([destinationTreeUri]), creating a subfolder named
     * after the archive.
     */
    fun extractUriToSafFolder(
        context: Context,
        zipUri: Uri,
        archiveFileName: String,
        destinationTreeUri: Uri,
        onProgress: ((extractedFiles: Int, currentEntry: String) -> Unit)? = null,
    ): ZipExtractionResult {
        val resolver = context.contentResolver
        val parentDoc = DocumentFile.fromTreeUri(context, destinationTreeUri)
            ?: throw IOException("Cannot access selected tablet folder.")
        if (!parentDoc.exists() || !parentDoc.isDirectory) {
            throw IOException("Selected destination is not a valid folder.")
        }
        if (!parentDoc.canWrite()) {
            throw IOException("Selected tablet folder is read-only. Choose a writable folder.")
        }

        val inputStream = resolver.openInputStream(zipUri)
            ?: throw IOException("Unable to open archive '$archiveFileName'.")

        return inputStream.use { rawIn ->
            extractStreamToSafDocument(
                context = context,
                inputStream = rawIn,
                parentDoc = parentDoc,
                archiveFileName = archiveFileName,
                onProgress = onProgress,
            )
        }
    }

    fun extractStreamToSafDocument(
        context: Context,
        inputStream: InputStream,
        parentDoc: DocumentFile,
        archiveFileName: String,
        onProgress: ((extractedFiles: Int, currentEntry: String) -> Unit)? = null,
    ): ZipExtractionResult {
        val baseFolderName = folderNameForArchive(archiveFileName)
        var folderName = baseFolderName
        var counter = 1
        while (parentDoc.findFile(folderName) != null) {
            folderName = "${baseFolderName}_$counter"
            counter++
        }

        val targetRootDoc = parentDoc.createDirectory(folderName)
            ?: throw IOException("Could not create folder '$folderName' in tablet storage.")

        val dirCache = mutableMapOf<String, DocumentFile>("" to targetRootDoc)
        val resolver = context.contentResolver
        var fileCount = 0
        var dirCount = 0
        var totalBytes = 0L
        var skipped = 0
        var entryCounter = 0
        val buffer = ByteArray(BUFFER_SIZE)

        fun ensureSafDirectory(segments: List<String>): DocumentFile {
            if (segments.isEmpty()) return targetRootDoc
            var currentPath = ""
            var currentDoc = targetRootDoc
            for (segment in segments) {
                currentPath = if (currentPath.isEmpty()) segment else "$currentPath/$segment"
                val cached = dirCache[currentPath]
                if (cached != null) {
                    currentDoc = cached
                } else {
                    val existing = currentDoc.findFile(segment)?.takeIf { it.isDirectory }
                    val created = existing ?: currentDoc.createDirectory(segment)
                        ?: throw IOException("Could not create subfolder '$currentPath'")
                    if (existing == null) dirCount++
                    dirCache[currentPath] = created
                    currentDoc = created
                }
            }
            return currentDoc
        }

        ZipInputStream(BufferedInputStream(inputStream)).use { zis ->
            var entry: ZipEntry? = zis.nextEntry
            while (entry != null) {
                entryCounter++
                if (entryCounter > MAX_ENTRIES) {
                    throw IOException("Archive exceeds safety limit of $MAX_ENTRIES entries.")
                }

                val segments = sanitizeEntrySegments(entry.name)
                if (segments == null) {
                    skipped++
                    zis.closeEntry()
                    entry = zis.nextEntry
                    continue
                }

                if (entry.isDirectory) {
                    ensureSafDirectory(segments)
                } else {
                    val parentSegments = segments.dropLast(1)
                    val fileName = segments.last()
                    val parentDirDoc = ensureSafDirectory(parentSegments)
                    val mimeType = guessMimeType(fileName)

                    val createdFile = parentDirDoc.createFile(mimeType, fileName)
                        ?: throw IOException("Could not create file '${segments.joinToString("/")}'")

                    var entryBytes = 0L
                    try {
                        val out = resolver.openOutputStream(createdFile.uri)
                            ?: throw IOException("Unable to write to '$fileName'")
                        out.buffered().use { bufferedOut ->
                            while (true) {
                                val read = zis.read(buffer)
                                if (read <= 0) break
                                entryBytes += read
                                totalBytes += read
                                if (entryBytes > MAX_SINGLE_FILE_BYTES) {
                                    throw IOException("Entry '${entry.name}' exceeds single-file limit (128 MB).")
                                }
                                if (totalBytes > MAX_TOTAL_BYTES) {
                                    throw IOException("Archive exceeds maximum extracted size limit (512 MB).")
                                }
                                bufferedOut.write(buffer, 0, read)
                            }
                        }
                    } catch (e: Exception) {
                        createdFile.delete()
                        throw e
                    }

                    fileCount++
                    onProgress?.invoke(fileCount, segments.joinToString("/"))
                }

                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        val parentName = parentDoc.name ?: "Tablet Folder"
        return ZipExtractionResult(
            destinationLabel = "$parentName/$folderName",
            extractedFolderName = folderName,
            extractedFileCount = fileCount,
            extractedDirCount = dirCount,
            totalBytesExtracted = totalBytes,
            skippedCount = skipped,
        )
    }
}
