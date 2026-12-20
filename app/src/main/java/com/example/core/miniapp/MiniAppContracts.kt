package com.example.core.miniapp

enum class MiniAppId(val route: String) {
    HUB("hub"),
    CAMERA("camera"),
    FILES("files"),
    IMAGE_EDITOR("image_editor"),
    PDF_EDITOR("pdf_editor"),
    TEXT_EDITOR("text_editor"),
    REMOTE_SERVERS("remote_servers"),
    TUTORIALS("tutorials"),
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
        FilesMiniAppModule,
        ImageEditorMiniAppModule,
        PdfEditorMiniAppModule,
        TextEditorMiniAppModule,
        RemoteServersMiniAppModule,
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
    data class OpenArtifactInFiles(
        val artifactId: Long,
        val folderName: String,
    ) : HandoffAction

    data class CaptureIntoFolder(
        val folderName: String,
    ) : HandoffAction

    data class EditImageInEditor(
        val sourceLabel: String,
        val fromMiniApp: String,
    ) : HandoffAction

    data class EditPdfInEditor(
        val sourceLabel: String,
        val fromMiniApp: String,
    ) : HandoffAction

    data class InspectPdfInEditor(
        val sourceLabel: String,
        val fromMiniApp: String,
        val openFormatLab: Boolean = false,
    ) : HandoffAction

    data class EditTextInEditor(
        val sourceLabel: String,
        val fromMiniApp: String,
    ) : HandoffAction

    data class SendToRemoteServer(
        val fileName: String,
        val fromMiniApp: String,
    ) : HandoffAction
}
