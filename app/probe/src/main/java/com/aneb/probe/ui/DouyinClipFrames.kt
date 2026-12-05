package com.aneb.probe.ui

import android.graphics.Bitmap
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import java.io.File
import kotlin.math.roundToInt

/** Frame numbers in display order mapped to presentation timestamps, never to nominal FPS. */
internal object DouyinClipFrames {
    fun timeline(file: File): List<Long> {
        val meta = MediaMetadataRetriever()
        val frameCount = try {
            meta.setDataSource(file.path)
            require(meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE) == "video/mp4") { "仅接受原始 MP4 录屏。" }
            val w = meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            val h = meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            require(w > 0 && h > 0 && w.toLong() * h <= 8_900_000L) { "无法在本机安全解码原片尺寸。" }
            meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toIntOrNull()
                ?.takeIf { it in 3..30000 } ?: error("无法核对原片帧数；请用单次短录屏。")
        } finally { meta.release() }
        val ex = MediaExtractor()
        try {
            ex.setDataSource(file.path)
            val video = (0 until ex.trackCount).filter { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
            require(video.size == 1) { "原片必须只有一个视频轨道。" }
            ex.selectTrack(video.single())
            val pts = ArrayList<Long>(frameCount)
            while (ex.sampleTrackIndex >= 0) {
                require(pts.size < frameCount && ex.sampleTime >= 0) { "视频采样与已声明画面不一致。" }
                pts.add(ex.sampleTime)
                if (!ex.advance()) break
            }
            pts.sort()
            require(pts.size == frameCount && pts.zipWithNext().all { (a,b) -> b > a }) { "不能唯一对应画面与时间；不计算等待。" }
            return pts
        } finally { ex.release() }
    }

    fun frame(file: File, index: Int): Bitmap {
        val meta = MediaMetadataRetriever()
        try {
            meta.setDataSource(file.path)
            val full = requireNotNull(meta.getFrameAtIndex(index)) { "设备不能解码所选画面。" }
            val scale = minOf(1.0, 960.0 / maxOf(full.width, full.height))
            return if (scale == 1.0) full else try {
                Bitmap.createScaledBitmap(full, (full.width * scale).roundToInt().coerceAtLeast(1),
                    (full.height * scale).roundToInt().coerceAtLeast(1), true)
            } finally { full.recycle() }
        } finally { meta.release() }
    }
}
