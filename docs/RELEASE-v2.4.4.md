## 更新说明

- **深度加固渲染稳定性与流畅度（渲染防卡死 / OOM 防循环 / 视口防抖）**：
  - 将 `document-start` 反指纹脚本中的 4 项重型硬件与 GPU 探针（WebGPU、Blob Worker + OffscreenCanvas WebGL、Battery、UA-CH HighEntropy）改为按需延迟执行，避免每个页面与子 iframe 启屏时并发触发 GPU 分配抖动；启用原生 Chromium 库预取（`setLibraryPrefetchEnabled(true)`）与显式合成器刷新（`browser.invalidate()`），显著降低切标签与冷启卡顿。
  - 新增渲染进程无响应检测（`onRenderProcessUnresponsive` / `onRenderProcessResponsive`），页面卡死时悬浮横幅支持一键重建，恢复后自动消隐；完善 `OOM` 崩溃防死循环机制，内存不足中断时先自动休眠后台冷标签并回收缩略图再安全重建当前页；对非即时视口变更与横竖屏旋转增加 `48ms` 防抖合并。
- **网络 IO 线程无锁减压与瞬断无损保活**：
  - 重构请求拦截热路径为 `allowedResourceFast()` 与 `400ms` 无锁异步路线证据缓存（配置或网络变更立即失效），消除页面并发请求期间的锁竞争与磁盘读取开销。
  - 过滤 Android 信号强度抖动引起的无谓断线重置，接入 Chromium 代理错误回调与指数退避自动重连（`800ms → 2s → 4s`）；Wi-Fi / 5G 切换或线路短暂波动时保留当前标签页与未发送草稿，不再清空重来，线路恢复即刻继续；同源 SPA 路由切换跳过无谓磁盘落盘与上传中断。
- **后台内存治理与界面生命周期防崩**：
  - 新增退入后台 `12` 秒延迟休眠策略与 `onLowMemory()` 联动回收，自动休眠后台冷标签、释放缩略图并清理零帧空闲渲染进程，切回前台秒级恢复；为异步 PDF 导出与测速线程池补充关闭态安全防护。
  - 为原生弹窗、底部表单与下载弹窗统一加入 Activity 销毁态及 `BadTokenException` 安全拦截，防止页面关闭瞬间弹窗失败导致 Chromium 回调挂起；精确同步标签焦点与深色模式（脏值过滤），消除多余重绘。
- **提升 Google Gemini / OAuth 与主流重型 AI 网页兼容性**：
  - 修复 Google Gemini 页面因 Angular `Zone.js` 包装 `HTMLCanvasElement.prototype.toBlob` 引发指纹自测误报与暂停联网的问题，并修复经由 `accounts.google.com` OAuth 跳转后 `document.referrer` 误跳过顶层页面反指纹防护的边界问题。
  - 为 Canvas2D 拦截增加零开销快路径、`getClientRects()` 保留 `0×0` 隐藏浮层尺寸以兼容 React / Radix / FloatingUI，并将 Worker 代理限定于 `blob:` 来源以适配严格 `worker-src 'self'` CSP 站点。
  - 通过 **280 项纯 JVM 回归测试**、Release R8、Lint 0 错误校验、16KB 页对齐与 Android 15 硬件 GPU 多标签实机压测（零崩溃）。

## 从 2.4.3 / 2.4.2 / 2.4.1 升级

ARM64 正式安装包沿用原正式版签名，可直接覆盖安装。原有环境、登录会话、Cookie、密码本与 2FA、自定义 AI 主页、网络配置、DoH 策略、指纹设置、拦截白名单、网页缩放、网页语言与下载记录均会保留。若你当前已安装 2.4.3 / 2.4.2，推荐直接在应用内「检查更新」，客户端智能复用下载可自动复用本机未变更内核库（复用率 >92%），实际仅需下载增量即可完成整包拼装与 SHA-256 校验。
