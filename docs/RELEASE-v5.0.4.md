# 元婴期院士 5.0.4 正式版发布说明

- **彻底根治从其他页面切换进入「网络」页的卡顿、白屏闪烁与掉帧**：
  - **消除切页二次清空与加载转圈闪烁**：将网络页状态投影（`NetworkDisplaySnapshot`）与节点计数由易销毁的 Composable 局部状态上移至持久化不可变快照，切页首帧 0ms 直出已缓存线路卡片，后台增量刷新完成后按结构化相等 diff 原地更新，未变化时不触发重组；
  - **彻底消除 350ms 切页动画期间的全页逐帧重组风暴**：隔离顶栏 `+` / `···` 菜单的锚点位置读取（`NetworkHeaderMenus`），菜单未展开时不挂载也不订阅动画期间持续变化的标题按钮坐标；同时全量消除 `RouteCard` / `Source` / `Exit` 的不稳定 `Map` 参数与未记忆 lambda，保持核心 Composable 100% 可跳过；
  - **切页零 I/O 竞争与空闲预热**：在「环境」首页加载完成后于后台空闲静默预热网络库，切入「网络」页时零阻塞展示并延后至 350ms 切页动画落稳后再静默刷新（从外部导入页或浏览器返回时仍即时刷新）；
  - **大幅削减后台加解密、磁盘刷写与正则开销**：
    - `SecretStore` 进程内缓存 `AndroidKeyStore` 密钥句柄（失效自动驱逐重试），省去每次切页几十次 Keystore Binder IPC 与文件锁；
    - 消除 `readLibrary` 中单次刷新对同一环境 `network` 加密配置的 4 次重复解密，合并为单次解密并在后台线程一次性完成全部 UI 视图模型投影；
    - 修复 `NetworkShareSelection.migrate` 每次只读切页时对外部/直连模式环境反复执行 `AtomicFile` + `fsync()` 磁盘落盘的问题；
    - 预编译 `NodeRegion` / `NetworkCountryHint` 全部百余条地区匹配正则，彻底移除每次节点名称解析的动态正则编译开销。
- **全量质量门禁与零回归验证**：
  - 保持原有 8 个本机浏览器槽位、28 项 Wave 3 保护契约、9 款官方插件与 `libpocket_core.so` / `libmihomo.so` 零改动；通过全部 4 包 16 KiB ELF + `zipalign`、Glasmio 图标零缺失、Release Lint 0 警告、Compose 编译器可跳过性核验、网络/地区/共享/目录全套主机回归及三编码私有路径零泄漏审计。
