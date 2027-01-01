package com.example.capture

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure-Kotlin constants and helpers for per-slide 3D spatial offsets (`dx`, `dy`, `dz`).
 *
 * Kept intentionally separate from [SlideLevel] (0..100 open-surface score) and
 * [SlideOutline] (0..6 H1..H6 tree depth).
 *
 * Coordinate convention (right-handed, intuitive for 3D authoring):
 * - `+dx`: right (`-100..100`)
 * - `+dy`: up (`-100..100`)
 * - `+dz`: closer to the viewer (`-100..100`)
 */
object SlideSpatial {
    const val MIN = -100
    const val MAX = 100
    const val DEFAULT = 0

    // World units relative to one card width (keeps proportions identical across phone/tablet).
    const val WORLD_PER_UNIT_XY = 0.015f
    const val WORLD_PER_UNIT_Z = 0.022f

    fun clamp(value: Int): Int = value.coerceIn(MIN, MAX)

    fun isDefault(dx: Int, dy: Int, dz: Int): Boolean =
        clamp(dx) == DEFAULT && clamp(dy) == DEFAULT && clamp(dz) == DEFAULT

    fun formatCompact(dx: Int, dy: Int, dz: Int): String =
        "dx ${signed(clamp(dx))} · dy ${signed(clamp(dy))} · dz ${signed(clamp(dz))}"

    fun formatTuple(dx: Int, dy: Int, dz: Int): String =
        "(${clamp(dx)}, ${clamp(dy)}, ${clamp(dz)})"

    private fun signed(v: Int): String = if (v > 0) "+$v" else v.toString()
}

enum class SlideSpatialLayoutMode(val label: String) {
    AUTO_SPREAD("Auto"),
    MANUAL("Manual"),
}

enum class Slide3DInteractionMode(val label: String) {
    ORBIT("Orbit"),
    MOVE_CARD("Move"),
}

enum class SlideOverviewViewMode {
    GRID,
    SPACE_3D,
}

data class Vec3f(
    val x: Float = 0f,
    val y: Float = 0f,
    val z: Float = 0f,
) {
    operator fun plus(other: Vec3f): Vec3f = Vec3f(x + other.x, y + other.y, z + other.z)
    operator fun minus(other: Vec3f): Vec3f = Vec3f(x - other.x, y - other.y, z - other.z)
    operator fun times(scalar: Float): Vec3f = Vec3f(x * scalar, y * scalar, z * scalar)
    fun length(): Float = sqrt(x * x + y * y + z * z)
}

data class SlideCamera3D(
    val yawDeg: Float = DEFAULT_YAW_DEG,
    val pitchDeg: Float = DEFAULT_PITCH_DEG,
    val zoom: Float = DEFAULT_ZOOM,
    val targetX: Float = 0f,
    val targetY: Float = 0f,
    val targetZ: Float = 0f,
) {
    fun clamped(): SlideCamera3D = copy(
        yawDeg = yawDeg.coerceIn(MIN_YAW_DEG, MAX_YAW_DEG),
        pitchDeg = pitchDeg.coerceIn(MIN_PITCH_DEG, MAX_PITCH_DEG),
        zoom = zoom.coerceIn(MIN_ZOOM, MAX_ZOOM),
    )

    fun withTarget(pos: Vec3f): SlideCamera3D = copy(
        targetX = pos.x,
        targetY = pos.y,
        targetZ = pos.z,
    )

    fun target(): Vec3f = Vec3f(targetX, targetY, targetZ)

    companion object {
        const val DEFAULT_YAW_DEG = -16f
        const val DEFAULT_PITCH_DEG = 14f
        const val DEFAULT_ZOOM = 1.0f

        const val MIN_YAW_DEG = -78f
        const val MAX_YAW_DEG = 78f
        const val MIN_PITCH_DEG = -46f
        const val MAX_PITCH_DEG = 46f
        const val MIN_ZOOM = 0.42f
        const val MAX_ZOOM = 2.6f

        const val FOCAL_LENGTH_FACTOR = 1.65f
        const val BASE_DISTANCE_FACTOR = 4.6f
        const val NEAR_CLIP_FACTOR = 0.15f

        fun home(): SlideCamera3D = SlideCamera3D(
            yawDeg = DEFAULT_YAW_DEG,
            pitchDeg = DEFAULT_PITCH_DEG,
            zoom = DEFAULT_ZOOM,
            targetX = 0f,
            targetY = 0f,
            targetZ = 0f,
        )

        fun front(): SlideCamera3D = SlideCamera3D(
            yawDeg = 0f,
            pitchDeg = 0f,
            zoom = 1.05f,
            targetX = 0f,
            targetY = 0f,
            targetZ = 0f,
        )

        fun topDown(): SlideCamera3D = SlideCamera3D(
            yawDeg = 0f,
            pitchDeg = 42f,
            zoom = 0.85f,
            targetX = 0f,
            targetY = 0f,
            targetZ = 0f,
        )
    }
}

