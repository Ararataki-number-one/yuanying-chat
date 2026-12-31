package local.pocketchat

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontWeight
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
    val startupLanding: String = AppSettings.LANDING_DEFAULT_BROWSER,
    val language: String = "zh-CN",
    val adblock: Boolean = false,
    val lockSummary: String = "",
    val browserDetail: String = "",
    val reminders: Boolean = false,
    val updateSummary: String = "",
    val memoryStatus: String = "",
    val deviceLinkSummary: String = "",
    val rollCallSummary: String = "",
    val detailedCards: Boolean = false,
)

/** Both the standalone activity and an environment owner display the same settings workspace. */
@Stable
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

    fun view() = ComposeView(host).apply {
        setContent { PocketGlasmioTheme { Page(rememberLazyListState()) } }
    }

    fun refresh() {
        val ticket = refreshTicket.incrementAndGet()
        worker.execute {
            val version = cachedVersion ?: AppVersion.name(host).also { cachedVersion = it }
            val all = AppSettings.all(host)
            val detailed = AppSettings.homeCardMode(all) == AppSettings.HOME_MODE_DETAILED
            val defaultSlot = AppSettings.defaultSlot(host)
            val defaultSpaceName = if (defaultSlot >= 0) Profiles.display(host, defaultSlot) else ""
            val startupLanding = AppSettings.startupLanding(all)
            val language = AppSettings.str(all, AppLanguage.SETTING, "zh-CN")
            val adblock = AppSettings.bool(all, BrowserPreferences.DEFAULT_AD_BLOCK, false)
            val reminders = AppSettings.bool(all, "backgroundCompletionNotice", false)
            val lockSummary = AppLockManager.settingsSummary(host)
            val identity = if (host is AppSettingsActivity) host.workspaceIdentity()
                else BrowserSettingsUi.workspaceIdentity(host)
            val browserDetail = if (identity == null) ""
                else Profiles.display(host, identity.slot) + " · " +
                    BrowserPreferences.homeLabel(Profiles.context(host, identity.slot))
            val updateSummary = AppUpdateManager.settingsSummary(host)
            val linkPeers = LumaLinkStore.listTrustedPeers(host)
            val linkSummary = if (linkPeers.isEmpty()) "" else linkPeers.first().name + " · " + SyncedEnvironmentCatalog.get(host).count() + " 环境"
            val rollCallSummary = RollCallManager.settingsSummary(host)
            host.runOnUiThread {
                if (ticket != refreshTicket.get() || host.isDestroyed) return@runOnUiThread
                identityRef = identity
                val next = SettingsUiSnapshot(
                    version = version,
                    defaultSlot = defaultSlot,
                    defaultSpaceName = defaultSpaceName,
                    startupLanding = startupLanding,
                    language = language,
                    adblock = adblock,
                    lockSummary = lockSummary,
                    browserDetail = browserDetail,
                    reminders = reminders,
                    updateSummary = updateSummary,
                    memoryStatus = snapshot.memoryStatus,
                    deviceLinkSummary = linkSummary,
                    rollCallSummary = rollCallSummary,
                    detailedCards = detailed,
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

    @Composable
    fun Page(list: LazyListState, render: @Composable (PocketPage) -> Unit = { PocketGlasmioScaffold(it) }) {
        LaunchedEffect(Unit) {
            if (!loaded) refresh()
        }
        val s = workspaceStrings()
        val ui = snapshot
        val version = ui.version
        val hub = (host as? MainActivity)?.hub
        val spec = PocketPage(host, AppHub.SETTINGS, s("设置", "Settings"), listState = list, select = hub?.let { it::select }) {
            item("identity", contentType = "identity") { Identity(s, version) }
            item("general", contentType = "group") { GeneralPreferences(s, ui) }
            item("privacy", contentType = "group") { PrivacyPreferences(s, ui) }
            item("data", contentType = "group") { DataAndUpdatePreferences(s, ui, version) }
        }
        render(spec)
    }

    @Composable
    private fun Identity(s: WorkspaceStrings, version: String) {
        PocketThemeState.revision
        val colors = LocalGlassColors.current
        val about = remember(host) { { DesignSettingsUi.about(host) } }
        GlasmioCard(Modifier.fillMaxWidth().pocketReduceBorder(PocketCardShape)) {
            Column {
                Row(
                    Modifier.fillMaxWidth().clickable(onClick = about).padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    WorkspaceVectorGlyph("brand", colors.accent, Modifier.size(40.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            s("元婴期院士", "PocketChat"),
                            style = PocketType.rowTitle.copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            s("Chromium 158 · 多环境隔离", "Chromium 158 · Isolated spaces"),
                            style = PocketType.rowSubtitle,
                            color = colors.secondaryContent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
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
                    modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
                )
            }
        }
    }

    @Composable
    private fun GeneralPreferences(s: WorkspaceStrings, ui: SettingsUiSnapshot) {
        PocketThemeState.revision
        val landingLabel = when (ui.startupLanding) {
            AppSettings.LANDING_LIST -> s("打开环境列表", "Spaces list")
            AppSettings.LANDING_LAST_BROWSER -> s("恢复上次环境", "Last space")
            else -> s("直进默认环境", "Default space")
        }
        val startupDetail = when {
            ui.defaultSlot < 0 -> landingLabel
            ui.startupLanding == AppSettings.LANDING_DEFAULT_BROWSER ->
                if (!s.english && ui.defaultSpaceName == "默认环境") "直进默认环境"
                else s("直进 · ", "Direct · ") + ui.defaultSpaceName
            else -> "$landingLabel · ${ui.defaultSpaceName}"
        }
        val cardModeLabel = if (ui.detailedCards) {
            s("详细卡片", "Detailed cards")
        } else {
            s("简洁卡片", "Compact cards")
        }
        val displayDetail = (if (AppAppearance.reduceTransparency()) s("降低透明度", "Opaque")
            else s("液态玻璃 · ", "Liquid Glass · ") + glassLevel(s)) + " · " + cardModeLabel
        val browserDetail = ui.browserDetail.ifEmpty { s("暂时不可用", "Unavailable") }

        Column {
            PocketSectionTitle(s("常用设置", "General"))
            GlasmioGroupedList(Modifier.pocketReduceBorder(PocketGroupedShape)) {
                Entry("square.stack.3d.up", s("启动与默认环境", "Startup and default space"), startupDetail, first = true) {
                    DesignSettingsUi.defaultEntry(host, ::refresh)
                }
                Entry("sun.max", s("外观与显示", "Appearance & display"), displayDetail) {
                    DesignSettingsUi.appearance(host)
                }
                Entry("safari", s("浏览器与网页", "Browser and pages"), browserDetail) {
                    BrowserSettingsUi.openWorkspace(host, identityRef, ::refresh)
                }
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
            }
        }
    }

    @Composable
    private fun PrivacyPreferences(s: WorkspaceStrings, ui: SettingsUiSnapshot) {
        PocketThemeState.revision
        val blockTitle = s("默认拦截广告与追踪", "Block ads and trackers")
        val lockDetail = if (!s.english) ui.lockSummary else when {
            ui.lockSummary.startsWith("应用锁已开启") && ui.lockSummary.contains("防截屏") -> "App lock on · Screen privacy on"
            ui.lockSummary.startsWith("应用锁已开启") -> "App lock on"
            ui.lockSummary.contains("已开启防截屏") -> "Screen privacy & blur on"
            else -> "Off · Biometrics & screen privacy"
        }
        Column {
            PocketSectionTitle(s("隐私与安全", "Privacy and security"))
            GlasmioGroupedList(Modifier.pocketReduceBorder(PocketGroupedShape)) {
                Entry("lock.shield", s("应用锁与隐私防窥", "App lock and privacy"), lockDetail, first = true) {
                    AppLockManager.showSettingsSheet(host, ::refresh)
                }
                PocketSwitchPreference(
                    title = { Text(blockTitle, style = PocketType.rowTitle) },
                    icon = { SettingIcon("shield.lefthalf.filled") },
                    description = s("新会话生效 · 保留各环境单独设置", "New sessions · Per-space overrides kept"),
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
    private fun DataAndUpdatePreferences(s: WorkspaceStrings, ui: SettingsUiSnapshot, version: String) {
        val updateDetail = if (!s.english) ui.updateSummary else when {
            ui.updateSummary.startsWith("当前版本 ") -> "Installed " + ui.updateSummary.removePrefix("当前版本 ")
            ui.updateSummary.startsWith("发现新版本 ") -> "Update available " + ui.updateSummary.removePrefix("发现新版本 ")
            ui.updateSummary.contains("待安装") -> "Ready to install"
            ui.updateSummary.contains("正在下载") -> "Downloading update…"
            ui.updateSummary.contains("已暂停") -> "Download paused"
            ui.updateSummary.contains("已是最新") -> "Up to date"
            else -> ui.updateSummary.ifBlank { "Installed $version" }
        }
        Column {
            PocketSectionTitle(s("数据与更新", "Data and updates"))
            GlasmioGroupedList(Modifier.pocketReduceBorder(PocketGroupedShape)) {
                Entry(
                    "desktopcomputer", s("设备互联", "Device Link"),
                    ui.deviceLinkSummary.ifBlank {
                        s("连接电脑 LumaBrowse · 跨端隧道与 2FA", "Pair with LumaBrowse PC · Tunnel & 2FA")
                    },
                    first = true,
                ) { DeviceLinkComposeSheets.showDeviceLinkSheet(host) }
                Entry(
                    "checklist", s("晚点名自动签到", "Evening Roll-Call"),
                    ui.rollCallSummary.ifBlank {
                        s("校内外随时随地 · 支持短信验证与地图选点", "On/off-campus check-in · SMS 2FA & map picker")
                    },
                ) { RollCallComposeSheet.show(host) }
                Entry(
                    "externaldrive.badge.icloud", s("环境备份与跨端迁移", "Backup and transfer"),
                    s("跨端 age 加密包 · PCENV 互传与本地备份", "Cross-device age bundle · PCENV & local backup"),
                ) { host.startActivity(Intent(host, EnvironmentConfigBackupActivity::class.java)) }
                Entry("arrow.trianglehead.2.clockwise.rotate.90", s("检查更新", "Check for updates"), updateDetail) {
                    AppUpdates.open(host)
                }
                Entry(
                    "ellipsis.circle",
                    s("高级与关于", "Advanced and about"),
                    s("记忆索引、通知、诊断与版本信息", "Memory index, alerts, diagnostics & about"),
                ) {
                    SettingsComposeSheets.advancedAndAbout(host, version, ui.reminders, ui.memoryStatus, ::refresh)
                }
            }
        }
    }

    @Composable
    private fun SettingIcon(name: String) {
        SfIcon(name, null, size = 21.dp, tint = LocalGlassColors.current.accent)
    }

    @Composable
    private fun Entry(
        symbol: String, title: String, detail: String? = null, first: Boolean = false,
        enabled: Boolean = true, action: () -> Unit
    ) {
        GlasmioPreferenceEntry(
            title = { Text(title, style = PocketType.rowTitle) },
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
