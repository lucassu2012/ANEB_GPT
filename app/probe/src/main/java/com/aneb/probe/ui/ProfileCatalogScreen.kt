package com.aneb.probe.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aneb.probe.engine.AnebTestMode
import com.aneb.probe.engine.BehaviorTraceRunner
import com.aneb.probe.engine.ProfileCapability
import com.aneb.probe.engine.ProfilePhase
import com.aneb.probe.engine.ScenarioProfile
import com.aneb.probe.ui.components.AnebPageIntro
import com.aneb.probe.ui.components.AnebTopBar
import com.aneb.probe.ui.components.AnebDetailSection
import com.aneb.probe.ui.theme.AnebTheme
import java.util.Locale

/**
 * Profile 目录只呈现节点实际下发或 APK 内置的版本化合同，不在 UI 中复制配置。
 * “可执行”仅表示当前 APK 已识别 mode/phase 与展示合同，不代表会改变既有 AQS 编排。
 */
@Composable
fun ProfileCatalogScreen(
    profiles: List<ScenarioProfile>,
    source: String?,
    warnings: List<String>,
    loading: Boolean,
    error: String?,
    onRefresh: () -> Unit,
    onBack: () -> Unit,
    otherRunActive: Boolean = false,
    onStartTestMode: ((AnebTestMode) -> Unit)? = null,
    onOpenVoice: (() -> Unit)? = null,
    onRunV2Simulation: ((ScenarioProfile) -> Unit)? = null,
    onCancelV2Simulation: (() -> Unit)? = null,
    v2SimulationRunning: Boolean = false,
    v2SimulationLogs: List<String> = emptyList(),
    v2SimulationResult: BehaviorTraceRunner.BehaviorTraceRunResult? = null,
    v2SimulationError: String? = null,
) {
    val colors = AnebTheme.colors
    val view = LocalView.current
    val listState = rememberLazyListState()
    val anyBusy = otherRunActive || v2SimulationRunning
    DisposableEffect(view, v2SimulationRunning) {
        val prev = view.keepScreenOn
        if (v2SimulationRunning) {
            view.keepScreenOn = true
        }
        onDispose { view.keepScreenOn = prev }
    }
    LaunchedEffect(v2SimulationRunning) {
        if (v2SimulationRunning) {
            listState.animateScrollToItem(1)
        }
    }
    Column(Modifier.fillMaxSize().background(colors.background).padding(horizontal = 16.dp)) {
        AnebTopBar(showBack = true, onBack = onBack, showMenu = false)
        Row(verticalAlignment = Alignment.Bottom) {
            AnebPageIntro(
                title = "测试方案目录",
                subtitle = "每个可执行 Profile 均可直接发起对应实测或仿真。",
                modifier = Modifier.weight(1f),
            )
            CatalogAction(if (loading) "同步中" else "刷新", enabled = !loading, onClick = onRefresh)
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 12.dp, bottom = 34.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            item(key = "contract_status") {
                ContractStatusCard(
                    source = source,
                    count = profiles.size + if (onOpenVoice != null) 1 else 0,
                    warnings = warnings,
                    loading = loading,
                    error = error,
                )
            }
            if (v2SimulationRunning || v2SimulationLogs.isNotEmpty() || v2SimulationResult != null || v2SimulationError != null) {
                item(key = "v2_simulation_panel") {
                    V2SimulationPanel(
                        running = v2SimulationRunning,
                        logs = v2SimulationLogs,
                        result = v2SimulationResult,
                        error = v2SimulationError,
                        onCancel = onCancelV2Simulation,
                    )
                }
            }
            if (onOpenVoice != null) {
                item(key = "profile4_realtime_voice") {
                    VoiceProfileCard(
                        enabled = !anyBusy,
                        onOpenVoice = onOpenVoice,
                    )
                }
            }
            items(profiles, key = { "${it.profileId}@${it.version}" }) { profile ->
                ProfileContractCard(
                    profile = profile,
                    anyBusy = anyBusy,
                    onStartTestMode = onStartTestMode,
                    onRunV2Simulation = onRunV2Simulation,
                    onCancelV2Simulation = onCancelV2Simulation,
                    v2SimulationRunning = v2SimulationRunning,
                )
            }
            if (!loading && profiles.isEmpty()) {
                item(key = "empty_catalog") {
                    EmptyCatalog(error)
                }
            }
            item(key = "catalog_footer") {
                Text(
                    "执行边界：Token 体验仍按 S1/S2/S3 固定映射生成 AQS；基础测速独立输出下载、上传、RTT、抖动与应用层请求失败率；Profile 4 实时语音与 aneb-profile-v2 各自独立出分，不串扰既有 AQS。",
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = colors.faint,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun ContractStatusCard(
    source: String?,
    count: Int,
    warnings: List<String>,
    loading: Boolean,
    error: String?,
) {
    val colors = AnebTheme.colors
    val sourceText = when {
        loading && source == null -> "正在核验节点配置"
        source == "server" && (warnings.isNotEmpty() || error != null) -> "来自当前节点 · 核验不完整"
        source == "server" -> "节点已核验"
        source == "assets_fallback" -> "APK 内置兜底"
        else -> "尚未核验"
    }
    CatalogSection {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(sourceText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = colors.ink)
            Spacer(Modifier.weight(1f))
            Text("$count 个 Profile", fontSize = 12.sp, color = colors.muted)
        }
        Text(
            when {
                error != null -> error
                warnings.isNotEmpty() -> "节点配置未完成一致性核验；当前展示已明确标注来源。"
                source == "server" -> "展示内容来自当前测试节点，并已通过 Profile 合同解析。"
                else -> "离线展示随 APK 发布的冻结副本。"
            },
            fontSize = 12.sp,
            lineHeight = 18.sp,
            color = if (error == null) colors.muted else colors.poor,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

@Composable
private fun VoiceProfileCard(
    enabled: Boolean,
    onOpenVoice: () -> Unit,
) {
    val colors = AnebTheme.colors
    CatalogSection {
        ProfileHeading("实时 AI 语音（Profile 4）", "实时语音双工 · profile4_voice@2.0.0", true)
        Text(
            "模拟豆包/AI 实时语音双工对话（20ms 帧节奏 + 8 轮含打断 + 受控断连子测），与真机豆包语音秩相关 ρ = +1.000。",
            fontSize = 12.sp,
            lineHeight = 18.sp,
            color = colors.muted,
            modifier = Modifier.padding(top = 9.dp),
        )
        CatalogDetails("profile4_voice") {
            ContractLine(
                label = "核心指标",
                value = "口到耳时延 M1' · 帧抖动 M3/M4 · 长静默 M7 · 断连恢复",
                detail = "独立语音分口径，不混入 Token AQS",
            )
        }
        CatalogAction(if (enabled) "发起实时语音测试" else "已有测试运行中", enabled, onClick = onOpenVoice)
    }
}

@Composable
private fun ProfileContractCard(
    profile: ScenarioProfile,
    anyBusy: Boolean = false,
    onStartTestMode: ((AnebTestMode) -> Unit)? = null,
    onRunV2Simulation: ((ScenarioProfile) -> Unit)? = null,
    onCancelV2Simulation: (() -> Unit)? = null,
    v2SimulationRunning: Boolean = false,
) {
    val colors = AnebTheme.colors
    val assessment = ProfileCapability.assess(profile)
    val isV2 = profile.contractVersion == ScenarioProfile.CONTRACT_V2
    CatalogSection {
        ProfileHeading(profileTitle(profile), "${modeLabel(profile.modeId)} · ${profile.profileId}@${profile.version}", assessment.executable)
        Text(
            if (isV2 && profile.description.isBlank()) {
                "${profile.business.label} · 模型 ${profile.business.behaviorModelId}@${profile.business.behaviorModelVersion} (${profile.business.calibrationStatus})"
            } else {
                profile.description.ifBlank { "未提供业务说明" }
            },
            fontSize = 12.sp,
            lineHeight = 18.sp,
            color = colors.muted,
            modifier = Modifier.padding(top = 9.dp),
        )

        CatalogDetails("${profile.profileId}@${profile.version}") {
            if (isV2) {
                ContractLine(
                    label = "实时主指标",
                    value = profile.livePresentation.primaryMetricId.ifBlank { "—" } +
                        profile.livePresentation.secondaryMetricIds.takeIf { it.isNotEmpty() }
                            ?.let { " · ${it.joinToString(" / ")}" }.orEmpty(),
                    detail = "${profile.livePresentation.windowMs}ms 窗口 · ${profile.livePresentation.uiRefreshMs}ms 刷新 · ${profile.livePresentation.missingBehavior}",
                )
                ContractLine(
                    label = "必需指标",
                    value = profile.evaluation.requiredMetricIds.takeIf { it.isNotEmpty() }?.joinToString(" · ") ?: "—",
                    detail = "共 ${profile.measurements.size} 项度量 · 门控 ${profile.evaluation.guardrailMetricIds.joinToString().ifBlank { "无" }}",
                )
                ContractLine(
                    label = "评分策略",
                    value = profile.evaluation.scorePolicyId.ifBlank { "—" },
                    detail = "缺失策略=${profile.evaluation.missingRequiredMetric} · 轨迹 seed=${profile.trace?.seed ?: 0L}",
                )
            } else {
                ContractLine(
                    label = "实时主指标",
                    value = profile.presentation.liveMetricLabel.ifBlank { "—" } +
                        profile.presentation.liveMetricUnit.takeIf { it.isNotBlank() }?.let { " · $it" }.orEmpty(),
                    detail = if (profile.presentation.liveWindowMs > 0 && profile.presentation.uiRefreshMs > 0) {
                        "${profile.presentation.liveWindowMs}ms 窗口 · ${profile.presentation.uiRefreshMs}ms 刷新"
                    } else null,
                )
                ContractLine(
                    label = "输出指标",
                    value = profile.presentation.metricIds.takeIf { it.isNotEmpty() }?.joinToString(" · ") ?: "—",
                )
                ContractLine(
                    label = "结论策略",
                    value = profile.presentation.conclusionPolicyId.ifBlank { "—" },
                )
            }
            ContractLine(
                label = "测试阶段",
                value = profile.phases.joinToString(" → ") { phaseLabel(it.type) }.ifBlank { "—" },
                detail = profile.estDurationS.takeIf { it > 0 }?.let { "配置时长约 ${it.toInt()} 秒" },
            )
        }

        val limitation = buildList {
            if (assessment.unsupportedPhaseTypes.isNotEmpty()) {
                add("需引擎插件：${assessment.unsupportedPhaseTypes.joinToString()}")
            }
            addAll(assessment.contractIssues)
        }
        if (limitation.isNotEmpty()) {
            Text(
                limitation.joinToString("；"),
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = colors.fair,
                modifier = Modifier.padding(top = 9.dp),
            )
        }
        if (assessment.executable) {
            when {
                isV2 && profile.modeId == ScenarioProfile.MODE_TOKEN_SIMULATION && onRunV2Simulation != null -> {
                    CatalogAction(if (v2SimulationRunning) "仿真运行中…" else if (anyBusy) "已有测试运行中" else "发起多模态行为轨迹仿真", !anyBusy) { onRunV2Simulation(profile) }
                    if (v2SimulationRunning && onCancelV2Simulation != null) {
                        ClassicStopAction("停止", onCancelV2Simulation)
                    }
                }
                profile.modeId == ScenarioProfile.MODE_NETWORK_BASIC && onStartTestMode != null -> {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CatalogAction(if (anyBusy) "已有测试运行中" else "发起基础测速", !anyBusy, Modifier.weight(1f)) { onStartTestMode(AnebTestMode.NETWORK_BASIC) }
                        CatalogAction("高负载并发", !anyBusy, Modifier.weight(1f)) { onStartTestMode(AnebTestMode.NETWORK_RESPONSIVENESS) }
                    }
                }
                profile.modeId == ScenarioProfile.MODE_TOKEN_EXPERIENCE && onStartTestMode != null -> {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        CatalogAction(if (anyBusy) "已有测试运行中" else "发起 AI 体验测试（含本场景）", !anyBusy) { onStartTestMode(AnebTestMode.TOKEN_EXPERIENCE) }
                        Text(
                            "按 v1 合同自动编排 S1 对话流 + S2 编码 Agent + S3 多模态并输出完整 AQS。",
                            fontSize = 12.sp,
                            color = colors.faint,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun V2SimulationPanel(
    running: Boolean,
    logs: List<String>,
    result: BehaviorTraceRunner.BehaviorTraceRunResult?,
    error: String?,
    onCancel: (() -> Unit)? = null,
) {
    val colors = AnebTheme.colors
    CatalogSection {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                if (running) "aneb-profile-v2 仿真执行中…" else "aneb-profile-v2 仿真摘要",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (running) colors.brand else colors.ink,
            )
            if (running && onCancel != null) {
                ClassicStopAction("停止", onCancel)
            }
        }
        error?.let {
            Text(it, fontSize = 12.sp, color = colors.poor, modifier = Modifier.padding(top = 6.dp))
        }
        result?.let { r ->
            val scoreText = r.score?.let { String.format(Locale.ROOT, "%.1f", it) } ?: "null (${r.suppressionReasons.joinToString()})"
            Text(
                "status=${r.status} · tasks=${r.tasksSucceeded}/${r.tasksExecuted} · score=$scoreText",
                fontSize = 12.sp,
                color = if (r.computable) colors.ink else colors.fair,
                modifier = Modifier.padding(top = 6.dp),
            )
            Text(
                "TOK-B01=${r.metrics["TOK-B01"]?.let { String.format(Locale.ROOT, "%.2f", it) } ?: "null"} · " +
                    "TOK-B11=${r.metrics["TOK-B11"]?.let { String.format(Locale.ROOT, "%.2f", it) } ?: "null"} · " +
                    "TOK-N03=${r.metrics["TOK-N03"]?.let { String.format(Locale.ROOT, "%.1fms", it) } ?: "null"}",
                fontSize = 12.sp,
                color = colors.muted,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        logs.takeLast(6).forEach { line ->
            Text(
                line,
                fontSize = 12.sp,
                color = colors.faint,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
    }
}

@Composable
private fun CatalogSection(content: @Composable () -> Unit) {
    AnebDetailSection(Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(vertical = 14.dp)) { content() }
    }
}

@Composable
private fun ProfileHeading(title: String, identity: String, executable: Boolean) {
    val colors = AnebTheme.colors
    Text(title, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium, color = colors.ink)
    Text(identity, fontSize = 12.sp, lineHeight = 18.sp, color = colors.muted)
    Text(if (executable) "当前引擎可执行" else "需要引擎适配",
        fontSize = 12.sp, lineHeight = 18.sp, color = if (executable) colors.muted else colors.fair)
}

@Composable
private fun CatalogDetails(id: String, content: @Composable () -> Unit) {
    var open by rememberSaveable(id) { mutableStateOf(false) }
    val colors = AnebTheme.colors
    Box(Modifier.fillMaxWidth().semantics { stateDescription = if (open) "已展开" else "已折叠" }
        .clickable(role = Role.Button) { open = !open }.heightIn(min = 48.dp),
        contentAlignment = Alignment.CenterStart) {
        Text(if (open) "收起指标与阶段" else "查看指标与阶段", color = colors.muted, fontSize = 12.sp)
    }
    if (open) content()
}

@Composable
private fun CatalogAction(label: String, enabled: Boolean = true, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = AnebTheme.colors
    Box(modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick)
        .heightIn(min = 48.dp).padding(horizontal = 4.dp),
        contentAlignment = Alignment.CenterStart) {
        Text(label, fontSize = 13.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium,
            color = if (enabled) colors.brand else colors.muted)
    }
}

@Composable
private fun ContractLine(label: String, value: String, detail: String? = null) {
    val colors = AnebTheme.colors
    Row(Modifier.fillMaxWidth().padding(top = 9.dp), verticalAlignment = Alignment.Top) {
        Text(label, fontSize = 12.sp, color = colors.faint, modifier = Modifier.width(70.dp))
        Column(Modifier.weight(1f)) {
            Text(value, fontSize = 12.sp, lineHeight = 18.sp, color = colors.ink)
            detail?.let { Text(it, fontSize = 12.sp, color = colors.muted, modifier = Modifier.padding(top = 2.dp)) }
        }
    }
}

@Composable
private fun EmptyCatalog(error: String?) {
    val colors = AnebTheme.colors
    Box(
        Modifier.fillMaxWidth().heightIn(min = 110.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(error ?: "没有可展示的 Profile", fontSize = 12.sp, color = colors.muted)
    }
}

private fun modeLabel(modeId: String): String = when (modeId) {
    ScenarioProfile.MODE_TOKEN_EXPERIENCE -> "Token 体验"
    ScenarioProfile.MODE_NETWORK_BASIC -> "基本测速"
    ScenarioProfile.MODE_TOKEN_SIMULATION -> "Token 仿真"
    ScenarioProfile.MODE_AI_REALTIME_SIMULATION -> "AI 实时语音仿真"
    ScenarioProfile.MODE_NETWORK_COMPREHENSIVE -> "网络综合"
    else -> "扩展模式"
}

private fun profileTitle(profile: ScenarioProfile): String = when (profile.profileId) {
    "s1_chat" -> "AI 对话流"
    "s2_coding_agent" -> "编码 Agent"
    "s3_multimodal" -> "多模态任务"
    "basic_network" -> "网络基本性能"
    "token_multimodal_standard" -> profile.business.label.ifBlank { "多模态 Token 仿真" }
    else -> profile.business.label.ifBlank { profile.profileId }
}

private fun phaseLabel(type: String): String = when (type) {
    ProfilePhase.TYPE_CLOCK_SYNC -> "时延"
    ProfilePhase.TYPE_UPLOAD_BURST -> "上行突发"
    ProfilePhase.TYPE_THINK_PAUSE -> "思考停顿"
    ProfilePhase.TYPE_TOKEN_STREAM -> "流式输出"
    ProfilePhase.TYPE_TOOL_LOOP -> "工具循环"
    ProfilePhase.TYPE_DOWNLOAD_THROUGHPUT -> "下载"
    ProfilePhase.TYPE_UPLOAD_THROUGHPUT -> "上传"
    ProfilePhase.TYPE_BEHAVIOR_TRACE -> "行为轨迹"
    else -> type
}