data class SlideSpatialItem(
    val id: Long,
    val uid: String,
    val index: Int,
    val title: String,
    val outlineLevel: Int = 0,
    val isDivider: Boolean = false,
    val dx: Int = 0,
    val dy: Int = 0,
    val dz: Int = 0,
    val isMatched: Boolean = true,
)

data class ProjectedPoint2D(
    val x: Float,
    val y: Float,
    val viewZ: Float,
    val scale: Float,
)

data class ProjectedSegment2D(
    val startX: Float,
    val startY: Float,
    val endX: Float,
    val endY: Float,
    val avgDepth: Float,
    val alpha: Float,
    val isAccent: Boolean = false,
)

data class ProjectedSlideCard(
    val item: SlideSpatialItem,
    val baseWorldPos: Vec3f,
    val worldPos: Vec3f,
    val viewPos: Vec3f,
    val screenX: Float,
    val screenY: Float,
    val perspectiveScale: Float,
    val fogAlpha: Float,
    val tiltXDeg: Float,
    val tiltYDeg: Float,
    val laneIndex: Int,
    val isRootInLane: Boolean,
)

data class SlideSpatialScene(
    val cardsBackToFront: List<ProjectedSlideCard>,
    val spineSegments: List<ProjectedSegment2D>,
    val floorGridSegments: List<ProjectedSegment2D>,
    val selectedAxesSegments: List<ProjectedSegment2D>,
    val worldPositionsById: Map<Long, Vec3f>,
    val floorY: Float,
    val cameraDistance: Float,
    val focalLengthPx: Float,
)

data class Slide3DUndoEntry(
    val stepId: Long,
    val prevDx: Int,
    val prevDy: Int,
    val prevDz: Int,
)

object SlideSpatialMath {

    private const val FLAT_COLUMNS_PER_LANE = 4
    private const val LANE_STEP_Z_FACTOR = 1.45f
    private const val LANE_STEP_Y_FACTOR = 0.34f
    private const val COL_STEP_X_FACTOR = 1.24f
    private const val HEADING_LIFT_Y_FACTOR = 0.16f

    /**
     * Converts integer `(dx, dy, dz)` offsets clamped to `-100..100` into world-space delta.
     */
    fun offsetToWorldDelta(
        dx: Int,
        dy: Int,
        dz: Int,
        cardWidth: Float,
    ): Vec3f {
        val safeWidth = cardWidth.coerceAtLeast(1f)
        return Vec3f(
            x = SlideSpatial.clamp(dx) * SlideSpatial.WORLD_PER_UNIT_XY * safeWidth,
            y = SlideSpatial.clamp(dy) * SlideSpatial.WORLD_PER_UNIT_XY * safeWidth,
            z = SlideSpatial.clamp(dz) * SlideSpatial.WORLD_PER_UNIT_Z * safeWidth,
        )
    }

