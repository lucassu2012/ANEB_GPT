package com.aneb.probe.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aneb.probe.R
import com.aneb.probe.engine.LiveTelemetry
import com.aneb.probe.ui.components.AnebGlyph
import com.aneb.probe.ui.components.AnebIcon
import com.aneb.probe.ui.components.AnebMetric
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.aneb.probe.ui.components.AnebWordmark
import com.aneb.probe.ui.theme.AnebTheme
import com.aneb.probe.ui.theme.LocalReducedMotion
import java.util.Locale
import kotlin.math.roundToInt

/**
 * AI 对话 / 编码 Agent / 多模态巡检实时测试工作台：
 * - 上半区：22Hz 高频网络与 SSE 实时遥测控制台（自动缩放微抖动脉冲柱 + 250ms 瞬时速率曲线，
 *   从启动首 150ms 即实时跳动，清晰放大真实网络波动与卡顿尖峰）；
 * - 下半区：严格固定高度（368dp）自动滚动的真实业务作业窗口（商业决策深度对话 /
 *   Cursor 级 Coding Agent Diff + 工具执行轨 / 4K 真实机房光路 AI 视觉巡检），绝不因内容增长抖动高度；
 * - 100% R-16 只读投影，零 emoji，零测量路径干预。
 */
@Composable
fun TestingScreen(
    logs: List<String>,
    telemetry: LiveTelemetry,
    nodeLabel: String,
    radioEvidenceLimited: Boolean,
    onCancel: () -> Unit,
) {
    val view = LocalView.current
    DisposableEffect(view) {
        val prev = view.keepScreenOn
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = prev }
    }
    val colors = AnebTheme.colors
    val progress = remember(logs.size) { TestProgressParser.parse(logs) }
    val activeProfileId = remember(telemetry.phase, progress.currentProfileId) {
        telemetry.phase?.substringBefore('#')?.takeIf { it.isNotBlank() } ?: progress.currentProfileId
    }

    // 优先使用 250ms 高敏短窗瞬时 SSE 到达速率，大幅提升刷新灵敏度与波动幅度表现
    val instantRate = telemetry.fastStreamRatePerSec ?: telemetry.streamArrivalRatePerSec
    val series = when {
        telemetry.streamActive -> "到达速率（ev/s）"
        telemetry.liveSubPhase == "upload" -> "上行速率（Mbps）"
        else -> "链路 RTT（ms）"
    }
    val rateHistory = remember(progress.runId, activeProfileId, series) { mutableStateListOf<Double>() }
    LaunchedEffect(progress.runId, activeProfileId, series, telemetry) {
        val sample = when {
            telemetry.streamActive -> instantRate
            telemetry.liveSubPhase == "upload" -> telemetry.upMbps
            else -> telemetry.rttMs
        }
        if (sample != null && sample.isFinite() && sample >= 0.0) {
            rateHistory += sample
            while (rateHistory.size > 48) rateHistory.removeAt(0)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp),
    ) {
        // ---- 顶栏 ----
        Box(Modifier.fillMaxWidth().height(52.dp)) {
            LiveNavControl(LiveMark.Close, "取消测量", onCancel, Modifier.align(Alignment.CenterStart))
            AnebWordmark(Modifier.align(Alignment.Center))
            Text(
                "${(progress.fraction * 100).roundToInt()}%",
                fontSize = 12.sp,
                style = com.aneb.probe.ui.theme.AnebType.StatValue,
                fontWeight = FontWeight.Bold,
                color = colors.brand,
                modifier = Modifier.align(Alignment.CenterEnd),
            )
        }

        // ---- 场景流水线指示 ----
        ScenarioPipelineStepper(activeProfileId = activeProfileId, progress = progress)

        // ---- 上半区：高频实时指标与动态放大波形示波台（位置固定在业务窗上方）----
        TopQualityMetrics(telemetry = telemetry, activeProfileId = activeProfileId)
        Spacer(Modifier.height(8.dp))
        LiveHighFreqTelemetryConsole(
            telemetry = telemetry,
            instantRate = instantRate,
            rateHistory = rateHistory.toList(),
            seriesLabel = series,
        )

        Spacer(Modifier.height(10.dp))

        // ---- 下半区：严格固定高度（368dp）真实业务场景滚动视窗（大小恒定不跳动）----
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
        Spacer(Modifier.height(16.dp))
        Text("业务现场", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = colors.ink)
        Spacer(Modifier.height(5.dp))
        AuthenticWorkloadViewport(
            profileId = activeProfileId,
            runId = progress.runId,
            telemetry = telemetry,
            instantRate = instantRate,
            phaseName = progress.phaseName,
        )

        // ---- 底部紧凑链路与节点信息条 ----
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
        FooterStatusStrip(
            nodeLabel = nodeLabel,
            telemetry = telemetry,
            radioEvidenceLimited = radioEvidenceLimited,
        )
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun ScenarioPipelineStepper(
    activeProfileId: String?,
    progress: TestProgressParser.LiveProgress,
) {
    val colors = AnebTheme.colors
    val steps = listOf(
        "s1_chat" to "AI 对话", "s2_coding_agent" to "编码 Agent", "s3_multimodal" to "多模态巡检",
    )
    val activeIdx = steps.indexOfFirst { it.first == activeProfileId }.takeIf { it >= 0 }
        ?: progress.scenarioIndex.coerceIn(0, 2)

    Box(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(1.dp).align(Alignment.BottomCenter).background(colors.hairline))
        Row(Modifier.fillMaxWidth()) {
            steps.forEachIndexed { idx, (_, label) ->
                val current = idx == activeIdx
                val state = when {
                    progress.finished || idx < activeIdx -> "已完成"
                    current -> "当前阶段"
                    else -> "待执行"
                }
                Column(Modifier.weight(1f).semantics(mergeDescendants = true) { stateDescription = state },
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Row(Modifier.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (idx < activeIdx || progress.finished) {
                            AnebIcon(glyph = AnebGlyph.Check, tint = colors.muted, size = 12.dp)
                            Spacer(Modifier.width(3.dp))
                        }
                        Text(label, fontSize = 12.sp, fontWeight = if (current) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (current) colors.ink else colors.muted)
                    }
                    Box(Modifier.width(32.dp).height(2.dp).background(if (current) colors.brand else Color.Transparent))
                }
            }
        }
    }
}

