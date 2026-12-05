package com.aneb.probe.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.aneb.probe.data.VoiceResultEntity
import com.aneb.probe.engine.VoiceRunner
import com.aneb.probe.scoring.AqsScorer
import com.aneb.probe.scoring.BufferingDetector
import com.aneb.probe.ui.components.AnebDetailSection
import com.aneb.probe.ui.components.AnebPageIntro
import com.aneb.probe.ui.components.AnebSectionTitle
import com.aneb.probe.ui.components.AnebTopBar
import com.aneb.probe.ui.components.pressable
import com.aneb.probe.ui.theme.AnebTheme
import com.aneb.probe.ui.theme.Grade
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Profile 4 实时语音测量屏：消费 [VoiceRunner.Sample] 与 Room v15 `voice_result` 持久记录。
 *
 * - 主流程优先尝试 v2 `server-sim`（`/realtime-sim` WebSocket 多轮仿真），节点不支持时由
 *   [com.aneb.probe.data.VoiceResultRepository.runWithFallbackAndPersist] 自动降级 v1 `paced-proxy`；
 * - 连续性 mini-run（受控断连）独立卡片展示，不进入语音分；
 * - 仅 `Phase.Done` 样本落库，展示侧现算独立语音分（不写回 Room），并提供离线 JSON/CSV 导出。
 */
