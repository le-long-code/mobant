package com.example.ui.remote

import com.example.data.local.HttpsPresetEntity
import com.example.data.local.RemoteServerEntity
import com.example.data.local.SshSnippetEntity
import com.example.data.remote.HttpsClientEngine
import com.example.data.remote.RemoteConnectOutcome
import com.example.data.remote.RemoteHttpsMethod
import com.example.data.remote.RemoteRepository
import com.example.data.remote.RemoteSecretPayload
import com.example.data.remote.SshSftpEngine
import com.example.data.repository.MobantRepository
import com.example.data.storage.WorkspaceStorageEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Internal delegate owning SSH snippet execution, HTTPS request execution, preset CRUD,
 * and saving remote outputs to workspace notes for [RemoteServersController].
 */
internal class RemoteExecutionDelegate(
    private val scope: CoroutineScope,
    private val repository: RemoteRepository,
    private val mobantRepository: MobantRepository,
    private val sshEngine: SshSftpEngine,
    private val httpsEngine: HttpsClientEngine,
    private val state: MutableStateFlow<RemoteServersUiState>,
    private val onNotify: (String) -> Unit,
    private val onHandoffLogged: suspend (from: String, to: String, action: String, artifactName: String) -> Unit,
    private val resolveSecret: (RemoteServerEntity) -> RemoteSecretPayload?,
    private val setPendingRetry: (() -> Unit) -> Unit,
) {
    fun runSshSnippet(server: RemoteServerEntity, snippet: SshSnippetEntity) {
        scope.launch {
            state.update { it.copy(isRunningCommand = true, lastSshError = null) }
            val secret = resolveSecret(server) ?: RemoteSecretPayload()
            val pinned = repository.getHostKey(server.host, server.sshPort)
            when (
                val outcome = sshEngine.executeCommand(
                    server = server,
                    secret = secret,
                    pinnedHostKey = pinned,
                    command = snippet.commandTemplate,
                    workingDir = snippet.workingDir,
                    timeoutSeconds = snippet.timeoutSeconds,
                )
            ) {
                is RemoteConnectOutcome.Success -> {
                    val res = outcome.value
                    repository.markSnippetRun(snippet.id)
                    repository.updateConnectionStatus(server.id, "OK", outcome.latencyMs)
                    repository.logActivity(
                        server = server,
                        kind = "SSH_EXEC",
                        summary = "${snippet.label} (exit ${res.exitStatus})",
                        targetPathOrUrl = snippet.commandTemplate.take(120),
                        status = if (res.exitStatus == 0) "SUCCESS" else "FAILED",
                        durationMs = res.durationMs,
                    )
                    state.update {
                        it.copy(isRunningCommand = false, lastSshResult = res, lastSshError = null)
                    }
                }
                is RemoteConnectOutcome.HostKeyPrompt -> {
                    setPendingRetry { runSshSnippet(server, snippet) }
                    state.update {
                        it.copy(isRunningCommand = false, pendingTofuPrompt = outcome.prompt)
                    }
                }
                is RemoteConnectOutcome.Failure -> {
                    repository.logActivity(
                        server, "SSH_EXEC", outcome.message,
                        snippet.commandTemplate.take(120), "FAILED",
                    )
                    state.update {
                        it.copy(isRunningCommand = false, lastSshError = outcome.message)
                    }
                }
            }
        }
    }

    fun runCustomSshCommand(server: RemoteServerEntity, command: String, workingDir: String = "") {
        val trimmed = command.trim()
        if (trimmed.isEmpty()) return
        runSshSnippet(
            server,
            SshSnippetEntity(
                serverId = server.id,
                label = "Ad-hoc Command",
                category = "Custom",
                commandTemplate = trimmed,
                workingDir = workingDir,
            ),
        )
    }

    fun saveSnippet(snippet: SshSnippetEntity) {
        scope.launch {
            repository.saveSnippet(snippet)
            onNotify("Saved SSH snippet \"${snippet.label}\".")
        }
    }

    fun deleteSnippet(id: Long) {
        scope.launch {
            repository.deleteSnippet(id)
            onNotify("Deleted SSH snippet.")
        }
    }

    fun saveSshOutputToNotes(server: RemoteServerEntity) {
        val result = state.value.lastSshResult ?: return
        scope.launch {
            val safeServer = server.name.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifEmpty { "server" }
            val fileName = "ssh_${safeServer}_${System.currentTimeMillis() % 100000}.log"
            val content = buildString {
                appendLine("# SSH Output — ${server.name} (${server.host}:${server.sshPort})")
                appendLine("# Command: ${result.command}")
                appendLine("# Exit Status: ${result.exitStatus} | Duration: ${result.durationMs} ms")
                appendLine()
                if (result.stdout.isNotBlank()) {
                    appendLine("--- STDOUT ---")
                    appendLine(result.stdout)
                }
                if (result.stderr.isNotBlank()) {
                    appendLine("--- STDERR ---")
                    appendLine(result.stderr)
                }
            }
            val artifact = mobantRepository.createTextArtifact(
                folderName = WorkspaceStorageEngine.FOLDER_NOTES,
                fileName = fileName,
                content = content,
            )
            onHandoffLogged("REMOTE_SERVERS", "FILES", "Saved SSH output log", artifact.name)
            onNotify("Saved ${artifact.name} to /notes")
        }
    }

    fun runHttpsPreset(server: RemoteServerEntity, preset: HttpsPresetEntity) {
        runHttpsRequest(
            server = server,
            method = RemoteHttpsMethod.fromStored(preset.method),
            relativePath = preset.relativePath,
            headersJson = preset.headersJson,
            bodyTemplate = preset.bodyTemplate,
            timeoutSeconds = preset.timeoutSeconds,
            presetId = preset.id,
            label = preset.label,
        )
    }

    fun runHttpsRequest(
        server: RemoteServerEntity,
        method: RemoteHttpsMethod,
        relativePath: String,
        headersJson: String = "{}",
        bodyTemplate: String = "",
        timeoutSeconds: Int = 20,
        presetId: Long? = null,
        label: String = "${method.label} $relativePath",
    ) {
        scope.launch {
            state.update { it.copy(isRunningHttps = true, lastHttpsError = null) }
            val secret = resolveSecret(server)
            when (
                val outcome = httpsEngine.executeRequest(
                    server = server,
                    secret = secret,
                    method = method,
                    relativePath = relativePath,
                    headersJson = headersJson,
                    bodyTemplate = bodyTemplate,
                    timeoutSeconds = timeoutSeconds,
                )
            ) {
                is RemoteConnectOutcome.Success -> {
                    val res = outcome.value
                    if (presetId != null) repository.markHttpsPresetRun(presetId)
                    repository.updateConnectionStatus(server.id, if (res.isSuccess) "OK" else "FAILED", res.durationMs)
                    repository.logActivity(
                        server, "HTTPS_REQ", "${res.statusCode} ${res.statusMessage} • $label",
                        res.url, if (res.isSuccess) "SUCCESS" else "FAILED", durationMs = res.durationMs,
                    )
                    state.update {
                        it.copy(isRunningHttps = false, lastHttpsResult = res, lastHttpsError = null)
                    }
                }
                is RemoteConnectOutcome.Failure -> {
                    repository.updateConnectionStatus(server.id, "FAILED", null)
                    repository.logActivity(server, "HTTPS_REQ", outcome.message, relativePath, "FAILED")
                    state.update { it.copy(isRunningHttps = false, lastHttpsError = outcome.message) }
                }
                is RemoteConnectOutcome.HostKeyPrompt -> Unit
            }
        }
    }

    fun saveHttpsPreset(preset: HttpsPresetEntity) {
        scope.launch {
            repository.saveHttpsPreset(preset)
            onNotify("Saved HTTPS preset \"${preset.label}\".")
        }
    }

    fun deleteHttpsPreset(id: Long) {
        scope.launch {
            repository.deleteHttpsPreset(id)
            onNotify("Deleted HTTPS preset.")
        }
    }

    fun saveHttpsResponseToNotes(server: RemoteServerEntity) {
        val result = state.value.lastHttpsResult ?: return
        scope.launch {
            val isJson = result.body.trimStart().let { it.startsWith("{") || it.startsWith("[") }
            val ext = if (isJson) "json" else "txt"
            val safeServer = server.name.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifEmpty { "server" }
            val fileName = "https_${safeServer}_${System.currentTimeMillis() % 100000}.$ext"
            val content = result.body.ifBlank { "// HTTP ${result.statusCode} ${result.statusMessage} (${result.durationMs} ms)" }
            val artifact = mobantRepository.createTextArtifact(
                folderName = WorkspaceStorageEngine.FOLDER_NOTES,
                fileName = fileName,
                content = content,
            )
            onHandoffLogged("REMOTE_SERVERS", "FILES", "Saved HTTPS response", artifact.name)
            onNotify("Saved ${artifact.name} to /notes")
        }
    }
}
