package com.aneb.probe.ui

// Cover timing and network-model buffer data are deliberately not rendering evidence.
internal fun videoFrameFeedback(
    running: Boolean,
    shouldPlay: Boolean,
    surfaceAvailable: Boolean,
    currentOwner: Any,
    renderingStartOwner: Any?,
): String = when {
    !running -> "播放器待机"
    surfaceAvailable && renderingStartOwner === currentOwner -> "本片已收到出画回调"
    shouldPlay -> "本片出画未确认"
    else -> "等待播放"
}
