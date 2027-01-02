package com.example.ui.papihost

import com.example.data.local.McpServerEntity
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.mcp.McpCapabilityKind
import com.example.data.mcp.McpJsonRpcCodec
import com.example.data.mcp.McpToolDefinition
import com.example.data.papihost.PapiHostGithubFileResult
import com.example.data.papihost.PapiHostParsers
import com.example.data.papihost.PapiHostProjectDoc
import com.example.data.papihost.PapiHostProjectProfile
import com.example.data.papihost.PapiHostV181Parsers
import com.example.data.repository.McpRepoResult
import com.example.data.repository.McpRepository
import com.example.ui.mcp.McpServersController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Focused delegate owning v1.8.1 Project Doc Index (`papihost_project_doc_*`) and
 * allowlisted read-only GitHub public repository inspection (`papihost_github_*`).
 */
internal class PapiHostDocsDelegate(
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<PapiHostHubUiState>,
    private val mcpServersController: McpServersController,
    private val mcpRepository: McpRepository,
    private val onNotify: (String) -> Unit,
    private val onOpenArtifactInTextStudio: (WorkspaceArtifactEntity) -> Unit,
) {
    suspend fun fetchProjectDocs(server: McpServerEntity, projectName: String? = null): List<PapiHostProjectDoc> {
        val tool = findCachedTool(server.id, PapiHostParsers.TOOL_PROJECT_DOC_LIST) ?: return emptyList()
        val argsMap = buildMap<String, Any?> {
            if (!projectName.isNullOrBlank()) put("project_name", projectName)
            put("limit", 50)
        }
        val argsJson = McpJsonRpcCodec.toJson(argsMap)
        if (!PapiHostParsers.validateArgumentsAgainstSchema(argsJson, tool.inputSchemaJson).isValid) {
            return emptyList()
        }
        val res = mcpServersController.invokeToolDirect(server, tool.name, argsJson)
        return (res as? McpRepoResult.Success)?.value?.combinedText()
            ?.let(PapiHostV181Parsers::parseProjectDocList)
            .orEmpty()
    }

    fun refreshProjectDocs(projectName: String? = null) {
        val server = state.value.selectedServer ?: return
        scope.launch {
            state.update { it.copy(isLoading = true) }
            try {
                val docs = fetchProjectDocs(server, projectName)
                state.update { it.copy(projectDocs = docs) }
            } finally {
                state.update { it.copy(isLoading = false) }
            }
        }
    }

    fun openProjectDoc(doc: PapiHostProjectDoc) {
        state.update { it.copy(selectedProjectDoc = doc) }
        val server = state.value.selectedServer ?: return
        scope.launch {
            val tool = findCachedTool(server.id, PapiHostParsers.TOOL_PROJECT_DOC_GET)
            if (tool == null) {
                onNotify("Project doc reader unavailable on this server version.")
                return@launch
            }
            val argsMap = buildMap<String, Any?> {
                if (doc.docId.startsWith("pdoc_")) {
                    put("doc_id", doc.docId)
                } else {
                    put("project_name", doc.projectName)
                    put("logical_path", doc.logicalPath)
                }
                put("include_content", true)
            }
            val argsJson = McpJsonRpcCodec.toJson(argsMap)
            if (!PapiHostParsers.validateArgumentsAgainstSchema(argsJson, tool.inputSchemaJson).isValid) {
                return@launch
            }
            when (val res = mcpServersController.invokeToolDirect(server, tool.name, argsJson)) {
                is McpRepoResult.Success -> {
                    PapiHostV181Parsers.parseProjectDocDetail(res.value.combinedText())?.let { full ->
                        state.update { it.copy(selectedProjectDoc = full) }
                    }
                }
                is McpRepoResult.Denied -> onNotify(res.reason)
                is McpRepoResult.Error -> onNotify(res.message)
            }
        }
    }

    fun inspectProjectGithubRepo(project: PapiHostProjectProfile) {
        val server = state.value.selectedServer ?: return
        val repoRef = PapiHostV181Parsers.parseGithubRepoRef(project.repoUrl) ?: run {
            onNotify("Project does not have a valid public GitHub HTTPS URL.")
            return
        }
        scope.launch {
            val manifestTool = findCachedTool(server.id, PapiHostParsers.TOOL_GITHUB_MANIFEST)
            if (manifestTool == null) {
                onNotify("GitHub repo reader requires PapiHost v1.8.1+ with github_read enabled.")
                return@launch
            }
            state.update { it.copy(isLoading = true, errorMessage = null) }
            try {
                val manifestArgs = McpJsonRpcCodec.toJson(mapOf("owner" to repoRef.owner, "repo" to repoRef.repo))
                val manifestRes = mcpServersController.invokeToolDirect(server, manifestTool.name, manifestArgs)
                val manifest = (manifestRes as? McpRepoResult.Success)?.value?.combinedText()
                    ?.let(PapiHostV181Parsers::parseGithubManifest)

                val treeTool = findCachedTool(server.id, PapiHostParsers.TOOL_GITHUB_REPO_TREE)
                val tree = if (treeTool != null) {
                    val treeArgs = McpJsonRpcCodec.toJson(
                        mapOf("owner" to repoRef.owner, "repo" to repoRef.repo, "path_prefix" to "docs/", "max_entries" to 100),
                    )
                    (mcpServersController.invokeToolDirect(server, treeTool.name, treeArgs) as? McpRepoResult.Success)
                        ?.value?.combinedText()?.let(PapiHostV181Parsers::parseGithubRepoTree).orEmpty()
                } else {
                    emptyList()
                }

                if (manifest != null) {
                    state.update { it.copy(githubManifest = manifest, githubTree = tree) }
                } else if (manifestRes is McpRepoResult.Error) {
                    onNotify(manifestRes.message)
                } else if (manifestRes is McpRepoResult.Denied) {
                    onNotify(manifestRes.reason)
                }
            } finally {
                state.update { it.copy(isLoading = false) }
            }
        }
    }

    fun openGithubDoc(
        owner: String,
        repo: String,
        path: String,
        expectedSha256: String? = null,
        verifyManifestSha256: Boolean = true,
    ) {
        val server = state.value.selectedServer ?: return
        scope.launch {
            val fileTool = findCachedTool(server.id, PapiHostParsers.TOOL_GITHUB_READ_FILE) ?: run {
                onNotify("GitHub file reader unavailable on this server version.")
                return@launch
            }
            state.update { it.copy(isLoading = true) }
            try {
                val argsMap = buildMap<String, Any?> {
                    put("owner", owner)
                    put("repo", repo)
                    put("path", path)
                    put("start_line", 1)
                    put("max_lines", 400)
                    if (!expectedSha256.isNullOrBlank() && expectedSha256.length == 64) {
                        put("expected_sha256", expectedSha256)
                    }
                    put("verify_manifest_sha256", verifyManifestSha256)
                }
                val argsJson = McpJsonRpcCodec.toJson(argsMap)
                if (!PapiHostParsers.validateArgumentsAgainstSchema(argsJson, fileTool.inputSchemaJson).isValid) {
                    onNotify("Blocked invalid GitHub read arguments.")
                    return@launch
                }
                when (val res = mcpServersController.invokeToolDirect(server, fileTool.name, argsJson)) {
                    is McpRepoResult.Success -> {
                        PapiHostV181Parsers.parseGithubFile(res.value.combinedText())?.let { file ->
                            state.update { it.copy(selectedGithubFile = file) }
                        }
                    }
                    is McpRepoResult.Denied -> onNotify(res.reason)
                    is McpRepoResult.Error -> onNotify(res.message)
                }
            } finally {
                state.update { it.copy(isLoading = false) }
            }
        }
    }

    fun openGithubReadme(owner: String, repo: String) {
        val server = state.value.selectedServer ?: return
        scope.launch {
            val readmeTool = findCachedTool(server.id, PapiHostParsers.TOOL_GITHUB_README) ?: run {
                onNotify("GitHub README reader unavailable on this server version.")
                return@launch
            }
            state.update { it.copy(isLoading = true) }
            try {
                val args = McpJsonRpcCodec.toJson(mapOf("owner" to owner, "repo" to repo))
                when (val res = mcpServersController.invokeToolDirect(server, readmeTool.name, args)) {
                    is McpRepoResult.Success -> {
                        PapiHostV181Parsers.parseGithubFile(res.value.combinedText())?.let { file ->
                            state.update { it.copy(selectedGithubFile = file) }
                        }
                    }
                    is McpRepoResult.Denied -> onNotify(res.reason)
                    is McpRepoResult.Error -> onNotify(res.message)
                }
            } finally {
                state.update { it.copy(isLoading = false) }
            }
        }
    }

    fun saveProjectDocToWorkspace(doc: PapiHostProjectDoc) {
        val server = state.value.selectedServer ?: return
        if (doc.content.isBlank()) {
            onNotify("Document content has not been loaded yet.")
            return
        }
        val fileName = doc.logicalPath.substringAfterLast('/').ifBlank { "${doc.docId}.md" }
        saveTextArtifact(server, fileName, doc.content, PapiHostParsers.TOOL_PROJECT_DOC_GET)
    }

    fun saveGithubFileToWorkspace(file: PapiHostGithubFileResult) {
        val server = state.value.selectedServer ?: return
        if (file.content.isBlank()) {
            onNotify("File content is empty.")
            return
        }
        val fileName = "${file.repo}_${file.path.substringAfterLast('/')}".ifBlank { "github_doc.md" }
        saveTextArtifact(server, fileName, file.content, PapiHostParsers.TOOL_GITHUB_READ_FILE)
    }

    private fun saveTextArtifact(server: McpServerEntity, fileName: String, content: String, targetLabel: String) {
        scope.launch {
            val saved = mcpRepository.saveOutputToWorkspace(
                suggestedFileName = fileName,
                contentBytes = content.toByteArray(Charsets.UTF_8),
                mimeType = "text/markdown",
                sourceServerName = server.name,
                targetLabel = targetLabel,
            )
            when (saved) {
                is McpRepoResult.Success -> {
                    onNotify("Saved ${saved.value.name} to /imports/mcp")
                    onOpenArtifactInTextStudio(saved.value)
                }
                is McpRepoResult.Denied -> onNotify(saved.reason)
                is McpRepoResult.Error -> onNotify(saved.message)
            }
        }
    }

    private suspend fun findCachedTool(serverId: Long, toolName: String): McpToolDefinition? {
        val caps = mcpRepository.observeCapabilities(serverId).first()
        val entity = caps.firstOrNull { it.kind == McpCapabilityKind.TOOL.name && it.name == toolName } ?: return null
        return McpRepository.entityToTool(entity)
    }
}
