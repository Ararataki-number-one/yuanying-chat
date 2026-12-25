package local.pocketchat

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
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
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

@Immutable
private data class SettingsUiSnapshot(
    val version: String = "",
    val defaultSlot: Int = -1,
    val defaultSpaceName: String = "",
    val language: String = "zh-CN",
    val adblock: Boolean = false,
    val lockSummary: String = "",
    val browserDetail: String = "",
    val reminders: Boolean = false,
    val updateSummary: String = "",
    val memoryStatus: String = "",
)

/** Both the standalone activity and an environment owner display the same settings workspace. */
internal class SettingsComposeScreen(private val host: ThemedActivity) {
    private companion object {
        val worker = Executors.newSingleThreadExecutor { task ->
            Thread(task, "settings-ui-read").apply { isDaemon = true }
        }
        @Volatile var cachedVersion: String? = null
    }

    private val refreshTicket = AtomicInteger(0)
    private var snapshot by mutableStateOf(SettingsUiSnapshot(version = cachedVersion.orEmpty()))
    private var identityRef: EnvironmentSpec.Identity? = null
    private var loaded = false
    private var rebuilding by mutableStateOf(false)

    fun view() = ComposeView(host).apply {
        setContent { PocketGlasmioTheme { PocketGlasmioScaffold(page(rememberLazyListState())) } }
    }

