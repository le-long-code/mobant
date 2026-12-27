package com.example.data.repository

import com.example.core.miniapp.ArtifactKind
import com.example.data.export.TutorialPatchBenchmark
import com.example.data.export.TutorialPatchBenchmarkReport
import com.example.data.local.HandoffEventDao
import com.example.data.local.HandoffEventEntity
import com.example.data.local.TutorialDao
import com.example.data.local.TutorialProjectEntity
import com.example.data.local.WorkspaceArtifactDao
import com.example.data.local.WorkspaceArtifactEntity
import com.example.data.storage.WorkspaceStorageEngine
import com.example.core.session.SessionDefaults
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class TutorialBenchmarkDelegate(
    private val tutorialDao: TutorialDao,
    private val artifactDao: WorkspaceArtifactDao,
    private val handoffEventDao: HandoffEventDao,
    private val storageEngine: WorkspaceStorageEngine,
    private val workspaceIdProvider: () -> Long = { SessionDefaults.DEFAULT_WORKSPACE_ID },
    private val ownerUserIdProvider: () -> Long = { SessionDefaults.DEFAULT_USER_ID },
) {
    suspend fun runPatchBenchmark(
        project: TutorialProjectEntity,
        onProgress: (String) -> Unit = {},
    ): TutorialPatchBenchmarkReport =
        withContext(Dispatchers.IO) {
            val steps = tutorialDao.getStepsForProjectSync(project.id)
            TutorialPatchBenchmark.runBenchmark(
                project = project,
                allSteps = steps,
                resolveFile = { rel -> runCatching { storageEngine.resolveFile(rel) }.getOrNull() },
                onProgress = onProgress,
            )
        }

    suspend fun savePatchBenchmarkReport(
        report: TutorialPatchBenchmarkReport,
        format: String,
    ): WorkspaceArtifactEntity =
        withContext(Dispatchers.IO) {
            val normalizedFormat = format.lowercase(Locale.US)
            val isJson = normalizedFormat == "json"
            val ext = if (isJson) "json" else "csv"
            val mime = if (isJson) "application/json" else "text/csv"
            val slug = storageEngine.sanitizeFolderName(
                report.projectTitle.lowercase(Locale.US).replace(' ', '_'),
            ).take(24)
            val suffix = report.generatedAtEpochMs.toString().takeLast(5)
            val fileName = "patch_benchmark_${slug}_$suffix.$ext"
            val content = if (isJson) {
                TutorialPatchBenchmark.toJson(report)
            } else {
                TutorialPatchBenchmark.toCsv(report)
            }
            val file = storageEngine.writeTextFile(
                WorkspaceStorageEngine.FOLDER_TUTORIALS,
                fileName,
                content,
            )
            val winner = report.winningStrategy
            val winnerSummary = winner?.let {
                "winner ${it.strategy.shortLabel} (${String.format(Locale.US, "%.1f%%", it.savingsPercentVsPng)} vs PNG)"
            } ?: "no winner"
            val now = System.currentTimeMillis()
            val entity = WorkspaceArtifactEntity(
                workspaceId = workspaceIdProvider(),
                ownerUserId = ownerUserIdProvider(),
                name = file.name,
                folderName = WorkspaceStorageEngine.FOLDER_TUTORIALS,
                relativePath = storageEngine.relativePathFor(file),
                kind = ArtifactKind.DOCUMENT.name,
                mimeType = mime,
                sizeBytes = file.length(),
                sourceMiniApp = "TUTORIALS",
                metadataSummary = "Patch benchmark ${ext.uppercase(Locale.US)} (${report.totalSteps} steps, $winnerSummary)",
                tags = "tutorial,benchmark,patch,$ext,$slug",
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
            )
            val id = artifactDao.insert(entity)
            handoffEventDao.insert(
                HandoffEventEntity(
                    workspaceId = workspaceIdProvider(),
                    ownerUserId = ownerUserIdProvider(),
                    fromMiniApp = "Tutorials",
                    toMiniApp = "File Manager",
                    actionLabel = "Export Patch Benchmark (${ext.uppercase(Locale.US)})",
                    artifactName = file.name,
                    timestampEpochMs = now,
                ),
            )
            entity.copy(id = id)
        }
}
