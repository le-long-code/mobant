package com.example.data.sync

import com.example.data.mcp.McpUrlAndSecurityValidator
import com.example.data.mcp.McpValidationResult
import com.example.data.papihost.PapiHostActiveShare
import com.example.data.papihost.PapiHostVfsChangeEvent
import com.example.data.papihost.PapiHostVfsEntry
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody

/**
 * Pure-Kotlin sync planner, secret-path guard, safe-offload verifier, atomic sidecar
 * index store (`mobant_sync_index.json`), and token-free presigned binary streamer.
 */
object PapiHostSyncEngine {

    const val INDEX_FILE_NAME = "mobant_sync_index.json"
    const val META_FILE_NAME = "mobant_sync_meta.json"
    const val SHARED_PREFIX = "mobant/shared/"
    const val TEXT_BATCH_THRESHOLD_BYTES = 256L * 1024L

    private val EXCLUDED_NAME_FRAGMENTS = listOf(
        "remote_secrets_vault",
        "secrets_vault",
        "debug.keystore",
        "id_rsa",
        "id_ed25519",
        "private_key",
        ".env",
    )

    private val moshi = Moshi.Builder().build()
    private val entryListType = Types.newParameterizedType(List::class.java, Map::class.java)
    private val entryListAdapter = moshi.adapter<List<Map<String, Any?>>>(entryListType)
    private val mapType = Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    private val mapAdapter = moshi.adapter<Map<String, Any?>>(mapType)

