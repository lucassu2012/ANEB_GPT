package com.aneb.probe.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.SweepGradient
import android.graphics.drawable.Drawable
import android.view.View
import android.view.animation.LinearInterpolator
import java.util.WeakHashMap
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Input acknowledgement, NOT progress. Its lifetime belongs to the hosting View, not the run. */
internal object GoEdgeSweep {
    private val active = WeakHashMap<View, ValueAnimator>()
    internal const val DURATION_MS = 700L
    internal fun isShowing(host: View): Boolean = active.containsKey(host)

    internal fun originInHost(windowPosition: Float, hostInWindow: Int): Float =
        windowPosition - hostInWindow

    // Fade out before the incoming screen's metrics attract attention.
    internal fun opacity(t: Float): Float {
        val time = t.coerceIn(0f, 1f)
        return minOf(1f, time / .10f, (1f - time) / .42f).coerceIn(0f, 1f)
    }

    internal fun angle(t: Float): Float {
        val time = t.coerceIn(0f, 1f)
        return -104f + 272f * (0.5f - 0.5f * cos(Math.PI * time).toFloat())
    }

    fun show(host: View, windowX: Float, windowY: Float, diameter: Int) {
        if (diameter <= 0 || !host.isAttachedToWindow || !windowX.isFinite() || !windowY.isFinite() ||
            !ValueAnimator.areAnimatorsEnabled()) return
        active.remove(host)?.cancel()
        val location = IntArray(2)
        host.getLocationInWindow(location)
        val d = host.resources.displayMetrics.density
        val cx = originInHost(windowX, location[0]) + diameter * .5f
        val cy = originInHost(windowY, location[1]) + diameter * .5f
        val ring = EdgeDrawable(cx, cy, diameter * .5f - d, d)
        val overlay = host.overlay // Drawables cannot handle touch or accessibility actions.
        val animation = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = DURATION_MS
            interpolator = LinearInterpolator()
            addUpdateListener { ring.update(it.animatedValue as Float) }
        }
        val attached = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) = animation.cancel()
        }
        animation.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animationEnded: Animator) {
                overlay.remove(ring)
                host.removeOnAttachStateChangeListener(attached)
                if (active[host] === animation) active.remove(host)
            }
        })
        active[host] = animation
        overlay.add(ring)
        host.addOnAttachStateChangeListener(attached)
        animation.start()
    }

    internal class EdgeDrawable(val cx: Float, val cy: Float, val radius: Float, val d: Float) : Drawable() {
        private val oval = RectF(cx-radius,cy-radius,cx+radius,cy+radius)
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            // One 52-degree arc. A translucent falloff, thin edge and a concentrated white tip.
            shader = SweepGradient(cx, cy, intArrayOf(0x0050DDD2, 0x7750DDD2, 0xFF8FEBE2.toInt(),
                0xFFEAFFFB.toInt(), 0x0050DDD2, 0x0050DDD2), floatArrayOf(0f,.068f,.129f,52f/360f,.15f,1f))
        }
        private var phase = 0f

        init {
            val extent = radius + 7f*d
            setBounds(floor(cx-extent).toInt(), floor(cy-extent).toInt(),
                ceil(cx+extent).toInt(), ceil(cy+extent).toInt())
        }

        fun update(value: Float) { phase = value; invalidateSelf() }
        override fun draw(canvas: Canvas) {
            val visible = opacity(phase)
            if (visible <= 0f) return
            val saved=canvas.save()
            canvas.rotate(angle(phase)-52f, cx, cy)
            stroke.strokeWidth=8f*d; stroke.alpha=(20*visible).roundToInt()
            canvas.drawArc(oval,0f,52f,false,stroke)
            stroke.strokeWidth=4.5f*d; stroke.alpha=(55*visible).roundToInt()
            canvas.drawArc(oval,0f,52f,false,stroke)
            stroke.strokeWidth=1.9f*d; stroke.alpha=(255*visible).roundToInt()
            canvas.drawArc(oval,0f,52f,false,stroke)
            canvas.restoreToCount(saved)
        }
        override fun setAlpha(alpha: Int) = Unit
        override fun setColorFilter(colorFilter: ColorFilter?) = Unit
        @Deprecated("Deprecated by Android")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }
}

/** A fast double activation is one UI intent. This gate never schedules or delays a real run. */
internal class StartTapGate {
    private var lastAcceptedMs: Long? = null

    fun accept(nowMs: Long): Boolean {
        val previous = lastAcceptedMs
        if (previous != null && nowMs - previous in 0L until 240L) return false
        lastAcceptedMs = nowMs
        return true
    }
}
