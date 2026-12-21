package com.example.ui.pdfeditor

import android.app.Application
import android.net.Uri
import com.example.data.export.PdfRepoCodec
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.pdf.PatchVisualDebugFrames
import com.example.data.pdf.PdfFormatAuditEngine
import com.example.data.pdf.PdfInspectionEngine
import com.example.data.pdf.PdfRenderPool
import com.example.data.repository.MobantRepository
import com.example.data.storage.WorkspaceStorageEngine
import com.example.ui.viewmodel.UiMessage
import com.tom_roush.pdfbox.pdmodel.PDDocument
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Focused delegate owning deep PDF inspection, format-lab auditing, patch visual debug frames,
 * PDF diffing, and inspection report export for [PdfEditorController].
 */
internal class PdfInspectAuditDelegate(
    private val application: Application,
    private val repository: MobantRepository,
    private val renderPool: PdfRenderPool,
    private val scope: CoroutineScope,
    private val stateFlow: MutableStateFlow<PdfEditorUiState>,
    private val resolveUriDisplayName: (Uri) -> String?,
    private val emitMessage: (UiMessage) -> Unit,
) {
    private val _activeDebugFrames = MutableStateFlow<PatchVisualDebugFrames?>(null)
    val activeDebugFrames: StateFlow<PatchVisualDebugFrames?> = _activeDebugFrames.asStateFlow()

    private var auditJob: Job? = null

    fun clearDebugFrames() {
        _activeDebugFrames.value = null
    }

    fun cancelAudit() {
        auditJob?.cancel()
    }

    fun runInspection() {
        val draft = stateFlow.value.draft ?: return
        val primary = draft.sources.firstOrNull() ?: return
        scope.launch {
            stateFlow.update { it.copy(isInspecting = true, statusText = "Inspecting PDF internals…", errorMessage = null) }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val (file, isTemp) = renderPool.copySourceToTempFileIfNeeded(primary)
                    try {
                        PdfInspectionEngine.inspectPdf(application.applicationContext, file, primary.displayName)
                    } finally {
                        if (isTemp) runCatching { file.delete() }
                    }
                }
            }
            result.onSuccess { report ->
                stateFlow.update { it.copy(isInspecting = false, statusText = "", inspectionReport = report) }
            }.onFailure { err ->
                stateFlow.update { it.copy(isInspecting = false, statusText = "", errorMessage = "Inspect failed: ${err.message}") }
            }
        }
    }

    fun runFormatAudit(verifyChecksums: Boolean) {
        val draft = stateFlow.value.draft ?: return
        val primary = draft.sources.firstOrNull() ?: return
        auditJob?.cancel()
        auditJob = scope.launch {
            stateFlow.update { it.copy(isAuditingFormat = true, statusText = "Auditing PDF format…", errorMessage = null) }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val (file, isTemp) = renderPool.copySourceToTempFileIfNeeded(primary)
                    try {
                        val report = stateFlow.value.inspectionReport
                            ?: PdfInspectionEngine.inspectPdf(application.applicationContext, file, primary.displayName)
                        val audit = PdfFormatAuditEngine.auditPdfFormat(
                            context = application.applicationContext,
                            pdfFile = file,
                            report = report,
                            verifyChecksums = verifyChecksums,
                        ) { msg -> stateFlow.update { it.copy(statusText = msg) } }
                        report to audit
                    } finally {
                        if (isTemp) runCatching { file.delete() }
                    }
                }
            }
            result.onSuccess { (report, audit) ->
                stateFlow.update {
                    it.copy(
                        isAuditingFormat = false,
                        statusText = "",
                        inspectionReport = report,
                        formatAudit = audit,
                        selectedPatchStepUid = it.selectedPatchStepUid
                            ?: audit.stepAudits.firstOrNull { s -> !s.isKeyframe }?.stepUid
                            ?: audit.stepAudits.firstOrNull()?.stepUid,
                    )
                }
                stateFlow.value.selectedPatchStepUid?.let { uid -> loadPatchDebugFrames(uid) }
            }.onFailure { err ->
                stateFlow.update { it.copy(isAuditingFormat = false, statusText = "", errorMessage = "Audit failed: ${err.message}") }
            }
        }
    }

    fun selectPatchStep(stepUid: String) {
        stateFlow.update { it.copy(selectedPatchStepUid = stepUid) }
        loadPatchDebugFrames(stepUid)
    }

    private fun loadPatchDebugFrames(stepUid: String) {
        val draft = stateFlow.value.draft ?: return
        val primary = draft.sources.firstOrNull() ?: return
        scope.launch {
            val frames = withContext(Dispatchers.IO) {
                runCatching {
                    val (file, isTemp) = renderPool.copySourceToTempFileIfNeeded(primary)
                    try {
                        PdfFormatAuditEngine.decodePatchDebugFrames(application.applicationContext, file, stepUid)
                    } finally {
                        if (isTemp) runCatching { file.delete() }
                    }
                }.getOrNull()
            }
            _activeDebugFrames.value = frames
        }
    }

    fun diffWithWorkspacePdf(other: WorkspaceArtifactEntity) {
        val file = repository.storageEngine.resolveFile(other.relativePath)
        diffWithLocalFile(file, other.name)
    }

    fun diffWithSafPdf(uri: Uri) {
        val name = resolveUriDisplayName(uri) ?: "compare.pdf"
        scope.launch {
            val temp = withContext(Dispatchers.IO) {
                runCatching {
                    val t = File.createTempFile("mobant_pdf_diff_", ".pdf", application.cacheDir)
                    application.contentResolver.openInputStream(uri)?.use { inp ->
                        t.outputStream().use { out -> inp.copyTo(out) }
                    } ?: error("Cannot open compare PDF.")
                    t
                }.getOrNull()
            }
            if (temp != null) {
                try {
                    diffWithLocalFile(temp, name)
                } finally {
                    runCatching { temp.delete() }
                }
            }
        }
    }

    private fun diffWithLocalFile(otherFile: File, otherName: String) {
        val draft = stateFlow.value.draft ?: return
        val primary = draft.sources.firstOrNull() ?: return
        scope.launch {
            stateFlow.update { it.copy(isDiffing = true, statusText = "Comparing PDFs…") }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val (leftFile, isTemp) = renderPool.copySourceToTempFileIfNeeded(primary)
                    try {
                        val leftRep = stateFlow.value.inspectionReport
                            ?: PdfInspectionEngine.inspectPdf(application.applicationContext, leftFile, primary.displayName)
                        val rightRep = PdfInspectionEngine.inspectPdf(application.applicationContext, otherFile, otherName)
                        val leftMan = PDDocument.load(leftFile).use { PdfRepoCodec.readManifestFromDoc(it) }
                        val rightMan = PDDocument.load(otherFile).use { PdfRepoCodec.readManifestFromDoc(it) }
                        leftRep to PdfFormatAuditEngine.diffReports(leftRep, rightRep, leftMan, rightMan)
                    } finally {
                        if (isTemp) runCatching { leftFile.delete() }
                    }
                }
            }
            result.onSuccess { (leftRep, diff) ->
                stateFlow.update {
                    it.copy(
                        isDiffing = false,
                        statusText = "",
                        inspectionReport = leftRep,
                        diffResult = diff,
                        activeInspectSection = PdfInspectSection.DIFF,
                    )
                }
            }.onFailure { err ->
                stateFlow.update { it.copy(isDiffing = false, statusText = "", errorMessage = "Diff failed: ${err.message}") }
            }
        }
    }

    fun exportInspectionReport(asJson: Boolean) {
        val st = stateFlow.value
        val report = st.inspectionReport ?: run {
            emitMessage(UiMessage.Snackbar("Run Inspect first before exporting a report."))
            return
        }
        scope.launch {
            val content = if (asJson) {
                PdfFormatAuditEngine.formatJsonReport(report, st.formatAudit)
            } else {
                PdfFormatAuditEngine.formatMarkdownReport(report, st.formatAudit)
            }
            val ext = if (asJson) "json" else "md"
            val base = report.fileName.removeSuffix(".pdf").replace(Regex("[^A-Za-z0-9._-]"), "_")
            val fileName = "${base}_inspect_report.$ext"
            val artifact = repository.createTextArtifact(
                folderName = WorkspaceStorageEngine.FOLDER_NOTES,
                fileName = fileName,
                content = content,
            )
            repository.recordHandoff(
                fromMiniApp = "PDF Studio",
                toMiniApp = "File Manager",
                actionLabel = "Export Inspect Report (${ext.uppercase()})",
                artifactName = artifact.name,
            )
            emitMessage(
                UiMessage.Snackbar(
                    text = "Saved report ${artifact.name}",
                    actionLabel = "View",
                    targetArtifactId = artifact.id,
                    targetFolder = artifact.folderName,
                ),
            )
        }
    }
}
