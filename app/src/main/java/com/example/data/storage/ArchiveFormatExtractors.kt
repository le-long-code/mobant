package com.example.data.storage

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

internal object ArchiveFormatExtractors {

    fun extractArchiveFileToSink(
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

    fun extractTarStreamToSink(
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
                if (entryCounter > ZipArchiveExtractor.MAX_ENTRIES) {
                    throw IOException("Archive exceeds safety limit of ${ZipArchiveExtractor.MAX_ENTRIES} entries.")
                }
                // Skip symlinks and hardlinks for security
                if (entry.isSymbolicLink || entry.isLink) {
                    skipped++
                    entry = tis.nextTarEntry
                    continue
                }
                val segments = ZipArchiveExtractor.sanitizeEntrySegments(entry.name)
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

    fun wrapTarStream(rawIn: InputStream, format: ArchiveFormat): TarArchiveInputStream {
        val buffered = BufferedInputStream(rawIn)
        val decoded = if (format == ArchiveFormat.TAR_GZ) GZIPInputStream(buffered) else buffered
        return TarArchiveInputStream(decoded)
    }

    fun createZip4jFile(file: File, password: String?): Zip4jFile {
        return if (!password.isNullOrEmpty()) {
            Zip4jFile(file, password.toCharArray())
        } else {
            Zip4jFile(file)
        }
    }

    fun openSevenZ(file: File, password: String?): SevenZFile {
        return if (!password.isNullOrEmpty()) {
            SevenZFile(file, password.toCharArray())
        } else {
            SevenZFile(file)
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
            if (entryCounter > ZipArchiveExtractor.MAX_ENTRIES) {
                throw IOException("Archive exceeds safety limit of ${ZipArchiveExtractor.MAX_ENTRIES} entries.")
            }
            val segments = ZipArchiveExtractor.sanitizeEntrySegments(header.fileName)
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
                    if (entryCounter > ZipArchiveExtractor.MAX_ENTRIES) {
                        throw IOException("Archive exceeds safety limit of ${ZipArchiveExtractor.MAX_ENTRIES} entries.")
                    }
                    val segments = ZipArchiveExtractor.sanitizeEntrySegments(entry.name)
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
}
