package com.aneb.probe.ui

import aneb.livepanel.DeviceRate
import org.junit.Assert.*
import org.junit.Test

class FixedWorkContractTest {
    private fun embed(src: String) = "<iframe width='100%' src=\"$src\"></iframe>"
    @Test fun internalQueueRequiresSameWorkAndExactOfficialSource() {
        val works = FixedWorkContract.works
        assertEquals(3, works.map { it.id }.distinct().size)
        works.forEach { work ->
            assertTrue(FixedWorkContract.metadata(work).endsWith("?video_id=" + work.id))
            val base = "https://open.douyin.com/player/video?vid=" + work.id
            assertEquals(base, FixedWorkContract.approvedSource(work, embed(base)))
            assertTrue(String(FixedWorkContract.shell(work, base)).contains(base))
            works.filterNot { it == work }.forEach { other ->
                assertNull(FixedWorkContract.approvedSource(other, embed(base)))
                assertTrue(runCatching { FixedWorkContract.shell(other, base) }.isFailure)
            }
        }
        val unknown = DouyinWork("7000000000000000000", "未知")
        assertTrue(runCatching { FixedWorkContract.metadata(unknown) }.isFailure)
        assertNull(FixedWorkContract.approvedSource(unknown, embed(FixedWorkContract.EMBED)))
    }
    @Test fun playerFillsTheActualNativeHostWithoutScalingAnAlreadyClippedCover() {
        val shell = String(FixedWorkContract.shell(FixedWorkContract.EMBED))
        assertTrue(shell.contains("html,body,iframe{width:100%;height:100%;margin:0;border:0;background:black;display:block}"))
        assertFalse(shell.contains("transform"))
        assertFalse(shell.contains("<script"))
        assertFalse(shell.contains("<button"))
    }
    @Test fun onlyExactOfficialDefaultFixedWorkIsAccepted() {
        val base = FixedWorkContract.EMBED
        assertEquals(base, FixedWorkContract.approvedSource(embed(base)))
        assertEquals("$base&autoplay=0", FixedWorkContract.approvedSource(embed("$base&amp;autoplay=0")))
        for (s in listOf("$base&autoplay=1", "$base#x", "$base&x=0", base+"1", base.replace("https:","http:"), base.replace("open.douyin.com","open.douyin.com.example")))
            assertNull(FixedWorkContract.approvedSource(embed(s)))
        assertNull(FixedWorkContract.approvedSource(embed(base)+embed(base)))
        assertTrue(String(FixedWorkContract.shell("$base&autoplay=0")).contains("&amp;autoplay=0"))
    }
    @Test fun oneTouchOneWindowAndNoImplicitResume() {
        val run = FixedWorkWindow()
        assertNull(run.startedAt)
        assertTrue(run.onPlayerTouch(100))
        assertFalse(run.onPlayerTouch(1_000))
        assertEquals(28_000L,run.remaining(2_100))
        assertEquals(0L,run.remaining(30_100))
        run.close()
        assertFalse(run.onPlayerTouch(33_000))
        val pre = FixedWorkWindow().apply { close() }
        assertFalse(pre.onPlayerTouch(100))
    }
    @Test fun freshBaselineOnStartLinkChangeAndStop() {
        val meter=DeviceRate()
        assertNull(meter.add("wifi",1000L,200L,100L).rxMbps)
        assertEquals(1.0,meter.add("wifi",2000L,125200L,100L).rxMbps,0.00001)
        assertNull(meter.add("cell",3000L,125205L,100L).rxMbps)
        assertEquals(0.0,meter.add("cell",4000L,125205L,100L).rxMbps,0.0)
        assertNull(meter.add("cell",7000L,125205L,100L).rxMbps)
        meter.reset()
        assertNull(meter.add("cell",8000L,125205L,100L).rxMbps)
    }
}
