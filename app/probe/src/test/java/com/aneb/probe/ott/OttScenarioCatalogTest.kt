package com.aneb.probe.ott

import com.aneb.probe.ui.HomeAppScenario
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OttScenarioCatalogTest {

    @Test
    fun allSixHomeScenariosRegisteredWithValidEdgeHosts() {
        assertEquals(6, OttScenarioCatalog.specs.size)
        val covered = OttScenarioCatalog.specs.map { it.homeScenario }.toSet()
        assertEquals(HomeAppScenario.entries.toSet(), covered)

        val forbiddenHosts = setOf(
            "api.doubao.com",
            "www.hongguoduanju.com",
            "is.snssdk.com",
            "long.weixin.qq.com",
            "short.weixin.qq.com",
        )
        for (spec in OttScenarioCatalog.specs) {
            assertTrue("${spec.id} must have >= 3 edge hosts", spec.edgeHosts.size >= 3)
            for (h in spec.edgeHosts) {
                assertFalse("Forbidden/unverified host ${h.host}", h.host in forbiddenHosts)
            }
        }
    }

    @Test
    fun hongguoExplicitlyMarksSharedByteDanceEdges() {
        val hg = OttScenarioCatalog.specFor(HomeAppScenario.HONGGUO_PLAY)
        assertEquals("字节跳动共用边缘", hg.edgeScopeNote)
        assertTrue(hg.edgeHosts.all { it.isSharedParentEdge })
    }

    @Test
    fun voiceSessionPlansFitRealtimeSimServerLimits() {
        val voiceSpecs = OttScenarioCatalog.specs
            .mapNotNull { it.simulation as? OttScenarioCatalog.SimulationSpec.Voice }
        assertEquals(2, voiceSpecs.size)
        for (vs in voiceSpecs) {
            val plan = vs.buildSessionPlan(seed = 42L)
            assertTrue(plan.turns.size in 1..32)
            val totalFrames = plan.turns.sumOf { it.uplinkFrames + it.plannedDownlinkFrames }
            assertTrue("Total frames $totalFrames must be <= 10000", totalFrames <= 10_000)
            for (t in plan.turns) {
                assertTrue(t.uplinkFrameBytes in 1..4096)
                assertTrue(t.downlinkFrameBytes in 1..4096)
                assertTrue(t.responseWaitMs in 0..5000)
                assertTrue(t.startAfterPreviousMs in 0..10_000)
                assertFalse(t.interrupted)
            }
        }
    }

    @Test
    fun claimScopeDisclosuresAreHonestAndMatchSpec() {
        val comp = ClaimScopeLayer.COMPANION_PASSIVE
        assertNotNull(comp.disclosure)
        assertTrue(comp.disclosure.contains("整机全部进程流量合计"))
        assertTrue(ClaimScopeLayer.TRAFFIC_REPLAY.disclosure.contains("ANEB 节点"))
    }
}