    /**
     * Computes base world position and final position (base + author dx/dy/dz offset) for every slide.
     * In [SlideSpatialLayoutMode.AUTO_SPREAD], outline headings start new depth lanes and the deck
     * centroid is centered around `(0, 0, 0)` so the home camera frames the entire deck cleanly.
     */
    fun layoutItems(
        items: List<SlideSpatialItem>,
        mode: SlideSpatialLayoutMode,
        cardWidth: Float,
        cardHeight: Float,
    ): List<LayoutEntry> {
        if (items.isEmpty()) return emptyList()
        val safeW = cardWidth.coerceAtLeast(1f)
        val safeH = cardHeight.coerceAtLeast(1f)

        if (mode == SlideSpatialLayoutMode.MANUAL) {
            return items.map { item ->
                val delta = offsetToWorldDelta(item.dx, item.dy, item.dz, safeW)
                LayoutEntry(
                    item = item,
                    baseWorldPos = Vec3f(0f, 0f, 0f),
                    worldPos = delta,
                    laneIndex = 0,
                    isRootInLane = item.index == 0,
                )
            }
        }

        // Group into lanes: new lane on every heading (H1..H6) or divider; otherwise wrap every 4 slides.
        val hasHeadings = items.any { SlideOutline.isHeading(it.outlineLevel) || it.isDivider }
        val lanes = mutableListOf<MutableList<SlideSpatialItem>>()
        items.forEach { item ->
            val startsNewLane = when {
                lanes.isEmpty() -> true
                hasHeadings && (SlideOutline.isHeading(item.outlineLevel) || item.isDivider) -> true
                !hasHeadings && lanes.last().size >= FLAT_COLUMNS_PER_LANE -> true
                lanes.last().size >= 6 -> true
                else -> false
            }
            if (startsNewLane) {
                lanes.add(mutableListOf(item))
            } else {
                lanes.last().add(item)
            }
        }

        val laneCount = lanes.size
        val centerLane = (laneCount - 1) * 0.5f
        val raw = mutableListOf<LayoutEntry>()

        lanes.forEachIndexed { laneIdx, laneItems ->
            val cols = laneItems.size
            val centerCol = (cols - 1) * 0.5f
            val baseZ = (centerLane - laneIdx) * LANE_STEP_Z_FACTOR * safeW
            val baseY = (laneIdx - centerLane) * LANE_STEP_Y_FACTOR * safeH

            laneItems.forEachIndexed { colIdx, item ->
                val baseX = (colIdx - centerCol) * COL_STEP_X_FACTOR * safeW
                val headingLift = if (SlideOutline.isHeading(item.outlineLevel) || item.isDivider) {
                    HEADING_LIFT_Y_FACTOR * safeH
                } else {
                    0f
                }
                val basePos = Vec3f(baseX, baseY + headingLift, baseZ)
                val offset = offsetToWorldDelta(item.dx, item.dy, item.dz, safeW)
                raw.add(
                    LayoutEntry(
                        item = item,
                        baseWorldPos = basePos,
                        worldPos = basePos + offset,
                        laneIndex = laneIdx,
                        isRootInLane = colIdx == 0,
                    ),
                )
            }
        }

        return raw
    }

    /**
     * Transforms a world-space point into camera view space where `+viewZ` points forward away from camera.
     */
    fun worldToView(
        world: Vec3f,
        camera: SlideCamera3D,
        cameraDistance: Float,
    ): Vec3f {
        val rel = world - camera.target()
        val yawRad = camera.yawDeg * (PI / 180.0)
        val pitchRad = camera.pitchDeg * (PI / 180.0)
        val cy = cos(yawRad).toFloat()
        val sy = sin(yawRad).toFloat()
        val cp = cos(pitchRad).toFloat()
        val sp = sin(pitchRad).toFloat()

        // Rotate around Y (yaw)
        val x1 = rel.x * cy + rel.z * sy
        val z1 = -rel.x * sy + rel.z * cy

        // Rotate around X (pitch): positive pitch orbits upward looking slightly down
        val y2 = rel.y * cp - z1 * sp
        val z2 = rel.y * sp + z1 * cp

        // Distance from camera looking along -Z toward origin => viewZ = cameraDistance - z2
        val viewZ = cameraDistance - z2
        return Vec3f(x1, y2, viewZ)
    }

