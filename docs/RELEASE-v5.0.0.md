# PocketChat / 元婴期院士 v5.0.0-chromium (versionCode 196) — 指纹防关联 2.0 升级

## 核心升级

- **官方 Chromium 11 字符动态 GREASE 全链路贯通**：将 `ChromiumFingerprintRuntime.java`（5 处）与 `chromium-fingerprint.js` 中硬编码的 `Not;A=Brand` / `24` 替换为与 Chromium 官方源码（`components/embedder_support/user_agent_utils.cc`）逐字节一致的 11 字符动态 GREASE 与三槽排列算法，统一覆盖 HTTP `Sec-CH-UA`、CDP `Emulation.setUserAgentOverride`、主页面 `navigator.userAgentData`、同步空白 `iframe` 与 Blob `Worker` / `SharedWorker`。
- **空白 `iframe` 与 `Worker` 跨 Realm 泄漏封堵**：
  - 在 `patchSubRealm()` 空白 `iframe` 补齐 `NavigatorUAData`（`brands`/`fullVersionList`/`toJSON`/`getHighEntropyValues`）、WebGPU `GPUAdapter.info`/`requestAdapterInfo`、`AudioBuffer` 与 4 项 `AnalyserNode` 音频保护、`Element`/`Range` `ClientRects`（保留 `0x0` 隐藏元素）及 `Intl`/`Date` 时区与语言一致对齐。
  - 在 `Worker` / `SharedWorker` 补齐 `Intl` 全家桶与跨时区/跨 DST `Date.prototype` 对齐；升级 `DeviceProfileCatalog` WebGPU 架构/描述精度，并强化实机自检探针（保留全部 64 项原有观测字段与 Google Auth 零干预豁免）。
- **`pocket-core` Rust 指纹核心 2.0 同步升级**：将预设升级至 `Chrome/158`，新增系统任务栏保留 `avail_height`、完整 `Intl`/`Date` 跨 DST 与非整小时时区偏移一致修复及 WebGL 读回缓冲区边界防护；100% 锁定 `191/191` 动态导出符号、`31/31` UniFFI 校验和与 `23/23` Direct JNI 签名（`121/121` Rust 单测 + `15/15` JS 单测 + 盘上 JNI 基准 `p50=0.232 ms`）。
- **R8 / DEX 深度审计归档**：完成 `computer.iroh:iroh-android:2.0.0` 全类表与 JNA 418 项直接注册原生方法审计（见 `docs/R8-DEX-AUDIT-v5.0.0.md`），确认维持现有安全规则以保障 P2P 互联零回归。

## 兼容与门禁

- 沿用原正式版签名证书（`f0afa2ef...`）与 16 KiB ELF 页对齐，支持直接覆盖升级，保留原有 8 个本机浏览器槽位、网页会话、代理线路、书签下载与独立晚点名配置；零 UI 视觉变动、零 `wave3.json` 受保护文件修改、Release Lint `0/0`、三编码私有路径 `0` 命中。
