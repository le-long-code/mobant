package com.example.ui.tutorials

import com.example.data.local.TutorialStepEntity

enum class SpotlightHandle {
    TOP_LEFT,
    TOP_RIGHT,
    BOTTOM_LEFT,
    BOTTOM_RIGHT,
}

data class NormalizedFocusRect(
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
) {
    val right: Float get() = x + width
    val bottom: Float get() = y + height

    fun clamped(minSize: Float = MIN_SIZE): NormalizedFocusRect {
        val safeMin = minSize.coerceIn(0.04f, 0.5f)
        val clampedW = width.coerceIn(safeMin, 1f)
        val clampedH = height.coerceIn(safeMin, 1f)
        val clampedX = x.coerceIn(0f, 1f - clampedW)
        val clampedY = y.coerceIn(0f, 1f - clampedH)
        return NormalizedFocusRect(
            x = clampedX,
            y = clampedY,
            width = clampedW,
            height = clampedH,
        )
    }

    fun moveBy(dxNormalized: Float, dyNormalized: Float): NormalizedFocusRect {
        return copy(
            x = (x + dxNormalized).coerceIn(0f, 1f - width),
            y = (y + dyNormalized).coerceIn(0f, 1f - height),
        )
    }

    fun resizeHandle(
        handle: SpotlightHandle,
        dxNormalized: Float,
        dyNormalized: Float,
        minSize: Float = MIN_SIZE,
    ): NormalizedFocusRect {
        var left = x
        var top = y
        var rightEdge = x + width
        var bottomEdge = y + height

        when (handle) {
            SpotlightHandle.TOP_LEFT -> {
                left = (left + dxNormalized).coerceIn(0f, rightEdge - minSize)
                top = (top + dyNormalized).coerceIn(0f, bottomEdge - minSize)
            }
            SpotlightHandle.TOP_RIGHT -> {
                rightEdge = (rightEdge + dxNormalized).coerceIn(left + minSize, 1f)
                top = (top + dyNormalized).coerceIn(0f, bottomEdge - minSize)
            }
            SpotlightHandle.BOTTOM_LEFT -> {
                left = (left + dxNormalized).coerceIn(0f, rightEdge - minSize)
                bottomEdge = (bottomEdge + dyNormalized).coerceIn(top + minSize, 1f)
            }
            SpotlightHandle.BOTTOM_RIGHT -> {
                rightEdge = (rightEdge + dxNormalized).coerceIn(left + minSize, 1f)
                bottomEdge = (bottomEdge + dyNormalized).coerceIn(top + minSize, 1f)
            }
        }

        return NormalizedFocusRect(
            x = left,
            y = top,
            width = (rightEdge - left).coerceAtLeast(minSize),
            height = (bottomEdge - top).coerceAtLeast(minSize),
        ).clamped(minSize)
    }

    fun contains(nx: Float, ny: Float, padding: Float = 0.02f): Boolean {
        return nx in (x - padding)..(right + padding) && ny in (y - padding)..(bottom + padding)
    }

    companion object {
        const val MIN_SIZE = 0.08f
        const val DEFAULT_WIDTH = 0.36f
        const val DEFAULT_HEIGHT = 0.24f

        fun fromStep(step: TutorialStepEntity): NormalizedFocusRect? {
            val fx = step.focusX ?: return null
            val fy = step.focusY ?: return null
            val fw = step.focusWidth ?: return null
            val fh = step.focusHeight ?: return null
            if (fw <= 0f || fh <= 0f) return null
            return NormalizedFocusRect(fx, fy, fw, fh).clamped()
        }

        fun fromStepSafeZone(step: TutorialStepEntity): NormalizedFocusRect? {
            val sx = step.safeZoneX ?: return null
            val sy = step.safeZoneY ?: return null
            val sw = step.safeZoneWidth ?: return null
            val sh = step.safeZoneHeight ?: return null
            if (sw <= 0f || sh <= 0f) return null
            return NormalizedFocusRect(sx, sy, sw, sh).clamped()
        }

        fun extraSafeZonesFromStep(step: TutorialStepEntity): List<NormalizedFocusRect> {
            return com.example.capture.TextFreeSafeZoneSolver.decodeExtraZones(step.extraSafeZonesJson)
        }

        fun allSafeZonesFromStep(step: TutorialStepEntity): List<NormalizedFocusRect> {
            val primary = fromStepSafeZone(step) ?: return emptyList()
            return listOf(primary) + extraSafeZonesFromStep(step)
        }

        fun centeredAt(nx: Float, ny: Float): NormalizedFocusRect {
            val w = DEFAULT_WIDTH
            val h = DEFAULT_HEIGHT
            return NormalizedFocusRect(
                x = nx - w / 2f,
                y = ny - h / 2f,
                width = w,
                height = h,
            ).clamped()
        }

        fun defaultCenter(): NormalizedFocusRect = centeredAt(0.5f, 0.5f)
    }
}
