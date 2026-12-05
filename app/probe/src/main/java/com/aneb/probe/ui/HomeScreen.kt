package com.aneb.probe.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.ButtonDefaults
import com.aneb.probe.ott.OttScenarioCatalog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aneb.probe.BuildConfig
import com.aneb.probe.data.BasicSpeedResultEntity
import com.aneb.probe.data.TestRun
import com.aneb.probe.data.VoiceResultEntity
import com.aneb.probe.engine.AnebTestMode
import com.aneb.probe.ui.components.AnebGlyph
import com.aneb.probe.ui.components.AnebIcon
import com.aneb.probe.ui.components.AnebWordmark
import com.aneb.probe.ui.components.pressable
import com.aneb.probe.ui.theme.AnebPalette
import com.aneb.probe.ui.theme.AnebTheme
import com.aneb.probe.ui.theme.Grade
import com.aneb.probe.ui.theme.LocalReducedMotion
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 公网正式版（`release`：`probe-release.apk`）面向外部手机测速用户，默认隐藏首页右上角
 * 局域网 `PROTOTYPE` 入口；仅在 `prototypeRelease`、`prototypeEngineering` 及 `debug` 变体展示。
 */
internal fun shouldShowPrototypeEntry(
    isPrototypeRelease: Boolean = BuildConfig.PROTOTYPE_RELEASE,
    isPrototypeEngineering: Boolean = BuildConfig.PROTOTYPE_ENGINEERING,
    isDebug: Boolean = BuildConfig.DEBUG,
): Boolean = isPrototypeRelease || isPrototypeEngineering || isDebug

/**
 * 内部抖音固定作品入口仅在 `debug` 或 `prototypeEngineering` 变体开放，
 * 公网 `release` 与 `prototypeRelease` 严格隐藏且不可通过页状态挂载。
 */
internal fun shouldShowInternalDouyinFixedWorks(
    isPrototypeEngineering: Boolean = BuildConfig.PROTOTYPE_ENGINEERING,
    isDebug: Boolean = BuildConfig.DEBUG,
): Boolean = isPrototypeEngineering || isDebug

/**
 * 首页：AI 与热门应用网络体验一级工作台。
 * 真实 App 场景与 ANEB 网络诊断分开选择；诊断数据不解释为第三方 App 实测。
 */
