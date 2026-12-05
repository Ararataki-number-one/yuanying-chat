# 元婴期院士 · Yuanying Chat

## 最新正式版 2.4.4（145）

全面深度加固 Chromium 158 浏览器稳定性与抗压能力：延迟 document-start 重型 GPU/Worker 探针并启用原生库预取与合成器刷新，新增渲染无响应一键重建、OOM 防死循环与 48ms 视口防抖；重构请求拦截热路径与 400ms 无锁异步证据缓存，支持网络瞬断保活当前页与草稿及指数退避自动重连；新增 12 秒后台延迟休眠回收内存与弹窗 BadToken 防崩守卫；根治 Google Gemini（Zone.js）自测误报与 OAuth referrer 边界问题，通过 280 项纯 JVM 回归测试与 Android 15 硬件 GPU 实机压测。

沿用原正式版签名，可直接覆盖安装，原有环境、网页登录会话、网络配置、网页缩放与下载记录均会保留。

- [下载 2.4.4 正式安装包（Android ARM64）](https://github.com/Ararataki-number-one/yuanying-chat/releases/download/v2.4.4-chromium/PocketChat-2.4.4-chromium-arm64.apk)
- [正式发布说明与校验信息](https://github.com/Ararataki-number-one/yuanying-chat/releases/tag/v2.4.4-chromium)
- [2.4.4 对应源码](https://github.com/Ararataki-number-one/yuanying-chat/tree/v2.4.4-chromium)
- [应用内更新清单](https://raw.githubusercontent.com/Ararataki-number-one/yuanying-chat/app-updates/latest.json)

安装包沿用原正式版签名。开发和构建请使用上方的源码标签。

---

**简体中文** | [English](README_EN.md)

[![Latest Release](https://img.shields.io/github/v/release/Ararataki-number-one/yuanying-chat?label=%E6%9C%80%E6%96%B0%E6%AD%A3%E5%BC%8F%E7%89%88&color=0067d8)](https://github.com/Ararataki-number-one/yuanying-chat/releases/latest)
[![Host Regression CI](https://github.com/Ararataki-number-one/yuanying-chat/actions/workflows/host-regression.yml/badge.svg?branch=main)](https://github.com/Ararataki-number-one/yuanying-chat/actions/workflows/host-regression.yml)
[![License: GPL-3.0](https://img.shields.io/badge/License-GPL--3.0-15804e)](LICENSE)
![Android](https://img.shields.io/badge/Android-8.0%2B%20(API%2026%2B)-34d38b)
![Engine](https://img.shields.io/badge/Engine-Chromium%20158%20(Cefrium%200.22.0)-111827)

**元婴期院士（PocketChat / Yuanying Chat）** 是一款面向多账号隔离与隐私浏览场景的 Android 独立环境浏览器。应用自 `2.2.0` 起直接内置 **Chromium 158（Cefrium 0.22.0）** 渲染内核（不依赖手机系统 WebView），为每个环境提供独立的 `CefriumProfile` 数据目录、独立 Mihomo 网络路由、单环境 Cookie 导入/导出、原生生物识别应用锁与 16 项可现场验证的反指纹能力。

## 实机界面展示

> 以下截图均来自 Android 15 真实 Release 包运行画面（无个人 IP 或账号隐私信息）。

<table>
  <tr>
    <td align="center" width="20%">
      <img src="docs/screenshots/01-onboarding.png" alt="15 秒首次启动引导" width="180" /><br />
      <sub><b>15 秒开箱引导</b><br />一键直连体验或导入订阅</sub>
    </td>
    <td align="center" width="20%">
      <img src="docs/screenshots/02-fingerprint-report.png" alt="17 项实时指纹自检" width="180" /><br />
      <sub><b>17 项实时指纹自检</b><br />WebRTC ICE + 定位对齐</sub>
    </td>
    <td align="center" width="20%">
      <img src="docs/screenshots/03-cookie-manager.png" alt="单环境 Cookie 导入导出" width="180" /><br />
      <sub><b>单环境 Cookie 迁移</b><br />JSON / Netscape 双向直写</sub>
    </td>
    <td align="center" width="20%">
      <img src="docs/screenshots/04-app-lock.png" alt="原生应用锁与隐私防窥" width="180" /><br />
      <sub><b>应用锁与防截屏防窥</b><br />BiometricPrompt + FLAG_SECURE</sub>
    </td>
    <td align="center" width="20%">
      <img src="docs/screenshots/05-dns-leak-doh.png" alt="实时 DNS 防泄漏与自定义 DoH" width="180" /><br />
      <sub><b>DNS 防泄漏与 DoH</b><br />实时探针 + 强制代理远端 DNS</sub>
    </td>
  </tr>
</table>

## 核心特性

| 维度 | 能力概览 |
| --- | --- |
| **独立内核与多环境隔离** | 内置 Chromium 158，默认 `1080px` 原生电脑版视口（支持手机版切换）；最多 8 个独立环境，各自隔离 Cookie、存储、历史、收藏、缩放、语言与加密网络配置；首次安装提供 **15 秒开箱引导**；支持 **一键克隆环境** 与 **Android 手机桌面独立快捷方式**。 |
| **单环境密码本与内置 2FA（TOTP）** | 每个环境独立由 AndroidKeyStore `AES-256-GCM` 加密保存专属网站账号、密码与 **RFC 6238 动态 6 位/8 位 TOTP 验证码**（兼容 `otpauth://totp/...` 与 Base32 密钥），支持在浏览器菜单 **一键安全填入当前网页（兼容 React/Vue）**、复制实时动态码并联动生物识别解锁，杜绝多账号跨环境错填。 |
| **`.pcenv` 全量搬家与 Cookie 迁移** | 支持以 **`PBKDF2 (210,000) + AES-256-GCM + GZIP`** 勾选导出整套环境迁移包（`.pcenv`，涵盖精细指纹、代理/DoH、Cookie、书签、追踪白名单与可选密码本/2FA），换机恢复自动创建隔离槽位并安全还原 Cookie；同时保留独立 `CefriumProfile` 原生 **Cookie JSON / Netscape 双向导入导出**。 |
| **原生应用锁与防截屏防窥** | 调用 Android 原生 `BiometricPrompt`（指纹/面容）与设备锁屏凭据，不采集或存储任何生物信息；支持 **切后台立即锁定 / 30 秒 / 5 分钟** 三档宽限策略；支持全局 `FLAG_SECURE` **防截屏与多任务预览隐私防窥**。 |
| **单环境防泄漏路由与 DNS 防护** | 内置独立进程 Mihomo 网络服务，按环境绑定订阅入口、HTTP/HTTPS/SOCKS5 代理或系统直连/VPN（fail-closed）；内置 **出口 DNS 泄露实时检测**、**强制代理远端解析 DNS（`#FixedExit`）** 与 **按环境自定义加密 DoH**（自动国际 DoH / Cloudflare / Google / Quad9 / 自定义 HTTPS DoH）。 |
| **多平台指纹画像与 17 项实时自检** | 内置 **Windows 11 / macOS 14 / Linux / Android** 成套机型画像；原生 CDP 接管 UA、三品牌 UA-CH、时区、多语言优先级（`Accept-Language`/`Intl`）、**出口城市自动联动 / 自定义固定 Geolocation 经纬度**、桌面屏幕物理尺寸与 CPU 核数；覆盖桌面 5 个内置 PDF `PluginArray` 与去触摸、`pointer`/`hover` 媒体查询、WebGL/WebGPU 对齐、Canvas/`TextMetrics`、Audio/`AnalyserNode`、Element/Range `ClientRects`、空白 `iframe` 防逃逸、同源/Blob `Worker` 补注、受控 `ServiceWorker` 隔离、**实时 WebRTC STUN/ICE 泄露探针** 与非构造式 ES6 `toString` 隐身。内置 **17 项所见即所得实时检测报告**。 |
| **流畅浏览与旗舰交互** | 支持 **整条底栏左右滑动秒切标签（配悬浮玻璃 HUD）**、地址栏上滑 2 列缩略图窗口网格、长按粘贴直达、原生顶部下拉刷新、横屏 / 平板折叠屏自适应与视频全屏自动横屏、后台标签 LRU 自动休眠与 `onTrimMemory` 内存自适应释放、同源导航 CDP 去重及异步防抖缩略图下采样。 |
| **可选轻量广告与追踪拦截** | 默认关闭且按环境独立配置，纯本地 `O(1)` 域名哈希过滤（内置 107 个常见第三方广告/埋点/录屏域名，零正则开销），绝不拦截主页面与第一方资源，支持当页拦截计数与当前站点一键放行白名单。 |
| **94%+ 智能复用应用内更新** | 每天自动检查或手动更新，支持分片并发与断点续传；升级时自动复用本机已安装 APK 中未变更的大体积内核库（`>120 MB`，复用率 `>94%`），小版本升级通常仅需下载约 `7 MB` 并完成整包 SHA-256 与签名校验。 |

## 指纹与外部实战检测边界（如实说明）

- **真实外部检测站实战体检（Android 15 Release 真包）**：
  - **CreepJS**：桌面 Windows 11 画像实测 `SharedWorkerGlobalScope` 与主线程完全对齐（`Google Chrome 158`、`Win32`、`cores/ram`、时区一致，彻底消除 `ServiceWorker` 原生 Android/Cefrium 泄露），`plugins (5)` / `mimeTypes (2)`、`touch: false`、`screen === CSS @media screen query` 全部对齐，`Canvas 2d` 无纯色 `rgba noise` 报警，`like headless` 从 `31%` 降至 `13%`。
  - **BrowserScan**：综合真实度 **`90%`**，`Bot Detection: No`、`Proxy: No`，IP 时区/JS 时区/语言/Accept-Language/屏幕分辨率/5 个内置 PDF 插件/Unmasked GPU 全部绿灯一致（两项 `-5%` 如实说明：其一为 BrowserScan 浏览器特性库目前最高收录至 Chrome 157 而本内核为真实 Chromium 158；其二为主动开启 Canvas 像素微扰时的噪声检测，可在单环境指纹设置按需关闭）。
  - **BrowserLeaks WebGL**：正确回报目标桌面画像的 `Unmasked Vendor / Renderer` 与 `WebGL 2`。
- **已覆盖路径**：主文档、空白/同源 `iframe`、新建同源/Blob `Worker` 与 `SharedWorker`、原生 CDP 时区/语言/硬件并发/UA-CH/屏幕分辨率、桌面插件与指针媒体查询、Canvas/OffscreenCanvas/WebGL/WebGPU/Audio/ClientRects 与 WebRTC 策略；桌面/定制画像下隔离未受控 `ServiceWorker` 注册以防原生环境泄露。
- **原生边界**：TLS / HTTP2 直接复用内置原生 Chromium 158 协议栈；系统字体集合枚举与 `AudioWorklet` 仍以原生内核边界为准。
- **合规声明**：保护与自检仅覆盖上述已列路径，不能保证代理线路不被目标站识别或账号绝对安全。诊断导出（`设置 → 导出诊断报告`）会自动对代理凭据、Cookie、Token 与公网 IP 脱敏。

## 仓库目录结构

```text
.
├── app/                   # Android 应用源码、资源、Chromium 指纹注入脚本与 Mihomo 校验清单
├── docs/                  # 架构文档、实机截图 (screenshots/)、构建指南与正式发布说明 (RELEASE-v*.md)
├── tests/                 # 纯 JVM 主机回归测试（259 项检查，无需 Android 模拟器即可秒级运行）
├── tools/                 # 一键核心冒烟脚本 (run-core-smoke.ps1) 与正式版发布流水线 (publish-chromium-release.ps1)
├── third-party/           # 第三方组件许可与声明
└── .github/               # GitHub Actions CI 工作流与 Issue 模板
```

## 构建、验证与发布

### 1. 运行纯 JVM 核心回归（无需 Android SDK）

本地或 CI 可直接执行 [host-regression.yml](.github/workflows/host-regression.yml) 中的纯 JVM 回归测试（`AppUpdate 67 + PocketCoreFeaturesTest 192 = 259 项检查`），或使用一键冒烟脚本：

```powershell
# 全量回归 + Debug/Release (R8) 构建 + Lint + 发布契约 DryRun
powershell -ExecutionPolicy Bypass -File tools/run-core-smoke.ps1
```

### 2. 参数化正式发布

发布脚本 [publish-chromium-release.ps1](tools/publish-chromium-release.ps1) 会自动执行 16KB 页对齐、原正式版证书签名与指纹核对、GitHub Release 创建与公网匿名回下载校验，并原子更新 `app-updates/latest.json` 与本 README 顶部卡片：

```powershell
# 演练检查（不签名、不改动 GitHub）
powershell -ExecutionPolicy Bypass -File tools/publish-chromium-release.ps1 -DryRun

# 正式推送分支并签名发布（密码仅在终端进程内存中读取，结束即销毁）
powershell -ExecutionPolicy Bypass -File tools/publish-chromium-release.ps1 -PushBranch -KeystorePath "path\to\keystore.jks"
```

更多环境搭建细节见 [docs/BUILD.md](docs/BUILD.md) 与 [docs/APP-UPDATES.md](docs/APP-UPDATES.md)。

## 近期正式版本演进（Chromium 158 主线）

| 版本 | VersionCode | 核心变化 | 发布说明 |
| --- | --- | --- | --- |
| **2.4.2** | 143 | 修复 Google 登录“此浏览器或应用可能不安全”拦截；原生支持反重力/ChatGPT/Claude/Gemini 与自定义多 AI 主页；重绘自适应启动图标、四大 AI 专属图标与全套 40+ 双色调矢量图标；全链路 60fps 弹簧微动效与二级面板原位交互精雕 | [RELEASE-v2.4.2.md](docs/RELEASE-v2.4.2.md) |
| **2.4.1** | 142 | 全应用工业精密表盘（Industrial Horology）视觉与微动效统一、浏览器环境徽章/动态 HTTPS 锁/圆形玻璃标签计数、四工作区顶部滚动渐隐与 0px 基线对齐、语义矢量图标 + WCAG AA 对比度升级、Edge-to-Edge 沉浸与反馈页底栏修复 | [RELEASE-v2.4.1.md](docs/RELEASE-v2.4.1.md) |
| **2.4.0** | 141 | 单环境加密密码本与内置 RFC 6238 2FA 一键填入、`.pcenv` 加密全量搬家、克隆增强与桌面快捷方式、实时 WebRTC ICE 探针 + Geolocation 坐标同步（17 项自检）、双 CI 全绿与 Fastlane 元数据 | [RELEASE-v2.4.0.md](docs/RELEASE-v2.4.0.md) |
| **2.3.1** | 140 | 单环境实时 DNS 防泄漏检测、自定义加密 DoH 与强制代理远端 DNS（`#FixedExit`）、GPL-3.0 协议、英文 README 与 Obtainium 配置、Android 15 七维度压测 0 崩溃 | [RELEASE-v2.3.1.md](docs/RELEASE-v2.3.1.md) |
| **2.3.0** | 139 | 15 秒首次启动一键直连引导、单环境 Cookie JSON/Netscape 原生双向迁移、生物识别应用锁与 `FLAG_SECURE` 防截屏、CreepJS/BrowserScan 外部实战加固、Android 15 版本号修复 | [RELEASE-v2.3.0.md](docs/RELEASE-v2.3.0.md) |
| **2.2.13** | 138 | Worker 线程指纹补注 + 16 项实时自检、底栏全局滑动切签 HUD、原生下拉刷新、横屏/视频全屏/宽屏自适应 | [RELEASE-v2.2.13.md](docs/RELEASE-v2.2.13.md) |
| **2.2.12** | 137 | Windows 11 & macOS 14 多平台桌面画像、空白 `iframe` 防逃逸 + 15 项自检、同源视口 CDP 去重、可选单环境广告/追踪拦截 | [RELEASE-v2.2.12.md](docs/RELEASE-v2.2.12.md) |
| **2.2.11** | 136 | 缩略图异步下采样、顶栏 5 秒低唤醒轮询、`onTrimMemory` 自适应保护、WebGPU/屏幕指针/外设隐身 + 14 项自检 | [RELEASE-v2.2.11.md](docs/RELEASE-v2.2.11.md) |
| **2.2.10** | 135 | 左上角环境胶囊点按回主页/长按快切、一键批量测速切最快入口 | [RELEASE-v2.2.10.md](docs/RELEASE-v2.2.10.md) |
| **2.2.9** | 134 | 网页语言快捷设置与多语言优先级自定义、后台标签 LRU 自动休眠与快速恢复 | [RELEASE-v2.2.9.md](docs/RELEASE-v2.2.9.md) |
| **2.2.0 – 2.2.8** | 125 – 133 | 内置独立 Chromium 158 引擎、94%+ 智能复用增量更新、11 项实时指纹自检与多标签预览网格 | [全部 Releases](https://github.com/Ararataki-number-one/yuanying-chat/releases) |

> 历史 GeckoView `1.5.x – 2.1.20` 源码已完整保留于对应 `v*` 标签及归档标签 `archive-main-1.5.23`。

## Obtainium 一键追踪更新与安全许可

- **Obtainium 追踪更新**：支持使用 [Obtainium](https://github.com/ImranR98/Obtainium) 一键订阅本仓库正式版更新，可直接导入预置配置 [docs/obtainium-config.json](docs/obtainium-config.json)（已预配 `PocketChat-.*-chromium-arm64\.apk$` 过滤规则）；已安装用户更推荐直接使用应用内「检查更新」，享受 `94%+` 内核复用增量升级（通常仅需下载约 `7.4 MB`）。
- **开源许可协议**：本项目采用 **GNU General Public License v3.0（GPL-3.0）** 开源发布，完整协议见 [LICENSE](LICENSE)。
- **签名与安全**：签名密钥、账号会话、个人代理凭据与个人预设均不存储在仓库中；自行构建的发布包默认未签名，使用不同密钥签名无法直接覆盖官方原签名安装包。安全问题反馈与披露方式见 [SECURITY.md](SECURITY.md)。
- **第三方组件**：保留各自许可与署名，见 [third-party/README.md](third-party/README.md)。
