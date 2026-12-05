package com.aneb.probe.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class AnebWindowSafeAreaTest {
    @Test fun edgeToEdgeProtectsGestureThreeButtonAndHiddenBarWhenModeChanges() {
        assertEquals(listOf(24, 72, 0), listOf(24, 72, 0).map { residualOverlap(it, it, 0) })
    }

    @Test fun fittedOemDecorDoesNotReserveItsNavigationBarAgainEvenWithUnconsumedInsets() {
        assertEquals(0, residualOverlap(72, 72, 72))
        assertEquals(0, residualOverlap(0, 72, 72))
        assertEquals(0, residualOverlap(72, 72, 90))
    }

    @Test fun partialParentFitAndPartialDispatchAreNotSubtractedTwice() {
        assertEquals(48, residualOverlap(72, 72, 24))
        assertEquals(48, residualOverlap(48, 72, 24))
        assertEquals(16, residualOverlap(16, 72, 24))
    }
}
