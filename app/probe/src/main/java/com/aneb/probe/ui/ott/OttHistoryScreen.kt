package com.aneb.probe.ui.ott

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aneb.probe.ott.OttScenarioResult
import com.aneb.probe.ui.components.AnebGradientCard
import com.aneb.probe.ui.components.AnebPageIntro
import com.aneb.probe.ui.components.AnebTopBar
import com.aneb.probe.ui.components.GradeChip
import com.aneb.probe.ui.theme.AnebTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun OttHistoryScreen(
    results: List<OttScenarioResult>,
    onOpenDetail: (String) -> Unit,
    onBack: () -> Unit,
) {
    val colors = AnebTheme.colors
    val fmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.US) }

    Column(
        Modifier
            .fillMaxSize()
            .background(colors.background)
            .padding(horizontal = 16.dp),
    ) {
        AnebTopBar(showBack = true, onBack = onBack)
        AnebPageIntro(
            eyebrow = "OTT RECORD",
            title = "OTT 实测记录",
            subtitle = if (results.isEmpty()) "尚未保存 OTT 场景实测数据。" else "共 ${results.size} 条本地实测档案（L1 边缘 + L2 回放）",
            modifier = Modifier.padding(top = 4.dp, bottom = 12.dp),
        )

        if (results.isEmpty()) {
            AnebGradientCard(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(vertical = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("暂无 OTT 实测记录", fontSize = 13.sp, color = colors.ink)
                    Text("请在首页选择应用并点击 GO 或一键体检 6 个 App", fontSize = 11.sp, color = colors.muted, modifier = Modifier.padding(top = 6.dp))
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(results, key = { it.resultId }) { r ->
                    AnebGradientCard(
                        Modifier
                            .fillMaxWidth()
                            .clickable(role = Role.Button) { onOpenDetail(r.resultId) },
                    ) {
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text("${r.app} · ${r.task}", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = colors.ink)
                                Text(
                                    "${fmt.format(Date(r.finishedAtEpochMs))} · ${r.nodeLabel}",
                                    fontSize = 11.sp,
                                    color = colors.muted,
                                )
                            }
                            Text(
                                r.score?.toInt()?.let { "${it}分" } ?: "—",
                                Modifier.padding(horizontal = 8.dp),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.ink,
                            )
                            GradeChip(r.grade.toUiGrade(), useFriendly = false)
                        }
                    }
                }
            }
        }
    }
}
