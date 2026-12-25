package local.pocketchat

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.glass.GlassEmphasis
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.util.Random

@Immutable
private data class NetworkNodeRowUi(
    val rawName: String,
    val displayName: String,
    val subtitle: String?,
    val regionCode: String,
    val flag: String,
    val badge: String,
    val chosen: Boolean,
)

/** One searchable lazy list serves read-only previews, detached drafts and the browser's live pool. */
@Composable
internal fun NetworkNodeList(
    names: List<String>, samples: JSONObject, enabled: Boolean,
    chosen: (String) -> Boolean, select: (String) -> Unit,
    detail: (String) -> String = { "" }, share: ((String) -> Unit)? = null,
    protocol: ((String) -> String)? = null, controls: @Composable () -> Unit = {},
) {
    var query by remember { mutableStateOf(TextFieldValue()) }
    var debouncedQuery by remember { mutableStateOf("") }
    LaunchedEffect(query.text) {
        val trimmed = query.text.trim()
        if (trimmed.isNotEmpty()) delay(50L)
        debouncedQuery = trimmed
    }
    var active by remember { mutableStateOf(false) }
    var region by remember { mutableStateOf("") }
    var latency by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val haptics = LocalHapticFeedback.current
    fun clear() { focus.clearFocus(); active = false }
    val regions = remember(names) { names.associateWith { NetworkCountryHint.code(it) } }
    val grouped = remember(regions) { regions.values.filter { it.isNotBlank() }.distinct().sorted() }
    val rows by remember(debouncedQuery, region, latency, names, samples, detail, protocol, chosen) {
        derivedStateOf {
            val filtered = names.filter { name ->
                (region.isEmpty() || regions[name] == region) &&
                    (debouncedQuery.isEmpty() || name.contains(debouncedQuery, true) ||
                        regions[name].orEmpty().contains(debouncedQuery, true))
            }
            val ordered = if (latency) filtered.sortedBy {
                val sample = samples.optJSONObject(it)
                val ms = sample?.optInt("delay", -1) ?: -1
                when {
                    sample == null || sample.optInt("samples") == 0 -> Int.MAX_VALUE - 1
                    ms > 0 -> ms
                    else -> Int.MAX_VALUE
                }
            } else filtered
            ordered.map { name ->
                val sample = samples.optJSONObject(name)
                val code = regions[name].orEmpty()
                val badge = protocol?.invoke(name) ?: EntryLatencyPolicy.badgeText(
                    sample?.optInt("samples") ?: 0,
                    sample?.optInt("delay", -1) ?: -1,
                )
                NetworkNodeRowUi(
                    rawName = name,
                    displayName = NetworkWorkspaceUi.nodeName(name),
                    subtitle = detail(name).ifBlank { null },
                    regionCode = code,
                    flag = if (code.isNotBlank()) networkFlag(code) else "",
                    badge = badge,
                    chosen = chosen(name),
                )
            }
        }
    }
    val sheetPadding = LocalGlasmioSheetContentPadding.current
    val listState = rememberLazyListState()
    val edge = rememberSheetLazyBlurProgress(listState)
    val reportBlur = LocalSheetScrollProgress.current
    LaunchedEffect(edge, reportBlur) { reportBlur?.invoke(edge) }
    LazyColumn(
        Modifier.fillMaxWidth(),
        state = listState,
        contentPadding = PaddingValues(
            start = 16.dp, end = 16.dp,
            top = sheetPadding.calculateTopPadding() + 8.dp,
            bottom = 12.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item("search", contentType = "search") {
            GlasmioSearchBar(query = query, onQueryChange = { query = it }, active = active,
                onActiveChange = { active = it }, onClose = ::clear, onSearch = { clear() },
                placeholder = "搜索节点或地区", closeContentDescription = "关闭搜索", modifier = Modifier.fillMaxWidth())
        }
        item("filters", contentType = "filters") {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlasmioButton(onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    latency = !latency
                }, size = GlasmioButtonSize.Small) {
                    Text(if (latency) "延迟 ↑" else "按延迟")
                }
                (listOf("") + grouped).forEach { code ->
                    GlasmioButton(onClick = {
                        if (region != code) {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            region = code
                        }
                    }, size = GlasmioButtonSize.Small,
                        emphasis = if (region == code) GlassEmphasis.Prominent else GlassEmphasis.Regular) {
                        Text(if (code.isBlank()) "全部" else networkFlag(code) + code)
                    }
                }
            }
        }
        item("controls", contentType = "controls") { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { controls() } }
        if (rows.isEmpty()) item("empty", contentType = "empty") { NetworkNote("没有匹配的节点") }
        items(rows, key = { it.rawName }, contentType = { "node" }) { row ->
            PocketSheetGroupedList {
                GlasmioListRow(row.displayName, subtitle = row.subtitle,
                    showTopSeparator = false, showDisclosure = false, enabled = enabled,
                    leading = {
                        when {
                            row.chosen -> SfIcon("checkmark.circle.fill", "已选择", tint = LocalGlassColors.current.accent)
                            row.flag.isNotBlank() -> Text(row.flag)
                            else -> SfIcon("network", null)
                        }
                    },
                    trailing = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SemanticStatusPill(row.badge, StatusTone.NEUTRAL, enabled = enabled, onClick = { select(row.rawName) })
                            if (share != null) GlasmioIconButton({ share(row.rawName) }) {
                                SfIcon("square.and.arrow.up", "分享节点")
                            }
                        }
                    }, onClick = { select(row.rawName) })
            }
        }
    }
}

