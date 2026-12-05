package com.aneb.probe.ui.ott

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aneb.probe.ott.ClaimScopeLayer
import com.aneb.probe.ott.EdgeHostResult
import com.aneb.probe.ott.EdgeHostStatus
import com.aneb.probe.ott.NetworkContextSnapshot
import com.aneb.probe.ott.OttCategory
import com.aneb.probe.ott.OttCompanionSession
import com.aneb.probe.ott.OttGrade
import com.aneb.probe.ott.OttLiveProgress
import com.aneb.probe.ott.OttRunStage
import com.aneb.probe.ott.OttScenarioCatalog
import com.aneb.probe.ott.OttScenarioResult
import com.aneb.probe.ui.ActualSampleChart
import com.aneb.probe.ui.components.AnebGradientCard
import com.aneb.probe.ui.components.AnebPageIntro
import com.aneb.probe.ui.components.AnebSectionTitle
import com.aneb.probe.ui.components.AnebTopBar
import com.aneb.probe.ui.components.GradeChip
import com.aneb.probe.ui.theme.AnebTheme
import com.aneb.probe.ui.theme.AnebType
import com.aneb.probe.ui.theme.Grade
import java.util.Locale

internal fun OttGrade.toUiGrade(): Grade? = when (this) {
    OttGrade.EXCELLENT -> Grade.Excellent
    OttGrade.GOOD -> Grade.Good
    OttGrade.FAIR -> Grade.Fair
    OttGrade.POOR -> Grade.Poor
    OttGrade.NA -> null
}

internal fun EdgeHostStatus.cnLabel(): String = when (this) {
    EdgeHostStatus.OK -> "可达"
    EdgeHostStatus.DNS_FAIL -> "解析失败"
    EdgeHostStatus.TIMEOUT -> "超时"
    EdgeHostStatus.RST -> "连接重置"
    EdgeHostStatus.ERROR -> "异常"
    EdgeHostStatus.UNPROBED -> "待测"
}

internal fun formatNetworkContext(net: NetworkContextSnapshot?): String {
    if (net == null) return "未采集接入信息"
    val base = when (net.transport) {
        "WIFI" -> listOfNotNull("Wi-Fi", net.wifiBandLabel, net.wifiRssiDbm?.let { "$it dBm" }).joinToString(" · ")
        "CELLULAR" -> net.cellularGenLabel ?: "蜂窝网络"
        "VPN" -> "VPN 代理隧道"
        "ETHERNET" -> "有线以太网"
        else -> "未知接入"
    }
    return base
}

