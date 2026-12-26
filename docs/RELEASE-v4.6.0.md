# PocketChat Android v4.6.0（LumaBrowse × PocketChat 工作台大互通 Phase 2）

## 核心升级

- **零新增原生库的大文件断点续传通道（`/lumapocket/blob/1`）**：直接复用现有 Iroh 1.7.0 加密节点注册 `/lumapocket/blob/1`（未信任对端一律 `403` 拒绝），支持 `.part` 偏移断点续传、64 KiB 流式读写与全文件 SHA-256 强制校验，校验通过后原子入库「下载中心」并标注清晰来源（`来自电脑 · 工作台` / `来自电脑 · <环境名>`）。
- **第 7 款按需官方 `.pcplugin`「电脑代下与快传」**：继续严守「✨ 工作台」**默认 0 预装**，组件市场新增 `< 3 KB` SHA-256 校验模块，支持 `1×1 / 2×1 / 2×2` 三态变形；内置 **`远程代下队列`**（一键提交视频 `yt-dlp` / 17 家网盘链接给电脑高速代下、实时看进度、已完成一键拉回下载中心）与 **`工作台互通`**（桌面便签/待办、跨端网盘收藏夹、自定义工具卡双向冲突保留合并）。
- **下载中心 & 插件轻量联动**：
  - 120Hz 下载中心单文件 `···` 菜单新增 **`发到电脑（LumaBrowse）`**（零滚动行 AGSL 负担），自动签发 30 分钟作用域票据经 `file.offer` 与 `/lumapocket/blob/1` 加密发送给电脑；
  - 视频下载、网盘解析与剪贴板雷达在已配对电脑时提供干净的次级按钮 **`交给电脑高速代下`**（未配对自动隐藏零打扰）。
- **防串号环境定向投送与 `Ctrl+K` 聚合手机标签**：
  - 电脑通过 `inbox.send` 向指定同步环境定向投送链接时，**绝不写入 Android 系统全局剪贴板**，仅在对应 `SyncedBrowserActivity` 顶栏下方浮现高对比 **`来自电脑 · 一键打开`** 轻胶囊；
  - 新增 `tabs.list` 实时上报 `SyncedBrowserActivity` 活跃标签，供 Windows `LumaBrowse` `Ctrl+K` 面板一键聚合直达。

## 工程红线与门禁核验

- 零新增 `.so` 原生库（维持 7/7 ELF 16 KiB 对齐），`libpocket_core.so`（23/23 Direct JNI）与 `libmihomo.so` 零改动；
- 原 8 个本机环境槽位、悬浮 Dock `5+1` 及「✨ 工作台」0 预装 100% 保持不变；
- Release Lint `0 errors, 0 warnings`，全部 7 款 `.pcplugin` 与镜像 SHA-256 逐字节一致，SFCompose 图标零缺失。