internal class NetworkNodePicker(
    private val ui: NetworkWorkspaceUi, private val source: JSONObject,
    private val draft: NetworkDraft?, private val changed: () -> Unit, window: WindowNetworkState?,
) {
    private val a = ui.a
    private val role = source.optString("role", NetworkCatalog.ENTRY)
    private val exit = role == NetworkCatalog.EXIT
    private val id = source.optString("id")
    private val names = NetworkSourceSelection.names(source)
    private val nodes = source.optJSONArray("nodeDetails")?.networkRows()?.associateBy { it.optString("name") }.orEmpty()
    private val owner = window ?: ui.windows.networkRows()
        .map(ui::state).sortedByDescending { it.connected }.firstOrNull { it.internal && ui.references(it.config, role, id) }
    private var samples by mutableStateOf(JSONObject())
    private var status by mutableStateOf("")
    private var mode by mutableStateOf(draft?.mode ?: "manual")
    private var pool by mutableStateOf(draft?.pool?.intersect(names.toSet()).orEmpty())
    private var selected by mutableStateOf(when {
        draft == null -> ""
        exit -> if (draft.exitSubscriptionId == id) draft.exitNodeName else ""
        else -> draft.entry.takeIf { it in names && (!pooled || it in pool) }.orEmpty()
    })
    private var busy by mutableStateOf(false)
    private var opened = true
    private val pooled get() = NetworkOptimizationPolicy.pooled(mode)
    private lateinit var dismiss: Runnable

    fun show() {
        dismiss = PocketGlasmioDialogs.sheet(a, source.optString("name"), Runnable { opened = false }) { close ->
            val sheetPadding = LocalGlasmioSheetContentPadding.current
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    if (exit) ExitNodePickerSheet() else EntryPickerSheet()
                }
                Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = sheetPadding.calculateBottomPadding() + 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    NetworkNote(status)
                    if (draft != null) NetworkSubmit("确认选择", busy) { confirm() }
                    else GlasmioButton(onClick = { close(); ui.sheets.sourceDetails(source) }, modifier = Modifier.fillMaxWidth()) {
                        Text("订阅详情与管理")
                    }
                }
            }
        }
        loadSamples()
    }

    private fun loadSamples() {
        if (exit || owner == null) return
        val key = NativeNetwork.hash(source.optString("url"))
        NetworkWorkspaceUi.readSource(a, { RouteQuality.readForSlot(a, owner.slot, key) }) { data, _ ->
            if (opened && ui.active() && data != null) samples = data
        }
    }

    private fun scan(fastest: Boolean) {
        if (owner == null || !ui.diagnosticWindowCurrent(owner) || !ui.references(owner.config, role, id) ||
            owner.config.optString("subscriptionUrl") != source.optString("url")) {
            status = "请先在窗口中连接此订阅，再批量测速。"
            return
        }
        busy = true
        status = "正在测试当前线路的入口池…"
        NetworkBridge.run(a, owner.slot, if (fastest) "rescanAndSelectFastest" else "rescanEntries",
            null, null, NetworkWorkspaceUi.identity(owner)) { ok, text, snapshot ->
            if (!opened || !ui.active()) return@run
            busy = false
            status = text
            if (ok) {
                val node = snapshot?.optString("entry").orEmpty()
                if (fastest && node in names) {
                    selected = node
                    if (pooled) pool = pool + node
                }
                loadSamples()
                ui.reload()
            }
        }
    }

    private fun share(name: String) = NetworkShareUi.nodeMenu(a, source, name)
    private fun detail(name: String): String {
        val node = nodes[name] ?: return ""
        val type = node.optString("type").uppercase()
        val endpoint = node.optString("server").ifBlank { node.optString("host") }
        val port = node.optInt("port")
        return type + (if (endpoint.isNotEmpty() && port > 0) " · $endpoint:$port" else "") +
            if (exit && !NetworkSourceSelection.socks5(node)) " · 仅支持作为入口" else ""
    }

    @Composable
    private fun ExitNodePickerSheet() {
        NetworkNodeList(names, samples, !busy, { it == selected }, {
            if (draft == null) share(it)
            else if (NetworkSourceSelection.socks5(nodes[it])) { selected = it; status = "" }
            else status = a.getString(R.string.network_exit_socks_only)
        }, ::detail, ::share, protocol = { nodes[it]?.optString("type")?.uppercase().orEmpty().ifBlank { "未知" } }) {
            NetworkNote(if (source.optBoolean("stale")) "地址已修改，显示上次成功读取的节点。" else "固定出口仅支持 SOCKS5。")
        }
    }

    @Composable
    private fun EntryPickerSheet() {
        NetworkNodeList(names, samples, !busy, { if (pooled) it in pool else it == selected }, {
            if (draft == null) share(it)
            else if (pooled) {
                pool = if (it in pool) pool - it else pool + it
                if (selected !in pool) selected = ""
            } else selected = it
        }, ::detail, ::share) {
            if (source.optBoolean("stale")) NetworkNote("地址已修改，显示上次成功读取的节点。", true)
            if (draft != null) {
                PocketSegmentedControl(listOf("latency" to "自动优选", "manual" to "手动指定", "random" to "随机"),
                    mode, { if (!busy) { mode = it; if (pooled && selected !in pool) selected = "" } }, Modifier.fillMaxWidth())
                if (pooled) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        GlasmioButton(onClick = { pool = names.toSet() }, enabled = !busy, size = GlasmioButtonSize.Small) { Text("全选") }
                        GlasmioButton(onClick = { pool = emptySet(); selected = "" }, enabled = !busy, size = GlasmioButtonSize.Small) { Text("清空") }
                        if (mode == "random") GlasmioButton(onClick = { selected = EntrySelection.random(pool, Random()) },
                            enabled = !busy && pool.isNotEmpty(), size = GlasmioButtonSize.Small) { Text("重新随机") }
                    }
                    NetworkNote("已选 ${pool.size} 个节点" + if (selected.isNotBlank()) " · " + NetworkWorkspaceUi.nodeName(selected) else "")
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlasmioButton(onClick = { scan(false) }, enabled = !busy, size = GlasmioButtonSize.Small) { Text("批量测速") }
                GlasmioButton(onClick = { scan(true) }, enabled = !busy, size = GlasmioButtonSize.Small) { Text("测速并切最快") }
            }
            if (owner != null) NetworkNote("测速范围为“${owner.name}”正在使用的入口池。")
        }
    }

    /** Reopen the catalog before confirmation. Never trust a stale name or alias. */
    private fun confirm() {
        val target = draft ?: return
        if (busy) return
        val chosen = selected
        val allowed = pool
        val selection = mode
        val key = NetworkSourceSelection.fingerprint(source, chosen)
        if (exit && chosen.isBlank()) { status = "请选择有效的 SOCKS5 节点。"; return }
        if (!exit && ((pooled && allowed.isEmpty()) || (selection != "latency" && chosen !in names) ||
            (selection == "random" && chosen !in allowed))) {
            status = if (selection == "random") "勾选节点后，请点击重新随机。" else "请至少选择一个入口。"
            return
        }
        busy = true
        NetworkWorkspaceUi.readSource(a, { task ->
            val catalog = NetworkWorkspaceUi.openCatalog(a, task)
            val current = catalog.subscription(role, id)
            if (current == null || current.optString("url") != source.optString("url") ||
                source.optLong("addressRevision") != current.optLong("addressRevision") ||
                !NetworkWorkspaceUi.hasCurrentCacheMetadata(current))
                throw SubscriptionTask.Failure("[read] 订阅已变化或暂不可用，请重新选择。")
            if (exit) {
                if (!NetworkSourceSelection.socks5(NetworkSourceSelection.node(current, key, chosen)))
                    throw SubscriptionTask.Failure("[read] 请重新选择有效的 SOCKS5 出口节点。")
            } else {
                val available = NetworkSourceSelection.names(current).toSet()
                for (name in allowed + chosen) {
                    if (name.isEmpty()) continue
                    val expected = NetworkSourceSelection.fingerprint(source, name)
                    if (name !in available || expected.isEmpty() || expected != NetworkSourceSelection.fingerprint(current, name))
                        throw SubscriptionTask.Failure("[read] 节点已更新，请重新打开选择入口。")
                }
            }
            catalog
        }) { catalog, problem ->
            if (!opened || !ui.active()) return@readSource
            busy = false
            if (problem.isNotEmpty()) { status = problem; return@readSource }
            if (owner == null || !ui.diagnosticWindowCurrent(owner)) { status = "环境已变化，请重新打开。"; return@readSource }
            ui.catalog = catalog
            if (exit) {
                target.exitSubscription(id, catalog)
                target.exitNode(key, chosen, catalog)
            } else {
                target.mode = selection
                target.replaceEntries(allowed, catalog)
                target.chooseEntry(chosen, catalog)
                target.normalize(catalog)
            }
            dismiss.run()
            changed()
            ui.render()
        }
    }
}
