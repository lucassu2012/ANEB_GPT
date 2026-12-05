# 抖音固定作品：一键播放与网络同屏验证

**现行交互：短视频 → 抖音 → 点作品自己的播放三角一次。** 下文记录的宿主 GO、自动播放和早期诊断试验均为历史路径，不再作为交付方案。用户不需要录屏、标记或再点 ANEB 的 GO。

**维护入口：** `FixedWorkContract.kt` 决定固定作品和显示尺寸；`FixedWorkSession.kt` 控制前台测量窗口及退出清理；`DouyinFixedPlayerPanel.kt` 绘制网速和状态。整机上下行包含其他应用与系统流量，不是抖音码率。

**尺寸与验收：** [旧包](../../../References/Research/DouyinFixedPlayer/p40-delivered-official-play-once/cover.png)和[等比缩放候选](../../../References/Research/DouyinFixedPlayer/p40-delivered-viewport-fit-once/REVIEW.md)都裁掉了官方键。现行专页从顶部给播放器实际的全屏宽度和半屏高度；只让下方控制区滚动，官方 iframe 自然填满上方 WebView，无 CSS 缩放和宿主播放按钮。[几何回归](../tools/business-video-review/delivered-window-observer/verify_embed_layout.py)使用 Android 实际窗口的坐标，不把几何匹配当成播放。验收以同一个 APK 的官方键、不同时间的可辨正片、同屏整机网速、到时停止及返回清场为准：[实机证据入口](../../../References/Research/DouyinFixedPlayer/RESULT.md)。

**范围（2026-11-28）**：产品负责人选择先验证固定作品播放器。期望流程是「原生 GO → 上方自动播放抖音官方作品、下方显示实时网络 → 自动停止」。不让用户录屏、选文件、上滑或标记。实验包不替换 0.2.8 的正式入口；旧人工观察可继续作为历史研究材料。

## 为什么选这一条

| 路径 | 能测什么 | 首版取舍 |
|---|---|---|
| 抖音官方固定作品 iframe | ANEB 内 Android WebView 播放一个指定作品时的体验。| 本次选择。取码接口不要求应用权限；能否点一次 GO 后播放，要在 Android 上实际验证。不是抖音客户端或推荐流。 |
| 抖音短视频原生内容 SDK | 平台授权给合作 App 的沉浸式视频组件。 | 官方接入流程涉及已上架、应用转正、日活门槛和审核。不能拿普通登录/分享 SDK 替代。即使接入，也仍是嵌入组件，而非手机上安装的整个客户端。 |
| ANEB 节点剧场 | ANEB 自有片源与自有节点的有控压测。 | 保留为独立功能，不当成抖音。节点满载下载会干扰播放，不并行运行。 |

