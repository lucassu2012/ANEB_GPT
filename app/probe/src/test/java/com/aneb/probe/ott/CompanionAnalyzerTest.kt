package com.aneb.probe.ott

import com.aneb.probe.ui.HomeAppScenario
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CompanionAnalyzerTest {

    @Test
    fun lowVideoThroughputProducesStallRiskHeadlineWithDisclosure() {
        val spec = OttScenarioCatalog.specFor(HomeAppScenario.DOUYIN_SWIPE)
        val samples = listOf(
            CompanionSamplePoint(1, rxMbps = 1.1, txMbps = 0.2, edgeTcpRttMs = 45.0),
            CompanionSamplePoint(2, rxMbps = 1.4, txMbps = 0.2, edgeTcpRttMs = null),
            CompanionSamplePoint(3, rxMbps = 1.3, txMbps = 0.2, edgeTcpRttMs = 52.0),
        )
        val res = CompanionAnalyzer.summarize(spec, spec.packageName, 3, samples)
        assertTrue(res.stallRiskHeadline.contains("卡顿"))
        assertTrue(res.advice.contains("整机全部进程流量合计"))
        assertTrue(res.rxMbpsP50!! in 1.0..1.5)
    }

    @Test
    fun goodVideoThroughputProducesCalmHeadline() {
        val spec = OttScenarioCatalog.specFor(HomeAppScenario.DOUYIN_SWIPE)
        val samples = listOf(
            CompanionSamplePoint(1, rxMbps = 8.0, txMbps = 0.4, edgeTcpRttMs = 24.0),
            CompanionSamplePoint(2, rxMbps = 9.2, txMbps = 0.4, edgeTcpRttMs = null),
            CompanionSamplePoint(3, rxMbps = 8.6, txMbps = 0.4, edgeTcpRttMs = 26.0),
        )
        val res = CompanionAnalyzer.summarize(spec, spec.packageName, 3, samples)
        assertFalseRiskHeadline(res.stallRiskHeadline)
        assertTrue(res.advice.contains("整机全部进程流量合计"))
    }

    @Test
    fun emptySamplesProduceNaHeadlineAndNullMetrics() {
        val spec = OttScenarioCatalog.specFor(HomeAppScenario.DEEPSEEK_TEXT)
        val res = CompanionAnalyzer.summarize(spec, spec.packageName, 30, emptyList())
        assertEquals("未采到有效整机流量样本", res.stallRiskHeadline)
        assertNull(res.rxMbpsP50)
        assertNull(res.rxMbpsP95)
        assertNull(res.edgeRttP50Ms)
        assertNull(res.edgeJitterMs)
        assertTrue(res.advice.contains("整机全部进程流量合计"))
    }

    @Test
    fun voiceCompanionIncludesEstimatedMosAndScopeLabel() {
        val spec = OttScenarioCatalog.specFor(HomeAppScenario.WECHAT_CALL)
        val samples = listOf(
            CompanionSamplePoint(1, rxMbps = 0.12, txMbps = 0.12, edgeTcpRttMs = 35.0),
            CompanionSamplePoint(2, rxMbps = 0.11, txMbps = 0.10, edgeTcpRttMs = null),
            CompanionSamplePoint(3, rxMbps = 0.13, txMbps = 0.11, edgeTcpRttMs = 38.0),
        )
        val res = CompanionAnalyzer.summarize(spec, spec.packageName, 3, samples)
        assertTrue(res.stallRiskHeadline.contains("MOS"))
        assertTrue(res.stallRiskHeadline.contains("基于边缘 TCP RTT 估算"))
        assertTrue(res.advice.contains("整机全部进程流量合计"))
    }

    private fun assertFalseRiskHeadline(headline: String) {
        org.junit.Assert.assertFalse("Unexpected risk headline: $headline", headline.contains("卡顿"))
        org.junit.Assert.assertFalse("Unexpected risk headline: $headline", headline.contains("偏高"))
    }
}
