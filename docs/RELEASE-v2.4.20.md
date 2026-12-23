## 更新说明

- **彻底修复 Release 包导入订阅「一直转圈圈」的 R8 混淆与并发阻塞根因**：
  - **修复 SnakeYAML R8 重打包导致的静默初始化崩溃**：反汇编定位并修复了 Release R8 混淆将 `org.yaml.snakeyaml.TypeDescription` 移入默认包，致使 Android ART 上 `Class.getPackage().getName()` 触发 `ExceptionInInitializerError`（`Error` 逃逸 `catch(Exception)` 导致回调永不回传、进度弹窗无限转圈）的问题；在 `proguard-rules.pro` 中保留 `TypeDescription` 包名并在构建冒烟脚本中加入 DEX 包名自动化门禁，同时对单节点分享索引构建增加 `LinkageError` 安全降级，不影响已核验节点导入。
  - **独立并发任务引擎与全链路硬总超时兜底**：新增 `SubscriptionTask`（8 槽位独立执行池 + 单调时钟硬总时限 + `Throwable` 兜底 + 原子唯一回调）与轻量化 `SubscriptionPreviewCore`（纯本地文件 provider 预览、禁用多余 DNS/诊断绑定、取消与超时时强制清理子进程），下载子步骤支持 30 秒共享总预算（涵盖代理、DNS、重定向与滴流响应），彻底消除单线程排队、文件锁无限等待与弹窗/按钮无法复位的风险。
  - **全路径可诊断、脱敏分阶段提示**：统一为读取、下载、内核、解析与保存各阶段输出 `[read]` / `[fetch]` / `[core]` / `[parse]` / `[save]` 脱敏分类提示，所有导入/添加/刷新操作均可在明确时限内给出清晰结论，绝不泄露订阅地址与凭据。
- **质量验证**：
  - 通过 **1,280 项自动化回归检查**（纯 JVM 核心回归 **387 项** + `network-catalog-host` **179 项** + `network-source-host` **110 项** + `network-sharing-host` **598 项** + 独立进程预览专项 `network-preview-host` **6 项**）、Debug / Release R8 构建、Release DEX `TypeDescription` 包名校验、Android Lint Release 0 错误与双 ABI 16KB 页对齐校验。

## 从 2.4.19 / 2.4.18 / 2.4.17 升级

ARM64 正式安装包沿用原正式版签名，可直接覆盖安装。原有环境、登录会话、Cookie、密码本与 2FA、自定义 AI 主页、网络配置、DoH 策略、指纹设置、拦截白名单、网页缩放、网页语言与下载记录均会保留。若你当前已安装 2.4.19 / 2.4.18 / 2.4.17，推荐直接在应用内「检查更新」，客户端智能复用下载可自动复用本机未变更内核库（复用率 >94%），实际仅需下载约 7.3 MB 增量即可完成整包拼装与 SHA-256 校验。
