package com.aneb.probe.ott

/**
 * OTT 全场景分层阈值与分段线性评分曲线。
 *
 * 阈值依据：
 * - L1 边缘探测：基于国内主流公网云边实测健康基线（首次 DNS <= 50ms、TCP <= 60ms、TLS <= 90ms、热 RTT <= 60ms）；
 * - L2 短视频：抖音直接复用 `BusinessExperienceEvaluator` P40 实机校准拐点（1080P 起播 800ms / 稳态 >= 2.5Mbps）；
 *   红果短剧按 720P 1.8Mbps / 1080P 3.0Mbps、1200ms 起播缓冲设置对照门限；
 * - L2 语音：遵循 ITU-T G.107（单向有效时延 <= 150ms 优良、> 320ms 明显恶化；MOS >= 4.1 清晰）。
 */
internal object OttThresholds {

    // ── L1 边缘探测门限 ─────────────────────────────────────────────────
    const val EDGE_DNS_GOOD_MS = 50.0
    const val EDGE_DNS_FAIR_MS = 120.0
    const val EDGE_DNS_POOR_MS = 220.0

    const val EDGE_TCP_GOOD_MS = 60.0
    const val EDGE_TCP_POOR_MS = 180.0

    const val EDGE_TLS_GOOD_MS = 90.0
    const val EDGE_TLS_POOR_MS = 250.0

    const val EDGE_WARM_RTT_GOOD_MS = 60.0
    const val EDGE_WARM_RTT_FAIR_MS = 120.0
    const val EDGE_WARM_RTT_POOR_MS = 200.0

    const val EDGE_JITTER_GOOD_MS = 15.0
    const val EDGE_JITTER_FAIR_MS = 35.0
    const val EDGE_JITTER_POOR_MS = 70.0

    // ── L2 AI 对话流门限 ────────────────────────────────────────────────
    const val AI_TTFT_GOOD_MS = 300.0
    const val AI_TTFT_FAIR_MS = 700.0
    const val AI_TTFT_POOR_MS = 1_300.0

    const val AI_ITL_P95_GOOD_MS = 120.0
    const val AI_ITL_P95_FAIR_MS = 250.0
    const val AI_ITL_P95_POOR_MS = 500.0

    const val AI_STALL_GOOD_COUNT = 0.0
    const val AI_STALL_FAIR_COUNT = 1.0
    const val AI_STALL_POOR_COUNT = 4.0

    const val AI_RATE_RATIO_GOOD = 0.85
    const val AI_RATE_RATIO_FAIR = 0.65
    const val AI_RATE_RATIO_POOR = 0.40

    // ── L2 短视频门限 ───────────────────────────────────────────────────
    const val DOUYIN_FIRST_FRAME_GOOD_MS = 900.0
    const val DOUYIN_FIRST_FRAME_FAIR_MS = 1_500.0
    const val DOUYIN_FIRST_FRAME_POOR_MS = 2_400.0

    const val HONGGUO_FIRST_FRAME_GOOD_MS = 1_200.0
    const val HONGGUO_FIRST_FRAME_FAIR_MS = 2_000.0
    const val HONGGUO_FIRST_FRAME_POOR_MS = 3_200.0

    const val VIDEO_STALL_RATIO_GOOD = 0.0
    const val VIDEO_STALL_RATIO_FAIR = 0.02
    const val VIDEO_STALL_RATIO_POOR = 0.08

    const val DOUYIN_MBPS_GOOD = 3.0
    const val DOUYIN_MBPS_FAIR = 2.0
    const val DOUYIN_MBPS_POOR = 1.0

    const val HONGGUO_MBPS_GOOD = 2.4
    const val HONGGUO_MBPS_FAIR = 1.8
    const val HONGGUO_MBPS_POOR = 0.9

    // ── L2 实时语音门限 ─────────────────────────────────────────────────
    const val VOICE_MOS_GOOD = 4.1
    const val VOICE_MOS_FAIR = 3.6
    const val VOICE_MOS_POOR = 3.0

    const val VOICE_DELAY_GOOD_MS = 150.0
    const val VOICE_DELAY_FAIR_MS = 220.0
    const val VOICE_DELAY_POOR_MS = 320.0

    const val VOICE_DOWN_JIT_GOOD_MS = 25.0
    const val VOICE_DOWN_JIT_FAIR_MS = 50.0
    const val VOICE_DOWN_JIT_POOR_MS = 90.0

    const val VOICE_LOSS_GOOD_PCT = 0.5
    const val VOICE_LOSS_FAIR_PCT = 2.0
    const val VOICE_LOSS_POOR_PCT = 5.0

    // ── L3 真实模型 API 辅助分级门限（不进入 L1+L2 综合评分）────────────────
    const val L3_TTFT_GOOD_MS = 1_200.0
    const val L3_TTFT_FAIR_MS = 2_500.0
    const val L3_TTFT_POOR_MS = 5_000.0

    const val L3_TPS_GOOD = 30.0
    const val L3_TPS_FAIR = 15.0
    const val L3_TPS_POOR = 8.0

    /**
     * 越低越优的分段线性评分（0..100）：
     * - `<= good`: 85..100
     * - `good..fair`: 55..85
     * - `fair..poor`: 20..55
     * - `> poor`: 0..20 线性衰减
     */
    fun scoreLowerBetter(
        value: Double?,
        good: Double,
        fair: Double,
        poor: Double,
    ): Double? {
        if (value == null || !value.isFinite()) return null
        val v = value.coerceAtLeast(0.0)
        return when {
            v <= good -> {
                if (good <= 0.0) 100.0
                else (100.0 - (v / good) * 15.0).coerceIn(85.0, 100.0)
            }
            v <= fair -> lerp(v, good, fair, 85.0, 55.0)
            v <= poor -> lerp(v, fair, poor, 55.0, 20.0)
            else -> {
                val tail = (v - poor) / (poor - fair).coerceAtLeast(1.0)
                (20.0 - tail * 20.0).coerceIn(0.0, 20.0)
            }
        }
    }

    /**
     * 越高越优的分段线性评分（0..100）：
     * - `>= good`: 85..100
     * - `fair..good`: 55..85
     * - `poor..fair`: 20..55
     * - `< poor`: 0..20
     */
    fun scoreHigherBetter(
        value: Double?,
        good: Double,
        fair: Double,
        poor: Double,
    ): Double? {
        if (value == null || !value.isFinite()) return null
        return when {
            value >= good -> {
                val headroom = ((value - good) / (good - fair).coerceAtLeast(0.01)).coerceIn(0.0, 1.0)
                85.0 + headroom * 15.0
            }
            value >= fair -> lerp(value, fair, good, 55.0, 85.0)
            value >= poor -> lerp(value, poor, fair, 20.0, 55.0)
            else -> ((value / poor.coerceAtLeast(0.01)) * 20.0).coerceIn(0.0, 20.0)
        }
    }

    private fun lerp(x: Double, x0: Double, x1: Double, y0: Double, y1: Double): Double {
        if (x1 == x0) return y0
        val t = ((x - x0) / (x1 - x0)).coerceIn(0.0, 1.0)
        return y0 + t * (y1 - y0)
    }
}
