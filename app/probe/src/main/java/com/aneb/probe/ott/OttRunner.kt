package com.aneb.probe.ott

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.telephony.TelephonyManager
import androidx.core.content.ContextCompat
import com.aneb.probe.apiprobe.ApiKeyRedactor
import com.aneb.probe.apiprobe.ApiProbe
import com.aneb.probe.engine.VideoStreamingEngine
import com.aneb.probe.engine.VoiceRunner
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flowOn
import java.util.UUID

/**
 * OTT 实测协调引擎：串联 L1 边缘探测 → L2 业务形态流量回放 → 分层诊断评分 → 原子落盘。
 *
 * 严格遵循三口径不混标原则：
 * - L1 [OttEdgeProbe] 仅测目标 App 公网边缘连通与冷/热 TTFB；
 * - L2 回放在 ANEB 探测节点 [serverBase] 执行（非目标 App 官方服务器）；
 * - 任何网络异常降级为明确诊断结论与 R-10 `null` 字段，除 [CancellationException] 外不崩溃。
 */
internal class OttRunner internal constructor(
    private val edgeProbe: OttEdgeProbe = OttEdgeProbe(),
    private val aiEmulator: OttAiChatEmulator = OttAiChatEmulator(),
    private val videoEngine: VideoStreamingEngine = VideoStreamingEngine(),
    private val voiceRunner: VoiceRunner = VoiceRunner(),
    private val resultStore: OttResultStore? = null,
    private val realModelRunner: (suspend (RealModelApiTarget) -> RealModelApiMetrics)? = null,
    private val logger: (String) -> Unit = { android.util.Log.i("AnebOtt", it) },
) {
    constructor(context: Context) : this(
        resultStore = OttResultStore(context.applicationContext),
        realModelRunner = { target ->
            val entity = ApiProbe(context.applicationContext).run(target.config) { line ->
                android.util.Log.i("AnebOtt", line)
            }
            OttRealModelApi.metricsFrom(
                presetId = target.presetId,
                model = target.config.model,
                ttftMs = entity.ttftMs,
                itlMedianMs = entity.itlMedianMs,
                itlP95Ms = entity.itlP95Ms,
                tokenEventCount = entity.tokenEventCount,
                totalMs = entity.totalMs,
                httpCode = entity.httpCode,
                outputTokens = entity.outputTokens,
                error = entity.error,
            )
        },
    )

    fun runScenario(
        spec: OttScenarioCatalog.OttScenarioSpec,
        serverBase: String,
        nodeLabel: String,
        networkContext: NetworkContextSnapshot? = null,
        realModelTarget: RealModelApiTarget? = null,
    ): Flow<OttLiveProgress> = channelFlow {
        val startedAtMs = System.currentTimeMillis()
        val runId = "ott_${spec.id.lowercase()}_${startedAtMs}"
        val completedHosts = ArrayList<EdgeHostResult>(spec.edgeHosts.size)

        send(
            OttLiveProgress(
                scenarioId = spec.id,
                app = spec.app,
                task = spec.task,
                category = spec.category,
                stage = OttRunStage.EDGE_PROBE,
                fraction = 0.05f,
                statusDetail = "正在并发探测 ${spec.edgeHosts.size} 个 ${spec.app} 公网边缘节点…",
            ),
        )

        // ── Stage 1: L1 边缘实测 ──────────────────────────────────────
        val edgeSummary = edgeProbe.probeAll(spec.edgeHosts) { hostResult ->
            completedHosts += hostResult
            val p = 0.05f + 0.25f * (completedHosts.size.toFloat() / spec.edgeHosts.size.coerceAtLeast(1))
            send(
                OttLiveProgress(
                    scenarioId = spec.id,
                    app = spec.app,
                    task = spec.task,
                    category = spec.category,
                    stage = OttRunStage.EDGE_PROBE,
                    fraction = p,
                    statusDetail = "L1 边缘已完成 ${completedHosts.size}/${spec.edgeHosts.size}：${hostResult.host} (${hostResult.status.name})",
                    edgeHostResults = completedHosts.toList(),
                ),
            )
        }

        // ── Stage 2: L2 ANEB 节点业务形态回放 ───────────────────────────
        send(
            OttLiveProgress(
                scenarioId = spec.id,
                app = spec.app,
                task = spec.task,
                category = spec.category,
                stage = OttRunStage.TRAFFIC_REPLAY,
                fraction = 0.32f,
                statusDetail = "L1 完成（${edgeSummary.reachableCount}/${edgeSummary.totalCount} 可达），开始 L2 ${spec.app} 形态回放…",
                edgeHostResults = edgeSummary.hosts,
            ),
        )

        var aiMetrics: AiChatMetrics? = null
        var videoMetrics: VideoStreamMetrics? = null
        var voiceMetrics: VoiceCallMetrics? = null
        var l2Error: String? = null

        try {
            when (val sim = spec.simulation) {
                is OttScenarioCatalog.SimulationSpec.AiChat -> {
                    aiEmulator.run(serverBase, runId, sim).collect { p ->
                        val frac = 0.32f + 0.56f * ((p.roundIndex.toFloat() / p.roundsPlanned.coerceAtLeast(1)).coerceIn(0f, 1f))
                        if (p.finalMetrics != null) aiMetrics = p.finalMetrics
                        send(
                            OttLiveProgress(
                                scenarioId = spec.id,
                                app = spec.app,
                                task = spec.task,
                                category = spec.category,
                                stage = OttRunStage.TRAFFIC_REPLAY,
                                fraction = frac,
                                statusDetail = p.phaseLabel,
                                edgeHostResults = edgeSummary.hosts,
                                liveItlSamplesMs = p.recentLiveItlMs,
                                activeMetricsNote = p.partialMetrics?.let {
                                    "已测 TTFT ${it.networkTtftP50Ms?.toInt() ?: "—"}ms · 停顿 ${it.stallCount}次"
                                },
                            ),
                        )
                    }
                }

                is OttScenarioCatalog.SimulationSpec.ShortVideo -> {
                    videoEngine.run(
                        serverBase = serverBase,
                        runId = runId,
                        appProfile = sim.videoProfile,
                    ).collect { snap ->
                        val frac = 0.32f + 0.56f * (snap.elapsedMs.toFloat() / snap.plannedDurationMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
                        send(
                            OttLiveProgress(
                                scenarioId = spec.id,
                                app = spec.app,
                                task = spec.task,
                                category = spec.category,
                                stage = OttRunStage.TRAFFIC_REPLAY,
                                fraction = frac,
                                statusDetail = "${snap.activeTier.shortLabel} · ${snap.state.name} · 缓冲 ${snap.bufferMs.toInt()}ms · 切屏 ${snap.swipeCount}次",
                                edgeHostResults = edgeSummary.hosts,
                                liveThroughputSamplesMbps = snap.speedHistoryMbps,
                                liveRttSamplesMs = snap.rttHistoryMs,
                                activeMetricsNote = "瞬时 ${snap.liveMbps?.let { String.format("%.2f Mbps", it) } ?: "—"} · 卡顿 ${snap.stallCount}次",
                            ),
                        )
                        snap.summary?.let { s ->
                            videoMetrics = VideoStreamMetrics(
                                avgMbps = s.avgMbps,
                                peakMbps = s.peakMbps,
                                rttP50Ms = s.p50RttMs,
                                jitterMs = s.jitterMs,
                                lossRate = s.lossRate,
                                firstFrameMs = s.firstFrameMs,
                                avgSwipeTtffMs = s.avgSwipeTtffMs,
                                stallCount = s.stallCount,
                                totalStallMs = s.totalStallMs,
                                stallRatio = s.stallRatio,
                                swipeCount = s.swipeCount,
                                dominantTierLabel = s.dominantTier.shortLabel,
                                targetBitrateMbps = sim.targetBitrateMbps,
                            )
                        }
                    }
                }

                is OttScenarioCatalog.SimulationSpec.Voice -> {
                    val plan = sim.buildSessionPlan(seed = startedAtMs)
                    val totalDownPlanned = plan.turns.sumOf { it.plannedDownlinkFrames }
                    var lastSample: VoiceRunner.Sample? = null
                    voiceRunner.runSim(serverBase = serverBase, customPlan = plan).collect { s ->
                        lastSample = s
                        val frac = 0.32f + 0.56f * s.progress.coerceIn(0f, 1f)
                        send(
                            OttLiveProgress(
                                scenarioId = spec.id,
                                app = spec.app,
                                task = spec.task,
                                category = spec.category,
                                stage = OttRunStage.TRAFFIC_REPLAY,
                                fraction = frac,
                                statusDetail = "${s.phase.name} (${s.liveDirection ?: ""}) · 收帧 ${s.framesRecv}/$totalDownPlanned",
                                edgeHostResults = edgeSummary.hosts,
                                liveVoiceIntervalsMs = s.liveFrameIntervalsMs,
                                activeMetricsNote = "实时抖动 ${s.liveInstantJitterMs?.let { String.format("%.1f ms", it) } ?: "—"} · 轮次 ${s.turnsOk}/${s.totalPlannedTurns}",
                            ),
                        )
                    }
                    val done = lastSample
                    if (done != null) {
                        val lossRate = if (totalDownPlanned > 0) {
                            ((totalDownPlanned - done.framesRecv).coerceAtLeast(0).toDouble() / totalDownPlanned).coerceIn(0.0, 1.0)
                        } else null
                        val effDelay = VoiceQuality.effectiveOneWayDelayMs(done.rttMs, done.downNetJitterMs)
                        val rFac = if (effDelay != null) VoiceQuality.rFactor(effDelay, (lossRate ?: 0.0) * 100.0) else null
                        val mos = rFac?.let { VoiceQuality.mosScore(it) }
                        voiceMetrics = VoiceCallMetrics(
                            rttP50Ms = done.rttMs,
                            networkJitterMs = done.jitterMs,
                            upFrameJitterP95Ms = done.upFrameJitterMs,
                            downFrameJitterP95Ms = done.downNetJitterMs,
                            mouthEarProxyMs = done.mouthEarProxyMs,
                            ttfbP50Ms = done.ttfbP50Ms,
                            maxFrameGapMs = done.m7MaxFrameGapMs,
                            framesSent = done.framesSent,
                            framesRecv = done.framesRecv,
                            plannedDownlinkFrames = totalDownPlanned,
                            frameLossRate = lossRate,
                            effectiveOneWayDelayMs = effDelay,
                            eModelRFactor = rFac,
                            mosScore = mos,
                        )
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            l2Error = e.message ?: e.javaClass.simpleName
        }

        // ── Stage 2.5: L3 可选真实模型 API 实测（仅用户已配对 key 时运行）─────
        var realModelMetrics: RealModelApiMetrics? = null
        var realModelNote: String? = null
        if (spec.category == OttCategory.AI_CHAT) {
            if (realModelTarget != null && realModelRunner != null) {
                send(
                    OttLiveProgress(
                        scenarioId = spec.id,
                        app = spec.app,
                        task = spec.task,
                        category = spec.category,
                        stage = OttRunStage.REAL_MODEL_API,
                        fraction = 0.88f,
                        statusDetail = "L3 正在实测 ${realModelTarget.displayName} 官方流式接口（max_tokens=128）",
                        edgeHostResults = edgeSummary.hosts,
                    ),
                )
                realModelMetrics = try {
                    realModelRunner.invoke(realModelTarget)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val safeMsg = ApiKeyRedactor.redact(
                        e.message ?: e.javaClass.simpleName,
                        realModelTarget.config.apiKey,
                    )
                    RealModelApiMetrics(
                        presetId = realModelTarget.presetId,
                        model = realModelTarget.config.model,
                        statusNote = safeMsg,
                    )
                }
            } else {
                realModelNote = OttRealModelApi.unconfiguredNote(spec)
            }
        }

        // ── Stage 3: 诊断评分 & 原子落盘 ─────────────────────────────────
        send(
            OttLiveProgress(
                scenarioId = spec.id,
                app = spec.app,
                task = spec.task,
                category = spec.category,
                stage = OttRunStage.DIAGNOSIS,
                fraction = 0.94f,
                statusDetail = "正在综合 L1 边缘与 L2 形态数据生成专业诊断…",
                edgeHostResults = edgeSummary.hosts,
            ),
        )

        val evaluation = OttDiagnosis.evaluate(
            spec = spec,
            edge = edgeSummary,
            aiChat = aiMetrics,
            video = videoMetrics,
            voice = voiceMetrics,
            networkContext = networkContext,
            realModelApi = realModelMetrics,
        )

        val finishedAtMs = System.currentTimeMillis()
        val result = OttScenarioResult(
            resultId = UUID.randomUUID().toString(),
            scenarioId = spec.id,
            app = spec.app,
            task = spec.task,
            category = spec.category,
            startedAtEpochMs = startedAtMs,
            finishedAtEpochMs = finishedAtMs,
            nodeLabel = nodeLabel,
            serverBase = serverBase,
            edgeScopeNote = spec.edgeScopeNote,
            score = evaluation.score,
            grade = evaluation.grade,
            headline = evaluation.headline,
            networkContext = networkContext,
            edge = edgeSummary,
            aiChat = aiMetrics,
            video = videoMetrics,
            voice = voiceMetrics,
            realModelApi = realModelMetrics,
            realModelApiNote = realModelNote,
            kpis = evaluation.kpis,
            bottlenecks = evaluation.bottlenecks,
            recommendations = evaluation.recommendations,
            disclaimer = "L1 为目标 App 公网边缘直连实测；L2 为按该业务参考节奏在 ANEB 节点（$nodeLabel）回放，不代表第三方 App 官方服务器实时状态。",
            error = l2Error,
        )
        resultStore?.save(result)

        val l3Status = when {
            realModelMetrics == null -> "skipped"
            realModelMetrics.ttftMs != null -> "ran"
            else -> "error"
        }
        logger(
            "OTT_RESULT scenario=${spec.id} score=${evaluation.score?.toInt() ?: "NA"} " +
                "grade=${evaluation.grade.name} edge_reach=${edgeSummary.reachableCount}/${edgeSummary.totalCount} " +
                "l2=${if (l2Error == null) "ok" else "error"} l3=$l3Status companion=no",
        )

        send(
            OttLiveProgress(
                scenarioId = spec.id,
                app = spec.app,
                task = spec.task,
                category = spec.category,
                stage = OttRunStage.COMPLETED,
                fraction = 1.0f,
                statusDetail = evaluation.headline,
                edgeHostResults = edgeSummary.hosts,
                finalResult = result,
            ),
        )
    }.flowOn(Dispatchers.IO)

    fun runCheckup(
        specs: List<OttScenarioCatalog.OttScenarioSpec>,
        serverBase: String,
        nodeLabel: String,
        networkContext: NetworkContextSnapshot? = null,
        realModelTargetFor: (OttScenarioCatalog.OttScenarioSpec) -> RealModelApiTarget? = { null },
    ): Flow<OttCheckupProgress> = channelFlow {
        val items = ArrayList<OttCheckupItem>(specs.size)
        for ((idx, spec) in specs.withIndex()) {
            var latestResult: OttScenarioResult? = null
            runScenario(spec, serverBase, nodeLabel, networkContext, realModelTargetFor(spec)).collect { p ->
                if (p.finalResult != null) latestResult = p.finalResult
                send(
                    OttCheckupProgress(
                        completedCount = items.size,
                        totalCount = specs.size,
                        activeScenarioIndex = idx,
                        activeProgress = p,
                        items = items.toList(),
                        completed = false,
                    ),
                )
            }
            val r = latestResult
            items += OttCheckupItem(
                scenarioId = spec.id,
                app = spec.app,
                task = spec.task,
                category = spec.category,
                grade = r?.grade ?: OttGrade.NA,
                score = r?.score,
                oneLiner = r?.headline ?: "${spec.app} 执行中断",
                resultId = r?.resultId,
                topBottleneck = r?.bottlenecks?.firstOrNull()?.kind,
            )
            send(
                OttCheckupProgress(
                    completedCount = items.size,
                    totalCount = specs.size,
                    activeScenarioIndex = if (idx + 1 < specs.size) idx + 1 else null,
                    activeProgress = null,
                    items = items.toList(),
                    completed = false,
                ),
            )
        }
        val summary = OttDiagnosis.summarizeCheckup(items, networkContext)
        send(
            OttCheckupProgress(
                completedCount = items.size,
                totalCount = specs.size,
                activeScenarioIndex = null,
                activeProgress = null,
                items = items.toList(),
                overallGrade = summary.overallGrade,
                overallHeadline = summary.headline,
                topRecommendations = summary.topRecommendations,
                completed = true,
            ),
        )
    }.flowOn(Dispatchers.IO)

    companion object {
        /** 无额外敏感权限地抓取当前网络接入上下文（基于 ACCESS_NETWORK_STATE）。 */
        fun captureNetworkContext(context: Context): NetworkContextSnapshot {
            return try {
                val cm = context.getSystemService(ConnectivityManager::class.java)
                    ?: return NetworkContextSnapshot(transport = "UNKNOWN")
                val network = cm.activeNetwork ?: return NetworkContextSnapshot(transport = "UNKNOWN")
                val caps = cm.getNetworkCapabilities(network)
                    ?: return NetworkContextSnapshot(transport = "UNKNOWN")

                val transport = when {
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WIFI"
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "CELLULAR"
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ETHERNET"
                    else -> "UNKNOWN"
                }

                var band: String? = null
                var rssi: Int? = null
                if (transport == "WIFI") {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        val info = caps.transportInfo as? WifiInfo
                        if (info != null) {
                            if (info.rssi in -127..-1) rssi = info.rssi
                            band = wifiBandFromFrequency(info.frequency)
                        }
                    }
                    if (band == null || rssi == null) {
                        runCatching {
                            val wm = context.applicationContext.getSystemService(WifiManager::class.java)
                            @Suppress("DEPRECATION")
                            val legacy = wm?.connectionInfo
                            if (legacy != null) {
                                if (rssi == null && legacy.rssi in -127..-1) rssi = legacy.rssi
                                if (band == null) band = wifiBandFromFrequency(legacy.frequency)
                            }
                        }
                    }
                }

                var cellularGen: String? = null
                if (transport == "CELLULAR") {
                    cellularGen = if (ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.READ_PHONE_STATE,
                        ) == PackageManager.PERMISSION_GRANTED
                    ) {
                        try {
                            val tm = context.getSystemService(TelephonyManager::class.java)
                            @Suppress("DEPRECATION")
                            when (tm?.dataNetworkType) {
                                TelephonyManager.NETWORK_TYPE_NR -> "5G"
                                TelephonyManager.NETWORK_TYPE_LTE -> "4G"
                                else -> "蜂窝数据"
                            }
                        } catch (_: SecurityException) {
                            "蜂窝数据"
                        }
                    } else {
                        "蜂窝数据"
                    }
                }

                NetworkContextSnapshot(
                    transport = transport,
                    wifiBandLabel = band,
                    wifiRssiDbm = rssi,
                    cellularGenLabel = cellularGen,
                    linkDownKbps = caps.linkDownstreamBandwidthKbps.takeIf { it > 0 },
                    linkUpKbps = caps.linkUpstreamBandwidthKbps.takeIf { it > 0 },
                )
            } catch (_: Exception) {
                NetworkContextSnapshot(transport = "UNKNOWN")
            }
        }

        private fun wifiBandFromFrequency(freq: Int): String? = when {
            freq > 5900 -> "6 GHz"
            freq >= 4900 -> "5 GHz"
            freq in 2400..2500 -> "2.4 GHz"
            else -> null
        }
    }
}
