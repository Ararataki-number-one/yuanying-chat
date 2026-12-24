package local.pocketchat

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.glass.*
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.scaffold.*
import io.github.neoruaa.glasmio.ui.*
import org.json.JSONArray
import org.json.JSONObject

internal fun JSONArray.networkRows() = (0 until length()).mapNotNull { optJSONObject(it) }

internal fun networkFlag(code: String) =
    if (code.length == 2 && code.all { it in 'A'..'Z' })
        code.map { String(Character.toChars(0x1f1e6 + (it - 'A'))) }.joinToString("") + " "
    else ""

internal fun networkRoute(window: WindowNetworkState, item: JSONObject): String {
    val live = NetworkWorkspaceUi.runningConfiguration(window)
    if (item.optBoolean("pendingNetwork")) return "等待应用 · " + NetworkWorkspaceUi.pendingSummary(item)
    if (NetworkWorkspaceUi.setupOnly(window, item)) return "未配置 · 选择连接方式"
    val meta = NetworkWorkspaceUi.metadata(item)
    if (live == null && !meta.optBoolean("available")) return "配置暂不可用"
    val saved = if (live == null) "已保存 · " else ""
    val internal = (live ?: meta).optString("mode") == "internal"
    val route = live ?: if (internal) window.config else meta.optJSONObject("externalConfig") ?: JSONObject()
    if (!internal) return saved + when {
        NetworkWorkspaceUi.externalName(route) == "应用专用代理" -> "应用专用代理"
        route.optBoolean("requireExternalVpn", window.runtime.optBoolean("requireExternalVpn", true)) -> "手机网络 / VPN"
        else -> "直连"
    }
    val entry = NetworkWorkspaceUi.displayEntry(route)
    return saved + if (NetworkRoutePolicy.isEntryOnlyExit(route.optString("exitSource"))) "仅入口 · $entry"
        else "$entry → " + NetworkWorkspaceUi.displayExit(route)
}

internal class NetworkComposeScreen(private val ui: NetworkWorkspaceUi) {
    private val sheets get() = ui.sheets
    private var revision by mutableIntStateOf(0)
    private var pulling by mutableStateOf(false)
    private var refreshing by mutableStateOf(false)
    private var completed by mutableIntStateOf(0)
    private var count by mutableIntStateOf(0)
    private val loading = mutableStateMapOf<String, Boolean>()
    private val failures = mutableStateMapOf<String, String>()
    private val probes = mutableStateMapOf<String, String>()

    fun invalidate() {
        if (!ui.reading) pulling = false
        revision++
    }

    fun content() = ComposeView(ui.a).apply {
        setContent { PocketGlasmioTheme { PocketGlasmioScaffold(page(rememberLazyListState())) } }
    }

    private fun import(scan: Boolean = false) {
        ui.a.startActivity(Intent(ui.a, NetworkImportActivity::class.java).putExtra(NetworkImportActivity.SCAN, scan))
    }

    private fun refresh(sources: List<JSONObject>) {
        if (refreshing) return
        val queue = sources.filterNot { NetworkCatalog.local(it) }
        if (queue.isEmpty()) {
            pulling = true
            ui.reload()
            return
        }
        refreshing = true
        completed = 0
        count = queue.size
        val messages = mutableListOf<String>()
        fun advance() {
            if (!ui.active()) return
            if (completed >= count) {
                refreshing = false
                ui.reload()
                if (messages.isNotEmpty()) PocketGlasmioDialogs.info(ui.a, "订阅更新失败", messages.joinToString("\n"))
                return
            }
            val source = queue[completed]
            val id = source.optString("id")
            val role = source.optString("role", NetworkCatalog.ENTRY)
            loading[id] = true
            val attempt = id + source.optLong("addressRevision")
            failures.remove(attempt)
            ui.catalogUi.loadPool(role, source, true, false) { ok, message ->
                loading.remove(id)
                if (!ok) {
                    failures[attempt] = message
                    messages.add(source.optString("name") + " · " + message)
                }
                completed++
                advance()
            }
        }
        advance()
    }

