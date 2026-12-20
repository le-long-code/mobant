package com.example.data.storage

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.io.IOException

data class SafEntry(
    val uriString: String,
    val name: String,
    val isDirectory: Boolean,
    val mimeType: String,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val canWrite: Boolean,
)

class SafFolderManager(private val context: Context) {

    fun persistTreePermission(treeUri: Uri): Pair<String, String>? {
        val resolver = context.contentResolver
        val rwFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        try {
            resolver.takePersistableUriPermission(treeUri, rwFlags)
        } catch (_: SecurityException) {
            try {
                resolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: SecurityException) {
                return null
            }
        }
        val doc = DocumentFile.fromTreeUri(context, treeUri) ?: return null
        val label = doc.name ?: treeUri.lastPathSegment ?: "External Folder"
        return treeUri.toString() to label
    }

    fun releaseTreePermission(treeUriString: String) {
        val uri = Uri.parse(treeUriString)
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        try {
            context.contentResolver.releasePersistableUriPermission(uri, flags)
        } catch (_: SecurityException) {
            // Permission may have already been revoked by the OS or user.
        }
    }

    fun listChildren(treeUriString: String, subFolderUriString: String? = null): List<SafEntry> {
        val targetDoc = if (subFolderUriString != null) {
            DocumentFile.fromTreeUri(context, Uri.parse(subFolderUriString))
        } else {
            DocumentFile.fromTreeUri(context, Uri.parse(treeUriString))
        } ?: return emptyList()

        if (!targetDoc.exists() || !targetDoc.isDirectory) return emptyList()

        return targetDoc.listFiles()
            .mapNotNull { doc ->
                val name = doc.name ?: return@mapNotNull null
                SafEntry(
                    uriString = doc.uri.toString(),
                    name = name,
                    isDirectory = doc.isDirectory,
                    mimeType = doc.type ?: if (doc.isDirectory) "vnd.android.document/directory" else "application/octet-stream",
                    sizeBytes = doc.length(),
                    lastModifiedMs = doc.lastModified(),
                    canWrite = doc.canWrite(),
                )
            }
            .sortedWith(compareByDescending<SafEntry> { it.isDirectory }.thenBy { it.name.lowercase() })
    }

    data class SafReadResult(
        val bytes: ByteArray,
        val totalSizeBytes: Long,
        val wasTruncated: Boolean,
    )

    fun persistDocumentPermission(documentUri: Uri): Boolean {
        val resolver = context.contentResolver
        val rwFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        return try {
            resolver.takePersistableUriPermission(documentUri, rwFlags)
            true
        } catch (_: SecurityException) {
            try {
                resolver.takePersistableUriPermission(documentUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                false
            } catch (_: SecurityException) {
                false
            }
        }
    }

    fun statDocument(fileUriString: String): SafEntry? {
        val uri = Uri.parse(fileUriString)
        return try {
            val doc = DocumentFile.fromSingleUri(context, uri) ?: return null
            if (!doc.exists()) return null
            SafEntry(
                uriString = doc.uri.toString(),
                name = doc.name ?: uri.lastPathSegment ?: "document.txt",
                isDirectory = doc.isDirectory,
                mimeType = doc.type ?: "text/plain",
                sizeBytes = doc.length(),
                lastModifiedMs = doc.lastModified(),
                canWrite = doc.canWrite(),
            )
        } catch (_: SecurityException) {
            null
        }
    }

    fun readTextBytes(fileUriString: String, maxBytes: Int = 2 * 1024 * 1024): SafReadResult? {
        val uri = Uri.parse(fileUriString)
        return try {
            val totalSize = statDocument(fileUriString)?.sizeBytes ?: -1L
            val out = java.io.ByteArrayOutputStream()
            var extraByteRead = false
            context.contentResolver.openInputStream(uri)?.use { input ->
                val chunk = ByteArray(8192)
                var remaining = maxBytes
                while (remaining > 0) {
                    val read = input.read(chunk, 0, minOf(chunk.size, remaining))
                    if (read <= 0) break
                    out.write(chunk, 0, read)
                    remaining -= read
                }
                if (remaining == 0 && input.read() != -1) {
                    extraByteRead = true
                }
            } ?: return null
            val bytes = out.toByteArray()
            val effectiveSize = if (totalSize >= bytes.size.toLong()) totalSize else bytes.size.toLong()
            SafReadResult(bytes, effectiveSize, extraByteRead || (totalSize > maxBytes.toLong()))
        } catch (_: IOException) {
            null
        } catch (_: SecurityException) {
            null
        }
    }

    fun readTextContent(fileUriString: String, maxBytes: Int = 256_000): String {
        return readTextBytes(fileUriString, maxBytes)?.bytes?.toString(Charsets.UTF_8).orEmpty()
    }

    fun writeTextBytes(fileUriString: String, bytes: ByteArray): Boolean {
        val uri = Uri.parse(fileUriString)
        return try {
            val stream = runCatching {
                context.contentResolver.openOutputStream(uri, "wt")
            }.getOrNull() ?: context.contentResolver.openOutputStream(uri, "w")
            ?: context.contentResolver.openOutputStream(uri)
            stream?.use { out ->
                out.write(bytes)
                out.flush()
            } != null
        } catch (_: IOException) {
            false
        } catch (_: SecurityException) {
            false
        }
    }

    fun copyWorkspaceFileIntoSaf(
        sourceFile: File,
        targetTreeUriString: String,
        fileName: String,
        mimeType: String,
    ): SafEntry? {
        val treeDoc = DocumentFile.fromTreeUri(context, Uri.parse(targetTreeUriString)) ?: return null
        if (!treeDoc.canWrite()) return null
        val created = treeDoc.createFile(mimeType, fileName) ?: return null
        return try {
            context.contentResolver.openOutputStream(created.uri)?.use { out ->
                sourceFile.inputStream().use { input -> input.copyTo(out) }
            } ?: return null
            SafEntry(
                uriString = created.uri.toString(),
                name = created.name ?: fileName,
                isDirectory = false,
                mimeType = created.type ?: mimeType,
                sizeBytes = sourceFile.length(),
                lastModifiedMs = created.lastModified(),
                canWrite = created.canWrite(),
            )
        } catch (_: IOException) {
            created.delete()
            null
        }
    }

    fun deleteDocument(fileUriString: String): Boolean {
        val doc = DocumentFile.fromSingleUri(context, Uri.parse(fileUriString)) ?: return false
        return try {
            doc.delete()
        } catch (_: SecurityException) {
            false
        }
    }
}
