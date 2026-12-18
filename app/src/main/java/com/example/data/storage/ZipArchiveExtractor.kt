package com.example.data.storage

import android.content.Context
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.documentfile.provider.DocumentFile
import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.GZIPInputStream
import net.lingala.zip4j.ZipFile as Zip4jFile
import net.lingala.zip4j.exception.ZipException
import org.apache.commons.compress.PasswordRequiredException
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.tukaani.xz.CorruptedInputException

enum class ArchiveFormat(val label: String) {
    ZIP("ZIP"),
    TAR("TAR"),
    TAR_GZ("TAR.GZ"),
    SEVEN_Z("7Z"),
}

class ArchivePasswordRequiredException(
    message: String,
    val isInvalidPassword: Boolean = false,
) : IOException(message)

data class ZipArchiveSummary(
    val fileCount: Int,
    val directoryCount: Int,
    val totalUncompressedBytes: Long,
    val sampleEntries: List<String>,
    val format: ArchiveFormat = ArchiveFormat.ZIP,
    val isEncrypted: Boolean = false,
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
    val format: ArchiveFormat = ArchiveFormat.ZIP,
    val workspaceFiles: List<ExtractedWorkspaceFile> = emptyList(),
)

/**
 * Security-hardened multi-format archive extractor supporting:
 * - ZIP (including ZipCrypto & AES-256 password-protected archives via Zip4j)
 * - TAR
 * - TAR.GZ / TGZ
 * - 7Z (including encrypted archives via Commons Compress + XZ)
 *
 * Works against both scoped MOBANT workspace folders and Android SAF tablet directories.
 * Protects against Zip Slip, Zip bombs, and macOS metadata noise (`__MACOSX/`, `._*`).
 */
object ZipArchiveExtractor {

    const val MAX_ENTRIES = 2_000
    const val MAX_SINGLE_FILE_BYTES = 128L * 1024L * 1024L // 128 MB
    const val MAX_TOTAL_BYTES = 512L * 1024L * 1024L // 512 MB
    private const val BUFFER_SIZE = 16 * 1024

    fun detectFormat(mimeType: String, name: String): ArchiveFormat? {
        val lowerName = name.lowercase()
        val lowerMime = mimeType.lowercase()
        return when {
            lowerName.endsWith(".tar.gz") || lowerName.endsWith(".tgz") -> ArchiveFormat.TAR_GZ
            lowerName.endsWith(".tar") -> ArchiveFormat.TAR
            lowerName.endsWith(".7z") -> ArchiveFormat.SEVEN_Z
            lowerName.endsWith(".zip") -> ArchiveFormat.ZIP
            lowerMime == "application/x-7z-compressed" -> ArchiveFormat.SEVEN_Z
            lowerMime == "application/gzip" || lowerMime == "application/x-gzip" -> ArchiveFormat.TAR_GZ
            lowerMime == "application/x-tar" || lowerMime == "application/tar" -> ArchiveFormat.TAR
            lowerMime == "application/zip" ||
                lowerMime == "application/x-zip-compressed" ||
                lowerMime == "application/x-zip" -> ArchiveFormat.ZIP
            else -> null
        }
    }

    fun isSupportedArchive(mimeType: String, name: String): Boolean =
        detectFormat(mimeType, name) != null

    fun isZipArchive(mimeType: String, name: String): Boolean =
        isSupportedArchive(mimeType, name)

