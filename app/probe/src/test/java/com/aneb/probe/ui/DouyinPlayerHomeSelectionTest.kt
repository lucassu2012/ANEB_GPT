package com.aneb.probe.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DouyinPlayerHomeSelectionTest {
    @Test fun defaultSelectionDoesNotLoadOrResumeAnyWork() {
        for (candidate in HomeAppScenario.entries) {
            assertFalse(candidate.showsOfficialPlayer(explicitChoice = null, running = false))
        }
    }

    @Test fun onlyTheExplicitCurrentDouyinSelectionMayMountThePanel() {
        for (current in HomeAppScenario.entries) for (selected in HomeAppScenario.entries) {
            assertEquals(current == HomeAppScenario.DOUYIN_SWIPE && selected == current,
                current.showsOfficialPlayer(selected, running = false))
            assertFalse(current.showsOfficialPlayer(selected, running = true))
        }
        assertTrue(HomeAppScenario.DOUYIN_SWIPE.caption.contains("固定作品"))
    }
}
