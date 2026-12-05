package com.aneb.probe.ott

import com.aneb.probe.net.SsePrelude
import com.aneb.probe.net.SseStreamResult
import com.aneb.probe.net.TokenEvent
import com.aneb.probe.ui.HomeAppScenario
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OttAiChatEmulatorTest {

    @Test
    fun aggregateOutcomesFiltersSameReadBatchAndCountsStalls() {
        val spec = OttScenarioCatalog.specFor(HomeAppScenario.DEEPSEEK_TEXT).simulation
            as OttScenarioCatalog.SimulationSpec.AiChat

        val reqNs = 1_000_000_000L
        val preludeNs = 1_100_000_000L
        // token0 @ 1.35s -> TTFT from prelude = 250ms
        // token1 sameReadBatch=true @ 1.351s -> excluded from ITL
        // token2 @ 1.90s -> ITL 549ms (>500ms stall)
        // token3 @ 1.94s -> ITL 40ms
        val events = listOf(
            TokenEvent(0, 0L, 0L, 1_350_000_000L, 16, sameReadBatch = false),
            TokenEvent(1, 20_000L, 20_000L, 1_351_000_000L, 16, sameReadBatch = true),
            TokenEvent(2, 40_000L, 40_000L, 1_900_000_000L, 16, sameReadBatch = false),
            TokenEvent(3, 60_000L, 60_000L, 1_940_000_000L, 16, sameReadBatch = false),
        )
        val outcome = OttAiChatEmulator.RoundOutcome(
            uploadMs = 12.0,
            uploadMbps = 2.7,
            requestStartNanos = reqNs,
            stream = SseStreamResult(
                prelude = SsePrelude(arrivalNanos = preludeNs, raw = "prelude {}"),
                events = events,
                summaryRaw = null,
                readCount = 3,
                totalBytes = 256L,
                parseErrors = 0,
                truncatedTail = false,
                eofNanos = 1_950_000_000L,
                parseEndNanos = 1_950_500_000L,
            ),
            error = null,
        )

        val metrics = OttAiChatEmulator.aggregateOutcomes(spec, listOf(outcome))
        assertEquals(1, metrics.roundsCompleted)
        assertEquals(3, metrics.roundsPlanned)
        assertEquals(250.0, metrics.networkTtftP50Ms!!, 1e-3)
        // ITL samples should be 549ms & 40ms (2 samples, not 3, because token1 sameReadBatch=true)
        assertEquals(2, metrics.recentItlSamplesMs.size)
        assertEquals(1, metrics.stallCount)
        assertTrue(metrics.itlP95Ms!! > 500.0)
        assertTrue((metrics.rateAchievementRatio ?: 0.0) > 0.0)
    }
}
