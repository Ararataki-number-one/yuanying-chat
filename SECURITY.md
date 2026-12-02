# Security Policy

## Supported Versions

Security fixes and network/fingerprint hardening are provided on the latest stable Chromium 158 (`2.2.x`) release line:

| Version | Supported |
| --- | --- |
| `2.2.x` (Chromium 158) | :white_check_mark: Active |
| `<= 2.1.20` (Legacy GeckoView) | :x: Archived |

## Reporting a Vulnerability

If you discover a security issue (such as proxy/DNS route leakage, cross-environment storage leakage, update signature bypass, or sensitive data exposure in logs/exports):

1. **Do not post unredacted proxy credentials, subscription URLs, cookies, or personal IP addresses** in public issues.
2. Open a GitHub Issue using the Bug Report template with **sanitized** details (you can use the in-app **设置 → 导出诊断报告** feature, which automatically scrubs proxy URLs, Bearer tokens, cookies, passwords, and IPv4 addresses via `DiagnosticSanitizer`).
3. For sensitive reports that should not be disclosed publicly yet, contact the repository maintainer directly via GitHub before sharing exploit details.

## Security & Privacy Guarantees

- **Fail-closed routing**: Network requests for an environment remain paused until its configured route and fingerprint surface are confirmed.
- **Per-environment isolation**: Each environment uses an isolated `CefriumProfile` directory, independent cookie jar, and independent encrypted network preferences.
- **Verified updates**: In-app updates strictly enforce official HTTPS release URLs, full SHA-256 verification, and matching release signing certificate SHA-256 before presenting installation.
- **No secrets in git**: Signing keystores, passwords, user subscriptions, and session cookies are never committed to this repository.