@Composable
fun HomeScreen(
    lastRun: TestRun?,
    lastBasicRun: BasicSpeedResultEntity?,
    testMode: AnebTestMode,
    onTestModeChange: (AnebTestMode) -> Unit,
    running: Boolean,
    notice: String? = null,
    connectionLabel: String,
    nodeLabel: String,
    onStart: () -> Unit,
    onOpenServer: () -> Unit,
    onOpenPrototype: () -> Unit,
    onOpenLastResult: (String) -> Unit,
    onOpenLastBasicResult: (String) -> Unit,
    onOpenVoice: (() -> Unit)? = null,
    showPrototypeEntry: Boolean = shouldShowPrototypeEntry(),
    lastVoiceRun: VoiceResultEntity? = null,
    onOpenAppCompanion: (() -> Unit)? = null,
    onOpenProfiles: (() -> Unit)? = null,
    onOpenReachBoard: (() -> Unit)? = null,
    page: ClassicHomePage = ClassicHomePage.Test,
    onPage: (ClassicHomePage) -> Unit = {},
    onOpenDouyinObservation: () -> Unit = {},
    onStartDiagnostic: (AnebTestMode) -> Unit = { onTestModeChange(it); onStart() },
    fixedPlayerContent: @Composable (() -> Unit) -> Unit = { back -> DouyinFixedPlayerPanel(onBack = back) },
    onStartOtt: (HomeAppScenario) -> Unit = {},
    onStartOttCheckup: () -> Unit = {},
    showInternalDouyinFixedWorks: Boolean = shouldShowInternalDouyinFixedWorks(),
) {
    val colors = AnebTheme.colors
    var scenario by rememberSaveable { mutableStateOf(HomeAppScenario.DOUYIN_SWIPE) }
    if (page == ClassicHomePage.FixedPlayer) {
        val leave = { onPage(ClassicHomePage.Test) }
        BackHandler(onBack = leave)
        if (running || !showInternalDouyinFixedWorks) {
            androidx.compose.runtime.LaunchedEffect(Unit) { leave() }
        } else {
            fixedPlayerContent(leave)
        }
        return
    }
    val aiSelection = rememberSaveable { mutableStateOf(HomeAppScenario.DEEPSEEK_TEXT) }
    val videoSelection = rememberSaveable { mutableStateOf(HomeAppScenario.DOUYIN_SWIPE) }
    val voiceSelection = rememberSaveable { mutableStateOf(HomeAppScenario.DOUBAO_VOICE) }
    fun selectionFor(service: HomeService) = when (service) {
        HomeService.AI -> aiSelection
        HomeService.VIDEO -> videoSelection
        HomeService.VOICE -> voiceSelection
    }
    val voiceBadge = remember(lastVoiceRun) {
        if (lastVoiceRun == null) {
            null
        } else {
            val (mouthEar, _) = VoiceFormat.primaryMouthEar(lastVoiceRun.mouthEarProxyMs, lastVoiceRun.mouthEarBudgetMs)
            mouthEar?.takeIf { it.isFinite() }?.let { "口到耳 ${it.roundToInt()}ms" } ?: "已测 Profile 4"
        }
    }
    val appBadge = remember(lastBasicRun, lastRun) {
        when {
            lastBasicRun?.downloadMbps != null -> "抖音·${BusinessExperienceEvaluator.evaluateDouyin(lastBasicRun).badge}"
            lastRun?.aqsScore != null -> "豆包·${BusinessExperienceEvaluator.evaluateDoubaoChat(lastRun).badge}"
            else -> null
        }
    }

    val connection = rememberCurrentTransport()
    val hardware = listOf(android.os.Build.MANUFACTURER, android.os.Build.MODEL)
        .filter { it.isNotBlank() && it != "unknown" }.distinct().joinToString(" ")
    BoxWithConstraints(Modifier.fillMaxSize().background(colors.background)) {
        val windowHeight = maxHeight
        // The ring's original formula is 45% of window width (hero inner width + 34dp padding).
        // Compute it here so returning from the player needs no nested measure-time subcomposition.
        val ringDiameter = (maxWidth * 0.45f).coerceIn(120.dp, 216.dp)
        val bottomSpace = if (page == ClassicHomePage.Test) 76.dp else 20.dp
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .heightIn(min = windowHeight).padding(start = 17.dp, end = 17.dp, bottom = bottomSpace),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.fillMaxWidth().heightIn(min = 49.dp)) {
                Row(Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically) {
                    HomeIcon(HomeMark.Brand, colors.ink, 18.dp)
                    Spacer(Modifier.width(5.dp))
                    Text("ANEB", color = colors.ink, fontSize = 17.sp, letterSpacing = 1.sp, fontWeight = FontWeight.Medium)
                }
                if (page != ClassicHomePage.Test) {
                    Box(Modifier.align(Alignment.CenterStart).size(48.dp)
                        .semantics { contentDescription = "返回测试首页" }
                        .clickable(role = Role.Button) { onPage(ClassicHomePage.Test) }, contentAlignment = Alignment.CenterStart) {
                        HomeIcon(HomeMark.Back, colors.ink, 22.dp)
                    }
                } else if (showPrototypeEntry) {
                    Text("PROTOTYPE", color = colors.brand, fontSize = 10.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.align(Alignment.CenterEnd).clickable(role = Role.Button, onClick = onOpenPrototype)
                            .heightIn(min = 48.dp).padding(vertical = 15.dp))
                }
            }
            if (page != ClassicHomePage.Test) {
                if (page == ClassicHomePage.Diagnostics) {
                    Column(Modifier.fillMaxWidth().padding(top = 14.dp)) {
                        Text("网络诊断", fontSize = 26.sp, lineHeight = 32.sp, color = colors.ink)
                        Text("由 ANEB 节点执行，不是第三方 App 实测。选择项目开始诊断。",
                            Modifier.padding(top = 5.dp, bottom = 16.dp), fontSize = 13.sp, lineHeight = 20.sp, color = colors.muted)
                        listOf(
                            Triple(AnebTestMode.NETWORK_BASIC, "基础测速", "测量上传、下载、时延和抖动"),
                            Triple(AnebTestMode.NETWORK_RESPONSIVENESS, "高负载并发", "比较空闲、下载和上传负载下的响应"),
                            Triple(AnebTestMode.TOKEN_EXPERIENCE, "AI 对话 / 编码仿真", "观察受控节点的文本、编码和多模态传输"),
                        ).forEach { (mode, title, detail) ->
                            InfoRow(HomeMark.Config, title, detail, { onStartDiagnostic(mode) }, enabled = !running)
                            HomeLine()
                        }
                        if (testMode.isBasic && lastBasicRun != null) {
                            InfoRow(HomeMark.Record, "上次网络诊断", "查看已保存的基础测速或负载结果", { onOpenLastBasicResult(lastBasicRun.runId) })
                        } else if (lastRun != null) {
                            InfoRow(HomeMark.Record, "上次节点测试", "查看已保存的节点结果", { onOpenLastResult(lastRun.runId) })
                        }
                    }
                    return@Column
                }
                val features = page == ClassicHomePage.Features
                val left = Modifier.fillMaxWidth()
                Spacer(Modifier.height(14.dp))
                Text(if (features) "ANEB / EXPLORE" else "CONNECTION", modifier = left,
                    fontSize = 10.sp, color = colors.brand, letterSpacing = 1.3.sp, fontWeight = FontWeight.SemiBold)
                Text(if (features) "特色测试" else "当前连接", modifier = left.padding(top = 3.dp),
                    color = colors.ink, fontSize = 26.sp, lineHeight = 32.sp)
                Text(if (features) "按要回答的问题选择入口。" else "设备报告的连接类型，不代表实测网络质量。",
                    modifier = left.padding(top = 4.dp, bottom = 20.dp), color = colors.muted, fontSize = 13.sp, lineHeight = 21.sp)
                if (features) {
                    val featureItems = buildList {
                        add(HomeFeature(HomeMark.Voice, "实时 AI 语音", "看口到耳时延和逐轮抖动", voiceBadge, onOpenVoice))
                        add(HomeFeature(HomeMark.Video, "抖音 / 豆包体验伴侣", "区分网络估算与真实 App 观察", appBadge, onOpenAppCompanion))
                        add(HomeFeature(HomeMark.Record, "抖音上滑观察（手动）", "旧版手动录屏与标记，不是固定作品测试", null, if (running) null else onOpenDouyinObservation))
                        if (showInternalDouyinFixedWorks) {
                            add(
                                HomeFeature(
                                    HomeMark.Video,
                                    "抖音固定作品（内部）",
                                    "仅内部研发/调试变体可见，用于固定作品对照组观察",
                                    null,
                                    if (running) null else { { onPage(ClassicHomePage.FixedPlayer) } },
                                ),
                            )
                        }
                        add(HomeFeature(HomeMark.Layer, "多模态 AI 轨迹", "看文本、文档与图像任务视窗", null, onOpenProfiles))
                        add(HomeFeature(HomeMark.Link, "主流 AI 直连测通", "只核对连接握手，不评价回答快慢", null, onOpenReachBoard))
                    }
                    for (feature in featureItems) {
                        InfoRow(feature.icon,feature.title,listOfNotNull(feature.summary,feature.badge).joinToString(" · "),
                            onClick = feature.open, ring = false, enabled = feature.open != null)
                        HomeLine()
                    }
                } else {
                    InfoRow(HomeMark.Wifi,"当前承载",connection); HomeLine()
                    InfoRow(HomeMark.Device,"设备",hardware.ifBlank { "设备型号不可用" }); HomeLine()
                    InfoRow(HomeMark.Config,"测试接入策略",connectionLabel); HomeLine()
                    InfoRow(HomeMark.Globe,"测试节点",nodeLabel,onClick = onOpenServer)
                }
                return@Column
            }
            Spacer(Modifier.height(6.dp))
            HomeCategorySwitch(scenario.service, !running) { service ->
                if (service != scenario.service) {
                    selectionFor(scenario.service).value = scenario
                    scenario = selectionFor(service).value
                }
            }
            Row(Modifier.fillMaxWidth().selectableGroup().padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                HomeAppScenario.entries.filter { it.service == scenario.service }.forEach { choice ->
                    val active = choice == scenario
                    Box(Modifier.selectable(active, !running, Role.RadioButton) {
                        scenario = choice
                    }
                        .heightIn(min = 48.dp).padding(horizontal = 5.dp), contentAlignment = Alignment.Center) {
                        Text(choice.app, modifier = Modifier.clip(CircleShape)
                            .background(if (active) colors.surfaceMuted else Color.Transparent)
                            .padding(horizontal = 13.dp, vertical = 5.dp),
                            color = if (active) colors.ink else colors.muted, fontSize = 14.sp, lineHeight = 19.sp)
                    }
                }
            }
            // The HTML lets the launch region take the spare height; keep the info rows anchored near the navigation.
            val hero = (windowHeight - 466.dp).coerceIn(220.dp, 500.dp)
            Column(Modifier.fillMaxWidth().heightIn(min=hero).padding(vertical=12.dp),
                horizontalAlignment=Alignment.CenterHorizontally, verticalArrangement=Arrangement.Center) {
                val heading = scenario.caption
                val estSec = OttScenarioCatalog.specFor(scenario).estimatedDurationSec
                IdleStartRing(heading, ringDiameter, running) {
                    onStartOtt(scenario)
                }
                Text(heading, Modifier.padding(top=10.dp), color=colors.ink,
                    fontSize=16.sp,lineHeight=22.sp,fontWeight=FontWeight.Medium,textAlign=TextAlign.Center)
                Text("L1 边缘实测 + L2 业务流量回放 · 约 $estSec 秒",
                    Modifier.padding(top=3.dp),color=colors.muted,fontSize=12.sp,lineHeight=18.sp,textAlign=TextAlign.Center)
                OutlinedButton(
                    onClick = onStartOttCheckup,
                    enabled = !running,
                    modifier = Modifier.padding(top = 8.dp).heightIn(min = 48.dp),
                    shape = CircleShape,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.brand),
                    border = androidx.compose.foundation.BorderStroke(1.dp, colors.hairline),
                ) {
                    Text("一键体检 6 个 App", fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
            }
            notice?.let { Text(it,Modifier.fillMaxWidth().padding(vertical=6.dp),color=colors.fair,fontSize=13.sp) }
            InfoRow(HomeMark.Config,"网络诊断","基础测速 · 高负载并发 · AI 节点仿真",onClick={onPage(ClassicHomePage.Diagnostics)})
            HomeLine()
            InfoRow(HomeMark.Wifi,connection,hardware.ifBlank { "当前连接" },onClick={ onPage(ClassicHomePage.Connection) })
            HomeLine()
            InfoRow(HomeMark.Config,"独立专项","实时语音 · 抖音 / 豆包 · 多模态 · 直连测通",
                onClick={onPage(ClassicHomePage.Features)}, highlighted=true)
        }
    }
}