@Composable
fun VoiceScreen(
    nodeLabel: String,
    sample: VoiceRunner.Sample?,
    running: Boolean,
    otherRunActive: Boolean,
    fellBackToPacedProxy: Boolean,
    statusNotice: String?,
    onStart: () -> Unit,
    onCancel: () -> Unit,
    contSample: VoiceRunner.Sample?,
    contRunning: Boolean,
    onStartContinuity: () -> Unit,
    onCancelContinuity: () -> Unit,
    recentVoice: List<VoiceResultEntity>,
    exportStatus: String?,
    onExportJson: () -> Unit,
    onExportCsv: () -> Unit,
    onBack: () -> Unit,
) {
    val view = LocalView.current
    val activeVoiceRun = running || contRunning
    DisposableEffect(view, activeVoiceRun) {
        val prev = view.keepScreenOn
        if (activeVoiceRun) {
            view.keepScreenOn = true
        }
        onDispose { view.keepScreenOn = prev }
    }
    val colors = AnebTheme.colors
    val phase = sample?.phase
    val isSim = sample?.caliber == VoiceRunner.SIM_CALIBER

    val phaseLabel = when (phase) {
        VoiceRunner.Phase.Ping -> "时延基线测量中"
        VoiceRunner.Phase.Uplink -> "上行语音帧发送中（20ms 帧节奏）"
        VoiceRunner.Phase.Downlink -> "下行 TTS 帧流接收中（50fps）"
        VoiceRunner.Phase.Handshake -> "实时会话建立中（WebSocket）"
        VoiceRunner.Phase.Turns -> "多轮语音对话仿真中（8 轮·含打断）"
        VoiceRunner.Phase.Done -> "测量完成"
        null -> if (running) "准备中…" else "点击开始实时语音双工测量"
    }

    val (heroVal, heroUnit) = when (phase) {
        VoiceRunner.Phase.Ping -> VoiceFormat.msOrDash(sample.rttMs, decimals = 0) to "ms RTT"
        VoiceRunner.Phase.Uplink -> "${sample.framesSent}/${VoiceRunner.UPLINK_FRAMES}" to "上行帧"
        VoiceRunner.Phase.Downlink -> "${sample.framesRecv}/${VoiceRunner.DOWNLINK_FRAMES}" to "下行帧"
        VoiceRunner.Phase.Handshake -> "…" to "会话建立"
        VoiceRunner.Phase.Turns -> "${sample.framesRecv}" to "下行帧（${sample.turnsOk} 轮 OK）"
        VoiceRunner.Phase.Done -> {
            val (mouthEar, isProxy) = VoiceFormat.primaryMouthEar(sample.mouthEarProxyMs, sample.mouthEarBudgetMs)
            VoiceFormat.msOrDash(mouthEar, decimals = 0) to
                if (isProxy) "ms 口到耳（实测代理）" else "ms 口到耳预算"
        }
        null -> "—" to "口到耳"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        AnebTopBar(showBack = true, onBack = onBack, showMenu = false)
        AnebPageIntro(
            title = "实时双向语音",
            subtitle = "Profile 4 · 节点 $nodeLabel · 帧轨与口到耳代理独立计量，不计入 Token AQS",
            modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
        )

        // ---- 主读数与启动控制卡 ----
        Box(Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp, vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (sample != null) VoiceFormat.caliberLabel(sample.caliber) else "server-sim 优先",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.brand,
                    )
                    if (sample?.lowConfidence == true) {
                        Text(
                            ResultFormat.LOW_CONFIDENCE_LABEL,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.fair,
                        )
                    } else if (fellBackToPacedProxy) {
                        Text(
                            "已自动降级 paced-proxy",
                            fontSize = 12.sp,
                            color = colors.muted,
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    heroVal,
                    style = com.aneb.probe.ui.theme.AnebType.DisplayScore,
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Light,
                    color = colors.ink,
                )
                Text(heroUnit, fontSize = 12.sp, color = colors.muted)
                Spacer(Modifier.height(6.dp))
                Text(
                    phaseLabel,
                    fontSize = 13.sp,
                    color = colors.muted,
                )
                Spacer(Modifier.height(10.dp))

                val startBlocked = !running && (otherRunActive || contRunning)
                if (running) {
                    ClassicStopAction("取消测量", onCancel, Modifier.fillMaxWidth().testTag("voice_go_button")
                        .semantics { contentDescription = "取消语音测量" })
                } else {
                    VoiceStartAction(
                        if (startBlocked) "其他测试进行中" else "开始实时语音测量", !startBlocked, onStart,
                        Modifier.fillMaxWidth().testTag("voice_go_button").semantics { contentDescription = "开始实时语音测量" },
                    )
                }

                statusNotice?.let { notice ->
                    Spacer(Modifier.height(10.dp))
                    Text(notice, fontSize = 12.sp, color = colors.fair)
                }
            }
        }

        // ---- 帧间隔样本、双向计数与逐轮记录 ----
        AnebSectionTitle(
            text = "实时语音 · 上行与下行帧轨",
            modifier = Modifier.padding(top = 16.dp, start = 4.dp, bottom = 7.dp),
        )
        VoiceBidirectionalCockpit(sample = sample, running = running)

        // ---- 实时指标栅格（null 恒显 "—"，遵守 R-10） ----
        AnebSectionTitle(
            text = "语音核心指标",
            modifier = Modifier.padding(top = 16.dp, start = 4.dp, bottom = 7.dp),
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            VoiceMetricTile("RTT P50", VoiceFormat.msOrDash(sample?.rttMs), "ms", colors.ink, Modifier.weight(1f))
            VoiceMetricTile("网络抖动", VoiceFormat.msOrDash(sample?.jitterMs), "ms", colors.ink, Modifier.weight(1f))
            VoiceMetricTile("M7 最长静默", VoiceFormat.msOrDash(sample?.m7MaxFrameGapMs), "ms", colors.ink, Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            VoiceMetricTile("M3 上行帧抖动", VoiceFormat.msOrDash(sample?.upFrameJitterMs), "ms", colors.brand, Modifier.weight(1f))
            VoiceMetricTile(
                if (isSim) "M2' 下行净抖动" else "M2 下行帧抖动",
                VoiceFormat.msOrDash(if (isSim) sample?.downNetJitterMs else sample?.downFrameJitterMs),
                "ms",
                colors.ink,
                Modifier.weight(1f),
            )
            VoiceMetricTile(
                "近零到达占比",
                VoiceFormat.nearZeroRatioDisplay(sample?.voiceNearZeroArrivalRatio),
                "诊断",
                colors.muted,
                Modifier.weight(1f),
            )
        }
        if (isSim) {
            val simSample = sample!!
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VoiceMetricTile("M4 TTFB P50", VoiceFormat.msOrDash(simSample.ttfbP50Ms), "ms", colors.brand, Modifier.weight(1f))
                VoiceMetricTile("M5 轮次切换", VoiceFormat.msOrDash(simSample.turnSwitchP50Ms), "ms", colors.brand, Modifier.weight(1f))
                VoiceMetricTile("M6 打断停帧", VoiceFormat.msOrDash(simSample.bargeStopMaxMs), "ms", colors.brand, Modifier.weight(1f))
            }
        }

        // ---- 语音独立结论卡（仅 Done 相位显示） ----
        if (phase == VoiceRunner.Phase.Done) {
            Spacer(Modifier.height(14.dp))
            VoiceConclusionCard(sample!!)
        }

        // ---- 连续性 mini-run 卡（受控断连，独立口径不进语音分） ----
        AnebSectionTitle(
            text = "连续性子测（受控断连）",
            modifier = Modifier.padding(top = 16.dp, start = 4.dp, bottom = 7.dp),
        )
        VoiceContinuityCard(
            sample = contSample,
            running = contRunning,
            disabled = running || otherRunActive,
            onStart = onStartContinuity,
            onCancel = onCancelContinuity,
        )

        // ---- 最近语音落库记录与离线导出 ----
        AnebSectionTitle(
            text = "本地落库记录（${recentVoice.size}）",
            modifier = Modifier.padding(top = 16.dp, start = 4.dp, bottom = 7.dp),
        )
        VoiceHistoryExportCard(
            records = recentVoice,
            exportStatus = exportStatus,
            onExportJson = onExportJson,
            onExportCsv = onExportCsv,
        )

        Spacer(Modifier.height(14.dp))
        Text(
            VoiceFormat.CLAIM_SCOPE_TEXT +
                "；口到耳预算含编解码/抖动缓冲名义常数 ${VoiceRunner.CODEC_JB_BUDGET_MS.toInt()}ms。",
            fontSize = 12.sp,
            lineHeight = 15.sp,
            color = colors.faint,
            modifier = Modifier.padding(bottom = 28.dp),
        )
    }
}

