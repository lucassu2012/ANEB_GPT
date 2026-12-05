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
import com.aneb.probe.ui.research.ResearchRecordsScreen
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
class ResearchClassicVisualTest {
    @Test fun readerEntryAt390() = reader(390)
    @Test fun readerEntryAt320() = reader(320)

    private fun reader(width:Int) {
        screen(width, { ResearchRecordsScreen(onBack={}) }) { view,_ ->
            val displayed=nodes(view)
            assertEquals("only one page title", 1, displayed.count { it.hasText("研究记录与分析") })
            assertTrue(displayed.any { it.hasText("读取已有/手工记录") })
            assertTrue(displayed.any { it.hasText("App 研究索引") })
            assertTrue(displayed.any { it.hasText("新建 / 继续手工研究记录") })
            save(view, "reader-$width-offline-fixture.png")
        }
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