enum class ClassicHomePage { Test, Features, Connection, Diagnostics, FixedPlayer }

private enum class HomeMark(val path: String) {
    Brand("M2 17l6-11 4 7 3-5 6 10 M6 15h5"), Globe("M22 12a10 10 0 1 1-20 0 10 10 0 1 1 20 0 M2 12h20 M12 2c5 5 5 15 0 20-5-5-5-15 0-20"),
    Wifi("M2 8q10-8 20 0 M5 12q7-6 14 0 M8.5 16q3.5-3 7 0 M12 19h.01"), Config("M3 7h16l-3-3 M21 16H5l3 3"),
    Record("M22 12a10 10 0 1 1-20 0 10 10 0 1 1 20 0 M7 12l3 3 7-7"), Next("M9 5l7 7-7 7"), Back("M15 4l-8 8 8 8"),
    Voice("M3 10v4 M7 6v12 M12 3v18 M17 7v10 M21 10v4"),
    Video("M3 5h18v14H3z M10 9l5 3-5 3z"), Layer("M2 8l10-5 10 5-10 5z M2 12l10 5 10-5 M2 16l10 5 10-5"),
    Link("M10 7l2-2a4 4 0 0 1 6 6l-3 3 M14 17l-2 2a4 4 0 0 1-6-6l3-3 M8 16l8-8"),
    Device("M7 2h10v20H7z M10 19h4")
}
private data class HomeFeature(val icon:HomeMark,val title:String,val summary:String,val badge:String?,val open:(()->Unit)?)

