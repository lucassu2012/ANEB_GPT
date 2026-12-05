package com.aneb.probe.ui

/** Home navigation identities, not measurement profiles or app-wide scores. */
internal enum class HomeService(val title: String) {
    AI("AI 应用"), VIDEO("短视频"), VOICE("实时语音"),
}

internal enum class HomeAppScenario(val service: HomeService, val app: String, val task: String) {
    DEEPSEEK_TEXT(HomeService.AI, "DeepSeek", "文本问答"),
    DOUBAO_TEXT(HomeService.AI, "豆包", "文本问答"),
    // Keep the identity of saveable tab selection. Old swipe records have their own route/store.
    DOUYIN_SWIPE(HomeService.VIDEO, "抖音", "固定作品"),
    HONGGUO_PLAY(HomeService.VIDEO, "红果短剧", "选集播放"),
    DOUBAO_VOICE(HomeService.VOICE, "豆包", "AI 语音对话"),
    WECHAT_CALL(HomeService.VOICE, "微信", "一对一语音通话");

    fun showsOfficialPlayer(explicitChoice: HomeAppScenario?, running: Boolean): Boolean =
        this == DOUYIN_SWIPE && explicitChoice == this && !running
    val caption: String get() = "$app · $task"
}
