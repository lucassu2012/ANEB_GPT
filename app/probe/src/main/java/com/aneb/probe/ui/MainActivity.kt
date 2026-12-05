package com.aneb.probe.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.net.ConnectivityManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.aneb.probe.BuildConfig
import com.aneb.probe.apiprobe.AiReachabilityProbe
import com.aneb.probe.apiprobe.ApiKeyStore
import com.aneb.probe.apiprobe.ApiProbe
import com.aneb.probe.apiprobe.ApiProbeReport
import com.aneb.probe.apiprobe.LlmProvider
import com.aneb.probe.apiprobe.ProviderPresets
import com.aneb.probe.apiprobe.toLlmProvider
import com.aneb.probe.data.AnebDatabase
import com.aneb.probe.data.BasicSpeedResultEntity
import com.aneb.probe.data.Exporter
import com.aneb.probe.data.PrototypeCampaignRoomRepository
import com.aneb.probe.data.RadioSampleEntity
import com.aneb.probe.data.ScenarioResultEntity
import com.aneb.probe.data.TestRun
import com.aneb.probe.data.VoiceResultEntity
import com.aneb.probe.data.VoiceResultRepository
import com.aneb.probe.engine.AbRunner
import com.aneb.probe.ott.OttCompanionService
import com.aneb.probe.ott.OttCompanionSession
import com.aneb.probe.ott.OttResultStore
import com.aneb.probe.ott.OttRunner
import com.aneb.probe.ott.OttScenarioCatalog
import com.aneb.probe.ott.OttScenarioResult
import com.aneb.probe.ui.ott.OttCheckupScreen
import com.aneb.probe.ui.ott.OttHistoryScreen
import com.aneb.probe.ui.ott.OttScenarioResultView
import com.aneb.probe.ui.ott.OttSessionController
import com.aneb.probe.ui.ott.OttTestScreen
import com.aneb.probe.engine.AnebTestMode
import com.aneb.probe.engine.BehaviorTracePlan
import com.aneb.probe.engine.BehaviorTraceRunner
import com.aneb.probe.engine.ContinuityRunner
import com.aneb.probe.engine.LoadedResponsiveness
import com.aneb.probe.engine.LoadedResponsivenessReport
import com.aneb.probe.engine.NetworkSpeedEngine
import com.aneb.probe.engine.ProbeRunService
import com.aneb.probe.engine.ProbeRunSession
import com.aneb.probe.engine.ProbeSpecialRunService
import com.aneb.probe.engine.ProfileRepository
import com.aneb.probe.engine.PrototypeReleaseProbeBoundary
import com.aneb.probe.engine.ScenarioProfile
import com.aneb.probe.engine.SpecialRunSession
import com.aneb.probe.engine.TestEngine
import com.aneb.probe.engine.VideoStreamingEngine
import com.aneb.probe.engine.VoiceRunner
import com.aneb.probe.net.AnebClient
import com.aneb.probe.net.ReachabilityProbe
import com.aneb.probe.prototype.AnebClientPrototypeRawPostTransport
import com.aneb.probe.prototype.PrototypeCampaignEvidenceRecovery
import com.aneb.probe.prototype.PrototypeEvidenceTransport
import com.aneb.probe.prototype.PrototypeCampaignService
import com.aneb.probe.prototype.PrototypeCampaignSession
import com.aneb.probe.prototype.PrototypeDeviceFallbackExporter
import com.aneb.probe.prototype.PrototypeNodeController
import com.aneb.probe.prototype.PrototypeNodeState
import com.aneb.probe.prototype.PrototypeQuickCampaignRunner
import com.aneb.probe.radio.GeoTrack
import com.aneb.probe.radio.RadioCollector
import com.aneb.probe.ui.components.AnebTabBar
import com.aneb.probe.ui.components.MainTab
import com.aneb.probe.ui.prototype.PrototypeCampaignUiActionResult
import com.aneb.probe.ui.prototype.PrototypeCampaignUiController
import com.aneb.probe.ui.prototype.PrototypeCampaignUiInput
import com.aneb.probe.ui.prototype.PrototypeCampaignResultActionCoordinator
import com.aneb.probe.ui.prototype.PrototypeCampaignResultLoadState
import com.aneb.probe.ui.prototype.PrototypeCampaignResultNavigator
import com.aneb.probe.ui.prototype.PrototypeCampaignResultRoute
import com.aneb.probe.ui.prototype.PrototypeCampaignResultRouteState
import com.aneb.probe.ui.prototype.PrototypeCampaignResultScreen
import com.aneb.probe.ui.prototype.PrototypeModeScreen
import com.aneb.probe.ui.prototype.PrototypeZipShareLauncher
import com.aneb.probe.ui.theme.AnebTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * 单 Activity 状态切换导航（UI 重设计）：
 *   Home（GO 大按钮 + 上次结果）/ Testing（脉冲环实时进度）/ Result（双视图）/
 *   History / Settings / ApiProbe。
 *
 * 测量语义、adb 自动化、logcat 合同全部不动——主 run 由 [ProbeRunService] 持有，
 * Activity 负责配置、导航与投影；continuity/AB 专项仍保留原自动化入口。
 *
 * adb 自动化（不改测量语义）：
 *   am start ... --es server <url> --ez autorun true [--es mode quick|forensic|continuity|ab]
 *   [--es transport auto|wifi|cellular] [--es inject truncate:50]
 * C07：手动 run 结束自动跳结果页；autorun 不跳（保持 logcat 自动化验收流程不变）。
 */
class MainActivity : ComponentActivity() {

    private lateinit var radioCollector: RadioCollector
    private lateinit var db: AnebDatabase
    private lateinit var settingsStore: ProbeSettingsStore
    private lateinit var prototypeNodeController: PrototypeNodeController

    private var intentServer: String? = null
    private var intentAutorun: Boolean = false
    private var intentModeOverride: TestEngine.Mode? = null
    private var intentTestModeOverride: AnebTestMode? = null
    private var intentTransportOverride: TestEngine.TransportMode? = null
    private var intentInject: String? = null
    private var intentDriveTestOverride: Boolean? = null

    private var intentContinuity: Boolean = false
    private var intentCTokens: Int = ContinuityRunner.DEFAULT_TOKENS
    private var intentC3IdleS: List<Int> = ContinuityRunner.DEFAULT_C3_IDLE_S

    private var intentAb: Boolean = false
    private var intentAbPairs: Int = AbRunner.DEFAULT_PAIRS
    private var intentAbNetlog: Boolean = false
    private val keepScreenOnPolicy = KeepScreenOnPolicy()

