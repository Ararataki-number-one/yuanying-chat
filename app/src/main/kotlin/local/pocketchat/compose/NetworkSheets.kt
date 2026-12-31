package local.pocketchat

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.glass.GlassEmphasis
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.*
import io.github.neoruaa.glasmio.preference.*
import io.github.neoruaa.glasmio.scaffold.GlasmioProgressIndicator
import org.json.JSONObject
import java.util.Random

@Composable
internal fun NetworkNote(text: String, problem: Boolean = false, mono: Boolean = false) {
    if (text.isNotBlank()) Text(text, style = IosTypography.footnote.copy(fontFeatureSettings = "tnum",
        fontFamily = if (mono) FontFamily.Monospace else null),
        color = if (problem) GlasmioTheme.colors.destructive else LocalGlassColors.current.secondaryContent,
        modifier = Modifier.padding(horizontal = 4.dp))
}

@Composable
internal fun NetworkSubmit(title: String, busy: Boolean = false, enabled: Boolean = true, action: () -> Unit) {
    val active = !busy && enabled
    val colors = LocalGlassColors.current
    val (ctaBg, ctaInk) = pocketPrimaryCtaColors()
    val disabledBg = when {
        colors.isDark -> Color(0xFF2C2C30)
        AppAppearance.warm() -> Color(0xFFE6DCCB)
        else -> Color(0xFFE5E5EA)
    }
    val disabledInk = disabledActionTextColor(colors)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(CircleShape)
            .background(if (active) ctaBg else disabledBg)
            .clickable(enabled = active, role = Role.Button, onClick = action)
            .padding(horizontal = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (busy) GlasmioProgressIndicator(size = 18.dp)
        Text(
            title,
            fontSize = 15.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (active) ctaInk else disabledInk,
            maxLines = 1,
        )
    }
}

@Composable
internal fun NetworkSheetBody(content: @Composable ColumnScope.() -> Unit) {
    GlasmioSheetScrollColumn(spacing = 14.dp, content = content)
}

/** Modal calls use the same host for the network tab, import flow and profile-specific editor. */
internal class NetworkSheets(private val ui: NetworkWorkspaceUi) {
    private val a get() = ui.a
    private val catalog get() = ui.catalog
    private val rows get() = ui.windows.networkRows()
    private val entry = NetworkCatalog.ENTRY
    private val exit = NetworkCatalog.EXIT

    private fun sheet(title: String, body: @Composable ColumnScope.(close: () -> Unit) -> Unit) {
        PocketGlasmioDialogs.sheet(a, title) { close -> NetworkSheetBody { body(close) } }
    }

    private fun current(w: WindowNetworkState) = ui.active() && ui.diagnosticWindowCurrent(w)
    private fun changed() = PocketGlasmioDialogs.info(a, "环境已变化", "请刷新后重新打开网络设置。")

