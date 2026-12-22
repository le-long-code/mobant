package com.example.data.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.example.data.export.PdfRepoCodec
import com.example.data.export.StepAssetEncoding
import com.example.data.export.TutorialPatchCodec
import com.example.data.export.TutorialRepoManifest
import com.example.ui.pdfeditor.PatchVisualMode
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDDocumentNameDictionary
import java.io.ByteArrayInputStream
import java.io.File
import java.util.zip.ZipInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal object PdfPatchVisualDebugger {

    suspend fun decodePatchDebugFrames(
        context: Context,
        pdfFile: File,
        targetStepUid: String,
    ): PatchVisualDebugFrames? = withContext(Dispatchers.IO) {
        PdfRepoCodec.ensurePdfBoxInit(context)
        PDDocument.load(pdfFile).use { doc ->
            val manifest = PdfRepoCodec.readManifestFromDoc(doc) ?: return@withContext null
            val step = manifest.steps.firstOrNull { it.stepUid == targetStepUid } ?: return@withContext null
            val namesDict = PDDocumentNameDictionary(doc.documentCatalog)
            val efTree = namesDict.embeddedFiles
            val spec = efTree?.names?.get(TutorialRepoManifest.ASSETS_ZIP_ENTRY_NAME)
                ?: efTree?.kids?.firstNotNullOfOrNull { it.names?.get(TutorialRepoManifest.ASSETS_ZIP_ENTRY_NAME) }
                ?: return@withContext null
            val zipBytes = spec.embeddedFile?.toByteArray() ?: return@withContext null

            val entries = mutableMapOf<String, ByteArray>()
            ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
                var e = zis.nextEntry
                while (e != null) {
                    if (!e.isDirectory) {
                        val needed = e.name == step.assetEntryName ||
                            (step.baseStepUid != null && manifest.steps.any {
                                it.stepUid == step.baseStepUid && it.assetEntryName == e.name
                            })
                        if (needed) entries[e.name] = zis.readBytes()
                    }
                    zis.closeEntry()
                    e = zis.nextEntry
                }
            }

            val stepBytes = entries[step.assetEntryName] ?: return@withContext null
            val stepFrame = TutorialPatchCodec.decodeRawPixelFrame(stepBytes) ?: return@withContext null

            if (step.assetEncoding == StepAssetEncoding.FULL.name || step.baseStepUid.isNullOrBlank()) {
                val fullBmp = TutorialPatchCodec.pixelFrameToBitmap(stepFrame)
                return@withContext PatchVisualDebugFrames(
                    stepTitle = step.stepTitle,
                    baseKeyframe = fullBmp,
                    reconstructed = fullBmp,
                    bboxOverlay = fullBmp,
                    alphaMaskCheckerboard = fullBmp,
                    caption = "Keyframe (${step.assetEncoding}) — stored as a complete lossless image (${stepBytes.size} B).",
                )
            }

            val baseStep = manifest.steps.firstOrNull { it.stepUid == step.baseStepUid } ?: return@withContext null
            val baseBytes = entries[baseStep.assetEntryName] ?: return@withContext null
            val baseFrame = TutorialPatchCodec.decodeRawPixelFrame(baseBytes) ?: return@withContext null

            val px = step.patchX ?: return@withContext null
            val py = step.patchY ?: return@withContext null
            val pw = step.patchW ?: return@withContext null
            val ph = step.patchH ?: return@withContext null
            val enc = if (step.assetEncoding == StepAssetEncoding.ALPHA_PATCH.name) {
                StepAssetEncoding.ALPHA_PATCH
            } else {
                StepAssetEncoding.DIRTY_RECT
            }

            val reconFrame = TutorialPatchCodec.reconstructPatchFrame(baseFrame, stepFrame, enc, px, py, pw, ph)
            val baseBmp = TutorialPatchCodec.pixelFrameToBitmap(baseFrame)
            val reconBmp = TutorialPatchCodec.pixelFrameToBitmap(reconFrame)

            // Dirty-Rect Bounding Box Overlay
            val bboxBmp = reconBmp.copy(Bitmap.Config.ARGB_8888, true).also { bmp ->
                val c = Canvas(bmp)
                val shade = Paint().apply { color = Color.argb(95, 14, 20, 27) }
                // Shade outside bbox slightly to emphasize changed region
                c.drawRect(0f, 0f, bmp.width.toFloat(), py.toFloat(), shade)
                c.drawRect(0f, (py + ph).toFloat(), bmp.width.toFloat(), bmp.height.toFloat(), shade)
                c.drawRect(0f, py.toFloat(), px.toFloat(), (py + ph).toFloat(), shade)
                c.drawRect((px + pw).toFloat(), py.toFloat(), bmp.width.toFloat(), (py + ph).toFloat(), shade)
                val stroke = Paint().apply {
                    style = Paint.Style.STROKE
                    color = Color.rgb(255, 202, 40)
                    strokeWidth = (maxOf(bmp.width, bmp.height) * 0.006f).coerceAtLeast(3f)
                }
                c.drawRect(px.toFloat(), py.toFloat(), (px + pw).toFloat(), (py + ph).toFloat(), stroke)
            }

            // Checkerboard Alpha-Mask view showing transparent sentinel pixels vs changed ARGB pixels
            val alphaBmp = Bitmap.createBitmap(stepFrame.width, stepFrame.height, Bitmap.Config.ARGB_8888)
            val tile = maxOf(8, minOf(stepFrame.width, stepFrame.height) / 16)
            val outPx = IntArray(stepFrame.width * stepFrame.height)
            var idx = 0
            var transparentCount = 0
            for (y in 0 until stepFrame.height) {
                for (x in 0 until stepFrame.width) {
                    val p = stepFrame.pixels[idx]
                    if (enc == StepAssetEncoding.ALPHA_PATCH && p == TutorialPatchCodec.TRANSPARENT_SENTINEL) {
                        transparentCount++
                        val checker = ((x / tile) + (y / tile)) % 2 == 0
                        outPx[idx] = if (checker) Color.rgb(34, 46, 60) else Color.rgb(20, 28, 38)
                    } else {
                        outPx[idx] = p
                    }
                    idx++
                }
            }
            alphaBmp.setPixels(outPx, 0, stepFrame.width, 0, 0, stepFrame.width, stepFrame.height)
            val sparsePct = if (outPx.isNotEmpty()) (transparentCount * 100) / outPx.size else 0

            PatchVisualDebugFrames(
                stepTitle = step.stepTitle,
                baseKeyframe = baseBmp,
                reconstructed = reconBmp,
                bboxOverlay = bboxBmp,
                alphaMaskCheckerboard = alphaBmp,
                caption = "${enc.name}: bbox ($px,$py) ${pw}×${ph}px · ${stepBytes.size} B · $sparsePct% transparent sentinel",
            )
        }
    }

    fun pickBitmapForMode(frames: PatchVisualDebugFrames, mode: PatchVisualMode): Bitmap? = when (mode) {
        PatchVisualMode.RECONSTRUCTED -> frames.reconstructed
        PatchVisualMode.BASE_KEYFRAME -> frames.baseKeyframe
        PatchVisualMode.BBOX_OVERLAY -> frames.bboxOverlay
        PatchVisualMode.ALPHA_MASK -> frames.alphaMaskCheckerboard
    }
}
