package com.aneb.probe.ott

import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceQualityTest {

    @Test
    fun eModelMatchesItuG107Expectations() {
        val r100 = VoiceQuality.rFactor(effectiveOneWayDelayMs = 100.0, lossRatePct = 0.0)
        val mos100 = VoiceQuality.mosScore(r100)
        assertTrue("Expected MOS at d=100, loss=0 in [4.3, 4.4], got $mos100", mos100 in 4.30..4.42)

        val r300 = VoiceQuality.rFactor(effectiveOneWayDelayMs = 300.0, lossRatePct = 0.0)
        val mos300 = VoiceQuality.mosScore(r300)
        assertTrue("Expected MOS at d=300 < 4.0, got $mos300", mos300 < 4.0)

        val rLoss5 = VoiceQuality.rFactor(effectiveOneWayDelayMs = 100.0, lossRatePct = 5.0)
        val mosLoss5 = VoiceQuality.mosScore(rLoss5)
        assertTrue("Expected MOS at 5% loss to drop sharply (< 2.5), got $mosLoss5", mosLoss5 < 2.5)
    }

    @Test
    fun effectiveOneWayDelayFollowsR10AndMinimumJitterBuffer() {
        assertNull(VoiceQuality.effectiveOneWayDelayMs(null, 15.0))
        // RTT=80 (one-way 40) + 20 codec + max(20, 2*5)=20 -> 80ms
        val lowJit = VoiceQuality.effectiveOneWayDelayMs(80.0, 5.0)!!
        assertTrue(lowJit in 79.9..80.1)
        // RTT=80 (40) + 20 + 2*30 (60) -> 120ms
        val highJit = VoiceQuality.effectiveOneWayDelayMs(80.0, 30.0)!!
        assertTrue(highJit in 119.9..120.1)
    }
}
