package com.example.capture

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Pure-Kotlin morphological cleanup, pixel-level mask filtering, and contour tracing
 * helpers for [SubjectCutoutMath]. Zero Android framework dependencies for fast JVM tests.
 */
internal object SubjectCutoutGeometry {

    private const val MAX_CONTOUR_POINTS = 64

    /**
     * Removes tiny disconnected 4-connected foreground islands smaller than [minIslandPixels]
     * and fills small enclosed background holes (up to [maxHolePixels]) inside the mask.
     */
    fun despeckleAndFillHoles(
        fg: BooleanArray,
        width: Int,
        height: Int,
        minIslandPixels: Int,
        maxHolePixels: Int,
    ) {
        if (width <= 0 || height <= 0 || fg.size < width * height) return
        val total = width * height
        if (minIslandPixels > 1) {
            removeSmallComponents(
                mask = fg,
                targetValue = true,
                width = width,
                height = height,
                maxComponentSize = minIslandPixels - 1,
                onlyInterior = false,
                total = total,
            )
        }
        if (maxHolePixels > 0) {
            removeSmallComponents(
                mask = fg,
                targetValue = false,
                width = width,
                height = height,
                maxComponentSize = maxHolePixels,
                onlyInterior = true,
                total = total,
            )
        }
    }

    private fun removeSmallComponents(
        mask: BooleanArray,
        targetValue: Boolean,
        width: Int,
        height: Int,
        maxComponentSize: Int,
        onlyInterior: Boolean,
        total: Int,
    ) {
        val visited = BooleanArray(total)
        val queue = IntArray(total)
        val component = mutableListOf<Int>()

        for (start in 0 until total) {
            if (visited[start] || mask[start] != targetValue) continue
            var head = 0
            var tail = 0
            queue[tail++] = start
            visited[start] = true
            var touchesBorder = false
            component.clear()

            while (head < tail) {
                val idx = queue[head++]
                component.add(idx)
                val x = idx % width
                val y = idx / width
                if (x == 0 || x == width - 1 || y == 0 || y == height - 1) {
                    touchesBorder = true
                }
                if (x > 0) {
                    val n = idx - 1
                    if (!visited[n] && mask[n] == targetValue) {
                        visited[n] = true
                        queue[tail++] = n
                    }
                }
                if (x + 1 < width) {
                    val n = idx + 1
                    if (!visited[n] && mask[n] == targetValue) {
                        visited[n] = true
                        queue[tail++] = n
                    }
                }
                if (y > 0) {
                    val n = idx - width
                    if (!visited[n] && mask[n] == targetValue) {
                        visited[n] = true
                        queue[tail++] = n
                    }
                }
                if (y + 1 < height) {
                    val n = idx + width
                    if (!visited[n] && mask[n] == targetValue) {
                        visited[n] = true
                        queue[tail++] = n
                    }
                }
            }

            if (component.size <= maxComponentSize && (!onlyInterior || !touchesBorder)) {
                val flipped = !targetValue
                for (idx in component) {
                    mask[idx] = flipped
                }
            }
        }
    }

    /**
     * Erodes a boolean foreground mask by [iterations] pixels using 4-connected neighborhood
     * to choke/strip thin background color halos along the silhouette boundary.
     */
    fun erodeMask(fg: BooleanArray, width: Int, height: Int, iterations: Int): BooleanArray {
        val steps = iterations.coerceIn(0, 4)
        if (steps == 0) return fg
        var src = fg
        var dst = BooleanArray(width * height)
        repeat(steps) {
            for (y in 0 until height) {
                val row = y * width
                for (x in 0 until width) {
                    val idx = row + x
                    if (!src[idx]) {
                        dst[idx] = false
                        continue
                    }
                    val up = y > 0 && src[idx - width]
                    val down = y + 1 < height && src[idx + width]
                    val left = x > 0 && src[idx - 1]
                    val right = x + 1 < width && src[idx + 1]
                    dst[idx] = up && down && left && right
                }
            }
            val tmp = src
            src = dst
            dst = tmp
        }
        return src
    }

