package com.example.data.text

import android.content.Context
import android.net.Uri
import com.example.core.miniapp.ArtifactKind
import com.example.data.storage.ContentUriUtils
import com.example.data.local.MobantDatabase
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.repository.MobantRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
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

@OptIn(ExperimentalCoroutinesApi::class)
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
        mobantRepository.activeWorkspaceIdFlow.flatMapLatest { workspaceId ->
            textDao.observeForWorkspace(workspaceId)
        },
    ) { artifacts, savedRecords ->
        val recordsByKey = savedRecords.associateBy { it.sourceKey }
        val result = LinkedHashMap<String, TextLibraryItem>()

        // Include eligible Workspace text & Markdown artifacts
        artifacts
            .filter { TextDocumentCodec.isMarkdownOrTextFile(it.mimeType, it.name) }
            .forEach { artifact ->
                val key = TextDocumentCodec.workspaceSourceKey(artifact.relativePath)
                result[key] = buildWorkspaceLibraryItem(artifact, key, recordsByKey[key])
            }

        // Include remembered SAF device documents
        savedRecords
            .filter { it.sourceType == TextDocumentSourceType.SAF.name }
            .forEach { record ->
                result[record.sourceKey] = record.toSafLibraryItem()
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

            val workspaceId = mobantRepository.activeWorkspaceId()
            val ownerUserId = mobantRepository.activeUserId()
            val artifact = artifactId?.let { artifactDao.getById(it) }
                ?: artifactDao.getByWorkspaceAndRelativePath(workspaceId, relativePath)
            val key = TextDocumentCodec.workspaceSourceKey(relativePath)
            val existing = textDao.getBySourceKey(key)

            val readResult = runCatching {
                storage.readTextBytes(relativePath, TextDocumentCodec.MAX_EDITABLE_BYTES)
            }.getOrNull() ?: return@withContext LoadDocumentOutcome.Failure("Unable to read file contents.")

            val decoded = TextDocumentCodec.decodeUtf8WithBomAndEol(readResult.bytes)
            val hash = TextDocumentCodec.computeSha256Hex(readResult.bytes)
            val format = TextDocumentCodec.detectFormat(file.name, artifact?.mimeType.orEmpty())
            val now = System.currentTimeMillis()
            val folderLabel = artifact?.folderName?.let { "/$it" }
                ?: relativePath.substringBeforeLast('/', "notes").let { "/$it" }

            // Discard stale draft if identical to saved content
            val validDraft = existing?.draftText?.takeIf { it != decoded.text && !readResult.wasTruncated }

            textDao.upsert(
                buildLoadedTextDocumentRecord(
                    sourceKey = key,
                    sourceType = TextDocumentSourceType.WORKSPACE,
                    uriOrPath = relativePath,
                    displayName = file.name,
                    format = format,
                    existing = existing,
                    hash = hash,
                    totalSizeBytes = readResult.totalSizeBytes,
                    decoded = decoded,
                    isReadOnly = readResult.wasTruncated,
                    validDraft = validDraft,
                    now = now,
                    workspaceId = artifact?.workspaceId ?: workspaceId,
                    ownerUserId = artifact?.ownerUserId ?: ownerUserId,
                ),
            )

            LoadDocumentOutcome.Success(
                document = buildActiveTextDocument(
                    sourceKey = key,
                    sourceType = TextDocumentSourceType.WORKSPACE,
                    uriOrPath = relativePath,
                    displayName = file.name,
                    folderLabel = folderLabel,
                    format = format,
                    totalSizeBytes = readResult.totalSizeBytes,
                    decoded = decoded,
                    hash = hash,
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

            val readResult = saf.readTextBytes(uriString, TextDocumentCodec.MAX_EDITABLE_BYTES)
                ?: return@withContext LoadDocumentOutcome.Failure(
                    "Unable to open device file. Permission may have been revoked or the file was moved.",
                )

            val decoded = TextDocumentCodec.decodeUtf8WithBomAndEol(readResult.bytes)
            val hash = TextDocumentCodec.computeSha256Hex(readResult.bytes)
            val format = TextDocumentCodec.detectFormat(displayName, mimeType)
            val key = TextDocumentCodec.safSourceKey(uriString)
            val existing = textDao.getBySourceKey(key)
            val now = System.currentTimeMillis()
            val isReadOnly = !canWrite || readResult.wasTruncated
            val validDraft = existing?.draftText?.takeIf { it != decoded.text && !readResult.wasTruncated }

            textDao.upsert(
                buildLoadedTextDocumentRecord(
                    sourceKey = key,
                    sourceType = TextDocumentSourceType.SAF,
                    uriOrPath = uriString,
                    displayName = displayName,
                    format = format,
                    existing = existing,
                    hash = hash,
                    totalSizeBytes = readResult.totalSizeBytes,
                    decoded = decoded,
                    isReadOnly = isReadOnly,
                    validDraft = validDraft,
                    now = now,
                    workspaceId = existing?.workspaceId ?: mobantRepository.activeWorkspaceId(),
                    ownerUserId = existing?.ownerUserId ?: mobantRepository.activeUserId(),
                ),
            )

            LoadDocumentOutcome.Success(
                document = buildActiveTextDocument(
                    sourceKey = key,
                    sourceType = TextDocumentSourceType.SAF,
                    uriOrPath = uriString,
                    displayName = displayName,
                    folderLabel = "Device (SAF)",
                    format = format,
                    totalSizeBytes = readResult.totalSizeBytes,
                    decoded = decoded,
                    hash = hash,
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

        val encodedBytes = TextDocumentCodec.encodeWithBomAndEol(text, document.lineEnding, document.hasBom)
        val newHash = TextDocumentCodec.computeSha256Hex(encodedBytes)
        val now = System.currentTimeMillis()

        when (document.sourceType) {
            TextDocumentSourceType.WORKSPACE -> {
                if (!forceOverwrite && document.contentHash.isNotEmpty()) {
                    val currentOnDisk = runCatching {
                        storage.readTextBytes(document.uriOrPath, TextDocumentCodec.MAX_EDITABLE_BYTES)
                    }.getOrNull()
                    if (currentOnDisk != null && !currentOnDisk.wasTruncated) {
                        val diskHash = TextDocumentCodec.computeSha256Hex(currentOnDisk.bytes)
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
                    buildSavedTextDocumentEntity(
                        document = document,
                        newHash = newHash,
                        savedSizeBytes = savedFile.length(),
                        cursorIndex = cursorIndex,
                        textLength = text.length,
                        now = now,
                        workspaceId = mobantRepository.activeWorkspaceId(),
                        ownerUserId = mobantRepository.activeUserId(),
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
                    val currentOnDisk = saf.readTextBytes(document.uriOrPath, TextDocumentCodec.MAX_EDITABLE_BYTES)
                    if (currentOnDisk != null && !currentOnDisk.wasTruncated) {
                        val diskHash = TextDocumentCodec.computeSha256Hex(currentOnDisk.bytes)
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
                    buildSavedTextDocumentEntity(
                        document = document,
                        newHash = newHash,
                        savedSizeBytes = newSize,
                        cursorIndex = cursorIndex,
                        textLength = text.length,
                        now = now,
                        workspaceId = mobantRepository.activeWorkspaceId(),
                        ownerUserId = mobantRepository.activeUserId(),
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
        val safeName = TextDocumentCodec.normalizeFileName(rawFileName, format)
        val mime = if (TextDocumentCodec.isMarkdownFile(safeName)) "text/markdown" else "text/plain"
        val file = storage.writeTextFile(folderName, safeName, initialText)
        val relPath = storage.relativePathFor(file)
        val summary = initialText.lineSequence().firstOrNull { it.isNotBlank() }?.take(100) ?: "Text document"
        val tag = if (format == TextDocumentFormat.MARKDOWN) "doc,markdown" else "doc,text"
        val artifactId = artifactDao.insert(
            WorkspaceArtifactEntity(
                workspaceId = mobantRepository.activeWorkspaceId(),
                ownerUserId = mobantRepository.activeUserId(),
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
        val safeName = TextDocumentCodec.normalizeFileName(rawFileName, format)
        val bytes = TextDocumentCodec.encodeWithBomAndEol(text, lineEnding, hasBom)
        val file = storage.createTargetFile(folderName, safeName)
        val relPath = storage.relativePathFor(file)
        storage.writeTextBytesAtomic(relPath, bytes)
        val mime = if (TextDocumentCodec.isMarkdownFile(file.name)) "text/markdown" else "text/plain"
        val summary = text.lineSequence().firstOrNull { it.isNotBlank() }?.take(100) ?: "Text document"
        val artifactId = artifactDao.insert(
            WorkspaceArtifactEntity(
                workspaceId = mobantRepository.activeWorkspaceId(),
                ownerUserId = mobantRepository.activeUserId(),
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
        val bytes = TextDocumentCodec.encodeWithBomAndEol(text, lineEnding, hasBom)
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
            val safeName = TextDocumentCodec.normalizeFileName(newNameRaw, document.format)
            val artifact = document.workspaceArtifactId?.let { artifactDao.getById(it) }
                ?: artifactDao.getByRelativePath(document.uriOrPath)
                ?: return@withContext LoadDocumentOutcome.Failure("Workspace record not found.")

            val renamed = mobantRepository.renameWorkspaceArtifact(artifact, safeName)
                ?: return@withContext LoadDocumentOutcome.Failure("Rename failed (a file with that name may exist).")

            val oldRecord = textDao.getBySourceKey(document.sourceKey)
            textDao.deleteBySourceKey(document.sourceKey)
            val newKey = TextDocumentCodec.workspaceSourceKey(renamed.relativePath)
            val now = System.currentTimeMillis()
            val newFormat = TextDocumentCodec.detectFormat(renamed.name, renamed.mimeType)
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

    private fun queryDisplayName(uri: Uri): String? = ContentUriUtils.queryDisplayName(context, uri)
}