@Composable
private fun TopQualityMetrics(
    telemetry: LiveTelemetry,
    activeProfileId: String?,
) {
    val colors = AnebTheme.colors
    val thirdMetric = if (activeProfileId == "s3_multimodal" && telemetry.upMbps != null) {
        AnebMetric("上行吞吐", String.format(Locale.ROOT, "%.1f", telemetry.upMbps), "Mbps")
    } else if (telemetry.ttftMs != null) {
        AnebMetric("首字 TTFT", "${telemetry.ttftMs.roundToInt()}", "ms")
    } else if (telemetry.liveStreamGapMs != null && telemetry.streamActive) {
        AnebMetric("实时间隔", "${telemetry.liveStreamGapMs.roundToInt()}", "ms")
    } else {
        AnebMetric("首字 TTFT", "—", "ms")
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 15.dp)) {
        listOf(
            AnebMetric("链路 RTT", telemetry.rttMs?.let { String.format(Locale.ROOT, "%.1f", it) } ?: "—", "ms"),
            AnebMetric("实时抖动", telemetry.jitterMs?.let { String.format(Locale.ROOT, "%.1f", it) } ?: "—", "ms"),
            thirdMetric,
        ).forEach { metric ->
            Column(Modifier.weight(1f)) {
                Text(metric.label, fontSize = 12.sp, color = colors.muted)
                Text(buildAnnotatedString {
                    append(metric.value)
                    withStyle(SpanStyle(fontSize = 12.sp, color = colors.muted)) { append(" ${metric.unit}") }
                }, color = colors.ink, fontSize = 21.sp)
            }
        }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
}

