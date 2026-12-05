# 固定作品播放器与离线对照 v3（独立调试工具）

运行 `build.ps1`，需 JDK 17、Android SDK 35、Python 的 OpenCV 与 NumPy；每次在 C:\Temp\aneb-live-player-probe-v3 创建独立构建目录。输出 `live-player-probe-v3-debug.apk`，不用正式 ANEB 密钥。未复用用户缓存或第三方登录态。

入口 `com.aneb.lab.liveplayerv3/com.aneb.lab.liveplayer.ProbeActivity`，两个模式显式启动：

- `--es mode control`：无需联网。上方 WebView 的自有 HTML 嵌入 iframe，以 muted autoplay 的标准 video 元素播放自己生成的 VP8/WebM。数字 00–07、进度线及运动圆点是编码帧的像素，不是网页动画。下方为设备总吞吐。只有看到不同时间对应的连续画面才认定媒体可见；仅日志或网络变化不是播放证据。
- `--es mode official --es playerUrl https://open.douyin.com/player/video?vid=7607319018776677682 --ez officialEmbedVerified true`：同一固定作品、同一 WebView/原生 GO、同一部位的即时读数。后台仅一次查官方 HTTPS iframe 元数据，检查 HTTP200、err_no=0、同一 VID。准备期整机字节差分另标 `device_preflight_rate`。失败不允许 GO，不重试、不登录，不使用私有接口。正式播放器保留官方 referrerpolicy 和 allowfullscreen；autoplay=1 及 allow=autoplay 仍是待核验变量。

父页面是内存中的本地 HTML，由 WebView 请求 `https://appassets.androidplatform.net/assets/probe.html` 时在进程内交付。不伪装第三方页面；control 模式下其他 HTTP(S) 请求均拦截。对照通过并不证明官方 H.264、网络、嵌入限制、内容或自动播放通过。设备整机速率也不是抖音专属流量。

两模式每个 Activity 实例最多接受一次原生 GO，最多 30 秒，离开前台即销毁。日志 tag `AnebPlayerQual` 分类记录就绪、真正接收 GO、宿主导航拦截、页面加载、网络错误、渲染进程退出及结束；不记原始 URL、查询参数或个人数据，不把页面事件计为首帧。
