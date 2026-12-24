package local.pocketchat

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.preference.*
import io.github.neoruaa.glasmio.ui.*

/** Both the standalone activity and an environment owner display the same settings workspace. */
internal class SettingsComposeScreen(private val host: ThemedActivity) {
    private var revision by mutableIntStateOf(0)
    private var status by mutableStateOf("")
    private var rebuilding by mutableStateOf(false)

    fun view() = ComposeView(host).apply {
        setContent { PocketGlasmioTheme { Settings() } }
    }

    fun refresh() {
        val ticket = ++revision
        PocketMemoryStore.status(host) { text ->
            // The first line is the low-level engine diagnostic, available via the report.
            if (ticket == revision && !host.isDestroyed) status = text.substringAfterLast('\n')
        }
    }

    private fun rebuildIndex() {
        if (rebuilding) return
        rebuilding = true
        PocketMemoryStore.rebuild(host) {
            rebuilding = false
            if (!host.isDestroyed && !host.isFinishing) refresh()
        }
    }

    @Composable
    private fun Settings() {
        val s = workspaceStrings()
        val version = remember { AppVersion.name(host) }
        var showNotes by remember { mutableStateOf(false) }
        val hub = (host as? MainActivity)?.hub
        PocketGlasmioScaffold(host, AppHub.SETTINGS, s("设置", "Settings"), select = hub?.let { it::select }) {
            item("identity") { Identity(s, version) }
            item("startup") { StartupPreferences(s) }
            item("services") { ServicePreferences(s) }
            item("help") {
                val update = remember(revision) { AppUpdateManager.settingsSummary(host) }
                Column {
                    GlasmioPreferenceGroupTitle(s("帮助与更新", "Help and updates"))
                    GlasmioGroupedList {
                        Entry("arrow.trianglehead.2.clockwise.rotate.90", s("检查更新", "Check for updates"), update, first = true) {
                            AppUpdates.open(host)
                        }
                        Entry("text.page.badge.magnifyingglass", s("导出脱敏诊断报告", "Export redacted diagnostics")) {
                            DiagnosticReport.show(host)
                        }
                        Entry("sparkles", s("版本说明", "Release notes"), version) { showNotes = true }
                        Entry("exclamationmark.bubble", s("问题与建议", "Feedback")) { FeedbackUi.open(host) }
                        Entry("info.circle", s("功能支持范围", "Supported features")) { DesignSettingsUi.capabilities(host) }
                    }
                }
            }
        }
        GlasmioAlertDialog(
            visible = showNotes,
            onDismissRequest = { showNotes = false },
            title = "PocketChat $version",
            message = s(
                "从首页右上角搜索环境、书签、历史记录和速记，或按 Ctrl+K 快速查找。\n\n左右轻扫环境可收藏、配置网络或编辑。平板横屏时可在侧边栏切换页面。\n\n在设置顶部切换外观，或跟随系统。",
                "Search spaces, bookmarks, history and notes from the top-right search button or Ctrl+K.\n\nSwipe a space to favorite it or edit its network and settings. Landscape tablets also have a sidebar.\n\nChoose a theme in Settings or follow the system."
            ),
            buttons = listOf(GlasmioAlertButtonSpec(s("好", "OK"), { showNotes = false }))
        )
    }

