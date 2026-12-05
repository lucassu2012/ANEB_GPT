package com.aneb.probe.ott

import kotlin.math.max

/**
 * ITU-T G.107 简化 E-model 语音通话主观质量（R 因子与 MOS）估算器。
 *
 * 口径说明：
 * - 单向有效时延 `effectiveOneWayDelayMs` = `RTT / 2 + 编解码算法时延 (20 ms) + 抖动缓冲 max(20 ms, 2 * 下行抖动 P95)`；
 * - 简化 E-model 假设现代宽带 Opus/AAC-ELD 编码基准（`R0 = 93.2`，无设备端 `Ie = 0`、`Bpl = 4.3`）；
 * - 任一核心输入缺失时返回 `null`（R-10 诚实缺席）。
 */
internal object VoiceQuality {

    const val CODEC_ALGO_DELAY_MS = 20.0
    const val MIN_JITTER_BUFFER_MS = 20.0
    private const val G107_R0 = 93.2
    private const val G107_KNEE_MS = 177.3
    private const val G107_BPL = 4.3

    fun effectiveOneWayDelayMs(
        rttP50Ms: Double?,
        downJitterP95Ms: Double?,
    ): Double? {
        if (rttP50Ms == null || !rttP50Ms.isFinite() || rttP50Ms < 0.0) return null
        val safeJitter = downJitterP95Ms?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0
        val jitterBufferMs = max(MIN_JITTER_BUFFER_MS, 2.0 * safeJitter)
        return rttP50Ms / 2.0 + CODEC_ALGO_DELAY_MS + jitterBufferMs
    }

    fun rFactor(
        effectiveOneWayDelayMs: Double,
        lossRatePct: Double,
    ): Double {
        if (!effectiveOneWayDelayMs.isFinite() || !lossRatePct.isFinite()) return 0.0
        val d = effectiveOneWayDelayMs.coerceAtLeast(0.0)
        val id = 0.024 * d + 0.11 * max(0.0, d - G107_KNEE_MS)
        val loss = lossRatePct.coerceIn(0.0, 100.0)
        val ieEff = if (loss <= 0.0) 0.0 else 95.0 * (loss / (loss + G107_BPL))
        return (G107_R0 - id - ieEff).coerceIn(0.0, 100.0)
    }

    fun mosScore(rFactor: Double): Double = when {
        !rFactor.isFinite() || rFactor <= 0.0 -> 1.0
        rFactor >= 100.0 -> 4.5
        else -> (1.0 + 0.035 * rFactor + rFactor * (rFactor - 60.0) * (100.0 - rFactor) * 7.0e-6)
            .coerceIn(1.0, 4.5)
    }
}
