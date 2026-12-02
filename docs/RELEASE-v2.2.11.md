## 更新说明

- **浏览器流畅性深度优化**：
  - **缩略图后台异步下采样**：将标签页预览图的缩放与原图回收从 UI 主线程移至低优先级后台线程，消除页面加载完成与切标签时的主线程掉帧。
  - **消除顶栏每秒轮询与重排**：稳态浏览时顶栏精简展示连接状态与延迟，轮询周期由 1 秒放宽至 5 秒（精确 30 秒倒计时保留在「网络情况」详情面板内），显著降低阅读滑动期间的主线程唤醒与布局重排开销。
  - **系统内存压力自适应保护**：接入 `onTrimMemory` 分级策略，在内存吃紧时自动收紧热标签窗口、回收后台缩略图与空闲渲染进程，预防前台页面被系统回收；同时对工具栏提示更新增加脏值去重。
- **深度反指纹防穿帮能力与 14 项实时自检升级**：
  - **桌面屏幕形态与 CSS 指针/悬停一致性**：电脑版按设备画像对齐 `Screen` 分辨率、`availHeight`、24-bit 色深、`outerWidth`/`outerHeight` 与横屏方向（`landscape-primary`），并精准拦截 `matchMedia` 指针/悬停媒体查询（`pointer: fine`、`hover: hover`），消除手机竖屏触控穿帮。
  - **WebGPU 一致化与 WebGL 能力上限对齐**：为 `navigator.gpu.requestAdapter()` 与 `GPUAdapter.info` 增加 `toString` 隐身包装以匹配环境显卡画像；同时对齐桌面 WebGL/WebGL2 `MAX_TEXTURE_SIZE`（`16384`）等核心上限参数，避免与桌面 GPU 标识矛盾。
  - **文本/音频深度微扰与外设电源隐身**：扩展 `ClientRects` 覆盖至 `Element.getClientRects`、`Range.getBoundingClientRect` 与 `Range.getClientRects`；补齐 `Canvas.measureText` 确定性微扰与 `AnalyserNode` 全部 4 个数据读取接口；电脑版同步隐身 `navigator.webdriver`、`getBattery()` 桌面交流电源态、`navigator.connection` 宽带特征、未授权前 `mediaDevices.enumerateDevices()` 及按目标语言过滤的 `speechSynthesis.getVoices()`。
  - **14 项实时指纹检测报告**：「指纹实时检测报告」升级为 14 项所见即所得实时实测，新增屏幕形态/指针、WebGPU 适配器与外设深度微扰三张实时校验卡片。

## 从 2.2.10 / 2.2.9 升级

ARM64 正式安装包沿用原正式版签名，可直接覆盖安装。原有环境、登录会话、Cookie、网络配置、指纹设置、网页缩放、网页语言与下载记录均会保留。若你当前已安装 2.2.10，推荐直接在应用内“检查更新”，客户端智能复用下载可自动复用本机约 120 MB 未变更内核库（复用率 >94%），实际仅需下载约 7 MB 即可完成全包拼装与校验。
