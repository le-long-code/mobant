package com.example

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.example.core.di.AppContainer
import com.example.core.miniapp.MiniAppController
import com.example.data.export.TutorialExportFormat
import com.example.data.export.TutorialPdfExportOptions
import com.example.data.local.PinnedFolderEntity
import com.example.ui.files.SafFilesUiState
import com.example.ui.viewmodel.FileSourceMode
import com.example.ui.viewmodel.MobantViewModel
import com.example.ui.viewmodel.TutorialUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase5ControllersTest {

    @After
    fun tearDown() {
        AppContainer.resetForTesting()
    }

    private fun awaitCondition(timeoutMs: Long = 5_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!predicate() && System.currentTimeMillis() < deadline) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(15)
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue("Condition was not met within ${timeoutMs}ms", predicate())
    }

    @Test
    fun controllersImplementMiniAppControllerContract() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = MobantViewModel(app)

        val safController: MiniAppController<SafFilesUiState> = vm.safFilesController
        val tutorialsController: MiniAppController<TutorialUiState> = vm.tutorialsController

        assertNull(safController.uiState.value.selectedSafTree)
        assertNull(tutorialsController.uiState.value.selectedProject)
        assertNull(vm.safFilesController.currentFolderUriOrNull())
    }

    @Test
    fun safFilesControllerUpdatesTreeAndSourceMode() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = MobantViewModel(app)
        val collectorScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        collectorScope.launch { vm.uiState.collect {} }
        try {
            val folder = PinnedFolderEntity(
                treeUri = "content://example.provider/tree/docs",
                displayName = "Docs",
                pinnedAtEpochMs = 1_000L,
            )

            vm.openSafTree(folder)

            awaitCondition {
                vm.uiState.value.fileSourceMode == FileSourceMode.SAF_TREE &&
                    vm.uiState.value.selectedSafTree?.treeUri == folder.treeUri
            }

            assertEquals(FileSourceMode.SAF_TREE, vm.uiState.value.fileSourceMode)
            assertEquals(folder.treeUri, vm.safFilesController.currentFolderUriOrNull())
            assertEquals(folder.treeUri, vm.uiState.value.selectedSafTree?.treeUri)
            assertTrue(vm.uiState.value.safBreadcrumb.isEmpty())
        } finally {
            collectorScope.cancel()
        }
    }

    @Test
    fun tutorialsControllerUpdatesSearchAndExportOptions() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val vm = MobantViewModel(app)
        val collectorScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        collectorScope.launch { vm.tutorialsController.uiState.collect {} }
        try {
            val updatedOptions = TutorialPdfExportOptions(
                exportFormat = TutorialExportFormat.ZIP_ARCHIVE,
                embedRepoPayload = false,
            )
            vm.setTutorialSearchQuery("login")
            vm.updatePdfExportOptions(updatedOptions)

            awaitCondition {
                vm.tutorialsController.uiState.value.stepSearchQuery == "login" &&
                    vm.tutorialsController.uiState.value.exportOptions == updatedOptions
            }

            assertEquals("login", vm.tutorialsController.uiState.value.stepSearchQuery)
            assertEquals(updatedOptions, vm.tutorialsController.uiState.value.exportOptions)
        } finally {
            collectorScope.cancel()
        }
    }
}
