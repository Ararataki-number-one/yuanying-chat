# PocketChat (元婴期院士) — Industrial Horology Design System

> Single source of truth for PocketChat's native Android UI architecture, surface geometry, color tokens, typography, tactile micro-motion, and sheet/dialog laws. Every user-facing screen — workspaces, browser chrome, bottom sheets, standalone subpages, and maintenance dialogs — adheres to these tokens.

---

## 1. Visual North Star: Swiss Industrial Horology

PocketChat is an isolated multi-environment Chromium browser with per-environment proxy routing, fingerprint auditing, credential vaulting, and encrypted `.pcenv` migration. Its interface treats precision, clarity, and physical calm as first-class engineering properties:

- **Zero-Elevation Precision Surfaces**: Content cards carry `elevation = 0dp`. Separation comes from disciplined tonal stepping (`canvasBg` → `cardBg` → `recessedBg`), crisp `0.5dp` CNC hairlines, and a subtle top-edge light spine (`CardSurfaceDrawable`) — never noisy Material drop shadows.
- **Monochrome Primary Authority + Single Cobalt Accent**: Primary CTA pills are high-contrast monochrome (`#16171A` obsidian in Light, `#F6F7F9` ivory in Dark). **Mineral Cobalt** (`#0067D8` Light / `#6DA4FF` Dark) is reserved strictly for active focus rings, selected states, interactive telemetry, and link accents.
- **Instrument-Grade Readouts**: All counts, timestamps, IP addresses, latencies, TOTP countdowns, and version bridges use tabular numerals (`tnum`) or crisp monospace (`TYPE_MONO` with slashed zero `zero`), preventing horizontal jitter during live updates.
- **Dark-Mode First-Class Parity**: Every surface, rim, badge, and ripple adapts dynamically at draw time (`AdaptiveSurface`, `CardSurfaceDrawable`, `FieldWell`) and supports in-place Day ↔ Night switching (`AppAppearance.refresh`) without recreating activities or reloading web sessions.

---

## 2. Semantic Color Tokens (`ReferenceUi` & `AppearanceColors`)

| Token | Light Mode | Dark Mode | Role |
|---|---|---|---|
| `canvasBg()` | `#F2F3F6` | `#0D0E12` | Page canvas, modal sheet outer canvas |
| `cardBg()` | `#FFFFFF` | `#1B1E26` | Grouped cards, workspace tiles, list containers |
| `recessedBg()` | `#F3F4F8` | `#111319` | Recessed monospace wells, spec strips, segmented tracks |
| `frostBg()` | `#F7F8FA` | `#13151C` | Pinned scrolled headers (`horologyHeader`) |
| `inkPrimary()` | `#141518` | `#F3F4F7` | Primary headings, body titles, active labels |
| `secondaryInk()` | `#565B66` | `#A4AAB6` | Subtitles, metadata, key labels, footer notes |
| `sectionEyebrow` | `#4E535E` | `#949BA8` | Section headings (`12sp`, weight 600, `+0.045em`) |
| `brandAccent()` | `#0067D8` | `#6DA4FF` | Focus strokes, progress fills, indicator dots |
| `brandBlue()` | `#0052B4` | `#8CBAFF` | Text links, active icon tints, selected checkmarks |
| `brandBlueSolid()` | `#16171A` | `#F6F7F9` | Primary solid pill background (monochrome) |
| `primaryOnSolid()` | `#FFFFFF` | `#111216` | Foreground ink on monochrome primary pill |
| `activeChipSolid()` | `#0067D8` (`ACTIVE_CHIP_LIGHT`) | `#1A64D4` (`ACTIVE_CHIP_DARK`) | High-contrast cobalt chip/check-ring background paired with `#FFFFFF` ink (≥ 4.8:1 in both themes) |
| `greenInk()` | `#0F7344` | `#34D38B` | Verified routes, healthy latency, positive checks (≥5.3:1 WCAG AA on green badge tint) |
| `amberInk()` | `#B54200` | `#FFAA66` | Pending changes, moderate latency, cautions |
| `redInk()` / `redSolid()` | `#C41C24` / `#DC2626` | `#FF7A82` / `#D42A36` | Destructive actions, errors, high-risk warnings |
| `chevronInk()` | `#8C919C` | `#787F8D` | Trailing disclosure chevrons (`14dp`) |
| `dividerColor()` | `#1A0F172A` | `#1EFFFFFF` | `0.5dp` horizontal hairlines inside cards |

