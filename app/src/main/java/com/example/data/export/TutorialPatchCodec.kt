package com.example.data.export

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest

enum class RepoAssetEncoding(
    val label: String,
    val shortLabel: String,
    val description: String,
    val usesPatches: Boolean,
) {
    FULL_PNG(
        label = "Full PNG",
        shortLabel = "PNG",
        description = "Baseline lossless PNG copy per step (maximum compatibility)",
        usesPatches = false,
    ),
    FULL_WEBP_LOSSLESS(
        label = "Lossless WebP",
        shortLabel = "WebP",
        description = "Full lossless WebP per step (PNG fallback on API < 30)",
        usesPatches = false,
    ),
    DIRTY_RECT_PATCH(
        label = "Dirty-Rect Patch",
        shortLabel = "Dirty-Rect",
        description = "Single changed bounding-box crop over star keyframes",
        usesPatches = true,
    ),
    ALPHA_MASKED_PATCH(
        label = "Alpha Patch",
        shortLabel = "Alpha Patch",
        description = "Sparse alpha-masked diff over star keyframes (best for UI)",
        usesPatches = true,
    ),
}

enum class StepAssetEncoding {
    FULL,
    DIRTY_RECT,
    ALPHA_PATCH,
}

enum class PatchStepRole(val label: String) {
    KEYFRAME("Keyframe"),
    PATCH("Patch"),
    FALLBACK_DIM("Resize Fallback"),
    FALLBACK_GATE("Size-Gate Fallback"),
    FALLBACK_NOISE("High-Diff Fallback"),
    FALLBACK_ALPHA_COLLISION("Alpha Fallback"),
}

data class DecodedPixelFrame(
    val width: Int,
    val height: Int,
    val pixels: IntArray,
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is DecodedPixelFrame) return false
        return width == other.width && height == other.height && pixels.contentEquals(other.pixels)
    }

    override fun hashCode(): Int {
        var result = width
        result = 31 * result + height
        result = 31 * result + pixels.contentHashCode()
        return result
    }
}

data class PatchBoundingBox(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
    val dirtyPixelCount: Int,
    val totalPixelCount: Int,
    val hasTransparentBlackCollision: Boolean,
) {
    val dirtyPixelRatio: Float
        get() = if (totalPixelCount > 0) dirtyPixelCount.toFloat() / totalPixelCount.toFloat() else 0f

    val bboxAreaRatio: Float
        get() = if (totalPixelCount > 0) (width.toLong() * height.toLong()).toFloat() / totalPixelCount.toFloat() else 0f
}

data class EncodedCodecBytes(
    val bytes: ByteArray,
    val mimeType: String,
    val extension: String,
    val codecLabel: String,
)

data class PatchEncodeResult(
    val entryBytes: ByteArray,
    val mimeType: String,
    val extension: String,
    val codecLabel: String,
    val stepEncoding: StepAssetEncoding,
    val role: PatchStepRole,
    val baseStepUid: String? = null,
    val patchX: Int? = null,
    val patchY: Int? = null,
    val patchW: Int? = null,
    val patchH: Int? = null,
    val pixelWidth: Int,
    val pixelHeight: Int,
    val pixelSha256: String,
    val dirtyPixelRatio: Float = 1f,
    val bboxAreaRatio: Float = 1f,
    val fullEncodedBytes: Int,
    val patchCandidateBytes: Int? = null,
) {
    val storedBytes: Int get() = entryBytes.size
}

object TutorialPatchCodec {

    const val DEFAULT_KEYFRAME_INTERVAL = 6
    const val DEFAULT_MIN_SAVINGS_RATIO = 0.20
    const val MAX_DIRTY_RATIO_FOR_PATCH = 0.85f
    const val TRANSPARENT_SENTINEL = 0x00000000

    fun isWebpLosslessSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    fun actualCodecLabel(encoding: RepoAssetEncoding): String = when (encoding) {
        RepoAssetEncoding.FULL_PNG -> "PNG"
        RepoAssetEncoding.FULL_WEBP_LOSSLESS,
        RepoAssetEncoding.DIRTY_RECT_PATCH,
        RepoAssetEncoding.ALPHA_MASKED_PATCH,
        -> if (isWebpLosslessSupported()) "WEBP_LOSSLESS" else "PNG (API<30 fallback)"
    }

