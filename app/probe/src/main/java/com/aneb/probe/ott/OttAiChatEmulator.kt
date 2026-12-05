package com.aneb.probe.ott

import com.aneb.probe.net.AndroidMonotonicNanosClock
import com.aneb.probe.net.AnebClient
import com.aneb.probe.net.MonotonicNanosClock
import com.aneb.probe.net.ReachabilityProbe
import com.aneb.probe.net.SseStreamResult
import com.aneb.probe.net.TokenEvent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.ceil

/**
 * L2 AI 文本问答流量形态回放器（DeepSeek / 豆包文本形态）。
 *
 * 每轮向当前 ANEB 节点执行：
 * 1. `POST /api/v1/upload?run=...` 发送用户提问报文尺寸；
 * 2. `GET /api/v1/stream?tokens=N&rate_tps=R&seed=...&run=...` 读取逐 token SSE 流：
 *    - TTFT 优先取 `prelude.arrivalNanos -> events.first().arrivalNanos`，缺失 `prelude` 时回退 `requestStartNanos`；
 *    - ITL 严格过滤 `sameReadBatch == true` 的同缓冲合并事件（R-04 口径）；
 *    - 统计 ITL > 500 ms 停顿次数与实际 token/s 达成率。
 */
internal class OttAiChatEmulator internal constructor(
    private val client: AnebClient = AnebClient(),
    private val clock: MonotonicNanosClock = AndroidMonotonicNanosClock,
) {
    data class RoundOutcome(
        val uploadMs: Double?,
        val uploadMbps: Double?,
        val requestStartNanos: Long,
        val stream: SseStreamResult?,
        val error: String?,
    )

    data class LiveProgress(
        val roundIndex: Int,
        val roundsPlanned: Int,
        val phaseLabel: String,
        val recentLiveItlMs: List<Double>,
        val partialMetrics: AiChatMetrics? = null,
        val finalMetrics: AiChatMetrics? = null,
    )

    fun run(
        serverBase: String,
        runId: String,
        spec: OttScenarioCatalog.SimulationSpec.AiChat,
    ): Flow<LiveProgress> = channelFlow {
        val raw = serverBase.trim().trimEnd('/')
        val base = ReachabilityProbe.deriveE01Pair(raw)?.second ?: raw

        val outcomes = ArrayList<RoundOutcome>(spec.rounds)
        val waveLock = Any()
        val liveItlWave = ArrayDeque<Double>(48)

        for (roundIdx in 0 until spec.rounds) {
            val partialSnapshot = if (outcomes.isEmpty()) null else aggregateOutcomes(spec, outcomes.toList())
            send(
                LiveProgress(
                    roundIndex = roundIdx,
                    roundsPlanned = spec.rounds,
                    phaseLabel = "第 ${roundIdx + 1}/${spec.rounds} 轮：上行发送提问 (${spec.promptBytesPerRound / 1024} KB)",
                    recentLiveItlMs = synchronized(waveLock) { liveItlWave.toList() },
                    partialMetrics = partialSnapshot,
                ),
            )

            val upRes = try {
                client.uploadThroughput(
                    url = "$base/api/v1/upload?run=${runId}_r$roundIdx",
                    totalBytes = spec.promptBytesPerRound,
                    chunkBytes = 1024,
                ) { _, _ -> }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AnebClient.TransferResult(clock.now(), clock.now(), 0L, null, e.message ?: "upload_failed", null)
            }

            val upSuccess = upRes.error == null && (upRes.httpCode == null || upRes.httpCode in 200..299)
            val upStartNs = upRes.startNanos
            val upEndNs = upRes.endNanos
            val upMs = if (upSuccess && upEndNs != null && upEndNs > upStartNs) {
                (upEndNs - upStartNs) / 1_000_000.0
            } else null
            val upMbps = if (upMs != null && upMs > 0.0) {
                (spec.promptBytesPerRound * 8.0) / (upMs / 1_000.0) / 1_000_000.0
            } else null

            var prevArrivalNs = 0L
            val tickerJob = launch(Dispatchers.Default) {
                while (isActive) {
                    val snap = synchronized(waveLock) { liveItlWave.toList() }
                    send(
                        LiveProgress(
                            roundIndex = roundIdx,
                            roundsPlanned = spec.rounds,
                            phaseLabel = "第 ${roundIdx + 1}/${spec.rounds} 轮：流式生成回应 (@${spec.rateTps.toInt()} tok/s)",
                            recentLiveItlMs = snap,
                            partialMetrics = partialSnapshot,
                        ),
                    )
                    delay(120L)
                }
            }

            val streamRes = try {
                val url = "$base/api/v1/stream?tokens=${spec.tokensPerRound}" +
                    "&rate_tps=${spec.rateTps}" +
                    "&seed=${spec.seedBase + roundIdx}" +
                    "&run=${runId}_r$roundIdx"
                client.stream(url = url, expectedTokens = spec.tokensPerRound) { arrivalNs ->
                    if (prevArrivalNs > 0L) {
                        val dtMs = (arrivalNs - prevArrivalNs) / 1_000_000.0
                        if (dtMs in 0.2..5_000.0) {
                            synchronized(waveLock) {
                                liveItlWave.addLast(dtMs)
                                while (liveItlWave.size > 48) liveItlWave.removeFirst()
                            }
                        }
                    }
                    prevArrivalNs = arrivalNs
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                AnebClient.StreamResult(
                    requestStartNanos = clock.now(),
                    stream = null,
                    gapCount = spec.tokensPerRound,
                    duplicateCount = 0,
                    maxSeq = null,
                    httpCode = null,
                    error = e.message ?: "stream_failed",
                    timing = null,
                    truncatedEarly = true,
                )
            } finally {
                withContext(NonCancellable) {
                    tickerJob.cancelAndJoin()
                }
            }

            outcomes += RoundOutcome(
                uploadMs = upMs,
                uploadMbps = upMbps,
                requestStartNanos = streamRes.requestStartNanos,
                stream = streamRes.stream,
                error = streamRes.error,
            )
        }

        val finalMetrics = aggregateOutcomes(spec, outcomes)
        send(
            LiveProgress(
                roundIndex = spec.rounds,
                roundsPlanned = spec.rounds,
                phaseLabel = "AI 流式回放完成",
                recentLiveItlMs = synchronized(waveLock) { liveItlWave.toList() },
                partialMetrics = finalMetrics,
                finalMetrics = finalMetrics,
            ),
        )
    }.flowOn(Dispatchers.IO)

    companion object {
        const val STALL_THRESHOLD_MS = 500.0

        internal fun aggregateOutcomes(
            spec: OttScenarioCatalog.SimulationSpec.AiChat,
            outcomes: List<RoundOutcome>,
        ): AiChatMetrics {
            val completed = outcomes.count { it.error == null && (it.stream?.events?.isNotEmpty() == true) }
            val uploadMsList = outcomes.mapNotNull { it.uploadMs }
            val uploadMbpsList = outcomes.mapNotNull { it.uploadMbps }
            val ttftList = ArrayList<Double>(outcomes.size)
            val allItlMs = ArrayList<Double>()
            var totalStalls = 0
            val ratesTps = ArrayList<Double>()

            for (o in outcomes) {
                val stream = o.stream ?: continue
                val events = stream.events
                if (events.isEmpty()) continue

                val anchorNs = stream.prelude?.arrivalNanos ?: o.requestStartNanos
                val firstTokNs = events.first().arrivalNanos
                if (firstTokNs >= anchorNs) {
                    ttftList += (firstTokNs - anchorNs) / 1_000_000.0
                }

                // R-04：同一 read() 批中并列到达的 SSE 事件不代表真实网络吐字间隔，予以过滤
                var prevNs: Long? = null
                for (ev: TokenEvent in events) {
                    val curNs = ev.arrivalNanos
                    if (prevNs != null && !ev.sameReadBatch && curNs >= prevNs) {
                        val dtMs = (curNs - prevNs) / 1_000_000.0
                        allItlMs += dtMs
                        if (dtMs > STALL_THRESHOLD_MS) totalStalls++
                    }
                    prevNs = curNs
                }

                if (events.size >= 2) {
                    val spanSec = (events.last().arrivalNanos - events.first().arrivalNanos) / 1_000_000_000.0
                    if (spanSec > 0.05) {
                        ratesTps += (events.size - 1) / spanSec
                    }
                }
            }

            val actualRate = percentile(ratesTps, 0.50)
            val ratio = if (actualRate != null && spec.rateTps > 0.0) actualRate / spec.rateTps else null
            return AiChatMetrics(
                roundsCompleted = completed,
                roundsPlanned = spec.rounds,
                uploadMsMedian = percentile(uploadMsList, 0.50),
                uploadMbps = percentile(uploadMbpsList, 0.50),
                networkTtftP50Ms = percentile(ttftList, 0.50),
                itlMedianMs = percentile(allItlMs, 0.50),
                itlP95Ms = percentile(allItlMs, 0.95),
                stallCount = totalStalls,
                actualRateTps = actualRate,
                targetRateTps = spec.rateTps,
                rateAchievementRatio = ratio,
                recentItlSamplesMs = allItlMs.takeLast(64),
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
