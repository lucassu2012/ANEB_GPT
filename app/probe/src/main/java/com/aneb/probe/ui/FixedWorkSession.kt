package com.aneb.probe.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.net.ConnectivityManager
import android.net.http.SslError
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.webkit.*
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import aneb.livepanel.AndroidDeviceRate
import aneb.livepanel.DeviceRate
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.math.hypot

internal enum class WorkStage { Preparing, Cover, Sampling, Stopped }
private data class OfficialEmbed(val src: String, val dimensions: String?)

/** Foreground only. No screenshots, cross-origin inspection, app launch, JS bridge, service or persisted rate. */
internal class FixedWorkSession(context: Context, resumeStopped: Boolean) {
    var stage by mutableStateOf(if (resumeStopped) WorkStage.Stopped else WorkStage.Preparing)
        private set
    var message by mutableStateOf(if (resumeStopped) "已停止，不会自动续播。" else "正在准备官方播放器…")
        private set
    var rates by mutableStateOf<DeviceRate.Result?>(null)
        private set
    var remaining by mutableStateOf(30)
        private set
    var source by mutableStateOf<String?>(null)
        private set
    var sourceDimensions by mutableStateOf<String?>(null)
        private set
    private val queue = DouyinPageCadence(FixedWorkContract.works.size)
    var work by mutableStateOf(FixedWorkContract.works.first())
        private set
    var interval by mutableStateOf(5)
        private set
    var flips by mutableStateOf(0)
        private set
    var pageReady by mutableStateOf(false)
        private set
    private val byteMeter = DouyinPlaybackByteMeter()
    var totals by mutableStateOf(DouyinPlaybackTotals())
        private set
    var gatewayReading by mutableStateOf(GatewayEchoReading())
        private set
    private val gatewayProbe = DouyinGatewayProbe(context.applicationContext) { gatewayReading = it }
    private val cm = context.applicationContext.getSystemService(ConnectivityManager::class.java)
    private val meter = AndroidDeviceRate(cm)
    private val window = FixedWorkWindow()
    private val main = Handler(Looper.getMainLooper())
    private var prepared = false
    private val calls = mutableMapOf<String, Call>()
    private val resolved = mutableMapOf<String, OfficialEmbed?>()
    private var web: WebView? = null

