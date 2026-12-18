package com.example.core.miniapp

enum class MiniAppId(val route: String) {
    HUB("hub"),
    CAMERA("camera"),
    FILES("files"),
    TUTORIALS("tutorials"),
    UPDATES("updates"),
    DOCS("docs"),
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
    val registeredMiniApps: List<MiniAppDescriptor> = listOf(
        MiniAppDescriptor(
            id = MiniAppId.CAMERA,
            title = "Camera & QR",
            shortDescription = "CameraX photo/video capture and offline QR decoder writing directly into your workspace.",
            capabilities = listOf("Photo Capture", "Video Recording", "Live QR Scan", "Folder Targeting"),
        ),
        MiniAppDescriptor(
            id = MiniAppId.FILES,
            title = "File Manager",
            shortDescription = "Adaptive split-pane Workspace browser, SAF tablet folder mounter, inline editor, and Photo Picker importer.",
            capabilities = listOf("Workspace Tree", "SAF Folders", "Inline Preview & Edit", "Share & Export"),
        ),
        MiniAppDescriptor(
            id = MiniAppId.TUTORIALS,
            title = "Tutorials",
            shortDescription = "Step-by-step tutorial slideshow builder with live screen capture, camera video stream capture, video frame extraction, spotlight callout editor, and PDF/Markdown export.",
            capabilities = listOf("Screen & Camera Capture", "Video Frame Extractor", "Spotlight Callouts", "PDF & Markdown Export"),
        ),
        MiniAppDescriptor(
            id = MiniAppId.UPDATES,
            title = "Updates",
            shortDescription = "Detects new GitHub Release builds automatically, compares installed versions, and launches 1-tap APK upgrades.",
            capabilities = listOf("Auto Version Check", "Release Notes", "1-Tap APK Upgrade", "Workspace Save"),
        ),
        MiniAppDescriptor(
            id = MiniAppId.DOCS,
            title = "Guide & Docs",
            shortDescription = "Tablet APK install walkthrough plus live User, Developer, and AI Agent specifications.",
            capabilities = listOf("APK Install Guide", "User Manual", "Developer Spec", "Agent Contract"),
        ),
    )
}

sealed interface HandoffAction {
    data class OpenArtifactInFiles(
        val artifactId: Long,
        val folderName: String,
    ) : HandoffAction

    data class CaptureIntoFolder(
        val folderName: String,
    ) : HandoffAction
}
