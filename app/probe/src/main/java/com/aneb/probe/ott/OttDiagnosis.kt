package com.aneb.probe.ott

import java.util.Locale

/**
 * OTT 单场景诊断与 6 项体检矩阵聚合器（纯函数，JVM 可直接单测）。
 *
 * 所有诊断与建议均显式区分口径层（L1 边缘实测 / L2 ANEB 节点流量回放），
 * 并结合当前网络接入形态（Wi-Fi 频段 & RSSI、蜂窝制式、VPN 状态）给出带具体量化指标的中文专业建议。
 */
internal object OttDiagnosis {

    data class Evaluation(
        val score: Double?,
        val grade: OttGrade,
        val headline: String,
        val kpis: List<OttKpiRow>,
        val bottlenecks: List<OttBottleneck>,
        val recommendations: List<String>,
    )

    data class CheckupSummary(
        val overallGrade: OttGrade,
        val headline: String,
        val topRecommendations: List<String>,
    )

    fun evaluate(
        spec: OttScenarioCatalog.OttScenarioSpec,
        edge: EdgeProbeSummary,
        aiChat: AiChatMetrics? = null,
        video: VideoStreamMetrics? = null,
        voice: VoiceCallMetrics? = null,
        networkContext: NetworkContextSnapshot? = null,
        realModelApi: RealModelApiMetrics? = null,
    ): Evaluation {
        val kpis = ArrayList<OttKpiRow>()
        val edgeScores = ArrayList<Double>()

        // ── L1 边缘 KPI & 得分 ─────────────────────────────────────────
        val reachScore = if (edge.totalCount > 0) {
            (edge.reachableCount.toDouble() / edge.totalCount) * 100.0
        } else null
        reachScore?.let { edgeScores += it }

        val dnsScore = OttThresholds.scoreLowerBetter(
            edge.firstDnsMs,
            OttThresholds.EDGE_DNS_GOOD_MS,
            OttThresholds.EDGE_DNS_FAIR_MS,
            OttThresholds.EDGE_DNS_POOR_MS,
        )
        dnsScore?.let { edgeScores += it }

        val warmRttScore = OttThresholds.scoreLowerBetter(
            edge.warmRttP50Ms,
            OttThresholds.EDGE_WARM_RTT_GOOD_MS,
            OttThresholds.EDGE_WARM_RTT_FAIR_MS,
            OttThresholds.EDGE_WARM_RTT_POOR_MS,
        )
        warmRttScore?.let { edgeScores += it }

        val edgeJitterScore = OttThresholds.scoreLowerBetter(
            edge.warmJitterMs,
            OttThresholds.EDGE_JITTER_GOOD_MS,
            OttThresholds.EDGE_JITTER_FAIR_MS,
            OttThresholds.EDGE_JITTER_POOR_MS,
        )
        edgeJitterScore?.let { edgeScores += it }

        kpis += OttKpiRow(
            id = "edge_reach",
            name = "边缘节点可达",
            valueText = "${edge.reachableCount}/${edge.totalCount}",
            thresholdText = "${edge.totalCount}/${edge.totalCount} 全部可达",
            grade = OttGrade.fromScore(reachScore),
            scopeLayer = ClaimScopeLayer.EDGE_REAL,
        )
        kpis += OttKpiRow(
            id = "edge_dns",
            name = "首次 DNS 解析",
            valueText = fmtMs(edge.firstDnsMs),
            thresholdText = "<= ${OttThresholds.EDGE_DNS_GOOD_MS.toInt()} ms",
            grade = OttGrade.fromScore(dnsScore),
            scopeLayer = ClaimScopeLayer.EDGE_REAL,
        )
        kpis += OttKpiRow(
            id = "edge_warm_rtt",
            name = "边缘热连接 RTT",
            valueText = fmtMs(edge.warmRttP50Ms),
            thresholdText = "<= ${OttThresholds.EDGE_WARM_RTT_GOOD_MS.toInt()} ms",
            grade = OttGrade.fromScore(warmRttScore),
            scopeLayer = ClaimScopeLayer.EDGE_REAL,
        )
        kpis += OttKpiRow(
            id = "edge_jitter",
            name = "边缘热时延抖动",
            valueText = fmtMs(edge.warmJitterMs),
            thresholdText = "<= ${OttThresholds.EDGE_JITTER_GOOD_MS.toInt()} ms",
            grade = OttGrade.fromScore(edgeJitterScore),
            scopeLayer = ClaimScopeLayer.EDGE_REAL,
        )

        // ── L2 业务流量回放 KPI & 得分 ──────────────────────────────────
        val l2Scores = ArrayList<Double>()
        when (spec.category) {
            OttCategory.AI_CHAT -> evaluateAiKpis(aiChat, kpis, l2Scores)
            OttCategory.SHORT_VIDEO -> evaluateVideoKpis(spec, video, kpis, l2Scores)
            OttCategory.LIVE_VOICE -> evaluateVoiceKpis(voice, kpis, l2Scores)
        }

        val edgeAvg = edgeScores.takeIf { it.isNotEmpty() }?.average()
        val l2Avg = l2Scores.takeIf { it.isNotEmpty() }?.average()
        val combinedScore = when {
            edge.reachableCount == 0 -> 15.0 // 边缘全部不可达直接落入较差档
            edgeAvg != null && l2Avg != null -> (edgeAvg * 0.30 + l2Avg * 0.70).coerceIn(0.0, 100.0)
            l2Avg != null -> l2Avg
            else -> null // R-10：L2 未产出有效指标时绝不以 L1 单项替代完整体验分
        }
        val grade = OttGrade.fromScore(combinedScore)

        val bottlenecks = detectBottlenecks(spec, edge, aiChat, video, voice, networkContext, realModelApi)
            .sortedByDescending { it.severityScore }

        val recommendations = buildRecommendations(spec, grade, bottlenecks, networkContext, aiChat, realModelApi)
        val headline = buildHeadline(spec, grade, combinedScore, bottlenecks)

        // L3 真实模型 API 只记 KPI 与跨层洞察，绝不改变 L1+L2 combinedScore
        if (realModelApi != null) {
            appendL3Kpis(realModelApi, kpis)
        }

        return Evaluation(
            score = combinedScore,
            grade = grade,
            headline = headline,
            kpis = kpis,
            bottlenecks = bottlenecks,
            recommendations = recommendations,
        )
    }

