package com.aneb.probe.ott

import com.aneb.probe.apiprobe.ApiKeyStore
import com.aneb.probe.apiprobe.ApiProbe
import com.aneb.probe.apiprobe.LlmProvider
import com.aneb.probe.ui.HomeAppScenario
import java.net.URI

/**
 * 内存态 L3 真实模型 API 实测目标（禁止 @Serializable，禁止写入结果或日志）。
 */
internal data class RealModelApiTarget(
    val presetId: String,
    val displayName: String,
    val config: ApiProbe.Config,
) {
    override fun toString(): String =
        "RealModelApiTarget(presetId=$presetId, displayName=$displayName, baseUrl=${config.baseUrl}, model=${config.model}, key=***REDACTED***)"
}

/**
 * L3 可选真实模型 API 解析与指标换算工具（仅在用户已配置匹配 Key 时执行）。
 */
internal object OttRealModelApi {

    fun matchPresetId(
        scenario: HomeAppScenario,
        provider: LlmProvider,
        baseUrl: String,
    ): String? {
        if (provider != LlmProvider.OPENAI_COMPAT) return null
        val host = runCatching { URI(baseUrl.trim()).host?.lowercase() }.getOrNull() ?: return null
        return when (scenario) {
            HomeAppScenario.DEEPSEEK_TEXT ->
                if (host == "deepseek.com" || host.endsWith(".deepseek.com")) "deepseek" else null
            HomeAppScenario.DOUBAO_TEXT ->
                if (host == "volces.com" || host.endsWith(".volces.com")) "doubao_ark" else null
            else -> null
        }
    }

    fun resolveTarget(
        spec: OttScenarioCatalog.OttScenarioSpec,
        store: ApiKeyStore,
    ): RealModelApiTarget? {
        val key = store.apiKey() ?: return null
        val base = store.effectiveBaseUrl()
        val presetId = matchPresetId(spec.homeScenario, store.provider, base) ?: return null
        val displayName = when (presetId) {
            "deepseek" -> "DeepSeek 官方 API"
            "doubao_ark" -> "豆包（火山方舟）API"
            else -> spec.app
        }
        return RealModelApiTarget(
            presetId = presetId,
            displayName = displayName,
            config = ApiProbe.Config(
                provider = store.provider,
                baseUrl = base,
                model = store.effectiveModel(),
                apiKey = key,
            ),
        )
    }

    fun metricsFrom(
        presetId: String,
        model: String,
        ttftMs: Double?,
        itlMedianMs: Double?,
        itlP95Ms: Double?,
        tokenEventCount: Int,
        totalMs: Double?,
        httpCode: Int?,
        outputTokens: Int?,
        error: String?,
    ): RealModelApiMetrics {
        val tps = if (tokenEventCount >= 2 && totalMs != null && ttftMs != null && totalMs.isFinite() && ttftMs.isFinite()) {
            val genSec = (totalMs - ttftMs) / 1_000.0
            if (genSec > 0.05) (tokenEventCount - 1) / genSec else null
        } else null
        val statusNote = error ?: httpCode?.let { "HTTP $it" }
        return RealModelApiMetrics(
            presetId = presetId,
            model = model,
            ttftMs = ttftMs,
            tokensPerSec = tps,
            itlMedianMs = itlMedianMs,
            itlP95Ms = itlP95Ms,
            httpCode = httpCode,
            outputTokens = outputTokens,
            statusNote = statusNote,
        )
    }

    fun unconfiguredNote(spec: OttScenarioCatalog.OttScenarioSpec): String {
        val presetName = if (spec.homeScenario == HomeAppScenario.DEEPSEEK_TEXT) "DeepSeek" else "豆包（火山方舟）"
        return "未配置与 ${spec.app} 匹配的 API Key，L3 真实模型 API 未执行。可在 设置 → API 探针 选择「$presetName」预置并填写你自己的 Key。"
    }
}