/**
 * 22Hz 高频实时网络与 SSE 示波台：
 * - 上方主读数以 250ms 高敏短窗速率实时跳动；
 * - 100dp 固定示波窗同时绘制「36 柱毫秒级到达间隔微脉冲（自动缩放放大波动幅度）」+
 *   「自动缩放高速率折线 + 末尾发光扫描点」，确保任何 2–50ms 网络波动与停顿瞬间肉眼可见。
 */
@Composable
private fun LiveHighFreqTelemetryConsole(
    telemetry: LiveTelemetry,
    instantRate: Double?,
    rateHistory: List<Double>,
    seriesLabel: String,
) {
    val colors = AnebTheme.colors
    val gapMs = telemetry.liveStreamGapMs
    val stallingNow = telemetry.streamActive && gapMs != null && gapMs >= 250.0
    val subPhase = telemetry.liveSubPhase
    val accent = if (stallingNow) colors.poor else colors.brand

    val (metricTitle, metricValue, metricUnit) = when {
        telemetry.streamActive && instantRate != null -> Triple(
            "SSE 实时到达速率（250ms 瞬时窗）",
            String.format(Locale.ROOT, "%.1f", instantRate),
            "ev/s",
        )
        subPhase == "upload" && telemetry.upMbps != null -> Triple(
            "多模态载荷实时上行速率",
            String.format(Locale.ROOT, "%.1f", telemetry.upMbps),
            "Mbps",
        )
        subPhase == "tool_loop" -> Triple(
            "Agent 工具链往返调用",
            "${telemetry.liveToolRound}/${telemetry.liveToolTotalRounds.coerceAtLeast(1)}",
            "rounds",
        )
        telemetry.rttMs != null -> Triple(
            "链路 Echo 实时时延探测",
            String.format(Locale.ROOT, "%.1f", telemetry.rttMs),
            "ms",
        )
        else -> Triple("SSE 实时到达速率", "—", "ev/s")
    }

    // Before the second SSE event the engine may supply Echo RTTs as fallback, not SSE gaps.
    val intervals = if (telemetry.streamActive && telemetry.liveStreamEvents < 2) emptyList() else telemetry.liveRecentIntervalsMs
    val peakInterval = intervals.maxOrNull()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(Modifier.weight(1f)) {
                Text(metricTitle, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = colors.ink)
                Text(
                    buildString {
                        append("事件 ${telemetry.liveStreamEvents.takeIf { it > 0 } ?: telemetry.tokensReceived}")
                        if (telemetry.stallCount > 0) append(" · 累计卡顿 ${telemetry.stallCount}")
                        peakInterval?.let {
                            append(if (telemetry.streamActive) " · 峰值间隔 " else " · 峰值 RTT ")
                            append("${it.roundToInt()}ms")
                        }
                    },
                    fontSize = 12.sp,
                    color = colors.muted,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    metricValue,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Medium,
                    color = accent,
                )
                Spacer(Modifier.width(3.dp))
                Text(
                    metricUnit,
                    fontSize = 12.sp,
                    color = colors.muted,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        ActualSampleChart(
            bars = intervals.takeLast(36), line = rateHistory,
            barsLabel = if (telemetry.streamActive) "柱：到达间隔（ms）" else "柱：Echo RTT（ms）",
            lineLabel = "线：采样趋势 · $seriesLabel",
        )
        if (stallingNow) Text("流式停顿 ${gapMs?.roundToInt()} ms", color = colors.poor, fontSize = 12.sp)
    }
}

/**
 * 固定高度（368dp）真实业务场景滚动视窗：
 * - 框体高度严格锁定 368dp，切换场景或持续吐字时绝不撑开、绝不跳动；
 * - 内部独立垂直滚动并随真实 SSE 到达自动平滑跟底，呈现真实生产级对话 / IDE / 视觉巡检体验。
 */
@Composable
private fun AuthenticWorkloadViewport(
    profileId: String?,
    runId: String?,
    telemetry: LiveTelemetry,
    instantRate: Double?,
    phaseName: String,
) {
    val colors = AnebTheme.colors
    val gapMs = telemetry.liveStreamGapMs
    val stallingNow = telemetry.streamActive && gapMs != null && gapMs >= 250.0
    val chatCase = remember(runId) {
        RealisticScenarioCatalog.chatCases[RealisticScenarioCatalog.pickIndex(runId, RealisticScenarioCatalog.chatCases.size)]
    }
    val codingCase = remember(runId) {
        RealisticScenarioCatalog.codingCases[RealisticScenarioCatalog.pickIndex(runId, RealisticScenarioCatalog.codingCases.size)]
    }
    val visionCase = remember(runId) {
        RealisticScenarioCatalog.multimodalVisionCases[
            RealisticScenarioCatalog.pickIndex(runId, RealisticScenarioCatalog.multimodalVisionCases.size),
        ]
    }
    val stageAccent = colors.brand
    val glyph = when (profileId) {
        "s2_coding_agent" -> AnebGlyph.Code
        "s3_multimodal" -> AnebGlyph.Image
        else -> AnebGlyph.Chat
    }
    val headerTitle = when (profileId) {
        "s2_coding_agent" -> "${codingCase.fileName} · Coding Agent (${codingCase.language})"
        "s3_multimodal" -> visionCase.headerTitle
        else -> "AI 对话助手 · ${chatCase.headerTitle}"
    }

    val statusText = when {
        stallingNow -> "流式停顿 ${gapMs?.roundToInt()} ms"
        telemetry.streamActive && instantRate != null -> "生成中 · ${instantRate.roundToInt()} ev/s"
        telemetry.liveSubPhase == "upload" -> telemetry.liveUploadProgress?.let { "上传 ${(it * 100).roundToInt()}%" } ?: "上行传输中"
        telemetry.liveSubPhase == "tool_loop" -> "工具调用 ${telemetry.liveToolRound}/${telemetry.liveToolTotalRounds.coerceAtLeast(1)}"
        telemetry.liveSubPhase == "echo" -> "Echo 时延校准"
        telemetry.liveSubPhase == "think" -> "深度推理中…"
        else -> "$phaseName 就绪"
    }
    val statusColor = if (stallingNow) colors.poor else colors.muted

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(368.dp), // 严格固定高度：内容在内部自动滚动，外框大小永不变动
    ) {
        // ---- 仿真实应用固定顶栏 ----
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                AnebIcon(glyph = glyph, tint = stageAccent, size = 15.dp)
                Spacer(Modifier.width(7.dp))
                Text(
                    headerTitle,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(6.dp))
            Text(
                statusText,
                fontSize = 11.sp,
                color = statusColor,
            )
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))

        // ---- 内部独立滚动工作区（自动跟随最新流式输出滚动）----
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(vertical = 8.dp),
        ) {
            when (profileId) {
                "s2_coding_agent" -> CodingWorkspaceBody(codingCase = codingCase, telemetry = telemetry)
                "s3_multimodal" -> MultimodalWorkspaceBody(visionCase = visionCase, telemetry = telemetry)
                else -> ChatWorkspaceBody(chatCase = chatCase, telemetry = telemetry)
            }
        }
    }
}

