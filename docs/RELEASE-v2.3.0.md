## 更新说明

- **15 秒首次启动引导（开箱即用）**：
  - 首次安装启动即呈现极简引导页，展示独立 Chromium 158 内核、16 项实时自检与多环境隔离能力。
  - 提供「**立即体验 · 使用手机当前网络**」一键直连体验入口，无需提前准备代理订阅即可零门槛直接进入浏览器；同时保留「导入代理订阅 / 配置专属线路」与「稍后配置（保持严控断网）」入口。
- **单环境 Cookie 导入/导出（JSON / Netscape 双向迁移）**：
  - 入口位于「浏览器菜单 → 此环境的 Cookie 导入导出」，底层直连当前独立 `CefriumProfile` 原生 Cookie 引擎，完整支持 `HttpOnly`、`Secure`、`SameSite` 与跨域名会话。
  - 兼容 **Chrome Cookie-Editor / EditThisCookie / AdsPower JSON** 与 **Netscape `.txt`** 格式，支持按环境或按当前站点一键复制、系统分享导出、剪贴板粘贴实时解析回导以及单环境安全清空。
- **原生生物识别应用锁与防截屏防窥**：
  - 入口位于「设置 → 应用锁与隐私防窥」，调用 Android 系统原生 `BiometricPrompt`（指纹/面容）与设备锁屏凭据，不采集或存储任何生物特征信息。
  - 支持 **切后台立即锁定 / 离开 30 秒后锁定 / 离开 5 分钟后锁定** 三档策略与时钟回拨保护；支持全局 `FLAG_SECURE` 防截屏与多任务后台预览隐私模糊。
- **外部强风控检测站实战加固（CreepJS / BrowserScan / BrowserLeaks）**：
  - 桌面/定制画像下隔离未受控 `ServiceWorker` 注册，消除 `ServiceWorkerGlobalScope` 原生 Android / `Cefrium/1.0` 泄露，使 Worker 检测回落至与主线程 100% 对齐的线程管道。
  - 桌面模式补全真实 Chrome 5 个内置 PDF `PluginArray`、2 个 `MimeType`、`pdfViewerEnabled=true` 与三品牌 UA-CH（含 `Google Chrome`），并移除桌面不应存在的 `ontouchstart` 事件属性；`Emulation.setDeviceMetricsOverride` 动态同步当前设备画像的物理屏幕分辨率与合理 DPR，使 JS `screen` 与 CSS `@media` 屏幕查询 100% 一致。
  - 全部防指纹包装函数与 `Function.prototype.toString` 升级为**不可构造的 ES6 简洁方法**，移除 `TextMetrics`/`matchMedia` 的 `Proxy` 包装，对透明及纯色陷阱画布免微扰并补齐跨 `iframe` `toDataURL/toBlob` 一致性（CreepJS `like headless` 由 `31%` 降至 `13%`、`rgba noise` 清零，页内 16 项实时自检保持 `100/100`）。
- **Android 15 版本号缓存修复**：
  - 修复 Android 15 上引擎初始化覆写进程缓存 `PackageInfo.versionName` 导致版本号展示与应用内更新比对异常的问题。

## 从 2.2.13 / 2.2.12 升级

ARM64 正式安装包沿用原正式版签名，可直接覆盖安装。原有环境、登录会话、Cookie、网络配置、指纹设置、拦截白名单、网页缩放、网页语言与下载记录均会保留。若你当前已安装 2.2.13，推荐直接在应用内“检查更新”，客户端智能复用下载可自动复用本机约 120 MB 未变更内核库（复用率 >94%），实际仅需下载约 7 MB 即可完成全包拼装与校验。
