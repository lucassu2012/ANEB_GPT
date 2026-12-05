# ANEB 0.3.0 · 公网 OTT 应用网络能力实测说明

## 1. 目标与定位

ANEB 0.3.0 面向公网用户提供三大热门 OTT 业务场景（AI 应用、短视频、实时语音）的真实网络链路测量、瓶颈定位与接入自适应优化建议，严守四层口径隔离，不冒充第三方 App 内部私有遥测。

## 2. 四层测量口径对照

| 口径层 | 徽标 | 测量目标与协议 | 口径边界声明 | 参与评分 |
|---|---|---|---|---|
| L1 边缘实测 | `边缘实测` | 目标 App 公网边缘域名 5 次冷连接 + 5 次 keep-alive 热连接（首次 DNS / TCP / TLS / TTFB） | 对目标 App 真实公网域名测 DNS / TCP / TLS / 首字节时延 | 30% |
| L2 流量回放 | `流量回放` | ANEB 探测节点（`miw2` 等）按该 App 典型流量形态执行上/下行回放 | 按该 App 典型流量形态在 ANEB 节点回放，非第三方 App 服务器实测 | 70% |
| L3 真实 API | `真实 API` | 用户自填 API Key 直连 DeepSeek / 火山方舟官方流式接口（`max_tokens=128`） | 使用用户自填 API Key 实测官方开放流式接口 | 不评分 |
| 陪测采样 | `陪测采样` | 前台拉起真实 App 期间每 1s 整机总吞吐 + 每 2s 首个公网边缘 TCP:443 建连 RTT | 整机全部进程流量合计（含后台），非该 App 专属 | 不评分 |

## 3. 已接入的 6 个 OTT 场景规格

| 应用 · 动作 | 包名 | L1 公网边缘域名 | L2 流量形态参考节奏 | 预计耗时 |
|---|---|---|---|---|
| DeepSeek · 文本问答 | `com.deepseek.chat` | `chat.deepseek.com` / `api.deepseek.com` / `cdn.deepseek.com` | 3 轮 × 4KB 上行 + 520 tok SSE @ 36 tok/s | 约 48 秒 |
| 豆包 · 文本问答 | `com.larus.nova` | `www.doubao.com` / `ark.cn-beijing.volces.com` / `lf-flow-web-cdn.doubao.com` | 3 轮 × 3KB 上行 + 380 tok SSE @ 55 tok/s | 约 26 秒 |
| 抖音 · 上滑刷视频 | `com.ss.android.ugc.aweme` | `www.douyin.com` / `aweme.snssdk.com` / `v3-dy-o.zjcdn.com` | 40s 拉流 / 6s 自动上滑 / 800ms 起播 / 2.5Mbps 基准 | 约 44 秒 |
| 红果短剧 · 选集播放 | `com.phoenix.read` | `reading.snssdk.com` / `novel.snssdk.com` / `fanqienovel.com`（字节跳动共用边缘） | 45s 拉流 / 20s 切集 / 1200ms 起播 / 720P 1.8M / 1080P 3.0M | 约 49 秒 |
| 豆包 · AI 语音对话 | `com.larus.nova` | `www.doubao.com` / `ark.cn-beijing.volces.com` / `lf-flow-web-cdn.doubao.com` | 4 轮 WebSocket 160B/20ms（3s 讲话 + 700ms 等待 + 4s 回复） | 约 36 秒 |
| 微信 · 一对一语音通话 | `com.tencent.mm` | `weixin.qq.com` / `dns.weixin.qq.com` / `wx.qq.com` | 12 轮 WebSocket 60B/20ms（1.5s 双向交替通话） | 约 42 秒 |

## 4. 评分、瓶颈归因与自适应建议

- **综合得分**：`L1 × 30% + L2 × 70%`；若 L1 全部公网边缘不可达则封顶落入 15 分较差档；分档阈值：`>= 85 优秀 / >= 70 良好 / >= 55 一般 / < 55 较差`。
- **瓶颈枚举**：`EDGE_UNREACHABLE`、`DNS_SLOW`、`CONNECT_TLS_SLOW`、`EDGE_RTT_HIGH`、`JITTER_HIGH`、`DOWNLINK_INSUFFICIENT`、`UPLINK_LIMITED`、`STREAM_STALL`、`VIDEO_REBUFFERING`、`VOICE_DELAY_EXCEEDED`、`MODEL_SIDE_SLOW`。
- **网络自适应建议**：结合 `NetworkContextSnapshot`（Wi-Fi 2.4/5/6 GHz 与 RSSI、蜂窝 4G/5G、VPN 隧道状态）生成带具体量化读数与阈值对比的中文可操作建议。