@Composable
private fun ChatWorkspaceBody(
    chatCase: RealisticScenarioCatalog.ChatCase,
    telemetry: LiveTelemetry,
) {
    val colors = AnebTheme.colors
    val bodyScroll = rememberScrollState()
    // 1:1 绑定真实 SSE 到达事件（每事件约 2.1 个汉字），与上方 250ms 瞬时速率曲线完全同速启停
    val revealed = revealedCountFloat(telemetry, chatCase.answerBody.length, charsPerEvent = 2.1)
    val shown = if (revealed > 0) chatCase.answerBody.substring(0, revealed) else ""
    val thinkRevealed = when {
        telemetry.streamActive || revealed > 0 -> chatCase.thinkingBody.length
        telemetry.liveSubPhase == "think" -> (chatCase.thinkingBody.length * 0.72f).roundToInt()
        telemetry.rttMs != null -> (chatCase.thinkingBody.length * 0.35f).roundToInt()
        else -> 0
    }

    LaunchedEffect(revealed, thinkRevealed) {
        bodyScroll.scrollTo(bodyScroll.maxValue)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(bodyScroll),
    ) {
        // 用户真实业务提问气泡
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Text(
                chatCase.prompt,
                fontSize = 14.sp,
                lineHeight = 21.sp,
                color = colors.ink,
                modifier = Modifier
                    .fillMaxWidth(0.90f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.hairline.copy(alpha = .45f))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }

        Spacer(Modifier.height(9.dp))

        // 真实深度思考块（类似 DeepSeek / 豆包深度思考折叠区）
        if (thinkRevealed > 0) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 7.dp),
            ) {
                Text(
                    if (revealed > 0) chatCase.thinkingLabelDone else chatCase.thinkingLabelActive,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.muted,
                )
                Text(
                    chatCase.thinkingBody.substring(0, thinkRevealed),
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    color = colors.muted,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
            Spacer(Modifier.height(9.dp))
        }

        // AI 流式回复正文（按真实 SSE 到达逐字推进，自动跟底滚动）
        Column(modifier = Modifier.fillMaxWidth()) {
            Text("AI 回复", fontSize = 12.sp, color = colors.muted)
            Spacer(Modifier.height(4.dp))
            Column(Modifier.fillMaxWidth()) {
                if (shown.isEmpty()) {
                    Text(
                        "正在等待首字流式响应到达…",
                        fontSize = 13.sp,
                        color = colors.muted,
                    )
                } else {
                    Text(
                        buildAnnotatedString {
                            append(shown)
                            if (telemetry.streamActive) {
                                withStyle(SpanStyle(color = colors.brand, fontWeight = FontWeight.Bold)) {
                                    append(" |")
                                }
                            }
                        },
                        fontSize = 14.sp,
                        lineHeight = 22.sp,
                        color = colors.ink,
                    )
                }
            }
        }
    }
}

