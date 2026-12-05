package com.aneb.probe.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aneb.probe.data.BasicSpeedResultEntity
import com.aneb.probe.data.ScenarioResultEntity
import com.aneb.probe.data.TestRun
import com.aneb.probe.data.VoiceResultEntity
import com.aneb.probe.engine.AnebTestMode
import com.aneb.probe.ui.components.AnebGlyph
import com.aneb.probe.ui.components.AnebIcon
import com.aneb.probe.ui.components.AnebPageIntro
import com.aneb.probe.ui.components.AnebTopBar
import com.aneb.probe.ui.components.ClassicMark
import com.aneb.probe.ui.components.ClassicNavIcon
import com.aneb.probe.ui.theme.AnebColors
import com.aneb.probe.ui.theme.AnebTheme

/** 支持一键拉起对照实测的热门目标 App（零无障碍权限，不静默操控第三方 App）。 */
data class CompanionAppTarget(
    val id: String,
    val displayName: String,
    val packageName: String,
    val guideText: String,
)

object RealAppCompanionRegistry {
    val targets: List<CompanionAppTarget> = listOf(
        CompanionAppTarget(
            id = "douyin",
            displayName = "抖音",
            packageName = "com.ss.android.ugc.aweme",
            guideText = "刷 3–5 条视频观察首帧起播与播中是否转圈，对照 ANEB 1.5/2.0/4.0 Mbps 拐点结论。",
        ),
        CompanionAppTarget(
            id = "doubao",
            displayName = "豆包",
            packageName = "com.larus.nova",
            guideText = "发送长问答或发起一次实时语音通话，对照 ANEB 首字 TTFT 与 Profile 4 口到耳实测。",
        ),
        CompanionAppTarget(
            id = "kimi",
            displayName = "Kimi",
            packageName = "com.moonshot.kimichat",
            guideText = "上传文档或提问观察长流式吐字是否停顿，对照 ANEB 编码/多模态体验结论。",
        ),
    )

    fun isInstalled(context: Context, packageName: String): Boolean =
        runCatching { context.packageManager.getLaunchIntentForPackage(packageName) != null }
            .getOrDefault(false)

    fun launch(context: Context, packageName: String): Boolean = runCatching {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(launchIntent)
        true
    }.getOrDefault(false)
}

/**
 * 抖音 / 豆包体验与真实 App 伴侣屏：
 * 1. 基于 ANEB 实测数据与 P40 Pro 校准拐点，直接输出抖音短视频、豆包对话、豆包实时语音体验结论；
 * 2. 一键发起对应的 ANEB 网络/语音/可达性测试；
 * 3. 一键拉起本机已安装的抖音/豆包/Kimi 做人工对照，并可进入人工实测留证记录。
 */
