# LumaBrowse × PocketChat 双端互联与开源拼装总契约（`SYNC_PROTOCOL_V2.md`）

- **协议版本**：`LumaPocket Sync v2.0`（正式总契约 · 唯一权威基准）
- **总控指挥窗口**：`ccc9def1-b364-473b-b253-dd7da21eb123`（负责协议治理、双端派单、联调验收与发版放行）
- **双端执行窗口与基线**：
  - **电脑端（主机总库）**：`LumaBrowse`（Windows 11，Tauri v2 + Rust 2024 + React 19 + Base UI + Tailwind v4，开源许可 **MIT**，基线 **`v3.1.0`**）
    - 仓库：`<WORKSPACE>\LumaBrowse-v2`
    - 负责窗口：`d06f91b7-8b1e-4005-ba3f-7432a7f9ce5c`
  - **手机端（随身工作台）**：`PocketChat / 元婴期院士`（Android minSdk 31，Kotlin Compose + Glasmio + Chromium 158 Cefrium + Go Mihomo v1.19.31 + Rust Core 2.0 + `.pcplugin` Bento 工作台，开源许可 **GPL-3.0**，基线 **`v4.4.0 / v4.4.1`**）
    - 仓库：`<WORKSPACE>\PocketChat`
    - 负责窗口：`f711d3ce-b55f-4b07-81c4-5b090791a682`（主力开发：`161b4efc-f3ff-4506-abde-d59625c85901`）

---

## 0. 最高原则与不可突破红线

1. **绝不从零造重型轮子（站在开源巨人肩膀上）**：
   - 网络发现、公钥直连、NAT 穿透、加密信道与大文件断点续传 → **`n0-computer/iroh`**（MIT / Apache-2.0）。
   - 离线跨端加密包 → **`age`**（`age-encryption.org/v1`，MIT / Apache-2.0）。
   - 异地零知识云备份（WebDAV / S3 / R2）→ **`Apache OpenDAL`**（Apache-2.0）。
   - 手机远控电脑真画面 → **`Apollo`（Sunshine 虚拟屏增强版）+ `Artemis / Moonlight`**（GPL-3.0，**外置伴侣联动**）。
   - 电脑反控手机画面 → **`scrcpy`**（Apache-2.0，**外置按需伴侣**）。
2. **许可证绝对洁净（License Hygiene）**：
   - `LumaBrowse`（MIT）源码内 **只允许直接链接 MIT / Apache-2.0 / BSD 依赖**（`iroh`, `iroh-blobs`, `age`, `opendal`）。
   - 所有 GPL / AGPL 工具（`Apollo`, `Mihomo` Windows 伴侣等）一律与现有 `yt-dlp.exe` / `FFmpeg` 一样，采用 **外部独立进程检测/唤起** 模式，绝不静态链接或拷贝源码进 `LumaBrowse`。
3. **双端既有架构零退化**：
   - **PocketChat 绝对红线**：
     - **原有 8 个本机浏览器环境（`slot 0..7`、`ProfileCatalog`、`ProfileActivity1..7`、`BrowserActivity$Profile1..7`）100% 保留原样不动！**
     - **严禁修改 `libpocket_core.so` 与 `rust-core-checksums.json`（23/23 Direct JNI 契约锁定）**；
     - 保持底部悬浮 Dock（5+1）结构不变、保持「✨ 工作台」默认 0 预装（新增互联/遥控小组件以官方 `.pcplugin` 形式按需安装）、严格通过 **16 KiB ELF 对齐**、**Release Lint 0/0** 与 **Android 15 `W^X`** 门禁。
   - **LumaBrowse 绝对红线**：
     - 严禁把现有 `127.0.0.1:17890` Control API 改为 `0.0.0.0` 对外暴露；
     - 保持 0 AntD、Win11 `Mica Alt` 三主题、千窗虚拟滚动（>150 FPS）、Windows DPAPI 磁盘零明文、5 大风控站全过与 `Observed foreground activations: 0` 静默测试纪律。

---

## 1. 整体开源拼装架构图

