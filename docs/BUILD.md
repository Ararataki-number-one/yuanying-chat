# 构建 PocketChat

自 2.2.0 起，应用直接内置独立 Chromium 158 内核（Cefrium 0.22.0，LGPL-3.0-or-later），不再依赖 Android 系统 WebView。正式包按 ABI（`arm64-v8a` / `x86_64`）分别构建。

## 本地编译

安装 JDK 25、Android SDK Platform 37.1 和 Build Tools 37.0.0。将 `JAVA_HOME` 指向 JDK，将 `ANDROID_HOME` 指向 SDK。Gradle Wrapper 固定为 9.8.0，Android Gradle Plugin 固定为 9.4.1。应用最低支持 API 26，目标版本为 API 35。

```bash
./gradlew :app:assembleDebug :app:assembleRelease :app:lintDebug :app:lintRelease :app:testDebugUnitTest
```

Windows 使用 `gradlew.bat`。也可运行 `build.ps1 -Test` 构建调试包。调试包使用 `local.pocketchat.debug`，可与正式包并存。未签名正式包使用 `local.pocketchat`。两套 APK 分别位于 `app/build/outputs/apk/debug/` 和 `app/build/outputs/apk/release/`。

## 正式签名与发布校验

正式包需先执行 16 KiB 对齐（`zipalign -f -P 16 4`），再使用原正式签名证书（SHA-256 `f0afa2ef2b9ac68020b374276318b12d2bb4de65d2a3b788194de551356b9434`）配合 `apksigner sign --alignment-preserved true` 本地签名，切勿将密钥或口令提交到仓库或 CI。

## Android 回归

在独立设备或模拟器中，测试冷启动电脑版 1080px 视口、单活动环境切换、OAuth 弹窗、`target="_blank"` 与 Blob 下载、`<input type="file">` 文件上传、`beforeunload` 返回键取消、多环境独立代理隔离与跨进程修改首页、设置和下载中心。真实网站登录请使用专用测试账号。

覆盖升级使用相同包名和原正式签名证书。首次切到内置独立 Chromium 158 的环境需要在新网页重新登录，原有环境列表、网络配置和下载记录保持保留。

## 入口、出口与加密存储回归

入口和出口订阅分别保存地址、节点、更新状态和独立标识。环境保留自己的入口、出口快照。共享订阅刷新保留正在使用的环境配置。

加密文件的恢复、读取、发布和删除使用 `SealedFileIo`。保持原 Keystore 别名、GCM 数据格式和环境标识。可以运行以下主机测试。

```bash
python3 tests/sealed-file-host/run.py --java-home "$JAVA_HOME"
```
