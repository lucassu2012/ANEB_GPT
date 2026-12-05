package com.aneb.probe.ui

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import aneb.livepanel.DeviceRate
import com.aneb.probe.ui.theme.AnebTheme
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w390dp-h800dp")
class DouyinPlaybackMetricsUiTest {
    @Test fun actualValuesKeepWholeDeviceScopeAndNeverFillUnobservedPlayerMetrics() {
        val window = DeviceRate()
        window.add("fixture",1000,100L,20L)
        val sample = window.add("fixture",2000,1_000_100L,125_020L)
        val ctl = Robolectric.buildActivity(ComponentActivity::class.java)
        val activity = ctl.get()
        val view = ComposeView(activity).apply { setContent {
            AnebTheme { DouyinPlaybackMetrics(sample, DouyinPlaybackTotals(1_000_000L, null),
                GatewayEchoReading(4,3,25.0,"探测中"), "1080 × 1920") }
        } }
        try {
            activity.setContentView(view)
            ctl.setup()
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(100,TimeUnit.MILLISECONDS)
            fun root(v: View): ViewRootForTest? {
                if (v is ViewRootForTest) return v
                if (v is ViewGroup) for (i in 0 until v.childCount) root(v.getChildAt(i))?.let { return it }
                return null
            }
            val lines = mutableListOf<String>()
            fun visit(node: SemanticsNode) {
                node.config.getOrNull(SemanticsProperties.Text)?.forEach { lines += it.text }
                node.children.forEach(::visit)
            }
            visit(checkNotNull(root(view)).semanticsOwner.unmergedRootSemanticsNode)
            assertTrue(lines.toString(), lines.containsAll(listOf(
                "整机实时网络 · 含其他应用与系统流量",
                "下行 8.00 Mbps     上行 1.00 Mbps",
                "本轮整机接收 1.00 MB  ·  发送 —"
            )))
            assertTrue(lines.toString(), lines.any { "卡顿" in it && "清晰度" in it && "未提供" in it })
            assertTrue(lines.toString(), lines.any { "已缓存" in it && "待下载" in it && "未提供" in it })
            val order = listOf("下行 8.00 Mbps     上行 1.00 Mbps", "本轮整机接收 1.00 MB  ·  发送 —",
                "本地网关回显  未回显 25.0% · 收到 3/4",
                "作品标注尺寸  1080 × 1920 px  ·  非当前播放档位","播放器未测项").map(lines::indexOf)
            assertTrue(lines.toString(),order.all { it >= 0 } && order.zipWithNext().all { (a,b) -> a < b })
            assertTrue(lines.toString(), lines.any { "视频路径 IP 丢包率" in it && "无包级数据" in it })
        } finally { ctl.destroy() }
    }
}