    /**
     * Projects a single world point into 2D viewport coordinates. Returns `null` if behind near clip.
     */
    fun projectWorldPoint(
        world: Vec3f,
        camera: SlideCamera3D,
        cameraDistance: Float,
        focalLengthPx: Float,
        viewportWidth: Float,
        viewportHeight: Float,
        nearClip: Float,
    ): ProjectedPoint2D? {
        val view = worldToView(world, camera, cameraDistance)
        if (view.z <= nearClip) return null
        val scale = focalLengthPx / view.z
        return ProjectedPoint2D(
            x = viewportWidth * 0.5f + view.x * scale,
            y = viewportHeight * 0.5f - view.y * scale,
            viewZ = view.z,
            scale = scale,
        )
    }

    /**
     * Projects the full scene: back-to-front sorted cards, chapter spine connectors,
     * floor drafting grid, and optional axis gizmo for the selected card in Move mode.
     */
    fun projectScene(
        items: List<SlideSpatialItem>,
        layoutMode: SlideSpatialLayoutMode,
        camera: SlideCamera3D,
        viewportWidth: Float,
        viewportHeight: Float,
        cardWidth: Float,
        cardHeight: Float,
        selectedStepId: Long? = null,
        showSelectedAxes: Boolean = false,
    ): SlideSpatialScene {
        val safeCamera = camera.clamped()
        val safeW = viewportWidth.coerceAtLeast(1f)
        val safeH = viewportHeight.coerceAtLeast(1f)
        val baseRef = maxOf(cardWidth * 2.2f, minOf(safeW, safeH)).coerceAtLeast(120f)
        val cameraDistance = (baseRef * SlideCamera3D.BASE_DISTANCE_FACTOR / safeCamera.zoom)
            .coerceAtLeast(cardWidth * 0.9f)
        val focalLengthPx = (baseRef * SlideCamera3D.FOCAL_LENGTH_FACTOR).coerceAtLeast(240f)
        val nearClip = (cardWidth * SlideCamera3D.NEAR_CLIP_FACTOR).coerceAtLeast(12f)

        val laidOut = layoutItems(items, layoutMode, cardWidth, cardHeight)
        val worldPositions = laidOut.associate { it.item.id to it.worldPos }

        val minY = laidOut.minOfOrNull { it.worldPos.y } ?: 0f
        val floorY = minY - cardHeight * 0.92f

        val projectedCards = laidOut.mapNotNull { entry ->
            val view = worldToView(entry.worldPos, safeCamera, cameraDistance)
            if (view.z <= nearClip) return@mapNotNull null
            val scale = focalLengthPx / view.z
            val screenX = safeW * 0.5f + view.x * scale
            val screenY = safeH * 0.5f - view.y * scale

            val depthRange = (cardWidth * 6.5f).coerceAtLeast(1f)
            val normDist = ((view.z - cameraDistance * 0.72f) / depthRange).coerceIn(0f, 1f)
            val baseFog = 1f - normDist * 0.60f
            val matchAlpha = if (entry.item.isMatched) 1f else 0.24f

            ProjectedSlideCard(
                item = entry.item,
                baseWorldPos = entry.baseWorldPos,
                worldPos = entry.worldPos,
                viewPos = view,
                screenX = screenX,
                screenY = screenY,
                perspectiveScale = scale.coerceIn(0.14f, 3.2f),
                fogAlpha = (baseFog * matchAlpha).coerceIn(0.16f, 1f),
                tiltXDeg = (-safeCamera.pitchDeg * 0.35f).coerceIn(-18f, 18f),
                tiltYDeg = (safeCamera.yawDeg * 0.35f).coerceIn(-24f, 24f),
                laneIndex = entry.laneIndex,
                isRootInLane = entry.isRootInLane,
            )
        }.sortedWith(compareByDescending<ProjectedSlideCard> { it.viewPos.z }.thenBy { it.item.index })

        // Chapter / sequence spine connectors between consecutive slides
        val spineSegments = buildList {
            for (i in 0 until laidOut.lastIndex) {
                val a = laidOut[i]
                val b = laidOut[i + 1]
                val pa = projectWorldPoint(a.worldPos, safeCamera, cameraDistance, focalLengthPx, safeW, safeH, nearClip)
                val pb = projectWorldPoint(b.worldPos, safeCamera, cameraDistance, focalLengthPx, safeW, safeH, nearClip)
                if (pa != null && pb != null) {
                    val isLaneJump = a.laneIndex != b.laneIndex
                    val bothMatched = a.item.isMatched && b.item.isMatched
                    add(
                        ProjectedSegment2D(
                            startX = pa.x,
                            startY = pa.y,
                            endX = pb.x,
                            endY = pb.y,
                            avgDepth = (pa.viewZ + pb.viewZ) * 0.5f,
                            alpha = when {
                                !bothMatched -> 0.10f
                                isLaneJump -> 0.52f
                                else -> 0.30f
                            },
                            isAccent = isLaneJump,
                        ),
                    )
                }
            }
        }

        // Architectural floor drafting grid
        val gridSegments = buildFloorGridSegments(
            camera = safeCamera,
            cameraDistance = cameraDistance,
            focalLengthPx = focalLengthPx,
            viewportWidth = safeW,
            viewportHeight = safeH,
            nearClip = nearClip,
            cardWidth = cardWidth,
            floorY = floorY,
        )

        // Optional X/Y/Z axis gizmo centered on selected card while moving
        val axisSegments = if (showSelectedAxes && selectedStepId != null) {
            val origin = worldPositions[selectedStepId]
            if (origin != null) {
                buildAxisSegments(
                    origin = origin,
                    axisLength = cardWidth * 0.85f,
                    camera = safeCamera,
                    cameraDistance = cameraDistance,
                    focalLengthPx = focalLengthPx,
                    viewportWidth = safeW,
                    viewportHeight = safeH,
                    nearClip = nearClip,
                )
            } else {
                emptyList()
            }
        } else {
            emptyList()
        }

        return SlideSpatialScene(
            cardsBackToFront = projectedCards,
            spineSegments = spineSegments,
            floorGridSegments = gridSegments,
            selectedAxesSegments = axisSegments,
            worldPositionsById = worldPositions,
            floorY = floorY,
            cameraDistance = cameraDistance,
            focalLengthPx = focalLengthPx,
        )
    }

