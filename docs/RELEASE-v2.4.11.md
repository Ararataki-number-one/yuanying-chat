## 更新说明

- **浏览器默认语言跟随应用语言**：
  - 新增 `MODE_APP`（「跟随应用语言」）并设为默认浏览器语言策略：当软件界面为中文时，浏览器自动同步为简体中文（`zh-CN`、`HTTP Accept-Language: zh-CN,zh;q=0.9,en;q=0.8`、`navigator.language` 与 `Intl` 全链路一致）；当软件为非中文语言时自动回落为英文（`en-US`），不再因日本/欧美代理出口而把网页默认切走。
  - 「网页语言设置」与「指纹设置」继续保留「跟随出口 IP（防关联）」、28 种语言预设与自定义多语言优先级列表，支持按环境随时切换；已手动固定过语言的环境保留原配置。
  - 实时指纹检测报告与一致性评分原生识别「跟随应用语言」模式，正确生效时直接通过（`[跟随应用语言]`），不再因出口地区不同而误报冲突或扣分。
- **核心代码模块化维护重构（零行为变更）**：
  - 将 `BrowserActivity`（2,342 → 1,302 行）、`WindowHomeActivity`（1,159 → 552 行）、`NetworkWorkspaceUi`（1,053 → 434 行）拆分为 8 个职责单一的内部模块（`BrowserSurfaceBinder`、`BrowserTabController`、`BrowserActionsUi`、`EnvironmentCreationWizard`、`EnvironmentRowView`、`EnvironmentDialogsUi`、`NetworkCatalogUi`、`NetworkWindowDialogsUi`），提升长期可维护性同时保持单 DEX（3.58 MB）与所有既有契约 100% 兼容。
- **质量验证**：
  - 通过 **307 项纯 JVM 主机回归测试**（新增 7 项应用语言联动与报告单测）、40 项跨文件契约校验、Release R8 构建、Android Lint 0 错误校验与 16KB 页对齐检查。

## 从 2.4.10 / 2.4.9 / 2.4.8 升级

ARM64 正式安装包沿用原正式版签名，可直接覆盖安装。原有环境、登录会话、Cookie、密码本与 2FA、自定义 AI 主页、网络配置、DoH 策略、指纹设置、拦截白名单、网页缩放、网页语言与下载记录均会保留。若你当前已安装 2.4.10 / 2.4.9，推荐直接在应用内「检查更新」，客户端智能复用下载可自动复用本机未变更内核库（复用率 >92%），实际仅需下载增量即可完成整包拼装与 SHA-256 校验。
