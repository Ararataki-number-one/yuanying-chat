<#
.SYNOPSIS
    PocketChat 发版前一键核心冒烟验证脚本（主机回归 + Release/Lint 构建 + 发布契约 DryRun + 实包智能复用流量测算）。

.EXAMPLE
    powershell -ExecutionPolicy Bypass -File tools/run-core-smoke.ps1
    powershell -ExecutionPolicy Bypass -File tools/run-core-smoke.ps1 -BaselineApk "path\to\PocketChat-2.2.2-chromium-arm64.apk"
#>
[CmdletBinding()]
param(
    [string]$BaselineApk = "",
    [string]$RustLibrary = "$env:USERPROFILE\.gemini\antigravity\scratch\pocket-core\target\release\pocket_core.dll",
    [string]$IPadFixture = "$env:USERPROFILE\.gemini\antigravity\scratch\PocketChat-iPad\scripts\fixtures\environment-v2.json",
    [string]$JsonJar = $env:PROFILE_ANDROID_JSON_JAR,
    [switch]$SkipGradleBuild
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$RepoRoot      = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$ToolchainRoot = Join-Path (Split-Path -Parent (Split-Path -Parent $RepoRoot)) "pocketchat-arm64-toolchain"
$JavaHome      = if ($env:JAVA_HOME) { $env:JAVA_HOME } else { Join-Path $ToolchainRoot "jdk-25.0.5.1+2" }
$AndroidHome   = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } else { Join-Path $ToolchainRoot "sdk" }
$GradleUser    = if ($env:GRADLE_USER_HOME) { $env:GRADLE_USER_HOME } else { Join-Path (Split-Path -Parent $RepoRoot) "gradle-home-c" }
$GradleBat     = Join-Path $ToolchainRoot "gradle-9.8.0\bin\gradle.bat"
$JavacExe      = Join-Path $JavaHome "bin\javac.exe"
$JavaExe       = Join-Path $JavaHome "bin\java.exe"

