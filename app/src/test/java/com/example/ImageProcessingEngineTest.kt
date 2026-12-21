package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.example.data.image.ImageEditorSource
import com.example.data.image.ImageProcessingEngine
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ImageProcessingEngineTest {

    @Test
    fun `loadBitmap decodes valid local image and reads original dimensions`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val tempFile = File.createTempFile("editor_test_", ".png", context.cacheDir)
        try {
            val sourceBmp = Bitmap.createBitmap(160, 90, Bitmap.Config.ARGB_8888).apply {
                eraseColor(Color.CYAN)
            }
            tempFile.outputStream().use { out ->
                sourceBmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            sourceBmp.recycle()

            val source = ImageEditorSource.LocalFile(file = tempFile, displayName = tempFile.name)
            val dims = ImageProcessingEngine.readOriginalDimensions(context, source)
            val loaded = ImageProcessingEngine.loadBitmap(context, source, maxEdge = 1280)

            assertEquals(160 to 90, dims)
            assertNotNull(loaded)
            assertEquals(160, loaded!!.width)
            assertEquals(90, loaded.height)
            loaded.recycle()
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun `loadBitmap returns null for missing and invalid files`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val missingFile = File(context.cacheDir, "does_not_exist_${System.nanoTime()}.png")
        assertNull(
            ImageProcessingEngine.loadBitmap(
                context = context,
                source = ImageEditorSource.LocalFile(file = missingFile),
            ),
        )

        val corruptFile = File.createTempFile("editor_corrupt_", ".jpg", context.cacheDir)
        try {
            corruptFile.writeText("not an image")
            assertNull(
                ImageProcessingEngine.loadBitmap(
                    context = context,
                    source = ImageEditorSource.LocalFile(file = corruptFile),
                ),
            )
        } finally {
            corruptFile.delete()
        }
    }
}
