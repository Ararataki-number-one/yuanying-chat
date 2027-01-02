# PocketChat (Yuanying Chat / 元婴期院士)

**English** | [简体中文](README.md)

[![Latest Release](https://img.shields.io/github/v/release/Ararataki-number-one/yuanying-chat?label=Latest%20Release&color=0062cc)](https://github.com/Ararataki-number-one/yuanying-chat/releases/latest)
[![Host Regression CI](https://github.com/Ararataki-number-one/yuanying-chat/actions/workflows/host-regression.yml/badge.svg?branch=main)](https://github.com/Ararataki-number-one/yuanying-chat/actions/workflows/host-regression.yml)
[![License: GPL-3.0](https://img.shields.io/badge/License-GPL--3.0-15804e)](LICENSE)
![Android](https://img.shields.io/badge/Android-12%2B%20(API%2031%2B)-34d38b)
![Engine](https://img.shields.io/badge/Engine-Chromium%20158%20(Cefrium%200.22.0)-111827)
![UI](https://img.shields.io/badge/UI-Compose%20%2B%20Liquid%20Glass-8c4918)
![Core](https://img.shields.io/badge/Core-Rust%202.0%20(23%20JNI)-b45309)

**PocketChat (Yuanying Chat)** is an open-source, multi-environment Android (12+) privacy & anti-detect browser powered by an **embedded standalone Chromium 158 (Cefrium 0.22.0)** engine, a **Rust Core 2.0 native layer**, and a **Jetpack Compose + Glasmio Liquid Glass** interface. Completely independent of Android System WebView, each of up to 8 environments runs with its own isolated `CefriumProfile` directory, per-environment Mihomo proxy/DoH routing, 18-item live fingerprint audit, 1Password-style quick Vault & live 2FA card, and time-grouped Downloads manager.

## PocketChat 5.0.4 (200)

Eliminates lag, loading-spinner flashes, and frame drops when switching into the Network tab: persists an immutable off-thread NetworkDisplaySnapshot for instant Frame-0 rendering, isolates header menu anchor bounds from the 350ms tab transition to stop per-frame full-page recomposition, adds idle prewarming with post-transition silent refresh, caches AndroidKeyStore SecretKey handles, deduplicates 4x per-slot network decryptions, eliminates read-only share-head fsyncs, and precompiles NodeRegion/NetworkCountryHint regexes (58/58 skippable core composables).

Signed with the original production certificate for direct in-place upgrades while preserving all eight local browser slots, sessions, network configs, and downloads. Choose ARM64 for most Android phones; the in-app update feed remains ARM64, and x86_64 devices can download the separate APK below.

- [Download 5.0.4 Signed APK (Android ARM64)](https://github.com/Ararataki-number-one/yuanying-chat/releases/download/v5.0.4-chromium/PocketChat-5.0.4-chromium-arm64.apk)
- [Download 5.0.4 Signed APK (Android x86_64)](https://github.com/Ararataki-number-one/yuanying-chat/releases/download/v5.0.4-chromium/PocketChat-5.0.4-chromium-x86_64.apk)
- [SHA-256 Checksums](https://github.com/Ararataki-number-one/yuanying-chat/releases/download/v5.0.4-chromium/SHA256SUMS.txt)
- [Release Notes & Verification](https://github.com/Ararataki-number-one/yuanying-chat/releases/tag/v5.0.4-chromium)
- [In-App Update Feed](https://raw.githubusercontent.com/Ararataki-number-one/yuanying-chat/app-updates/latest.json)
- [Obtainium One-Click Tracking Config](docs/obtainium-config.json)

---

## Screenshots

> Captured directly from Android 15 `4.3.x` / `4.4.0` / `4.5.0` / `4.6.0` builds audited under dual blind visual QA & WCAG AA/AAA contrast checks (zero personal IPs or real account credentials).

<table>
  <tr>
    <td align="center" width="33%">
      <img src="docs/screenshots/09-pc-remote-transfer-warm.png" alt="4.6.0 PC Remote Transfer & Resumable /lumapocket/blob/1 Queue (Warm Sand)" width="240" /><br />
      <sub><b>PC Remote Transfer (4.6.0 Warm)</b><br />`/lumapocket/blob/1` Resumable SHA-256 + Workbench Sync</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/08-device-link-paired-dark.png" alt="4.5.0 LumaBrowse Encrypted Device Link & Same-IP Proxy Tunnel (Obsidian)" width="240" /><br />
      <sub><b>PC Device Link · Same-IP Tunnel (4.5.0)</b><br />Iroh QUIC E2EE + Unlimited Synced Spaces + Handoff</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/07-bento-workspace-warm.png" alt="4.4.0 Bento Modular Desktop Widget Workspace (Warm Sand)" width="240" /><br />
      <sub><b>Bento Desktop Workspace (4.4.0 Warm)</b><br />0-preinstalled `.pcplugin` + 1×1/2×2 live widgets</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="33%">
      <img src="docs/screenshots/03-network-nodes.png" alt="FlClash-Grade 2-Column Color Latency Node Picker" width="240" /><br />
      <sub><b>FlClash-Grade Node Picker</b><br />2-column grid / list + favorites + color latency pills</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/05-downloads-grouped.png" alt="120Hz Virtualized Downloads Manager with Folded-Paper Format Icons" width="240" /><br />
      <sub><b>120Hz Downloads Manager</b><br />Folded-paper icons + [Install / Open] + auto-hide header</sub>
    </td>
    <td align="center" width="33%">
      <img src="docs/screenshots/06-vault-2fa-dark.png" alt="Obsidian Dark 1Password-Style Quick Vault & Live 6-Digit 2FA Card" width="240" /><br />
      <sub><b>Quick Vault & Live 2FA (Obsidian)</b><br />Current-site hero 1-tap autofill + 60fps gauge + FLAG_SECURE</sub>
    </td>
  </tr>
</table>

---

## Key Features

| Area | Capabilities |
| --- | --- |
| **LumaBrowse Encrypted Device Link (Phase 1 + Phase 2)** | Embedded **Iroh 1.7 (`iroh-android:2.0.0`)** QUIC + TLS 1.3 + Ed25519 transport with persistent `/lumapocket/rpc/1` connection pooling, QR / `lumapocket://pair/v2` pairing, and fail-closed `403` trust gate. Adds a dedicated **`Local Spaces \| PC Link`** segmented tab keeping the original 8 local slots 100% untouched while opening unlimited PC-synced profiles in an isolated `SyncedBrowserActivity` (`CefriumProfile("profile-pc-<uuid>")`). Includes `/lumapocket/proxy/1` same-exit-IP desktop tunneling, anti-collision Handoff, 2FA vault sync, `.lpenv` offline bundles, and **Phase 2** zero-new-`.so` **`/lumapocket/blob/1`** resumable SHA-256 bidirectional file transfer, PC remote download offload (yt-dlp & 17 cloud drives), bidirectional Bento Workbench sync, scoped anti-collision floating inbox capsules (never writing Android global clipboard), and live `tabs.list` reporting. |
| **Bento Desktop Widget Workspace & `.pcplugin` Ecosystem** | Modular personal desktop (`Workspace \| Marketplace`) decoupled from the Browser with **0 preinstalled modules**. Supports mixed `1×1 / 2×1 / 2×2` and section dividers, live size morphing, custom headers, 7 high-contrast accents, and 16 SF Symbols. Offers **9** lightweight `< 4 KB` SHA-256 verified official modules (**Cloud Drive Downloader**, **Video & Media Downloader**, **PC Remote Transfer**, **PC Remote Desktop**, **AI Quota & Switcher**, **Memo & Checklist**, **Focus Timer**, **Clipboard Radar**, and **Section Divider**), plus custom tool & note cards. |
| **Liquid Glass Hub & 4 Themes** | Native **Jetpack Compose + Glasmio 0.1.7** 5-tab floating Liquid Glass Dock (`Browser / Spaces / Files / Network / Settings`) plus a dedicated trailing `✨` Workspace glass orb. Supports **Auto / Light / Obsidian Dark / Warm Sand**, adjustable glass diffusion, a **Reduce Transparency** `1dp` high-contrast solid mode, and adaptive tablet sidebar + dual-pane inspector. |
| **Multi-Environment Isolation & Custom Startup** | Embedded **Chromium 158** (zero System WebView dependency) with up to **8 multi-process isolated environments** (independent `CefriumProfile`, cookies, history, bookmarks, zoom, language, and encrypted network). Home offers **Compact / Detailed** dual views, 1-tap environment cloning, Android Home Screen shortcuts, customizable startup landing (`Spaces / Last Space / Default`), and local **Rust FTS5 global memory & command search**. |
| **Quark-Style Browser Core** | Native Chromium `GestureListenerManager` drives true **`0px` scroll auto-hide top bar** (zero JS injection, zero fingerprint footprint); slim `46dp` frameless bottom bar retains horizontal swipe tab switching and swipe-up tab wall; smart clipboard address overlay; streamlined 8-tool quick sheet with **zero-restriction 21-tool drag/pin customization**; and **Grid / List** swipe-to-close tab switcher with batch delete. |
| **FlClash-Grade Network & DNS Leak Shield** | Isolated Mihomo network process binding each environment fail-closed to proxy subscriptions, HTTP/SOCKS5 proxies, or system direct/VPN. Standalone **FlClash Route Cards** display flag, active node, IP, green/amber/red latency pills, and `Speed / Switch / Details` actions; **Node Picker** adds persisted **2-column grid / list** toggle, 1-tap favorite star pinning, edge-to-edge region chips, and `Scan All / Sort Latency / Auto Fastest`; plus **Live DNS Leak Test**, Force Remote Proxy DNS (`#FixedExit`), and per-env encrypted DoH. |
| **Structured Fingerprint Cards & 18-Item Audit** | Coherent **Windows 11 / macOS 14 / Linux / Android** profiles presented as a Hero Protection Card + **2×2 key metric cards** (`Platform & Hardware / Graphics & WebGL / Region & Language / Process & Leak Shield`) + collapsible raw engine details. Native CDP controls UA, 3-brand UA-CH, timezone, `Accept-Language`/`Intl`, exit-city or fixed Geolocation, screen metrics, CPU cores, and RAM; paired with an **18-item live audit report** featuring score card and `Expected / Observed` comparison blocks. |
| **User-First Downloads Manager** | Decluttered header with on-demand inline search toggle; full edge-to-edge quick filter chips (`All / Active / APKs / Images / Videos / Docs / Archives / Failed / Sort`); automatic **Active / Today / This week / Earlier** time grouping with vivid color-coded squircle icons, **1-tap direct open**, trailing Share + overflow menu, swipe actions, and multi-select batch delete. |
| **1Password-Style Quick Browser Vault & 2FA** | Hardware-backed AndroidKeyStore `AES-256-GCM` per-environment credentials + **RFC 6238 TOTP** (`otpauth://` & Base32). Opening Vault in the browser pins the **current-site matched card dead first at the top** with a large 6-digit tabular 2FA card (60fps bordered decay gauge + 1-tap copy) and AA **1-Tap Autofill** (enforcing strict HTTPS origin + Rust `vaultOriginMatches` checks), unconditionally protected by **`FLAG_SECURE`** and BiometricPrompt App Lock. |
| **Rust Core 2.0, `.pcenv` Migration & 94%+ Delta Updates** | 23 native Rust JNI entry points accelerate `.pcenv` v2 cross-platform migration (iPad-compatible), Android v1 full backups (cookies/vault), subscription parsing, tracker blocking, and TOTP verification. In-app updater supports multi-stream resume and **94%+ unchanged native library reuse** with full SHA-256 and signing-certificate verification. |

---

## External Detector Audit & Honest Boundaries

Tested directly on signed Android 15 Release builds:

- **CreepJS**: Windows 11 desktop profile aligns `SharedWorkerGlobalScope` 100% with the main thread (`Google Chrome 158`, `Win32`, `cores/ram`, timezone; zero `ServiceWorker` Android/`Cefrium/1.0` leakage), `plugins (5)` / `mimeTypes (2)`, `touch: false`, `screen === CSS @media screen query`, zero solid-canvas `rgba noise`, and `like headless` at `13%`.
- **BrowserScan**: **`90%`** browser authenticity (`Bot Detection: No`, `Proxy: No`) with IP/JS timezone, languages, screen metrics, 5 PDF plugins, and unmasked desktop GPU all green. (Transparent `-5%` notes: BrowserScan's database lags real Chromium 158; optional Canvas micro-perturbation can be toggled per environment.)
- **BrowserLeaks WebGL**: Accurately reports the selected desktop GPU `Unmasked Vendor / Renderer` and WebGL 2 capabilities.
- **Native Engine Boundaries**: TLS/HTTP2 use the genuine embedded Chromium 158 stack; system font enumeration and `AudioWorklet` remain at native OS/engine boundaries.

---

## Recent Release History (Chromium 158 Line)

| Version | VersionCode | Highlights | Release Notes |
| --- | --- | --- | --- |
| **4.9.6** | 192 | Cloud conflict protection, checklist recovery, isolated handoffs, transfer authorization, HTTPS proxy verification and SQLite rollback checks | [RELEASE-v4.9.6.md](docs/RELEASE-v4.9.6.md) |
| **4.9.5** | 191 | Stricter input validation, recovery and proxy tests, and background catalog reads during startup and overview refresh | [RELEASE-v4.9.5.md](docs/RELEASE-v4.9.5.md) |
| **4.9.4** | 190 | Modular screens and link codecs, native and privacy checks, lower framing allocations and faster local queries | [RELEASE-v4.9.4.md](docs/RELEASE-v4.9.4.md) |
| **4.9.3** | 189 | Faster indexing and local search, fewer plugin checks and TOTP calculations, bounded live tabs and thumbnail memory | [RELEASE-v4.9.3.md](docs/RELEASE-v4.9.3.md) |
| **4.9.2** | 188 | Verified cloud snapshots, resumable restores, tab and cookie consistency, atomic plugin updates and clearer search errors | [RELEASE-v4.9.2.md](docs/RELEASE-v4.9.2.md) |
| **4.9.1** | 187 | More reliable PC proxy responses, offline subscription pause, automatic reconnection, manual background sync recovery and removal of local build paths | [RELEASE-v4.9.1.md](docs/RELEASE-v4.9.1.md) |
| **4.9.0** | 186 | Search linked environments, check proxy latency, manage window groups, diagnose connections and track AI usage and cooldowns | [RELEASE-v4.9.0.md](docs/RELEASE-v4.9.0.md) |
| **4.8.0** | 185 | AI Quota & Switcher, live events, automatic file retrieval, opt-in background sync, multiple PC tabs and same-origin form filling | [RELEASE-v4.8.0.md](docs/RELEASE-v4.8.0.md) |
| **4.7.0** | 184 | Control PC windows, launch Artemis or Moonlight, and back up encrypted snapshots to WebDAV, S3 or R2 | [RELEASE-v4.7.0.md](docs/RELEASE-v4.7.0.md) |
| **4.6.0** | 183 | Remote downloads, resumable PC transfers, workbench sync and a per-space inbox | [RELEASE-v4.6.0.md](docs/RELEASE-v4.6.0.md) |
| **4.5.0** | 182 | **LumaBrowse × PocketChat Device Link Phase 1**: `iroh-android:2.0.0` QUIC/TLS 1.3/Ed25519 E2EE pairing & fail-closed `403`, **`Local Spaces \| PC Link`** isolated tab (original 8 slots untouched + unlimited dynamic `CefriumProfile` `SyncedBrowserActivity`), `/lumapocket/proxy/1` same-IP desktop proxy tunnel & anti-collision Handoff, conflict-copy 2FA vault sync, and standard `age` `.lpenv` offline bundles | [RELEASE-v4.5.0.md](docs/RELEASE-v4.5.0.md) |
| **4.4.1** | 181 | Urgent hotfix eliminating double-IME soft-keyboard collapse across all `GlasmioBottomSheet` input modals (Video/Cloud Drive downloaders, custom module import, workspace header/appearance, Feedback, and space notes), plus unified `BringIntoView` focus scrolling and video parser `MediaMuxer` note card tuck | [RELEASE-v4.4.1.md](docs/RELEASE-v4.4.1.md) |
| **4.4.0** | 180 | Bento Modular Desktop Widget Workspace (`Workspace \| Marketplace`, browser-decoupled, 0 preinstalled, live `1×1/2×1/2×2` morphing & custom appearance); 6 lightweight `< 4 KB` SHA-256 verified `.pcplugin` modules (Cloud Drive Downloader, native `MediaMuxer` Video & Media Downloader, interactive Memo & Checklist, live Focus Timer, Clipboard Radar, Section Divider) + custom tool/note cards | [RELEASE-v4.4.0.md](docs/RELEASE-v4.4.0.md) |
| **4.3.4** | 179 | 120Hz per-row virtualized Downloads overhaul with Apple Files-style folded-paper format icons, calm borderless `[Install / Open]` + `[···]` controls, and scroll-retracting top glass capsule; Feedback pinned unwashed CTA, IME auto-scroll & auto-labeled GitHub Issues; About Open Source GitHub links & untruncated Rust Core row | [RELEASE-v4.3.4.md](docs/RELEASE-v4.3.4.md) |
| **4.3.3** | 178 | User-first Downloads overhaul (on-demand search, edge-to-edge filter chips, time grouping, vivid icons, 1-tap open); 1Password-style Quick Browser Vault & live 6-digit 2FA card (`FLAG_SECURE`); WCAG AA Light accent & 1.4.11 border polish | [RELEASE-v4.3.3.md](docs/RELEASE-v4.3.3.md) |
| **4.3.2** | 177 | FlClash-style standalone Network Route Cards with color-coded latency pills; persisted 2-column grid / list Node Picker with favorites & region chips; 2×2 Fingerprint metric cards & `Expected / Observed` live audit report; Overview 3-metric status strip | [RELEASE-v4.3.2.md](docs/RELEASE-v4.3.2.md) |
| **4.3.1** | 176 | Quark-style browser core overhaul: native `GestureListenerManager` `0px` scroll auto-hide top bar, `46dp` slim bottom bar, smart clipboard address overlay, 8-tool default & zero-restriction 21-tool custom sheet, Grid/List swipe-to-close tabs | [RELEASE-v4.3.1.md](docs/RELEASE-v4.3.1.md) |
| **4.3.0** | 175 | Unified `PocketType` typography & compact density; 9-item 3-group Settings console; Home Compact/Detailed dual views & collapsible management; custom startup landing & `1dp` Reduce Transparency mode | [RELEASE-v4.3.0.md](docs/RELEASE-v4.3.0.md) |
| **4.2.0 – 4.2.4** | 170 – 174 | `-18.5%` cold-start & hot-path optimization, zero-recomposition scroll & zero idle polling, large-subscription picker stabilization, full `en-US` localization | [RELEASE-v4.2.4.md](docs/RELEASE-v4.2.4.md) |
| **4.1.0 – 4.1.1** | 168 – 169 | Shared 5-tab workspace state preservation, liquid-glass Dock morphing & badges, adjustable glass diffusion & Reduce Transparency, unified Warm Sand sheets | [RELEASE-v4.1.1.md](docs/RELEASE-v4.1.1.md) |
| **4.0.0 – 4.0.2** | 165 – 167 | Full Jetpack Compose + Glasmio Liquid Glass architecture on Android 12+ (API 31+), 5-tab floating Dock + trailing `Extensions` orb, tablet adaptive sidebar | [RELEASE-v4.0.0.md](docs/RELEASE-v4.0.0.md) |
| **3.0.0** | 164 | Spaces Workbench refresh, local Rust FTS5 global memory & command search (`Ctrl+K`) | [RELEASE-v3.0.0.md](docs/RELEASE-v3.0.0.md) |
| **2.5.0** | 163 | Shared Rust Core 2.0 (JNI), Light / Obsidian / Warm Sand live theme switching, tablet dual-pane workbench, cross-platform `.pcenv` v2 (iPad-compatible) | [RELEASE-v2.5.0.md](docs/RELEASE-v2.5.0.md) |
| **2.2.0 – 2.4.20** | 125 – 162 | Standalone Chromium 158 engine, 94%+ delta updates, Vault/2FA, `.pcenv` backup, DNS Leak/DoH, Cookie I/O, Biometric App Lock, Google Auth & subscription fixes | [All Releases](https://github.com/Ararataki-number-one/yuanying-chat/releases) |

---

## Track Updates via Obtainium

1. Open **Obtainium → Import / Export → Obtainium Import**, or add `https://github.com/Ararataki-number-one/yuanying-chat` directly.
2. Or import [docs/obtainium-config.json](docs/obtainium-config.json) (pre-configured with `PocketChat-.*-chromium-arm64\.apk$` and `v([0-9]+\.[0-9]+\.[0-9]+)-chromium`).
3. Already installed? Use PocketChat's built-in **In-App Updater** for `94%+` native library reuse with full SHA-256 and signing-certificate verification.

---

## Build & Host Regression Tests

Run the offline verification suite (pure-JVM regressions + 23/23 Live Rust JNI + Debug/Release R8 + Lint Release `0/0` + 16 KB ELF alignment + DryRun):

```powershell
powershell -ExecutionPolicy Bypass -File tools/run-core-smoke.ps1
python tools/verify-glasmio-icons.py
```

More details: [DESIGN.md](DESIGN.md) · [docs/BUILD.md](docs/BUILD.md) · [docs/APP-UPDATES.md](docs/APP-UPDATES.md).

---

## Security & License

- **License**: Licensed under the **GNU General Public License v3.0 (GPL-3.0)** — see [LICENSE](LICENSE).
- **Third-Party Notices**: Retained in [third-party/README.md](third-party/README.md) (including Mihomo GPL-3.0, Cefrium LGPL-3.0-or-later, Glasmio, and SnakeYAML Apache-2.0).
- **Security Policy**: Vulnerability reporting and secret-handling guarantees are documented in [SECURITY.md](SECURITY.md).
