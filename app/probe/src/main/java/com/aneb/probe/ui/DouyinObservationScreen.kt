package com.aneb.probe.ui

import android.content.Context
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import com.aneb.probe.ui.components.AnebTopBar
import com.aneb.probe.ui.research.EngineeringCapturePlaybackSession
import com.aneb.probe.ui.theme.AnebTheme
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val DOUYIN_PACKAGE = "com.ss.android.ugc.aweme"
private fun timeLabel(us: Long) = String.format(Locale.ROOT, "%.3f ms", us / 1000.0)
private fun SwipeObservation.stateLabel() = when (outcome) {
    "observed" -> "人工标记 · 可复核"
    "unobservable" -> "端点不可确认 · NA"
    "not_run" -> "未执行"
    "launch_unconfirmed" -> "打开请求未确认 · NA"
    else -> "待复核"
}
private fun bearer(context: Context) = runCatching {
    val manager = context.getSystemService(ConnectivityManager::class.java)
    val cap = manager.getNetworkCapabilities(manager.activeNetwork)
    when {
        cap == null -> "未取得活动承载"
        cap.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN（底层未核验）"
        cap.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
        cap.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "移动数据"
        cap.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "以太网"
        else -> "其他承载"
    }
}.getOrDefault("承载未知")

@Composable
fun DouyinObservationScreen(onBack: () -> Unit, initialHistory: Boolean = false) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val store = remember(context) { DouyinObservationStore(File(context.filesDir, "douyin-swipe-v1")) }
    var history by rememberSaveable { mutableStateOf(initialHistory) }
    var id by rememberSaveable { mutableStateOf<String?>(null) }
    var generation by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    var current by remember(id, generation) { mutableStateOf<SwipeObservation?>(null) }
    var rows by remember(history, generation) { mutableStateOf<List<SwipeObservation>?>(null) }
    val scope = rememberCoroutineScope()
    fun back() {
        if (busy) return
        if (id != null) { id = null; history = true; notice = ""; generation++ }
        else if (history && !initialHistory) { history = false; notice = "" } else onBack()
    }
    BackHandler { back() }
    LaunchedEffect(id, generation, history) {
        try {
            val selected = id
            if (selected != null) current = withContext(Dispatchers.IO) { store.read(selected) }
            else if (history) {
                val (items, invalid) = withContext(Dispatchers.IO) {
                    val ids = store.listIds()
                    val good = ids.mapNotNull { runCatching { store.read(it) }.getOrNull() }
                    good to ids.size - good.size
                }
                rows = items
                if (invalid > 0) notice = "另有 ${invalid} 条记录不可读，原件保留。"
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { notice = "本地记录不可读；未更改原件。" }
    }
    fun update(job: () -> SwipeObservation) {
        if (busy) return
        busy = true; notice = ""
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) { job() }
                id = result.id; generation++
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { notice = e.message?.takeIf { it.length < 120 } ?: "本次操作未完成；请检查本机文件。" }
            finally { busy = false }
        }
    }
    val bg = AnebTheme.colors
    Column(Modifier.fillMaxSize().background(bg.background).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AnebTopBar(showBack = true, onBack = ::back)
        Text("短视频  /  真实 App 人工观察", color = bg.brand, style = MaterialTheme.typography.labelMedium)
        Text(if (history && id == null) "抖音观察历史" else "抖音 · 上滑切片", modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall)
        if (notice.isNotEmpty()) Text(notice, color = bg.muted)
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (id == null && history) {
            if (rows == null && notice.isEmpty()) Text("正在读取本机记录…", color = bg.muted)
            if (rows?.isEmpty() == true && notice.isEmpty()) {
                Text("还没有观察记录", style = MaterialTheme.typography.titleMedium)
                Text("开始一次观察后，可以在这里重开结果；未执行的尝试也会保留。", color = bg.muted)
            }
            rows.orEmpty().forEach { r ->
                OutlinedButton(onClick = { id = r.id; notice = "" }, modifier = Modifier.fillMaxWidth()) {
                    Text("${DateFormat.getDateTimeInstance().format(Date(r.createdMs))}  ·  ${r.stateLabel()}")
                }
            }
            TextButton(onClick = { history = false }) { Text("准备一次新观察") }
        } else if (id == null) {
            Text("一次上滑后，要等多久才能看见下一条正片开始播放？", style = MaterialTheme.typography.titleMedium)
            Text("只观察这次切换，不测带宽，也不给抖音整体打分。", color = bg.muted, style = MaterialTheme.typography.bodyMedium)
            HorizontalDivider()
            ObservationStep("1", "手动开始录屏", "手势起点必须看得见，例如录下触点。避开私人通知。")
            ObservationStep("2", "只上滑一次", "从正在播放的正片上滑。等下一条画面连续变化后，结束录屏。")
            ObservationStep("3", "回来标记三帧", "选取同一段原始 MP4，标记手势起点、下一条正片开始运动的首帧，以及确认连续播放的后续帧。看不清就记 NA。")
            Text("ANEB 不会替你录屏或滑动，录屏只保存在本机。", color = bg.muted, style = MaterialTheme.typography.bodySmall)
            Button(modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = !busy, onClick = {
                if (!busy) {
                    busy = true; notice = ""
                    scope.launch {
                        try {
                            val network = bearer(context)
                            @Suppress("DEPRECATION")
                            val version = runCatching { context.packageManager.getPackageInfo(DOUYIN_PACKAGE, 0).versionName }.getOrNull() ?: "未知"
                            // Persist before crossing the process boundary. Opening history never dispatches intents.
                            val draft = withContext(Dispatchers.IO) { store.prepare(network, version) }
                            id = draft.id
                            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                                val accepted = RealAppCompanionRegistry.launch(context, DOUYIN_PACKAGE)
                                withContext(NonCancellable + Dispatchers.IO) { store.launchReturned(draft.id, accepted) }
                            }
                            generation++
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { notice = "无法完整记录打开请求；请查看观察历史，不会自动重试。" }
                        finally { busy = false }
                    }
                }
            }) { Text("打开抖音，开始一次观察") }
            TextButton(enabled = !busy, onClick = { history = true; generation++ }) { Text("查看抖音观察历史") }
        } else current?.let { r ->
            key(r.id, r.mediaSha256, r.outcome) {
                Text(r.stateLabel(), color = bg.brand, style = MaterialTheme.typography.titleMedium)
                if (r.outcome == "not_run") Text("抖音未打开，没有可核验的上滑或播放画面。")
                else if (r.explanation.isNotEmpty()) Text(r.explanation)
                SwipeEvidence(r, store, busy, ::update)
                HorizontalDivider()
                Text("打开请求时的环境", modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
                Text("网络：${r.networkAtLaunch}  ·  抖音版本：${r.appVersion}", color = bg.muted)
                Text("承载名称不是带宽测量；未持续观测跨 App 网络是否切换。", color = bg.muted, style = MaterialTheme.typography.bodySmall)
            }
        }
        Spacer(Modifier.height(30.dp))
    }
}

