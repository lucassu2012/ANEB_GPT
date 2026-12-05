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
import com.aneb.probe.engine.ProfilePhase
import com.aneb.probe.engine.ProfilePresentation
import com.aneb.probe.engine.ScenarioProfile
import com.aneb.probe.engine.AnebTestMode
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
class CatalogClassicUiTest {
    @Test fun catalogAt320() = catalog(320)
    @Test fun catalogAt390() = catalog(390)

    private fun catalog(width:Int) {
        var voices=0
        var refreshes=0
        val fixture=ScenarioProfile(
            profileId="basic_network", version="0.1.0", modeId=ScenarioProfile.MODE_NETWORK_BASIC,
            description="基本网络性能：下载、上传、时延、抖动与请求失败率。",
            phases=listOf(ProfilePhase(type=ProfilePhase.TYPE_CLOCK_SYNC)),
            presentation=ProfilePresentation(liveMetricId="throughput_mbps", liveMetricLabel="实时速率",
                liveMetricUnit="Mbps", liveWindowMs=1000, uiRefreshMs=250,
                metricIds=listOf("download_mbps","upload_mbps"), conclusionPolicyId="network-basic-conclusions-v1")
        )
        screen(width, {
            ProfileCatalogScreen(listOf(fixture), "assets_fallback", emptyList(), false, null,
                onRefresh={refreshes++}, onBack={}, onOpenVoice={voices++}, onStartTestMode={})
        }) { view,frame ->
            fun label(text:String)=nodes(view).first{it.hasText(text)}
            assertTrue(nodes(view).any { it.hasText("APK 内置兜底") })
            assertTrue(nodes(view).any { it.hasText("当前引擎可执行") })
            assertTrue(nodes(view).any { it.hasText("profile4_voice@2.0.0") })
            assertFalse(nodes(view).any { it.hasText("独立语音分口径") })
            save(view, "catalog-$width-offline-fixture.png")
            click(label("查看指标与阶段")); frame()
            assertTrue(nodes(view).any { it.hasText("独立语音分口径") })
            click(label("收起指标与阶段")); frame()
            click(label("发起实时语音测试")); click(label("刷新"))
            assertEquals(1,voices); assertEquals(1,refreshes)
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