@Composable
private fun HomeIcon(mark:HomeMark,tint:Color,size:androidx.compose.ui.unit.Dp) {
    val path = remember(mark) { PathParser().parsePathString(mark.path).toPath() }
    Canvas(Modifier.size(size)) {
        val factor=this.size.minDimension/24f
        withTransform({ scale(factor,factor,Offset.Zero) }) {
            drawPath(path,tint,style=Stroke(width=1.55f,cap=StrokeCap.Round,join=StrokeJoin.Round))
        }
    }
}

@Composable private fun HomeLine() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(AnebTheme.colors.hairline))
}

@Composable private fun InfoRow(mark:HomeMark,title:String,description:String,onClick:(()->Unit)?=null,highlighted:Boolean=false,ring:Boolean=true,enabled:Boolean=true) {
    val colors=AnebTheme.colors
    val modifier=if(onClick!=null) Modifier.clickable(enabled=enabled,role=Role.Button,onClick=onClick) else Modifier
    Row(Modifier.fillMaxWidth().then(modifier).heightIn(min=50.dp).padding(vertical=9.dp),verticalAlignment=Alignment.CenterVertically) {
        Box(if(ring) Modifier.size(30.dp).border(1.dp,colors.muted.copy(alpha = .52f),CircleShape) else Modifier.size(26.dp),contentAlignment=Alignment.Center) {
            HomeIcon(mark,if(highlighted) colors.brand else colors.muted,if(ring) 17.dp else 20.dp)
        }
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(title,fontSize=15.sp,lineHeight=20.sp,fontWeight=FontWeight.Medium,color=colors.ink)
            Spacer(Modifier.height(2.dp))
            Text(description,fontSize=11.sp,lineHeight=16.sp,color=colors.muted)
        }
        if(onClick!=null){Spacer(Modifier.width(8.dp));HomeIcon(HomeMark.Next,colors.muted,15.dp)}
    }
}