> **Rule**: Never pair `Color.WHITE` text with `ReferenceUi.brandBlue()` (`#8CBAFF` in Dark Mode fails WCAG AA). Always use `0xff0067d8` / `0xff1a64d4` for white-on-cobalt pills/badges, or `ReferenceUi.primaryOnSolid()` on `ReferenceUi.brandBlueSolid()`.

---

## 3. Typography & Optical Metrics (`ReferenceUi`)

| Role | Method / Weight | Size | Tracking | Notes |
|---|---|---|---|---|
| Workspace Title | `displayTitle(c, text, false)` (`TYPE_DISPLAY`, 700) | `32sp` | `-0.032em` | All 4 main tabs (`环境`, `下载`, `网络`, `设置`) |
| Subpage Header Title | `displayTitle(c, text, true)` (`TYPE_DISPLAY`, 700) | `22.5sp` | `-0.026em` | `horologyHeader`, `EnvironmentOverviewDashboard` |
| Sheet / Modal Title | `heroTitle(c, text)` (`TYPE_TITLE`, 650) | `18.5sp` | `-0.020em` | `ReferenceModal`, `AppAppearance` AlertDialogs |
| Card / Row Title | `TYPE_SEMIBOLD` (600) / `TYPE_MEDIUM` (500) | `15–16sp` | `-0.015–0.005em` | `crisp(...)` removes extra top/bottom font padding |
| Section Eyebrow | `TYPE_SEMIBOLD` (600) | `12sp` | `+0.045em` | `modalSection`, `SettingsWorkspaceStyle.section` |
| Body / Multi-line Prose | `prose(...)` (`TYPE_REGULAR`, 400) | `12–14sp` | `0em` | `+3.5dp` line spacing (`1.08x`), `BREAK_STRATEGY_BALANCED` |
| Numeric Telemetry | `tabular(...)` | `11–14sp` | `0em` | `fontFeatureSettings = "tnum"` |
| Technical Readout | `mono(...)` (`TYPE_MONO`, 500) | `12–21sp` | `-0.015em` | `fontFeatureSettings = "tnum, zero"` for IPs, URLs, TOTP |

---

## 4. Core Components & Geometry