@Composable
fun AppCompanionScreen(
    lastTokenRun: TestRun?,
    lastTokenScenarios: List<ScenarioResultEntity>,
    lastBasicRun: BasicSpeedResultEntity?,
    lastVoiceRun: VoiceResultEntity?,
    running: Boolean,
    onRunTestMode: (AnebTestMode) -> Unit,
    onOpenVoice: () -> Unit,
    onOpenReachBoard: () -> Unit,
    onOpenResearchRecords: () -> Unit,
    onBack: () -> Unit,
    onOpenVideoTheater: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val colors = AnebTheme.colors
    var launchNotice by remember { mutableStateOf<String?>(null) }

    val douyinVerdict = remember(lastBasicRun) {
        BusinessExperienceEvaluator.evaluateDouyin(lastBasicRun)
    }
    val doubaoChatVerdict = remember(lastTokenRun, lastTokenScenarios, lastBasicRun) {
        BusinessExperienceEvaluator.evaluateDoubaoChat(lastTokenRun, lastTokenScenarios, lastBasicRun)
    }
    val voiceVerdict = remember(lastVoiceRun) {
        BusinessExperienceEvaluator.evaluateVoice(lastVoiceRun)
    }
    val installedMap = remember(context) {
        RealAppCompanionRegistry.targets.associate { it.id to RealAppCompanionRegistry.isInstalled(context, it.packageName) }
    }

    Column(Modifier.fillMaxSize().background(colors.background).padding(horizontal = 16.dp)) {
        AnebTopBar(showBack = true, onBack = onBack)
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())) {
            AnebPageIntro(
                title = "抖音 / 豆包体验评估",
                subtitle = "根据 ANEB 测量推算体验，不代表已测第三方 App。",
                modifier = Modifier.padding(top = 12.dp, bottom = 20.dp),
            )

            if (onOpenVideoTheater != null) {
                CompanionLine()
                CompanionEntry(
                    title = "短视频流媒体实时播放压测",
                    subtitle = "12 路本地片源 · 自动滑屏、起播与卡顿",
                    modifier = Modifier.testTag("companion-video"),
                    glyph = AnebGlyph.Video,
                    onClick = onOpenVideoTheater,
                )
                CompanionLine()
            }

            CompanionSection("网络体验评估")
            ExperienceVerdictCard(
                verdict = douyinVerdict,
                actionLabel = if (running) "已有测试运行中" else "立即测短视频网络",
                actionEnabled = !running, onAction = { onRunTestMode(AnebTestMode.NETWORK_BASIC) },
                allowBasisDisclosure = true,
            )
            CompanionLine()
            ExperienceVerdictCard(
                verdict = doubaoChatVerdict,
                actionLabel = if (running) "已有测试运行中" else "立即测 AI 对话流",
                actionEnabled = !running, onAction = { onRunTestMode(AnebTestMode.TOKEN_EXPERIENCE) },
                allowBasisDisclosure = true,
            )
            CompanionLine()
            ExperienceVerdictCard(
                verdict = voiceVerdict, actionLabel = "进入实时语音测速（Profile 4）", onAction = onOpenVoice,
                allowBasisDisclosure = true,
            )
            CompanionLine()
            CompanionEntry("主流 AI 服务直连可达性（REACH）", "测量豆包、DeepSeek、Kimi、千问等服务的连接握手时延",
                glyph = AnebGlyph.Pulse, onClick = onOpenReachBoard)
            CompanionLine()

            CompanionSection("打开 App 人工对照")
            RealAppCompanionRegistry.targets.forEach { target ->
                val installed = installedMap[target.id] == true
                CompanionEntry(target.displayName, target.guideText,
                    status = if (installed) "已安装" else "未检测到", enabled = installed,
                    clickLabel = "打开${target.displayName}人工对照", onClick = {
                        launchNotice = if (RealAppCompanionRegistry.launch(context, target.packageName)) {
                            "已打开 ${target.displayName}，返回 ANEB 后可记录体验。"
                        } else {
                            "未能打开 ${target.displayName}，请检查应用是否已启用。"
                        }
                    })
                CompanionLine()
            }
            launchNotice?.let { note ->
                Text(note, Modifier.padding(vertical = 9.dp).semantics { liveRegion = LiveRegionMode.Polite },
                    fontSize = 13.sp, lineHeight = 19.sp, color = colors.ink)
            }
            CompanionEntry("人工实测留证与对比记录", "记录真实 App 观感、附上录屏并导出离线报告",
                glyph = AnebGlyph.Document, onClick = onOpenResearchRecords)
            CompanionLine()
            Text("${BusinessExperienceEvaluator.CALIBRATION_CLAIM_SCOPE} 本机不申请无障碍权限，不在后台操作第三方 App。",
                Modifier.padding(top = 16.dp, bottom = 30.dp), fontSize = 12.sp, lineHeight = 18.sp, color = colors.muted)
        }
    }
}

@Composable
private fun CompanionLine() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(AnebTheme.colors.hairline))
}

@Composable
private fun CompanionSection(title: String) {
    Text(title, Modifier.padding(top = 24.dp, bottom = 6.dp).semantics { heading() },
        fontSize = 13.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium, color = AnebTheme.colors.muted)
}

