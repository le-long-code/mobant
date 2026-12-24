package com.example.ui.tutorials

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.example.core.state.UndoRedoStack

internal data class FreeZoneSnapshot(
    val zones: List<NormalizedFocusRect>,
    val selectedIndex: Int,
)

/**
 * Reactive Undo/Redo history controller for per-slide free-zone edits,
 * reusing the shared [UndoRedoStack].
 */
internal class FreeZoneHistory(
    maxEntries: Int = 40,
    coalesceWindowMs: Long = 350L,
) {
    private val stack = UndoRedoStack<FreeZoneSnapshot>(
        maxEntries = maxEntries,
        coalesceWindowMs = coalesceWindowMs,
    )

    var canUndo by mutableStateOf(false)
        private set

    var canRedo by mutableStateOf(false)
        private set

    private fun syncFlags() {
        canUndo = stack.canUndo
        canRedo = stack.canRedo
    }

    fun clear() {
        stack.clear()
        syncFlags()
    }

    fun recordBeforeChange(
        previousZones: List<NormalizedFocusRect>,
        previousSelectedIndex: Int,
        nextZones: List<NormalizedFocusRect>,
        canCoalesce: Boolean = false,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        if (previousZones == nextZones) return
        stack.record(
            snapshot = FreeZoneSnapshot(
                zones = previousZones.toList(),
                selectedIndex = previousSelectedIndex,
            ),
            forceBoundary = !canCoalesce,
            canCoalesce = canCoalesce,
            nowMs = nowMs,
        )
        syncFlags()
    }

    fun undo(
        currentZones: List<NormalizedFocusRect>,
        currentSelectedIndex: Int,
    ): FreeZoneSnapshot? {
        val restored = stack.undo(
            FreeZoneSnapshot(
                zones = currentZones.toList(),
                selectedIndex = currentSelectedIndex,
            ),
        )
        syncFlags()
        return restored
    }

    fun redo(
        currentZones: List<NormalizedFocusRect>,
        currentSelectedIndex: Int,
    ): FreeZoneSnapshot? {
        val restored = stack.redo(
            FreeZoneSnapshot(
                zones = currentZones.toList(),
                selectedIndex = currentSelectedIndex,
            ),
        )
        syncFlags()
        return restored
    }
}

internal data class SnapGuideResult(
    val rect: NormalizedFocusRect,
    val verticalGuideNorm: Float? = null,
    val horizontalGuideNorm: Float? = null,
)

internal object FreeZoneSnapMath {
    const val DEFAULT_THRESHOLD = 0.014f

    fun snapMove(
        candidate: NormalizedFocusRect,
        others: List<NormalizedFocusRect>,
        threshold: Float = DEFAULT_THRESHOLD,
    ): SnapGuideResult {
        val xTargets = buildList {
            add(0f)
            add(0.5f)
            add(1f)
            others.forEach {
                add(it.x)
                add(it.right)
                add(it.x + it.width / 2f)
            }
        }
        val yTargets = buildList {
            add(0f)
            add(0.5f)
            add(1f)
            others.forEach {
                add(it.y)
                add(it.bottom)
                add(it.y + it.height / 2f)
            }
        }

        var snappedX = candidate.x
        var guideX: Float? = null
        var bestDx = threshold
        for (target in xTargets) {
            val dLeft = kotlin.math.abs(candidate.x - target)
            if (dLeft < bestDx) {
                bestDx = dLeft
                snappedX = target
                guideX = target
            }
            val dRight = kotlin.math.abs(candidate.right - target)
            if (dRight < bestDx) {
                bestDx = dRight
                snappedX = target - candidate.width
                guideX = target
            }
            val dCenter = kotlin.math.abs((candidate.x + candidate.width / 2f) - target)
            if (dCenter < bestDx) {
                bestDx = dCenter
                snappedX = target - candidate.width / 2f
                guideX = target
            }
        }

        var snappedY = candidate.y
        var guideY: Float? = null
        var bestDy = threshold
        for (target in yTargets) {
            val dTop = kotlin.math.abs(candidate.y - target)
            if (dTop < bestDy) {
                bestDy = dTop
                snappedY = target
                guideY = target
            }
            val dBottom = kotlin.math.abs(candidate.bottom - target)
            if (dBottom < bestDy) {
                bestDy = dBottom
                snappedY = target - candidate.height
                guideY = target
            }
            val dCenter = kotlin.math.abs((candidate.y + candidate.height / 2f) - target)
            if (dCenter < bestDy) {
                bestDy = dCenter
                snappedY = target - candidate.height / 2f
                guideY = target
            }
        }

        val maxStartX = (1f - candidate.width).coerceAtLeast(0f)
        val maxStartY = (1f - candidate.height).coerceAtLeast(0f)
        val finalRect = candidate.copy(
            x = snappedX.coerceIn(0f, maxStartX),
            y = snappedY.coerceIn(0f, maxStartY),
        )
        return SnapGuideResult(
            rect = finalRect,
            verticalGuideNorm = guideX,
            horizontalGuideNorm = guideY,
        )
    }
}
