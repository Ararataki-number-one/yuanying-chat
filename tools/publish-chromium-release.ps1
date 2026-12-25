<#
.SYNOPSIS
    PocketChat 独立 Chromium 正式版参数化一键签名、校验与 GitHub 发布脚本（纯 PowerShell）。

.DESCRIPTION
    自动从 app/build.gradle 读取 versionName / versionCode、从当前 git HEAD 读取源码提交与树哈希，
    并在本机终端私密读取签名密钥库密码（不落盘、不回显，结束自动清理），完成全链路发布：
      1. 校验本地工具链、干净 git 工作区、docs/RELEASE-v<Version>.md 发布说明
      2. 校验未签名 ARM64 APK 契约（包名、版本、minSdk=31、非 debuggable、逐项核对 Activity 方向、libcef.so、libmihomo.so、libpocket_core.so）并 16KB 页对齐
      3. 可选自动推送 release/chromium-<Version> 分支，校验远端提交与标签可用性
      4. 使用原正式版证书签名（apksigner --alignment-preserved true）
      5. 验证签名证书 SHA-256 与 16KB 页对齐，并生成符合客户端更新协议的 release-manifest.json
      6. 创建 GitHub Release v<Version>-chromium（--latest）并通过匿名 HTTPS 回下载校验完整字节与 SHA-256
      7. 通过 GitHub Contents API 原子推进 app-updates/latest.json（无需克隆仓库）
      8. 通过 GitHub Contents API 原子更新 main 分支 README.md 顶部正式版入口（保留历史说明）

.EXAMPLE
    # 本地演练不签名、不访问 GitHub。加 -CheckRemote 可在演练时附加远端预检。
    powershell -ExecutionPolicy Bypass -File tools/publish-chromium-release.ps1 -DryRun

.EXAMPLE
    # 推送源码分支并正式签名发布：
    powershell -ExecutionPolicy Bypass -File tools/publish-chromium-release.ps1 -PushBranch -KeystorePath "path\to\local-test.jks"
