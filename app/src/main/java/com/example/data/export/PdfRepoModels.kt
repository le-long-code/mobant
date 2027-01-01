package com.example.data.export

data class TutorialRepoStepManifest(
    val stepUid: String,
    val orderIndex: Int,
    val stepTitle: String,
    val actionInstruction: String,
    val focusX: Float?,
    val focusY: Float?,
    val focusWidth: Float?,
    val focusHeight: Float?,
    val isIncluded: Boolean,
    val ocrText: String,
    val ocrStatus: String,
    val assetEntryName: String,
    val assetSha256: String,
    val assetMimeType: String,
    val stepHash: String,
    val assetEncoding: String = StepAssetEncoding.FULL.name,
    val baseStepUid: String? = null,
    val patchX: Int? = null,
    val patchY: Int? = null,
    val patchW: Int? = null,
    val patchH: Int? = null,
    val pixelWidth: Int? = null,
    val pixelHeight: Int? = null,
    val pixelSha256: String = "",
    val level: Int = 0,
    val outlineLevel: Int = 0,
    val isDivider: Boolean = false,
    val spatialDx: Int = 0,
    val spatialDy: Int = 0,
    val spatialDz: Int = 0,
)

data class TutorialRepoManifest(
    val schemaVersion: String = SCHEMA_VERSION,
    val tutorialUid: String,
    val revision: Int,
    val parentRevision: Int,
    val contentHash: String,
    val title: String,
    val targetAppName: String,
    val captureIntervalMs: Long,
    val renderedSlideCount: Int,
    val exportedAtEpochMs: Long,
    val exportOptionsSummary: String,
    val steps: List<TutorialRepoStepManifest>,
    val repoAssetEncoding: String = RepoAssetEncoding.FULL_PNG.name,
    val keyframeInterval: Int = TutorialPatchCodec.DEFAULT_KEYFRAME_INTERVAL,
    val minPatchSavingsRatio: Double = TutorialPatchCodec.DEFAULT_MIN_SAVINGS_RATIO,
) {
    companion object {
        const val SCHEMA_VERSION = "mobant.tutorial.manifest/v1"
        const val SCHEMA_VERSION_V2 = "mobant.tutorial.manifest/v2"
        const val MANIFEST_ENTRY_NAME = "mobant_manifest.json"
        const val ASSETS_ZIP_ENTRY_NAME = "mobant_assets.zip"

        const val INFO_KEY_SCHEMA = "MOBANT-Schema"
        const val INFO_KEY_UID = "MOBANT-UID"
        const val INFO_KEY_REVISION = "MOBANT-Revision"
        const val INFO_KEY_HASH = "MOBANT-ContentHash"
        const val INFO_KEY_SLIDE_COUNT = "MOBANT-SlideCount"
        const val INFO_KEY_TITLE = "MOBANT-Title"
    }
}

data class PdfManifestHeader(
    val tutorialUid: String,
    val revision: Int,
    val contentHash: String,
    val slideCount: Int,
    val title: String,
    val schemaVersion: String,
    val pageCount: Int,
)

data class TutorialManifestDiff(
    val addedCount: Int,
    val modifiedCount: Int,
    val removedCount: Int,
    val unchangedCount: Int,
    val metadataChanged: Boolean,
) {
    val hasChanges: Boolean
        get() = addedCount > 0 || modifiedCount > 0 || removedCount > 0 || metadataChanged
}

enum class RepoSyncStatus(val label: String) {
    IN_SYNC("In Sync"),
    LOCAL_CHANGES("Local Changes"),
    PDF_NEWER("PDF Newer"),
    DIVERGED("Diverged"),
    NOT_IMPORTED("Round-Trip Ready"),
    EXTERNAL("External PDF"),
}

enum class RepoSourceKind {
    WORKSPACE,
    SAF,
}

data class PdfRepoEntry(
    val id: String,
    val sourceKind: RepoSourceKind,
    val displayName: String,
    val locationLabel: String,
    val relativePath: String? = null,
    val uriString: String? = null,
    val artifactId: Long? = null,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val header: PdfManifestHeader? = null,
    val matchedProjectId: Long? = null,
    val matchedProjectTitle: String? = null,
    val syncStatus: RepoSyncStatus = RepoSyncStatus.EXTERNAL,
    val localRevision: Int? = null,
)

data class EmbeddedEmbedResult(
    val embeddedAssetCount: Int,
    val verifiedManifestBytes: Int,
)
