## 更新说明

- **彻底修复「网页窗口」看不到标签页预览图**：
  - 针对 Android 10–16 设备上 Chromium `SurfaceControl` 合成器导致 `SurfaceView` `PixelCopy` 返回空图的问题，重构为**三级缩略图捕获链路**：优先调用 Chromium 原生 DevTools **`Page.captureScreenshot`**（Viz `CopyOutputRequest`，无视 `SurfaceControl`、底部弹窗与 `FLAG_SECURE` 防截屏），自动回退至 `Activity Window PixelCopy`（精准裁切网页视口并合成子 `SurfaceControl`）与 `CefriumBrowser.captureBitmap`，并加入纯色空白帧自动过滤。
  - 新增**按环境隔离的轻量磁盘缩略图缓存**（存入独立 `profile.getCacheDir()/tab-thumbs/`，绑定 `environmentId + generation + URL`，关闭标签页自动清理，重置登录/删环境随缓存目录清空），冷恢复或后台标签页打开「网页窗口」即可立刻展示真实网页预览；同步增强 SPA/流式页面（ChatGPT、Antigravity、Claude、Gemini）在加载完成、进度 ≥85% 及 URL/标题变化时的自动缩略图刷新。
- **「网页窗口」支持原地连续关闭与批量删除标签页**：
  - 点击单个标签页右上角 `×` 改为**原地关闭并即时刷新网格与容量条**，不再关闭「网页窗口」弹窗，连续清理多个标签页无需反复重新点开。
  - 标签页 ≥2 个时新增顶部**「批量删除」**与**「关闭其他」**快捷操作（也支持长按任意标签卡片快速进入多选）：多选模式提供卡片勾选态、已选计数、`全选 / 取消全选` 与原子化批量关闭，一次性清理所选标签页并停留在窗口列表。
- **质量验证**：
  - 通过 **328 项纯 JVM 主机回归测试**（新增 `TabThumbnailPolicy` CDP 解析、采样缩放、空白帧过滤与环境隔离缓存键单测）、Release R8 构建、Android Lint 0 错误校验与 16KB 页对齐校验。

## 从 2.4.13 / 2.4.12 / 2.4.11 升级

ARM64 正式安装包沿用原正式版签名，可直接覆盖安装。原有环境、登录会话、Cookie、密码本与 2FA、自定义 AI 主页、网络配置、DoH 策略、指纹设置、拦截白名单、网页缩放、网页语言与下载记录均会保留。若你当前已安装 2.4.13 / 2.4.12，推荐直接在应用内「检查更新」，客户端智能复用下载可自动复用本机未变更内核库（复用率 >92%），实际仅需下载增量即可完成整包拼装与 SHA-256 校验。