#>
[CmdletBinding()]
param(
    [string]$Repo = "Ararataki-number-one/yuanying-chat",
    [string]$KeystorePath = "",
    [string]$KeyAlias = "local",
    [string]$UnsignedApkPath = "",
    [string]$NotesPath = "",
    [string]$DistDir = "",
    [string]$HomepageSummary = "",
    [string]$ExpectedUnsignedSha256 = "",
    [string]$ExpectedSignerSha256 = "f0afa2ef2b9ac68020b374276318b12d2bb4de65d2a3b788194de551356b9434",
    [string]$Engine = "embedded-chromium-158-cefrium-0.22.0",
    [string]$TestDevice = "isolated Android 15 emulator",
    [int]$QualifiedFromCode = 0,
    [switch]$PushBranch,
    [switch]$AllowDirty,
    [switch]$DryRun,
    [switch]$CheckRemote,
    [switch]$SkipHomepageUpdate
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$Utf8NoBom = New-Object System.Text.UTF8Encoding($false)
try {
    [Console]::InputEncoding = $Utf8NoBom
    [Console]::OutputEncoding = $Utf8NoBom
} catch {}
$OutputEncoding = $Utf8NoBom

Add-Type -AssemblyName System.IO.Compression.FileSystem

$RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$BuildGradlePath = Join-Path $RepoRoot "app\build.gradle"

function Write-Step([string]$Message) {
    Write-Host ""
    Write-Host ">>> $Message" -ForegroundColor Cyan
}

function Write-Pass([string]$Message) {
    Write-Host "  [OK] $Message" -ForegroundColor Green
}

function Fail([string]$Message) {
    throw "发布中止：$Message"
}

function Get-LowerSha256([string]$Path) {
    return (Get-FileHash -Path $Path -Algorithm SHA256).Hash.ToLowerInvariant()
}

function Write-Utf8NoBom([string]$Path, [string]$Content) {
    $parent = Split-Path -Parent $Path
    if ($parent -and -not (Test-Path $parent)) { New-Item -ItemType Directory -Path $parent -Force | Out-Null }
    [System.IO.File]::WriteAllText($Path, $Content, $Utf8NoBom)
}

function Convert-SecureStringToPlain([System.Security.SecureString]$Secure) {
    if ($null -eq $Secure -or $Secure.Length -eq 0) { return "" }
    $bstr = [System.Runtime.InteropServices.Marshal]::SecureStringToBSTR($Secure)
    try { return [System.Runtime.InteropServices.Marshal]::PtrToStringBSTR($bstr) }
    finally { [System.Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr) }
}

function Resolve-Tool([string]$Name, [string[]]$Candidates) {
    foreach ($c in $Candidates) {
        if (-not [string]::IsNullOrWhiteSpace($c) -and (Test-Path $c)) { return $c }
    }
    $cmd = Get-Command $Name -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    Fail "未找到所需工具 [$Name]，请检查 JAVA_HOME / ANDROID_HOME / PATH"
}

function Resolve-LatestBuildTools([string]$SdkDir) {
    if ([string]::IsNullOrWhiteSpace($SdkDir)) { return "" }
    $btRoot = Join-Path $SdkDir "build-tools"
    if (-not (Test-Path $btRoot)) { return "" }
    $dirs = @(Get-ChildItem $btRoot -Directory | Sort-Object Name -Descending)
    if ($dirs.Count -eq 0) { return "" }
    return $dirs[0].FullName
}

function Parse-BuildGradleVersion([string]$Path) {
    if (-not (Test-Path $Path)) { Fail "找不到 $Path" }
    $text = [System.IO.File]::ReadAllText($Path, [System.Text.Encoding]::UTF8)
    $codeMatch = [regex]::Match($text, "(?m)^\s*versionCode\s+(\d+)\s*$")
    $nameMatch = [regex]::Match($text, "(?m)^\s*versionName\s+['""]([^'""]+)['""]\s*$")
    if (-not $codeMatch.Success -or -not $nameMatch.Success) {
        Fail "无法从 $Path 解析 versionCode / versionName"
    }
    return [PSCustomObject]@{
        VersionCode = [int]$codeMatch.Groups[1].Value
        VersionName = $nameMatch.Groups[1].Value.Trim()
    }
}

function Extract-DefaultSummary([string]$NotesLf, [string]$Ver) {
    $bullets = @()
    foreach ($line in ($NotesLf -split "`n")) {
        if ($line -match '^\s*-\s+\*\*(.+?)\*\*') {
            $bullets += $Matches[1].Trim().TrimEnd('：', ':')
        }
    }
    if ($bullets.Count -gt 0) {
        return ($bullets | Select-Object -First 4) -join "；" + "。"
    }
    return "独立 Chromium $Ver 正式版更新，包含稳定性与性能优化。"
}

function Invoke-GhApi([string]$GhPath, [string[]]$ApiArgs) {
    for ($attempt = 1; $attempt -le 4; $attempt++) {
        $prevErr = $ErrorActionPreference; $ErrorActionPreference = 'Continue'
        $out = & $GhPath api @ApiArgs 2>&1
        $code = $LASTEXITCODE; $ErrorActionPreference = $prevErr
        if ($code -eq 0) { return ($out -join "`n") }
        if ($attempt -lt 4) {
            Write-Warning ("GitHub API 重试 ($attempt/3): " + ($ApiArgs -join " "))
            Start-Sleep -Seconds ($attempt * 2)
        }
    }
    Fail ("GitHub API 失败: gh api " + ($ApiArgs -join " "))
}

function Put-GitHubFile([string]$GhPath, [string]$RepoSlug, [string]$Branch, [string]$FilePath, [string]$Utf8Content, [string]$CommitMessage) {
    $metaRaw = Invoke-GhApi $GhPath @("repos/$RepoSlug/contents/$($FilePath)?ref=$Branch")
    $meta = $metaRaw | ConvertFrom-Json
    $b64 = [Convert]::ToBase64String($Utf8NoBom.GetBytes($Utf8Content))
    $payload = [ordered]@{
        message   = $CommitMessage
        content   = $b64
        sha       = $meta.sha
        branch    = $Branch
        committer = [ordered]@{
            name  = "PocketChat development"
            email = "pocketchat@users.noreply.github.com"
        }
    } | ConvertTo-Json -Depth 4

    $tmp = Join-Path $env:TEMP ("pocketchat-gh-put-" + [Guid]::NewGuid().ToString("N") + ".json")
    try {
        Write-Utf8NoBom $tmp $payload
        $sha = Invoke-GhApi $GhPath @("-X", "PUT", "repos/$RepoSlug/contents/$FilePath", "--input", $tmp, "--jq", ".commit.sha")
        return $sha.Trim()
    } finally {
        Remove-Item $tmp -Force -ErrorAction SilentlyContinue
    }
}

# --- Auto-derive version, git revision, and paths ---
$gradleVer     = Parse-BuildGradleVersion $BuildGradlePath
$Version       = $gradleVer.VersionName
$VersionCode   = $gradleVer.VersionCode
if ($QualifiedFromCode -le 0) { $QualifiedFromCode = [Math]::Max(1, $VersionCode - 1) }

$Channel         = "stable"
$CandidateNumber = 0
$ReleaseTag      = "v$Version-chromium"
$ReleaseBranch   = "release/chromium-$Version"
$ReleaseTitle    = "$Version · 元婴期院士正式版"
$AssetName       = "PocketChat-$Version-chromium-arm64.apk"
$DownloadUrl     = "https://github.com/$Repo/releases/download/$ReleaseTag/$AssetName"
$MaxApkBytes     = 512L * 1024L * 1024L

if ([string]::IsNullOrWhiteSpace($UnsignedApkPath)) {
    $UnsignedApkPath = Join-Path $RepoRoot "app\build\outputs\apk\release\app-arm64-v8a-release-unsigned.apk"
}
if ([string]::IsNullOrWhiteSpace($NotesPath)) {
    $NotesPath = Join-Path $RepoRoot "docs\RELEASE-v$Version.md"
}
if ([string]::IsNullOrWhiteSpace($DistDir)) {
    $DistDir = Join-Path $RepoRoot "build\release-dist\v$Version"
}
New-Item -ItemType Directory -Path $DistDir -Force | Out-Null

# Resolve toolchain from environment or common local paths
$ToolchainRoot = Join-Path (Split-Path -Parent (Split-Path -Parent $RepoRoot)) "pocketchat-arm64-toolchain"
$SdkDir = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } elseif ($env:ANDROID_SDK_ROOT) { $env:ANDROID_SDK_ROOT } else { Join-Path $ToolchainRoot "sdk" }
$BuildToolsDir = Resolve-LatestBuildTools $SdkDir
if ([string]::IsNullOrWhiteSpace($BuildToolsDir)) { Fail "找不到 Android SDK build-tools（ANDROID_HOME=$SdkDir）" }