Write-Host ">>> 1/4 运行全套纯 JVM 主机回归测试" -ForegroundColor Cyan
$tmp = Join-Path $env:TEMP ("pocketchat-smoke-" + [Guid]::NewGuid().ToString("N"))
New-Item -ItemType Directory -Path $tmp -Force | Out-Null
try {
    # Same offline org.json host fixture as the network suites. Android supplies org.json on device.
    if (!$JsonJar) {
        $JsonJar = Join-Path $RepoRoot "work\profile-host\android-json.jar"
        if (!(Test-Path -LiteralPath $JsonJar -PathType Leaf)) {
            $JsonJar = Join-Path (Split-Path $ToolchainRoot) "pocketchat-download-tests\deps\android-json.jar"
        }
    }
    if (!(Test-Path -LiteralPath $JsonJar -PathType Leaf)) { throw "Specify the host Android JSON jar with -JsonJar" }
    $classpath = "$tmp;$JsonJar"
    & $JavacExe -encoding UTF-8 -cp $JsonJar -d $tmp `
        "$RepoRoot\app\src\main\java\local\pocketchat\AppearanceColors.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\J.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\ChromiumFingerprintSpec.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\PocketRustCore.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\PortableFingerprint.java" `
        "$RepoRoot\tests\AppearanceColorsTest.java" `
        "$RepoRoot\tests\browser-runtime\AppearancePaletteTest.java" `
        "$RepoRoot\tests\browser-runtime\PocketRustCoreJniTest.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\Sha256.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\AppLockPolicy.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\AppUpdatePolicy.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\AppUpdateTransfer.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\BrowserAddressPolicy.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\BrowserCookieCodec.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\BrowserHomePresets.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\BrowserOrientationPolicy.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\BrowserStabilityPolicy.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\BrowserTrackerBlocker.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\DeviceProfileCatalog.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\DiagnosticSanitizer.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\DnsProtectionPolicy.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\DownloadFileFormat.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\EntryCongestionPolicy.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\EntryLatencyPolicy.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\EnvironmentBundleCodec.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\EnvironmentVaultCodec.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\FingerprintEnvironmentPolicy.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\FingerprintLiveReport.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\GoogleAuthCompatPolicy.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\NetworkRoutePolicy.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\NetworkSubscriptionCatalogPolicy.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\SubscriptionFetchPolicy.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\SubscriptionTask.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\QrScanPolicy.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\SavedTabsCodec.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\TabHibernationPolicy.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\HotPathPolicy.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\DownloadCollection.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\TabThumbnailPolicy.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\TotpGenerator.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\PluginManifest.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\PluginStore.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\CloudDriveResolver.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\MediaLinkResolver.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\LinkEvents.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\CloudSyncClient.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\AgeV1Codec.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\LumaLinkProtocol.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\LinkBlobCodec.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\LinkBundleCodec.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\LinkControlCodec.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\LinkCookieCodec.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\LinkEnvironmentCodec.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\LinkEventCodec.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\LinkFrameCodec.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\LinkInboxCodec.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\LinkPairingCodec.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\LinkQuotaCodec.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\LinkRpcCodec.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\LinkTabCodec.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\LinkTransferCodec.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\LinkVaultCodec.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\LinkWorkbenchCodec.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\LinkWorkbenchMerge.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\BundleLimits.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\WireJson.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\SensitiveBytes.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\CookieCapture.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\SessionSnapshot.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\RestorePlan.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\LinkOperations.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\PeerAccess.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\RollCallCrypto.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\RollCallClient.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\RollCallModel.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\RollCallAuth.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\SyncedBrowserSession.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\PeerDownloads.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\PayloadRefresh.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\MemoOps.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\BrowserEpoch.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\DownloadReadGate.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\LumaProxyTunnel.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\KeepAlivePolicy.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\LinkRetry.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\ProxySessions.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\BlobTicketRegistry.java" `
        "$RepoRoot\app\src\main\java\local\pocketchat\SyncedPayloadSlots.java" `
        "$RepoRoot\tests\browser-runtime\AppUpdateTransferTest.java" `
        "$RepoRoot\tests\browser-runtime\AppUpdateParallelTest.java" `
        "$RepoRoot\tests\browser-runtime\AppUpdateZipReuseTest.java" `
        "$RepoRoot\tests\browser-runtime\PocketCoreFeaturesTest.java" `
        "$RepoRoot\tests\browser-runtime\PluginSystemTest.java" `
        "$RepoRoot\tests\browser-runtime\AgeV1CodecTest.java" `
        "$RepoRoot\tests\browser-runtime\LumaLinkProtocolTest.java" `
        "$RepoRoot\tests\browser-runtime\LumaKeepAliveTest.java" `
        "$RepoRoot\tests\browser-runtime\LumaProxyTunnelTest.java" `
        "$RepoRoot\tests\browser-runtime\Phase5LinkTest.java" `
        "$RepoRoot\tests\browser-runtime\Phase4EventsAndAiQuotaTest.java" `
        "$RepoRoot\tests\browser-runtime\Phase2SyncProtocolTest.java" `
        "$RepoRoot\tests\browser-runtime\Wave2IntegrityTest.java" `
        "$RepoRoot\tests\browser-runtime\Wave3HotPathTest.java" `
        "$RepoRoot\tests\browser-runtime\Wave4ContractTest.java" `
        "$RepoRoot\tests\browser-runtime\Wave5ChaosFuzzTest.java" `
        "$RepoRoot\tests\browser-runtime\Wave6BlindAuditFixTest.java" `
        "$RepoRoot\tests\browser-runtime\RollCallProtocolTest.java" `
        "$RepoRoot\tests\browser-runtime\SyncedBrowserSessionTest.java" `
        "$RepoRoot\tests\browser-runtime\BrowserStabilityPolicyTest.java" `
        "$RepoRoot\tests\browser-runtime\Stage1PeerTest.java" `
        "$RepoRoot\tests\browser-runtime\Stage1RefreshTest.java" `
        "$RepoRoot\tests\browser-runtime\Wave2CloudTest.java" `
        "$RepoRoot\tests\browser-runtime\Phase3SyncCloudTest.java"
    if ($LASTEXITCODE -ne 0) { throw "javac 失败 ($LASTEXITCODE)" }

    foreach ($cls in @(
        'local.pocketchat.AppUpdateTransferTest',
        'local.pocketchat.AppUpdateParallelTest',
        'local.pocketchat.AppUpdateZipReuseTest',
        'local.pocketchat.PocketCoreFeaturesTest',
        'local.pocketchat.PluginSystemTest',
        'local.pocketchat.AgeV1CodecTest',
        'local.pocketchat.LumaLinkProtocolTest',
        'local.pocketchat.LumaKeepAliveTest',
        'local.pocketchat.LumaProxyTunnelTest',
        'local.pocketchat.Phase5LinkTest',
        'local.pocketchat.Phase4EventsAndAiQuotaTest',
        'local.pocketchat.Phase2SyncProtocolTest',
        'local.pocketchat.Phase3SyncCloudTest',
        'local.pocketchat.Wave2IntegrityTest',
        'local.pocketchat.Wave3HotPathTest',
        'local.pocketchat.Wave4ContractTest',
        'local.pocketchat.Wave5ChaosFuzzTest',
        'local.pocketchat.Wave6BlindAuditFixTest',
        'local.pocketchat.RollCallProtocolTest',
        'local.pocketchat.SyncedBrowserSessionTest',
        'local.pocketchat.BrowserStabilityPolicyTest',
        'local.pocketchat.Stage1PeerTest',
        'local.pocketchat.Stage1RefreshTest',
        'local.pocketchat.Wave2CloudTest',
        'local.pocketchat.AppearanceColorsTest',
        'local.pocketchat.AppearancePaletteTest'
    )) {
        $heap = @()
        if ($cls -eq 'local.pocketchat.Wave5ChaosFuzzTest') { $heap += '-Xmx512m' }
        & $JavaExe @heap --enable-native-access=ALL-UNNAMED "-Dpocketchat.rust.lib=$tmp\missing.dll" "-Dpocketchat.repo.root=$RepoRoot" -cp $classpath $cls
        if ($LASTEXITCODE -ne 0) { throw "$cls 失败 ($LASTEXITCODE)" }
    }
    $jniTest = 'local.pocketchat.PocketRustCoreJniTest'
    & $JavaExe --enable-native-access=ALL-UNNAMED -Xcheck:jni "-Dpocketchat.rust.lib=$tmp\missing.dll" -cp $classpath $jniTest fallback
    if ($LASTEXITCODE) { throw "JNI fallback test failed" }
    if (!(Test-Path -LiteralPath $RustLibrary -PathType Leaf)) {
        throw 'Live 23/23 JNI verification requires pocket-core 0.2.0. Specify -RustLibrary.'
    }
    $dll = (Resolve-Path -LiteralPath $RustLibrary).Path
    $python = Join-Path $env:LOCALAPPDATA 'Programs\Python\Python311\python.exe'
    if (!(Test-Path -LiteralPath $python)) { $python = (Get-Command python.exe -ErrorAction Stop).Source }
    & $python "$RepoRoot\tests\memory-host\run.py" --java-home $JavaHome --json-jar $JsonJar --rust-library $dll
    if ($LASTEXITCODE) { throw 'MemoryHost regression failed' }
    $libs = Join-Path (Split-Path (Split-Path $GradleBat)) "lib"
    $ktClasspath = (Get-ChildItem $libs -Filter '*.jar' | Where-Object { $_.Name -match '^kotlin(-stdlib-|x-coroutines-core-jvm-)' } | ForEach-Object FullName) -join ';'
    & $JavaExe -cp "$libs\*" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -cp $ktClasspath -d $tmp "$RepoRoot\app\src\main\kotlin\local\pocketchat\LifecycleChecks.kt" "$RepoRoot\tests\browser-runtime\Wave6LifecycleTest.kt"
    if ($LASTEXITCODE) { throw 'Lifecycle Kotlin host compilation failed' }
    & $JavaExe -cp "$tmp;$ktClasspath" local.pocketchat.Wave6LifecycleTestKt
    if ($LASTEXITCODE) { throw 'Lifecycle Kotlin test failed' }
    $fixture = @()
    if (Test-Path -LiteralPath $IPadFixture -PathType Leaf) { $fixture += $IPadFixture }
    & $JavaExe --enable-native-access=ALL-UNNAMED -Xcheck:jni "-Dpocketchat.rust.lib=$dll" -cp $classpath $jniTest live @fixture
    if ($LASTEXITCODE) { throw "Live Rust JNI test failed" }
    Write-Host "  [JNI] Running feature regressions again with native integration"
    foreach ($suite in 'PocketCoreFeaturesTest','AppUpdateTransferTest','AppUpdateParallelTest','AppUpdateZipReuseTest') {
        & $JavaExe --enable-native-access=ALL-UNNAMED -Xcheck:jni "-Dpocketchat.rust.lib=$dll" -cp $classpath "local.pocketchat.$suite"
        if ($LASTEXITCODE) { throw "Native integration regression failed in $suite" }
    }
    Write-Host "  [OK] 主机回归全部通过" -ForegroundColor Green
} finally {
    Remove-Item -LiteralPath $tmp -Recurse -Force -ErrorAction SilentlyContinue
}

if (-not $SkipGradleBuild) {
    Write-Host "`n>>> 2/4 构建 Release/Debug APK 并运行 Lint" -ForegroundColor Cyan
    $env:JAVA_HOME = $JavaHome
    $env:ANDROID_HOME = $AndroidHome
    $env:ANDROID_USER_HOME = Join-Path $ToolchainRoot "android-user"
    # AGP checks the canonical extraction path of transformed AARs. A subst
    # alias can make the recorded input and the actual output disagree.
    $env:GRADLE_USER_HOME = (Resolve-Path -LiteralPath $GradleUser).Path
    $env:GRADLE_OPTS = "-Xmx4g -Dfile.encoding=UTF-8"
    Push-Location $RepoRoot
    try {
        & $GradleBat :app:verifyRustCoreBinaries :app:verifyMihomoBinaries :app:assembleDebug :app:assembleRelease :app:lintRelease --no-daemon --offline
        if ($LASTEXITCODE -ne 0) { throw "Gradle 构建/Lint 失败 ($LASTEXITCODE)" }
    } finally {
        Pop-Location
    }
    $lintPath = Join-Path $RepoRoot 'app\build\reports\lint-results-release.xml'
    [xml]$lintXml = Get-Content -LiteralPath $lintPath -Raw -Encoding UTF8
    $lintErrors = $lintXml.SelectNodes('/issues/issue[@severity="Error" or @severity="Fatal"]').Count
    $lintWarnings = $lintXml.SelectNodes('/issues/issue[@severity="Warning"]').Count
    if ($lintErrors -or $lintWarnings) { throw "Lint Release: $lintErrors errors, $lintWarnings warnings" }
    Write-Host "  [OK] Debug/Release APK, Lint Release: $lintErrors errors, $lintWarnings warnings" -ForegroundColor Green
} else {
    Write-Host "`n>>> 2/4 已跳过 Gradle 构建 (-SkipGradleBuild)" -ForegroundColor Yellow
}