```mermaid
flowchart TB
    subgraph PC["LumaBrowse v3.2+ (Windows 11 · MIT)"]
        PC_Browser["浏览器空间 (3000 窗口 + 侧栏「手机互联」+ Ctrl+K 聚合手机标签)"]
        PC_Bento["工作台空间 (Bento「手机互联」砖块 + 传输队列远程代下 + 便签/网盘收藏同步)"]
        PC_Link["Device Link 引擎 (Rust: iroh 1.7 + iroh-blobs + age + opendal)"]
        PC_Proxy["ProxyBridge (支持经 Iroh 加密流为手机互通浏览器提供同 IP 出口)"]
        PC_Comp["外置开源伴侣 (Apollo 虚拟屏串流 · scrcpy 电脑控手机)"]
    end

    subgraph Transport["统一端到端加密通道 (Iroh QUIC + TLS 1.3 + Ed25519 NodeId)"]
        LAN["局域网直连 (mDNS 本地发现 · 毫秒级)"]
        WAN["外网自动 NAT 打洞 + 中继兜底 (出门 5G 照常连回家)"]
        OFF["离线兜底: .lpenv (标准 age 加密) / 可选 OpenDAL WebDAV·S3"]
    end

    subgraph Phone["PocketChat v4.5+ (Android · GPL-3.0)"]
        PH_Local["「本机环境」栏 (原 slot 0..7 · 100% 保留不动)"]
        PH_Synced["新增「电脑互通」栏 (独立 SyncedEnvironmentCatalog + 动态 CefriumProfile · 不限 8 个)"]
        PH_Bento["「✨ 工作台」按需 .pcplugin (电脑遥控 · 远程代下 · 隔空快传 · 便签/收藏同步)"]
        PH_Link["Device Link 引擎 (computer.iroh:iroh-android:2.0.0 + age / QrScanActivity)"]
        PH_Comp["外置伴侣联动 (Intent 一键唤起 Artemis / Moonlight 进入 Apollo 虚拟屏)"]
    end

    PC_Browser & PC_Bento --> PC_Link
    PC_Link <--> LAN & WAN & OFF
    LAN & WAN & OFF <--> PH_Link
    PH_Link --> PH_Synced & PH_Bento
    PC_Proxy -.->|"ALPN: /lumapocket/proxy/1 (100% 同出口 IP)"| PH_Synced
    PC_Comp -.->|"Apollo 凭证同步 + Intent 联动"| PH_Comp
```

---

## 2. 核心产品设计：手机「保留原窗口 + 新增电脑互通栏」

### 2.1 手机端「环境」页双栏结构（零破坏原 8 槽位）

- **UI 落点**：在 `HomeWorkbenchScreen.kt` 顶部标题下方增加极简双分段控制器（与现有 `CardModeToggle` 同源视觉）：
  - **`本机环境`**（默认选中）：完整保留现有 8 个槽位（`slot 0..7`）、原有分组/筛选/收藏/简洁详细切换，**零行为变化**。
  - **`电脑互通`**（未配对时显示清爽引导卡 + 「扫码连接电脑」主按钮；配对后显示电脑名称、在线/外网打洞/离线状态胶囊、一键同步按钮、以及从电脑同步过来的环境列表）。
- **底层隔离机制（动态突破 8 槽位限制）**：
  - 复用已核实的 Cefrium 能力：PocketChat 的 Chromium 158（`CefriumProfile.get(name)`）按目录隔离浏览器数据。
  - 新增完全独立的持久化与运行时层（不碰 `environment-catalog.db` 和 `Profiles.MAX = 8`）：
    - 数据库：`synced-environments.db`（`SyncedEnvironmentCatalog`，以 `syncUuid: String` 为主键，支持 1..100+ 个电脑同步环境，按需 LRU 清理本地未置顶缓存）。
    - 独立浏览器页：`SyncedBrowserActivity`（独立 `taskAffinity="local.pocketchat.pcbrowser"`，复用现有夸克级 `BrowserChromeCompose`、地址栏、标签墙、自定义网页工具与 1Password 式大字 2FA 快填卡）。
    - 独立目录隔离：`CefriumProfile.get("profile-pc-" + syncUuid)`，磁盘位于 `noBackupFilesDir/cefrium-browser/profile-pc-<syncUuid>`；删除/解除同步时仅清理 `profile-pc-<syncUuid>`，绝不触碰 `profile-env-*`。
    - 独立网络出口（双模自动切换）：
      1. **同 IP 隧道模式（默认 · 电脑在线时）**：手机 `CefriumProxyRelay` 将出站流量经 Iroh 专线流（ALPN `/lumapocket/proxy/1`）直连电脑 `LumaBrowse` 对应 `syncUuid` 的 `ProxyBridge` —— **电脑配什么住宅代理/系统代理，手机 100% 复用同一出口 IP**。
      2. **随身离线模式（电脑离线或用户手动切换）**：自动回退为随环境同步下来的加密 `HTTP/SOCKS5` 代理，或允许用户在「电脑互通」环境网络菜单一键临时借用手机本机 `Mihomo`（`4.3.2` FlClash 节点选择器）。

