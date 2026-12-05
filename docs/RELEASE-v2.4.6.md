## 更新说明

- **修复 Google 登录跳转崩溃（`accounts.google.com`）**：
  - 修复从反重力（`antigravity.google.com`）等站点点击 `Sign in` 跳转 `accounts.google.com` 或登录后返回时，在 Chromium `NavigationThrottle` 回调内同步切换 UA / UA-CH 身份引发 `libcef.so` 原生 `SIGTRAP` 崩溃的问题。
  - 新增 `GoogleAuthCompatPolicy.planBeforeNavigateTransition(...)` 与主线程延后切换调度机制，将跨 Google Auth 边界的身份切换与 `GET` 重定向全部移出导航节流回调栈，并补充纯 JVM 回归单测。
- **修复网页焦点同步与电脑版首屏视口错配**：
  - 移除 `BrowserActivity` 根容器抢占触摸焦点的逻辑，改由递归查找 `CefriumSurfaceContainer` 下的 `ContentView` 直接承接 Android 焦点，并在文档提交、标签切换与弹层关闭后自动同步焦点；同时消除启动占位页左上角环境胶囊出现灰框的问题。
  - 修复手机版切换电脑版或新建桌面标签页时提前锁定 `lastDesktopOrigin` 与未确认 CDP `Emulation.setDeviceMetricsOverride` 返回状态导致首屏停留在手机宽度的缺陷，在首个真实文档提交时强制下发并确认 `1280px` 桌面视口，失败自动重置重试。
- **质量验证**：
  - 通过 **293 项纯 JVM 回归测试**、Release R8、Lint 0 错误校验、16KB 页对齐及 Android 15 硬件 GPU 实机全链路验证（手机版 / 电脑版下 `antigravity.google.com` ↔ `accounts.google.com` 往返、焦点自动同步与电脑版首屏切换均零崩溃）。

## 从 2.4.5 / 2.4.4 / 2.4.3 升级

ARM64 正式安装包沿用原正式版签名，可直接覆盖安装。原有环境、登录会话、Cookie、密码本与 2FA、自定义 AI 主页、网络配置、DoH 策略、指纹设置、拦截白名单、网页缩放、网页语言与下载记录均会保留。若你当前已安装 2.4.5 / 2.4.4，推荐直接在应用内「检查更新」，客户端智能复用下载可自动复用本机未变更内核库（复用率 >92%），实际仅需下载增量即可完成整包拼装与 SHA-256 校验。