    // Presigned client never forwards Authorization headers and disables redirects for safety.
    private val presignClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()
    }

    fun buildRemotePath(workspaceUid: String, relativePath: String): String {
        val safeUid = workspaceUid.trim().replace(Regex("[^a-zA-Z0-9_\\-]"), "").ifBlank { "default" }
        val cleanRel = sanitizeRelativePath(relativePath)
        return "mobant/workspaces/$safeUid/files/$cleanRel"
    }

    fun buildSharePath(shareId: String, fileName: String): String {
        val safeId = shareId.trim().replace(Regex("[^a-zA-Z0-9_\\-]"), "").ifBlank { "share" }
        val safeName = sanitizeRelativePath(fileName).substringAfterLast('/')
            .ifBlank { "artifact.bin" }
        return "$SHARED_PREFIX$safeId/$safeName"
    }

    /**
     * Strict guard ensuring early share revocation only ever deletes files under `mobant/shared/`,
     * never original workspace files.
     */
    fun isRevocableSharePath(remotePath: String): Boolean {
        val normalized = remotePath.replace('\\', '/').trim()
        if (!normalized.startsWith(SHARED_PREFIX)) return false
        val segments = normalized.split('/')
        return segments.size >= 4 && segments.none { it.isEmpty() || it == "." || it == ".." }
    }

    fun applyDeltaChanges(
        currentRemote: List<PapiHostVfsEntry>,
        changes: List<PapiHostVfsChangeEvent>,
    ): List<PapiHostVfsEntry> {
        val merged = linkedMapOf<String, PapiHostVfsEntry>()
        currentRemote.forEach { merged[it.path] = it }
        changes.forEach { evt ->
            if (evt.isDelete) {
                merged.remove(evt.path)
            } else {
                merged[evt.path] = PapiHostVfsEntry(
                    path = evt.path,
                    sizeBytes = evt.sizeBytes,
                    sha256 = evt.sha256.lowercase(),
                    mimeType = evt.mimeType,
                    mtime = evt.mtime,
                )
            }
        }
        return merged.values.toList()
    }

    fun sanitizeRelativePath(raw: String): String =
        raw.replace('\\', '/')
            .split('/')
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != "." && it != ".." }
            .joinToString("/")

    fun isExcludedSensitivePath(relativePath: String): Boolean {
        val lower = relativePath.lowercase()
        return EXCLUDED_NAME_FRAGMENTS.any { lower.contains(it) } ||
            lower.endsWith(".pem") ||
            lower.endsWith(".jks") ||
            lower.endsWith(".keystore")
    }

    fun isDisallowedExtension(relativePath: String, disallowedExtensions: Set<String>): Boolean {
        val fileName = relativePath.substringAfterLast('/')
        val dot = fileName.lastIndexOf('.')
        if (dot <= 0 || dot == fileName.lastIndex) return false
        val ext = fileName.substring(dot + 1).lowercase()
        return ext in disallowedExtensions
    }

    fun computeSyncPlan(
        workspaceUid: String,
        localItems: List<LocalSyncCandidate>,
        remoteEntries: List<PapiHostVfsEntry>,
        previousIndex: Map<String, PapiHostSyncEntry>,
        policy: PapiHostSyncPolicy = PapiHostSyncPolicy(),
    ): List<SyncPlanItem> {
        val remoteByPath = remoteEntries.associateBy { it.path }
        val seenRemotePaths = mutableSetOf<String>()
        val plan = mutableListOf<SyncPlanItem>()

        localItems.forEach { local ->
            val remotePath = buildRemotePath(workspaceUid, local.relativePath)
            seenRemotePaths.add(remotePath)

            if (isExcludedSensitivePath(local.relativePath)) {
                plan.add(SyncPlanItem(local.relativePath, remotePath, SyncPlanAction.SKIP_SECRET, "Sensitive/vault file excluded from sync"))
                return@forEach
            }
            if (isDisallowedExtension(local.relativePath, policy.disallowedExtensions)) {
                plan.add(SyncPlanItem(local.relativePath, remotePath, SyncPlanAction.SKIP_DISALLOWED_EXTENSION, "Extension blocked by server upload policy"))
                return@forEach
            }
            if (policy.excludeRawVideos && local.mimeType.startsWith("video/", ignoreCase = true)) {
                plan.add(SyncPlanItem(local.relativePath, remotePath, SyncPlanAction.SKIP_VIDEO, "Raw videos stay local by policy"))
                return@forEach
            }
            if (local.sizeBytes > policy.maxFileBytes) {
                plan.add(SyncPlanItem(local.relativePath, remotePath, SyncPlanAction.SKIP_TOO_LARGE, "Exceeds ${policy.maxFileBytes / (1024 * 1024)} MB sync cap"))
                return@forEach
            }

            val remote = remoteByPath[remotePath]
            val prev = previousIndex[local.relativePath]
            val localHash = local.localSha256.lowercase()
            val remoteHash = remote?.sha256?.lowercase().orEmpty()

            val item = when {
                remote == null -> SyncPlanItem(local.relativePath, remotePath, SyncPlanAction.UPLOAD, "New local file")
                remoteHash.isNotEmpty() && localHash == remoteHash -> SyncPlanItem(local.relativePath, remotePath, SyncPlanAction.ALREADY_SYNCED, "SHA-256 matches remote")
                prev != null && prev.remoteEtag.isNotEmpty() && remoteHash.isNotEmpty() && prev.remoteEtag.lowercase() != remoteHash && prev.localSha256.lowercase() != localHash ->
                    SyncPlanItem(local.relativePath, remotePath, SyncPlanAction.CONFLICT, "Both local and remote changed since last sync")
                prev != null && prev.remoteEtag.lowercase() == remoteHash ->
                    SyncPlanItem(local.relativePath, remotePath, SyncPlanAction.UPLOAD, "Local copy updated")
                else -> SyncPlanItem(local.relativePath, remotePath, SyncPlanAction.CONFLICT, "Local and remote digests differ")
            }
            plan.add(item)
        }

        val prefix = "mobant/workspaces/${workspaceUid.trim().replace(Regex("[^a-zA-Z0-9_\\-]"), "").ifBlank { "default" }}/files/"
        remoteEntries.filter { it.path.startsWith(prefix) && it.path !in seenRemotePaths }.forEach { remote ->
            val rel = remote.path.removePrefix(prefix)
            if (rel.isNotBlank()) {
                plan.add(SyncPlanItem(rel, remote.path, SyncPlanAction.DOWNLOAD_STUB, "Available on remote (metadata stub)"))
            }
        }
        return plan
    }

    /**
     * Strict safety gate before deleting local bytes during Cloud Offload.
     * Local bytes may ONLY be evicted when the remote server confirms a matching SHA-256 ETag.
     */
    fun checkOffloadEligibility(
        localSha256: String,
        remoteStat: PapiHostVfsEntry?,
        isLockedByActiveSession: Boolean,
        relativePath: String,
    ): OffloadEligibility = when {
        isExcludedSensitivePath(relativePath) -> OffloadEligibility.Denied("Sensitive files can never be offloaded.")
        isLockedByActiveSession -> OffloadEligibility.Denied("File is currently open or locked by an active session.")
        localSha256.isBlank() -> OffloadEligibility.Denied("Local SHA-256 digest is missing.")
        remoteStat == null -> OffloadEligibility.Denied("Remote file was not found; upload before offloading.")
        remoteStat.sha256.isBlank() -> OffloadEligibility.Denied("Remote SHA-256 ETag is missing; refusing unsafe delete.")
        !localSha256.equals(remoteStat.sha256, ignoreCase = true) ->
            OffloadEligibility.Denied("Remote SHA-256 ETag does not match local file; sync before offloading.")
        else -> OffloadEligibility.Eligible
    }

    fun computeSha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        DigestInputStream(FileInputStream(file), digest).use { stream ->
            val buffer = ByteArray(16 * 1024)
            while (stream.read(buffer) != -1) {
                // streaming update
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    suspend fun uploadToPresignedUrl(
        presignedUrl: String,
        file: File,
        mimeType: String,
        maxBytes: Long,
        method: String = "PUT",
    ): Result<Unit> = withContext(Dispatchers.IO) {
        val check = McpUrlAndSecurityValidator.validateEndpointUrl(
            rawUrl = presignedUrl,
            allowCleartextHttp = false,
            blockPrivateAndLoopback = true,
        )
        if (check is McpValidationResult.Invalid) {
            return@withContext Result.failure(IllegalArgumentException(check.reason))
        }
        if (file.length() > maxBytes) {
            return@withContext Result.failure(IllegalArgumentException("File exceeds allowed max size ($maxBytes bytes)."))
        }
        runCatching {
            val body = file.asRequestBody(mimeType.ifBlank { "application/octet-stream" }.toMediaTypeOrNull())
            val req = Request.Builder()
                .url(presignedUrl)
                .method(if (method.equals("POST", ignoreCase = true)) "POST" else "PUT", body)
                .build() // Never attach Authorization header to presigned URLs
            presignClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IOException("Presigned upload failed: HTTP ${resp.code}")
                }
            }
        }
    }

    suspend fun downloadFromPresignedUrl(
        presignedUrl: String,
        destinationFile: File,
        expectedBaseDir: File,
        maxBytes: Long,
        expectedSha256: String? = null,
    ): Result<String> = withContext(Dispatchers.IO) {
        val check = McpUrlAndSecurityValidator.validateEndpointUrl(
            rawUrl = presignedUrl,
            allowCleartextHttp = false,
            blockPrivateAndLoopback = true,
        )
        if (check is McpValidationResult.Invalid) {
            return@withContext Result.failure(IllegalArgumentException(check.reason))
        }
        val canonicalBase = expectedBaseDir.canonicalFile.path + File.separator
        val canonicalDest = destinationFile.canonicalFile.path
        if (!canonicalDest.startsWith(canonicalBase)) {
            return@withContext Result.failure(SecurityException("Destination escapes workspace root."))
        }
        val tmp = File(destinationFile.parentFile, "${destinationFile.name}.download.tmp")
        runCatching {
            destinationFile.parentFile?.mkdirs()
            val req = Request.Builder().url(presignedUrl).get().build()
            presignClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("Presigned download failed: HTTP ${resp.code}")
                val body = resp.body ?: throw IOException("Empty download response body.")
                val digest = MessageDigest.getInstance("SHA-256")
                var totalRead = 0L
                body.byteStream().use { input ->
                    tmp.outputStream().use { out ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            totalRead += read
                            if (totalRead > maxBytes) {
                                throw IOException("Download exceeded safety cap ($maxBytes bytes).")
                            }
                            digest.update(buf, 0, read)
                            out.write(buf, 0, read)
                        }
                        out.fd.sync()
                    }
                }
                val hex = digest.digest().joinToString("") { "%02x".format(it) }
                if (!expectedSha256.isNullOrBlank() && !hex.equals(expectedSha256, ignoreCase = true)) {
                    tmp.delete()
                    throw IOException("Downloaded SHA-256 mismatch.")
                }
                if (!tmp.renameTo(destinationFile)) {
                    tmp.copyTo(destinationFile, overwrite = true)
                    tmp.delete()
                }
                hex
            }
        }.onFailure {
            tmp.delete()
        }
    }

    fun encodeIndexJson(entries: Collection<PapiHostSyncEntry>): String {
        val rows = entries.map { e ->
            mapOf(
                "relativePath" to e.relativePath,
                "remotePath" to e.remotePath,
                "name" to e.name,
                "sizeBytes" to e.sizeBytes,
                "localSha256" to e.localSha256,
                "remoteEtag" to e.remoteEtag,
                "state" to e.state.name,
                "isOffloaded" to e.isOffloaded,
                "lastSyncedAtEpochMs" to e.lastSyncedAtEpochMs,
                "shareExpiresAtIso" to e.shareExpiresAtIso,
                "lastError" to e.lastError,
            )
        }
        return entryListAdapter.toJson(rows)
    }

    fun parseIndexJson(rawJson: String?): Map<String, PapiHostSyncEntry> {
        if (rawJson.isNullOrBlank()) return emptyMap()
        val rows = runCatching { entryListAdapter.fromJson(rawJson) }.getOrNull() ?: return emptyMap()
        val out = linkedMapOf<String, PapiHostSyncEntry>()
        rows.forEach { row ->
            val rel = (row["relativePath"] as? String)?.takeIf { it.isNotBlank() } ?: return@forEach
            val stateName = (row["state"] as? String).orEmpty()
            val state = runCatching { SyncItemState.valueOf(stateName) }.getOrDefault(SyncItemState.LOCAL_ONLY)
            out[rel] = PapiHostSyncEntry(
                relativePath = rel,
                remotePath = (row["remotePath"] as? String).orEmpty(),
                name = (row["name"] as? String).orEmpty(),
                sizeBytes = (row["sizeBytes"] as? Number)?.toLong() ?: 0L,
                localSha256 = (row["localSha256"] as? String).orEmpty(),
                remoteEtag = (row["remoteEtag"] as? String).orEmpty(),
                state = state,
                isOffloaded = row["isOffloaded"] as? Boolean ?: false,
                lastSyncedAtEpochMs = (row["lastSyncedAtEpochMs"] as? Number)?.toLong() ?: 0L,
                shareExpiresAtIso = (row["shareExpiresAtIso"] as? String)?.takeIf { it.isNotBlank() },
                lastError = (row["lastError"] as? String)?.takeIf { it.isNotBlank() },
            )
        }
        return out
    }

    fun encodeMetaJson(meta: PapiHostSyncMetadata): String {
        val remoteRows = meta.cachedRemoteEntries.map { e ->
            mapOf(
                "path" to e.path,
                "sizeBytes" to e.sizeBytes,
                "sha256" to e.sha256,
                "mimeType" to e.mimeType,
                "mtime" to e.mtime,
                "expiresAt" to e.expiresAt,
            )
        }
        val shareRows = meta.activeShares.map { s ->
            mapOf(
                "shareId" to s.shareId,
                "fileName" to s.fileName,
                "remotePath" to s.remotePath,
                "originalRemotePath" to s.originalRemotePath,
                "url" to s.url,
                "ttlSeconds" to s.ttlSeconds,
                "expiresAt" to s.expiresAt,
                "createdAtEpochMs" to s.createdAtEpochMs,
                "isRevocableCopy" to s.isRevocableCopy,
                "isServerManaged" to s.isServerManaged,
                "maxDownloads" to s.maxDownloads,
                "downloadsCount" to s.downloadsCount,
                "label" to s.label,
                "status" to s.status,
            )
        }
        val payload = linkedMapOf<String, Any?>(
            "lastVfsCursor" to meta.lastVfsCursor,
            "cachedRemoteEntries" to remoteRows,
            "activeShares" to shareRows,
            "schemaHashesByServerKey" to meta.schemaHashesByServerKey,
        )
        return mapAdapter.toJson(payload)
    }

    fun parseMetaJson(rawJson: String?): PapiHostSyncMetadata {
        if (rawJson.isNullOrBlank()) return PapiHostSyncMetadata()
        val map = runCatching { mapAdapter.fromJson(rawJson) }.getOrNull() ?: return PapiHostSyncMetadata()
        val cursor = (map["lastVfsCursor"] as? String)?.takeIf(String::isNotBlank)
        val remoteEntries = (map["cachedRemoteEntries"] as? List<*>).orEmpty().mapNotNull { item ->
            val row = item as? Map<*, *> ?: return@mapNotNull null
            val path = (row["path"] as? String)?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            PapiHostVfsEntry(
                path = path,
                sizeBytes = (row["sizeBytes"] as? Number)?.toLong() ?: 0L,
                sha256 = (row["sha256"] as? String).orEmpty(),
                mimeType = (row["mimeType"] as? String).orEmpty(),
                mtime = (row["mtime"] as? String).orEmpty(),
                expiresAt = (row["expiresAt"] as? String)?.takeIf(String::isNotBlank),
            )
        }
        val shares = (map["activeShares"] as? List<*>).orEmpty().mapNotNull { item ->
            val row = item as? Map<*, *> ?: return@mapNotNull null
            val remotePath = (row["remotePath"] as? String)?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            val shareId = (row["shareId"] as? String)?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            PapiHostActiveShare(
                shareId = shareId,
                fileName = (row["fileName"] as? String).orEmpty(),
                remotePath = remotePath,
                originalRemotePath = (row["originalRemotePath"] as? String).orEmpty(),
                url = (row["url"] as? String).orEmpty(),
                ttlSeconds = (row["ttlSeconds"] as? Number)?.toInt() ?: 3600,
                expiresAt = (row["expiresAt"] as? String)?.takeIf(String::isNotBlank),
                createdAtEpochMs = (row["createdAtEpochMs"] as? Number)?.toLong() ?: 0L,
                isRevocableCopy = row["isRevocableCopy"] as? Boolean ?: false,
                isServerManaged = row["isServerManaged"] as? Boolean ?: false,
                maxDownloads = (row["maxDownloads"] as? Number)?.toInt(),
                downloadsCount = (row["downloadsCount"] as? Number)?.toInt() ?: 0,
                label = (row["label"] as? String).orEmpty(),
                status = (row["status"] as? String)?.ifBlank { "active" } ?: "active",
            )
        }
        val hashes = (map["schemaHashesByServerKey"] as? Map<*, *>).orEmpty()
            .mapNotNull { (k, v) ->
                val key = k?.toString()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                val hash = (v as? String)?.takeIf(String::isNotBlank) ?: return@mapNotNull null
                key to hash
            }
            .toMap()
        return PapiHostSyncMetadata(
            lastVfsCursor = cursor,
            cachedRemoteEntries = remoteEntries,
            activeShares = shares,
            schemaHashesByServerKey = hashes,
        )
    }
}