    private var radioPermissionResultCallback: ((RadioPermissionState) -> Unit)? = null
    private val radioPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            val callback = radioPermissionResultCallback
            radioPermissionResultCallback = null
            callback?.invoke(radioPermissionState())
        }

    private fun radioPermissionState() = RadioPermissionState(
        phoneStateGranted = hasPermission(Manifest.permission.READ_PHONE_STATE),
        coarseLocationGranted = hasPermission(Manifest.permission.ACCESS_COARSE_LOCATION),
        fineLocationGranted = hasPermission(Manifest.permission.ACCESS_FINE_LOCATION),
    )

    private fun hasPermission(permission: String): Boolean =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    private fun hasActiveNetwork(): Boolean =
        getSystemService(ConnectivityManager::class.java)?.activeNetwork != null

    private fun requestRadioPermissions(onResult: (RadioPermissionState) -> Unit) {
        radioPermissionResultCallback = onResult
        radioPermissionLauncher.launch(
            arrayOf(
                Manifest.permission.READ_PHONE_STATE,
                Manifest.permission.ACCESS_COARSE_LOCATION,
                Manifest.permission.ACCESS_FINE_LOCATION,
            ),
        )
    }

    private fun requestRunNotificationPermission(onComplete: () -> Unit) {
        if (Build.VERSION.SDK_INT < 33 || hasPermission(Manifest.permission.POST_NOTIFICATIONS)) {
            onComplete()
            return
        }
        radioPermissionResultCallback = { onComplete() }
        radioPermissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
    }

    private fun openAppPermissionSettings() {
        startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", packageName, null)
            },
        )
    }

    /**
     * 下钻子状态机（SpeedTest 式外壳）：Home=当前 tab 的根哨兵（此时显底栏 [AnebTabBar]），
     * 其余为下钻屏（隐底栏、靠各自返回键回根）。底部 4-tab 测试/结果/地图/设置见 [MainTab]，均是
     * Home 哨兵下按 tab 选根，不再是 Screen 值。API 探针 [ApiProbe] 与可达性看板 [ReachBoard]
     * 均为设置里的二级下钻入口。Result.fromHistory 仅为兼容 startRun 逐字构造保留（导航现由 tab 决定回根）。
     */
    private sealed interface Screen {
        data object Home : Screen
        data class HomePanel(val page: ClassicHomePage) : Screen
        data object Testing : Screen
        data object BasicTesting : Screen
        data class BasicResult(val runId: String) : Screen
        data class Result(val runId: String, val fromHistory: Boolean) : Screen
        data object ApiProbe : Screen
        data object ReachBoard : Screen
        data object Profiles : Screen
        data object MultimodalTheater : Screen
        data object Voice : Screen
        data object AppCompanion : Screen
        data class DouyinObservation(val history: Boolean) : Screen
        data object VideoTheater : Screen
        data object Research : Screen
        data object Servers : Screen
        data object PrototypeMode : Screen
        data class PrototypeResult(val campaignId: String) : Screen
        data object Report : Screen
        data class Share(val model: ShareCard.Model, val returnTo: Result) : Screen
        data object OttTest : Screen
        data object OttCheckup : Screen
        data object OttHistory : Screen
        data class OttResult(val resultId: String, val fromHistory: Boolean = false) : Screen
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(getColor(com.aneb.probe.R.color.classic_window)),
        )
        super.onCreate(savedInstanceState)
        window.isNavigationBarContrastEnforced = false
        radioCollector = RadioCollector(this)
        db = AnebDatabase.get(applicationContext)
        settingsStore = ProbeSettingsStore(applicationContext)
        prototypeNodeController = PrototypeNodeController(
            settings = settingsStore,
            compatibilityChecker = AnebClientPrototypeRawPostTransport(AnebClient()),
        )
        val ordinaryProbeIntent = PrototypeReleaseProbeBoundary.ordinaryExternalEntry(intent)
        intentServer = ordinaryProbeIntent?.getStringExtra("server")
        intentAutorun = ordinaryProbeIntent?.getBooleanExtra("autorun", false) == true
        keepScreenOnPolicy.onCreate(intentAutorun)
        if (keepScreenOnPolicy.held) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        intentModeOverride = when (ordinaryProbeIntent?.getStringExtra("mode")?.lowercase()) {
            "quick" -> TestEngine.Mode.QUICK
            "forensic" -> TestEngine.Mode.FORENSIC
            else -> null
        }
        intentContinuity = ordinaryProbeIntent?.getStringExtra("mode")?.lowercase() == "continuity"
        intentCTokens = ordinaryProbeIntent?.getIntExtra("c_tokens", ContinuityRunner.DEFAULT_TOKENS)
            ?.takeIf { it > 0 } ?: ContinuityRunner.DEFAULT_TOKENS
        intentC3IdleS = ordinaryProbeIntent?.getStringExtra("c3_idle")
            ?.split(',')?.mapNotNull { it.trim().toIntOrNull()?.takeIf { v -> v > 0 } }
            ?.takeIf { it.isNotEmpty() } ?: ContinuityRunner.DEFAULT_C3_IDLE_S
        intentAb = ordinaryProbeIntent?.getStringExtra("mode")?.lowercase() == "ab"
        intentAbPairs = ordinaryProbeIntent?.getIntExtra("ab_pairs", AbRunner.DEFAULT_PAIRS)
            ?.takeIf { it > 0 } ?: AbRunner.DEFAULT_PAIRS
        intentAbNetlog = BuildConfig.DEBUG && ordinaryProbeIntent?.getBooleanExtra("ab_netlog", false) == true
        intentTransportOverride = when (ordinaryProbeIntent?.getStringExtra("transport")?.lowercase()) {
            "auto" -> TestEngine.TransportMode.AUTO
            "wifi" -> TestEngine.TransportMode.WIFI
            "cellular" -> TestEngine.TransportMode.CELLULAR
            else -> null
        }
        intentTestModeOverride = when (ordinaryProbeIntent?.getStringExtra("test_mode")?.lowercase()) {
            "network_basic", "basic" -> AnebTestMode.NETWORK_BASIC
            "loaded_responsiveness", "network_responsiveness" -> AnebTestMode.NETWORK_RESPONSIVENESS
            "token_experience", "token" -> AnebTestMode.TOKEN_EXPERIENCE
            else -> null
        }
        intentInject = if (BuildConfig.DEBUG) ordinaryProbeIntent?.getStringExtra("inject") else null
        intentDriveTestOverride = if (ordinaryProbeIntent?.hasExtra("drive_test") == true) {
            ordinaryProbeIntent.getBooleanExtra("drive_test", false)
        } else {
            null
        }
        maybeApiProbeAutorun()

        val launchSettings = resolveLaunchSettings(
            saved = settingsStore.load(),
            overrides = ProbeLaunchOverrides(
                serverUrl = intentServer,
                testMode = intentTestModeOverride,
                mode = intentModeOverride,
                transport = intentTransportOverride,
                driveTest = intentDriveTestOverride,
            ),
            autorun = intentAutorun,
            hasFullRadioEvidence = radioPermissionState().hasFullRadioEvidence,
        )
        val launchRequestedAutorun = intentAutorun

        setContent {
            AnebTheme {
                Surface(
                    color = AnebTheme.colors.background,
                    modifier = Modifier.fillMaxSize().anebWindowSafeArea(),
                ) {
                    // Preserve the handoff to a real app if Android recreates this Activity while
                    // that app or the document picker is foreground. Legacy routes keep their fallback.
                    var screen by rememberSaveable(stateSaver = androidx.compose.runtime.saveable.Saver<Screen, String>(
                        save = { if (it is Screen.DouyinObservation) if (it.history) "douyin-history" else "douyin-observe" else "home" },
                        restore = { when (it) {
                            "douyin-history" -> Screen.DouyinObservation(true)
                            "douyin-observe" -> Screen.DouyinObservation(false)
                            else -> Screen.Home
                        } },
                    )) { mutableStateOf<Screen>(Screen.Home) }
                    var homeChild by remember { mutableStateOf<Pair<Screen, Screen.HomePanel>?>(null) }
                    fun enterHomeChild(child: Screen) {
                        homeChild = (screen as? Screen.HomePanel)?.let { child to it }
                        screen = child
                    }
                    fun leaveHomeChild() {
                        val parent = homeChild?.takeIf { it.first == screen }?.second
                        homeChild = null
                        screen = parent ?: Screen.Home
                    }
                    // 底部 4-tab 外壳选中态（默认测试）；下钻只在 Home 哨兵下按 tab 决定根，
                    // 故切 tab 只发生在各 tab 根（切换前后 screen 均为 Home），子状态天然互不串扰。
                    var tab by rememberSaveable { mutableStateOf(MainTab.Test) }
                    var serverUrl by rememberSaveable {
                        mutableStateOf(launchSettings.serverUrl)
                    }
                    var prototypeNodeUrl by rememberSaveable {
                        mutableStateOf(settingsStore.loadNodeUrl())
                    }
                    var prototypeNodeState by remember { mutableStateOf<PrototypeNodeState?>(null) }
                    var prototypeNodeChecking by remember { mutableStateOf(false) }
                    var prototypeNodeError by rememberSaveable { mutableStateOf<String?>(null) }
                    var prototypeActionNotice by rememberSaveable { mutableStateOf<String?>(null) }
                    var prototypeActionRevision by remember { mutableIntStateOf(0) }
                    val prototypeCampaignController = remember {
                        PrototypeCampaignUiController(
                            ticketForStart = prototypeNodeController::ticketForStart,
                            campaignIdFactory = { UUID.randomUUID().toString() },
                            startCampaign = { config ->
                                PrototypeCampaignService.start(applicationContext, config)
                            },
                            cancelCampaign = { campaignId ->
                                PrototypeCampaignService.cancel(applicationContext, campaignId)
                            },
                        )
                    }
                    val prototypeCampaignResultRepository = remember {
                        PrototypeCampaignRoomRepository(db)
                    }
                    val prototypeDeviceFallbackExporter = remember(prototypeCampaignResultRepository) {
                        PrototypeDeviceFallbackExporter(
                            loadSnapshot =
                                prototypeCampaignResultRepository::loadExportSnapshot,
                            publish = { fileName, mimeType, writer ->
                                Exporter.exportToDownloads(applicationContext, fileName, mimeType, writer)
                            },
                        )
                    }
                    val prototypeCampaignResultActionCoordinator =
                        remember(prototypeDeviceFallbackExporter) {
                            val recovery = PrototypeCampaignEvidenceRecovery(
                                prototypeCampaignResultRepository,
                                PrototypeEvidenceTransport(AnebClient()::postPrototypeEvidence),
                            )
                            PrototypeCampaignResultActionCoordinator(
                                exportCampaign = prototypeDeviceFallbackExporter::export,
                                openShare = { publishedUri ->
                                    PrototypeZipShareLauncher.open(applicationContext, publishedUri)
                                },
                                ioDispatcher = Dispatchers.IO,
                                publishCampaign = { campaignId -> recovery.retry(campaignId) },
                            )
                        }
                    val prototypeCampaignResultNavigator = remember {
                        PrototypeCampaignResultNavigator(prototypeCampaignResultRepository::load)
                    }
                    var openPrototypeResultCampaignId by rememberSaveable {
                        mutableStateOf<String?>(null)
                    }
                    var openPrototypeResultPublicationWarning by rememberSaveable {
                        mutableStateOf<String?>(null)
                    }
                    var dismissedFinishedCampaignId by rememberSaveable {
                        mutableStateOf<String?>(null)
                    }
                    var prototypeCampaignResultLoadState by remember {
                        mutableStateOf<PrototypeCampaignResultLoadState?>(null)
                    }
                    var prototypeResultLoadRevision by remember { mutableIntStateOf(0) }
                    var mode by rememberSaveable { mutableStateOf(launchSettings.mode) }
                    var testMode by rememberSaveable { mutableStateOf(launchSettings.testMode) }
                    var transport by rememberSaveable { mutableStateOf(launchSettings.transport) }
                    var driveTest by rememberSaveable { mutableStateOf(launchSettings.driveTest) }
                    val runSession by ProbeRunService.session.collectAsStateWithLifecycle()
                    val serviceLogs by ProbeRunService.logs.collectAsStateWithLifecycle()
                    val serviceTelemetry by ProbeRunService.telemetry.collectAsStateWithLifecycle()
                    val basicTelemetry by ProbeRunService.basicTelemetry.collectAsStateWithLifecycle()
                    val specialRunSession by ProbeSpecialRunService.session.collectAsStateWithLifecycle()
                    val prototypeCampaignSession by
                        PrototypeCampaignService.session.collectAsStateWithLifecycle()
                    val prototypeCampaignProgress by
                        PrototypeCampaignService.progress.collectAsStateWithLifecycle()
                    var voiceRunning by remember { mutableStateOf(false) }
                    var voiceSample by remember { mutableStateOf<VoiceRunner.Sample?>(null) }
                    var voiceJob by remember { mutableStateOf<Job?>(null) }
                    var voiceFellBack by remember { mutableStateOf(false) }
                    var voiceStatusNotice by remember { mutableStateOf<String?>(null) }
                    var voiceHistoryVersion by remember { mutableIntStateOf(0) }
                    var voiceContRunning by remember { mutableStateOf(false) }
                    var voiceContSample by remember { mutableStateOf<VoiceRunner.Sample?>(null) }
                    var voiceContJob by remember { mutableStateOf<Job?>(null) }
                    var voiceExportStatus by remember { mutableStateOf<String?>(null) }
                    val ottController = remember {
                        OttSessionController(lifecycleScope, OttRunner(applicationContext), applicationContext)
                    }
                    val ottState by ottController.state.collectAsStateWithLifecycle()
                    val companionSession by OttCompanionService.session.collectAsStateWithLifecycle()
                    if (ottState.running) {
                        DisposableEffect(Unit) {
                            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                            onDispose {
                                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                            }
                        }
                    }
                    val voiceActive = voiceRunning || voiceContRunning
                    val auxiliaryRunning = specialRunSession is SpecialRunSession.Running
                    val nonPrototypeRunning = runSession is ProbeRunSession.Running ||
                        auxiliaryRunning ||
                        voiceActive ||
                        ottState.running ||
                        companionSession is OttCompanionSession.Running
                    val prototypePresentation = remember(
                        prototypeCampaignSession,
                        prototypeCampaignProgress,
                        prototypeNodeState,
                        prototypeNodeChecking,
                        nonPrototypeRunning,
                        prototypeActionRevision,
                    ) {
                        prototypeCampaignController.presentation(
                            PrototypeCampaignUiInput(
                                nodeUrl = prototypeNodeUrl,
                                nodeCompatible = prototypeNodeState is PrototypeNodeState.Compatible,
                                checkingNode = prototypeNodeChecking,
                                otherRunActive = nonPrototypeRunning,
                                session = prototypeCampaignSession,
                                progress = prototypeCampaignProgress,
                            ),
                        )
                    }
                    val running = nonPrototypeRunning || prototypePresentation.quickRunning
                    var acceptManualSessions by remember { mutableStateOf(!launchRequestedAutorun) }
                    var homeNotice by rememberSaveable { mutableStateOf<String?>(null) }
                    var radioEvidenceLimited by remember { mutableStateOf(false) }
                    var permissionPrompt by remember { mutableStateOf<RadioPermissionPrompt?>(null) }
                    var nodeReach by remember { mutableStateOf<ReachabilityProbe.DualReach?>(null) }
                    var nodeReachRefreshing by remember { mutableStateOf(false) }
                    var nodeReachError by remember { mutableStateOf<String?>(null) }

                    // ---- 主 run 由前台 Service 持有；Activity 只发配置并观察状态 ----
                    fun startRun(fromAutorun: Boolean, modeOverride: AnebTestMode? = null) {
                        if (running) return
                        val effectiveTestMode = modeOverride ?: testMode
                        homeNotice = null
                        radioEvidenceLimited = effectiveTestMode == AnebTestMode.TOKEN_EXPERIENCE &&
                            !radioPermissionState().hasFullRadioEvidence
                        if (!fromAutorun) {
                            acceptManualSessions = true
                            screen = if (effectiveTestMode.isBasic) Screen.BasicTesting else Screen.Testing
                        }
                        ProbeRunService.start(
                            context = applicationContext,
                            config = ProbeRunService.Config(
                                serverBase = serverUrl,
                                testMode = effectiveTestMode,
                                mode = mode,
                                transport = transport,
                                inject = intentInject,
                                driveTest = driveTest,
                            ),
                            autorun = fromAutorun,
                        )
                    }

                    fun requestManualRun(modeOverride: AnebTestMode? = null) {
                        val effectiveTestMode = modeOverride ?: testMode
                        if (modeOverride != null) {
                            testMode = modeOverride
                            settingsStore.saveTestMode(modeOverride)
                        }
                        if (!hasActiveNetwork()) {
                            homeNotice = "当前没有可用网络。连接 WiFi 或蜂窝网络后再试。"
                            screen = Screen.Home
                            tab = MainTab.Test
                            return
                        }
                        val state = radioPermissionState()
                        if (effectiveTestMode.isBasic || state.hasFullRadioEvidence) {
                            requestRunNotificationPermission { startRun(fromAutorun = false, modeOverride = effectiveTestMode) }
                        } else {
                            permissionPrompt = RadioPermissionPrompt(
                                purpose = RadioPermissionPurpose.START_TEST,
                                stage = RadioPermissionStage.RATIONALE,
                                state = state,
                            )
                        }
                    }

                    fun startOttScenario(scenario: HomeAppScenario) {
                        if (running) return
                        if (!hasActiveNetwork()) {
                            homeNotice = "当前没有可用网络。连接 WiFi 或蜂窝网络后再试。"
                            return
                        }
                        homeNotice = null
                        ottController.startScenario(
                            spec = OttScenarioCatalog.specFor(scenario),
                            serverUrl = serverUrl,
                            nodeLabel = ProbeNodeCatalog.labelForUrl(serverUrl),
                        )
                        screen = Screen.OttTest
                    }

                    fun startOttCheckup() {
                        if (running) return
                        if (!hasActiveNetwork()) {
                            homeNotice = "当前没有可用网络。连接 WiFi 或蜂窝网络后再试。"
                            return
                        }
                        homeNotice = null
                        ottController.startCheckup(
                            serverUrl = serverUrl,
                            nodeLabel = ProbeNodeCatalog.labelForUrl(serverUrl),
                        )
                        screen = Screen.OttCheckup
                    }

                    fun startCompanionSampling(result: OttScenarioResult, durationSec: Int) {
                        if (running) return
                        val pkg = OttScenarioCatalog.specForId(result.scenarioId)?.packageName ?: return
                        val launchIntent = packageManager.getLaunchIntentForPackage(pkg)
                        if (launchIntent == null) {
                            homeNotice = "未安装 ${result.app}（$pkg），无法拉起陪测。"
                            return
                        }
                        OttCompanionService.start(
                            context = applicationContext,
                            resultId = result.resultId,
                            scenarioId = result.scenarioId,
                            durationSec = durationSec,
                        )
                        screen = Screen.OttResult(result.resultId, fromHistory = false)
                        startActivity(launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }

                    fun checkPrototypeNode() {
                        if (prototypeNodeChecking) return
                        prototypeNodeChecking = true
                        prototypeNodeError = null
                        lifecycleScope.launch {
                            try {
                                val state = prototypeNodeController.configureAndCheck(prototypeNodeUrl)
                                prototypeNodeState = state
                                prototypeNodeUrl = when (state) {
                                    is PrototypeNodeState.Compatible -> state.nodeBaseUrl
                                    is PrototypeNodeState.ConnectedIncompatible -> state.nodeBaseUrl
                                }
                            } catch (error: CancellationException) {
                                throw error
                            } catch (error: IllegalArgumentException) {
                                prototypeNodeState = null
                                prototypeNodeError = error.message ?: "Prototype 节点地址无效。"
                            } catch (_: Exception) {
                                prototypeNodeState = null
                                prototypeNodeError = "无法连接此 Prototype 节点。"
                            } finally {
                                prototypeNodeChecking = false
                            }
                        }
                    }

                    fun currentPrototypeUiInput() = PrototypeCampaignUiInput(
                        nodeUrl = prototypeNodeUrl,
                        nodeCompatible = prototypeNodeState is PrototypeNodeState.Compatible,
                        checkingNode = prototypeNodeChecking,
                        otherRunActive =
                            ProbeRunService.session.value is ProbeRunSession.Running ||
                                ProbeSpecialRunService.session.value is SpecialRunSession.Running ||
                                voiceActive ||
                                ottController.state.value.running ||
                                OttCompanionService.session.value is OttCompanionSession.Running,
                        session = PrototypeCampaignService.session.value,
                    )

                    fun applyPrototypeAction(outcome: PrototypeCampaignUiActionResult) {
                        prototypeActionNotice = when (outcome) {
                            PrototypeCampaignUiActionResult.Busy ->
                                "Another test is already running."
                            PrototypeCampaignUiActionResult.FreshNodeCheckRequired ->
                                "Test the connection again before starting Quick."
                            PrototypeCampaignUiActionResult.RequestNotificationPermission,
                            is PrototypeCampaignUiActionResult.Started,
                            -> null
                            is PrototypeCampaignUiActionResult.LaunchFailed ->
                                "无法启动测试：${outcome.message}"
                        }
                        if (outcome is PrototypeCampaignUiActionResult.Started) {
                            val route = prototypeCampaignResultNavigator.suppressForAcceptedStart(
                                PrototypeCampaignResultRouteState(
                                    openCampaignId = openPrototypeResultCampaignId,
                                    publicationWarning = openPrototypeResultPublicationWarning,
                                    dismissedFinishedCampaignId = dismissedFinishedCampaignId,
                                ),
                                PrototypeCampaignService.session.value,
                            )
                            openPrototypeResultCampaignId = route.openCampaignId
                            openPrototypeResultPublicationWarning = route.publicationWarning
                            dismissedFinishedCampaignId = route.dismissedFinishedCampaignId
                            prototypeCampaignResultLoadState = null
                            if (screen is Screen.PrototypeResult) screen = Screen.PrototypeMode
                        }
                        prototypeActionRevision += 1
                    }

                    fun continuePrototypeCampaignStart() {
                        applyPrototypeAction(
                            prototypeCampaignController.continueStartAfterNotification(
                                currentPrototypeUiInput(),
                            ),
                        )
                    }

                    fun requestPrototypeCampaignStart(
                        mode: PrototypeQuickCampaignRunner.CampaignMode,
                    ) {
                        val outcome = prototypeCampaignController.requestStart(
                            input = currentPrototypeUiInput(),
                            mode = mode,
                        )
                        applyPrototypeAction(outcome)
                        if (outcome is PrototypeCampaignUiActionResult.RequestNotificationPermission) {
                            requestRunNotificationPermission { continuePrototypeCampaignStart() }
                        }
                    }

                    fun cancelPrototypeQuick() {
                        if (
                            prototypeCampaignController.requestCancel(
                                session = PrototypeCampaignService.session.value,
                                progress = PrototypeCampaignService.progress.value,
                            )
                        ) {
                            prototypeActionNotice = null
                            prototypeActionRevision += 1
                        }
                    }

                    fun cancelManualRun() {
                        if (runSession !is ProbeRunSession.Running) return
                        homeNotice = "测试已取消，未生成成绩。"
                        screen = Screen.Home
                        ProbeRunService.cancel(applicationContext)
                    }

                    fun refreshNodeReachability() {
                        if (nodeReachRefreshing) return
                        val pair = ReachabilityProbe.deriveE01Pair(serverUrl)
                        if (pair == null) {
                            nodeReach = null
                            nodeReachError = "自定义节点将在正式测试开始时验证；双通道检测仅适用于 E-01。"
                            return
                        }
                        nodeReachRefreshing = true
                        nodeReachError = null
                        lifecycleScope.launch {
                            try {
                                nodeReach = ReachabilityProbe().probeDual(pair.first, pair.second)
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                nodeReachError = "检测失败，请检查当前网络后重试。"
                            } finally {
                                nodeReachRefreshing = false
                            }
                        }
                    }

                    fun openServerScreen() {
                        enterHomeChild(Screen.Servers)
                        refreshNodeReachability()
                    }

                    fun startContinuityRun() {
                        if (running) return
                        ProbeSpecialRunService.startContinuity(
                            context = applicationContext,
                            server = serverUrl,
                            transport = transport,
                            tokens = intentCTokens,
                            c3IdleSeconds = intentC3IdleS,
                        )
                    }

                    fun startAbRun() {
                        if (running) return
                        ProbeSpecialRunService.startAb(
                            context = applicationContext,
                            server = serverUrl,
                            pairs = intentAbPairs,
                            netlog = intentAbNetlog,
                        )
                    }

                    fun startVoiceRun() {
                        if (running) return
                        if (!hasActiveNetwork()) {
                            voiceStatusNotice = "当前没有可用网络。连接 WiFi 或蜂窝网络后再试。"
                            return
                        }
                        voiceRunning = true
                        voiceSample = null
                        voiceFellBack = false
                        voiceStatusNotice = null
                        android.util.Log.i("AnebProbe", "VOICE_START server=$serverUrl")
                        val repo = VoiceResultRepository(db.voiceResultDao())
                        val runner = VoiceRunner()
                        voiceJob = lifecycleScope.launch {
                            try {
                                val outcome = repo.runWithFallbackAndPersist(runner, serverUrl) { sample ->
                                    voiceSample = sample
                                }
                                voiceFellBack = outcome.fellBackToPacedProxy
                                val savedId = outcome.persistedRowId
                                if (savedId != null) {
                                    voiceHistoryVersion += 1
                                    android.util.Log.i(
                                        "AnebProbe",
                                        "VOICE_SAVED id=$savedId caliber=${outcome.finalSample?.caliber ?: "null"} " +
                                            "fallback=${outcome.fellBackToPacedProxy}",
                                    )
                                } else {
                                    voiceStatusNotice = "语音测量未生成完成样本，未入库。"
                                }
                            } catch (e: CancellationException) {
                                voiceStatusNotice = "语音测量已取消，未入库。"
                                android.util.Log.i("AnebProbe", "VOICE_CANCELLED")
                                throw e
                            } catch (e: Exception) {
                                voiceStatusNotice = RunFailureMessage.forError(e)
                                android.util.Log.i("AnebProbe", "VOICE_FAILED error=${e.javaClass.simpleName}")
                            } finally {
                                voiceRunning = false
                                voiceJob = null
                            }
                        }
                    }

                    fun startVoiceContinuityRun() {
                        if (running) return
                        if (!hasActiveNetwork()) {
                            voiceStatusNotice = "当前没有可用网络。连接 WiFi 或蜂窝网络后再试。"
                            return
                        }
                        voiceContRunning = true
                        voiceContSample = null
                        voiceStatusNotice = null
                        android.util.Log.i("AnebProbe", "VOICE_CONT_START server=$serverUrl")
                        val runner = VoiceRunner()
                        voiceContJob = lifecycleScope.launch {
                            try {
                                runner.runSimContinuity(serverUrl).collect { sample ->
                                    voiceContSample = sample
                                    if (sample.phase == VoiceRunner.Phase.Done) {
                                        android.util.Log.i(
                                            "AnebProbe",
                                            "VOICE_CONT_DONE detect_ms=${sample.continuityDetectMs ?: "null"} " +
                                                "resume_ms=${sample.continuityResumeMs ?: "null"}",
                                        )
                                    }
                                }
                            } catch (e: CancellationException) {
                                android.util.Log.i("AnebProbe", "VOICE_CONT_CANCELLED")
                                throw e
                            } catch (e: Exception) {
                                voiceStatusNotice = "连续性子测失败：${RunFailureMessage.forError(e)}"
                                android.util.Log.i("AnebProbe", "VOICE_CONT_FAILED error=${e.javaClass.simpleName}")
                            } finally {
                                voiceContRunning = false
                                voiceContJob = null
                            }
                        }
                    }

                    fun exportVoiceRecords(format: String, mime: String, build: (List<VoiceResultEntity>) -> String) {
                        lifecycleScope.launch(Dispatchers.IO) {
                            val records = db.voiceResultDao().recent(200)
                            if (records.isEmpty()) {
                                withContext(Dispatchers.Main) { voiceExportStatus = "暂无可导出的语音落库记录。" }
                                return@launch
                            }
                            val content = build(records)
                            val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                            val fileName = "aneb_voice_$ts.$format"
                            val outcome = Exporter.exportToDownloads(applicationContext, fileName, mime, content)
                            val line =
                                "VOICE_EXPORT format=$format count=${records.size} file=$fileName " +
                                    "bytes=${outcome.bytes} status=${if (outcome.ok) "ok" else "fail"} " +
                                    "error=${outcome.error?.replace(' ', '_') ?: "none"}"
                            android.util.Log.i("AnebProbe", line)
                            val display = if (outcome.ok) {
                                "已保存 ${records.size} 条语音记录到 Downloads/ANEB/$fileName（${outcome.bytes} B）"
                            } else {
                                "导出失败：${outcome.error ?: "unknown"}"
                            }
                            withContext(Dispatchers.Main) { voiceExportStatus = display }
                        }
                    }

                    LaunchedEffect(prototypeCampaignSession) {
                        prototypeCampaignController.observe(prototypeCampaignSession)
                        val route = prototypeCampaignResultNavigator.observe(
                            PrototypeCampaignResultRouteState(
                                openCampaignId = openPrototypeResultCampaignId,
                                publicationWarning = openPrototypeResultPublicationWarning,
                                dismissedFinishedCampaignId = dismissedFinishedCampaignId,
                            ),
                            prototypeCampaignSession,
                        )
                        openPrototypeResultCampaignId = route.openCampaignId
                        openPrototypeResultPublicationWarning = route.publicationWarning
                        dismissedFinishedCampaignId = route.dismissedFinishedCampaignId
                        prototypeActionRevision += 1
                    }

                    LaunchedEffect(
                        openPrototypeResultCampaignId,
                        openPrototypeResultPublicationWarning,
                        prototypeResultLoadRevision,
                    ) {
                        openPrototypeResultCampaignId?.let { campaignId ->
                            val revision = prototypeResultLoadRevision
                            val publicationWarning = openPrototypeResultPublicationWarning
                            screen = Screen.PrototypeResult(campaignId)
                            prototypeCampaignResultLoadState =
                                PrototypeCampaignResultLoadState.Loading(campaignId)
                            val loaded = prototypeCampaignResultNavigator.load(
                                campaignId,
                                publicationWarning,
                            )
                            if (openPrototypeResultCampaignId == campaignId &&
                                prototypeResultLoadRevision == revision &&
                                openPrototypeResultPublicationWarning == publicationWarning
                            ) {
                                prototypeCampaignResultLoadState = loaded
                            }
                        }
                    }

                    LaunchedEffect(runSession) {
                        when (val session = runSession) {
                            ProbeRunSession.Idle -> Unit
                            is ProbeRunSession.Running -> {
                                if (acceptManualSessions && !session.autorun) {
                                    radioEvidenceLimited = session.testMode == AnebTestMode.TOKEN_EXPERIENCE &&
                                        !radioPermissionState().hasFullRadioEvidence
                                    screen = if (session.testMode.isBasic) {
                                        Screen.BasicTesting
                                    } else {
                                        Screen.Testing
                                    }
                                }
                            }
                            is ProbeRunSession.Completed -> {
                                if (acceptManualSessions && !session.autorun) {
                                    screen = if (session.testMode.isBasic) {
                                        Screen.BasicResult(session.runId)
                                    } else {
                                        Screen.Result(session.runId, fromHistory = false)
                                    }
                                }
                            }
                            is ProbeRunSession.Failed -> {
                                if (acceptManualSessions && !session.autorun) {
                                    homeNotice = session.message
                                    screen = Screen.Home
                                }
                            }
                            is ProbeRunSession.Cancelled -> {
                                if (acceptManualSessions && !session.autorun) {
                                    homeNotice = "测试已取消，未生成成绩。"
                                    screen = Screen.Home
                                }
                            }
                        }
                    }

                    LaunchedEffect(Unit) {
                        if (intentAutorun) {
                            intentAutorun = false
                            when {
                                intentAb -> startAbRun()
                                intentContinuity -> startContinuityRun()
                                else -> startRun(fromAutorun = true)
                            }
                        }
                    }

                    // ---- ANEB_UI 四栏外壳（测试 / 结果 / 地图 / 设置）----
                    // 底栏仅在各 tab 根（screen==Home）显示；下钻屏（Testing/Result/ApiProbe/
                    // ReachBoard/Report）隐底栏、Testing 运行中保持全屏专注。contentWindowInsets 置 0：
                    // Surface 已处理整个窗口与系统栏的实际重叠，所有路由共用；Scaffold 不重复留白。
                    val atRoot = screen is Screen.Home
                    val showMainNav = atRoot
                    BackHandler(
                        enabled = (screen !is Screen.Home &&
                            screen !is Screen.ApiProbe &&
                            screen !is Screen.Testing &&
                            screen !is Screen.BasicTesting) ||
                            (screen is Screen.Home && tab != MainTab.Test),
                    ) {
                        when (val current = screen) {
                            is Screen.Share -> screen = current.returnTo
                            is Screen.Research -> screen = Screen.AppCompanion
                            is Screen.VideoTheater -> screen = Screen.AppCompanion
                            is Screen.OttTest, is Screen.OttCheckup -> {
                                ottController.cancel()
                                ottController.clearFinished()
                                screen = Screen.Home
                            }
                            is Screen.OttResult -> {
                                screen = when {
                                    current.fromHistory -> Screen.OttHistory
                                    ottState.checkup?.completed == true -> Screen.OttCheckup
                                    else -> Screen.Home
                                }
                            }
                            is Screen.OttHistory -> {
                                screen = Screen.Home
                                tab = MainTab.Results
                            }
                            is Screen.PrototypeResult -> {
                                val route = prototypeCampaignResultNavigator.dismiss(
                                    PrototypeCampaignResultRouteState(
                                        openCampaignId = openPrototypeResultCampaignId,
                                        publicationWarning = openPrototypeResultPublicationWarning,
                                        dismissedFinishedCampaignId = dismissedFinishedCampaignId,
                                    ),
                                    current.campaignId,
                                    PrototypeCampaignService.session.value,
                                )
                                openPrototypeResultCampaignId = route.openCampaignId
                                openPrototypeResultPublicationWarning = route.publicationWarning
                                dismissedFinishedCampaignId = route.dismissedFinishedCampaignId
                                prototypeCampaignResultLoadState = null
                                screen = Screen.PrototypeMode
                            }
                            is Screen.Home -> tab = MainTab.Test
                            else -> leaveHomeChild()
                        }
                    }
                    var mainNavigationHeightPx by remember { mutableIntStateOf(0) }
                    val researchBottomInset = with(LocalDensity.current) {
                        if (showMainNav) mainNavigationHeightPx.toDp() else 0.dp
                    }
                    Scaffold(
                        modifier = Modifier.fillMaxSize(),
                        containerColor = AnebTheme.colors.background,
                        contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    ) { innerPadding ->
                        // 根页面主动为四栏导航留白；首页/地图的抽屉则刻意延伸到导航背后，
                        // 对齐 HTML 原型的覆盖关系，因此这里不消费 Scaffold bottom padding。
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .consumeWindowInsets(innerPadding),
                        ) {
                            when (val s = screen) {
                                // ---- 各 tab 根（显底栏）：测试=Home / 历史=History / 设置=Settings ----
                                is Screen.Home, is Screen.HomePanel -> when (tab) {
                                    MainTab.Test -> HomeRoute(
                                        page = (s as? Screen.HomePanel)?.page ?: ClassicHomePage.Test,
                                        onPage = { screen = if (it == ClassicHomePage.Test) Screen.Home else Screen.HomePanel(it) },
                                        running = running,
                                        testMode = testMode,
                                        voiceHistoryVersion = voiceHistoryVersion,
                                        onTestModeChange = {
                                            testMode = it
                                            settingsStore.saveTestMode(it)
                                        },
                                        notice = homeNotice,
                                        connectionLabel = when (transport) {
                                            TestEngine.TransportMode.AUTO -> "自动选择网络"
                                            TestEngine.TransportMode.WIFI -> "WiFi 网络"
                                            TestEngine.TransportMode.CELLULAR -> "蜂窝网络"
                                        },
                                        nodeLabel = ProbeNodeCatalog.labelForUrl(serverUrl),
                                        onStart = { requestManualRun() },
                                        onStartDiagnostic = { requestManualRun(it) },
                                        onStartOtt = ::startOttScenario,
                                        onStartOttCheckup = ::startOttCheckup,
                                        onOpenDouyinObservation = { if (!running) enterHomeChild(Screen.DouyinObservation(false)) },
                                        onOpenServer = ::openServerScreen,
                                        onOpenPrototype = { screen = Screen.PrototypeMode },
                                        onOpenResult = { runId ->
                                            screen = Screen.Result(runId, fromHistory = false)
                                        },
                                        onOpenBasicResult = { runId ->
                                            screen = Screen.BasicResult(runId)
                                        },
                                        onOpenVoice = { enterHomeChild(Screen.Voice) },
                                        onOpenAppCompanion = { enterHomeChild(Screen.AppCompanion) },
                                        onOpenProfiles = { enterHomeChild(Screen.MultimodalTheater) },
                                        onOpenReachBoard = { enterHomeChild(Screen.ReachBoard) },
                                    )
                                    MainTab.Results -> HistoryRoute(
                                        onOpenOttHistory = { screen = Screen.OttHistory },
                                        onOpenDouyinHistory = { screen = Screen.DouyinObservation(true) },
                                        onOpen = { runId ->
                                            screen = Screen.Result(runId, fromHistory = true)
                                        },
                                        onOpenBasic = { runId ->
                                            screen = Screen.BasicResult(runId)
                                        },
                                        onOpenVoice = { screen = Screen.Voice },
                                        voiceHistoryVersion = voiceHistoryVersion,
                                        onGenerateReport = { screen = Screen.Report },
                                        onBack = { tab = MainTab.Test },
                                        showBack = false,
                                        researchBottomInset = researchBottomInset,
                                    )
                                    MainTab.Map -> ExperienceMapRoute()
                                    MainTab.Settings -> SettingsScreen(
                                        serverUrl = serverUrl,
                                        onServerUrlChange = {
                                            serverUrl = it
                                            settingsStore.saveServerUrl(it)
                                        },
                                        mode = mode,
                                        onModeChange = {
                                            mode = it
                                            settingsStore.saveMode(it)
                                        },
                                        transport = transport,
                                        onTransportChange = {
                                            transport = it
                                            settingsStore.saveTransport(it)
                                        },
                                        driveTest = driveTest,
                                        onDriveTestChange = { turningOn ->
                                            if (!turningOn) {
                                                driveTest = false
                                                settingsStore.saveDriveTest(false)
                                            } else {
                                                val state = radioPermissionState()
                                                if (state.hasFullRadioEvidence) {
                                                    driveTest = true
                                                    settingsStore.saveDriveTest(true)
                                                } else {
                                                    driveTest = false
                                                    settingsStore.saveDriveTest(false)
                                                    permissionPrompt = RadioPermissionPrompt(
                                                        purpose = RadioPermissionPurpose.DRIVE_TEST,
                                                        stage = RadioPermissionStage.RATIONALE,
                                                        state = state,
                                                    )
                                                }
                                            }
                                            android.util.Log.i("AnebProbe", "DRIVE_TEST_TOGGLE enabled=$driveTest")
                                        },
                                        injectActive = intentInject,
                                        onOpenServer = ::openServerScreen,
                                        onOpenApiProbe = { screen = Screen.ApiProbe },
                                        // 可达性看板已降为设置二级入口（下钻屏）。
                                        onOpenReachBoard = { screen = Screen.ReachBoard },
                                        onOpenProfiles = { screen = Screen.Profiles },
                                        onOpenVoice = { screen = Screen.Voice },
                                        onBack = { tab = MainTab.Test },
                                        showBack = false,
                                    )
                                }
                                // ---- 下钻屏（隐底栏；各自返回键回当前 tab 根）----
                                is Screen.PrototypeMode -> PrototypeModeScreen(
                                    nodeUrl = prototypeNodeUrl,
                                    nodeState = prototypeNodeState,
                                    checkingNode = prototypeNodeChecking,
                                    errorMessage = prototypeNodeError,
                                    quickRunning = prototypePresentation.quickRunning,
                                    quickAvailable = prototypePresentation.quickAvailable,
                                    quickStatusMessage =
                                        prototypePresentation.statusMessage ?: prototypeActionNotice,
                                    liveExecution = prototypePresentation.liveExecution,
                                    showQuickCancel = prototypePresentation.showCancel,
                                    quickCancelEnabled = prototypePresentation.cancelEnabled,
                                    onNodeUrlChange = { value ->
                                        prototypeNodeController.invalidateTicket()
                                        prototypeNodeUrl = value
                                        prototypeNodeState = null
                                        prototypeNodeError = null
                                        prototypeActionNotice = null
                                    },
                                    onCheckNode = ::checkPrototypeNode,
                                    onStartQuick = {
                                        requestPrototypeCampaignStart(
                                            PrototypeQuickCampaignRunner.CampaignMode.QUICK,
                                        )
                                    },
                                    onStartAcceptance = {
                                        requestPrototypeCampaignStart(
                                            PrototypeQuickCampaignRunner.CampaignMode.ACCEPTANCE,
                                        )
                                    },
                                    onCancelQuick = ::cancelPrototypeQuick,
                                    canOpenSavedCampaigns = !running,
                                    loadSavedCampaigns = prototypeCampaignResultRepository::savedCampaigns,
                                    onOpenSavedCampaign = { campaignId ->
                                        val currentInput = currentPrototypeUiInput()
                                        val state = PrototypeCampaignResultRouteState(
                                            openPrototypeResultCampaignId,
                                            openPrototypeResultPublicationWarning,
                                            dismissedFinishedCampaignId,
                                        )
                                        val route = prototypeCampaignResultNavigator.openSaved(
                                            state, currentInput.session, campaignId,
                                        )
                                        if (route.openCampaignId == campaignId &&
                                            !currentInput.otherRunActive &&
                                            currentInput.session !is PrototypeCampaignSession.Running &&
                                            currentInput.session !is PrototypeCampaignSession.Cancelling
                                        ) {
                                            openPrototypeResultCampaignId = route.openCampaignId
                                            openPrototypeResultPublicationWarning = route.publicationWarning
                                            dismissedFinishedCampaignId = route.dismissedFinishedCampaignId
                                            prototypeCampaignResultLoadState =
                                                PrototypeCampaignResultLoadState.Loading(campaignId)
                                            // Explicitly reopening the same ID must start a fresh read too.
                                            prototypeResultLoadRevision += 1
                                            screen = Screen.PrototypeResult(campaignId)
                                        }
                                    },
                                    onBack = { screen = Screen.Home },
                                )
                                is Screen.PrototypeResult -> PrototypeCampaignResultRoute(
                                    campaignId = s.campaignId,
                                    loadState = prototypeCampaignResultLoadState
                                        ?: PrototypeCampaignResultLoadState.Unavailable(s.campaignId),
                                    coordinator = prototypeCampaignResultActionCoordinator,
                                    onBack = {
                                        val route = prototypeCampaignResultNavigator.dismiss(
                                            PrototypeCampaignResultRouteState(
                                                openCampaignId = openPrototypeResultCampaignId,
                                                publicationWarning =
                                                    openPrototypeResultPublicationWarning,
                                                dismissedFinishedCampaignId =
                                                    dismissedFinishedCampaignId,
                                            ),
                                            s.campaignId,
                                            PrototypeCampaignService.session.value,
                                        )
                                        openPrototypeResultCampaignId = route.openCampaignId
                                        openPrototypeResultPublicationWarning =
                                            route.publicationWarning
                                        dismissedFinishedCampaignId =
                                            route.dismissedFinishedCampaignId
                                        prototypeCampaignResultLoadState = null
                                        screen = Screen.PrototypeMode
                                    },
                                    content = {
                                            routeLoadState,
                                            routeOnBack,
                                            routeActionState,
                                            onExport,
                                            onShare,
                                            onRetryPublication,
                                        ->
                                        PrototypeCampaignResultScreen(
                                            loadState = routeLoadState,
                                            onBack = routeOnBack,
                                            actionState = routeActionState,
                                            onExport = onExport,
                                            onShare = onShare,
                                            onRetryPublication = onRetryPublication,
                                        )
                                    },
                                )
                                is Screen.Testing -> {
                                    TestingScreen(
                                        logs = serviceLogs,
                                        telemetry = serviceTelemetry,
                                        nodeLabel = ProbeNodeCatalog.nodeForUrl(serverUrl)?.id ?: "自定义",
                                        radioEvidenceLimited = radioEvidenceLimited,
                                        onCancel = ::cancelManualRun,
                                    )
                                }
                                is Screen.BasicTesting -> BasicSpeedTestingScreen(
                                    telemetry = basicTelemetry,
                                    nodeLabel = ProbeNodeCatalog.labelForUrl(serverUrl),
                                    onCancel = ::cancelManualRun,
                                )
                                is Screen.BasicResult -> {
                                    BasicResultRoute(
                                        runId = s.runId,
                                        onBack = { screen = Screen.Home },
                                        onOpenAppCompanion = { screen = Screen.AppCompanion },
                                    )
                                }
                                is Screen.Report -> ReportRoute(onBack = { screen = Screen.Home })
                                is Screen.Result -> ResultRoute(
                                    runId = s.runId,
                                    // 回根：tab 已记住来路（测试 手动测/上次结果 或 历史 tab 下钻），
                                    // 回到 Home 哨兵即落回当前 tab 根。
                                    onBack = { screen = Screen.Home },
                                    onOpenShare = { model -> screen = Screen.Share(model, s) },
                                    onOpenVoice = { screen = Screen.Voice },
                                    onOpenAppCompanion = { screen = Screen.AppCompanion },
                                )
                                is Screen.ApiProbe -> ApiProbeRoute(
                                    // 从设置根下钻而来：回 Home 哨兵即落回设置 tab 根。
                                    onBack = { screen = Screen.Home },
                                    onOpenReachBoard = { screen = Screen.ReachBoard },
                                    showBack = true,
                                )
                                is Screen.ReachBoard -> ReachBoardRoute(onBack = ::leaveHomeChild)
                                is Screen.Profiles -> ProfileCatalogRoute(
                                    serverUrl = serverUrl,
                                    otherRunActive = running,
                                    onStartTestMode = { targetMode ->
                                        tab = MainTab.Test
                                        requestManualRun(targetMode)
                                    },
                                    onOpenVoice = { screen = Screen.Voice },
                                    onBack = { screen = Screen.Home },
                                )
                                is Screen.MultimodalTheater -> MultimodalTheaterRoute(
                                    serverUrl = serverUrl,
                                    nodeLabel = ProbeNodeCatalog.labelForUrl(serverUrl),
                                    otherRunActive = running,
                                    onOpenCatalog = { screen = Screen.Profiles },
                                    onBack = ::leaveHomeChild,
                                )
                                is Screen.DouyinObservation -> DouyinObservationScreen(onBack = ::leaveHomeChild, initialHistory = s.history)
                                is Screen.AppCompanion -> AppCompanionRoute(
                                    running = running,
                                    voiceHistoryVersion = voiceHistoryVersion,
                                    onRunTestMode = { targetMode ->
                                        tab = MainTab.Test
                                        requestManualRun(targetMode)
                                    },
                                    onOpenVoice = { screen = Screen.Voice },
                                    onOpenReachBoard = { screen = Screen.ReachBoard },
                                    onOpenResearchRecords = { screen = Screen.Research },
                                    onOpenVideoTheater = { screen = Screen.VideoTheater },
                                    onBack = ::leaveHomeChild,
                                )
                                is Screen.VideoTheater -> VideoTheaterRoute(
                                    serverUrl = serverUrl,
                                    nodeLabel = ProbeNodeCatalog.labelForUrl(serverUrl),
                                    otherRunActive = running,
                                    onBack = { screen = Screen.AppCompanion },
                                )
                                is Screen.Research -> com.aneb.probe.ui.research.ResearchRecordsScreen(
                                    onBack = { screen = Screen.AppCompanion },
                                )
                                is Screen.Voice -> VoiceRoute(
                                    nodeLabel = ProbeNodeCatalog.labelForUrl(serverUrl),
                                    sample = voiceSample,
                                    running = voiceRunning,
                                    otherRunActive = (runSession is ProbeRunSession.Running) ||
                                        auxiliaryRunning ||
                                        prototypePresentation.quickRunning ||
                                        ottState.running ||
                                        companionSession is OttCompanionSession.Running,
                                    fellBackToPacedProxy = voiceFellBack,
                                    statusNotice = voiceStatusNotice,
                                    historyVersion = voiceHistoryVersion,
                                    onStart = ::startVoiceRun,
                                    onCancel = { voiceJob?.cancel() },
                                    contSample = voiceContSample,
                                    contRunning = voiceContRunning,
                                    onStartContinuity = ::startVoiceContinuityRun,
                                    onCancelContinuity = { voiceContJob?.cancel() },
                                    exportStatus = voiceExportStatus,
                                    onExportJson = {
                                        exportVoiceRecords("json", "application/json", VoiceFormat::buildJson)
                                    },
                                    onExportCsv = {
                                        exportVoiceRecords("csv", "text/csv", VoiceFormat::buildCsv)
                                    },
                                    onBack = ::leaveHomeChild,
                                )
                                is Screen.OttTest -> OttTestScreen(
                                    state = ottState,
                                    nodeLabel = ProbeNodeCatalog.labelForUrl(serverUrl),
                                    onCancel = { ottController.cancel() },
                                    onRetest = {
                                        val spec = ottState.scenarioId?.let { OttScenarioCatalog.specForId(it) }
                                            ?: OttScenarioCatalog.specFor(HomeAppScenario.DOUYIN_SWIPE)
                                        ottController.clearFinished()
                                        ottController.startScenario(spec, serverUrl, ProbeNodeCatalog.labelForUrl(serverUrl))
                                    },
                                    onBack = {
                                        ottController.cancel()
                                        ottController.clearFinished()
                                        screen = Screen.Home
                                    },
                                    onOpenApiKeySetup = { screen = Screen.ApiProbe },
                                    companionSession = companionSession,
                                    onStartCompanion = ::startCompanionSampling,
                                    onStopCompanion = { OttCompanionService.stop(applicationContext) },
                                    isAppInstalled = { pkg -> packageManager.getLaunchIntentForPackage(pkg) != null },
                                    onOpenResultDetail = { id -> screen = Screen.OttResult(id, fromHistory = false) },
                                )
                                is Screen.OttCheckup -> OttCheckupScreen(
                                    state = ottState,
                                    nodeLabel = ProbeNodeCatalog.labelForUrl(serverUrl),
                                    onCancel = { ottController.cancel() },
                                    onRetest = {
                                        ottController.clearFinished()
                                        ottController.startCheckup(serverUrl, ProbeNodeCatalog.labelForUrl(serverUrl))
                                    },
                                    onOpenResultDetail = { id -> screen = Screen.OttResult(id, fromHistory = false) },
                                    onBack = {
                                        ottController.cancel()
                                        ottController.clearFinished()
                                        screen = Screen.Home
                                    },
                                )
                                is Screen.OttHistory -> OttHistoryRoute(
                                    onOpenDetail = { id -> screen = Screen.OttResult(id, fromHistory = true) },
                                    onBack = {
                                        screen = Screen.Home
                                        tab = MainTab.Results
                                    },
                                )
                                is Screen.OttResult -> OttResultRoute(
                                    resultId = s.resultId,
                                    companionSession = companionSession,
                                    onStartCompanion = ::startCompanionSampling,
                                    onStopCompanion = { OttCompanionService.stop(applicationContext) },
                                    isAppInstalled = { pkg -> packageManager.getLaunchIntentForPackage(pkg) != null },
                                    onOpenApiKeySetup = { screen = Screen.ApiProbe },
                                    onBack = {
                                        screen = when {
                                            s.fromHistory -> Screen.OttHistory
                                            ottState.checkup?.completed == true -> Screen.OttCheckup
                                            else -> Screen.Home
                                        }
                                    },
                                )
                                is Screen.Servers -> ServerScreen(
                                    currentUrl = serverUrl,
                                    reach = nodeReach,
                                    refreshing = nodeReachRefreshing,
                                    error = nodeReachError,
                                    onSelectE01 = {
                                        serverUrl = ProbeSettings.DEFAULT_SERVER_URL
                                        settingsStore.saveServerUrl(serverUrl)
                                        refreshNodeReachability()
                                    },
                                    onRefresh = ::refreshNodeReachability,
                                    onOpenSettings = {
                                        screen = Screen.Home
                                        tab = MainTab.Settings
                                    },
                                    onBack = ::leaveHomeChild,
                                )
                                is Screen.Share -> SharePreviewScreen(
                                    model = s.model,
                                    onBack = { screen = s.returnTo },
                                    onSave = {
                                        lifecycleScope.launch(Dispatchers.IO) {
                                            ShareCard.renderAndSave(applicationContext, s.model)
                                        }
                                    },
                                    onShare = {
                                        lifecycleScope.launch(Dispatchers.IO) {
                                            val uri = ShareCard.renderAndSave(applicationContext, s.model)
                                            withContext(Dispatchers.Main) {
                                                ShareCard.launchShare(applicationContext, uri)
                                            }
                                        }
                                    },
                                )
                            }
                            if (showMainNav) {
                                AnebTabBar(
                                    current = tab,
                                    onSelect = {
                                        tab = it
                                        if (screen !is Screen.Home) screen = Screen.Home
                                    },
                                    modifier = Modifier
                                        .align(androidx.compose.ui.Alignment.BottomCenter)
                                        .onSizeChanged { mainNavigationHeightPx = it.height },
                                )
                            }
                        }
                    }

                    permissionPrompt?.let { prompt ->
                        RadioPermissionDialog(
                            prompt = prompt,
                            onRequest = {
                                requestRadioPermissions { state ->
                                    if (state.hasFullRadioEvidence) {
                                        permissionPrompt = null
                                        when (prompt.purpose) {
                                            RadioPermissionPurpose.START_TEST ->
                                                requestRunNotificationPermission { startRun(fromAutorun = false) }
                                            RadioPermissionPurpose.DRIVE_TEST -> {
                                                driveTest = true
                                                settingsStore.saveDriveTest(true)
                                            }
                                        }
                                    } else {
                                        permissionPrompt = prompt.copy(
                                            stage = RadioPermissionStage.DENIED,
                                            state = state,
                                        )
                                    }
                                }
                            },
                            onContinueLimited = {
                                permissionPrompt = null
                                if (prompt.purpose == RadioPermissionPurpose.START_TEST) {
                                    requestRunNotificationPermission { startRun(fromAutorun = false) }
                                }
                            },
                            onOpenSettings = {
                                permissionPrompt = null
                                openAppPermissionSettings()
                            },
                            onDismiss = { permissionPrompt = null },
                        )
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // Home / History / Result 路由（Room 加载）
    // ------------------------------------------------------------------

    @Composable
    private fun HomeRoute(
        page: ClassicHomePage,
        onPage: (ClassicHomePage) -> Unit,
        running: Boolean,
        testMode: AnebTestMode,
        voiceHistoryVersion: Int,
        onTestModeChange: (AnebTestMode) -> Unit,
        notice: String?,
        connectionLabel: String,
        nodeLabel: String,
        onStart: () -> Unit,
        onStartDiagnostic: (AnebTestMode) -> Unit,
        onStartOtt: (HomeAppScenario) -> Unit,
        onStartOttCheckup: () -> Unit,
        onOpenDouyinObservation: () -> Unit,
        onOpenServer: () -> Unit,
        onOpenPrototype: () -> Unit,
        onOpenResult: (String) -> Unit,
        onOpenBasicResult: (String) -> Unit,
        onOpenVoice: () -> Unit,
        onOpenAppCompanion: () -> Unit,
        onOpenProfiles: () -> Unit,
        onOpenReachBoard: () -> Unit,
    ) {
        // 最近一次 run（run 结束 running→false 时刷新，带出上次结果 chip）
        val lastRun by produceState<TestRun?>(initialValue = null, running) {
            value = withContext(Dispatchers.IO) {
                runCatching { db.testRunDao().all().maxByOrNull { it.startedAtEpochMs } }.getOrNull()
            }
        }
        val lastBasicRun by produceState<BasicSpeedResultEntity?>(initialValue = null, running, testMode) {
            value = withContext(Dispatchers.IO) {
                runCatching {
                    val profileId = if (testMode == AnebTestMode.NETWORK_RESPONSIVENESS)
                        com.aneb.probe.engine.NetworkSpeedEngine.RESPONSIVENESS_PROFILE_ID
                    else com.aneb.probe.engine.NetworkSpeedEngine.PROFILE_ID
                    db.basicSpeedResultDao().all().filter { it.profileId == profileId }.maxByOrNull { it.startedAtEpochMs }
                }.getOrNull()
            }
        }
        val lastVoiceRun by produceState<VoiceResultEntity?>(initialValue = null, running, voiceHistoryVersion) {
            value = withContext(Dispatchers.IO) {
                runCatching { db.voiceResultDao().recent(1).firstOrNull() }.getOrNull()
            }
        }
        HomeScreen(
            page = page,
            onPage = onPage,
            lastRun = lastRun,
            lastBasicRun = lastBasicRun,
            testMode = testMode,
            onTestModeChange = onTestModeChange,
            running = running,
            notice = notice,
            connectionLabel = connectionLabel,
            nodeLabel = nodeLabel,
            onStart = onStart,
            onStartDiagnostic = onStartDiagnostic,
            onStartOtt = onStartOtt,
            onStartOttCheckup = onStartOttCheckup,
            onOpenDouyinObservation = onOpenDouyinObservation,
            onOpenServer = onOpenServer,
            onOpenPrototype = onOpenPrototype,
            onOpenLastResult = onOpenResult,
            onOpenLastBasicResult = onOpenBasicResult,
            onOpenVoice = onOpenVoice,
            showPrototypeEntry = shouldShowPrototypeEntry(),
            lastVoiceRun = lastVoiceRun,
            onOpenAppCompanion = onOpenAppCompanion,
            onOpenProfiles = onOpenProfiles,
            onOpenReachBoard = onOpenReachBoard,
        )
    }

    private data class AppCompanionData(
        val lastTokenRun: TestRun? = null,
        val lastTokenScenarios: List<ScenarioResultEntity> = emptyList(),
        val lastBasicRun: BasicSpeedResultEntity? = null,
        val lastVoiceRun: VoiceResultEntity? = null,
    )

    @Composable
    private fun AppCompanionRoute(
        running: Boolean,
        voiceHistoryVersion: Int,
        onRunTestMode: (AnebTestMode) -> Unit,
        onOpenVoice: () -> Unit,
        onOpenReachBoard: () -> Unit,
        onOpenResearchRecords: () -> Unit,
        onOpenVideoTheater: () -> Unit,
        onBack: () -> Unit,
    ) {
        val data by produceState(initialValue = AppCompanionData(), running, voiceHistoryVersion) {
            value = withContext(Dispatchers.IO) {
                runCatching {
                    val lastToken = db.testRunDao().all().maxByOrNull { it.startedAtEpochMs }
                    val tokenScenarios = lastToken?.let { db.scenarioResultDao().forRun(it.runId) }.orEmpty()
                    val lastBasic = db.basicSpeedResultDao().all()
                        .filter { it.profileId == NetworkSpeedEngine.PROFILE_ID }
                        .maxByOrNull { it.startedAtEpochMs }
                        ?: db.basicSpeedResultDao().all().maxByOrNull { it.startedAtEpochMs }
                    val lastVoice = db.voiceResultDao().recent(1).firstOrNull()
                    AppCompanionData(lastToken, tokenScenarios, lastBasic, lastVoice)
                }.getOrDefault(AppCompanionData())
            }
        }
        AppCompanionScreen(
            lastTokenRun = data.lastTokenRun,
            lastTokenScenarios = data.lastTokenScenarios,
            lastBasicRun = data.lastBasicRun,
            lastVoiceRun = data.lastVoiceRun,
            running = running,
            onRunTestMode = onRunTestMode,
            onOpenVoice = onOpenVoice,
            onOpenReachBoard = onOpenReachBoard,
            onOpenResearchRecords = onOpenResearchRecords,
            onBack = onBack,
            onOpenVideoTheater = onOpenVideoTheater,
        )
    }

    @Composable
    private fun VideoTheaterRoute(
        serverUrl: String,
        nodeLabel: String,
        otherRunActive: Boolean,
        onBack: () -> Unit,
    ) {
        val scope = rememberCoroutineScope()
        val engine = remember { VideoStreamingEngine() }
        var job by remember { mutableStateOf<Job?>(null) }
        var videoRunning by remember { mutableStateOf(false) }
        var autoSwipePreset by remember { mutableStateOf(VideoStreamingEngine.AutoSwipePreset.EVERY_5S) }
        var playlist by remember {
            mutableStateOf(VideoFeedCatalog.buildShuffledPlaylist("init-${System.currentTimeMillis()}"))
        }
        var snapshot by remember { mutableStateOf<VideoStreamingEngine.LiveSnapshot?>(null) }
        var error by remember { mutableStateOf<String?>(null) }

        VideoStreamingTheaterScreen(
            nodeLabel = nodeLabel,
            running = videoRunning,
            otherRunActive = otherRunActive,
            autoSwipePreset = autoSwipePreset,
            onAutoSwipePresetChange = { preset ->
                autoSwipePreset = preset
                engine.setAutoSwipePreset(preset)
            },
            playlist = playlist,
            snapshot = snapshot,
            error = error,
            onStart = {
                if (!videoRunning && !otherRunActive) {
                    if (!hasActiveNetwork()) {
                        error = "当前没有可用网络。连接 WiFi 或蜂窝网络后再试。"
                        return@VideoStreamingTheaterScreen
                    }
                    job?.cancel()
                    error = null
                    snapshot = null
                    val runId = "vid-${UUID.randomUUID()}"
                    val runPlaylist = VideoFeedCatalog.buildShuffledPlaylist(runId)
                    playlist = runPlaylist
                    videoRunning = true
                    job = scope.launch {
                        try {
                            val pair = ReachabilityProbe.deriveE01Pair(serverUrl)
                            val reach = if (pair == null) null else {
                                withContext(Dispatchers.IO) {
                                    runCatching { ReachabilityProbe().probeDual(pair.first, pair.second) }.getOrNull()
                                }
                            }
                            val targetBase = ReachabilityProbe.preferredMeasureBase(serverUrl, reach)
                            engine.run(
                                serverBase = targetBase,
                                runId = runId,
                                autoSwipePreset = autoSwipePreset,
                                durationMs = autoSwipePreset.defaultDurationMs,
                                catalogSize = runPlaylist.size,
                            ).collect { snap ->
                                snapshot = snap
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            error = "短视频流压测失败：${e.message ?: e.javaClass.simpleName}"
                        } finally {
                            videoRunning = false
                        }
                    }
                }
            },
            onCancel = { job?.cancel() },
            onSwipeNext = { engine.requestSwipeNext() },
            onBack = {
                job?.cancel()
                onBack()
            },
        )
    }

    @Composable
    private fun BasicResultRoute(
        runId: String,
        onBack: () -> Unit,
        onOpenAppCompanion: () -> Unit,
    ) {
        val result by produceState<com.aneb.probe.engine.BasicSpeedResult?>(initialValue = null, runId) {
            value = withContext(Dispatchers.IO) {
                runCatching {
                    val body = runCatching { db.reportBodyDao().forRun(runId)?.body }.getOrNull()
                    db.basicSpeedResultDao().byId(runId)?.toDomain()?.copy(
                        responsivenessJson = body?.takeIf {
                            runCatching { com.aneb.probe.engine.LoadedResponsiveness.decode(it).runId == runId }.getOrDefault(false)
                        },
                    )
                }.getOrNull()
            }
        }
        val loaded = result
        if (loaded != null) {
            BasicSpeedResultScreen(
                result = loaded,
                onBack = onBack,
                onOpenAppCompanion = onOpenAppCompanion,
            )
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) {
                Text("未找到基础测速记录", color = AnebTheme.colors.muted)
            }
        }
    }

    @Composable
    private fun HistoryRoute(
        onOpenOttHistory: () -> Unit,
        onOpenDouyinHistory: () -> Unit,
        onOpen: (String) -> Unit,
        onOpenBasic: (String) -> Unit,
        onOpenVoice: () -> Unit,
        voiceHistoryVersion: Int,
        onGenerateReport: () -> Unit,
        onBack: () -> Unit,
        showBack: Boolean = true,
        researchBottomInset: Dp = 0.dp,
    ) {
        var researchOpen by rememberSaveable { mutableStateOf(false) }
        if (researchOpen) {
            Box(Modifier.fillMaxSize().padding(bottom = researchBottomInset)) {
                com.aneb.probe.ui.research.ResearchRecordsScreen(onBack = { researchOpen = false })
            }
            return
        }
        val history by produceState(initialValue = HistoryData(), voiceHistoryVersion) {
            value = withContext(Dispatchers.IO) {
                val tokenRuns = db.testRunDao().all()
                val scenariosByRunId = db.scenarioResultDao().all().groupBy { it.runId }
                val basicRuns = db.basicSpeedResultDao().all()
                val loadedResponsivenessByRunId = basicRuns
                    .filter { it.profileId == NetworkSpeedEngine.RESPONSIVENESS_PROFILE_ID }
                    .mapNotNull { run ->
                        val body = runCatching { db.reportBodyDao().forRun(run.runId)?.body }.getOrNull()
                            ?: return@mapNotNull null
                        runCatching { LoadedResponsiveness.decode(body) }
                            .getOrNull()
                            ?.let { run.runId to it }
                    }
                    .toMap()
                val radioSamplesByRunId = tokenRuns
                    .filter { run ->
                        run.transport.contains("cellular", ignoreCase = true) ||
                            scenariosByRunId[run.runId].orEmpty().any {
                                it.netTransport?.contains("cellular", ignoreCase = true) == true
                            }
                    }
                    .associate { run -> run.runId to db.radioSampleDao().forRun(run.runId) }
                HistoryData(
                    tokenRuns = tokenRuns,
                    basicRuns = basicRuns,
                    voiceResults = db.voiceResultDao().recent(50),
                    scenariosByRunId = scenariosByRunId,
                    radioSamplesByRunId = radioSamplesByRunId,
                    loadedResponsivenessByRunId = loadedResponsivenessByRunId,
                )
            }
        }
        val scope = rememberCoroutineScope()
        var comparisonExportStatus by remember { mutableStateOf<String?>(null) }
        var comparisonActionBusy by remember { mutableStateOf(false) }
        var comparisonStatusToken by remember { mutableIntStateOf(0) }

        HistoryScreen(
            runs = history.tokenRuns,
            basicRuns = history.basicRuns,
            onOpen = onOpen,
            onOpenBasic = onOpenBasic,
            onGenerateReport = onGenerateReport,
            onBack = onBack,
            showBack = showBack,
            onOpenResearch = { researchOpen = true },
            onOpenOttHistory = onOpenOttHistory,
            onOpenDouyinHistory = onOpenDouyinHistory,
            voiceResults = history.voiceResults,
            onOpenVoice = onOpenVoice,
            scenariosByRunId = history.scenariosByRunId,
            radioSamplesByRunId = history.radioSamplesByRunId,
            loadedResponsivenessByRunId = history.loadedResponsivenessByRunId,
            comparisonExportStatus = comparisonExportStatus,
            comparisonActionBusy = comparisonActionBusy,
            onExportComparisonMarkdown = { compatible ->
                if (!comparisonActionBusy) {
                    comparisonActionBusy = true
                    val startToken = comparisonStatusToken
                    scope.launch {
                        try {
                            val line = withContext(Dispatchers.IO) {
                                val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                                val fileName = "aneb_compare_$ts.md"
                                val markdown = PairedComparisonFormat.buildMarkdown(compatible)
                                val outcome = Exporter.exportToDownloads(
                                    context = applicationContext,
                                    fileName = fileName,
                                    mimeType = "text/markdown",
                                    content = markdown,
                                )
                                "COMPARE_EXPORT file=$fileName bytes=${outcome.bytes} " +
                                    "status=${if (outcome.ok) "ok" else "fail"} " +
                                    "uri=${outcome.uri ?: "null"} error=${outcome.error?.replace(' ', '_') ?: "none"}"
                            }
                            android.util.Log.i("AnebProbe", line)
                            if (comparisonStatusToken == startToken) {
                                comparisonExportStatus = line
                            }
                        } finally {
                            comparisonActionBusy = false
                        }
                    }
                }
            },
            onShareComparisonImage = { compatible ->
                if (!comparisonActionBusy) {
                    comparisonActionBusy = true
                    val startToken = comparisonStatusToken
                    scope.launch {
                        try {
                            val model = PairedComparisonShareCard.toShareModel(compatible)
                            val saveOutcome = withContext(Dispatchers.IO) {
                                PairedComparisonShareCard.renderAndSave(applicationContext, model)
                            }
                            val line = if (saveOutcome.ok && saveOutcome.uri != null) {
                                val launched = PairedComparisonShareCard.launchShare(applicationContext, saveOutcome.uri)
                                "COMPARE_SHARE status=${if (launched) "ok" else "saved_only"} uri=${saveOutcome.uri}"
                            } else {
                                "COMPARE_SHARE status=fail error=${saveOutcome.error ?: "unknown"}"
                            }
                            android.util.Log.i("AnebProbe", line)
                            if (comparisonStatusToken == startToken) {
                                comparisonExportStatus = line
                            }
                        } finally {
                            comparisonActionBusy = false
                        }
                    }
                }
            },
            onClearComparisonStatus = {
                comparisonStatusToken += 1
                comparisonExportStatus = null
            },
        )
    }

    @Composable
    private fun OttHistoryRoute(
        onOpenDetail: (String) -> Unit,
        onBack: () -> Unit,
    ) {
        val results by produceState<List<OttScenarioResult>>(initialValue = emptyList()) {
            value = withContext(Dispatchers.IO) {
                runCatching { OttResultStore(applicationContext).list() }.getOrDefault(emptyList())
            }
        }
        OttHistoryScreen(
            results = results,
            onOpenDetail = onOpenDetail,
            onBack = onBack,
        )
    }

    @Composable
    private fun OttResultRoute(
        resultId: String,
        companionSession: OttCompanionSession,
        onStartCompanion: (OttScenarioResult, Int) -> Unit,
        onStopCompanion: () -> Unit,
        isAppInstalled: (String) -> Boolean,
        onOpenApiKeySetup: () -> Unit,
        onBack: () -> Unit,
    ) {
        val loaded by produceState<OttScenarioResult?>(initialValue = null, resultId, companionSession) {
            value = withContext(Dispatchers.IO) {
                runCatching { OttResultStore(applicationContext).getById(resultId) }.getOrNull()
            }
        }
        val r = loaded
        if (r != null) {
            OttScenarioResultView(
                result = r,
                onRetest = null,
                onBack = onBack,
                onOpenApiKeySetup = onOpenApiKeySetup,
                companionSession = companionSession,
                onStartCompanion = { sec -> onStartCompanion(r, sec) },
                onStopCompanion = onStopCompanion,
                isAppInstalled = isAppInstalled,
            )
        } else {
            androidx.compose.foundation.layout.Column(
                Modifier.fillMaxSize().padding(16.dp),
                horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally,
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
            ) {
                Text("未找到该 OTT 实测记录", color = AnebTheme.colors.muted)
                androidx.compose.material3.TextButton(onClick = onBack) {
                    Text("返回", color = AnebTheme.colors.brand)
                }
            }
        }
    }

    @Composable
    private fun VoiceRoute(
        nodeLabel: String,
        sample: VoiceRunner.Sample?,
        running: Boolean,
        otherRunActive: Boolean,
        fellBackToPacedProxy: Boolean,
        statusNotice: String?,
        historyVersion: Int,
        onStart: () -> Unit,
        onCancel: () -> Unit,
        contSample: VoiceRunner.Sample?,
        contRunning: Boolean,
        onStartContinuity: () -> Unit,
        onCancelContinuity: () -> Unit,
        exportStatus: String?,
        onExportJson: () -> Unit,
        onExportCsv: () -> Unit,
        onBack: () -> Unit,
    ) {
        val recentVoice by produceState<List<VoiceResultEntity>>(initialValue = emptyList(), historyVersion) {
            value = withContext(Dispatchers.IO) {
                VoiceResultRepository(db.voiceResultDao()).recent(20)
            }
        }
        VoiceScreen(
            nodeLabel = nodeLabel,
            sample = sample,
            running = running,
            otherRunActive = otherRunActive,
            fellBackToPacedProxy = fellBackToPacedProxy,
            statusNotice = statusNotice,
            onStart = onStart,
            onCancel = onCancel,
            contSample = contSample,
            contRunning = contRunning,
            onStartContinuity = onStartContinuity,
            onCancelContinuity = onCancelContinuity,
            recentVoice = recentVoice,
            exportStatus = exportStatus,
            onExportJson = onExportJson,
            onExportCsv = onExportCsv,
            onBack = onBack,
        )
    }

    private data class HistoryData(
        val tokenRuns: List<TestRun> = emptyList(),
        val basicRuns: List<BasicSpeedResultEntity> = emptyList(),
        val voiceResults: List<VoiceResultEntity> = emptyList(),
        val scenariosByRunId: Map<String, List<ScenarioResultEntity>> = emptyMap(),
        val radioSamplesByRunId: Map<String, List<RadioSampleEntity>> = emptyMap(),
        val loadedResponsivenessByRunId: Map<String, LoadedResponsivenessReport> = emptyMap(),
    )

    @Composable
    private fun ExperienceMapRoute() {
        val points by produceState(initialValue = emptyList<ExperienceMapPoint>()) {
            value = withContext(Dispatchers.IO) {
                val runs = db.testRunDao().all().associateBy { it.runId }
                val rttByRun = db.scenarioResultDao().all()
                    .groupBy { it.runId }
                    .mapValues { (_, rows) -> rows.mapNotNull { it.n1RttP50Ms }.takeIf { it.isNotEmpty() }?.average() }
                db.radioSampleDao().withCoordinates().mapNotNull { sample ->
                    val runId = sample.runId ?: return@mapNotNull null
                    val lat = sample.lat ?: return@mapNotNull null
                    val lon = sample.lon ?: return@mapNotNull null
                    ExperienceMapPoint(
                        runId = runId,
                        tsNanos = sample.tsNanos,
                        lat = lat,
                        lon = lon,
                        accuracyM = sample.accuracyM,
                        aqsScore = runs[runId]?.aqsScore,
                        rttMs = rttByRun[runId],
                    )
                }
            }
        }
        ExperienceMapScreen(points)
    }

    private data class ProfileCatalogData(
        val profiles: List<ScenarioProfile> = emptyList(),
        val source: String? = null,
        val warnings: List<String> = emptyList(),
        val loading: Boolean = true,
        val error: String? = null,
        val resolvedBase: String = "",
    )

    @Composable
    private fun MultimodalTheaterRoute(
        serverUrl: String,
        nodeLabel: String,
        otherRunActive: Boolean,
        onOpenCatalog: () -> Unit,
        onBack: () -> Unit,
    ) {
        val scope = rememberCoroutineScope()
        var quickMode by rememberSaveable { mutableStateOf(true) }
        var simJob by remember { mutableStateOf<Job?>(null) }
        var simRunning by remember { mutableStateOf(false) }
        val simLogs = remember { mutableStateListOf<String>() }
        var simProgress by remember { mutableStateOf<BehaviorTraceRunner.LiveTraceProgress?>(null) }
        var simResult by remember { mutableStateOf<BehaviorTraceRunner.BehaviorTraceRunResult?>(null) }
        var simError by remember { mutableStateOf<String?>(null) }

        MultimodalTheaterScreen(
            nodeLabel = nodeLabel,
            quickMode = quickMode,
            onQuickModeChange = { next ->
                if (!simRunning) {
                    quickMode = next
                    simProgress = null
                    simResult = null
                    simError = null
                }
            },
            running = simRunning,
            otherRunActive = otherRunActive,
            liveProgress = simProgress,
            result = simResult,
            logs = simLogs.toList(),
            error = simError,
            onStart = {
                if (!simRunning && !otherRunActive) {
                    if (!hasActiveNetwork()) {
                        simError = "当前没有可用网络。连接 WiFi 或蜂窝网络后再试。"
                        return@MultimodalTheaterScreen
                    }
                    simJob?.cancel()
                    simLogs.clear()
                    simProgress = null
                    simResult = null
                    simError = null
                    simRunning = true
                    val useQuickMode = quickMode
                    simJob = scope.launch {
                        var progressJob: Job? = null
                        try {
                            val pair = ReachabilityProbe.deriveE01Pair(serverUrl)
                            val reach = if (pair == null) null else {
                                withContext(Dispatchers.IO) {
                                    runCatching { ReachabilityProbe().probeDual(pair.first, pair.second) }.getOrNull()
                                }
                            }
                            val targetBase = ReachabilityProbe.preferredMeasureBase(serverUrl, reach)
                            val repo = ProfileRepository(applicationContext)
                            val v2Profile = repo.loadV2Profiles().firstOrNull {
                                it.modeId == ScenarioProfile.MODE_TOKEN_SIMULATION
                            } ?: error("未找到内置多模态 v2 Profile")
                            val jsonl = repo.loadV2TraceJsonl(v2Profile.profileId)
                            val fullPlan = withContext(Dispatchers.Default) {
                                BehaviorTracePlan.parse(jsonl, v2Profile)
                            }
                            val plan = if (useQuickMode) fullPlan.quickMultimodalSample() else fullPlan
                            val runner = BehaviorTraceRunner()
                            progressJob = launch {
                                runner.liveProgress.collect { p -> simProgress = p }
                            }
                            runner.run(
                                BehaviorTraceRunner.Config(
                                    serverBase = targetBase,
                                    profile = v2Profile,
                                    tracePlan = plan,
                                    runId = "v2-${UUID.randomUUID()}",
                                ),
                            ).collect { line ->
                                simLogs.add(line)
                            }
                            simResult = runner.result.value
                        } catch (e: CancellationException) {
                            simLogs.add("V2_RUN_CANCELLED")
                            throw e
                        } catch (e: Exception) {
                            simError = "多模态实战失败：${e.message ?: e.javaClass.simpleName}"
                        } finally {
                            progressJob?.cancel()
                            simRunning = false
                        }
                    }
                }
            },
            onCancel = { simJob?.cancel() },
            onOpenCatalog = {
                simJob?.cancel()
                onOpenCatalog()
            },
            onBack = {
                simJob?.cancel()
                onBack()
            },
        )
    }

    @Composable
    private fun ProfileCatalogRoute(
        serverUrl: String,
        otherRunActive: Boolean,
        onStartTestMode: (AnebTestMode) -> Unit,
        onOpenVoice: () -> Unit,
        onBack: () -> Unit,
    ) {
        var refreshTick by rememberSaveable { mutableIntStateOf(0) }
        val scope = rememberCoroutineScope()
        var simJob by remember { mutableStateOf<Job?>(null) }
        var simRunning by remember { mutableStateOf(false) }
        val simLogs = remember { mutableStateListOf<String>() }
        var simResult by remember { mutableStateOf<BehaviorTraceRunner.BehaviorTraceRunResult?>(null) }
        var simError by remember { mutableStateOf<String?>(null) }

        val catalog by produceState(
            initialValue = ProfileCatalogData(resolvedBase = serverUrl),
            serverUrl,
            refreshTick,
        ) {
            value = ProfileCatalogData(loading = true, resolvedBase = serverUrl)
            value = withContext(Dispatchers.IO) {
                try {
                    // Profile 目录属于配置读取，不参与测量或评分，但仍需复用 E-01 的
                    // SNI-RST 双通道选路。否则测速能够自动走 bare-IP，目录页却会误退回
                    // APK 副本，给用户造成“节点配置未核验”的假象。
                    val pair = ReachabilityProbe.deriveE01Pair(serverUrl)
                    val reach = if (pair == null) {
                        null
                    } else {
                        try {
                            ReachabilityProbe().probeDual(pair.first, pair.second)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            null
                        }
                    }
                    val catalogBase = ReachabilityProbe.preferredMeasureBase(serverUrl, reach)
                    if (catalogBase.trimEnd('/') != serverUrl.trim().trimEnd('/')) {
                        android.util.Log.i(
                            "AnebProbe",
                            "PROFILE_CATALOG_ROUTE route=bare_ip reason=sni_rst_ip_ok",
                        )
                    }
                    val repo = ProfileRepository(applicationContext)
                    val loaded = repo.load(AnebClient(), catalogBase)
                    val v2Profiles = repo.loadV2Profiles()
                    val merged = (loaded.profiles.values + v2Profiles)
                        .distinctBy { "${it.profileId}@${it.version}" }
                        .sortedWith(compareBy({ it.modeId }, { it.profileId }))
                    ProfileCatalogData(
                        profiles = merged,
                        source = loaded.source,
                        warnings = loaded.warnings,
                        loading = false,
                        resolvedBase = catalogBase,
                    )
                } catch (_: Exception) {
                    ProfileCatalogData(
                        loading = false,
                        error = "Profile 目录读取失败，请检查节点或重新安装 APK。",
                        resolvedBase = serverUrl,
                    )
                }
            }
        }
        ProfileCatalogScreen(
            profiles = catalog.profiles,
            source = catalog.source,
            warnings = catalog.warnings,
            loading = catalog.loading,
            error = catalog.error,
            onRefresh = { refreshTick += 1 },
            onBack = {
                simJob?.cancel()
                onBack()
            },
            otherRunActive = otherRunActive,
            onStartTestMode = { targetMode ->
                simJob?.cancel()
                onStartTestMode(targetMode)
            },
            onOpenVoice = {
                simJob?.cancel()
                onOpenVoice()
            },
            onRunV2Simulation = { profile ->
                if (!simRunning) {
                    simJob?.cancel()
                    simLogs.clear()
                    simResult = null
                    simError = null
                    simRunning = true
                    val targetBase = catalog.resolvedBase.ifBlank { serverUrl }
                    simJob = scope.launch {
                        try {
                            val repo = ProfileRepository(applicationContext)
                            val jsonl = repo.loadV2TraceJsonl(profile.profileId)
                            val plan = withContext(Dispatchers.Default) {
                                BehaviorTracePlan.parse(jsonl, profile)
                            }
                            val runner = BehaviorTraceRunner()
                            runner.run(
                                BehaviorTraceRunner.Config(
                                    serverBase = targetBase,
                                    profile = profile,
                                    tracePlan = plan,
                                    runId = "v2-${UUID.randomUUID()}",
                                ),
                            ).collect { line ->
                                simLogs.add(line)
                            }
                            simResult = runner.result.value
                        } catch (e: CancellationException) {
                            simLogs.add("V2_RUN_CANCELLED")
                            throw e
                        } catch (e: Exception) {
                            simError = "v2 仿真失败：${e.message ?: e.javaClass.simpleName}"
                        } finally {
                            simRunning = false
                        }
                    }
                }
            },
            onCancelV2Simulation = { simJob?.cancel() },
            v2SimulationRunning = simRunning,
            v2SimulationLogs = simLogs.toList(),
            v2SimulationResult = simResult,
            v2SimulationError = simError,
        )
    }

    // ------------------------------------------------------------------
    // 敏感度报告路由（analysis layer ③：多次 run → ReportMapper → ReportAnalyzer → ReportScreen）
    // ------------------------------------------------------------------

    @Composable
    private fun ReportRoute(onBack: () -> Unit) {
        val analysis by produceState<com.aneb.probe.scoring.ReportAnalyzer.ReportAnalysis?>(
            initialValue = null,
        ) {
            value = withContext(Dispatchers.IO) {
                val runs = db.testRunDao().all()
                val withScenarios = runs.map { run ->
                    run to db.scenarioResultDao().forRun(run.runId)
                }
                val summaries = ReportMapper.toRunSummaries(withScenarios)
                // 会话中断率：取有 C1 实测的 run 的中位数（真实测量，供上行重发投影；无则 null）
                val dropRates = runs.mapNotNull { it.aqsV02C1DropRate }.sorted()
                val sessionDrop = if (dropRates.isEmpty()) null else dropRates[dropRates.size / 2]
                com.aneb.probe.scoring.ReportAnalyzer.analyze(summaries, sessionDrop)
            }
        }
        var exportStatus by remember { mutableStateOf<String?>(null) }
        val a = analysis
        ReportScreen(
            analysis = a,
            exportStatus = exportStatus,
            onExportMarkdown = {
                if (a != null) {
                    doExportReport("md", "text/markdown", ReportFormat.buildMarkdown(a)) { exportStatus = it }
                }
            },
            onExportJson = {
                if (a != null) {
                    doExportReport("json", "application/json", ReportFormat.buildJson(a)) { exportStatus = it }
                }
            },
            onShare = {
                if (a != null) {
                    val body = ReportFormat.buildMarkdown(a)
                    val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(android.content.Intent.EXTRA_SUBJECT, "ANEB 分层测试敏感度报告")
                        putExtra(android.content.Intent.EXTRA_TEXT, body)
                    }
                    android.util.Log.i("AnebProbe", "REPORT_SHARE chars=${body.length}")
                    runCatching {
                        startActivity(android.content.Intent.createChooser(send, "分享报告"))
                    }.onFailure {
                        exportStatus = "未找到可分享报告的应用"
                    }
                }
            },
            onBack = onBack,
        )
    }

    private fun doExportReport(
        format: String,
        mime: String,
        content: String,
        onStatus: (String) -> Unit,
    ) {
        lifecycleScope.launch(Dispatchers.IO) {
            val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val fileName = "aneb_report_$ts.$format"
            val outcome = Exporter.exportToDownloads(applicationContext, fileName, mime, content)
            val line =
                "REPORT_EXPORT format=$format file=$fileName bytes=${outcome.bytes} " +
                    "status=${if (outcome.ok) "ok" else "fail"} " +
                    "uri=${outcome.uri ?: "null"} error=${outcome.error?.replace(' ', '_') ?: "none"}"
            android.util.Log.i("AnebProbe", line)
            withContext(Dispatchers.Main) { onStatus(line) }
        }
    }

    private data class ResultData(
        val run: TestRun?,
        val scenarios: List<ScenarioResultEntity>,
        val reportJson: String?,
        val trackPoints: List<GeoTrack.Point>,
        val loaded: Boolean,
    )

    @Composable
    private fun ResultRoute(
        runId: String,
        onBack: () -> Unit,
        onOpenShare: (ShareCard.Model) -> Unit,
        onOpenVoice: () -> Unit,
        onOpenAppCompanion: () -> Unit,
    ) {
        val data by produceState(
            initialValue = ResultData(null, emptyList(), null, emptyList(), loaded = false),
            runId,
        ) {
            value = withContext(Dispatchers.IO) {
                ResultData(
                    run = runCatching { db.testRunDao().byId(runId) }.getOrNull(),
                    scenarios = runCatching { db.scenarioResultDao().forRun(runId) }.getOrDefault(emptyList()),
                    reportJson = runCatching { db.reportBodyDao().forRun(runId)?.body }.getOrNull(),
                    trackPoints = runCatching {
                        db.radioSampleDao().forRun(runId)
                            .filter { it.lat != null && it.lon != null }
                            .map { GeoTrack.Point(it.tsNanos, it.lat, it.lon, it.accuracyM) }
                    }.getOrDefault(emptyList()),
                    loaded = true,
                )
            }
        }
        var exportStatus by remember(runId) { mutableStateOf<String?>(null) }

        if (!data.loaded) {
            Text("加载中…", modifier = Modifier.padding(16.dp))
            return
        }
        val trackSummaries: Map<Long, GeoTrack.Summary> =
            if (data.trackPoints.isEmpty()) {
                emptyMap()
            } else {
                data.scenarios.associate { s ->
                    s.id to GeoTrack.summarize(data.trackPoints, s.startedAtNanos, s.endedAtNanos)
                }
            }
        ResultScreen(
            run = data.run,
            scenarios = data.scenarios,
            hasReportJson = data.reportJson != null,
            reportJson = data.reportJson,
            exportStatus = exportStatus,
            onExportJson = {
                val body = data.reportJson ?: return@ResultScreen
                doExport(runId, "json", "application/json", body) { exportStatus = it }
            },
            onExportCsv = {
                val run = data.run ?: return@ResultScreen
                doExport(runId, "csv", "text/csv", ResultFormat.buildCsv(run, data.scenarios)) {
                    exportStatus = it
                }
            },
            onBack = onBack,
            trackSummaries = trackSummaries,
            hasTrack = data.trackPoints.isNotEmpty(),
            onExportTrack = {
                doExport(runId, "track.csv", "text/csv", GeoTrack.buildTrackCsv(data.trackPoints)) {
                    exportStatus = it
                }
            },
            onShare = onOpenShare,
            onOpenVoice = onOpenVoice,
            onOpenAppCompanion = onOpenAppCompanion,
        )
    }

    private fun doExport(
        runId: String,
        format: String,
        mime: String,
        content: String,
        onStatus: (String) -> Unit,
    ) {
        lifecycleScope.launch(Dispatchers.IO) {
            val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val fileName = "aneb_${runId.take(8)}_$ts.$format"
            val outcome = Exporter.exportToDownloads(applicationContext, fileName, mime, content)
            val line =
                "EXPORT run_id=$runId format=$format file=$fileName bytes=${outcome.bytes} " +
                    "status=${if (outcome.ok) "ok" else "fail"} " +
                    "uri=${outcome.uri ?: "null"} error=${outcome.error?.replace(' ', '_') ?: "none"}"
            android.util.Log.i("AnebProbe", line)
            withContext(Dispatchers.Main) { onStatus(line) }
        }
    }

    // ------------------------------------------------------------------
    // API Probe 路由（阶段 2：真实 API 探针，独立入口）
    // ------------------------------------------------------------------

    @Composable
    private fun ApiProbeRoute(
        onBack: () -> Unit,
        onOpenReachBoard: () -> Unit,
        showBack: Boolean = true,
    ) {
        val keyStore = remember { ApiKeyStore(applicationContext) }
        var provider by rememberSaveable { mutableStateOf(keyStore.provider) }
        var baseUrl by rememberSaveable { mutableStateOf(keyStore.effectiveBaseUrl()) }
        var model by rememberSaveable { mutableStateOf(keyStore.effectiveModel()) }
        var selectedPresetId by rememberSaveable { mutableStateOf<String?>(null) }
        var keyInput by remember { mutableStateOf("") }
        var hasStoredKey by remember { mutableStateOf(keyStore.hasKey()) }
        var running by remember { mutableStateOf(false) }
        var exportStatus by remember { mutableStateOf<String?>(null) }
        val logs = remember { mutableStateListOf<String>() }
        var results by remember { mutableStateOf(emptyList<com.aneb.probe.data.ApiProbeResultEntity>()) }
        var resultsVersion by remember { mutableIntStateOf(0) }

        LaunchedEffect(resultsVersion) {
            results = withContext(Dispatchers.IO) { db.apiProbeResultDao().recent(20) }
        }

        fun addLog(line: String) {
            android.util.Log.i("AnebProbe", line)
            logs.add(line)
        }

        ApiProbeScreen(
            provider = provider,
            onProviderChange = { p ->
                provider = p
                if (baseUrl == LlmProvider.ANTHROPIC.defaultBaseUrl ||
                    baseUrl == LlmProvider.OPENAI_COMPAT.defaultBaseUrl
                ) {
                    baseUrl = p.defaultBaseUrl
                }
                if (model == LlmProvider.ANTHROPIC.defaultModel ||
                    model == LlmProvider.OPENAI_COMPAT.defaultModel
                ) {
                    model = p.defaultModel
                }
            },
            baseUrl = baseUrl,
            onBaseUrlChange = { baseUrl = it },
            model = model,
            onModelChange = { model = it },
            keyInput = keyInput,
            onKeyInputChange = { keyInput = it },
            hasStoredKey = hasStoredKey,
            keyStoreEncrypted = keyStore.encrypted,
            onSaveConfig = {
                keyStore.provider = provider
                keyStore.baseUrlOverride = baseUrl.takeIf { it != provider.defaultBaseUrl }
                keyStore.modelOverride = model.takeIf { it != provider.defaultModel }
                if (keyInput.isNotBlank()) {
                    val keySaved = keyStore.setApiKey(keyInput)
                    keyInput = ""
                    if (!keySaved) addLog("APIPROBE_CONFIG key_rejected reason=secure_storage_unavailable")
                }
                hasStoredKey = keyStore.hasKey()
                addLog("APIPROBE_CONFIG saved provider=${provider.id} key_present=$hasStoredKey")
            },
            onClearKey = {
                keyStore.setApiKey(null)
                hasStoredKey = false
                addLog("APIPROBE_CONFIG key_cleared")
            },
            running = running,
            onRun = {
                val key = keyStore.apiKey()
                if (key == null) {
                    addLog("APIPROBE_SKIP reason=E-03_no_key")
                } else if (!running) {
                    running = true
                    lifecycleScope.launch {
                        try {
                            ApiProbe(applicationContext).run(
                                ApiProbe.Config(provider, baseUrl, model, key)
                            ) { line -> withContext(Dispatchers.Main) { addLog(line) } }
                            resultsVersion++
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            addLog("APIPROBE_FAILED error=${e.javaClass.simpleName}")
                        } finally {
                            running = false
                        }
                    }
                }
            },
            logs = logs,
            results = results,
            exportStatus = exportStatus,
            onExport = {
                lifecycleScope.launch(Dispatchers.IO) {
                    val all = db.apiProbeResultDao().all()
                    val body = ApiProbeReport.buildJson(all, keyStore.apiKey())
                    val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                    val fileName = "aneb_apiprobe_$ts.json"
                    val outcome = Exporter.exportToDownloads(
                        applicationContext, fileName, "application/json", body,
                    )
                    val line =
                        "APIPROBE_EXPORT file=$fileName bytes=${outcome.bytes} " +
                            "status=${if (outcome.ok) "ok" else "fail"} " +
                            "claim_scope=${ApiProbeReport.CLAIM_SCOPE}"
                    android.util.Log.i("AnebProbe", line)
                    withContext(Dispatchers.Main) { exportStatus = line }
                }
            },
            // 预置接入（mode②）：选中预置自动填 provider/base/model；key 处理逐字不变。
            presets = ProviderPresets.all,
            selectedPresetId = selectedPresetId,
            onSelectPreset = { p ->
                selectedPresetId = p.id
                provider = p.toLlmProvider()
                baseUrl = p.baseUrl
                model = p.defaultModel
            },
            onOpenReachBoard = onOpenReachBoard,
            onBack = onBack,
            showBack = showBack,
        )
    }

    // ------------------------------------------------------------------
    // 可达性看板路由（mode①：AiReachabilityProbe 无 key 连接层探测，best-effort、不进 AQS）
    // ------------------------------------------------------------------

    @Composable
    private fun ReachBoardRoute(onBack: () -> Unit) {
        var rows by remember { mutableStateOf(emptyList<AiReachabilityProbe.Result>()) }
        var running by remember { mutableStateOf(false) }
        var lastRunLabel by remember { mutableStateOf<String?>(null) }
        ReachabilityBoardScreen(
            rows = rows,
            running = running,
            onRun = {
                if (!running) {
                    running = true
                    // 起跑先把全部预置播种为 UNPROBED，随 onResult 逐条就地更新（看板逐条亮起，不再像卡死）
                    rows = ProviderPresets.all.map { p ->
                        AiReachabilityProbe.Result(
                            presetId = p.id,
                            displayName = p.displayName,
                            host = runCatching { java.net.URI(p.baseUrl).host }.getOrNull() ?: p.baseUrl,
                            status = AiReachabilityProbe.Status.UNPROBED,
                            tlsHandshakeMs = null,
                            connectMs = null,
                            httpCode = null,
                            verified = p.verified,
                            note = null,
                        )
                    }
                    lifecycleScope.launch {
                        try {
                            val probed = withContext(Dispatchers.IO) {
                                AiReachabilityProbe().probeAll(ProviderPresets.all) { r ->
                                    withContext(Dispatchers.Main) {
                                        rows = rows.map { if (it.presetId == r.presetId) r else it }
                                    }
                                }
                            }
                            val ok = probed.count { it.status == AiReachabilityProbe.Status.OK }
                            lastRunLabel = "刚刚 · ${probed.size} 家 · $ok 通"
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            android.util.Log.i(
                                "AnebProbe",
                                "AIREACH_FAILED error=${e.javaClass.simpleName}",
                            )
                        } finally {
                            running = false
                        }
                    }
                }
            },
            onBack = onBack,
            lastRunLabel = lastRunLabel,
            claimScopeNote =
                "连接层口径（${AiReachabilityProbe.CLAIM_SCOPE}）：仅判定能否完成 TLS 握手" +
                    "（拿到任意 HTTP 响应即通），不测 TTFT、不进 AQS，不看 2xx/4xx 语义。",
        )
    }

    /**
     * API 探针 adb 自动化（模拟器 E2E 验收；仅 debug 构建生效）。结果只看 logcat 的
     * APIPROBE_RESULT 行（tag=AnebProbe），不落 UI。
     */
    private fun maybeApiProbeAutorun() {
        if (!BuildConfig.DEBUG) return
        if (intent?.getBooleanExtra("apiprobe_autorun", false) != true) return
        val server = intent?.getStringExtra("apiprobe_server") ?: return
        val key = intent?.getStringExtra("apiprobe_key") ?: return
        val provider = when (intent?.getStringExtra("apiprobe_provider")?.lowercase()) {
            "anthropic" -> LlmProvider.ANTHROPIC
            else -> LlmProvider.OPENAI_COMPAT
        }
        val model = intent?.getStringExtra("apiprobe_model") ?: provider.defaultModel
        lifecycleScope.launch {
            try {
                ApiProbe(applicationContext).run(
                    ApiProbe.Config(provider, server, model, key)
                ) { line -> android.util.Log.i("AnebProbe", line) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.i("AnebProbe", "APIPROBE_FAILED error=${e.javaClass.simpleName}")
            }
        }
    }

    override fun onDestroy() {
        if (keepScreenOnPolicy.held) {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        keepScreenOnPolicy.onDestroy()
        super.onDestroy()
    }
}
