package local.pocketchat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.*
import top.yukonga.miuix.kmp.preference.ArrowPreference

/** Only progress text enters Compose. Secrets remain in the secure Activity dialogs. */
internal class BackupComposeScreen(private val host: EnvironmentConfigBackupActivity) {
    private var notice by mutableStateOf("")

    fun message(value: String) {
        notice = value
    }

    fun view() = ComposeView(host).apply {
        setContent { PocketComposeTheme { Backup() } }
    }

    @Composable
    private fun Backup() {
        val s = workspaceStrings()
        val portable = PocketRustCore.isNativeActive()
        PocketThemeState.revision
        Box(
            Modifier.fillMaxSize().background(Color(DesignUi.BG))
                .systemBarsPadding().displayCutoutPadding().imePadding(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                Modifier.widthIn(max = 720.dp).fillMaxWidth()
                    .verticalScroll(rememberScrollState()).padding(horizontal = 18.dp).padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                WorkspaceHeading(s("备份与迁移", "Backup and transfer")) {
                    WorkspacePill(s("返回", "Back")) { host.finish() }
                }
                if (notice.isNotEmpty()) WorkspaceNotice(notice)
                PocketCard(Modifier.fillMaxWidth()) {
                    ArrowPreference(
                        startAction = { WorkspaceGlyph(MiuixIcons.Symbol.Folder) },
                        title = s("从文件恢复", "Restore from file"),
                        summary = s(
                            "选择 .pcenv 或 .pocketcfg 文件，解密预览后创建新环境。",
                            "Preview an encrypted .pcenv or .pocketcfg file and create a new environment."
                        ),
                        onClick = { host.chooseBackupFile() }
                    )
                }
                GroupHeading(s("导出加密文件", "Export encrypted files"))
                PocketCard(Modifier.fillMaxWidth()) {
                    FormatBadge("PCENV.v2", "Argon2id")
                    ArrowPreference(
                        startAction = { WorkspaceGlyph(MiuixIcons.Symbol.ComputerBackupRestore) },
                        title = s("Android 与 iPad 互传", "Transfer between Android and iPad"),
                        summary = if (portable) s(
                            "迁移名称、地区标签、指纹配置和拦截白名单。恢复时生成新种子。",
                            "Transfer name, region, fingerprint settings and allowlist. Import generates a fresh seed."
                        ) else s("跨端迁移需要 Rust 内核。", "Cross-platform transfer requires Rust Core."),
                        enabled = portable,
                        onClick = { host.choosePcenvSource(true) }
                    )
                }
                PocketCard(Modifier.fillMaxWidth()) {
                    FormatBadge("PCENV.v1", "PBKDF2")
                    ArrowPreference(
                        startAction = { WorkspaceGlyph(MiuixIcons.Symbol.PhoneBackupRestore) },
                        title = s("Android 全量备份", "Full Android backup"),
                        summary = s(
                            "可选指纹、网络、书签、白名单和密码本。要包含登录 Cookie，请从浏览器菜单打包。",
                            "Choose fingerprints, network, bookmarks, allowlist and vault. Export from the browser menu to include session cookies."
                        ),
                        onClick = { host.choosePcenvSource(false) }
                    )
                }
                PocketCard(Modifier.fillMaxWidth()) {
                    ArrowPreference(
                        startAction = { WorkspaceGlyph(MiuixIcons.Symbol.File) },
                        title = s("轻量模板", "Lightweight template") + "  .pocketcfg",
                        summary = s("仅含名称、显示方式和偏好设置。", "Only the name, display and preferences."),
                        onClick = { host.chooseSource() }
                    )
                }
                Text(
                    s("请妥善保管备份密码，遗失后无法解密。", "Keep the password safe. It cannot be recovered."),
                    Modifier.padding(horizontal = 8.dp), fontSize = 14.sp, color = Color(DesignUi.MUTED)
                )
            }
        }
    }

    @Composable
    private fun FormatBadge(version: String, kdf: String) {
        PocketThemeState.revision
        Row(
            Modifier.padding(start = 18.dp, end = 18.dp, top = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                version,
                Modifier.background(Color(DesignUi.BLUE).copy(alpha = .12f), PocketPill)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                color = Color(DesignUi.BLUE), fontWeight = FontWeight.Bold, fontSize = 13.sp
            )
            Text("$kdf · AES-256-GCM", fontSize = 13.sp, color = Color(DesignUi.MUTED))
        }
    }
}