    @Composable
    fun page(list: LazyListState): PocketPage {
        val activity = ui.a as ThemedActivity
        revision
        val s = workspaceStrings()
        val catalog = ui.catalog
        val tab = ui.tab
        val windows = remember(ui.windows) { ui.windows.networkRows().map { it to ui.state(it) } }
        val visible = windows.filter { ui.matches(it.second) }
        val entries = catalog?.subscriptions(NetworkCatalog.ENTRY)?.networkRows().orEmpty()
        val exits = catalog?.subscriptions(NetworkCatalog.EXIT)?.networkRows().orEmpty()
        val manual = catalog?.exits()?.networkRows().orEmpty()
        val exitCount = remember(catalog) { exits.sumOf { ui.catalogUi.selectableExitNodes(it) } + manual.size }
        val configured = windows.count { !NetworkWorkspaceUi.setupOnly(it.second, it.first) &&
            NetworkWorkspaceUi.metadata(it.first).optBoolean("available") && it.second.state != "未配置" }
        val readFailure = ui.readFailure.ifBlank { catalog?.readError().orEmpty() }
        val subtitle = when {
            readFailure.isNotEmpty() -> s("网络库读取失败", "Library unavailable")
            catalog == null -> s("正在读取网络信息", "Loading network settings")
            else -> s("$configured 个已配置环境 · ${entries.size} 个入口订阅 · $exitCount 个出口节点",
                "$configured configured · ${entries.size} sources · $exitCount exits")
        }
        val swipes = rememberGlasmioSwipeActionsState()
        val add = rememberGlasmioMenuAnchorState()
        val more = rememberGlasmioMenuAnchorState()
        var adding by remember { mutableStateOf(false) }
        var options by remember { mutableStateOf(false) }
        // All routes share one grouped list item. Reveal the actual row, not a lazy-list index.
        val focused = remember { BringIntoViewRequester() }
        val focus = ui.focus
        val pending = ui.focusPending && tab == 0 && visible.any { it.second.slot == focus }
        LaunchedEffect(pending, focus) {
            if (pending) {
                withFrameNanos { }
                focused.bringIntoView()
                if (ui.focus == focus) ui.focusPending = false
            }
        }
        val spec = PocketPage(
            host = activity, page = AppHub.NETWORK, title = s("网络", "Network"), subtitle = subtitle,
            actions = listOf(
                GlasmioHeaderAction("network.add", "plus", s("添加", "Add"), { adding = true }, menuAnchor = add) {
                    SfIcon("plus", null)
                },
                GlasmioHeaderAction("network.more", "ellipsis", s("更多", "More"), { options = true }, menuAnchor = more) {
                    SfIcon("ellipsis", null)
                },
            ),
            listState = list, refreshing = refreshing || pulling,
            onRefresh = { refresh(when (tab) { 1 -> entries; 2 -> exits; else -> emptyList() }) },
        ) {
            item("scopes") {
                PocketSegmentedControl(
                    listOf(0 to s("环境线路", "Routes"), 1 to s("入口订阅", "Entries"), 2 to s("固定出口", "Exits")),
                    tab, { ui.select(it); list.requestScrollToItem(0) }, Modifier.fillMaxWidth()
                )
            }
            if (refreshing) item("update") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(s("正在更新订阅", "Updating subscriptions") + " · ${completed + 1}/$count",
                        style = IosTypography.footnote.copy(fontFeatureSettings = "tnum"))
                    GlasmioProgressView(completed.toFloat() / count, Modifier.fillMaxWidth())
                }
            }
            if (readFailure.isNotBlank()) item("issue") {
                GlasmioGroupedList {
                    GlasmioListRow(s("重新读取", "Retry"), subtitle = readFailure, systemName = "arrow.clockwise",
                        showTopSeparator = false, titleColor = GlasmioTheme.colors.destructive, onClick = ui::reload)
                }
            }
            if (catalog == null && readFailure.isEmpty()) item("loading") {
                GlasmioContentUnavailableView(GlasmioContentUnavailableConfiguration.loading(subtitle))
            }
            if (catalog != null && tab == 0) {
                if (visible.isEmpty()) item("empty") {
                    Empty(s("没有匹配的环境", "No matching spaces"), s("请创建环境或更改筛选条件", "Create a space or change filters"),
                        if (ui.filter != 0) s("清除筛选", "Reset filter") else s("查看环境", "Spaces")) {
                        if (ui.filter != 0) ui.select(0) else WorkspaceNavigation.selectPage(activity, AppHub.NETWORK, AppHub.ENVIRONMENTS)
                    }
                } else item("routes") {
                    GlasmioGroupedList {
                        visible.forEachIndexed { idx, (item, state) ->
                            key("w:" + state.environmentId + ":" + state.slot) {
                                Window(item, state, swipes, s, focused, separator = idx > 0)
                            }
                        }
                    }
                }
            } else if (catalog != null && readFailure.isEmpty()) {
                val sources = if (tab == 1) entries else exits
                val empty = sources.isEmpty() && (tab == 1 || manual.isEmpty())
                if (empty) item("empty") {
                    if (tab == 1) Empty(s("暂无入口订阅", "No entry subscriptions"), "支持 Clash、Mihomo 与本地节点",
                        s("＋ 导入订阅", "＋ Import")) { import() }
                    else Empty(s("暂无固定出口", "No fixed exits"), s("仅入口线路无需指定固定出口", "Single-hop routes need no exit"),
                        s("＋ 添加固定出口", "＋ Add exit")) { sheets.addExit() }
                }
                items(sources, key = { "source:$tab:" + it.optString("id") }) { Source(it, swipes) }
                if (tab == 2) items(manual, key = { "exit:" + it.optString("id") }) { Exit(it, swipes) }
            }
        }
        val menuGapPx = with(androidx.compose.ui.platform.LocalDensity.current) { 10.dp.toPx() }
        val capsuleAnchor = (more.bounds ?: add.bounds)?.let { it.copy(bottom = it.bottom + menuGapPx) }
        GlasmioMenu(
            expanded = adding, onExpandedChange = { adding = it }, itemCount = 4,
            externalAnchorBounds = capsuleAnchor, keepAnchorVisible = true, forceBelowAnchor = true,
            morphFromAnchor = false, menuWidth = 188.dp, expandFromAnchor = Alignment.End, anchor = {},
        ) { backdrop, close ->
            GlasmioMenuItem(s("导入订阅链接", "Add subscription"), { close(); sheets.subscriptionForm(NetworkCatalog.ENTRY) },
                systemName = "link", backdrop = backdrop)
            GlasmioMenuItem(s("扫码导入", "Scan QR code"), { close(); import(true) }, systemName = "qrcode", backdrop = backdrop)
            GlasmioMenuItem(s("添加固定出口", "Add fixed exit"), { close(); sheets.addExit() }, systemName = "plus", backdrop = backdrop)
            GlasmioMenuItem(s("导入分享配置", "Import configuration"), { close(); import() },
                systemName = "square.and.arrow.down", backdrop = backdrop)
        }
        GlasmioMenu(
            expanded = options, onExpandedChange = { options = it }, itemCount = if (tab == 0) 4 else 3,
            externalAnchorBounds = capsuleAnchor, keepAnchorVisible = true, forceBelowAnchor = true,
            morphFromAnchor = false, menuWidth = 188.dp, expandFromAnchor = Alignment.End, anchor = {},
        ) { backdrop, close ->
            GlasmioMenuItem(s("刷新全部订阅", "Refresh all"), { close(); refresh(entries + exits) },
                enabled = !refreshing, systemName = "arrow.clockwise", backdrop = backdrop)
            GlasmioMenuItem(s("分享或导出网络配置", "Share or export"), { close(); sheets.chooseWindow(true) },
                systemName = "square.and.arrow.up", backdrop = backdrop)
            GlasmioMenuItem(s("网络诊断与测试", "Diagnostics"), { close(); sheets.chooseWindow(false) },
                systemName = "network", backdrop = backdrop)
            if (tab == 0) GlasmioMenuItem(s("筛选环境", "Filter spaces"), { close(); sheets.filters() },
                systemName = "line.3.horizontal.decrease", backdrop = backdrop)
        }
        return spec
    }

    @Composable
    private fun Empty(title: String, description: String, button: String, add: () -> Unit) {
        GlasmioContentUnavailableView(GlasmioContentUnavailableConfiguration.empty(title, description,
            systemName = "network").copy(button = GlasmioContentUnavailableAction(button, add)))
    }

    @Composable
    private fun Window(
        item: JSONObject,
        window: WindowNetworkState,
        swipes: GlasmioSwipeActionsState,
        s: WorkspaceStrings,
        focused: BringIntoViewRequester,
        separator: Boolean,
    ) {
        val colors = LocalGlassColors.current
        val measure = { sheets.operate(window, "measure") }
        val edit: () -> Unit = { ui.edit(item) }
        val hasIssue = window.latency.contains("未通过") || window.runtime.optString("issue").isNotEmpty()
        val latency = when {
            window.latency.contains("ms") -> window.latency.replace(" ms", "ms")
            hasIssue -> s("需检查", "Review")
            window.connected && !window.internal && !window.runtime.optBoolean("proxy") &&
                !window.runtime.optBoolean("requireExternalVpn", true) -> s("直连", "Direct")
            else -> window.state
        }
        val latencyTone = when {
            hasIssue -> StatusTone.WARNING
            window.latency.contains("ms") || window.connected -> StatusTone.POSITIVE
            else -> StatusTone.NEUTRAL
        }
        val ip = if (window.ip.isBlank()) "" else (if (window.connected) "" else "上次 ") +
            networkFlag(NetworkCountryHint.code(window.region)) + window.ip
        GlasmioListSwipeActions(state = swipes,
            leadingSwipeActions = GlasmioSwipeActionsConfiguration(listOf(
                GlasmioContextualAction(title = s("测速", "Test"), systemName = "network",
                    backgroundColor = colors.accent, handler = measure))),
            trailingSwipeActions = GlasmioSwipeActionsConfiguration(listOf(
                GlasmioContextualAction(title = s("切换线路", "Change"), systemName = "slider.horizontal.3", handler = edit))),
        ) {
            GlasmioListRow(
                titleContent = { Name(window.name) },
                subtitleContent = {
                    Column {
                        Caption(networkRoute(window, item))
                        if (ip.isNotBlank()) Caption(ip, true)
                    }
                },
                modifier = if (window.slot == ui.focus) Modifier.bringIntoViewRequester(focused)
                    .then(if (ui.windows.length() > 1) Modifier.background(colors.accent.copy(alpha = .08f)) else Modifier)
                    else Modifier,
                leading = {
                    PocketThemeState.revision
                    WorkspaceVectorGlyph(EnvironmentPresentation.glyph(window.slot),
                        Color(EnvironmentWorkspaceStyle.emblemColor(window.slot)), Modifier.size(40.dp))
                },
                trailing = { SemanticStatusPill(latency, latencyTone, onClick = { sheets.details(item) }) },
                showDisclosure = false, showTopSeparator = separator, onClick = edit,
            )
        }
    }

    @Composable
    private fun Source(source: JSONObject, swipes: GlasmioSwipeActionsState) {
        val local = NetworkCatalog.local(source)
        val role = source.optString("role", NetworkCatalog.ENTRY)
        val id = source.optString("id")
        val count = NetworkSourceSelection.names(source).size
        val problem = failures[id + source.optLong("addressRevision")] ?: source.optString("lastError").takeIf { it.isNotBlank() }?.let {
            NetworkSubscriptionCatalogPolicy.displayError(it, count > 0)
        }
        val refreshOne = { refresh(listOf(source)) }
        val action = if (local) null else GlasmioSwipeActionsConfiguration(listOf(
            GlasmioContextualAction(title = "刷新", systemName = "arrow.clockwise",
                backgroundColor = LocalGlassColors.current.accent, handler = refreshOne)))
        val timestamp = ui.updated(source.optLong("lastSuccessAt", source.optLong("updatedAt")))
        val type = if (count == 1) source.optJSONArray("nodeDetails")?.optJSONObject(0)?.optString("type")?.uppercase() else null
        GlasmioGroupedList {
            GlasmioListSwipeActions(state = swipes, leadingSwipeActions = action,
                trailingSwipeActions = GlasmioSwipeActionsConfiguration(buildList {
                    if (!local) add(GlasmioContextualAction(title = "编辑", systemName = "slider.horizontal.3") {
                        sheets.subscriptionForm(role, source)
                    })
                    add(GlasmioContextualAction(title = "删除", systemName = "trash",
                        style = GlasmioContextualActionStyle.Destructive) { sheets.delete(source, role) })
                }, performsFirstActionWithFullSwipe = false)
            ) {
                GlasmioListRow(titleContent = { Name(source.optString("name")) },
                    subtitleContent = {
                        Column {
                            Caption(if (local) "本地节点 · $timestamp" else if (source.optBoolean("stale")) "地址已修改 · 上次 $timestamp" else timestamp)
                            if (!problem.isNullOrBlank()) Text(problem, style = IosTypography.footnote, color = GlasmioTheme.colors.destructive)
                        }
                    },
                    trailing = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SemanticStatusPill(if (role == NetworkCatalog.EXIT && !type.isNullOrBlank()) type else "$count 节点", StatusTone.NEUTRAL, onClick = { sheets.sourceDetails(source) })
                            if (loading[id] == true) GlasmioProgressIndicator(Modifier.padding(12.dp))
                            else if (!local) GlasmioIconButton(refreshOne) { SfIcon("arrow.clockwise", "更新订阅") }
                        }
                    },
                    showTopSeparator = false, showDisclosure = false, onClick = { sheets.browse(source) })
            }
        }
    }

    @Composable
    private fun Exit(exit: JSONObject, swipes: GlasmioSwipeActionsState) {
        val id = NetworkCatalog.endpointFingerprint(exit)
        val test = {
            if (probes[id] != "测速中") {
                probes[id] = "测速中"
                sheets.testExit(exit) { probes[id] = it }
            }
        }
        GlasmioGroupedList {
            GlasmioListSwipeActions(state = swipes,
                leadingSwipeActions = GlasmioSwipeActionsConfiguration(listOf(
                    GlasmioContextualAction(title = "测试", systemName = "network", backgroundColor = LocalGlassColors.current.accent, handler = test),
                    GlasmioContextualAction(title = "分享", systemName = "square.and.arrow.up") { NetworkShareUi.manual(ui.a, exit) }
                ), performsFirstActionWithFullSwipe = false),
                trailingSwipeActions = GlasmioSwipeActionsConfiguration(listOf(
                    GlasmioContextualAction(title = "编辑", systemName = "slider.horizontal.3") { sheets.exitForm(exit) },
                    GlasmioContextualAction(title = "删除", systemName = "trash",
                        style = GlasmioContextualActionStyle.Destructive) { sheets.delete(exit, null) }
                ), performsFirstActionWithFullSwipe = false),
            ) {
                GlasmioListRow(titleContent = { Name(networkFlag(NetworkCountryHint.code(exit.optString("region"))) + exit.optString("name")) },
                    subtitleContent = { Caption(exit.optString("host") + ":" + exit.optInt("port"), true) },
                    trailing = { SemanticStatusPill(probes[id] ?: "SOCKS5", StatusTone.NEUTRAL, onClick = test) },
                    showTopSeparator = false, showDisclosure = false, onClick = { sheets.exitDetails(exit, test) })
            }
        }
    }

    @Composable
    private fun Name(name: String) {
        Text(name, style = IosTypography.headline, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }

    @Composable
    private fun Caption(text: String, mono: Boolean = false) {
        Text(text, style = IosTypography.footnote.copy(fontFeatureSettings = "tnum",
            fontFamily = if (mono) FontFamily.Monospace else null), color = LocalGlassColors.current.secondaryContent,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
