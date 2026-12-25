# Security Policy

## Supported Versions

Security fixes, anti-fingerprint hardening, and Chromium/Rust core updates are actively delivered on the **`4.x` (Android 12+ / Chromium 158)** release line:

| Version | Status | Notes |
| --- | --- | --- |
| `4.x` (Chromium 158, Android 12+ / API 31+) | :white_check_mark: **Active** | Current Jetpack Compose + Glasmio + Rust Core 2.0 line (`4.3.3` latest) |
| `2.2.x – 3.x` (Legacy Chromium 158) | :warning: **Superseded** | Direct in-place upgrade to `4.x` supported with identical release signing key |
| `<= 2.1.20` (Legacy GeckoView) | :x: **Archived** | Historical source preserved under git tags (`archive-main-1.5.23`) |

## Reporting a Vulnerability

If you discover a security or privacy issue (such as proxy/DNS route leakage, cross-environment storage leakage, vault/autofill origin bypass, update signature bypass, or sensitive data exposure in logs/exports):

1. **Do not post unredacted proxy credentials, subscription URLs, cookies, vault secrets, or personal IP addresses** in public issues.
2. Open a GitHub Issue using the Bug Report template with **sanitized** details (use in-app **设置 → 高级与关于 → 导出诊断报告**, which automatically scrubs proxy URLs, Bearer tokens, cookies, passwords, and IPv4 addresses via `DiagnosticSanitizer`).
3. For sensitive findings that require coordinated disclosure, contact the repository maintainer directly via GitHub before publishing exploit details.

## Security & Privacy Guarantees

- **Fail-closed routing**: Network requests for an environment remain paused until its configured route and fingerprint surface are confirmed; forced remote proxy DNS (`#FixedExit`) and per-environment encrypted DoH prevent local resolver leaks.
- **Multi-process per-environment isolation**: Each of up to 8 environments runs with an isolated `CefriumProfile` directory, independent cookie jar, independent encrypted network configuration, and independent AndroidKeyStore `AES-256-GCM` vault file.
- **Hardened Vault & Autofill**:
  - Both Password Vault and Credential Editor sheets unconditionally enforce `WindowManager.LayoutParams.FLAG_SECURE` to block screenshots and recents capture.
  - 1-tap autofill re-verifies the active tab, navigation generation, canonical HTTPS origin, and Rust Core `vaultOriginMatches` right before injecting credentials, preventing cross-origin or navigation-race autofill.
  - Strict vault read errors fail closed and never silently overwrite encrypted credentials; `.pcenv` v1/v2 migration packages are encrypted with `PBKDF2 + AES-256-GCM`.
- **Verified updates**: In-app updates strictly enforce official HTTPS release URLs, full SHA-256 verification, and matching release signing certificate SHA-256 (`f0afa2ef2b9ac68020b374276318b12d2bb4de65d2a3b788194de551356b9434`) before presenting installation.
- **Zero secrets in git**: Signing keystores, passwords, real proxy subscriptions, personal IPs, and session cookies are never committed to this repository.
