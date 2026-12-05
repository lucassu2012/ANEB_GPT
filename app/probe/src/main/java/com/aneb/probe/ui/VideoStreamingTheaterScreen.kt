package com.aneb.probe.ui

import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.os.Build
import android.view.Surface
import android.view.TextureView
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.aneb.probe.engine.VideoStreamingEngine
import com.aneb.probe.ui.components.AnebGlyph
import com.aneb.probe.ui.components.AnebDetailSection
import com.aneb.probe.ui.components.AnebIcon
import com.aneb.probe.ui.components.AnebMetric
import com.aneb.probe.ui.components.AnebMetricTrio
import com.aneb.probe.ui.components.AnebPageIntro
import com.aneb.probe.ui.components.AnebTopBar
import com.aneb.probe.ui.components.pressable
import com.aneb.probe.ui.theme.AnebTheme
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Phase B：真实短视频流媒体实时压测剧场（无 emoji）。
 * - 上半区：20Hz 高动态网络示波台（真实 `/api/v1/download` 下行吞吐折线 + 并发 `/api/v1/echo` RTT 脉冲 + 抖音 2.0 Mbps 流畅门限）；
 * - 中央区：严格固定高度（222dp）12 路实景 H.264 短视频播放视窗，支持 `手动 / 1s / 3s / 5s / 10s / 20s / 30s`
 *   可配自动上滑切视频节奏与真实上滑切屏动效，播放/暂停/重缓冲/ABR 清晰度升降档 100% 由真实到达字节门控；
 * - 下半区：全量流媒体 QoE 明细与基于 P40 Pro 实测拐点校准的抖音 1080P 体验结论。
 */
