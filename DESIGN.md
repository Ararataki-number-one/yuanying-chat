# PocketChat (元婴期院士) — Liquid Glass Design System (`4.3.x`)

> Single source of truth for PocketChat Android `4.3.x`'s **Jetpack Compose + Glasmio 0.1.7 Liquid Glass** visual architecture, color and contrast tokens, typography hierarchy, navigation shell, core workspace UX laws, and blind visual verification gates.

---

## 1. Architecture & Platform Baseline

- **UI Stack**: 100% Jetpack Compose (`app/src/main/kotlin/local/pocketchat/compose/`) layered over **Glasmio 0.1.7** Liquid Glass primitives (`GlasmioBackdropHost`, `GlasmioNavigationBarWithTrailingItem`, `GlasmioBottomSheet`, `GlasmioCard`, `GlasmioGroupedList`, `GlasmioMenu`, `GlasmioSearchBar`) and the complete untrimmed **9,583-glyph SF Symbols (`SFCompose`)** catalog.
- **Platform Floor**: **Android 12+ (`minSdk 31`, `targetSdk 36`)**, leveraging real hardware render effects, `16 KB` ELF page alignment (`zipalign -c -P 16 4`), edge-to-edge transparent system bars, and native `GestureListenerManager` scroll observation.
- **27-Activity Orientation Contract**: Preserved unconditionally across all builds — **`12` portrait-locked** phone management activities and **`15` adaptive** browser/tablet/utility activities.

---

## 2. Four Appearance Modes & Reduce Transparency (`PocketGlasmioTheme.kt`)

Every screen, modal sheet, dialog, and browser chrome element supports instant live theme switching (`PocketThemeState.revision`) without restarting Chromium or losing web sessions:

| Mode | Canvas (`groupedBackground`) | Card (`elevatedBackground`) | Accent | Primary CTA (`pocketPrimaryCtaColors`) | Control Outline (`pocketControlBorder`) |
| --- | --- | --- | --- | --- | --- |
| **Auto** | Follows OS night mode | Follows OS night mode | Light / Dark | Light / Dark | Light / Dark |
| **Light (`浅色`)** | `#F2F2F7` / Sheet `#F5F5F4` | `#FFFFFF` | `#0062CC` (`4.96:1` on Dock pill) | `#0068D9` + `#FFFFFF` (`5.27:1`) | `#8A8A94` (`>= 3.13:1`) |
| **Obsidian Dark (`曜石`)** | `#000000` / Sheet `#1C1C1E` | `#1C1C1E` / Inset `#26262B` | `#0A84FF` / Icons `#5EB0FF` | `#0068D9` + `#FFFFFF` (`5.27:1`) | `#70707B` (`>= 3.06:1`) |
| **Warm Sand (`暖砂`)** | `#F4EFE6` | `#FBF8F2` | `#8C4918` | `#8C4918` + `#FFFDF9` (`6.71:1`) | `#9B8470` (`>= 3.06:1`) |

- **Reduce Transparency (`降低透明度`)**: Swaps frosted glass surfaces to solid opaque materials and attaches `Modifier.pocketReduceBorder(shape)` crisp `1dp` outlines (`#CECED6` Light / `#C8BAA4` Warm Sand / `#3E3E44` Dark) across grouped cards, pills, and segmented controls.
- **Sheet Color Integrity (`PocketGlasmioDialogs.sheet`)**: Preserves Warm Sand's complete parchment palette inside bottom sheets and restores AA `secondaryContent` (`#525258` Light) and `tertiaryContent` (`#5C5C62` Light / `#6E5D4E` Warm / `#A8A8B0` Dark) whenever `GlasmioSheetSurface` applies default sheet material tokens.

---

## 3. WCAG Contrast & Semantic Status System

Every release must satisfy **WCAG 2.1 AA (`>= 4.5:1` normal text, `>= 3.0:1` large text)** and **WCAG 1.4.11 (`>= 3.0:1` non-text UI boundaries & active indicators)** across all three themes:

- **`StatusTone` 4-Tier Semantic Capsules (`SemanticStatusPill`)**:
  - `POSITIVE` (verified route, `<150ms` latency, passed audit, active TOTP): `#0D693E` / `#235C32` / `#34D38B`
  - `WARNING` (`150–400ms` latency, caution, expiring `<=5s` 2FA): `#9A4D06` (dot `#B45309`) / `#8A4708` / `#FFB340`
  - `DANGER` (`>400ms`, timeout, failed check, error): `#C41C14` / `#B41E17` / `#FF6961`
  - `NEUTRAL` (idle, unmeasured): `#525258` / `#5D4D3F` / `#E5E5EA`
- **Pinned Sheet Footer Law**: Modal sheets with a pinned bottom primary CTA (such as `VaultComposeSheet.editor`) pass `bottomFade = false` to `PocketGlasmioDialogs.sheet(...)` and render their own `28dp` scroll fade strictly **above** the opaque footer bar so the primary button is never washed out.

---

## 4. Typography Hierarchy (`PocketType`)

