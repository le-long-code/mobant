package com.example

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.example.core.di.AppContainer
import com.example.ui.viewmodel.MobantViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CoreArchitecturePhase3Test {

    @Test
    fun appContainerReturnsSharedRepositorySingletons() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val first = AppContainer.get(app)
        val second = AppContainer.get(app)

        assertSame(first, second)
        assertSame(first.mobantRepository, second.mobantRepository)
        assertSame(first.tutorialRepository, second.tutorialRepository)
    }

    @Test
    fun mobantViewModelSharesAppContainerAndExtractedControllers() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val viewModel = MobantViewModel(app)

        assertSame(AppContainer.get(app).mobantRepository, viewModel.repository)
        assertSame(AppContainer.get(app).tutorialRepository, viewModel.tutorialRepository)
        assertEquals(false, viewModel.archiveController.uiState.value.isUnzipping)
        assertEquals(false, viewModel.batchImageController.uiState.value.isBatchProcessing)
    }
}