/**
 * Atomic sidecar JSON store for per-workspace sync metadata (zero Room migration required).
 */
class PapiHostSyncIndexStore(
    private val workspaceRootProvider: () -> File,
) {
    private val lock = Any()

    fun load(): Map<String, PapiHostSyncEntry> = synchronized(lock) {
        val file = File(workspaceRootProvider(), PapiHostSyncEngine.INDEX_FILE_NAME)
        if (!file.exists()) return emptyMap()
        runCatching { PapiHostSyncEngine.parseIndexJson(file.readText(Charsets.UTF_8)) }
            .getOrDefault(emptyMap())
    }

    fun save(entries: Map<String, PapiHostSyncEntry>) = synchronized(lock) {
        val root = workspaceRootProvider()
        if (!root.exists()) root.mkdirs()
        val target = File(root, PapiHostSyncEngine.INDEX_FILE_NAME)
        val tmp = File(root, "${PapiHostSyncEngine.INDEX_FILE_NAME}.tmp")
        val bytes = PapiHostSyncEngine.encodeIndexJson(entries.values).toByteArray(Charsets.UTF_8)
        tmp.outputStream().use { out ->
            out.write(bytes)
            out.fd.sync()
        }
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
    }
}

/**
 * Atomic sidecar JSON store for delta sync cursor, cached remote VFS snapshot,
 * active revocable shares, and server `tools_schema_hash` baselines.
 */
