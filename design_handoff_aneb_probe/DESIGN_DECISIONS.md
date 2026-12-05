# ANEB UI 设计决策

## 已确认方向

- Product Owner 已确认采用方案 A：经典中心仪表与一键测试。
- 视觉与动效参考用户提供的 SpeedTest 主界面、连接态、弹窗、拖拽抽屉、API 状态和地图 GIF。
- 首页服务普通 AI 用户；待测试状态保持克制，专业指标只在测试进行时展开。
- 当前版本不加入付费入口。

## 当前交付范围

- `screens/home.html`：待测试、连接中、测试中和结果四个状态。
- 测试中顶部持续刷新 Token 流速、上行、Ping、抖动、丢包与三条波动曲线。
- 中央视图在测试中切换为 270° 仪表盘，分别使用青绿色和紫色表达主测试、上行阶段。
- 首页网络信息使用三档吸附抽屉；点击或拖拽把手可展开，节点选择使用带背景模糊的居中弹窗。
- 结果页“重新测试”按钮与首页青绿圆环共用同一视觉语言。
- `screens/probe.html`：可操作的 API 探针未来界面，可模拟扫描 4 个 AI/API 服务端点。
- `screens/map.html`：可操作的网络体验地图未来界面，可切换 AI 体验和延迟图层并展开地图详情。
- `screens/history.html`：SpeedTest 风格的体验趋势与测试记录入口。
- `screens/result-simple.html`、`result-light.html`、`result-dev.html`：普通、Wi-Fi 与专业结果层级。
- `screens/server.html`、`settings.html`、`share.html`、`testing.html`：节点、设置、分享和独立测试流程。
- `screens/foundations.html`、`motion.html`：与产品页面同框呈现的视觉基础和动效规范。
- 上述 10 个扩展页面共用 `screens/suite.css` 与 `screens/suite.js`，避免页面各自维护不同风格。

## 设计原则

- 极深海军蓝背景、弱化品牌字标、单一主要操作。
- 图标统一为细线描边；字体采用 iOS、Windows 与 Android 可回退的系统字族链，数字使用等宽特性。
- 中文列表标题与正文以 12px 为主，辅助信息为 10–11px，导航和上眉标签为 9px；8–8.5px 仅保留给品牌角标、仪表刻度、方向图标和地图地名。
- 深色背景上的辅助文字提高到 56%–68% 不透明度，弱提示不低于 46%，避免中文细笔画发灰或粘连。
- 测试开始前不永久展示 Ping、抖动、丢包，避免普通用户面对无意义的仪表盘噪声。
- 测试中才提高信息密度；测试结束后收束为首字响应、Token 流速和卡顿三个可理解结论。
- 所有主仪表盘与结果圆环使用强制 `1:1` 宽高比；桌面预览和手机断点均不允许拉伸为椭圆。
- 未来页目前只验证产品形态和交互，不伪装为已经接入真实 API 或地图数据。

## 开源进度仪表参考

参考 `sharmanirudh/speedtest.net-progress-bar` 的动画节奏，但没有复制其位图或引入旧版 Android 依赖。本 HTML 原型使用 SVG、CSS 和原生 JavaScript 实现可缩放仪表盘、波形与状态切换。

## Android 首页采用的开源资源（2026-11-25）