    private fun evaluateAiKpis(
        ai: AiChatMetrics?,
        kpis: MutableList<OttKpiRow>,
        scores: MutableList<Double>,
    ) {
        val ttftScore = OttThresholds.scoreLowerBetter(
            ai?.networkTtftP50Ms,
            OttThresholds.AI_TTFT_GOOD_MS,
            OttThresholds.AI_TTFT_FAIR_MS,
            OttThresholds.AI_TTFT_POOR_MS,
        )
        ttftScore?.let { scores += it }

        val itlP95Score = OttThresholds.scoreLowerBetter(
            ai?.itlP95Ms,
            OttThresholds.AI_ITL_P95_GOOD_MS,
            OttThresholds.AI_ITL_P95_FAIR_MS,
            OttThresholds.AI_ITL_P95_POOR_MS,
        )
        itlP95Score?.let { scores += it }

        val stallScore = OttThresholds.scoreLowerBetter(
            ai?.stallCount?.toDouble(),
            OttThresholds.AI_STALL_GOOD_COUNT,
            OttThresholds.AI_STALL_FAIR_COUNT,
            OttThresholds.AI_STALL_POOR_COUNT,
        )
        stallScore?.let { scores += it }

        val rateScore = OttThresholds.scoreHigherBetter(
            ai?.rateAchievementRatio,
            OttThresholds.AI_RATE_RATIO_GOOD,
            OttThresholds.AI_RATE_RATIO_FAIR,
            OttThresholds.AI_RATE_RATIO_POOR,
        )
        rateScore?.let { scores += it }

        kpis += OttKpiRow(
            id = "ai_ttft",
            name = "首字响应时延 (TTFT)",
            valueText = fmtMs(ai?.networkTtftP50Ms),
            thresholdText = "<= ${OttThresholds.AI_TTFT_GOOD_MS.toInt()} ms",
            grade = OttGrade.fromScore(ttftScore),
            scopeLayer = ClaimScopeLayer.TRAFFIC_REPLAY,
        )
        kpis += OttKpiRow(
            id = "ai_itl_p95",
            name = "字间到达 P95 (ITL)",
            valueText = fmtMs(ai?.itlP95Ms),
            thresholdText = "<= ${OttThresholds.AI_ITL_P95_GOOD_MS.toInt()} ms",
            grade = OttGrade.fromScore(itlP95Score),
            scopeLayer = ClaimScopeLayer.TRAFFIC_REPLAY,
        )
        kpis += OttKpiRow(
            id = "ai_stalls",
            name = "流式吐字停顿 (>500ms)",
            valueText = ai?.let { "${it.stallCount} 次" } ?: "—",
            thresholdText = "0 次",
            grade = OttGrade.fromScore(stallScore),
            scopeLayer = ClaimScopeLayer.TRAFFIC_REPLAY,
        )
        kpis += OttKpiRow(
            id = "ai_rate_ratio",
            name = "目标吐字率达成",
            valueText = ai?.rateAchievementRatio?.let { String.format(Locale.US, "%.0f%%", it * 100.0) } ?: "—",
            thresholdText = ">= 85%",
            grade = OttGrade.fromScore(rateScore),
            scopeLayer = ClaimScopeLayer.TRAFFIC_REPLAY,
        )
    }

