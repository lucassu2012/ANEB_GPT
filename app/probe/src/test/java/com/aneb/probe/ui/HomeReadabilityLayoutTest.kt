package com.aneb.probe.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.material3.Text
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.viewinterop.AndroidView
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
class HomeReadabilityLayoutTest {
    @Test fun normalWidthUsesBottomInfoList() = checkHome(390, 1f)
    @Test fun oddWidthKeepsTheSameReadingOrder() = checkHome(391, 1f)
    @Test fun narrowWithLargeTextDoesNotDropSpecialtyEntry() = checkHome(320, 1.5f)

    private fun checkHome(width: Int, scale: Float) {
        val mode = mutableStateOf(AnebTestMode.TOKEN_EXPERIENCE)
        val page = mutableStateOf(ClassicHomePage.Test)
        var visits = 0
        var activePlayers = 0
        var nativePlayer: View? = null
        val diagnostics = mutableListOf<AnebTestMode>()
        withScreen(width, scale, {
            Box(Modifier.fillMaxSize()) {
            HomeScreen(
                page = page.value, onPage = { page.value = it },
                lastRun = null, lastBasicRun = null, testMode = mode.value,
                onTestModeChange = { mode.value = it }, running = false,
                connectionLabel = "离线界面样本", nodeLabel = "本地预览", onStart = {},
                onOpenServer = {}, onOpenPrototype = {}, onOpenLastResult = {},
                onOpenLastBasicResult = {}, showPrototypeEntry = false,
                onOpenVoice = {}, onOpenAppCompanion = {}, onOpenProfiles = {}, onOpenReachBoard = {},
                onOpenDouyinObservation = { visits++ }, onStartDiagnostic = { diagnostics += it },
                fixedPlayerContent = { back ->
                    DisposableEffect(Unit) { activePlayers++; onDispose { activePlayers--; nativePlayer = null } }
                    FixedPlayerSurface(onBack = back, player = {
                        // Same native layout boundary as the WebView, without making a network request.
                        AndroidView(factory = { ctx -> View(ctx).also { nativePlayer = it } },
                            modifier = Modifier.fillMaxSize())
                    }) { Text("离线速率区") }
                },
            )
            if(page.value == ClassicHomePage.Test) AnebTabBar(current = MainTab.Test, onSelect = {}, modifier = Modifier.align(Alignment.BottomCenter))
            }
        }) { view, frame ->
            val first = node(view, "网络诊断").positionInRoot
            val second = node(view, "独立专项").positionInRoot
            assertEquals(first.x, second.x, 1f)
            assertTrue(second.y > first.y)
            assertNull(findNode(view, "实时 AI 语音"))
            val label = node(view, "GO")
            var ring: SemanticsNode? = label
            while (ring != null && ring.config.getOrNull(SemanticsActions.OnClick) == null) ring = ring.parent
            val control = requireNotNull(ring) { "An unselected home keeps a disabled GO ring" }.boundsInRoot
            assertTrue(ring.config.contains(SemanticsProperties.Disabled))
            assertEquals("Ring centered horizontally", width / 2f, control.center.x, 1.5f)
            assertEquals("Ring stays circular", control.width, control.height, 1.5f)
            assertTrue("Preserve large GO, not just its centered label", control.width in width * .43f..width * .47f)
            if(scale == 1f) {
                val go = node(view, "GO").boundsInRoot.center.y
                assertTrue("GO should be centered in the launch area: $go", go in 260f..435f)
                assertTrue(second.y < node(view, "测试").positionInRoot.y)
            }
            savePreview(view, "home-${width}-offline-fixture.png")
            fun action(text: String): SemanticsNode {
                var n: SemanticsNode? = node(view, text)
                while (n != null && n.config.getOrNull(SemanticsActions.OnClick) == null) n = n.parent
                return requireNotNull(n)
            }
            fun tap(text: String) {
                assertTrue(action(text).config.getOrNull(SemanticsActions.OnClick)?.action?.invoke() == true)
                frame()
            }
            node(view,"选择一个应用")
            assertEquals(0, activePlayers)
            tap("抖音")
            node(view, "抖音 · 固定作品")
            node(view, "网络诊断")
            assertEquals(0, activePlayers)
            assertFalse(action("GO").config.contains(SemanticsProperties.Disabled))
            tap("GO")
            // Re-run native traversal after the route swap before reading installed child geometry.
            frame()
            val viewport = requireNotNull(nativePlayer)
            assertTrue(viewport.isAttachedToWindow)
            val origin = IntArray(2).also { view.getLocationInWindow(it) }
            val playerOrigin = IntArray(2).also { viewport.getLocationInWindow(it) }
            assertArrayEquals("No header or side inset before the player", origin, playerOrigin)
            assertEquals(width, view.width)
            assertEquals("Fill actual host width", view.width, viewport.width)
            assertEquals("Half actual host height", view.height / 2, viewport.height)
            assertNull(findNode(view,"网络诊断"))
            assertNull(findNode(view,"AI 应用"))
            assertNull(findNode(view, "GO"))
            assertEquals(1, activePlayers)
            assertEquals(0, visits)
            tap("返回首页")
            node(view, "选择一个应用")
            assertEquals(0, activePlayers)
            for ((tab, app, expected) in listOf(Triple("短视频","红果短剧","红果短剧 · 选集播放"),
                Triple("AI 应用","DeepSeek","DeepSeek · 文本问答"), Triple("AI 应用","豆包","豆包 · 文本问答"),
                Triple("实时语音","豆包","豆包 · AI 语音对话"), Triple("实时语音","微信","微信 · 一对一语音通话"))) {
                tap(tab)
                tap(app)
                node(view, expected)
                assertEquals(0, activePlayers)
                assertNull(findNode(view,"GO"))
                assertTrue(generateSequence(node(view, "未接入")) { it.parent }
                    .any { it.config.contains(SemanticsProperties.Disabled) })
            }
            assertEquals(0, visits)
            assertTrue(diagnostics.isEmpty())
            // Returning to a category restores its last App, never an unrelated available GO.
            for ((tab, expected) in listOf("短视频" to "红果短剧 · 选集播放",
                "AI 应用" to "豆包 · 文本问答", "实时语音" to "微信 · 一对一语音通话")) {
                tap(tab)
                node(view, expected)
                assertNull(findNode(view, "GO"))
            }
            tap("短视频")
            tap("抖音")
            assertEquals(0, activePlayers)
            tap("GO")
            assertNotNull(nativePlayer)
            assertNull(findNode(view, "GO"))
            assertEquals(1, activePlayers)
            assertEquals(0, visits)
            tap("返回首页")
            tap("网络诊断")
            assertEquals(0, activePlayers)
            for ((title, expected) in listOf("基础测速" to AnebTestMode.NETWORK_BASIC, "高负载并发" to AnebTestMode.NETWORK_RESPONSIVENESS,
                "AI 对话 / 编码仿真" to AnebTestMode.TOKEN_EXPERIENCE)) {
                tap(title)
                assertEquals(expected, diagnostics.last())
            }
            assertEquals(3, diagnostics.size)
            assertEquals(0, visits)
            savePreview(view, "home-diagnostics-${width}-offline-fixture.png")
            page.value = ClassicHomePage.Test
            frame()
            node(view, "选择一个应用")
            assertEquals(0, activePlayers)
            var feature: SemanticsNode? = node(view,"独立专项")
            while(feature != null && feature.config.getOrNull(SemanticsActions.OnClick) == null) feature = feature.parent
            assertTrue(feature?.config?.getOrNull(SemanticsActions.OnClick)?.action?.invoke() == true)
            frame()
            node(view,"实时 AI 语音")
            assertNull(findNode(view,"GO"))
            tap("抖音上滑观察（手动）")
            assertEquals(1, visits)
            savePreview(view, "home-features-${width}-offline-fixture.png")
            page.value = ClassicHomePage.Connection
            frame()
            node(view,"当前承载")
            node(view,"测试接入策略")
            savePreview(view, "home-connection-${width}-offline-fixture.png")
        }
    }

