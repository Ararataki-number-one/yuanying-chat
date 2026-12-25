package local.pocketchat

import android.os.Bundle
import android.text.format.DateFormat
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.glass.GlassEmphasis
import io.github.neoruaa.glasmio.scaffold.GlasmioProgressIndicator
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.preference.*
import io.github.neoruaa.glasmio.ui.*
import java.util.Date
import java.util.Locale

/** A view of provider state. Neither the composables nor the history browser initiate network I/O. */
internal class AppUpdateComposeScreen(private val host: AppUpdateActivity) {
    @Immutable
    private data class Status(
        val phase: String, val message: String, val issue: String, val verifying: Boolean,
        val channel: String, val checked: Long, val latest: String, val latestTag: String,
        val latestChecked: Long, val latestCode: Long, val notes: ReleaseNotes,
        val version: String, val code: Long, val bytes: Long, val uri: String, val stored: Long,
        val deleteRetry: Boolean, val canResume: Boolean, val canChange: Boolean, val slot: Int,
        val autoCheck: Boolean, val autoDownload: Boolean, val wifiOnly: Boolean,
    ) {
        val receiving = phase == "downloading" || phase == "waiting"
        val resume = phase == "paused" || (phase == "available" || phase == "error") && canResume
        val busy = verifying || receiving || phase in listOf("checking", "deleting", "verifying")
        val ready = phase == "ready" && !verifying
    }

    @Immutable
    private data class Progress(val received: Long, val total: Long, val reused: Long, val speed: Long, val eta: Long)
    @Immutable
    private data class Confirmation(
        val title: String, val message: String, val cancel: String, val confirm: String,
        val destructive: Boolean, val action: () -> Unit
    )

    private var state by mutableStateOf<Status?>(null)
    private var progress by mutableStateOf(Progress(0, 0, 0, 0, -1))
    private var confirmation by mutableStateOf<Confirmation?>(null)
    private var permission by mutableStateOf(false)
    private var historyStatus by mutableStateOf(Bundle())
    private var historyExpanded by mutableStateOf(host.historyExpanded)
    private var historyVisible by mutableIntStateOf(host.historyVisible)
    private val installed = AppVersion.name(host)
    private val installedCode = AppUpdateFiles.installed(host)

    fun view() = ComposeView(host).apply {
        setContent { PocketGlasmioTheme { Center() } }
    }

    fun requestPermission() { permission = true }

    fun bind(b: Bundle, issue: String, verifying: Boolean, origin: Int) {
        val route = b.getInt("routeSlot", -1)
        state = Status(
            b.getString("state", "idle"), b.getString("message", ""), issue, verifying,
            b.getString("channel", "stable"), b.getLong("checkedAt"),
            b.getString("latestVersion", ""), b.getString("latestTag", ""),
            b.getLong("latestCheckedAt"), b.getLong("latestCode"), AppUpdateManager.get(host).latestNotes,
            b.getString("version", ""), b.getLong("code"), b.getLong("bytes"),
            b.getString("packageUri", ""), b.getLong("packageStoredBytes"), b.getBoolean("packageDeleteRetry"),
            b.getBoolean("canResume"), b.getBoolean("canChangeChannel") && !verifying,
            if (b.getBoolean("downloadRequested") && AppUpdates.validSlot(route)) route else origin,
            b.getBoolean("autoCheck", true), b.getBoolean("autoDownload"), b.getBoolean("wifiOnly", true),
        )
        // A speed or progress sample must not rebuild the release notes, controls or history.
        progress = Progress(b.getLong("received").coerceAtLeast(0), b.getLong("total", b.getLong("bytes")),
            b.getLong("reusedBytes"), b.getLong("bytesPerSecond"), b.getLong("remainingSeconds", -1))
        historyExpanded = host.historyExpanded
        historyVisible = host.historyVisible
        if (historyExpanded) {
            val next = host.history.status()
            if (next.getLong("revision") != historyStatus.getLong("revision")) historyStatus = next
        }
    }

