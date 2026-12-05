package com.aneb.probe.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import com.aneb.probe.data.BasicSpeedResultEntity
import com.aneb.probe.engine.AnebTestMode
import com.aneb.probe.engine.LiveTelemetry
import com.aneb.probe.ui.theme.AnebTheme
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Offline rendering of production Composables, with no network, package launches, or measurements. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SecondaryClassicScreensUiTest {
    @Test fun liveAt390() = live(390)
    @Test fun liveAt320() = live(320)
    @Test fun companionAt390() = companion(390)
    @Test fun companionAt320() = companion(320)

    private fun live(width: Int) {
        var cancels = 0
        val telemetry = LiveTelemetry(
            phase = "s1_chat#0", streamActive = true, rttMs = 57.5, jitterMs = null,
            itlMedianMs = 27.0, fraction = .17, fastStreamRatePerSec = 40.2,
            liveStreamEvents = 456, liveStreamGapMs = 27.0,
            liveRecentIntervalsMs = listOf(23.0,28.0,25.0,33.0,26.0,27.0), liveSubPhase = "stream",
        )
        screen(width, {
            TestingScreen(listOf("SCENARIO_START scenario=s1_chat#0 round=0 order_index=0"), telemetry,
                nodeLabel = "离线预览", radioEvidenceLimited = true, onCancel = { cancels++ })
        }) { view, _ ->
            val nodes = nodes(view)
            for (needle in listOf("AI 对话","编码 Agent","多模态巡检","57.5","40.2","—"))
                assertTrue("missing $needle at $width", nodes.any { it.hasText(needle) })
            val cancel = nodes.first { it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains("取消测量") == true }
            assertTrue("cancel must be visible", cancel.boundsInRoot.run { width > 0f && height > 0f })
            save(view, "testing-$width-offline-fixture.png")
            click(cancel)
            assertEquals(1, cancels)
        }
    }

    private fun companion(width: Int) {
        var backs = 0
        var videos = 0
        val modes = mutableListOf<AnebTestMode>()
        val busy = mutableStateOf(false)
        val basic = BasicSpeedResultEntity("fixture-only",0L,"https://example.invalid","fixture","fixture","1",
            "fixture","complete",45.6,12.0,40.0,7.0,0.0,null,0L,0L,"")
        screen(width, {
            AppCompanionScreen(lastTokenRun=null, lastTokenScenarios=emptyList(), lastBasicRun=basic,
                lastVoiceRun=null, running=busy.value, onRunTestMode={modes.add(it)}, onOpenVoice={},
                onOpenReachBoard={}, onOpenResearchRecords={}, onBack={backs++}, onOpenVideoTheater={videos++})
        }) { view, frame ->
            fun tag(value:String) = nodes(view).first { it.config.getOrNull(SemanticsProperties.TestTag) == value }
            val items = nodes(view)
            assertTrue("short video should use fixture data", items.any { it.hasText("45.6") })
            assertTrue("missing voice input must be explicit", items.any { it.hasText(BusinessExperienceEvaluator.evaluateVoice(null).headline) })
            assertTrue("the long page must scroll",items.any {
                (it.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)?.maxValue?.invoke() ?: 0f) > 0f
            })
            val basis = BusinessExperienceEvaluator.evaluateDouyin(basic).calibrationBasis
            assertFalse("keep lengthy calibration details collapsed initially", items.any { it.hasText(basis) })
            save(view, "companion-$width-offline-fixture.png")
            click(tag("companion-basis-douyin"))
            frame()
            assertTrue("calibration evidence must be available", nodes(view).any { it.hasText(basis) })
            click(tag("companion-video"))
            click(tag("companion-run-douyin"))
            click(tag("companion-run-doubao_chat"))
            assertEquals(1, videos)
            assertEquals(listOf(AnebTestMode.NETWORK_BASIC,AnebTestMode.TOKEN_EXPERIENCE), modes)
            busy.value=true
            frame()
            for (t in listOf("companion-run-douyin","companion-run-doubao_chat")) {
                var n: SemanticsNode? = tag(t)
                var disabled = false
                while(n != null) {
                    if(n.config.contains(SemanticsProperties.Disabled)){disabled=true;break}
                    n=n.parent
                }
                assertTrue("busy action should be disabled: $t",disabled)
            }
            click(nodes(view).first { it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains("返回") == true })
            assertEquals(1,backs)
        }
    }

    private fun click(node: SemanticsNode) {
        var n: SemanticsNode? = node
        while(n!=null){
            val click=n.config.getOrNull(SemanticsActions.OnClick)?.action
            if(click!=null){assertTrue(click());return}
            n=n.parent
        }
        fail("No click action found")
    }

    private fun SemanticsNode.hasText(part:String) =
        config.getOrNull(SemanticsProperties.Text)?.any { it.text.contains(part) } == true

    private fun nodes(view: ComposeView):List<SemanticsNode> {
        val owner=(view.getChildAt(0) as ViewRootForTest).semanticsOwner
        val list=mutableListOf<SemanticsNode>()
        fun visit(n:SemanticsNode){list+=n; n.children.forEach(::visit)}
        visit(owner.unmergedRootSemanticsNode)
        return list
    }

    private fun screen(width:Int, content:@Composable ()->Unit, inspect:(ComposeView,()->Unit)->Unit){
        val controller=Robolectric.buildActivity(ComponentActivity::class.java)
        val clock=BroadcastFrameClock()
        val ctx=Dispatchers.Unconfined+clock
        val recomposer=Recomposer(ctx)
        val runner=CoroutineScope(ctx).launch(start=CoroutineStart.UNDISPATCHED){recomposer.runRecomposeAndApplyChanges()}
        val view=ComposeView(controller.get())
        var ns=0L
        val height=if(width==320) 700 else 844
        fun frame(){
            Snapshot.sendApplyNotifications()
            clock.sendFrame(ns)
            ns+=16_666_667L
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(100,TimeUnit.MILLISECONDS)
            view.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY))
            view.layout(0,0,width,height)
        }
        try{
            view.setParentCompositionContext(recomposer)
            view.setContent{CompositionLocalProvider(LocalDensity provides Density(1f, if(width==320) 1.2f else 1f)){
                AnebTheme(reducedMotion=true){content()}
            }}
            controller.get().setContentView(view)
            controller.setup()
            frame()
            frame()
            inspect(view,::frame)
        }finally{view.disposeComposition();recomposer.cancel();runner.cancel();controller.destroy()}
    }

    private fun save(view:View,name:String){
        val dir=System.getenv("ANEB_UI_PREVIEW_DIR")?.let(::File) ?: return
        require(dir.isDirectory || dir.mkdirs())
        val image=Bitmap.createBitmap(view.width,view.height,Bitmap.Config.ARGB_8888)
        try { view.draw(Canvas(image)); File(dir,name).outputStream().use{check(image.compress(Bitmap.CompressFormat.PNG,100,it))} }
        finally{image.recycle()}
    }
}