官方资料：[固定作品取码](https://developer.open-douyin.com/docs/resource/zh-CN/dop/develop/openapi/video-management/douyin/iframe-player/get-iframe-by-video)、[短视频 SDK 介绍](https://developer.open-douyin.com/docs/resource/zh-CN/dop/ability/douyin-live-sdk/solution)、[原生 SDK 接入条件](https://developer.open-douyin.com/docs/resource/zh-CN/dop/ability/douyin-live-sdk/introduction)。

## 本次试验与发布条件

- 作品：机构公开页面[中科院物理所](https://jingxuan.douyin.com/m/video/7607319018776677682)。官方取码返回对应作品的 HTTPS iframe，默认参数为 `autoplay=0`。实验只尝试同作品 `autoplay=1`，宿主允许自动播放；这不是抖音保证自动播放。公开作品的单次技术验证不等于获得了作为产品常驻测试素材的授权。
- 使用独立调试包 `com.aneb.lab.liveplayer`，一台新建无账号 Android 15 模拟器。一次 GO，播放器区不补点；最多 30 秒，停止或离开前台即销毁播放器、清空速率基线。不开无障碍、VPN、录屏、抓包或满载下载。不改 UA、不注入第三方脚本，不跳过 TLS/登录/平台限制。
- 指标来自 Android 设备总网络字节计数与单调时钟差分，不测最大带宽、不测抖音专属流量。首个样本、换网、计数不可用等情况显示 NA；在有效区间内字节确实不增长才是 0。没有可验证播放器事件时，不给首帧或卡顿数值。
- 共同通过条件：一次 GO 后播放器窗口可见并连续播放正片，网络面板同时有独立来源的读数，停止后无后台播放/采样。只取得 iframe、只加载网页、出现封面、播放按钮、动画或整机流量增长均不够。原生启动能力、网络面板与播放通过分别报告。遇到阻断不自动换作品或反复尝试。
- 工程入口：[播放器](../tools/business-video-review/live-player-probe/README.md) · [被动网络采样](../tools/business-video-review/live-panel/README.md) · [单次 Android 验收](../tools/business-video-review/live-player-qa/qualify.py)。无自动化首帧回调时，不把人工复核实验截图变成正式用户操作；若播放器必须让用户再点一次，则这条路线不满足要求。

## 实际结论（2026-11-28）

### 新执行卡：官方播放键是唯一开始动作（PO 已选择，2026-11-28）

选择「短视频 → 抖音」先显示官方固定作品的播放器，默认不自动播放，不先出现一个必须点击的宿主 GO。只在该场景以封面自带的可见播放键开始；其他场景保留居中 GO。不要求用户录屏、标帧、确认开始或再次点击。

- 本次只用 P40、原固定作品 `7607319018776677682` 和整机被动上下行读数。先检查当前 ANEB 自有窗口确实是静止的作品封面，播放三角可辨；在当前窗口定位，不借用上一轮坐标。若已自动播放、没有播放键、出现登录/授权/跳转或画面不稳定，不执行开始动作。
- 向可见官方播放键派发一次正常轻触。宿主仅旁观该次输入以启动 30 秒观察，不拦截、不合成网页点击，不读取第三方文档内容。轻触或按钮消失都不是起播证据。
- 与点击前封面对照：多个分离时点必须可辨认出变化的正片内容，同时有明确标注的整机上下行。加载动画、海报缩放、控件隐现、整机有流量、仅一个不同的画面均不足以通过。不为本次短窗口计算抖音专属速率、首帧时延或卡顿率。
- 30 秒到时停止，自有窗口回占位；测试退出到原桌面，清理本次自有诊断包。不干预其他应用。只验证一次，不补点或改作品；通过后才接正式入口，保留历史观察记录。

实机结果：**通过。** 在 P40 的[现场记录](../../../References/Research/DouyinFixedPlayer/p40-official-key-once/REVIEW.md)中，点官方键一次后，实际作品从灯笼片头、旋涡、物块变为坐标图和烟花片尾，同屏保留整机读数。到时主动停止；卸载自有诊断包前已正常返回桌面。此结论只对应这一个诊断构建与固定作品，不扩展为真实抖音 App 测试或商业素材授权。

**正式源码的用户路径与维护入口。** 打开首页的「短视频」，明确选择「抖音」才准备固定作品。播放键是作品内可见的白色三角；ANEB 不覆盖它。下方「停止」、30 秒到时、离开或退后台都会释放播放器并清除实时读数，不自动恢复。旧观察在「独立专项 → 抖音上滑观察（手动）」，与新入口分开。首页路由见 [HomeScreen.kt](../app/probe/src/main/java/com/aneb/probe/ui/HomeScreen.kt)；[面板](../app/probe/src/main/java/com/aneb/probe/ui/DouyinFixedPlayerPanel.kt)负责生命周期与版式；[FixedWorkSession](../app/probe/src/main/java/com/aneb/probe/ui/FixedWorkSession.kt)负责官方窗口、单次输入后的计时和停止；[固定作品约束](../app/probe/src/main/java/com/aneb/probe/ui/FixedWorkContract.kt)定义唯一作品与默认不自动播放的来源。仅内部验证版启用这条公开作品；面向公众的版本在确认素材的使用权之前不会请求该作品。

播放器与网络面板有两个不同的开始事件：是否播放由抖音控件决定；30 秒整机采样由播放器区域收到本轮第一次有效轻触触发。宿主不识别跨域页面里具体哪个按钮被点，因此误触也不生成成功、首帧、卡顿或评分记录。唯一面向用户的开始指引是点封面播放键，不是点 ANEB 的按钮。

### P40：父页面真实 GO 的有限差异试验

前置依据：同一 P40 上原生 GO 已能加载正确作品，但在第 3 至 29 秒的六次取像中只见同一官方封面和播放三角。只改变 GO 的触发位置：由测试应用自己的网页接收一次真实点击，在同一次回调中同步创建原官方 iframe，并允许 autoplay。在 GO 之前不创建官方 iframe、不加载媒体；不操作 iframe 内的按钮。作品 ID、华为 WebView、30 秒窗口、整机速率、截图和收尾口径不变。背景应用保持原状。

- 先做不请求抖音的自有短片对照。须有父页 `event.isTrusted`、`navigator.userActivation.isActive` 两项的同次点击证据、前进的烧录时间码、网络面板和清场。不能用静音对照推出抖音会自动播放。
- 对照通过后只做一次官方作品验证。父页有激活只是允许测试权限委派，不代表子页收到点击。只有可识别且连续变化的作品内容与网络读数同屏才通过。相同静止封面、仅网页加载或仅有流量均不通过。
- 若父页面确有激活而作品仍停在封面，这条「宿主 GO 触发官方嵌入」路线到此为止，不补点、不注入脚本、不猜测私有播放命令、不接正式入口。

实际结果：同一候选在 P40 上两次均收到可信且激活的父页面 GO。内置片烧录时钟前进；官方作品六次抽样均为同一封面和播放三角，没有验证到正片。两次均已自动停止、卸载自有诊断包、回到原桌面。按上述门槛结束宿主 GO 试验，不接入正式产品。详见[官方原图与复核](../../../References/Research/DouyinFixedPlayer/p40-host-gesture-official/REVIEW.md)。

依据：[抖音固定作品嵌码](https://developer.open-douyin.com/docs/resource/zh-CN/dop/develop/openapi/video-management/douyin/iframe-player/get-iframe-by-video)、[Chrome 跨源自动播放权限委派](https://developer.chrome.com/blog/autoplay/#iframe-delegation)、[HTML 的用户激活传播边界](https://html.spec.whatwg.org/multipage/interaction.html#tracking-user-activation)。

[验收结果与原始画面](../../../References/Research/DouyinFixedPlayer/RESULT.md)：首次准备没有证实点击已被应用接收。[修正后的验证](../tools/business-video-review/live-player-qa/qualify_v2.py)先由 Android 核实官方元数据与 WebView，再接收一次 GO；网络面板与停止正常，观测到的播放器区是黑屏，不能确认自动播放。暂不接入正式产品。