@Composable
fun VideoStreamingTheaterScreen(
    nodeLabel: String,
    running: Boolean,
    otherRunActive: Boolean,
    autoSwipePreset: VideoStreamingEngine.AutoSwipePreset,
    onAutoSwipePresetChange: (VideoStreamingEngine.AutoSwipePreset) -> Unit,
    playlist: List<VideoFeedCatalog.VideoFeedItem>,
    snapshot: VideoStreamingEngine.LiveSnapshot?,
    error: String?,
    onStart: () -> Unit,
    onCancel: () -> Unit,
    onSwipeNext: () -> Unit,
    onBack: () -> Unit,
) {
    val colors = AnebTheme.colors
    val view = LocalView.current
    DisposableEffect(view, running) {
        val prev = view.keepScreenOn
        if (running) view.keepScreenOn = true
        onDispose { view.keepScreenOn = prev }
    }

    val effectivePlaylist = playlist.ifEmpty { VideoFeedCatalog.allClips }
    val startBlocked = !running && otherRunActive
    val activeTier = snapshot?.activeTier ?: VideoStreamingEngine.AbrTier.HD_1080P
    val tierColor = colors.brand // Resolution is a label, not a warning or a theme switch.
    val progressFrac = if (snapshot != null && snapshot.plannedDurationMs > 0L) {
        (snapshot.elapsedMs.toFloat() / snapshot.plannedDurationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
    ) {
        AnebTopBar(showBack = true, onBack = onBack, showMenu = false)
        AnebPageIntro(
            title = "短视频流媒体实时压测",
            subtitle = "${effectivePlaylist.size} 段本地原片 · 静音播放\n节点 $nodeLabel 的下行数据驱动缓冲，非第三方 App 实测",
            modifier = Modifier.padding(top = 4.dp, bottom = 14.dp),
        )


        // ---- 中央区：严格固定高度（222dp）12 路片源 H.264 播放与上滑切屏视窗 ----
        RealVideoCinemaPlayerCard(
            running = running,
            playlist = effectivePlaylist,
            autoSwipePreset = autoSwipePreset,
            snapshot = snapshot,
            activeTier = activeTier,
            tierColor = tierColor,
        )

        Spacer(Modifier.height(10.dp))

        // ---- 自动上滑切视频参数选择条（手动 / 1s / 3s / 5s / 10s / 20s / 30s）----
        AutoSwipeCadenceCard(
            selected = autoSwipePreset,
            running = running,
            clipCount = effectivePlaylist.size,
            onSelect = onAutoSwipePresetChange,
        )

        Spacer(Modifier.height(10.dp))

        // ---- 交互控制条：开始/停止 + 手动立即上滑覆盖 ----
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (running) {
                ClassicStopAction("停止流压测（${(progressFrac * 100).roundToInt()}%）", onCancel, Modifier.weight(1.2f))
            } else {
                Box(Modifier.weight(1.2f).heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp))
                    .background(if (startBlocked) colors.surfaceMuted else colors.brand)
                    .pressable(enabled = !startBlocked, onClick = onStart).padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center) {
                    Text(when {
                        startBlocked -> "其他测试运行中"
                        snapshot?.summary != null -> "再测一次短视频流"
                        else -> "开始短视频流实测"
                    }, color = if (startBlocked) colors.muted else MaterialTheme.colorScheme.onPrimary,
                        fontSize = 14.sp, fontWeight = FontWeight.Medium)
                }
            }
            Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp))
                .border(1.dp, colors.hairline, RoundedCornerShape(10.dp))
                .pressable(enabled = running, onClick = onSwipeNext).padding(horizontal = 8.dp),
                contentAlignment = Alignment.Center) {
                val swipes = snapshot?.swipeCount ?: 0
                Text(when {
                    !running -> "立即上滑切视频"
                    swipes > 0 -> "立即上滑（已切 $swipes 次）"
                    else -> "立即上滑切一条"
                }, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = if (running) colors.brand else colors.muted)
            }
        }

        error?.let {
            Text(it, fontSize = 12.sp, color = colors.poor, modifier = Modifier.padding(top = 8.dp))
        }

        Spacer(Modifier.height(10.dp))
        VideoTelemetryDeck(snapshot)

        // ---- 实测实时 / 完工 QoE 明细与抖音 1080P 校准结论 ----
        Spacer(Modifier.height(12.dp))
        VideoQoeCountersCard(snapshot = snapshot, activeTier = activeTier, tierColor = tierColor)

        snapshot?.summary?.let { sum ->
            Spacer(Modifier.height(12.dp))
            ExperienceVerdictCard(verdict = sum.douyinVerdict)
        }

        Text(
            "口径说明：本剧场向所选 ANEB 节点发起真实 /api/v1/download 连续分片拉流与 /api/v1/echo 负载时延探测，" +
                "每次上滑切换包内 H.264 片源。节点到达字节驱动缓冲模型；模型起播耗时不等于实际出画耗时。" +
                "播放器角标单独显示本片是否收到出画回调。",
            fontSize = 12.sp,
            lineHeight = 14.sp,
            color = colors.faint,
            modifier = Modifier.padding(top = 12.dp, bottom = 28.dp, start = 2.dp, end = 2.dp),
        )
    }
}

@Composable
private fun AutoSwipeCadenceCard(
    selected: VideoStreamingEngine.AutoSwipePreset, running: Boolean, clipCount: Int,
    onSelect: (VideoStreamingEngine.AutoSwipePreset) -> Unit,
) {
    val c = AnebTheme.colors
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text("自动上滑切视频参数", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = c.ink)
        Text(if (running) "${selected.summaryLabel()} · 运行中可调" else
            "${selected.summaryLabel()} · 时长 ${selected.defaultDurationMs / 1000L}s · ${clipCount} 路片源",
            fontSize = 12.sp, color = c.muted)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).selectableGroup()) {
            VideoStreamingEngine.AutoSwipePreset.entries.forEach { preset ->
                val active = preset == selected
                Box(Modifier.widthIn(min = 48.dp).heightIn(min = 48.dp)
                    .selectable(selected = active, role = Role.Tab, onClick = { onSelect(preset) }),
                    contentAlignment = Alignment.Center) {
                    Text(preset.label, fontSize = 13.sp, color = if (active) c.ink else c.muted)
                    if (active) Spacer(Modifier.align(Alignment.BottomCenter).width(22.dp).height(2.dp).background(c.brand))
                }
            }
        }
    }
}

