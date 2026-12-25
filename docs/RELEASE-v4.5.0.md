# PocketChat Android v4.5.0（LumaBrowse × PocketChat 双端互联 Phase 1）

## 核心升级

- **Iroh 1.7 端到端加密双端互联引擎**：集成 `computer.iroh:iroh-android:2.0.0`（QUIC + TLS 1.3 + Ed25519 互信公钥），支持 `QrScanActivity` 扫码与粘贴 `lumapocket://pair/v2` 一次性配对链接；未配对设备访问 `/lumapocket/rpc/1` 与 `/lumapocket/proxy/1` 均在握手层以 `403` 直接拒绝。
- **首页「本机环境｜电脑互通」双栏隔离**：
  - 原有 **8 个本机环境槽位（`slot 0..7`、`ProfileCatalog`、`BrowserActivity$Profile1..7`、`NetworkTransportService`）100% 保留原样不动**；
  - 新增独立「电脑互通」栏（`synced-environments.db` + `SyncedBrowserActivity` + 动态 `CefriumProfile.get("profile-pc-<syncUuid>")`），突破 8 槽位限制且完全隔离。
- **电脑同 IP 代理隧道 + 防撞号接力**：
  - 默认经 Iroh `/lumapocket/proxy/1` 复用 Windows 电脑 `LumaBrowse` 对应环境的 `ProxyBridge`，实现手机与电脑 100% 同出口 IP；支持自动/手动回退至独立同步代理（HTTP/SOCKS5）；
  - 检测到电脑端正在运行该环境时，自动弹出防撞号接力确认（拉取最新实时 CDP Cookie 与打开标签并关闭电脑窗，或仅镜像只读打开）。
- **2FA 账号库同步与标准 `age` 离线跨端包（`.lpenv`）**：
  - 支持冲突自动保留 `（冲突副本）` 与墓碑防复活，内置 `FLAG_SECURE` 实时 6 位 2FA 查看复制；
  - 「设置 → 环境备份与跨端迁移」新增标准 `age-encryption.org/v1`（`scrypt` + `ChaCha20-Poly1305`）`.lpenv` 导出与差异预览导入，完整保留桌面 46 项指纹原样不动，兼容既有 `.pcenv` / `.pocketcfg`。

## 工程红线与门禁核验

- `libpocket_core.so` 与 `rust-core-checksums.json`（23/23 Direct JNI）零改动；`libmihomo.so` 零改动；
- 全部 `.so`（含 `libiroh_ffi.so`、`libjnidispatch.so`）通过 16 KiB ELF 对齐与 `zipalign -c -P 16 4`；
- Release Lint `0 errors, 0 warnings`，SFCompose 图标零缺失，Android 15 模拟器全套实拍零崩溃。
