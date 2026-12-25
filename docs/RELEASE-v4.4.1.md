# PocketChat Android 4.4.1

## 本版重点修复

1. **根治全应用底部弹窗软键盘「双重 IME 挤压」布局异常**
   - 移除 `PocketGlasmioDialogs` 与环境「分组与备注」弹窗中与 `GlasmioBottomSheet` 内置 `avoidKeyboard` 叠加的双重 `.imePadding()`，改为显式 `.consumeWindowInsets(WindowInsets.ime)` 并在软键盘弹出时自适应收敛底部渐变与安全区留白。
   - 彻底解决真机在「视频与图文下载」「网盘解析下载」「新建 / 导入自定义模块」「自定义空间名称」「自定义模块外观」「问题与建议」「分组与备注」等所有弹窗中弹起软键盘时输入框被压扁、底部操作按钮下方出现大块空区的严重问题。
2. **补齐输入框聚焦自动滚入视野（`BringIntoView`）与视频解析排版收口**
   - 为全套插件与工作台弹窗输入框统一接入 `BringIntoViewRequester`，点击下方输入项弹起软键盘时光标区域自动平滑滚动至视野正中、不被底部操作栏遮挡。
   - 将视频与图文下载中的原生 `MediaMuxer` 合流提示收进解析结果卡片内，避免常态下贴近底部按钮渐变边；完整保留 `4.4.0` Bento 桌面小组件工作台与 6 款按需 `.pcplugin` 模块生态。