// Read the default route, not the user's test transport preference. No active network probing.
@Composable private fun rememberCurrentTransport():String {
    val context=LocalContext.current
    val cm=remember(context){context.getSystemService(android.net.ConnectivityManager::class.java)}
    fun read():String = try {
        val caps=cm?.getNetworkCapabilities(cm.activeNetwork)
        when {
            cm == null -> "连接信息不可用"
            caps == null -> "无可用连接"
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN) -> "VPN 连接"
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) -> "蜂窝网络"
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_ETHERNET) -> "以太网"
            else -> "其他连接"
        }
    } catch (_:SecurityException){ "连接信息不可用" }
    val transport=remember(cm){ mutableStateOf(read()) }
    DisposableEffect(cm) {
        val main=android.os.Handler(android.os.Looper.getMainLooper())
        var watching=true
        val callback=object:android.net.ConnectivityManager.NetworkCallback(){
            private fun refresh(){main.post { if(watching) transport.value=read() }}
            override fun onAvailable(network:android.net.Network){refresh()}
            override fun onLost(network:android.net.Network){refresh()}
            override fun onCapabilitiesChanged(network:android.net.Network,c:android.net.NetworkCapabilities){refresh()}
        }
        val registered=runCatching { cm?.registerDefaultNetworkCallback(callback); cm!=null }.getOrDefault(false)
        onDispose { watching=false; if(registered) runCatching { cm?.unregisterNetworkCallback(callback) }; Unit }
    }
    return transport.value
}