@Composable
private fun CompanionEntry(
    title: String, subtitle: String, modifier: Modifier = Modifier, glyph: AnebGlyph? = null,
    status: String? = null, enabled: Boolean = true, clickLabel: String? = null, onClick: () -> Unit,
) {
    val colors = AnebTheme.colors
    Row(modifier.fillMaxWidth().clickable(enabled = enabled, role = Role.Button, onClickLabel = clickLabel, onClick = onClick)
        .heightIn(min = 56.dp).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (glyph != null) {
            AnebIcon(glyph = glyph, tint = colors.brand, size = 19.dp)
            Spacer(Modifier.width(11.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium, color = colors.ink)
            Text(subtitle, Modifier.padding(top = 2.dp), fontSize = 12.sp, lineHeight = 18.sp, color = colors.muted)
        }
        if (status != null) {
            Spacer(Modifier.width(8.dp))
            Text(status, fontSize = 12.sp, lineHeight = 18.sp, color = colors.muted)
        }
        if (enabled) {
            Spacer(Modifier.width(8.dp))
            ClassicNavIcon(ClassicMark.Next, colors.muted, 15.dp)
        }
    }
}

/** Common result typography. Only the companion overview collapses the calibration footnote by default. */
@Composable
internal fun ExperienceVerdictCard(
    verdict: BusinessExperienceEvaluator.Verdict,
    actionLabel: String? = null,
    actionEnabled: Boolean = true,
    onAction: (() -> Unit)? = null,
    allowBasisDisclosure: Boolean = false,
) {
    val colors = AnebTheme.colors
    val accent = verdictToneColor(verdict.tone, colors)
    var basisOpen by rememberSaveable(verdict.id) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(vertical = 13.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(verdict.title, Modifier.weight(1f).semantics { heading() }, fontSize = 16.sp, lineHeight = 22.sp,
                fontWeight = FontWeight.Medium, color = colors.ink)
            Text(verdict.badge, fontSize = 12.sp, lineHeight = 18.sp, color = accent)
        }
        Text(verdict.headline, Modifier.padding(top = 5.dp), fontSize = 14.sp, lineHeight = 21.sp, color = colors.ink)
        Text(verdict.detail, Modifier.padding(top = 3.dp), fontSize = 12.sp, lineHeight = 19.sp, color = colors.muted)
        if (!allowBasisDisclosure || basisOpen) {
            Text(verdict.calibrationBasis, Modifier.padding(top = 6.dp), fontSize = 12.sp, lineHeight = 18.sp, color = colors.muted)
        }
        if (actionLabel != null && onAction != null || allowBasisDisclosure) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (actionLabel != null && onAction != null) {
                    Box(Modifier.weight(1f).testTag("companion-run-${verdict.id}")
                        .clickable(enabled = actionEnabled, role = Role.Button, onClick = onAction)
                        .heightIn(min = 48.dp).padding(end = 8.dp), contentAlignment = Alignment.CenterStart) {
                        Text(actionLabel, fontSize = 13.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium,
                            color = if (actionEnabled) colors.brand else colors.muted)
                    }
                }
                if (allowBasisDisclosure) {
                    val description = if (basisOpen) "已展开" else "已折叠"
                    Row(Modifier.testTag("companion-basis-${verdict.id}").semantics { stateDescription = description }
                        .clickable(role = Role.Button, onClickLabel = "切换${verdict.title}的校准依据") { basisOpen = !basisOpen }
                        .heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("校准依据", fontSize = 12.sp, lineHeight = 18.sp, color = colors.muted)
                        Spacer(Modifier.width(4.dp))
                        Box(Modifier.rotate(if (basisOpen) -90f else 90f)) { ClassicNavIcon(ClassicMark.Next, colors.muted, 13.dp) }
                    }
                }
            }
        }
    }
}

internal fun verdictToneColor(tone: BusinessExperienceEvaluator.Tone, colors: AnebColors): Color = when (tone) {
    BusinessExperienceEvaluator.Tone.EXCELLENT -> colors.excellent
    BusinessExperienceEvaluator.Tone.GOOD -> colors.brand
    BusinessExperienceEvaluator.Tone.CAUTION -> colors.fair
    BusinessExperienceEvaluator.Tone.POOR -> colors.poor
    BusinessExperienceEvaluator.Tone.NEUTRAL -> colors.muted
}