    private fun formatDateTime(dateFmt: java.text.DateFormat, timeFmt: java.text.DateFormat, time: Long): String {
        val value = Date(time)
        return dateFmt.format(value) + " " + timeFmt.format(value)
    }

    private fun mb(bytes: Long) = "%.1f".format(Locale.ROOT, bytes / 1048576.0)
    private fun channel(s: WorkspaceStrings, value: String) = s(AppUpdatePolicy.channelName(value), when (value) {
        "beta" -> "Beta"
        "candidate" -> "Candidate"
        else -> "Stable"
    })

    @Composable
    private fun Center() {
        val s = workspaceStrings()
        val current = state ?: return
        val history = historyStatus
        val expanded = historyExpanded
        val limit = historyVisible
        val dateFmt = remember(host) { DateFormat.getDateFormat(host) }
        val timeFmt = remember(host) { DateFormat.getTimeFormat(host) }
        val entries = remember(expanded, history, current.latest) {
            if (expanded) host.history.visible(100, current.latest) else emptyList()
        }
        val visibleEntries = remember(entries, limit) { entries.take(limit) }
        var openTag by rememberSaveable { mutableStateOf("") }
        val check = s("检查更新", "Check for updates")
        PocketGlasmioScaffold(
            host, AppHub.SETTINGS, s("应用更新", "App updates"), back = host::finish,
            actions = if (current.busy) emptyList() else listOf(headerIcon("arrow.clockwise", check) {
                host.action("check")
            }),
        ) { wide ->
            if (wide) item("overview", contentType = "overview") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Hero(current, s, dateFmt, timeFmt)
                        Transfer(current, s)
                    }
                    Column(Modifier.weight(1f)) { Preferences(current, s) }
                }
            } else {
                item("status", contentType = "status") { Hero(current, s, dateFmt, timeFmt) }
                item("transfer", contentType = "transfer") { Transfer(current, s) }
            }
            if (current.latest.isNotBlank()) item("notes", contentType = "notes") {
                Column {
                    GlasmioPreferenceGroupTitle(s("更新说明", "What’s new"))
                    Notes(current.notes, ReleaseHistoryPolicy.WEB + "/tag/" + current.latestTag, s)
                }
            }
            if (!wide) item("preferences", contentType = "preferences") { Preferences(current, s) }
            item("history", contentType = "historyToggle") {
                GlasmioGroupedList {
                    val fetched = history.getLong("fetchedAt")
                    GlasmioListRow(
                        title = if (expanded) s("收起历史版本", "Hide history") else s("历史版本", "Release history"),
                        subtitle = if (fetched > 0) s("上次获取 ", "Last fetched ") + formatDateTime(dateFmt, timeFmt, fetched) else null,
                        showTopSeparator = false, systemName = "clock", onClick = host::toggleHistory
                    )
                }
            }
            if (expanded) {
                val loading = history.getBoolean("loading")
                val error = history.getString("error", "")
                if (error.isNotBlank()) item("historyError", contentType = "historyError") {
                    Text(error, color = LocalGlassColors.current.destructive, style = IosTypography.footnote)
                }
                items(visibleEntries, key = { "history/" + it.tag }, contentType = { "historyEntry" }) { entry ->
                    val open = entry.tag == openTag
                    Column {
                        GlasmioGroupedList {
                            GlasmioListRow(
                                title = entry.version + if (installed == entry.version) s(" · 当前版本", " · Installed") else "",
                                detail = if (entry.published > 0) dateFmt.format(Date(entry.published)) else null,
                                showTopSeparator = false, onClick = { openTag = if (open) "" else entry.tag }
                            )
                        }
                        if (open) Notes(entry.notes, entry.url, s)
                    }
                }
                item("historyFooter", contentType = "historyFooter") {
                    if (loading) GlasmioProgressIndicator(size = 20.dp, color = LocalGlassColors.current.accent)
                    else Column {
                        if (entries.isEmpty()) PocketGroupedFooter(s("暂无历史版本", "No history available."))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            GlasmioButton(onClick = { host.loadHistory(true) }) { Text(s("刷新记录", "Refresh history")) }
                            if (limit < 100 && (entries.size > limit || !history.getBoolean("eof") && !history.getBoolean("capped"))) {
                                GlasmioButton(onClick = { host.loadHistory(false) }) { Text(s("加载更多", "Load more")) }
                            }
                        }
                        if (history.getBoolean("capped")) SelectionContainer { Text(ReleaseHistoryPolicy.WEB) }
                    }
                }
            }
        }
        Confirmations(s)
    }

    @Composable
    private fun Hero(
        status: Status, s: WorkspaceStrings,
        dateFmt: java.text.DateFormat, timeFmt: java.text.DateFormat,
    ) {
        val colors = LocalGlassColors.current
        val phase = if (status.verifying) "verifying" else status.phase
        val title = when (phase) {
            "ready" -> s("更新包已下载", "Ready to install")
            "paused" -> s("下载已暂停", "Download paused")
            "waiting" -> s("等待继续下载", "Waiting to resume")
            "available" -> s("发现新版本", "Update available")
            "checking" -> s("正在检查更新", "Checking for updates")
            "downloading" -> s("正在下载", "Downloading")
            "verifying" -> s("正在核验安装包", "Verifying update")
            "deleting" -> s("正在删除安装包", "Removing update")
            "error" -> s("更新失败", "Update failed")
            else -> if (status.latestCode in 1..installedCode) s("已是最新版本", "Up to date")
                else s("应用版本", "App version")
        }
        val target = status.version.ifBlank { status.latest }
        val checked = status.checked.takeIf { it > 0 } ?: status.latestChecked
        val badgeTone = when {
            phase == "error" || phase == "paused" || phase == "available" -> StatusTone.WARNING
            phase == "ready" || status.latestCode in 1..installedCode -> StatusTone.POSITIVE
            else -> StatusTone.NEUTRAL
        }
        val badgeLabel = when {
            phase == "ready" -> s("待安装", "Ready")
            phase == "available" -> s("有新版", "Update")
            phase == "error" -> s("失败", "Failed")
            phase == "paused" -> s("已暂停", "Paused")
            status.latestCode in 1..installedCode -> s("已是最新", "Up to date")
            else -> s("当前版本", "Current")
        }
        GlasmioCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    WorkspaceVectorGlyph("brand", colors.accent, Modifier.size(48.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(title, style = GlasmioTheme.textStyles.headline,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                        Text(channel(s, status.channel), style = GlasmioTheme.textStyles.footnote, color = colors.accent)
                    }
                    if (status.busy && !status.receiving) {
                        GlasmioProgressIndicator(color = colors.accent, size = 20.dp)
                    } else {
                        SemanticStatusPill(badgeLabel, badgeTone)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("$installed ($installedCode)", style = GlasmioTheme.textStyles.subheadline.copy(fontFeatureSettings = "tnum"))
                    if (target.isNotBlank()) {
                        Text("→", color = colors.tertiaryContent)
                        val label = s(host.getString(R.string.latest_available_version, target), "Latest available $target")
                        SemanticStatusPill(
                            target,
                            if (status.latestCode > installedCode) StatusTone.WARNING else StatusTone.POSITIVE,
                            onClick = {
                                PocketGlasmioDialogs.info(host, label, channel(s, status.channel) + " · " +
                                    (status.code.takeIf { it > 0 } ?: status.latestCode))
                            },
                        )
                    }
                }
                if (checked > 0) Text(s("上次检查 ", "Last checked ") + formatDateTime(dateFmt, timeFmt, checked),
                    style = IosTypography.footnote.copy(fontFeatureSettings = "tnum"), color = colors.secondaryContent)
                if (status.message.isNotBlank() && status.message != title) Text(status.message,
                    style = IosTypography.subheadline,
                    color = if (phase == "error" || status.deleteRetry) colors.destructive else colors.secondaryContent)
                if (status.issue.isNotBlank()) Text(status.issue, color = colors.destructive, style = IosTypography.subheadline)
            }
        }
    }

    @Composable
    private fun Transfer(status: Status, s: WorkspaceStrings) {
        val active = status.receiving || status.resume
        val primary = when {
            status.receiving -> s("暂停下载", "Pause download")
            status.resume -> s("继续下载", "Resume download")
            status.ready -> s("安装更新", "Install update")
            status.busy -> null
            status.phase == "available" -> s("立即更新", "Update now") +
                if (status.bytes > 0) " · " + mb(status.bytes) + " MB" else ""
            else -> s("检查更新", "Check for updates")
        }
        val primaryAction: () -> Unit = {
            when {
                status.receiving -> host.action("pause")
                status.resume -> host.action("resume")
                status.ready -> host.verifyForInstall(status.uri)
                status.phase == "available" -> host.action("download")
                else -> host.action("check")
            }
        }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (active) GlasmioCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    ProgressReadout(status, s)
                    if (primary != null) GlasmioButton(
                        onClick = primaryAction,
                        emphasis = GlassEmphasis.Prominent, size = GlasmioButtonSize.Large,
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(primary) }
                    GlasmioButton(onClick = {
                        confirmation = Confirmation(
                            s("取消下载？", "Cancel download?"),
                            s("这会删除本次下载的临时文件。若想稍后继续，请选择暂停。", "This removes the partial download. Pause instead to keep it."),
                            s("保留下载", "Keep download"), s("取消下载", "Cancel download"), true
                        ) { host.action("cancel") }
                    }, destructive = true, modifier = Modifier.fillMaxWidth()) { Text(s("取消下载", "Cancel download")) }
                }
            } else if (primary != null) {
                GlasmioButton(
                    onClick = primaryAction,
                    emphasis = GlassEmphasis.Prominent, size = GlasmioButtonSize.Large,
                    modifier = Modifier.fillMaxWidth()
                ) { Text(primary) }
            }
            RoutePreference(status, s)
        }
    }

    @Composable
    private fun ProgressReadout(status: Status, s: WorkspaceStrings) {
        val p = progress
        val colors = LocalGlassColors.current
        val digits = IosTypography.footnote.copy(fontFeatureSettings = "tnum")
        if (p.total > 0) {
            val fraction = (p.received.toDouble() / p.total).coerceIn(0.0, 1.0)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(mb(p.received) + " / " + mb(p.total) + " MB", Modifier.weight(1f), style = digits)
                Text((100 * fraction).toInt().toString() + "%", style = digits, fontWeight = FontWeight.Bold)
            }
            GlasmioProgressView(fraction.toFloat(), Modifier.fillMaxWidth(), progressTintColor = colors.accent)
            val reuse = (p.reused * 100.0 / p.total).coerceIn(0.0, 100.0)
            Text(s("ZIP 增量复用 ", "ZIP reuse ") + "%.1f%%".format(Locale.ROOT, reuse) + " · " + mb(p.reused) + " MB",
                style = digits, color = colors.secondaryContent)
        } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (status.receiving) GlasmioProgressIndicator(color = colors.accent, size = 16.dp)
            Text(mb(p.received) + " MB", style = digits)
        }
        if (status.phase == "downloading") {
            val speed = if (p.speed >= 1048576) mb(p.speed) + " MB/s" else "%.0f KB/s".format(Locale.ROOT, p.speed / 1024.0)
            val eta = when {
                p.eta < 0 -> ""
                p.eta < 60 -> s(" · 约剩 ${p.eta} 秒", " · ${p.eta}s left")
                else -> s(" · 约剩 ${(p.eta + 59) / 60} 分钟", " · ${(p.eta + 59) / 60} min left")
            }
            Text(speed + eta, style = digits, color = colors.secondaryContent)
        }
    }

    @Composable
    private fun RoutePreference(status: Status, s: WorkspaceStrings) {
        val slots = remember(status.slot, status.canChange) {
            val rows = ProfileCatalog.get(host).list()
            buildMap {
                for (i in 0 until rows.length()) {
                    val row = rows.optJSONObject(i) ?: continue
                    if (AppSettings.selectable(row)) put(row.optInt("slot"), row.optString("name"))
                }
            }
        }
        Column {
            GlasmioGroupedList {
                PocketMenuPickerRow(
                    title = s("更新线路", "Update route"),
                    icon = { SfIcon("network", null, size = 22.dp, tint = LocalGlassColors.current.accent) },
                    selectedValue = status.slot,
                    values = slots.keys.toList(),
                    valueText = { slots[it] ?: s("暂无环境", "No space") },
                    isEnabled = status.canChange && slots.isNotEmpty(),
                    onValueSelected = host::chooseRoute,
                    showTopSeparator = false,
                    menuWidth = 196.dp,
                )
            }
            PocketGroupedFooter(
                if (status.receiving || status.resume) s("续传使用原环境的线路。取消下载后可更换。", "Resuming keeps the original route. Cancel the download to change it.")
                else s("更新使用所选环境的内置线路或手机网络。", "Updates use this space’s built-in route or the phone’s connection.")
            )
        }
    }

    @Composable
    private fun Preferences(status: Status, s: WorkspaceStrings) {
        val cached = status.ready || status.deleteRetry
        val bytes = status.stored.takeIf { it > 0 } ?: if (status.ready) status.bytes else 0L
        Column {
            GlasmioPreferenceGroupTitle(s("更新偏好", "Update preferences"))
            GlasmioGroupedList {
                PocketMenuPickerRow(
                    title = s("更新通道", "Release channel"),
                    selectedValue = status.channel,
                    values = listOf("stable", "beta", "candidate"),
                    valueText = { channel(s, it) },
                    isEnabled = status.canChange,
                    onValueSelected = { value ->
                        if (value != status.channel) {
                            if (bytes > 0 || value != "stable") {
                                val warning = if (bytes > 0) s("切换通道会清理已缓存的安装包。", "Changing channels removes the cached package.") else ""
                                val prerelease = if (value != "stable") s("此通道包含非稳定版本。", "This channel contains pre-release builds.") else ""
                                confirmation = Confirmation(
                                    s("切换至", "Switch to ") + channel(s, value) + "?",
                                    listOf(warning, prerelease).filter(String::isNotEmpty).joinToString(" "),
                                    s("取消", "Cancel"), s("切换通道", "Switch channel"), bytes > 0
                                ) { host.setChannel(value) }
                            } else host.setChannel(value)
                        }
                    },
                    showTopSeparator = false,
                    menuWidth = 176.dp,
                )
                Preference("autoCheck", s("自动检查更新", "Check automatically"), status.autoCheck)
                Preference("autoDownload", s("Wi-Fi 下自动下载新版", "Auto-download on Wi-Fi"), status.autoDownload)
                Preference("wifiOnly", s("手动下载也仅使用 Wi-Fi", "Use Wi-Fi for manual downloads"), status.wifiOnly)
                GlasmioListRow(
                    title = if (status.deleteRetry) s("重试删除安装包", "Retry removal") else s("缓存安装包", "Cached APK"),
                    detail = if (bytes > 0) mb(bytes) + " MB" else if (status.resume || status.receiving) s("部分下载", "Partial") else s("无", "None"),
                    subtitle = if (cached) status.version + " (" + status.code + ")" else null,
                    showDisclosure = cached, enabled = cached,
                    onClick = {
                        confirmation = Confirmation(
                            s("删除安装包？", "Remove update?"),
                            s("移除已下载的更新安装包。当前安装版本、环境与更新偏好都会保留。", "The downloaded APK will be removed. Your installed version, spaces and preferences stay intact."),
                            s("保留安装包", "Keep package"), s("删除安装包", "Remove package"), true
                        ) { host.deletePackage(status.code, status.uri) }
                    }
                )
            }
            PocketGroupedFooter(
                if (status.canChange) s("每天自动检查一次。安装更新前仍需确认。", "Automatic checks run daily. Installation still requires confirmation.")
                else s("请先完成或取消当前操作，再切换更新通道。", "Finish or cancel the current operation before switching channels.")
            )
        }
    }

    @Composable
    private fun Preference(key: String, label: String, value: Boolean) {
        PocketSwitchPreference(
            title = { Text(label) }, switchContentDescription = label, checked = value,
            onCheckedChange = { host.setPreference(key, it) }
        )
    }

    @Composable
    private fun Notes(notes: ReleaseNotes, url: String, s: WorkspaceStrings) {
        var technical by rememberSaveable(url) { mutableStateOf(false) }
        GlasmioCard(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (notes.user.isEmpty()) Text(s("此版本未提供简要更新说明。", "No short release notes are available."),
                    style = IosTypography.footnote, color = LocalGlassColors.current.secondaryContent)
                else Blocks(notes.user)
                if (notes.technical.isNotEmpty()) {
                    GlasmioButton(onClick = { technical = !technical }, size = GlasmioButtonSize.Small) {
                        Text(if (technical) s("收起技术详情", "Hide technical details") else s("展开技术详情", "Show technical details"))
                    }
                    if (technical) Blocks(notes.technical)
                }
                SelectionContainer {
                    Text(url, color = LocalGlassColors.current.secondaryContent, style = IosTypography.caption1)
                }
            }
        }
    }

    @Composable
    private fun Blocks(blocks: List<ReleaseNotes.Block>) {
        SelectionContainer {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (block in blocks) {
                    val text = if (block.kind == ReleaseNotes.BULLET) "• " + block.text else block.text
                    Text(text, style = when (block.kind) {
                        ReleaseNotes.HEADING -> IosTypography.headline
                        ReleaseNotes.CODE -> IosTypography.footnote.copy(fontFamily = FontFamily.Monospace)
                        else -> IosTypography.subheadline.copy(fontFeatureSettings = "tnum")
                    })
                }
            }
        }
    }

    @Composable
    private fun Confirmations(s: WorkspaceStrings) {
        val dialog = confirmation
        fun dismiss() { confirmation = null }
        GlasmioAlertDialog(
            visible = dialog != null, onDismissRequest = ::dismiss, title = dialog?.title.orEmpty(),
            message = dialog?.message.orEmpty(),
            buttons = listOf(
                GlasmioAlertButtonSpec(dialog?.cancel.orEmpty(), ::dismiss, GlasmioAlertButtonRole.Cancel),
                if (dialog?.destructive == true) GlasmioAlertButtonSpec(dialog.confirm, {
                    dismiss()
                    dialog.action()
                }, GlasmioAlertButtonRole.Destructive)
                else GlasmioAlertButtonSpec(dialog?.confirm.orEmpty(), { dismiss(); dialog?.action?.invoke() })
            )
        )
        GlasmioAlertDialog(
            visible = permission, onDismissRequest = { permission = false },
            title = s("允许安装应用更新", "Allow app updates"),
            message = s("在系统设置中开启“允许来自此来源的应用”。返回后会再次核验安装包并打开系统安装界面。",
                "Enable “Allow from this source” in Settings. When you return, the app will verify the APK again before opening the installer."),
            buttons = listOf(
                GlasmioAlertButtonSpec(s("稍后", "Later"), { permission = false }, GlasmioAlertButtonRole.Cancel),
                GlasmioAlertButtonSpec(s("前往设置", "Open Settings"), { permission = false; host.openInstallSettings() })
            )
        )
    }
}