    private fun evaluateVideoKpis(
        spec: OttScenarioCatalog.OttScenarioSpec,
        video: VideoStreamMetrics?,
        kpis: MutableList<OttKpiRow>,
        scores: MutableList<Double>,
    ) {
        val isHongguo = spec.homeScenario.name == "HONGGUO_PLAY"
        val ffGood = if (isHongguo) OttThresholds.HONGGUO_FIRST_FRAME_GOOD_MS else OttThresholds.DOUYIN_FIRST_FRAME_GOOD_MS
        val ffFair = if (isHongguo) OttThresholds.HONGGUO_FIRST_FRAME_FAIR_MS else OttThresholds.DOUYIN_FIRST_FRAME_FAIR_MS
        val ffPoor = if (isHongguo) OttThresholds.HONGGUO_FIRST_FRAME_POOR_MS else OttThresholds.DOUYIN_FIRST_FRAME_POOR_MS
        val mbpsGood = if (isHongguo) OttThresholds.HONGGUO_MBPS_GOOD else OttThresholds.DOUYIN_MBPS_GOOD
        val mbpsFair = if (isHongguo) OttThresholds.HONGGUO_MBPS_FAIR else OttThresholds.DOUYIN_MBPS_FAIR
        val mbpsPoor = if (isHongguo) OttThresholds.HONGGUO_MBPS_POOR else OttThresholds.DOUYIN_MBPS_POOR

        val mbpsScore = OttThresholds.scoreHigherBetter(video?.avgMbps, mbpsGood, mbpsFair, mbpsPoor)
        mbpsScore?.let { scores += it }

        val ffScore = OttThresholds.scoreLowerBetter(video?.firstFrameMs, ffGood, ffFair, ffPoor)
        ffScore?.let { scores += it }

        val stallScore = OttThresholds.scoreLowerBetter(
            video?.stallRatio,
            OttThresholds.VIDEO_STALL_RATIO_GOOD,
            OttThresholds.VIDEO_STALL_RATIO_FAIR,
            OttThresholds.VIDEO_STALL_RATIO_POOR,
        )
        stallScore?.let { scores += it }

        val swipeScore = OttThresholds.scoreLowerBetter(video?.avgSwipeTtffMs, ffGood, ffFair, ffPoor)
        swipeScore?.let { scores += it }

        kpis += OttKpiRow(
            id = "video_mbps",
            name = "平均拉流吞吐",
            valueText = fmtMbps(video?.avgMbps),
            thresholdText = String.format(Locale.US, ">= %.1f Mbps", mbpsGood),
            grade = OttGrade.fromScore(mbpsScore),
            scopeLayer = ClaimScopeLayer.TRAFFIC_REPLAY,
        )
        kpis += OttKpiRow(
            id = "video_ff",
            name = "首帧起播时延",
            valueText = fmtMs(video?.firstFrameMs),
            thresholdText = "<= ${ffGood.toInt()} ms",
            grade = OttGrade.fromScore(ffScore),
            scopeLayer = ClaimScopeLayer.TRAFFIC_REPLAY,
        )
        kpis += OttKpiRow(
            id = "video_swipe_ff",
            name = if (isHongguo) "选集切换起播" else "上滑切屏首帧",
            valueText = fmtMs(video?.avgSwipeTtffMs),
            thresholdText = "<= ${ffGood.toInt()} ms",
            grade = OttGrade.fromScore(swipeScore),
            scopeLayer = ClaimScopeLayer.TRAFFIC_REPLAY,
        )
        kpis += OttKpiRow(
            id = "video_stall_ratio",
            name = "播中卡顿占比",
            valueText = video?.let { String.format(Locale.US, "%.1f%% (%d 次)", it.stallRatio * 100.0, it.stallCount) } ?: "—",
            thresholdText = "0.0%",
            grade = OttGrade.fromScore(stallScore),
            scopeLayer = ClaimScopeLayer.TRAFFIC_REPLAY,
        )
    }

