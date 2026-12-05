package com.aneb.probe.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aneb.probe.engine.BasicSpeedPhase
import com.aneb.probe.engine.BasicSpeedResult
import com.aneb.probe.engine.BasicSpeedTelemetry
import com.aneb.probe.data.BasicSpeedResultEntity
import com.aneb.probe.ui.components.AnebDetailSection
import com.aneb.probe.ui.components.AnebMetric
import com.aneb.probe.ui.components.AnebMetricTrio
import com.aneb.probe.ui.components.AnebScoreRing
import com.aneb.probe.ui.components.AnebSparkline
import com.aneb.probe.ui.components.AnebWordmark
import com.aneb.probe.ui.components.pressable
import com.aneb.probe.ui.theme.AnebPalette
import com.aneb.probe.ui.theme.AnebTheme
import com.aneb.probe.ui.theme.LocalReducedMotion
import java.util.Locale

/** SpeedTest 风格的基础网络实时页；所有数字来自 [BasicSpeedTelemetry]，无样本时显示破折号。 */
@Composable
fun BasicSpeedTestingScreen(
    telemetry: BasicSpeedTelemetry,
    nodeLabel: String,
    onCancel: () -> Unit,
) {
    val view = LocalView.current
    DisposableEffect(view) {
        val prev = view.keepScreenOn
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = prev }
    }
    val colors = AnebTheme.colors
    val reducedMotion = LocalReducedMotion.current
    val isTransfer = telemetry.phase == BasicSpeedPhase.DOWNLOAD || telemetry.phase == BasicSpeedPhase.UPLOAD
    val live = telemetry.currentMbps?.takeIf { isTransfer && it.isFinite() && it >= 0 }
    val gaugeMax = speedometerCeiling(listOfNotNull(live, telemetry.phaseAverageMbps,
        telemetry.historyMbps.filter { it.isFinite() }.maxOrNull()).maxOrNull())
    val target = live?.div(gaugeMax)?.toFloat()?.coerceIn(0f, 1f) ?: 0f
    val needle by animateFloatAsState(
        targetValue = target,
        animationSpec = if (reducedMotion) tween(0) else spring(dampingRatio = 0.66f, stiffness = 220f),
        label = "basic-speed-needle",
    )
    val phaseColor = if (telemetry.phase == BasicSpeedPhase.UPLOAD) AnebPalette.Brand.Upload else colors.brand
    val history = telemetry.historyMbps.map { (it / gaugeMax).toFloat().coerceIn(0f, 1f) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        Box(Modifier.fillMaxWidth().height(52.dp)) {
            LiveNavControl(LiveMark.Close, "取消测速", onCancel, Modifier.align(Alignment.CenterStart))
            AnebWordmark(Modifier.align(Alignment.Center))
        }

        AnebMetricTrio(
            listOf(
                AnebMetric("Ping", telemetry.pingMs.oneOrDash(), "ms"),
                AnebMetric("抖动", telemetry.jitterMs.oneOrDash(), "ms"),
                AnebMetric("请求失败", telemetry.requestLossRate.percentOrDash(), "%"),
            ),
        )
        AnebSparkline(
            values = history,
            color = phaseColor,
            modifier = Modifier.fillMaxWidth().height(42.dp).padding(top = 9.dp),
            fill = true,
        )
        BasicPhaseRow(telemetry.phase)

        Box(Modifier.align(Alignment.CenterHorizontally).size(208.dp)) {
        AnebScoreRing(
            score = null,
            valueText = live?.let(::oneDecimal) ?: "—",
            fraction = if (live != null) needle else 0f,
            accent = phaseColor,
            label = if (live != null) "Mbps" else phaseLabel(telemetry.phase),
            supporting = if (live != null) {
                "${phaseLabel(telemetry.phase)} · 1 秒实时窗口"
            } else {
                "正在${phaseLabel(telemetry.phase)}"
            },
            modifier = Modifier.matchParentSize(),
            needleFraction = live?.let { needle },
            speedometerLayout = true,
        )
        val scaleColor = colors.muted
        Canvas(Modifier.matchParentSize()) {
            val r = size.minDimension / 2f
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = scaleColor.toArgb()
                textSize = 10.sp.toPx()
                textAlign = android.graphics.Paint.Align.CENTER
            }
            for (i in 0..20) {
                val rad = Math.toRadians(135.0 + 270.0 * i / 20)
                val axis = Offset(kotlin.math.cos(rad).toFloat(), kotlin.math.sin(rad).toFloat())
                val major = i % 5 == 0
                drawLine(scaleColor.copy(alpha = if (major) .85f else .45f),
                    center + axis * (r - 9.dp.toPx()), center + axis * (r - (if (major) 16.dp else 12.dp).toPx()),
                    strokeWidth = 1.dp.toPx())
                if (major) {
                    val pos = center + axis * (r - 30.dp.toPx())
                    val value = gaugeMax * i / 20
                    val label = if (value % 1 == 0.0) value.toInt().toString() else java.text.DecimalFormat("0.##").format(value)
                    drawIntoCanvas { it.nativeCanvas.drawText(label, pos.x, pos.y - (paint.ascent() + paint.descent()) / 2, paint) }
                }
            }
        }
        }

        // Separate layout regions: even at 0%/100%, the needle and pivot cannot cross the value.
        Column(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(live?.let(::oneDecimal) ?: "—", fontSize = 36.sp, lineHeight = 42.sp,
                fontWeight = FontWeight.Medium, color = colors.ink)
            Text(if (live != null) "Mbps" else phaseLabel(telemetry.phase),
                fontSize = 13.sp, color = phaseColor)
            Text(if (live != null) "${phaseLabel(telemetry.phase)} · 1 秒实时窗口" else "正在${phaseLabel(telemetry.phase)}",
                fontSize = 12.sp, color = colors.muted)
        }
        Text(
            "表盘 0–${gaugeMax.toInt()} Mbps · 无速率样本时不显示指针",
            fontSize = 11.sp,
            color = colors.faint,
            modifier = Modifier.align(Alignment.CenterHorizontally).padding(bottom = 12.dp),
        )

        if (telemetry.isResponsivenessMode) {
            LiveBufferbloatOscilloscopeCard(
                idlePingMs = telemetry.pingMs,
                liveLoadedRttMs = telemetry.liveLoadedRttMs,
                historyMs = telemetry.loadedRttHistoryMs,
                phase = telemetry.phase,
            )
            Spacer(Modifier.height(12.dp))
        }

        AnebDetailSection(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(horizontal = 13.dp, vertical = 11.dp)) {
                Text("真实测试节点", fontSize = 11.sp, color = colors.muted)
                Text(nodeLabel, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = colors.ink)
            }
        }
        Spacer(Modifier.height(12.dp))
        AnebMetricTrio(
            listOf(
                AnebMetric("当前", live.oneOrDash(), "Mbps", phaseColor),
                AnebMetric("阶段平均", telemetry.phaseAverageMbps.oneOrDash(), "Mbps"),
                AnebMetric("进度", oneDecimal(telemetry.progress * 100.0), "%"),
            ),
        )
        Spacer(Modifier.height(22.dp))
    }
}

