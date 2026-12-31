package com.example.core.miniapp

enum class MiniAppId(val route: String) {
    HUB("hub"),
    CAMERA("camera"),
    FILES("files"),
    IMAGE_EDITOR("image_editor"),
    PDF_EDITOR("pdf_editor"),
    TEXT_EDITOR("text_editor"),
    REMOTE_SERVERS("remote_servers"),
    MCP_SERVERS("mcp_servers"),
    PAPIHOST_HUB("papihost_hub"),
    TUTORIALS("tutorials"),
    BROWSER("browser"),
    UPDATES("updates"),
    DOCS("docs"),
    PROFILE_SETTINGS("profile_settings"),
}

enum class ArtifactKind(val label: String) {
    PHOTO("Photo"),
    VIDEO("Video"),
    QR_ARTIFACT("QR Artifact"),
    DOCUMENT("Document"),
    OTHER("File"),
}

data class MiniAppDescriptor(
    val id: MiniAppId,
    val title: String,
    val shortDescription: String,
    val capabilities: List<String>,
    val isAvailable: Boolean = true,
)

object MiniAppRegistry {
    val modules: List<MiniAppModule> = listOf(
        HubMiniAppModule,
        TutorialsMiniAppModule,
        BrowserMiniAppModule,
        FilesMiniAppModule,
        ImageEditorMiniAppModule,
        PdfEditorMiniAppModule,
        TextEditorMiniAppModule,
        RemoteServersMiniAppModule,
        McpServersMiniAppModule,
        PapiHostHubMiniAppModule,
        CameraMiniAppModule,
        UpdatesMiniAppModule,
        DocsMiniAppModule,
        ProfileSettingsMiniAppModule,
    )

    val navigationModules: List<MiniAppModule>
        get() = modules.filter { it.showInNavigation }

    val registeredMiniApps: List<MiniAppDescriptor>
        get() = modules.mapNotNull { it.descriptor }

    fun moduleFor(id: MiniAppId): MiniAppModule =
        modules.firstOrNull { it.id == id } ?: HubMiniAppModule

    fun registerableDescriptorsWithIcons(): List<Pair<MiniAppDescriptor, MiniAppModule>> =
        modules.mapNotNull { module -> module.descriptor?.let { it to module } }
}

sealed interface HandoffAction {
    val targetMiniApp: MiniAppId
    val actionLabel: String
    val artifactName: String
    val shouldNavigate: Boolean get() = true
    val shouldLog: Boolean get() = true

    data class OpenArtifactInFiles(
        val artifactId: Long,
        val folderName: String,
        override val artifactName: String = "/$folderName",
        override val actionLabel: String = "Inspect artifact",
    ) : HandoffAction {
        override val targetMiniApp: MiniAppId = MiniAppId.FILES
    }

    data class CaptureIntoFolder(
        val folderName: String,
        override val actionLabel: String = "Capture into /$folderName",
    ) : HandoffAction {
        override val targetMiniApp: MiniAppId = MiniAppId.CAMERA
        override val artifactName: String = "/$folderName"
    }

    data class EditImageInEditor(
        val sourceLabel: String,
        val fromMiniApp: String,
    ) : HandoffAction {
        override val targetMiniApp: MiniAppId = MiniAppId.IMAGE_EDITOR
        override val actionLabel: String = "Edit image"
        override val artifactName: String = sourceLabel
        override val shouldLog: Boolean = false
    }

    data class EditPdfInEditor(
        val sourceLabel: String,
        val fromMiniApp: String,
    ) : HandoffAction {
        override val targetMiniApp: MiniAppId = MiniAppId.PDF_EDITOR
        override val actionLabel: String = "Edit PDF"
        override val artifactName: String = sourceLabel
        override val shouldLog: Boolean = false
    }

    data class InspectPdfInEditor(
        val sourceLabel: String,
        val fromMiniApp: String,
        val openFormatLab: Boolean = false,
    ) : HandoffAction {
        override val targetMiniApp: MiniAppId = MiniAppId.PDF_EDITOR
        override val actionLabel: String = if (openFormatLab) "Audit PDF in Format Lab" else "Inspect PDF"
        override val artifactName: String = sourceLabel
        override val shouldLog: Boolean = false
    }

    data class EditTextInEditor(
        val sourceLabel: String,
        val fromMiniApp: String,
    ) : HandoffAction {
        override val targetMiniApp: MiniAppId = MiniAppId.TEXT_EDITOR
        override val actionLabel: String = "Edit text"
        override val artifactName: String = sourceLabel
        override val shouldLog: Boolean = false
    }

    data class SendToRemoteServer(
        val fileName: String,
        val fromMiniApp: String,
    ) : HandoffAction {
        override val targetMiniApp: MiniAppId = MiniAppId.REMOTE_SERVERS
        override val actionLabel: String = "Send to remote server"
        override val artifactName: String = fileName
        override val shouldNavigate: Boolean = false
        override val shouldLog: Boolean = false
    }

    data class SendToMcpTool(
        val label: String,
        val fromMiniApp: String,
    ) : HandoffAction {
        override val targetMiniApp: MiniAppId = MiniAppId.MCP_SERVERS
        override val actionLabel: String = "Send to MCP"
        override val artifactName: String = label.take(64)
        override val shouldNavigate: Boolean = false
    }

    data class OpenUrlInBrowser(
        val url: String,
        val fromMiniApp: String,
    ) : HandoffAction {
        override val targetMiniApp: MiniAppId = MiniAppId.BROWSER
        override val actionLabel: String = "Open URL in Browser"
        override val artifactName: String = url.take(64)
    }
}
