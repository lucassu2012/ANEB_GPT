package com.aneb.probe.ott

import kotlinx.serialization.Serializable

/**
 * OTT 测量三层口径标记（写死于数据结构与 UI 角标，禁止混称）：
 * - [EDGE_REAL]：对目标 App 真实公网边缘主机实测 DNS / TCP / TLS / TTFB；
 * - [TRAFFIC_REPLAY]：按该 App 典型业务流量形态在 ANEB 节点回放（非第三方 App 服务器）；
 * - [REAL_MODEL_API]：仅当用户自填 DeepSeek / 豆包 Key 时对官方开放 API 发起实测；
 * - [COMPANION_PASSIVE]：用户亲自操作第三方 App 时后台采样整机吞吐与边缘时延。
 */
@Serializable
enum class ClaimScopeLayer(val badge: String, val disclosure: String) {
    EDGE_REAL("边缘实测", "对目标 App 真实公网域名测 DNS / TCP / TLS / 首字节时延"),
    TRAFFIC_REPLAY("流量回放", "按该 App 典型流量形态在 ANEB 节点回放，非第三方 App 服务器实测"),
    REAL_MODEL_API("真实 API", "使用用户自填 API Key 实测官方开放流式接口"),
    COMPANION_PASSIVE("陪测采样", "整机全部进程流量合计（含后台），非该 App 专属"),
}

@Serializable
enum class OttCategory(val title: String) {
    AI_CHAT("AI 应用"),
    SHORT_VIDEO("短视频"),
    LIVE_VOICE("实时语音"),
}

@Serializable
enum class EdgeHostStatus {
    OK,
    RST,
    TIMEOUT,
    DNS_FAIL,
    ERROR,
    UNPROBED,
}

@Serializable
data class EdgeHost(
    val host: String,
    val port: Int = 443,
    val role: String,
    val isSharedParentEdge: Boolean = false,
)

@Serializable
data class EdgeHostResult(
    val host: String,
    val role: String,
    val isSharedParentEdge: Boolean = false,
    val status: EdgeHostStatus,
    val httpCode: Int? = null,
    /** 仅首条冷连接记录的首次解析耗时（ms）；R-10 缺失记 null。 */
    val firstDnsMs: Double? = null,
    val tcpMsP50: Double? = null,
    val tlsMsP50: Double? = null,
    val coldTtfbP50Ms: Double? = null,
    val coldTtfbP95Ms: Double? = null,
    val warmRttP50Ms: Double? = null,
    val warmRttP95Ms: Double? = null,
    val coldSamplesOk: Int = 0,
    val warmSamplesOk: Int = 0,
    val note: String? = null,
)

@Serializable
data class EdgeProbeSummary(
    val hosts: List<EdgeHostResult>,
    val reachableCount: Int,
    val totalCount: Int,
    val firstDnsMs: Double? = null,
    val tcpMsP50: Double? = null,
    val tlsMsP50: Double? = null,
    val coldTtfbP50Ms: Double? = null,
    val warmRttP50Ms: Double? = null,
    val warmRttP95Ms: Double? = null,
    val warmJitterMs: Double? = null,
    val sharedParentEdge: Boolean = false,
)

@Serializable
data class AiChatMetrics(
    val roundsCompleted: Int,
    val roundsPlanned: Int,
    val uploadMsMedian: Double? = null,
    val uploadMbps: Double? = null,
    val networkTtftP50Ms: Double? = null,
    val itlMedianMs: Double? = null,
    val itlP95Ms: Double? = null,
    val stallCount: Int = 0,
    val actualRateTps: Double? = null,
    val targetRateTps: Double = 0.0,
    val rateAchievementRatio: Double? = null,
    val recentItlSamplesMs: List<Double> = emptyList(),
)

@Serializable
data class VideoStreamMetrics(
    val avgMbps: Double? = null,
    val peakMbps: Double? = null,
    val rttP50Ms: Double? = null,
    val jitterMs: Double? = null,
    val lossRate: Double = 0.0,
    val firstFrameMs: Double? = null,
    val avgSwipeTtffMs: Double? = null,
    val stallCount: Int = 0,
    val totalStallMs: Long = 0L,
    val stallRatio: Double = 0.0,
    val swipeCount: Int = 0,
    val dominantTierLabel: String = "—",
    val targetBitrateMbps: Double = 2.5,
)

@Serializable
data class VoiceCallMetrics(
    val rttP50Ms: Double? = null,
    val networkJitterMs: Double? = null,
    val upFrameJitterP95Ms: Double? = null,
    val downFrameJitterP95Ms: Double? = null,
    val mouthEarProxyMs: Double? = null,
    val ttfbP50Ms: Double? = null,
    val maxFrameGapMs: Double? = null,
    val framesSent: Int = 0,
    val framesRecv: Int = 0,
    val plannedDownlinkFrames: Int = 0,
    val frameLossRate: Double? = null,
    val effectiveOneWayDelayMs: Double? = null,
    val eModelRFactor: Double? = null,
    val mosScore: Double? = null,
)

@Serializable
data class RealModelApiMetrics(
    val presetId: String,
    val model: String,
    val ttftMs: Double? = null,
    val tokensPerSec: Double? = null,
    val stallCount: Int = 0,
    val statusNote: String? = null,
    val itlMedianMs: Double? = null,
    val itlP95Ms: Double? = null,
    val httpCode: Int? = null,
    val outputTokens: Int? = null,
)

@Serializable
data class CompanionSamplePoint(
    val elapsedSec: Int,
    val rxMbps: Double? = null,
    val txMbps: Double? = null,
    val edgeTcpRttMs: Double? = null,
)

