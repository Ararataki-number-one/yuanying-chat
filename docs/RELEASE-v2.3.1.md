## 更新说明

- **单环境实时 DNS 防泄漏检测（双入口闭环）**：
  - 在「浏览器菜单 → DNS 防泄漏与 DoH 检测」与「网络中心 → 窗口更多操作 → DNS 防泄漏与 DoH 检测」新增实时体检面板。
  - 所有检测探针与 DoH 测速严格经由当前环境的独立 `Proxy / Network` 通道发出，支持多路 `bash.ws` 探测与 `edns.ip-api.com` 自动兜底，实时列出出口解析节点、ASN、国家/地区与 RFC-8484 加密 DoH 往返延时，自动判定「安全 / 警告 / 疑似泄露」，并支持一键复制脱敏诊断报告。
- **单环境自定义加密 DoH 与强制代理远端解析 DNS**：
  - 支持按环境独立选择 **自动国际隐私 DoH / Cloudflare / Google / Quad9 / 自定义 HTTPS DoH**，内置严格 URL 校验（拒绝明文 `http://`、内嵌凭据、`localhost` 与私网 IP，防止 SSRF 与明文降级）。
  - 新增「**强制经由代理远端解析 DNS**」开关，由 Mihomo 内核直接接管当前环境 `dns.nameserver` 并锚定 `#FixedExit` 远端解析，防止代理场景下本地运营商 DNS 泄露。
  - 默认内置 DoH 解析列表升级为国际隐私节点优先（Cloudflare / Google / Quad9），同时保留按环境跨进程持久化隔离。
- **Android 15 高强度实战压测与稳定性验证**：
  - 完成 Sannysoft / Cloudflare 高风控站点验证、5 并发标签底栏滑切、低内存 `onTrimMemory` 主动回收、高频横竖屏翻转、多环境 Cookie 与 DoH 零串号、`FLAG_SECURE` 防截屏及深度 Doze 休眠唤醒全套压测，全程 0 崩溃 / 0 ANR。
- **开源信任包与 Obtainium 一键订阅**：
  - 正式确立 **GNU GPL-3.0** 开源许可（`LICENSE`），新增英文项目说明（`README_EN.md`）与 [Obtainium](https://github.com/ImranR98/Obtainium) 一键更新订阅配置（`docs/obtainium-config.json`）。

## 从 2.3.0 / 2.2.13 升级

ARM64 正式安装包沿用原正式版签名，可直接覆盖安装。原有环境、登录会话、Cookie、网络配置、DoH 策略、指纹设置、拦截白名单、网页缩放、网页语言与下载记录均会保留。若你当前已安装 2.3.0，推荐直接在应用内“检查更新”，客户端智能复用下载可自动复用本机约 120 MB 未变更内核库（复用率 >94%），实际仅需下载约 7 MB 即可完成全包拼装与校验。
