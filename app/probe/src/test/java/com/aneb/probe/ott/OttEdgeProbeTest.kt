package com.aneb.probe.ott

import com.aneb.probe.net.MonotonicNanosClock
import com.aneb.probe.net.TimingEventListener
import kotlinx.coroutines.runBlocking
import okhttp3.ConnectionPool
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class OttEdgeProbeTest {

    @Test
    fun probeHostDiscardsWarmupRequestAndMeasuresColdPlusWarm() = runBlocking {
        val requestCount = AtomicInteger(0)
        val server = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
        val acceptThread = Thread {
            while (!server.isClosed) {
                val sock = try { server.accept() } catch (_: Exception) { break }
                Thread {
                    sock.use { s ->
                        s.soTimeout = 3_000
                        val input = s.getInputStream().bufferedReader()
                        val out = s.getOutputStream()
                        while (true) {
                            val reqLine = input.readLine() ?: break
                            if (reqLine.isEmpty()) continue
                            var closeConn = false
                            while (true) {
                                val h = input.readLine() ?: break
                                if (h.isEmpty()) break
                                if (h.equals("Connection: close", ignoreCase = true)) closeConn = true
                            }
                            requestCount.incrementAndGet()
                            val resp = "HTTP/1.1 200 OK\r\nContent-Length: 0\r\nConnection: ${if (closeConn) "close" else "keep-alive"}\r\n\r\n"
                            out.write(resp.toByteArray(Charsets.US_ASCII))
                            out.flush()
                            if (closeConn) break
                        }
                    }
                }.apply { isDaemon = true; start() }
            }
        }.apply { isDaemon = true; start() }

        try {
            val port = server.localPort
            val testClock = MonotonicNanosClock { System.nanoTime() }
            val probe = OttEdgeProbe(
                clock = testClock,
                coldClientFactory = {
                    val tf = TimingEventListener.Factory.createForTest(testClock)
                    OkHttpClient.Builder()
                        .connectionPool(ConnectionPool(0, 1, TimeUnit.MILLISECONDS))
                        .connectTimeout(2, TimeUnit.SECONDS)
                        .readTimeout(2, TimeUnit.SECONDS)
                        .eventListenerFactory(tf)
                        .build() to tf
                },
                warmClientFactory = {
                    val tf = TimingEventListener.Factory.createForTest(testClock)
                    OkHttpClient.Builder()
                        .connectionPool(ConnectionPool(4, 15, TimeUnit.SECONDS))
                        .connectTimeout(2, TimeUnit.SECONDS)
                        .readTimeout(2, TimeUnit.SECONDS)
                        .eventListenerFactory(tf)
                        .build() to tf
                },
                urlForHost = { h -> "http://${h.host}:${h.port}/" },
            )

            val doneHosts = ArrayList<String>()
            val summary = probe.probeAll(
                hosts = listOf(
                    EdgeHost("127.0.0.1", port = port, role = "local-fixture"),
                    EdgeHost("nonexistent.invalid", port = port, role = "dead-host"),
                ),
                coldCount = 3,
                warmCount = 3,
                onHostDone = { doneHosts += it.host },
            )

            assertEquals(2, summary.totalCount)
            assertEquals(1, summary.reachableCount)
            assertEquals(2, doneHosts.size)

            val okRes = summary.hosts[0]
            assertEquals(EdgeHostStatus.OK, okRes.status)
            assertEquals(3, okRes.coldSamplesOk)
            assertEquals(3, okRes.warmSamplesOk)
            assertNotNull(okRes.tcpMsP50)
            assertNotNull(okRes.warmRttP50Ms)
            // 3 cold + (1 discarded warmup + 3 measured warm) = 7 requests
            assertEquals(7, requestCount.get())

            val deadRes = summary.hosts[1]
            assertEquals(EdgeHostStatus.DNS_FAIL, deadRes.status)
            assertEquals(0, deadRes.coldSamplesOk)
            assertEquals(0, deadRes.warmSamplesOk)
        } finally {
            server.close()
            acceptThread.join(1_000)
        }
    }

    @Test
    fun percentileHandlesEdgeCases() {
        assertEquals(null, OttEdgeProbe.percentile(emptyList(), 0.50))
        assertEquals(10.0, OttEdgeProbe.percentile(listOf(10.0), 0.95)!!, 1e-6)
        val p50 = OttEdgeProbe.percentile(listOf(50.0, 10.0, 30.0, 20.0, 40.0), 0.50)!!
        assertTrue(p50 in 29.9..30.1)
    }
}