@Composable
private fun ObservationStep(number: String, title: String, detail: String) {
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}.padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(number, color = AnebTheme.colors.brand, style = MaterialTheme.typography.titleMedium)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(detail, color = AnebTheme.colors.muted, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun SwipeEvidence(r: SwipeObservation, store: DouyinObservationStore, busy: Boolean,
                          update: (() -> SwipeObservation) -> Unit) {
    val context = LocalContext.current
    var selected by remember { mutableStateOf<Uri?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { selected = it }
    var error by remember { mutableStateOf("") }
    var file by remember { mutableStateOf<File?>(null) }
    var times by remember { mutableStateOf(emptyList<Long>()) }
    if (r.mediaSha256 != null) {
        LaunchedEffect(r.id, r.mediaSha256) {
            try {
                val opened = withContext(Dispatchers.IO) { val f = store.verifiedClip(r); f to DouyinClipFrames.timeline(f) }
                times = opened.second; file = opened.first
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = "原片缺失、损坏或索引不可复核；本页不显示有效耗时。" }
        }
        Text("原片 SHA-256：${r.mediaSha256}", style = MaterialTheme.typography.bodySmall)
    }
    val checked = file
    if (error.isNotBlank()) Text(error)
    val value = r.waitUs?.takeIf { checked != null && listOfNotNull(r.swipeUs, r.pictureUs, r.motionUs).all { mark -> mark in times } }
    Text("上滑至可辨播放：${value?.let(::timeLabel) ?: "NA"}", style = MaterialTheme.typography.titleLarge)
    if (r.outcome == "observed") Text("人工判读，精度受录屏帧间隔和选帧影响；仅针对本次，不推断网络因果。")
    if (r.outcome == "draft" && r.mediaSha256 == null) {
        OutlinedButton(enabled = !busy, onClick = { picker.launch(arrayOf("video/mp4")) }) { Text("选择本次原始录屏") }
    }
    if (selected != null) AlertDialog(onDismissRequest = { selected = null }, title = { Text("保存原片到本机？") },
        text = { Text("确认这是本次同一段抖音上滑的未剪辑原始 MP4。将复制到 ANEB 私有目录（最多 64 MiB），可离线复核，不上传。") },
        confirmButton = { TextButton(onClick = {
            val ref = selected; selected = null
            if (ref != null) update { requireNotNull(context.contentResolver.openInputStream(ref)).use {
                store.attach(r.id, it) { clip -> DouyinClipFrames.timeline(clip) }
            } }
        }) { Text("确认本次原片") } }, dismissButton = { TextButton(onClick = { selected = null }) { Text("取消") } })
    if (checked != null && times.isNotEmpty()) SwipeFrames(r, checked, times, busy) { a, b, c ->
        update { store.finish(r.id, requireNotNull(r.mediaSha256), times, a, b, c) }
    }
    if (r.outcome == "draft") {
        var reason by rememberSaveable { mutableStateOf("") }
        OutlinedTextField(value = reason, onValueChange = { reason = it.take(160) },
            label = { Text("不可确认的原因（如触点不可见或出现广告）") }, modifier = Modifier.fillMaxWidth())
        TextButton(enabled = !busy && reason.isNotBlank(), onClick = { update { store.unavailable(r.id, reason) } }) { Text("保留本次 · 记为 NA") }
    }
}

@Composable
private fun SwipeFrames(r: SwipeObservation, file: File, times: List<Long>, busy: Boolean,
                        save: (Long, Long, Long) -> Unit) {
    var index by rememberSaveable { mutableIntStateOf(0) }
    var slider by remember(index) { mutableFloatStateOf(index.toFloat()) }
    var decoded by remember(file, index) { mutableStateOf<Bitmap?>(null) }
    var decodeError by remember(file, index) { mutableStateOf(false) }
    LaunchedEffect(file, index) {
        try { decoded = withContext(Dispatchers.IO) { DouyinClipFrames.frame(file, index) } }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { decodeError = true }
    }
    var a by rememberSaveable { mutableStateOf(r.swipeUs) }
    var b by rememberSaveable { mutableStateOf(r.pictureUs) }
    var c by rememberSaveable { mutableStateOf(r.motionUs) }
    var playback by remember { mutableStateOf(false) }
    OutlinedButton(onClick = { playback = !playback }) { Text(if (playback) "关闭连续回放" else "连续回放原片") }
    if (playback) {
        val life = LocalLifecycleOwner.current.lifecycle
        var session by remember { mutableStateOf<EngineeringCapturePlaybackSession?>(null) }
        var status by remember { mutableStateOf("") }
        DisposableEffect(file, life) { onDispose { session?.close() } }
        AndroidView(factory = { ctx -> VideoView(ctx).also { session = EngineeringCapturePlaybackSession(it, file, life) { s -> status = s } } },
            modifier = Modifier.fillMaxWidth().height(270.dp))
        Text(status, style = MaterialTheme.typography.bodySmall)
    }
    Text("逐帧复核", style = MaterialTheme.typography.titleMedium)
    Text("起点是触点第一次向上移动，不是刚按下。终点是下一条正片开始可辨运动的首帧，不是页面滑动、广告或静止封面。用连续回放确认后续帧属于同一段运动；不能确认就记为 NA。")
    val bitmap = decoded
    if (bitmap != null) Image(bitmap.asImageBitmap(), "原始录屏第 ${index + 1} 帧", Modifier.fillMaxWidth().height(280.dp))
    else Text(if (decodeError) "此帧解码失败，不能标记。" else "正在读取原片画面…")
    Text("帧 ${index + 1} / ${times.size} · 视频时间戳 ${timeLabel(times[index])}")
    Slider(value = slider, onValueChange = { slider = it }, onValueChangeFinished = { index = slider.roundToInt() },
        valueRange = 0f..times.lastIndex.toFloat())
    Row { TextButton(enabled = index > 0, onClick = { index-- }) { Text("上一帧") }
        TextButton(enabled = index < times.lastIndex, onClick = { index++ }) { Text("下一帧") } }
    listOf("上滑起点" to a, "正片首动" to b, "后续动作确认" to c).forEachIndexed { i, (name, mark) ->
        Row {
            if (r.outcome == "draft") TextButton(enabled = bitmap != null && !busy, onClick = {
                when (i) { 0 -> a = times[index]; 1 -> b = times[index]; else -> c = times[index] }
            }) { Text("标记$name") }
            else Text(name)
            mark?.let { m -> TextButton(onClick = { times.indexOf(m).takeIf { it >= 0 }?.let { index = it } }) { Text(timeLabel(m)) } }
        }
    }
    if (r.outcome == "draft") Button(enabled = !busy && a != null && b != null && c != null &&
        a!! < b!! && b!! < c!!, onClick = { save(a!!, b!!, c!!) }) { Text("确认三处画面 · 保存到历史") }
}
