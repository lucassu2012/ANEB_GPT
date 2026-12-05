package com.aneb.probe.ott

import com.aneb.probe.net.AndroidMonotonicNanosClock
import com.aneb.probe.net.EngineeringCleartextPolicy
import com.aneb.probe.net.MonotonicNanosClock
import com.aneb.probe.net.TimingEventListener
import com.aneb.probe.net.TimingRecord
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLHandshakeException
import kotlin.math.abs
import kotlin.math.ceil

/**
 * L1 OTT 服务边缘主动探测（无 key、无 cookie、无 body，UA=`ANEB-Probe/0.3 (edge-latency)`）。
 *
 * 对每个 [EdgeHost] 执行：
 * 1. **5 次冷连接采样**：每次请求前清空连接池并携带 `Connection: close`，读取
 *    - 首次冷连接的 DNS 解析耗时（后续受 OS 缓存影响仅统计第 1 次，标注为「首次解析」）；
 *    - TCP 建连耗时；
 *    - TLS 握手耗时；
 *    - 冷连接首字节时延（TTFB）；
 * 2. **5 次 keep-alive 热连接采样**：复用连接池读取热连接 TTFB（作为 `warmRtt`）。
 *
 * 超时固定 4s，任何 HTTP 状态码均视作连接可达；除 [CancellationException] 外绝不抛出。
 */