    fun filters() {
        PocketGlasmioDialogs.sheet(a, "筛选环境", fitContent = true) { close ->
            GlasmioSheetScrollColumn(spacing = 12.dp, extraBottom = 20.dp) {
                PocketSheetGroupedList {
                    listOf("全部环境", "已连接", "待连接 / 未配置").forEachIndexed { index, label ->
                        Choice(label, "", ui.filter == index, showTopSeparator = index > 0) {
                            ui.focus = -1
                            ui.filter = index
                            ui.render()
                            close()
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun Choice(
        title: String,
        subtitle: String,
        selected: Boolean,
        showTopSeparator: Boolean = true,
        choose: () -> Unit,
    ) {
        GlasmioListRow(title, subtitle = subtitle.ifEmpty { null }, showDisclosure = false,
            showTopSeparator = showTopSeparator,
            trailing = { if (selected) SfIcon("checkmark", "已选择", size = 15.dp, tint = LocalGlassColors.current.accent) },
            onClick = choose)
    }

    fun chooseWindow(share: Boolean) {
        sheet(if (share) "分享或导出网络配置" else "网络诊断与测试") { close ->
            if (rows.isEmpty()) NetworkNote("暂无可用窗口，请先创建环境。")
            PocketSheetGroupedList {
                rows.forEachIndexed { index, item ->
                    val window = ui.state(item)
                    GlasmioListRow(window.name, subtitle = networkRoute(window, item), showTopSeparator = index > 0,
                        onClick = {
                            close()
                            if (!current(window)) changed()
                            else if (share) NetworkShareUi.route(a, window) else details(item)
                        })
                }
            }
        }
    }

    fun details(item: JSONObject) {
        val window = ui.state(item)
        if (!current(window)) return changed()
        val running = NetworkWorkspaceUi.runningConfiguration(window)
        sheet("线路详情 · " + window.name) { close ->
            PocketSheetGroupedList {
                GlasmioListRow(window.state, subtitle = ui.windowSubline(window), showTopSeparator = false)
                GlasmioListRow("出口 IP", subtitle = window.ip.ifBlank { "未核验" } + " · " + window.region.ifBlank { "地区未标注" })
                GlasmioListRow(if (window.internal) "完整线路延迟" else "连接响应", subtitle = window.latency)
                if (running?.optString("mode") == "internal") {
                    GlasmioListRow(running.optString("subscriptionName", "运行入口"), subtitle = NetworkWorkspaceUi.displayEntry(running))
                    GlasmioListRow("出站方式", subtitle = NetworkWorkspaceUi.displayExit(running))
                    val site = window.runtime.optJSONObject("website")
                    GlasmioListRow("网站响应", subtitle = if (site != null && running.optString("entry") == site.optString("entry"))
                        WebsiteProbe.line(site, System.currentTimeMillis()) else "网站响应未测")
                }
                GlasmioListRow("配置版本", subtitle = NetworkWorkspaceUi.metadataSummary(item))
            }
            NetworkNote(window.runtime.optString("issue"), true)
            if (item.optBoolean("pendingNetwork")) {
                PocketSheetGroupedList {
                    GlasmioListRow("待应用设置", subtitle = NetworkWorkspaceUi.pendingSummary(item), showTopSeparator = false)
                    GlasmioListRow("取消待应用设置", titleColor = GlasmioTheme.colors.destructive, onClick = {
                        PocketGlasmioDialogs.alert(a, "取消待应用设置？", "当前运行线路将保持不变。", "取消待应用设置", true) {
                            close()
                            operate(window, "cancelPending", J.obj("guardCandidateId", NetworkWorkspaceUi.metadata(item).optString("candidateId")))
                        }
                    })
                }
            }
            PocketSheetGroupedList {
                GlasmioListRow("立即测速", systemName = "network", showTopSeparator = false, onClick = { operate(window, "measure") })
                if (window.internal) {
                    GlasmioListRow("批量测速入口", onClick = { operate(window, "rescan") })
                    GlasmioListRow("测速并切换至最快入口", onClick = { operate(window, "rescanAndSelectFastest") })
                    GlasmioListRow("核验出口", onClick = { operate(window, "verify") })
                }
                GlasmioListRow("DNS 防泄漏与 DoH 检测", onClick = { DnsLeakUi.showForWindow(a, window) })
                GlasmioListRow("耗时诊断", onClick = { diagnostics(window) })
                GlasmioListRow("重新连接", onClick = { operate(window, "reconnect") })
            }
            PocketSheetGroupedList {
                GlasmioListRow("分享整条线路", systemName = "square.and.arrow.up", showTopSeparator = false,
                    onClick = { NetworkShareUi.route(a, window) })
                GlasmioListRow("打开会话", systemName = "safari", onClick = {
                    if (current(window)) { close(); ui.openChat(window.slot) } else changed()
                })
            }
            NetworkSubmit("编辑网络") { close(); reopen(window) }
        }
    }

    private fun diagnostics(window: WindowNetworkState) {
        var summary by mutableStateOf(NetworkDiagnosticsText.windowDiagnostics(a, window))
        var ready by mutableStateOf(false)
        NetworkDiagnosticsText.windowDiagnosticsAsync(a, window) {
            summary = if (current(window)) it else "环境已变化，诊断不可用"
            ready = true
        }
        sheet("耗时诊断 · " + window.name) {
            SelectionContainer { NetworkNote(summary, mono = true) }
            var copied by remember { mutableStateOf(false) }
            NetworkSubmit(if (copied) "已复制" else "复制诊断", !ready) {
                if (!current(window)) changed() else {
                    a.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("窗口耗时诊断", summary))
                    copied = true
                }
            }
        }
    }

    fun operate(window: WindowNetworkState, action: String, args: JSONObject? = null, result: ((String) -> Unit)? = null) {
        if (!current(window)) { result?.invoke("需检查"); return changed() }
        var status by mutableStateOf("正在处理，请稍候…")
        var busy by mutableStateOf(true)
        var error by mutableStateOf(false)
        sheet(window.name) { close ->
            NetworkNote(status, problem = error)
            if (busy) GlasmioProgressIndicator()
            GlasmioButton(onClick = close, modifier = Modifier.fillMaxWidth()) { Text(if (busy) "收起" else "关闭") }
        }
        NetworkBridge.run(a, window.slot, action, args, null, NetworkWorkspaceUi.identity(window)) { ok, message, snapshot ->
            if (!ui.active()) return@run
            busy = false
            error = !ok || !current(window)
            status = if (!current(window)) "环境已变化，请刷新后重试。" else message.ifEmpty { "操作结果待确认" }
            val delay = snapshot?.optInt("delay", -1) ?: -1
            result?.invoke(if (!error && delay > 0) "${delay}ms" else if (!error) "已测试" else "需检查")
            ui.reload()
        }
    }

    private fun reopen(window: WindowNetworkState) {
        ui.afterRead = Runnable {
            val latest = ui.windowItem(window.slot)
            if (latest != null && current(window)) ui.edit(latest) else changed()
        }
        ui.reload()
    }

    private fun decision(window: WindowNetworkState) = NetworkBridge.Decision { _, select ->
        if (current(window)) {
            var selected = false
            PocketGlasmioDialogs.sheet(a, "选择应用时间", Runnable {
                if (!selected) select.accept(NetworkApplyCoordinator.DEFER)
            }) { close ->
                NetworkSheetBody {
                    NetworkNote("当前有进行中的任务，或任务状态暂未确认。立即切换可能中断回复或文件传输。关闭后将在任务结束时应用。")
                    NetworkSubmit("任务结束后自动应用") { selected = true; select.accept(NetworkApplyCoordinator.DEFER); close() }
                    GlasmioButton(onClick = {
                        selected = true
                        select.accept(NetworkApplyCoordinator.IMMEDIATE)
                        close()
                    }, destructive = true, modifier = Modifier.fillMaxWidth()) { Text("立即切换") }
                }
            }
        }
    }

    fun external(item: JSONObject) { open(item, internal = false, forceProxy = true) }
    fun edit(item: JSONObject, internal: Boolean) = open(item, internal, false)

    private fun open(item: JSONObject, internal: Boolean, forceProxy: Boolean): NetworkWorkspaceUi.EditorSession? {
        if (catalog == null) return null
        val window = ui.state(item)
        val metadata = NetworkWorkspaceUi.metadata(item)
        if (!current(window) || window.environmentId != metadata.optString("environmentId") ||
            window.environmentGeneration != metadata.optLong("generation", -1) || !metadata.optBoolean("available") ||
            !metadata.optBoolean("pendingReady", true) || metadata.optString("baseline").isEmpty()) {
            PocketGlasmioDialogs.alert(a, "网络设置暂不可编辑", "配置暂不可读取或上次保存等待恢复。请刷新状态后重试。",
                "刷新状态", false) { reopen(window) }
            return null
        }
        val queued = metadata.optJSONObject("pending") ?: JSONObject()
        val pending = queued.optString("action")
        val data = if (pending == "apply") queued.getJSONObject("config") else window.config
        val draft = NetworkDraft(window.slot, data, catalog)
        if (pending != "apply" && window.connected && NetworkOptimizationPolicy.pooled(draft.mode)) {
            val key = NetworkSourceSelection.fingerprint(catalog.subscription(entry, draft.subscriptionId), window.entry)
            if (key.isNotEmpty() && draft.entryPoolKeys.contains(key)) draft.chooseEntry(window.entry, catalog)
        }
        val editor = WindowEditor(window, item, draft, internal, forceProxy, queued)
        editor.show()
        return editor.session
    }

    private inner class WindowEditor(
        val window: WindowNetworkState, val item: JSONObject, val draft: NetworkDraft,
        internal: Boolean, forceProxy: Boolean, val pending: JSONObject,
    ) {
        val meta = NetworkWorkspaceUi.metadata(item)
        val queued = pending.optString("action")
        val external = if (queued == "external") pending.getJSONObject("config") else meta.getJSONObject("externalConfig")
        var proxy by mutableStateOf(forceProxy || external.optString("proxy").isNotEmpty())
        var address by mutableStateOf(external.optString("proxy"))
        var vpn by mutableStateOf(external.optBoolean("requireExternalVpn", true))
        var mode by mutableIntStateOf(when {
            forceProxy -> 0
            internal || queued == "apply" || queued.isEmpty() && meta.optString("mode") == "internal" ->
                if (draft.entryOnly()) 1 else 2
            else -> 0
        })
        var revision by mutableIntStateOf(0)
        val session = NetworkWorkspaceUi.EditorSession(draft) {
            draft.normalize(catalog)
            mode = if (draft.entryOnly()) 1 else 2
            revision++
        }
        var showing = true
        var saving by mutableStateOf(false)
        var preparing by mutableStateOf(false)
        var message by mutableStateOf("")
        var finished by mutableStateOf(false)
        var retry by mutableStateOf<String?>(null)

        fun show() {
            PocketGlasmioDialogs.sheet(a, "网络设置 · " + window.name, Runnable { showing = false }, fitContent = true) { close ->
                NetworkWindowSheet(close)
            }
            // Prepare legacy cached metadata serially, with the original address and revision guards.
            val legacy = listOfNotNull(catalog.subscription(entry, draft.subscriptionId), catalog.subscription(exit, draft.exitSubscriptionId))
                .filter { ui.catalogUi.sourceNeedsRead(it) && NetworkWorkspaceUi.hasCurrentCacheMetadata(it) }
            fun prepare(index: Int) {
                if (index == legacy.size) { preparing = false; revision++; return }
                preparing = true
                val source = legacy[index]
                ui.catalogUi.loadPool(source.optString("role", entry), source, false, true) { ok, reason ->
                    if (showing && ok) { draft.normalize(catalog); prepare(index + 1) }
                    else { preparing = false; message = reason }
                }
            }
            prepare(0)
        }

        @Composable
        fun NetworkWindowSheet(close: () -> Unit) {
            revision
            val editable = !finished && !saving && !preparing
            val s = workspaceStrings()
            NetworkSheetBody {
                if (!finished) {
                    NetworkNote(NetworkWorkspaceUi.editingContext(item, queued == if (mode == 0) "external" else "apply"))
                    PocketSegmentedControl(listOf(0 to s("直连", "Device"), 1 to s("仅入口", "Entry"),
                        2 to s("入口 + 出口", "Two hops")), mode, {
                        if (editable) { mode = it; message = "" }
                    }, Modifier.fillMaxWidth())
                    if (mode == 0) {
                        PocketSheetGroupedList {
                            Toggle("使用应用专用代理", proxy, editable) { proxy = it }
                            if (proxy) {
                                Field("代理地址", address, "http:// 或 socks://", editable) { address = it }
                            } else Toggle("VPN 断开时暂停联网", vpn, editable) { vpn = it }
                        }
                        NetworkNote(if (proxy) "代理不可用时暂停联网，不会自动切换到手机网络。"
                            else if (vpn) "仅在手机 VPN 已连接时允许此环境联网。" else "沿用手机当前网络。")
                    } else {
                        val source = catalog.subscription(entry, draft.subscriptionId)
                        val selected = catalog.subscription(exit, draft.exitSubscriptionId)
                        val manual = catalog.exit(draft.exitId)
                        val update = { revision++; message = "" }
                        PocketSheetGroupedList {
                            GlasmioListRow("入口订阅", subtitle = source?.optString("name") ?: "选择订阅",
                                systemName = "link", showTopSeparator = false, enabled = editable,
                                onClick = { sourcePicker(draft, update) })
                            GlasmioListRow("入口选择", systemName = "network", enabled = editable,
                                subtitle = NetworkWorkspaceUi.entryModeLabel(draft.mode) + " · " +
                                    NetworkWorkspaceUi.nodeName(draft.entry).ifBlank { "选择节点" },
                                onClick = {
                                    if (source == null) sourcePicker(draft, update) else readPool(source) {
                                        draft.normalize(catalog)
                                        pickNodes(it, draft, update, window)
                                    }
                                })
                            if (mode == 2) GlasmioListRow("固定出口", systemName = "globe", enabled = editable,
                                subtitle = when {
                                    selected != null -> selected.optString("name") + " · " + NetworkWorkspaceUi.nodeName(draft.exitNodeName).ifEmpty { "选择节点" }
                                    manual != null -> manual.optString("name")
                                    else -> "选择固定出口"
                                }, onClick = { exitPicker(draft, update, window) })
                        }
                        NetworkNote(if (mode == 1) "单跳模式，直接经所选入口出站。" else "双跳模式，所有入口都通过所选固定出口出站。")
                    }
                }
                if (preparing) NetworkNote("正在准备已保存的节点，当前连接不受影响…")
                NetworkNote(message, !finished && !saving)
                when {
                    finished && retry == null -> NetworkSubmit("继续编辑") { close(); reopen(window) }
                    else -> NetworkSubmit(if (retry != null) "重试" else if (saving) "正在保存…" else "保存并应用",
                        busy = saving || preparing) { submit() }
                }
                if (!finished) GlasmioButton(
                    onClick = { details(item) }, enabled = editable,
                    navigationSurfaceColor = if (LocalGlassColors.current.isDark) androidx.compose.ui.graphics.Color(0xFF323236) else null,
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("线路详情与诊断") }
            }
        }

        fun submit() {
            if (saving || preparing || !current(window)) return changed()
            val action = when { retry != null -> "retryApplication"; mode == 0 -> "external"; else -> "apply" }
            val candidate = try {
                when (action) {
                    "retryApplication" -> J.obj("guardCandidateId", retry)
                    "external" -> {
                        val value = if (proxy) address.trim() else ""
                        if (proxy && !MainActivity.validProxy(value)) { message = a.getString(R.string.proxy_endpoint_hint); return }
                        J.obj("proxy", value, "requireExternalVpn", vpn)
                    }
                    else -> {
                        if (mode == 1) draft.clearExit()
                        if (mode == 2 && draft.entryOnly()) { message = "请选择固定出口。"; return }
                        draft.candidate(catalog)
                    }
                }
            } catch (invalid: Exception) {
                message = invalid.message ?: "请检查线路配置。"
                return
            }
            saving = true
            message = "正在保存并应用，关闭后操作仍会继续…"
            session.completed = false
            session.operationResult = null
            NetworkBridge.run(a, window.slot, action, candidate, if (retry != null) null else meta.optString("baseline"),
                NetworkWorkspaceUi.identity(window), decision(window)) { _, text, snapshot ->
                if (!ui.active()) return@run
                val receipt = NetworkWorkspaceUi.operationResult(window, snapshot)
                session.operationResult = receipt?.let(NetworkCatalog::copy)
                session.completed = true
                ui.reload()
                saving = false
                val valid = current(window) && !(snapshot?.optJSONObject("operationResult") != null && receipt == null)
                message = if (valid) NetworkWorkspaceUi.operationText(receipt, text) else "环境已变化，请重新打开网络设置。"
                finished = !valid || receipt?.optString("saveState") != "failed"
                retry = if (valid && receipt?.optBoolean("retryAvailable") == true) receipt.optString("candidateId") else null
            }
        }
    }


    @Composable
    private fun Toggle(title: String, value: Boolean, enabled: Boolean, change: (Boolean) -> Unit) {
        PocketSwitchPreference(title = { Text(title) }, checked = value, onCheckedChange = { if (enabled) change(it) },
            switchContentDescription = title)
    }

    @Composable
    private fun Field(title: String, value: String, hint: String, enabled: Boolean,
                      type: KeyboardType = KeyboardType.Text, change: (String) -> Unit) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
            NetworkNote(title)
            val options = KeyboardOptions(keyboardType = type, autoCorrectEnabled = false)
            if (type == KeyboardType.Password) {
                val colors = LocalGlassColors.current
                BasicTextField(value, change, Modifier.fillMaxWidth().padding(14.dp), enabled = enabled, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), cursorBrush = SolidColor(colors.accent),
                    textStyle = IosTypography.body.copy(color = colors.content), keyboardOptions = options) { field ->
                    Box { if (value.isEmpty()) NetworkNote(hint); field() }
                }
            } else GlasmioTextField(value, change, placeholder = hint, enabled = enabled,
                keyboardOptions = options, modifier = Modifier.fillMaxWidth())
        }
    }

    fun addExit(next: () -> Unit = {}) {
        sheet("添加固定出口") { close ->
            PocketSheetGroupedList {
                GlasmioListRow("手动添加 SOCKS5", systemName = "plus", showTopSeparator = false,
                    onClick = { close(); exitForm(null, next) })
                GlasmioListRow("添加出口订阅", subtitle = "从订阅中选择 SOCKS5 出口", systemName = "link",
                    onClick = { close(); subscriptionForm(exit, null, next) })
                GlasmioListRow("导入节点或分享配置", systemName = "square.and.arrow.down", onClick = {
                    close()
                    a.startActivity(Intent(a, NetworkImportActivity::class.java).putExtra(NetworkImportActivity.EXIT, true))
                })
            }
        }
    }

    private fun readPool(source: JSONObject, update: Boolean = false, next: (JSONObject) -> Unit) {
        if (!update && !ui.catalogUi.sourceNeedsRead(source)) { next(source); return }
        val role = source.optString("role", entry)
        val id = source.optString("id")
        var visible = true
        val close = PocketGlasmioDialogs.sheet(a, if (update) "更新订阅" else "读取节点", Runnable { visible = false }) {
            NetworkSheetBody {
                NetworkNote("正在读取订阅，当前窗口继续使用原连接。")
                GlasmioProgressIndicator()
            }
        }
        ui.catalogUi.loadPool(role, source, update, false) { ok, message ->
            val active = visible
            close.run()
            if (!active) return@loadPool
            val latest = catalog.subscription(role, id)
            if (!ok || latest == null) {
                val error = message.ifBlank { "订阅已变化，请重新选择。" } +
                    if (latest != null && NetworkSourceSelection.names(latest).isNotEmpty()) "\n保留了上次可用的节点。" else ""
                if (latest == null || NetworkCatalog.local(latest)) PocketGlasmioDialogs.info(a, "读取失败", error)
                else PocketGlasmioDialogs.alert(a, "读取失败", error, "重试", false) {
                    readPool(latest, update, next)
                }
            } else next(latest)
        }
    }

    private fun sourcePicker(draft: NetworkDraft, changed: () -> Unit) {
        sheet("选择入口订阅") { close ->
            PocketSheetGroupedList {
                catalog.subscriptions(entry).networkRows().forEach { row ->
                    val id = row.optString("id")
                    Choice(row.optString("name"), ui.catalogUi.sourceSummary(row, entry), id == draft.subscriptionId) {
                        close()
                        readPool(row) { fresh ->
                            val different = id != draft.subscriptionId
                            draft.subscription(id, catalog)
                            if (different) {
                                draft.replaceEntries(NetworkSourceSelection.names(fresh), catalog)
                                if (draft.mode == "random") draft.randomize(Random())
                            }
                            draft.normalize(catalog)
                            changed()
                        }
                    }
                }
            }
            NetworkSubmit("添加入口订阅") { close(); subscriptionForm(entry) { sourcePicker(draft, changed) } }
        }
    }

    private fun exitPicker(draft: NetworkDraft, changed: () -> Unit, window: WindowNetworkState) {
        sheet("选择固定出口") { close ->
            val sources = catalog.subscriptions(exit).networkRows()
            val manual = catalog.exits().networkRows()
            if (sources.isNotEmpty()) {
                PocketSheetGroupTitle("出口订阅")
                PocketSheetGroupedList {
                    sources.forEach { source ->
                        Choice(source.optString("name"), ui.catalogUi.sourceSummary(source, exit),
                            source.optString("id") == draft.exitSubscriptionId) {
                            close()
                            readPool(source) { pickNodes(it, draft, changed, window) }
                        }
                    }
                }
            }
            if (manual.isNotEmpty()) {
                PocketSheetGroupTitle("手动出口")
                PocketSheetGroupedList {
                    manual.forEach { e ->
                        val id = e.optString("id")
                        Choice(e.optString("name"), "SOCKS5 · " + e.optString("host") + ":" + e.optInt("port"), id == draft.exitId) {
                            draft.manualExit(id, catalog)
                            close()
                            changed()
                        }
                    }
                }
            }
            NetworkSubmit("添加固定出口") { close(); addExit { exitPicker(draft, changed, window) } }
        }
    }

    fun browse(source: JSONObject) = pickNodes(source, fetchEmpty = true)

    private var pickerRequest = 0L
    private fun pickNodes(source: JSONObject, draft: NetworkDraft? = null, changed: () -> Unit = {},
                          window: WindowNetworkState? = null, fetchEmpty: Boolean = false) {
        val request = ++pickerRequest
        NetworkWorkspaceUi.readSource(a, { PickerSource(source) }) { prepared, error ->
            if (request != pickerRequest || !ui.active()) return@readSource
            if (window != null && !current(window)) return@readSource this.changed()
            when {
                prepared == null -> PocketGlasmioDialogs.info(a, "无法读取节点", error)
                fetchEmpty && prepared.names.isEmpty() -> readPool(source) {
                    if (request == pickerRequest) pickNodes(it)
                }
                else -> NetworkNodePicker(ui, prepared, draft, changed, window).show()
            }
        }
    }

    fun sourceDetails(source: JSONObject) {
        val role = source.optString("role", entry)
        val id = source.optString("id")
        sheet(source.optString("name")) { close ->
            NetworkNote(ui.catalogUi.sourceSummary(source, role) + " · " + ui.sourceUses(role, id) + " 个窗口引用")
            NetworkNote(source.optString("lastError"), problem = true)
            PocketSheetGroupedList {
                GlasmioListRow("查看节点", showTopSeparator = false, onClick = { close(); browse(source) })
                if (!NetworkCatalog.local(source)) {
                    GlasmioListRow("更新订阅", onClick = { close(); readPool(source, true) {} })
                    GlasmioListRow("编辑订阅", onClick = { close(); subscriptionForm(role, source) })
                    if (role == entry) GlasmioListRow("分享入口订阅", onClick = {
                        close()
                        NetworkShareUi.subscription(a) { NetworkShareSelection.subscriptionUrl(source.optString("url")) }
                    })
                }
                GlasmioListRow("删除", titleColor = GlasmioTheme.colors.destructive,
                    onClick = { close(); delete(source, role) })
            }
        }
    }

    fun testExit(row: JSONObject, result: (String) -> Unit) {
        // Never dial a saved proxy directly from the phone. Measure the complete, already-connected route.
        val owner = rows.map(ui::state).firstOrNull {
            it.internal && it.connected && ui.manualReference(it.config, row.optString("id")) &&
                NetworkCatalog.exitId(it.config) == NetworkCatalog.endpointFingerprint(row)
        }
        if (owner != null) operate(owner, "measure", result = result)
        else {
            result("未连接")
            PocketGlasmioDialogs.info(a, "尚无已连接窗口", "请先将此出口用于窗口线路，再通过该窗口测试完整线路延迟。")
        }
    }

    fun exitDetails(row: JSONObject, test: () -> Unit) {
        sheet(row.optString("name")) { close ->
            NetworkNote("SOCKS5 · " + row.optString("host") + ":" + row.optInt("port"), mono = true)
            NetworkNote(row.optString("region").ifBlank { "地区未标注" } + " · " + row.optString("verifiedIp").ifBlank { "IP 待核验" })
            PocketSheetGroupedList {
                GlasmioListRow("完整线路测速", showTopSeparator = false, onClick = test)
                GlasmioListRow("核验出口", onClick = {
                    val window = rows.map(ui::state).firstOrNull {
                        it.connected && it.internal && ui.manualReference(it.config, row.optString("id")) &&
                            NetworkCatalog.exitId(it.config) == NetworkCatalog.endpointFingerprint(row)
                    }
                    if (window != null) operate(window, "verify")
                    else PocketGlasmioDialogs.info(a, "尚无已连接窗口", "连接此出口后即可核验。")
                })
                GlasmioListRow("编辑出口", onClick = { close(); exitForm(row) })
                GlasmioListRow("分享出口", onClick = { close(); NetworkShareUi.manual(a, row) })
                GlasmioListRow("删除出口", titleColor = GlasmioTheme.colors.destructive, onClick = { close(); delete(row, null) })
            }
        }
    }

    private class Save {
        var busy by mutableStateOf(false)
        var error by mutableStateOf("")
        var displayed = true
    }

    private fun save(state: Save, edit: (NetworkCatalog) -> Unit, next: () -> Unit) {
        if (state.busy) return
        state.busy = true
        state.error = ""
        SubscriptionTask.start("save", SubscriptionTask.LOCAL_MS, a::runOnUiThread, { task ->
            NetworkWorkspaceUi.openCatalog(a, task).also(edit)
        }) { updated, problem ->
            if (!ui.active()) return@start
            state.busy = false
            if (problem.isNotEmpty()) {
                if (state.displayed) state.error = problem else PocketGlasmioDialogs.info(a, "保存失败", problem)
            } else {
                ui.catalog = updated
                ui.reload()
                ui.render()
                next()
            }
        }
    }

    fun delete(row: JSONObject, role: String?) {
        val id = row.optString("id")
        val uses = if (role == null) ui.uses(id) else ui.sourceUses(role, id)
        PocketGlasmioDialogs.alert(a, "删除“" + row.optString("name") + "”？",
            "当前有 $uses 个窗口引用此配置。正在运行的线路不会断开，下次编辑时需要重新选择。", "删除", true) {
            save(Save().apply { displayed = false }, {
                if (role == null) it.deleteExit(id) else it.deleteSubscription(role, id)
            }) {}
        }
    }

    fun subscriptionForm(role: String, row: JSONObject? = null, next: () -> Unit = {}) {
        val title = (if (row == null) "添加" else "编辑") + NetworkWorkspaceUi.roleName(role) + "订阅"
        val state = Save()
        PocketGlasmioDialogs.sheet(a, title, Runnable { state.displayed = false }) { close ->
            var name by remember { mutableStateOf(row?.optString("name").orEmpty()) }
            var url by remember { mutableStateOf(row?.optString("url").orEmpty()) }
            NetworkSheetBody {
                PocketSheetGroupedList {
                    Field("订阅名称", name, "留空将自动命名", !state.busy) { name = it }
                    Field("订阅地址", url, "https://", !state.busy, KeyboardType.Uri) { url = it }
                }
                NetworkNote(if (role == entry) "可填写 Clash / Mihomo 订阅链接。" else "可从订阅中选择一个 SOCKS5 节点作为固定出口。")
                NetworkNote(state.error, true)
                NetworkSubmit("保存订阅", state.busy) {
                    val address = NetworkRoutePolicy.extractSingleSubscriptionUrl(url)
                    if (address.isBlank()) { state.error = "请填写完整的 HTTP / HTTPS 订阅地址。"; return@NetworkSubmit }
                    val label = name.trim().ifEmpty { NetworkRoutePolicy.defaultSubscriptionName(address) }
                    lateinit var source: JSONObject
                    save(state, {
                        source = if (row == null) it.addSubscription(role, label, address)
                            else it.editSubscription(role, row.optString("id"), label, address)
                    }) {
                        val active = state.displayed
                        close()
                        if (row == null || row.optString("url") != address || ui.catalogUi.sourceNeedsRead(source)) {
                            if (active) readPool(source) { next() }
                            else ui.catalogUi.loadPool(role, source, false, false) { ok, error ->
                                if (!ok) PocketGlasmioDialogs.info(a, "订阅读取失败", error)
                            }
                        } else if (active) next()
                    }
                }
            }
        }
    }

    fun exitForm(row: JSONObject?, next: () -> Unit = {}) {
        val state = Save()
        PocketGlasmioDialogs.sheet(a, if (row == null) "添加固定出口" else "编辑固定出口", Runnable { state.displayed = false }) { close ->
            val fields = remember {
                mutableStateMapOf<String, String>().apply {
                    for (key in listOf("name", "region", "host", "port", "user", "password")) put(key, row?.optString(key).orEmpty())
                }
            }
            NetworkSheetBody {
                PocketSheetGroupedList {
                    Field("出口名称", fields.getValue("name"), "工作出口", !state.busy) { fields["name"] = it }
                    Field("地区", fields.getValue("region"), "选填", !state.busy) { fields["region"] = it }
                }
                PocketSheetGroupTitle("SOCKS5")
                PocketSheetGroupedList {
                    Field("服务器", fields.getValue("host"), "域名或 IP", !state.busy, KeyboardType.Uri) { fields["host"] = it }
                    Field("端口", fields.getValue("port"), "1–65535", !state.busy, KeyboardType.Number) { fields["port"] = it }
                    Field("用户名", fields.getValue("user"), "选填", !state.busy) { fields["user"] = it }
                    Field("密码", fields.getValue("password"), "选填", !state.busy, KeyboardType.Password) { fields["password"] = it }
                }
                NetworkNote(state.error, true)
                NetworkSubmit("保存出口", state.busy) {
                    val name = fields.getValue("name").trim()
                    val host = fields.getValue("host").trim()
                    val port = fields.getValue("port").toIntOrNull() ?: 0
                    val region = fields.getValue("region").trim()
                    val user = fields.getValue("user")
                    val password = fields.getValue("password")
                    if (name.isBlank() || host.isBlank()) { state.error = "请填写出口名称与服务器。"; return@NetworkSubmit }
                    if (port !in 1..65535) { state.error = "端口应为 1–65535 之间的整数。"; return@NetworkSubmit }
                    save(state, {
                        if (row == null) it.addExit(name, region, host, port, user, password)
                        else it.editExit(row.optString("id"), name, region, host, port, user, password)
                    }) { if (state.displayed) { close(); next() } }
                }
            }
        }
    }
}