@Composable
internal fun OttTestScreen(
    state: OttSessionState,
    nodeLabel: String,
    onCancel: () -> Unit,
    onRetest: () -> Unit,
    onBack: () -> Unit,
    onOpenApiKeySetup: (() -> Unit)? = null,
    companionSession: OttCompanionSession? = null,
    onStartCompanion: ((OttScenarioResult, Int) -> Unit)? = null,
    onStopCompanion: (() -> Unit)? = null,
    isAppInstalled: (String) -> Boolean = { true },
    @Suppress("UNUSED_PARAMETER") onOpenResultDetail: ((String) -> Unit)? = null,
) {
    val host = LocalView.current
    DisposableEffect(state.running) {
        host.keepScreenOn = state.running
        onDispose { host.keepScreenOn = false }
    }

    val finalResult = state.finalResult
    if (finalResult != null && !state.running) {
        OttScenarioResultView(
            result = finalResult,
            onRetest = onRetest,
            onBack = onBack,
            onOpenApiKeySetup = onOpenApiKeySetup,
            companionSession = companionSession,
            onStartCompanion = onStartCompanion?.let { start -> { sec -> start(finalResult, sec) } },
            onStopCompanion = onStopCompanion,
            isAppInstalled = isAppInstalled,
        )
        return
    }

    val colors = AnebTheme.colors
    val spec = state.scenarioId?.let { OttScenarioCatalog.specForId(it) }
    val prog = state.progress
    val appTitle = prog?.let { "${it.app} · ${it.task}" }
        ?: spec?.let { "${it.app} · ${it.task}" }
        ?: "OTT 实测"

    Column(
        Modifier
            .fillMaxSize()
            .background(colors.background)
            .padding(horizontal = 16.dp),
    ) {
        AnebTopBar(showBack = true, onBack = {
            if (state.running) onCancel()
            onBack()
        })
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AnebPageIntro(
                eyebrow = "L1 + L2 OTT 实测",
                title = appTitle,
                subtitle = "探测节点：$nodeLabel",
            )

            // 3/4 步阶段进度卡（固定双行文案槽，避免内容变更引发下方抖动）
            AnebGradientCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val activeStage = prog?.stage ?: OttRunStage.EDGE_PROBE
                    val cat = prog?.category ?: spec?.category ?: OttCategory.AI_CHAT
                    OttStageStepper(activeStage, cat)
                    LinearProgressIndicator(
                        progress = { (prog?.fraction ?: 0.04f).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                        color = colors.brand,
                        trackColor = colors.hairline,
                    )
                    Text(
                        prog?.statusDetail ?: state.error ?: "正在准备公网边缘与节点环境…",
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        maxLines = 1,
                        color = if (state.error != null) colors.poor else colors.ink,
                    )
                    Text(
                        prog?.activeMetricsNote ?: "等待采集下一阶段遥测样本…",
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        maxLines = 1,
                        color = colors.muted,
                    )
                }
            }

            // 口径明示徽标行
            OttClaimDisclosureRow()

            // 固定高度实时波动观测卡（放于上层，恒定 150dp 不因采样变高或跳动）
            AnebSectionTitle("L2 实时波动观测")
            OttFixedLiveChartCard(
                category = prog?.category ?: spec?.category ?: OttCategory.AI_CHAT,
                progress = prog,
            )

            // L1 边缘主机固定 3 行表
            val hostSlots: List<EdgeHostResult> = buildEdgeDisplayRows(prog?.edgeHostResults.orEmpty(), spec)
            AnebSectionTitle("L1 公网边缘探测")
            OttEdgeHostTable(hostSlots)

            if (state.error != null && !state.running) {
                AnebGradientCard(Modifier.fillMaxWidth()) {
                    Text(
                        state.error,
                        Modifier.padding(14.dp),
                        fontSize = 12.sp,
                        color = colors.poor,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
        }

        Row(
            Modifier.fillMaxWidth().padding(vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (state.running) {
                OutlinedButton(
                    onClick = {
                        onCancel()
                        onBack()
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    border = BorderStroke(1.dp, colors.poor),
                ) {
                    Text("停止测试", color = colors.poor)
                }
            } else {
                OutlinedButton(
                    onClick = onBack,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) {
                    Text("返回首页", color = colors.ink)
                }
                Button(
                    onClick = onRetest,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.brand),
                ) {
                    Text("重新测试")
                }
            }
        }
    }
}

@Composable
internal fun OttStageStepper(
    stage: OttRunStage,
    category: OttCategory = OttCategory.SHORT_VIDEO,
) {
    val colors = AnebTheme.colors
    val steps: List<Pair<OttRunStage, String>> = if (category == OttCategory.AI_CHAT) {
        listOf(
            OttRunStage.EDGE_PROBE to "L1 边缘实测",
            OttRunStage.TRAFFIC_REPLAY to "L2 流量回放",
            OttRunStage.REAL_MODEL_API to "L3 真实 API",
            OttRunStage.DIAGNOSIS to "诊断评分",
        )
    } else {
        listOf(
            OttRunStage.EDGE_PROBE to OttRunStage.EDGE_PROBE.label,
            OttRunStage.TRAFFIC_REPLAY to OttRunStage.TRAFFIC_REPLAY.label,
            OttRunStage.DIAGNOSIS to OttRunStage.DIAGNOSIS.label,
        )
    }
    val activeIdx = when (stage) {
        OttRunStage.EDGE_PROBE -> 0
        OttRunStage.TRAFFIC_REPLAY -> 1
        OttRunStage.REAL_MODEL_API -> if (category == OttCategory.AI_CHAT) 2 else 1
        OttRunStage.DIAGNOSIS, OttRunStage.COMPLETED -> steps.lastIndex
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        steps.forEachIndexed { idx, (_, shortLabel) ->
            val current = idx == activeIdx
            val done = idx < activeIdx || stage == OttRunStage.COMPLETED
            val bg = when {
                current -> colors.brand.copy(alpha = 0.14f)
                done -> colors.good.copy(alpha = 0.12f)
                else -> colors.surfaceMuted
            }
            val fg = when {
                current -> colors.brand
                done -> colors.good
                else -> colors.muted
            }
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .background(bg)
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    shortLabel,
                    fontSize = if (steps.size == 4) 10.sp else 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = fg,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
internal fun OttClaimDisclosureRow() {
    val colors = AnebTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf(ClaimScopeLayer.EDGE_REAL, ClaimScopeLayer.TRAFFIC_REPLAY).forEach { layer ->
            Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    layer.badge,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(colors.surfaceMuted)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.ink,
                )
                Text(layer.disclosure, fontSize = 11.sp, lineHeight = 16.sp, color = colors.muted)
            }
        }
    }
}

internal fun buildEdgeDisplayRows(
    reported: List<EdgeHostResult>,
    spec: OttScenarioCatalog.OttScenarioSpec?,
): List<EdgeHostResult> {
    if (spec == null) return reported
    val byHost = reported.associateBy { it.host }
    return spec.edgeHosts.map { host ->
        byHost[host.host] ?: EdgeHostResult(
            host = host.host,
            role = host.role,
            isSharedParentEdge = host.isSharedParentEdge,
            status = EdgeHostStatus.UNPROBED,
        )
    }
}

@Composable
internal fun OttEdgeHostTable(hosts: List<EdgeHostResult>) {
    val colors = AnebTheme.colors
    AnebGradientCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth()) {
                Text("边缘节点", Modifier.weight(1.4f), fontSize = 11.sp, color = colors.faint)
                Text("状态", Modifier.width(56.dp), fontSize = 11.sp, color = colors.faint)
                Text("冷首字节", Modifier.width(62.dp), fontSize = 11.sp, color = colors.faint)
                Text("热RTT", Modifier.width(56.dp), fontSize = 11.sp, color = colors.faint)
            }
            hosts.forEach { item ->
                val statusColor = when (item.status) {
                    EdgeHostStatus.OK -> colors.good
                    EdgeHostStatus.UNPROBED -> colors.muted
                    else -> colors.poor
                }
                Row(Modifier.fillMaxWidth().heightIn(min = 34.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1.4f)) {
                        Text(item.host, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = colors.ink, maxLines = 1)
                        Text(item.role, fontSize = 10.sp, color = colors.muted, maxLines = 1)
                    }
                    Text(item.status.cnLabel(), Modifier.width(56.dp), fontSize = 11.sp, color = statusColor, fontWeight = FontWeight.Medium)
                    Text(fmtShortMs(item.coldTtfbP50Ms), Modifier.width(62.dp), fontSize = 11.sp, color = colors.ink)
                    Text(fmtShortMs(item.warmRttP50Ms), Modifier.width(56.dp), fontSize = 11.sp, color = colors.ink)
                }
            }
        }
    }
}