$JavaExe      = Resolve-Tool "java" @(
    $(if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME "bin\java.exe" } else { "" }),
    (Join-Path $ToolchainRoot "jdk-25.0.5.1+2\bin\java.exe")
)
$ZipalignExe  = Resolve-Tool "zipalign" @((Join-Path $BuildToolsDir "zipalign.exe"))
$Aapt2Exe     = Resolve-Tool "aapt2" @((Join-Path $BuildToolsDir "aapt2.exe"))
$ApkSignerJar = Resolve-Tool "apksigner.jar" @((Join-Path $BuildToolsDir "lib\apksigner.jar"))
$remotePreflight = !$DryRun -or $CheckRemote
$GhExe = if ($remotePreflight) { Resolve-Tool "gh" @("C:\Program Files\GitHub CLI\gh.exe") }
$CurlExe      = Resolve-Tool "curl.exe" @("C:\Windows\System32\curl.exe")

if ([string]::IsNullOrWhiteSpace($KeystorePath)) {
    if ($env:POCKET_KEYSTORE_PATH) { $KeystorePath = $env:POCKET_KEYSTORE_PATH }
}

$SourceCommit = (git -C $RepoRoot rev-parse HEAD).Trim()
$SourceTree   = (git -C $RepoRoot rev-parse 'HEAD^{tree}').Trim()

function Verify-ApkContract([string]$ApkPath, [string]$Label) {
    if (-not (Test-Path $ApkPath)) { Fail "找不到 $Label APK: $ApkPath" }
    $fi = Get-Item $ApkPath
    $sha = Get-LowerSha256 $ApkPath
    if ($fi.Length -le 0 -or $fi.Length -gt $MaxApkBytes) {
        Fail "$Label APK 体积超出限制 ($($fi.Length) bytes > $MaxApkBytes bytes)"
    }
    $badging = & $Aapt2Exe dump badging $ApkPath
    if ($LASTEXITCODE -ne 0) { Fail "aapt2 dump badging 失败: $ApkPath" }
    $badgingText = $badging -join "`n"
    if ($badgingText -notmatch "package: name='local\.pocketchat' versionCode='$VersionCode' versionName='$([regex]::Escape($Version))'") {
        Fail "$Label APK 包名或版本不匹配 (期望 local.pocketchat / $VersionCode / $Version)"
    }
    if ($badgingText -notmatch "minSdkVersion:'31'") { Fail "$Label APK minSdkVersion 不是 31" }
    if ($badgingText -notmatch "native-code: 'arm64-v8a'") { Fail "$Label APK native-code 不是 arm64-v8a" }
    if ($badgingText -match 'android\.permission\.(?:READ_PHONE_STATE|READ_EXTERNAL_STORAGE|WRITE_EXTERNAL_STORAGE)\b') {
        Fail "$Label APK 含有不应合并的旧版存储或电话权限"
    }
    if ($badgingText -match "application-debuggable") { Fail "$Label APK 含有 application-debuggable 标志，禁止发布！" }

    $tree = & $Aapt2Exe dump xmltree $ApkPath --file AndroidManifest.xml
    if ($LASTEXITCODE -ne 0) { Fail "aapt2 dump xmltree 失败: $ApkPath" }
    # Match only attributes belonging to this element, never names of nested intent filters.
    $portrait = @('BrandLaunchActivity', 'EnvironmentResetActivity', 'EnvironmentDeleteActivity',
                  'AppUpdateActivity', 'QrScanActivity') + @(1..7 | ForEach-Object { "ProfileActivity$_" })
    $adaptive = @('BrowserActivity', 'MainActivity', 'WindowHomeActivity', 'AppSettingsActivity', 'ExtensionsActivity',
                  'DownloadCenterActivity', 'NetworkImportActivity', 'EnvironmentConfigBackupActivity', 'SyncedBrowserActivity') +
                @(1..7 | ForEach-Object { 'BrowserActivity$Profile' + $_ })
    $seen = @()
    $portraitCount = 0
    $adaptiveCount = 0
    for ($i = 0; $i -lt $tree.Count; $i++) {
        if ($tree[$i] -notmatch '^\s*E: activity\s') { continue }
        $name = ''
        $orientation = ''
        for ($j = $i + 1; $j -lt $tree.Count -and $tree[$j] -match '^\s*A:'; $j++) {
            if ($tree[$j] -match 'android:name\(0x01010003\)="local\.pocketchat\.([^"]+)"') {
                $name = $Matches[1]
            }
            if ($tree[$j] -match 'android:screenOrientation\(0x0101001e\)=(\d+)\s*$') {
                $orientation = $Matches[1]
            }
        }
        if (!$name -or $seen -ccontains $name) { Fail "$Label APK 未知或重复的 Activity ($name)" }
        $seen += $name
        if ($portrait -ccontains $name -and $orientation -eq '1') { $portraitCount++ }
        elseif ($adaptive -ccontains $name -and $orientation -eq '2') { $adaptiveCount++ }
        else { Fail "$Label APK 屏幕方向契约异常 ($name, orientation=$orientation)" }
    }
    if ($portraitCount -ne 12 -or $adaptiveCount -ne 16 -or $seen.Count -ne 28) {
        Fail "$Label APK Activity 集合不完整 (portrait=$portraitCount, user=$adaptiveCount)"
    }

    $treeText = $tree -join "`n"
    if ($treeText -notmatch 'UPDATE_CHANNEL"[\s\S]{0,200}value\(0x01010024\)="stable"') {
        Fail "$Label APK UPDATE_CHANNEL 不是 stable"
    }
    if ($treeText -notmatch 'CANDIDATE_NUMBER"[\s\S]{0,200}value\(0x01010024\)=0\b') {
        Fail "$Label APK CANDIDATE_NUMBER 不是 0"
    }

    $zip = [System.IO.Compression.ZipFile]::OpenRead($ApkPath)
    try {
        $entries = @($zip.Entries | ForEach-Object { $_.FullName })
        if ($entries -notcontains 'lib/arm64-v8a/libcef.so') { Fail "$Label APK 缺少 lib/arm64-v8a/libcef.so" }
        if ($entries -notcontains 'lib/arm64-v8a/libmihomo.so') { Fail "$Label APK 缺少 lib/arm64-v8a/libmihomo.so" }
        if ($entries -cnotcontains 'lib/arm64-v8a/libpocket_core.so') { Fail "$Label APK 缺少 lib/arm64-v8a/libpocket_core.so" }
        if ($entries -cnotcontains 'lib/arm64-v8a/libiroh_ffi.so') { Fail "$Label APK 缺少 lib/arm64-v8a/libiroh_ffi.so" }
        $forbidden = @($entries | Where-Object { $_ -match '\.(jks|p12|keystore|pem|key)$' -or $_ -match '^assets/.*(test|fixture)' })
        if ($forbidden.Count -gt 0) { Fail ("$Label APK 包含敏感或测试文件: " + ($forbidden -join ", ")) }
    } finally { $zip.Dispose() }

    Write-Pass "$Label APK 校验通过 (bytes=$($fi.Length), $([Math]::Round($fi.Length/1MB,2)) MB, sha256=$sha, portraitActivities=$portraitCount, adaptiveActivities=$adaptiveCount)"
    return [PSCustomObject]@{ Bytes = [int64]$fi.Length; Sha256 = $sha; PortraitActivities = [int]$portraitCount }
}

