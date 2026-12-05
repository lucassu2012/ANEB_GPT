package com.aneb.probe.ui

import com.aneb.probe.ott.OttScenarioCatalog
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DouyinPlayerHomeSelectionTest {

    @Test
    fun internalDouyinFixedWorksOnlyShowsOnDebugOrPrototypeEngineering() {
        assertFalse(shouldShowInternalDouyinFixedWorks(isPrototypeEngineering = false, isDebug = false))
        assertTrue(shouldShowInternalDouyinFixedWorks(isPrototypeEngineering = true, isDebug = false))
        assertTrue(shouldShowInternalDouyinFixedWorks(isPrototypeEngineering = false, isDebug = true))
        assertTrue(shouldShowInternalDouyinFixedWorks(isPrototypeEngineering = true, isDebug = true))
    }

    @Test
    fun allSixHomeScenariosHaveOttSpecsAndUpdatedCaptions() {
        assertTrue(HomeAppScenario.DOUYIN_SWIPE.caption.contains("上滑刷视频"))
        for (scenario in HomeAppScenario.entries) {
            val spec = OttScenarioCatalog.specFor(scenario)
            assertNotNull(spec)
        }
    }
}
