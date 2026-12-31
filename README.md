# 元婴期院士 · Yuanying Chat

## 最新正式版 4.9.8（194）

本版为 Stage 1 极致性能与 True Golden 闭环版本：核心 Compose 可跳过函数提升至 57/57（100%）、启动目录查表提速 40.9 倍、摘要转码内存分配降低 97.6%、后台休眠与地图瓦片动态内存预算更省电省内存；同时全面闭环 Wave 6 独立盲审全部 7 项 P1/P2 边界问题（云恢复防回滚覆盖、临时断网保护快照、接力权威 Cookie 同步清理、解绑原子撤销防复活、代理失败阻断直连等）。[查看 Stage 1 性能与闭环报告](tests/performance/Stage1-Perf-v4.9.8.md)

沿用原正式版签名，可直接覆盖安装，原有八个本机浏览器槽位、网页会话、网络配置与下载记录均保持保留。大多数 Android 手机请选择 ARM64，x86_64 设备请手动下载对应版本。应用内更新通道继续提供 ARM64 安装包。

- [下载 4.9.8 正式安装包（Android ARM64）](https://github.com/Ararataki-number-one/yuanying-chat/releases/download/v4.9.8-chromium/PocketChat-4.9.8-chromium-arm64.apk)
- [下载 4.9.8 正式安装包（Android x86_64）](https://github.com/Ararataki-number-one/yuanying-chat/releases/download/v4.9.8-chromium/PocketChat-4.9.8-chromium-x86_64.apk)
- [SHA-256 校验清单](https://github.com/Ararataki-number-one/yuanying-chat/releases/download/v4.9.8-chromium/SHA256SUMS.txt)
- [正式发布说明与校验信息](https://github.com/Ararataki-number-one/yuanying-chat/releases/tag/v4.9.8-chromium)
- [4.9.8 对应源码](https://github.com/Ararataki-number-one/yuanying-chat/tree/v4.9.8-chromium)
- [应用内更新清单](https://raw.githubusercontent.com/Ararataki-number-one/yuanying-chat/app-updates/latest.json)

---

**简体中文** | [English](README_EN.md)

[![Latest Release](https://img.shields.io/github/v/release/Ararataki-number-one/yuanying-chat?label=%E6%9C%80%E6%96%B0%E6%AD%A3%E5%BC%8F%E7%89%88&color=0062cc)](https://github.com/Ararataki-number-one/yuanying-chat/releases/latest)
[![Host Regression CI](https://github.com/Ararataki-number-one/yuanying-chat/actions/workflows/host-regression.yml/badge.svg?branch=main)](https://github.com/Ararataki-number-one/yuanying-chat/actions/workflows/host-regression.yml)
[![License: GPL-3.0](https://img.shields.io/badge/License-GPL--3.0-15804e)](LICENSE)
![Android](https://img.shields.io/badge/Android-12%2B%20(API%2031%2B)-34d38b)
![Engine](https://img.shields.io/badge/Engine-Chromium%20158%20(Cefrium%200.22.0)-111827)
![UI](https://img.shields.io/badge/UI-Compose%20%2B%20Liquid%20Glass-8c4918)
![Core](https://img.shields.io/badge/Core-Rust%202.0%20(23%20JNI)-b45309)

**元婴期院士（PocketChat / Yuanying Chat）** 是一款面向多账号隔离与隐私浏览场景的开源 Android（12+）独立环境浏览器。应用内置 **独立 Chromium 158（Cefrium 0.22.0）** 渲染引擎、**Rust Core 2.0 原生内核** 与 **Jetpack Compose + Glasmio 液态玻璃界面**，为最多 8 个隔离环境分别提供独立 `CefriumProfile` 数据目录、独立 Mihomo 代理/DoH 路由、18 项实时指纹自检、1Password 风格快捷密码本与实时 2FA 动态码，以及时间分组下载管理。

## 实机界面展示

> 以下截图均来自 **Android 15 实机 `4.3.x` / `4.4.0` / `4.5.0` / `4.6.0` 运行画面**（已全面通过双盲视觉与 WCAG AA/AAA 高对比度审查，无任何个人 IP 或真实账号隐私）。

<table>
  <tr>
    <td align="center" width="33%">
      <img src="docs/screenshots/09-pc-remote-transfer-warm.png" alt="4.6.0 电脑代下与快传 Iroh /lumapocket/blob/1 断点续传队列（暖砂）" width="240" /><br />
      <sub><b>电脑代下与快传（4.6.0 暖砂）</b><br />`/lumapocket/blob/1` 断点续传 + SHA-256 校验 + 工作台双向同步</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/08-device-link-paired-dark.png" alt="4.5.0 电脑互通 Iroh 加密直连与同 IP 隧道（曜石）" width="240" /><br />
      <sub><b>电脑互通 · 同 IP 隧道（4.5.0 曜石）</b><br />Iroh QUIC 加密直连 + 突破 8 槽位 + 防撞号接力</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/07-bento-workspace-warm.png" alt="4.4.0 Bento 桌面小组件自由模块化工作台（暖砂）" width="240" /><br />
      <sub><b>Bento 桌面小组件工作台（4.4.0 暖砂）</b><br />0 预装按需 `.pcplugin` + 1×1/2×2 混排 + 实时交互组件</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="33%">
      <img src="docs/screenshots/03-network-nodes.png" alt="FlClash 级双列彩色延迟节点选择器" width="240" /><br />
      <sub><b>FlClash 级节点选择器</b><br />双列宫格 / 列表 + 收藏置顶 + 三级延迟色标</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/05-downloads-grouped.png" alt="按时间分组的 120Hz 下载管理中心与折角纸张格式图标" width="240" /><br />
      <sub><b>120Hz 下载管理中心</b><br />折角纸张格式图标 + [安装 / 打开] + 下拉收起顶栏</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/06-vault-2fa-dark.png" alt="曜石暗色 1Password 风格快捷密码本与实时 6 位 2FA" width="240" /><br />
      <sub><b>快捷密码本 & 实时 2FA（曜石）</b><br />当前站点置顶一键填入 + 60fps 倒计时 + FLAG_SECURE</sub>
    </td>
  </tr>
</table>

## 核心特性

| 维度 | 能力概览 |
| --- | --- |
| **LumaBrowse 双端加密互联（Phase 1 + Phase 2）** | 内置 **Iroh 1.7（`iroh-android:2.0.0`）** QUIC + TLS 1.3 + Ed25519 互信节点与 `/lumapocket/rpc/1` 持久连接复用，扫码或粘贴 `lumapocket://pair/v2` 一键与 Windows `LumaBrowse` 互联（未配对一律 `403` 拒绝）；首页提供 **「本机环境｜电脑互通」** 双栏（原 8 槽位 100% 不变，同步环境走独立 `SyncedBrowserActivity` 与动态 `CefriumProfile` 不限数量）；支持 `/lumapocket/proxy/1` 同出口 IP 隧道、防撞号接力、跨端 2FA 账号库同步、`.lpenv` 离线加密包无损互导；**Phase 2** 新增零新原生库 **`/lumapocket/blob/1`** 断点续传与强制 SHA-256 双向文件互传、视频/17 家网盘交给电脑高速代下、Bento 便签/网盘收藏/快捷工具双向同步、同步浏览器防串号定向收件箱悬浮胶囊（不触碰全局剪贴板）以及 `tabs.list` 跨端活跃标签同步。 |
| **Bento 桌面小组件工作台与 `.pcplugin` 生态** | 独立于浏览器的个人自由模块化桌面（`工作台 \| 组件市场`），**默认 0 预装**；支持 `1×1 / 2×1 / 2×2` 与分区横栏混排、编辑态一体式尺寸变形与自定义名称/7 色板/16 图标；官方提供 **9 款** `< 4 KB` SHA-256 校验规则包（**网盘解析下载**、**视频与图文下载**、**电脑代下与快传**、**电脑桌面远控**、**AI 额度与切号**、**桌面便签与待办**、**专注计时器**、**剪贴板雷达**、**自定义分区标题**），并支持新建自定义工具与桌面灵感卡片。 |
| **液态玻璃工作台与四套外观** | 基于 **Jetpack Compose + Glasmio 0.1.7** 打造五主入口悬浮液态玻璃底栏（`浏览器 / 环境 / 下载 / 网络 / 设置`）与右侧独立 `✨` 工作台玻璃圆球；支持 **自动 / 浅色 / 曜石深色 / 暖砂** 四套外观、三档液态玻璃质感与 **「降低透明度」高对比 1dp 实色模式**；支持横屏平板自适应侧边栏与双栏检查器。 |
| **多环境工作台与自由启动落点** | 内置独立 **Chromium 158**（零系统 WebView 依赖），支持最多 **8 个多进程隔离环境**（独立 `CefriumProfile`、Cookie、历史、收藏、缩放、语言与加密网络）；首页支持 **简洁 / 详细** 双视图一键切换与高频一步直达芯片；支持 **一键克隆环境**、**桌面独立快捷方式**、**自由设置启动页（环境列表 / 上次环境 / 默认环境）** 及本地 **Rust FTS5 全局记忆与命令搜索**。 |
| **夸克风沉浸浏览器内核体验** | 基于原生 Chromium `GestureListenerManager` 实现 **下滑网页自动真收起顶栏至 `0px`**（无 JS 注入、零指纹污染）；`46dp` 轻盈无框底栏保留左右横滑切标签与上滑开标签墙；地址栏配备 **智能剪贴板条件横幅** 与当前页快捷条；**网页工具面板** 默认精简 8 宫格并支持 **21 项工具零限制自由置顶与排序**；多标签墙支持 **宫格 / 列表** 双视图、横滑秒关与批量删除。 |
| **FlClash 级网络路由与 DNS 防泄漏** | 独立进程 Mihomo 网络服务，按环境 fail-closed 绑定订阅、HTTP/SOCKS5 代理或系统直连/VPN；「环境线路」升级为 **FlClash 风格独立状态卡片**（国旗、节点、IP 与绿/琥珀/珊瑚红三级延迟胶囊 + `测速 / 切换线路 / 详情` 直达）；节点选择器支持 **双列宫格 / 紧凑列表** 持久化切换、**星标收藏置顶**、边缘滚动地区筛选与 **一键测速 / 延迟排序 / 自动选最快**；内置 **出口 DNS 泄露检测**、强制代理远端 DNS（`#FixedExit`）与按环境自定义加密 DoH。 |
| **结构化指纹配置与 18 项实时自检** | 内置 **Windows 11 / macOS 14 / Linux / Android** 多平台画像；配置页采用 **防护概览主卡 + 2×2 核心指标卡（平台硬件 / 图形 WebGL / 地区语言 / 进程防泄漏）+ 可折叠原始引擎明细**；原生 CDP 接管 UA / 三品牌 UA-CH / 时区 / 多语言 / 出口城市或固定 Geolocation / 屏幕尺寸 / CPU 核数 / 内存，覆写桌面 5 插件、WebGL/WebGPU、Canvas/Audio/ClientRects、空白 `iframe`、Worker 与 WebRTC 策略；内置 **18 项结构化评分与 `预期 / 实测` 对比自检报告**。 |
| **用户优先重构下载管理中心** | 去除顶部冗杂控件，顶栏放大镜按需展开内联搜索；单行满屏边缘滚动快捷筛选（`全部 / 进行中 / 安装包 / 图片 / 视频 / 文档 / 压缩包 / 失败 / 筛选排序`）；按 **正在下载 / 今天 / 本周 / 更早** 自动时间分组，配备高辨识彩色文件类型图标，**点击文件直接打开**，行尾提供一键分享与更多菜单，完整保留多选批删与进度控制。 |
| **1Password 风格快捷密码本 & 2FA** | AndroidKeyStore `AES-256-GCM` 按环境隔离加密存储账号、密码与 **RFC 6238 动态 6 位/8 位 TOTP**；在浏览器内打开时，**当前匹配网站卡片置顶于首屏最上方**，大号等宽动态码配合 60fps 描边倒计时条与 **「一键填入账密」**（严守同源 HTTPS + Rust `vaultOriginMatches` 双校验），全程强制启用 `FLAG_SECURE` 防截屏防窥与生物识别应用锁联动。 |
| **Rust Core 2.0、`.pcenv` 搬家与 94%+ 增量更新** | 23 项原生 Rust JNI 接口加速加密归档、订阅预解析、追踪拦截与 TOTP 校验；支持 `.pcenv` v2（跨端 iPad 兼容）与 v1（全量 Android 备份，含 Cookie/密码本）加密迁移；应用内更新采用分片并发、断点续传与 **94%+ 本机未变更内核库复用**（通常小版本升级仅需下载数 MB 并通过全量 SHA-256 与原签名证书核验）。 |

## 指纹与外部实战检测边界（如实说明）

- **真实外部检测站实战体检（Android 15 Release 真包）**：
  - **CreepJS**：桌面 Windows 11 画像实测 `SharedWorkerGlobalScope` 与主线程完全对齐（`Google Chrome 158`、`Win32`、`cores/ram`、时区一致，彻底消除 `ServiceWorker` 原生 Android/Cefrium 泄露），`plugins (5)` / `mimeTypes (2)`、`touch: false`、`screen === CSS @media screen query` 全部对齐，`Canvas 2d` 无纯色 `rgba noise` 报警，`like headless` 降至 `13%`。
  - **BrowserScan**：综合真实度 **`90%`**，`Bot Detection: No`、`Proxy: No`，IP 时区/JS 时区/语言/Accept-Language/屏幕分辨率/5 个内置 PDF 插件/Unmasked GPU 全部绿灯一致（两项 `-5%` 如实说明：其一为 BrowserScan 特性库收录版本滞后于真实 Chromium 158；其二为主动开启 Canvas 微扰时的像素噪声检测，可在单环境按需开关）。
  - **BrowserLeaks WebGL**：准确回报目标桌面画像的 `Unmasked Vendor / Renderer` 与 `WebGL 2`。
- **已覆盖路径**：主文档、空白/同源 `iframe`、新建同源/Blob `Worker` 与 `SharedWorker`、原生 CDP 时区/语言/硬件并发/内存/UA-CH/屏幕分辨率/Geolocation、桌面插件与指针媒体查询、Canvas/OffscreenCanvas/WebGL/WebGPU/Audio/ClientRects 与 WebRTC 策略。
- **原生边界与合规声明**：TLS / HTTP2 直接复用内置原生 Chromium 158 协议栈；系统字体集合枚举与 `AudioWorklet` 仍以原生内核边界为准。保护与自检仅覆盖已列路径，不保证代理线路不被目标站识别或账号绝对安全；诊断导出（`设置 → 高级与关于 → 导出诊断报告`）会自动脱敏代理凭据、Cookie、Token 与公网 IP。

## 仓库目录结构

```text
.
├── app/                   # Android 源码（Java 核心 + Kotlin Compose 液态玻璃界面）、Rust JNI 绑定与指纹脚本
├── plugins/               # 官方轻量化按需 .pcplugin 模块包与 SHA-256 组件市场目录 (catalog.json)
├── docs/                  # 架构文档、实机截图 (screenshots/)、构建指南与正式发布说明 (RELEASE-v*.md)
├── fastlane/              # F-Droid / 应用商店双语简介与展示截图元数据
├── tests/                 # 纯 JVM 主机回归测试与 Rust Live JNI 验证套件
├── tools/                 # 一键核心冒烟 (run-core-smoke.ps1)、SF 图标校验与正式版发布流水线 (publish-chromium-release.ps1)
├── third-party/           # 第三方组件许可与声明
└── .github/               # GitHub Actions CI 工作流与 Issue 模板
```

## 构建、验证与发布

### 1. 运行全套离线核心门禁（无需 Android 模拟器）

本地或 CI 可直接执行 [host-regression.yml](.github/workflows/host-regression.yml) 中的回归测试，或运行全链路核心冒烟脚本（纯 JVM 回归 + 23/23 Live Rust JNI + Debug/Release R8 构建 + Lint Release `0/0` + 16KB ELF 页对齐 + 28-Activity 契约 + SF Symbols 9,583 全量校验 + 发布 DryRun）：

```powershell
# 全量回归 + Debug/Release (R8) 构建 + Lint + 16KB 对齐 + 发布契约 DryRun
powershell -ExecutionPolicy Bypass -File tools/run-core-smoke.ps1

# 校验 Compose SF Symbols 与全量 9,583 图标资产零缺失
python tools/verify-glasmio-icons.py
```

### 2. 参数化正式发布

发布脚本 [publish-chromium-release.ps1](tools/publish-chromium-release.ps1) 会自动执行 16KB 页对齐、原正式版证书签名与指纹核对、GitHub Release 创建与公网匿名回下载校验，并原子更新 `app-updates/latest.json` 与本 README 顶部卡片：

```powershell
# 演练检查（不签名、不改动 GitHub）
powershell -ExecutionPolicy Bypass -File tools/publish-chromium-release.ps1 -DryRun

# 正式推送分支并签名发布（密码仅在终端进程内存中读取，结束即销毁）
powershell -ExecutionPolicy Bypass -File tools/publish-chromium-release.ps1 -PushBranch -KeystorePath "path\to\keystore.jks"
```

更多环境搭建细节见 [DESIGN.md](DESIGN.md)、[docs/BUILD.md](docs/BUILD.md) 与 [docs/APP-UPDATES.md](docs/APP-UPDATES.md)。

## 近期正式版本演进（Chromium 158 主线）

| 版本 | VersionCode | 核心变化 | 发布说明 |
| --- | --- | --- | --- |
| **4.9.6** | 192 | 修复云同步冲突、待办重放、接力隔离、传输授权与代理 TLS，增加 SQLite 事务归还检查 | [RELEASE-v4.9.6.md](docs/RELEASE-v4.9.6.md) |
| **4.9.5** | 191 | 加强输入校验、云恢复和代理回收测试，减少首启与环境概览的主线程读取 | [RELEASE-v4.9.5.md](docs/RELEASE-v4.9.5.md) |
| **4.9.4** | 190 | 拆分工作台、下载与互联模块，固化原生接口与隐私检查，减少大帧分配并加快本地查询 | [RELEASE-v4.9.4.md](docs/RELEASE-v4.9.4.md) |
| **4.9.3** | 189 | 加快本地搜索与索引重建，减少插件和验证码重复计算，限制热标签及缩略图内存占用 | [RELEASE-v4.9.3.md](docs/RELEASE-v4.9.3.md) |
| **4.9.2** | 188 | 云快照校验发布、恢复断点续作、标签与 Cookie 一致性、插件原子更新、搜索错误提示 | [RELEASE-v4.9.2.md](docs/RELEASE-v4.9.2.md) |
| **4.9.1** | 187 | 改善弱网下的代理响应，断网暂停订阅，网络恢复自动重连，支持手动恢复后台保活，移除内核本机编译路径 | [RELEASE-v4.9.1.md](docs/RELEASE-v4.9.1.md) |
| **4.9.0** | 186 | 按名称或分组搜索电脑环境、代理体检与分组管控、连接诊断与重连、AI 账号用量与冷却管理 | [RELEASE-v4.9.0.md](docs/RELEASE-v4.9.0.md) |
| **4.8.0** | 185 | AI 额度与切号、实时事件、自动拉回、可选后台保活和加密同步、电脑互通多标签与同源填表 | [RELEASE-v4.8.0.md](docs/RELEASE-v4.8.0.md) |
| **4.7.0** | 184 | 电脑窗口遥控、Artemis 或 Moonlight 启动入口及 WebDAV、S3、R2 加密云快照 | [RELEASE-v4.7.0.md](docs/RELEASE-v4.7.0.md) |
| **4.6.0** | 183 | 电脑代下、断点快传、工作台同步及按环境定向收件箱 | [RELEASE-v4.6.0.md](docs/RELEASE-v4.6.0.md) |
| **4.5.0** | 182 | **LumaBrowse × PocketChat 双端互联 Phase 1**：集成 `iroh-android:2.0.0` QUIC/TLS 1.3/Ed25519 加密互联（扫码/链接配对、fail-closed `403`）、首页「本机环境｜电脑互通」双栏隔离（原生 8 槽位零改动 + 动态 `CefriumProfile` 独立 `SyncedBrowserActivity`）、`/lumapocket/proxy/1` 电脑同 IP 出口隧道与防撞号接力、跨端 2FA 账号库冲突副本合并，以及标准 `age` `.lpenv` 离线跨端包双向无损互导 | [RELEASE-v4.5.0.md](docs/RELEASE-v4.5.0.md) |
| **4.4.1** | 181 | 紧急热修全应用底部弹窗软键盘「双重 IME 挤压」与底部空区异常（覆盖视频/网盘插件、新建与外观定制、空间重命名、问题反馈与环境备注等全部弹窗）；统一接入输入框聚焦 `BringIntoView` 自动滚入视野并收口视频解析 `MediaMuxer` 提示卡片排版 | [RELEASE-v4.4.1.md](docs/RELEASE-v4.4.1.md) |
| **4.4.0** | 180 | 全新 Bento 桌面小组件式自由模块化「工作台 \| 组件市场」（与浏览器完全解耦、0 预装按需下载、支持 `1×1/2×1/2×2` 变形与自定义外观）；首批上线 6 款 `< 4 KB` SHA-256 校验 `.pcplugin` 模块（网盘解析下载、原生 `MediaMuxer` 视频与图文下载、桌面便签与待办、专注计时器、剪贴板雷达、自定义分区标题）及自定义工具/灵感卡片 | [RELEASE-v4.4.0.md](docs/RELEASE-v4.4.0.md) |
| **4.3.4** | 179 | 下载中心 120Hz 按行虚拟化流畅度重构、Apple Files 风格折角纸张格式图标、无描边 `[安装 / 打开]` 与 `[···]` 悬浮菜单及下拉自动收起顶栏胶囊；「问题与建议」底部固定提交栏、软键盘聚焦滚动定位与 GitHub Issues 自动标签；「关于与使用帮助」新增开源仓库直达入口并修复本地引擎截断 | [RELEASE-v4.3.4.md](docs/RELEASE-v4.3.4.md) |
| **4.3.3** | 178 | 下载管理页彻底重构（顶栏按需搜索、单行边缘滚动筛选、`今天/本周/更早` 分组、彩色类型图标与点击直开）；1Password 风格快捷密码本与实时 6 位 2FA 卡片（当前站点置顶一键填入、描边倒计时与 `FLAG_SECURE`）；浅色主色与全三主题 WCAG AA/1.4.11 边界打磨 | [RELEASE-v4.3.3.md](docs/RELEASE-v4.3.3.md) |
| **4.3.2** | 177 | FlClash 风格独立环境线路卡片与绿/琥珀/红三级延迟胶囊；双列宫格/列表持久化节点选择器、星标收藏置顶与边缘滚动地区筛选；指纹配置 2×2 核心指标卡与 `预期/实测` 评分自检报告；环境概览三联状态条 | [RELEASE-v4.3.2.md](docs/RELEASE-v4.3.2.md) |
| **4.3.1** | 176 | 夸克风浏览器核心重构：基于原生 `GestureListenerManager` 下滑真收起顶栏至 `0px`、`46dp` 无框轻盈底栏、智能剪贴板地址浮层、8 宫格默认且 21 项零限制可自定义工具面板、宫格/列表横滑秒关多标签墙 | [RELEASE-v4.3.1.md](docs/RELEASE-v4.3.1.md) |
| **4.3.0** | 175 | 全局 `PocketType` 字阶统一与紧凑密度重构；设置页 9 项三层主控台瘦身；首页「简洁 / 详细」双视图与可折叠高频管理；自定义启动页落点与「降低透明度」`1dp` 实色模式打磨 | [RELEASE-v4.3.0.md](docs/RELEASE-v4.3.0.md) |
| **4.2.0 – 4.2.4** | 170 – 174 | 冷启动 `-18.5%` 与切页热路径提速、滚动零重组与静置零轮询、大订阅节点选择器稳定化、全站中英双语（`en-US`）补齐与「降低透明度」全站核验 | [RELEASE-v4.2.4.md](docs/RELEASE-v4.2.4.md) |
| **4.1.0 – 4.1.1** | 168 – 169 | 五工作区共享单容器无感切换、底栏液态玻璃水银相融与任务/更新角标、三档玻璃扩散度滑块与「降低透明度」开关、全应用暖砂弹层与状态胶囊统一 | [RELEASE-v4.1.1.md](docs/RELEASE-v4.1.1.md) |
| **4.0.0 – 4.0.2** | 165 – 167 | Android 12+（API 31+）Jetpack Compose + Glasmio 原生液态玻璃架构全量重构，整合五主入口悬浮底栏与右侧「扩展」预留入口、宽屏平板自适应侧栏 | [RELEASE-v4.0.0.md](docs/RELEASE-v4.0.0.md) |
| **3.0.0** | 164 | 环境工作台焕新、本地 Rust FTS5 全局记忆与命令搜索（`Ctrl+K`）与高对比度语义视觉升级 | [RELEASE-v3.0.0.md](docs/RELEASE-v3.0.0.md) |
| **2.5.0** | 163 | 引入共享 Rust Core 2.0（JNI 原生加速）、浅色/曜石/暖砂三主题热切换、平板横屏双栏工作台与跨端 `.pcenv` v2（兼容 iPad） | [RELEASE-v2.5.0.md](docs/RELEASE-v2.5.0.md) |
| **2.2.0 – 2.4.20** | 125 – 162 | 独立 Chromium 158 引擎落地、94%+ 智能复用增量更新、单环境密码本/2FA、`.pcenv` 搬家、DNS 防泄漏/DoH、Cookie 迁移、生物识别锁、Google 登录修复与订阅兼容增强 | [全部 Releases](https://github.com/Ararataki-number-one/yuanying-chat/releases) |

> 历史 GeckoView `1.5.x – 2.1.20` 源码已完整保留于对应 `v*` 标签及归档标签 `archive-main-1.5.23`。

## Obtainium 一键追踪更新与安全许可

- **Obtainium 追踪更新**：支持使用 [Obtainium](https://github.com/ImranR98/Obtainium) 一键订阅本仓库正式版更新，可直接导入预置配置 [docs/obtainium-config.json](docs/obtainium-config.json)（已预配 `PocketChat-.*-chromium-arm64\.apk$` 过滤规则）；已安装用户更推荐直接使用应用内「检查更新」，享受 `94%+` 内核复用增量升级。
- **开源许可协议**：本项目采用 **GNU General Public License v3.0（GPL-3.0）** 开源发布，完整协议见 [LICENSE](LICENSE)。
- **签名与安全**：签名密钥、账号会话、个人代理凭据与个人预设均不存储在仓库中；自行构建的发布包默认未签名，使用不同密钥签名无法直接覆盖官方原签名安装包。安全问题反馈与披露方式见 [SECURITY.md](SECURITY.md)。
- **第三方组件**：保留各自许可与署名，见 [third-party/README.md](third-party/README.md)。
