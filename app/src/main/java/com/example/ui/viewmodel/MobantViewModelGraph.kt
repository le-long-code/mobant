package com.example.ui.viewmodel

import android.app.Application
import com.example.core.miniapp.HandoffRouter
import com.example.core.miniapp.MiniAppId
import com.example.core.session.SessionManager
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.repository.BrowserRepository
import com.example.data.repository.McpRepository
import com.example.data.repository.MobantRepository
import com.example.data.repository.TutorialRepository
import com.example.data.storage.WorkspaceStorageEngine
import com.example.ui.browser.BrowserController
import com.example.ui.editor.BatchImageOperationsController
import com.example.ui.editor.ImageEditorController
import com.example.ui.files.ArchiveOperationsController
import com.example.ui.files.SafFilesController
import com.example.ui.mcp.McpServersController
import com.example.ui.papihost.PapiHostHubController
import com.example.ui.pdfeditor.PdfEditorController
import com.example.ui.remote.RemoteServersController
import com.example.ui.texteditor.TextEditorController
import com.example.ui.tutorials.TutorialsController
import com.example.ui.updater.UpdaterController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Constructs and wires MobantViewModel's mini-app controllers and delegates with explicit types
 * so cross-references between controllers and MobantHandoffCoordinator stay clean and acyclic.
 */
