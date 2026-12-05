package com.aneb.probe.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.aneb.probe.engine.VoiceRunner

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.aneb.probe.ui.components.AnebTabBar
import com.aneb.probe.ui.components.MainTab
import com.aneb.probe.data.TestRun
import com.aneb.probe.engine.AnebTestMode
import com.aneb.probe.ui.theme.AnebTheme
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class VoiceTurnTimelineUiTest {
    @Test fun runningVoiceShowsRealWindowsAndNeutralStopAtPhoneWidths() {
        for (width in listOf(320, 390)) {
            val base = VoiceRunner.Sample(VoiceRunner.Phase.Turns, 42.0, 5.0, 2.5, null, null, 375, 298, .46f,
                caliber = VoiceRunner.SIM_CALIBER, liveDirection = "DOWNLINK", liveActiveTurnIndex = 2,
                liveInstantJitterMs = 2.2, liveFrameIntervalsMs = listOf(19.0,21.0,19.0,23.0,18.0,20.0,22.0,20.0),
                liveTurnHistory = listOf(VoiceRunner.TurnLivePoint(0,false,217.0,111.0,34.0,null,true)))
            val state = mutableStateOf(base)
            var cancelled = 0
            withScreen(width, if (width == 320) 1.2f else 1f, {
                VoiceScreen("离线样例", state.value, true, false, false, null, {}, { cancelled++ }, null,
                    false, {}, {}, emptyList(), null, {}, {}, {})
            }) { view, frame ->
                node(view, "窗口峰值 23.0 ms  ·  8 个样本")
                node(view, "含上行入队与下行到达间隔 · 按样本顺序，非音频波形")
                val stop = node(view, "取消测量")
                assertTrue(stop.boundsInRoot.width > 0 && stop.boundsInRoot.height > 0)
                savePreview(view, "voice-active-$width-offline-fixture.png")
                val button = generateSequence(stop) { it.parent }.first { it.config.contains(SemanticsActions.OnClick) }
                assertTrue(button.config[SemanticsActions.OnClick].action!!.invoke())
                assertEquals(1, cancelled)
                state.value = base.copy(liveFrameIntervalsMs = listOf(Double.NaN, -1.0), liveInstantJitterMs = null)
                frame()
                node(view, "暂无可用样本")
                node(view, "实时抖动 —")
                state.value = base.copy(phase = VoiceRunner.Phase.Ping, liveFrameIntervalsMs = listOf(11.0))
                frame()
                node(view, "Echo 往返耗时")
                node(view, "窗口峰值 11.0 ms  ·  1 个样本")
            }
        }
    }

    @Test fun selectingMissingAndInterruptedRoundsSurvivesRefresh() {
        val t4 = VoiceRunner.TurnLivePoint(3, true, 210.0, 110.0, 45.0, null, true)
        val sample = mutableStateOf(VoiceRunner.Sample(VoiceRunner.Phase.Turns, null, null, null, null,
            null, 120, 50, 0.5f, caliber = VoiceRunner.SIM_CALIBER, liveTurnHistory = listOf(t4),
            liveActiveTurnIndex = 4, liveDirection = "UPLINK"))
        val pin = mutableStateOf<Int?>(null)
        withScreen(320, 1.25f, {
            Column(Modifier.fillMaxSize().background(AnebTheme.colors.background).padding(12.dp)) {
                Text("ANEB · 离线交互样例（非实测）", color = Color.White)
                VoiceTurnTimeline(sample.value, sample.value.phase != VoiceRunner.Phase.Done, pin.value) { pin.value = it }
            }
        }) { view, next ->
            fun click(label: String) {
                var current: SemanticsNode? = node(view, label)
                while (current != null) {
                    val action = current.config.getOrNull(SemanticsActions.OnClick)?.action
                    if (action != null) { assertTrue(action.invoke()); next(); return }
                    current = current.parent
                }
                error("Missing click: $label")
            }
            node(view, "T5 · 正在上行发帧")
            click("T4")
            node(view, "计划打断轮 · 尚无打断至末帧读数")
            node(view, "下行最大帧间隔  45.0 ms")
            savePreview(view, "voice-turn-timeline-fixture.png")
            sample.value = sample.value.copy(phase = VoiceRunner.Phase.Done, liveActiveTurnIndex = null,
                liveTurnHistory = listOf(t4, t4.copy(turnIndex = 6, bargeStopMs = 42.0)))
            next()
            node(view, "T4 · 有记录 · 协议已确认")
            click("恢复自动跟随")
            node(view, "打断 → 最后下行帧  42.0 ms")
            click("T8")
            node(view, "T8 · 未获得本轮记录")
            node(view, "下行最大帧间隔  —")
        }
    }

    private fun withScreen(width: Int, scale: Float, content: @Composable () -> Unit, inspect: (ComposeView, () -> Unit) -> Unit) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java)
        val clock = BroadcastFrameClock()
        val ctx = Dispatchers.Unconfined + clock
        val recomposer = Recomposer(ctx)
        val runner = CoroutineScope(ctx).launch(start = CoroutineStart.UNDISPATCHED) {
            recomposer.runRecomposeAndApplyChanges()
        }
        val view = ComposeView(controller.get())
        var frameTime = 0L
        fun frame() {
            Snapshot.sendApplyNotifications()
            clock.sendFrame(frameTime)
            frameTime += 16_666_667L
            settle(view, width)
        }
        try {
            view.setParentCompositionContext(recomposer)
            view.setContent { CompositionLocalProvider(LocalDensity provides Density(1f, scale)) {
                AnebTheme(reducedMotion = true) { content() }
            } }
            controller.get().setContentView(view)
            controller.setup()
            frame()
            inspect(view, ::frame)
        } finally {
            view.disposeComposition()
            recomposer.cancel()
            runner.cancel()
            controller.destroy()
        }
    }

    private fun settle(view: View, width: Int) {
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(100, TimeUnit.MILLISECONDS)
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(844, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, width, 844)
    }

    private fun node(view: ViewGroup, text: String): SemanticsNode =
        requireNotNull(findNode(view, text)) { "Missing text: $text" }

    private fun findNode(view: ViewGroup, text: String): SemanticsNode? {
        val owner = (view.getChildAt(0) as ViewRootForTest).semanticsOwner
        fun find(node: SemanticsNode): SemanticsNode? {
            if (node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == text } == true) return node
            return node.children.firstNotNullOfOrNull(::find)
        }
        return find(owner.unmergedRootSemanticsNode)
    }

    private fun savePreview(view: View, filename: String) {
        val dir = System.getenv("ANEB_UI_PREVIEW_DIR")?.let(::File) ?: return
        require(dir.isDirectory || dir.mkdirs())
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        try {
            view.draw(Canvas(bitmap))
            File(dir, filename).outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        } finally {
            bitmap.recycle()
        }
    }
}