    private fun appendL3Kpis(
        l3: RealModelApiMetrics,
        kpis: MutableList<OttKpiRow>,
    ) {
        val ttftScore = OttThresholds.scoreLowerBetter(
            l3.ttftMs,
            OttThresholds.L3_TTFT_GOOD_MS,
            OttThresholds.L3_TTFT_FAIR_MS,
            OttThresholds.L3_TTFT_POOR_MS,
        )
        val tpsScore = OttThresholds.scoreHigherBetter(
            l3.tokensPerSec,
            OttThresholds.L3_TPS_GOOD,
            OttThresholds.L3_TPS_FAIR,
            OttThresholds.L3_TPS_POOR,
        )
        kpis += OttKpiRow(
            id = "l3_ttft",
            name = "真实模型首字 TTFT",
            valueText = fmtMs(l3.ttftMs),
            thresholdText = "<= ${OttThresholds.L3_TTFT_GOOD_MS.toInt()} ms",
            grade = OttGrade.fromScore(ttftScore),
            scopeLayer = ClaimScopeLayer.REAL_MODEL_API,
        )
        kpis += OttKpiRow(
            id = "l3_tps",
            name = "真实模型吐字速率",
            valueText = l3.tokensPerSec?.let { String.format(Locale.US, "%.1f tok/s", it) } ?: "—",
            thresholdText = ">= ${OttThresholds.L3_TPS_GOOD.toInt()} tok/s",
            grade = OttGrade.fromScore(tpsScore),
            scopeLayer = ClaimScopeLayer.REAL_MODEL_API,
        )
        val hasError = l3.statusNote != null && (l3.httpCode == null || l3.httpCode !in 200..299)
        if (hasError) {
            kpis += OttKpiRow(
                id = "l3_status",
                name = "真实 API 状态",
                valueText = l3.statusNote ?: "异常",
                thresholdText = "HTTP 200",
                grade = OttGrade.POOR,
                scopeLayer = ClaimScopeLayer.REAL_MODEL_API,
            )
        }
    }

    private fun evaluateVoiceKpis(
        voice: VoiceCallMetrics?,
        kpis: MutableList<OttKpiRow>,
        scores: MutableList<Double>,
    ) {
        val mosScore = OttThresholds.scoreHigherBetter(
            voice?.mosScore,
            OttThresholds.VOICE_MOS_GOOD,
            OttThresholds.VOICE_MOS_FAIR,
            OttThresholds.VOICE_MOS_POOR,
        )
        mosScore?.let { scores += it }

        val delayScore = OttThresholds.scoreLowerBetter(
            voice?.effectiveOneWayDelayMs,
            OttThresholds.VOICE_DELAY_GOOD_MS,
            OttThresholds.VOICE_DELAY_FAIR_MS,
            OttThresholds.VOICE_DELAY_POOR_MS,
        )
        delayScore?.let { scores += it }

        val downJitScore = OttThresholds.scoreLowerBetter(
            voice?.downFrameJitterP95Ms,
            OttThresholds.VOICE_DOWN_JIT_GOOD_MS,
            OttThresholds.VOICE_DOWN_JIT_FAIR_MS,
            OttThresholds.VOICE_DOWN_JIT_POOR_MS,
        )
        downJitScore?.let { scores += it }

        val lossPct = voice?.frameLossRate?.times(100.0)
        val lossScore = OttThresholds.scoreLowerBetter(
            lossPct,
            OttThresholds.VOICE_LOSS_GOOD_PCT,
            OttThresholds.VOICE_LOSS_FAIR_PCT,
            OttThresholds.VOICE_LOSS_POOR_PCT,
        )
        lossScore?.let { scores += it }

        kpis += OttKpiRow(
            id = "voice_mos",
            name = "E-model 语音 MOS",
            valueText = voice?.mosScore?.let { String.format(Locale.US, "%.2f", it) } ?: "—",
            thresholdText = String.format(Locale.US, ">= %.1f", OttThresholds.VOICE_MOS_GOOD),
            grade = OttGrade.fromScore(mosScore),
            scopeLayer = ClaimScopeLayer.TRAFFIC_REPLAY,
        )
        kpis += OttKpiRow(
            id = "voice_delay",
            name = "单向有效时延",
            valueText = fmtMs(voice?.effectiveOneWayDelayMs),
            thresholdText = "<= ${OttThresholds.VOICE_DELAY_GOOD_MS.toInt()} ms",
            grade = OttGrade.fromScore(delayScore),
            scopeLayer = ClaimScopeLayer.TRAFFIC_REPLAY,
        )
        kpis += OttKpiRow(
            id = "voice_down_jit",
            name = "下行 20ms 帧抖动 P95",
            valueText = fmtMs(voice?.downFrameJitterP95Ms),
            thresholdText = "<= ${OttThresholds.VOICE_DOWN_JIT_GOOD_MS.toInt()} ms",
            grade = OttGrade.fromScore(downJitScore),
            scopeLayer = ClaimScopeLayer.TRAFFIC_REPLAY,
        )
        kpis += OttKpiRow(
            id = "voice_loss",
            name = "语音帧缺失率",
            valueText = lossPct?.let { String.format(Locale.US, "%.2f%%", it) } ?: "—",
            thresholdText = "<= ${OttThresholds.VOICE_LOSS_GOOD_PCT}%",
            grade = OttGrade.fromScore(lossScore),
            scopeLayer = ClaimScopeLayer.TRAFFIC_REPLAY,
        )
    }