@Composable
private fun CodingWorkspaceBody(
    codingCase: RealisticScenarioCatalog.CodingCase,
    telemetry: LiveTelemetry,
) {
    val colors = AnebTheme.colors
    val bodyScroll = rememberScrollState()
    // 严格 1:1 按真实 SSE 事件逐字符打字（每 SSE event ~4.2 字符），确保代码生成快慢与上方实时 ev/s 曲线严丝合缝！
    val totalChars = codingCase.totalChars
    val charBudget = when {
        telemetry.liveStreamEvents > 0 ->
            (telemetry.liveStreamEvents * 4.2).roundToInt().coerceIn(24, totalChars)
        telemetry.tokensReceived > 0 ->
            (telemetry.tokensReceived * 2.4).roundToInt().coerceIn(24, totalChars)
        telemetry.streamActive -> 28
        else -> 0
    }

    // 把 charBudget 切分为“已完成整行 + 当前正在逐字符敲击的活动行”
    val visibleLines = remember(codingCase.id, charBudget) {
        if (charBudget <= 0) {
            codingCase.diffLines.take(2).mapIndexed { idx, (m, l) -> Triple(idx, m, l) }
        } else {
            var remaining = charBudget
            val out = ArrayList<Triple<Int, Char, String>>()
            for ((idx, pair) in codingCase.diffLines.withIndex()) {
                if (remaining <= 0) break
                val (marker, line) = pair
                if (remaining >= line.length + 1) {
                    out.add(Triple(idx, marker, line))
                    remaining -= (line.length + 1)
                } else {
                    out.add(Triple(idx, marker, line.substring(0, remaining.coerceAtMost(line.length))))
                    remaining = 0
                }
            }
            out
        }
    }

    val toolRound = telemetry.liveToolRound
    val toolSteps = codingCase.toolSteps
    val completedTools = when {
        toolRound > 0 -> toolRound.coerceIn(1, toolSteps.size)
        charBudget >= (totalChars * 0.85).roundToInt() -> 3
        telemetry.streamActive -> 2
        telemetry.rttMs != null -> 1
        else -> 0
    }

    LaunchedEffect(charBudget, completedTools) {
        bodyScroll.scrollTo(bodyScroll.maxValue)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(bodyScroll),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 真实 Agent 工具执行流水线
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "AGENT TOOL CHAIN · ${codingCase.branch}",
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.brand2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "$completedTools/${toolSteps.size}",
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = colors.muted,
                )
            }
            toolSteps.forEachIndexed { idx, step ->
                val done = idx < completedTools
                val active = idx == completedTools
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AnebIcon(
                        glyph = if (done) AnebGlyph.Check else AnebGlyph.Code,
                        tint = when {
                            done -> colors.excellent
                            active -> colors.brand2
                            else -> colors.faint
                        },
                        size = 11.dp,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        step,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = if (done || active) colors.ink else colors.faint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        // 真实 IDE 行号 + 多语言语法高亮 + 逐字符实时键入 Diff 窗口
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.hairline.copy(alpha = .22f))
                .padding(vertical = 6.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 3.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    codingCase.fullPath,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    color = colors.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    codingCase.diffStat,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = colors.excellent,
                )
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
            Spacer(Modifier.height(4.dp))
            visibleLines.forEachIndexed { pos, (origIdx, marker, partialLine) ->
                val isTypingTail = telemetry.streamActive && pos == visibleLines.lastIndex && charBudget < totalChars
                val bg = when (marker) {
                    '+' -> colors.excellent.copy(alpha = .15f)
                    '-' -> colors.poor.copy(alpha = .15f)
                    else -> Color.Transparent
                }
                val markerColor = when (marker) {
                    '+' -> colors.excellent
                    '-' -> colors.poor
                    else -> colors.faint
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(bg)
                        .padding(horizontal = 8.dp, vertical = 1.8.dp),
                ) {
                    Text(
                        String.format(Locale.ROOT, "%3d", codingCase.baseLineNumber + origIdx),
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        color = colors.faint,
                        modifier = Modifier.width(24.dp),
                    )
                    Text(
                        marker.toString(),
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = markerColor,
                        modifier = Modifier.width(12.dp),
                    )
                    Text(
                        highlightCodeLine(
                            line = partialLine,
                            showCursor = isTypingTail,
                            ink = colors.ink,
                            kwColor = colors.brand2,
                            typeColor = colors.brand,
                            litColor = colors.fair,
                        ),
                        fontSize = 11.sp,
                        lineHeight = 17.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }
            }
        }
    }
}

