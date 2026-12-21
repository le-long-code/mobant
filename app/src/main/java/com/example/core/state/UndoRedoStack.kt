package com.example.core.state

/**
 * Generic bounded undo/redo history stack reusable across text, image, PDF, and tutorial editors.
 * Supports optional edit coalescing via [canCoalesce] within [coalesceWindowMs].
 */
class UndoRedoStack<T>(
    private val maxEntries: Int = 60,
    private val coalesceWindowMs: Long = 0L,
) {
    private val undoStack = ArrayDeque<T>()
    private val redoStack = ArrayDeque<T>()
    private var lastEditTimestampMs: Long = 0L

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()
    val undoSize: Int get() = undoStack.size
    val redoSize: Int get() = redoStack.size

    fun clear() {
        undoStack.clear()
        redoStack.clear()
        lastEditTimestampMs = 0L
    }

    fun record(
        snapshot: T,
        forceBoundary: Boolean = false,
        canCoalesce: Boolean = false,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        val withinWindow = coalesceWindowMs > 0L && (nowMs - lastEditTimestampMs) in 0..coalesceWindowMs
        val shouldCoalesce = !forceBoundary && canCoalesce && withinWindow && undoStack.isNotEmpty()

        if (!shouldCoalesce) {
            undoStack.addLast(snapshot)
            while (undoStack.size > maxEntries) {
                undoStack.removeFirst()
            }
        }
        redoStack.clear()
        lastEditTimestampMs = nowMs
    }

    fun undo(currentSnapshot: T): T? {
        if (undoStack.isEmpty()) return null
        redoStack.addLast(currentSnapshot)
        lastEditTimestampMs = 0L
        return undoStack.removeLast()
    }

    fun redo(currentSnapshot: T): T? {
        if (redoStack.isEmpty()) return null
        undoStack.addLast(currentSnapshot)
        lastEditTimestampMs = 0L
        return redoStack.removeLast()
    }
}
