# PocketChat 4.9.3 · Hot path measurements

## Reproduction

Run the core Windows Android build script with `-Test` and a JDK. The disk case in
`tests/PocketRustCore.java` uses a fresh temporary database, 2,416 synchronous JNI
upserts, 1,000 environment + kind reads (limit 60), then 50 mixed FTS reads.
For comparison, run the same Java harness against the previous release DLL
in a separate JVM. Use a new database for each run.

Run `tools/run-core-smoke.ps1` for the JVM policies, JNI, packaging and Lint checks.
For the compiler report add `-PpocketComposeReports=true` to a Gradle compile task.
For on-device diagnostics, enable the PocketPerf debug log tag before launching
a debuggable build. Check the enable marker and subsequent sealedRead, sealedWrite,
catalogRead, syncedQuery and heartbeatWrite events. These counters cover instrumented
call sites only. Use StrictMode and a trace to check other sources of disk access.

## Observations on the Windows host

Single runs of the same release-mode JNI harness. Times include the Java/native boundary.

| Measurement | Core 9d93968d | Core 00b83f6c |
|---|---:|---:|
| Disk rebuild (ms) | 42909.99 | 1596.65 |
| 1,000 reads (ms) | 5944.10 | 506.67 |
| Read p50 (ms) | 5.797 | 0.483 |
| Read p95 (ms) | 7.602 | 0.733 |
| Mixed FTS average (ms) | 11.127 | 3.991 |

A separate scaling run matched 1% of 10,000 and 100,000 rows with mixed
Chinese and English, returning 60 results. After 10 warm-ups the next
100 reads had p95 of 0.746 ms and 36.527 ms respectively.

A nine-package host fixture counted calls to Sha256.hash(byte[]) for full registry
and header initialization. The old code did 54 calls including repeated reads
and validation. The single snapshot did 9. Median of 40 warm filesystem runs
after 10 warm-ups was 12.576 ms and 8.056 ms. This scope excludes rendering.
Wave3HotPathTest checks one hash per package and rejects subsequent tampering.
The 100-account aligned minute policy case made 200 TOTP computations instead
of 6,000. The tab budget test exercises pure selection logic at 3/12/24/50 tabs.

## Device scope

An isolated Android 15 x86_64 emulator reported 60 Hz. A software-rendered cold
start encountered an ANR with the main thread waiting in HWUI RenderProxy.setStopped.
Host GPU runs completed without another ANR. The instrumented route covered
home, unpaired PC link, an empty secure vault, a nine-plugin fixture, downloads
and the local browser waiting for network configuration. No main-thread storage
events were recorded for this route after the final appearance/settings change.
One mixed Debug run recorded 75 janky frames of 388 in gfxinfo. It included
startup and navigation, with no controlled scrolling baseline.

Physical 120 Hz acceptance remains open. Measure five 30-second scroll traces,
FrameTimeline deadline misses, application thread p95/p99 and renderer-group PSS
on the same device. Also exercise a paired PC handoff, 2,000 real cookies and
12 live tabs. The JVM policies and compiler reports cannot establish those results.