    /**
     * Inverse-projects a 2D screen drag `(dragXPx, dragYPx)` into fractional `(ddx, ddy, ddz)`
     * spatial-unit deltas aligned with the user's current camera orientation.
     */
    fun screenDragToSpatialDelta(
        dragXPx: Float,
        dragYPx: Float,
        camera: SlideCamera3D,
        cardWidth: Float,
        cardViewZ: Float,
        focalLengthPx: Float,
    ): Vec3f {
        val safeFocal = focalLengthPx.coerceAtLeast(1f)
        val safeWidth = cardWidth.coerceAtLeast(1f)
        val scale = (safeFocal / cardViewZ.coerceAtLeast(12f)).coerceAtLeast(0.05f)

        // Screen X right, Screen Y down => view Y is negated
        val dViewX = dragXPx / scale
        val dViewY = -dragYPx / scale
        val dViewZ = 0f

        val yawRad = camera.yawDeg * (PI / 180.0)
        val pitchRad = camera.pitchDeg * (PI / 180.0)
        val cy = cos(yawRad).toFloat()
        val sy = sin(yawRad).toFloat()
        val cp = cos(pitchRad).toFloat()
        val sp = sin(pitchRad).toFloat()

        // Inverse pitch around X (transpose)
        val y1 = dViewY * cp + dViewZ * sp
        val z1 = -dViewY * sp + dViewZ * cp

        // Inverse yaw around Y (transpose)
        val dWorldX = dViewX * cy - z1 * sy
        val dWorldZ = dViewX * sy + z1 * cy

        return Vec3f(
            x = dWorldX / (SlideSpatial.WORLD_PER_UNIT_XY * safeWidth),
            y = y1 / (SlideSpatial.WORLD_PER_UNIT_XY * safeWidth),
            z = dWorldZ / (SlideSpatial.WORLD_PER_UNIT_Z * safeWidth),
        )
    }

