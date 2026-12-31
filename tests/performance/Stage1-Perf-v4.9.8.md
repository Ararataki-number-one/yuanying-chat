# PocketChat 4.9.8-chromium · Stage 1 主机验收记录

Android 基线为 `797fb17f`（4.9.7 / 193），候选为本提交（4.9.8 / 194）。Rust 保持 `775e4add`，未替换两个 Android ABI。以下均为离线构建、主机执行或源码核查的数据。未连接手机，未测量设备帧时间、进程 PSS、首帧或电量。

## Release Compose 编译对照

两个版本均使用 JDK 25、Gradle 9.8.0 和同一离线依赖。基线在改动前生成。对每个版本执行下列命令，在编译其他变体前将 `app/build/reports/compose` 分别复制到仓外两个目录。

```powershell
gradle.bat :app:compileReleaseKotlin --rerun -PpocketComposeReports=true -Pkotlin.incremental=false --offline --no-daemon
python tests/performance/stage1_host.py $before $after
```

| 指标 | 4.9.7 | 4.9.8 |
|---|---:|---:|
| 核心具名函数可跳过 / 统计数 | 42 / 54 | 57 / 57 |
| CSV 全部具名函数可跳过 / 总数 | 174 / 218 | 189 / 221 |
| 模块 skippable / total | 953 / 1756 | 975 / 1765 |
| 模块 restartable | 1711 | 1732 |
| effectivelyStableClasses | 47 | 55 |
| inferredUnstableClasses | 28 | 23 |
| inferredUncertainClasses | 2 | 0 |
| knownUnstableArguments / totalArguments | 140 / 26404 | 147 / 26466 |

核心集合按脚本中的 owner 与函数名筛选，包含工作台、下载及其筛选条、网络与选点、浏览器工具栏、设置、晚点名、地图、设备互联和共用导航的扩展页。两个同名 RenderPage 均计入。模块汇总还计入编译器生成的函数，不能与 CSV 混算。已知不稳定参数增加 7 个，强跳过仍需比较引用。可跳过只表示具备跳过条件，状态变化依然会触发必要的重组。

基线核心的 12 个不可跳过项为 `chromeBarSurface`、四个 `page`、`environments`、两个 `renderPage`、`ActionChip`、`FlClashAction`、`FilterChip` 和下载 `QuickChip`。页面现在返回 Unit，使用 movableContentOf 保留同一导航容器和切页前的标题。局部按钮独立重组，浏览器地址栏单独消费拖动目标，弹簧动画在图层中读取。设备互联与地图这次增加了可单独检查的具名入口。

核心展示快照（行模型、设置、下载投影）的编译报告中未出现 unstable。部分 private 模型无单独报告条目，按源码核对其只读字段与不可变列表。DownloadProjection 移除了原始 JSON 与可变集合，文件操作按发布身份重新解析。设置卡片模式随后台快照读取。电脑环境搜索、配对预览、节点索引、筛选和排序在后台执行。节点偏好在串行队列读写。瓦片到达只在 Canvas 读取刷新计数，晚点名状态回调和设备行使用稳定身份。

**完整分类清单**

- 基线独有的 unstable 项为 BrowserChromeCompose、HomeWorkbenchScreen、NetworkComposeScreen、NetworkNodePicker、SettingsComposeScreen、DownloadProjection。另有 DownloadsComposeScreen、ExtensionsComposeScreen 从 runtime 变为 stable。
- 两版共同的 22 项为 InboxSubscription、LumaLinkNode.ProxyStreamHandle、LockShield、AppUpdateComposeScreen、BackupComposeScreen、BrandLaunchComposeScreen、BrowserToolsComposeSheet、ChromiumNetworkSheet、EnvironmentDashboardCompose、EnvironmentEditorCompose、HomeMaintenanceScreen、HomeMaintenanceAlert、SnapshotDomain、NetworkImportComposeScreen、NetworkShareSheet、NetworkSheets、PocketPage、PocketHubBridge、DownloadRowMapper、DownloadsController、ExtensionsController、WidgetAnchor。新版另有 PickerSource，封装后台准备的 JSON 输入。保留这些类的真实推断结果。Wave 3 锁定的 PocketPage、控制器以及可变数据源不属于上述只读展示快照。
- 剩余 32 个不可跳过的具名项为 CurrentPageAction、地址 QuickChip、NavPill、pluginSheetCanvas、pluginInteractiveAccent、CompactMetricTile、choice、feedbackSheetCanvas、ReportAction、CompareLine、rowItem、observe、rememberSheetLazyBlurProgress、wideWorkbench、tabs、dockInsets、PocketType 的 pageTitle / pageSubtitle / sectionTitle / rowTitle / rowSubtitle / pill / chip 七个 getter、pocketReduceBorder、workspaceStrings、pocketPrimaryCtaColors、nativeNavigation、SecondaryActionPill、VaultEntryCard、SearchAndAddRow、SizeSegmentedCapsule、MoveAndStyleRow。脚本会输出每版完整清单。