    private companion object {
        val client = OkHttpClient.Builder().callTimeout(9,TimeUnit.SECONDS)
            .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).build()
    }

    fun prepare() {
        if (stage != WorkStage.Preparing || prepared || window.closed) return
        prepared = true
        fetch(work)
    }

    private fun fetch(item: DouyinWork) {
        if (item.id in calls || item.id in resolved || window.closed) return
        val request = Request.Builder().url(FixedWorkContract.metadata(item)).get().build()
        client.newCall(request).also {
            calls[item.id] = it
            it.enqueue(object: Callback {
                override fun onFailure(call: Call, e: IOException) = report(null)
                override fun onResponse(call: Call, response: Response) {
                    val found = try { response.use { res ->
                        if (res.code != 200) return@use null
                        val data = res.peekBody(65_537).bytes()
                        if (data.size > 65_536) return@use null
                        val json = JSONObject(String(data,Charsets.UTF_8))
                        if (json.getInt("err_no") != 0) return@use null
                        val media = json.getJSONObject("data")
                        val url = FixedWorkContract.approvedSource(item,media.getString("iframe_code")) ?: return@use null
                        val w = media.optInt("video_width")
                        val h = media.optInt("video_height")
                        OfficialEmbed(url, if (w in 1..32768 && h in 1..32768) "$w × $h" else null)
                    } } catch (_: IOException) { null } catch (_: org.json.JSONException) { null }
                    report(found)
                }
                private fun report(found: OfficialEmbed?) {
                    main.post {
                        if (window.closed) return@post
                        calls.remove(item.id)
                        resolved[item.id] = found
                        if (item == work) showResolved()
                    }
                }
            })
        }
    }

    private fun showResolved() {
        if (!resolved.containsKey(work.id)) { fetch(work); return }
        sourceDimensions = resolved[work.id]?.dimensions
        source = resolved[work.id]?.src
        if (source == null) stop("无法核验当前作品的官方入口，测试已停止。")
    }

    fun selectInterval(seconds: Int) {
        if (window.closed) return
        if (seconds == interval) return
        queue.select(seconds, SystemClock.elapsedRealtime()); interval = queue.seconds
        armFlip()
    }

    private val onFlip = Runnable { nextPage(manual = false) }
    private fun armFlip() {
        main.removeCallbacks(onFlip)
        if (stage == WorkStage.Sampling && pageReady && interval > 0 && !window.closed)
            main.postDelayed(onFlip, interval * 1000L)
    }

    fun nextPage(manual: Boolean = true) {
        val now = SystemClock.elapsedRealtime()
        if (window.closed || stage != WorkStage.Sampling || window.remaining(now) == 0L || !queue.advance(now, manual)) return
        main.removeCallbacks(onFlip)
        pageReady = false; source = null; sourceDimensions=null; releaseWeb(false)
        work = FixedWorkContract.works[queue.index]
        message = "正在切换官方作品…"
        showResolved()
    }

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    fun attach(context: Context, url: String): WebView {
        val shell = FixedWorkContract.shell(work,url)
        val view = object : WebView(context) {
            private var down = 0L
            private var x = 0f
            private var y = 0f
            private var candidate = false
            private val slop = ViewConfiguration.get(context).scaledTouchSlop
            override fun dispatchTouchEvent(e: MotionEvent): Boolean {
                val action = e.actionMasked
                val clean = stage == WorkStage.Cover && isShown && hasWindowFocus() && urlIsOwned(this) &&
                    e.isFromSource(InputDevice.SOURCE_TOUCHSCREEN) && e.pointerCount == 1 &&
                    e.flags and (MotionEvent.FLAG_WINDOW_IS_OBSCURED or MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED) == 0
                if (action == MotionEvent.ACTION_DOWN) { candidate = clean; down = e.eventTime; x=e.x; y=e.y }
                if (!clean || action == MotionEvent.ACTION_CANCEL || hypot(e.x-x, e.y-y) > slop) candidate=false
                val tap = action == MotionEvent.ACTION_UP && candidate && e.eventTime-down <= ViewConfiguration.getLongPressTimeout() &&
                    e.x >= 0 && e.x < width && e.y >= 0 && e.y < height
                val handled = super.dispatchTouchEvent(e)
                if (action == MotionEvent.ACTION_UP) { candidate=false; if (tap && handled) beginWindow() }
                return handled
            }
        }
        web = view
        view.setBackgroundColor(Color.BLACK)
        view.filterTouchesWhenObscured = true
        view.settings.apply {
            javaScriptEnabled=true; domStorageEnabled=true; mediaPlaybackRequiresUserGesture=true
            allowFileAccess=false; allowContentAccess=false; mixedContentMode=WebSettings.MIXED_CONTENT_NEVER_ALLOW
            setGeolocationEnabled(false); javaScriptCanOpenWindowsAutomatically=false
            setSupportMultipleWindows(false)
        }
        view.webChromeClient=object : WebChromeClient(){ override fun onPermissionRequest(request: PermissionRequest){ request.deny() } }
        view.webViewClient=object : WebViewClient(){
            private fun failCurrentFrame(v: WebView, req: WebResourceRequest) {
                if (req.url.toString() != url || v !== web) return
                main.post { if (v === web && !window.closed) stop("当前作品的官方播放器入口加载失败，已停止。") }
            }
            override fun onReceivedError(v: WebView, req: WebResourceRequest, error: WebResourceError) {
                failCurrentFrame(v,req)
            }
            override fun onReceivedHttpError(v: WebView, req: WebResourceRequest, res: WebResourceResponse) {
                if (res.statusCode >= 400) failCurrentFrame(v,req)
            }
            override fun shouldInterceptRequest(v: WebView, req: WebResourceRequest): WebResourceResponse? {
                val uri = req.url
                if (uri.toString() == FixedWorkContract.OWNER && req.method == "GET" && req.isForMainFrame)
                    return WebResourceResponse("text/html","UTF-8",ByteArrayInputStream(shell))
                if (uri.host == "appassets.androidplatform.net" || uri.scheme != "https")
                    return WebResourceResponse("text/plain","UTF-8",403,"Forbidden",null,ByteArrayInputStream(ByteArray(0)))
                return null
            }
            override fun shouldOverrideUrlLoading(v: WebView, req: WebResourceRequest): Boolean =
                req.isForMainFrame || req.hasGesture() || req.url.scheme != "https"
            override fun onPageFinished(v: WebView, loaded: String){
                if (!urlIsOwned(v) || loaded != FixedWorkContract.OWNER || pageReady || window.closed) return
                v.postVisualStateCallback(1, object : WebView.VisualStateCallback(){
                    override fun onComplete(id: Long) {
                        if (urlIsOwned(v) && !window.closed && !pageReady) {
                            pageReady = true
                            if (stage == WorkStage.Preparing) {
                                stage=WorkStage.Cover; message="轻点作品上的播放键，开始 30 秒测量。"
                            } else if (stage == WorkStage.Sampling) {
                                flips = queue.changes
                                if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
                                    v.translationY = v.height * .32f
                                    v.animate().translationY(0f).setDuration(200L).start()
                                }
                                queue.mounted(SystemClock.elapsedRealtime())
                                armFlip()
                                message = "已切换作品页；若显示封面，请点官方播放键。"
                            }
                        }
                    }
                })
            }
            override fun onReceivedSslError(v: WebView, handler: SslErrorHandler, error: SslError) { handler.cancel() }
            override fun onRenderProcessGone(v: WebView, detail: RenderProcessGoneDetail): Boolean {
                if (v === web) stop("播放器已退出，测量已停止。",rendererGone=true)
                return true
            }
        }
        view.loadUrl(FixedWorkContract.OWNER)
        main.postDelayed({ if (view === web && !pageReady && !window.closed) stop("当前作品页加载超时，测试已停止。") },15_000)
        return view
    }

    private fun urlIsOwned(v: WebView) = v === web && v.url == FixedWorkContract.OWNER
    private fun beginWindow() {
        if (stage != WorkStage.Cover || !window.onPlayerTouch(SystemClock.elapsedRealtime())) return
        stage=WorkStage.Sampling; message="采样中 · 显示本机全部网络流量。"
        queue.mounted(SystemClock.elapsedRealtime()); totals = byteMeter.begin()
        meter.start(); gatewayProbe.start(); tick.run(); armFlip()
        // Validate only the next works' tiny official embed descriptors. Never pre-play media.
        FixedWorkContract.works.filter { it != work }.forEach(::fetch)
    }
    private val tick = object : Runnable {
        override fun run() {
            if (window.closed || stage != WorkStage.Sampling) return
            val left = window.remaining(SystemClock.elapsedRealtime())
            if (left == 0L) { stop("30 秒已结束，播放器与采样均已停止。"); return }
            remaining = ((left+999)/1000).toInt()
            rates = meter.sample()
            totals = byteMeter.sample()
            main.postDelayed(this,minOf(left,DeviceRate.POLL_MS))
        }
    }
    private fun releaseWeb(rendererGone: Boolean) {
        web?.let { v ->
            web=null
            if (!rendererGone) v.animate().cancel()
            if (!rendererGone) { v.stopLoading(); v.onPause() }
            (v.parent as? ViewGroup)?.removeView(v); v.destroy()
        }
    }
    fun stop(reason: String, rendererGone: Boolean = false) {
        if (window.closed) return
        if (stage == WorkStage.Sampling) totals = byteMeter.finish()
        window.close(); main.removeCallbacksAndMessages(null); calls.values.forEach { it.cancel() }; calls.clear(); meter.reset()
        gatewayProbe.stop(); releaseWeb(rendererGone); pageReady=false
        source=null; rates=null; message=reason; stage=WorkStage.Stopped
    }
}