- **Workspace Headers**: Unified `22dp / 14dp / 18dp / 14dp` padding, `displayTitle(..., false)` + `secondaryInk()` tabular telemetry subtitle + at most two `50dp` floating glass circular actions (`GlassMotion.press` + `attachPressScale(0.92f)`). Search inputs stay collapsed behind a header `search` glass trigger on Downloads & Settings rather than permanently crowding the first screen.
- **Zero Duplicate Controls / Metrics & Anti-Noise Badges**: Never repeat a top-bar `+` creation/import button as a bottom dashed card when items already exist, never place a large summary card repeating numbers already shown in the page subtitle, and reserve colored status pills strictly for live/actionable states (e.g., hide repetitive green `"已完成"` pills on saved download rows where the `"打开"` CTA + timestamp already confirm completion). Consolidate Settings into 3 semantic groups (`启动、显示与安全`, `环境、下载与备份`, `帮助与更新`) with zero orphan 1-row cards.
- **Progressive In-Memory Home Filtering (`WindowHomeActivity`)**: Show Horology group & favorite filter chips (`全部` / `★ 收藏` / groups) only when ≥ 2 environments exist with at least one favorite or group; keep the active filter purely in memory so restarts always show all environments, and let Back reset to `全部` before exiting.
- **High-Frequency Quick Action Dock (`ReferenceUi.quickActionTile`)**: Environment `...` sheets surface top-3 daily operations (`网络配置` / `编辑环境` / `密码本/2FA`), Browser `...` menu features a tappable current-environment switcher header (`切换 ›`) without duplicate rows, and Browser Tools maintains a symmetric `4 × 3` (12-tile) grid including `密码本/2FA`.
- **Shared Surface Primitives (`ReferenceSurfaces.AdaptiveSurface`)**: Zero private surface drawable clones across the entire codebase (`EnvironmentEditorUi`, `AppUpdateActivity`, `EnvironmentConfigBackupActivity`, `FeedbackUi` all share `ReferenceSurfaces.AdaptiveSurface`).
- **Grouped Cards (`modalGroup` / `CardSurfaceDrawable`)**: `20dp` corner radius (single-row cards `15–16dp`, modal outer shells `24dp`), `0.5dp` hairline dividers inset to align with text (`16dp` without leading icon, `54–62dp` with leading icon tile).
- **Icon Tiles (`IconTileDrawable`)**: `26–36dp` rounded-square soft wells framing vector `Ui.Icon` / `WorkspaceGlyphs` symbols (24×24 coordinate space, `1.75px` rounded-cap strokes, including dedicated semantic glyphs `folder`, `activity`, `cpu`). Destructive actions use red tint; active states use cobalt tint.
- **Floating Bottom Dock Fade (`EnvironmentWorkspaceStyle.ScrollEdge`)**: 4-stop canvas-matched bottom scrim (`0% → 45% → 96% → 100%` at `0 / 0.36 / 0.72 / 1.0`) so scrolled list rows softly dissolve behind the liquid-glass dock and never peek beneath the gesture-bar strip.
- **Workspace & Subpage Top Scroll-Fade (`ReferenceSurfaces.TopScrollFadeDrawable` / `attachScrollTopEdge`)**: Non-interactive `16dp` canvas fade + `0.55dp` hairline seam modulated by `scrollY / 14dp` across Home (`WindowHomeActivity`), Network (`NetworkWorkspaceUi`), Downloads (`DownloadCenterActivity` & `AppHub`), Settings (`SettingsWorkspaceUi`), Tab Switcher (`BrowserTabsUi`), Environment Dashboard (`EnvironmentOverviewDashboard` with sticky header + 1-tap copy IP), Updates (`AppUpdateActivity`), and Backup/Migration (`EnvironmentConfigBackupActivity`).
- **Browser Chrome & Tab Switcher (`BrowserActivity`, `BrowserToolbarUi`, `BrowserTabsUi`)**: Top environment pill displays each slot's signature geometric `EnvironmentPresentation.glyph(slot)` tinted with `EnvironmentWorkspaceStyle.emblemColor(slot)`; liquid-glass address capsule displays dynamic protocol glyphs (`lock` in `greenInk()` for HTTPS, `globe` for HTTP, `search` when empty) and opens a top-anchored modal with auto-selected URL + 1-tap `复制当前网址` / `粘贴并前往` chips; bottom tab switcher badge (`TabCountButton`) launches the full-screen 2-column portrait card wall (`BrowserTabsUi`) with `TopWidthCropImageView` width-fit top-aligned previews (zero horizontal crop, `480×768` v2 cache), in-place single-tab close, and multi-select batch delete.
- **Input Wells (`FieldWell`)**: `12dp` radius recessed field (`#FFFFFF` Light / `#161922` Dark), `1dp` idle hairline rim, crisp `1.75dp` Mineral Cobalt focus ring (`#0067D8` / `#6DA4FF`), or crimson error ring (`setError(true)`).
- **Selection Controls**:
  - **Switches**: Custom Horology `SwitchTrackDrawable` + `SwitchThumbDrawable` (`ReferenceUi.styleSwitch`), never raw Material toggles.
  - **Multi-select & Single-select**: Custom `20–22dp` Horology circular check/radio rings (`checkRing` + `checkMark` with `popCheck`) and `modalChoice` rows with cobalt checkmarks — never raw Material `CheckBox` / `RadioButton` / `Spinner`.
  - **Progress Bars**: Pill-capped `ReferenceUi.styleProgressBar(bar, fillColor)` (`4–5dp` track height).

---

## 5. Sheet & Dialog Laws (`ReferenceModal`)