@Composable
internal fun OttFixedLiveChartCard(
    category: OttCategory,
    progress: OttLiveProgress?,
    modifier: Modifier = Modifier,
) {
    AnebGradientCard(modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(150.dp)
                .testTag("ott_live_chart_box")
                .padding(12.dp),
        ) {
            when (category) {
                OttCategory.AI_CHAT -> ActualSampleChart(
                    bars = progress?.liveItlSamplesMs.orEmpty(),
                    line = emptyList(),
                    barsLabel = "字间到达间隔 ms",
                    lineLabel = "",
                )
                OttCategory.SHORT_VIDEO -> ActualSampleChart(
                    bars = progress?.liveThroughputSamplesMbps.orEmpty(),
                    line = progress?.liveRttSamplesMs.orEmpty(),
                    barsLabel = "实时下行吞吐 Mbps",
                    lineLabel = "负载 RTT ms",
                )
                OttCategory.LIVE_VOICE -> ActualSampleChart(
                    bars = progress?.liveVoiceIntervalsMs.orEmpty(),
                    line = emptyList(),
                    barsLabel = "20ms 语音帧到达间隔 ms",
                    lineLabel = "",
                )
            }
        }
    }
}

@Composable
internal fun OttScenarioResultView(
    result: OttScenarioResult,
    onRetest: (() -> Unit)? = null,
    onBack: () -> Unit,
    onOpenApiKeySetup: (() -> Unit)? = null,
    companionSession: OttCompanionSession? = null,
    onStartCompanion: ((durationSec: Int) -> Unit)? = null,
    onStopCompanion: (() -> Unit)? = null,
    isAppInstalled: (String) -> Boolean = { true },
) {
    val colors = AnebTheme.colors
    Column(
        Modifier
            .fillMaxSize()
            .background(colors.background)
            .padding(horizontal = 16.dp),
    ) {
        AnebTopBar(showBack = true, onBack = onBack)
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AnebPageIntro(
                eyebrow = "OTT 实测报告 · ${result.category.title}",
                title = "${result.app} · ${result.task}",
                subtitle = "节点：${result.nodeLabel} · 接入：${formatNetworkContext(result.networkContext)}",
            )

            // 评分卡
            AnebGradientCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            result.score?.toInt()?.toString() ?: "—",
                            style = AnebType.StatValue,
                            fontSize = 34.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.gradeColor(result.grade.toUiGrade()),
                        )
                        Text("分", fontSize = 13.sp, color = colors.muted)
                        GradeChip(result.grade.toUiGrade(), useFriendly = true)
                    }
                    Text(result.headline, fontSize = 13.sp, lineHeight = 19.sp, color = colors.ink)
                }
            }

            result.edgeScopeNote?.let { scopeNote ->
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.surfaceMuted)
                        .border(1.dp, colors.hairline, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text(
                        "边缘作用域提示：$scopeNote（该应用无独立公网主机，已实测同系共用公网边缘）",
                        fontSize = 11.sp,
                        lineHeight = 17.sp,
                        color = colors.ink,
                    )
                }
            }

            if (result.error != null) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.poor.copy(alpha = 0.10f))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) {
                    Text("L2 回放未完成：${result.error}", fontSize = 12.sp, color = colors.poor)
                }
            }

            // 分层 KPI 指标表
            AnebSectionTitle("关键指标与口径")
            AnebGradientCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    result.kpis.forEach { kpi ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1.3f)) {
                                Text(kpi.name, fontSize = 12.sp, fontWeight = FontWeight.Medium, color = colors.ink)
                                Text("${kpi.scopeLayer.badge} · 阈值 ${kpi.thresholdText}", fontSize = 10.sp, color = colors.muted)
                            }
                            Text(kpi.valueText, Modifier.padding(horizontal = 8.dp), fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.ink)
                            GradeChip(kpi.grade.toUiGrade(), useFriendly = false)
                        }
                    }
                }
            }

            // 边缘明细表
            AnebSectionTitle("L1 公网边缘实测明细")
            OttEdgeHostTable(result.edge.hosts)

            // L3 真实模型 API（AI_CHAT 专属，可选）
            if (result.category == OttCategory.AI_CHAT) {
                AnebSectionTitle("L3 真实模型 API")
                AnebGradientCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                ClaimScopeLayer.REAL_MODEL_API.badge,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(colors.surfaceMuted)
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.ink,
                            )
                            Text(ClaimScopeLayer.REAL_MODEL_API.disclosure, fontSize = 11.sp, color = colors.muted)
                        }
                        val l3 = result.realModelApi
                        if (l3 != null) {
                            Text(
                                "${l3.presetId} · ${l3.model}",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = colors.ink,
                            )
                            Text(
                                "TTFT：${fmtShortMs(l3.ttftMs)} · 速率：${l3.tokensPerSec?.let { String.format(Locale.US, "%.1f tok/s", it) } ?: "—"} · ITL P95：${fmtShortMs(l3.itlP95Ms)}",
                                fontSize = 12.sp,
                                color = colors.ink,
                            )
                            l3.statusNote?.let { note ->
                                Text("状态：$note", fontSize = 11.sp, color = colors.muted)
                            }
                        } else {
                            Text(
                                result.realModelApiNote ?: "未配置与 ${result.app} 匹配的 API Key，L3 真实模型 API 未执行。",
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                                color = colors.muted,
                            )
                            if (onOpenApiKeySetup != null) {
                                TextButton(
                                    onClick = onOpenApiKeySetup,
                                    modifier = Modifier.heightIn(min = 40.dp),
                                ) {
                                    Text("去配置 API Key", color = colors.brand)
                                }
                            }
                        }
                    }
                }
            }

            // 瓶颈诊断
            if (result.bottlenecks.isNotEmpty()) {
                AnebSectionTitle("瓶颈归因")
                result.bottlenecks.forEach { b ->
                    AnebGradientCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(b.kind.title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.ink)
                            Text("实测依据：${b.evidenceText}", fontSize = 11.sp, color = colors.muted)
                            Text(b.adviceText, fontSize = 12.sp, lineHeight = 18.sp, color = colors.ink)
                        }
                    }
                }
            }

            // 优化建议
            if (result.recommendations.isNotEmpty()) {
                AnebSectionTitle("专业建议")
                AnebGradientCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        result.recommendations.forEachIndexed { idx, rec ->
                            Text("${idx + 1}. $rec", fontSize = 12.sp, lineHeight = 18.sp, color = colors.ink)
                        }
                    }
                }
            }

            Text(result.disclaimer, fontSize = 11.sp, lineHeight = 16.sp, color = colors.muted)

            // 真实 App 陪测引导区 + 已落盘陪测采样展示
            OttCompanionResultSection(
                result = result,
                companionSession = companionSession,
                onStartCompanion = onStartCompanion,
                onStopCompanion = onStopCompanion,
                isAppInstalled = isAppInstalled,
            )
            Spacer(Modifier.height(8.dp))
        }

        Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = onBack,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) {
                    Text("返回首页", color = colors.ink)
                }
                if (onRetest != null) {
                    Button(
                        onClick = onRetest,
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = colors.brand),
                    ) {
                        Text("重新测试")
                    }
                }
            }
        }
    }
}

