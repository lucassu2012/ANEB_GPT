package com.aneb.probe.ui

import android.net.TrafficStats
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import aneb.livepanel.DeviceRate
import com.aneb.probe.ui.theme.AnebTheme
import java.util.Locale

internal data class DouyinPlaybackTotals(val received: Long? = null, val sent: Long? = null)

/** Direct boot-counter differences for this foreground window, not integrated rounded rates. */
internal class DouyinPlaybackByteMeter(
    private val readRx: () -> Long = { TrafficStats.getTotalRxBytes() },
    private val readTx: () -> Long = { TrafficStats.getTotalTxBytes() }
) {
    private class Direction {
        var base: Long? = null
        var last: Long? = null
        fun start(value: Long?) { base = value; last = value }
        fun add(value: Long?): Long? {
            val previous = last
            if (previous == null || value == null || value < previous) {
                base = null; last = null; return null
            }
            last = value
            return base?.let { value - it }
        }
    }
    private val rx = Direction()
    private val tx = Direction()
    private var active = false
    private var totals = DouyinPlaybackTotals()
    private fun counter(read: () -> Long): Long? =
        try { read().takeIf { it >= 0 } } catch (_: SecurityException) { null }
    fun begin(): DouyinPlaybackTotals {
        val r = counter(readRx); val t = counter(readTx)
        rx.start(r); tx.start(t); active = true
        totals = DouyinPlaybackTotals(rx.add(r), tx.add(t))
        return totals
    }
    fun sample(): DouyinPlaybackTotals {
        if (active) totals = DouyinPlaybackTotals(rx.add(counter(readRx)), tx.add(counter(readTx)))
        return totals
    }
    fun finish(): DouyinPlaybackTotals = sample().also { active = false }
}

private fun byteLabel(bytes: Long?): String = when {
    bytes == null -> "—"
    bytes < 1_000 -> "$bytes B"
    bytes < 1_000_000 -> String.format(Locale.ROOT, "%.1f kB", bytes / 1_000.0)
    else -> String.format(Locale.ROOT, "%.2f MB", bytes / 1_000_000.0)
}

@Composable
internal fun DouyinPlaybackMetrics(rates: DeviceRate.Result?, totals: DouyinPlaybackTotals,
                                  gateway: GatewayEchoReading? = null, dimensions: String? = null) {
    val colors = AnebTheme.colors
    val type = MaterialTheme.typography
    fun speed(value: Double?) = value?.let { String.format(Locale.ROOT, "%.2f", it) } ?: "—"
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("整机实时网络 · 含其他应用与系统流量", style=type.labelMedium, color=colors.ink)
        Text("下行 ${speed(rates?.rxMbps)} Mbps     上行 ${speed(rates?.txMbps)} Mbps",
            style=type.bodyLarge, color=colors.ink)
        Text("本轮整机接收 ${byteLabel(totals.received)}  ·  发送 ${byteLabel(totals.sent)}",
            style=type.bodySmall, color=colors.muted)
        val echo = gateway?.let { g ->
            val pct = g.missingPercent?.let { String.format(Locale.ROOT, "%.1f%%", it) }
            if (pct != null) "未回显 $pct · 收到 ${g.replied}/${g.attempted}"
            else if (g.attempted > 0) "${g.status} · 收到 ${g.replied}/${g.attempted}"
            else g.status
        } ?: "未开始"
        Text("本地网关回显  $echo", style=type.bodySmall, color=colors.ink)
        Text("作品标注尺寸  ${dimensions?.let { "$it px" } ?: "—"}  ·  非当前播放档位",
            style=type.bodySmall, color=colors.muted)
        Text("播放器未测项", style=type.labelMedium, color=colors.ink)
        Text("卡顿次数、实际清晰度：官方嵌入页未提供可核验数据。",
            style=type.bodySmall, color=colors.muted)
        Text("已缓存、待下载：播放器未提供字节数；整机接收量不等于视频缓存。",
            style=type.bodySmall, color=colors.muted)
        Text("视频路径 IP 丢包率：无包级数据，不能以本地网关回显代替。",
            style=type.bodySmall, color=colors.muted)
    }
}