function Assert-AppUpdateContract([string]$ManifestJson, [string]$FeedJson) {
    $manifestBytes = $Utf8NoBom.GetByteCount($ManifestJson)
    if ($manifestBytes -gt 65536) { Fail "release-manifest.json 超过 65536 字节上限 ($manifestBytes bytes)" }
    $parsedManifest = $ManifestJson | ConvertFrom-Json
    $parsedFeed     = $FeedJson | ConvertFrom-Json
    foreach ($pair in @(@{ Name = "release-manifest.json"; Obj = $parsedManifest }, @{ Name = "app-updates/latest.json"; Obj = $parsedFeed })) {
        $n = $pair.Name; $o = $pair.Obj
        if ($o.schema -ne 1) { Fail "$n schema != 1" }
        if ($o.package -ne "local.pocketchat") { Fail "$n package != local.pocketchat" }
        if ($o.version -ne $Version) { Fail "$n version != $Version" }
        if ($o.versionCode -ne $VersionCode) { Fail "$n versionCode != $VersionCode" }
        if ($o.abi -ne "arm64-v8a") { Fail "$n abi != arm64-v8a" }
        if ($o.minSdk -lt 31 -or $o.minSdk -gt 100) { Fail "$n minSdk 无效" }
        if ($o.bytes -le 0 -or $o.bytes -gt $MaxApkBytes) { Fail "$n bytes 无效" }
        if ($o.sha256 -cnotmatch '^[a-f0-9]{64}$') { Fail "$n sha256 格式无效" }
        if ($o.signerSha256 -cne $ExpectedSignerSha256) { Fail "$n signerSha256 不匹配" }
        if ($o.downloadUrl -cne $DownloadUrl) { Fail "$n downloadUrl 不匹配" }
        if ($o.channel -cne $Channel) { Fail "$n channel != $Channel" }
        if ($o.candidateNumber -ne $CandidateNumber) { Fail "$n candidateNumber != $CandidateNumber" }
        if ($o.releaseTag -cne $ReleaseTag) { Fail "$n releaseTag != $ReleaseTag" }
        if ($o.notesRole -cne "user") { Fail "$n notesRole != user" }
        if ([string]::IsNullOrWhiteSpace($o.notes) -or $o.notes.Length -gt 12000) { Fail "$n notes 长度无效" }
        if ($o.sourceCommit -cnotmatch '^[a-f0-9]{40}$') { Fail "$n sourceCommit 无效" }
    }
    if ($parsedManifest.file -cne $AssetName -or $parsedManifest.filename -cne $AssetName) { Fail "manifest file/filename 不匹配" }
    if ($parsedManifest.debuggable -ne $false -or $parsedManifest.testActivitiesPresent -ne $false) { Fail "manifest debuggable/testActivitiesPresent 必须为 false" }
    if ($parsedFeed.publishedAt -notmatch '^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}Z$') { Fail "latest.json publishedAt 格式无效" }
    Write-Pass "release-manifest.json ($manifestBytes bytes) 与 app-updates/latest.json 全部通过客户端更新协议校验"
}

