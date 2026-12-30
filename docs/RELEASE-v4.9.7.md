# PocketChat 4.9.7-chromium (versionCode 193)

## 核心新增：晚点名自动签到（校内 / 校外随时随地 · 手机独立执行 + 电脑加密互通）

- **手机端原生晚点名引擎（零外部依赖、零 `.so`/Manifest 改动）**：新增 `RollCallCrypto` / `RollCallModel` / `RollCallClient` / `RollCallAuth`（协议参考 MIT 开源项目 `Mahiroa/fzu-auto-checkin`），支持 AES-128-CBC 参数加密、双重百分号编码、SSO 密码加密与 `Csrf-Key` / `Csrf-Value` 短信接口鉴权。
- **校外任意网络可用（4G / 5G / Wi-Fi）**：统一身份认证登录遇校外 IP 自动进入 6 位短信二次验证（发送验证码 + 冷却倒计时 + 校验换票），同时支持浏览器 Cookie（4 种格式）换票与手动粘贴晚点名 Token。
- **内置免 Key 高德 GCJ-02 交互地图选点**：新增 `RollCallMapHelper` 与 `RollCallMapPickerSheet`，支持高德街道/卫星瓦片（自动降级 OSM 并换算 GCJ-02）、拖动缩放单击落点、校区快捷定位与 4 规则幂等地点文案规范化。
- **后台无人值守自动定时签到（电脑关机也能签）**：新增 `RollCallStore`（Android Keystore `SecretStore` 加密落盘，绝不明文存密码/Token）与 `RollCallScheduler`（按北京时间 UTC+8 复用系统持久化 `JobScheduler` / `AppUpdateJob` 调度，支持开机/重启自动恢复、时间窗、多档时刻、随机抖动、假期跳过区间、本机系统通知及 Server酱 / PushPlus / Bark / 企业微信推送）；保持启动主线程零新增加密/磁盘 I/O。
- **双端 Iroh QUIC P2P 加密联动**：与桌面端 `lulu浏览器 v5.6.0` 打通 `rollcall.get_status` / `rollcall.sync_config` / `rollcall.trigger`，支持手机⇄电脑一键加密互同步凭据、Token、坐标与调度计划，并可远程触发校内电脑预检或签到；入口位于「设置 → 晚点名自动签到」及「设备互联」弹窗。