- 模式选择使用项目已有的 Compose Material 3 单选分段按钮。三个模式互斥，组件负责选中状态与辅助功能语义。颜色沿用 ANEB 深色主题，触区至少 48dp。[AndroidX 示例源码](https://github.com/androidx/androidx/blob/androidx-main/compose/material3/material3/samples/src/main/java/androidx/compose/material3/samples/SegmentedButtonSamples.kt)
- 专项入口根据可用宽度和系统字号切换一列或两列，列宽由 Compose `FlowRow` 按权重分配。布局取舍参考 [Reply 自适应示例](https://github.com/android/compose-samples/tree/main/Reply) 和 [Android 官方流式布局说明](https://developer.android.com/develop/ui/compose/layouts/flow)。两处实现均在 `HomeScreen.kt`。
- 趋势图有连续历史数据时再评估 [Vico](https://github.com/patrykandpatrick/vico)。[Lucide](https://github.com/lucide-icons/lucide) 作为补充缺失图标的备选。[Haze](https://github.com/chrisbanes/haze/blob/main/docs/blur/platforms.md) 的实时模糊在 Android 11 及以下默认退化为半透明底，本轮保留现有材质。

## 本地预览

在 `design_handoff_aneb_probe` 目录运行：

```powershell
python -m http.server 8765 --bind 127.0.0.1
```

页面：

- `http://127.0.0.1:8765/screens/home.html`
- `http://127.0.0.1:8765/screens/probe.html`
- `http://127.0.0.1:8765/screens/map.html`
- `http://127.0.0.1:8765/screens/history.html`
- `http://127.0.0.1:8765/screens/settings.html`

## Android 0.2.6：同一视觉语言，不同业务画面

后续首页导航以 [0.2.7 按 App 选场景](APP_SCENARIOS_027.md) 为准：居中 GO 进入所选 App 场景，基础测速另放在「网络诊断」。以下保留 0.2.6 的设计决定。

Lucas 的参考图是结果页；不把它的布局移到首页。保留首页居中的大 GO 环、进入测量的单次点击及原有减弱动态效果。首次启动、运行画面、历史、地图、设置、结果、各专项、研究 Reader 与工程原型共用 OLED 黑底、炭灰表面、系统中文无衬线和轻字重数字。薄荷色用于主操作或当前数据，浅紫用于上传等第二序列；颜色不能替代单位、状态或缺失说明。

- **首页／运行／结果**：首页突出“开始”，运行页优先显示当期真实指标，结果页优先解释读数。三者的主要操作和信息密度不同，不在每页复制测速表盘。
- **语音／视频／研究**：语音绘制的是帧到达，不能叫音频频谱。视频和证据照片保留原色；正常取消不用故障红。研究正文及导出不因换肤变更数据，NA 仍为 NA。Android 系统分享面板、选择器和第三方 App 不属于 ANEB 的皮肤。
- **维护入口**：应用内色值在 `ui/theme/Color.kt`；文字角色在 `ui/theme/Type.kt`；启动及系统栏在 `res/values/classic_colors.xml`。两张可分享的 Canvas 图复用同一色板。不要给某个新页面另设深蓝底或用 emoji 代替操作图标。
- **核查入口**：`ClassicRouteGalleryUiTest` 对真实 Compose 路由用离线样例绘制；`HomeReadabilityLayoutTest` 覆盖主圆环和首页子页。颜色抽查和样例截图不是 P40 实机验收，也不是业务测量。页面映射与官方原图出处见项目统一目录 `References/DesignPackages/ANEB-Classic-Adapted/global-style-026/REFERENCE.md`。

## Android 0.2.8：在真实系统栏里使用首页

- 窗口外层负责避开系统栏。手势条、三键导航或厂商已经预留的边距不是同一个固定高度。首页和下级页共用 `AnebWindowSafeArea.kt`，不在每张页面各加一层底部留白。
- 首页保留大 GO 环。浏览分类时，每类保留刚才所选的 App；对不支持的场景，回来后仍然显示「未接入」，不会改选一个能运行的项目。在首页切换分类不是一次测量。
- 抖音准备页先问要观察什么，再讲录屏、上滑、选帧三步。历史区分正在读取、没有记录、已有未执行记录；未执行详情先解释原因，再列尝试打开时的环境。沿用旧版记录、人工标记和测量定义。没有新增场景、权限或自动化操作。
- 验收关注真实系统手势条、三键导航和小屏大字下的入口可达性；单凭无系统栏的设计图不能验收底栏遮挡。抖音观察方法和安装注意事项仍见[场景说明](APP_SCENARIOS_027.md)。

## 2026-12-05 产品方向：公网版以 OTT 实测为主

- Product Owner（Lucas）已拍板：未来公网版本以 OTT 场景实测为主，核心覆盖三类应用——**AI 应用**（DeepSeek、豆包等）、**短视频**（抖音、红果短剧等）、**Live 语音**（微信等）。
- 首页结构沿用 0.2.7「业务分类 → 具体 App 与动作 → GO」的按 App 选场景导航（`HomeAppScenario.kt`），不再回退为节点剧场首页。
- 基础测速、高负载并发与 ANEB 节点仿真剧场（12 路短视频、对话/编码剧场、多模态轨迹、实时语音等）统一保留在「网络诊断」与「独立专项」作为辅助链路诊断工具。
- 严格遵守测量口径边界：任何场景在接入可核实的真实 OTT 测量前保持「未接入」状态，绝不用节点仿真或合成字节结果冒充第三方商业 App 实测体验。
- 抖音固定作品 / Playlist 内嵌实现仅用于 `prototypeEngineering`、`playlistTrial` 等内部工程验证变体；在获得正式商业授权或官方原生短视频 SDK 能力前，严禁进入公网 `release` 包。
- 公网 OTT 四层测量接入架构（L1 服务边缘主动探测 / L2 前台 UID 被动采集 / L3 官方开放 API 实测 / L4 人工录屏判读）及分期实施计划见后续方案评审。

## 2026-12-05 0.3.0 OTT 实测发布口径

- 公网正式版（`0.3.0 / versionCode=30`）上线首页全部 6 个 OTT 场景（DeepSeek、豆包文本、抖音、红果短剧、豆包语音、微信语音通话）及「一键体检 6 个 App」、L3 可选真实模型 API 与 M4 引导式陪测采样。
- 四层测量口径（L1 边缘实测 / L2 流量回放 / L3 真实 API / 陪测采样）与已知边界见 [ANEB 0.3.0 OTT 实测说明](OTT_MEASUREMENT_030.md)。

