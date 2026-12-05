package com.aneb.probe.ui

import android.os.Bundle
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.AndroidJUnit4
import com.aneb.probe.R
import java.io.File
import java.io.InputStream
import java.nio.file.Files
import java.security.MessageDigest
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Local Android codec / store integration. Never opens Douyin, records audio/video or uses a network. */
@RunWith(AndroidJUnit4::class)
class DouyinClipCodecInstrumentationTest {
    private val instrument get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = instrument.targetContext

    @Test fun packagedClipRoundTripsIndexedFrames() {
        context.resources.openRawResource(R.raw.aneb_vclip_01).use { original ->
            runCase(original, null, "包内视频 · 合成流程夹具", null)
        }
    }

    @Test fun archivedRecordingReviewOnly() {
        val source = File(context.cacheDir, "aneb027-archive-review.mp4")
        assumeTrue("Optional separately supplied archive; not a new run", source.isFile)
        val args = InstrumentationRegistry.getArguments()
        val indices = listOf("swipeIndex", "pictureIndex", "motionIndex").map {
            requireNotNull(args.getString(it)?.toIntOrNull()) { "Required zero-based argument: $it" }
        }
        val expected = "6200b9678acc6b6540c74e24c52afaa41590fcfaa4b671431e744aa9acceb260"
        val digest = MessageDigest.getInstance("SHA-256")
        source.inputStream().use { f ->
            val buf = ByteArray(65536)
            while (true) { val n = f.read(buf); if (n < 0) break; digest.update(buf, 0, n) }
        }
        assertEquals(expected, digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) })
        source.inputStream().use { runCase(it, expected, "历史录屏复核夹具 · 非本次实测", indices) }
    }

    private fun runCase(source: InputStream, expectedSha: String?, label: String, selected: List<Int>?) {
        val dir = Files.createTempDirectory(context.cacheDir.toPath(), "aneb-swipe-codec-").toFile()
        try {
            val store = DouyinObservationStore(dir)
            // Artificial accepted state in a disposable store; NEVER an external app launch.
            val r = store.prepare("不适用 · 非现场", label)
            assertEquals("launch_unconfirmed", store.read(r.id).outcome)
            store.launchReturned(r.id, true)
            val attached = store.attach(r.id, source) { DouyinClipFrames.timeline(it) }
            val sha = requireNotNull(attached.mediaSha256)
            if (expectedSha != null) assertEquals(expectedSha, sha)
            val file = store.verifiedClip(attached)
            val times = DouyinClipFrames.timeline(file)
            val indices = selected ?: listOf(0, times.size / 2, times.lastIndex)
            require(indices.size == 3 && indices.all { it in times.indices } && indices.zipWithNext().all { (a,b) -> a < b })
            val (a,b,c) = indices.map { times[it] }
            assertTrue(a < b && b < c)
            for (i in indices) {
                val frame = DouyinClipFrames.frame(file, i)
                try { assertTrue(frame.width > 0 && frame.height > 0) } finally { frame.recycle() }
            }
            store.finish(r.id, sha, times, a, b, c)
            val reopened = DouyinObservationStore(dir)
            val record = reopened.read(reopened.listIds().single())
            assertEquals(label, record.appVersion)
            assertEquals(b - a, record.waitUs)
            val copy = reopened.verifiedClip(record)
            assertEquals(times, DouyinClipFrames.timeline(copy))
            val before = DouyinClipFrames.frame(file, indices[1])
            try {
                val after = DouyinClipFrames.frame(copy, indices[1])
                try { assertTrue(before.sameAs(after)) } finally { after.recycle() }
            } finally { before.recycle() }
            instrument.sendStatus(0, Bundle().apply { putString("stream",
                "fixture_sha256=$sha frame_indices=${indices.joinToString(",")} pts_us=$a,$b,$c delta_us=${b-a}\n") })
        } finally {
            dir.listFiles()?.forEach { f -> check(f.isFile && f.delete()) }
            check(dir.delete())
        }
    }
}