@Composable
private fun MultimodalWorkspaceBody(
    visionCase: RealisticScenarioCatalog.MultimodalVisionCase,
    telemetry: LiveTelemetry,
) {
    val colors = AnebTheme.colors
    val bodyScroll = rememberScrollState()
    val reducedMotion = LocalReducedMotion.current
    val upFrac = when {
        telemetry.liveUploadProgress != null -> telemetry.liveUploadProgress
        telemetry.streamActive || telemetry.upMbps != null -> 1f
        else -> 0.12f
    }
    val isUploading = telemetry.liveSubPhase == "upload" || (upFrac < 0.99f && !telemetry.streamActive)
    val revealed = revealedCountFloat(telemetry, visionCase.analysisBody.length, charsPerEvent = 2.2)
    val shown = if (revealed > 0) visionCase.analysisBody.substring(0, revealed) else ""

    val scanPos = if (isUploading && !reducedMotion) {
        val transition = rememberInfiniteTransition(label = "vision-upload-scan")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Reverse),
            label = "vision-scan-line",
        ).value
    } else {
        upFrac
    }

    LaunchedEffect(revealed) {
        bodyScroll.scrollTo(bodyScroll.maxValue)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(bodyScroll),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        // 真实 4K 巡检/航拍/AOI 实拍照片 + AI 视觉识别框 + 激光扫描幕布
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(146.dp)
                .clip(RoundedCornerShape(12.dp))
                .border(1.dp, colors.excellent.copy(alpha = 0.45f), RoundedCornerShape(12.dp)),
        ) {
            Image(
                painter = painterResource(id = visionCase.imageRes),
                contentDescription = visionCase.headerTitle,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Canvas(Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                if (isUploading) {
                    val splitY = h * upFrac.coerceIn(0.05f, 0.98f)
                    drawRect(
                        color = Color.Black.copy(alpha = .60f),
                        topLeft = Offset(0f, splitY),
                        size = Size(w, h - splitY),
                    )
                    val laserY = h * scanPos.coerceIn(0.04f, 0.96f)
                    drawLine(
                        color = colors.excellent,
                        start = Offset(0f, laserY),
                        end = Offset(w, laserY),
                        strokeWidth = 2.dp.toPx(),
                    )
                } else {
                    val boxStroke = Stroke(width = 1.5.dp.toPx())
                    visionCase.boxes.forEach { b ->
                        val boxColor = when (b.tone) {
                            "fair" -> colors.fair
                            "brand" -> colors.brand
                            else -> colors.excellent
                        }
                        drawRoundRect(
                            color = boxColor,
                            topLeft = Offset(w * b.x, h * b.y),
                            size = Size(w * b.w, h * b.h),
                            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                            style = boxStroke,
                        )
                    }
                }
            }
            Text(
                "${visionCase.fileName} · ${visionCase.resolutionTag}",
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(7.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(Color.Black.copy(alpha = .78f))
                    .padding(horizontal = 6.dp, vertical = 2.5.dp),
            )
            Text(
                if (isUploading) {
                    val mbpsTxt = telemetry.upMbps?.let { " · ${String.format(Locale.ROOT, "%.1f", it)} Mbps" }.orEmpty()
                    "上行 ${(upFrac * 100).roundToInt()}%$mbpsTxt"
                } else {
                    visionCase.detectionSummary
                },
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                color = if (isUploading) colors.brand else colors.excellent,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(7.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(Color.Black.copy(alpha = .80f))
                    .padding(horizontal = 6.dp, vertical = 2.5.dp),
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(Color.Black.copy(alpha = .54f)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(upFrac.coerceIn(0.04f, 1f))
                        .fillMaxHeight()
                        .background(colors.excellent),
                )
            }
        }

        // AI 视觉多模态诊断流式报告
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 9.dp),
        ) {
            Text(
                visionCase.reportTitle,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.excellent,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                if (shown.isNotEmpty()) {
                    shown + if (telemetry.streamActive) " |" else ""
                } else if (isUploading) {
                    "正在上传 4K 现场原图至视觉多模态推理节点，上传完毕立即启动结构化视觉识别…"
                } else {
                    "原图已送达推理节点，正在执行目标检测与多模态深度诊断…"
                },
                fontSize = 14.sp,
                lineHeight = 21.sp,
                color = if (shown.isNotEmpty()) colors.ink else colors.muted,
            )
        }
    }
}