    /**
     * Counts foreground pixels strictly inside at least one OCR word rectangle (never double-counts
     * overlapping OCR rectangles, and ignores empty bounding-box corners on concave subjects).
     */
    fun computeOcrPixelOverlapFraction(
        fg: BooleanArray,
        maskWidth: Int,
        maskHeight: Int,
        startX: Int,
        startY: Int,
        sourceWidth: Int,
        sourceHeight: Int,
        foregroundPixelCount: Int,
        ocrWordRects: List<NormalizedRect>,
    ): Float {
        if (foregroundPixelCount <= 0 || ocrWordRects.isEmpty() || sourceWidth <= 0 || sourceHeight <= 0) {
            return 0f
        }
        // Convert OCR rects into local mask pixel ranges once and clip to mask bounds.
        val localRects = ArrayList<IntArray>(ocrWordRects.size)
        for (rect in ocrWordRects) {
            val l = (rect.left * sourceWidth).toInt() - startX
            val t = (rect.top * sourceHeight).toInt() - startY
            val r = ceil(rect.right * sourceWidth).toInt() - startX
            val b = ceil(rect.bottom * sourceHeight).toInt() - startY
            val cl = max(0, l)
            val ct = max(0, t)
            val cr = min(maskWidth, r)
            val cb = min(maskHeight, b)
            if (cr > cl && cb > ct) {
                localRects.add(intArrayOf(cl, ct, cr, cb))
            }
        }
        if (localRects.isEmpty()) return 0f

        var overlappedFg = 0
        for (y in 0 until maskHeight) {
            val row = y * maskWidth
            for (x in 0 until maskWidth) {
                if (!fg[row + x]) continue
                for (i in 0 until localRects.size) {
                    val rr = localRects[i]
                    if (x >= rr[0] && x < rr[2] && y >= rr[1] && y < rr[3]) {
                        overlappedFg++
                        break
                    }
                }
            }
        }
        return (overlappedFg.toFloat() / foregroundPixelCount.toFloat()).coerceIn(0f, 1f)
    }

    /**
     * Traces the outer silhouette boundary of [alphaBytes] via a downsampled binary grid +
     * Moore-neighbor contour tracing, then simplifies it with Douglas-Peucker so concave shapes
     * (arms, necks, L-shapes, cutouts between limbs) remain accurate at a compact point count.
     */
    fun extractSilhouetteContour(
        alphaBytes: ByteArray,
        cropWidth: Int,
        cropHeight: Int,
        offsetLeft: Int,
        offsetTop: Int,
        sourceWidth: Int,
        sourceHeight: Int,
        maxPoints: Int = MAX_CONTOUR_POINTS,
    ): List<CutoutPoint> {
        if (cropWidth <= 0 || cropHeight <= 0 || sourceWidth <= 0 || sourceHeight <= 0) {
            return emptyList()
        }
        val targetGridMax = 56
        val longest = max(cropWidth, cropHeight)
        val stride = max(1, ceil(longest.toFloat() / targetGridMax.toFloat()).toInt())
        val gw = max(1, ceil(cropWidth.toFloat() / stride.toFloat()).toInt())
        val gh = max(1, ceil(cropHeight.toFloat() / stride.toFloat()).toInt())

        // Build padded binary grid (1-cell zero border simplifies neighbor checks).
        val pw = gw + 2
        val ph = gh + 2
        val grid = BooleanArray(pw * ph)
        var startIdx = -1
        for (gy in 0 until gh) {
            val y0 = gy * stride
            val y1 = min(cropHeight, y0 + stride)
            for (gx in 0 until gw) {
                val x0 = gx * stride
                val x1 = min(cropWidth, x0 + stride)
                var hasFg = false
                outer@ for (y in y0 until y1) {
                    val base = y * cropWidth
                    for (x in x0 until x1) {
                        if ((alphaBytes[base + x].toInt() and 0xFF) > 0) {
                            hasFg = true
                            break@outer
                        }
                    }
                }
                if (hasFg) {
                    val pIdx = (gy + 1) * pw + (gx + 1)
                    grid[pIdx] = true
                    if (startIdx == -1) startIdx = pIdx
                }
            }
        }
        if (startIdx == -1) return emptyList()

        val rawPoints = traceMooreContour(grid, pw, ph, startIdx)
        if (rawPoints.size < 3) {
            return extractFallbackBandHull(
                alphaBytes = alphaBytes,
                cropWidth = cropWidth,
                cropHeight = cropHeight,
                offsetLeft = offsetLeft,
                offsetTop = offsetTop,
                sourceWidth = sourceWidth,
                sourceHeight = sourceHeight,
                maxRows = 14,
            )
        }

        val normalized = rawPoints.map { (pgx, pgy) ->
            val cx = ((pgx - 1) * stride + stride * 0.5f).coerceIn(0f, cropWidth.toFloat())
            val cy = ((pgy - 1) * stride + stride * 0.5f).coerceIn(0f, cropHeight.toFloat())
            CutoutPoint(
                x = ((offsetLeft + cx) / sourceWidth.toFloat()).coerceIn(0f, 1f),
                y = ((offsetTop + cy) / sourceHeight.toFloat()).coerceIn(0f, 1f),
            )
        }

        var epsilon = 0.004f
        var simplified = douglasPeuckerClosed(normalized, epsilon)
        while (simplified.size > maxPoints && epsilon < 0.08f) {
            epsilon *= 1.35f
            simplified = douglasPeuckerClosed(normalized, epsilon)
        }
        return if (simplified.size >= 3) {
            simplified.take(maxPoints)
        } else {
            extractFallbackBandHull(
                alphaBytes = alphaBytes,
                cropWidth = cropWidth,
                cropHeight = cropHeight,
                offsetLeft = offsetLeft,
                offsetTop = offsetTop,
                sourceWidth = sourceWidth,
                sourceHeight = sourceHeight,
                maxRows = 14,
            )
        }
    }

