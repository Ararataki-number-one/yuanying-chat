# PocketChat / 元婴期院士 v5.0.1-chromium (versionCode 197) — 聊天滑动流畅度根治、指纹脚本减重与底层可维护性升级

## 核心升级

- **彻底根治内置浏览器聊天记录上下滑动卡顿**：
  - **消除滑动中途 `SurfaceView` 反复改尺寸与内滚容器回弹**：在 `BrowserSurfaceBinder.java` 中将 `GestureStateListener` 由 `RootScrollOffsetUpdateFrequency.ALL_UPDATES`（60–120Hz 逐帧跨进程 IPC）切换为 `ON_SCROLL_END`，并仅在根文档真实滚离顶部后再回顶时自动展开顶栏，彻底消除 ChatGPT / Claude / Gemini 内部聊天滚动容器因根节点 `scrollOffsetY == 0` 触发的“每次滑完顶栏回弹重排”循环。
  - **手势与惯性滚动零打断**：在 `BrowserChromeCompose.kt` 中将顶栏显隐阈值收紧至明确滑动距离并延后至松手与惯性停稳后一次性生效，彻底杜绝手指拖动或惯性滑行中途 `CefriumBrowser` 尺寸跳变；同时在 `BrowserViewportController.java` 中跳过宽度未变的非键盘微调，不再因顶栏显隐重复触发桌面模式 `setZoomLevel` 与 `nudgeSurfaceComposite()`。
  - **滑动期免打扰渲染管线**：移除 `chromium-fingerprint.js` 挂在 `window` 捕获阶段的 `pointerdown` / `touchstart` / `click` 逐次触摸 DOM 遍历监听（保留 `visualViewport.resize` / `pageshow` 与全部观测键）；在用户交互与滚动冷却期内推迟 `BrowserSurfaceBinder` 的自动 GPU 缩略图回读，并为 `BrowserChromeCompose.network()` 补齐无变化跳过。
- **指纹脚本大幅减重与编译提速**：合并 `chromium-fingerprint.js` 中主窗口、`iframe` 与 `Worker` 的重复安装逻辑，体积由 **138,420 B 降至约 114 KB（约 -17%）**，V8 主机编译中位耗时下降约 20%，代码缓存体积减少 37%，Canvas / WebGL / DOMRect 热路径消除多余分配。
- **核心控制器瘦身与 `pocket-core` 底层加速**：
  - 拆分 `BrowserFingerprintController.java`（947 → 628 行）与 `NativeNetwork.java`（1,279 → 848 行）至职责清晰的子辅助类，预编译热路径正则、消除重复 JSON 解析并清理延迟回调与后台引用。
  - 同步合入 `pocket-core` Rust 引擎 Wave 3 优化（模块化拆分、`adblock` 热路径零堆分配、`memory_store` 缓存语句与磁盘查询加速），100% 锁定 `191/191` 动态导出符号、`31/31` UniFFI 校验和与 `23/23` Direct JNI 签名。

## 兼容与门禁

- 沿用原正式版签名证书（`f0afa2ef...`）与 16 KiB ELF 页对齐，支持直接覆盖升级，保留全部 8 个本机浏览器槽位、网页会话、代理线路、书签下载与独立晚点名配置；零 UI 视觉变动、零 `wave3.json` 受保护文件修改、Release Lint `0/0`、三编码私有路径 `0` 命中。