@Composable
private fun FooterStatusStrip(
    nodeLabel: String,
    telemetry: LiveTelemetry,
    radioEvidenceLimited: Boolean,
) {
    val colors = AnebTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            "节点 $nodeLabel · ${telemetry.rat ?: if (radioEvidenceLimited) "网络基线" else "实时链路"}",
            fontSize = 11.sp,
            color = colors.muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            telemetry.rsrp?.let { "RSRP $it dBm" } ?: "R-16 只读遥测",
            fontSize = 11.sp,
            style = com.aneb.probe.ui.theme.AnebType.Caption,
            color = colors.faint,
        )
    }
}

private fun highlightCodeLine(
    line: String,
    showCursor: Boolean,
    ink: Color,
    kwColor: Color,
    typeColor: Color,
    litColor: Color,
) = buildAnnotatedString {
    val keywords = setOf(
        "override", "fun", "val", "var", "if", "else", "return", "try", "catch", "while", "for",
        "true", "false", "throw", "private", "suspend", "class", "func", "defer", "select", "case",
        "export", "readonly", "const", "void", "new", "def", "self", "not", "and", "or", "in", "raise", "continue",
    )
    val types = setOf(
        "QuicSession", "IOException", "Endpoint", "ConnectionResult", "AtomicLong",
        "StreamScheduler", "StreamPlan", "AudioPacket", "PlayoutChunk", "InferenceRequest",
        "RoutingDecision", "WorkerState", "PrefixHashRing", "ClusterOverloadedError",
    )
    val tokens = Regex("(\"[^\"]*\")|(\\b[A-Za-z_][A-Za-z0-9_]*\\b)|([^A-Za-z0-9_\"]+)").findAll(line)
    for (m in tokens) {
        val tok = m.value
        val color = when {
            tok.startsWith("\"") -> litColor
            tok in keywords -> kwColor
            tok in types -> typeColor
            else -> ink
        }
        withStyle(SpanStyle(color = color)) { append(tok) }
    }
    if (showCursor) {
        withStyle(SpanStyle(color = typeColor, fontWeight = FontWeight.Bold)) { append("|") }
    }
}

