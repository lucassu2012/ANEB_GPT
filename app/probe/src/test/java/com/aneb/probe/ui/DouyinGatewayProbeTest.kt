package com.aneb.probe.ui

import org.junit.Assert.*
import org.junit.Test

class DouyinGatewayProbeTest {
    @Test fun acceptsOnlyLocalV4Blocks() {
        fun ip(vararg octets: Int) = GatewayEchoRules.localAddress(octets.map { it.toByte() }.toByteArray())
        assertTrue(ip(192,168,43,1)); assertTrue(ip(172,31,255,1)); assertTrue(ip(10,0,0,1)); assertTrue(ip(169,254,42,1))
        assertFalse(ip(172,32,0,1)); assertFalse(ip(192,169,0,1)); assertFalse(ip(127,0,0,1)); assertFalse(ip(8,8,8,8))
        assertFalse(ip(255,255,255,255)); assertFalse(ip(0,0,0,0)); assertFalse(ip(0,0))
    }
    @Test fun missedEchoRequiresSuccessfulTransmissionSummaryWithoutToolError() {
        val received = "1 packets transmitted, 1 received, 0% packet loss"
        val missed = "1 packets transmitted, 0 packets received, 100% packet loss"
        assertEquals(true, GatewayEchoRules.reply(0, received)); assertEquals(false, GatewayEchoRules.reply(1, missed))
        assertNull(GatewayEchoRules.reply(2, missed)); assertNull(GatewayEchoRules.reply(1, "Network is unreachable"))
        assertNull(GatewayEchoRules.reply(1, "Destination Host Unreachable\n" + missed))
        assertNull(GatewayEchoRules.reply(0, missed))
        assertNull(GatewayEchoRules.reading(8, 0, true).missingPercent)
        assertEquals(25.0, GatewayEchoRules.reading(4, 3, true).missingPercent!!, 0.0001)
    }
}
