package com.example.data.image

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

internal object ImageColorEffects {

    fun applyColorAndEffects(
        source: Bitmap,
        adjustments: ImageAdjustments,
        preset: ImageFilterPreset,
        presetIntensity: Float,
    ): Bitmap {
        val hasPreset = preset != ImageFilterPreset.ORIGINAL && presetIntensity > 0.001f
        val hasMatrixAdj = adjustments.exposure != 0f ||
            adjustments.brightness != 0f ||
            adjustments.contrast != 0f ||
            adjustments.saturation != 0f ||
            adjustments.warmth != 0f ||
            adjustments.tint != 0f ||
            adjustments.fade > 0f

        var current: Bitmap = if (hasMatrixAdj || hasPreset) {
            val matrix = buildCompositeColorMatrix(adjustments, preset, presetIntensity)
            val result = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(result)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                colorFilter = ColorMatrixColorFilter(matrix)
            }
            canvas.drawBitmap(source, 0f, 0f, paint)
            result
        } else {
            source
        }

        if (adjustments.needsPixelPass) {
            val next = applyPixelAdjustments(current, adjustments)
            if (current !== source && !current.isRecycled) current.recycle()
            current = next
        }

        if (adjustments.blur > 0.5f) {
            val radius = ((adjustments.blur / 100f) * 14f).roundToInt().coerceIn(1, 14)
            val next = applyBoxBlur(current, radius)
            if (current !== source && !current.isRecycled) current.recycle()
            current = next
        }

        if (adjustments.sharpen > 0.5f) {
            val amount = (adjustments.sharpen / 100f) * 1.4f
            val next = applySharpen(current, amount)
            if (current !== source && !current.isRecycled) current.recycle()
            current = next
        }

