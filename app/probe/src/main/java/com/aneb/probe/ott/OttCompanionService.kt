package com.aneb.probe.ott

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import aneb.livepanel.AndroidDeviceRate
import aneb.livepanel.DeviceRate
import com.aneb.probe.R
import com.aneb.probe.ui.MainActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.Locale

internal sealed interface OttCompanionSession {
    data object Idle : OttCompanionSession
    data class Running(
        val resultId: String,
        val app: String,
        val elapsedSec: Int,
        val durationSec: Int,
        val lastRxMbps: Double?,
        val lastRttMs: Double?,
    ) : OttCompanionSession

    data class Completed(val resultId: String) : OttCompanionSession
    data class Failed(val resultId: String, val message: String) : OttCompanionSession
}

/**
 * M4 引导式真实 App 陪测前台服务（`foregroundServiceType=dataSync`）。
 *
 * 通过 [AndroidDeviceRate] 按 1Hz 读取整机总收发速率（含所有进程），并每 2s 对目标 App 首个公网边缘主机
 * 做轻量 TCP:443 建连 RTT 采样，结束或人工停止后写回对应 [OttScenarioResult.companion]。
 */
class OttCompanionService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var activeJob: Job? = null
    private var rateSource: AndroidDeviceRate? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> startSampling(intent)
            ACTION_STOP -> stopSampling()
        }
        return START_NOT_STICKY
    }

    private fun startSampling(intent: Intent) {
        if (activeJob?.isActive == true) return
        val resultId = intent.getStringExtra(EXTRA_RESULT_ID)?.takeIf { it.isNotBlank() }
        val scenarioId = intent.getStringExtra(EXTRA_SCENARIO_ID)?.takeIf { it.isNotBlank() }
        val durationSec = intent.getIntExtra(EXTRA_DURATION_SEC, 60).coerceIn(10, 300)
        val spec = scenarioId?.let { OttScenarioCatalog.specForId(it) }

        if (resultId == null || spec == null) {
            _session.value = OttCompanionSession.Failed(resultId.orEmpty(), "陪测参数无效")
            stopSelf()
            return
        }

        startForeground(
            NOTIFICATION_ID,
            buildProgressNotification("准备开始 ${spec.app} 陪测采样…"),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
        )

        val cm = getSystemService(ConnectivityManager::class.java)
        val rate = cm?.let { AndroidDeviceRate(it) }
        rateSource = rate
        rate?.start()

        val samples = ArrayList<CompanionSamplePoint>(durationSec)
        _session.value = OttCompanionSession.Running(
            resultId = resultId,
            app = spec.app,
            elapsedSec = 0,
            durationSec = durationSec,
            lastRxMbps = null,
            lastRttMs = null,
        )

        activeJob = scope.launch {
            val edgeHost = spec.edgeHosts.firstOrNull()?.host
            val resolvedAddr = edgeHost?.let { h ->
                runCatching { InetAddress.getByName(h) }.getOrNull()
            }
            var lastRttMs: Double? = null
            try {
                for (sec in 0 until durationSec) {
                    if (!isActive) break
                    val r = rate?.sample()
                    val rx = if (r?.state == DeviceRate.State.READY) r.rxMbps else null
                    val tx = if (r?.state == DeviceRate.State.READY) r.txMbps else null
                    if (sec % 2 == 0 && resolvedAddr != null) {
                        lastRttMs = measureTcpConnectRttMs(resolvedAddr)
                    }
                    val currentRtt = if (sec % 2 == 0) lastRttMs else null
                    samples += CompanionSamplePoint(
                        elapsedSec = sec + 1,
                        rxMbps = rx,
                        txMbps = tx,
                        edgeTcpRttMs = currentRtt,
                    )
                    _session.value = OttCompanionSession.Running(
                        resultId = resultId,
                        app = spec.app,
                        elapsedSec = sec + 1,
                        durationSec = durationSec,
                        lastRxMbps = rx,
                        lastRttMs = currentRtt ?: lastRttMs,
                    )
                    if (sec % 5 == 0) {
                        val remain = durationSec - (sec + 1)
                        updateNotification("ANEB 陪测采样中 · ${spec.app} · 剩余 $remain 秒")
                    }
                    delay(1_000L)
                }
            } catch (e: CancellationException) {
                throw e
            } finally {
                withContext(NonCancellable) {
                    runCatching { rate?.reset() }
                    val actualSec = samples.size.coerceAtLeast(1)
                    val metrics = CompanionAnalyzer.summarize(
                        spec = spec,
                        packageName = spec.packageName,
                        durationSec = actualSec,
                        samples = samples.toList(),
                    )
                    val store = OttResultStore(applicationContext)
                    store.getById(resultId)?.let { existing ->
                        store.save(existing.copy(companion = metrics))
                    }
                    Log.i(
                        "AnebOtt",
                        "OTT_COMPANION result=$resultId samples=${samples.size} " +
                            "rx_p50=${metrics.rxMbpsP50?.let { String.format(Locale.US, "%.2f", it) } ?: "null"} " +
                            "rtt_p50=${metrics.edgeRttP50Ms?.let { String.format(Locale.US, "%.1f", it) } ?: "null"}",
                    )
                    _session.value = OttCompanionSession.Completed(resultId)
                    postDoneNotification(spec.app, metrics.stallRiskHeadline)
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
    }

    private fun stopSampling() {
        activeJob?.cancel(CancellationException("user_stopped"))
        if (activeJob == null) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun measureTcpConnectRttMs(addr: InetAddress): Double? = runCatching {
        val t0 = System.nanoTime()
        Socket().use { sock ->
            sock.connect(InetSocketAddress(addr, 443), 2_000)
        }
        (System.nanoTime() - t0) / 1_000_000.0
    }.getOrNull()

    private fun createChannel() {
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "OTT 陪测采样",
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = "真实 App 运行期间整机速率与公网边缘 RTT 陪测"
                setShowBadge(false)
            },
        )
    }

    private fun buildProgressNotification(content: String): Notification {
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopPending = PendingIntent.getService(
            this,
            1,
            Intent(this, OttCompanionService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle("ANEB 陪测采样")
            .setContentText(content)
            .setContentIntent(openApp)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, "结束陪测", stopPending)
            .build()
    }

    private fun updateNotification(content: String) {
        if (canPostNotification()) {
            runCatching {
                getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, buildProgressNotification(content))
            }
        }
    }

    private fun postDoneNotification(app: String, headline: String) {
        if (!canPostNotification()) return
        val openApp = PendingIntent.getActivity(
            this,
            2,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentTitle("$app 陪测已完成")
            .setContentText(headline)
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .build()
        runCatching {
            getSystemService(NotificationManager::class.java)?.notify(DONE_NOTIFICATION_ID, n)
        }
    }

    private fun canPostNotification(): Boolean =
        Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED

    override fun onDestroy() {
        runCatching { rateSource?.reset() }
        rateSource = null
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "ott_companion"
        private const val NOTIFICATION_ID = 4301
        private const val DONE_NOTIFICATION_ID = 4302
        private const val ACTION_START = "com.aneb.probe.ott.ACTION_COMPANION_START"
        private const val ACTION_STOP = "com.aneb.probe.ott.ACTION_COMPANION_STOP"
        private const val EXTRA_RESULT_ID = "result_id"
        private const val EXTRA_SCENARIO_ID = "scenario_id"
        private const val EXTRA_DURATION_SEC = "duration_sec"

        private val _session = MutableStateFlow<OttCompanionSession>(OttCompanionSession.Idle)
        internal val session: StateFlow<OttCompanionSession> = _session.asStateFlow()

        internal fun start(
            context: Context,
            resultId: String,
            scenarioId: String,
            durationSec: Int = 60,
        ) {
            val intent = Intent(context, OttCompanionService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_RESULT_ID, resultId)
                putExtra(EXTRA_SCENARIO_ID, scenarioId)
                putExtra(EXTRA_DURATION_SEC, durationSec)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        internal fun stop(context: Context) {
            if (_session.value !is OttCompanionSession.Running) return
            runCatching {
                context.startService(
                    Intent(context, OttCompanionService::class.java).setAction(ACTION_STOP),
                )
            }
        }
    }
}
