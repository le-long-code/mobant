package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.core.miniapp.MiniAppId
import com.example.core.miniapp.MiniAppRegistry
import com.example.data.storage.WorkspaceStorageEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MobantWorkspaceTest {

    @Test
    fun `miniAppRegistry includes camera files and docs`() {
        val ids = MiniAppRegistry.registeredMiniApps.map { it.id }
        assertTrue(ids.contains(MiniAppId.CAMERA))
        assertTrue(ids.contains(MiniAppId.FILES))
        assertTrue(ids.contains(MiniAppId.DOCS))
    }

    @Test
    fun `workspace storage creates folders writes reads and blocks traversal`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = WorkspaceStorageEngine(context)

        val folders = engine.ensureDefaultFolders()
        assertTrue(folders.contains(WorkspaceStorageEngine.FOLDER_CAPTURES))
        assertTrue(folders.contains(WorkspaceStorageEngine.FOLDER_QR_SCANS))

        val written = engine.writeTextFile(WorkspaceStorageEngine.FOLDER_NOTES, "spec.json", "{\"ok\":true}")
        val relPath = engine.relativePathFor(written)
        assertEquals("{\"ok\":true}", engine.readTextFile(relPath))

        assertThrows(IllegalArgumentException::class.java) {
            engine.resolveFile("../../etc/passwd")
        }
    }

    @Test
    fun `app_name matches MOBANT`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("MOBANT", context.getString(R.string.app_name))
    }
}
