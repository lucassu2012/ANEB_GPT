# 被动设备收发速率（实验工具）

这是独立实验源码，不是发布版指标。读 Android 的全设备累计 RX/TX 字节；差分除以两次实际单调时钟差，以十进制 Mbps 显示。上下行是设备全部接口/进程的合计，不是播放器、抖音、默认网络专属流量，不是带宽上限或帧/卡顿指标。无需探测、VPN 或服务，不发网络请求，不收集端点/内容/网络标识。在同一进程内短暂比较 Android 默认 Network 和公开承载类型，退出清空；默认承载不证明底层链路质量或互联网可达。

Android 29+ 需标准 ACCESS_NETWORK_STATE。调用方在界面可见时 start，约每 1000 ms 读一次 sample；退出/退到后台先取消定时任务再 reset。重复 start 重新建基线，不跨会话算数。首次、无网络、默认网络/可见承载变更、来源不可用、权限拒绝、计数回退、非正时间间隔、超过 2500 ms 的间隔均显示 NA；连续有效相同计数允许 0。采样不承诺每秒准点；收发读取不是原子操作。两端点之间短暂换网又切回等不可见变化不能识别，不猜测流量归属。

源文件：src 下是无 Android 依赖的差分；android 下是 TrafficStats + ConnectivityManager + elapsedRealtime 适配器；同级 live-player-probe 内的 ProbeTraffic 仅格式化显示。JDK17 和本机 Android SDK 35 编译验证（本命令不触设备、不启动 Gradle）：

```powershell
$env:ANDROID_HOME='E:/tools/android-sdk'
& ./verify.ps1
```

程序将组合编译适配器与实验播放器桥，再运行纯 JDK 边界数据。有效示例：1000 ms 增加 125000 个接收字节、发送不变，得 1.0 / 0.0 Mbps。本检查不是手机端运行验收。
