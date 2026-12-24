package local.pocketchat

import android.content.Intent
import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.*
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference

/** Existing security sheets and environment actions keep their original owners. */
internal class SettingsComposeScreen(private val host: AppSettingsActivity) {
    private var revision by mutableIntStateOf(0)
    private var status by mutableStateOf("")
    private var rebuilding by mutableStateOf(false)

    fun view() = ComposeView(host).apply {
        setContent { PocketWorkspace(host, AppHub.SETTINGS) { Settings() } }
    }

    fun refresh() {
        val ticket = ++revision
        PocketMemoryStore.status(host) { text ->
            if (ticket == revision && !host.isDestroyed) status = text
        }
    }

    @Composable
    private fun Settings() {
        val s = workspaceStrings()
        val wide = wideWorkbench()
        val gap = Arrangement.spacedBy(12.dp)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(start = 18.dp, end = 18.dp, bottom = 28.dp),
            verticalArrangement = gap
        ) {
            WorkspaceHeading(s("设置", "Settings")) {
                WorkspacePill(s("搜索", "Search")) { ActionSearchUi.show(host) }
            }
            if (wide) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = gap) { Personal(s) }
                    Column(Modifier.weight(1f), verticalArrangement = gap) { Services(s) }
                }
            } else {
                Personal(s)
                Services(s)
            }
        }
    }

    @Composable
    private fun Personal(s: WorkspaceStrings) {
        val defaultSlot = remember(revision) { AppSettings.defaultSlot(host) }
        val language = remember(revision) { AppSettings.get(host, AppLanguage.SETTING, "zh-CN") }
        val adblock = remember(revision) { AppSettings.bool(host, BrowserPreferences.DEFAULT_AD_BLOCK, false) }
        PocketCard(Modifier.fillMaxWidth()) {
            ArrowPreference(
                startAction = { WorkspaceGlyph(MiuixIcons.Symbol.AppData) },
                title = "PocketChat  " + AppVersion.name(host),
                summary = s("Chromium 158 · 关于与使用帮助", "Chromium 158 · About and help"),
                onClick = { DesignSettingsUi.about(host) }
            )
            Swatches(s)
        }
        GroupHeading(s("应用语言", "App language"))
        PocketCard(Modifier.fillMaxWidth()) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                for ((tag, label) in listOf("zh-CN" to "简体中文", "en-US" to "English", "system" to s("跟随系统", "System"))) {
                    WorkspacePill(label, active = language == tag) {
                        if (tag != language) {
                            AppSettings.put(host, AppLanguage.SETTING, tag)
                            PocketThemeState.changed()
                            refresh()
                        }
                    }
                }
            }
        }
        GroupHeading(s("启动与隐私", "Startup and privacy"))
        PocketCard(Modifier.fillMaxWidth()) {
            ArrowPreference(
                startAction = { WorkspaceGlyph(MiuixIcons.Symbol.AddWindow) },
                title = s("默认环境与启动入口", "Startup environment"),
                summary = if (defaultSlot >= 0) Profiles.display(host, defaultSlot) else s("暂无可用环境", "No environment available"),
                onClick = { DesignSettingsUi.defaultEntry(host, ::refresh) }
            )
            ArrowPreference(
                startAction = { WorkspaceGlyph(MiuixIcons.Symbol.Theme) },
                title = s("网页配色与启动页", "Page colors and splash screen"),
                onClick = { DesignSettingsUi.appearance(host) }
            )
            ArrowPreference(
                startAction = { WorkspaceGlyph(MiuixIcons.Symbol.Lock) },
                title = s("应用锁与隐私防窥", "App lock and privacy"),
                summary = AppLockManager.settingsSummary(host),
                onClick = { AppLockManager.showSettingsSheet(host, ::refresh) }
            )
            SwitchPreference(
                startAction = { WorkspaceGlyph(MiuixIcons.Symbol.Blocklist) },
                title = s("默认拦截广告与追踪", "Block ads and trackers by default"),
                checked = adblock,
                summary = s("下次启动浏览器时生效，保留各环境的单独设置。", "Applies on next browser launch. Individual overrides are preserved."),
                onCheckedChange = {
                    AppSettings.put(host, BrowserPreferences.DEFAULT_AD_BLOCK, it.toString())
                    refresh()
                }
            )
        }
    }

    @Composable
    private fun Services(s: WorkspaceStrings) {
        val identity = remember(revision) { host.workspaceIdentity() }
        val browserDetail = remember(revision, s) {
            if (identity == null) s("暂时不可用", "Unavailable")
            else Profiles.display(host, identity.slot) + " · " + BrowserPreferences.homeLabel(Profiles.context(host, identity.slot))
        }
        val reminders = remember(revision) { AppSettings.backgroundCompletionNotice(host) }
        val update = remember(revision) { AppUpdateManager.settingsSummary(host) }
        PocketThemeState.revision
        PocketCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 6.dp)) {
                Text("Rust Core 2.0", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color(DesignUi.TEXT))
                Text(
                    status.ifEmpty { s("正在读取引擎状态…", "Loading engine status…") },
                    Modifier.padding(top = 6.dp), color = Color(DesignUi.MUTED), fontSize = 14.sp
                )
            }
            ArrowPreference(
                startAction = { WorkspaceGlyph(MiuixIcons.Symbol.Search) },
                title = if (rebuilding) s("正在重建索引…", "Rebuilding…") else s("重建搜索索引", "Rebuild search index"),
                enabled = !rebuilding,
                onClick = {
                    if (!rebuilding) {
                        rebuilding = true
                        PocketMemoryStore.rebuild(host) {
                            rebuilding = false
                            if (!host.isDestroyed && !host.isFinishing) refresh()
                        }
                    }
                }
            )
            ArrowPreference(
                startAction = { WorkspaceGlyph(MiuixIcons.Symbol.Report) },
                title = s("导出脱敏诊断报告", "Export redacted diagnostics"),
                onClick = { DiagnosticReport.show(host) }
            )
        }
        GroupHeading(s("环境与文件", "Environments and files"))
        PocketCard(Modifier.fillMaxWidth()) {
            ArrowPreference(
                startAction = { WorkspaceGlyph(MiuixIcons.Symbol.Settings) },
                title = s(BrowserSettingsUi.TITLE, "Browser and homepage"), summary = browserDetail,
                onClick = { BrowserSettingsUi.openWorkspace(host, identity, ::refresh) }
            )
            ArrowPreference(
                startAction = { WorkspaceGlyph(MiuixIcons.Symbol.Backup) },
                title = s("环境备份与迁移", "Backup and migration"),
                summary = s("PCENV.v2 跨端迁移与 Android 全量备份", "PCENV.v2 transfer and Android backup"),
                onClick = { host.startActivity(Intent(host, EnvironmentConfigBackupActivity::class.java)) }
            )
            ArrowPreference(
                startAction = { WorkspaceGlyph(MiuixIcons.Symbol.Download) },
                title = s("下载完成提醒", "Download notifications"),
                summary = if (reminders) s("已开启", "On") else s("已关闭", "Off"),
                onClick = { DesignSettingsUi.completionReminders(host, ::refresh) }
            )
            ArrowPreference(
                startAction = { WorkspaceGlyph(MiuixIcons.Symbol.BatteryPowerSavingMode) },
                title = s("通知与电池设置", "Notifications and battery"),
                onClick = { FeatureDialogs.backgroundSettings(host) }
            )
        }
        GroupHeading(s("帮助与更新", "Help and updates"))
        PocketCard(Modifier.fillMaxWidth()) {
            ArrowPreference(
                startAction = { WorkspaceGlyph(MiuixIcons.Symbol.SystemUpdate) },
                title = s("检查更新", "Check for updates"), summary = update, onClick = { AppUpdates.open(host) })
            ArrowPreference(
                startAction = { WorkspaceGlyph(MiuixIcons.Symbol.Tasks) },
                title = s("版本说明", "Release notes"), summary = "3.0.0",
                onClick = {
                    ReferenceUi.message(host, "PocketChat 3.0.0", s(
                        "新版工作台提供三套主题和横屏分栏。\n\n全局搜索可查找环境、书签、历史记录和速记。\n\nRust Core 2.0 支持本地索引、跨端加密迁移和线路诊断。",
                        "Three themes and a landscape workspace.\n\nSearch environments, bookmarks, history and notes.\n\nRust Core 2.0 powers local indexing, encrypted transfer and route diagnostics."
                    ))
                }
            )
            ArrowPreference(
                startAction = { WorkspaceGlyph(MiuixIcons.Symbol.Feedback1) },
                title = s("问题与建议", "Feedback"), onClick = { FeedbackUi.open(host) })
            ArrowPreference(
                startAction = { WorkspaceGlyph(MiuixIcons.Symbol.Help) },
                title = s("功能支持范围", "Supported features"), onClick = { DesignSettingsUi.capabilities(host) })
        }
    }

    @Composable
    private fun Swatches(s: WorkspaceStrings) {
        PocketThemeState.revision
        val selected = AppAppearance.mode()
        val night = LocalConfiguration.current.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        val english = listOf("System", "Light", "Obsidian", "Warm studio")
        Column(
            Modifier.fillMaxWidth().selectableGroup().padding(start = 14.dp, end = 14.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(1, 2, 3, 0).chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { i ->
                        val mode = AppAppearance.MODES[i]
                        val palette = AppearanceColors.palette(mode, night)
                        val active = selected == mode
                        val edge = if (active) Color(DesignUi.BLUE) else Color(DesignUi.LINE)
                        Row(
                            Modifier.weight(1f).clip(PocketSmall)
                                .background(Color(AppearanceColors.color(DesignUi.BG, palette)))
                                .border(if (active) 2.dp else 1.dp, edge, PocketSmall)
                                .selectable(active, role = Role.RadioButton) { AppAppearance.choose(host, mode) }
                                .heightIn(min = 56.dp).padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(Modifier.size(16.dp).background(Color(AppearanceColors.color(DesignUi.BLUE, palette)), PocketPill))
                            Text(s(AppAppearance.LABELS[i], english[i]), color = Color(AppearanceColors.color(DesignUi.TEXT, palette)), fontSize = 14.sp)
                        }
                    }
                }
            }
        }
    }
}
