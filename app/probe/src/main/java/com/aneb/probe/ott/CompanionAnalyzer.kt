package com.aneb.probe.ott

import java.util.Locale
import kotlin.math.abs

/**
 * M4 陪测采样分析器（纯函数，JVM 可直接单测）：
 * 汇总前台切换真实 App 期间录得的整机总吞吐 + 边缘 TCP 建连 RTT。
 */
internal object CompanionAnalyzer {

    fun summarize(
        spec: OttScenarioCatalog.OttScenarioSpec,
        packageName: String,
        durationSec: Int,
        samples: List<CompanionSamplePoint>,
    ): CompanionPassiveMetrics {
        val validRx = samples.mapNotNull { it.rxMbps?.takeIf { v -> v.isFinite() && v >= 0.0 } }
        val validTx = samples.mapNotNull { it.txMbps?.takeIf { v -> v.isFinite() && v >= 0.0 } }
        val validRtt = samples.mapNotNull { it.edgeTcpRttMs?.takeIf { v -> v.isFinite() && v >= 0.0 } }

        val disclosure = ClaimScopeLayer.COMPANION_PASSIVE.disclosure
        if (validRx.isEmpty()) {
            return CompanionPassiveMetrics(
                packageName = packageName,
                durationSec = durationSec,
                stallRiskHeadline = "未采到有效整机流量样本",
                advice = "采样期间未记录到有效整机下行增量，请确认目标应用处于活跃播放或对话状态。$disclosure",
                samples = samples,
            )
        }

        val rxP50 = OttEdgeProbe.percentile(validRx, 0.50)
        val rxP95 = OttEdgeProbe.percentile(validRx, 0.95)
        val txP50 = OttEdgeProbe.percentile(validTx, 0.50)
        val rttP50 = OttEdgeProbe.percentile(validRtt, 0.50)
        val rttP95 = OttEdgeProbe.percentile(validRtt, 0.95)
        val jitter = if (validRtt.size >= 2) {
            OttEdgeProbe.percentile(validRtt.zipWithNext { a, b -> abs(b - a) }, 0.50)
        } else null

        val (headline, bodyAdvice) = when (spec.category) {
            OttCategory.SHORT_VIDEO -> {
                val target = (spec.simulation as? OttScenarioCatalog.SimulationSpec.ShortVideo)?.targetBitrateMbps ?: 2.5
                val r50 = rxP50 ?: 0.0
                when {
                    r50 < target -> {
                        val h = String.format(
                            Locale.US,
                            "整机下行 P50 %.2f Mbps < 目标码率 %.1f Mbps，存在卡顿 / 降档风险",
                            r50,
                            target,
                        )
                        val rttNote = if ((rttP95 ?: 0.0) > 150.0) {
                            "同时边缘 TCP RTT P95 达 ${rttP95!!.toInt()} ms，切屏冷启动易等待。"
                        } else {
                            "建议切换到带宽更稳定的 5 GHz Wi-Fi 或 5G 频段。"
                        }
                        h to "$h。$rttNote"
                    }
                    (rttP95 ?: 0.0) > 150.0 -> {
                        val h = "边缘 TCP RTT P95 ${rttP95!!.toInt()} ms 偏高，切屏起播可能偶发等待"
                        h to "$h，但整机吞吐（P50 ${String.format(Locale.US, "%.2f", r50)} Mbps）满足目标码率。"
                    }
                    else -> {
                        "陪测期间整机下行与公网边缘响应平稳" to
                            String.format(Locale.US, "整机下行 P50 %.2f Mbps 高于目标 %.1f Mbps 且边缘 RTT 稳定。", r50, target)
                    }
                }
            }
            OttCategory.AI_CHAT -> {
                if ((rttP95 ?: 0.0) > 150.0 || (jitter ?: 0.0) > 30.0) {
                    val h = "首字等待偏长风险（边缘 RTT P95 ${rttP95?.toInt() ?: "—"} ms / 抖动 ${jitter?.toInt() ?: "—"} ms）"
                    h to "$h，建议排查同频干扰或代理隧道额外跳数。"
                } else {
                    "陪测期间整机流量与公网边缘响应平稳" to
                        "AI 对话陪测期间未见公网边缘握手高波动或高抖动风险。"
                }
            }
            OttCategory.LIVE_VOICE -> {
                val effDelay = VoiceQuality.effectiveOneWayDelayMs(rttP50, jitter)
                val mos = effDelay?.let { VoiceQuality.mosScore(VoiceQuality.rFactor(it, 0.0)) }
                val mosText = mos?.let { String.format(Locale.US, "%.2f", it) } ?: "—"
                val h = if ((effDelay ?: 0.0) > 200.0) {
                    "语音估算 MOS $mosText（基于边缘 TCP RTT 估算），单向时延偏高"
                } else {
                    "语音估算 MOS $mosText（基于边缘 TCP RTT 估算）"
                }
                val body = "陪测期边缘 TCP RTT P50=${rttP50?.let { String.format(Locale.US, "%.1f", it) } ?: "—"} ms，" +
                    "抖动=${jitter?.let { String.format(Locale.US, "%.1f", it) } ?: "—"} ms，$h。"
                h to body
            }
        }

        return CompanionPassiveMetrics(
            packageName = packageName,
            durationSec = durationSec,
            rxMbpsP50 = rxP50,
            rxMbpsP95 = rxP95,
            txMbpsP50 = txP50,
            edgeRttP50Ms = rttP50,
            edgeRttP95Ms = rttP95,
            edgeJitterMs = jitter,
            stallRiskHeadline = headline,
            advice = "$bodyAdvice $disclosure",
            samples = samples,
        )
    }
}
