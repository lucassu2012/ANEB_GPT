package com.aneb.probe.ott

import com.aneb.probe.apiprobe.ApiKeyRedactor
import com.aneb.probe.apiprobe.LlmProvider
import com.aneb.probe.ui.HomeAppScenario
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OttRealModelApiTest {

    @Test
    fun matchPresetIdCoversExactHostAndProviderBoundaries() {
        assertEquals(
            "deepseek",
            OttRealModelApi.matchPresetId(HomeAppScenario.DEEPSEEK_TEXT, LlmProvider.OPENAI_COMPAT, "https://api.deepseek.com/v1"),
        )
        assertEquals(
            "doubao_ark",
            OttRealModelApi.matchPresetId(HomeAppScenario.DOUBAO_TEXT, LlmProvider.OPENAI_COMPAT, "https://ark.cn-beijing.volces.com/api/v3"),
        )
        assertNull(
            OttRealModelApi.matchPresetId(HomeAppScenario.DEEPSEEK_TEXT, LlmProvider.OPENAI_COMPAT, "https://api.moonshot.cn/v1"),
        )
        assertNull(
            OttRealModelApi.matchPresetId(HomeAppScenario.DEEPSEEK_TEXT, LlmProvider.ANTHROPIC, "https://api.deepseek.com/v1"),
        )
        assertNull(
            OttRealModelApi.matchPresetId(HomeAppScenario.DOUYIN_SWIPE, LlmProvider.OPENAI_COMPAT, "https://api.deepseek.com/v1"),
        )
        assertNull(
            OttRealModelApi.matchPresetId(HomeAppScenario.DEEPSEEK_TEXT, LlmProvider.OPENAI_COMPAT, "not a valid uri :::"),
        )
    }

    @Test
    fun metricsFromComputesTokensPerSecAndRespectsRedaction() {
        val m = OttRealModelApi.metricsFrom(
            presetId = "deepseek",
            model = "deepseek-chat",
            ttftMs = 600.0,
            itlMedianMs = 30.0,
            itlP95Ms = 75.0,
            tokenEventCount = 41,
            totalMs = 1_600.0, // generation window = 1.0s -> 40/1.0 = 40.0 tok/s
            httpCode = 200,
            outputTokens = 41,
            error = null,
        )
        assertEquals(40.0, m.tokensPerSec!!, 1e-3)
        assertEquals("HTTP 200", m.statusNote)

        val tooShort = OttRealModelApi.metricsFrom(
            presetId = "deepseek",
            model = "deepseek-chat",
            ttftMs = 500.0,
            itlMedianMs = null,
            itlP95Ms = null,
            tokenEventCount = 5,
            totalMs = 520.0, // 0.02s <= 0.05s guard
            httpCode = 200,
            outputTokens = 5,
            error = null,
        )
        assertNull(tooShort.tokensPerSec)

        val secret = "sk-test-SECRET"
        val redactedErr = ApiKeyRedactor.redact("http 401 invalid bearer $secret", secret)
        val errMetrics = OttRealModelApi.metricsFrom(
            presetId = "deepseek",
            model = "deepseek-chat",
            ttftMs = null,
            itlMedianMs = null,
            itlP95Ms = null,
            tokenEventCount = 0,
            totalMs = null,
            httpCode = 401,
            outputTokens = null,
            error = redactedErr,
        )
        val encoded = Json.encodeToString(errMetrics)
        assertNotNull(encoded)
        assertFalse(encoded.contains(secret))
    }
}
