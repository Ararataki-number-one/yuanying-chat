# PocketChat 4.9.4 validation

## Paired host measurements

The same Windows machine ran the Wave 3 and Wave 4 release DLLs in fresh JVMs
in A/B, B/A, A/B order. Each run used a fresh file and the same pocket-core
tests/PocketRustCore.java disk workload. The table reports medians of three
runs per version. These numbers describe this run and include disk noise.

| Metric | Wave 3 | Wave 4 | Change |
|---|---:|---:|---:|
| 2,416 upserts, ms | 2195.63 | 2079.30 | -5.3% |
| 1,000 reads, ms | 590.91 | 542.40 | -8.2% |
| Read p50, ms | 0.551 | 0.507 | -8.0% |
| Read p95, ms | 0.800 | 0.800 | 0% |
| 50 mixed FTS reads, mean ms | 4.733 | 4.280 | -9.6% |
| 4 MiB ASCII frame, allocated bytes | 8,388,648 | 4,194,328 | -50.0% |

Compile FrameBenchmark.java alongside the host protocol sources and run
local.pocketchat.FrameBenchmark with a 512 MiB heap. It alternates order,
warms up for 16 pairs and samples 31 pairs using the JDK allocation counter.
Two runs recorded median times of 1.752 to 1.499 ms and 1.727 to 1.526 ms.
This measures framing a pre-serialized JSON string. It excludes JSON creation,
networking and process peak RSS. Non-ASCII input uses the standard UTF-8 encoder.
Wave4ContractTest covers 373 Wave 3 API entries, frame boundaries and all nine
plugins through install, edits, reload and removal.

## Packaging

The locked unsigned baseline comes from the 4.9.3 checkout before rebuilding.
The smoke suite writes per-variant byte counts and deltas to
app/build/reports/wave4-size.json. It caps release growth at 0.5% and verifies
both profile assets, all source seeds at expansion and startup entries after R8.
The first Wave 4 build with the final frame path grew 9,120 B on arm64 and
7,596 B on x86_64. Each release contained 14,460,212 B of DEX (+1,496 B).
The suggested 3% DEX reduction remains open. The profile and metadata occupied
13,573 and 1,669 uncompressed bytes. Compressed assets grew by 148 B per APK.

R8 keeps Android component classes, both native bridges, SnakeYAML package
identity and iroh/JNA reflection rules. Resource shrinking remains disabled
because Cefrium and runtime-resolved icons need separate coverage. The profile
contains hand-selected startup and post-startup rules. Its presence alone
does not demonstrate a cold-start improvement.

## Android scope

An isolated Android 15 x86_64 emulator, host GPU, ran the Debug APK with eight
synthetic catalog entries. Each local activity opened, resumed after Home,
reported a slot heartbeat, and closed via its confirmation dialog. No browser
task remained. Standalone downloads and extensions, shell tabs and scrolling
a nine-package workspace ran without reported crashes or ANRs. These tests
used unconfigured network routes. They do not cover live site traffic.
The debug storage log showed one catalog read for brandSeen in the unchanged
BrandLaunchActivity.onCreate on first launch. It showed none during the
browser and workspace runs. The event log covers instrumented calls only.

Device TTID/TTFD with and without a compiled profile, physical 120 Hz scrolling,
renderer PSS and leak profiling remain unmeasured. Host timings cannot bound
frame times or establish a 5% limit for those workloads.
