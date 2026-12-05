package com.aneb.probe.ui

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import android.widget.FrameLayout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
class GoEdgeSweepTest {
    @Test fun decorativeArcNeverFillsCenterAndLeavesNoCompletionRing() {
        val mark = GoEdgeSweep.EdgeDrawable(100f,100f,72f,1f)
        val bitmap = Bitmap.createBitmap(200,200,Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            fun count(phase:Float):Int {
                bitmap.eraseColor(Color.TRANSPARENT)
                mark.update(phase)
                mark.draw(canvas)
                val pixels = IntArray(40000)
                bitmap.getPixels(pixels,0,200,0,0,200,200)
                assertEquals(0, bitmap.getPixel(100,100))
                return pixels.count { Color.alpha(it) > 12 }
            }
            assertEquals(0,count(0f))
            assertTrue(count(.45f) in 35..1400)
            assertEquals(0,count(1f))
        } finally { bitmap.recycle() }
    }

    @Test fun aRouteChildMayDisappearWithoutStoppingTheHostCueAndDetachCleansIt() {
        val controller = Robolectric.buildActivity(Activity::class.java).setup()
        try {
            val activity = controller.get()
            val outer = FrameLayout(activity)
            activity.setContentView(outer)
            val host = FrameLayout(activity)
            outer.addView(host)
            val child = View(activity)
            host.addView(child)
            GoEdgeSweep.show(host,48f,90f,126)
            assertTrue(GoEdgeSweep.isShowing(host))
            host.removeView(child)
            assertTrue(GoEdgeSweep.isShowing(host))
            GoEdgeSweep.show(host,64f,90f,126)
            assertTrue(GoEdgeSweep.isShowing(host))
            outer.removeView(host)
            assertFalse(GoEdgeSweep.isShowing(host))
        } finally { controller.destroy() }
    }

    @Test fun localCoordinatesAndDebounceDoNotDependOnAnimationCompletion() {
        assertEquals(48f,GoEdgeSweep.originInHost(86f,38),0f)
        assertEquals(104f,GoEdgeSweep.originInHost(128f,24),0f)
        val tap = StartTapGate()
        assertTrue(tap.accept(0))
        assertFalse(tap.accept(30))
        assertTrue(tap.accept(240)) // Can try again even before the decorative tail has finished.
    }
}