@Composable
private fun VideoTelemetryDeck(snapshot: VideoStreamingEngine.LiveSnapshot?) {
    val c = AnebTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AnebMetricTrio(listOf(
            AnebMetric("实时下行", snapshot?.liveMbps?.let { String.format(Locale.ROOT, "%.1f", it) } ?: "—", "Mbps", c.ink),
            AnebMetric("负载 RTT", snapshot?.rttMs?.let { "${it.roundToInt()}" } ?: "—", "ms", c.ink),
            AnebMetric("实时抖动", snapshot?.jitterMs?.let { String.format(Locale.ROOT, "%.1f", it) } ?: "—", "ms", c.ink),
        ))
        Text("下行吞吐与负载 RTT", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = c.ink)
        Text(snapshot?.lossRate?.let { "请求失败 ${String.format(Locale.ROOT, "%.1f%%", it * 100.0)}" } ?: "请求失败 —",
            fontSize = 12.sp, color = if ((snapshot?.lossRate ?: 0.0) > 0.02) c.poor else c.muted)
        ActualSampleChart(
            bars = snapshot?.rttHistoryMs.orEmpty().takeLast(32),
            line = snapshot?.speedHistoryMbps.orEmpty(),
            barsLabel = "负载 RTT（ms）", lineLabel = "下行吞吐（Mbps）· 虚线为 2.0 Mbps 校准参考", reference = 2.0,
        )
    }
}