## 启动、内存与分配

| 测量或核查 | 之前 | 之后 |
|---|---:|---:|
| 已看引导后的品牌页设置操作 | 单键读、重复写、全表读 | 一次三键读 |
| 主机合成目录查询返回行数 | 259 | 3 |
| 合成目录查询中位数 | 914.79 µs | 22.35 µs |
| 32 字节摘要转十六进制分配 | 10,424 B/次 | 248 B/次 |
| 同一微测耗时中位数 | 5,484 ns/次 | 134 ns/次 |
| 无下载时后台延迟休眠策略 | 12 s | 6 s |
| 隐藏环境收到 UI_HIDDEN 时热标签上限 | 2 | 1，活跃与忙碌标签豁免 |
| 隐藏环境收到 UI_HIDDEN 时缩略图 LRU | 保留，上限 3 MiB | 清空并解除后台缩略图引用 |
| 地图 LRU 容量 | 72 张，256² ARGB 按 18 MiB 估算 | 64 / 192 / 512 MiB 堆分别测得 4 / 8 / 12 MiB 预算 |
| 关闭自动签到后，取消 / 新注册 / 读执行状态 | 1 / 0 / 1 | 1 / 0 / 0 |

脚本用 SQLite 3.42 内存库模拟 256 条各 1 KiB 的收藏设置与三个启动键，预热 100 次，取 7 组各 500 次均值的中位数。它测量 SQL 数据量和执行开销。摘要微测用 JDK 25 ThreadMXBean、128 MiB 固定堆，预热 1 万次，取 5 组各 5 万次的中位数。主机同时有构建负载，耗时仅作参考。调度测试分别编译两个版本的生产 RollCallScheduler，以 JobScheduler 与存储桩检验取消 49701 后无调度。内存数字来自策略测试与容量计算，未将其换算为设备 PSS。

启动时非界面进程跳过主题与可见性初始化。应用锁、主题、工作台各按需读 5、6、3 个设置键。工作台轮询分别比较静态指纹和动态状态，避免反复拼接整份数据。启动与切槽先在工作线程验证环境代次并预读设置、缩放、标签、网络和线路证据。主线程仍负责 Cefrium 初始化、代理与 Surface 操作。跨进程偏好缓存用原子条件替换，避免旧读覆盖失效标记。

BrowserTabController 与 TabHibernationPolicy 保持 Wave 3 原始字节。Activity 按前后台传递压力等级，进程层合并同一轮回收请求，延迟到 Surface 分离后仅检查零帧渲染器。地图按实际 allocationByteCount 收费，按视口降采样，最多 4 个线程、48 个在途或排队请求。退出关闭线程池并清空缓存，迟到响应不能重新写入。正在阻塞的网络请求仍可能等到超时结束。

NativeNetwork 用有序集合去重、复用正则，并把摘要、质量查询及 JSON 编码移出网络锁。目录提交复用已验证载荷，淘汰查询仅选择超限记录的 UUID。传输循环复用流句柄，最近在线时间按节点限频至 60 秒。

## 七项回归证据

