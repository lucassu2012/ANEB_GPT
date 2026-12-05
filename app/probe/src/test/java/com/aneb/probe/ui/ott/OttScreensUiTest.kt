package com.aneb.probe.ui.ott

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import com.aneb.probe.ott.AiChatMetrics
import com.aneb.probe.ott.CompanionPassiveMetrics
import com.aneb.probe.ott.CompanionSamplePoint
import com.aneb.probe.ott.EdgeHostResult
import com.aneb.probe.ott.EdgeHostStatus
import com.aneb.probe.ott.EdgeProbeSummary
import com.aneb.probe.ott.NetworkContextSnapshot
import com.aneb.probe.ott.OttCategory
import com.aneb.probe.ott.OttCheckupItem
import com.aneb.probe.ott.OttCheckupProgress
import com.aneb.probe.ott.OttCompanionSession
import com.aneb.probe.ott.OttDiagnosis
import com.aneb.probe.ott.OttGrade
import com.aneb.probe.ott.OttLiveProgress
import com.aneb.probe.ott.OttRunStage
import com.aneb.probe.ott.OttScenarioCatalog
import com.aneb.probe.ott.OttScenarioResult
import com.aneb.probe.ott.RealModelApiMetrics
import com.aneb.probe.ott.VideoStreamMetrics
import com.aneb.probe.ott.VoiceCallMetrics
import com.aneb.probe.ui.HomeAppScenario
import com.aneb.probe.ui.theme.AnebTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OttScreensUiTest {

    @Test
    fun runningAiScreenKeepsFixedChartHeightAcrossSampleCounts() {
        val spec = OttScenarioCatalog.specFor(HomeAppScenario.DEEPSEEK_TEXT)
        val initialProg = OttLiveProgress(
            scenarioId = spec.id,
            app = spec.app,
            task = spec.task,
            category = OttCategory.AI_CHAT,
            stage = OttRunStage.EDGE_PROBE,
            fraction = 0.25f,
            statusDetail = "正在并发探测 DeepSeek 边缘节点",
            edgeHostResults = emptyList(),
            liveItlSamplesMs = emptyList(),
        )
        val populatedProg = initialProg.copy(
            stage = OttRunStage.TRAFFIC_REPLAY,
            fraction = 0.65f,
            statusDetail = "第 2/3 轮：流式生成回应 (@36 tok/s)",
            edgeHostResults = spec.edgeHosts.map {
                EdgeHostResult(it.host, it.role, status = EdgeHostStatus.OK, coldTtfbP50Ms = 45.0, warmRttP50Ms = 28.0)
            },
            liveItlSamplesMs = listOf(18.0, 24.0, 31.0, 42.0, 29.0, 66.0, 25.0, 21.0, 33.0, 27.0, 19.0, 28.0),
            activeMetricsNote = "已测 TTFT 240ms · 停顿 0次",
        )
        val sessionState = mutableStateOf(
            OttSessionState(
                running = true,
                mode = OttSessionMode.SINGLE,
                scenarioId = spec.id,
                progress = initialProg,
            ),
        )
        withScreen(390, 1f, {
            OttTestScreen(
                state = sessionState.value,
                nodeLabel = "阿里云深圳 miw2",
                onCancel = {},
                onRetest = {},
                onBack = {},
            )
        }) { view, frame ->
            val chartNode0 = tagNode(view, "ott_live_chart_box")
            val hEmpty = chartNode0.boundsInRoot.height
            val sizeEmpty = chartNode0.size.height
            assertTrue(hEmpty > 0f && sizeEmpty > 0)

            sessionState.value = sessionState.value.copy(progress = populatedProg)
            frame()
            val chartNode1 = tagNode(view, "ott_live_chart_box")
            val hPopulated = chartNode1.boundsInRoot.height
            val sizePopulated = chartNode1.size.height
            assertEquals("Chart measured height must stay identical", sizeEmpty, sizePopulated)
            assertEquals("Chart box height must stay identical as samples arrive", hEmpty, hPopulated, 0.5f)
            assertNoEmojis(view)
            node(view, "停止测试")
            savePreview(view, "ott-running-ai.png")
        }
    }

    @Test
    fun runningVideoAndVoiceScreensRenderWithoutEmojis() {
        val videoSpec = OttScenarioCatalog.specFor(HomeAppScenario.DOUYIN_SWIPE)
        withScreen(390, 1f, {
            OttTestScreen(
                state = OttSessionState(
                    running = true,
                    scenarioId = videoSpec.id,
                    progress = OttLiveProgress(
                        scenarioId = videoSpec.id,
                        app = videoSpec.app,
                        task = videoSpec.task,
                        category = OttCategory.SHORT_VIDEO,
                        stage = OttRunStage.TRAFFIC_REPLAY,
                        fraction = 0.55f,
                        statusDetail = "1080P · PLAYING · 缓冲 3200ms · 切屏 3次",
                        edgeHostResults = videoSpec.edgeHosts.map {
                            EdgeHostResult(it.host, it.role, status = EdgeHostStatus.OK, coldTtfbP50Ms = 38.0, warmRttP50Ms = 22.0)
                        },
                        liveThroughputSamplesMbps = listOf(4.2, 5.1, 3.8, 4.9, 5.5, 4.4),
                        liveRttSamplesMs = listOf(22.0, 26.0, 24.0, 29.0, 23.0, 25.0),
                    ),
                ),
                nodeLabel = "阿里云深圳 miw2",
                onCancel = {},
                onRetest = {},
                onBack = {},
            )
        }) { view, _ ->
            node(view, "实时下行吞吐 Mbps  ·  6 个样本")
            assertNoEmojis(view)
            savePreview(view, "ott-running-video.png")
        }

        val voiceSpec = OttScenarioCatalog.specFor(HomeAppScenario.WECHAT_CALL)
        withScreen(390, 1f, {
            OttTestScreen(
                state = OttSessionState(
                    running = true,
                    scenarioId = voiceSpec.id,
                    progress = OttLiveProgress(
                        scenarioId = voiceSpec.id,
                        app = voiceSpec.app,
                        task = voiceSpec.task,
                        category = OttCategory.LIVE_VOICE,
                        stage = OttRunStage.TRAFFIC_REPLAY,
                        fraction = 0.72f,
                        statusDetail = "Turns (DOWNLINK) · 收帧 450/900",
                        edgeHostResults = voiceSpec.edgeHosts.map {
                            EdgeHostResult(it.host, it.role, status = EdgeHostStatus.OK, coldTtfbP50Ms = 42.0, warmRttP50Ms = 26.0)
                        },
                        liveVoiceIntervalsMs = listOf(20.1, 19.8, 22.4, 20.5, 24.1, 20.0),
                    ),
                ),
                nodeLabel = "阿里云深圳 miw2",
                onCancel = {},
                onRetest = {},
                onBack = {},
            )
        }) { view, _ ->
            node(view, "20ms 语音帧到达间隔 ms  ·  6 个样本")
            assertNoEmojis(view)
            savePreview(view, "ott-running-voice.png")
        }
    }

    @Test
    fun resultScreensRenderDeepseekHongguoAndWechatReports() {
        val deepseek = buildResult(
            scenario = HomeAppScenario.DEEPSEEK_TEXT,
            edgeWarmRtt = 165.0,
            ai = AiChatMetrics(
                roundsCompleted = 3,
                roundsPlanned = 3,
                uploadMsMedian = 45.0,
                uploadMbps = 0.72,
                networkTtftP50Ms = 820.0,
                itlMedianMs = 68.0,
                itlP95Ms = 310.0,
                stallCount = 2,
                actualRateTps = 22.0,
                targetRateTps = 36.0,
                rateAchievementRatio = 0.61,
            ),
            realModelApiNote = "未配置与 DeepSeek 匹配的 API Key，L3 真实模型 API 未执行。",
        )
        withScreen(390, 1f, {
            OttScenarioResultView(result = deepseek, onRetest = {}, onBack = {}, onOpenApiKeySetup = {})
        }) { view, _ ->
            node(view, "瓶颈归因")
            node(view, "专业建议")
            node(view, "打开 DeepSeek 开始陪测")
            nodeContains(view, "未配置与 DeepSeek 匹配的 API Key")
            node(view, "去配置 API Key")
            assertNoEmojis(view)
            savePreview(view, "ott-result-deepseek.png")
        }

        val deepseekL3 = buildResult(
            scenario = HomeAppScenario.DEEPSEEK_TEXT,
            edgeWarmRtt = 30.0,
            ai = AiChatMetrics(
                roundsCompleted = 3,
                roundsPlanned = 3,
                uploadMsMedian = 18.0,
                uploadMbps = 2.1,
                networkTtftP50Ms = 210.0,
                itlMedianMs = 28.0,
                itlP95Ms = 62.0,
                stallCount = 0,
                actualRateTps = 35.0,
                targetRateTps = 36.0,
                rateAchievementRatio = 0.97,
            ),
            realModelApi = RealModelApiMetrics(
                presetId = "deepseek",
                model = "deepseek-chat",
                ttftMs = 3_100.0,
                tokensPerSec = 26.5,
                itlP95Ms = 88.0,
                httpCode = 200,
                statusNote = "HTTP 200",
            ),
        )
        withScreen(390, 1f, {
            OttScenarioResultView(result = deepseekL3, onRetest = {}, onBack = {}, onOpenApiKeySetup = {})
        }) { view, _ ->
            node(view, "L3 真实模型 API")
            node(view, "真实模型首字 TTFT")
            assertNoEmojis(view)
            savePreview(view, "ott-result-deepseek-l3.png")
        }

        val hongguo = buildResult(
            scenario = HomeAppScenario.HONGGUO_PLAY,
            edgeWarmRtt = 35.0,
            video = VideoStreamMetrics(
                avgMbps = 4.6,
                peakMbps = 6.2,
                rttP50Ms = 32.0,
                jitterMs = 11.0,
                firstFrameMs = 740.0,
                avgSwipeTtffMs = 820.0,
                stallCount = 0,
                totalStallMs = 0L,
                stallRatio = 0.0,
                swipeCount = 2,
                dominantTierLabel = "1080P",
                targetBitrateMbps = 1.8,
            ),
        )
        withScreen(390, 1f, {
            OttScenarioResultView(result = hongguo, onRetest = {}, onBack = {})
        }) { view, _ ->
            nodeContains(view, "字节跳动共用边缘")
            assertNoEmojis(view)
            savePreview(view, "ott-result-hongguo.png")
        }

        val wechat = buildResult(
            scenario = HomeAppScenario.WECHAT_CALL,
            edgeWarmRtt = 29.0,
            voice = VoiceCallMetrics(
                rttP50Ms = 38.0,
                networkJitterMs = 8.0,
                upFrameJitterP95Ms = 14.0,
                downFrameJitterP95Ms = 16.0,
                mouthEarProxyMs = 96.0,
                ttfbP50Ms = 42.0,
                maxFrameGapMs = 35.0,
                framesSent = 900,
                framesRecv = 900,
                plannedDownlinkFrames = 900,
                frameLossRate = 0.0,
                effectiveOneWayDelayMs = 71.0,
                eModelRFactor = 91.5,
                mosScore = 4.38,
            ),
        )
        withScreen(390, 1f, {
            OttScenarioResultView(result = wechat, onRetest = {}, onBack = {})
        }) { view, _ ->
            node(view, "E-model 语音 MOS")
            node(view, "4.38")
            assertNoEmojis(view)
            savePreview(view, "ott-result-wechat.png")
        }
    }

    @Test
    fun checkupAndHistoryScreensRenderCorrectly() {
        val items = OttScenarioCatalog.specs.mapIndexed { idx, s ->
            OttCheckupItem(
                scenarioId = s.id,
                app = s.app,
                task = s.task,
                category = s.category,
                grade = if (idx < 4) OttGrade.GOOD else OttGrade.FAIR,
                score = if (idx < 4) 81.0 else 64.0,
                oneLiner = "${s.app}·${s.task} 已实测",
                resultId = "res-${s.id}",
            )
        }

        withScreen(390, 1f, {
            OttCheckupScreen(
                state = OttSessionState(
                    running = true,
                    mode = OttSessionMode.CHECKUP,
                    checkup = OttCheckupProgress(
                        completedCount = 2,
                        totalCount = 6,
                        activeScenarioIndex = 2,
                        activeProgress = OttLiveProgress(
                            scenarioId = "DOUYIN_SWIPE",
                            app = "抖音",
                            task = "上滑刷视频",
                            category = OttCategory.SHORT_VIDEO,
                            stage = OttRunStage.TRAFFIC_REPLAY,
                            fraction = 0.45f,
                            statusDetail = "1080P · PLAYING",
                            liveThroughputSamplesMbps = listOf(3.4, 4.1, 3.9),
                            liveRttSamplesMs = listOf(28.0, 29.0, 27.0),
                        ),
                        items = items.take(2),
                    ),
                ),
                nodeLabel = "阿里云深圳 miw2",
                onCancel = {},
                onRetest = {},
                onOpenResultDetail = {},
                onBack = {},
            )
        }) { view, _ ->
            node(view, "停止体检")
            assertNoEmojis(view)
            savePreview(view, "ott-checkup-running.png")
        }

        withScreen(390, 1f, {
            OttCheckupScreen(
                state = OttSessionState(
                    running = false,
                    mode = OttSessionMode.CHECKUP,
                    checkup = OttCheckupProgress(
                        completedCount = 6,
                        totalCount = 6,
                        activeScenarioIndex = null,
                        items = items,
                        overallGrade = OttGrade.GOOD,
                        overallHeadline = "6 项完成：4 项良好以上，微信存在轻微抖动",
                        topRecommendations = listOf("建议 1", "建议 2", "建议 3"),
                        completed = true,
                    ),
                ),
                nodeLabel = "阿里云深圳 miw2",
                onCancel = {},
                onRetest = {},
                onOpenResultDetail = {},
                onBack = {},
            )
        }) { view, _ ->
            node(view, "核心改进建议 Top 3")
            node(view, "1. 建议 1")
            node(view, "3. 建议 3")
            assertNoEmojis(view)
            savePreview(view, "ott-checkup-done.png")
        }

        val histResults = listOf(
            buildResult(HomeAppScenario.DEEPSEEK_TEXT, edgeWarmRtt = 32.0, ai = AiChatMetrics(3, 3, networkTtftP50Ms = 240.0, itlMedianMs = 28.0, itlP95Ms = 60.0, targetRateTps = 36.0, actualRateTps = 35.0, rateAchievementRatio = 0.97)),
            buildResult(HomeAppScenario.DOUYIN_SWIPE, edgeWarmRtt = 29.0, video = VideoStreamMetrics(avgMbps = 5.2, firstFrameMs = 650.0, dominantTierLabel = "1080P", targetBitrateMbps = 2.5)),
        )
        withScreen(390, 1f, {
            OttHistoryScreen(results = histResults, onOpenDetail = {}, onBack = {})
        }) { view, _ ->
            node(view, "DeepSeek · 文本问答")
            node(view, "抖音 · 上滑刷视频")
            assertNoEmojis(view)
            savePreview(view, "ott-history.png")
        }
    }

    @Test
    fun companionStatesAndResultsRenderCorrectly() {
        val douyinWithComp = buildResult(
            scenario = HomeAppScenario.DOUYIN_SWIPE,
            edgeWarmRtt = 28.0,
            video = VideoStreamMetrics(
                avgMbps = 5.4,
                firstFrameMs = 640.0,
                dominantTierLabel = "1080P",
                targetBitrateMbps = 2.5,
            ),
            companion = CompanionPassiveMetrics(
                packageName = "com.ss.android.ugc.aweme",
                durationSec = 60,
                rxMbpsP50 = 6.2,
                rxMbpsP95 = 11.4,
                txMbpsP50 = 0.45,
                edgeRttP50Ms = 26.0,
                edgeRttP95Ms = 42.0,
                edgeJitterMs = 4.5,
                stallRiskHeadline = "陪测期间整机下行与公网边缘响应平稳",
                advice = "整机下行 P50 6.20 Mbps 高于目标 2.5 Mbps。 整机全部进程流量合计（含后台），非该 App 专属",
                samples = listOf(
                    CompanionSamplePoint(1, rxMbps = 5.2, txMbps = 0.3, edgeTcpRttMs = 25.0),
                    CompanionSamplePoint(2, rxMbps = 7.4, txMbps = 0.5, edgeTcpRttMs = null),
                    CompanionSamplePoint(3, rxMbps = 6.2, txMbps = 0.4, edgeTcpRttMs = 28.0),
                ),
            ),
        )
        withScreen(390, 1f, {
            OttScenarioResultView(result = douyinWithComp, onRetest = {}, onBack = {}, onStartCompanion = {})
        }) { view, _ ->
            node(view, "陪测采样")
            nodeContains(view, "整机全部进程流量合计")
            val chartHeight = tagNode(view, "ott_companion_chart_box").size.height
            assertTrue(chartHeight > 0)
            assertNoEmojis(view)
            savePreview(view, "ott-result-companion.png")
        }

        val hongguoUninstalled = buildResult(
            scenario = HomeAppScenario.HONGGUO_PLAY,
            edgeWarmRtt = 33.0,
            video = VideoStreamMetrics(avgMbps = 4.2, firstFrameMs = 800.0, dominantTierLabel = "1080P", targetBitrateMbps = 1.8),
        )
        withScreen(390, 1f, {
            OttScenarioResultView(
                result = hongguoUninstalled,
                onBack = {},
                isAppInstalled = { false },
            )
        }) { view, _ ->
            node(view, "未安装 红果短剧")
            assertNoEmojis(view)
        }

        val runningSession = OttCompanionSession.Running(
            resultId = douyinWithComp.resultId,
            app = "抖音",
            elapsedSec = 18,
            durationSec = 60,
            lastRxMbps = 6.5,
            lastRttMs = 27.0,
        )
        withScreen(390, 1f, {
            OttScenarioResultView(
                result = douyinWithComp,
                onBack = {},
                companionSession = runningSession,
                onStopCompanion = {},
            )
        }) { view, _ ->
            nodeContains(view, "陪测采样中")
            node(view, "结束陪测")
            assertNoEmojis(view)
        }
    }

    private fun buildResult(
        scenario: HomeAppScenario,
        edgeWarmRtt: Double,
        ai: AiChatMetrics? = null,
        video: VideoStreamMetrics? = null,
        voice: VoiceCallMetrics? = null,
        realModelApi: RealModelApiMetrics? = null,
        realModelApiNote: String? = null,
        companion: CompanionPassiveMetrics? = null,
    ): OttScenarioResult {
        val spec = OttScenarioCatalog.specFor(scenario)
        val edge = EdgeProbeSummary(
            hosts = spec.edgeHosts.map {
                EdgeHostResult(
                    host = it.host,
                    role = it.role,
                    isSharedParentEdge = it.isSharedParentEdge,
                    status = EdgeHostStatus.OK,
                    httpCode = 200,
                    firstDnsMs = 24.0,
                    tcpMsP50 = 32.0,
                    tlsMsP50 = 48.0,
                    coldTtfbP50Ms = 110.0,
                    warmRttP50Ms = edgeWarmRtt,
                    warmRttP95Ms = edgeWarmRtt + 12.0,
                    coldSamplesOk = 5,
                    warmSamplesOk = 5,
                )
            },
            reachableCount = spec.edgeHosts.size,
            totalCount = spec.edgeHosts.size,
            firstDnsMs = 24.0,
            tcpMsP50 = 32.0,
            tlsMsP50 = 48.0,
            coldTtfbP50Ms = 110.0,
            warmRttP50Ms = edgeWarmRtt,
            warmRttP95Ms = edgeWarmRtt + 12.0,
            warmJitterMs = 14.0,
            sharedParentEdge = spec.edgeHosts.any { it.isSharedParentEdge },
        )
        val net = NetworkContextSnapshot(transport = "WIFI", wifiBandLabel = "5 GHz", wifiRssiDbm = -58)
        val eval = OttDiagnosis.evaluate(
            spec,
            edge,
            aiChat = ai,
            video = video,
            voice = voice,
            networkContext = net,
            realModelApi = realModelApi,
        )
        return OttScenarioResult(
            resultId = "fixture-${spec.id}",
            scenarioId = spec.id,
            app = spec.app,
            task = spec.task,
            category = spec.category,
            startedAtEpochMs = 1_760_000_000_000L,
            finishedAtEpochMs = 1_760_000_030_000L,
            nodeLabel = "阿里云深圳 miw2",
            serverBase = "https://example.invalid:8443",
            edgeScopeNote = spec.edgeScopeNote,
            score = eval.score,
            grade = eval.grade,
            headline = eval.headline,
            networkContext = net,
            edge = edge,
            aiChat = ai,
            video = video,
            voice = voice,
            realModelApi = realModelApi,
            realModelApiNote = realModelApiNote,
            companion = companion,
            kpis = eval.kpis,
            bottlenecks = eval.bottlenecks,
            recommendations = eval.recommendations,
            disclaimer = "测试声明：L1 实测公网边缘，L2 回放于 ANEB 节点。",
        )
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
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(100, TimeUnit.MILLISECONDS)
            (view as? ViewGroup)?.getChildAt(0)?.forceLayout()
            view.forceLayout()
            view.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(844, View.MeasureSpec.EXACTLY),
            )
            view.layout(0, 0, width, 844)
        }
        try {
            view.setParentCompositionContext(recomposer)
            view.setContent {
                CompositionLocalProvider(LocalDensity provides Density(1f, scale)) {
                    AnebTheme(reducedMotion = true) { content() }
                }
            }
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

    private fun node(view: ViewGroup, text: String): SemanticsNode {
        val owner = (view.getChildAt(0) as ViewRootForTest).semanticsOwner
        fun find(n: SemanticsNode): SemanticsNode? {
            if (n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == text } == true) return n
            return n.children.firstNotNullOfOrNull(::find)
        }
        return requireNotNull(find(owner.unmergedRootSemanticsNode)) { "Missing text: $text" }
    }

    private fun nodeContains(view: ViewGroup, substring: String): SemanticsNode {
        val owner = (view.getChildAt(0) as ViewRootForTest).semanticsOwner
        fun find(n: SemanticsNode): SemanticsNode? {
            if (n.config.getOrNull(SemanticsProperties.Text)?.any { it.text.contains(substring) } == true) return n
            return n.children.firstNotNullOfOrNull(::find)
        }
        return requireNotNull(find(owner.unmergedRootSemanticsNode)) { "Missing substring: $substring" }
    }

    private fun tagNode(view: ViewGroup, tag: String): SemanticsNode {
        val owner = (view.getChildAt(0) as ViewRootForTest).semanticsOwner
        fun find(n: SemanticsNode): SemanticsNode? {
            if (n.config.getOrNull(SemanticsProperties.TestTag) == tag) return n
            return n.children.firstNotNullOfOrNull(::find)
        }
        return requireNotNull(find(owner.unmergedRootSemanticsNode)) { "Missing tag: $tag" }
    }

    private fun assertNoEmojis(view: ViewGroup) {
        val owner = (view.getChildAt(0) as ViewRootForTest).semanticsOwner
        fun collect(n: SemanticsNode): List<String> =
            (n.config.getOrNull(SemanticsProperties.Text)?.map { it.text }.orEmpty()) + n.children.flatMap(::collect)
        for (txt in collect(owner.unmergedRootSemanticsNode)) {
            for (ch in txt) {
                val type = Character.getType(ch)
                assertFalse("Emoji/Symbol found in '$txt'", type == Character.SURROGATE.toInt() || type == Character.OTHER_SYMBOL.toInt())
            }
        }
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
