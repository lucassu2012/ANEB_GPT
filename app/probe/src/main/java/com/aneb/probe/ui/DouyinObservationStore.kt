package com.aneb.probe.ui

import com.aneb.probe.research.ManualResearchMediaStore
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A separate local observation, not an ANEB transport run, KPI or scoring source. */
@Serializable
internal data class SwipeObservation(
    val id: String,
    val createdMs: Long,
    val networkAtLaunch: String,
    val appVersion: String,
    val launched: Boolean,
    val method: String = "douyin.one-swipe.visible-frames.v1",
    val mediaSha256: String? = null,
    val outcome: String = "draft",
    val swipeUs: Long? = null,
    val pictureUs: Long? = null,
    val motionUs: Long? = null,
    val explanation: String = "",
) {
    val waitUs: Long? get() = if (outcome == "observed" && launched && mediaSha256 != null &&
        swipeUs != null && pictureUs != null && motionUs != null && swipeUs >= 0 &&
        swipeUs < pictureUs && pictureUs < motionUs) pictureUs - swipeUs else null
}

internal class DouyinObservationStore(private val root: File) {
    private val json = Json { encodeDefaults = true }
    init { check(root.isDirectory || root.mkdirs()) }
    private fun target(id: String): File {
        require(UUID.fromString(id).toString() == id)
        return File(root, "$id.json")
    }
    private fun media(sha: String): File {
        require(sha.matches(Regex("[a-f0-9]{64}")))
        return File(root, "$sha.mp4")
    }
    fun listIds(): List<String> = requireNotNull(root.listFiles()).filter { it.extension == "json" }
        .sortedByDescending { it.lastModified() }.map { it.nameWithoutExtension }
    fun read(id: String): SwipeObservation =
        json.decodeFromString(SwipeObservation.serializer(), target(id).readText()).also {
            require(it.id == id && it.method == "douyin.one-swipe.visible-frames.v1")
        }
    fun prepare(network: String, version: String): SwipeObservation =
        SwipeObservation(UUID.randomUUID().toString(), System.currentTimeMillis(), network, version, false,
            outcome = "launch_unconfirmed", explanation = "未记录系统是否受理打开请求；不能认定已执行，不会自动重开。").also(::write)
    fun launchReturned(id: String, accepted: Boolean): SwipeObservation {
        val r = read(id)
        require(r.outcome == "launch_unconfirmed")
        return r.copy(launched = accepted, outcome = if (accepted) "draft" else "not_run",
            explanation = if (accepted) "系统已受理打开请求；以原片确认抖音现场，不据此认定已播放。"
            else "抖音未打开，未执行。").also(::write)
    }

    private fun write(r: SwipeObservation) {
        val dest = target(r.id)
        val tmp = File.createTempFile("observation-", ".pending", root)
        try {
            FileOutputStream(tmp).use { it.write(json.encodeToString(SwipeObservation.serializer(), r).toByteArray()); it.fd.sync() }
            Files.move(tmp.toPath(), dest.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally { tmp.delete() }
    }

    private fun digest(input: InputStream, out: FileOutputStream? = null): String {
        val sha = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(65536)
        var count = 0L
        while (true) {
            val size = input.read(buf)
            if (size < 0) break
            if (size == 0) continue
            count += size
            require(count <= ManualResearchMediaStore.MAX_BYTES) { "原片超过 64 MiB；未关联。" }
            sha.update(buf, 0, size); out?.write(buf, 0, size)
        }
        require(count > 0) { "文件为空。" }
        return sha.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
    }
    fun attach(id: String, input: InputStream, inspect: (File) -> Unit): SwipeObservation {
        val r = read(id)
        require(r.launched && r.outcome == "draft" && r.mediaSha256 == null)
        val tmp = File.createTempFile("swipe-", ".pending", root)
        try {
            val sha = FileOutputStream(tmp).use { out -> digest(input, out).also { out.fd.sync() } }
            inspect(tmp)
            val dest = media(sha)
            if (dest.exists()) require(dest.inputStream().use { digest(it) } == sha)
            else Files.move(tmp.toPath(), dest.toPath(), StandardCopyOption.ATOMIC_MOVE)
            return r.copy(mediaSha256 = sha).also(::write)
        } finally { tmp.delete() }
    }
    fun verifiedClip(r: SwipeObservation): File {
        val sha = requireNotNull(r.mediaSha256)
        return media(sha).also { file ->
            require(file.isFile && !Files.isSymbolicLink(file.toPath()) && file.inputStream().use { digest(it) } == sha) {
                "原片缺失或内容不匹配，不能复核。"
            }
        }
    }
    fun finish(id: String, sha: String, times: List<Long>, a: Long, b: Long, c: Long): SwipeObservation {
        val r = read(id)
        require(r.launched && r.outcome == "draft" && r.mediaSha256 == sha)
        verifiedClip(r)
        require(a >= 0 && a < b && b < c && a in times && b in times && c in times) {
            "三个标记必须是同一原片内严格依次出现的画面。"
        }
        return r.copy(outcome = "observed", swipeUs = a, pictureUs = b, motionUs = c, explanation = "").also(::write)
    }
    fun unavailable(id: String, reason: String): SwipeObservation {
        val r = read(id)
        require(r.outcome == "draft" && reason.isNotBlank())
        return r.copy(outcome = "unobservable", explanation = reason.take(160)).also(::write)
    }
}