Write-Host "`n>>> 3/4 校验 APK 体积分布与发布脚本 DryRun" -ForegroundColor Cyan
Add-Type -AssemblyName System.IO.Compression.FileSystem
$mapping = Join-Path $RepoRoot "app\build\outputs\mapping\release\mapping.txt"
if (-not (Select-String -LiteralPath $mapping -Quiet -Pattern '^org\.yaml\.snakeyaml\.TypeDescription -> org\.yaml\.snakeyaml\.TypeDescription:$')) {
    throw "R8 未保留 SnakeYAML TypeDescription 的包名，Android 上可能发生初始化错误"
}
Write-Host "  [OK] R8 保留 SnakeYAML TypeDescription 完整包名" -ForegroundColor Green
$unsignedApk = Join-Path $RepoRoot "app\build\outputs\apk\release\app-arm64-v8a-release-unsigned.apk"
$x86Apk = Join-Path $RepoRoot "app\build\outputs\apk\release\app-x86_64-release-unsigned.apk"
$apks = @($unsignedApk, $x86Apk,
    (Join-Path $RepoRoot 'app\build\outputs\apk\debug\app-arm64-v8a-debug.apk'),
    (Join-Path $RepoRoot 'app\build\outputs\apk\debug\app-x86_64-debug.apk'))
