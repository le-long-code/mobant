package com.example.ui.texteditor

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.core.miniapp.ArtifactKind
import com.example.data.local.MobantDatabase
import com.example.data.local.TextDocumentEntity
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.repository.MobantRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext

sealed interface LoadDocumentOutcome {
    data class Success(
        val document: ActiveTextDocument,
        val diskText: String,
        val draftText: String?,
        val lastCursorIndex: Int,
    ) : LoadDocumentOutcome

    data class Failure(val reason: String) : LoadDocumentOutcome
}

sealed interface SaveDocumentOutcome {
    data class Success(
        val updatedDocument: ActiveTextDocument,
        val savedBytes: Long,
    ) : SaveDocumentOutcome

    data class ExternalConflict(val message: String) : SaveDocumentOutcome
    data class Failure(val reason: String) : SaveDocumentOutcome
}

class TextDocumentRepository(
    private val context: Context,
    private val mobantRepository: MobantRepository,
) {
    private val database = MobantDatabase.getInstance(context)
    private val textDao = database.textDocumentDao()
    private val artifactDao = database.artifactDao()
    private val storage = mobantRepository.storageEngine
    private val saf = mobantRepository.safFolderManager

    val libraryItems: Flow<List<TextLibraryItem>> = combine(
        mobantRepository.artifacts,
        textDao.observeAll(),
    ) { artifacts, savedRecords ->
        val recordsByKey = savedRecords.associateBy { it.sourceKey }
        val result = LinkedHashMap<String, TextLibraryItem>()

        // Include eligible Workspace text & Markdown artifacts
        artifacts
            .filter { TextDocumentTools.isMarkdownOrTextFile(it.mimeType, it.name) }
            .forEach { artifact ->
                val key = TextDocumentTools.workspaceSourceKey(artifact.relativePath)
                val record = recordsByKey[key]
                result[key] = TextLibraryItem(
                    sourceKey = key,
                    sourceType = TextDocumentSourceType.WORKSPACE,
                    uriOrPath = artifact.relativePath,
                    displayName = artifact.name,
                    folderLabel = "/${artifact.folderName}",
                    format = TextDocumentFormat.fromStored(
                        record?.format ?: TextDocumentTools.detectFormat(artifact.name, artifact.mimeType).name,
                    ),
                    sizeBytes = artifact.sizeBytes,
                    isPinned = record?.isPinned ?: false,
                    isReadOnly = false,
                    hasDraft = !record?.draftText.isNullOrEmpty(),
                    lastOpenedAtEpochMs = record?.lastOpenedAtEpochMs ?: artifact.updatedAtEpochMs,
                    updatedAtEpochMs = maxOf(artifact.updatedAtEpochMs, record?.updatedAtEpochMs ?: 0L),
                    workspaceArtifactId = artifact.id,
                )
            }

        // Include remembered SAF device documents
        savedRecords
            .filter { it.sourceType == TextDocumentSourceType.SAF.name }
            .forEach { record ->
                result[record.sourceKey] = TextLibraryItem(
                    sourceKey = record.sourceKey,
                    sourceType = TextDocumentSourceType.SAF,
                    uriOrPath = record.uriOrPath,
                    displayName = record.displayName,
                    folderLabel = "Device (SAF)",
                    format = TextDocumentFormat.fromStored(record.format),
                    sizeBytes = record.sizeBytes,
                    isPinned = record.isPinned,
                    isReadOnly = record.isReadOnly,
                    hasDraft = !record.draftText.isNullOrEmpty(),
                    lastOpenedAtEpochMs = record.lastOpenedAtEpochMs,
                    updatedAtEpochMs = record.updatedAtEpochMs,
                    workspaceArtifactId = null,
                )
            }

        result.values.sortedWith(
            compareByDescending<TextLibraryItem> { it.isPinned }
                .thenByDescending { it.lastOpenedAtEpochMs }
                .thenBy { it.displayName.lowercase() },
        )
    }

    suspend fun loadWorkspaceDocument(relativePath: String, artifactId: Long? = null): LoadDocumentOutcome =
        withContext(Dispatchers.IO) {
            val file = runCatching { storage.resolveFile(relativePath) }.getOrNull()
                ?: return@withContext LoadDocumentOutcome.Failure("Invalid workspace path.")
            if (!file.exists()) {
                return@withContext LoadDocumentOutcome.Failure("File no longer exists in Workspace.")
            }

            val artifact = artifactId?.let { artifactDao.getById(it) }
                ?: artifactDao.getByRelativePath(relativePath)
            val key = TextDocumentTools.workspaceSourceKey(relativePath)
            val existing = textDao.getBySourceKey(key)

            val readResult = runCatching {
                storage.readTextBytes(relativePath, TextDocumentTools.MAX_EDITABLE_BYTES)
            }.getOrNull() ?: return@withContext LoadDocumentOutcome.Failure("Unable to read file contents.")

            val decoded = TextDocumentTools.decodeUtf8WithBomAndEol(readResult.bytes)
            val hash = TextDocumentTools.computeSha256Hex(readResult.bytes)
            val format = TextDocumentTools.detectFormat(file.name, artifact?.mimeType.orEmpty())
            val now = System.currentTimeMillis()
            val folderLabel = artifact?.folderName?.let { "/$it" }
                ?: relativePath.substringBeforeLast('/', "notes").let { "/$it" }

            // Discard stale draft if identical to saved content
            val validDraft = existing?.draftText?.takeIf { it != decoded.text && !readResult.wasTruncated }

            textDao.upsert(
                TextDocumentEntity(
                    sourceKey = key,
                    sourceType = TextDocumentSourceType.WORKSPACE.name,
                    uriOrPath = relativePath,
                    displayName = file.name,
                    format = format.name,
                    isPinned = existing?.isPinned ?: false,
                    contentHash = hash,
                    sizeBytes = readResult.totalSizeBytes,
                    lineEnding = decoded.lineEnding.name,
                    hasBom = decoded.hasBom,
                    lastCursorIndex = (existing?.lastCursorIndex ?: 0).coerceIn(0, decoded.text.length),
                    isReadOnly = readResult.wasTruncated,
                    lastOpenedAtEpochMs = now,
                    draftText = validDraft,
                    updatedAtEpochMs = now,
                ),
            )

            LoadDocumentOutcome.Success(
                document = ActiveTextDocument(
                    sourceKey = key,
                    sourceType = TextDocumentSourceType.WORKSPACE,
                    uriOrPath = relativePath,
                    displayName = file.name,
                    folderLabel = folderLabel,
                    format = format,
                    sizeBytes = readResult.totalSizeBytes,
                    lineEnding = decoded.lineEnding,
                    hasBom = decoded.hasBom,
                    contentHash = hash,
                    isPinned = existing?.isPinned ?: false,
                    isReadOnly = readResult.wasTruncated,
                    wasTruncated = readResult.wasTruncated,
                    workspaceArtifactId = artifact?.id,
                ),
                diskText = decoded.text,
                draftText = validDraft,
                lastCursorIndex = existing?.lastCursorIndex ?: 0,
            )
        }

    suspend fun loadSafDocument(uri: Uri, persistPermission: Boolean = true): LoadDocumentOutcome =
        withContext(Dispatchers.IO) {
            val uriString = uri.toString()
            if (persistPermission) {
                saf.persistDocumentPermission(uri)
            }
            val stat = saf.statDocument(uriString)
            val displayName = stat?.name ?: queryDisplayName(uri) ?: "document.txt"
            val mimeType = stat?.mimeType ?: context.contentResolver.getType(uri).orEmpty()
            val canWrite = stat?.canWrite ?: false

            val readResult = saf.readTextBytes(uriString, TextDocumentTools.MAX_EDITABLE_BYTES)
                ?: return@withContext LoadDocumentOutcome.Failure(
                    "Unable to open device file. Permission may have been revoked or the file was moved.",
                )

            val decoded = TextDocumentTools.decodeUtf8WithBomAndEol(readResult.bytes)
            val hash = TextDocumentTools.computeSha256Hex(readResult.bytes)
            val format = TextDocumentTools.detectFormat(displayName, mimeType)
            val key = TextDocumentTools.safSourceKey(uriString)
            val existing = textDao.getBySourceKey(key)
            val now = System.currentTimeMillis()
            val isReadOnly = !canWrite || readResult.wasTruncated
            val validDraft = existing?.draftText?.takeIf { it != decoded.text && !readResult.wasTruncated }

            textDao.upsert(
                TextDocumentEntity(
                    sourceKey = key,
                    sourceType = TextDocumentSourceType.SAF.name,
                    uriOrPath = uriString,
                    displayName = displayName,
                    format = format.name,
                    isPinned = existing?.isPinned ?: false,
                    contentHash = hash,
                    sizeBytes = readResult.totalSizeBytes,
                    lineEnding = decoded.lineEnding.name,
                    hasBom = decoded.hasBom,
                    lastCursorIndex = (existing?.lastCursorIndex ?: 0).coerceIn(0, decoded.text.length),
                    isReadOnly = isReadOnly,
                    lastOpenedAtEpochMs = now,
                    draftText = validDraft,
                    updatedAtEpochMs = now,
                ),
            )

            LoadDocumentOutcome.Success(
                document = ActiveTextDocument(
                    sourceKey = key,
                    sourceType = TextDocumentSourceType.SAF,
                    uriOrPath = uriString,
                    displayName = displayName,
                    folderLabel = "Device (SAF)",
                    format = format,
                    sizeBytes = readResult.totalSizeBytes,
                    lineEnding = decoded.lineEnding,
                    hasBom = decoded.hasBom,
                    contentHash = hash,
                    isPinned = existing?.isPinned ?: false,
                    isReadOnly = isReadOnly,
                    wasTruncated = readResult.wasTruncated,
                    workspaceArtifactId = null,
                ),
                diskText = decoded.text,
                draftText = validDraft,
                lastCursorIndex = existing?.lastCursorIndex ?: 0,
            )
        }

    suspend fun saveDocument(
        document: ActiveTextDocument,
        text: String,
        cursorIndex: Int,
        forceOverwrite: Boolean = false,
    ): SaveDocumentOutcome = withContext(Dispatchers.IO) {
        if (document.isReadOnly) {
            return@withContext SaveDocumentOutcome.Failure("This file is read-only. Use Save Copy instead.")
        }

        val encodedBytes = TextDocumentTools.encodeWithBomAndEol(text, document.lineEnding, document.hasBom)
        val newHash = TextDocumentTools.computeSha256Hex(encodedBytes)
        val now = System.currentTimeMillis()

        when (document.sourceType) {
            TextDocumentSourceType.WORKSPACE -> {
                if (!forceOverwrite && document.contentHash.isNotEmpty()) {
                    val currentOnDisk = runCatching {
                        storage.readTextBytes(document.uriOrPath, TextDocumentTools.MAX_EDITABLE_BYTES)
                    }.getOrNull()
                    if (currentOnDisk != null && !currentOnDisk.wasTruncated) {
                        val diskHash = TextDocumentTools.computeSha256Hex(currentOnDisk.bytes)
                        if (diskHash != document.contentHash) {
                            return@withContext SaveDocumentOutcome.ExternalConflict(
                                "This file was modified outside Text Editor. Reload or overwrite to continue.",
                            )
                        }
                    }
                }

                val savedFile = runCatching {
                    storage.writeTextBytesAtomic(document.uriOrPath, encodedBytes)
                }.getOrNull() ?: return@withContext SaveDocumentOutcome.Failure("Failed to save Workspace file.")

                val summary = text.lineSequence().firstOrNull { it.isNotBlank() }?.take(100) ?: document.displayName
                val artifact = document.workspaceArtifactId?.let { artifactDao.getById(it) }
                    ?: artifactDao.getByRelativePath(document.uriOrPath)
                if (artifact != null) {
                    artifactDao.update(
                        artifact.copy(
                            sizeBytes = savedFile.length(),
                            metadataSummary = summary,
                            updatedAtEpochMs = now,
                        ),
                    )
                }

                textDao.upsert(
                    TextDocumentEntity(
                        sourceKey = document.sourceKey,
                        sourceType = TextDocumentSourceType.WORKSPACE.name,
                        uriOrPath = document.uriOrPath,
                        displayName = document.displayName,
                        format = document.format.name,
                        isPinned = document.isPinned,
                        contentHash = newHash,
                        sizeBytes = savedFile.length(),
                        lineEnding = document.lineEnding.name,
                        hasBom = document.hasBom,
                        lastCursorIndex = cursorIndex.coerceIn(0, text.length),
                        isReadOnly = false,
                        lastOpenedAtEpochMs = now,
                        draftText = null,
                        updatedAtEpochMs = now,
                    ),
                )

                SaveDocumentOutcome.Success(
                    updatedDocument = document.copy(
                        sizeBytes = savedFile.length(),
                        contentHash = newHash,
                    ),
                    savedBytes = savedFile.length(),
                )
            }

            TextDocumentSourceType.SAF -> {
                if (!forceOverwrite && document.contentHash.isNotEmpty()) {
                    val currentOnDisk = saf.readTextBytes(document.uriOrPath, TextDocumentTools.MAX_EDITABLE_BYTES)
                    if (currentOnDisk != null && !currentOnDisk.wasTruncated) {
                        val diskHash = TextDocumentTools.computeSha256Hex(currentOnDisk.bytes)
                        if (diskHash != document.contentHash) {
                            return@withContext SaveDocumentOutcome.ExternalConflict(
                                "This device file was changed by another app. Reload or overwrite to continue.",
                            )
                        }
                    }
                }

                val ok = saf.writeTextBytes(document.uriOrPath, encodedBytes)
                if (!ok) {
                    return@withContext SaveDocumentOutcome.Failure(
                        "Unable to write back to device file. Use Save Copy to export changes.",
                    )
                }

                val newSize = encodedBytes.size.toLong()
                textDao.upsert(
                    TextDocumentEntity(
                        sourceKey = document.sourceKey,
                        sourceType = TextDocumentSourceType.SAF.name,
                        uriOrPath = document.uriOrPath,
                        displayName = document.displayName,
                        format = document.format.name,
                        isPinned = document.isPinned,
                        contentHash = newHash,
                        sizeBytes = newSize,
                        lineEnding = document.lineEnding.name,
                        hasBom = document.hasBom,
                        lastCursorIndex = cursorIndex.coerceIn(0, text.length),
                        isReadOnly = false,
                        lastOpenedAtEpochMs = now,
                        draftText = null,
                        updatedAtEpochMs = now,
                    ),
                )

                SaveDocumentOutcome.Success(
                    updatedDocument = document.copy(
                        sizeBytes = newSize,
                        contentHash = newHash,
                    ),
                    savedBytes = newSize,
                )
            }
        }
    }

    suspend fun createWorkspaceDocument(
        folderName: String,
        rawFileName: String,
        format: TextDocumentFormat,
        initialText: String,
    ): LoadDocumentOutcome = withContext(Dispatchers.IO) {
        val safeName = TextDocumentTools.normalizeFileName(rawFileName, format)
        val mime = if (TextDocumentTools.isMarkdownFile(safeName)) "text/markdown" else "text/plain"
        val file = storage.writeTextFile(folderName, safeName, initialText)
        val relPath = storage.relativePathFor(file)
        val summary = initialText.lineSequence().firstOrNull { it.isNotBlank() }?.take(100) ?: "Text document"
        val tag = if (format == TextDocumentFormat.MARKDOWN) "doc,markdown" else "doc,text"
        val artifactId = artifactDao.insert(
            WorkspaceArtifactEntity(
                name = file.name,
                folderName = folderName,
                relativePath = relPath,
                kind = ArtifactKind.DOCUMENT.name,
                mimeType = mime,
                sizeBytes = file.length(),
                sourceMiniApp = "TEXT_EDITOR",
                metadataSummary = summary,
                tags = tag,
            ),
        )
        loadWorkspaceDocument(relPath, artifactId)
    }

    suspend fun saveCopyToWorkspace(
        folderName: String,
        rawFileName: String,
        format: TextDocumentFormat,
        text: String,
        lineEnding: LineEnding,
        hasBom: Boolean,
    ): LoadDocumentOutcome = withContext(Dispatchers.IO) {
        val safeName = TextDocumentTools.normalizeFileName(rawFileName, format)
        val bytes = TextDocumentTools.encodeWithBomAndEol(text, lineEnding, hasBom)
        val file = storage.createTargetFile(folderName, safeName)
        val relPath = storage.relativePathFor(file)
        storage.writeTextBytesAtomic(relPath, bytes)
        val mime = if (TextDocumentTools.isMarkdownFile(file.name)) "text/markdown" else "text/plain"
        val summary = text.lineSequence().firstOrNull { it.isNotBlank() }?.take(100) ?: "Text document"
        val artifactId = artifactDao.insert(
            WorkspaceArtifactEntity(
                name = file.name,
                folderName = folderName,
                relativePath = relPath,
                kind = ArtifactKind.DOCUMENT.name,
                mimeType = mime,
                sizeBytes = file.length(),
                sourceMiniApp = "TEXT_EDITOR",
                metadataSummary = summary,
                tags = if (format == TextDocumentFormat.MARKDOWN) "doc,markdown" else "doc,text",
            ),
        )
        loadWorkspaceDocument(relPath, artifactId)
    }

    suspend fun saveCopyToSafUri(
        destinationUri: Uri,
        text: String,
        lineEnding: LineEnding,
        hasBom: Boolean,
    ): Boolean = withContext(Dispatchers.IO) {
        saf.persistDocumentPermission(destinationUri)
        val bytes = TextDocumentTools.encodeWithBomAndEol(text, lineEnding, hasBom)
        saf.writeTextBytes(destinationUri.toString(), bytes)
    }

    suspend fun persistDraft(sourceKey: String, draftText: String?, cursorIndex: Int) =
        withContext(Dispatchers.IO) {
            textDao.updateDraft(sourceKey, draftText, cursorIndex, System.currentTimeMillis())
        }

    suspend fun togglePinned(sourceKey: String, pinned: Boolean) = withContext(Dispatchers.IO) {
        textDao.updatePinned(sourceKey, pinned, System.currentTimeMillis())
    }

    suspend fun renameWorkspaceDocument(document: ActiveTextDocument, newNameRaw: String): LoadDocumentOutcome =
        withContext(Dispatchers.IO) {
            if (document.sourceType != TextDocumentSourceType.WORKSPACE) {
                return@withContext LoadDocumentOutcome.Failure("Rename is supported for Workspace files.")
            }
            val safeName = TextDocumentTools.normalizeFileName(newNameRaw, document.format)
            val artifact = document.workspaceArtifactId?.let { artifactDao.getById(it) }
                ?: artifactDao.getByRelativePath(document.uriOrPath)
                ?: return@withContext LoadDocumentOutcome.Failure("Workspace record not found.")

            val renamed = mobantRepository.renameWorkspaceArtifact(artifact, safeName)
                ?: return@withContext LoadDocumentOutcome.Failure("Rename failed (a file with that name may exist).")

            val oldRecord = textDao.getBySourceKey(document.sourceKey)
            textDao.deleteBySourceKey(document.sourceKey)
            val newKey = TextDocumentTools.workspaceSourceKey(renamed.relativePath)
            val now = System.currentTimeMillis()
            val newFormat = TextDocumentTools.detectFormat(renamed.name, renamed.mimeType)
            if (oldRecord != null) {
                textDao.upsert(
                    oldRecord.copy(
                        sourceKey = newKey,
                        uriOrPath = renamed.relativePath,
                        displayName = renamed.name,
                        format = newFormat.name,
                        updatedAtEpochMs = now,
                    ),
                )
            }
            loadWorkspaceDocument(renamed.relativePath, renamed.id)
        }

    suspend fun deleteItem(item: TextLibraryItem): Boolean = withContext(Dispatchers.IO) {
        when (item.sourceType) {
            TextDocumentSourceType.WORKSPACE -> {
                val artifact = item.workspaceArtifactId?.let { artifactDao.getById(it) }
                    ?: artifactDao.getByRelativePath(item.uriOrPath)
                val deleted = if (artifact != null) {
                    mobantRepository.deleteWorkspaceArtifact(artifact)
                } else {
                    storage.deleteFile(item.uriOrPath)
                }
                if (deleted) {
                    textDao.deleteBySourceKey(item.sourceKey)
                }
                deleted
            }
            TextDocumentSourceType.SAF -> {
                // Only remove from Text Editor library; do not destructively delete user device files.
                textDao.deleteBySourceKey(item.sourceKey)
                true
            }
        }
    }

    suspend fun recordHandoff(fromMiniApp: String, toMiniApp: String, actionLabel: String, artifactName: String) {
        mobantRepository.recordHandoff(fromMiniApp, toMiniApp, actionLabel, artifactName)
    }

    fun getWorkspaceShareUri(relativePath: String): Uri = storage.getShareUri(relativePath)

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) c.getString(idx) else null
            } else null
        }
    }.getOrNull()
}
