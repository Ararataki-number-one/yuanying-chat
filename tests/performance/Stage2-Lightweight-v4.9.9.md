# PocketChat v4.9.9-chromium (195) — Stage 2 Lightweighting Report

## 1. End-to-End APK Size Reduction (`v4.9.8 (194)` → `v4.9.9 (195)`)

| Build Artifact | v4.9.8 (194) | v4.9.9 (195) | Delta | Reduction |
| :--- | ---: | ---: | ---: | ---: |
| `app-arm64-v8a-release-unsigned.apk` | `243,116,304 B` (`231.85 MiB`) | **`157,462,217 B` (`150.17 MiB`)** | `-85,654,087 B` (`-81.69 MiB`) | **`-35.2%`** |
| `app-x86_64-release-unsigned.apk` | `255,266,347 B` (`243.44 MiB`) | **`169,726,160 B` (`161.86 MiB`)** | `-85,540,187 B` (`-81.58 MiB`) | **`-33.5%`** |
| `app-arm64-v8a-debug.apk` | `414,349,607 B` (`395.15 MiB`) | **`321,104,636 B` (`306.23 MiB`)** | `-93,244,971 B` (`-88.92 MiB`) | **`-22.5%`** |
| `app-x86_64-debug.apk` | `429,557,398 B` (`409.66 MiB`) | **`336,427,683 B` (`320.84 MiB`)** | `-93,129,715 B` (`-88.82 MiB`) | **`-21.7%`** |

*(vs. signed v4.9.8 ARM64 Release `243,657,893 B` / `232.37 MiB`, savings are `~82.2 MiB` / `-35.4%`.)*

## 2. Measured Breakdown (`app-arm64-v8a-release-unsigned.apk`)

| Component | v4.9.8 (194) | v4.9.9 (195) | Delta | Notes |
| :--- | ---: | ---: | ---: | :--- |
| `assets/glasmio/sfcompose/*` | `71.18 MiB` (`73` shards, `8,647` icons) | **`1.44 MiB`** (`1,511,834 B` zip / `1,523,256 B` raw, `1` shard) | **`-69.74 MiB` (`-98.0%`)** | `220` canonical names (`226` static + dynamic names, `228` slices, RTL + `systemVariants` + fill-images closure, `0 missing`) |
| Desktop `iroh_ffi` & misc Java resources (`win32-*/**`, `darwin-*/**`, `linux-*/**`, `google/protobuf/**`, `DebugProbesKt.bin`) | `11.04 MiB` zip (`28.36 MiB` raw) | **`0 B`** | **`-11.04 MiB` (`-100%`)** | Eliminated `1,525` upstream `runneradmin` build-path strings |
| `lib/arm64-v8a/libpocket_core.so` | `11,989,248 B` (`11.43 MiB` raw) | **`7,401,976 B` (`7.06 MiB` raw)** | **`-4,587,272 B` (`-38.3%`)** | `-1.04 MiB` compressed in APK; `opt-level = "s"`, `lto = "fat"`, `codegen-units = 1`, `strip = "symbols"`, `panic = "unwind"`, `rusqlite`/`libsqlite3-sys` pinned at `opt-level = 3` |
| `lib/x86_64/libpocket_core.so` | `11,724,648 B` (`11.18 MiB` raw) | **`7,779,184 B` (`7.42 MiB` raw)** | **`-3,945,464 B` (`-33.7%`)** | `-0.93 MiB` compressed in APK |

## 3. Verification Gates Passed

- **Rust `pocket-core` (`scripts/build-android.ps1 -Test`)**:
  - `110/110` Rust unit tests PASS
  - Host JNI SQLite disk benchmark (`-Xcheck:jni`): `rows=2416 rebuild=2047.38ms 1000_reads=512.80ms p50=0.454ms p95=0.785ms mixed_FTS_avg=4.448ms`
  - Both ABIs: `191/191` frozen exports, `31/31` UniFFI checksums, `23/23` Direct JNI, `4 PT_LOAD x 0x4000`, UTF-8/UTF-16LE/BE privacy scan PASS, `git diff -- contracts bindings` = empty
- **Android 4-APK & Contract Gates**:
  - `:app:lintRelease`: `No issues found.` (`0 errors, 0 warnings`)
  - `tools/verify-glasmio-icons.py --zipalign`: all 4 APKs `226 static names, 0 missing, 1 shard, byte-identical`, 16 KiB ELF + `zipalign -c -P 16 4` + Baseline Profile + 3-encoding privacy PASS
  - `tools/verify-wave4-contracts.py`: `Wave 3 locks OK`, `Privacy OK: 0 hits`, `bytes` budgets tightened to `v4.9.9`
  - `tools/run-core-smoke.ps1` (JVM + live JNI regressions, `ApkNativeTest` `56/56` symbols, `ReleaseDexTest`, `publish-chromium-release.ps1 -DryRun`) + `RollCallProtocolTest`: PASS
