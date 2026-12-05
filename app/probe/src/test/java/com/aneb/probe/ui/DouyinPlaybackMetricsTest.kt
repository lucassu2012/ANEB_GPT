package com.aneb.probe.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class DouyinPlaybackMetricsTest {
    @Test fun totalsUseAnchoredCounterDifferenceAndFreezeAtStop() {
        var rx = 200L; var tx = 80L
        val m = DouyinPlaybackByteMeter({ rx }, { tx })
        assertEquals(DouyinPlaybackTotals(), m.sample())
        assertEquals(DouyinPlaybackTotals(0, 0), m.begin())
        rx += 279; tx += 13
        assertEquals(DouyinPlaybackTotals(279, 13), m.sample())
        rx += 984
        assertEquals(DouyinPlaybackTotals(1263, 13), m.finish())
        rx += 999
        assertEquals(DouyinPlaybackTotals(1263, 13), m.sample())
        assertEquals(DouyinPlaybackTotals(0, 0), m.begin())
    }
    @Test fun unsupportedDirectionAndCounterRollbackNeverInventWholeWindowTotals() {
        var rx = -1L; var tx = 50L
        val m = DouyinPlaybackByteMeter({ rx }, { tx })
        assertEquals(DouyinPlaybackTotals(null, 0), m.begin())
        rx = 500; tx = 120
        assertEquals(DouyinPlaybackTotals(null, 70), m.sample())
        tx = 90 // Above baseline but below last observation: counter continuity lost.
        assertEquals(DouyinPlaybackTotals(), m.sample())
        tx = 900
        assertEquals(DouyinPlaybackTotals(), m.finish())
    }
    @Test fun accessDeniedRemainsMissingForThatDirectionOnly() {
        val m = DouyinPlaybackByteMeter({ throw SecurityException() }, { 10L })
        assertEquals(DouyinPlaybackTotals(null, 0), m.begin())
        assertEquals(DouyinPlaybackTotals(null, 0), m.finish())
    }
}
