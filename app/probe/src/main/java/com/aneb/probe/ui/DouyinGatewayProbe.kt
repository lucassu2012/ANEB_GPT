package com.aneb.probe.ui

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import java.net.Inet4Address
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

internal data class GatewayEchoReading(
    val attempted: Int = 0,
    val replied: Int = 0,
    val missingPercent: Double? = null,
    val status: String = "未开始"
)

internal object GatewayEchoRules {
    fun localAddress(bytes: ByteArray): Boolean {
        if (bytes.size != 4) return false
        val a = bytes[0].toInt() and 255
        val b = bytes[1].toInt() and 255
        return a == 10 || a == 172 && b in 16..31 || a == 192 && b == 168 || a == 169 && b == 254
    }
    // A ping tool error or missing summary is not a missed echo.
    fun reply(exit: Int, output: String): Boolean? {
        if (Regex("""(?i)(\+\d+ errors?|unreachable|permission denied|operation not permitted|sendto:)""").containsMatchIn(output)) return null
        val m = Regex("""(?m)^\s*1 packets? transmitted,\s*([01]) (?:packets? )?received\b""").find(output) ?: return null
        return when {
            exit == 0 && m.groupValues[1] == "1" -> true
            exit == 1 && m.groupValues[1] == "0" -> false
            else -> null
        }
    }
    fun reading(n: Int, ok: Int, done: Boolean) = GatewayEchoReading(n, ok,
        if (ok > 0) 100.0 * (n - ok) / n else null,
        if (ok > 0) (if (done) "探测完成" else "探测中") else if (done) "网关未响应，比例未知" else "等待网关回应")
}

/** One internal ICMP echo per interval. No remote fallback, no shell, no video attribution. */
internal class DouyinGatewayProbe(context: Context, private val onUpdate: (GatewayEchoReading) -> Unit) {
    private val cm = context.applicationContext.getSystemService(ConnectivityManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val epoch = AtomicInteger()
    private val lock = Any()
    private var process: Process? = null
    private var worker: Thread? = null
    private var watcher: ConnectivityManager.NetworkCallback? = null
    private data class Path(val network: Network, val iface: String, val gateway: String)

    private fun path(): Path? {
        val net = cm.activeNetwork ?: return null
        val caps = cm.getNetworkCapabilities(net) ?: return null
        if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) ||
            !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) return null
        val lp = cm.getLinkProperties(net) ?: return null
        val iface = lp.interfaceName?.takeIf { it.matches(Regex("[A-Za-z0-9][A-Za-z0-9_.-]{0,14}")) } ?: return null
        val gateway = lp.routes.filter { it.isDefaultRoute && it.destination.address is Inet4Address && it.`interface` == iface }
            .mapNotNull { it.gateway as? Inet4Address }.distinct().singleOrNull() ?: return null
        if (!GatewayEchoRules.localAddress(gateway.address) || lp.linkAddresses.any { it.address == gateway } ||
            lp.routes.none { !it.isDefaultRoute && !it.hasGateway() && it.`interface` == iface && it.destination.contains(gateway) }) return null
        return Path(net, iface, gateway.hostAddress ?: return null)
    }

    fun start() {
        stop()
        val deadline = SystemClock.elapsedRealtime() + 30_000L
        val token = epoch.get()
        fun publish(r: GatewayEchoReading) { main.post { if (epoch.get() == token) onUpdate(r) } }
        synchronized(lock) {
            if (epoch.get() != token) return
            worker = thread(start = false, isDaemon = true, name = "ANEB-WiFiGateway") {
                try {
                    val p = path() ?: run { publish(GatewayEchoReading(status = "无可核实的 Wi-Fi 网关")); return@thread }
                    fun changed() = synchronized(lock) {
                        if (epoch.get() == token) {
                            stop()
                            val after = epoch.get()
                            main.post { if (epoch.get() == after) onUpdate(GatewayEchoReading(status = "网络已变更，已停止")) }
                        }
                    }
                    val cb = object : ConnectivityManager.NetworkCallback() {
                        override fun onLost(network: Network) { if (network == p.network) changed() }
                        override fun onAvailable(network: Network) { if (network != p.network) changed() }
                        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                            if (network == p.network && (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN))) changed()
                        }
                        override fun onLinkPropertiesChanged(network: Network, lp: LinkProperties) {
                            if (network == p.network && runCatching { path() }.getOrNull() != p) changed()
                        }
                    }
                    synchronized(lock) {
                        if (epoch.get() != token) return@thread
                        cm.registerDefaultNetworkCallback(cb)
                        watcher = cb
                    }
                    var ok = 0
                    for (i in 1..8) {
                        val tick = SystemClock.elapsedRealtime()
                        if (deadline - tick < 1800L) { publish(GatewayEchoRules.reading(i - 1, ok, true)); return@thread }
                        if (epoch.get() != token) return@thread
                        if (path() != p) { changed(); return@thread }
                        val proc = synchronized(lock) {
                            if (epoch.get() != token) return@thread
                            ProcessBuilder("/system/bin/ping", "-n", "-I", p.iface, "-c", "1", "-W", "1", p.gateway)
                                .redirectErrorStream(true).start().also { process = it }
                        }
                        val reply = try {
                            if (proc.waitFor(1800, TimeUnit.MILLISECONDS))
                                GatewayEchoRules.reply(proc.exitValue(), proc.inputStream.bufferedReader().use { it.readText() }) else null
                        } finally {
                            proc.destroyForcibly()
                            synchronized(lock) { if (process === proc) process = null }
                        }
                        if (path() != p) { changed(); return@thread }
                        if (reply == null) { publish(GatewayEchoReading(status = "网关探测工具不可用")); return@thread }
                        if (reply) ok++
                        publish(GatewayEchoRules.reading(i, ok, i == 8))
                        if (i < 8) Thread.sleep((3000L - (SystemClock.elapsedRealtime() - tick)).coerceAtLeast(0L))
                    }
                } catch (_: InterruptedException) {
                    // stop() invalidates this epoch.
                } catch (_: Exception) {
                    publish(GatewayEchoReading(status = "网关探测不可用"))
                } finally {
                    synchronized(lock) {
                        if (epoch.get() == token) {
                            watcher?.let { runCatching { cm.unregisterNetworkCallback(it) } }
                            watcher = null
                            worker = null
                        }
                    }
                }
            }.also { it.start() }
        }
    }
    fun stop() = synchronized(lock) {
        epoch.incrementAndGet()
        worker?.interrupt()
        worker = null
        process?.destroyForcibly()
        process = null
        watcher?.let { runCatching { cm.unregisterNetworkCallback(it) } }
        watcher = null
    }
}