1. **Bottom Sheets (`.asSheet()`)**: `24dp` radius floating card anchored `12dp` above bottom inset, `38×4dp` drag grip pill, swipe-to-dismiss on grip/header (`72dp` threshold or `650dp/s` flick), top-right circular `X` close button (`48dp` touch target), and `18dp` top / `16dp` bottom adaptive scroll-fade scrims (`SheetFadeScrim`).
2. **Zero Redundant Close Buttons**: Single-tap choice and read-only sheets (`chooseScope`, `chooseKind`, `chooseSort`, `networkMore`, `networkMode`, `selectSubscription`, `selectExit`, `showAllPresetsPicker`, `about`, `capabilities`, `BrowserCookieUi`, `BrowserSheetsUi.showOrientationSheet/showLibrary/showEngineInfo`, `AppHub.topicSheet`, `ReferenceUi.message`, `EnvironmentVaultUi` single full-width CTA) rely on the top-right `X` and swipe-down gesture — never add a redundant bottom `"关闭"`/`"取消"` bar.
3. **Destructive Confirmations (`.hideClose()`)**: Always present `ReferenceUi.modalImpactPair(...)` (crimson "what will be removed" card + emerald "what remains safe" card), hide top-right `X` to force explicit choice, and style the primary button as a crimson pill (`isDestructiveLabel`).
4. **Top-Anchored Input Modals (`.anchorTop(dp)`)**: Used for keyboard-first workflows (`ActionSearchUi`, `BrowserActivity.openAddressDialog`) so the input, validation banner, and quick chips stay cleanly above the IME.
5. **Full-Screen Immersion Dialogs (`ThemedDialog(a, AppAppearance.theme())`)**: Multi-step wizards, editors, and the full-screen tab switcher (`EnvironmentOverviewUi`, `EnvironmentEditorUi`, `BrowserTabsUi`) use the non-floating `AppAppearance.theme()`, `setDecorFitsSystemWindows(false)`, transparent system bars, and safe+IME insets for crisp edge-to-edge Light/Dark polarity.
6. **Unified Sheet Parity (Zero Legacy `AlertDialog` Drift)**: All active user-facing forms, confirmations, and info dialogs (`EnvironmentDialogsUi.showBatchGroup`, `DesignDownloads.folder`, `SavedFileActions.confirmDelete`, `AppUpdateActivity.confirmDeletePackage`, `ReferenceUi.message`, etc.) use `ReferenceUi.Modal.asSheet()`; `AppAppearance.dialogWindow` remains a compatibility fallback only.

---

## 6. Tactile Micro-Motion & Reduced-Motion Contract (`ReferenceUi`)

All animations use a single damped deceleration curve (`DAMPED = PathInterpolator(0.2f, 0f, 0f, 1f)`) and **must** check `ReferenceUi.animationsEnabled()` (`ValueAnimator.areAnimatorsEnabled()` on API 26+). When system animations are disabled, every transition snaps instantaneously with zero dropped frames or stuck opacity.

| Pattern | Helper | Kinematics | Use Cases |
|---|---|---|---|
| Tactile press | `attachPressScale(view, scale)` | `75ms` down → `180ms` release (`0.90–0.988`) | Pills, cards, icon tiles, action rows, chips |
| Check pop | `popCheck(view)` | `0.62 → 1.0`, `175ms`, `Overshoot(1.6f)` | Multi-select badges, choice checkmarks |
| Sheet / Page stagger | `staggerReveal(container, stepMs, maxMs)` | `9dp` rise + fade, `200ms`, one-shot tagged | Freshly opened dashboards, backup/launch stacks |
| Collapsible bar | `animateSlideVisibility(view, show, offsetDp)` | `180ms` in / `145ms` out + fade | Find-in-page, multi-select bar, download tools, congestion bar |
| Validation reject | `hapticReject(view)` | `±5dp` horizontal shake, `260ms` + reject haptic | Invalid URLs, empty required names, bad passwords |
| Tab / segment switch | `ReferenceUi.tabs` + `FrameLayoutHost.page` | Spring thumb glide + `155ms` `±10dp` directional crossfade | Environment Editor tabs, Feedback type toggle, Network/Download tabs |
| Haptic vocabulary | `hapticTick` / `hapticClick` / `hapticConfirm` | `CLOCK_TICK` / `CONTEXT_CLICK` / `CONFIRM` | Toggles/chips → navigation/actions → save/copy/export |

---

## 7. Quality & Verification Gate

Every UI change must pass before shipping:
1. `tools/run-core-smoke.ps1` (all pure-JVM host tests, Android Lint Release, R8 Release + Debug builds, 16 KB ELF page alignment, manifest orientation/activity contract).
2. Real Android 15 emulator verification in **both Light Mode and Dark Mode** + live in-place theme switching, with **0 Fatal / 0 ANR** in `logcat`.
3. Independent blind visual review across captured real-device/emulator screenshots with **0 P0 / 0 P1** defects.