### 2.2 电脑端同步控制与防撞号接力（LumaBrowse）

- **主键引入**：在 `Profile` 结构体（`src-tauri/src/core/model.rs`）增加持久化字段：
  - `sync_uuid: String`（UUIDv4，旧环境启动迁移时懒补全，稳定永不变）
  - `sync_to_phone: bool`（是否同步到手机「电脑互通」栏，默认 `false`）
  - `sync_revision: u64`（每次可同步字段或 Cookie 变更单调递增）
  - `mobile_fingerprint: Option<serde_json::Value>`（原样透传保存手机端移动指纹画像，绝不与桌面 46 项 `fingerprint` 混写）
- **防撞号接力机制（Handoff Lease）**：
  - 手机点开「电脑互通」栏某环境时，先查电脑是否正在运行该窗口：
    - 若电脑运行中，弹窗提供一步选择：**「从电脑接力（拉取实时 CDP Cookie + 当前打开标签，并自动关闭电脑该窗）」** 或 **「仅镜像只读打开（提示同 Cookie 撞号风险）」**。
  - 电脑点开标记为 `handed_off`（最近由手机打开）的窗口时，顶部弹出非阻塞提示条：**「该环境刚在手机端使用，点击立即拉取手机最新 Cookie 与标签后再打开」**。
- **UI 极简落点（严格守护 `v3.1.0` 9/10 UI）**：
  - 侧栏 `系统与工具` 组新增 **「手机互联」**（连上显示绿点 + 设备名；点击进入互联中心，显示配对二维码、设备信任列表、一键勾选同步窗口、伴侣远控状态）。
  - `WindowsPage` 主表**不增加默认列**；已勾选同步的窗口在名称旁仅显示轻量手机小标；右键菜单与 `ProfileDetailDrawer` 新增 **「同步到手机 / 接力到手机」**。
  - `Ctrl+K` Raycast 面板直接聚合手机「电脑互通浏览器」当前打开的标签，回车一键在电脑对应窗口打开。
  - `DataPage → 备份与迁移` 标签页新增 **跨端加密包（`.lpenv` · 标准 `age` 格式）** 导出/导入与 Diff 预览。

---

## 3. 统一网络与线缆协议规范（`Iroh` + `age`）

### 3.1 依赖锁定与互操作硬校验（Phase 1 第一个必须跑通的 Spike）

| 端 | 核心依赖 | 版本（2026-12-25 实测已存在） | 注意事项 |
| :--- | :--- | :--- | :--- |
| 电脑 Rust | `iroh` | `1.7.0`（或与 `iroh-android:2.0.0` 实测线协议一致的 `1.x`） | 纯 Rust，兼容 `x86_64-pc-windows-gnu` |
| 电脑 Rust | `iroh-blobs` | `0.105.0`（对应 `iroh` 版本） | 用于大文件/视频/安装包 BLAKE3 断点续传 |
| 电脑 Rust | `age` | `0.13.0` | MIT/Apache-2.0，用于 `.lpenv` 离线加密包 |
| 电脑 Rust | `opendal` | `0.60.0`（Phase 3 启用 `services-webdav`, `services-s3`） | Apache-2.0，零知识云同步 |
| 手机 Android | `computer.iroh:iroh-android` | `2.0.0`（Maven Central 已有正式 AAR） | **必须首先验证**：① 16 KiB ELF 对齐；② `arm64-v8a` & `x86_64` ABI 齐全；③ 与电脑 Rust `iroh` 真实互通握手。若 `iroh-android:2.0.0` 不满足 16 KiB 或线协议版本不匹配，立即改用主机已装的 `aarch64-linux-android` + `x86_64-linux-android` 工具链编出独立薄壳 `liblumapocket_link.so`（带 `-Wl,-z,max-page-size=16384`，不动 `libpocket_core.so`）！ |