| 编号 | 生产约束和可复跑测试 |
|---|---|
| W6-01 | 普通列表拉取、单项镜像和已有环境推送在目录锁内校验节点、UUID、请求 token、摘要下限以及当前密文中的版本和时钟。正式接力、导入单独处理。Stage1RefreshTest 覆盖云恢复 v9 对 v5、旧库未知版本、相同时间、换节点、请求期间接力与本机保存。 |
| W6-02 | Wave6BlindAuditFixTest 用回环 HTTP 注入 503、408、429、401、403、206、中断、短读、口令错误、404、摘要及业务结构错误。临时故障不建修复授权。修复要求显式确认、相同清单和原因、上传前及发布前两次复验、强 ETag 条件提交。补齐 merged 基线后再断言重复 ID 的结构错误。 |
| P1-05 | SyncedBrowserSessionTest 驱动生产回调，覆盖旧登录、空快照、替换、清除失败、注入拒绝、超时和迟到。正式接力先记待替换状态，清空后分批写入并 flush，复核 token 后才导航。 |
| P1-08 | Stage1PeerTest 在最终启用点插入撤销，验证持久禁用、写入失败、删除重试和重新配对。LinkStream 先注册取消句柄再启动惰性协程，解绑直接取消断网等待并移除对应记录。 |
| P1-09 | SyncedBrowserSessionTest 验证 setProxy 返回 false 或抛错均关闭隧道，不注入、不导航。只有原来未配置线路的场景保留系统网络模式。 |
| W6-03 | Stage1PeerTest 删除槽位 0 后选择有效环境，验证身份固定、槽位复用、票据失效、断网保留、过期与撤销清理，避免清理正在使用的文件。 |
| W6-04 | SyncedBrowserSessionTest 区分严格交接和主动退出。采集不完整、令牌失效或超时，远端交接失败，本地可明确放弃未保存更改后退出。 |

## 构建与门禁

离线 assembleRelease、lintRelease、assembleDebug 完成。SARIF 单个 run 的 results 为空。构建工具仍输出既有弃用提示。主机测试通过 23/23 真实 JNI 调用、93 项 live 检查、42 项 fallback 检查、MemoryHost 37/34 项、iPad 样例、Kotlin 生命周期与独立 RollCallProtocolTest。四包每包 7 个 ELF、24 个 PT_LOAD 满足 16 KiB。两份 Release 的 prof / profm 分别为 13,625 / 1,666 字节。

| 未签名 Release | 字节 | SHA-256 |
|---|---:|---|
| arm64-v8a | 243286992 | `f65cc5e03f9ed3180453a4f840edcc91970a09636aa5dadce767896d06c4c867` |
| x86_64 | 255437659 | `7c931ee86d4bb5f2ba5bf19f6ab9670cf0db14b2b960fdf1aa3aee6b7bfdbb55` |

373 项 API、10 个黄金帧、8 槽、28 Activity（12 竖屏 / 16 自适应）、Dock、9 个插件与镜像、图标 0 missing、Wave 3 锁及本地 DryRun 均通过。全仓 3,606 个文件 UTF-8 / UTF-16LE / UTF-16BE 三编码命中为 0。额外解包检查四个 APK 的全部条目，本机用户目录命中为 0。上游 win32-x86-64/iroh_ffi.dll 中每包有 1,525 个公共 CI 账户 runneradmin 路径，保留到 Stage 2 处理。

## 复核范围

重新执行主机门禁使用 `tools/run-core-smoke.ps1 -SkipGradleBuild -RustLibrary app/build/stage1-host/pocket_core.dll`。本机默认 DLL 缺失，从锁定 Rust 源码以 `cargo build --offline --locked --release` 构建，仅供主机验证。Windows GNU 主机缺少 MinGW C 头文件，通过 NDK llvm-dlltool 从系统 winsqlite3.dll 创建导入库，指定 SQLITE3_LIB_DIR 和 LIBSQLITE3_SYS_USE_PKG_CONFIG=1，并重映射源码路径。主机 SQLite 3.53.4 与 Android 内置 SQLite 的构建方式不同。DLL 位于忽略的构建目录，未入库。

验收官应在 120 Hz 设备上复测首次启动、前后台快速切槽、弱网和低内存下的首帧、StrictMode、FrameTimeline、选中标签不重载、地图退出后驻留、关闭签到后的系统任务列表。另需实测 Cefrium 同名 Profile 的清空与重启，验证断网解绑后重启不再自动拉回。云对象存储需遵循不可变对象约定，独立对象在最后复验与指针条件写入之间被原地替换无法由单一 ETag 原子覆盖。正式签名、发布和 True Golden 裁决交由验收官。
