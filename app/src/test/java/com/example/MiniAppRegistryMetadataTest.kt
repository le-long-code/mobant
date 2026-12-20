package com.example

import androidx.compose.ui.unit.dp
import com.example.core.designsystem.MobantBreakpoints
import com.example.core.designsystem.MobantLayoutClass
import com.example.core.miniapp.MiniAppId
import com.example.core.miniapp.MiniAppRegistry
import com.example.core.profile.ProfileFeatureGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MiniAppRegistryMetadataTest {

    @Test
    fun allLaunchableMiniAppsHaveAccentPalettesAndUniqueLabels() {
        val launchableModules = MiniAppRegistry.modules.filter { it.descriptor != null }
        assertTrue("Expected launchable mini-apps to be registered", launchableModules.isNotEmpty())

        val lightLabels = mutableSetOf<String>()
        val darkLabels = mutableSetOf<String>()

        for (module in launchableModules) {
            val palette = module.accentPalette
            assertNotNull("Missing accentPalette for ${module.id}", palette)
            palette!!
            assertNotEquals("Fallback label used for ${module.id}", "MOBANT", palette.light.shortLabel)
            assertNotEquals("Fallback label used for ${module.id}", "MOBANT", palette.dark.shortLabel)
            assertTrue("Duplicate light shortLabel '${palette.light.shortLabel}'", lightLabels.add(palette.light.shortLabel))
            assertTrue("Duplicate dark shortLabel '${palette.dark.shortLabel}'", darkLabels.add(palette.dark.shortLabel))
        }
    }

    @Test
    fun pdfAndTextEditorsHaveDedicatedFeatureGroupsAndAccents() {
        val pdfModule = MiniAppRegistry.moduleFor(MiniAppId.PDF_EDITOR)
        val textModule = MiniAppRegistry.moduleFor(MiniAppId.TEXT_EDITOR)

        assertEquals(ProfileFeatureGroup.PDF_EDITOR, pdfModule.featureGroup)
        assertEquals("PDF", pdfModule.accentPalette?.light?.shortLabel)
        assertEquals(ProfileFeatureGroup.FILES, textModule.featureGroup)
        assertEquals("Text", textModule.accentPalette?.light?.shortLabel)
    }

    @Test
    fun layoutBreakpointsClassifyConsistently() {
        assertEquals(MobantLayoutClass.Compact, MobantBreakpoints.layoutClassFor(390.dp))
        assertEquals(MobantLayoutClass.Compact, MobantBreakpoints.layoutClassFor(599.dp))
        assertEquals(MobantLayoutClass.Medium, MobantBreakpoints.layoutClassFor(600.dp))
        assertEquals(MobantLayoutClass.Medium, MobantBreakpoints.layoutClassFor(839.dp))
        assertEquals(MobantLayoutClass.Expanded, MobantBreakpoints.layoutClassFor(840.dp))
        assertEquals(MobantLayoutClass.Expanded, MobantBreakpoints.layoutClassFor(1280.dp))
        assertTrue(MobantBreakpoints.isSplitPane(720.dp))
        assertTrue(!MobantBreakpoints.isSplitPane(719.dp))
    }
}
