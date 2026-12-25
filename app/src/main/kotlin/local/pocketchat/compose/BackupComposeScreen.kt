package local.pocketchat

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.preference.*
import io.github.neoruaa.glasmio.ui.*

/** Only progress text enters Compose. Secrets remain in the secure Activity dialogs. */
internal class BackupComposeScreen(private val host: EnvironmentConfigBackupActivity) {
    private var notice by mutableStateOf("")

    fun message(value: String) {
        notice = value
    }

    fun view() = ComposeView(host).apply {
        setContent { PocketGlasmioTheme { Backup() } }
    }

    @Composable
    private fun Backup() {
        val s = workspaceStrings()
        val portable = PocketRustCore.isNativeActive()
        PocketGlasmioScaffold(
            host, AppHub.SETTINGS, s("备份与迁移", "Backup and transfer"), back = host::finish
        ) {
            if (notice.isNotEmpty()) item("progress", contentType = "progress") {
                GlasmioCard(Modifier.fillMaxWidth()) {
                    Text(
                        notice,
                        Modifier.padding(16.dp).semantics { liveRegion = LiveRegionMode.Polite },
                        style = IosTypography.subheadline
                    )
                }
            }
            item("restore", contentType = "group") {
                Column {
                    GlasmioPreferenceGroupTitle(s("导入", "Import"))
                    GlasmioGroupedList {
                        GlasmioListRow(
                            title = s("从文件恢复", "Restore from file"),
                            subtitle = s(
                                "选择 .pcenv 或 .pocketcfg 文件，解密预览后创建新环境。",
                                "Preview an encrypted .pcenv or .pocketcfg file and create a new space."
                            ),
                            systemName = "folder", showTopSeparator = false, onClick = host::chooseBackupFile
                        )
                    }
                }
            }
            item("export", contentType = "group") {
                Column {
                    GlasmioPreferenceGroupTitle(s("导出加密文件", "Export encrypted files"))
                    GlasmioGroupedList {
                        ExportEntry(
                            "arrow.left.arrow.right", s("Android 与 iPad 互传", "Android and iPad transfer"),
                            if (portable) s(
                                "迁移名称、地区标签、指纹配置和拦截白名单。恢复时生成新种子。",
                                "Transfer the name, region, fingerprint settings and allowlist. Import creates a fresh seed."
                            ) else s("跨端迁移需要 Rust 内核。", "Cross-platform transfer requires Rust Core."),
                            "PCENV.v2", "Argon2id", first = true, enabled = portable
                        ) { host.choosePcenvSource(true) }
                        ExportEntry(
                            "externaldrive", s("Android 全量备份", "Full Android backup"),
                            s(
                                "可选指纹、网络、书签、白名单和密码本。要包含登录 Cookie，请从浏览器菜单打包。",
                                "Choose fingerprints, network, bookmarks, allowlist and vault. Export from the browser menu to include session cookies."
                            ),
                            "PCENV.v1", "PBKDF2"
                        ) { host.choosePcenvSource(false) }
                        GlasmioListRow(
                            title = s("轻量模板", "Lightweight template"),
                            subtitle = s("仅含名称、显示方式和偏好设置。", "Only the name, display and preferences."),
                            detail = ".pocketcfg", systemName = "document", onClick = host::chooseSource
                        )
                    }
                    PocketGroupedFooter(
                        s("请妥善保管备份密码，遗失后无法解密。", "Keep your backup password safe. It cannot be recovered.")
                    )
                }
            }
        }
    }

    @Composable
    private fun ExportEntry(
        icon: String, title: String, summary: String, format: String, kdf: String,
        first: Boolean = false, enabled: Boolean = true, action: () -> Unit
    ) {
        GlasmioPreferenceEntry(
            title = { Text(title) },
            icon = { SfIcon(icon, null, size = 22.dp, tint = LocalGlassColors.current.accent) },
            description = summary,
            content = {
                Text(
                    "$kdf · AES-256-GCM", Modifier.padding(top = 4.dp),
                    style = GlasmioTheme.textStyles.caption1, color = LocalGlassColors.current.secondaryContent
                )
            },
            trailingContent = {
                SemanticStatusPill(
                    label = format,
                    tone = if (enabled && format == "PCENV.v2") StatusTone.POSITIVE else StatusTone.NEUTRAL,
                    onClick = if (enabled) action else null,
                )
            },
            showTopSeparator = !first,
            isEnabled = enabled,
            onClick = action
        )
    }
}