    fun refresh() {
        val ticket = refreshTicket.incrementAndGet()
        worker.execute {
            val version = cachedVersion ?: AppVersion.name(host).also { cachedVersion = it }
            val defaultSlot = AppSettings.defaultSlot(host)
            val defaultSpaceName = if (defaultSlot >= 0) Profiles.display(host, defaultSlot) else ""
            val language = AppSettings.get(host, AppLanguage.SETTING, "zh-CN")
            val adblock = AppSettings.bool(host, BrowserPreferences.DEFAULT_AD_BLOCK, false)
            val lockSummary = AppLockManager.settingsSummary(host)
            val identity = if (host is AppSettingsActivity) host.workspaceIdentity()
                else BrowserSettingsUi.workspaceIdentity(host)
            val browserDetail = if (identity == null) ""
                else Profiles.display(host, identity.slot) + " · " +
                    BrowserPreferences.homeLabel(Profiles.context(host, identity.slot))
            val reminders = AppSettings.backgroundCompletionNotice(host)
            val updateSummary = AppUpdateManager.settingsSummary(host)
            host.runOnUiThread {
                if (ticket != refreshTicket.get() || host.isDestroyed) return@runOnUiThread
                identityRef = identity
                val next = SettingsUiSnapshot(
                    version = version,
                    defaultSlot = defaultSlot,
                    defaultSpaceName = defaultSpaceName,
                    language = language,
                    adblock = adblock,
                    lockSummary = lockSummary,
                    browserDetail = browserDetail,
                    reminders = reminders,
                    updateSummary = updateSummary,
                    memoryStatus = snapshot.memoryStatus,
                )
                if (!loaded || next != snapshot) {
                    loaded = true
                    snapshot = next
                }
            }
        }
        PocketMemoryStore.status(host) { text ->
            // The first line is the low-level engine diagnostic, available via the report.
            if (ticket == refreshTicket.get() && !host.isDestroyed) {
                val parsed = text.substringAfterLast('\n')
                if (parsed != snapshot.memoryStatus) {
                    snapshot = snapshot.copy(memoryStatus = parsed)
                }
            }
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
    fun page(list: LazyListState): PocketPage {
        LaunchedEffect(Unit) {
            if (!loaded) refresh()
        }
        val s = workspaceStrings()
        val ui = snapshot
        val version = ui.version
        var showNotes by remember { mutableStateOf(false) }
        val hub = (host as? MainActivity)?.hub
        val spec = PocketPage(host, AppHub.SETTINGS, s("设置", "Settings"), listState = list, select = hub?.let { it::select }) {
            item("identity", contentType = "identity") { Identity(s, version) }
            item("startup", contentType = "group") { StartupPreferences(s, ui) }
            item("services", contentType = "group") { ServicePreferences(s, ui) }
            item("help", contentType = "group") {
                Column {
                    GlasmioPreferenceGroupTitle(s("帮助与更新", "Help and updates"))
                    GlasmioGroupedList {
                        val updateDetail = if (!s.english) ui.updateSummary else when {
                            ui.updateSummary.startsWith("当前版本 ") -> "Installed " + ui.updateSummary.removePrefix("当前版本 ")
                            ui.updateSummary.startsWith("发现新版本 ") -> "Update available " + ui.updateSummary.removePrefix("发现新版本 ")
                            ui.updateSummary.contains("待安装") -> "Ready to install"
                            ui.updateSummary.contains("正在下载") -> "Downloading update…"
                            ui.updateSummary.contains("已暂停") -> "Download paused"
                            ui.updateSummary.contains("已是最新") -> "Up to date"
                            else -> ui.updateSummary.ifBlank { "Installed $version" }
                        }
                        Entry("arrow.trianglehead.2.clockwise.rotate.90", s("检查更新", "Check for updates"), updateDetail, first = true) {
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
        return spec
    }

    @Composable
    private fun Identity(s: WorkspaceStrings, version: String) {
        PocketThemeState.revision
        val colors = LocalGlassColors.current
        val about = remember(host) { { DesignSettingsUi.about(host) } }
        GlasmioCard(Modifier.fillMaxWidth()) {
            Column {
                Row(
                    Modifier.fillMaxWidth().clickable(onClick = about).padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    WorkspaceVectorGlyph("brand", colors.accent, Modifier.size(44.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(s("元婴期院士", "PocketChat"), style = IosTypography.headline, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            s("Chromium 158 · 多环境隔离", "Chromium 158 · Isolated spaces"),
                            style = IosTypography.caption1, color = colors.secondaryContent,
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (version.isNotEmpty()) SemanticStatusPill(version, StatusTone.NEUTRAL, onClick = about)
                    SfIcon("chevron.right", null, size = 12.dp, tint = colors.tertiaryContent)
                }
                PocketSegmentedControl(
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
    private fun StartupPreferences(s: WorkspaceStrings, ui: SettingsUiSnapshot) {
        PocketThemeState.revision
        val blockTitle = s("默认拦截广告与追踪", "Block ads and trackers by default")
        Column {
            GlasmioPreferenceGroupTitle(s("启动、显示与安全", "Startup, display and security"))
            GlasmioGroupedList {
                Entry(
                    "square.stack.3d.up", s("默认环境与启动入口", "Default space and startup"),
                    if (ui.defaultSlot >= 0) ui.defaultSpaceName else s("暂无可用环境", "No space available"),
                    first = true
                ) { DesignSettingsUi.defaultEntry(host, ::refresh) }
                PocketMenuPickerRow(
                    title = s("应用语言", "Language"),
                    icon = { SettingIcon("globe") },
                    selectedValue = ui.language,
                    values = listOf("zh-CN", "en-US", "system"),
                    valueText = { when (it) {
                        "zh-CN" -> "简体中文"
                        "en-US" -> "English"
                        else -> s("跟随系统", "System")
                    } },
                    menuWidth = 176.dp,
                    onValueSelected = { code ->
                        if (ui.language != code) {
                            snapshot = snapshot.copy(language = code)
                            AppLanguage.set(host, code)
                            refresh()
                        }
                    },
                )
                Entry("sun.max", s("外观与液态玻璃", "Appearance & Liquid Glass"),
                    if (AppAppearance.reduceTransparency()) s("降低透明度 · 实色高对比", "Reduce transparency · Opaque")
                    else s("液态玻璃 · ", "Liquid Glass · ") + glassLevel(s)) {
                    DesignSettingsUi.appearance(host)
                }
                val lockDetail = if (!s.english) ui.lockSummary else when {
                    ui.lockSummary.startsWith("应用锁已开启") && ui.lockSummary.contains("防截屏") -> "App lock on · Screen privacy on"
                    ui.lockSummary.startsWith("应用锁已开启") -> "App lock on"
                    ui.lockSummary.contains("已开启防截屏") -> "Screen privacy & blur on"
                    else -> "Off · Biometrics & screen privacy"
                }
                Entry("lock.shield", s("应用锁与隐私防窥", "App lock and privacy"), lockDetail) {
                    AppLockManager.showSettingsSheet(host, ::refresh)
                }
                PocketSwitchPreference(
                    title = { Text(blockTitle) },
                    icon = { SettingIcon("shield.lefthalf.filled") },
                    description = s("新会话生效 · 保留各环境单独设置", "Applies to new sessions · Per-space overrides kept"),
                    switchContentDescription = blockTitle,
                    checked = ui.adblock,
                    onCheckedChange = { enabled ->
                        snapshot = snapshot.copy(adblock = enabled)
                        AppSettings.put(host, BrowserPreferences.DEFAULT_AD_BLOCK, enabled.toString())
                        refresh()
                    }
                )
            }
        }
    }

    @Composable
    private fun ServicePreferences(s: WorkspaceStrings, ui: SettingsUiSnapshot) {
        val browserDetail = ui.browserDetail.ifEmpty { s("暂时不可用", "Unavailable") }
        val reminderTitle = s("下载完成提醒", "Download notifications")
        val indexDetail = when {
            rebuilding -> s("正在重建索引…", "Rebuilding index…")
            ui.memoryStatus.isEmpty() -> s("正在读取索引…", "Checking index…")
            else -> ui.memoryStatus.substringAfter(" · ", s("暂不可用", "Unavailable")).let {
                s(it, it.replace("已索引 ", "").replace(" 条", " items indexed"))
            } + s(" · 轻点重建", " · Tap to rebuild")
        }
        Column {
            GlasmioPreferenceGroupTitle(s("环境、搜索与备份", "Spaces, search and backups"))
            GlasmioGroupedList {
                Entry("safari", s("浏览器与网页设置", "Browser and pages"), browserDetail, first = true) {
                    BrowserSettingsUi.openWorkspace(host, identityRef, ::refresh)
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
                    checked = ui.reminders,
                    onCheckedChange = { enabled ->
                        snapshot = snapshot.copy(reminders = enabled)
                        DesignSettingsUi.setCompletionReminders(host, enabled, ::refresh)
                    }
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
