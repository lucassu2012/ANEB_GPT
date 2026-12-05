package com.aneb.probe.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SampleBarGeometryTest {
    @Test fun fewOrManyBarsUseBothEndsAtAllDensities() {
        for (density in listOf(1f, 2.75f, 3f)) for (dp in listOf(280, 390, 620)) {
            val width = dp * density
            for (n in listOf(2, 3, 6, 32, 36, 48)) {
                val bars = (0 until n).map { sampleBarGeometry(width, n, it, 5f * density) }
                assertEquals(0f, bars.first().left, .01f)
                assertEquals(width, bars.last().let { it.left + it.width }, .01f)
                assertTrue(bars.zipWithNext().all { (a,b) -> b.left > a.left + a.width })
                val step = bars[1].center - bars[0].center
                bars.zipWithNext().forEach { (a,b) -> assertEquals(step, b.center - a.center, .01f) }
            }
        }
    }
    @Test fun singletonIsOneCenteredMarkAndNoPlaceholderColumns() {
        val single = sampleBarGeometry(390f, 1, 0, 5f)
        assertEquals(195f, single.center, .01f)
        assertEquals(5f, single.width, .01f)
        assertTrue(observedChartSamples(emptyList()).isEmpty())
        assertTrue(observedChartSamples(listOf(Double.NaN, Double.POSITIVE_INFINITY, -1.0)).isEmpty())
        assertEquals(listOf(0.0, 42.0), observedChartSamples(listOf(0.0, Double.NaN, 42.0)))
    }
}