class PapiHostSyncMetaStore(
    private val workspaceRootProvider: () -> File,
) {
    private val lock = Any()

    fun load(): PapiHostSyncMetadata = synchronized(lock) {
        val file = File(workspaceRootProvider(), PapiHostSyncEngine.META_FILE_NAME)
        if (!file.exists()) return PapiHostSyncMetadata()
        runCatching { PapiHostSyncEngine.parseMetaJson(file.readText(Charsets.UTF_8)) }
            .getOrDefault(PapiHostSyncMetadata())
    }

    fun save(meta: PapiHostSyncMetadata) = synchronized(lock) {
        val root = workspaceRootProvider()
        if (!root.exists()) root.mkdirs()
        val target = File(root, PapiHostSyncEngine.META_FILE_NAME)
        val tmp = File(root, "${PapiHostSyncEngine.META_FILE_NAME}.tmp")
        val bytes = PapiHostSyncEngine.encodeMetaJson(meta).toByteArray(Charsets.UTF_8)
        tmp.outputStream().use { out ->
            out.write(bytes)
            out.fd.sync()
        }
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
    }

    fun update(transform: (PapiHostSyncMetadata) -> PapiHostSyncMetadata): PapiHostSyncMetadata =
        synchronized(lock) {
            val next = transform(load())
            save(next)
            next
        }
}