> [!CAUTION]
> **强制先跑“双端互通最小探针（Wire Smoke Test）”**
> 两边开始写大规模 UI 之前，必须先验证「Windows Rust `iroh` 进程 ↔ Android `iroh` 进程」在局域网直连和 relay 路径下能成功交换一条双向 RPC 消息。任何一方发现版本不兼容，立刻通过 `send_message` 上报总控协调锁定完全一致的 `iroh` 主次版本。

### 3.2 ALPN 协议路由表（单 Iroh Endpoint 复用全部能力）

所有互联流量共享每个设备唯一持久化的 Ed25519 `SecretKey`（电脑用 Windows DPAPI 加密存盘，手机用 `SecretStore` 加密存盘），通过 ALPN 严格隔离业务通道：

| ALPN 标识 | 所属阶段 | 协议语义 | 安全门禁 |
| :--- | :---: | :--- | :--- |
| `/lumapocket/pair/1` | Phase 1 | 首次扫码配对握手（校验 5 分钟有效一次性 `code` + 电脑端弹窗人工确认，加入信任公钥白名单） | 未配对设备**仅允许**访问此 ALPN，其它全部 ALPN 直接在 accept 阶段按 `remote_node_id` 拒绝！ |
| `/lumapocket/rpc/1` | Phase 1 | 长度前缀 UTF-8 JSON-RPC 2.0（环境同步、接力、Cookie/2FA 增量、便签/网盘收藏、远程代下、轻遥控、事件订阅） | 强制校验 `remote_node_id ∈ TrustedPeers`，单帧上限 `8 MiB` |
| `/lumapocket/proxy/1` | Phase 1 | 经 Iroh QUIC 双向流转发手机「电脑互通浏览器」的出站连接至电脑指定 `syncUuid` 的 `ProxyBridge` | 帧头携带 `{ "syncUuid", "host", "port" }`；仅允许访问已绑定且用户授权隧道的环境，拒绝内网回环探测（SSRF 防护） |
| `/iroh-bytes/4`（`iroh-blobs` 标准 ALPN） | Phase 2 | 手机下载中心 ↔ 电脑传输队列大文件快传、远程代下成品拉回、大体积离线包传输 | BLAKE3 内容寻址 + 断点续传；仅信任对端且需经 `/lumapocket/rpc/1` 发放一次性下载票据（Ticket） |

### 3.3 首次扫码配对二维码格式（直接复用 PocketChat `QrScanActivity`）

```text
lumapocket://pair/v2?node=<IrohNodeIdBase32>&code=<32字符一次性CSPRNG配对码>&relay=<UrlEncodedRelayUrl>&addrs=<逗号分隔局域网IP:Port提示>&name=<UrlEncoded主机名>&exp=<UnixSec>
```
- PocketChat 现有 `QrScanActivity.java` 扫到 `lumapocket://pair/v2` 前缀后，直接拉起配对确认弹窗，连接目标 `node`，经 `/lumapocket/pair/1` 提交一次性 `code` 与手机设备名；电脑端弹窗确认后双方落盘永久信任公钥。

---

## 4. 全量 JSON-RPC 接口与数据结构规范（`/lumapocket/rpc/1`）

### 4.1 帧封装
- 每个 QUIC 双向流承载 1 次 Request/Response（或多帧 Event 推送）：`[u32 BE length][UTF-8 JSON]`。
- Request：`{ "id": "req-1", "method": "<method>", "params": { ... } }`
- Response：`{ "id": "req-1", "ok": true, "result": { ... } }` 或 `{ "id": "req-1", "ok": false, "error": { "code": "...", "message": "..." } }`

### 4.2 标准化环境载荷（`SyncedEnvPayload` — 线上 RPC 与离线 `.lpenv` 共用！）