@Composable
private fun LiveBufferbloatOscilloscopeCard(
    idlePingMs: Double?,
    liveLoadedRttMs: Double?,
    historyMs: List<Double>,
    phase: BasicSpeedPhase,
) {
    val colors = AnebTheme.colors
    val deltaMs = if (idlePingMs != null && liveLoadedRttMs != null) liveLoadedRttMs - idlePingMs else null
    val statusColor = when {
        deltaMs == null -> colors.brand
        deltaMs <= 40.0 -> colors.excellent
        deltaMs <= 120.0 -> colors.fair
        else -> colors.poor
    }
    val deltaBadge = when {
        deltaMs == null -> "等待满载回声…"
        else -> String.format(Locale.ROOT, "%+.0f ms 膨胀", deltaMs)
    }
    val phasePurpose = when (phase) {
        BasicSpeedPhase.IDLE, BasicSpeedPhase.PREPARING, BasicSpeedPhase.LATENCY ->
            "阶段 1/3 · 测空闲基准：记录网络空闲时的正常交互反应时间"
        BasicSpeedPhase.DOWNLOAD ->
            "阶段 2/3 · 模拟「边满载下载/刷高清视频边聊 AI」：观察延迟是否暴涨"
        BasicSpeedPhase.UPLOAD ->
            "阶段 3/3 · 模拟「边传大图/同步网盘边打 AI 语音」：检验上行排队卡顿"
        else ->
            "正在汇总高负载并发结论：对比空闲基准与满载延迟膨胀 Δ"
    }
    AnebDetailSection(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "高负载并发延迟监控（Bufferbloat）",
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.ink,
                    )
                    Text(
                        "虚线=空闲基线 ${idlePingMs.oneOrDash()} ms · 实线=${if (phase == BasicSpeedPhase.UPLOAD) "上传" else "下载"}满载实时 RTT",
                        fontSize = 11.sp,
                        color = colors.muted,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                Text(
                    deltaBadge,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = statusColor,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
            Text(
                phasePurpose,
                fontSize = 11.sp,
                lineHeight = 14.sp,
                color = colors.ink,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.surface)
                    .padding(horizontal = 9.dp, vertical = 6.dp),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(70.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.background)
                    .border(1.dp, colors.hairline, RoundedCornerShape(10.dp))
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    val maxMs = maxOf(
                        120.0,
                        (idlePingMs ?: 0.0) * 2.5,
                        (historyMs.maxOrNull() ?: 0.0) * 1.15,
                    )
                    if (idlePingMs != null && idlePingMs.isFinite()) {
                        val baseY = size.height * (1f - (idlePingMs / maxMs).toFloat().coerceIn(0f, 1f))
                        drawLine(
                            color = colors.muted,
                            start = Offset(0f, baseY),
                            end = Offset(size.width, baseY),
                            strokeWidth = 1.2.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(9f, 6f)),
                        )
                    }
                    if (historyMs.size >= 2) {
                        val path = Path()
                        val stepX = size.width / (historyMs.size - 1).coerceAtLeast(1)
                        historyMs.forEachIndexed { idx, v ->
                            val x = idx * stepX
                            val y = size.height * (1f - (v / maxMs).toFloat().coerceIn(0.04f, 1f))
                            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                        }
                        drawPath(
                            path = path,
                            color = colors.brand,
                            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
                        )
                    } else if (historyMs.size == 1) {
                        val y = size.height * (1f - (historyMs.first() / maxMs).toFloat().coerceIn(0.04f, 1f))
                        drawCircle(colors.brand, 3.dp.toPx(), Offset(size.width / 2f, y))
                    }
                }
                if (historyMs.isEmpty()) {
                    Text(
                        "进入满载下载/上传阶段后实时绘制延迟膨胀轨迹",
                        fontSize = 11.sp,
                        color = colors.faint,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
            }
        }
    }
}

