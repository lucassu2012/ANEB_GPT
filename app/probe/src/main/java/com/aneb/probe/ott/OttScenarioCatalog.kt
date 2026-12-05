package com.aneb.probe.ott

import com.aneb.probe.engine.VideoStreamingEngine
import com.aneb.probe.net.RealtimeWire
import com.aneb.probe.ui.HomeAppScenario

/**
 * 公网 OTT 场景规格注册表（DeepSeek / 豆包文本 / 抖音 / 红果短剧 / 豆包语音 / 微信通话）。
 *
 * 边缘域名已于 2026-12-05 通过独立探测脚本核实 DNS + TCP:443 + TLS + HEAD（见 `scratch/verify_ott_edge_hosts.py`）：
 * - 剔除无法解析（`api.doubao.com`、`www.hongguoduanju.com`）、超时（`is.snssdk.com`）与
 *   非标准 HTTPS 端口复用协议（`long.weixin.qq.com` / `short.weixin.qq.com` 走腾讯专有 MMTLS）；
 * - 红果短剧使用字节跳动共用阅读/短剧公网边缘，并在 [edgeScopeNote] 明示「字节跳动共用边缘」。
 *
 * 仿真节拍参数为「参考节奏，待实测校准」，不冒充第三方 App 内部遥测。
 */
internal object OttScenarioCatalog {

    sealed interface SimulationSpec {
        /** AI 对话流参考节奏（待实测校准）：上传 prompt 后走 `/api/v1/stream` 逐 token 下行。 */
        data class AiChat(
            val rounds: Int,
            val promptBytesPerRound: Long,
            val tokensPerRound: Int,
            val rateTps: Double,
            val seedBase: Long,
            val targetBitrateMbps: Double,
            val calibrationNote: String,
        ) : SimulationSpec

        /** 短视频参考节奏：`/api/v1/download` + `/api/v1/echo` 物理门控缓冲池与 ABR。 */
        data class ShortVideo(
            val videoProfile: VideoStreamingEngine.VideoAppProfile,
            val targetBitrateMbps: Double,
            val calibrationNote: String,
        ) : SimulationSpec

        /** 实时语音参考节奏（待实测校准）：通过 `RealtimeWire.SessionPlan` 驱动 20ms 双向帧。 */
        data class Voice(
            val turnsCount: Int,
            val frameMs: Int,
            val uplinkFramesPerTurn: Int,
            val uplinkFrameBytes: Int,
            val responseWaitMs: Int,
            val downlinkFramesPerTurn: Int,
            val downlinkFrameBytes: Int,
            val targetBitrateMbps: Double,
            val calibrationNote: String,
        ) : SimulationSpec {
            fun buildSessionPlan(seed: Long): RealtimeWire.SessionPlan = RealtimeWire.SessionPlan(
                sessionId = "ott-voice-$seed",
                seed = seed,
                setupMs = 200.0,
                frameMs = frameMs,
                turns = (0 until turnsCount).map { idx ->
                    RealtimeWire.TurnPlan(
                        turnId = "turn-${idx + 1}",
                        turnIndex = idx,
                        startAfterPreviousMs = if (idx == 0) 0 else 250,
                        uplinkFrames = uplinkFramesPerTurn,
                        uplinkFrameBytes = uplinkFrameBytes,
                        responseWaitMs = responseWaitMs,
                        plannedDownlinkFrames = downlinkFramesPerTurn,
                        downlinkFrameBytes = downlinkFrameBytes,
                        interrupted = false,
                    )
                },
            )
        }
    }

    data class OttScenarioSpec(
        val id: String,
        val homeScenario: HomeAppScenario,
        val app: String,
        val task: String,
        val category: OttCategory,
        val packageName: String,
        val edgeHosts: List<EdgeHost>,
        val edgeScopeNote: String? = null,
        val simulation: SimulationSpec,
        val estimatedDurationSec: Int,
    )

