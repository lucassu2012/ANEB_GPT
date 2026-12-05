package com.aneb.probe.ui

import android.view.ViewTreeObserver
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView

/** Physical pixels between the host view and its window; not necessarily zero on OEM decor. */
internal data class WindowGaps(val left: Int = 0, val top: Int = 0, val right: Int = 0, val bottom: Int = 0)

internal fun residualOverlap(dispatched: Int, windowInset: Int, outsideHost: Int): Int =
    minOf(dispatched, (windowInset - outsideHost.coerceAtLeast(0)).coerceAtLeast(0))

@Composable
internal fun Modifier.anebWindowSafeArea(): Modifier {
    val host = LocalView.current
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val insets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    var gaps by remember(host) { mutableStateOf(WindowGaps()) }
    var physical by remember(host) { mutableStateOf<WindowGaps?>(null) }
    DisposableEffect(host) {
        val location = IntArray(2)
        // Re-read before draw when decor or its insets change, including a host reposition.
        val observer = host.viewTreeObserver
        var previousInsets: android.view.WindowInsets? = null
        val listener = ViewTreeObserver.OnPreDrawListener {
            val decor = host.rootView
            if (host.isLaidOut && decor.isLaidOut) {
                host.getLocationInWindow(location)
                val right = decor.width - location[0] - host.width
                val bottom = decor.height - location[1] - host.height
                if (gaps.left != location[0] || gaps.top != location[1] || gaps.right != right || gaps.bottom != bottom) {
                    gaps = WindowGaps(location[0], location[1], right, bottom)
                }
                val rootInsets = host.rootWindowInsets
                if (rootInsets != previousInsets) {
                    previousInsets = rootInsets
                    physical = rootInsets?.let {
                        val raw = androidx.core.view.WindowInsetsCompat.toWindowInsetsCompat(it, host).getInsets(
                            androidx.core.view.WindowInsetsCompat.Type.systemBars() or androidx.core.view.WindowInsetsCompat.Type.displayCutout())
                        WindowGaps(raw.left, raw.top, raw.right, raw.bottom)
                    }
                }
            }
            true
        }
        observer.addOnPreDrawListener(listener)
        onDispose { if (observer.isAlive) observer.removeOnPreDrawListener(listener) }
    }
    val raw = physical
    if (raw == null) return windowInsetsPadding(insets)
    return windowInsetsPadding(WindowInsets(
        left = residualOverlap(insets.getLeft(density, direction), raw.left, gaps.left),
        top = residualOverlap(insets.getTop(density), raw.top, gaps.top),
        right = residualOverlap(insets.getRight(density, direction), raw.right, gaps.right),
        bottom = residualOverlap(insets.getBottom(density), raw.bottom, gaps.bottom),
    ))
}
