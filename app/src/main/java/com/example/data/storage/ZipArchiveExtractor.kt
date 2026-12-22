package com.example.data.storage

import android.content.Context
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.io.IOException
import java.io.InputStream
import org.apache.commons.compress.PasswordRequiredException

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
                val zf = ArchiveFormatExtractors.createZip4jFile(file, password)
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
                    val stream = ArchiveFormatExtractors.wrapTarStream(rawIn, format)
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
                    ArchiveFormatExtractors.openSevenZ(file, password).use { sevenZ ->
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
            ArchiveFormatExtractors.wrapTarStream(inputStream, format).use { tis ->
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
        val stats = ArchiveFormatExtractors.extractArchiveFileToSink(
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
            val stats = ArchiveFormatExtractors.extractTarStreamToSink(inputStream, format, sink, onProgress)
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
                    ArchiveFormatExtractors.extractTarStreamToSink(rawIn, format, sink, onProgress)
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
                    val stats = ArchiveFormatExtractors.extractArchiveFileToSink(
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

    private fun copyStreamToTempFile(cacheDir: File?, inputStream: InputStream, archiveFileName: String): File {
        val dir = File(cacheDir ?: File(System.getProperty("java.io.tmpdir") ?: "."), "archive_tmp").apply {
            if (!exists()) mkdirs()
        }
        val ext = archiveFileName.substringAfterLast('.', "tmp").take(8).replace(Regex("[^a-zA-Z0-9]"), "")
        val tmpFile = File.createTempFile("mobant_arc_", ".$ext", dir)
        val buffer = ByteArray(ARCHIVE_IO_BUFFER_SIZE)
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
}