    private fun traceMooreContour(
        grid: BooleanArray,
        pw: Int,
        ph: Int,
        startIdx: Int,
    ): List<Pair<Int, Int>> {
        // Clockwise 8-neighbors: W, NW, N, NE, E, SE, S, SW
        val dx = intArrayOf(-1, -1, 0, 1, 1, 1, 0, -1)
        val dy = intArrayOf(0, -1, -1, -1, 0, 1, 1, 1)

        val sx = startIdx % pw
        val sy = startIdx / pw
        val contour = mutableListOf(sx to sy)
        var cx = sx
        var cy = sy
        var backtrackDir = 0 // Start entered from West (empty since start is top-left-most)
        val maxSteps = pw * ph * 4

        var steps = 0
        while (steps < maxSteps) {
            steps++
            var found = false
            for (offset in 1..8) {
                val dir = (backtrackDir + offset) and 7
                val nx = cx + dx[dir]
                val ny = cy + dy[dir]
                if (nx in 0 until pw && ny in 0 until ph && grid[ny * pw + nx]) {
                    if (nx == sx && ny == sy && contour.size >= 3) {
                        return contour
                    }
                    cx = nx
                    cy = ny
                    // Backtrack points from the new cell back to the empty cell just before dir.
                    backtrackDir = (dir + 5) and 7
                    contour.add(cx to cy)
                    found = true
                    break
                }
            }
            if (!found) break
        }
        return contour
    }

    private fun douglasPeuckerClosed(points: List<CutoutPoint>, epsilon: Float): List<CutoutPoint> {
        if (points.size <= 4) return points
        // Split closed ring at the point farthest from points[0] to simplify both halves symmetrically.
        val first = points[0]
        var farIdx = 0
        var maxDistSq = -1f
        for (i in 1 until points.size) {
            val dSq = distSq(first, points[i])
            if (dSq > maxDistSq) {
                maxDistSq = dSq
                farIdx = i
            }
        }
        if (farIdx <= 0) return points.take(3)
        val partA = douglasPeuckerOpen(points.subList(0, farIdx + 1), epsilon)
        val partB = douglasPeuckerOpen(points.subList(farIdx, points.size) + first, epsilon)
        return partA.dropLast(1) + partB.dropLast(1)
    }

    private fun douglasPeuckerOpen(points: List<CutoutPoint>, epsilon: Float): List<CutoutPoint> {
        if (points.size <= 2) return points
        val start = points.first()
        val end = points.last()
        var maxDist = -1f
        var index = 0
        for (i in 1 until points.lastIndex) {
            val d = pointToSegmentDistance(points[i], start, end)
            if (d > maxDist) {
                maxDist = d
                index = i
            }
        }
        return if (maxDist > epsilon) {
            val left = douglasPeuckerOpen(points.subList(0, index + 1), epsilon)
            val right = douglasPeuckerOpen(points.subList(index, points.size), epsilon)
            left.dropLast(1) + right
        } else {
            listOf(start, end)
        }
    }

    private fun distSq(a: CutoutPoint, b: CutoutPoint): Float {
        val dx = a.x - b.x
        val dy = a.y - b.y
        return dx * dx + dy * dy
    }

    private fun pointToSegmentDistance(p: CutoutPoint, a: CutoutPoint, b: CutoutPoint): Float {
        val vx = b.x - a.x
        val vy = b.y - a.y
        val lenSq = vx * vx + vy * vy
        if (lenSq <= 1e-10f) return sqrt(distSq(p, a))
        val t = (((p.x - a.x) * vx + (p.y - a.y) * vy) / lenSq).coerceIn(0f, 1f)
        val projX = a.x + t * vx
        val projY = a.y + t * vy
        val dx = p.x - projX
        val dy = p.y - projY
        return sqrt(dx * dx + dy * dy)
    }

