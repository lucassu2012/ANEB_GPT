package com.aneb.probe.ui.ott

import android.content.Context
import com.aneb.probe.apiprobe.ApiKeyStore
import com.aneb.probe.net.ReachabilityProbe
import com.aneb.probe.ott.OttCheckupProgress
import com.aneb.probe.ott.OttLiveProgress
import com.aneb.probe.ott.OttRealModelApi
import com.aneb.probe.ott.OttRunner
import com.aneb.probe.ott.OttScenarioCatalog
import com.aneb.probe.ott.OttScenarioResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class OttSessionMode {
    SINGLE,
    CHECKUP,
}

internal data class OttSessionState(
    val running: Boolean = false,
    val mode: OttSessionMode = OttSessionMode.SINGLE,
    val scenarioId: String? = null,
    val progress: OttLiveProgress? = null,
    val checkup: OttCheckupProgress? = null,
    val finalResult: OttScenarioResult? = null,
    val error: String? = null,
)

/**
 * Activity 作用域 OTT 测试会话控制器：协调节点解析、网络上下文抓取、执行状态流与取消清理。
 */
internal class OttSessionController(
    private val scope: CoroutineScope,
    private val runner: OttRunner,
    private val appContext: Context,
) {
    private val _state = MutableStateFlow(OttSessionState())
    val state: StateFlow<OttSessionState> = _state.asStateFlow()

    private var activeJob: Job? = null

    fun startScenario(
        spec: OttScenarioCatalog.OttScenarioSpec,
        serverUrl: String,
        nodeLabel: String,
    ) {
        if (_state.value.running) return
        activeJob?.cancel()
        _state.value = OttSessionState(
            running = true,
            mode = OttSessionMode.SINGLE,
            scenarioId = spec.id,
        )
        activeJob = scope.launch {
            try {
                val netCtx = OttRunner.captureNetworkContext(appContext)
                val targetBase = resolveMeasureBase(serverUrl)
                val l3Target = withContext(Dispatchers.IO) {
                    val store = ApiKeyStore(appContext)
                    OttRealModelApi.resolveTarget(spec, store)
                }
                runner.runScenario(spec, targetBase, nodeLabel, netCtx, l3Target).collect { prog ->
                    _state.value = _state.value.copy(
                        progress = prog,
                        finalResult = prog.finalResult ?: _state.value.finalResult,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = _state.value.copy(
                    error = "OTT 实测异常：${e.message ?: e.javaClass.simpleName}",
                )
            } finally {
                _state.value = _state.value.copy(running = false)
            }
        }
    }

    fun startCheckup(
        serverUrl: String,
        nodeLabel: String,
    ) {
        if (_state.value.running) return
        activeJob?.cancel()
        _state.value = OttSessionState(
            running = true,
            mode = OttSessionMode.CHECKUP,
            scenarioId = null,
        )
        activeJob = scope.launch {
            try {
                val netCtx = OttRunner.captureNetworkContext(appContext)
                val targetBase = resolveMeasureBase(serverUrl)
                val l3TargetsById = withContext(Dispatchers.IO) {
                    val store = ApiKeyStore(appContext)
                    OttScenarioCatalog.specs.mapNotNull { spec ->
                        OttRealModelApi.resolveTarget(spec, store)?.let { spec.id to it }
                    }.toMap()
                }
                runner.runCheckup(
                    specs = OttScenarioCatalog.specs,
                    serverBase = targetBase,
                    nodeLabel = nodeLabel,
                    networkContext = netCtx,
                    realModelTargetFor = { spec -> l3TargetsById[spec.id] },
                ).collect { cp ->
                    _state.value = _state.value.copy(
                        checkup = cp,
                        scenarioId = cp.activeProgress?.scenarioId ?: _state.value.scenarioId,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.value = _state.value.copy(
                    error = "全场景体检异常：${e.message ?: e.javaClass.simpleName}",
                )
            } finally {
                _state.value = _state.value.copy(running = false)
            }
        }
    }

    fun cancel() {
        activeJob?.cancel()
        activeJob = null
        _state.value = _state.value.copy(running = false)
    }

    fun clearFinished() {
        if (_state.value.running) return
        _state.value = OttSessionState()
    }

    private suspend fun resolveMeasureBase(serverUrl: String): String {
        val pair = ReachabilityProbe.deriveE01Pair(serverUrl)
        val reach = if (pair == null) null else {
            withContext(Dispatchers.IO) {
                runCatching { ReachabilityProbe().probeDual(pair.first, pair.second) }.getOrNull()
            }
        }
        return ReachabilityProbe.preferredMeasureBase(serverUrl, reach)
    }
}
