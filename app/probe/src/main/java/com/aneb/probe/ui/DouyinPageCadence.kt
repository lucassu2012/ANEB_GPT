package com.aneb.probe.ui

/** A dwell period starts when the host has mounted the new official page, not when a GET was issued.
 * No clock tick represents playback, buffering or the end of a work. */
internal class DouyinPageCadence(private val size: Int) {
    init { require(size > 0) }
    var index = 0
        private set
    var changes = 0
        private set
    var seconds = 5
        private set
    private var mountedAt: Long? = null
    fun select(value: Int, now: Long) {
        require(value in choices)
        if (seconds != value) { seconds = value; if (mountedAt != null) mountedAt = now }
    }
    fun mounted(now: Long) { mountedAt = now }
    fun advance(now: Long, manual: Boolean = false): Boolean {
        val shown = mountedAt ?: return false
        if (size < 2 || (!manual && (seconds == 0 || now - shown < seconds * 1000L))) return false
        mountedAt = null
        index = (index + 1) % size
        changes++
        return true
    }
    companion object { val choices = listOf(0, 1, 3, 5, 10) }
}