    @Composable
    private fun Identity(s: WorkspaceStrings, version: String) {
        PocketThemeState.revision
        val colors = LocalGlassColors.current
        val about = { DesignSettingsUi.about(host) }
        GlasmioCard(Modifier.fillMaxWidth()) {
            Column {
                Row(
                    Modifier.fillMaxWidth().clickable(onClick = about).padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    WorkspaceVectorGlyph("brand", colors.accent, Modifier.size(44.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("元婴期院士", style = IosTypography.headline, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            s("Chromium 158 · 多环境隔离", "Chromium 158 · Isolated spaces"),
                            style = IosTypography.caption1, color = colors.secondaryContent,
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                    GlasmioListValuePill(version, onClick = about)
                    SfIcon("chevron.right", null, size = 12.dp, tint = colors.tertiaryContent)
                }
                GlasmioSegmentedControl(
                    items = listOf(
                        AppearanceColors.SYSTEM to s("自动", "Auto"),
                        AppearanceColors.LIGHT to s("浅色", "Light"),
                        AppearanceColors.DARK to s("曜石", "Dark"),
                        AppearanceColors.WARM to s("暖砂", "Warm")
                    ),
                    selected = AppAppearance.mode(),
                    onSelected = { AppAppearance.choose(host, it) },
                    modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp)
                )
            }
        }
    }

    @Composable
    private fun StartupPreferences(s: WorkspaceStrings) {
        val defaultSlot = remember(revision) { AppSettings.defaultSlot(host) }
        val language = remember(revision) { AppSettings.get(host, AppLanguage.SETTING, "zh-CN") }
        val adblock = remember(revision) { AppSettings.bool(host, BrowserPreferences.DEFAULT_AD_BLOCK, false) }
        val lock = remember(revision) { AppLockManager.settingsSummary(host) }
        val blockTitle = s("默认拦截广告与追踪", "Block ads and trackers by default")
        val colors = LocalGlassColors.current
        var languageMenuOpen by remember { mutableStateOf(false) }
        val languageLabel = when (language) {
            "zh-CN" -> "简体中文"
            "en-US" -> "English"
            else -> s("跟随系统", "System")
        }
        Column {
            GlasmioPreferenceGroupTitle(s("启动、显示与安全", "Startup, display and security"))
            GlasmioGroupedList {
                Entry(
                    "square.stack.3d.up", s("默认环境与启动入口", "Default space and startup"),
                    if (defaultSlot >= 0) Profiles.display(host, defaultSlot) else s("暂无可用环境", "No space available"),
                    first = true
                ) { DesignSettingsUi.defaultEntry(host, ::refresh) }
                GlasmioPreferenceEntry(
                    title = { Text(s("应用语言", "Language")) },
                    icon = { SettingIcon("globe") },
                    trailingContent = {
                        GlasmioMenu(
                            expanded = languageMenuOpen,
                            onExpandedChange = { languageMenuOpen = it },
                            itemCount = 3,
                            expandFromAnchor = Alignment.End,
                            menuWidth = 176.dp,
                            anchor = { open ->
                                Row(
                                    Modifier.clickable(onClick = open).padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Text(languageLabel, style = IosTypography.subheadline, color = colors.secondaryContent)
                                    SfIcon("chevron.up.chevron.down", null, size = 12.dp, tint = colors.tertiaryContent)
                                }
                            },
                        ) { backdrop, close ->
                            listOf("zh-CN" to "简体中文", "en-US" to "English", "system" to s("跟随系统", "System")).forEach { (code, label) ->
                                GlasmioMenuItem(label, {
                                    close()
                                    if (language != code) {
                                        AppSettings.put(host, AppLanguage.SETTING, code)
                                        PocketThemeState.changed()
                                        refresh()
                                    }
                                }, language == code, backdrop = backdrop)
                            }
                        }
                    },
                    onClick = { languageMenuOpen = true },
                )
                Entry("sun.max", s("网页配色与启动页", "Page colors and launch screen")) {
                    DesignSettingsUi.appearance(host)
                }
                Entry("lock.shield", s("应用锁与隐私防窥", "App lock and privacy"), lock) {
                    AppLockManager.showSettingsSheet(host, ::refresh)
                }
                PocketSwitchPreference(
                    title = { Text(blockTitle) },
                    icon = { SettingIcon("shield.lefthalf.filled") },
                    description = s("新会话生效 · 保留各环境单独设置", "Applies to new sessions · Per-space overrides kept"),
                    switchContentDescription = blockTitle,
                    checked = adblock,
                    onCheckedChange = {
                        AppSettings.put(host, BrowserPreferences.DEFAULT_AD_BLOCK, it.toString())
                        refresh()
                    }
                )
            }
        }
    }

    @Composable
    private fun ServicePreferences(s: WorkspaceStrings) {
        val identity = remember(revision) {
            if (host is AppSettingsActivity) host.workspaceIdentity() else BrowserSettingsUi.workspaceIdentity(host)
        }
        val browserDetail = remember(revision, s) {
            if (identity == null) s("暂时不可用", "Unavailable")
            else Profiles.display(host, identity.slot) + " · " + BrowserPreferences.homeLabel(Profiles.context(host, identity.slot))
        }
        val reminders = remember(revision) { AppSettings.backgroundCompletionNotice(host) }
        val reminderTitle = s("下载完成提醒", "Download notifications")
        val indexDetail = when {
            rebuilding -> s("正在重建索引…", "Rebuilding index…")
            status.isEmpty() -> s("正在读取索引…", "Checking index…")
            else -> status.substringAfter(" · ", s("暂不可用", "Unavailable")).let {
                s(it, it.replace("已索引 ", "").replace(" 条", " items indexed"))
            } + s(" · 轻点重建", " · Tap to rebuild")
        }
        Column {
            GlasmioPreferenceGroupTitle(s("环境、搜索与备份", "Spaces, search and backups"))
            GlasmioGroupedList {
                Entry("safari", s("浏览器与网页设置", "Browser and pages"), browserDetail, first = true) {
                    BrowserSettingsUi.openWorkspace(host, identity, ::refresh)
                }
                Entry("magnifyingglass", s("全局记忆索引", "Global memory index"), indexDetail, enabled = !rebuilding) {
                    rebuildIndex()
                }
                Entry(
                    "externaldrive.badge.icloud", s("环境备份与跨端迁移", "Backup and transfer"),
                    s("PCENV.v2 跨端互传 · Android 加密备份", "PCENV.v2 transfer · Encrypted Android backup")
                ) { host.startActivity(Intent(host, EnvironmentConfigBackupActivity::class.java)) }
                PocketSwitchPreference(
                    title = { Text(reminderTitle) },
                    icon = { SettingIcon("arrow.down.circle") },
                    switchContentDescription = reminderTitle,
                    checked = reminders,
                    onCheckedChange = { DesignSettingsUi.setCompletionReminders(host, it, ::refresh) }
                )
                Entry("bell.badge", s("通知与电池设置", "Notifications and battery")) {
                    FeatureDialogs.backgroundSettings(host)
                }
            }
        }
    }

    @Composable
    private fun SettingIcon(name: String) {
        SfIcon(name, null, size = 22.dp, tint = LocalGlassColors.current.accent)
    }

    @Composable
    private fun Entry(
        symbol: String, title: String, detail: String? = null, first: Boolean = false,
        enabled: Boolean = true, action: () -> Unit
    ) {
        GlasmioPreferenceEntry(
            title = { Text(title) },
            description = detail,
            icon = { SettingIcon(symbol) },
            trailingContent = {
                SfIcon("chevron.right", null, size = 12.dp, tint = LocalGlassColors.current.tertiaryContent)
            },
            showTopSeparator = !first,
            isEnabled = enabled,
            onClick = action
        )
    }
}