@Composable
private fun VoiceBidirectionalCockpit(
    sample: VoiceRunner.Sample?,
    running: Boolean,
) {
    val colors = AnebTheme.colors
    val turns = sample?.liveTurnHistory.orEmpty()
    val totalTurns = (sample?.totalPlannedTurns ?: 8).coerceAtLeast(1)
    var selectedTurn by remember { mutableStateOf<Int?>(null) }
    androidx.compose.runtime.LaunchedEffect(running) { if (running) selectedTurn = null }
    val m7Gap = sample?.m7MaxFrameGapMs
    val m7Alert = m7Gap != null && m7Gap.isFinite() && m7Gap > 150.0
    val direction = sample?.liveDirection
    val activeTurnIdx = sample?.liveActiveTurnIndex

    val dirLabel = when (if (!running && sample != null && sample.phase != VoiceRunner.Phase.Done) "STOPPED" else direction) {
        "STOPPED" -> "测量已停止 · 保留 ${turns.size} 轮记录"
        "PING" -> "时延基线探测中"
        "UPLINK" -> (if (activeTurnIdx != null) "第 ${activeTurnIdx + 1} 轮 · 上行发声中（20ms 帧）" else "上行 20ms 帧节奏校准中")
        "WAITING_AI" -> (if (activeTurnIdx != null) "第 ${activeTurnIdx + 1} 轮 · 等待 AI 首帧开口" else "建立全双工会话中")
        "DOWNLINK" -> (if (activeTurnIdx != null) "第 ${activeTurnIdx + 1} 轮 · AI 回复中（50fps 帧）" else "下行语音流接收中")
        "BARGE_IN" -> (if (activeTurnIdx != null) "第 ${activeTurnIdx + 1} 轮 · 触发打断停帧测试" else "打断停帧测试")
        "DONE" -> "测量结束 · 已记录 ${turns.size} 轮"
        else -> (if (running) "准备实时语音会话…" else "待机 · 等待开始")
    }

    val instJit = sample?.liveInstantJitterMs?.takeIf { it.isFinite() && it >= 0 }
    AnebDetailSection(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(dirLabel, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, color = colors.ink)
            Text("实时抖动 " + (instJit?.let { VoiceFormat.msOrDash(it) + " ms" } ?: "—"),
                fontSize = 12.sp, color = colors.muted)
            VoiceIntervalPlot(sample)

            // 汇总样本计数与下方逐轮观测分开，不把帧数换算为时长或完成率。
            VoiceDuplexRail(
                label = "上行语音轨（我说话 · 20ms 帧）",
                stats = "${if (sample?.phase == VoiceRunner.Phase.Done && sample.caliber == VoiceRunner.SIM_CALIBER) "校准阶段" else "样本计数"} ${sample?.framesSent ?: "—"} 帧 · M3 抖动 ${VoiceFormat.msOrDash(sample?.upFrameJitterMs)} ms",
                accent = colors.brand,
            )
            VoiceDuplexRail(
                label = "下行语音轨（AI 回复 · 50fps 帧）",
                stats = "样本计数 ${sample?.framesRecv ?: "—"} 帧 · M7 最大间隔 ${VoiceFormat.msOrDash(m7Gap)} ms",
                accent = if (m7Alert) colors.poor else colors.ink,
            )

            VoiceTurnTimeline(sample, running, selectedTurn) { selectedTurn = it }

            val populated = turns.filter { it.turnIndex in 0 until totalTurns }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("逐轮口到耳代理与首帧响应", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = colors.ink)
                Text("青色：口到耳代理  ·  灰色：下行 TTFB  ·  虚线：400ms 参考线",
                    fontSize = 12.sp, lineHeight = 18.sp, color = colors.muted)
                if (populated.none { (it.mouthEarMs?.isFinite() == true) || (it.ttfbMs?.isFinite() == true) }) {
                    Text("暂无逐轮耗时读数", fontSize = 13.sp, color = colors.muted)
                } else Canvas(Modifier.fillMaxWidth().height(78.dp)) {
                    val limit = maxOf(400.0, populated.maxOf { p ->
                        maxOf(p.mouthEarMs?.takeIf { it.isFinite() } ?: 0.0, p.ttfbMs?.takeIf { it.isFinite() } ?: 0.0)
                    }) * 1.05
                    fun y(ms: Double) = size.height * (1f - (ms / limit).coerceIn(0.0, 1.0).toFloat())
                    val ref = y(400.0)
                    drawLine(colors.muted, Offset(0f, ref), Offset(size.width, ref), 1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(7f, 6f)))
                    val slot = size.width / totalTurns
                    val width = slot * .18f
                    populated.forEach { pt ->
                        val left = (pt.turnIndex + .28f) * slot
                        listOf(pt.mouthEarMs to colors.brand, pt.ttfbMs to colors.muted).forEachIndexed { n, (ms, tint) ->
                            if (ms != null && ms.isFinite() && ms >= 0.0) {
                                val top = y(ms)
                                drawRect(tint, Offset(left + n * width * 1.3f, top), Size(width, size.height - top))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun VoiceStartAction(label: String, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val colors = AnebTheme.colors
    Box(modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp))
        .background(if (enabled) colors.brand else colors.surfaceMuted)
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .padding(horizontal = 12.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
        Text(label, color = if (enabled) colors.background else colors.muted, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

/** Engine snapshots contain RTTs first, upload callback spacing next, then a bounded MIXED
 * queue of uplink enqueue spacing and downlink receive spacing. No microphone or FFT source. */
@Composable
private fun VoiceIntervalPlot(sample: VoiceRunner.Sample?) {
    val colors = AnebTheme.colors
    val raw = sample?.liveFrameIntervalsMs.orEmpty()
    val points = raw.map { it.takeIf { v -> v.isFinite() && v >= 0.0 } }
    val high = points.filterNotNull().maxOrNull()
    val title = when (sample?.phase) {
        VoiceRunner.Phase.Ping -> "Echo 往返耗时"
        VoiceRunner.Phase.Uplink -> "上行发送回调间隔"
        else -> "帧间隔观测"
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, color = colors.ink, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        if (high == null) {
            Text("暂无可用样本", color = colors.muted, fontSize = 13.sp, modifier = Modifier.padding(vertical = 12.dp))
        } else {
            Text("窗口峰值 " + VoiceFormat.msOrDash(high) + " ms  ·  " + points.count { it != null } + " 个样本",
                color = colors.muted, fontSize = 12.sp)
            Canvas(Modifier.fillMaxWidth().height(68.dp).padding(vertical = 4.dp)
                .semantics { contentDescription = title + "趋势，按样本先后排列" }) {
                val stroke = 1.6.dp.toPx()
                val radius = 2.3.dp.toPx()
                val extent = (size.width - 2f * radius).coerceAtLeast(0f)
                val h = (size.height - 2f * radius).coerceAtLeast(0f)
                val scale = maxOf(high, 1.0)
                for (frac in listOf(0f, .5f, 1f)) {
                    val y = radius + h * frac
                    drawLine(colors.hairline, Offset(0f,y), Offset(size.width,y), 1.dp.toPx())
                }
                var previous: Offset? = null
                points.forEachIndexed { i,v ->
                    if (v == null) { previous = null; return@forEachIndexed }
                    val x = if (points.size == 1) size.width / 2f else radius + extent * i / (points.size - 1)
                    val end = Offset(x, radius + h * (1f - (v / scale).toFloat()))
                    previous?.let { drawLine(colors.brand, it, end, stroke, cap = StrokeCap.Round) }
                    drawCircle(colors.brand, radius = if (points.size < 16 || previous == null || i == points.lastIndex) radius else stroke / 2f, center = end)
                    previous = end
                }
            }
            val source = when (sample?.phase) {
                VoiceRunner.Phase.Ping -> "Echo 样本"
                VoiceRunner.Phase.Uplink -> "发送回调间隔"
                else -> "含上行入队与下行到达间隔"
            }
            Text("$source · 按样本顺序，非音频波形", color = colors.muted, fontSize = 12.sp, lineHeight = 18.sp)
        }
    }
}

@Composable
private fun VoiceDuplexRail(
    label: String,
    stats: String,
    accent: Color,
) {
    val colors = AnebTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = colors.ink)
        Text(stats, fontSize = 12.sp, color = accent)
    }
}

@Composable
private fun VoiceMetricTile(
    label: String,
    value: String,
    unit: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    val colors = AnebTheme.colors
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(colors.surfaceMuted.copy(alpha = .36f))
            .padding(vertical = 11.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(label, fontSize = 12.sp, lineHeight = 16.sp, color = colors.muted)
        Spacer(Modifier.height(4.dp))
        Text(value, fontSize = 17.sp, fontWeight = FontWeight.Medium, color = accent)
        Text(unit, fontSize = 12.sp, color = colors.faint)
    }
}

@Composable
private fun VoiceConclusionCard(sample: VoiceRunner.Sample) {
    val colors = AnebTheme.colors
    val result = remember(sample) { VoiceFormat.scoreSample(sample) } ?: return
    val score = result.score
    val grade = score?.let { Grade.fromAqsScore(it) }
    val accent = if (score == null) colors.muted else colors.gradeColor(grade)
    val tableName = AqsScorer.VOICE_WEIGHTS_TABLE_BY_VERSION[result.aqsVersion] ?: "?"

    AnebDetailSection(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "语音体验分（独立口径）",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = accent,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    score?.let { String.format(Locale.ROOT, "%.1f", it) } ?: "—",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = accent,
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(VoiceFormat.verdictFor(result), fontSize = 13.sp, lineHeight = 17.sp, color = colors.ink)
            if (result.subScores.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "子分 " + result.subScores.entries.joinToString(" · ") { (k, v) ->
                        "$k ${String.format(Locale.ROOT, "%.0f", v)}"
                    } + "（表 $tableName · ${result.aqsVersion}）",
                    fontSize = 12.sp,
                    color = colors.muted,
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                if (sample.caliber == VoiceRunner.SIM_CALIBER) {
                    "帧接收 ${sample.framesRecv} · ${sample.turnsOk} 轮 protocol_ok（emitted 对账口径）"
                } else {
                    "帧接收 ${sample.framesRecv}/${VoiceRunner.DOWNLINK_FRAMES}（TCP 重传掩盖真丢帧，仅计数参考）"
                },
                fontSize = 12.sp,
                color = colors.faint,
            )
            Text(
                "近零到达占比 ${VoiceFormat.nearZeroRatioDisplay(sample.voiceNearZeroArrivalRatio)}" +
                    "（帧间隔 <${BufferingDetector.NEAR_ZERO_ARRIVAL_US}µs，缓冲突发诊断，不进语音分）",
                fontSize = 12.sp,
                color = colors.faint,
            )
        }
    }
}

@Composable
private fun VoiceContinuityCard(
    sample: VoiceRunner.Sample?,
    running: Boolean,
    disabled: Boolean,
    onStart: () -> Unit,
    onCancel: () -> Unit,
) {
    val colors = AnebTheme.colors
    AnebDetailSection(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("受控断连检出与重建", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.ink)
                if (sample?.phase == VoiceRunner.Phase.Done) {
                    val complete = sample.continuityDetectMs != null && sample.continuityResumeMs != null
                    Text(
                        if (complete) "完成" else "部分缺席",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (complete) colors.excellent else colors.fair,
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            when {
                sample == null && !running -> Text(
                    "服务端受控 WS 硬关：测断连检出与新会话重建耗时。单次事件，观测口径不进语音分，与真实蜂窝断网严格分口径。",
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    color = colors.muted,
                )
                running && sample?.phase != VoiceRunner.Phase.Done -> {
                    val phaseText = when (sample?.phase) {
                        VoiceRunner.Phase.Handshake -> "断连会话建立中…"
                        VoiceRunner.Phase.Turns ->
                            if (sample.continuityDetectMs != null) "已检出断连，重建新会话中…"
                            else "轮次运行中（收帧 ${sample.framesRecv}）…"
                        else -> "准备中…"
                    }
                    Text(phaseText, fontSize = 13.sp, color = colors.brand)
                }
                sample?.phase == VoiceRunner.Phase.Done -> {
                    Text(
                        "检出 ${VoiceFormat.msOrDash(sample.continuityDetectMs, decimals = 0)} ms · " +
                            "重建 ${VoiceFormat.msOrDash(sample.continuityResumeMs, decimals = 0)} ms · " +
                            "LOW/INCONCLUSIVE（单次受控事件）",
                        fontSize = 13.sp,
                        color = colors.ink,
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            if (running) ClassicStopAction("取消连续性子测", onCancel, Modifier.fillMaxWidth())
            else VoiceStartAction("触发连续性 mini-run", !disabled, onStart, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun VoiceHistoryExportCard(
    records: List<VoiceResultEntity>,
    exportStatus: String?,
    onExportJson: () -> Unit,
    onExportCsv: () -> Unit,
) {
    val colors = AnebTheme.colors
    val fmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.US) }
    AnebDetailSection(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            if (records.isEmpty()) {
                Text("暂无语音落库记录，完成一次测量后可在此查看与离线导出。", fontSize = 13.sp, color = colors.muted)
            } else {
                records.take(10).forEachIndexed { idx, r ->
                    if (idx > 0) Spacer(Modifier.height(8.dp))
                    val (mouthEar, _) = VoiceFormat.primaryMouthEar(r.mouthEarProxyMs, r.mouthEarBudgetMs)
                    val m7 = r.m7MaxFrameGapMs?.let { " · M7 ${VoiceFormat.msOrDash(it, decimals = 0)}ms" } ?: ""
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "${fmt.format(Date(r.tsEpochMs))} · ${VoiceFormat.caliberLabel(r.caliber)}" +
                                    if (r.lowConfidence) " · 低置信" else "",
                                fontSize = 13.sp,
                                color = colors.ink,
                                maxLines = 1,
                            )
                            Text(
                                "RTT ${VoiceFormat.msOrDash(r.rttMs, decimals = 0)}ms$m7",
                                fontSize = 12.sp,
                                color = colors.muted,
                                maxLines = 1,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "${VoiceFormat.msOrDash(mouthEar, decimals = 0)} ms",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.brand,
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VoiceExportButton(
                    label = "导出 JSON",
                    enabled = records.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                    onClick = onExportJson,
                )
                VoiceExportButton(
                    label = "导出 CSV",
                    enabled = records.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                    onClick = onExportCsv,
                )
            }
            exportStatus?.let { status ->
                Spacer(Modifier.height(8.dp))
                Text(status, fontSize = 12.sp, color = colors.muted)
            }
        }
    }
}

@Composable
private fun VoiceExportButton(
    label: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val colors = AnebTheme.colors
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(11.dp))
            .background(if (enabled) colors.brand.copy(alpha = .08f) else Color.Transparent)
            .border(1.dp, if (enabled) colors.brand.copy(alpha = 0.35f) else colors.hairline, RoundedCornerShape(11.dp))
            .pressable(enabled = enabled, onClick = onClick)
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (enabled) colors.brand else colors.faint,
        )
    }
}
