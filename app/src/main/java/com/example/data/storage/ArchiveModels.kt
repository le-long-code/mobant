package com.example.data.storage

import java.io.File
import java.io.IOException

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

internal data class ExtractionStats(
    val fileCount: Int,
    val dirCount: Int,
    val totalBytes: Long,
    val skipped: Int,
)