private fun revealedCountFloat(telemetry: LiveTelemetry, maxLen: Int, charsPerEvent: Double): Int {
    val events = when {
        telemetry.liveStreamEvents > 0 -> telemetry.liveStreamEvents
        telemetry.tokensReceived > 0 -> telemetry.tokensReceived
        else -> 0
    }
    if (events <= 0) return 0
    return (events * charsPerEvent).roundToInt().coerceIn(1, maxLen)
}

/** run 进度派生；只解析既有日志合同，不改测量语义。 */
object TestProgressParser {
    data class LiveProgress(
        val runId: String?,
        val scenarioIndex: Int,
        val totalScenarios: Int,
        val phaseName: String,
        val fraction: Float,
        val ttftMs: Double?,
        val stallCount: Int,
        val finished: Boolean,
        val finishedRunId: String?,
        val currentProfileId: String? = null,
    ) {
        val liveHint: String get() = "正在测：${phaseName}的 token 流是否顺滑"
        val stallTickPositions: List<Int>
            get() = if (stallCount <= 0) emptyList() else (1..stallCount).map {
                ((it.toFloat() / (stallCount + 1)) * 60f * fraction).toInt().coerceIn(0, 59)
            }
    }

    private val profileNames = mapOf(
        "s1_chat" to "对话助手",
        "s2_coding_agent" to "编码 Agent",
        "s3_multimodal" to "多模态巡检",
    )

    fun parse(logs: List<String>): LiveProgress {
        var runId: String? = null
        var total = 3
        var scenarioIndex = 0
        var currentProfile: String? = null
        var completedKpis = 0
        var latestTtft: Double? = null
        var stalls = 0
        var finished = false
        var finishedRunId: String? = null
        for (line in logs) {
            when {
                line.startsWith("RUN_START ") -> runId = field(line, "run_id")
                line.startsWith("ORDER ") -> field(line, "order")?.let { total = it.split(',').size.coerceAtLeast(1) }
                line.startsWith("SCENARIO_START ") -> {
                    scenarioIndex = field(line, "order_index")?.toIntOrNull() ?: scenarioIndex
                    currentProfile = field(line, "scenario")?.substringBefore('#')
                }
                line.startsWith("SCENARIO_KPI ") -> {
                    completedKpis++
                    field(line, "t1_ms")?.toDoubleOrNull()?.let { latestTtft = it }
                    val t3 = field(line, "t3")?.toDoubleOrNull()
                    if (t3 != null && t3 > 0.0) stalls++
                }
                line.startsWith("RUN_END ") -> {
                    finished = true
                    finishedRunId = field(line, "run_id") ?: runId
                }
            }
        }
        val fraction = ((completedKpis.toFloat() + if (finished) 0f else 0.5f) / total).coerceIn(0f, 1f)
        return LiveProgress(
            runId = runId,
            scenarioIndex = scenarioIndex.coerceIn(0, (total - 1).coerceAtLeast(0)),
            totalScenarios = total,
            phaseName = profileNames[currentProfile] ?: "网络场景",
            fraction = fraction,
            ttftMs = latestTtft,
            stallCount = stalls,
            finished = finished,
            finishedRunId = finishedRunId,
            currentProfileId = currentProfile,
        )
    }

    private fun field(line: String, key: String): String? =
        Regex("(?:^|\\s)${Regex.escape(key)}=(\\S+)").find(line)?.groupValues?.get(1)
}
