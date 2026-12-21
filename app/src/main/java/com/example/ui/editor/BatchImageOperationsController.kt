package com.example.ui.editor

import android.app.Application
import com.example.core.miniapp.MiniAppController
import com.example.data.image.BatchEditConfig
import com.example.data.image.BatchEditProgress
import com.example.data.image.ImageBatchProcessor
import com.example.data.image.ImageEditRecipe
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.repository.MobantRepository
import com.example.ui.viewmodel.UiMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class BatchOperationsUiState(
    val isBatchProcessing: Boolean = false,
    val progress: BatchEditProgress? = null,
)

/**
 * Self-contained controller owning workspace batch image processing state and execution.
 */
class BatchImageOperationsController(
    private val application: Application,
    private val scope: CoroutineScope,
    private val repository: MobantRepository,
    private val currentRecipeProvider: () -> ImageEditRecipe?,
    private val emitMessage: (UiMessage) -> Unit,
) : MiniAppController<BatchOperationsUiState> {

    private val _uiState = MutableStateFlow(BatchOperationsUiState())
    override val uiState: StateFlow<BatchOperationsUiState> = _uiState.asStateFlow()

    fun runBatchImageEdit(
        artifacts: List<WorkspaceArtifactEntity>,
        config: BatchEditConfig,
        fromMiniApp: String = "Image Editor",
        onComplete: (() -> Unit)? = null,
    ) {
        if (_uiState.value.isBatchProcessing || artifacts.isEmpty()) return
        scope.launch {
            _uiState.update {
                it.copy(
                    isBatchProcessing = true,
                    progress = BatchEditProgress(0, artifacts.size, artifacts.first().name),
                )
            }
            val activeRecipe = if (config.applyCurrentRecipe) currentRecipeProvider() else null
            val outcome = runCatching {
                ImageBatchProcessor.processBatch(
                    context = application,
                    repository = repository,
                    artifacts = artifacts,
                    config = config,
                    currentRecipe = activeRecipe,
                    onProgress = { prog -> _uiState.update { it.copy(progress = prog) } },
                )
            }
            _uiState.update { BatchOperationsUiState() }
            outcome.onSuccess { res ->
                repository.recordHandoff(
                    fromMiniApp = fromMiniApp,
                    toMiniApp = if (config.safDestinationTreeUri != null) "Tablet Storage" else "File Manager",
                    actionLabel = "Batch edit (${res.succeededCount} images)",
                    artifactName = res.destinationLabel,
                )
                val redactedPart = if (res.redactedItemCount > 0) {
                    " • ${res.redactedItemCount} redacted"
                } else {
                    ""
                }
                val summary = if (res.failedCount > 0) {
                    "Batch done: ${res.succeededCount} saved, ${res.failedCount} failed$redactedPart → ${res.destinationLabel}"
                } else {
                    "Batch saved ${res.succeededCount} image(s)$redactedPart → ${res.destinationLabel}"
                }
                emitMessage(UiMessage.Snackbar(summary))
                onComplete?.invoke()
            }.onFailure { err ->
                emitMessage(UiMessage.Snackbar("Batch edit failed: ${err.message ?: "error"}"))
            }
        }
    }
}
