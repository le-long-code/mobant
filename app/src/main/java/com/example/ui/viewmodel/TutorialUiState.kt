package com.example.ui.viewmodel

import com.example.capture.LiveCaptureState
import com.example.capture.SafeZoneBatchSummary
import com.example.capture.TutorialTriageReport
import com.example.data.export.PdfImportInspection
import com.example.data.export.PdfRepoEntry
import com.example.data.export.TutorialExportResult
import com.example.data.export.TutorialPatchBenchmarkReport
import com.example.data.export.TutorialPdfExportOptions
import com.example.data.local.TutorialProjectEntity
import com.example.data.local.TutorialStepEntity

enum class TutorialWorkspaceMode {
    RECORD,
    EDIT,
}

data class TutorialUiState(
    val projects: List<TutorialProjectEntity> = emptyList(),
    val allSteps: List<TutorialStepEntity> = emptyList(),
    val selectedProject: TutorialProjectEntity? = null,
    val selectedProjectSteps: List<TutorialStepEntity> = emptyList(),
    val selectedStep: TutorialStepEntity? = null,
    val isImporting: Boolean = false,
    val liveCapture: LiveCaptureState = LiveCaptureState(),
    val isSlideshowOpen: Boolean = false,
    val isExporting: Boolean = false,
    val exportOptions: TutorialPdfExportOptions = TutorialPdfExportOptions(),
    val exportResult: TutorialExportResult? = null,
    val stepSearchQuery: String = "",
    val levelFilterMin: Int = 0,
    val levelFilterMax: Int = 100,
    val collapsedHeadingUids: Set<String> = emptySet(),
    val activeScopeHeadingUid: String? = null,
    val showFlatFilteredMatches: Boolean = false,
    val isRunningTriage: Boolean = false,
    val triageProgressText: String = "",
    val triageReport: TutorialTriageReport? = null,
    val isIndexingOcr: Boolean = false,
    val ocrProgressText: String = "",
    val isDetectingSafeZones: Boolean = false,
    val safeZoneProgressDone: Int = 0,
    val safeZoneProgressTotal: Int = 0,
    val safeZoneProgressText: String = "",
    val lastSafeZoneSummary: SafeZoneBatchSummary? = null,
    val lastExcludedStepIdsForUndo: List<Long> = emptyList(),
    val isRedactingStep: Boolean = false,
    val isCroppingBorders: Boolean = false,
    val cropBordersProgressText: String = "",
    val cutoutConfig: com.example.capture.SubjectCutoutConfig = com.example.capture.SubjectCutoutConfig(),
    val isDetectingCutouts: Boolean = false,
    val cutoutProgressDone: Int = 0,
    val cutoutProgressTotal: Int = 0,
    val cutoutProgressText: String = "",
    val lastCutoutSummary: com.example.capture.SubjectCutoutBatchSummary? = null,
    val repoEntries: List<PdfRepoEntry> = emptyList(),
    val isScanningRepo: Boolean = false,
    val repoScanError: String? = null,
    val repoFolderFilterUri: String? = null,
    val isInspectingPdf: Boolean = false,
    val pdfImportProgressText: String = "",
    val pdfImportInspection: PdfImportInspection? = null,
    val isCommittingPdfImport: Boolean = false,
    val isBenchmarking: Boolean = false,
    val benchmarkProgressText: String = "",
    val benchmarkReport: TutorialPatchBenchmarkReport? = null,
    val isBenchmarkDialogOpen: Boolean = false,
) {
    val isLevelFilterActive: Boolean
        get() = levelFilterMin > 0 || levelFilterMax < 100
}
