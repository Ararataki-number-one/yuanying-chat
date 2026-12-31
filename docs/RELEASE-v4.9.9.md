# PocketChat 4.9.9-chromium (versionCode 195)

本次更新专注极致轻量化，在不削减任何功能、图标与运行时能力的前提下，将安装包体积直降约 82.2 MiB（-35.4%）。

- **SF Symbols 图标库按需无损裁剪**：基于静态源码、9 个内置插件、动态图标清单及 Glasmio 运行时字节码常量池，自动计算含 RTL 与系统变体的完整传递闭包，将 73 分片（71.18 MiB）无损精简为单分片 1.44 MiB（220 个规范图标、0 缺失、零精度重编码）。
- **剔除误打入安卓包的桌面端动态库**：通过 Gradle 资源排除规则移除 `win32`/`darwin`/`linux` 桌面端 `iroh_ffi` 库与冗余调试资源，减少约 11.04 MiB 安装包占用并彻底清零第三方桌面构建路径。
- **Rust 核心库 `libpocket_core.so` 深度瘦身**：在保留 `panic = "unwind"` 异常边界、191/191 冻结导出、31/31 UniFFI 校验和、23/23 Direct JNI、16 KiB ELF 对齐与 `rusqlite` `opt-level = 3` 性能的前提下，启用 `opt-level = "s"` + Fat LTO + `strip = "symbols"`，ARM64 体积下降 38.3%（11.43 → 7.06 MiB），x86_64 下降 33.7%（11.18 → 7.42 MiB）。
- 全部核心功能（包括手机独立晚点名、跨端互联、AI 额度、加密云同步与 8 槽多环境浏览器）与 Release Lint（0 错误、0 警告）均完整通过验收。
