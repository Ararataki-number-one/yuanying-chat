## 更新说明

- **浏览器内核生命周期、焦点与代理自愈深度加固**：
  - 修复 `BrowserActivity.onDestroy()` 先关闭反指纹执行器再退休标签页可能引发的 `RejectedExecutionException` 与资源泄漏，统一先释放所有标签页与 `dialogActivity` 引用再清理执行器，并为 `ensureBinding()` 补充单次自动重建自愈机制。
  - 修复标签页 `onResume()` / `onPause()` 重复触发与横竖屏旋转后切换标签时桌面端视口未同步的问题；修复收起输入法时焦点回落至隐藏容器导致网页失焦与点击无响应的缺陷，窗口重新获焦自动恢复网页渲染焦点。
  - 接入主文档代理/隧道失败错误码（`ERR_PROXY_CONNECTION_FAILED` / `ERR_TUNNEL_CONNECTION_FAILED`）的后台回环端口自检与冷却防抖恢复（`8s`），主进程及 `:profile1..7` 独立槽位端口异常时无损自愈线路，保留当前标签页与输入草稿；顶部网络状态刷新改用无锁快路径，下载看门狗与 `30s` PDF 导出超时保护全部卸载离主线程；安全回绕 Activity 请求码防止长会话耗尽。
- **反指纹脚本内存减压与主流站点兼容性提升**：
  - 优化 `getClientRects()` 为共享单实例 `Proxy` + `WeakMap` 缓存，`matchMedia` 复用常量 getter 消除重复闭包；`Geolocation.watchPosition` 精确追踪并由 `clearWatch()` 正确回收定时器；为模块 `Blob Worker` 增加 `try/finally` 安全边界；超大 Canvas（`> 4194304 px`）平滑绕过克隆噪声避免触发异常。
- **扫码器 Camera2 并发状态机与外围核心交互零泄漏加固**：
  - 重构扫一扫 `QrScanActivity` 的 Camera2 线程状态机（`cameraLock` + 代次计数防重入与死锁）、显式回收原生 `Surface` 并在 `onSurfaceTextureDestroyed` 提前关闭相机杜绝 `BufferQueue abandoned`，暂停时立即停用扫描动画；相册二维码解码统一按 `≤ 1280px` 守护线程降采样防 OOM；扫描取景框着色器缓存零帧分配。
  - 加固 DNS 泄露检测（有界守护线程池 + 关闭弹窗即时取消在途探针并断开底层 Socket）；密码本与 2FA 弹窗的 AES-256 读写全链路串行异步化至 `VAULT_IO`，刷新/关闭自动清理 TOTP 倒计时动画，并强化自动填充脚本的 `\u2028`/`\u2029` 转义、异常隔离与 `composed:true` 事件兼容。
  - 修复底部地址栏胶囊横滑/上滑手势与父级工具栏拦截冲突，消除宽屏/横屏下 `NavigationBar.onMeasure` 重复布局；合并软键盘 Insets 动画期间弹窗频繁重排；在 `PocketApplication` 接入全局 `onTrimMemory` / `onLowMemory` 自动回收主进程零帧闲置 Chromium 渲染进程。
  - 通过 **289 项纯 JVM 回归测试**、Release R8、Lint 0 错误校验、16KB 页对齐与 Android 15 硬件 GPU 全链路实机压测（零崩溃）。

## 从 2.4.4 / 2.4.3 / 2.4.2 升级

ARM64 正式安装包沿用原正式版签名，可直接覆盖安装。原有环境、登录会话、Cookie、密码本与 2FA、自定义 AI 主页、网络配置、DoH 策略、指纹设置、拦截白名单、网页缩放、网页语言与下载记录均会保留。若你当前已安装 2.4.4 / 2.4.3，推荐直接在应用内「检查更新」，客户端智能复用下载可自动复用本机未变更内核库（复用率 >92%），实际仅需下载增量即可完成整包拼装与 SHA-256 校验。