```json
{
  "schema": "lumapocket.env.v2",
  "syncUuid": "550e8400-e29b-41d4-a716-446655440000",
  "revision": 14,
  "updatedAtMs": 1798200000000,
  "identity": {
    "name": "美区运营主力-01",
    "group": "跨境主力",
    "note": "静态 US 住宅代理",
    "tags": ["US", "核心"],
    "color": 1,
    "favorite": true,
    "homeUrl": "https://example.com",
    "startupPages": ["https://example.com/dashboard"],
    "restoreTabs": true,
    "pageZoomPercent": 100
  },
  "fingerprints": {
    "sharedPolicy": {
      "timezoneMode": "custom",
      "timezone": "America/New_York",
      "languageMode": "custom",
      "languages": ["en-US", "en"],
      "geolocationMode": "prompt",
      "geo": { "latitude": 40.7128, "longitude": -74.006, "accuracy": 35 },
      "webrtcPolicy": "disabled",
      "doNotTrack": "default",
      "protections": { "canvas": true, "webgl": true, "audio": true, "clientRects": true }
    },
    "desktop": { "...": "LumaBrowse 46项 FingerprintConfig (手机端只原样透传，绝不覆盖/修改)" },
    "mobile": { "...": "PocketChat ChromiumFingerprintSpec (电脑端只原样透传，绝不覆盖/修改)" }
  },
  "cookies": [
    {
      "name": "session_id",
      "value": "...",
      "domain": "example.com",
      "hostOnly": false,
      "path": "/",
      "expires": 1829705980.0,
      "httpOnly": true,
      "secure": true,
      "sameSite": "lax"
    }
  ],
  "vault": [
    {
      "id": "b1c2d3e4-0001-4000-8000-000000000001",
      "title": "Example",
      "url": "https://example.com/login",
      "domain": "example.com",
      "username": "ops01@example.com",
      "password": "...",
      "totpSecret": "JBSWY3DPEHPK3PXP",
      "note": "主账号",
      "updatedAtMs": 1798199000000,
      "deleted": false
    }
  ],
  "bookmarks": [{ "title": "后台", "url": "https://example.com/dashboard" }],
  "network": {
    "preferPcTunnel": true,
    "fallbackMode": "standard",
    "standard": { "scheme": "socks5", "host": "203.0.113.10", "port": 1080, "username": "u", "password": "p" },
    "mihomo": null,
    "geoHint": { "countryCode": "US", "city": "New York", "timezone": "America/New_York", "lastExitIp": "203.0.113.10" }
  },
  "tabs": {
    "activeIndex": 0,
    "urls": ["https://example.com/dashboard"]
  }
}
```

**关键数据归一化硬规则（双端必须严格一致）**：
- **Cookie**：`sameSite` 统一小写 `lax | strict | none | unspecified`；`sameSite == "none"` 强制 `secure = true`；`hostOnly == true` 禁止前导 `.`；唯一键 `(name, cleanDomain.toLowerCase(), hostOnly, path)`；单环境上限 `2000` 条。
- **账号与 2FA**：`totpSecret` 统一提取并规范为大写无空格 Base32；冲突时**绝不静默丢密码**，保留新时间戳条目并把旧版本另存为 `（冲突副本）`；支持 `deleted: true` 墓碑防复活。
- **离线文件 `.lpenv`**：将 `{ "schema": "lumapocket.bundle.v2", "exportedAtMs": ..., "environments": [SyncedEnvPayload...] }` 经 gzip 压缩后，直接用标准 **`age`** 格式加密（支持口令 scrypt 或对端 X25519 公钥），无需自造加密头！

### 4.3 RPC 方法全表（分阶段启用）