        return current
    }

    fun buildCompositeColorMatrix(
        adj: ImageAdjustments,
        preset: ImageFilterPreset,
        presetIntensity: Float,
    ): ColorMatrix {
        val matrix = ColorMatrix()

        // Exposure (multiplier)
        if (adj.exposure != 0f) {
            val factor = Math.pow(2.0, (adj.exposure / 65.0)).toFloat()
            matrix.postConcat(
                ColorMatrix(
                    floatArrayOf(
                        factor, 0f, 0f, 0f, 0f,
                        0f, factor, 0f, 0f, 0f,
                        0f, 0f, factor, 0f, 0f,
                        0f, 0f, 0f, 1f, 0f,
                    ),
                ),
            )
        }

        // Contrast & Brightness
        if (adj.contrast != 0f || adj.brightness != 0f) {
            val c = (1f + adj.contrast / 100f).coerceIn(0.2f, 2.2f)
            val b = adj.brightness * 1.15f
            val translate = (-0.5f * c + 0.5f) * 255f + b
            matrix.postConcat(
                ColorMatrix(
                    floatArrayOf(
                        c, 0f, 0f, 0f, translate,
                        0f, c, 0f, 0f, translate,
                        0f, 0f, c, 0f, translate,
                        0f, 0f, 0f, 1f, 0f,
                    ),
                ),
            )
        }

        // Saturation
        if (adj.saturation != 0f) {
            val sat = (1f + adj.saturation / 100f).coerceIn(0f, 2.4f)
            val satMatrix = ColorMatrix().apply { setSaturation(sat) }
            matrix.postConcat(satMatrix)
        }

        // Warmth (temperature) & Tint
        if (adj.warmth != 0f || adj.tint != 0f) {
            val w = adj.warmth / 100f
            val t = adj.tint / 100f
            val rScale = (1f + w * 0.22f + t * 0.08f).coerceIn(0.6f, 1.5f)
            val gScale = (1f - t * 0.14f).coerceIn(0.6f, 1.4f)
            val bScale = (1f - w * 0.24f + t * 0.08f).coerceIn(0.6f, 1.5f)
            matrix.postConcat(
                ColorMatrix(
                    floatArrayOf(
                        rScale, 0f, 0f, 0f, w * 14f,
                        0f, gScale, 0f, 0f, -t * 10f,
                        0f, 0f, bScale, 0f, -w * 14f,
                        0f, 0f, 0f, 1f, 0f,
                    ),
                ),
            )
        }

        // Fade (lifted blacks)
        if (adj.fade > 0f) {
            val f = (adj.fade / 100f).coerceIn(0f, 1f)
            val scale = 1f - f * 0.28f
            val offset = f * 48f
            matrix.postConcat(
                ColorMatrix(
                    floatArrayOf(
                        scale, 0f, 0f, 0f, offset,
                        0f, scale, 0f, 0f, offset,
                        0f, 0f, scale, 0f, offset,
                        0f, 0f, 0f, 1f, 0f,
                    ),
                ),
            )
        }

        // Preset filter matrix blended by intensity
        if (preset != ImageFilterPreset.ORIGINAL && presetIntensity > 0.001f) {
            val presetMat = presetMatrix(preset).array
            val identity = ColorMatrix().array
            val t = presetIntensity.coerceIn(0f, 1f)
            val blended = FloatArray(20) { i ->
                identity[i] + (presetMat[i] - identity[i]) * t
            }
            matrix.postConcat(ColorMatrix(blended))
        }

        return matrix
    }

    private fun presetMatrix(preset: ImageFilterPreset): ColorMatrix {
        return when (preset) {
            ImageFilterPreset.ORIGINAL -> ColorMatrix()
            ImageFilterPreset.VIVID -> ColorMatrix().apply {
                setSaturation(1.42f)
                postConcat(
                    ColorMatrix(
                        floatArrayOf(
                            1.10f, 0f, 0f, 0f, -8f,
                            0f, 1.10f, 0f, 0f, -8f,
                            0f, 0f, 1.12f, 0f, -6f,
                            0f, 0f, 0f, 1f, 0f,
                        ),
                    ),
                )
            }
            ImageFilterPreset.NOIR -> ColorMatrix().apply {
                setSaturation(0f)
                postConcat(
                    ColorMatrix(
                        floatArrayOf(
                            1.38f, 0f, 0f, 0f, -40f,
                            0f, 1.38f, 0f, 0f, -40f,
                            0f, 0f, 1.38f, 0f, -40f,
                            0f, 0f, 0f, 1f, 0f,
                        ),
                    ),
                )
            }
            ImageFilterPreset.WARM_FILM -> ColorMatrix(
                floatArrayOf(
                    1.12f, 0.04f, 0f, 0f, 10f,
                    0.02f, 1.04f, 0.02f, 0f, 4f,
                    0f, 0f, 0.88f, 0f, -8f,
                    0f, 0f, 0f, 1f, 0f,
                ),
            )
            ImageFilterPreset.COOL_CYBER -> ColorMatrix(
                floatArrayOf(
                    0.88f, 0.0f, 0.08f, 0f, -8f,
                    0.0f, 1.06f, 0.08f, 0f, 4f,
                    0.04f, 0.10f, 1.20f, 0f, 12f,
                    0f, 0f, 0f, 1f, 0f,
                ),
            )
            ImageFilterPreset.CRISP_BW -> ColorMatrix().apply {
                setSaturation(0f)
                postConcat(
                    ColorMatrix(
                        floatArrayOf(
                            1.18f, 0f, 0f, 0f, -14f,
                            0f, 1.18f, 0f, 0f, -14f,
                            0f, 0f, 1.18f, 0f, -14f,
                            0f, 0f, 0f, 1f, 0f,
                        ),
                    ),
                )
            }
            ImageFilterPreset.CINEMA -> ColorMatrix(
                floatArrayOf(
                    1.10f, 0.02f, 0f, 0f, -4f,
                    0f, 1.02f, 0.03f, 0f, -2f,
                    0.02f, 0.08f, 1.08f, 0f, 6f,
                    0f, 0f, 0f, 1f, 0f,
                ),
            )
            ImageFilterPreset.FADED -> ColorMatrix(
                floatArrayOf(
                    0.86f, 0.02f, 0.02f, 0f, 22f,
                    0.02f, 0.86f, 0.02f, 0f, 22f,
                    0.02f, 0.02f, 0.88f, 0f, 26f,
                    0f, 0f, 0f, 1f, 0f,
                ),
            )
            ImageFilterPreset.GOLDEN -> ColorMatrix(
                floatArrayOf(
                    1.22f, 0.06f, 0f, 0f, 12f,
                    0.04f, 1.08f, 0f, 0f, 4f,
                    0f, 0f, 0.80f, 0f, -16f,
                    0f, 0f, 0f, 1f, 0f,
                ),
            )
            ImageFilterPreset.SLATE -> ColorMatrix().apply {
                setSaturation(0.62f)
                postConcat(
                    ColorMatrix(
                        floatArrayOf(
                            0.94f, 0f, 0.06f, 0f, -4f,
                            0f, 1.00f, 0.05f, 0f, 0f,
                            0.02f, 0.06f, 1.12f, 0f, 8f,
                            0f, 0f, 0f, 1f, 0f,
                        ),
                    ),
                )
            }
        }
    }

    private fun applyPixelAdjustments(source: Bitmap, adj: ImageAdjustments): Bitmap {
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)

        val vib = adj.vibrance / 100f
        val hi = adj.highlights / 100f
        val sh = adj.shadows / 100f
        val vig = (adj.vignette / 100f).coerceIn(0f, 1f)
        val grainAmount = (adj.grain / 100f) * 38f
        val rng = if (grainAmount > 0.1f) Random(42) else null

        val cx = w * 0.5f
        val cy = h * 0.5f
        val maxDistSq = cx * cx + cy * cy

        for (y in 0 until h) {
            val dy = y - cy
            val dySq = dy * dy
            val rowOffset = y * w
            for (x in 0 until w) {
                val idx = rowOffset + x
                val px = pixels[idx]
                val a = px and 0xFF000000.toInt()
                var r = ((px shr 16) and 0xFF).toFloat()
                var g = ((px shr 8) and 0xFF).toFloat()
                var b = (px and 0xFF).toFloat()

                val luma = (0.299f * r + 0.587f * g + 0.114f * b) / 255f

                // Shadows & Highlights recovery
                if (sh != 0f && luma < 0.6f) {
                    val weight = (1f - luma / 0.6f) * (1f - luma / 0.6f)
                    val delta = sh * 72f * weight
                    r += delta
                    g += delta
                    b += delta
                }
                if (hi != 0f && luma > 0.4f) {
                    val weight = ((luma - 0.4f) / 0.6f) * ((luma - 0.4f) / 0.6f)
                    val delta = hi * 72f * weight
                    r += delta
                    g += delta
                    b += delta
                }

                // Smart vibrance (boosts muted colors more than already saturated colors)
                if (vib != 0f) {
                    val maxCh = max(r, max(g, b))
                    val avg = (r + g + b) / 3f
                    val amt = ((maxCh - avg) / 255f)
                    val scale = vib * (1f - abs(amt)) * 1.4f
                    r += (r - avg) * scale
                    g += (g - avg) * scale
                    b += (b - avg) * scale
                }

                // Radial vignette
                if (vig > 0.001f) {
                    val dx = x - cx
                    val normDistSq = (dx * dx + dySq) / maxDistSq
                    val falloff = 1f - vig * 0.78f * (normDistSq * normDistSq).coerceIn(0f, 1.2f)
                    r *= falloff
                    g *= falloff
                    b *= falloff
                }

                // Film grain
                if (rng != null) {
                    val noise = (rng.nextFloat() - 0.5f) * 2f * grainAmount
                    r += noise
                    g += noise
                    b += noise
                }

                val ri = r.toInt().coerceIn(0, 255)
                val gi = g.toInt().coerceIn(0, 255)
                val bi = b.toInt().coerceIn(0, 255)
                pixels[idx] = a or (ri shl 16) or (gi shl 8) or bi
            }
        }

        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return out
    }

    private fun applyBoxBlur(source: Bitmap, radius: Int): Bitmap {
        val w = source.width
        val h = source.height
        val src = IntArray(w * h)
        val tmp = IntArray(w * h)
        val dst = IntArray(w * h)
        source.getPixels(src, 0, w, 0, 0, w, h)

        val r = radius.coerceIn(1, 14)
        // Horizontal pass
        for (y in 0 until h) {
            val row = y * w
            var rSum = 0
            var gSum = 0
            var bSum = 0
            var count = 0
            for (i in 0..min(r, w - 1)) {
                val p = src[row + i]
                rSum += (p shr 16) and 0xFF
                gSum += (p shr 8) and 0xFF
                bSum += p and 0xFF
                count++
            }
            for (x in 0 until w) {
                val a = src[row + x] and 0xFF000000.toInt()
                tmp[row + x] = a or ((rSum / count) shl 16) or ((gSum / count) shl 8) or (bSum / count)
                val removeIdx = x - r
                if (removeIdx >= 0) {
                    val p = src[row + removeIdx]
                    rSum -= (p shr 16) and 0xFF
                    gSum -= (p shr 8) and 0xFF
                    bSum -= p and 0xFF
                    count--
                }
                val addIdx = x + r + 1
                if (addIdx < w) {
                    val p = src[row + addIdx]
                    rSum += (p shr 16) and 0xFF
                    gSum += (p shr 8) and 0xFF
                    bSum += p and 0xFF
                    count++
                }
            }
        }
        // Vertical pass
        for (x in 0 until w) {
            var rSum = 0
            var gSum = 0
            var bSum = 0
            var count = 0
            for (i in 0..min(r, h - 1)) {
                val p = tmp[i * w + x]
                rSum += (p shr 16) and 0xFF
                gSum += (p shr 8) and 0xFF
                bSum += p and 0xFF
                count++
            }
            for (y in 0 until h) {
                val a = tmp[y * w + x] and 0xFF000000.toInt()
                dst[y * w + x] = a or ((rSum / count) shl 16) or ((gSum / count) shl 8) or (bSum / count)
                val removeY = y - r
                if (removeY >= 0) {
                    val p = tmp[removeY * w + x]
                    rSum -= (p shr 16) and 0xFF
                    gSum -= (p shr 8) and 0xFF
                    bSum -= p and 0xFF
                    count--
                }
                val addY = y + r + 1
                if (addY < h) {
                    val p = tmp[addY * w + x]
                    rSum += (p shr 16) and 0xFF
                    gSum += (p shr 8) and 0xFF
                    bSum += p and 0xFF
                    count++
                }
            }
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(dst, 0, w, 0, 0, w, h)
        return out
    }

    private fun applySharpen(source: Bitmap, amount: Float): Bitmap {
        val w = source.width
        val h = source.height
        val src = IntArray(w * h)
        val dst = IntArray(w * h)
        source.getPixels(src, 0, w, 0, 0, w, h)
        src.copyInto(dst)

        val centerWeight = 1f + 4f * amount
        val edgeWeight = -amount

        for (y in 1 until h - 1) {
            val row = y * w
            for (x in 1 until w - 1) {
                val c = src[row + x]
                val t = src[row - w + x]
                val b = src[row + w + x]
                val l = src[row + x - 1]
                val r = src[row + x + 1]

                val cr = ((c shr 16) and 0xFF) * centerWeight +
                    (((t shr 16) and 0xFF) + ((b shr 16) and 0xFF) + ((l shr 16) and 0xFF) + ((r shr 16) and 0xFF)) * edgeWeight
                val cg = ((c shr 8) and 0xFF) * centerWeight +
                    (((t shr 8) and 0xFF) + ((b shr 8) and 0xFF) + ((l shr 8) and 0xFF) + ((r shr 8) and 0xFF)) * edgeWeight
                val cb = (c and 0xFF) * centerWeight +
                    ((t and 0xFF) + (b and 0xFF) + (l and 0xFF) + (r and 0xFF)) * edgeWeight

                val a = c and 0xFF000000.toInt()
                dst[row + x] = a or
                    (cr.toInt().coerceIn(0, 255) shl 16) or
                    (cg.toInt().coerceIn(0, 255) shl 8) or
                    cb.toInt().coerceIn(0, 255)
            }
        }
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        out.setPixels(dst, 0, w, 0, 0, w, h)
        return out
    }
}
