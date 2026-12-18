package com.example.capture

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.example.data.local.TutorialStepEntity
import com.example.ui.tutorials.NormalizedFocusRect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max

enum class TriageFlagReason(val label: String, val shortBadge: String) {
    BLANK("Blank or loading screen", "BLANK"),
    DUPLICATE("Near-duplicate of previous slide", "DUP"),
    REVISIT("Revisited earlier screen", "REVISIT"),
    BURST_INTERMEDIATE("Intermediate burst frame", "BURST"),
}

data class StepTriageItem(
    val stepId: Long,
    val orderIndex: Int,
    val stepTitle: String,
    val isCurrentlyIncluded: Boolean,
    val flagReason: TriageFlagReason? = null,
    val referenceOrderIndex: Int? = null,
    val hammingDistance: Int? = null,
    val suggestedFocusRect: NormalizedFocusRect? = null,
    val hasManualFocusRect: Boolean = false,
)

data class TutorialTriageReport(
    val items: List<StepTriageItem>,
    val duplicateCount: Int,
    val revisitCount: Int,
    val blankCount: Int,
    val burstCount: Int,
    val autoFocusCandidateCount: Int,
) {
    val flaggedItems: List<StepTriageItem>
        get() = items.filter { it.flagReason != null }

    val focusCandidates: List<StepTriageItem>
        get() = items.filter { !it.hasManualFocusRect && it.suggestedFocusRect != null }
}

object TutorialSlideTriage {

    private const val ANALYSIS_MAX_EDGE = 256
    private const val BURST_TIME_WINDOW_MS = 2_500L
    private const val BURST_DHASH_MAX_DISTANCE = 10