| 阶段 | RPC Method | 方向 | 说明 |
| :---: | :--- | :---: | :--- |
| **P1** | `device.info` | 双向 | 返回设备名、App 版本、能力位图（`synced_browser`, `proxy_tunnel`, `vault_sync`, `remote_download`, `file_transfer`, `bento_sync`, `apollo_companion`, `scrcpy_companion`） |
| **P1** | `env.list` | 双向 | 列出已标记 `syncToPhone` 的电脑环境摘要（含 `syncUuid`, `revision`, `running`, `name`, `group`, `color`, `geoHint`, `activeUrls`） |
| **P1** | `env.pull` | 双向 | 按 `syncUuid` 与勾选模块（`cookies`/`vault`/`bookmarks`/`network`/`tabs`）拉取完整 `SyncedEnvPayload` |
| **P1** | `env.push` | 双向 | 推回最新 `SyncedEnvPayload`（带 `handoff: bool` 标记；返回合并 Diff 摘要，保留冲突副本） |
| **P1** | `env.handoff_acquire` | 双向 | 接力前通知对端暂停/关闭对应窗口并导出最新实时 CDP Cookie + 打开标签，防双端撞号 |
| **P1** | `vault.sync` | 双向 | 平台账号与 2FA 增量双向同步（支持全库同步，不仅限于已同步浏览器环境） |
| **P2** | `download.submit` | 手机 → 电脑 | 远程代下：提交 `{ kind: "video" | "cloud", rawText, syncUuid?, quality?, autoPullBack }`，直接入队 LumaBrowse `TransferQueue` |
| **P2** | `download.status` | 手机 → 电脑 | 查询电脑统一传输队列实时进度、速度、完成态与可拉回文件的 `iroh-blobs` Ticket |
| **P2** | `file.offer` | 双向 | 隔空快传：携带 `{ fileName, sizeBytes, mime, targetScope: "workbench" | syncUuid, blobTicket }`，对方确认或自动接收后经 `iroh-blobs` 断点续传落盘 |
| **P2** | `workbench.sync` | 双向 | Bento 工作台同步：桌面便签/待办（`StickyNote ↔ Memo`）、网盘收藏夹（`CloudBookmark`）、自定义网址工具卡（`web-tool`） |
| **P2** | `inbox.send` | 双向 | 剪贴板雷达 & 防串号定向投送：`{ scope: "clipboard" | syncUuid, kind: "url" | "text" | "totp", content, title }` |
| **P3** | `pc.control` | 手机 → 电脑 | 轻量无画面遥控：桥接 LumaBrowse 已有 Control API（列运行窗口/实时标签、关窗、热切代理、窗口网格排布、锁屏） |
| **P3** | `companion.apollo_info` | 手机 → 电脑 | 获取电脑 Apollo（Sunshine 虚拟屏）在线状态、局域网/直连地址、端口与配对引导状态，手机一键唤起 Artemis/Moonlight |
| **P3** | `events.subscribe` | 双向长流 | 实时推送事件（环境变更、接力提醒、远程代下完成、新隔空文件、定向链接到达） |

---

## 5. 外置开源伴侣联动规范（Phase 3 · 零造轮子、零许可污染）

### 5.1 手机远控电脑桌面：`Apollo`（Windows）+ `Artemis / Moonlight`（Android）
- **电脑端 `LumaBrowse`**（MIT 洁净）：
  - 在「手机互联」设置与工作台新增 **「桌面远控伴侣（Apollo）」** 卡片（完全复用 `yt-dlp / FFmpeg` 外置工具的检测交互范式）：
  - 自动探测本机是否已安装/运行 Apollo（默认配置与状态端口探测），未装时提供官方 GitHub Release 直达链接与一键配置指引（推荐启用 SudoVDA 自动按手机分辨率建虚拟屏）。
  - 经 Iroh RPC `companion.apollo_info` 安全告知手机当前可达地址（支持局域网 IP + 经 Iroh/局域网端口映射信息）与配置好的应用入口（如“完整虚拟桌面”、“仅 LumaBrowse 窗口”）。
- **手机端 `PocketChat`**（GPL-3.0）：
  - 在「✨ 工作台」组件市场新增官方轻量 `.pcplugin`：**「电脑桌面远控」**（默认 0 预装，用户按需安装到 Bento 画布）：
  - 顶部区域显示电脑运行中窗口速控（无画面极速遥控，直调 `pc.control`）；
  - 主按钮 **「连接虚拟桌面（Artemis / Moonlight）」**：检测手机是否安装 `Artemis` / `Moonlight`（包名自动探测），已装直接通过 Android Intent 拉起连接；未装弹出清爽引导直达官方开源下载页。

### 5.2 电脑反控手机：`scrcpy`（Apache-2.0）
- **电脑端 `LumaBrowse`**：
  - 工作台「手机互联」砖块提供可选 **「投屏控制手机（scrcpy）」** 按钮：像 `yt-dlp.exe` 一样支持一键从官方 GitHub Release 下载/检测 `scrcpy.exe` + `adb.exe`，自动发现 USB 或无线调试设备并 `CREATE_NO_WINDOW` 启动，直接键鼠控 OPPO 手机。

