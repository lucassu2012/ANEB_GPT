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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.aneb.probe.engine.VideoStreamingEngine
import com.aneb.probe.ui.components.AnebGlyph
import com.aneb.probe.ui.components.AnebGradientCard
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
    val tierColor = when (activeTier) {
        VideoStreamingEngine.AbrTier.UHD_1080P60 -> colors.excellent
        VideoStreamingEngine.AbrTier.HD_1080P -> colors.brand
        VideoStreamingEngine.AbrTier.SD_720P -> colors.fair
        VideoStreamingEngine.AbrTier.LOW_480P -> colors.poor
    }
    val progressFrac = if (snapshot != null && snapshot.plannedDurationMs > 0L) {
        (snapshot.elapsedMs.toFloat() / snapshot.plannedDurationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp),
    ) {
        AnebTopBar(showBack = true, onBack = onBack, showMenu = false)
        AnebPageIntro(
            eyebrow = "PHASE B · LIVE VIDEO STREAMING QOE",
            title = "短视频流媒体实时压测",
            subtitle = "节点 $nodeLabel · ${effectivePlaylist.size} 路 H.264 片源轮播 · 真实下行门控 ABR 与自动滑屏",
            modifier = Modifier.padding(top = 2.dp, bottom = 10.dp),
        )

        // ---- 上半区：20Hz 实时下行速率 / 负载 RTT / 抖音门限示波台 ----
        VideoTelemetryDeck(
            running = running,
            snapshot = snapshot,
            accent = tierColor,
        )

        Spacer(Modifier.height(10.dp))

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
            Box(
                modifier = Modifier
                    .weight(1.2f)
                    .height(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        when {
                            running -> colors.poor
                            startBlocked -> colors.surfaceMuted
                            else -> colors.brand
                        },
                    )
                    .pressable(
                        enabled = running || !startBlocked,
                        onClick = { if (running) onCancel() else onStart() },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    when {
                        running -> "停止流压测（${(progressFrac * 100).roundToInt()}%）"
                        startBlocked -> "其他测试运行中"
                        snapshot?.summary != null -> "再测一次短视频流"
                        else -> "开始短视频流实测"
                    },
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (startBlocked) colors.muted else Color(0xFF05121A),
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (running) colors.brand2.copy(alpha = 0.16f) else Color(0x550C1124))
                    .border(
                        1.dp,
                        if (running) colors.brand2.copy(alpha = 0.55f) else colors.hairline,
                        RoundedCornerShape(12.dp),
                    )
                    .pressable(enabled = running, onClick = onSwipeNext),
                contentAlignment = Alignment.Center,
            ) {
                val swipes = snapshot?.swipeCount ?: 0
                Text(
                    when {
                        !running -> "立即上滑切视频"
                        swipes > 0 -> "立即上滑（已切 $swipes 次）"
                        else -> "立即上滑切一条"
                    },
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (running) colors.ink else colors.faint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        error?.let {
            Text(it, fontSize = 10.sp, color = colors.poor, modifier = Modifier.padding(top = 8.dp))
        }

        // ---- 实测实时 / 完工 QoE 明细与抖音 1080P 校准结论 ----
        Spacer(Modifier.height(12.dp))
        VideoQoeCountersCard(snapshot = snapshot, activeTier = activeTier, tierColor = tierColor)

        snapshot?.summary?.let { sum ->
            Spacer(Modifier.height(12.dp))
            ExperienceVerdictCard(verdict = sum.douyinVerdict)
        }

        Text(
            "口径说明：本剧场向所选 ANEB 节点发起真实 /api/v1/download 连续分片拉流与 /api/v1/echo 负载时延探测，" +
                "播放器按所选自动上滑周期轮播 12 路实景 H.264 片源，每次滑屏均清空缓冲实测冷启动首帧时延（TTFF），" +
                "缓冲水位、ABR 清晰度档位与卡顿暂停严格受真实到达字节驱动（同口径对照 P40 Pro 抖音 1080P 拐点）。",
            fontSize = 9.sp,
            lineHeight = 14.sp,
            color = colors.faint,
            modifier = Modifier.padding(top = 12.dp, bottom = 28.dp, start = 2.dp, end = 2.dp),
        )
    }
}

@Composable
private fun AutoSwipeCadenceCard(
    selected: VideoStreamingEngine.AutoSwipePreset,
    running: Boolean,
    clipCount: Int,
    onSelect: (VideoStreamingEngine.AutoSwipePreset) -> Unit,
) {
    val colors = AnebTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xFF0A1020))
            .border(1.dp, colors.hairline, RoundedCornerShape(14.dp))
            .padding(horizontal = 11.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "自动上滑切视频参数",
                fontSize = 10.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.ink,
            )
            Text(
                if (running) {
                    "${selected.summaryLabel()} · 运行中可调"
                } else {
                    "${selected.summaryLabel()} · 时长 ${selected.defaultDurationMs / 1000L}s · ${clipCount} 路片源"
                },
                fontSize = 8.5.sp,
                fontFamily = FontFamily.Monospace,
                color = colors.brand,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            VideoStreamingEngine.AutoSwipePreset.entries.forEach { preset ->
                val active = preset == selected
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(30.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (active) colors.brand.copy(alpha = 0.22f) else Color(0xFF0E172C))
                        .border(
                            1.dp,
                            if (active) colors.brand else Color(0x336A84B8),
                            RoundedCornerShape(8.dp),
                        )
                        .pressable(enabled = true, onClick = { onSelect(preset) }),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        preset.label,
                        fontSize = 9.5.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        color = if (active) Color.White else colors.muted,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun VideoTelemetryDeck(
    running: Boolean,
    snapshot: VideoStreamingEngine.LiveSnapshot?,
    accent: Color,
) {
    val colors = AnebTheme.colors
    val speedHist = snapshot?.speedHistoryMbps.orEmpty()
    val rttHist = snapshot?.rttHistoryMs.orEmpty()
    val liveMbps = snapshot?.liveMbps ?: snapshot?.avgMbps

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AnebMetricTrio(
            listOf(
                AnebMetric("实时下行", liveMbps?.let { String.format(Locale.ROOT, "%.1f", it) } ?: "—", "Mbps", accent),
                AnebMetric("负载 RTT", snapshot?.rttMs?.let { "${it.roundToInt()}" } ?: "—", "ms", colors.brand),
                AnebMetric(
                    "抖动 / 失败",
                    snapshot?.jitterMs?.let { String.format(Locale.ROOT, "%.1f", it) } ?: "—",
                    "ms",
                    if ((snapshot?.lossRate ?: 0.0) > 0.02) colors.poor else colors.brand2,
                ),
            ),
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF0A1020))
                .border(1.dp, accent.copy(alpha = if (running) 0.45f else 0.22f), RoundedCornerShape(14.dp))
                .padding(horizontal = 12.dp, vertical = 9.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("20Hz 实时码率吞吐与负载 RTT 示波", fontSize = 10.sp, fontWeight = FontWeight.SemiBold, color = colors.ink)
                    Text(
                        "白线=下行瞬时 Mbps · 虚线=2.0M 抖音流畅门限 · 柱=负载 RTT",
                        fontSize = 8.5.sp,
                        color = colors.muted,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                Text(
                    snapshot?.lossRate?.let { "失败 ${String.format(Locale.ROOT, "%.1f%%", it * 100.0)}" } ?: "待测",
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    color = if ((snapshot?.lossRate ?: 0.0) > 0.02) colors.poor else colors.excellent,
                )
            }

            Spacer(Modifier.height(7.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(108.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Brush.verticalGradient(listOf(Color(0xFF050914), Color(0xFF0A1428))))
                    .border(1.dp, accent.copy(alpha = 0.24f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 7.dp, vertical = 6.dp),
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    listOf(0.25f, 0.50f, 0.75f).forEach { frac ->
                        drawLine(
                            color = Color(0x226890C8),
                            start = Offset(0f, h * frac),
                            end = Offset(w, h * frac),
                            strokeWidth = 0.8.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)),
                        )
                    }

                    // 第 1 层：并发负载 RTT 脉冲柱
                    val rBars = rttHist.takeLast(32)
                    if (rBars.isNotEmpty()) {
                        val rMax = maxOf(80.0, (rBars.maxOrNull() ?: 40.0) * 1.15)
                        val gap = 2.dp.toPx()
                        val barW = ((w - gap * (rBars.size - 1)) / rBars.size.coerceAtLeast(1)).coerceIn(2f, 10f)
                        val offsetX = (w - rBars.size * (barW + gap) + gap).coerceAtLeast(0f)
                        rBars.forEachIndexed { idx, rtt ->
                            val norm = (rtt / rMax).toFloat().coerceIn(0.10f, 0.90f)
                            val bh = h * norm
                            val x = offsetX + idx * (barW + gap)
                            val c = if (rtt > 180.0) colors.poor else colors.brand.copy(alpha = 0.35f)
                            drawRoundRect(
                                brush = Brush.verticalGradient(
                                    listOf(c.copy(alpha = 0.78f), c.copy(alpha = 0.10f)),
                                    startY = h - bh,
                                    endY = h,
                                ),
                                topLeft = Offset(x, h - bh),
                                size = Size(barW, bh),
                                cornerRadius = CornerRadius(barW * 0.35f, barW * 0.35f),
                            )
                        }
                    }

                    // 第 2 层：实时下行 Mbps 折线（动态拉伸纵深 + 2.0 Mbps 抖音门限参考线）
                    if (speedHist.size >= 2) {
                        val sMin = minOf(0.0, speedHist.minOrNull() ?: 0.0)
                        val sMax = maxOf(6.0, (speedHist.maxOrNull() ?: 6.0) * 1.15)
                        val span = (sMax - sMin).coerceAtLeast(1.0)

                        val threshY = h * (1f - ((2.0 - sMin) / span).toFloat().coerceIn(0.05f, 0.95f))
                        drawLine(
                            color = colors.fair.copy(alpha = 0.7f),
                            start = Offset(0f, threshY),
                            end = Offset(w, threshY),
                            strokeWidth = 1.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)),
                        )

                        val stepX = w / (speedHist.size - 1).coerceAtLeast(1)
                        val strokePath = Path()
                        val fillPath = Path()
                        var lastX = 0f
                        var lastY = h * 0.5f
                        speedHist.forEachIndexed { idx, mbps ->
                            val x = idx * stepX
                            val y = h * (1f - ((mbps - sMin) / span).toFloat().coerceIn(0.06f, 0.94f))
                            lastX = x
                            lastY = y
                            if (idx == 0) {
                                strokePath.moveTo(x, y)
                                fillPath.moveTo(x, h)
                                fillPath.lineTo(x, y)
                            } else {
                                strokePath.lineTo(x, y)
                                fillPath.lineTo(x, y)
                            }
                        }
                        fillPath.lineTo(lastX, h)
                        fillPath.close()
                        drawPath(
                            path = fillPath,
                            brush = Brush.verticalGradient(listOf(accent.copy(alpha = 0.28f), Color.Transparent)),
                        )
                        drawPath(
                            path = strokePath,
                            color = Color(0xFFF5FCFF),
                            style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
                        )
                        drawCircle(accent.copy(alpha = 0.4f), radius = 6.dp.toPx(), center = Offset(lastX, lastY))
                        drawCircle(Color.White, radius = 2.6.dp.toPx(), center = Offset(lastX, lastY))
                    }
                }

                Text(
                    if (running) "20Hz VIDEO STREAM TELEMETRY" else "ABR STREAM OSCILLOSCOPE",
                    fontSize = 7.5.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = if (running) accent else colors.faint,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(0xCC060A16))
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                )
                if (speedHist.size < 2) {
                    Text(
                        if (running) "正在建立拉流分片通道…" else "选择滑屏节奏后点击「开始短视频流实测」",
                        fontSize = 9.sp,
                        color = colors.faint,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }
            }
        }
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

    // 切换不同片源时异步装载对应 3.5s 无缝循环 H.264 MP4；装载期间以同帧封面完成流畅上滑转场，杜绝黑帧闪烁
    LaunchedEffect(currentItem.rawVideoResId, surfaceReadyToken) {
        if (isRobolectric) return@LaunchedEffect
        val surface = activeSurface ?: return@LaunchedEffect
        val gen = ++loadGeneration
        playerPrepared = false
        clipVideoRendered = false
        expectingRenderedFrame = false
        runCatching {
            val mp = mediaPlayer ?: MediaPlayer().also { mediaPlayer = it }
            mp.reset()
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
                if (gen == loadGeneration && what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) {
                    clipVideoRendered = true
                    expectingRenderedFrame = false
                }
                false
            }
            mp.setOnPreparedListener { readyMp ->
                if (gen != loadGeneration) return@setOnPreparedListener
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
            .background(Color(0xFF050812))
            .border(1.dp, if (isBuffering) colors.fair.copy(alpha = 0.65f) else tierColor.copy(alpha = 0.45f), RoundedCornerShape(16.dp)),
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

        // 上滑切视频实时动效层：每次自动/手动滑屏时新片源封面自下而上滑入，首帧硬件出图后平滑淡出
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
                .background(Brush.verticalGradient(listOf(Color(0xD4040711), Color.Transparent))),
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(82.dp)
                .align(Alignment.BottomCenter)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6040711)))),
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
                    .background(Color(0xD8050A17))
                    .border(1.dp, tierColor.copy(alpha = 0.65f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 7.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AnebIcon(glyph = AnebGlyph.Video, tint = tierColor, size = 11.dp)
                Spacer(Modifier.width(4.dp))
                Text(
                    "${activeTier.label} · ${String.format(Locale.ROOT, "%.1fM", activeTier.bitrateMbps)}",
                    fontSize = 8.5.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = tierColor,
                )
            }
            Text(
                String.format(Locale.ROOT, "%02d/%02d", itemIdx + 1, playlist.size),
                fontSize = 8.5.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(0xCC050A17))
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
                buildString {
                    append("首帧 ")
                    append(snapshot?.firstFrameMs?.let { "${it.roundToInt()}ms" } ?: "—")
                    append(" · 卡顿 ${snapshot?.stallCount ?: 0}")
                },
                fontSize = 8.5.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
                color = if ((snapshot?.stallCount ?: 0) > 0) colors.poor else Color.White,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(Color(0xD0050A17))
                    .padding(horizontal = 7.dp, vertical = 3.dp),
            )
            if (running && nextAutoMs != null) {
                val soon = nextAutoMs <= 450L
                Text(
                    if (soon) "即将自动上滑…" else "自动上滑 ${String.format(Locale.ROOT, "%.1fs", nextAutoMs / 1000.0)}",
                    fontSize = 8.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = if (soon) Color(0xFF04131D) else colors.brand,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (soon) colors.brand else Color(0xD6050A17))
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
                    .background(Color(0xD8060B18))
                    .border(1.dp, colors.fair.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.2.dp,
                    color = colors.fair,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    if (state == VideoStreamingEngine.PlaybackState.COLD_START) {
                        if (swipeIndex > 0) "切播冷启动 · 拉取新视频首帧分片…" else "正在拉取真实网络分片起播首帧…"
                    } else {
                        "弱网缓冲耗尽 · 自动降档至 ${activeTier.shortLabel}"
                    },
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                )
            }
        } else if (!running && snapshot == null) {
            Row(
                modifier = Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xCC060B18))
                    .border(1.dp, colors.brand.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 13.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AnebIcon(glyph = AnebGlyph.Video, tint = colors.brand, size = 15.dp)
                Spacer(Modifier.width(7.dp))
                Text(
                    "${playlist.size} 路片源就绪 · ${autoSwipePreset.summaryLabel()}",
                    fontSize = 10.sp,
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
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.brand,
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(colors.brand.copy(alpha = 0.2f))
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                        )
                        Text(
                            currentItem.title,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        "${currentItem.creator} · ${currentItem.bitrateProfile}",
                        fontSize = 8.sp,
                        color = Color(0xCCDAE6FF),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 1.5.dp),
                    )
                }
                Text(
                    "缓冲 ${String.format(Locale.ROOT, "%.1fs", bufferSec)} / ${String.format(Locale.ROOT, "%.0fs", maxBufferSec)}",
                    fontSize = 8.5.sp,
                    fontFamily = FontFamily.Monospace,
                    color = if (bufferSec < 1.0 && running) colors.fair else colors.excellent,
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
                        .background(if (bufferSec < 1.0 && running) colors.fair else tierColor),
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

    AnebGradientCard(Modifier.fillMaxWidth(), radius = 15.dp) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("短视频流媒体专业指标", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = colors.ink)
                Text(
                    swipeSubHeader,
                    fontSize = 9.sp,
                    fontFamily = FontFamily.Monospace,
                    color = colors.muted,
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VideoStatChip("当前清晰度", activeTier.shortLabel, tierColor, Modifier.weight(1f))
                VideoStatChip("首帧起播", snapshot?.firstFrameMs?.let { "${it.roundToInt()} ms" } ?: "—", colors.brand, Modifier.weight(1f))
                VideoStatChip("切播均值", swipeDisplay, colors.brand2, Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                VideoStatChip(
                    "播中卡顿",
                    "${snapshot?.stallCount ?: 0} 次",
                    if ((snapshot?.stallCount ?: 0) > 0) colors.poor else colors.excellent,
                    Modifier.weight(1f),
                )
                VideoStatChip(
                    "累计卡顿",
                    "${snapshot?.totalStallMs ?: 0} ms",
                    if ((snapshot?.totalStallMs ?: 0L) > 0L) colors.fair else colors.muted,
                    Modifier.weight(1f),
                )
                VideoStatChip(
                    "平均吞吐",
                    snapshot?.avgMbps?.let { String.format(Locale.ROOT, "%.1f Mbps", it) } ?: "—",
                    colors.excellent,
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
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0x66090F20))
            .border(1.dp, colors.hairline, RoundedCornerShape(10.dp))
            .padding(horizontal = 8.dp, vertical = 7.dp),
    ) {
        Text(label, fontSize = 8.5.sp, color = colors.muted, maxLines = 1)
        Text(
            value,
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 3.dp),
        )
    }
}
