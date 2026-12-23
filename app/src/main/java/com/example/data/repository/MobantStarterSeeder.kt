package com.example.data.repository

import com.example.core.miniapp.ArtifactKind
import com.example.data.local.WorkspaceArtifactDao
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.storage.WorkspaceStorageEngine

internal suspend fun seedMobantStarterArtifacts(
    artifactDao: WorkspaceArtifactDao,
    storageEngine: WorkspaceStorageEngine,
) {
    val manifestJson = """
        {
          "workspace": "MOBANT",
          "version": "1.0.0",
          "targetSdk": 37,
          "miniApps": [
            { "id": "camera", "capabilities": ["photo", "video", "qr_decode"] },
            { "id": "files", "capabilities": ["scoped_workspace", "saf_tree", "photo_picker"] },
            { "id": "docs", "capabilities": ["apk_install_guide", "user_docs", "developer_docs", "agent_contract"] }
          ],
          "handoffProtocol": "WorkspaceHandoff/v1"
        }
    """.trimIndent()
    val manifestFile = storageEngine.writeTextFile(
        WorkspaceStorageEngine.FOLDER_NOTES,
        "mobant_manifest.json",
        manifestJson,
    )
    artifactDao.insert(
        WorkspaceArtifactEntity(
            name = manifestFile.name,
            folderName = WorkspaceStorageEngine.FOLDER_NOTES,
            relativePath = storageEngine.relativePathFor(manifestFile),
            kind = ArtifactKind.DOCUMENT.name,
            mimeType = "application/json",
            sizeBytes = manifestFile.length(),
            sourceMiniApp = "SYSTEM",
            metadataSummary = "MOBANT mini-app capability manifest and handoff schema",
            tags = "manifest,agent,schema",
        ),
    )

    val briefMd = """
        # MOBANT Agent-Native Brief

        Welcome to your local **MOBANT Workspace**.
        - Capture photos, videos, or QR payloads in **Camera** and inspect them here immediately.
        - Pin external tablet folders using the **Mount Tablet Folder (SAF)** button.
        - Edit JSON or Markdown files inline, or share them via Android Sharesheet.
    """.trimIndent()
    val briefFile = storageEngine.writeTextFile(
        WorkspaceStorageEngine.FOLDER_NOTES,
        "welcome_agent_brief.md",
        briefMd,
    )
    artifactDao.insert(
        WorkspaceArtifactEntity(
            name = briefFile.name,
            folderName = WorkspaceStorageEngine.FOLDER_NOTES,
            relativePath = storageEngine.relativePathFor(briefFile),
            kind = ArtifactKind.DOCUMENT.name,
            mimeType = "text/markdown",
            sizeBytes = briefFile.length(),
            sourceMiniApp = "SYSTEM",
            metadataSummary = "Quick-start workspace note for tablet operators and AI agents",
            tags = "guide,markdown",
        ),
    )
}
