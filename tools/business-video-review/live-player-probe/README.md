# 固定作品播放器：一次可见性核验

此目录是独立 Android 工程工具，不是正式 ANEB。仅固定实验作品 `7607319018776677682`，不保证授权、可播性、嵌入环境或自动播放能在其他作品、设备或网络复现。先核验官方接口成功且返回同一作品的 iframe 元数据。本次官方返回参数为 `autoplay=0`；请求 `autoplay=1` **是待验变量**，不是官方已确认自动播放。

构建环境：Windows PowerShell、JDK 17、Android API 35 和 Build Tools 35.0.0；设置 `ANDROID_HOME`，JDK bin 在 PATH。运行本目录的 `build.ps1`。中间文件、临时调试签名和 APK 全在 `C:\Temp\aneb-live-player-probe`，不使用正式签名或 Gradle。

在预检通过、已授权的设备上验证，替换命令的 SERIAL：

```
adb -s SERIAL install C:\Temp\aneb-live-player-probe\live-player-probe-debug.apk
adb -s SERIAL shell am start -n com.aneb.lab.liveplayer/.ProbeActivity --es playerUrl https://open.douyin.com/player/video?vid=7607319018776677682 --ez officialEmbedVerified true
```

1. 准备阶段不请求媒体。主线程只创建空 WebView；后台向官方 `GET /api/douyin/v1/video/get_iframe_by_video?video_id=…` 查询一次，不跟随重定向。必须 HTTP 200、`err_no=0`、`data.iframe_code` 返回精确官方播放器和相同 VID；3.5 秒连接／读取超时，9 秒截止。每 2 秒读取一次设备计数，共三次，只标为 `device_preflight_rate`，与播放期数据分开。日志出现 `readiness_ok` 且原生 GO 可用后，点击一次，随后不要触碰播放区域。记录是否出现可辨识的本片内容、连续运动及下方速率，保存原始画面。若只出现封面、空白、错误、授权或播放按钮，报告相应状态，不以页面载入或流量增加代替播放证据，不代为登录。
2. 下方使用 Android 公开的整机上下行字节计数差分（Mbps），包含其他应用与系统流量；首次、不可读取或网络变化按采样器返回 NA。不能从中推算该 App 的专属流量、码率、首帧时延或卡顿。
3. 页面使用标准 WebView，HTTPS 校验失败即取消；不改 UA、不注入脚本、不接管第三方账号。播放器可能自行限制 WebView。30 秒到、点击停止或切出 Activity 均销毁 WebView、取消定时采样。重新进入不自动续测。
4. 完成后只卸载本次独立调试包 `adb -s SERIAL uninstall com.aneb.lab.liveplayer`；按设备规则复核现场。正式包 `com.aneb.probe` 不受影响。
