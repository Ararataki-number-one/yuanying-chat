# PocketChat 5.0.0 R8 and DEX audit

**Decision — retain the current rules.** The package keep prevents shrinking ordinary Kotlin code, but the generated binding also registers 418 native methods directly with JNA. The existing DEX test cannot establish that a narrower rule preserves registration and callback dispatch. No new release build or device test was run. The counts below describe the cached 2.0.0 inputs and the pre-existing release reports.

## App references

A search of all of `app/src/main` for dotted and slash-separated package names found nine imports in two files, eight distinct types, and no other explicit references. There are no direct `uniffi.iroh` or `com.sun.jna` references there. The Gradle dependency is `computer.iroh:iroh-android:2.0.0`.

| File under `app/src/main/kotlin/local/pocketchat` | Imported types in `computer.iroh` | Use |
| --- | --- | --- |
| `LumaLinkNode.kt` | `IrohAndroid`, `EndpointBuilder`, `RelayMode`, `Endpoint` | Install the Android context, configure the endpoint, bind, collect addresses, connect, accept and close. |
| `LumaLinkNode.kt` | `EndpointId`, `EndpointAddr` | Parse peer IDs and construct addresses for pairing and reconnects. |
| `LumaLinkNode.kt` | `Connection`, `BiStream` | Pool connections, open and accept bidirectional streams, handle pairing, RPC, proxy, event and blob traffic, read and write frames and close resources. |
| `LinkStream.kt` | `Connection` | Accept inbound events and open outbound event streams using the endpoint and address returned by `LumaLinkNode`. |

The Kotlin compiler also resolves inferred types such as incoming connections and stream senders and receivers. An import-only keep list would omit these and the generated binding internals.

## Evidence from the dependency

The Android adapter contains `computer.iroh.IrohAndroid`. The companion `iroh-2.0.0.jar` contains 406 classes under `computer.iroh`, including UniFFI code compiled from `iroh_ffi.kt`. No class in these inputs uses the package `uniffi.iroh`. Adding a wildcard for that name would cover zero classes in this version. Recheck package names on upgrade.

| Boundary | Observed evidence | Requirement for any future rule change |
| --- | --- | --- |
| Android JNI | `IrohAndroid` loads `iroh_ffi`. Both target ABI libraries contain the symbol string `Java_computer_iroh_IrohAndroid_installAndroidContext`. | Preserve the owner, static native method name and descriptor `(Landroid/content/Context;)V`. |
| JNA direct mapping | `UniffiLib` declares 272 native methods. `IntegrityCheckingUniffiLib` declares 146. Their static initializers both call `com.sun.jna.Native.register(Class,String)`. Neither implements `Library`. | Preserve both registrations, the complete native names and descriptors, class initialization, contract version and checksum checks. A rule matching only `Library` misses both owners. Keep JNA's own `Native` bridge and native dispatch support. |
| Structure layouts | 23 direct `Structure` subclasses, 23 direct `Structure.ByValue` implementations and one `Structure.ByReference` implementation. `RustBuffer.ByValue` and `RustBuffer.ByReference` extend `RustBuffer`. | Keep constructors, field names and types, nested value/reference classes and runtime annotation metadata. For example, `RustBuffer` declares `@FieldOrder` for `capacity`, `len`, `data`. `UniffiRustCallStatus` carries `code` and `error_buf`. |
| Callbacks | 24 direct JNA `Callback` subtypes, including `UniffiRustFutureContinuationCallback.callback(long,byte)`. `UniffiLib` registers address, home relay, path change, path event, preset, protocol creator and protocol handler callbacks during initialization. | Preserve interface and implementation signatures, callback table layouts, constructors, handle ownership, future completion, cancellation and cleanup paths. Registration can happen without an explicit app call to a listener. |

Counts describe direct declarations and must not be added together as a count of removable classes. The merged configuration includes native name rules and annotation retention. Native name preservation alone does not force every registration target to remain reachable. The existing `Structure`, `Callback` and `Library` rules overlap the package keep only in part. Keep the JNA rules intact. The `-dontwarn` directives suppress missing optional types and do not preserve code.

## Over-retention and verification limits

The existing release `seeds.txt` lists 408 class roots and 4,211 member entries under `computer.iroh`. The classes comprise the 406 binding classes, `IrohAndroid` and generated `computer.iroh.android.R`. The existing `mapping.txt` has 408 unchanged names and ten additional renamed synthetic entries under that prefix. There are zero `uniffi.iroh` roots. These are R8 report counts, not measured DEX byte savings.

The only iroh entry in `usage.txt` is a synthetic lambda method under `uniffiCallbackInterfacePreset$apply`. The package rule pins all original members, including ordinary generated companions, public wrappers such as `ServicesClient` and `ServicesOptions`, and the generated resource holder. These are candidates for reachability analysis. Absence from the app imports cannot prove a class is removable. In particular, checksum methods cover APIs beyond the app's directly invoked subset. No safe removal count or size reduction is claimed.

`tests/browser-runtime/ReleaseDexTest.java` checks both release APKs for manifest classes and browser slots, SnakeYAML `TypeDescription`, 23 static `PocketRustCore` native signatures and five instance `LiquidMenuNativeField` native signatures. It reads DEX definitions and method flags. It has no iroh registration, layout, callback or execution assertions. The host review inspected its source only.

## Reproducing the review

1. Run `rg -n 'computer[./]iroh|uniffi[./]iroh|com[./]sun[./]jna' app/src/main`. Inspect the two Kotlin call sites and the dependency declaration in `app/build.gradle`.
2. Use `jar tf` on the Android adapter's classes JAR and on `iroh-2.0.0.jar`. Inspect all class declarations with `javap -p`. Use `javap -p -c` for the three registration owners and `javap -v` for field ordering. Inspect both target copies of `libiroh_ffi.so` for the Android JNI symbol.
3. Compare class and member entries in `app/build/outputs/mapping/release/{configuration,seeds,mapping,usage}.txt` with the input inventory. Check the merged rules on every dependency upgrade.

Before tightening, compare a minified candidate with a same-version baseline on both ABIs. Extend the DEX assertions to cover the JNI owner, direct mappings, structures, field annotations and callbacks. Exercise context installation, bind, connect, inbound and outbound streams, callback delivery, cancellation and teardown on both ABIs. Measure all `classes*.dex` entries and retain the existing release checks. This audit leaves that work to the serialized release stage.
