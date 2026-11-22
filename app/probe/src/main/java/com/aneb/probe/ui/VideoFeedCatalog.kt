package com.aneb.probe.ui

import com.aneb.probe.R
import java.util.Random

/**
 * Phase B 短视频流媒体压测剧场的 12 路实景片源库（无 emoji）。
 * - 每路片源均为独立 3.5 秒无缝循环 H.264 实景动画 MP4（`R.raw.aneb_vclip_01..12`）配同帧首帧封面，
 *   支持 1s/3s/5s/10s/20s/30s 自动上滑切视频或手动长播不串片；
 * - 每次压测按 `runId` 洗牌生成不重复播放队列，连滑 12 次全程覆盖不同码率复杂度与实拍题材。
 */
object VideoFeedCatalog {

    data class VideoFeedItem(
        val id: String,
        val title: String,
        val creator: String,
        val category: String,
        val bitrateProfile: String,
        val coverResId: Int,
        val rawVideoResId: Int,
    )

    val allClips: List<VideoFeedItem> = listOf(
        VideoFeedItem(
            id = "v01_sz_bridge",
            title = "深圳湾跨海大桥 · 航拍风光",
            creator = "@粤港澳航拍志",
            category = "文旅航拍",
            bitrateProfile = "高动态广角平移",
            coverResId = R.drawable.video_cover_01,
            rawVideoResId = R.raw.aneb_vclip_01,
        ),
        VideoFeedItem(
            id = "v02_cq_rain_neon",
            title = "重庆洪崖洞 · 雨夜霓虹街市",
            creator = "@山城夜景纪实",
            category = "城市人文",
            bitrateProfile = "夜景霓虹雨丝反射",
            coverResId = R.drawable.video_cover_02,
            rawVideoResId = R.raw.aneb_vclip_02,
        ),
        VideoFeedItem(
            id = "v03_sichuan_peak",
            title = "川西贡嘎雪山 · 日照金山航拍",
            creator = "@横断山脉行摄",
            category = "户外风光",
            bitrateProfile = "高动态云海光影",
            coverResId = R.drawable.video_cover_03,
            rawVideoResId = R.raw.aneb_vclip_03,
        ),
        VideoFeedItem(
            id = "v04_fuxing_hsr",
            title = "复兴号高铁 · 跨江大桥飞驰",
            creator = "@中国速度视界",
            category = "高铁移动",
            bitrateProfile = "高速横向运动追焦",
            coverResId = R.drawable.video_cover_04,
            rawVideoResId = R.raw.aneb_vclip_04,
        ),
        VideoFeedItem(
            id = "v05_ev_tunnel",
            title = "新能源超跑 · 都市隧道光轨",
            creator = "@智驾极客测评",
            category = "汽车测评",
            bitrateProfile = "高速光轨暗场编码",
            coverResId = R.drawable.video_cover_05,
            rawVideoResId = R.raw.aneb_vclip_05,
        ),
        VideoFeedItem(
            id = "v06_harbor_fireworks",
            title = "维港跨海烟花 · 无人机光影秀",
            creator = "@海岸光影实验室",
            category = "高码率夜景",
            bitrateProfile = "高频粒子极限码率",
            coverResId = R.drawable.video_cover_06,
            rawVideoResId = R.raw.aneb_vclip_06,
        ),
        VideoFeedItem(
            id = "v07_latte_macro",
            title = "精品手冲咖啡 · 微距拉花特写",
            creator = "@手冲慢生活馆",
            category = "生活微距",
            bitrateProfile = "浅景深暗部质感",
            coverResId = R.drawable.video_cover_07,
            rawVideoResId = R.raw.aneb_vclip_07,
        ),
        VideoFeedItem(
            id = "v08_esports_stage",
            title = "巅峰电竞总决赛 · 聚光灯主舞台",
            creator = "@峡谷实时直击",
            category = "赛事直播",
            bitrateProfile = "高刷新激光灯束",
            coverResId = R.drawable.video_cover_08,
            rawVideoResId = R.raw.aneb_vclip_08,
        ),
        VideoFeedItem(
            id = "v09_coral_lagoon",
            title = "澄澈珊瑚海湾 · 热带岛屿航拍",
            creator = "@蔚蓝海岸无人机",
            category = "海岛实拍",
            bitrateProfile = "高纹理浪花反光",
            coverResId = R.drawable.video_cover_09,
            rawVideoResId = R.raw.aneb_vclip_09,
        ),
        VideoFeedItem(
            id = "v10_cbd_bluehour",
            title = "福田 CBD 蓝调时刻 · 车流延时",
            creator = "@深南大道延时录",
            category = "都市延时",
            bitrateProfile = "城市群楼微光细节",
            coverResId = R.drawable.video_cover_10,
            rawVideoResId = R.raw.aneb_vclip_10,
        ),
        VideoFeedItem(
            id = "v11_dc_5g_rack",
            title = "5G 智算中心 · 核心光机房实景",
            creator = "@算网运维一线",
            category = "科技探厂",
            bitrateProfile = "高频密集线缆纹理",
            coverResId = R.drawable.video_cover_11,
            rawVideoResId = R.raw.aneb_vclip_11,
        ),
        VideoFeedItem(
            id = "v12_pcb_aoi",
            title = "工业贴片产线 · PCB AOI 光学质检",
            creator = "@硬核制造观察",
            category = "硬核工业",
            bitrateProfile = "精密微距扫描细节",
            coverResId = R.drawable.video_cover_12,
            rawVideoResId = R.raw.aneb_vclip_12,
        ),
    )

    /** 按 `seedKey` 确定性洗牌生成 12 路不重复片单，保证每次重测首条和连滑序列均不雷同。 */
    fun buildShuffledPlaylist(seedKey: String): List<VideoFeedItem> {
        val list = allClips.toMutableList()
        var h = 1125899906842597L
        for (ch in seedKey) {
            h = h * 31L + ch.code.toLong()
        }
        val rng = Random(h)
        for (i in list.lastIndex downTo 1) {
            val j = rng.nextInt(i + 1)
            val tmp = list[i]
            list[i] = list[j]
            list[j] = tmp
        }
        return list
    }
}
