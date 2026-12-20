package com.example.ui.remote

import androidx.compose.runtime.Immutable
import com.example.data.local.HttpsPresetEntity
import com.example.data.local.RemoteActivityLogEntity
import com.example.data.local.RemoteServerEntity
import com.example.data.local.SshSnippetEntity
import com.example.data.local.TrustedHostKeyEntity
import com.example.data.remote.GeneratedKeyPair
import com.example.data.remote.HttpsResponseResult
import com.example.data.remote.RemoteFileEntry
import com.example.data.remote.RemoteTransferProgress
import com.example.data.remote.SshExecutionResult
import com.example.data.remote.TofuPromptState
import com.example.data.storage.WorkspaceStorageEngine

enum class RemoteDetailTab(val label: String) {
    FILES("Files"),
    COMMANDS("SSH"),
    HTTPS("HTTPS"),
    HISTORY("History");
}

@Immutable
data class SendToServerRequest(
    val sourceMiniApp: String,
    val fileName: String,
    val localRelativePath: String,
    val mimeType: String,
    val sizeBytes: Long,
)

@Immutable
data class RemoteServersUiState(
    val servers: List<RemoteServerEntity> = emptyList(),
    val selectedServerId: Long? = null,
    val activeTab: RemoteDetailTab = RemoteDetailTab.FILES,
    val trustedHostKeys: List<TrustedHostKeyEntity> = emptyList(),
    val snippets: List<SshSnippetEntity> = emptyList(),
    val httpsPresets: List<HttpsPresetEntity> = emptyList(),
    val activityLogs: List<RemoteActivityLogEntity> = emptyList(),

    // SFTP browsing state
    val currentRemotePath: String = "/",
    val remoteEntries: List<RemoteFileEntry> = emptyList(),
    val isRemoteLoading: Boolean = false,
    val remoteError: String? = null,
    val localTargetFolder: String = WorkspaceStorageEngine.FOLDER_IMPORTS,

    // Connection / operation state
    val isTestingConnection: Boolean = false,
    val transferProgress: RemoteTransferProgress? = null,
    val pendingTofuPrompt: TofuPromptState? = null,
    val generatedKeyPair: GeneratedKeyPair? = null,

    // SSH execution output
    val isRunningCommand: Boolean = false,
    val lastSshResult: SshExecutionResult? = null,
    val lastSshError: String? = null,

    // HTTPS execution output
    val isRunningHttps: Boolean = false,
    val lastHttpsResult: HttpsResponseResult? = null,
    val lastHttpsError: String? = null,

    // Biometric session tracking (serverId -> unlock expiry epoch ms)
    val unlockedUntilByServer: Map<Long, Long> = emptyMap(),

    // Cross-app Send-to-Server sheet
    val sendToServerRequest: SendToServerRequest? = null,
    val isSendingArtifact: Boolean = false,
    val sendError: String? = null,

    // Last downloaded artifact quick-handoff banner
    val lastDownloadedArtifactId: Long? = null,
    val lastDownloadedArtifactName: String? = null,
    val lastDownloadedArtifactMime: String? = null,
    val lastDownloadedArtifactFolder: String? = null,
) {
    val selectedServer: RemoteServerEntity?
        get() = servers.firstOrNull { it.id == selectedServerId } ?: servers.firstOrNull()

    fun isServerUnlocked(server: RemoteServerEntity, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!server.requireBiometric) return true
        val expiry = unlockedUntilByServer[server.id] ?: return false
        return nowMs < expiry
    }

    fun snippetsForSelected(): List<SshSnippetEntity> {
        val id = selectedServer?.id
        return snippets.filter { it.serverId == null || it.serverId == id }
    }

    fun presetsForSelected(): List<HttpsPresetEntity> {
        val id = selectedServer?.id ?: return emptyList()
        return httpsPresets.filter { it.serverId == id }
    }

    fun logsForSelected(): List<RemoteActivityLogEntity> {
        val id = selectedServer?.id ?: return activityLogs
        return activityLogs.filter { it.serverId == id }
    }

    fun hostKeyForSelected(): TrustedHostKeyEntity? {
        val server = selectedServer ?: return null
        val key = "${server.host.trim().lowercase()}:${server.sshPort}"
        return trustedHostKeys.firstOrNull { it.hostPortKey == key }
    }
}
