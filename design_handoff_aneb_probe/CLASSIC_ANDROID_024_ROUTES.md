# ANEB Android 0.2.4 · 界面审查索引

本表按 `ui/MainActivity.kt` 的 `MainTab`、`Screen` 分派，再展开不占导航枚举值的页面。它记录**源码审查及已提供的离线截图夹具**，不是构建、真机、线路或业务验收收据。每行均未据此证明 P40 实机通过。某一画面有截图夹具，不代表全部状态、弹窗、滚动、动态视频或字号组合都已拍摄。

表内名称对应原生模块 `app/probe/src/main/java/com/aneb/probe`。图名简写不含 `-offline-fixture.png`；`route-*` 由 `ClassicRouteGalleryUiTest` 提供，双宽窄屏覆盖以各自用例为准。

| 主 / 子路由 | 核对入口与展示边界 | 离线截图夹具（非实机） |
| --- | --- | --- |
| Home / HomePanel → Test | `HomeScreen`：Test / Features 独立专项 / Connection 当前连接；首页、双环、GO 和减弱动效为基准，不克隆到所有详情页。 | home-320/390；不是每个子菜单的截图 |
| Home → Results / Map | `HistoryScreen` 的历史、对照和结果跳转；`ExperienceMapScreen` 的地图 / 无数据态。地图底图、实际业务图例不是主按钮配色。 | route-history、route-map，样例为空记录 |
| Home → Settings | `SettingsScreen`、`SettingsRootScreen`：测试模式、方案、节点、网络、语音、配置/高级探针入口、行车确认；核对主入口与可返回变体，不将复选状态当作成功。 | route-settings，非逐项设置截图 |
| Testing | `TestingScreen`：对话 SSE、编码 Agent、多模态；数值、绘图区、停止、现场正文分层。按现有样本序号排布，不补不存在的历史；代码字面量可等宽。 | testing-320/390 |
| BasicTesting / BasicResult | `BasicSpeedScreen`；结果按 profileId 另转 `LoadedResponsivenessScreen`。单位随真值保留，缺失值和负载结论不能用颜色替代。 | route-basic-live、route-basic-result、route-loaded-result |
| Result / Report / Share | `ResultScreen` 简洁 / 专业，`ReportScreen` 历史分析、`SharePreviewScreen` 保存/分享；评级明确带文字。返回目标由 Share.returnTo 决定。 | route-result、route-report、route-share；含无评分样例 |
| Servers / ApiProbe / ReachBoard | `ServerScreen`、`ApiProbeScreen`（配置、密钥输入、日志）、`ReachabilityBoardScreen`。技术端点、错误码与原始日志可按字面呈现，不能用承载标签冒充连通成功。 | route-server、route-api-probe、route-reach |
| Profiles | `ProfileCatalogScreen`：节点/内置来源、语音、v1/v2 合同、引擎能力、仿真进度与终止；能力状态是文字，不是绿胶囊。指标及阶段可展开；不支持/失败仍可见。 | catalog-320/390 |
| MultimodalTheater | `MultimodalTheaterScreen`：上传、结果、图像/文档预览。仪表和控件服从主题；原始照片不改色，代码不改字符。 | route-multimodal，非真实上传 |
| AppCompanion / VideoTheater | `AppCompanionScreen` 的模型评估、人工对照及留证；`VideoStreamingTheaterScreen` 的播放器、自动滑屏、停止及双数据系列。影片不染成主题色；封面退场不证明已出画。 | companion-320/390、video-running-390（非真实播放验收） |
| Voice | `VoiceScreen`、`VoiceTurnTimeline`：双工状态、帧间隔/帧数、逐轮打断与取消。不把网络到达间隔称为音频频谱。 | voice-active-320/390、voice-turn-timeline-fixture.png |
| Research 列表 / App 索引 / 批次 | `ui/research/ResearchRecordsScreen`、`ResearchAppProfilesPane`、`ResearchConversationPane`：按结果/记录/会话/分析/人工结论读取，筛选、预览、保存、离线导出确认；来源与隐私文字不折叠为颜色。 | reader-320/390、route-research-records；不覆盖每个历史批次和文件 |
| Research → 人工 / 工程 / 私有 | `ManualResearchEntryScreen`、`ManualResearchMediaAttachment`、`EngineeringObservationReaderScreen`、`EngineeringObservationReviewScreen`、`PrivateSdkObservationReaderScreen`；保留草稿确认、系统选择器、本机媒体与原件边界。播放器 owner、导出确认状态类不绘制独立页面。 | route-manual-research、route-engineering-reader、route-private-sdk-reader；未核实所有文件类型/系统窗 |
| PrototypeMode / PrototypeResult | `ui/prototype/PrototypeModeScreen`：节点核验、Quick/Acceptance、确认、取消和已存结果；`PrototypeCampaignResultRoute/Screen`：状态、错误、条件、证据重试、备份/分享。保持工程原型及本地备份告知。 | 这两路仅记源码审查，无专用原生截图主张 |
| 路由外：输出文件 / 系统界面 | `ShareCard`、`PairedComparisonShareCard` 是 Android Canvas 导出图；`research/ResearchOfflineReportExporter`、`ResearchVideoOfflineReportExporter` 是独立 HTML，保留阅读/打印的高对比正文与原文字面值。JSON/CSV/ZIP 不是 App 皮肤；分享面板、文件选择器、播放器系统控件由平台绘制。 | route-share 只证明原生预览有夹具，不代替逐份导出/系统 UI 验收 |

**统一规则与有意例外**

- 中文、英文及普通状态标签均以系统无衬线为基准，标题、正文、来源说明按角色分级，不用伪设备标签、英文大写或等宽字体制造仪表感。数字/代码、JSON、原始字段、端点日志允许局部等宽以便逐字核对；不把原件改写成界面文案。
- 青色表示主要操作、选中状态或重点数据；普通停止、返回、取消用中性操作样式。真实错误、丢弃草稿、警告、等级或超阈值状态可保留语义色，同时必须有文字。业务图的多个系列可以区分，不用整块黄、粉、荧光绿装饰容器。
- 原片、封面和现场照片不重着色；业务代码可保留语法区分。导出 HTML 使用系统无衬线，原片/原文及证据保持不变；不能把分享 PNG 或打印报告的背景颜色当作设备页面样式。

**复核入口：** `app/probe/src/test/java/com/aneb/probe/ui/` 下的 `ClassicRouteGalleryUiTest`、`HomeReadabilityLayoutTest`、`SecondaryClassicScreensUiTest`、`PhaseAVisualTheatersUiTest`、`VoiceTurnTimelineUiTest`、`CatalogClassicUiTest`、`ResearchClassicVisualTest`。运行后对照本版产物和质量门收据；本索引本身不把夹具升级为经验证的截图、实机操作或网络结果。
