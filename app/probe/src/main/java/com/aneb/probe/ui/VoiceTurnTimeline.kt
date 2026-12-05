package com.aneb.probe.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aneb.probe.engine.VoiceRunner
import com.aneb.probe.ui.theme.AnebTheme

@Composable
internal fun VoiceTurnTimeline(sample: VoiceRunner.Sample?, running: Boolean, pinned: Int?, select: (Int?) -> Unit) {
    val colors = AnebTheme.colors
    val points = sample?.liveTurnHistory.orEmpty().associateBy { it.turnIndex }
    val n = (sample?.totalPlannedTurns ?: 8).coerceAtLeast(1)
    val active = sample?.liveActiveTurnIndex?.takeIf { running && it in 0 until n }
    val chosen = pinned?.takeIf { it in 0 until n } ?: active ?: points.keys.maxOrNull() ?: 0
    val point = points[chosen]
    val phase = when (sample?.liveDirection) {
        "UPLINK" -> "正在上行发帧"
        "WAITING_AI" -> "等待下行首帧"
        "DOWNLINK" -> "正在接收下行帧"
        "BARGE_IN" -> "已进入打断阶段"
        else -> "本轮进行中"
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("对话轮次", color = colors.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        if (sample != null && sample.caliber != VoiceRunner.SIM_CALIBER && points.isEmpty()) {
            Text("当前模式不提供逐轮记录。上方帧计数不能拆算为各轮耗时。", color = colors.muted, fontSize = 13.sp)
            return@Column
        }
        Text("已记录 ${points.size}/$n 轮 · 每格显示口到耳代理（ms）", color = colors.muted, fontSize = 12.sp)
        Text("按轮序排列，不表示实际时长。", color = colors.muted, fontSize = 12.sp)
        for (group in (0 until n).chunked(4)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                group.forEach { i ->
                    val status = when {
                        i in points -> "有记录"
                        active == i -> "进行中"
                        else -> "未记录"
                    }
                    val selected = i == chosen
                    val ms = VoiceFormat.msOrDash(points[i]?.mouthEarMs?.takeIf { it.isFinite() }, decimals = 0)
                    Box(Modifier.weight(1f).heightIn(min = 48.dp)
                        .background(if (selected) colors.brand.copy(alpha = .18f) else colors.muted.copy(alpha = .08f), RoundedCornerShape(8.dp))
                        .selectable(selected, role = Role.Tab) { select(i) }
                        .semantics { contentDescription = "第 ${i + 1} 轮，$status，口到耳代理 $ms 毫秒" }, contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("T${i + 1}", fontSize = 14.sp, color = if (selected) colors.brand else colors.ink)
                            Text(ms, fontSize = 12.sp, color = colors.muted)
                        }
                    }
                }
                repeat(4 - group.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        val status = when {
            point != null -> if (point.protocolOk) "有记录 · 协议已确认" else "有记录 · 协议未确认"
            active == chosen -> phase
            sample == null && !running -> "未测"
            !running -> "未获得本轮记录"
            else -> "尚无本轮记录"
        }
        Text("T${chosen + 1} · $status", color = colors.ink, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        val planned = point?.interrupted ?: (n == 8 && chosen in listOf(3, 6))
        if (planned) Text("计划打断轮 · ${if (point?.bargeStopMs?.isFinite() == true) "有打断至末帧读数" else "尚无打断至末帧读数"}", color = colors.muted, fontSize = 13.sp)
        fun value(v: Double?) = if (v != null && v.isFinite()) "${VoiceFormat.msOrDash(v)} ms" else "—"
        Text("上行末帧 → 下行首帧（口到耳代理）  ${value(point?.mouthEarMs)}", color = colors.ink, fontSize = 13.sp)
        Text("提交 → 下行首帧（扣除服务端停留）  ${value(point?.ttfbMs)}", color = colors.ink, fontSize = 13.sp)
        Text("下行最大帧间隔  ${value(point?.maxGapMs)}", color = colors.ink, fontSize = 13.sp)
        if (planned) Text("打断 → 最后下行帧  ${value(point?.bargeStopMs)}", color = colors.ink, fontSize = 13.sp)
        Text("未提供逐帧时刻；— 表示没有可用读数。", color = colors.muted, fontSize = 12.sp)
        if (pinned != null) androidx.compose.material3.TextButton(onClick = { select(null) }) {
            Text("恢复自动跟随", color = colors.brand)
        }
    }
}