@Composable
private fun BasicPhaseRow(phase: BasicSpeedPhase) {
    val colors = AnebTheme.colors
    val active = when (phase) {
        BasicSpeedPhase.IDLE, BasicSpeedPhase.PREPARING, BasicSpeedPhase.LATENCY -> 0
        BasicSpeedPhase.DOWNLOAD -> 1
        BasicSpeedPhase.UPLOAD -> 2
        else -> 3
    }
    val labels = listOf("Ping", "下载", "上传", "结论")
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        labels.forEachIndexed { index, label ->
            Text(label, fontSize = 11.sp, color = if (index == active) colors.brand else colors.faint)
            if (index < labels.lastIndex) {
                Box(
                    Modifier.weight(1f).padding(horizontal = 6.dp).height(1.dp)
                        .background(if (index < active) colors.brand else colors.hairline),
                )
            }
        }
    }
}

/** 基础测速结果页：分离“测量事实”与版本化产品结论。 */
@Composable
fun BasicSpeedResultScreen(
    result: BasicSpeedResult,
    onBack: () -> Unit,
    onOpenAppCompanion: (() -> Unit)? = null,
) {
    if (result.profileId == com.aneb.probe.engine.NetworkSpeedEngine.RESPONSIVENESS_PROFILE_ID) {
        LoadedResponsivenessScreen(result, onBack)
        return
    }
    val style = BasicResultStyle
    val conclusions = BasicSpeedConclusions.build(result)
    val douyin = remember(result.downloadMbps, result.pingMs, result.requestLossRate) {
        BusinessExperienceEvaluator.evaluateDouyin(result)
    }
    val scenarios = remember(result.downloadMbps, result.uploadMbps, result.pingMs, result.jitterMs) {
        AiScenarioAdvisor.advise(result.downloadMbps, result.uploadMbps, result.pingMs, result.jitterMs)
    }
    Column(Modifier.fillMaxSize().background(style.background).verticalScroll(rememberScrollState())) {
        Box(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 14.dp)) {
            LiveNavControl(LiveMark.Back, "返回", onBack, Modifier.align(Alignment.CenterStart))
            AnebWordmark(Modifier.align(Alignment.Center))
            ResultText("基础测速", 12, 18, style.mint, modifier = Modifier.align(Alignment.CenterEnd))
        }
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val narrow = maxWidth < 350.dp
            Column(Modifier.padding(horizontal = if (narrow) 12.dp else 16.dp)) {
                ResultText("网络基本能力", 25, 34, weight = FontWeight.Medium,
                    modifier = Modifier.padding(top = 7.dp).semantics { heading() })
                ResultText("下载、上传、Ping、抖动与应用层请求失败", 12, 19, style.secondary,
                    modifier = Modifier.padding(top = 5.dp, bottom = 19.dp))
                Row(Modifier.fillMaxWidth().background(style.panel, RoundedCornerShape(10.dp))
                    .padding(top = 15.dp, bottom = 16.dp).resultSeparators(2)) {
                    ResultSpeed("下载", result.downloadMbps.oneOrDash(), LiveMark.Download, style.mint, narrow, Modifier.weight(1f))
                    ResultSpeed("上传", result.uploadMbps.oneOrDash(), LiveMark.Upload, style.upload, narrow, Modifier.weight(1f))
                }
                Spacer(Modifier.height(9.dp))
                Row(Modifier.fillMaxWidth().background(style.panel, RoundedCornerShape(8.dp))
                    .padding(vertical = 12.dp).resultSeparators(3)) {
                    ResultMini("Ping", result.pingMs.oneOrDash(), "ms", Modifier.weight(1f))
                    ResultMini("抖动", result.jitterMs.oneOrDash(), "ms", Modifier.weight(1f))
                    ResultMini("请求失败", result.requestLossRate.percentOrDash(), "%", Modifier.weight(1f))
                }
                result.postLoadPingMs?.let {
                    ResultText("负载后 Ping ${oneDecimal(it)} ms", 12, 19, style.secondary, modifier = Modifier.padding(top = 9.dp))
                }
                ResultSectionTitle("测试结论", narrow)
                conclusions.forEach { item ->
                    val accent = when (item.tone) {
                        BasicSpeedConclusions.Tone.GOOD -> style.good
                        BasicSpeedConclusions.Tone.CAUTION -> style.caution
                        BasicSpeedConclusions.Tone.POOR -> style.poor
                        BasicSpeedConclusions.Tone.NEUTRAL -> style.missing
                    }
                    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
                        Box(Modifier.padding(top = 8.dp).size(6.dp).background(accent, CircleShape))
                        Spacer(Modifier.width(11.dp))
                        Column {
                            ResultText(item.title, 14, 21, weight = FontWeight.Medium)
                            ResultText(item.body, 12, 19, style.secondary, modifier = Modifier.padding(top = 3.dp))
                        }
                    }
                    ResultRule()
                }
                ResultSectionTitle("抖音短视频体验评估（P40 Pro 实测拐点校准）", narrow)
                Column(Modifier.fillMaxWidth().background(style.panel, RoundedCornerShape(9.dp)).padding(14.dp)) {
                    val badgeColor = when (douyin.tone) {
                        BusinessExperienceEvaluator.Tone.EXCELLENT, BusinessExperienceEvaluator.Tone.GOOD -> style.good
                        BusinessExperienceEvaluator.Tone.CAUTION -> style.caution
                        BusinessExperienceEvaluator.Tone.POOR -> style.poor
                        BusinessExperienceEvaluator.Tone.NEUTRAL -> style.missing
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        ResultText(douyin.title, 16, 25, weight = FontWeight.Medium, modifier = Modifier.weight(1f).semantics { heading() })
                        ResultText(douyin.badge, 12, 18, badgeColor, FontWeight.Medium)
                    }
                    ResultText(douyin.headline, 14, 22, modifier = Modifier.padding(top = 8.dp))
                    ResultText(douyin.detail, 12, 19, style.secondary, modifier = Modifier.padding(top = 6.dp))
                    Spacer(Modifier.height(6.dp))
                    ResultRule()
                    ResultText(douyin.calibrationBasis, 12, 19, style.secondary, modifier = Modifier.padding(top = 9.dp))
                    if (onOpenAppCompanion != null) {
                        Box(Modifier.fillMaxWidth().testTag("companion-run-${douyin.id}")
                            .clickable(role = Role.Button, onClick = onOpenAppCompanion).heightIn(min = 48.dp),
                            contentAlignment = Alignment.CenterStart) {
                            ResultText("打开抖音 / 豆包对照实测", 13, 19, style.mint, FontWeight.Medium)
                        }
                    }
                }
                ResultSectionTitle("AI 场景适配（按基础测速实测 · 良级门限）", narrow)
                Column(Modifier.fillMaxWidth().background(style.panel, RoundedCornerShape(9.dp)).padding(14.dp)) {
                    scenarios.forEachIndexed { index, v ->
                        if (index > 0) { Spacer(Modifier.height(10.dp)); ResultRule(); Spacer(Modifier.height(10.dp)) }
                        val statusText = when (v.suitable) { true -> "适合"; false -> "不适合"; null -> "— 无法判定" }
                        val statusColor = when (v.suitable) { true -> style.good; false -> style.poor; null -> style.missing }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            ResultText("${v.code} ${v.title}", 14, 21, weight = FontWeight.Medium, modifier = Modifier.weight(1f))
                            ResultText(statusText, 12, 18, statusColor, FontWeight.Medium)
                        }
                        ResultText(v.requirement, 12, 19, style.secondary, modifier = Modifier.padding(top = 3.dp))
                    }
                }
                Text("结论策略 ${BasicSpeedConclusions.POLICY_ID} · 测量范围仅限 ANEB 应用到当前节点",
                    fontSize = 11.sp, lineHeight = 18.sp, textAlign = TextAlign.Center, color = style.missing,
                    modifier = Modifier.fillMaxWidth().padding(top = 15.dp, bottom = 24.dp))
            }
        }
    }
}