@Composable
private fun OttCompanionResultSection(
    result: OttScenarioResult,
    companionSession: OttCompanionSession?,
    onStartCompanion: ((durationSec: Int) -> Unit)?,
    onStopCompanion: (() -> Unit)?,
    isAppInstalled: (String) -> Boolean,
) {
    val colors = AnebTheme.colors
    var selectedDurationSec by remember(result.resultId) { mutableIntStateOf(60) }
    val spec = remember(result.scenarioId) { OttScenarioCatalog.specForId(result.scenarioId) }
    val installed = spec?.let { isAppInstalled(it.packageName) } ?: true
    val runningThis = (companionSession as? OttCompanionSession.Running)?.takeIf { it.resultId == result.resultId }

    AnebSectionTitle("真实 App 陪测")
    AnebGradientCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(ClaimScopeLayer.COMPANION_PASSIVE.disclosure, fontSize = 11.sp, lineHeight = 16.sp, color = colors.muted)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(30, 60, 120).forEach { sec ->
                    val chosen = selectedDurationSec == sec
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (chosen) colors.brand.copy(alpha = 0.16f) else colors.surfaceMuted)
                            .clickable(enabled = runningThis == null, role = Role.RadioButton) { selectedDurationSec = sec }
                            .heightIn(min = 38.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "$sec 秒",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (chosen) colors.brand else colors.ink,
                        )
                    }
                }
            }
            when {
                runningThis != null -> {
                    Text(
                        "陪测采样中 · 已采 ${runningThis.elapsedSec}/${runningThis.durationSec} 秒 · " +
                            "整机下行 ${runningThis.lastRxMbps?.let { String.format(Locale.US, "%.2f Mbps", it) } ?: "—"} · " +
                            "边缘 RTT ${runningThis.lastRttMs?.let { String.format(Locale.US, "%.1f ms", it) } ?: "—"}",
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = colors.brand,
                    )
                    OutlinedButton(
                        onClick = { onStopCompanion?.invoke() },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                        border = BorderStroke(1.dp, colors.poor),
                    ) {
                        Text("结束陪测", color = colors.poor)
                    }
                }
                !installed -> {
                    OutlinedButton(
                        onClick = {},
                        enabled = false,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                    ) {
                        Text("未安装 ${result.app}", color = colors.muted)
                    }
                }
                else -> {
                    Button(
                        onClick = { onStartCompanion?.invoke(selectedDurationSec) },
                        enabled = onStartCompanion != null && companionSession !is OttCompanionSession.Running,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = colors.brand),
                    ) {
                        Text("打开 ${result.app} 开始陪测")
                    }
                }
            }
        }
    }

    val comp = result.companion
    if (comp != null) {
        AnebSectionTitle("陪测采样")
        AnebGradientCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        ClaimScopeLayer.COMPANION_PASSIVE.badge,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(colors.surfaceMuted)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.ink,
                    )
                    Text(ClaimScopeLayer.COMPANION_PASSIVE.disclosure, fontSize = 11.sp, color = colors.muted)
                }
                Text(comp.stallRiskHeadline, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.ink)
                Text(
                    "整机下行 P50/P95：${fmtMbpsShort(comp.rxMbpsP50)} / ${fmtMbpsShort(comp.rxMbpsP95)} · " +
                        "上行 P50：${fmtMbpsShort(comp.txMbpsP50)}",
                    fontSize = 11.sp,
                    color = colors.ink,
                )
                Text(
                    "边缘 TCP RTT P50/P95：${fmtShortMs(comp.edgeRttP50Ms)} / ${fmtShortMs(comp.edgeRttP95Ms)} · " +
                        "抖动：${fmtShortMs(comp.edgeJitterMs)}",
                    fontSize = 11.sp,
                    color = colors.ink,
                )
                Text(comp.advice, fontSize = 12.sp, lineHeight = 18.sp, color = colors.muted)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(150.dp)
                        .testTag("ott_companion_chart_box")
                        .padding(top = 4.dp),
                ) {
                    ActualSampleChart(
                        bars = comp.samples.mapNotNull { it.rxMbps },
                        line = comp.samples.mapNotNull { it.edgeTcpRttMs },
                        barsLabel = "整机下行 Mbps",
                        lineLabel = "边缘 TCP RTT ms",
                    )
                }
            }
        }
    }
}

private fun fmtMbpsShort(mbps: Double?): String =
    if (mbps == null || !mbps.isFinite()) "—" else String.format(Locale.US, "%.2f Mbps", mbps)

private fun fmtShortMs(ms: Double?): String =
    if (ms == null || !ms.isFinite()) "—" else String.format(Locale.US, "%.0f ms", ms)