@Composable
private fun RealVideoCinemaPlayerCard(
    running: Boolean,
    playlist: List<VideoFeedCatalog.VideoFeedItem>,
    autoSwipePreset: VideoStreamingEngine.AutoSwipePreset,
    snapshot: VideoStreamingEngine.LiveSnapshot?,
    activeTier: VideoStreamingEngine.AbrTier,
    tierColor: Color,
) {
    val colors = AnebTheme.colors
    val context = LocalContext.current
    val isRobolectric = remember { Build.FINGERPRINT.equals("robolectric", ignoreCase = true) }
    val state = snapshot?.state
    val shouldPlay = running && state == VideoStreamingEngine.PlaybackState.PLAYING
    val isBuffering = running && (state == VideoStreamingEngine.PlaybackState.COLD_START || state == VideoStreamingEngine.PlaybackState.REBUFFERING)
    val swipeIndex = snapshot?.swipeCount ?: 0
    val itemIdx = ((snapshot?.videoChapterIndex ?: 0).coerceAtLeast(0)) % playlist.size
    val currentItem = playlist[itemIdx]
    val bufferSec = (snapshot?.bufferMs ?: 0.0) / 1000.0
    val maxBufferSec = (snapshot?.maxBufferMs ?: VideoStreamingEngine.MAX_BUFFER_MS) / 1000.0
    val bufferFrac = (bufferSec / maxBufferSec).toFloat().coerceIn(0f, 1f)

    val latestShouldPlay by rememberUpdatedState(shouldPlay)
    var mediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    var activeSurface by remember { mutableStateOf<Surface?>(null) }
    var surfaceReadyToken by remember { mutableIntStateOf(0) }
    var loadGeneration by remember { mutableIntStateOf(0) }
    var playerPrepared by remember { mutableStateOf(false) }
    var clipVideoRendered by remember { mutableStateOf(false) }
    var expectingRenderedFrame by remember { mutableStateOf(false) }
    val frameOwner = remember(currentItem.rawVideoResId, swipeIndex, surfaceReadyToken, running) { Any() }
    val currentFrameOwner by rememberUpdatedState(frameOwner)
    var confirmedFrameOwner by remember { mutableStateOf<Any?>(null) }

    // 切换不同片源时异步装载对应 3.5s 无缝循环 H.264 MP4；装载期间以同帧封面完成流畅上滑转场，杜绝黑帧闪烁
    LaunchedEffect(frameOwner) {
        if (isRobolectric) return@LaunchedEffect
        val surface = activeSurface ?: return@LaunchedEffect
        val gen = ++loadGeneration
        playerPrepared = false
        clipVideoRendered = false
        expectingRenderedFrame = false
        runCatching {
            // 每次绑定使用独立事件来源，避免旧播放器的排队回调串入新片。
            mediaPlayer?.release()
            val mp = MediaPlayer().also { mediaPlayer = it }
            val afd = context.resources.openRawResourceFd(currentItem.rawVideoResId)
            try {
                mp.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            } finally {
                afd.close()
            }
            mp.setSurface(surface)
            mp.isLooping = true
            mp.setVolume(0f, 0f)
            mp.setOnInfoListener { _, what, _ ->
                if (frameOwner === currentFrameOwner && activeSurface === surface && mediaPlayer === mp &&
                    gen == loadGeneration && what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                    confirmedFrameOwner = frameOwner
                    clipVideoRendered = true
                    expectingRenderedFrame = false
                }
                false
            }
            mp.setOnPreparedListener { readyMp ->
                if (frameOwner !== currentFrameOwner || activeSurface !== surface || readyMp !== mediaPlayer ||
                    gen != loadGeneration) return@setOnPreparedListener
                playerPrepared = true
                if (latestShouldPlay) {
                    expectingRenderedFrame = true
                    runCatching { readyMp.start() }
                }
            }
            mp.prepareAsync()
        }
    }

    // 真实网络状态门控播放/暂停（PLAYING→硬件播放 / REBUFFERING|COLD_START→物理暂停）
    LaunchedEffect(shouldPlay, playerPrepared, loadGeneration) {
        if (isRobolectric) return@LaunchedEffect
        val mp = mediaPlayer ?: return@LaunchedEffect
        if (!playerPrepared) return@LaunchedEffect
        runCatching {
            if (shouldPlay && !mp.isPlaying) {
                expectingRenderedFrame = true
                mp.start()
            } else if (!shouldPlay && mp.isPlaying) {
                mp.pause()
            }
        }
        // 部分硬件解码器复用实例时不重发 MEDIA_INFO_VIDEO_RENDERING_START，兜底短延时揭开封面
        if (shouldPlay && !clipVideoRendered) {
            delay(180L)
            if (latestShouldPlay && playerPrepared) {
                clipVideoRendered = true
                expectingRenderedFrame = false
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { mediaPlayer?.stop() }
            runCatching { mediaPlayer?.release() }
            runCatching { activeSurface?.release() }
            mediaPlayer = null
            activeSurface = null
            playerPrepared = false
            clipVideoRendered = false
        }
    }

    val coverAlpha by animateFloatAsState(
        targetValue = if (!isRobolectric && running && shouldPlay && clipVideoRendered) 0f else 1f,
        animationSpec = tween(durationMillis = 150),
        label = "videoCoverCrossfade",
    )
    val nextAutoMs = snapshot?.nextAutoSwipeInMs
    val autoIntervalMs = snapshot?.autoSwipeIntervalMs ?: autoSwipePreset.intervalMs
    val autoCountdownFrac = if (running && nextAutoMs != null && autoIntervalMs != null && autoIntervalMs > 0L) {
        (1f - nextAutoMs.toFloat() / autoIntervalMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(222.dp) // 严格固定 16:9 影院播放框高度
            .clip(RoundedCornerShape(16.dp))
            .background(Color.Black)
            .border(1.dp, colors.hairline, RoundedCornerShape(16.dp)),
    ) {
        if (!isRobolectric) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    TextureView(ctx).apply {
                        isOpaque = false
                        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                            override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                                runCatching { activeSurface?.release() }
                                activeSurface = Surface(st)
                                surfaceReadyToken++
                            }

                            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) = Unit
                            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                                runCatching { mediaPlayer?.stop() }
                                runCatching { mediaPlayer?.release() }
                                runCatching { activeSurface?.release() }
                                mediaPlayer = null
                                activeSurface = null
                                playerPrepared = false
                                clipVideoRendered = false
                                return true
                            }

                            override fun onSurfaceTextureUpdated(st: SurfaceTexture) {
                                if (expectingRenderedFrame && playerPrepared && latestShouldPlay) {
                                    clipVideoRendered = true
                                    expectingRenderedFrame = false
                                }
                            }
                        }
                    }
                },
            )
        }

        // 切片时封面自下而上滑入；揭开封面不等于播放器已报告本片出画。
        AnimatedContent(
            targetState = swipeIndex to currentItem,
            transitionSpec = {
                (slideInVertically(animationSpec = tween(300)) { it } + fadeIn(tween(200))) togetherWith
                    (slideOutVertically(animationSpec = tween(300)) { -it } + fadeOut(tween(180)))
            },
            label = "verticalFeedSwipe",
            modifier = Modifier
                .fillMaxSize()
                .alpha(coverAlpha),
        ) { (_, item) ->
            Image(
                painter = painterResource(id = item.coverResId),
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }

        // 顶部与底部柔和渐变遮罩保证 HUD 清晰可读
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(66.dp)
                .align(Alignment.TopCenter)
                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .83f), Color.Transparent))),
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(82.dp)
                .align(Alignment.BottomCenter)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .90f)))),
        )

        // 左上角：实时 ABR 清晰度档位 + 片源序号（如 04/12）
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = .8f))
                    .border(1.dp, tierColor.copy(alpha = 0.65f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 7.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AnebIcon(glyph = AnebGlyph.Video, tint = tierColor, size = 11.dp)
                Spacer(Modifier.width(4.dp))
                Text(
                    "${activeTier.label} · ${String.format(Locale.ROOT, "%.1fM", activeTier.bitrateMbps)}",
                    fontSize = 12.sp,

                    fontWeight = FontWeight.Bold,
                    color = tierColor,
                )
            }
            Text(
                String.format(Locale.ROOT, "%02d/%02d", itemIdx + 1, playlist.size),
                fontSize = 12.sp,

                fontWeight = FontWeight.Bold,
                color = Color.White,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = .8f))
                    .border(1.dp, Color(0x44FFFFFF), RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 3.dp),
            )
        }

        // 右上角：首帧与卡顿实时角标 + 自动滑屏倒计时角标
        Column(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(10.dp),
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text(
                videoFrameFeedback(running, shouldPlay, activeSurface != null, frameOwner, confirmedFrameOwner),
                fontSize = 12.sp,

                fontWeight = FontWeight.SemiBold,
                color = if ((snapshot?.stallCount ?: 0) > 0) colors.poor else Color.White,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color.Black.copy(alpha = .8f))
                    .padding(horizontal = 7.dp, vertical = 3.dp),
            )
            if (running && nextAutoMs != null) {
                val soon = nextAutoMs <= 450L
                Text(
                    if (soon) "即将自动上滑…" else "自动上滑 ${String.format(Locale.ROOT, "%.1fs", nextAutoMs / 1000.0)}",
                    fontSize = 12.sp,

                    fontWeight = FontWeight.Bold,
                    color = if (soon) MaterialTheme.colorScheme.onPrimary else Color.White,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (soon) colors.brand else Color.Black.copy(alpha = .8f))
                        .border(1.dp, colors.brand.copy(alpha = 0.65f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 6.dp, vertical = 2.5.dp),
                )
            }
        }

        // 中央真实缓冲遮罩（仅冷启动或真实弱网重缓冲暂停时显示）
        if (isBuffering) {
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Black.copy(alpha = .8f))
                    .border(1.dp, colors.brand.copy(alpha = 0.32f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.2.dp,
                    color = colors.brand,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    if (state == VideoStreamingEngine.PlaybackState.COLD_START) {
                        if (swipeIndex > 0) "正在为新片积累起播缓冲…" else "正在积累起播缓冲…"
                    } else {
                        "弱网缓冲耗尽 · 自动降档至 ${activeTier.shortLabel}"
                    },
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                )
            }
        } else if (!running && snapshot == null) {
            Row(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Black.copy(alpha = .8f))
                    .border(1.dp, colors.brand.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 13.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AnebIcon(glyph = AnebGlyph.Video, tint = colors.brand, size = 15.dp)
                Spacer(Modifier.width(7.dp))
                Text(
                    "${playlist.size} 路片源就绪 · ${autoSwipePreset.summaryLabel()}",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                )
            }
        }

        // 底边：视频片源元数据（分类/标题/创作者）+ 实时缓冲水位进度条 + 自动上滑节拍条
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom,
            ) {
                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            currentItem.category,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.brand,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(colors.brand.copy(alpha = 0.2f))
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                        Text(
                            currentItem.title,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        "${currentItem.creator} · ${currentItem.bitrateProfile}",
                        fontSize = 12.sp,
                        color = Color.White.copy(alpha = .84f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 1.5.dp),
                    )
                }
                Text(
                    "缓冲 ${String.format(Locale.ROOT, "%.1fs", bufferSec)} / ${String.format(Locale.ROOT, "%.0fs", maxBufferSec)}",
                    fontSize = 12.sp,

                    color = Color.White,
                )
            }
            // 缓冲池水位进度条
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.5.dp)
                    .clip(CircleShape)
                    .background(Color(0x55FFFFFF)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(bufferFrac.coerceIn(0.02f, 1f))
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(tierColor),
                )
            }
            // 启用自动上滑时叠加细条节拍进度（肉眼直观预判下一次自动滑屏瞬间）
            if (running && autoCountdownFrac > 0f) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .clip(CircleShape)
                        .background(Color(0x33FFFFFF)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(autoCountdownFrac.coerceIn(0.02f, 1f))
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(colors.brand),
                    )
                }
            }
        }
    }
}