## 5. L3 真实模型 API 与 M4 陪测使用说明

- **L3 可选配置**：在 **设置 → API 探针** 选择 `deepseek` 或 `doubao_ark` 预置并填入自备 API Key（仅加密保存于设备 `EncryptedSharedPreferences`，绝不写入结果文件、日志或导出）。未配置匹配 Key 时自动跳过 L3 并提示跳转配置。当 L2 正常而 L3 TTFT > 2500ms 时给出 `MODEL_SIDE_SLOW`（模型服务端排队/推理慢，非本地网络问题）。
- **M4 引导式陪测**：在结果页选择 `30 / 60 / 120` 秒并点击「打开 <App> 开始陪测」，通过前台服务采集整机收发速率与边缘 TCP 建连 RTT；结束回看整机吞吐趋势与卡顿/MOS 估算，并持续标明为整机全部进程合计流量。

## 6. 已知限制

- 微信 `long.weixin.qq.com` / `short.weixin.qq.com` 采用 443 专有 MMTLS 协议而非标准 HTTPS，已从 L1 HTTP 探测表剔除，改用 `weixin.qq.com` / `dns.weixin.qq.com` / `wx.qq.com`。
- 红果短剧无独立公网入口，L1 实测字节跳动共用阅读/短剧边缘，UI 明确标注「字节跳动共用边缘」；测试机 P40 Pro 未安装红果短剧（`com.phoenix.read`），结果页按钮正确置灰显示「未安装 红果短剧」。
- L2 业务形态流量回放运行于 ANEB 测试节点（`miw2`），不代表第三方 App 源站实时服务能力。
- 抖音固定作品对照面板仅保留在 `debug` / `prototypeEngineering` 内部变体，公网 `release` 包完全隐藏。

## 7. P40 验收

- **验收设备与包体**：HUAWEI P40 Pro（`8MY0221126002537`，HarmonyOS / Android 10，Wi-Fi 5 GHz `-49` ~ `-51 dBm`，无 VPN/抓包工具），原位覆盖安装正式签名包 `ANEB 0.3.0 (versionCode=30)`，APK SHA-256 `8f10a472b21bdd0e1e91fab44e4d57f87a1352400842b87d394829d15fa05fac`（Node-E01 `miw2` `/api/v1/serverinfo` HTTP 200）。
- **单场景与 6 应用一键体检实测结果**：
  - 首页确认「抖音 · 上滑刷视频」与「一键体检 6 个 App」可达，未保留未接入提示。
  - DeepSeek 单场景实测：`94` 分（`EXCELLENT`），边缘 `3/3` 可达，`l2=ok`，未配 Key 时正确展示 L3 提示与跳转入口。
  - 6 应用全场景体检（全部 `l2=ok`、全部 `edge_reach=3/3`）：
    - DeepSeek · 文本问答：`94` 分（`EXCELLENT`）
    - 豆包 · 文本问答：`97` 分（`EXCELLENT`）
    - 抖音 · 上滑刷视频：`94` 分（`EXCELLENT`）
    - 红果短剧 · 选集播放：`97` 分（`EXCELLENT`，标注字节跳动共用边缘；因未安装仅保留禁用「未安装 红果短剧」）
    - 豆包 · AI 语音对话：`96` 分（`EXCELLENT`）
    - 微信 · 一对一语音通话：`92` 分（`EXCELLENT`）
- **历史与陪测验收**：
  - OTT 实测记录共展示 `16` 条历史档案（`>= 7`）。
  - DeepSeek 30 秒引导陪测自动切出至 `com.deepseek.chat` 并按秒采样 `30` 个点（静态空置期间整机 `rx_p50=0.00 Mbps`，公网边缘 TCP RTT `P50=68.4 ms`），切回主界后渲染「陪测采样」区块，无任何敏感串（`sk-` / `Bearer` / `Authorization`）入日志或崩溃。
- **证据与清场**：现场准入与验收后清场均已核验（`CLEAN=True`，恢复桌面焦点与 `stay_on_while_plugged_in=0`），证据保存在工作区外部目录 `E:\G Project\ANEB\Research\AppScenarioReview\android-030\`（含 `preflight.json`、`cleanup.json`、`pass.json`、`01-home.png` 至 `05-companion-result.png` 与 `logcat-anebott.txt`）。

