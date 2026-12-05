package com.aneb.probe.ui

import com.aneb.probe.BuildConfig

internal data class DouyinWork(val id: String, val title: String)

/** Internal qualification asset, not a configurable media URL, license or production catalogue. */
internal object FixedWorkContract {
    const val WORK = "7607319018776677682"
    const val EMBED = "https://open.douyin.com/player/video?vid=" + WORK
    const val METADATA = "https://open.douyin.com/api/douyin/v1/video/get_iframe_by_video?video_id=" + WORK
    const val OWNER = "https://appassets.androidplatform.net/assets/probe.html"
    const val WINDOW_MS = 30_000L
    private val first = DouyinWork(WORK, "物理所的新春祝福")
    val works: List<DouyinWork> = if (BuildConfig.DEBUG) listOf(
        first,
        DouyinWork("7563219603048893711", "假如你有一台量子计算机"),
        DouyinWork("7685217344892718362", "量子霍尔铁磁体的同步纳米级成像")
    ) else emptyList()
    private fun player(work: DouyinWork) = "https://open.douyin.com/player/video?vid=" + work.id
    fun metadata(work: DouyinWork): String {
        require(work in works)
        return "https://open.douyin.com/api/douyin/v1/video/get_iframe_by_video?video_id=" + work.id
    }
    private val iframe = Regex("""<iframe\b[^>]*?\s+src\s*=\s*(['"])([^'"]+)\1""", RegexOption.IGNORE_CASE)
    fun approvedSource(html: String): String? = approvedSource(first, html)
    fun approvedSource(work: DouyinWork, html: String): String? {
        if (work !in works) return null
        val base = player(work)
        return iframe.findAll(html).singleOrNull()?.groupValues?.get(2)
            ?.replace("&amp;", "&")?.takeIf { it == base || it == "$base&autoplay=0" }
    }
    fun shell(src: String): ByteArray = shell(first, src)
    fun shell(work: DouyinWork, src: String): ByteArray {
        require(work in works)
        val base = player(work)
        require(src == base || src == "$base&autoplay=0")
        // Same direct-fill shell as the P40-qualified diagnostic. The native host,
        // not a CSS transform of a cropped WebView, supplies the full-size viewport.
        return """<!doctype html><meta name="viewport" content="width=device-width,initial-scale=1"><style>html,body,iframe{width:100%;height:100%;margin:0;border:0;background:black;display:block}</style><iframe title="固定作品" width="2160" height="3840" frameborder="0" referrerpolicy="unsafe-url" allowfullscreen allow="autoplay" src="${src.replace("&","&amp;")}"></iframe>""".toByteArray(Charsets.UTF_8)
    }
}

internal class FixedWorkWindow {
    var startedAt: Long? = null
        private set
    var closed = false
        private set
    fun onPlayerTouch(now: Long): Boolean {
        if (closed || startedAt != null) return false
        startedAt = now
        return true
    }
    fun remaining(now: Long): Long = startedAt?.let { (FixedWorkContract.WINDOW_MS - (now - it)).coerceIn(0L, FixedWorkContract.WINDOW_MS) } ?: 0L
    fun close() { closed = true }
}
