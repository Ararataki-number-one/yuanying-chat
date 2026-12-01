## 更新说明

- **浏览器界面流畅度专项优化**：
  - **无闪白热切标签页**：保留已打开标签页的原生 `SurfaceContainer` 挂载，切换标签页时不再反复卸载重建 Surface，彻底消除切页闪白与二次重绘卡顿；底栏地址栏横滑切标签与上滑窗口面板新增跟手位移与阻尼回弹反馈。
  - **更顺滑的键盘与打字体验**：电脑版模式下键盘弹起/收起动画期间暂缓高频 CDP 视口重排，动画结束后一次性提交并收敛输入框滚动，显著减少 ChatGPT 等重前端页面的输入前掉帧。
  - **低开销主线程与闲置渲染进程回收**：浏览页状态轮询改为按需自适应（静默浏览由 1 秒降至 3 秒）、缓存环境标题并去重进度条重绘；关闭标签、切换环境与退后台时自动回收零页面闲置 Chromium 渲染进程，减轻内存占用与 GC 抖动。
- **Chromium 原生级指纹能力跃升与防关联体检**：
  - **出口 IP 自动对齐时区与语言**：新增 GeoIP 精确城市级 IANA 时区识别与 35+ 国家/地区语言映射，通过 Chromium 原生 CDP（`Emulation.setTimezoneOverride` / `setLocaleOverride` / `setUserAgentOverride`）与 `CefriumProfile.setAcceptLanguages` 同步网页时区、`Intl`、`navigator.language` 与 HTTP `Accept-Language` 请求头。
  - **原生硬件并发与桌面模式防穿帮**：支持按环境种子通过原生 CDP 稳定设定 CPU 核数（`hardwareConcurrency`）；电脑版自动关闭触摸点暴露（`maxTouchPoints=0`）并切换为桌面级 1x/2x DPR。
  - **全面强化页内隐身与防检测覆盖**：为所有注入 API 启用原生 `Function.prototype.toString` 隐身伪装（返回 `[native code]`）；补全 `AudioBuffer.getChannelData`、`AnalyserNode.getFloatFrequencyData`、`OffscreenCanvas` 与 `ClientRects` 亚像素微扰；WebGL 升级为按平台与种子匹配的真实 ANGLE 显卡画像 + `readPixels` 确定性微扰（兼保留隐藏模式）；WebRTC 支持「代理兼容（仅走代理且支持语音）」与「完全禁用构造器」两档。
  - **防关联一致性体检面板**：在「Chromium 指纹设置」顶部新增综合评分与冲突诊断卡，发现出口地区与时区/语言不一致时支持「一键对齐」。

## 从 2.2.5 / 2.2.4 升级

ARM64 正式安装包沿用原正式版签名，可直接覆盖安装。原有环境、登录会话、Cookie、网络配置、网页缩放与下载记录均会保留。若你当前已安装 2.2.5，推荐直接在应用内“检查更新”，客户端智能复用下载可自动复用本机约 120 MB 未变更内核库（复用率 >94%），实际仅需下载约 7 MB 即可完成全包拼装与校验。
