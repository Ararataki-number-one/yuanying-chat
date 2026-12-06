## 更新说明

- **彻底修复电脑版跨源 `<IFRAME>`（OOPIF）整页点击失效问题（如反重力 `antigravity.google.com`）**：
  - 根因定位：此前电脑版在窄屏手机上使用 DevTools `Emulation.setDeviceMetricsOverride(scale < 1)` 实现缩屏，触发 Chromium 158 `ScreenMetricsEmulator` 缩放矩阵与 Viz 异步命中路由（`kHitTestAsk` -> `InputTargetClient::FrameSinkIdAt`）不匹配；一旦跨源 OOPIF 上方存在任意悬浮元素（如反重力右上角固定 Google 头像栏）或圆角/裁剪容器，所有点击都会被错误退回主文档并打在外层 `<IFRAME>` 上导致整页点不动。
  - 架构修复：电脑版全面停用会破坏跨源 OOPIF 路由的 `Emulation.setDeviceMetricsOverride(scale < 1)`，改为清理残留仿真状态后通过 Chromium 原生 `CefriumBrowser.setZoomLevel(...)` 实现桌面宽屏缩放（由内核沿整棵 Frame 树与跨源 OOPIF 原生同步，`kHitTestAsk` 命中路由、`position: fixed` 与 `getBoundingClientRect` 均 100% 保持原貌）。
  - 同步修复跨站导航提交与手动调节网页缩放时保持电脑版缩放路径，以及 CDP `Emulation.setTouchEmulationEnabled` 在关闭态附带 `maxTouchPoints: 0` 触发 `-32602` 协议报错的问题。
- **质量验证**：
  - 通过 **298 项纯 JVM 回归测试**（含桌面缩放倍率与 `log1.2` 换算单测）、Release R8、Lint 0 错误校验、16KB 页对齐与 Android 15 + Chromium 158 实机模拟器 5 组跨源 OOPIF 复现验证（叠加悬浮头像的真实 `antigravity.static.usercontent.goog` / `httpbin.org` OOPIF、圆角/裁剪/旋转 OOPIF、`antigravity.google.com` ↔ `accounts.google.com` 往返及 ChatGPT 电脑版与 17 项反指纹自检全部一次命中通过）。

## 从 2.4.7 / 2.4.6 / 2.4.5 升级

ARM64 正式安装包沿用原正式版签名，可直接覆盖安装。原有环境、登录会话、Cookie、密码本与 2FA、自定义 AI 主页、网络配置、DoH 策略、指纹设置、拦截白名单、网页缩放、网页语言与下载记录均会保留。若你当前已安装 2.4.7 / 2.4.6，推荐直接在应用内「检查更新」，客户端智能复用下载可自动复用本机未变更内核库（复用率 >92%），实际仅需下载增量即可完成整包拼装与 SHA-256 校验。