    val specs: List<OttScenarioSpec> = listOf(
        OttScenarioSpec(
            id = HomeAppScenario.DEEPSEEK_TEXT.name,
            homeScenario = HomeAppScenario.DEEPSEEK_TEXT,
            app = "DeepSeek",
            task = "文本问答",
            category = OttCategory.AI_CHAT,
            packageName = "com.deepseek.chat",
            edgeHosts = listOf(
                EdgeHost("chat.deepseek.com", role = "对话 Web 与长连接入口"),
                EdgeHost("api.deepseek.com", role = "模型推理与流式接口"),
                EdgeHost("cdn.deepseek.com", role = "前端与静态资源 CDN"),
            ),
            simulation = SimulationSpec.AiChat(
                rounds = 3,
                promptBytesPerRound = 4_096L,
                tokensPerRound = 520,
                rateTps = 36.0,
                seedBase = 10_301L,
                targetBitrateMbps = 0.5,
                calibrationNote = "参考节奏，待实测校准（深度思考+正文长流：3轮 × 4KB 上行 + 520tok @ 36 tok/s）",
            ),
            estimatedDurationSec = 48,
        ),
        OttScenarioSpec(
            id = HomeAppScenario.DOUBAO_TEXT.name,
            homeScenario = HomeAppScenario.DOUBAO_TEXT,
            app = "豆包",
            task = "文本问答",
            category = OttCategory.AI_CHAT,
            packageName = "com.larus.nova",
            edgeHosts = listOf(
                EdgeHost("www.doubao.com", role = "豆包对话主站入口"),
                EdgeHost("ark.cn-beijing.volces.com", role = "火山方舟模型推理边缘"),
                EdgeHost("lf-flow-web-cdn.doubao.com", role = "对话前端静态 CDN"),
            ),
            simulation = SimulationSpec.AiChat(
                rounds = 3,
                promptBytesPerRound = 3_072L,
                tokensPerRound = 380,
                rateTps = 55.0,
                seedBase = 10_302L,
                targetBitrateMbps = 0.6,
                calibrationNote = "参考节奏，待实测校准（快响应日常对话：3轮 × 3KB 上行 + 380tok @ 55 tok/s）",
            ),
            estimatedDurationSec = 26,
        ),
        OttScenarioSpec(
            id = HomeAppScenario.DOUYIN_SWIPE.name,
            homeScenario = HomeAppScenario.DOUYIN_SWIPE,
            app = "抖音",
            task = "上滑刷视频",
            category = OttCategory.SHORT_VIDEO,
            packageName = "com.ss.android.ugc.aweme",
            edgeHosts = listOf(
                EdgeHost("www.douyin.com", role = "抖音主站入口"),
                EdgeHost("aweme.snssdk.com", role = "短视频 Feed 接口网关"),
                EdgeHost("v3-dy-o.zjcdn.com", role = "视频媒体分片 CDN"),
            ),
            simulation = SimulationSpec.ShortVideo(
                videoProfile = VideoStreamingEngine.VideoAppProfile.DOUYIN,
                targetBitrateMbps = 2.5,
                calibrationNote = "基于 P40 Pro 抖音 1080P 实测拐点（起播 800ms · 稳态 >=2.0M · 6s 上滑切屏）",
            ),
            estimatedDurationSec = 44,
        ),
        OttScenarioSpec(
            id = HomeAppScenario.HONGGUO_PLAY.name,
            homeScenario = HomeAppScenario.HONGGUO_PLAY,
            app = "红果短剧",
            task = "选集播放",
            category = OttCategory.SHORT_VIDEO,
            packageName = "com.phoenix.read",
            edgeHosts = listOf(
                EdgeHost("reading.snssdk.com", role = "字节跳动共用阅读/短剧边缘 API", isSharedParentEdge = true),
                EdgeHost("novel.snssdk.com", role = "字节跳动共用内容分发边缘", isSharedParentEdge = true),
                EdgeHost("fanqienovel.com", role = "同系番茄短剧/小说主站边缘", isSharedParentEdge = true),
            ),
            edgeScopeNote = "字节跳动共用边缘",
            simulation = SimulationSpec.ShortVideo(
                videoProfile = VideoStreamingEngine.VideoAppProfile.HONGGUO,
                targetBitrateMbps = 1.8,
                calibrationNote = "参考节奏，待实测校准（1200ms 起播缓冲 · 720P 1.8M / 1080P 3.0M · 20s 选下一集）",
            ),
            estimatedDurationSec = 49,
        ),
        OttScenarioSpec(
            id = HomeAppScenario.DOUBAO_VOICE.name,
            homeScenario = HomeAppScenario.DOUBAO_VOICE,
            app = "豆包",
            task = "AI 语音对话",
            category = OttCategory.LIVE_VOICE,
            packageName = "com.larus.nova",
            edgeHosts = listOf(
                EdgeHost("www.doubao.com", role = "豆包主站入口"),
                EdgeHost("ark.cn-beijing.volces.com", role = "火山方舟语音/推理边缘"),
                EdgeHost("lf-flow-web-cdn.doubao.com", role = "客户端资源配置 CDN"),
            ),
            simulation = SimulationSpec.Voice(
                turnsCount = 4,
                frameMs = 20,
                uplinkFramesPerTurn = 150, // 3s 讲话 @ 64kbps (160B / 20ms)
                uplinkFrameBytes = 160,
                responseWaitMs = 700,
                downlinkFramesPerTurn = 200, // 4s AI 回复 @ 64kbps
                downlinkFrameBytes = 160,
                targetBitrateMbps = 0.064,
                calibrationNote = "参考节奏，待实测校准（4 轮 3s 上行 + 700ms 思考等待 + 4s 下行语音）",
            ),
            estimatedDurationSec = 36,
        ),
        OttScenarioSpec(
            id = HomeAppScenario.WECHAT_CALL.name,
            homeScenario = HomeAppScenario.WECHAT_CALL,
            app = "微信",
            task = "一对一语音通话",
            category = OttCategory.LIVE_VOICE,
            packageName = "com.tencent.mm",
            edgeHosts = listOf(
                // 注：long/short.weixin.qq.com 为 443 端口专有 MMTLS 协议，标准 HTTPS HEAD 会遭遇 EOF，
                // 因此公网边缘层采用已核实 TLS 1.3 的 HTTPS 入口。
                EdgeHost("weixin.qq.com", role = "微信公网主站与证书边缘"),
                EdgeHost("dns.weixin.qq.com", role = "微信 HTTPDNS 接入调度边缘"),
                EdgeHost("wx.qq.com", role = "微信交互/信令服务边缘"),
            ),
            simulation = SimulationSpec.Voice(
                turnsCount = 12,
                frameMs = 20,
                uplinkFramesPerTurn = 75, // 1.5s @ 24kbps (60B / 20ms)
                uplinkFrameBytes = 60,
                responseWaitMs = 0,
                downlinkFramesPerTurn = 75, // 1.5s @ 24kbps 交替通话
                downlinkFrameBytes = 60,
                targetBitrateMbps = 0.024,
                calibrationNote = "参考节奏，待实测校准（12 轮 24kbps 双向交替通话，每轮 1.5s 帧流）",
            ),
            estimatedDurationSec = 42,
        ),
    )

    fun specFor(scenario: HomeAppScenario): OttScenarioSpec =
        specs.first { it.homeScenario == scenario }

    fun specForId(id: String): OttScenarioSpec? =
        specs.firstOrNull { it.id == id }
}
