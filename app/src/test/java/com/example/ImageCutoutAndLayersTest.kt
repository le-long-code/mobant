package com.example

import android.graphics.Bitmap
import android.graphics.Color
import com.example.data.image.CutoutBrushConfig
import com.example.data.image.CutoutWandConfig
import com.example.data.image.EditorLayer
import com.example.data.image.EditorLayerType
import com.example.data.image.ImageCutoutEngine
import com.example.data.image.ImageEditRecipe
import com.example.data.image.ImageEditRecipeCodec
import com.example.data.image.ImageLayerCompositor
import com.example.data.image.LayerBlendMode
import com.example.data.image.NormalizedPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImageCutoutAndLayersTest {

    @Test
    fun `ImageEditRecipeCodec round-trips layers, blend modes, masks, and activeLayerId`() {
        val original = ImageEditRecipe(
            layers = listOf(
                EditorLayer(
                    id = "bg_1",
                    name = "Studio Teal",
                    type = EditorLayerType.SOLID_COLOR,
                    solidColorArgb = Color.rgb(0, 104, 118),
                    opacity = 0.85f,
                    blendMode = LayerBlendMode.NORMAL,
                ),
                EditorLayer(
                    id = "img_1",
                    name = "Subject Cutout",
                    type = EditorLayerType.IMAGE,
                    isBaseImage = true,
                    maskRelativePath = "auto_mask_123.png",
                    maskInverted = false,
                    maskEnabled = true,
                    opacity = 0.92f,
                    blendMode = LayerBlendMode.MULTIPLY,
                    offsetX = 0.12f,
                    offsetY = -0.05f,
                    scale = 1.25f,
                    rotationDegrees = 15f,
                    flipHorizontal = true,
                ),
            ),
            activeLayerId = "img_1",
        )

        val encoded = ImageEditRecipeCodec.encode(original)
        val decoded = ImageEditRecipeCodec.decode(encoded)

        assertEquals(2, decoded.layers.size)
        assertEquals("img_1", decoded.activeLayerId)
        assertTrue(decoded.hasAnyCutoutMask)
        assertFalse(decoded.isPristine)

        val subject = decoded.layers[1]
        assertEquals("auto_mask_123.png", subject.maskRelativePath)
        assertEquals(LayerBlendMode.MULTIPLY, subject.blendMode)
        assertEquals(0.92f, subject.opacity, 0.001f)
        assertEquals(1.25f, subject.scale, 0.001f)
        assertEquals(15f, subject.rotationDegrees, 0.001f)
        assertTrue(subject.flipHorizontal)
    }

    @Test
    fun `ImageEditRecipeCodec remains backward-compatible with legacy JSON without layers`() {
        val legacyJson = """{"filterPreset":"NOIR","filterIntensity":0.8}"""
        val decoded = ImageEditRecipeCodec.decode(legacyJson)
        assertTrue(decoded.layers.isEmpty())
        assertEquals("NOIR", decoded.filterPreset.name)
    }

    @Test
    fun `applyMagicWandToMask removes contiguous matching background while keeping subject`() {
        val bmp = Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.WHITE)
            // Draw centered blue subject square 12..27
            for (y in 12..27) {
                for (x in 12..27) {
                    setPixel(x, y, Color.BLUE)
                }
            }
        }
        val mask = ImageCutoutEngine.applyMagicWandToMask(
            source = bmp,
            existingMask = null,
            normX = 0.05f,
            normY = 0.05f,
            config = CutoutWandConfig(tolerance = 0.15f, contiguous = true, feather = 0f),
        )

        assertEquals(0, Color.alpha(mask.getPixel(2, 2)))
        assertEquals(255, Color.alpha(mask.getPixel(20, 20)))

        val masked = ImageCutoutEngine.applyMaskToBitmap(bmp, mask)
        val trimmed = ImageCutoutEngine.trimTransparentBounds(masked, paddingPx = 2)
        // Subject is 16x16, plus 2px padding on each side = 20x20
        assertEquals(20, trimmed.width)
        assertEquals(20, trimmed.height)

        bmp.recycle()
        mask.recycle()
        masked.recycle()
        trimmed.recycle()
    }

    @Test
    fun `applyBrushStrokeToMask erases and restores alpha cleanly`() {
        val initial = ImageCutoutEngine.createOpaqueMask(60, 60)
        val afterErase = ImageCutoutEngine.applyBrushStrokeToMask(
            existingMask = initial,
            points = listOf(NormalizedPoint(0.5f, 0.5f)),
            brush = CutoutBrushConfig(radiusFraction = 0.12f, hardness = 0.9f),
            isErase = true,
        )
        assertEquals(0, Color.alpha(afterErase.getPixel(30, 30)))
        assertEquals(255, Color.alpha(afterErase.getPixel(2, 2)))

        val afterKeep = ImageCutoutEngine.applyBrushStrokeToMask(
            existingMask = afterErase,
            points = listOf(NormalizedPoint(0.5f, 0.5f)),
            brush = CutoutBrushConfig(radiusFraction = 0.12f, hardness = 0.9f),
            isErase = false,
        )
        assertEquals(255, Color.alpha(afterKeep.getPixel(30, 30)))

        initial.recycle()
        afterErase.recycle()
        afterKeep.recycle()
    }

    @Test
    fun `ImageLayerCompositor renders backdrop behind cutout and isolates cutout layer for export`() {
        val base = Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.RED)
        }
        val mask = Bitmap.createBitmap(40, 40, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.TRANSPARENT)
            for (y in 10..29) {
                for (x in 10..29) setPixel(x, y, Color.WHITE)
            }
        }
        val recipe = ImageEditRecipe(
            layers = listOf(
                EditorLayer(
                    id = "bg",
                    name = "Green Backdrop",
                    type = EditorLayerType.SOLID_COLOR,
                    solidColorArgb = Color.GREEN,
                ),
                EditorLayer(
                    id = "subject",
                    name = "Red Subject",
                    type = EditorLayerType.IMAGE,
                    isBaseImage = true,
                    maskRelativePath = "m.png",
                ),
            ),
            activeLayerId = "subject",
        )

        val composited = ImageLayerCompositor.composite(
            gradedBase = base,
            recipe = recipe,
            resolveMaskBitmap = { if (it == "m.png") mask else null },
        )
        // Corner shows green backdrop; center shows red subject
        assertEquals(Color.GREEN, composited.getPixel(2, 2))
        assertEquals(Color.RED, composited.getPixel(20, 20))

        val isolated = ImageLayerCompositor.composite(
            gradedBase = base,
            recipe = recipe,
            resolveMaskBitmap = { if (it == "m.png") mask else null },
            isolateLayerId = "subject",
        )
        // Isolated cutout keeps transparency in corners and red in center
        assertEquals(0, Color.alpha(isolated.getPixel(2, 2)))
        assertEquals(Color.RED, isolated.getPixel(20, 20))

        base.recycle()
        mask.recycle()
        composited.recycle()
        isolated.recycle()
    }
}