@Composable
private fun VideoQoeCountersCard(
    snapshot: VideoStreamingEngine.LiveSnapshot?,
    activeTier: VideoStreamingEngine.AbrTier,
    tierColor: Color,
) {
    val colors = AnebTheme.colors
    val swipeDisplay = snapshot?.let { s ->
        val ttff = s.avgSwipeTtffMs ?: s.latestSwipeTtffMs
        when {
            ttff != null -> "${ttff.roundToInt()} ms"
            s.swipeCount > 0 -> "起播中"
            else -> "未切播"
        }
    } ?: "未切播"
    val swipeSubHeader = snapshot?.let { s ->
        buildString {
            append("已拉流 ")
            append(String.format(Locale.ROOT, "%.1f MB", s.totalBytes / 1_048_576.0))
            if (s.swipeCount > 0) {
                append(" · 切播 ${s.swipeCount} 次")
                if (s.autoSwipeCount > 0) append("（自动 ${s.autoSwipeCount}）")
            }
        }
    } ?: "待拉流"

    AnebDetailSection(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("短视频流媒体专业指标", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = colors.ink)
                Text(
                    swipeSubHeader,
                    fontSize = 12.sp,
                    color = colors.muted,
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VideoStatChip("当前清晰度", activeTier.shortLabel, tierColor, Modifier.weight(1f))
                VideoStatChip("模型起播", snapshot?.firstFrameMs?.let { "${it.roundToInt()} ms" } ?: "—", colors.brand, Modifier.weight(1f))
                VideoStatChip("切播均值", swipeDisplay, colors.brand, Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VideoStatChip(
                    "播中卡顿",
                    snapshot?.let { "${it.stallCount} 次" } ?: "—",
                    if ((snapshot?.stallCount ?: 0) > 0) colors.poor else colors.ink,
                    Modifier.weight(1f),
                )
                VideoStatChip(
                    "累计卡顿",
                    snapshot?.let { "${it.totalStallMs} ms" } ?: "—",
                    if ((snapshot?.totalStallMs ?: 0L) > 0L) colors.fair else colors.muted,
                    Modifier.weight(1f),
                )
                VideoStatChip(
                    "平均吞吐",
                    snapshot?.avgMbps?.let { String.format(Locale.ROOT, "%.1f Mbps", it) } ?: "—",
                    colors.ink,
                    Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun VideoStatChip(label: String, value: String, accent: Color, modifier: Modifier = Modifier) {
    val colors = AnebTheme.colors
    Column(
        modifier = modifier.padding(vertical = 7.dp),
    ) {
        Text(label, fontSize = 12.sp, color = colors.muted, maxLines = 1)
        Text(
            value,
            fontSize = 14.sp,

            fontWeight = FontWeight.SemiBold,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 3.dp),
        )
    }
}
