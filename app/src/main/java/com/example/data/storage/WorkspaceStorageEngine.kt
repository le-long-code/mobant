package com.example.data.storage

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException

data class CopiedFileResult(
    val file: File,
    val relativePath: String,
    val displayName: String,
    val mimeType: String,
    val sizeBytes: Long,
)

class WorkspaceStorageEngine(
    private val context: Context,
    private val activeSubdirProvider: () -> String = { "" },
) {

    /**
     * Global app-private workspace container (`filesDir/mobant_workspace`).
     * All relative paths stored in Room are anchored to this root so both legacy
     * `"Personal"` files (`captures/...`) and partitioned workspace files
     * (`workspaces/<uid>/captures/...`) resolve unambiguously.
     */
    val storageRootDir: File
        get() = File(context.filesDir, ROOT_FOLDER_NAME).apply { if (!exists()) mkdirs() }

    /**
     * Active workspace directory. Empty subdir keeps legacy root (`Personal`) intact;
     * non-empty subdir resolves to `mobant_workspace/workspaces/<uid>`.
     */
    val rootDir: File
        get() {
            val rawSubdir = activeSubdirProvider().trim().trim('/')
            if (rawSubdir.isEmpty()) return storageRootDir
            val resolved = resolveWithin(storageRootDir, rawSubdir)
            if (!resolved.exists()) resolved.mkdirs()
            return resolved
        }

    fun forWorkspace(storageSubdir: String): WorkspaceStorageEngine =
        WorkspaceStorageEngine(context = context, activeSubdirProvider = { storageSubdir })

    private fun resolveWithin(baseDir: File, relativePath: String): File {
        val baseCanonical = baseDir.canonicalFile
        val candidate = File(baseCanonical, relativePath).canonicalFile
        require(candidate.path == baseCanonical.path || candidate.path.startsWith(baseCanonical.path + File.separator)) {
            "Invalid workspace path traversal attempt: $relativePath"
        }
        return candidate
    }

    fun ensureDefaultFolders(): List<String> {
        DEFAULT_FOLDERS.forEach { folder ->
            File(rootDir, folder).apply { if (!exists()) mkdirs() }
        }
        return listFolders()
    }

    fun sanitizeFolderName(raw: String): String {
        val cleaned = raw.trim()
            .replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
            .trim('_')
        return if (cleaned.isEmpty() || cleaned.equals(RESERVED_WORKSPACES_DIR, ignoreCase = true)) {
            FOLDER_CAPTURES
        } else {
            cleaned
        }
    }

    fun sanitizeFileName(raw: String): String {
        val cleaned = raw.trim()
            .replace(Regex("[/\\\\:*?\"<>|]"), "_")
        return cleaned.ifEmpty { "artifact_${System.currentTimeMillis()}.txt" }
    }

    fun createFolder(rawName: String): String {
        val safeName = sanitizeFolderName(rawName)
        val dir = File(rootDir, safeName)
        if (!dir.exists()) dir.mkdirs()
        return safeName
    }

    fun listFolders(): List<String> {
        val isLegacyRoot = activeSubdirProvider().trim().trim('/').isEmpty()
        val dirs = rootDir.listFiles()
            ?.filter { it.isDirectory && !(isLegacyRoot && it.name == RESERVED_WORKSPACES_DIR) }
            ?.map { it.name }
            ?: emptyList()
        return (DEFAULT_FOLDERS + dirs).distinct().sorted()
    }

    fun resolveFile(relativePath: String): File = resolveWithin(storageRootDir, relativePath)

    fun createTargetFile(folderName: String, fileName: String): File {
        val safeFolder = createFolder(folderName)
        val safeName = sanitizeFileName(fileName)
        val folderDir = File(rootDir, safeFolder)
        var target = File(folderDir, safeName)
        if (target.exists()) {
            val base = safeName.substringBeforeLast('.', safeName)
            val ext = safeName.substringAfterLast('.', "")
            val suffix = System.currentTimeMillis().toString().takeLast(4)
            val unique = if (ext.isNotEmpty() && base != safeName) "${base}_$suffix.$ext" else "${safeName}_$suffix"
            target = File(folderDir, unique)
        }
        return target
    }

    fun relativePathFor(file: File): String {
        val baseCanonical = storageRootDir.canonicalFile
        val targetCanonical = file.canonicalFile
        require(targetCanonical.path == baseCanonical.path || targetCanonical.path.startsWith(baseCanonical.path + File.separator)) {
            "File escapes workspace root: ${file.path}"
        }
        return targetCanonical.relativeTo(baseCanonical).path.replace(File.separatorChar, '/')
    }

    fun copyFileBetweenWorkspaces(
        sourceRelativePath: String,
        targetStorageSubdir: String,
        targetFolderName: String,
        desiredName: String? = null,
    ): CopiedFileResult? {
        val source = resolveFile(sourceRelativePath)
        if (!source.exists() || !source.isFile) return null
        val targetEngine = forWorkspace(targetStorageSubdir)
        val targetFile = targetEngine.createTargetFile(targetFolderName, desiredName ?: source.name)
        return try {
            source.inputStream().use { input ->
                targetFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            CopiedFileResult(
                file = targetFile,
                relativePath = targetEngine.relativePathFor(targetFile),
                displayName = targetFile.name,
                mimeType = "",
                sizeBytes = targetFile.length(),
            )
        } catch (_: IOException) {
            targetFile.delete()
            null
        }
    }

    fun moveFileBetweenWorkspaces(
        sourceRelativePath: String,
        targetStorageSubdir: String,
        targetFolderName: String,
        desiredName: String? = null,
    ): CopiedFileResult? {
        val source = resolveFile(sourceRelativePath)
        if (!source.exists() || !source.isFile) return null
        val copied = copyFileBetweenWorkspaces(sourceRelativePath, targetStorageSubdir, targetFolderName, desiredName)
            ?: return null
        source.delete()
        return copied
    }

    fun deleteWorkspaceDir(storageSubdir: String): Boolean {
        val trimmed = storageSubdir.trim().trim('/')
        if (trimmed.isEmpty() || !trimmed.startsWith("$RESERVED_WORKSPACES_DIR/")) return false
        val target = resolveWithin(storageRootDir, trimmed)
        if (target.canonicalFile == storageRootDir.canonicalFile) return false
        return !target.exists() || target.deleteRecursively()
    }

    fun computeWorkspaceUsageBytes(storageSubdir: String): Long {
        val trimmed = storageSubdir.trim().trim('/')
        val base = if (trimmed.isEmpty()) storageRootDir else resolveWithin(storageRootDir, trimmed)
        if (!base.exists()) return 0L
        return base.walkTopDown()
            .onEnter { dir ->
                !(trimmed.isEmpty() && dir.parentFile?.canonicalFile == storageRootDir.canonicalFile && dir.name == RESERVED_WORKSPACES_DIR)
            }
            .filter { it.isFile }
            .sumOf { it.length() }
    }

    fun writeTextFile(folderName: String, fileName: String, content: String): File {
        val target = createTargetFile(folderName, fileName)
        target.writeText(content, Charsets.UTF_8)
        return target
    }

    fun overwriteTextFile(relativePath: String, content: String): File {
        return writeTextBytesAtomic(relativePath, content.toByteArray(Charsets.UTF_8))
    }

    fun writeTextBytesAtomic(relativePath: String, bytes: ByteArray): File {
        val target = resolveFile(relativePath)
        val parent = target.parentFile ?: rootDir
        if (!parent.exists()) parent.mkdirs()
        val tempFile = File(parent, ".${target.name}.${System.nanoTime()}.tmp")
        try {
            tempFile.outputStream().use { out ->
                out.write(bytes)
                out.fd.sync()
            }
            if (!tempFile.renameTo(target)) {
                // Fallback copy if rename fails on an exotic filesystem
                target.outputStream().use { out ->
                    out.write(bytes)
                    out.fd.sync()
                }
                tempFile.delete()
            }
        } catch (e: IOException) {
            tempFile.delete()
            throw e
        }
        return target
    }

    data class ReadBytesResult(
        val bytes: ByteArray,
        val totalSizeBytes: Long,
        val wasTruncated: Boolean,
    )

    fun readTextBytes(relativePath: String, maxBytes: Int = 2 * 1024 * 1024): ReadBytesResult {
        val file = resolveFile(relativePath)
        if (!file.exists()) return ReadBytesResult(ByteArray(0), 0L, false)
        val totalSize = file.length()
        val out = java.io.ByteArrayOutputStream(minOf(totalSize.toInt().coerceAtLeast(0), maxBytes))
        file.inputStream().use { input ->
            val chunk = ByteArray(8192)
            var remaining = maxBytes
            while (remaining > 0) {
                val read = input.read(chunk, 0, minOf(chunk.size, remaining))
                if (read <= 0) break
                out.write(chunk, 0, read)
                remaining -= read
            }
        }
        val bytes = out.toByteArray()
        return ReadBytesResult(bytes, totalSize, totalSize > maxBytes.toLong())
    }

    fun readTextFile(relativePath: String, maxBytes: Int = 256_000): String {
        return readTextBytes(relativePath, maxBytes).bytes.toString(Charsets.UTF_8)
    }

    fun copyFromUri(sourceUri: Uri, folderName: String, desiredName: String? = null): CopiedFileResult? {
        val resolver = context.contentResolver
        val detectedMime = resolver.getType(sourceUri) ?: "application/octet-stream"
        val queriedName = desiredName ?: queryDisplayName(sourceUri) ?: inferDefaultName(detectedMime)
        val target = createTargetFile(folderName, queriedName)

        return try {
            resolver.openInputStream(sourceUri)?.use { input ->
                target.outputStream().use { output ->
                    input.copyTo(output)
                }
            } ?: return null

            CopiedFileResult(
                file = target,
                relativePath = relativePathFor(target),
                displayName = target.name,
                mimeType = detectedMime,
                sizeBytes = target.length(),
            )
        } catch (_: IOException) {
            target.delete()
            null
        }
    }

    fun ensureTutorialSessionDir(sessionSlug: String): File {
        val safeSlug = sanitizeFolderName(sessionSlug)
        val tutorialsRoot = File(rootDir, FOLDER_TUTORIALS).apply { if (!exists()) mkdirs() }
        return File(tutorialsRoot, safeSlug).apply { if (!exists()) mkdirs() }
    }

    fun copyFromUriToTutorialSession(
        sourceUri: Uri,
        sessionSlug: String,
        desiredName: String? = null,
    ): CopiedFileResult? {
        val resolver = context.contentResolver
        val detectedMime = resolver.getType(sourceUri) ?: "image/png"
        val queriedName = desiredName ?: queryDisplayName(sourceUri) ?: inferDefaultName(detectedMime)
        val safeName = sanitizeFileName(queriedName)
        val sessionDir = ensureTutorialSessionDir(sessionSlug)
        var target = File(sessionDir, safeName)
        if (target.exists()) {
            val base = safeName.substringBeforeLast('.', safeName)
            val ext = safeName.substringAfterLast('.', "")
            val suffix = System.currentTimeMillis().toString().takeLast(4)
            val unique = if (ext.isNotEmpty() && base != safeName) "${base}_$suffix.$ext" else "${safeName}_$suffix"
            target = File(sessionDir, unique)
        }

        return try {
            resolver.openInputStream(sourceUri)?.use { input ->
                target.outputStream().use { output ->
                    input.copyTo(output)
                }
            } ?: return null

            CopiedFileResult(
                file = target,
                relativePath = relativePathFor(target),
                displayName = target.name,
                mimeType = detectedMime,
                sizeBytes = target.length(),
            )
        } catch (_: IOException) {
            target.delete()
            null
        }
    }

    fun saveBitmapToTutorialSession(
        bitmap: Bitmap,
        sessionSlug: String,
        desiredName: String = "frame_${System.currentTimeMillis()}.png",
        compressFormat: Bitmap.CompressFormat = Bitmap.CompressFormat.PNG,
        quality: Int = 100,
        mimeType: String = "image/png",
    ): CopiedFileResult? {
        val safeName = sanitizeFileName(desiredName)
        val sessionDir = ensureTutorialSessionDir(sessionSlug)
        var target = File(sessionDir, safeName)
        if (target.exists()) {
            val base = safeName.substringBeforeLast('.', safeName)
            val ext = safeName.substringAfterLast('.', if (mimeType == "image/jpeg") "jpg" else "png")
            val suffix = System.currentTimeMillis().toString().takeLast(4)
            target = File(sessionDir, "${base}_$suffix.$ext")
        }
        return try {
            target.outputStream().use { out ->
                if (!bitmap.compress(compressFormat, quality.coerceIn(10, 100), out)) {
                    target.delete()
                    return null
                }
            }
            CopiedFileResult(
                file = target,
                relativePath = relativePathFor(target),
                displayName = target.name,
                mimeType = mimeType,
                sizeBytes = target.length(),
            )
        } catch (_: IOException) {
            target.delete()
            null
        }
    }

    fun saveBytesToTutorialCutouts(
        sessionSlug: String,
        desiredName: String,
        bytes: ByteArray,
    ): String? {
        val safeSlug = sanitizeFolderName(sessionSlug)
        val cutoutsDir = File(rootDir, "$FOLDER_TUTORIALS/$safeSlug/cutouts").apply {
            if (!exists()) mkdirs()
        }
        val safeName = sanitizeFileName(desiredName)
        var target = File(cutoutsDir, safeName)
        if (target.exists()) {
            val base = safeName.substringBeforeLast('.', safeName)
            val ext = safeName.substringAfterLast('.', "webp")
            val suffix = System.nanoTime().toString().takeLast(5)
            target = File(cutoutsDir, "${base}_$suffix.$ext")
        }
        return try {
            target.outputStream().use { out ->
                out.write(bytes)
            }
            relativePathFor(target)
        } catch (_: IOException) {
            target.delete()
            null
        }
    }

    fun deleteTutorialSessionDir(sessionSlug: String) {
        val safeSlug = sanitizeFolderName(sessionSlug)
        val dir = resolveWithin(rootDir, "$FOLDER_TUTORIALS/$safeSlug")
        if (dir.exists() && dir.isDirectory) {
            dir.deleteRecursively()
        }
    }

    fun renameFile(relativePath: String, newNameRaw: String): File? {
        val source = resolveFile(relativePath)
        if (!source.exists()) return null
        val safeName = sanitizeFileName(newNameRaw)
        val parent = source.parentFile ?: rootDir
        val dest = File(parent, safeName)
        if (dest.exists()) return null
        return if (source.renameTo(dest)) dest else null
    }

    fun deleteFile(relativePath: String): Boolean {
        val target = resolveFile(relativePath)
        return !target.exists() || target.delete()
    }

    fun getShareUri(relativePath: String): Uri {
        val file = resolveFile(relativePath)
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }

    fun exportToUri(relativePath: String, destinationUri: Uri): Boolean {
        val file = resolveFile(relativePath)
        if (!file.exists()) return false
        return try {
            context.contentResolver.openOutputStream(destinationUri)?.use { output ->
                file.inputStream().use { input ->
                    input.copyTo(output)
                }
            } != null
        } catch (_: IOException) {
            false
        }
    }

    private fun queryDisplayName(uri: Uri): String? = ContentUriUtils.queryDisplayName(context, uri)

    private fun inferDefaultName(mimeType: String): String {
        val ts = System.currentTimeMillis()
        return when {
            mimeType.startsWith("image/") -> "import_$ts.jpg"
            mimeType.startsWith("video/") -> "import_$ts.mp4"
            mimeType == "application/json" -> "artifact_$ts.json"
            mimeType.startsWith("text/") -> "note_$ts.txt"
            else -> "file_$ts.bin"
        }
    }

    companion object {
        const val ROOT_FOLDER_NAME = "mobant_workspace"
        const val RESERVED_WORKSPACES_DIR = "workspaces"
        const val FOLDER_CAPTURES = "captures"
        const val FOLDER_QR_SCANS = "qr_scans"
        const val FOLDER_NOTES = "notes"
        const val FOLDER_IMPORTS = "imports"
        const val FOLDER_TUTORIALS = "tutorials"

        val DEFAULT_FOLDERS = listOf(
            FOLDER_CAPTURES,
            FOLDER_QR_SCANS,
            FOLDER_NOTES,
            FOLDER_IMPORTS,
            FOLDER_TUTORIALS,
        )
    }
}