    private fun detectBottlenecks(
        spec: OttScenarioCatalog.OttScenarioSpec,
        edge: EdgeProbeSummary,
        aiChat: AiChatMetrics?,
        video: VideoStreamMetrics?,
        voice: VoiceCallMetrics?,
        net: NetworkContextSnapshot?,
        realModelApi: RealModelApiMetrics? = null,
    ): List<OttBottleneck> {
        val out = ArrayList<OttBottleneck>()
        val netTail = networkHintSuffix(net)

        if (edge.reachableCount < edge.totalCount) {
            val failed = edge.hosts.filter { it.status != EdgeHostStatus.OK }.joinToString("、") { "${it.host}(${it.status.name})" }
            val sev = if (edge.reachableCount == 0) 98 else 76
            out += OttBottleneck(
                kind = OttBottleneckKind.EDGE_UNREACHABLE,
                severityScore = sev,
                evidenceText = "${edge.reachableCount}/${edge.totalCount} 边缘可达，异常：$failed",
                adviceText = "目标公网边缘存在解析或建连失败（$failed）；若使用自定义 DNS 或企业出口策略，请核验 443/HTTPS 放行及系统 DNS 解析。$netTail",
            )
        }

        val dnsMs = edge.firstDnsMs
        if (dnsMs != null && dnsMs > OttThresholds.EDGE_DNS_FAIR_MS) {
            val sev = if (dnsMs > OttThresholds.EDGE_DNS_POOR_MS) 74 else 55
            out += OttBottleneck(
                kind = OttBottleneckKind.DNS_SLOW,
                severityScore = sev,
                evidenceText = "首次 DNS 解析耗时 ${dnsMs.toInt()} ms（健康阈值 <= 50 ms）",
                adviceText = "首次解析耗时 ${dnsMs.toInt()} ms 拖慢首连接；建议在路由器或手机端启用低时延 DoT/公共递归 DNS（如 223.5.5.5 / 119.29.29.29），避免本地网关 DNS 转发拥塞。$netTail",
            )
        }

        val tcpMs = edge.tcpMsP50
        val tlsMs = edge.tlsMsP50
        if ((tcpMs != null && tcpMs > 100.0) || (tlsMs != null && tlsMs > 150.0)) {
            out += OttBottleneck(
                kind = OttBottleneckKind.CONNECT_TLS_SLOW,
                severityScore = 66,
                evidenceText = "冷建连 TCP=${fmtMs(tcpMs)} · TLS=${fmtMs(tlsMs)}",
                adviceText = "冷连接握手偏重（TCP ${fmtMs(tcpMs)} + TLS ${fmtMs(tlsMs)}），频繁上滑或重连易引发首帧等待；若开启代理/VPN 请排查二次握手开销。$netTail",
            )
        }

        val warmRtt = edge.warmRttP50Ms
        if (warmRtt != null && warmRtt > OttThresholds.EDGE_WARM_RTT_FAIR_MS) {
            val sev = if (warmRtt > OttThresholds.EDGE_WARM_RTT_POOR_MS) 82 else 64
            out += OttBottleneck(
                kind = OttBottleneckKind.EDGE_RTT_HIGH,
                severityScore = sev,
                evidenceText = "边缘热连接 RTT 中位数 ${warmRtt.toInt()} ms（健康阈值 <= 60 ms）",
                adviceText = "公网到${spec.app}边缘 RTT 达 ${warmRtt.toInt()} ms，将直接推高对话首字与视频启播等待；${wifiOrCellShiftAdvice(net)}",
            )
        }

        val jitMax = listOfNotNull(edge.warmJitterMs, voice?.downFrameJitterP95Ms, video?.jitterMs).maxOrNull()
        if (jitMax != null && jitMax > 30.0) {
            val sev = if (jitMax > 70.0) 86 else 68
            out += OttBottleneck(
                kind = OttBottleneckKind.JITTER_HIGH,
                severityScore = sev,
                evidenceText = "链路波动/抖动峰值 ${jitMax.toInt()} ms（目标 <= 15–25 ms）",
                adviceText = "高抖动（${jitMax.toInt()} ms）通常由空口竞争或路由排队膨胀引起；请停止同网段大文件下载/网盘同步，并优先切换至低干扰信道。$netTail",
            )
        }

        if (aiChat != null) {
            val upMbps = aiChat.uploadMbps
            if (upMbps != null && upMbps < 1.0) {
                out += OttBottleneck(
                    kind = OttBottleneckKind.UPLINK_LIMITED,
                    severityScore = 62,
                    evidenceText = String.format(Locale.US, "AI 提问上行吞吐 %.2f Mbps（偏低）", upMbps),
                    adviceText = String.format(Locale.US, "上行速率 %.2f Mbps 在携带长文本/多模态上下文时易造成等待；建议切换至上行更稳定的 5 GHz Wi-Fi 或 5G 频段。", upMbps),
                )
            }
            if (aiChat.stallCount > 0 || (aiChat.itlP95Ms ?: 0.0) > OttThresholds.AI_ITL_P95_FAIR_MS) {
                out += OttBottleneck(
                    kind = OttBottleneckKind.STREAM_STALL,
                    severityScore = if (aiChat.stallCount >= 3) 84 else 70,
                    evidenceText = "AI 流式停顿 ${aiChat.stallCount} 次 · ITL P95=${fmtMs(aiChat.itlP95Ms)}",
                    adviceText = "SSE 字间到达 P95 为 ${fmtMs(aiChat.itlP95Ms)} 且出现 ${aiChat.stallCount} 次 >500ms 卡顿，表现为“批量蹦字”；排查无线信号边缘丢包或 TCP 重传。$netTail",
                )
            }
            val l2Ttft = aiChat.networkTtftP50Ms
            val l3Ttft = realModelApi?.ttftMs
            if (l2Ttft != null && l2Ttft <= OttThresholds.AI_TTFT_FAIR_MS && l3Ttft != null && l3Ttft > 2_500.0) {
                out += OttBottleneck(
                    kind = OttBottleneckKind.MODEL_SIDE_SLOW,
                    severityScore = 60,
                    evidenceText = "网络回放首字 ${l2Ttft.toInt()} ms / 真实模型首字 ${l3Ttft.toInt()} ms",
                    adviceText = "本地网络回放首字正常，真实模型首字明显更慢，主要耗时在模型服务端排队或推理，非本地网络瓶颈；可错峰使用或选择更轻量模型。",
                )
            }
        }

        if (video != null) {
            val minTarget = video.targetBitrateMbps * 0.85
            val avgM = video.avgMbps
            if (avgM != null && avgM < minTarget) {
                out += OttBottleneck(
                    kind = OttBottleneckKind.DOWNLINK_INSUFFICIENT,
                    severityScore = 88,
                    evidenceText = String.format(Locale.US, "平均下行 %.2f Mbps < 目标码率 %.1f Mbps", avgM, video.targetBitrateMbps),
                    adviceText = String.format(
                        Locale.US,
                        "实测下行 %.2f Mbps 低于%s 推荐稳态 %.1f Mbps，可能触发 ABR 降档至 720P/480P 或启播超时。%s",
                        avgM, spec.app, video.targetBitrateMbps, wifiOrCellShiftAdvice(net),
                    ),
                )
            }
            if (video.stallCount > 0 || video.stallRatio > OttThresholds.VIDEO_STALL_RATIO_FAIR) {
                out += OttBottleneck(
                    kind = OttBottleneckKind.VIDEO_REBUFFERING,
                    severityScore = if (video.stallRatio > OttThresholds.VIDEO_STALL_RATIO_POOR) 90 else 75,
                    evidenceText = String.format(
                        Locale.US,
                        "播中卡顿 %d 次 · 卡顿时间占比 %.1f%% · 起播 %s",
                        video.stallCount, video.stallRatio * 100.0, fmtMs(video.firstFrameMs),
                    ),
                    adviceText = "缓冲池曾被播空并触发重缓冲；若在移动场景或隔墙 Wi-Fi 下看短剧，建议保持上行控制帧畅通并确保下行峰值余量 >= 2 倍码率。$netTail",
                )
            }
        }

        if (voice != null) {
            val upJit = voice.upFrameJitterP95Ms
            if (upJit != null && upJit > 45.0) {
                out += OttBottleneck(
                    kind = OttBottleneckKind.UPLINK_LIMITED,
                    severityScore = 72,
                    evidenceText = "上行语音帧 P95 抖动 ${upJit.toInt()} ms（超过 45 ms）",
                    adviceText = "上行 20ms 音频包排队抖动达 ${upJit.toInt()} ms，对方易听到断续；请避开 2.4 GHz 蓝牙/Wi-Fi 共信道干扰，并关闭省电限制后台并发流。",
                )
            }
            val delay = voice.effectiveOneWayDelayMs
            val lossPct = (voice.frameLossRate ?: 0.0) * 100.0
            if ((delay != null && delay > OttThresholds.VOICE_DELAY_FAIR_MS) || lossPct > OttThresholds.VOICE_LOSS_FAIR_PCT) {
                out += OttBottleneck(
                    kind = OttBottleneckKind.VOICE_DELAY_EXCEEDED,
                    severityScore = if ((voice.mosScore ?: 5.0) < 3.5) 92 else 78,
                    evidenceText = String.format(
                        Locale.US,
                        "单向有效时延 %s · 丢帧率 %.2f%% · MOS=%s",
                        fmtMs(delay), lossPct, voice.mosScore?.let { String.format(Locale.US, "%.2f", it) } ?: "—",
                    ),
                    adviceText = "语音交互接近或超出 ITU-T 220ms 明显卡嘴边界；在微信/AI 语音场景中，优先使用干扰更小的 5 GHz Wi-Fi（信号 > -68 dBm）或 5G 专网覆盖区。",
                )
            }
        }

        return out
    }

