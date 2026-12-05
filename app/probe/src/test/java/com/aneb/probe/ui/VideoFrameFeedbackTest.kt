package com.aneb.probe.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class VideoFrameFeedbackTest {
    @Test fun onlyCurrentPlayerCallbackConfirmsRendering() {
        val clip = Any()
        val old = Any()
        assertEquals("本片出画未确认", videoFrameFeedback(true, true, true, clip, null))
        assertEquals("本片出画未确认", videoFrameFeedback(true, true, true, clip, old))
        assertEquals("本片出画未确认", videoFrameFeedback(true, true, false, clip, clip))
        assertEquals("本片已收到出画回调", videoFrameFeedback(true, true, true, clip, clip))
        assertEquals("等待播放", videoFrameFeedback(true, false, true, clip, null))
        assertEquals("播放器待机", videoFrameFeedback(false, false, true, clip, clip))
    }
}