    fun folderNameForArchive(archiveFileName: String): String {
        val lower = archiveFileName.lowercase()
        val stripped = when {
            lower.endsWith(".tar.gz") -> archiveFileName.dropLast(7)
            lower.endsWith(".tgz") -> archiveFileName.dropLast(4)
            else -> archiveFileName.substringBeforeLast('.', archiveFileName)
        }.ifBlank { "extracted_archive" }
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
            "tar" -> "application/x-tar"
            "gz", "tgz" -> "application/gzip"
            "7z" -> "application/x-7z-compressed"
            else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "application/octet-stream"
        }
    }

    /**
     * Normalizes a raw archive entry path into safe relative segments, or returns null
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

    fun inspectArchiveFile(file: File, archiveFileName: String, password: String? = null): ZipArchiveSummary {
        val format = detectFormat("", archiveFileName) ?: ArchiveFormat.ZIP
        val samples = mutableListOf<String>()
        var fileCount = 0
        var dirCount = 0
        var totalBytes = 0L
        var encrypted = false

        when (format) {
            ArchiveFormat.ZIP -> {
                val zf = createZip4jFile(file, password)
                encrypted = runCatching { zf.isEncrypted }.getOrDefault(false)
                val headers = zf.fileHeaders
                for (header in headers.take(MAX_ENTRIES)) {
                    val segments = sanitizeEntrySegments(header.fileName) ?: continue
                    if (header.isDirectory) {
                        dirCount++
                    } else {
                        fileCount++
                        if (header.uncompressedSize > 0L) totalBytes += header.uncompressedSize
                        if (samples.size < 12) samples.add(segments.joinToString("/"))
                    }
                }
            }
            ArchiveFormat.TAR, ArchiveFormat.TAR_GZ -> {
                file.inputStream().use { rawIn ->
                    val stream = wrapTarStream(rawIn, format)
                    stream.use { tis ->
                        var entry = tis.nextTarEntry
                        var inspected = 0
                        while (entry != null && inspected < MAX_ENTRIES) {
                            inspected++
                            val segments = sanitizeEntrySegments(entry.name)
                            if (segments != null) {
                                if (entry.isDirectory) {
                                    dirCount++
                                } else {
                                    fileCount++
                                    if (entry.size > 0L) totalBytes += entry.size
                                    if (samples.size < 12) samples.add(segments.joinToString("/"))
                                }
                            }
                            entry = tis.nextTarEntry
                        }
                    }
                }
            }
            ArchiveFormat.SEVEN_Z -> {
                try {
                    openSevenZ(file, password).use { sevenZ ->
                        var entry = sevenZ.nextEntry
                        var inspected = 0
                        while (entry != null && inspected < MAX_ENTRIES) {
                            inspected++
                            val segments = sanitizeEntrySegments(entry.name)
                            if (segments != null) {
                                if (entry.isDirectory) {
                                    dirCount++
                                } else {
                                    fileCount++
                                    if (entry.size > 0L) totalBytes += entry.size
                                    if (samples.size < 12) samples.add(segments.joinToString("/"))
                                }
                            }
                            entry = sevenZ.nextEntry
                        }
                    }
                } catch (_: PasswordRequiredException) {
                    encrypted = true
                }
            }
        }

        return ZipArchiveSummary(
            fileCount = fileCount,
            directoryCount = dirCount,
            totalUncompressedBytes = totalBytes,
            sampleEntries = samples,
            format = format,
            isEncrypted = encrypted,
        )
    }

    fun inspectArchive(inputStream: InputStream, archiveFileName: String = "archive.zip"): ZipArchiveSummary {
        val format = detectFormat("", archiveFileName) ?: ArchiveFormat.ZIP
        if (format == ArchiveFormat.TAR || format == ArchiveFormat.TAR_GZ) {
            var fileCount = 0
            var dirCount = 0
            var totalBytes = 0L
            val samples = mutableListOf<String>()
            wrapTarStream(inputStream, format).use { tis ->
                var entry = tis.nextTarEntry
                var inspected = 0
                while (entry != null && inspected < MAX_ENTRIES) {
                    inspected++
                    val segments = sanitizeEntrySegments(entry.name)
                    if (segments != null) {
                        if (entry.isDirectory) {
                            dirCount++
                        } else {
                            fileCount++
                            if (entry.size > 0L) totalBytes += entry.size
                            if (samples.size < 12) samples.add(segments.joinToString("/"))
                        }
                    }
                    entry = tis.nextTarEntry
                }
            }
            return ZipArchiveSummary(fileCount, dirCount, totalBytes, samples, format = format)
        }

        val tmp = copyStreamToTempFile(null, inputStream, archiveFileName)
        return try {
            inspectArchiveFile(tmp, archiveFileName)
        } finally {
            tmp.delete()
        }
    }

    fun extractFileToDirectory(
        archiveFile: File,
        parentDir: File,
        archiveFileName: String,
        password: String? = null,
        onProgress: ((extractedFiles: Int, currentEntry: String) -> Unit)? = null,
    ): ZipExtractionResult {
        val format = detectFormat("", archiveFileName)
            ?: throw IOException("Unsupported archive format: $archiveFileName")
        if (!parentDir.exists()) parentDir.mkdirs()

        val targetRoot = allocateUniqueDir(parentDir, folderNameForArchive(archiveFileName))
        val sink = LocalDirectorySink(targetRoot)
        val stats = extractArchiveFileToSink(
            archiveFile = archiveFile,
            format = format,
            sink = sink,
            archiveFileName = archiveFileName,
            password = password,
            onProgress = onProgress,
        )
        return ZipExtractionResult(
            destinationLabel = targetRoot.name,
            extractedFolderName = targetRoot.name,
            extractedFileCount = stats.fileCount,
            extractedDirCount = stats.dirCount,
            totalBytesExtracted = stats.totalBytes,
            skippedCount = stats.skipped,
            format = format,
            workspaceFiles = sink.extractedFiles,
        )
    }

    fun extractStreamToDirectory(
        inputStream: InputStream,
        parentDir: File,
        archiveFileName: String,
        password: String? = null,
        cacheDir: File? = null,
        onProgress: ((extractedFiles: Int, currentEntry: String) -> Unit)? = null,
    ): ZipExtractionResult {
        val format = detectFormat("", archiveFileName)
            ?: throw IOException("Unsupported archive format: $archiveFileName")
        if (!parentDir.exists()) parentDir.mkdirs()

        if (format == ArchiveFormat.TAR || format == ArchiveFormat.TAR_GZ) {
            val targetRoot = allocateUniqueDir(parentDir, folderNameForArchive(archiveFileName))
            val sink = LocalDirectorySink(targetRoot)
            val stats = extractTarStreamToSink(inputStream, format, sink, onProgress)
            return ZipExtractionResult(
                destinationLabel = targetRoot.name,
                extractedFolderName = targetRoot.name,
                extractedFileCount = stats.fileCount,
                extractedDirCount = stats.dirCount,
                totalBytesExtracted = stats.totalBytes,
                skippedCount = stats.skipped,
                format = format,
                workspaceFiles = sink.extractedFiles,
            )
        }

        val tmp = copyStreamToTempFile(cacheDir ?: parentDir, inputStream, archiveFileName)
        return try {
            extractFileToDirectory(
                archiveFile = tmp,
                parentDir = parentDir,
                archiveFileName = archiveFileName,
                password = password,
                onProgress = onProgress,
            )
        } finally {
            tmp.delete()
        }
    }

    /**
     * Extracts a ZIP, TAR, TAR.GZ/TGZ, or 7Z archive directly into a writable Android SAF folder.
     */
    fun extractUriToSafFolder(
        context: Context,
        zipUri: Uri,
        archiveFileName: String,
        destinationTreeUri: Uri,
        password: String? = null,
        onProgress: ((extractedFiles: Int, currentEntry: String) -> Unit)? = null,
    ): ZipExtractionResult {
        val format = detectFormat("", archiveFileName)
            ?: throw IOException("Unsupported archive format: $archiveFileName")
        val parentDoc = DocumentFile.fromTreeUri(context, destinationTreeUri)
            ?: throw IOException("Cannot access selected tablet folder.")
        if (!parentDoc.exists() || !parentDoc.isDirectory) {
            throw IOException("Selected destination is not a valid folder.")
        }
        if (!parentDoc.canWrite()) {
            throw IOException("Selected tablet folder is read-only. Choose a writable folder.")
        }

        val inputStream = context.contentResolver.openInputStream(zipUri)
            ?: throw IOException("Unable to open archive '$archiveFileName'.")

        return inputStream.use { rawIn ->
            if (format == ArchiveFormat.TAR || format == ArchiveFormat.TAR_GZ) {
                val sink = SafDirectorySink(context, parentDoc, folderNameForArchive(archiveFileName))
                val stats = try {
                    extractTarStreamToSink(rawIn, format, sink, onProgress)
                } catch (e: Exception) {
                    sink.cleanupOnFailure()
                    throw e
                }
                val parentName = parentDoc.name ?: "Tablet Folder"
                ZipExtractionResult(
                    destinationLabel = "$parentName/${sink.rootFolderName}",
                    extractedFolderName = sink.rootFolderName,
                    extractedFileCount = stats.fileCount,
                    extractedDirCount = stats.dirCount,
                    totalBytesExtracted = stats.totalBytes,
                    skippedCount = stats.skipped,
                    format = format,
                )
            } else {
                val tmp = copyStreamToTempFile(context.cacheDir, rawIn, archiveFileName)
                val sink = SafDirectorySink(context, parentDoc, folderNameForArchive(archiveFileName))
                try {
                    val stats = extractArchiveFileToSink(
                        archiveFile = tmp,
                        format = format,
                        sink = sink,
                        archiveFileName = archiveFileName,
                        password = password,
                        onProgress = onProgress,
                    )
                    val parentName = parentDoc.name ?: "Tablet Folder"
                    ZipExtractionResult(
                        destinationLabel = "$parentName/${sink.rootFolderName}",
                        extractedFolderName = sink.rootFolderName,
                        extractedFileCount = stats.fileCount,
                        extractedDirCount = stats.dirCount,
                        totalBytesExtracted = stats.totalBytes,
                        skippedCount = stats.skipped,
                        format = format,
                    )
                } catch (e: Exception) {
                    sink.cleanupOnFailure()
                    throw e
                } finally {
                    tmp.delete()
                }
            }
        }
    }

    private data class ExtractionStats(
        val fileCount: Int,
        val dirCount: Int,
        val totalBytes: Long,
        val skipped: Int,
    )

    private fun extractArchiveFileToSink(
        archiveFile: File,
        format: ArchiveFormat,
        sink: ExtractionSink,
        archiveFileName: String,
        password: String?,
        onProgress: ((Int, String) -> Unit)?,
    ): ExtractionStats {
        return when (format) {
            ArchiveFormat.ZIP -> extractZip4jToSink(archiveFile, sink, archiveFileName, password, onProgress)
            ArchiveFormat.SEVEN_Z -> extractSevenZToSink(archiveFile, sink, archiveFileName, password, onProgress)
            ArchiveFormat.TAR, ArchiveFormat.TAR_GZ -> archiveFile.inputStream().use { input ->
                extractTarStreamToSink(input, format, sink, onProgress)
            }
        }
    }

    private fun extractZip4jToSink(
        archiveFile: File,
        sink: ExtractionSink,
        archiveFileName: String,
        password: String?,
        onProgress: ((Int, String) -> Unit)?,
    ): ExtractionStats {
        val zf = createZip4jFile(archiveFile, password)
        val headers = try {
            zf.fileHeaders
        } catch (e: ZipException) {
            if (e.type == ZipException.Type.WRONG_PASSWORD) {
                throw ArchivePasswordRequiredException("Incorrect password for '$archiveFileName'.", isInvalidPassword = true)
            }
            throw IOException("Could not read ZIP archive: ${e.message}", e)
        }

        if (headers.any { it.isEncrypted } && password.isNullOrEmpty()) {
            throw ArchivePasswordRequiredException("'$archiveFileName' is password-protected.")
        }

        var fileCount = 0
        var dirCount = 0
        var totalBytes = 0L
        var skipped = 0
        var entryCounter = 0

        for (header in headers) {
            entryCounter++
            if (entryCounter > MAX_ENTRIES) {
                throw IOException("Archive exceeds safety limit of $MAX_ENTRIES entries.")
            }
            val segments = sanitizeEntrySegments(header.fileName)
            if (segments == null) {
                skipped++
                continue
            }
            if (header.isDirectory) {
                if (sink.ensureDirectory(segments)) dirCount++
            } else {
                try {
                    zf.getInputStream(header).use { entryStream ->
                        val bytesWritten = sink.writeFile(segments, entryStream, totalBytes)
                        totalBytes += bytesWritten
                    }
                    fileCount++
                    onProgress?.invoke(fileCount, segments.joinToString("/"))
                } catch (e: ZipException) {
                    if (e.type == ZipException.Type.WRONG_PASSWORD ||
                        e.message?.contains("password", ignoreCase = true) == true
                    ) {
                        throw ArchivePasswordRequiredException(
                            message = if (password.isNullOrEmpty()) {
                                "'$archiveFileName' is password-protected."
                            } else {
                                "Incorrect password for '$archiveFileName'."
                            },
                            isInvalidPassword = !password.isNullOrEmpty(),
                        )
                    }
                    throw IOException("Failed extracting '${header.fileName}': ${e.message}", e)
                }
            }
        }
        return ExtractionStats(fileCount, dirCount, totalBytes, skipped)
    }

    private fun extractSevenZToSink(
        archiveFile: File,
        sink: ExtractionSink,
        archiveFileName: String,
        password: String?,
        onProgress: ((Int, String) -> Unit)?,
    ): ExtractionStats {
        var fileCount = 0
        var dirCount = 0
        var totalBytes = 0L
        var skipped = 0
        var entryCounter = 0

        try {
            openSevenZ(archiveFile, password).use { sevenZ ->
                var entry = sevenZ.nextEntry
                while (entry != null) {
                    entryCounter++
                    if (entryCounter > MAX_ENTRIES) {
                        throw IOException("Archive exceeds safety limit of $MAX_ENTRIES entries.")
                    }
                    val segments = sanitizeEntrySegments(entry.name)
                    if (segments == null) {
                        skipped++
                        entry = sevenZ.nextEntry
                        continue
                    }
                    if (entry.isDirectory) {
                        if (sink.ensureDirectory(segments)) dirCount++
                    } else {
                        val stream = object : InputStream() {
                            override fun read(): Int = sevenZ.read()
                            override fun read(b: ByteArray, off: Int, len: Int): Int = sevenZ.read(b, off, len)
                        }
                        val bytesWritten = sink.writeFile(segments, stream, totalBytes)
                        totalBytes += bytesWritten
                        fileCount++
                        onProgress?.invoke(fileCount, segments.joinToString("/"))
                    }
                    entry = sevenZ.nextEntry
                }
            }
        } catch (_: PasswordRequiredException) {
            throw ArchivePasswordRequiredException(
                message = if (password.isNullOrEmpty()) {
                    "'$archiveFileName' is password-protected."
                } else {
                    "Incorrect password for '$archiveFileName'."
                },
                isInvalidPassword = !password.isNullOrEmpty(),
            )
        } catch (e: CorruptedInputException) {
            if (!password.isNullOrEmpty()) {
                throw ArchivePasswordRequiredException(
                    "Incorrect password or corrupted 7Z archive '$archiveFileName'.",
                    isInvalidPassword = true,
                )
            }
            throw IOException("Corrupted 7Z archive: ${e.message}", e)
        } catch (e: IOException) {
            if (e is ArchivePasswordRequiredException) throw e
            if (e.message?.contains("password", ignoreCase = true) == true ||
                e.message?.contains("corrupt", ignoreCase = true) == true && !password.isNullOrEmpty()
            ) {
                throw ArchivePasswordRequiredException(
                    message = if (password.isNullOrEmpty()) {
                        "'$archiveFileName' is password-protected."
                    } else {
                        "Incorrect password for '$archiveFileName'."
                    },
                    isInvalidPassword = !password.isNullOrEmpty(),
                )
            }
            throw e
        }
        return ExtractionStats(fileCount, dirCount, totalBytes, skipped)
    }

    private fun extractTarStreamToSink(
        rawIn: InputStream,
        format: ArchiveFormat,
        sink: ExtractionSink,
        onProgress: ((Int, String) -> Unit)?,
    ): ExtractionStats {
        var fileCount = 0
        var dirCount = 0
        var totalBytes = 0L
        var skipped = 0
        var entryCounter = 0

        wrapTarStream(rawIn, format).use { tis ->
            var entry = tis.nextTarEntry
            while (entry != null) {
                entryCounter++
                if (entryCounter > MAX_ENTRIES) {
                    throw IOException("Archive exceeds safety limit of $MAX_ENTRIES entries.")
                }
                // Skip symlinks and hardlinks for security
                if (entry.isSymbolicLink || entry.isLink) {
                    skipped++
                    entry = tis.nextTarEntry
                    continue
                }
                val segments = sanitizeEntrySegments(entry.name)
                if (segments == null) {
                    skipped++
                    entry = tis.nextTarEntry
                    continue
                }
                if (entry.isDirectory) {
                    if (sink.ensureDirectory(segments)) dirCount++
                } else {
                    val bytesWritten = sink.writeFile(segments, tis, totalBytes)
                    totalBytes += bytesWritten
                    fileCount++
                    onProgress?.invoke(fileCount, segments.joinToString("/"))
                }
                entry = tis.nextTarEntry
            }
        }
        return ExtractionStats(fileCount, dirCount, totalBytes, skipped)
    }

    private fun wrapTarStream(rawIn: InputStream, format: ArchiveFormat): TarArchiveInputStream {
        val buffered = BufferedInputStream(rawIn)
        val decoded = if (format == ArchiveFormat.TAR_GZ) GZIPInputStream(buffered) else buffered
        return TarArchiveInputStream(decoded)
    }

    private fun createZip4jFile(file: File, password: String?): Zip4jFile {
        return if (!password.isNullOrEmpty()) {
            Zip4jFile(file, password.toCharArray())
        } else {
            Zip4jFile(file)
        }
    }

    private fun openSevenZ(file: File, password: String?): SevenZFile {
        return if (!password.isNullOrEmpty()) {
            SevenZFile(file, password.toCharArray())
        } else {
            SevenZFile(file)
        }
    }

    private fun copyStreamToTempFile(cacheDir: File?, inputStream: InputStream, archiveFileName: String): File {
        val dir = File(cacheDir ?: File(System.getProperty("java.io.tmpdir") ?: "."), "archive_tmp").apply {
            if (!exists()) mkdirs()
        }
        val ext = archiveFileName.substringAfterLast('.', "tmp").take(8).replace(Regex("[^a-zA-Z0-9]"), "")
        val tmpFile = File.createTempFile("mobant_arc_", ".$ext", dir)
        val buffer = ByteArray(BUFFER_SIZE)
        var total = 0L
        try {
            tmpFile.outputStream().buffered().use { out ->
                while (true) {
                    val read = inputStream.read(buffer)
                    if (read <= 0) break
                    total += read
                    if (total > MAX_TOTAL_BYTES) {
                        throw IOException("Archive file exceeds maximum supported size (512 MB).")
                    }
                    out.write(buffer, 0, read)
                }
            }
        } catch (e: Exception) {
            tmpFile.delete()
            throw e
        }
        return tmpFile
    }

    private fun allocateUniqueDir(parentDir: File, baseFolderName: String): File {
        var candidate = File(parentDir, baseFolderName)
        var counter = 1
        while (candidate.exists()) {
            candidate = File(parentDir, "${baseFolderName}_$counter")
            counter++
        }
        candidate.mkdirs()
        return candidate
    }

    private interface ExtractionSink {
        fun ensureDirectory(segments: List<String>): Boolean
        fun writeFile(segments: List<String>, inputStream: InputStream, currentTotalBytes: Long): Long
    }

    private class LocalDirectorySink(targetRoot: File) : ExtractionSink {
        private val canonicalRoot = targetRoot.canonicalFile
        private val rootPrefix = canonicalRoot.path + File.separator
        private val buffer = ByteArray(BUFFER_SIZE)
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
                    if (entryBytes > MAX_SINGLE_FILE_BYTES) {
                        throw IOException("Entry '${segments.joinToString("/")}' exceeds single-file limit (128 MB).")
                    }
                    if (currentTotalBytes + entryBytes > MAX_TOTAL_BYTES) {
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
                    mimeType = guessMimeType(target.name),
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

    private class SafDirectorySink(
        private val context: Context,
        parentDoc: DocumentFile,
        baseFolderName: String,
    ) : ExtractionSink {
        val rootFolderName: String
        private val targetRootDoc: DocumentFile
        private val dirCache = mutableMapOf<String, DocumentFile>()
        private val buffer = ByteArray(BUFFER_SIZE)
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
            val mimeType = guessMimeType(fileName)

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
                        if (entryBytes > MAX_SINGLE_FILE_BYTES) {
                            throw IOException("Entry '${segments.joinToString("/")}' exceeds single-file limit (128 MB).")
                        }
                        if (currentTotalBytes + entryBytes > MAX_TOTAL_BYTES) {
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
}