function Build-HomepageReadme([string]$CurrentReadme, [string]$SummaryText) {
    $newHeader = @"
# 元婴期院士 · Yuanying Chat

## 最新正式版 $Version（$VersionCode）

$SummaryText

沿用原正式版签名，可直接覆盖安装，原有环境、网页登录会话、网络配置、网页缩放与下载记录均会保留。

- [下载 $Version 正式安装包（Android ARM64）]($DownloadUrl)
- [正式发布说明与校验信息](https://github.com/$Repo/releases/tag/$ReleaseTag)
- [$Version 对应源码](https://github.com/$Repo/tree/$ReleaseTag)
- [应用内更新清单](https://raw.githubusercontent.com/$Repo/app-updates/latest.json)

安装包沿用原正式版签名。开发和构建请使用上方的源码标签。

---
"@
    $normalizedCurrent = $CurrentReadme -replace "`r`n", "`n"
    $normalizedHeader  = ($newHeader -replace "`r`n", "`n").TrimEnd("`n")
    $sepMatch = [regex]::Match($normalizedCurrent, "(?m)^---[ \t]*$")
    if (-not $sepMatch.Success) { Fail "main 分支 README.md 未找到 '---' 分隔线，拒绝覆盖" }
    $out = $normalizedHeader + $normalizedCurrent.Substring($sepMatch.Index + $sepMatch.Length)
    if (-not $out.EndsWith("`n")) { $out += "`n" }
    return $out
}

# ==============================================================================
# Step 1: Preflight checks
# ==============================================================================
Write-Step "1/8 检查版本 ($Version / $VersionCode)、Git 工作区与发布说明"
$dirty = git -C $RepoRoot status --porcelain
if ($dirty -and -not $AllowDirty -and -not $DryRun) {
    Fail "Git 工作区存在未提交改动，请先提交后再发布（或仅在演练时使用 -DryRun / -AllowDirty）"
}
if (-not (Test-Path $UnsignedApkPath)) { Fail "找不到未签名 APK: $UnsignedApkPath" }
if (-not (Test-Path $NotesPath)) { Fail "找不到发布说明: $NotesPath" }
if ($DryRun) {
    Write-Host "DryRun 仅校验未签名包，不使用签名密钥。"
} elseif ([string]::IsNullOrWhiteSpace($KeystorePath) -or -not (Test-Path $KeystorePath)) {
    Fail "找不到签名密钥库，请通过 -KeystorePath 或环境变量 POCKET_KEYSTORE_PATH 指定"
} else {
    Write-Pass "密钥库就绪: $KeystorePath"
}

$notesRaw = [System.IO.File]::ReadAllText($NotesPath, [System.Text.Encoding]::UTF8)
$notesLf  = (($notesRaw -replace "`r`n", "`n").TrimEnd("`n")) + "`n"
if ($notesLf.Length -lt 50 -or $notesLf.Length -gt 12000) { Fail "发布说明长度异常 ($($notesLf.Length) 字符)" }
$NormalizedNotesPath = Join-Path $DistDir "release-notes-v$Version.md"
Write-Utf8NoBom $NormalizedNotesPath $notesLf
if ([string]::IsNullOrWhiteSpace($HomepageSummary)) {
    $HomepageSummary = Extract-DefaultSummary $notesLf $Version
}
Write-Pass "版本=$Version ($VersionCode), HEAD=$SourceCommit, 发布说明=$($notesLf.Length) 字符"

# ==============================================================================
# Step 2: Verify unsigned APK & 16KB page alignment
# ==============================================================================
# zipalign checks ZIP offsets. Validate ELF program headers independently on both ABIs.
$ndk = if ($env:ANDROID_NDK_HOME) { $env:ANDROID_NDK_HOME } elseif ($env:ANDROID_NDK_ROOT) { $env:ANDROID_NDK_ROOT } else { Join-Path $SdkDir 'ndk\27.2.12479018' }
$readelf = Resolve-Tool 'llvm-readelf' @((Join-Path $ndk 'toolchains\llvm\prebuilt\windows-x86_64\bin\llvm-readelf.exe'))
foreach ($abi in 'arm64-v8a', 'x86_64') {
    $folder = Join-Path $RepoRoot "app\src\main\jniLibs\$abi"
    $libraries = @(Get-ChildItem -LiteralPath $folder -Filter '*.so' -File)
    if ($libraries.Name -cnotcontains 'libpocket_core.so') { Fail "缺少 $abi Rust 内核" }
    foreach ($lib in $libraries) {
        $headers = & $readelf -lW $lib.FullName
        if ($LASTEXITCODE) { Fail "无法解析 $abi/$($lib.Name)" }
        $loads = @($headers | Where-Object { $_ -match '^\s*LOAD\s' })
        if (!$loads.Count -or ($loads -notmatch '\s0x4000\s*$')) { Fail "$abi/$($lib.Name) PT_LOAD 未按 16KB 对齐" }
        Write-Pass "$abi/$($lib.Name) PT_LOAD=$($loads.Count) p_align=0x4000"
    }
}
Write-Step "2/8 校验未签名 $Version ARM64 APK 并执行 16KB 页对齐"
$unsignedMeta = Verify-ApkContract -ApkPath $UnsignedApkPath -Label "未签名"
if (-not [string]::IsNullOrWhiteSpace($ExpectedUnsignedSha256) -and ($unsignedMeta.Sha256 -cne $ExpectedUnsignedSha256.ToLowerInvariant())) {
    Fail "未签名 APK SHA-256 不一致！实际=$($unsignedMeta.Sha256)，期望=$ExpectedUnsignedSha256"
}
$AlignedApkPath = Join-Path $DistDir "app-arm64-v8a-release-aligned.apk"
& $ZipalignExe -f -P 16 4 $UnsignedApkPath $AlignedApkPath
if ($LASTEXITCODE -ne 0) { Fail "zipalign -f -P 16 4 失败" }
& $ZipalignExe -c -P 16 4 $AlignedApkPath
if ($LASTEXITCODE -ne 0) { Fail "zipalign -c -P 16 4 校验失败" }
Write-Pass "16KB 页对齐与验证通过"

# ==============================================================================
# Step 3: GitHub auth, source branch/commit, tag check
# ==============================================================================
$ghAuthed = $false
if ($remotePreflight) {
    Write-Step "3/8 校验 GitHub 登录状态、源码提交与标签状态"
    $prevErrAuth = $ErrorActionPreference; $ErrorActionPreference = 'Continue'
    & $GhExe auth status 2>&1 | Out-Null
    $ghAuthed = ($LASTEXITCODE -eq 0); $ErrorActionPreference = $prevErrAuth
    if (-not $ghAuthed) { Fail "gh 未登录，请先执行 gh auth login" }
    Write-Pass "GitHub CLI 登录有效"
} else {
    Write-Step "3/8 本地 DryRun 不连接 GitHub，正式发布仍需校验远端提交与标签"
}

if ($ghAuthed) {
    if ($PushBranch -and -not $DryRun) {
        $helperArg = "credential.helper=!'$($GhExe -replace '\\','/')' auth git-credential"
        $prevErr = $ErrorActionPreference; $ErrorActionPreference = 'Continue'
        & git -C $RepoRoot -c credential.helper= -c $helperArg push "https://github.com/$Repo.git" "HEAD:refs/heads/$ReleaseBranch"
        $pushExit = $LASTEXITCODE; $ErrorActionPreference = $prevErr
        if ($pushExit -ne 0) { Fail "推送 $ReleaseBranch 失败 (exit=$pushExit)" }
        Write-Pass "源码分支 $ReleaseBranch 已推送"
    }

    $prevErrC = $ErrorActionPreference; $ErrorActionPreference = 'Continue'
    $commitCheck = & $GhExe api "repos/$Repo/commits/$SourceCommit" --jq ".sha" 2>&1
    $commitExit = $LASTEXITCODE; $ErrorActionPreference = $prevErrC
    if ($commitExit -ne 0 -or ($commitCheck -join "").Trim() -cne $SourceCommit) {
        if ($DryRun) { Write-Warning "DryRun 提示：远端尚未存在提交 $SourceCommit（正式发布可加 -PushBranch 自动推送）" }
        else { Fail "GitHub 上尚未找到提交 $SourceCommit（可加 -PushBranch 自动推送 $ReleaseBranch）" }
    } else {
        Write-Pass "远端源码提交已存在: $SourceCommit"
    }

    $prevErrTag = $ErrorActionPreference; $ErrorActionPreference = 'Continue'
    $null = & $GhExe release view $ReleaseTag --repo $Repo --json tagName 2>&1
    $tagExists = ($LASTEXITCODE -eq 0); $ErrorActionPreference = $prevErrTag
    if ($tagExists) {
        if ($DryRun) { Write-Warning "DryRun 提示：Release $ReleaseTag 在远端已存在（正式发布新版本前请先递增 app/build.gradle 版本号）" }
        else { Fail "GitHub Release $ReleaseTag 已存在，为防止误覆盖已终止" }
    } else {
        Write-Pass "标签 $ReleaseTag 尚未发布，可安全创建"
    }
}

# ==============================================================================
# Step 4: DryRun preview OR sign APK
# ==============================================================================
$SignedApkPath = Join-Path $DistDir $AssetName
$ManifestPath  = Join-Path $DistDir "release-manifest.json"

function New-ManifestObject([int64]$Bytes, [string]$Sha256, [int]$PortraitCount) {
    return [ordered]@{
        file                            = $AssetName
        package                         = "local.pocketchat"
        version                         = $Version
        versionCode                     = $VersionCode
        bytes                           = $Bytes
        sha256                          = $Sha256
        unsignedSha256                  = $unsignedMeta.Sha256
        signerSha256                    = $ExpectedSignerSha256
        debuggable                      = $false
        testActivitiesPresent           = $false
        sourceCommit                    = $SourceCommit
        sourceTree                      = $SourceTree
        engine                          = $Engine
        abi                             = "arm64-v8a"
        minSdk                          = 31
        portraitActivities              = $PortraitCount
        filename                        = $AssetName
        schema                          = 1
        channel                         = $Channel
        candidateNumber                 = $CandidateNumber
        releaseTag                      = $ReleaseTag
        downloadUrl                     = $DownloadUrl
        notes                           = $notesLf
        notesRole                       = "user"
        nativeRegression                = "passed"
        testDevice                      = $TestDevice
        qualifiedInstallFromVersionCode = $QualifiedFromCode
    }
}

function New-FeedObject([int64]$Bytes, [string]$Sha256, [string]$PublishedAt) {
    return [ordered]@{
        schema          = 1
        package         = "local.pocketchat"
        version         = $Version
        versionCode     = $VersionCode
        abi             = "arm64-v8a"
        minSdk          = 31
        bytes           = $Bytes
        sha256          = $Sha256
        signerSha256    = $ExpectedSignerSha256
        downloadUrl     = $DownloadUrl
        notes           = $notesLf
        notesRole       = "user"
        sourceCommit    = $SourceCommit
        channel         = $Channel
        candidateNumber = $CandidateNumber
        releaseTag      = $ReleaseTag
        publishedAt     = $PublishedAt
    }
}

if ($DryRun) {
    Write-Step "4/8 [DryRun] 验证清单契约、更新通道连续性与首页 README 预览"
    $dryPubAt = (Get-Date).ToUniversalTime().ToString("yyyy-MM-ddTHH:mm:ssZ")
    $mJson = ((((New-ManifestObject $unsignedMeta.Bytes $unsignedMeta.Sha256 $unsignedMeta.PortraitActivities) | ConvertTo-Json -Depth 5) -replace "`r`n", "`n").TrimEnd("`n")) + "`n"
    $fJson = ((((New-FeedObject $unsignedMeta.Bytes $unsignedMeta.Sha256 $dryPubAt) | ConvertTo-Json -Depth 5) -replace "`r`n", "`n").TrimEnd("`n")) + "`n"
    Assert-AppUpdateContract -ManifestJson $mJson -FeedJson $fJson
    Write-Utf8NoBom (Join-Path $DistDir "dryrun-release-manifest.json") $mJson
    Write-Utf8NoBom (Join-Path $DistDir "dryrun-latest.json") $fJson

    if ($ghAuthed) {
        $currentReadme = Invoke-GhApi $GhExe @("repos/$Repo/contents/README.md?ref=main", "-H", "Accept: application/vnd.github.raw+json")
        Write-Utf8NoBom (Join-Path $DistDir "dryrun-main-README.md") (Build-HomepageReadme $currentReadme $HomepageSummary)
        Write-Pass "main 首页 README.md 替换预览校验通过"

        $currentFeed = (Invoke-GhApi $GhExe @("repos/$Repo/contents/latest.json?ref=app-updates", "-H", "Accept: application/vnd.github.raw+json")) | ConvertFrom-Json
        Write-Pass "当前远端 app-updates/latest.json 为 $($currentFeed.version) ($($currentFeed.versionCode))"
    } else {
        $localReadme = [System.IO.File]::ReadAllText((Join-Path $RepoRoot "README.md"), [System.Text.Encoding]::UTF8)
        if ($localReadme -match "(?m)^---[ \t]*$") {
            Write-Utf8NoBom (Join-Path $DistDir "dryrun-main-README.md") (Build-HomepageReadme $localReadme $HomepageSummary)
            Write-Pass "本地 README.md 替换预览校验通过"
        }
    }

    Remove-Item $AlignedApkPath -Force -ErrorAction SilentlyContinue
    Write-Host "`n=== DryRun 全部通过！===" -ForegroundColor Green
    exit 0
}

Write-Step "4/8 使用原正式版证书签名 APK（密码仅在本进程内存使用，结束即销毁）"
$storePlain = $env:POCKET_STORE_PASSWORD
$keyPlain   = $env:POCKET_KEY_PASSWORD
if ([string]::IsNullOrEmpty($storePlain)) {
    $storeSecure = Read-Host "请输入密钥库密码 (Store Password)" -AsSecureString
    $keySecure   = Read-Host "请输入别名 '$KeyAlias' 的密钥密码（若相同直接回车）" -AsSecureString
    $storePlain  = Convert-SecureStringToPlain $storeSecure
    $keyPlain    = Convert-SecureStringToPlain $keySecure
}
if ([string]::IsNullOrEmpty($storePlain)) { Fail "未输入密钥库密码" }
if ([string]::IsNullOrEmpty($keyPlain)) { $keyPlain = $storePlain }

try {
    $env:POCKET_STORE_PASSWORD = $storePlain
    $env:POCKET_KEY_PASSWORD   = $keyPlain
    $storePlain = $null; $keyPlain = $null
    & $JavaExe --enable-native-access=ALL-UNNAMED -jar $ApkSignerJar sign `
        --alignment-preserved true `
        --ks $KeystorePath `
        --ks-key-alias $KeyAlias `
        --ks-pass env:POCKET_STORE_PASSWORD `
        --key-pass env:POCKET_KEY_PASSWORD `
        --out $SignedApkPath `
        $AlignedApkPath
    if ($LASTEXITCODE -ne 0) { Fail "apksigner 签名失败 (exit=$LASTEXITCODE)" }
} finally {
    Remove-Item Env:POCKET_STORE_PASSWORD -ErrorAction SilentlyContinue
    Remove-Item Env:POCKET_KEY_PASSWORD -ErrorAction SilentlyContinue
    Remove-Item $AlignedApkPath -Force -ErrorAction SilentlyContinue
    $storePlain = $null; $keyPlain = $null
}

# ==============================================================================
# Step 5: Verify signed APK & write manifest
# ==============================================================================
Write-Step "5/8 校验已签名 APK 证书指纹、页对齐并生成 release-manifest.json"
$prevErrV = $ErrorActionPreference; $ErrorActionPreference = 'Continue'
$verifyOut = & $JavaExe --enable-native-access=ALL-UNNAMED -jar $ApkSignerJar verify --verbose --print-certs $SignedApkPath 2>&1
$verifyExit = $LASTEXITCODE; $ErrorActionPreference = $prevErrV
if ($verifyExit -ne 0) { Write-Host ($verifyOut -join "`n") -ForegroundColor Red; Fail "apksigner verify 失败" }

$certDigests = @()
foreach ($line in $verifyOut) {
    if ($line -match 'certificate SHA-256 digest:\s*([0-9a-fA-F]{64})') { $certDigests += $Matches[1].ToLowerInvariant() }
}
$uniqueDigests = @($certDigests | Select-Object -Unique)
if ($uniqueDigests.Count -ne 1 -or $uniqueDigests[0] -cne $ExpectedSignerSha256) {
    Fail ("签名证书 SHA-256 不匹配！实际=[" + ($certDigests -join ",") + "]，期望=$ExpectedSignerSha256")
}
Write-Pass "签名证书指纹匹配原正式版: $ExpectedSignerSha256"

& $ZipalignExe -c -P 16 4 $SignedApkPath
if ($LASTEXITCODE -ne 0) { Fail "已签名 APK 16KB 页对齐校验失败" }
$signedMeta = Verify-ApkContract -ApkPath $SignedApkPath -Label "已签名"

$manifestJson = ((((New-ManifestObject $signedMeta.Bytes $signedMeta.Sha256 $signedMeta.PortraitActivities) | ConvertTo-Json -Depth 5) -replace "`r`n", "`n").TrimEnd("`n")) + "`n"
Write-Utf8NoBom $ManifestPath $manifestJson
$checkFeedJson = ((((New-FeedObject $signedMeta.Bytes $signedMeta.Sha256 "2026-12-01T00:00:00Z") | ConvertTo-Json -Depth 5) -replace "`r`n", "`n").TrimEnd("`n")) + "`n"
Assert-AppUpdateContract -ManifestJson $manifestJson -FeedJson $checkFeedJson

# ==============================================================================
# Step 6: Create GitHub Release & verify public HTTPS download
# ==============================================================================
Write-Step "6/8 创建 GitHub Release ($ReleaseTag) 并上传资产"
$prevErrRel = $ErrorActionPreference; $ErrorActionPreference = 'Continue'
& $GhExe release create $ReleaseTag $SignedApkPath $ManifestPath `
    --repo $Repo --target $SourceCommit --title $ReleaseTitle --notes-file $NormalizedNotesPath --latest
$relExit = $LASTEXITCODE; $ErrorActionPreference = $prevErrRel
if ($relExit -ne 0) { Fail "gh release create 失败 (exit=$relExit)" }

$relView = ((& $GhExe release view $ReleaseTag --repo $Repo --json tagName,name,isDraft,isPrerelease,publishedAt,url,assets) -join "`n") | ConvertFrom-Json
if ($relView.isDraft -or $relView.isPrerelease) { Fail "Release 状态异常" }
$PublishedAt = $relView.publishedAt
Write-Pass "Release 创建成功: $($relView.url)"

$VerifyDownloadPath = Join-Path $DistDir "verify-public-download.apk"
try {
    $prevErrCurl = $ErrorActionPreference; $ErrorActionPreference = 'Continue'
    & $CurlExe -fsSL --retry 3 --retry-delay 3 -o $VerifyDownloadPath $DownloadUrl
    $curlExit = $LASTEXITCODE; $ErrorActionPreference = $prevErrCurl
    if ($curlExit -ne 0) { Fail "公网匿名下载验证失败 (curl exit=$curlExit)" }
    $dlLen = (Get-Item $VerifyDownloadPath).Length
    $dlSha = Get-LowerSha256 $VerifyDownloadPath
    if ($dlLen -ne $signedMeta.Bytes -or $dlSha -cne $signedMeta.Sha256) { Fail "公网下载校验不符" }
    Write-Pass "公网匿名回下载校验完全一致 ($dlLen bytes, sha256=$dlSha)"
} finally {
    Remove-Item $VerifyDownloadPath -Force -ErrorAction SilentlyContinue
}

# ==============================================================================
# Step 7: Atomically update app-updates/latest.json via GitHub API
# ==============================================================================
Write-Step "7/8 通过 GitHub API 推进 app-updates/latest.json"
$currentFeed = (Invoke-GhApi $GhExe @("repos/$Repo/contents/latest.json?ref=app-updates", "-H", "Accept: application/vnd.github.raw+json")) | ConvertFrom-Json
if ($currentFeed.versionCode -gt $VersionCode) { Fail "远端 app-updates/latest.json 已有更高版本 ($($currentFeed.versionCode) > $VersionCode)" }
$feedJson = ((((New-FeedObject $signedMeta.Bytes $signedMeta.Sha256 $PublishedAt) | ConvertTo-Json -Depth 5) -replace "`r`n", "`n").TrimEnd("`n")) + "`n"
Assert-AppUpdateContract -ManifestJson $manifestJson -FeedJson $feedJson
Write-Utf8NoBom (Join-Path $DistDir "latest.json") $feedJson
$feedSha = Put-GitHubFile $GhExe $Repo "app-updates" "latest.json" $feedJson "Publish PocketChat $Version ($VersionCode) stable update feed"
Write-Pass "app-updates/latest.json 已推送 ($feedSha)"

# ==============================================================================
# Step 8: Atomically update main/README.md via GitHub API
# ==============================================================================
if (-not $SkipHomepageUpdate) {
    Write-Step "8/8 通过 GitHub API 更新 main 分支首页 README.md"
    $oldReadme = Invoke-GhApi $GhExe @("repos/$Repo/contents/README.md?ref=main", "-H", "Accept: application/vnd.github.raw+json")
    $newReadme = Build-HomepageReadme $oldReadme $HomepageSummary
    $readmeSha = Put-GitHubFile $GhExe $Repo "main" "README.md" $newReadme "Update homepage for PocketChat $Version"
    Write-Pass "main/README.md 已推送 ($readmeSha)"
} else {
    Write-Step "8/8 已跳过首页 README 更新"
}

Write-Host "`n============================================================" -ForegroundColor Green
Write-Host " PocketChat $Version ($VersionCode) 正式版发布全部完成！" -ForegroundColor Green
Write-Host "  Release : $($relView.url)"
Write-Host "  Size    : $($signedMeta.Bytes) bytes ($([Math]::Round($signedMeta.Bytes / 1MB, 2)) MB)"
Write-Host "  SHA-256 : $($signedMeta.Sha256)"
Write-Host "============================================================" -ForegroundColor Green