    private fun buildRecommendations(
        spec: OttScenarioCatalog.OttScenarioSpec,
        grade: OttGrade,
        bottlenecks: List<OttBottleneck>,
        net: NetworkContextSnapshot?,
        aiChat: AiChatMetrics? = null,
        realModelApi: RealModelApiMetrics? = null,
    ): List<String> {
        val baseRecs = when {
            bottlenecks.isEmpty() && grade == OttGrade.NA -> listOf(
                "L1 公网边缘可达，但 L2 业务回放未产出有效指标，暂无完整体验评级；请检查探测节点连通性后重新测试。",
            )
            bottlenecks.isEmpty() -> {
                val ctxLabel = when {
                    net == null -> "当前链路"
                    net.transport == "WIFI" -> "当前 Wi-Fi（${net.wifiBandLabel ?: "无线"}${net.wifiRssiDbm?.let { " / $it dBm" } ?: ""}）"
                    net.transport == "CELLULAR" -> "当前${net.cellularGenLabel ?: "蜂窝"}链路"
                    else -> "当前 ${net.transport} 链路"
                }
                listOf(
                    "$ctxLabel 完全满足「${spec.app}·${spec.task}」流畅运行门槛（评级：${grade.label}），边缘可达性与业务抖动均处于优秀区间，可正常高画质/低时延使用。",
                )
            }
            else -> bottlenecks.take(3).map { it.adviceText }.distinct()
        }
        val l2Slow = (aiChat?.networkTtftP50Ms ?: 0.0) > OttThresholds.AI_TTFT_FAIR_MS
        val l3Slow = (realModelApi?.ttftMs ?: 0.0) > 2_500.0
        return if (l2Slow && l3Slow) {
            (baseRecs + "网络回放与真实模型首字同时偏慢，优先排查本地网络（见上方瓶颈）。").distinct()
        } else {
            baseRecs
        }
    }