internal class MobantViewModelGraph(
    application: Application,
    scope: CoroutineScope,
    repository: MobantRepository,
    tutorialRepository: TutorialRepository,
    browserRepository: BrowserRepository,
    mcpRepository: McpRepository,
    sessionManager: SessionManager,
    navigateTo: (MiniAppId) -> Unit,
    emitMessage: (UiMessage) -> Unit,
    activeTargetFolderProvider: () -> String,
    artifactsProvider: () -> List<WorkspaceArtifactEntity>,
    pinnedFoldersProvider: () -> List<com.example.data.local.PinnedFolderEntity>,
    isTextReadable: (String, String) -> Boolean,
) {
    val workspaceDelegate: MobantWorkspaceDelegate = MobantWorkspaceDelegate(
        scope = scope,
        repository = repository,
        emitMessage = emitMessage,
        isTextReadable = isTextReadable,
    )

    val cameraCaptureDelegate: MobantCameraCaptureDelegate = MobantCameraCaptureDelegate(
        scope = scope,
        repository = repository,
        activeTargetFolderProvider = activeTargetFolderProvider,
        onOpenArtifactInFiles = { artifact, from -> handoffCoordinator.handoffOpenArtifactInFiles(artifact, from) },
        emitMessage = emitMessage,
    )

    val updaterController: UpdaterController = UpdaterController(
        application = application,
        repository = repository,
        scope = scope,
        emitMessage = emitMessage,
    )

    val imageEditorController: ImageEditorController = ImageEditorController(
        application = application,
        repository = repository,
        tutorialRepository = tutorialRepository,
        scope = scope,
        emitMessage = emitMessage,
    )

    val pdfEditorController: PdfEditorController = PdfEditorController(
        application = application,
        repository = repository,
        scope = scope,
        emitMessage = emitMessage,
        onSendBitmapToImageEditor = { bitmap, label, fromMiniApp ->
            handoffCoordinator.handoffEditBitmapInEditor(bitmap = bitmap, label = label, fromMiniApp = fromMiniApp)
        },
    )

    val textEditorController: TextEditorController = TextEditorController(
        application = application,
        mobantRepository = repository,
        scope = scope,
        emitMessage = emitMessage,
    )

    val handoffRouter: HandoffRouter = HandoffRouter(
        navigateTo = navigateTo,
        logHandoff = { from, to, action, artifactName ->
            scope.launch {
                repository.recordHandoff(
                    fromMiniApp = from,
                    toMiniApp = to,
                    actionLabel = action,
                    artifactName = artifactName,
                )
            }
        },
    )

    val remoteServersController: RemoteServersController = RemoteServersController(
        context = application.applicationContext,
        scope = scope,
        mobantRepository = repository,
        onNotify = { msg -> emitMessage(UiMessage.Snackbar(msg)) },
        onHandoffLogged = { from, to, action, artifactName ->
            repository.recordHandoff(
                fromMiniApp = from,
                toMiniApp = to,
                actionLabel = action,
                artifactName = artifactName,
            )
        },
    )

    val mcpServersController: McpServersController = McpServersController(
        context = application.applicationContext,
        scope = scope,
        repository = mcpRepository,
        remoteRepository = remoteServersController.repository,
        sessionManager = sessionManager,
        onNotify = { msg -> emitMessage(UiMessage.Snackbar(msg)) },
        onHandoffLogged = { from, to, action, artifactName ->
            repository.recordHandoff(
                fromMiniApp = from,
                toMiniApp = to,
                actionLabel = action,
                artifactName = artifactName,
            )
        },
        onOpenArtifactInTextStudio = { artifact ->
            handoffCoordinator.handoffEditWorkspaceText(artifact, fromMiniApp = "MCP Servers")
        },
        onNavigateToMcp = { navigateTo(MiniAppId.MCP_SERVERS) },
    )

    val papiHostHubController: PapiHostHubController = PapiHostHubController(
        scope = scope,
        mcpServersController = mcpServersController,
        mcpRepository = mcpRepository,
        sessionManager = sessionManager,
        artifactsProvider = artifactsProvider,
        onNotify = { msg -> emitMessage(UiMessage.Snackbar(msg)) },
        onOpenArtifactInTextStudio = { artifact ->
            handoffCoordinator.handoffEditWorkspaceText(artifact, fromMiniApp = "PapiHost Hub")
        },
        onOpenUrlInBrowser = { url ->
            handoffCoordinator.handoffOpenUrlInBrowser(url, fromMiniApp = "PapiHost Hub")
        },
        onShareLinkViaEmail = { fileName, url, ttlSeconds ->
            handoffCoordinator.handoffComposeMcpEmail(
                subject = "Shared file: $fileName",
                body = "Download link (valid for ${ttlSeconds / 60} min):\n$url\n\nShared via MOBANT PapiHost Hub.",
                fromMiniApp = "PapiHost Hub",
            )
        },
        onNavigateToMcp = { navigateTo(MiniAppId.MCP_SERVERS) },
    )

    val safFilesController: SafFilesController = SafFilesController(
        scope = scope,
        repository = repository,
        activeTargetFolderProvider = activeTargetFolderProvider,
        onSourceModeChanged = { mode -> workspaceDelegate.setFileSourceMode(mode) },
        emitMessage = emitMessage,
        isTextReadable = isTextReadable,
    )

    val tutorialsController: TutorialsController = TutorialsController(
        application = application,
        scope = scope,
        repository = repository,
        tutorialRepository = tutorialRepository,
        handoffRouter = handoffRouter,
        artifactsProvider = artifactsProvider,
        pinnedFoldersProvider = pinnedFoldersProvider,
        onNavigateToTutorials = { navigateTo(MiniAppId.TUTORIALS) },
        onHandoffOpenArtifactInFiles = { artifact, from ->
            handoffCoordinator.handoffOpenArtifactInFiles(artifact, from)
        },
        emitMessage = emitMessage,
    )

    val archiveController: ArchiveOperationsController = ArchiveOperationsController(
        scope = scope,
        repository = repository,
        emitMessage = emitMessage,
        onSafDirectoryChanged = { destUri -> safFilesController.refreshCurrentDirectoryIfMatches(destUri) },
        onWorkspaceFolderExtracted = { folder -> workspaceDelegate.onWorkspaceFolderExtracted(folder) },
        defaultTargetFolderProvider = {
            workspaceDelegate.selectedFolderFilter.value ?: WorkspaceStorageEngine.FOLDER_IMPORTS
        },
    )

    val batchImageController: BatchImageOperationsController = BatchImageOperationsController(
        application = application,
        scope = scope,
        repository = repository,
        currentRecipeProvider = { imageEditorController.stateFlow.value.recipe },
        emitMessage = emitMessage,
    )

    val browserController: BrowserController = BrowserController(
        scope = scope,
        browserRepository = browserRepository,
        tutorialRepository = tutorialRepository,
        onOpenTutorialStep = { tutorialId, stepId ->
            tutorialsController.selectTutorialProject(tutorialId)
            tutorialsController.selectTutorialStep(stepId)
            navigateTo(MiniAppId.TUTORIALS)
        },
        onEditTutorialStep = { step ->
            handoffCoordinator.handoffEditTutorialStepImage(step, fromMiniApp = "Browser")
        },
        onOpenDownloadedArtifact = { artifactId, folderName, mimeType ->
            handoffCoordinator.handoffOpenDownloadedBrowserArtifact(artifactId, folderName, mimeType)
        },
        emitMessage = emitMessage,
    )

    val handoffCoordinator: MobantHandoffCoordinator = MobantHandoffCoordinator(
        scope = scope,
        repository = repository,
        tutorialRepository = tutorialRepository,
        handoffRouter = handoffRouter,
        workspaceDelegate = workspaceDelegate,
        imageEditorController = imageEditorController,
        pdfEditorController = pdfEditorController,
        textEditorController = textEditorController,
        tutorialsController = tutorialsController,
        remoteServersController = remoteServersController,
        mcpServersController = mcpServersController,
        browserController = browserController,
        artifactsProvider = artifactsProvider,
        isTextReadable = isTextReadable,
    )
}

internal fun isMobantTextReadable(mimeType: String, name: String): Boolean {
    val lower = name.lowercase()
    return mimeType.startsWith("text/") ||
        mimeType == "application/json" ||
        lower.endsWith(".json") ||
        lower.endsWith(".md") ||
        lower.endsWith(".markdown") ||
        lower.endsWith(".txt") ||
        lower.endsWith(".text") ||
        lower.endsWith(".log") ||
        lower.endsWith(".kt") ||
        lower.endsWith(".xml") ||
        lower.endsWith(".yaml") ||
        lower.endsWith(".yml") ||
        lower.endsWith(".csv")
}