& $JavaExe "-Dpocketchat.repo.root=$RepoRoot" "$RepoRoot\tests\browser-runtime\ApkNativeTest.java" @apks
if ($LASTEXITCODE) { throw 'Packaged ELF contract failed' }
$zipalign = Join-Path $AndroidHome 'build-tools\37.0.0\zipalign.exe'
foreach ($apk in $apks) {
    & $zipalign -c -P 16 4 $apk
    if ($LASTEXITCODE) { throw "zipalign failed for $apk" }
    Write-Host "  [OK] zipalign -c -P 16 4 $(Split-Path -Leaf $apk)"
}
# Read actual class_data_item and encoded_method definitions in every DEX on both ABIs.
& $JavaExe "-Dpocketchat.repo.root=$RepoRoot" "$RepoRoot\tests\browser-runtime\ReleaseDexTest.java" $unsignedApk $x86Apk
if ($LASTEXITCODE) { throw 'Release DEX contract failed for Manifest, TypeDescription, PocketRustCore or Glasmio' }
$python = Join-Path $env:LOCALAPPDATA 'Programs\Python\Python311\python.exe'
if (!(Test-Path -LiteralPath $python)) { $python = (Get-Command python.exe -ErrorAction Stop).Source }
& $python "$RepoRoot\tools\verify-glasmio-icons.py"
if ($LASTEXITCODE) { throw 'Glasmio icon inventory failed' }
& $python "$RepoRoot\tools\verify-wave4-contracts.py" @apks
if ($LASTEXITCODE) { throw 'Source, privacy or APK size contract failed' }
$fi = Get-Item $unsignedApk
Write-Host ("  APK 体积: {0:N0} bytes ({1:N2} MB)" -f $fi.Length, ($fi.Length / 1MB))
$z = [System.IO.Compression.ZipFile]::OpenRead($unsignedApk)
try {
    $z.Entries | Group-Object {
        if ($_.FullName -match '^lib/') { 'lib/*' }
        elseif ($_.FullName -match '^classes.*\.dex$') { 'classes*.dex' }
        elseif ($_.FullName -match '^assets/glasmio/sfcompose/') { 'SFCompose' }
        elseif ($_.FullName -match '^assets/') { 'assets/*' }
        elseif ($_.FullName -match '^res/') { 'res/*' }
        elseif ($_.FullName -eq 'resources.arsc') { 'resources.arsc' }
        else { 'other' }
    } | ForEach-Object {
        $comp = ($_.Group | Measure-Object CompressedLength -Sum).Sum
        [PSCustomObject]@{ Group = $_.Name; Count = $_.Count; Bytes = [long]$comp; RawBytes = [long]($_.Group | Measure-Object Length -Sum).Sum; CompMB = [Math]::Round($comp / 1MB, 2) }
    } | Sort-Object CompMB -Descending | Format-Table -AutoSize
} finally { $z.Dispose() }