    @Test fun incompleteResultExplainsMissingValues() {
        val fixture = TestRun(
            runId = "offline-ui-fixture", startedAtEpochMs = 0L, serverBase = "https://example.invalid",
            mode = "quick", scenarioOrder = "", transport = "wifi", kpiSet = "v0.1",
            aqsVersion = "v0.1", profileVersions = "{}", schemaVersion = "v1", profileSource = "offline-ui-fixture",
            appVersionName = null, appVersionCode = null, guardMetadata = null, aqsScore = null,
            aqsLowConfidence = null, aqsVetoApplied = null, aqsNotComputableReason = "offline-ui-fixture",
            status = "aborted:offline-ui-fixture", reportStatus = null,
        )
        withScreen(390, 1f, {
            ResultScreen(fixture, emptyList(), false, null, {}, {}, {})
        }) { view, _ ->
            node(view, "— 表示本次没有可用测量值")
            savePreview(view, "result-missing-offline-fixture.png")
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
        // This fixture hand-drives a ComposeView, not a normal traversing ViewRootImpl.
        // A route can replace all content while parent measure specs stay exactly the same.
        (view as? ViewGroup)?.getChildAt(0)?.forceLayout()
        view.forceLayout()
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(844, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, width, 844)
    }

    private fun node(view: ViewGroup, text: String): SemanticsNode =
            requireNotNull(findNode(view, text)) {
                val owner = (view.getChildAt(0) as ViewRootForTest).semanticsOwner
                fun labels(n: SemanticsNode): List<String> =
                    listOfNotNull(n.config.getOrNull(SemanticsProperties.Text)?.joinToString { it.text },
                        n.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString()) +
                        n.children.flatMap(::labels)
                "Missing text: $text; current semantics: " + labels(owner.unmergedRootSemanticsNode).joinToString(" | ")
            }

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