    fun extractFallbackBandHull(
        alphaBytes: ByteArray,
        cropWidth: Int,
        cropHeight: Int,
        offsetLeft: Int,
        offsetTop: Int,
        sourceWidth: Int,
        sourceHeight: Int,
        maxRows: Int = 14,
    ): List<CutoutPoint> {
        val bands = maxRows.coerceIn(4, 32).coerceAtMost(cropHeight)
        val bandHeight = max(1, ceil(cropHeight.toFloat() / bands.toFloat()).toInt())
        val leftSide = mutableListOf<CutoutPoint>()
        val rightSide = mutableListOf<CutoutPoint>()

        var y = 0
        while (y < cropHeight) {
            val yEnd = min(cropHeight, y + bandHeight)
            var minX = cropWidth
            var maxX = -1
            var foundAny = false
            for (row in y until yEnd) {
                val base = row * cropWidth
                for (x in 0 until cropWidth) {
                    if ((alphaBytes[base + x].toInt() and 0xFF) > 0) {
                        foundAny = true
                        if (x < minX) minX = x
                        if (x > maxX) maxX = x
                    }
                }
            }
            if (foundAny && maxX >= minX) {
                val midY = (y + yEnd - 1) * 0.5f
                val ny = ((offsetTop + midY) / sourceHeight.toFloat()).coerceIn(0f, 1f)
                val nxL = ((offsetLeft + minX).toFloat() / sourceWidth.toFloat()).coerceIn(0f, 1f)
                val nxR = ((offsetLeft + maxX + 1).toFloat() / sourceWidth.toFloat()).coerceIn(0f, 1f)
                leftSide.add(CutoutPoint(nxL, ny))
                rightSide.add(CutoutPoint(nxR, ny))
            }
            y += bandHeight
        }
        return if (leftSide.isEmpty()) emptyList() else leftSide + rightSide.asReversed()
    }

    /**
     * Exact axis-aligned bounding-box union fraction using coordinate compression so overlapping
     * OCR word boxes are never double-counted.
     */
    fun computeBoxUnionCoverageFraction(
        subjectBounds: NormalizedRect,
        rects: List<NormalizedRect>,
    ): Float {
        val subjectArea = subjectBounds.width * subjectBounds.height
        if (subjectArea <= 0.00001f || rects.isEmpty()) return 0f

        val clipped = ArrayList<NormalizedRect>(rects.size)
        val xs = ArrayList<Float>(rects.size * 2)
        for (r in rects) {
            val l = max(subjectBounds.left, r.left)
            val t = max(subjectBounds.top, r.top)
            val rr = min(subjectBounds.right, r.right)
            val b = min(subjectBounds.bottom, r.bottom)
            if (rr > l && b > t) {
                clipped.add(NormalizedRect(l, t, rr, b))
                xs.add(l)
                xs.add(rr)
            }
        }
        if (clipped.isEmpty()) return 0f
        xs.sort()

        var unionArea = 0.0
        for (i in 0 until xs.lastIndex) {
            val x0 = xs[i]
            val x1 = xs[i + 1]
            val dx = x1 - x0
            if (dx <= 1e-6f) continue
            val intervals = ArrayList<Pair<Float, Float>>()
            for (c in clipped) {
                if (c.left <= x0 + 1e-6f && c.right >= x1 - 1e-6f) {
                    intervals.add(c.top to c.bottom)
                }
            }
            if (intervals.isEmpty()) continue
            intervals.sortBy { it.first }
            var curStart = intervals[0].first
            var curEnd = intervals[0].second
            var coveredY = 0f
            for (j in 1 until intervals.size) {
                val (s, e) = intervals[j]
                if (s <= curEnd) {
                    if (e > curEnd) curEnd = e
                } else {
                    coveredY += curEnd - curStart
                    curStart = s
                    curEnd = e
                }
            }
            coveredY += curEnd - curStart
            unionArea += dx.toDouble() * coveredY.toDouble()
        }
        return (unionArea / subjectArea.toDouble()).toFloat().coerceIn(0f, 1f)
    }

    /**
     * Quick check to avoid zero-variance degenerate paths.
     */
    fun isValidPolygon(points: List<CutoutPoint>): Boolean {
        if (points.size < 3) return false
        var minX = 1f
        var maxX = 0f
        var minY = 1f
        var maxY = 0f
        for (p in points) {
            if (p.x < minX) minX = p.x
            if (p.x > maxX) maxX = p.x
            if (p.y < minY) minY = p.y
            if (p.y > maxY) maxY = p.y
        }
        return abs(maxX - minX) > 1e-4f && abs(maxY - minY) > 1e-4f
    }
}