    /**
     * Computes a camera distance factor that nicely wraps the current scene extents.
     */
    fun computeHomeZoom(
        itemCount: Int,
        layoutMode: SlideSpatialLayoutMode,
    ): Float {
        if (layoutMode == SlideSpatialLayoutMode.MANUAL || itemCount <= 1) return 1.0f
        return when {
            itemCount <= 4 -> 1.15f
            itemCount <= 8 -> 0.96f
            itemCount <= 16 -> 0.80f
            else -> 0.66f
        }
    }

    private fun buildFloorGridSegments(
        camera: SlideCamera3D,
        cameraDistance: Float,
        focalLengthPx: Float,
        viewportWidth: Float,
        viewportHeight: Float,
        nearClip: Float,
        cardWidth: Float,
        floorY: Float,
    ): List<ProjectedSegment2D> {
        val spacing = (cardWidth * 1.25f).coerceAtLeast(60f)
        val halfLines = 4
        val extent = spacing * halfLines
        val out = mutableListOf<ProjectedSegment2D>()

        for (i in -halfLines..halfLines) {
            val offset = i * spacing
            val isCenterLine = i == 0
            val alpha = if (isCenterLine) 0.28f else 0.14f

            val p1 = projectWorldPoint(Vec3f(offset, floorY, -extent), camera, cameraDistance, focalLengthPx, viewportWidth, viewportHeight, nearClip)
            val p2 = projectWorldPoint(Vec3f(offset, floorY, extent), camera, cameraDistance, focalLengthPx, viewportWidth, viewportHeight, nearClip)
            if (p1 != null && p2 != null) {
                out.add(ProjectedSegment2D(p1.x, p1.y, p2.x, p2.y, (p1.viewZ + p2.viewZ) * 0.5f, alpha, isCenterLine))
            }

            val q1 = projectWorldPoint(Vec3f(-extent, floorY, offset), camera, cameraDistance, focalLengthPx, viewportWidth, viewportHeight, nearClip)
            val q2 = projectWorldPoint(Vec3f(extent, floorY, offset), camera, cameraDistance, focalLengthPx, viewportWidth, viewportHeight, nearClip)
            if (q1 != null && q2 != null) {
                out.add(ProjectedSegment2D(q1.x, q1.y, q2.x, q2.y, (q1.viewZ + q2.viewZ) * 0.5f, alpha, isCenterLine))
            }
        }
        return out
    }

    private fun buildAxisSegments(
        origin: Vec3f,
        axisLength: Float,
        camera: SlideCamera3D,
        cameraDistance: Float,
        focalLengthPx: Float,
        viewportWidth: Float,
        viewportHeight: Float,
        nearClip: Float,
    ): List<ProjectedSegment2D> {
        val pOrigin = projectWorldPoint(origin, camera, cameraDistance, focalLengthPx, viewportWidth, viewportHeight, nearClip)
            ?: return emptyList()
        val axes = listOf(
            Vec3f(axisLength, 0f, 0f), // X
            Vec3f(0f, axisLength, 0f), // Y
            Vec3f(0f, 0f, axisLength), // Z
        )
        return axes.mapNotNull { delta ->
            val end = projectWorldPoint(origin + delta, camera, cameraDistance, focalLengthPx, viewportWidth, viewportHeight, nearClip)
                ?: return@mapNotNull null
            ProjectedSegment2D(
                startX = pOrigin.x,
                startY = pOrigin.y,
                endX = end.x,
                endY = end.y,
                avgDepth = (pOrigin.viewZ + end.viewZ) * 0.5f,
                alpha = if (abs(delta.x) > 0f) 1f else if (abs(delta.y) > 0f) 0.9f else 0.8f,
                isAccent = true,
            )
        }
    }

    data class LayoutEntry(
        val item: SlideSpatialItem,
        val baseWorldPos: Vec3f,
        val worldPos: Vec3f,
        val laneIndex: Int,
        val isRootInLane: Boolean,
    )
}
