# 抖音内部验收作品目录

2026-11-29：沿用已验证的一部作品，另外两部只通过抖音公开页面核对作者“中科院物理所”，并请求一次官方取码接口。未下载或分发视频。

| 作品（公开页） | 官方取码结果 | 边界 |
|---|---|---|
| [新春祝福](https://jingxuan.douyin.com/m/video/7607319018776677682) | 原准入 | [既有 P40 记录及其范围](../../design_handoff_aneb_probe/DOUYIN_FIXED_WORK_QUALIFICATION.md) |
| [假如你有一台量子计算机](https://jingxuan.douyin.com/m/video/7563219603048893711) | err_no=0；1920×1080；log_id=2026112912544984DB91D6B3FBA20CD598 | 返回同 ID 的官方播放器，autoplay=0 |
| [量子霍尔铁磁体的同步纳米级成像](https://jingxuan.douyin.com/m/video/7685217344892718362) | err_no=0；2160×3840；log_id=2026112912545168746927536A011394B5 | 返回同 ID 的官方播放器，autoplay=0 |

[官方接口定义](https://developer.open-douyin.com/docs/resource/zh-CN/dop/develop/openapi/video-management/douyin/iframe-player/get-iframe-by-video)。以上宽高是作品元数据，不是当前播放档位。取码不证明切页后开播、完播或缓存，也不证明商业授权。仅 debug 构建开放该目录，正式发行不启用。

## 构建、使用和排查

在 `app` 目录运行 `.\gradlew.bat :probe:assemblePlaylistTrial`。产物在 `probe/build/outputs/apk/playlistTrial/`，包名为 `com.aneb.probe.playlisttrial`，可与 `com.aneb.probe.prototype` 并装。首页选择抖音只标记选择，不触发联网；GO 打开官方入口。首次轻点播放器区域启动一次 30 秒的整机流量观察，不构成“首帧”。返回、切后台、停止或到时会销毁本轮 WebView 并停止网关探测。

作品名单和 iframe 来源核验见 `FixedWorkContract.kt`；驻留时间及循环顺序见 `DouyinPageCadence.kt`；换页、采样和窗口终止见 `FixedWorkSession.kt`。驻留从宿主页面挂载起算，加载时不会为追赶定时器跳过作品。不监听未公开的跨域事件，不把挂载当作起播或自然完播。

上下行和累计量是整机口径。可选的网关 ICMP 探针只发往当前 Wi-Fi 接口的直连私网默认网关，最多八次；不访问公网测速节点，不切换网络。全无响应、不可探测、失去网络时不推断为视频丢包。卡顿、实际播放档位、已缓存/待下载字节没有来源时不出数。
