# 调试包：仅限 ANEB 自有窗口取证

本变体与产品 APK 分离。原资格包 `live-player-probe-v3-debug.apk` 不变，SHA-256 为 `cbb05139b32ec3f89426ae7564c58b66e3b3d5c8677496fa41beaa7ab1e9fc46`。新候选为 `C:\Temp\aneb-live-player-probe-v3\own-window-debug.apk`，SHA-256 为 `66024f7fcb84a4394081069f89402ba51a12483a0ba93db9489a51bce8662f45`，已通过 Android APK v2/v3 签名校验。构建脚本拒绝覆盖同名候选；两个包不同时安装。

沿用原 control/official 启动参数，另加 `--ez captureOwnWindow true`；缺省时不截取任何图像。使用全新实验安装：同模式证据目录已存在会拒绝写入，不覆盖、混入或删除原件。

- Android PixelCopy 的来源是本 Activity 的 Window，区域是本窗口可见的 stage 与网络面板；不会请求整屏、系统栏、其他应用或录屏服务。
- 包私有目录 `files/ownedframes/<control|official>/`：准备态 `ready.png`，真实 GO 后目标时刻 1、3、5、7、12、22、29、33 秒的 `tNN.png`，以及 `events.jsonl`。33 秒图是前台停止态，不延长 30 秒媒体窗口。失去前台时不继续取图。
- 每张文件通过临时文件完整写入并发布，`state=saved` 才可采用。时间记录为 GO、请求和 PixelCopy 回调的 Android 单调开机毫秒计数；目标时刻不等于真实展示时刻。失败保存返回码或分类，不把失败图当黑屏，不以成功拷贝判定视频自动播放。
- 由主控在已确认包身份、设备归属的情况下使用 `adb -s <serial> exec-out run-as com.aneb.lab.liveplayerv3 cat files/ownedframes/<mode>/<file>` 拉取；PNG 使用二进制输出。工程侧证据不进入产品报告，不收集截图以外的第三方文档或身份数据。

### 原生 GO 控件坐标变体

当前构建脚本产出新的 `own-window-go-debug.apk`，SHA-256 为 `e3a166a4c6f1c6e6746f35f07724e515a415e7fc59444e436d2d0d2e7dfc85a2`。该变体也须显式开启 `captureOwnWindow`。准备就绪且持有焦点时，原生 GO 按钮从自身可见区域生成本包私有 `files/ownedframes/<mode>/go.json`。其字段为 `mode,button,l,t,r,b,enabled,focused,boot_ms`；四条边是屏幕像素半开区间，时间使用 Android 单调开机毫秒。启动、失焦、离开时撤销，布局/滚动改变时重算；按钮拒绝受遮挡的触摸。控制器必须再次核对前台、最新收据，最多点一次，以 `native_go` 作为应用收到输入的证据。坐标文件不是播放证据。
# 官方播放键模式（诊断，不是正式 APK）

使用 `mode=official`、`officialEmbedVerified=true`、`officialPlayKey=true` 和 `captureOwnWindow=true`，固定作品 ID 保持不变。须从官方取码核对 HTTPS 地址、作品 ID 和默认自动播放关闭状态（省略或显式 `autoplay=0`）；不会把 `autoplay=1` 的素材替换成默认0。进入后直接展示官方 iframe，ANEB 的开始按钮不显示，不访问 iframe DOM。

未触摸时自有窗口每两秒原子更新 `cover.png`；初始 `ready.png` 不代表封面已到。当前可见内容和 WebView 的屏幕矩形在 `geometry.json`，其 `boot_ms` 是本次抓取请求前的时钟；实际成功取图时间见 `events.jsonl` 的 `cover` 行。控制器从新鲜自有画面目检官方播放三角，只点其中心一次。触摸先原样派发给 WebView，单指、无遮挡、无明显移动且被 WebView 处理的抬手才启动整机速率和30秒窗口。不能把 `official_player_touch_up`、官方封面、整机流量或加载动画视为首帧。由连续作品画面独立判定是否起播。场景退出时停止播放器和采样，默认不自动重启。