@Composable
private fun HomeCategorySwitch(
    selected: HomeService,
    enabled: Boolean,
    onSelect: (HomeService) -> Unit,
) {
    val colors = AnebTheme.colors
    val modes = HomeService.entries.map { it to it.title }
    val reduced = LocalReducedMotion.current
    val indicator = animateFloatAsState(
        targetValue = modes.indexOfFirst { it.first == selected }.coerceAtLeast(0).toFloat(),
        animationSpec = if (reduced) snap() else tween(durationMillis = 180),
        label = "Selected test mode",
    )
    Box(Modifier.fillMaxWidth()) {
    Row(Modifier.fillMaxWidth().selectableGroup()) {
        modes.forEach { (mode, title) ->
            val active = selected == mode
            Box(
                Modifier.weight(1f).heightIn(min = 48.dp)
                    .selectable(active, enabled, Role.Tab) { onSelect(mode) },
                contentAlignment = Alignment.Center,
            ) {
                Text(title, modifier = Modifier.padding(horizontal = 2.dp, vertical = 9.dp),
                    color = if (active) colors.ink else colors.muted,
                    fontSize = 13.sp, lineHeight = 17.sp, textAlign = TextAlign.Center,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
    Canvas(Modifier.fillMaxWidth().height(2.dp).align(Alignment.BottomCenter)) {
        val cell = size.width / modes.size
        val fromStart = (indicator.value + 0.5f) * cell
        val centerX = if (layoutDirection == LayoutDirection.Rtl) size.width - fromStart else fromStart
        val stripe = minOf(32.dp.toPx(), cell)
        drawRect(colors.brand, Offset(centerX - stripe / 2f, 0f), Size(stripe, size.height))
    }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(colors.hairline))
}

/** 稳定的双细环开始键：一个入口，运行状态不允许二次启动。 */
@Composable
private fun IdleStartRing(caption: String, diameter: androidx.compose.ui.unit.Dp,
                          running: Boolean, onStart: () -> Unit) {
    val colors = AnebTheme.colors
    val host = LocalView.current
    val reduced = LocalReducedMotion.current
    val anchor = remember { mutableStateOf<LayoutCoordinates?>(null) }
    val activation = remember { StartTapGate() }
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier.size(diameter).onGloballyPositioned { anchor.value = it }.clip(CircleShape)
                .semantics { contentDescription = if (running) "$caption 测量中" else "开始$caption" }
                .clickable(enabled = !running, role = Role.Button) {
                    if (running) return@clickable
                    if (!activation.accept(android.os.SystemClock.elapsedRealtime())) return@clickable
                    // The actual start is immediate. Only the decorative drawable survives navigation.
                    val node = anchor.value
                    if (!reduced && node != null && node.isAttached) {
                        val origin = node.positionInWindow()
                        GoEdgeSweep.show(host, origin.x, origin.y, minOf(node.size.width, node.size.height))
                    }
                    onStart()
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.matchParentSize()) {
                val radius = size.minDimension / 2f - 1.dp.toPx()
                val tint = colors.brand.copy(alpha = if (running) 0.48f else 1f)
                drawCircle(tint, radius = radius, style = Stroke(1.6.dp.toPx()))
                drawCircle(tint, radius = radius - 3.5.dp.toPx(), style = Stroke(1.dp.toPx()))
            }
            Text(if (running) "进行中" else "GO", color = colors.ink,
                fontSize = if (running) 23.sp else (diameter.value / 4.5f).sp, lineHeight = 48.sp,
                fontWeight = FontWeight.Medium)
        }
    }
}

/** run 网络/时间副标题；只使用真实 transport、节点和本机时间。 */
internal object NetworkLabel {
    private val fmt = SimpleDateFormat("MM-dd HH:mm", Locale.US)

    fun forRun(run: TestRun): String {
        val transport = when (run.transport.lowercase()) {
            "wifi" -> "WiFi"
            "cellular" -> "蜂窝"
            else -> "自动"
        }
        return "$transport · ${ProbeNodeCatalog.labelForUrl(run.serverBase)} · ${run.mode} · " +
            fmt.format(Date(run.startedAtEpochMs))
    }
}
