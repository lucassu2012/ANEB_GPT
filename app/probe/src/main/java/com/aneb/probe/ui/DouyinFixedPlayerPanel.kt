package com.aneb.probe.ui

import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.FilterChip
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.aneb.probe.BuildConfig
import com.aneb.probe.ui.theme.AnebTheme

/** Only compose while Douyin is selected. Entering prepares the cover, not a test or playback. */
@Composable
fun DouyinFixedPlayerPanel(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val colors = AnebTheme.colors
    if (!BuildConfig.DEBUG) {
        FixedPlayerSurface(onBack, modifier, player = {}) {
            Text("尚未配置获准使用的抖音作品。", style=MaterialTheme.typography.bodyMedium,color=colors.muted)
        }
        return
    }
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var generation by remember { mutableIntStateOf(0) }
    var preparedBefore by rememberSaveable { mutableStateOf(false) }
    val session = remember(context,generation) { FixedWorkSession(context,preparedBefore) }
    DisposableEffect(session,lifecycle) {
        fun prepare() {
            if (session.stage == WorkStage.Preparing) {
                preparedBefore=true
                session.prepare()
            }
        }
        val observer = LifecycleEventObserver { _, event ->
            when(event) {
                Lifecycle.Event.ON_RESUME -> prepare()
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_DESTROY -> session.stop("已离开前台，播放器与采样均已停止。")
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState == Lifecycle.State.RESUMED) prepare()
        onDispose { lifecycle.removeObserver(observer); session.stop("已退出测试。") }
    }
    val src = session.source
    FixedPlayerSurface(onBack, modifier, player = {
        if (src != null) {
                key(session, session.work.id){
                AndroidView(
                    factory = { ctx -> FrameLayout(ctx).apply {
                        try { addView(session.attach(ctx,src),FrameLayout.LayoutParams(-1,-1)) }
                        catch (_: RuntimeException) { post { session.stop("当前设备无法打开播放器；未继续测量。") } }
                    } },
                    modifier = Modifier.fillMaxSize()
                )
                }
        } else if (session.stage == WorkStage.Preparing || session.stage == WorkStage.Sampling) {
            Text("正在准备官方播放器…",style=MaterialTheme.typography.bodyMedium,color=colors.muted)
        } else if (session.stage == WorkStage.Stopped) {
            Text("播放已停止",style=MaterialTheme.typography.bodyLarge,color=colors.muted)
        }
    }) {
        val index = FixedWorkContract.works.indexOf(session.work) + 1
        Text("${index}/${FixedWorkContract.works.size}  ${session.work.title}",style=MaterialTheme.typography.titleSmall,color=colors.ink)
        if (session.stage == WorkStage.Sampling) Text("剩余 ${session.remaining} 秒  ·  已切换作品页 ${session.flips} 次",
            style=MaterialTheme.typography.labelMedium,color=colors.brand)
        if (session.stage != WorkStage.Preparing || session.source != null)
            Text(session.message, style=MaterialTheme.typography.bodySmall,color=colors.muted)
        if (session.stage == WorkStage.Stopped) {
            TextButton(onClick={ preparedBefore=false; generation++ }){Text("重新准备作品")}
        }
        if (session.stage != WorkStage.Stopped) {
            Text("自动上翻间隔",style=MaterialTheme.typography.labelMedium,color=colors.ink)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                DouyinPageCadence.choices.forEach { sec ->
                    FilterChip(selected=session.interval == sec, onClick={session.selectInterval(sec)},
                        label={Text(if(sec == 0) "手动" else "${sec}秒")})
                }
            }
        }
        DouyinPlaybackMetrics(session.rates,session.totals,session.gatewayReading,session.sourceDimensions)
        Text("观察窗从首次轻点播放器算起，不代表首帧。定时循环切页不代表自动起播或已完播。",style=MaterialTheme.typography.bodySmall,color=colors.muted)
        if (session.stage != WorkStage.Stopped) {
            Row {
                TextButton(onClick={session.nextPage()},enabled=session.stage == WorkStage.Sampling && session.pageReady){Text("立即上翻")}
                TextButton(onClick={session.stop("已手动停止，播放器与采样均已停止。")}){Text("停止")}
            }
        }
    }
}

/** Same split as the P40 reference player: no toolbar, padding, tabs or scroll ancestor
 * above the WebView. It gets the full safe width and half the safe height. Only the
 * independent network/control region scrolls (for large system fonts or short windows). */
@Composable
internal fun FixedPlayerSurface(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    player: @Composable () -> Unit,
    details: @Composable ColumnScope.() -> Unit,
) {
    val colors = AnebTheme.colors
    Column(modifier.fillMaxSize().background(colors.background)) {
        Box(Modifier.fillMaxWidth().weight(1f).background(androidx.compose.ui.graphics.Color.Black),
            contentAlignment = Alignment.Center) { player() }
        Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("抖音 · 固定作品", style=MaterialTheme.typography.titleLarge, color=colors.ink)
                    Text("官方播放器", style=MaterialTheme.typography.labelMedium, color=colors.muted)
                }
                TextButton(onClick=onBack) { Text("返回首页") }
            }
            details()
        }
    }
}
