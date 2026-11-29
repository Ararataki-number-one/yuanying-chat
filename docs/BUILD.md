# 构建 PocketChat

应用调用 Android 系统提供的 Chromium WebView。正式包按 ABI 单独构建。系统组件通过设备的更新渠道维护，构建时仅需要 AndroidX WebKit 接口。

## 本地编译

安装 JDK 25、Android SDK Platform 37.1 和 Build Tools 37.0.0。将 `JAVA_HOME` 指向 JDK，将 `ANDROID_HOME` 指向 SDK。Gradle Wrapper 固定为 9.8.0，Android Gradle Plugin 固定为 9.4.1。应用最低支持 API 26，目标版本为 API 35。

```bash
./gradlew :app:assembleDebug :app:assembleRelease :app:lintDebug :app:lintRelease :app:testDebugUnitTest
```

Windows 使用 `gradlew.bat`。也可运行 `build.ps1 -Test` 构建调试包。调试包使用 `local.pocketchat.debug`，可与正式包并存。未签名正式包使用 `local.pocketchat`。两套 APK 分别位于 `app/build/outputs/apk/debug/` 和 `app/build/outputs/apk/release/`。

## 检查正式 APK

```bash
python3 tools/verify-system-webview-apk.py \
  app/build/outputs/apk/release/app-arm64-v8a-release-unsigned.apk \
  --aapt2 "$ANDROID_HOME/build-tools/37.0.0/aapt2" --abi arm64-v8a
```

Windows 使用 `aapt2.exe`。验证调试包时加 `--debug`，验证模拟器包时选择对应的 `x86_64` ABI。脚本读取二进制清单、APK 文件项和 DEX，核对应用身份、竖屏权限、网络库和 WebView 预期内容，并检查 APK 是否带有旧内核载荷。

## Android 回归

在独立设备或模拟器中，测试默认环境仪表盘、继续浏览、环境切换、设置和下载中心。两个环境应分别保存网页数据。在有条件的设备上测试普通 PDF、gzip PDF、文件名与保存内容，并重启确认下载记录仍可查找。真实网站登录请使用专用测试账号。

覆盖升级使用相同包名和原正式签名证书。实际验证时，使用已有测试数据的独立实例，确认环境、已保存文件和下载记录可用。首次切到系统 Chromium 的环境需要在新网页重新登录。验收后再安排正式签名和更新源。

## 入口、出口与加密存储回归

入口和出口订阅分别保存地址、节点、更新状态和独立标识。环境保留自己的入口、出口快照。共享订阅刷新保留正在使用的环境配置。

加密文件的恢复、读取、发布和删除使用 `SealedFileIo`。保持原 Keystore 别名、GCM 数据格式和环境标识。可以运行以下主机测试。

```bash
python3 tests/sealed-file-host/run.py --java-home "$JAVA_HOME"
```