    private fun buildHeadline(
        spec: OttScenarioCatalog.OttScenarioSpec,
        grade: OttGrade,
        score: Double?,
        bottlenecks: List<OttBottleneck>,
    ): String {
        val top = bottlenecks.firstOrNull()
        if (score == null) {
            return if (top == null) {
                "${spec.app}·${spec.task} L2 回放未完成（暂无综合评分）"
            } else {
                "${spec.app}·${spec.task} L2 回放未完成 · 首要瓶颈：${top.kind.title}"
            }
        }
        val scoreStr = "${score.toInt()} 分"
        return if (top == null) {
            "${spec.app}·${spec.task} 表现${grade.label}（$scoreStr），链路稳定"
        } else {
            "${spec.app}·${spec.task} ${grade.label}（$scoreStr）· 首要瓶颈：${top.kind.title}"
        }
    }

    fun summarizeCheckup(
        items: List<OttCheckupItem>,
        networkContext: NetworkContextSnapshot? = null,
    ): CheckupSummary {
        if (items.isEmpty()) {
            return CheckupSummary(
                overallGrade = OttGrade.NA,
                headline = "尚无体检结果",
                topRecommendations = emptyList(),
            )
        }
        val measured = items.mapNotNull { it.score }
        val overallGrade = if (measured.isEmpty()) {
            OttGrade.NA
        } else {
            // 总评结合平均分与最差项下限，避免单一关键场景瘫痪被均分掩盖
            val worst = measured.minOrNull() ?: 0.0
            val avg = measured.average()
            OttGrade.fromScore((avg * 0.7 + worst * 0.3))
        }
        val goodCount = items.count { it.grade == OttGrade.EXCELLENT || it.grade == OttGrade.GOOD }
        val poorItems = items.filter { it.grade == OttGrade.FAIR || it.grade == OttGrade.POOR }
        val headline = if (poorItems.isEmpty()) {
            "${items.size} 项 OTT 全场景完成：$goodCount 项良好以上，整体体验优秀"
        } else {
            val poorNames = poorItems.take(2).joinToString("、") { it.app }
            "${items.size} 项完成：$goodCount 项良好以上，$poorNames 存在体验短板"
        }
        val recs = ArrayList<String>()
        val topBottlenecks = items.mapNotNull { it.topBottleneck }.groupingBy { it }.eachCount()
            .entries.sortedByDescending { it.value }
        for ((kind, count) in topBottlenecks.take(3)) {
            val ctxHint = networkHintSuffix(networkContext)
            recs += when (kind) {
                OttBottleneckKind.EDGE_UNREACHABLE -> "共有 $count 项应用边缘节点存在建连失败，请检查 DNS 解析与 443 出向策略。$ctxHint"
                OttBottleneckKind.DNS_SLOW -> "有 $count 项应用首次 DNS 解析偏慢，建议启用低时延公共 DNS（如 223.5.5.5）。$ctxHint"
                OttBottleneckKind.EDGE_RTT_HIGH -> "有 $count 项应用公网边缘 RTT 偏高，${wifiOrCellShiftAdvice(networkContext)}"
                OttBottleneckKind.JITTER_HIGH -> "多场景监测到网络抖动偏大（$count 项），建议清理后台大流量占用并改用 5 GHz Wi-Fi。$ctxHint"
                OttBottleneckKind.DOWNLINK_INSUFFICIENT -> "视频下行吞吐不足影响 $count 项场景高码率起播，${wifiOrCellShiftAdvice(networkContext)}"
                OttBottleneckKind.VIDEO_REBUFFERING -> "短视频回放出现播中卡顿（$count 项），需提高下行稳定余量至 >= 3 Mbps。"
                OttBottleneckKind.VOICE_DELAY_EXCEEDED -> "实时语音单向有效时延或丢帧超标（$count 项），通话请优先保障低抖动 5 GHz/5G 信号。"
                OttBottleneckKind.STREAM_STALL -> "AI 对话流存在间歇停顿（$count 项），请排查无线边缘丢包或代理隧道转发延时。"
                OttBottleneckKind.UPLINK_LIMITED -> "上行发送速率或帧节奏抖动影响 $count 项交互体验，避免与大体积上行备份并发。"
                OttBottleneckKind.CONNECT_TLS_SLOW -> "冷建连握手耗偏大影响 $count 项切屏首字节，减少中途代理跳数可明显改善。"
                OttBottleneckKind.MODEL_SIDE_SLOW -> "有 $count 项 AI 场景真实模型服务端推理排队偏慢，非本地网络问题。"
            }
        }
        return CheckupSummary(
            overallGrade = overallGrade,
            headline = headline,
            topRecommendations = recs.distinct().take(3),
        )
    }