    /**
     * Canonical deterministic hash over dimensions + raw ARGB_8888 pixel words (big-endian).
     * Avoids PNG/WebP container zlib metadata differences after patch reconstruction.
     */
    fun computePixelSha256(width: Int, height: Int, pixels: IntArray): String {
        val md = MessageDigest.getInstance("SHA-256")
        val header = ByteArray(8)
        writeIntBigEndian(header, 0, width)
        writeIntBigEndian(header, 4, height)
        md.update(header)

        val chunkPixels = 2048
        val buf = ByteArray(chunkPixels * 4)
        var offset = 0
        while (offset < pixels.size) {
            val count = minOf(chunkPixels, pixels.size - offset)
            var outIdx = 0
            for (i in 0 until count) {
                val p = pixels[offset + i]
                buf[outIdx++] = (p ushr 24).toByte()
                buf[outIdx++] = (p ushr 16).toByte()
                buf[outIdx++] = (p ushr 8).toByte()
                buf[outIdx++] = p.toByte()
            }
            md.update(buf, 0, outIdx)
            offset += count
        }
        return md.digest().toHex()
    }

    fun loadRawPixelFrame(file: File): DecodedPixelFrame? {
        if (!file.exists() || !file.isFile) return null
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inPremultiplied = false
            inScaled = false
        }
        val bitmap = runCatching { BitmapFactory.decodeFile(file.absolutePath, opts) }.getOrNull() ?: return null
        return try {
            bitmapToPixelFrame(bitmap)
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    fun decodeRawPixelFrame(bytes: ByteArray): DecodedPixelFrame? {
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inPremultiplied = false
            inScaled = false
        }
        val bitmap = runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) }.getOrNull() ?: return null
        return try {
            bitmapToPixelFrame(bitmap)
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    fun bitmapToPixelFrame(bitmap: Bitmap): DecodedPixelFrame {
        val w = bitmap.width
        val h = bitmap.height
        val safeBmp = if (bitmap.config == Bitmap.Config.ARGB_8888) {
            bitmap
        } else {
            bitmap.copy(Bitmap.Config.ARGB_8888, false)
        }
        val pixels = IntArray(w * h)
        safeBmp.getPixels(pixels, 0, w, 0, 0, w, h)
        if (safeBmp !== bitmap && !safeBmp.isRecycled) safeBmp.recycle()
        return DecodedPixelFrame(width = w, height = h, pixels = pixels)
    }

    fun pixelFrameToBitmap(frame: DecodedPixelFrame): Bitmap {
        val bitmap = Bitmap.createBitmap(frame.width, frame.height, Bitmap.Config.ARGB_8888)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.KITKAT) {
            bitmap.isPremultiplied = false
        }
        bitmap.setPixels(frame.pixels, 0, frame.width, 0, 0, frame.width, frame.height)
        return bitmap
    }

    fun savePixelFrameToPng(frame: DecodedPixelFrame, outFile: File) {
        outFile.parentFile?.mkdirs()
        val bmp = pixelFrameToBitmap(frame)
        try {
            outFile.outputStream().buffered().use { out ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
        } finally {
            if (!bmp.isRecycled) bmp.recycle()
        }
    }

    fun encodeFrameLossless(frame: DecodedPixelFrame, preferWebp: Boolean): EncodedCodecBytes {
        val useWebp = preferWebp && isWebpLosslessSupported()
        val format = if (useWebp) {
            @Suppress("NewApi")
            Bitmap.CompressFormat.WEBP_LOSSLESS
        } else {
            Bitmap.CompressFormat.PNG
        }
        val mime = if (useWebp) "image/webp" else "image/png"
        val ext = if (useWebp) "webp" else "png"
        val codecLabel = when {
            useWebp -> "WEBP_LOSSLESS"
            preferWebp -> "PNG (API<30 fallback)"
            else -> "PNG"
        }

        val bitmap = pixelFrameToBitmap(frame)
        return try {
            val baos = ByteArrayOutputStream()
            val ok = bitmap.compress(format, 100, baos)
            if (!ok && useWebp) {
                baos.reset()
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, baos)
                EncodedCodecBytes(baos.toByteArray(), "image/png", "png", "PNG (WebP fallback)")
            } else {
                EncodedCodecBytes(baos.toByteArray(), mime, ext, codecLabel)
            }
        } finally {
            if (!bitmap.isRecycled) bitmap.recycle()
        }
    }

    /**
     * Pure Kotlin bounding-box scan comparing two equal-dimension ARGB_8888 frames.
     * Returns null when the two frames are completely identical.
     */
    fun computeDirtyBoundingBox(base: DecodedPixelFrame, current: DecodedPixelFrame): PatchBoundingBox? {
        require(base.width == current.width && base.height == current.height) {
            "Frames must have identical dimensions (${base.width}x${base.height} vs ${current.width}x${current.height})"
        }
        val w = base.width
        val h = base.height
        val basePx = base.pixels
        val curPx = current.pixels

        var minX = w
        var minY = h
        var maxX = -1
        var maxY = -1
        var dirtyCount = 0
        var hasCollision = false

        var idx = 0
        for (y in 0 until h) {
            for (x in 0 until w) {
                val cur = curPx[idx]
                if (cur != basePx[idx]) {
                    dirtyCount++
                    if (x < minX) minX = x
                    if (x > maxX) maxX = x
                    if (y < minY) minY = y
                    if (y > maxY) maxY = y
                    if (cur == TRANSPARENT_SENTINEL) {
                        hasCollision = true
                    }
                }
                idx++
            }
        }

        if (dirtyCount == 0 || maxX < minX || maxY < minY) return null
        return PatchBoundingBox(
            x = minX,
            y = minY,
            width = maxX - minX + 1,
            height = maxY - minY + 1,
            dirtyPixelCount = dirtyCount,
            totalPixelCount = w * h,
            hasTransparentBlackCollision = hasCollision,
        )
    }

    fun buildDirtyRectPatchFrame(current: DecodedPixelFrame, bbox: PatchBoundingBox): DecodedPixelFrame {
        val out = IntArray(bbox.width * bbox.height)
        for (row in 0 until bbox.height) {
            val srcOffset = (bbox.y + row) * current.width + bbox.x
            System.arraycopy(current.pixels, srcOffset, out, row * bbox.width, bbox.width)
        }
        return DecodedPixelFrame(bbox.width, bbox.height, out)
    }

    fun buildAlphaMaskedPatchFrame(
        base: DecodedPixelFrame,
        current: DecodedPixelFrame,
        bbox: PatchBoundingBox,
    ): DecodedPixelFrame {
        val out = IntArray(bbox.width * bbox.height)
        var dstIdx = 0
        for (row in 0 until bbox.height) {
            val srcStart = (bbox.y + row) * current.width + bbox.x
            for (col in 0 until bbox.width) {
                val srcIdx = srcStart + col
                val cur = current.pixels[srcIdx]
                out[dstIdx++] = if (cur != base.pixels[srcIdx]) cur else TRANSPARENT_SENTINEL
            }
        }
        return DecodedPixelFrame(bbox.width, bbox.height, out)
    }

    /**
     * Encodes one step against the active star-topology keyframe (if any),
     * enforcing dimension safety, noise bailout, alpha collision checks, and the size gate.
     */
    fun encodeStepAsset(
        strategy: RepoAssetEncoding,
        currentFrame: DecodedPixelFrame,
        currentPixelSha256: String,
        activeKeyframe: DecodedPixelFrame?,
        activeKeyframeStepUid: String?,
        stepsSinceKeyframe: Int,
        keyframeInterval: Int = DEFAULT_KEYFRAME_INTERVAL,
        minSavingsRatio: Double = DEFAULT_MIN_SAVINGS_RATIO,
        rawSourceFileBytes: ByteArray? = null,
        rawSourceMimeType: String = "image/png",
        rawSourceExtension: String = "png",
    ): PatchEncodeResult {
        val preferWebp = strategy != RepoAssetEncoding.FULL_PNG
        val fullEncoded = if (strategy == RepoAssetEncoding.FULL_PNG && rawSourceFileBytes != null) {
            EncodedCodecBytes(
                bytes = rawSourceFileBytes,
                mimeType = rawSourceMimeType,
                extension = rawSourceExtension,
                codecLabel = "PNG (source)",
            )
        } else {
            encodeFrameLossless(currentFrame, preferWebp = preferWebp)
        }

        fun fullResult(role: PatchStepRole, dirtyRatio: Float = 1f, bboxRatio: Float = 1f, patchCandidateBytes: Int? = null): PatchEncodeResult {
            return PatchEncodeResult(
                entryBytes = fullEncoded.bytes,
                mimeType = fullEncoded.mimeType,
                extension = fullEncoded.extension,
                codecLabel = fullEncoded.codecLabel,
                stepEncoding = StepAssetEncoding.FULL,
                role = role,
                pixelWidth = currentFrame.width,
                pixelHeight = currentFrame.height,
                pixelSha256 = currentPixelSha256,
                dirtyPixelRatio = dirtyRatio,
                bboxAreaRatio = bboxRatio,
                fullEncodedBytes = fullEncoded.bytes.size,
                patchCandidateBytes = patchCandidateBytes,
            )
        }

        if (!strategy.usesPatches) {
            return fullResult(PatchStepRole.KEYFRAME)
        }
        if (activeKeyframe == null || activeKeyframeStepUid.isNullOrBlank() || stepsSinceKeyframe >= keyframeInterval) {
            return fullResult(PatchStepRole.KEYFRAME)
        }
        if (activeKeyframe.width != currentFrame.width || activeKeyframe.height != currentFrame.height) {
            return fullResult(PatchStepRole.FALLBACK_DIM)
        }

        val bbox = computeDirtyBoundingBox(activeKeyframe, currentFrame)
        if (bbox == null) {
            // Identical frame: emit a 1x1 alpha-transparent patch or 1x1 dirty rect.
            val tiny = if (strategy == RepoAssetEncoding.ALPHA_MASKED_PATCH) {
                DecodedPixelFrame(1, 1, intArrayOf(TRANSPARENT_SENTINEL))
            } else {
                DecodedPixelFrame(1, 1, intArrayOf(currentFrame.pixels.first()))
            }
            val encodedTiny = encodeFrameLossless(tiny, preferWebp = preferWebp)
            val threshold = (fullEncoded.bytes.size * (1.0 - minSavingsRatio)).toInt()
            return if (encodedTiny.bytes.size < threshold) {
                PatchEncodeResult(
                    entryBytes = encodedTiny.bytes,
                    mimeType = encodedTiny.mimeType,
                    extension = encodedTiny.extension,
                    codecLabel = encodedTiny.codecLabel,
                    stepEncoding = if (strategy == RepoAssetEncoding.ALPHA_MASKED_PATCH) {
                        StepAssetEncoding.ALPHA_PATCH
                    } else {
                        StepAssetEncoding.DIRTY_RECT
                    },
                    role = PatchStepRole.PATCH,
                    baseStepUid = activeKeyframeStepUid,
                    patchX = 0,
                    patchY = 0,
                    patchW = 1,
                    patchH = 1,
                    pixelWidth = currentFrame.width,
                    pixelHeight = currentFrame.height,
                    pixelSha256 = currentPixelSha256,
                    dirtyPixelRatio = 0f,
                    bboxAreaRatio = 0f,
                    fullEncodedBytes = fullEncoded.bytes.size,
                    patchCandidateBytes = encodedTiny.bytes.size,
                )
            } else {
                fullResult(PatchStepRole.FALLBACK_GATE, dirtyRatio = 0f, bboxRatio = 0f, patchCandidateBytes = encodedTiny.bytes.size)
            }
        }

        if (bbox.dirtyPixelRatio > MAX_DIRTY_RATIO_FOR_PATCH) {
            return fullResult(PatchStepRole.FALLBACK_NOISE, dirtyRatio = bbox.dirtyPixelRatio, bboxRatio = bbox.bboxAreaRatio)
        }

        val useAlphaMask = strategy == RepoAssetEncoding.ALPHA_MASKED_PATCH
        if (useAlphaMask && bbox.hasTransparentBlackCollision) {
            return fullResult(
                PatchStepRole.FALLBACK_ALPHA_COLLISION,
                dirtyRatio = bbox.dirtyPixelRatio,
                bboxRatio = bbox.bboxAreaRatio,
            )
        }

        val patchFrame = if (useAlphaMask) {
            buildAlphaMaskedPatchFrame(activeKeyframe, currentFrame, bbox)
        } else {
            buildDirtyRectPatchFrame(currentFrame, bbox)
        }
        val encodedPatch = encodeFrameLossless(patchFrame, preferWebp = preferWebp)
        val maxAllowedBytes = fullEncoded.bytes.size * (1.0 - minSavingsRatio)

        return if (encodedPatch.bytes.size.toDouble() < maxAllowedBytes) {
            PatchEncodeResult(
                entryBytes = encodedPatch.bytes,
                mimeType = encodedPatch.mimeType,
                extension = encodedPatch.extension,
                codecLabel = encodedPatch.codecLabel,
                stepEncoding = if (useAlphaMask) StepAssetEncoding.ALPHA_PATCH else StepAssetEncoding.DIRTY_RECT,
                role = PatchStepRole.PATCH,
                baseStepUid = activeKeyframeStepUid,
                patchX = bbox.x,
                patchY = bbox.y,
                patchW = bbox.width,
                patchH = bbox.height,
                pixelWidth = currentFrame.width,
                pixelHeight = currentFrame.height,
                pixelSha256 = currentPixelSha256,
                dirtyPixelRatio = bbox.dirtyPixelRatio,
                bboxAreaRatio = bbox.bboxAreaRatio,
                fullEncodedBytes = fullEncoded.bytes.size,
                patchCandidateBytes = encodedPatch.bytes.size,
            )
        } else {
            fullResult(
                PatchStepRole.FALLBACK_GATE,
                dirtyRatio = bbox.dirtyPixelRatio,
                bboxRatio = bbox.bboxAreaRatio,
                patchCandidateBytes = encodedPatch.bytes.size,
            )
        }
    }

    /**
     * Exact IntArray patch reconstruction — avoids Canvas premultiplied alpha rounding drift.
     */
    fun reconstructPatchFrame(
        baseFrame: DecodedPixelFrame,
        patchFrame: DecodedPixelFrame,
        encoding: StepAssetEncoding,
        patchX: Int,
        patchY: Int,
        patchW: Int,
        patchH: Int,
    ): DecodedPixelFrame {
        require(patchX >= 0 && patchY >= 0 && patchW > 0 && patchH > 0) {
            "Invalid patch bounds ($patchX,$patchY ${patchW}x$patchH)"
        }
        require(patchFrame.width == patchW && patchFrame.height == patchH) {
            "Patch bitmap size (${patchFrame.width}x${patchFrame.height}) does not match manifest (${patchW}x$patchH)"
        }
        require(patchX + patchW <= baseFrame.width && patchY + patchH <= baseFrame.height) {
            "Patch rectangle exceeds base frame bounds (${baseFrame.width}x${baseFrame.height})"
        }

        val reconstructed = baseFrame.pixels.copyOf()
        val patchPx = patchFrame.pixels
        var pIdx = 0
        for (row in 0 until patchH) {
            val dstStart = (patchY + row) * baseFrame.width + patchX
            if (encoding == StepAssetEncoding.ALPHA_PATCH) {
                for (col in 0 until patchW) {
                    val p = patchPx[pIdx++]
                    if (p != TRANSPARENT_SENTINEL) {
                        reconstructed[dstStart + col] = p
                    }
                }
            } else {
                System.arraycopy(patchPx, pIdx, reconstructed, dstStart, patchW)
                pIdx += patchW
            }
        }
        return DecodedPixelFrame(baseFrame.width, baseFrame.height, reconstructed)
    }

    private fun writeIntBigEndian(target: ByteArray, offset: Int, value: Int) {
        target[offset] = (value ushr 24).toByte()
        target[offset + 1] = (value ushr 16).toByte()
        target[offset + 2] = (value ushr 8).toByte()
        target[offset + 3] = value.toByte()
    }

    private fun ByteArray.toHex(): String {
        val hexChars = CharArray(size * 2)
        val digits = "0123456789abcdef"
        for (i in indices) {
            val v = this[i].toInt() and 0xFF
            hexChars[i * 2] = digits[v ushr 4]
            hexChars[i * 2 + 1] = digits[v and 0x0F]
        }
        return String(hexChars)
    }
}