    suspend fun analyzeSteps(
        steps: List<TutorialStepEntity>,
        resolveFile: (String) -> File,
        ignoreSystemBars: Boolean = true,
        onProgress: ((completed: Int, total: Int) -> Unit)? = null,
    ): TutorialTriageReport = withContext(Dispatchers.Default) {
        val sorted = steps.sortedBy { it.orderIndex }
        val total = sorted.size
        val signatures = ArrayList<PerceptualSignature?>(total)
        val timestamps = ArrayList<Long>(total)
        val acceptedOrderIndices = mutableListOf<Pair<Int, PerceptualSignature>>()

        var duplicateCount = 0
        var revisitCount = 0
        var blankCount = 0
        var burstCount = 0
        var focusCount = 0

        val draftItems = ArrayList<StepTriageItem>(total)

        for ((idx, step) in sorted.withIndex()) {
            onProgress?.invoke(idx, total)
            val file = resolveFile(step.imageRelativePath)
            val bitmap = decodeSampledBitmap(file, ANALYSIS_MAX_EDGE)
            val sig = if (bitmap != null) {
                try {
                    PerceptualFrameHasher.computeSignature(bitmap, ignoreSystemBars = ignoreSystemBars)
                } finally {
                    if (!bitmap.isRecycled) bitmap.recycle()
                }
            } else {
                null
            }
            signatures.add(sig)
            timestamps.add(step.createdAtEpochMs)

            var flagReason: TriageFlagReason? = null
            var refOrderIdx: Int? = null
            var hamming: Int? = null
            var suggestedFocus: NormalizedFocusRect? = null

            val hasManualFocus = NormalizedFocusRect.fromStep(step) != null

            if (sig != null) {
                if (PerceptualFrameHasher.isBlankOrSolidFrame(sig)) {
                    flagReason = TriageFlagReason.BLANK
                    blankCount++
                } else {
                    val prevEntry = acceptedOrderIndices.lastOrNull()
                    if (prevEntry != null) {
                        val prevCmp = PerceptualFrameHasher.compare(prevEntry.second, sig)
                        if (!prevCmp.hasChanged) {
                            flagReason = TriageFlagReason.DUPLICATE
                            refOrderIdx = prevEntry.first
                            hamming = prevCmp.hammingDistance
                            duplicateCount++
                        } else {
                            // Check older accepted slides for A -> B -> A revisits.
                            val olderMatch = acceptedOrderIndices
                                .dropLast(1)
                                .asReversed()
                                .firstOrNull { (_, olderSig) ->
                                    !PerceptualFrameHasher.compare(olderSig, sig).hasChanged
                                }
                            if (olderMatch != null) {
                                val revisitCmp = PerceptualFrameHasher.compare(olderMatch.second, sig)
                                flagReason = TriageFlagReason.REVISIT
                                refOrderIdx = olderMatch.first
                                hamming = revisitCmp.hammingDistance
                                revisitCount++
                            }
                        }

                        if (flagReason == null && !hasManualFocus) {
                            val changed = PerceptualFrameHasher.computeChangedRegion(prevEntry.second, sig)
                            if (changed != null) {
                                suggestedFocus = NormalizedFocusRect(
                                    x = changed.x,
                                    y = changed.y,
                                    width = changed.width,
                                    height = changed.height,
                                )
                                focusCount++
                            }
                        }
                    }

                    if (flagReason == null) {
                        acceptedOrderIndices.add(step.orderIndex to sig)
                    }
                }
            }

            draftItems.add(
                StepTriageItem(
                    stepId = step.id,
                    orderIndex = step.orderIndex,
                    stepTitle = step.stepTitle,
                    isCurrentlyIncluded = step.isIncluded,
                    flagReason = flagReason,
                    referenceOrderIndex = refOrderIdx,
                    hammingDistance = hamming,
                    suggestedFocusRect = suggestedFocus,
                    hasManualFocusRect = hasManualFocus,
                ),
            )
        }

        // Second pass: mark intermediate frames inside rapid similar bursts so users keep the final settled frame.
        val finalized = draftItems.toMutableList()
        for (i in 0 until total - 1) {
            val currentItem = finalized[i]
            val nextItem = finalized[i + 1]
            if (currentItem.flagReason != null || nextItem.flagReason != null) continue
            val currentSig = signatures[i] ?: continue
            val nextSig = signatures[i + 1] ?: continue
            val dt = timestamps[i + 1] - timestamps[i]
            if (dt in 0L..BURST_TIME_WINDOW_MS) {
                val cmp = PerceptualFrameHasher.compare(currentSig, nextSig)
                if (cmp.hammingDistance <= BURST_DHASH_MAX_DISTANCE && cmp.changedCellRatio < 0.20) {
                    finalized[i] = currentItem.copy(
                        flagReason = TriageFlagReason.BURST_INTERMEDIATE,
                        referenceOrderIndex = nextItem.orderIndex,
                        hammingDistance = cmp.hammingDistance,
                    )
                    burstCount++
                }
            }
        }

        onProgress?.invoke(total, total)
        TutorialTriageReport(
            items = finalized,
            duplicateCount = duplicateCount,
            revisitCount = revisitCount,
            blankCount = blankCount,
            burstCount = burstCount,
            autoFocusCandidateCount = focusCount,
        )
    }

    suspend fun computeAutoFocusRect(
        previousFile: File,
        currentFile: File,
        ignoreSystemBars: Boolean = true,
    ): NormalizedFocusRect? = withContext(Dispatchers.Default) {
        val prevBmp = decodeSampledBitmap(previousFile, 512) ?: return@withContext null
        val currBmp = decodeSampledBitmap(currentFile, 512) ?: run {
            if (!prevBmp.isRecycled) prevBmp.recycle()
            return@withContext null
        }
        try {
            val prevSig = PerceptualFrameHasher.computeSignature(prevBmp, ignoreSystemBars = ignoreSystemBars)
            val currSig = PerceptualFrameHasher.computeSignature(currBmp, ignoreSystemBars = ignoreSystemBars)
            val region = PerceptualFrameHasher.computeChangedRegion(prevSig, currSig)
            region?.let {
                NormalizedFocusRect(x = it.x, y = it.y, width = it.width, height = it.height)
            }
        } finally {
            if (!prevBmp.isRecycled) prevBmp.recycle()
            if (!currBmp.isRecycled) currBmp.recycle()
        }
    }

    internal fun decodeSampledBitmap(file: File, maxEdge: Int): Bitmap? {
        if (!file.exists()) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var inSampleSize = 1
        val largest = max(bounds.outWidth, bounds.outHeight)
        while (largest / inSampleSize > maxEdge * 2) {
            inSampleSize *= 2
        }

        val opts = BitmapFactory.Options().apply {
            this.inSampleSize = inSampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return runCatching { BitmapFactory.decodeFile(file.absolutePath, opts) }.getOrNull()
    }
}