    private fun wifiOrCellShiftAdvice(net: NetworkContextSnapshot?): String = when {
        net == null -> "建议优先对比 5 GHz Wi-Fi 与 5G 蜂窝直连表现。"
        net.transport == "WIFI" && net.wifiBandLabel?.contains("2.4") == true ->
            "当前为 2.4 GHz Wi-Fi（易受同频干扰），建议切换至路由器 5 GHz / 6 GHz 频段。"
        net.transport == "WIFI" && (net.wifiRssiDbm ?: 0) < -72 ->
            "当前 Wi-Fi 信号强度仅 ${net.wifiRssiDbm} dBm，穿墙衰减显著，建议靠近 AP 或切换蜂窝 5G。"
        net.transport == "CELLULAR" && net.cellularGenLabel != "5G" ->
            "当前蜂窝网络为 ${net.cellularGenLabel ?: "4G/弱网"}，建议移步 5G 良好覆盖区或接入稳定 5 GHz Wi-Fi。"
        net.transport == "VPN" ->
            "当前检测到 VPN 隧道激活，建议关闭非必要代理直连实测后再对照。"
        else -> "可尝试靠近主路由或对比蜂窝 5G 直连路径。"
    }

    private fun networkHintSuffix(net: NetworkContextSnapshot?): String {
        if (net == null) return ""
        return when (net.transport) {
            "WIFI" -> {
                val band = net.wifiBandLabel ?: "Wi-Fi"
                val rssi = net.wifiRssiDbm?.let { " / $it dBm" } ?: ""
                "（当前接入：$band$rssi）"
            }
            "CELLULAR" -> "（当前接入：${net.cellularGenLabel ?: "蜂窝数据"}）"
            else -> "（当前接入：${net.transport}）"
        }
    }

    private fun fmtMs(ms: Double?): String =
        if (ms == null || !ms.isFinite()) "—" else String.format(Locale.US, "%.1f ms", ms)

    private fun fmtMbps(mbps: Double?): String =
        if (mbps == null || !mbps.isFinite()) "—" else String.format(Locale.US, "%.2f Mbps", mbps)
}