private fun speedometerCeiling(value: Double?): Double {
    val v = value ?: return 100.0
    return listOf(10.0, 25.0, 50.0, 100.0, 250.0, 500.0, 1_000.0, 2_000.0)
        .firstOrNull { v <= it * 0.92 } ?: 5_000.0
}

private fun phaseLabel(phase: BasicSpeedPhase) = when (phase) {
    BasicSpeedPhase.IDLE, BasicSpeedPhase.PREPARING -> "准备测试"
    BasicSpeedPhase.LATENCY -> "测量 Ping"
    BasicSpeedPhase.DOWNLOAD -> "测量下载"
    BasicSpeedPhase.UPLOAD -> "测量上传"
    BasicSpeedPhase.FINALIZING -> "生成结论"
    BasicSpeedPhase.COMPLETE -> "测试完成"
    BasicSpeedPhase.FAILED -> "测试失败"
}

private fun Double?.oneOrDash(): String = this?.let(::oneDecimal) ?: "—"
private fun Double?.percentOrDash(): String = this?.let { String.format(Locale.ROOT, "%.1f", it * 100.0) } ?: "—"
private fun oneDecimal(value: Double): String = String.format(Locale.ROOT, "%.1f", value)

internal fun BasicSpeedResultEntity.toDomain(): BasicSpeedResult = BasicSpeedResult(
    runId = runId,
    startedAtEpochMs = startedAtEpochMs,
    serverBase = serverBase,
    profileVersion = profileVersion,
    status = status,
    downloadMbps = downloadMbps,
    uploadMbps = uploadMbps,
    pingMs = pingMs,
    jitterMs = jitterMs,
    requestLossRate = requestLossRate,
    postLoadPingMs = postLoadPingMs,
    downloadBytes = downloadBytes,
    uploadBytes = uploadBytes,
    transferErrors = transferErrors.lines().filter { it.isNotBlank() },
    profileId = profileId,
)
