package com.example

import com.example.core.designsystem.MobantLayoutClass
import com.example.core.miniapp.MiniAppCategory
import com.example.core.miniapp.MiniAppId
import com.example.core.miniapp.MiniAppNavigationPolicy
import com.example.core.miniapp.MiniAppRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MiniAppNavigationPolicyTest {

    private val middleModules = MiniAppRegistry.registeredMiniApps.map { MiniAppRegistry.moduleFor(it.id) }

    @Test
    fun capsPersistentNavSlotsPerLayoutClass() {
        val compact = MiniAppNavigationPolicy.allocateSlots(
            orderedMiddleModules = middleModules,
            layoutClass = MobantLayoutClass.Compact,
            activeMiniApp = MiniAppId.HUB,
        )
        assertEquals(2, compact.visibleMiddleModules.size)
        assertEquals(middleModules.size - 2, compact.overflowModules.size)

        val medium = MiniAppNavigationPolicy.allocateSlots(
            orderedMiddleModules = middleModules,
            layoutClass = MobantLayoutClass.Medium,
            activeMiniApp = MiniAppId.HUB,
        )
        assertEquals(3, medium.visibleMiddleModules.size)
        assertEquals(middleModules.size - 3, medium.overflowModules.size)

        val expanded = MiniAppNavigationPolicy.allocateSlots(
            orderedMiddleModules = middleModules,
            layoutClass = MobantLayoutClass.Expanded,
            activeMiniApp = MiniAppId.HUB,
        )
        assertEquals(4, expanded.visibleMiddleModules.size)
        assertEquals(middleModules.size - 4, expanded.overflowModules.size)
    }

    @Test
    fun marksOverflowActiveAndRollsUpBadges() {
        val hiddenModule = middleModules.last()
        val visibleModule = middleModules.first()

        val activeInOverflow = MiniAppNavigationPolicy.allocateSlots(
            orderedMiddleModules = middleModules,
            layoutClass = MobantLayoutClass.Compact,
            activeMiniApp = hiddenModule.id,
            badgeCheck = { it.id == hiddenModule.id },
        )
        assertTrue(activeInOverflow.isActiveInOverflow)
        assertTrue(activeInOverflow.hasOverflowBadge)

        val activeInVisible = MiniAppNavigationPolicy.allocateSlots(
            orderedMiddleModules = middleModules,
            layoutClass = MobantLayoutClass.Compact,
            activeMiniApp = visibleModule.id,
            badgeCheck = { it.id == visibleModule.id },
        )
        assertFalse(activeInVisible.isActiveInOverflow)
        assertFalse(activeInVisible.hasOverflowBadge)
    }

    @Test
    fun allCategoriesHaveRegisteredLaunchableMiniApps() {
        val usedCategories = middleModules.map { it.category }.toSet()
        assertEquals(MiniAppCategory.entries.toSet(), usedCategories)
    }
}