@Serializable
data class CompanionPassiveMetrics(
    val packageName: String,
    val durationSec: Int,
    val rxMbpsP50: Double? = null,
    val rxMbpsP95: Double? = null,
    val txMbpsP50: Double? = null,
    val edgeRttP50Ms: Double? = null,
    val edgeRttP95Ms: Double? = null,
    val edgeJitterMs: Double? = null,
    val stallRiskHeadline: String,
    val advice: String,
    val samples: List<CompanionSamplePoint> = emptyList(),
)

@Serializable
data class NetworkContextSnapshot(
    /** WIFI / CELLULAR / VPN / ETHERNET / UNKNOWN */
    val transport: String,
    val wifiBandLabel: String? = null,
    val wifiRssiDbm: Int? = null,
    val cellularGenLabel: String? = null,
    val linkDownKbps: Int? = null,
    val linkUpKbps: Int? = null,
)

@Serializable
enum class OttGrade(val label: String) {
    EXCELLENT("优秀"),
    GOOD("良好"),
    FAIR("一般"),
    POOR("较差"),
    NA("NA"),
    ;

    companion object {
        fun fromScore(score: Double?): OttGrade = when {
            score == null || !score.isFinite() -> NA
            score >= 85.0 -> EXCELLENT
            score >= 70.0 -> GOOD
            score >= 55.0 -> FAIR
            else -> POOR
        }
    }
}

@Serializable
data class OttKpiRow(
    val id: String,
    val name: String,
    val valueText: String,
    val thresholdText: String,
    val grade: OttGrade,
    val scopeLayer: ClaimScopeLayer,
)

@Serializable
enum class OttBottleneckKind(val title: String) {
    EDGE_UNREACHABLE("边缘节点不可达"),
    DNS_SLOW("首次 DNS 解析偏慢"),
    CONNECT_TLS_SLOW("TCP 建连 / TLS 握手偏慢"),
    EDGE_RTT_HIGH("服务边缘时延偏高"),
    JITTER_HIGH("网络抖动 / 排队膨胀明显"),
    DOWNLINK_INSUFFICIENT("下行吞吐不足"),
    UPLINK_LIMITED("上行吞吐受限"),
    STREAM_STALL("AI 流式吐字停顿"),
    VIDEO_REBUFFERING("视频播中卡顿偏多"),
    VOICE_DELAY_EXCEEDED("语音单向时延或丢帧超标"),
    MODEL_SIDE_SLOW("模型服务端排队 / 推理偏慢"),
}

@Serializable
data class OttBottleneck(
    val kind: OttBottleneckKind,
    val severityScore: Int, // 1..100 影响权重
    val evidenceText: String,
    val adviceText: String,
)

@Serializable
data class OttScenarioResult(
    val resultId: String,
    val scenarioId: String,
    val app: String,
    val task: String,
    val category: OttCategory,
    val startedAtEpochMs: Long,
    val finishedAtEpochMs: Long,
    val nodeLabel: String,
    val serverBase: String,
    val edgeScopeNote: String? = null,
    val score: Double? = null,
    val grade: OttGrade = OttGrade.NA,
    val headline: String,
    val networkContext: NetworkContextSnapshot? = null,
    val edge: EdgeProbeSummary,
    val aiChat: AiChatMetrics? = null,
    val video: VideoStreamMetrics? = null,
    val voice: VoiceCallMetrics? = null,
    val realModelApi: RealModelApiMetrics? = null,
    val realModelApiNote: String? = null,
    val companion: CompanionPassiveMetrics? = null,
    val kpis: List<OttKpiRow> = emptyList(),
    val bottlenecks: List<OttBottleneck> = emptyList(),
    val recommendations: List<String> = emptyList(),
    val disclaimer: String,
    val cancelled: Boolean = false,
    val error: String? = null,
)

enum class OttRunStage(val label: String) {
    EDGE_PROBE("L1 边缘实测"),
    TRAFFIC_REPLAY("L2 业务流量回放"),
    REAL_MODEL_API("L3 真实模型 API"),
    DIAGNOSIS("诊断评分"),
    COMPLETED("已完成"),
}

data class OttLiveProgress(
    val scenarioId: String,
    val app: String,
    val task: String,
    val category: OttCategory,
    val stage: OttRunStage,
    val fraction: Float,
    val statusDetail: String,
    val edgeHostResults: List<EdgeHostResult> = emptyList(),
    val liveItlSamplesMs: List<Double> = emptyList(),
    val liveThroughputSamplesMbps: List<Double> = emptyList(),
    val liveRttSamplesMs: List<Double> = emptyList(),
    val liveVoiceIntervalsMs: List<Double> = emptyList(),
    val activeMetricsNote: String? = null,
    val finalResult: OttScenarioResult? = null,
)

@Serializable
data class OttCheckupItem(
    val scenarioId: String,
    val app: String,
    val task: String,
    val category: OttCategory,
    val grade: OttGrade,
    val score: Double? = null,
    val oneLiner: String,
    val resultId: String? = null,
    val topBottleneck: OttBottleneckKind? = null,
)

data class OttCheckupProgress(
    val completedCount: Int,
    val totalCount: Int,
    val activeScenarioIndex: Int?,
    val activeProgress: OttLiveProgress? = null,
    val items: List<OttCheckupItem> = emptyList(),
    val overallGrade: OttGrade = OttGrade.NA,
    val overallHeadline: String = "",
    val topRecommendations: List<String> = emptyList(),
    val completed: Boolean = false,
)