internal class OttEdgeProbe internal constructor(
    private val clock: MonotonicNanosClock = AndroidMonotonicNanosClock,
    private val coldClientFactory: () -> Pair<OkHttpClient, TimingEventListener.Factory> = {
        val tf = TimingEventListener.Factory()
        val client = OkHttpClient.Builder()
            .retryOnConnectionFailure(false)
            .connectionPool(ConnectionPool(0, 1, TimeUnit.MILLISECONDS))
            .connectTimeout(TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .writeTimeout(TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .eventListenerFactory(tf)
            .addInterceptor(EngineeringCleartextPolicy.interceptor(prototypePrivate = false))
            .build()
        client to tf
    },
    private val warmClientFactory: () -> Pair<OkHttpClient, TimingEventListener.Factory> = {
        val tf = TimingEventListener.Factory()
        val client = OkHttpClient.Builder()
            .retryOnConnectionFailure(false)
            .connectionPool(ConnectionPool(4, 15, TimeUnit.SECONDS))
            .connectTimeout(TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .readTimeout(TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .writeTimeout(TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .eventListenerFactory(tf)
            .addInterceptor(EngineeringCleartextPolicy.interceptor(prototypePrivate = false))
            .build()
        client to tf
    },
    private val urlForHost: (EdgeHost) -> String = { host ->
        if (host.port == 443) "https://${host.host}/" else "https://${host.host}:${host.port}/"
    },
) {
    constructor() : this(clock = AndroidMonotonicNanosClock)

    suspend fun probeAll(
        hosts: List<EdgeHost>,
        coldCount: Int = COLD_SAMPLES,
        warmCount: Int = WARM_SAMPLES,
        onHostDone: (suspend (EdgeHostResult) -> Unit)? = null,
    ): EdgeProbeSummary = withContext(Dispatchers.IO) {
        val callbackMutex = Mutex()
        val results = coroutineScope {
            hosts.map { h ->
                async {
                    val r = probeHost(h, coldCount, warmCount)
                    if (onHostDone != null) {
                        callbackMutex.withLock { onHostDone.invoke(r) }
                    }
                    r
                }
            }.awaitAll()
        }
        summarize(results)
    }

    suspend fun probeHost(
        host: EdgeHost,
        coldCount: Int = COLD_SAMPLES,
        warmCount: Int = WARM_SAMPLES,
    ): EdgeHostResult = withContext(Dispatchers.IO) {
        val targetUrl = urlForHost(host)
        var firstDnsMs: Double? = null
        val tcpList = ArrayList<Double>(coldCount)
        val tlsList = ArrayList<Double>(coldCount)
        val coldTtfbList = ArrayList<Double>(coldCount)
        val warmTtfbList = ArrayList<Double>(warmCount)
        var lastCode: Int? = null
        var firstFailureStatus: EdgeHostStatus? = null
        var failureNote: String? = null

        val (coldClient, coldTf) = coldClientFactory()
        try {
            for (idx in 0 until coldCount.coerceAtLeast(1)) {
                coldClient.connectionPool.evictAll()
                val req = Request.Builder()
                    .url(targetUrl)
                    .head()
                    .header("User-Agent", USER_AGENT)
                    .header("Connection", "close")
                    .build()
                val sample = executeTimedCall(coldClient, coldTf, req)
                if (sample.status == EdgeHostStatus.OK) {
                    lastCode = sample.httpCode
                    if (idx == 0 && firstDnsMs == null) firstDnsMs = sample.dnsMs
                    sample.tcpMs?.let { tcpList += it }
                    sample.tlsMs?.let { tlsList += it }
                    sample.ttfbMs?.let { coldTtfbList += it }
                } else {
                    if (firstFailureStatus == null) {
                        firstFailureStatus = sample.status
                        failureNote = sample.note
                    }
                    if (idx == 0 && firstDnsMs == null) firstDnsMs = sample.dnsMs
                    if (idx == 0 && (
                            sample.status == EdgeHostStatus.DNS_FAIL ||
                                sample.status == EdgeHostStatus.TIMEOUT ||
                                sample.status == EdgeHostStatus.RST
                            )
                    ) {
                        break
                    }
                }
            }
        } finally {
            runCatching { coldClient.connectionPool.evictAll() }
        }

        // 仅当冷连接至少有 1 次成功且需要热采样时再做 keep-alive 热采样；多发 1 次首包预热并丢弃，避免建连污染热 RTT
        val (warmClient, warmTf) = warmClientFactory()
        try {
            if (warmCount > 0 && (coldTtfbList.isNotEmpty() || firstFailureStatus == null)) {
                val totalWarm = warmCount + 1
                for (idx in 0 until totalWarm) {
                    val req = Request.Builder()
                        .url(targetUrl)
                        .head()
                        .header("User-Agent", USER_AGENT)
                        .build()
                    val sample = executeTimedCall(warmClient, warmTf, req)
                    if (sample.status == EdgeHostStatus.OK) {
                        lastCode = sample.httpCode
                        if (idx > 0) {
                            sample.ttfbMs?.let { warmTtfbList += it }
                        }
                    } else if (firstFailureStatus == null && coldTtfbList.isEmpty()) {
                        firstFailureStatus = sample.status
                        failureNote = sample.note
                    }
                }
            }
        } finally {
            runCatching { warmClient.connectionPool.evictAll() }
        }

        val overallStatus = when {
            coldTtfbList.isNotEmpty() || warmTtfbList.isNotEmpty() -> EdgeHostStatus.OK
            firstFailureStatus != null -> firstFailureStatus
            else -> EdgeHostStatus.UNPROBED
        }
        EdgeHostResult(
            host = host.host,
            role = host.role,
            isSharedParentEdge = host.isSharedParentEdge,
            status = overallStatus,
            httpCode = if (overallStatus == EdgeHostStatus.OK) lastCode else null,
            firstDnsMs = firstDnsMs,
            tcpMsP50 = percentile(tcpList, 0.50),
            tlsMsP50 = percentile(tlsList, 0.50),
            coldTtfbP50Ms = percentile(coldTtfbList, 0.50),
            coldTtfbP95Ms = percentile(coldTtfbList, 0.95),
            warmRttP50Ms = percentile(warmTtfbList, 0.50),
            warmRttP95Ms = percentile(warmTtfbList, 0.95),
            coldSamplesOk = coldTtfbList.size,
            warmSamplesOk = warmTtfbList.size,
            note = if (overallStatus == EdgeHostStatus.OK) null else failureNote,
        )
    }

    private data class SingleSample(
        val status: EdgeHostStatus,
        val httpCode: Int?,
        val dnsMs: Double?,
        val tcpMs: Double?,
        val tlsMs: Double?,
        val ttfbMs: Double?,
        val note: String?,
    )

    private fun executeTimedCall(
        client: OkHttpClient,
        tf: TimingEventListener.Factory,
        request: Request,
    ): SingleSample {
        val call = client.newCall(request)
        val fallbackStartNs = clock.now()
        return try {
            call.execute().use { resp ->
                val ttfbFallbackMs = (clock.now() - fallbackStartNs) / 1_000_000.0
                resp.body?.close()
                val rec = tf.recordFor(call)
                SingleSample(
                    status = EdgeHostStatus.OK,
                    httpCode = resp.code,
                    dnsMs = dnsMs(rec),
                    tcpMs = tcpMs(rec),
                    tlsMs = tlsMs(rec),
                    ttfbMs = ttfbMs(rec) ?: ttfbFallbackMs.takeIf { it >= 0.0 },
                    note = null,
                )
            }
        } catch (e: CancellationException) {
            tf.recordFor(call)
            throw e
        } catch (e: Exception) {
            val rec = tf.recordFor(call)
            val status = classify(e)
            val note = "${status.name}:${e.javaClass.simpleName}"
            SingleSample(
                status = status,
                httpCode = null,
                dnsMs = dnsMs(rec),
                tcpMs = tcpMs(rec),
                tlsMs = tlsMs(rec),
                ttfbMs = null,
                note = note,
            )
        }
    }

    companion object {
        const val USER_AGENT = "ANEB-Probe/0.3 (edge-latency)"
        const val TIMEOUT_MS = 4_000L
        const val COLD_SAMPLES = 5
        const val WARM_SAMPLES = 5

        internal fun classify(e: Throwable): EdgeHostStatus = when {
            e is SSLHandshakeException -> EdgeHostStatus.RST
            e is UnknownHostException -> EdgeHostStatus.DNS_FAIL
            e is SocketTimeoutException -> EdgeHostStatus.TIMEOUT
            e is IOException -> {
                val msg = e.message ?: ""
                when {
                    msg.contains("reset", ignoreCase = true) -> EdgeHostStatus.RST
                    msg.contains("timeout", ignoreCase = true) ||
                        msg.contains("timed out", ignoreCase = true) -> EdgeHostStatus.TIMEOUT
                    else -> EdgeHostStatus.ERROR
                }
            }
            else -> EdgeHostStatus.ERROR
        }

        internal fun dnsMs(rec: TimingRecord?): Double? {
            val s = rec?.dnsStartNs ?: return null
            val e = rec.dnsEndNs ?: return null
            return ((e - s) / 1_000_000.0).takeIf { it >= 0.0 && it.isFinite() }
        }

        /**
         * 纯 TCP 建连耗时：若经历 TLS，为 `secureConnectStart - connectStart`；
         * 明文测试夹具（无 TLS）退化为 `connectEnd - connectStart`。
         */
        internal fun tcpMs(rec: TimingRecord?): Double? {
            val s = rec?.connectStartNs ?: return null
            val e = rec.secureConnectStartNs ?: rec.connectEndNs ?: return null
            return ((e - s) / 1_000_000.0).takeIf { it >= 0.0 && it.isFinite() }
        }

        internal fun tlsMs(rec: TimingRecord?): Double? {
            val s = rec?.secureConnectStartNs ?: return null
            val e = rec.secureConnectEndNs ?: return null
            return ((e - s) / 1_000_000.0).takeIf { it >= 0.0 && it.isFinite() }
        }

        internal fun ttfbMs(rec: TimingRecord?): Double? {
            if (rec == null) return null
            val s = rec.requestHeadersEndNs ?: rec.callStartNs ?: return null
            val e = rec.responseHeadersStartNs ?: return null
            return ((e - s) / 1_000_000.0).takeIf { it >= 0.0 && it.isFinite() }
        }

        internal fun summarize(hosts: List<EdgeHostResult>): EdgeProbeSummary {
            val reachable = hosts.filter { it.status == EdgeHostStatus.OK }
            val warmMedians = reachable.mapNotNull { it.warmRttP50Ms }
            val warmJitter = if (warmMedians.size >= 2) {
                percentile(warmMedians.zipWithNext { a, b -> abs(b - a) }, 0.50)
            } else {
                // 若仅单台主机，用 p95 与 p50 差值作为热抖动近似
                reachable.mapNotNull { r ->
                    val p50 = r.warmRttP50Ms ?: return@mapNotNull null
                    val p95 = r.warmRttP95Ms ?: return@mapNotNull null
                    (p95 - p50).coerceAtLeast(0.0)
                }.let { percentile(it, 0.50) }
            }
            return EdgeProbeSummary(
                hosts = hosts,
                reachableCount = reachable.size,
                totalCount = hosts.size,
                firstDnsMs = hosts.mapNotNull { it.firstDnsMs }.firstOrNull(),
                tcpMsP50 = percentile(reachable.mapNotNull { it.tcpMsP50 }, 0.50),
                tlsMsP50 = percentile(reachable.mapNotNull { it.tlsMsP50 }, 0.50),
                coldTtfbP50Ms = percentile(reachable.mapNotNull { it.coldTtfbP50Ms }, 0.50),
                warmRttP50Ms = percentile(reachable.mapNotNull { it.warmRttP50Ms }, 0.50),
                warmRttP95Ms = percentile(reachable.mapNotNull { it.warmRttP95Ms }, 0.95),
                warmJitterMs = warmJitter,
                sharedParentEdge = hosts.any { it.isSharedParentEdge },
            )
        }

        internal fun percentile(xs: List<Double>, p: Double): Double? {
            val clean = xs.filter { it.isFinite() }.sorted()
            if (clean.isEmpty()) return null
            if (clean.size == 1) return clean[0]
            val idx = (ceil(p * clean.size).toInt() - 1).coerceIn(0, clean.lastIndex)
            return clean[idx]
        }
    }
}
