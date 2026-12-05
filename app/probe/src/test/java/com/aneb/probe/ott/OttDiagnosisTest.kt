package com.aneb.probe.ott

import com.aneb.probe.ui.HomeAppScenario
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OttDiagnosisTest {

    @Test
    fun scoringCurvesAreMonotonicAndRespectNull() {
        assertNull(OttThresholds.scoreLowerBetter(null, 50.0, 120.0, 220.0))
        val sFast = OttThresholds.scoreLowerBetter(25.0, 50.0, 120.0, 220.0)!!
        val sMid = OttThresholds.scoreLowerBetter(85.0, 50.0, 120.0, 220.0)!!
        val sSlow = OttThresholds.scoreLowerBetter(260.0, 50.0, 120.0, 220.0)!!
        assertTrue(sFast > sMid && sMid > sSlow && sFast >= 85.0 && sSlow < 20.0)

        val hGood = OttThresholds.scoreHigherBetter(5.0, 3.0, 2.0, 1.0)!!
        val hPoor = OttThresholds.scoreHigherBetter(0.6, 3.0, 2.0, 1.0)!!
        assertTrue(hGood >= 85.0 && hPoor < 20.0)
    }

    @Test
    fun edgeUnreachableForcesPoorGradeAndLeadingBottleneck() {
        val spec = OttScenarioCatalog.specFor(HomeAppScenario.DEEPSEEK_TEXT)
        val deadEdge = EdgeProbeSummary(
            hosts = spec.edgeHosts.map {
                EdgeHostResult(it.host, it.role, status = EdgeHostStatus.DNS_FAIL)
            },
            reachableCount = 0,
            totalCount = 3,
        )
        val eval = OttDiagnosis.evaluate(spec = spec, edge = deadEdge)
        assertEquals(OttGrade.POOR, eval.grade)
        assertEquals(OttBottleneckKind.EDGE_UNREACHABLE, eval.bottlenecks.first().kind)
        assertTrue(eval.recommendations.isNotEmpty())
    }

    @Test
    fun degradedDouyinDifferentiatesWifi24VsCellularAdvice() {
        val spec = OttScenarioCatalog.specFor(HomeAppScenario.DOUYIN_SWIPE)
        val edge = EdgeProbeSummary(
            hosts = spec.edgeHosts.map { EdgeHostResult(it.host, it.role, status = EdgeHostStatus.OK, warmRttP50Ms = 150.0) },
            reachableCount = 3,
            totalCount = 3,
            firstDnsMs = 30.0,
            tcpMsP50 = 40.0,
            tlsMsP50 = 50.0,
            warmRttP50Ms = 150.0,
            warmJitterMs = 22.0,
        )
        val video = VideoStreamMetrics(
            avgMbps = 1.4,
            peakMbps = 2.0,
            rttP50Ms = 135.0,
            jitterMs = 40.0,
            firstFrameMs = 2_100.0,
            avgSwipeTtffMs = 2_300.0,
            stallCount = 3,
            totalStallMs = 3_600L,
            stallRatio = 0.09,
            swipeCount = 5,
            dominantTierLabel = "720P",
            targetBitrateMbps = 2.5,
        )

        val wifi24 = OttDiagnosis.evaluate(
            spec, edge, video = video,
            networkContext = NetworkContextSnapshot(transport = "WIFI", wifiBandLabel = "2.4 GHz", wifiRssiDbm = -68),
        )
        assertTrue(wifi24.bottlenecks.any { it.kind == OttBottleneckKind.DOWNLINK_INSUFFICIENT })
        assertTrue(wifi24.bottlenecks.any { it.kind == OttBottleneckKind.VIDEO_REBUFFERING })
        assertTrue(wifi24.recommendations.any { it.contains("5 GHz") })

        val cell4g = OttDiagnosis.evaluate(
            spec, edge, video = video,
            networkContext = NetworkContextSnapshot(transport = "CELLULAR", cellularGenLabel = "4G"),
        )
        assertTrue(cell4g.recommendations.any { it.contains("4G") || it.contains("5G") })
    }

    @Test
    fun summarizeCheckupProducesOverallMatrixAndTopRecommendations() {
        val items = listOf(
            OttCheckupItem("DEEPSEEK_TEXT", "DeepSeek", "文本问答", OttCategory.AI_CHAT, OttGrade.EXCELLENT, 92.0, "ok"),
            OttCheckupItem("DOUBAO_TEXT", "豆包", "文本问答", OttCategory.AI_CHAT, OttGrade.GOOD, 82.0, "ok"),
            OttCheckupItem("DOUYIN_SWIPE", "抖音", "上滑刷视频", OttCategory.SHORT_VIDEO, OttGrade.POOR, 40.0, "low", topBottleneck = OttBottleneckKind.DOWNLINK_INSUFFICIENT),
            OttCheckupItem("HONGGUO_PLAY", "红果短剧", "选集播放", OttCategory.SHORT_VIDEO, OttGrade.FAIR, 60.0, "rebuff", topBottleneck = OttBottleneckKind.VIDEO_REBUFFERING),
            OttCheckupItem("DOUBAO_VOICE", "豆包", "AI 语音对话", OttCategory.LIVE_VOICE, OttGrade.GOOD, 79.0, "ok"),
            OttCheckupItem("WECHAT_CALL", "微信", "一对一语音通话", OttCategory.LIVE_VOICE, OttGrade.FAIR, 58.0, "jit", topBottleneck = OttBottleneckKind.VOICE_DELAY_EXCEEDED),
        )
        val summary = OttDiagnosis.summarizeCheckup(items, NetworkContextSnapshot("WIFI", wifiBandLabel = "5 GHz", wifiRssiDbm = -76))
        assertEquals(OttGrade.FAIR, summary.overallGrade)
        assertTrue(summary.headline.contains("6 项完成"))
        assertEquals(3, summary.topRecommendations.size)
    }

    @Test
    fun l3MetricsDoNotAlterScoreAndDiagnoseModelSideQueue() {
        val spec = OttScenarioCatalog.specFor(HomeAppScenario.DEEPSEEK_TEXT)
        val goodEdge = EdgeProbeSummary(
            hosts = spec.edgeHosts.map { EdgeHostResult(it.host, it.role, status = EdgeHostStatus.OK, warmRttP50Ms = 30.0) },
            reachableCount = 3,
            totalCount = 3,
            firstDnsMs = 20.0,
            tcpMsP50 = 25.0,
            tlsMsP50 = 35.0,
            warmRttP50Ms = 30.0,
            warmJitterMs = 8.0,
        )
        val goodAi = AiChatMetrics(
            roundsCompleted = 3,
            roundsPlanned = 3,
            uploadMsMedian = 15.0,
            uploadMbps = 2.2,
            networkTtftP50Ms = 220.0,
            itlMedianMs = 28.0,
            itlP95Ms = 60.0,
            stallCount = 0,
            actualRateTps = 35.0,
            targetRateTps = 36.0,
            rateAchievementRatio = 0.97,
        )
        val withoutL3 = OttDiagnosis.evaluate(spec, goodEdge, aiChat = goodAi)
        val slowL3 = RealModelApiMetrics(
            presetId = "deepseek",
            model = "deepseek-chat",
            ttftMs = 3_200.0,
            tokensPerSec = 24.0,
            itlP95Ms = 95.0,
            httpCode = 200,
            statusNote = "HTTP 200",
        )
        val withL3 = OttDiagnosis.evaluate(spec, goodEdge, aiChat = goodAi, realModelApi = slowL3)

        assertEquals(withoutL3.score!!, withL3.score!!, 1e-6)
        assertEquals(withoutL3.grade, withL3.grade)
        val l3Rows = withL3.kpis.filter { it.scopeLayer == ClaimScopeLayer.REAL_MODEL_API }
        assertTrue(l3Rows.any { it.id == "l3_ttft" } && l3Rows.any { it.id == "l3_tps" })
        assertTrue(withL3.bottlenecks.any { it.kind == OttBottleneckKind.MODEL_SIDE_SLOW })
    }

    @Test
    fun missingL2YieldsNaGradeAndNoScore() {
        val spec = OttScenarioCatalog.specFor(HomeAppScenario.DEEPSEEK_TEXT)
        val okEdge = EdgeProbeSummary(
            hosts = spec.edgeHosts.map { EdgeHostResult(it.host, it.role, status = EdgeHostStatus.OK, warmRttP50Ms = 30.0) },
            reachableCount = 3,
            totalCount = 3,
            firstDnsMs = 20.0,
            tcpMsP50 = 25.0,
            tlsMsP50 = 35.0,
            warmRttP50Ms = 30.0,
            warmJitterMs = 8.0,
        )
        val eval = OttDiagnosis.evaluate(spec, okEdge, aiChat = null)
        assertNull(eval.score)
        assertEquals(OttGrade.NA, eval.grade)
        assertTrue(eval.headline.contains("L2 回放未完成"))
        assertTrue(eval.recommendations.none { it.contains("完全满足") })
    }
}
