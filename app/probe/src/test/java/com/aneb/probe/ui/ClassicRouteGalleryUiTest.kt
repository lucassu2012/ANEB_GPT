package com.aneb.probe.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Looper
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import com.aneb.probe.apiprobe.LlmProvider
import com.aneb.probe.engine.*
import com.aneb.probe.research.ResearchRecordStore
import com.aneb.probe.scoring.ReportAnalyzer
import com.aneb.probe.ui.research.*
import com.aneb.probe.ui.theme.AnebTheme
import com.aneb.probe.ui.prototype.PrototypeModeScreen
import com.aneb.probe.ui.prototype.PrototypeCampaignResultScreen
import com.aneb.probe.ui.prototype.PrototypeCampaignResultLoadState
import kotlinx.coroutines.*
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Production destinations, invoked with read-only fixtures and inert action handlers. No MainActivity,
 * device, transport, external intents or real user data. The evidence footer is outside the screen.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w390dp-h844dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ClassicRouteGalleryUiTest {
    private val endpoint = "https://example.invalid"
    private val result = BasicSpeedResult("offline-fixture", 0L, endpoint, "fixture", "complete",
        45.6, 12.3, 40.0, 2.2, null, null, 0L, 0L, emptyList())

    @Test fun primaryNavigation() {
        render("settings") { SettingsScreen(endpoint, {}, TestEngine.Mode.QUICK, {}, TestEngine.TransportMode.AUTO, {},
            false, {}, null, {}, {}, {}, {}, onBack = {}, showBack = false) }
        render("history") { HistoryScreen(emptyList(), emptyList(), {}, {}, {}, {}, showBack = false, onOpenResearch = {}) }
        val samples = listOf(81.0, 64.0, 79.0).mapIndexed { i, score ->
            com.aneb.probe.data.TestRun(runId = "gallery-$i", startedAtEpochMs = 1700000000000L + i * 60000L,
                serverBase = endpoint, mode = "quick", scenarioOrder = "", transport = "wifi", kpiSet = "fixture",
                aqsVersion = "fixture", profileVersions = "{}", schemaVersion = "1", profileSource = "offline-fixture",
                appVersionName = null, appVersionCode = null, guardMetadata = null, aqsScore = score,
                aqsLowConfidence = false, aqsVetoApplied = false, aqsNotComputableReason = null,
                status = "completed", reportStatus = null)
        }
        render("history-populated") { HistoryScreen(samples, emptyList(), {}, {}, {}, {}, showBack = false, onOpenResearch = {}) }
        render("map") { ExperienceMapScreen(emptyList()) }
    }

    @Test fun appObservationIsSeparateFromNetworkRunsAndDoesNotAutoLaunch() {
        var opened = 0
        render("history-app-entry", inspect = { tree ->
            triggerClick(tree.flat().first { "抖音 · 上滑切片观察记录" in it.texts() })
            assertTrue("Observation history must route independently", opened == 1)
        }) { HistoryScreen(emptyList(), emptyList(), {}, {}, {}, {}, showBack = false,
            onOpenDouyinHistory = { opened++ }) }
        render("douyin-preparation", inspect = { tree ->
            val labels = tree.flat().flatMap { it.texts() }
            assertTrue(labels.any { "抖音 · 上滑切片" == it })
            assertTrue(labels.any { "打开抖音，开始一次观察" == it })
            for (step in listOf("手动开始录屏", "只上滑一次", "回来标记三帧")) {
                assertTrue("Missing preparation step: $step", labels.any { step in it })
            }
            assertTrue(labels.none { "毫秒" in it || Regex("[0-9]+ ms").containsMatchIn(it) })
        }) { DouyinObservationScreen(onBack = {}) }
        render("douyin-history", inspect = { tree ->
            assertTrue(tree.flat().any { "抖音观察历史" in it.texts() })
        }) { DouyinObservationScreen(onBack = {}, initialHistory = true) }
    }

    @Test fun runningAndResults() {
        render("basic-live") { BasicSpeedTestingScreen(BasicSpeedTelemetry(phase = BasicSpeedPhase.DOWNLOAD,
            currentMbps = 45.6, phaseAverageMbps = 42.0, pingMs = 40.0, jitterMs = 2.2, progress = .4,
            historyMbps = listOf(11.0, 30.0, 39.2, 45.6)), "离线样例") {} }
        render("basic-result", inkCheck = true, inspect = { verifyResultFixture(it, 390) }) {
            BasicSpeedResultScreen(result,{})
        }
        render("loaded-result") { LoadedResponsivenessScreen(result.copy(profileId = NetworkSpeedEngine.RESPONSIVENESS_PROFILE_ID), {}) }
        render("multimodal") { MultimodalTheaterScreen("离线样例",true,{},false,false,null,null,emptyList(),null,{},{},{},{}) }
        render("result") { ResultScreen(null,emptyList(),false,null,{},{},{}) }
        render("report") { ReportScreen(ReportAnalyzer.analyze(emptyList()),null,{},{},{},{}) }
        render("share") { SharePreviewScreen(ShareCard.Model(null,"暂无读数",0xff99999f.toInt(),"样例 · 读数缺失",
            emptyList(),"离线样例"),{},{},{}) }
    }

    @Test fun basicResultFitsNarrowWidthAndKeepsMissingValues() {
        render("basic-result-320", width = 320, inkCheck = true, inspect = { verifyResultFixture(it, 320) }) {
            BasicSpeedResultScreen(result, {})
        }
    }

    @Test fun basicResultTallFixtureAndRealRouteCallbacksAreSeparate() {
        // This is expressly a tall offline view for checking content below the phone fold.
        render("basic-result-tall-390", height = 1900, inspect = { tree ->
            verifyResultFixture(tree, 390)
            val footer = tree.flat().first { it.texts().any { t -> t.contains("network-basic-conclusions-v1") } }
            assertTrue("Tall view must actually include the policy footer", footer.boundsInRoot.height > 0f)
        }) { BasicSpeedResultScreen(result, {}) }
        var opened = 0
        var returned = 0
        render("basic-result-with-actions", inspect = { tree ->
            val nodes = tree.flat()
            val companion = nodes.first { "打开抖音 / 豆包对照实测" in it.texts() }
            triggerClick(companion)
            triggerClick(nodes.first { it.config.getOrNull(SemanticsProperties.ContentDescription)?.contains("返回") == true })
            assertTrue("Each route callback should fire once", opened == 1 && returned == 1)
            assertTrue("Optional post-load figure must come from this result", nodes.any { n -> n.texts().any { "负载后 Ping 71.5 ms" in it } })
        }) { BasicSpeedResultScreen(result.copy(postLoadPingMs = 71.5), { returned++ }, { opened++ }) }
    }

    private fun SemanticsNode.texts() = config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
    private fun SemanticsNode.flat(): List<SemanticsNode> = listOf(this) + children.flatMap { it.flat() }
    private fun triggerClick(node: SemanticsNode) {
        var p: SemanticsNode? = node
        while (p != null) {
            val action = p.config.getOrNull(SemanticsActions.OnClick)?.action
            if (action != null) { assertTrue(action()); return }
            p = p.parent
        }
        error("Expected clickable semantics for the result route callback")
    }
    private fun verifyResultFixture(root: SemanticsNode, screenWidth: Int) {
        val nodes = root.flat()
        val texts = nodes.flatMap { it.texts() }
        val headline = listOf("45.6", "12.3", "40.0", "2.2", "—")
        for (value in headline) {
            assertTrue("Not shown within ${screenWidth}dp: $value", nodes.any { n ->
                n.texts().any { t -> t == value || t.startsWith("$value ") } && n.boundsInRoot.run {
                    width > 0 && height > 0 && left >= 0f && right <= screenWidth.toFloat()+1f
                }
            })
        }
        for (text in listOf("基础测速未完成", "未见明显基础短板", "4K 视频：证据不足", "视频会议：证据不足",
            "大文件上传：适合", "抖音 1080P 短视频", "TK-1 纯文本对话", "TK-6 编码 Agent")) {
            assertTrue("Missing existing fixture result: $text", texts.any { text in it })
        }
        assertTrue("Do not invent optional inputs/actions", texts.none { "负载后 Ping" in it || "打开抖音 / 豆包对照实测" in it })
    }

    @Test fun connectivityRoutes() {
        render("server") { ServerScreen(endpoint,null,false,null,{},{},{},{}) }
        render("api-probe") { ApiProbeScreen(LlmProvider.OPENAI_COMPAT,{},endpoint,{},"fixture",{},"",{},false,true,
            {},{},false,{}, remember { mutableStateListOf<String>() },emptyList(),null,{},emptyList(),null,{},{},{}) }
        render("reach") { ReachabilityBoardScreen(emptyList(),false,{},{},null,"离线样例，未运行探测") }
    }

    @Test fun readerRoutes() {
        render("research-records") { ResearchRecordsScreen({}) }
        render("engineering-reader") { EngineeringObservationReaderScreen({}) }
        render("private-sdk-reader") { PrivateSdkObservationReaderScreen({}) }
        render("manual-research") {
            val context = LocalContext.current
            val store = remember { ResearchRecordStore(File(context.cacheDir,"gallery-fixture")) }
            ManualResearchEntryScreen(store, {}, {})
        }
    }

    @Test fun nestedPrototypeRoutes() {
        render("prototype") {
            PrototypeModeScreen(nodeUrl = endpoint, nodeState = null, checkingNode = false, errorMessage = null,
                quickRunning = false, quickAvailable = false, quickStatusMessage = null, liveExecution = null,
                showQuickCancel = false, quickCancelEnabled = false,
                onNodeUrlChange = {}, onCheckNode = {}, onStartQuick = {}, onStartAcceptance = {}, onCancelQuick = {},
                canOpenSavedCampaigns = false, loadSavedCampaigns = { emptyList() }, onOpenSavedCampaign = {}, onBack = {})
        }
        render("prototype-result") {
            PrototypeCampaignResultScreen(PrototypeCampaignResultLoadState.Unavailable("offline-fixture"), {})
        }
    }

    private fun render(route: String, width: Int = 390, height: Int = 844, inkCheck: Boolean = false,
                       inspect: (SemanticsNode) -> Unit = {}, content: @Composable () -> Unit) {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java)
        val clock = BroadcastFrameClock()
        val ctx = Dispatchers.Unconfined + clock
        val recomposer = Recomposer(ctx)
        val runner = CoroutineScope(ctx).launch(start = CoroutineStart.UNDISPATCHED) { recomposer.runRecomposeAndApplyChanges() }
        val view = ComposeView(controller.get())
        try {
            view.setParentCompositionContext(recomposer)
            view.setContent { CompositionLocalProvider(LocalDensity provides Density(1f,1f)) {
                AnebTheme(reducedMotion = true) {
                    check(androidx.compose.material3.LocalContentColor.current == AnebTheme.colors.ink) {
                        "Default route text must inherit the theme's readable foreground"
                    }
                    content()
                }
            } }
            controller.get().setContentView(view)
            controller.setup()
            repeat(3) {
                Snapshot.sendApplyNotifications()
                clock.sendFrame(16_666_667L * it)
                Shadows.shadowOf(Looper.getMainLooper()).idleFor(40,TimeUnit.MILLISECONDS)
                view.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY))
                view.layout(0,0,width,height)
            }
            val root = (view.getChildAt(0) as ViewRootForTest).semanticsOwner.unmergedRootSemanticsNode
            fun hasText(n: SemanticsNode): Boolean = n.config.getOrNull(SemanticsProperties.Text)?.any { it.text.isNotBlank() } == true || n.children.any { hasText(it) }
            assertTrue("No screen text on $route",hasText(root))
            inspect(root)
            val dir = System.getenv("ANEB_UI_PREVIEW_DIR")?.let(::File)
            if (dir != null) require(dir.isDirectory || dir.mkdirs())
            val bmp = Bitmap.createBitmap(width,height+24,Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(bmp)
                canvas.drawColor(0xff101320.toInt())
                canvas.save()
                canvas.clipRect(0,0,width,height)
                view.draw(canvas)
                canvas.restore()
                // Each destination must paint its own OLED/charcoal surface. The canvas underneath
                // is deliberately a different color so a transparent screen cannot pass by accident.
                var neutral = 0
                var legacy = 0
                for(y in 0 until height step 8) for(x in 0 until width step 8) {
                    when (bmp.getPixel(x,y)) {
                        0xff000000.toInt(), 0xff121212.toInt(), 0xff212121.toInt() -> neutral++
                        0xff0a0c1b.toInt(), 0xff17192d.toInt() -> legacy++
                    }
                }
                assertTrue("No dominant neutral surface on $route: neutral=$neutral legacy=$legacy",
                    neutral > width * height / 64 / 12 && neutral > legacy * 4)
                if (inkCheck) {
                    // Sample the actual screen only (not the annotation). Both colors were absent
                    // from the old navy result's large surfaces, so this catches that regression.
                    val count = mutableMapOf<Int, Int>()
                    for(y in 0 until height step 8) for(x in 0 until width step 8) {
                        val pixel = bmp.getPixel(x, y)
                        count[pixel] = (count[pixel] ?: 0) + 1
                    }
                    assertTrue("Result canvas must have a black background", (count[0xff000000.toInt()] ?: 0) > 100)
                    assertTrue("Result canvas must include charcoal metric surfaces", (count[0xff121212.toInt()] ?: 0) > 100)
                }
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color=0xffd4d9e5.toInt(); textSize=11f }
                canvas.drawText("ANEB  /  $route  ·  离线样例，非真机或业务测量",8f,height+17f,paint)
                if (dir != null) File(dir,"route-$route-offline-fixture.png").outputStream().use { check(bmp.compress(Bitmap.CompressFormat.PNG,100,it)) }
            } finally { bmp.recycle() }
        } finally {
            view.disposeComposition()
            recomposer.cancel()
            runner.cancel()
            controller.destroy()
        }
    }
}
