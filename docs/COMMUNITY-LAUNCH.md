# Community Launch & IzzyOnDroid Submission Kit

This document provides ready-to-use templates for listing **PocketChat (Yuanying Chat)** on IzzyOnDroid and sharing the release with privacy/Android communities.

---

## 1. IzzyOnDroid Inclusion Submission Template

Submit at: `https://gitlab.com/IzzyOnDroid/repo/-/issues/new` (Title: `Request for inclusion: PocketChat (local.pocketchat)`)

```markdown
- **App Name**: PocketChat (Yuanying Chat)
- **Package ID**: `local.pocketchat`
- **Source Code**: https://github.com/Ararataki-number-one/yuanying-chat
- **License**: GPL-3.0-only (`LICENSE` at repository root; third-party notices in `third-party/README.md`)
- **Releases**: https://github.com/Ararataki-number-one/yuanying-chat/releases
- **APK Asset Pattern**: `PocketChat-.*-chromium-arm64\.apk$` (ARM64 `arm64-v8a`, `minSdk 26`, `targetSdk 35`, 16 KB page-aligned)
- **Fastlane Metadata**: Present in-repo at `fastlane/metadata/android/en-US/` (including 5 clean screenshots in `images/phoneScreenshots/`) and `fastlane/metadata/android/zh-CN/`
- **Summary**: Open-source, multi-environment Android privacy & anti-detect browser powered by an embedded standalone Chromium 158 (Cefrium 0.22.0) engine — independent of Android System WebView — with per-environment Mihomo proxy/DoH routing, live DNS & WebRTC ICE leak checks, isolated Password/2FA (TOTP) vault, encrypted `.pcenv` migration bundles, and Biometric App Lock.
- **Anti-Features**: None (zero ads, zero telemetry/tracking, zero closed-source analytics, zero Play Services dependency).
- **Reproducible Native Core**: `libmihomo.so` binaries are verified bit-for-bit against pinned upstream source + reviewed patches by GitHub Actions (`mihomo-rebuild.yml`).
```

---

## 2. Hacker News (`Show HN`) Draft

**Title**:
`Show HN: PocketChat – Multi-environment Android browser with embedded Chromium 158, per-env DoH/proxy, and TOTP vault`

**Body**:
```text
Hi HN,

I built PocketChat (GPL-3.0), an open-source multi-environment Android privacy & anti-detect browser that embeds a standalone Chromium 158 engine (Cefrium 0.22.0) instead of relying on Android System WebView.

Why build this?
On desktop, power users isolate work/personal/regional accounts using Firefox Containers or dedicated browser profiles with separate proxies. On Android, almost every browser either shares a single WebView/profile jar or lacks per-profile network routing.

What PocketChat does:
- Up to 8 isolated environments, each backed by its own CefriumProfile directory, cookies, history, bookmarks, desktop/mobile viewport, and Android pinned home-screen shortcut.
- Per-environment fail-closed Mihomo routing + live DNS Leak Detector + Force Remote Proxy DNS (#FixedExit) + custom encrypted DoH (Cloudflare / Google / Quad9 / custom HTTPS DoH).
- Coherent desktop/mobile anti-detect profiles (Windows 11 / macOS / Linux / Android) using Chromium CDP (UA/UA-CH, timezone, Accept-Language, exit-city / custom Geolocation, hardwareConcurrency) plus a 17-item live in-page self-test (including an on-demand WebRTC STUN/ICE leak probe, blank-iframe guard, and Worker thread parity).
- Isolated per-environment encrypted Password & RFC 6238 2FA (TOTP) vault backed by AndroidKeyStore AES-256-GCM + BiometricPrompt unlock + 1-tap safe autofill.
- Full-environment encrypted `.pcenv` migration bundles (PBKDF2 210k + AES-256-GCM + GZIP) and native JSON/Netscape Cookie I/O.
- Smart in-app ZIP-reuse delta updater: reuses >94% (~120 MB) of unchanged native libraries across releases so updates typically download ~7 MB instead of 127 MB.

Honest engineering boundaries:
- TLS/HTTP2 use the genuine embedded Chromium 158 stack (not spoofed).
- System font enumeration and AudioWorklet remain at native OS/engine boundaries.
- Chrome `.crx` extensions are not supported yet on embedded mobile Chromium.

Repo (GPL-3.0 + Obtainium config + 240+ pure-JVM CI tests):
https://github.com/Ararataki-number-one/yuanying-chat

Happy to answer any technical questions on Cefrium/Chromium CDP overrides, fail-closed Android per-profile routing, or ZIP-reuse APK delta assembly!
```

---

## 3. Reddit (`r/privacy` / `r/Android`) & Lemmy (`!privacy@lemmy.ml`) Draft

**Title**:
`[Open Source / GPL-3.0] PocketChat — Multi-environment Android browser with embedded Chromium 158, per-profile proxy & DoH leak tester, isolated 2FA vault, and .pcenv encrypted migration`

**Body**:
```markdown
If you manage multiple isolated web accounts on Android (or want genuine container isolation with separate proxies, DNS, cookies, and fingerprints), I've open-sourced **PocketChat** under **GPL-3.0**:

🔗 **GitHub**: https://github.com/Ararataki-number-one/yuanying-chat  
📦 **Obtainium Ready**: `docs/obtainium-config.json` (auto-tracks signed ARM64 Chromium APKs)

### What makes it different from WebView wrappers:
1. **True Standalone Chromium 158 (Cefrium 0.22.0)** — zero Android System WebView dependency, native desktop mode (`1080px` + instant mobile toggle), horizontal dock swipe tab switching, and LRU tab hibernation.
2. **Per-Environment Network + Live DNS & WebRTC Leak Testing** — each of up to 8 profiles binds independently to its own proxy/subscription/direct route (fail-closed), custom encrypted DoH (`Cloudflare / Google / Quad9 / Custom HTTPS`), Force Remote Proxy DNS (`#FixedExit`), and live DNS/WebRTC ICE leak probes.
3. **17-Item Live Fingerprint Self-Test + Geolocation Sync** — Windows 11 / macOS / Linux / Android profiles with CDP timezone, Accept-Language, exit-city or custom Geolocation override, WebGL/WebGPU alignment, and honest audit documentation (90% on BrowserScan, zero `ServiceWorker` Android leak on CreepJS).
4. **Per-Environment Password Vault + Built-in 2FA (TOTP)** — AndroidKeyStore AES-256-GCM isolated per profile so you never paste Account B's password or 2FA code into Profile A.
5. **`.pcenv` Encrypted Full-Profile Migration & Home Screen Shortcuts** — move profiles (fingerprints, DoH/proxy, cookies, bookmarks, optional vault) between phones with PBKDF2 + AES-256-GCM, or pin any profile directly to your Android home screen.
6. **~7 MB Smart Delta Updates** — built-in updater reuses >94% (`~120 MB`) of unchanged Chromium/Mihomo binaries with full SHA-256 and signing-certificate verification.

Zero telemetry, zero ads, GPL-3.0 licensed, and reproducible Mihomo core verified in GitHub Actions. Feedback and security reviews welcome!
```
