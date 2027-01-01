# PocketChat / 元婴期院士 v5.0.2-chromium (versionCode 198) — 离屏老 View 清理、指纹 3.5 模块化升级与千行核心拆解

## 核心升级

- **彻底剥离浏览器离屏老 Android View 树与冗余分配**：
  - 清除 `BrowserChromeCoordinator` / `ChromiumNetworkUi` / `BrowserToolbarUi` 中不再上屏的历史工具栏、网络状态与页内查找离屏控件，改为由 `BrowserChromeCompose` 直接承接状态更新，彻底消除每次 `updateChrome()` 与 `networkTick` 对不可见 View 反复构造 `SpannableString`、`Ui.Icon` 和文本的 GC 负担。
  - 完整保留 `v5.0.1` 的 5 层聊天记录上下滑动丝滑修复与 `BrowserActivity` 全部 8 个独立槽位。
- **指纹 3.5 源码模块化与硬件/媒体/字体深度对齐**：
  - 将 `chromium-fingerprint.js` 拆分为 14 个确定性源码模块（`tools/fingerprint-src/` + `tools/build-fingerprint-js.py --check` 逐字节校验，打包产物 `118,907 B`）。
  - 补齐桌面/移动档案 WebGL 扩展过滤（桌面模式剔除移动独有 ETC/ASTC/PVRTC 压缩纹理扩展）与硬件能力上限一致、`speechSynthesis.getVoices()` 与 `MediaDevices.enumerateDevices()` 档案对齐、以及 `CanvasRenderingContext2D.measureText` / `document.fonts` 稳定度量保护，通过 `ChromiumFingerprintRuntimeTest`（`167/167`）与跨 Realm 实测（`19/19`）。
- **三大千行控制器拆解、电脑互通浏览器休眠与 `pocket-core` 3.2× 读取提速**：
  - `SyncedBrowserActivity.java`（`1,313 → 681` 行，并补齐 `onTrimMemory()` 闲置后台标签休眠、渲染器回收与回调清理）、`LumaLinkProtocol.java`（`1,030 → 646` 行，`Wave4ContractTest 373/373` 零漂移）、`LumaLinkNode.kt`（`1,235 → 651` 行）。
  - 同步合入 `pocket-core` Wave 4（指纹 3.5 对齐、SQLite 盘上千次读取 `p50` 提速至 `72.3 µs`、广告拦截零堆分配单测锁定、`136/136` 单测 + `191/191` 导出 / `31/31` UniFFI / `23/23` JNI + 4×16KiB ELF 全绿）。

## 兼容与门禁

- 沿用原正式版签名证书（`f0afa2ef...`）与 16 KiB ELF 页对齐，支持直接覆盖升级，保留全部 8 个本机浏览器槽位、网页会话、代理线路、书签下载与独立晚点名配置；零 UI 视觉变动、零 `wave3.json` 受保护文件修改（28/28 哈希锁定）、Release Lint `0/0`、三编码私有路径 `0` 命中。