| Token | Size / Line Height | Weight | Features / Role |
| --- | --- | --- | --- |
| `PocketType.pageTitle` | `28sp / 34sp` | Bold | Main workspace large titles (`环境 / 下载 / 网络 / 设置`) |
| `PocketType.pageSubtitle` | `12.5sp / 17sp` | Regular (`tnum`) | Tabular workspace summary telemetry |
| `PocketType.sectionTitle` | `13sp / 18sp` | SemiBold | Section headers (`今天 / 本周 / 更早 / 当前网站`) |
| `PocketType.rowTitle` | `15.5sp / 21sp` | Medium | List rows, filenames, environment & node titles |
| `PocketType.rowSubtitle` | `12.5sp / 17sp` | Regular (`tnum`) | Metadata, IPs, 24h timestamps, secondary details |
| `PocketType.pill` | `11.5sp / 15sp` | Medium (`tnum`) | Latency capsules, countdown pills, status badges |
| `PocketType.chip` | `12.5sp / 16sp` | Medium | Filter chips, inline action pills, segmented labels |

---

## 5. Hub Shell & Core Module UX Laws

1. **Floating Hub Dock & Top Glass Pills (`PocketGlasmioShell.kt`)**:
   - Phone layout anchors the 5-tab floating Liquid Glass Dock (`浏览器 / 环境 / 下载 / 网络 / 设置`) with a detached trailing glass orb for **`扩展` (`Extensions`)** (intentionally reserved blank workspace for future plugins).
   - Wide/tablet layout switches seamlessly to `GlasmioNavigationLayout.TopTabs` with an expandable sidebar and dual-pane inspector.
   - A 4-stop canvas bottom scrim dissolves scrolling list content cleanly before reaching the gesture-bar strip.
2. **Spaces Home & Settings (`HomeWorkbenchScreen.kt`, `SettingsComposeScreen.kt`)**:
   - Home supports persisted **Compact / Detailed** dual view toggle, inline route summary + 3 quick action chips (`切换网络 / 环境概览 / 密码本`), collapsible low-frequency maintenance rows, and customizable startup landing.
   - Settings consolidates into a crisp 9-row 3-group console (`常用设置 / 隐私与安全 / 数据与更新`), tucking diagnostics, memory index, and version info cleanly into `高级与关于`.
3. **Quark-Style Browser Core (`BrowserChromeCompose.kt`, `BrowserToolsComposeSheet.kt`, `BrowserTabsComposeSheet.kt`)**:
   - True **`0px` scroll auto-hide top bar** driven by native Chromium `GestureListenerManager` (`RootScrollOffsetUpdateFrequency.ALL_UPDATES`) with zero DOM/JS injection.
   - Slim `46dp` frameless bottom bar with centered `34dp` address capsule preserving horizontal swipe tab switch and swipe-up tab wall.
   - Smart clipboard address overlay, 8-tool default + zero-restriction 21-tool customizable tools sheet, and Grid/List swipe-to-close multi-tab wall with thumb-zone bottom bar.
4. **FlClash-Grade Network & Fingerprint Cards (`NetworkComposeScreen.kt`, `NetworkNodePicker.kt`, `FingerprintComposeSheet.kt`)**:
   - Standalone `RouteCard`s with inset route/IP strip (`#26262B` in Dark) and bottom `测速 | 切换线路 | 详情` action strip.
   - Persisted 2-column Grid / 1-row List Node Picker, 1-tap favorite star pinning, full edge-to-edge scrolling region filter bar (zero margin clipping), and color-coded latency pills.
   - Structured Fingerprint Hero + `2×2` key metric cards + collapsible raw engine details, plus `95/100` score card and baseline-aligned `预期 / 实测` audit cards.
5. **User-First Downloads Manager (`DownloadsComposeScreen.kt`)**:
   - On-demand inline search toggled from the top glass header (active accent tint + dedicated `×` dismiss circle); full-bleed edge-to-edge quick file-type/status chips; automatic `正在下载 / 今天 / 本周 / 更早` time-grouped sections; vivid `40dp` color-coded squircle type icons; 1-tap direct file open; `8dp`-spaced trailing Share & `...` buttons; compact 24h timestamps; optically centered empty state.
6. **1Password-Style Quick Browser Vault & 2FA (`VaultComposeSheet.kt`)**:
   - Unconditional **`FLAG_SECURE` (`SecureSheet`)** enforcement on both Vault list and Editor sheets.
   - Current-site matched card(s) pinned **dead first at the top** with large `28sp` monospace 6-digit TOTP code, bordered `6dp` 60fps decay gauge (`>= 3.06:1` rim, `>= 3.80:1` fill-vs-track), full-width AA **`一键填入账密`** CTA (strict HTTPS origin + Rust `vaultOriginMatches`), and crisp `0.75dp` bordered secondary pills & search bar.

---

## 6. Verification & Release Gate

No release ships without 100% clearance across all three layers:
1. **Automated Offline Gates**: `tools/run-core-smoke.ps1` (pure-JVM regressions + 23/23 Live Rust JNI + Debug/Release R8 + **Android Lint Release `0 errors, 0 warnings`** + 16 KB ELF + `zipalign -c -P 16 4` + DEX signature verification + 27-Activity contract + DryRun) and `tools/verify-glasmio-icons.py` (`0 missing` across all 9,583 SF Symbols).
2. **Real Android 15 Emulator Execution**: Live captures across Light, Warm Sand, and Obsidian Dark with `CRASH_COUNT=0` in `logcat`, verifying real user flows and restoring clean emulator state afterward.
3. **Independent Dual Blind QA & Pixel WCAG Audit**: Every module is reviewed blind before signing/publishing until **`0 P0 / 0 P1`** defects remain.