### 5.3 异地零知识云同步（Phase 3 可选）：`Apache OpenDAL` + `age`
- 电脑端直接引入 `opendal`（`services-webdav`, `services-s3`）+ `age`，支持将环境/2FA/便签加密增量块同步至用户自带的 WebDAV（坚果云/Alist/NAS）或 Cloudflare R2 / S3；手机端用统一 `age` 密钥同步解密，服务端全程零明文。

---

## 6. 分阶段实施排期与总控验收硬门禁

> 每阶段双端并行开发完成后，均由**总控窗口（`ccc9def1`）执行跨端真机/实测联调验收 + 独立视觉盲审**，通过后同步放行双方版本发布！

| 阶段 | 电脑端版本 | 手机端版本 | 必达交付物 | 总控硬验收门禁（缺一不可） |
| :--- | :--- | :--- | :--- | :--- |
| **Phase 1：骨架 + 电脑互通浏览器 + 2FA 同步** | **`LumaBrowse v3.2.0`** | **`PocketChat v4.5.0`** | 1. 双端 `Iroh` 节点 + `QrScanActivity` 扫码永久公钥配对（LAN 直连 + WAN 打洞）<br>2. 手机「环境」页上线 **「本机环境｜电脑互通」** 双栏（原 8 槽位零改动，新栏动态 `CefriumProfile` 不限数量）<br>3. 电脑侧栏「手机互联」中心 + 勾选同步 + 防撞号接力（Cookie/书签/标签/账号2FA）<br>4. 经 Iroh `/lumapocket/proxy/1` 复用电脑 `ProxyBridge` 实现双端 100% 同出口 IP<br>5. 标准 `age` 离线 `.lpenv` 双端无损互导 | • 实跑 **Windows ↔ Android 真实 Iroh 握手 + RPC 闭环测试**<br>• 电脑导出含 Cookie+2FA+代理的 `.lpenv` → 手机导入成功且原 8 槽位零受影响；回传后电脑 46 项指纹 0 字节改动<br>• 同 Wi-Fi 下手机「电脑互通浏览器」经 Iroh 走电脑代理出口 IP 验证 100% 一致<br>• 双方原有全部门禁 100% 绿灯（LumaBrowse 41+ 单测/0 AntD/0 抢焦点；PocketChat 16 KiB/Release Lint 0/0/23/23 JNI 未改动/模拟器实拍盲审 PASS） |
| **Phase 2：工作台大互通（代下 / 快传 / Bento）** | **`LumaBrowse v3.3.0`** | **`PocketChat v4.6.0`** | 1. 手机剪贴板雷达 & 插件一键 **「交给电脑高速代下」**（接入电脑 `yt-dlp` / 17 家网盘队列 + 手机实时看进度）<br>2. 基于 `iroh-blobs` 的 **下载中心 ↔ 电脑传输队列双向隔空快传**（断点续传 + BLAKE3 校验 + 支持按环境隔离）<br>3. Bento **便签待办 / 网盘收藏夹 / 自定义工具卡** 双向同步<br>4. 剪贴板雷达 & 夸克地址栏跨端链接胶囊 + 防串号环境定向投送<br>5. 电脑 `Ctrl+K` 聚合手机「电脑互通浏览器」实时标签 | • 手机下发一条真实链接到电脑下载完成后，经 `iroh-blobs` 拉回手机下载中心，SHA-256 100% 一致<br>• 手机与电脑便签、网盘收藏双向同步冲突不丢数据<br>• 定向投送链接至某 `syncUuid` 时不写入系统全局剪贴板 |
| **Phase 3：远控伴侣联动 + 零知识云备份** | **`LumaBrowse v3.4.0`** | **`PocketChat v4.7.0`** | 1. `Apollo + Artemis/Moonlight` 伴侣检测、配置引导与手机 Bento `.pcplugin` 一键唤起 + 无画面轻量遥控（直调 `Control API`）<br>2. `LumaBrowse` 工作台接入 `scrcpy`（Apache-2.0）一键投屏控手机<br>3. `Apache OpenDAL` + `age` 零知识 WebDAV/S3 异地同步（可选开关） | • LumaBrowse 依赖审计 0 GPL/AGPL 源码静态引入<br>• 手机 Bento 遥控卡片实时列/停电脑窗口实测通过<br>• Apollo / scrcpy 伴侣探测与唤起路径实测验证 + 盲审 0 P0 / 0 P1 |
