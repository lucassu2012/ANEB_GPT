package com.aneb.probe.ui

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DouyinObservationStoreTest {
    @get:Rule val temp = TemporaryFolder()
    private val original = byteArrayOf(1, 2, 3, 4)
    private fun DouyinObservationStore.start(network: String, version: String, accepted: Boolean) =
        launchReturned(prepare(network, version).id, accepted)

    @Test fun interruptedExternalDispatchRemainsUnconfirmedAfterProcessReopen() {
        val root = temp.newFolder()
        val id = DouyinObservationStore(root).prepare("Wi-Fi", "fixture").id
        val reopened = DouyinObservationStore(root)
        val row = reopened.read(reopened.listIds().single())
        assertEquals(id, row.id)
        assertEquals("launch_unconfirmed", row.outcome)
        assertFalse(row.launched)
        assertNull(row.waitUs)
        assertTrue(runCatching { reopened.attach(id, original.inputStream()) {} }.isFailure)
    }

    @Test fun observationRoundTripsWithExactOriginalAndVariableFrameTimes() {
        val root = temp.newFolder()
        val store = DouyinObservationStore(root)
        val new = store.start("Wi-Fi", "fixture", true)
        assertNull(new.waitUs)
        val draft = store.attach(new.id, original.inputStream()) { f -> assertArrayEquals(original, f.readBytes()) }
        val times = listOf(0L, 33000L, 71000L, 141000L)
        store.finish(new.id, draft.mediaSha256!!, times, 33000, 71000, 141000)
        val reopened = DouyinObservationStore(root)
        val row = reopened.read(reopened.listIds().single())
        assertEquals(38000L, row.waitUs)
        assertEquals("Wi-Fi", row.networkAtLaunch)
        assertArrayEquals(original, reopened.verifiedClip(row).readBytes())
        assertTrue(runCatching { reopened.unavailable(row.id, "覆盖") }.isFailure)
    }

    @Test fun rejectsUnrelatedClipInvalidFramesOrStaticPosterAndPreservesFailure() {
        val store = DouyinObservationStore(temp.newFolder())
        val r = store.start("未知", "未知", true)
        val d = store.attach(r.id, original.inputStream()) {}
        val pts = listOf(3L, 9L, 21L)
        fun invalid(sha: String, a: Long, b: Long, c: Long) =
            assertTrue(runCatching { store.finish(r.id, sha, pts, a, b, c) }.isFailure)
        invalid("0".repeat(64), 3, 9, 21)
        invalid(d.mediaSha256!!, 3, 7, 21)
        invalid(d.mediaSha256, 9, 3, 21)
        invalid(d.mediaSha256, 3, 9, 9)
        val na = store.unavailable(r.id, "只见封面")
        assertNull(na.waitUs)
        assertEquals("只见封面", store.read(r.id).explanation)
        assertArrayEquals(original, store.verifiedClip(na).readBytes())
    }

    @Test fun noLaunchUnreadableMediaAndCorruptionCannotBecomeMeasurements() {
        val dir = temp.newFolder()
        val store = DouyinObservationStore(dir)
        val missing = store.start("Wi-Fi", "未知", false)
        assertEquals("not_run", missing.outcome)
        assertNull(missing.waitUs)
        assertTrue(runCatching { store.attach(missing.id, original.inputStream()) {} }.isFailure)
        val open = store.start("移动数据", "fixture", true)
        assertTrue(runCatching { store.attach(open.id, original.inputStream()) { error("cannot index") } }.isFailure)
        assertNull(store.read(open.id).mediaSha256)
        assertFalse(dir.listFiles()!!.any { it.extension == "pending" || it.extension == "mp4" })
        val clip = store.attach(open.id, original.inputStream()) {}
        File(dir, "${clip.mediaSha256}.mp4").writeBytes(byteArrayOf(5))
        assertTrue(runCatching { store.verifiedClip(clip) }.isFailure)
        assertTrue(runCatching { store.finish(open.id, clip.mediaSha256!!, listOf(1L,2L,3L), 1,2,3) }.isFailure)
        assertNull(store.read(open.id).waitUs)
    }
}
