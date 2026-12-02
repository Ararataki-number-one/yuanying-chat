# PocketChat (Yuanying Chat / 元婴期院士)

**English** | [简体中文](README.md)

[![Latest Release](https://img.shields.io/github/v/release/Ararataki-number-one/yuanying-chat?label=Latest%20Release&color=0067d8)](https://github.com/Ararataki-number-one/yuanying-chat/releases/latest)
[![Host Regression CI](https://github.com/Ararataki-number-one/yuanying-chat/actions/workflows/host-regression.yml/badge.svg?branch=main)](https://github.com/Ararataki-number-one/yuanying-chat/actions/workflows/host-regression.yml)
[![License: GPL-3.0](https://img.shields.io/badge/License-GPL--3.0-15804e)](LICENSE)
![Android](https://img.shields.io/badge/Android-8.0%2B%20(API%2026%2B)-34d38b)
![Engine](https://img.shields.io/badge/Engine-Chromium%20158%20(Cefrium%200.22.0)-111827)

**PocketChat (Yuanying Chat)** is an open-source, multi-environment Android privacy & anti-detect browser built on an **embedded standalone Chromium 158 (Cefrium 0.22.0)** engine — completely independent of Android System WebView. Each environment runs with its own isolated `CefriumProfile` storage directory, per-environment Mihomo proxy/DoH routing, Cookie JSON/Netscape migration, native Biometric App Lock, and a **16-item live in-page fingerprint self-test**.

- [Download Latest Signed APK (Android ARM64)](https://github.com/Ararataki-number-one/yuanying-chat/releases/latest)
- [In-App Update Feed (`app-updates/latest.json`)](https://raw.githubusercontent.com/Ararataki-number-one/yuanying-chat/app-updates/latest.json)
- [Obtainium One-Click Tracking Config](docs/obtainium-config.json)

---

## Screenshots

> Captured directly from signed Release builds running on Android 15 (zero personal IPs or account data).

<table>
  <tr>
    <td align="center" width="20%">
      <img src="docs/screenshots/01-onboarding.png" alt="15-Second First-Run Onboarding" width="180" /><br />
      <sub><b>15s First-Run Onboarding</b><br />1-tap direct launch or proxy setup</sub>
    </td>
    <td align="center" width="20%">
      <img src="docs/screenshots/02-fingerprint-report.png" alt="17-Item Live Fingerprint Self-Test" width="180" /><br />
      <sub><b>17-Item Live Audit</b><br />WebRTC ICE + Geolocation sync</sub>
    </td>
    <td align="center" width="20%">
      <img src="docs/screenshots/03-cookie-manager.png" alt="Per-Environment Cookie Import/Export" width="180" /><br />
      <sub><b>Cookie JSON / Netscape I/O</b><br />Native profile store w/ HttpOnly</sub>
    </td>
    <td align="center" width="20%">
      <img src="docs/screenshots/04-app-lock.png" alt="Biometric App Lock & FLAG_SECURE" width="180" /><br />
      <sub><b>Biometric Lock & Privacy</b><br />BiometricPrompt + FLAG_SECURE</sub>
    </td>
    <td align="center" width="20%">
      <img src="docs/screenshots/05-dns-leak-doh.png" alt="Live DNS Leak Test & Custom DoH" width="180" /><br />
      <sub><b>DNS Leak Test & DoH</b><br />Live probes + Force Remote DNS</sub>
    </td>
  </tr>
</table>

---

## Key Features

| Area | Capabilities |
| --- | --- |
| **Standalone Chromium 158 & Isolation** | Embedded Chromium 158 (zero System WebView dependency) with native `1080px` desktop viewport (instant mobile toggle). Up to **8 isolated environments**, each with its own `CefriumProfile` storage, cookies, history, bookmarks, zoom, languages, and encrypted network profile. Includes **15-second onboarding**, **1-tap environment cloning**, and **Android Pinned Home Screen Shortcuts**. |
| **Per-Env Password Vault & 2FA (TOTP)** | Hardware-backed AndroidKeyStore `AES-256-GCM` credentials isolated per environment + built-in **RFC 6238 TOTP** (`otpauth://` & Base32) with live ticking countdown, **1-tap safe autofill** (React/Vue compatible), and BiometricPrompt gate — zero cross-account mix-ups. |
| **`.pcenv` Encrypted Migration & Cookies** | Export/import full encrypted `.pcenv` bundles (`PBKDF2 210,000 + AES-256-GCM + GZIP`) with selectable fingerprints, DoH/proxy, cookies, bookmarks, tracker whitelist, and optional vault. Plus native `CefriumProfile` **Chrome Cookie-Editor / AdsPower JSON & Netscape `.txt`** bidirectional I/O. |
| **Biometric App Lock & Privacy Shield** | Native Android `BiometricPrompt` (fingerprint/face) + device credential fallback (API 26–28 via `KeyguardManager`) with **Immediate / 30s / 5m** background timeout policies and clock-rollback safety. Global `FLAG_SECURE` toggle blocks screenshots and hides app content in Recents. |
| **Fail-Closed Per-Env Routing & DNS Leak Protection** | Dedicated Mihomo network process binding each environment to proxy subscriptions, HTTP/SOCKS5 proxies, or system direct/VPN (fail-closed). Includes batch latency scanning, 1-tap fastest-entry switch, **live DNS Leak Test**, **Force Remote Proxy DNS (`#FixedExit`)**, and **per-env encrypted DoH** (Auto International / Cloudflare / Google / Quad9 / Custom HTTPS DoH). |
| **Multi-OS Desktop Profiles & 17-Item Live Audit** | Coherent **Windows 11 / macOS 14 / Linux / Android** profiles with native CDP UA, 3-brand UA-CH, timezone, multi-language `Accept-Language`/`Intl`, **exit-city / custom fixed Geolocation CDP sync**, physical screen metrics, and CPU cores. Includes desktop 5-plugin PDF `PluginArray`, `ontouchstart` suppression, `pointer`/`hover` media query parity, WebGL/WebGPU alignment, **on-demand live WebRTC STUN/ICE leak probe**, Canvas/`TextMetrics` + cross-`iframe` consistency, Audio/`AnalyserNode`, Element/Range `ClientRects`, blank `iframe` guard, same-origin/Blob `Worker` parity, controlled `ServiceWorker` isolation, and non-constructible ES6 `toString` stealth. |
| **Flagship Mobile UX & Performance** | Full-dock horizontal swipe tab switching with frosted glass HUD, pull-to-refresh, landscape/tablet/foldable & fullscreen video auto-rotation, LRU background tab hibernation, `onTrimMemory` adaptive shedding, optional per-env `O(1)` tracker blocker (107 curated third-party domains), and **94%+ ZIP-reuse in-app delta updates** (`~7.4 MB` typical upgrade download for a `127.5 MB` APK). |

---

## External Detector Audit & Honest Boundaries

Tested directly on signed Android 15 Release builds:

- **CreepJS**: Windows 11 desktop profile aligns `SharedWorkerGlobalScope` 100% with the main thread (`Google Chrome 158`, `Win32`, `cores/ram`, timezone; zero `ServiceWorker` Android/`Cefrium/1.0` leakage), `plugins (5)` / `mimeTypes (2)`, `touch: false`, `screen === CSS @media screen query`, zero solid-canvas `rgba noise`, and `like headless` reduced from `31%` to `13%`.
- **BrowserScan**: **`90%` browser fingerprint authenticity**, `Bot Detection: No`, `Proxy: No`, with IP/JS timezone, languages, screen resolution, 5 PDF plugins, and unmasked desktop GPU all green. (The two `-5%` items are transparently documented: BrowserScan's feature table currently caps at Chrome 157 while our engine is real Chromium 158; and active Canvas pixel micro-perturbation can be toggled off per environment when preferred.)
- **BrowserLeaks WebGL**: Accurately reports the selected desktop GPU `Unmasked Vendor / Renderer` and WebGL 2 capabilities.
- **Native Engine Boundaries**: TLS/HTTP2 use the genuine embedded Chromium 158 stack; system font enumeration and `AudioWorklet` remain at native OS/engine boundaries.

---

## Track Updates via Obtainium

You can track and install signed ARM64 Chromium releases automatically with [Obtainium](https://github.com/ImranR98/Obtainium):

1. Open **Obtainium → Import / Export → Obtainium Import**, or add `https://github.com/Ararataki-number-one/yuanying-chat` directly.
2. Or copy the JSON from [docs/obtainium-config.json](docs/obtainium-config.json) (pre-configured with `PocketChat-.*-chromium-arm64\.apk$` and `v([0-9]+\.[0-9]+\.[0-9]+)-chromium` version extraction).
3. Already installed? PocketChat's built-in **In-App Updater** automatically reuses `>94%` of unchanged native libraries (`>120 MB`), downloading only `~7.4 MB` per update with full SHA-256 and signing-certificate verification.

---

## Build & Host Regression Tests

Run the pure-JVM host regression suite without an Android emulator (also enforced in [host-regression.yml](.github/workflows/host-regression.yml)):

```powershell
# Pure-JVM regression + Debug/Release (R8) build + Lint + Release DryRun
powershell -ExecutionPolicy Bypass -File tools/run-core-smoke.ps1
```

More build details: [docs/BUILD.md](docs/BUILD.md) · [docs/APP-UPDATES.md](docs/APP-UPDATES.md).

---

## Security & License

- **License**: Licensed under the **GNU General Public License v3.0 (GPL-3.0)** — see [LICENSE](LICENSE).
- **Third-Party Notices**: Retained in [third-party/README.md](third-party/README.md) (including Mihomo GPL-3.0, Cefrium LGPL-3.0-or-later, and SnakeYAML Apache-2.0).
- **Security Policy**: Vulnerability reporting and secret-handling practices are documented in [SECURITY.md](SECURITY.md).
