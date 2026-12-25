## PocketChat 4.2.3（Android 12+）

- **大订阅节点选择器稳定化与输入防抖**：引入不可变行模型与 `derivedStateOf` 预计算节点名称、国旗与延迟徽章，补齐 50ms 搜索防抖、列表 `contentType` 以及地区/延迟筛选的 iOS `SegmentTick` 触感反馈。
- **应用更新、备份与网络导入全链路零尾项清扫**：`AppUpdateComposeScreen` 标记 `@Immutable` 状态模型、复用 `DateFormat` 实例并预切片历史列表；弹窗底缘渐隐画刷实现全站 100% 缓存；全站全部 `LazyColumn` / `LazyVerticalGrid` 实现 100% `contentType` 覆盖。
- **二级页面与浏览器工具弹窗双主题细节打磨**：补齐指纹自检、DNS 泄漏、Cookie 管理与意见反馈弹窗的分组顶线/按钮间距/空态卡片/多行输入框质感，升级密码本底部操作按钮为 `Medium` 尺寸并强化 Spotlight 结果行标题层级。