& powershell -ExecutionPolicy Bypass -File "$RepoRoot\tools\publish-chromium-release.ps1" -DryRun
if ($LASTEXITCODE -ne 0) { throw "publish-chromium-release.ps1 -DryRun 失败" }

Write-Host "`n>>> 4/4 智能复用增量测算" -ForegroundColor Cyan
if (-not [string]::IsNullOrWhiteSpace($BaselineApk)) {
    if (!(Test-Path -LiteralPath $BaselineApk -PathType Leaf)) { throw 'Missing baseline APK' }
    $crcTmp = Join-Path $env:TEMP ("pocketchat-crc-" + [Guid]::NewGuid().ToString("N"))
    New-Item -ItemType Directory -Path $crcTmp -Force | Out-Null
    try {
        $probeJava = @'
import java.io.*;
import java.util.*;
import java.util.zip.*;
public class ReuseEstimate {
  public static void main(String[] args) throws Exception {
    Map<String, String> base = new HashMap<>();
    try (ZipFile zb = new ZipFile(args[0])) {
      Enumeration<? extends ZipEntry> en = zb.entries();
      while (en.hasMoreElements()) {
        ZipEntry e = en.nextElement();
        if (e.getCompressedSize() >= 262144L) {
          base.put(e.getName(), e.getCrc() + ":" + e.getCompressedSize() + ":" + e.getSize() + ":" + e.getMethod());
        }
      }
    }
    long total = new File(args[1]).length(), reused = 0L;
    int matched = 0;
    try (ZipFile zn = new ZipFile(args[1])) {
      Enumeration<? extends ZipEntry> en = zn.entries();
      while (en.hasMoreElements()) {
        ZipEntry e = en.nextElement();
        if (e.getCompressedSize() >= 262144L) {
          String k = e.getCrc() + ":" + e.getCompressedSize() + ":" + e.getSize() + ":" + e.getMethod();
          if (k.equals(base.get(e.getName()))) {
            reused += e.getCompressedSize();
            matched++;
          }
        }
      }
    }
    long dl = Math.max(0L, total - reused);
    double pct = total > 0 ? (reused * 100.0 / total) : 0.0;
    System.out.printf(Locale.ROOT, "MATCHED=%d REUSED_MB=%.2f PCT=%.2f DOWNLOAD_MB=%.2f TOTAL_MB=%.2f%n",
        matched, reused / 1048576.0, pct, dl / 1048576.0, total / 1048576.0);
    System.out.printf("REUSED_BYTES=%d DOWNLOAD_BYTES=%d TOTAL_BYTES=%d%n", reused, dl, total);
  }
}
'@
        [System.IO.File]::WriteAllText((Join-Path $crcTmp "ReuseEstimate.java"), $probeJava, (New-Object System.Text.UTF8Encoding($false)))
        & $JavacExe -encoding UTF-8 -d $crcTmp (Join-Path $crcTmp "ReuseEstimate.java")
        if ($LASTEXITCODE -ne 0) { throw "ReuseEstimate 编译失败" }
        $est = & $JavaExe -cp $crcTmp ReuseEstimate $BaselineApk $unsignedApk
        if ($LASTEXITCODE -ne 0) { throw "ReuseEstimate 执行失败" }
        Write-Host ("  基线 APK: {0}" -f (Split-Path -Leaf $BaselineApk))
        Write-Host ("  测算结果: {0}" -f ($est -join " ")) -ForegroundColor Green
    } finally {
        Remove-Item -LiteralPath $crcTmp -Recurse -Force -ErrorAction SilentlyContinue
    }
} else {
    Write-Host "  未指定 -BaselineApk，跳过基线增量测算。"
}

Write-Host "`n=== 核心冒烟验证全部通过 ===" -ForegroundColor Green
