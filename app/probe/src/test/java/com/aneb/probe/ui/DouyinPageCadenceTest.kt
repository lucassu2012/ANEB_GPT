package com.aneb.probe.ui

import org.junit.Assert.*
import org.junit.Test

class DouyinPageCadenceTest {
    @Test fun cadenceWaitsForMountedPageAndNeverCatchesUpBySkippingWorks() {
        for (s in listOf(1,3,5,10)) {
            val p = DouyinPageCadence(3)
            p.select(s, 0)
            assertFalse(p.advance(99999)); p.mounted(100)
            assertFalse(p.advance(99+s*1000L)); assertTrue(p.advance(100+s*1000L))
            assertEquals(1,p.index); assertFalse(p.advance(99999)); assertFalse(p.advance(99999,true))
            p.mounted(99999); assertTrue(p.advance(99999,true)); assertEquals(2,p.index)
            p.mounted(100000); assertTrue(p.advance(100001,true)); assertEquals(0,p.index)
        }
    }
    @Test fun changingIntervalRearmsWithoutRestartAndManualHasNoTimer() {
        val p = DouyinPageCadence(3); p.mounted(0); p.select(10,4000)
        assertFalse(p.advance(10000)); p.select(0,10001); assertFalse(p.advance(90000))
        assertTrue(p.advance(90000,true))
        val single=DouyinPageCadence(1); single.mounted(0); assertFalse(single.advance(90000,true))
    }
}
