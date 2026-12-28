package com.example.ui.viewmodel

import android.graphics.Bitmap
import android.net.Uri
import com.example.core.miniapp.HandoffAction
import com.example.core.miniapp.HandoffRouter
import com.example.core.miniapp.MiniAppId
import com.example.data.image.ImageEditorSource
import com.example.data.local.TutorialStepEntity
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.mcp.SendToMcpRequest
import com.example.data.repository.MobantRepository
import com.example.data.repository.TutorialRepository
import com.example.data.storage.SafEntry
import com.example.ui.browser.BrowserController
import com.example.ui.editor.ImageEditorController
import com.example.ui.mcp.McpServersController
import com.example.ui.pdfeditor.PdfEditorController
import com.example.ui.pdfeditor.PdfWorkspaceMode
import com.example.ui.remote.RemoteServersController
import com.example.ui.remote.SendToServerRequest
import com.example.ui.texteditor.TextEditorController
import com.example.ui.tutorials.TutorialsController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Coordinates cross-mini-app handoff actions between Files, Camera, Tutorials, Image Editor,
 * PDF Studio, Text Editor, and Remote Servers.
 */
internal class MobantHandoffCoordinator(
    private val scope: CoroutineScope,
    private val repository: MobantRepository,
    private val tutorialRepository: TutorialRepository,
    private val handoffRouter: HandoffRouter,
    private val workspaceDelegate: MobantWorkspaceDelegate,
    private val imageEditorController: ImageEditorController,
    private val pdfEditorController: PdfEditorController,
    private val textEditorController: TextEditorController,
    private val tutorialsController: TutorialsController,
    private val remoteServersController: RemoteServersController,
    private val mcpServersController: McpServersController,
    private val browserController: BrowserController,
    private val artifactsProvider: () -> List<WorkspaceArtifactEntity>,
    private val isTextReadable: (mimeType: String, name: String) -> Boolean,
) {
    fun handoffCaptureIntoFolder(folderName: String) {
        scope.launch {
            repository.setActiveTargetFolder(folderName)
            handoffRouter.dispatch(
                source = MiniAppId.FILES,
                action = HandoffAction.CaptureIntoFolder(folderName = folderName),
            )
        }
    }

    fun handoffOpenArtifactInFiles(artifact: WorkspaceArtifactEntity, fromMiniApp: String = "Camera") {
        scope.launch {
            workspaceDelegate.focusArtifactInWorkspace(artifact)
            handoffRouter.dispatch(
                source = MiniAppId.CAMERA,
                overrideSourceLabel = fromMiniApp,
                action = HandoffAction.OpenArtifactInFiles(
                    artifactId = artifact.id,
                    folderName = artifact.folderName,
                    artifactName = artifact.name,
                ),
            )
        }
    }

    fun handoffOpenArtifactById(artifactId: Long, @Suppress("UNUSED_PARAMETER") folderName: String) {
        scope.launch {
            val artifact = artifactsProvider().firstOrNull { it.id == artifactId } ?: return@launch
            handoffOpenArtifactInFiles(artifact, fromMiniApp = "Camera")
        }
    }

    fun handoffEditWorkspaceImage(artifact: WorkspaceArtifactEntity, fromMiniApp: String) {
        val file = repository.storageEngine.resolveFile(artifact.relativePath)
        imageEditorController.openSource(
            source = ImageEditorSource.WorkspaceArtifact(artifact = artifact, file = file),
            fromMiniApp = fromMiniApp,
        )
        handoffRouter.dispatch(
            source = MiniAppId.FILES,
            overrideSourceLabel = fromMiniApp,
            action = HandoffAction.EditImageInEditor(sourceLabel = artifact.name, fromMiniApp = fromMiniApp),
        )
    }

    fun handoffEditTutorialStepImage(step: TutorialStepEntity, fromMiniApp: String = "Tutorials") {
        val file = tutorialRepository.storageEngine.resolveFile(step.imageRelativePath)
        tutorialsController.closeSlideshow()
        imageEditorController.openSource(
            source = ImageEditorSource.TutorialStep(step = step, file = file),
            fromMiniApp = fromMiniApp,
        )
        handoffRouter.dispatch(
            source = MiniAppId.TUTORIALS,
            overrideSourceLabel = fromMiniApp,
            action = HandoffAction.EditImageInEditor(sourceLabel = step.stepTitle, fromMiniApp = fromMiniApp),
        )
    }

    fun handoffEditSafImage(entry: SafEntry, fromMiniApp: String = "Tablet Storage") {
        imageEditorController.openSource(
            source = ImageEditorSource.SafImage(entry = entry),
            fromMiniApp = fromMiniApp,
        )
        handoffRouter.dispatch(
            source = MiniAppId.FILES,
            overrideSourceLabel = fromMiniApp,
            action = HandoffAction.EditImageInEditor(sourceLabel = entry.name, fromMiniApp = fromMiniApp),
        )
    }

    fun handoffEditBitmapInEditor(bitmap: Bitmap, label: String, fromMiniApp: String) {
        imageEditorController.saveTempBitmapAndOpen(bitmap = bitmap, label = label, fromMiniApp = fromMiniApp)
        handoffRouter.dispatch(
            source = MiniAppId.PDF_EDITOR,
            overrideSourceLabel = fromMiniApp,
            action = HandoffAction.EditImageInEditor(sourceLabel = label, fromMiniApp = fromMiniApp),
        )
    }

    fun handoffEditWorkspacePdf(artifact: WorkspaceArtifactEntity, fromMiniApp: String) {
        pdfEditorController.openWorkspaceArtifact(
            artifact = artifact,
            fromMiniApp = fromMiniApp,
            initialMode = PdfWorkspaceMode.EDIT,
        )
        handoffRouter.dispatch(
            source = MiniAppId.FILES,
            overrideSourceLabel = fromMiniApp,
            action = HandoffAction.EditPdfInEditor(sourceLabel = artifact.name, fromMiniApp = fromMiniApp),
        )
    }

    fun handoffInspectWorkspacePdf(
        artifact: WorkspaceArtifactEntity,
        fromMiniApp: String,
        openFormatLab: Boolean = false,
    ) {
        pdfEditorController.openWorkspaceArtifact(
            artifact = artifact,
            fromMiniApp = fromMiniApp,
            initialMode = if (openFormatLab) PdfWorkspaceMode.FORMAT_LAB else PdfWorkspaceMode.INSPECT,
        )
        handoffRouter.dispatch(
            source = MiniAppId.FILES,
            overrideSourceLabel = fromMiniApp,
            action = HandoffAction.InspectPdfInEditor(
                sourceLabel = artifact.name,
                fromMiniApp = fromMiniApp,
                openFormatLab = openFormatLab,
            ),
        )
    }

    fun handoffEditSafPdf(uri: Uri, fromMiniApp: String = "Tablet Storage", openFormatLab: Boolean = false) {
        pdfEditorController.openSafUri(
            uri = uri,
            fromMiniApp = fromMiniApp,
            initialMode = if (openFormatLab) PdfWorkspaceMode.FORMAT_LAB else PdfWorkspaceMode.EDIT,
        )
        handoffRouter.dispatch(
            source = MiniAppId.FILES,
            overrideSourceLabel = fromMiniApp,
            action = if (openFormatLab) {
                HandoffAction.InspectPdfInEditor(
                    sourceLabel = uri.lastPathSegment ?: "document.pdf",
                    fromMiniApp = fromMiniApp,
                    openFormatLab = true,
                )
            } else {
                HandoffAction.EditPdfInEditor(
                    sourceLabel = uri.lastPathSegment ?: "document.pdf",
                    fromMiniApp = fromMiniApp,
                )
            },
        )
    }

    fun handoffEditWorkspaceText(artifact: WorkspaceArtifactEntity, fromMiniApp: String = "File Manager") {
        textEditorController.openWorkspaceArtifact(artifact = artifact, fromMiniApp = fromMiniApp)
        handoffRouter.dispatch(
            source = MiniAppId.FILES,
            overrideSourceLabel = fromMiniApp,
            action = HandoffAction.EditTextInEditor(sourceLabel = artifact.name, fromMiniApp = fromMiniApp),
        )
    }

    fun handoffEditSafText(uri: Uri, fromMiniApp: String = "Tablet Storage") {
        textEditorController.openSafDocument(uri = uri, persistPermission = true, fromMiniApp = fromMiniApp)
        handoffRouter.dispatch(
            source = MiniAppId.FILES,
            overrideSourceLabel = fromMiniApp,
            action = HandoffAction.EditTextInEditor(
                sourceLabel = uri.lastPathSegment ?: "document.txt",
                fromMiniApp = fromMiniApp,
            ),
        )
    }

    fun handoffSendArtifactToServer(
        artifact: WorkspaceArtifactEntity,
        fromMiniApp: String,
    ) {
        remoteServersController.openSendToServerDialog(
            SendToServerRequest(
                sourceMiniApp = fromMiniApp,
                fileName = artifact.name,
                localRelativePath = artifact.relativePath,
                mimeType = artifact.mimeType,
                sizeBytes = artifact.sizeBytes,
            ),
        )
        handoffRouter.dispatch(
            source = MiniAppId.FILES,
            overrideSourceLabel = fromMiniApp,
            action = HandoffAction.SendToRemoteServer(fileName = artifact.name, fromMiniApp = fromMiniApp),
        )
    }

    fun handoffSendToMcp(request: SendToMcpRequest, source: MiniAppId) {
        mcpServersController.openSendToMcp(request)
        handoffRouter.dispatch(
            source = source,
            overrideSourceLabel = request.sourceMiniApp,
            action = HandoffAction.SendToMcpTool(
                label = request.label,
                fromMiniApp = request.sourceMiniApp,
            ),
        )
    }

    fun handoffSendArtifactToMcp(
        artifact: WorkspaceArtifactEntity,
        fromMiniApp: String = "File Manager",
    ) {
        scope.launch {
            val content = if (isTextReadable(artifact.mimeType, artifact.name)) {
                withContext(Dispatchers.IO) {
                    runCatching {
                        val file = repository.storageEngine.resolveFile(artifact.relativePath)
                        if (file.exists()) file.readText().take(MAX_MCP_HANDOFF_CHARS) else artifact.relativePath
                    }.getOrDefault(artifact.relativePath)
                }
            } else {
                artifact.relativePath
            }
            handoffSendToMcp(
                request = SendToMcpRequest(
                    sourceMiniApp = fromMiniApp,
                    label = artifact.name,
                    contentText = content,
                    fileName = artifact.name,
                    mimeType = artifact.mimeType,
                ),
                source = MiniAppId.FILES,
            )
        }
    }

    fun handoffSendTextToMcp(
        displayName: String,
        content: String,
        mimeType: String?,
        fromMiniApp: String = "Text Studio",
    ) {
        handoffSendToMcp(
            request = SendToMcpRequest(
                sourceMiniApp = fromMiniApp,
                label = displayName,
                contentText = content.take(MAX_MCP_HANDOFF_CHARS),
                fileName = displayName,
                mimeType = mimeType,
            ),
            source = MiniAppId.TEXT_EDITOR,
        )
    }

    fun handoffSendQrToMcp(
        rawValue: String,
        fromMiniApp: String = "Camera QR",
    ) {
        val label = rawValue.trim().take(48).ifBlank { "QR Payload" }
        handoffSendToMcp(
            request = SendToMcpRequest(
                sourceMiniApp = fromMiniApp,
                label = label,
                contentText = rawValue.take(MAX_MCP_HANDOFF_CHARS),
            ),
            source = MiniAppId.CAMERA,
        )
    }

    fun handoffComposeMcpEmail(
        subject: String,
        body: String,
        fromMiniApp: String,
    ) {
        mcpServersController.openEmailComposer(
            com.example.data.mcp.McpEmailDraft(
                sourceMiniApp = fromMiniApp,
                subject = subject,
                body = body.take(MAX_MCP_HANDOFF_CHARS),
            ),
        )
        handoffRouter.dispatch(
            source = MiniAppId.HUB,
            overrideSourceLabel = fromMiniApp,
            action = HandoffAction.SendToMcpTool(
                label = "Email: ${subject.take(40)}",
                fromMiniApp = fromMiniApp,
            ),
        )
    }

    fun handoffEmailArtifactViaMcp(
        artifact: WorkspaceArtifactEntity,
        fromMiniApp: String = "File Manager",
    ) {
        scope.launch {
            val body = if (isTextReadable(artifact.mimeType, artifact.name)) {
                withContext(Dispatchers.IO) {
                    runCatching {
                        val file = repository.storageEngine.resolveFile(artifact.relativePath)
                        if (file.exists()) file.readText().take(MAX_MCP_HANDOFF_CHARS) else artifact.relativePath
                    }.getOrDefault(artifact.relativePath)
                }
            } else {
                "Artifact: ${artifact.name}\nFolder: /${artifact.folderName}\nPath: ${artifact.relativePath}\nSize: ${artifact.sizeBytes} bytes"
            }
            handoffComposeMcpEmail(
                subject = artifact.name,
                body = body,
                fromMiniApp = fromMiniApp,
            )
        }
    }

    fun handoffOpenDownloadedRemoteArtifact(
        artifactId: Long,
        folderName: String,
        mimeType: String?,
    ) {
        val artifact = artifactsProvider().firstOrNull { it.id == artifactId }
        when {
            artifact != null && mimeType?.startsWith("image/") == true ->
                handoffEditWorkspaceImage(artifact, fromMiniApp = "Remote Servers")
            artifact != null && mimeType == "application/pdf" ->
                handoffEditWorkspacePdf(artifact, fromMiniApp = "Remote Servers")
            artifact != null && isTextReadable(artifact.mimeType, artifact.name) ->
                handoffEditWorkspaceText(artifact, fromMiniApp = "Remote Servers")
            else -> handoffOpenArtifactById(artifactId, folderName)
        }
    }

    fun handoffOpenUrlInBrowser(url: String, fromMiniApp: String) {
        browserController.openExternalUrlInBrowser(url)
        handoffRouter.dispatch(
            source = MiniAppId.HUB,
            overrideSourceLabel = fromMiniApp,
            action = HandoffAction.OpenUrlInBrowser(url = url, fromMiniApp = fromMiniApp),
        )
    }

    fun handoffOpenDownloadedBrowserArtifact(
        artifactId: Long,
        folderName: String,
        mimeType: String?,
    ) {
        val artifact = artifactsProvider().firstOrNull { it.id == artifactId }
        when {
            artifact != null && mimeType?.startsWith("image/") == true ->
                handoffEditWorkspaceImage(artifact, fromMiniApp = "Browser")
            artifact != null && mimeType == "application/pdf" ->
                handoffEditWorkspacePdf(artifact, fromMiniApp = "Browser")
            artifact != null && isTextReadable(artifact.mimeType, artifact.name) ->
                handoffEditWorkspaceText(artifact, fromMiniApp = "Browser")
            else -> handoffOpenArtifactById(artifactId, folderName)
        }
    }

    private companion object {
        const val MAX_MCP_HANDOFF_CHARS = 32_000
    }
}
