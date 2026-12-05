package com.aneb.probe.ui.ott

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aneb.probe.ott.OttCategory
import com.aneb.probe.ott.OttScenarioCatalog
import com.aneb.probe.ui.components.AnebGradientCard
import com.aneb.probe.ui.components.AnebPageIntro
import com.aneb.probe.ui.components.AnebSectionTitle
import com.aneb.probe.ui.components.AnebTopBar
import com.aneb.probe.ui.components.GradeChip
import com.aneb.probe.ui.theme.AnebTheme

@Composable
internal fun OttCheckupScreen(
    state: OttSessionState,
    nodeLabel: String,
    onCancel: () -> Unit,
    onRetest: () -> Unit,
    onOpenResultDetail: (String) -> Unit,
    onBack: () -> Unit,
) {
    val host = LocalView.current
    DisposableEffect(state.running) {
        host.keepScreenOn = state.running
        onDispose { host.keepScreenOn = false }
    }

    val colors = AnebTheme.colors
    val cp = state.checkup
    val specs = OttScenarioCatalog.specs
    val doneCp = if (!state.running && cp?.completed == true) cp else null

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
            if (doneCp != null) {
                AnebPageIntro(
                    eyebrow = "6 场景全量体检矩阵",
                    title = "OTT 网络能力体检报告",
                    subtitle = "探测节点：$nodeLabel",
                )

                AnebGradientCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("综合评级", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = colors.muted)
                            GradeChip(doneCp.overallGrade.toUiGrade(), useFriendly = true)
                        }
                        Text(doneCp.overallHeadline, fontSize = 13.sp, lineHeight = 19.sp, color = colors.ink)
                    }
                }

                AnebSectionTitle("分应用能力矩阵（点击查看详情）")
                AnebGradientCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        doneCp.items.forEach { item ->
                            val rowMod = if (item.resultId != null) {
                                Modifier.clickable(role = Role.Button) { onOpenResultDetail(item.resultId) }
                            } else Modifier
                            Row(
                                Modifier.fillMaxWidth().then(rowMod).heightIn(min = 44.dp).padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text("${item.app} · ${item.task}", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = colors.ink)
                                    Text(item.oneLiner, fontSize = 11.sp, color = colors.muted, maxLines = 2)
                                }
                                Text(
                                    item.score?.toInt()?.let { "${it}分" } ?: "—",
                                    Modifier.padding(horizontal = 8.dp),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.ink,
                                )
                                GradeChip(item.grade.toUiGrade(), useFriendly = false)
                            }
                        }
                    }
                }

                if (doneCp.topRecommendations.isNotEmpty()) {
                    AnebSectionTitle("核心改进建议 Top 3")
                    AnebGradientCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            doneCp.topRecommendations.forEachIndexed { idx, rec ->
                                Text("${idx + 1}. $rec", fontSize = 12.sp, lineHeight = 18.sp, color = colors.ink)
                            }
                        }
                    }
                }
            } else {
                val total = cp?.totalCount ?: specs.size
                val doneCount = cp?.completedCount ?: 0
                val activeProg = cp?.activeProgress
                AnebPageIntro(
                    eyebrow = "一键体检 6 个 App",
                    title = "正在执行全场景体检",
                    subtitle = "进度 $doneCount/$total · 预计约 4 分钟 · 节点：$nodeLabel",
                )

                AnebGradientCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val overallFrac = ((doneCount + (activeProg?.fraction ?: 0f)) / total.coerceAtLeast(1)).coerceIn(0f, 1f)
                        LinearProgressIndicator(
                            progress = { overallFrac },
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                            color = colors.brand,
                            trackColor = colors.hairline,
                        )
                        Text(
                            activeProg?.statusDetail ?: state.error ?: "正在队列调度中…",
                            fontSize = 12.sp,
                            color = if (state.error != null) colors.poor else colors.ink,
                        )
                    }
                }

                // 固定 6 行列表，高度恒定
                AnebSectionTitle("场景进度")
                AnebGradientCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        val doneById = cp?.items?.associateBy { it.scenarioId }.orEmpty()
                        specs.forEachIndexed { idx, spec ->
                            val item = doneById[spec.id]
                            val isActive = cp?.activeScenarioIndex == idx && activeProg != null
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 38.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text("${spec.app} · ${spec.task}", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = colors.ink)
                                    Text(spec.category.title, fontSize = 10.sp, color = colors.muted)
                                }
                                when {
                                    item != null -> {
                                        Text(
                                            item.score?.toInt()?.let { "${it}分" } ?: "—",
                                            Modifier.padding(end = 8.dp),
                                            fontSize = 12.sp,
                                            color = colors.ink,
                                        )
                                        GradeChip(item.grade.toUiGrade(), useFriendly = false)
                                    }
                                    isActive -> {
                                        val pct = (activeProg!!.fraction * 100).toInt()
                                        Text("${activeProg.stage.label} $pct%", fontSize = 11.sp, color = colors.brand, fontWeight = FontWeight.Medium)
                                    }
                                    else -> {
                                        Text("等待", fontSize = 11.sp, color = colors.muted)
                                    }
                                }
                            }
                        }
                    }
                }

                AnebSectionTitle("当前场景实时波动")
                OttFixedLiveChartCard(
                    category = activeProg?.category ?: OttCategory.AI_CHAT,
                    progress = activeProg,
                )
            }
            Spacer(Modifier.height(8.dp))
        }

        Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (state.running) {
                OutlinedButton(
                    onClick = {
                        onCancel()
                        onBack()
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    border = BorderStroke(1.dp, colors.poor),
                ) {
                    Text("停止体检", color = colors.poor)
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
                    Text("重新体检")
                }
            }
        }
    }
}
