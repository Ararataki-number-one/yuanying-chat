package local.pocketchat

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.capsule.ContinuousRoundedRectangle
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.glass.*
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.scaffold.*
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject

internal fun JSONArray.networkRows() = (0 until length()).mapNotNull { optJSONObject(it) }

internal fun networkFlag(code: String) =
    if (code.length == 2 && code.all { it in 'A'..'Z' })
        code.map { String(Character.toChars(0x1f1e6 + (it - 'A'))) }.joinToString("") + " "
    else ""

internal fun networkRoute(window: WindowNetworkState, item: JSONObject, s: WorkspaceStrings? = null): String {
    val en = s?.english == true
    fun tr(zh: String, eng: String) = if (en) eng else zh
    val live = NetworkWorkspaceUi.runningConfiguration(window)
    if (item.optBoolean("pendingNetwork")) {
        val raw = NetworkWorkspaceUi.pendingSummary(item)
        val pending = if (!en) raw else raw
            .replace("手机网络 / VPN", "Device network / VPN")
            .replace("应用专用代理", "App proxy")
            .replace("直连", "Direct")
            .replace("内置网络", "Built-in route")
        return tr("等待应用 · ", "Pending · ") + pending
    }
    if (NetworkWorkspaceUi.setupOnly(window, item)) return tr("未配置 · 选择连接方式", "Not configured · Choose connection")
    val meta = NetworkWorkspaceUi.metadata(item)
    if (live == null && !meta.optBoolean("available")) return tr("配置暂不可用", "Route unavailable")
    val saved = if (live == null) tr("已保存 · ", "Saved · ") else ""
    val internal = (live ?: meta).optString("mode") == "internal"
    val route = live ?: if (internal) window.config else meta.optJSONObject("externalConfig") ?: JSONObject()
    if (!internal) return saved + when {
        NetworkWorkspaceUi.externalName(route) == "应用专用代理" -> tr("应用专用代理", "App proxy")
        route.optBoolean("requireExternalVpn", window.runtime.optBoolean("requireExternalVpn", true)) -> tr("手机网络 / VPN", "Device network / VPN")
        else -> tr("直连", "Direct")
    }
    val entry = NetworkWorkspaceUi.displayEntry(route)
    return saved + if (NetworkRoutePolicy.isEntryOnlyExit(route.optString("exitSource"))) tr("仅入口 · $entry", "Entry only · $entry")
        else "$entry → " + NetworkWorkspaceUi.displayExit(route)
}

private fun connectionTypeLabel(window: WindowNetworkState, item: JSONObject, s: WorkspaceStrings): String {
    if (item.optBoolean("pendingNetwork")) return s("待切换生效", "Pending switch")
    if (NetworkWorkspaceUi.setupOnly(window, item)) return s("尚未配置线路", "Not configured")
    val live = NetworkWorkspaceUi.runningConfiguration(window)
    val meta = NetworkWorkspaceUi.metadata(item)
    val internal = (live ?: meta).optString("mode") == "internal"
    val route = live ?: if (internal) window.config else meta.optJSONObject("externalConfig") ?: JSONObject()
    return if (internal) {
        if (NetworkRoutePolicy.isEntryOnlyExit(route.optString("exitSource"))) s("内置代理 · 单跳", "Built-in · Direct hop")
        else s("内置代理 · 双跳", "Built-in · Two hops")
    } else when {
        NetworkWorkspaceUi.externalName(route) == "应用专用代理" -> s("应用专用代理", "App proxy")
        route.optBoolean("requireExternalVpn", window.runtime.optBoolean("requireExternalVpn", true)) -> s("手机 VPN 保护", "Device VPN")
        else -> s("系统网络直连", "System direct")
    }
}

private fun localizeNetworkState(state: String, s: WorkspaceStrings): String =
    if (!s.english) state else when (state) {
        "未连接" -> "Disconnected"
        "未配置" -> "Not set"
        "已连接" -> "Connected"
        "连接中" -> "Connecting"
        "待确认" -> "Unverified"
        "已停止" -> "Stopped"
        "需检查" -> "Review"
        "未运行" -> "Idle"
        "正常" -> "Ready"
        else -> state
    }

@Immutable
internal data class NetworkWindowUi(
    val key: String,
    val slot: Int,
    val name: String,
    val modeLabel: String,
    val routeHeadline: String,
    val ipLine: String,
    val latency: String,
    val latencyTone: StatusTone,
    val focused: Boolean,
    val highlightFocus: Boolean,
)

@Immutable
internal data class NetworkSourceUi(
    val key: String,
    val id: String,
    val attemptKey: String,
    val role: String,
    val local: Boolean,
    val name: String,
    val subtitle: String,
    val cachedProblem: String?,
    val badge: String,
)

@Immutable
internal data class NetworkExitUi(
    val key: String,
    val fingerprint: String,
    val title: String,
    val endpoint: String,
)

@Immutable
internal data class NetworkDisplaySnapshot(
    val ready: Boolean,
    val english: Boolean,
    val tab: Int,
    val filter: Int,
    val focus: Int,
    val hasCatalog: Boolean,
    val hasWindows: Boolean,
    val readFailure: String,
    val subtitle: String,
    val windowModels: UiRows<NetworkWindowUi>,
    val sourceModels: UiRows<NetworkSourceUi>,
    val exitModels: UiRows<NetworkExitUi>,
    val hasFocusedWindow: Boolean,
) {
    companion object {
        val EMPTY = NetworkDisplaySnapshot(
            ready = false,
            english = false,
            tab = 0,
            filter = 0,
            focus = -1,
            hasCatalog = false,
            hasWindows = false,
            readFailure = "",
            subtitle = "",
            windowModels = UiRows(emptyList()),
            sourceModels = UiRows(emptyList()),
            exitModels = UiRows(emptyList()),
            hasFocusedWindow = false,
        )
    }
}

// Java workspace changes invalidate the observable display snapshot without wiping cards.
@Stable
internal class NetworkComposeScreen(private val ui: NetworkWorkspaceUi) {
    internal class PreparedDisplay(
        val display: NetworkDisplaySnapshot,
        val windowByKey: Map<String, Pair<JSONObject, WindowNetworkState>>,
        val sourceByKey: Map<String, JSONObject>,
        val exitByKey: Map<String, JSONObject>,
        val entries: List<JSONObject>,
        val exits: List<JSONObject>,
    )

    private val sheets get() = ui.sheets
    private var display by mutableStateOf(NetworkDisplaySnapshot.EMPTY)
    private var focusSignal by mutableIntStateOf(0)
    private var pulling by mutableStateOf(false)
    private var refreshing by mutableStateOf(false)
    private var completed by mutableIntStateOf(0)
    private var count by mutableIntStateOf(0)
    private val loading = mutableStateMapOf<String, Boolean>()
    private val failures = mutableStateMapOf<String, String>()
    private val probes = mutableStateMapOf<String, String>()

    @Volatile private var windowByKey: Map<String, Pair<JSONObject, WindowNetworkState>> = emptyMap()
    @Volatile private var sourceByKey: Map<String, JSONObject> = emptyMap()
    @Volatile private var exitByKey: Map<String, JSONObject> = emptyMap()
    @Volatile private var cachedEntries: List<JSONObject> = emptyList()
    @Volatile private var cachedExits: List<JSONObject> = emptyList()

    fun buildPreparedDisplay(
        catalog: NetworkCatalog?,
        windows: JSONArray,
        windowStates: List<WindowNetworkState>?,
        sourceNodeCounts: Map<String, Int>?,
        exitCount: Int,
        readFailure: String,
        tab: Int,
        filter: Int,
        focus: Int,
        english: Boolean,
    ): PreparedDisplay {
        val s = WorkspaceStrings(english)
        val rawRows = windows.networkRows()
        val hasWindows = catalog != null || windowStates != null
        val pairs = if (windowStates != null && windowStates.size == rawRows.size) {
            rawRows.indices.map { i -> rawRows[i] to windowStates[i] }
        } else if (catalog != null) {
            val now = System.currentTimeMillis()
            rawRows.map { row -> row to NetworkWorkspaceUi.stateFor(ui.a, row, now) }
        } else {
            emptyList()
        }
        val visible = when (filter) {
            1 -> pairs.filter { it.second.connected }
            2 -> pairs.filter { !it.second.connected }
            else -> pairs
        }
        val entries = catalog?.subscriptions(NetworkCatalog.ENTRY)?.networkRows().orEmpty()
        val exits = catalog?.subscriptions(NetworkCatalog.EXIT)?.networkRows().orEmpty()
        val manual = catalog?.exits()?.networkRows().orEmpty()

        val countsFresh = sourceNodeCounts != null &&
            entries.all { sourceNodeCounts.containsKey(it.optString("id")) } &&
            exits.all { sourceNodeCounts.containsKey(it.optString("id")) }
        val resolvedCounts: Map<String, Int>? = if (catalog == null) null else {
            if (countsFresh) {
                sourceNodeCounts
            } else {
                buildMap(entries.size + exits.size) {
                    for (src in entries) put(src.optString("id"), NetworkSourceSelection.names(src).size)
                    for (src in exits) put(src.optString("id"), NetworkSourceSelection.names(src).size)
                }
            }
        }
        val resolvedExitCount: Int = if (catalog == null) -1 else if (exitCount >= 0 && countsFresh) {
            exitCount
        } else {
            exits.sumOf { NetworkCatalogUi.selectableExitNodesCount(it) } + manual.size
        }
        val configured = pairs.count {
            !NetworkWorkspaceUi.setupOnly(it.second, it.first) &&
                NetworkWorkspaceUi.metadata(it.first).optBoolean("available") && it.second.state != "未配置"
        }
        val multipleWindows = rawRows.size > 1
        val wMap = HashMap<String, Pair<JSONObject, WindowNetworkState>>(visible.size)
        val wModels = ArrayList<NetworkWindowUi>(visible.size)
        var hasFocused = false
        for (pair in visible) {
            val (item, state) = pair
            val key = "w:" + state.environmentId + ":" + state.slot
            wMap[key] = pair
            val hasIssue = state.latency.contains("未通过") || state.runtime.optString("issue").isNotEmpty() ||
                state.state == "出口异常" || state.state == "离线"
            val rawLatency = when {
                state.latency.contains("ms", ignoreCase = true) -> state.latency.replace(" ms", "ms")
                hasIssue -> s("需检查", "Review")
                state.connected && !state.internal && !state.runtime.optBoolean("proxy") &&
                    !state.runtime.optBoolean("requireExternalVpn", true) -> s("直连", "Direct")
                else -> localizeNetworkState(state.state, s)
            }
            val tone = latencyToneForText(rawLatency, hasIssue = hasIssue, connected = state.connected)
            val countryCode = NetworkCountryHint.code(state.region.ifBlank { state.entry })
            val flag = networkFlag(countryCode)
            val baseRoute = networkRoute(state, item, s)
            val routeHeadline = if (flag.isNotBlank() && !baseRoute.startsWith(flag.trim())) flag + baseRoute else baseRoute
            val ipLine = buildString {
                if (state.ip.isNotBlank()) {
                    if (!state.connected) append(s("上次 ", "Last "))
                    append(state.ip)
                    if (state.region.isNotBlank()) append(" · ").append(state.region)
                } else if (state.region.isNotBlank()) {
                    append(state.region)
                }
            }
            val isFocused = state.slot == focus
            if (isFocused) hasFocused = true
            wModels.add(
                NetworkWindowUi(
                    key = key,
                    slot = state.slot,
                    name = state.name,
                    modeLabel = connectionTypeLabel(state, item, s),
                    routeHeadline = routeHeadline,
                    ipLine = ipLine,
                    latency = rawLatency,
                    latencyTone = tone,
                    focused = isFocused,
                    highlightFocus = isFocused && multipleWindows,
                )
            )
        }

        val activeSources = when (tab) { 1 -> entries; 2 -> exits; else -> emptyList() }
        val sMap = HashMap<String, JSONObject>(activeSources.size)
        val sModels = ArrayList<NetworkSourceUi>(activeSources.size)
        for (source in activeSources) {
            val id = source.optString("id")
            val key = "source:$tab:$id"
            sMap[key] = source
            val local = NetworkCatalog.local(source)
            val role = source.optString("role", NetworkCatalog.ENTRY)
            val nodeCount = resolvedCounts?.get(id) ?: NetworkSourceSelection.names(source).size
            val cachedProblem = source.optString("lastError").takeIf { it.isNotBlank() }?.let {
                NetworkSubscriptionCatalogPolicy.displayError(it, nodeCount > 0)
            }
            val timestamp = ui.updated(source.optLong("lastSuccessAt", source.optLong("updatedAt")))
            val subtitle = if (local) s("本地节点 · $timestamp", "Local · $timestamp")
            else if (source.optBoolean("stale")) s("地址已修改 · 上次 $timestamp", "URL edited · $timestamp")
            else timestamp
            val type = if (nodeCount == 1) source.optJSONArray("nodeDetails")?.optJSONObject(0)?.optString("type")?.uppercase() else null
            sModels.add(
                NetworkSourceUi(
                    key = key,
                    id = id,
                    attemptKey = id + source.optLong("addressRevision"),
                    role = role,
                    local = local,
                    name = source.optString("name"),
                    subtitle = subtitle,
                    cachedProblem = cachedProblem,
                    badge = when {
                        resolvedCounts == null -> "…"
                        role == NetworkCatalog.EXIT && !type.isNullOrBlank() -> type
                        else -> s("$nodeCount 节点", "$nodeCount nodes")
                    },
                )
            )
        }

        val shownExits = if (tab == 2) manual else emptyList()
        val eMap = HashMap<String, JSONObject>(shownExits.size)
        val eModels = ArrayList<NetworkExitUi>(shownExits.size)
        for (exit in shownExits) {
            val key = "exit:" + exit.optString("id")
            eMap[key] = exit
            eModels.add(
                NetworkExitUi(
                    key = key,
                    fingerprint = NetworkCatalog.endpointFingerprint(exit),
                    title = networkFlag(NetworkCountryHint.code(exit.optString("region"))) + exit.optString("name"),
                    endpoint = exit.optString("host") + ":" + exit.optInt("port"),
                )
            )
        }

        val effectiveFailure = readFailure.ifBlank { catalog?.readError().orEmpty() }
        val subtitle = when {
            effectiveFailure.isNotEmpty() -> s("网络库读取失败", "Library unavailable")
            catalog == null || resolvedExitCount < 0 -> s("正在读取网络信息", "Loading network settings")
            else -> s(
                "$configured 个已配置环境 · ${entries.size} 个入口订阅 · $resolvedExitCount 个出口节点",
                "$configured configured · ${entries.size} entries · $resolvedExitCount exits"
            )
        }
        val snapshot = NetworkDisplaySnapshot(
            ready = catalog != null || effectiveFailure.isNotEmpty(),
            english = english,
            tab = tab,
            filter = filter,
            focus = focus,
            hasCatalog = catalog != null,
            hasWindows = hasWindows,
            readFailure = effectiveFailure,
            subtitle = subtitle,
            windowModels = UiRows(wModels),
            sourceModels = UiRows(sModels),
            exitModels = UiRows(eModels),
            hasFocusedWindow = hasFocused,
        )
        return PreparedDisplay(snapshot, wMap, sMap, eMap, entries, exits)
    }

    fun commitPrepared(prepared: PreparedDisplay) {
        if (!ui.reading) pulling = false
        val english = AppLanguage.english(ui.a)
        if (prepared.display.tab == ui.tab &&
            prepared.display.filter == ui.filter &&
            prepared.display.focus == ui.focus &&
            prepared.display.readFailure == ui.readFailure.ifBlank { ui.catalog?.readError().orEmpty() } &&
            prepared.display.english == english
        ) {
            windowByKey = prepared.windowByKey
            sourceByKey = prepared.sourceByKey
            exitByKey = prepared.exitByKey
            cachedEntries = prepared.entries
            cachedExits = prepared.exits
            if (display != prepared.display) display = prepared.display
            if (ui.focusPending) focusSignal++
        } else {
            invalidate()
        }
    }

    fun invalidate() {
        if (!ui.reading) pulling = false
        val english = AppLanguage.english(ui.a)
        val states = if (ui.windowStates.size == ui.windows.length()) ui.windowStates else null
        val prepared = buildPreparedDisplay(
            catalog = ui.catalog,
            windows = ui.windows,
            windowStates = states,
            sourceNodeCounts = ui.sourceNodeCounts.takeIf { it.isNotEmpty() || ui.exitCount >= 0 },
            exitCount = ui.exitCount,
            readFailure = ui.readFailure,
            tab = ui.tab,
            filter = ui.filter,
            focus = ui.focus,
            english = english,
        )
        windowByKey = prepared.windowByKey
        sourceByKey = prepared.sourceByKey
        exitByKey = prepared.exitByKey
        cachedEntries = prepared.entries
        cachedExits = prepared.exits
        if (display != prepared.display) display = prepared.display
        if (ui.focusPending) focusSignal++
    }

    fun content() = ComposeView(ui.a).apply {
        setContent { PocketGlasmioTheme { Page(rememberLazyListState()) } }
    }

    private fun import(scan: Boolean = false) {
        ui.a.startActivity(Intent(ui.a, NetworkImportActivity::class.java).putExtra(NetworkImportActivity.SCAN, scan))
    }

    private fun refreshCurrentTab(tab: Int) {
        refresh(when (tab) { 1 -> cachedEntries; 2 -> cachedExits; else -> emptyList() })
    }

    private fun refreshAllSources() {
        refresh(cachedEntries + cachedExits)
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
    fun Page(list: LazyListState, render: @Composable (PocketPage) -> Unit = { PocketGlasmioScaffold(it) }) {
        val activity = ui.a as ThemedActivity
        val s = workspaceStrings()
        val snap = display
        LaunchedEffect(s.english) {
            if ((snap.ready || ui.hasSnapshot()) && snap.english != s.english) invalidate()
        }
        val tab = snap.tab
        val readFailure = snap.readFailure
        val subtitle = snap.subtitle.ifEmpty { s("正在读取网络信息", "Loading network settings") }
        val swipes = rememberGlasmioSwipeActionsState()
        val add = rememberGlasmioMenuAnchorState()
        val more = rememberGlasmioMenuAnchorState()
        var adding by remember { mutableStateOf(false) }
        var options by remember { mutableStateOf(false) }
        val focused = remember { BringIntoViewRequester() }
        val pending = ui.focusPending && tab == 0 && snap.hasFocusedWindow
        val focusTick = focusSignal
        LaunchedEffect(pending, snap.focus, focusTick) {
            if (pending) {
                withFrameNanos { }
                focused.bringIntoView()
                if (ui.focus == snap.focus) ui.focusPending = false
            }
        }

        val actions = remember(s, add, more) {
            listOf(
                GlasmioHeaderAction("network.add", "plus", s("添加", "Add"), { adding = true }, menuAnchor = add) {
                    SfIcon("plus", null)
                },
                GlasmioHeaderAction("network.more", "ellipsis", s("更多", "More"), { options = true }, menuAnchor = more) {
                    SfIcon("ellipsis", null)
                },
            )
        }
        val segments = remember(s) {
            listOf(0 to s("环境线路", "Routes"), 1 to s("入口订阅", "Entries"), 2 to s("固定出口", "Exits"))
        }
        val onSelectScope: (Int) -> Unit = remember(ui, list) {
            { next ->
                ui.select(next)
                list.requestScrollToItem(0)
            }
        }
        val onPullRefresh: () -> Unit = remember(this, tab) { { refreshCurrentTab(tab) } }
        val onRetryRead: () -> Unit = remember(ui) { { ui.reload() } }
        val onMeasureWindow: (String) -> Unit = remember(this) {
            { key -> windowByKey[key]?.second?.let { sheets.operate(it, "measure") } }
        }
        val onEditWindow: (String) -> Unit = remember(this) {
            { key -> windowByKey[key]?.first?.let(ui::edit) }
        }
        val onWindowDetails: (String) -> Unit = remember(this) {
            { key -> windowByKey[key]?.first?.let(sheets::details) }
        }
        val onRefreshSource: (String) -> Unit = remember(this) {
            { key -> sourceByKey[key]?.let { refresh(listOf(it)) } }
        }
        val onEditSource: (String, String) -> Unit = remember(this) {
            { key, role -> sourceByKey[key]?.let { sheets.subscriptionForm(role, it) } }
        }
        val onDeleteSource: (String, String) -> Unit = remember(this) {
            { key, role -> sourceByKey[key]?.let { sheets.delete(it, role) } }
        }
        val onSourceDetails: (String) -> Unit = remember(this) {
            { key -> sourceByKey[key]?.let(sheets::sourceDetails) }
        }
        val onBrowseSource: (String) -> Unit = remember(this) {
            { key -> sourceByKey[key]?.let(sheets::browse) }
        }
        val testingLabel = s("测速中", "Testing")
        val onTestExit: (String, String) -> Unit = remember(this, testingLabel) {
            { key, fingerprint ->
                val exit = exitByKey[key]
                if (exit != null && probes[fingerprint] != testingLabel) {
                    probes[fingerprint] = testingLabel
                    sheets.testExit(exit) { probes[fingerprint] = it }
                }
            }
        }
        val onShareExit: (String) -> Unit = remember(this) {
            { key -> exitByKey[key]?.let { NetworkShareUi.manual(ui.a, it) } }
        }
        val onEditExit: (String) -> Unit = remember(this) {
            { key -> exitByKey[key]?.let(sheets::exitForm) }
        }
        val onDeleteExit: (String) -> Unit = remember(this) {
            { key -> exitByKey[key]?.let { sheets.delete(it, null) } }
        }
        val onExitDetails: (String, String) -> Unit = remember(this, onTestExit) {
            { key, fingerprint -> exitByKey[key]?.let { sheets.exitDetails(it) { onTestExit(key, fingerprint) } } }
        }

        val spec = PocketPage(
            host = activity, page = AppHub.NETWORK, title = s("网络", "Network"), subtitle = subtitle,
            actions = actions,
            listState = list, refreshing = refreshing || pulling,
            onRefresh = onPullRefresh,
        ) {
            item("scopes", contentType = "scopes") {
                PocketSegmentedControl(segments, tab, onSelectScope, Modifier.fillMaxWidth())
            }
            if (refreshing) item("update", contentType = "update") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(s("正在更新订阅", "Updating subscriptions") + " · ${completed + 1}/$count",
                        style = IosTypography.footnote.copy(fontFeatureSettings = "tnum"))
                    GlasmioProgressView(completed.toFloat() / count, Modifier.fillMaxWidth())
                }
            }
            if (readFailure.isNotBlank()) item("issue", contentType = "issue") {
                GlasmioGroupedList(Modifier.pocketReduceBorder(PocketGroupedShape)) {
                    GlasmioListRow(s("重新读取", "Retry"), subtitle = readFailure, systemName = "arrow.clockwise",
                        showTopSeparator = false, titleColor = GlasmioTheme.colors.destructive, onClick = onRetryRead)
                }
            }
            if ((!snap.hasCatalog || (tab == 0 && !snap.hasWindows)) && readFailure.isEmpty()) item("loading", contentType = "loading") {
                GlasmioContentUnavailableView(GlasmioContentUnavailableConfiguration.loading(subtitle))
            }
            if (snap.hasCatalog && tab == 0 && snap.hasWindows) {
                if (snap.windowModels.isEmpty()) item("empty", contentType = "empty") {
                    Empty(s("没有匹配的环境", "No matching spaces"), s("请创建环境或更改筛选条件", "Create a space or change filters"),
                        if (snap.filter != 0) s("清除筛选", "Reset filter") else s("查看环境", "Spaces")) {
                        if (snap.filter != 0) ui.select(0) else WorkspaceNavigation.selectPage(activity, AppHub.NETWORK, AppHub.ENVIRONMENTS)
                    }
                } else {
                    items(snap.windowModels, key = { it.key }, contentType = { "window_card" }) { model ->
                        RouteCard(model, s, focused, onMeasureWindow, onEditWindow, onWindowDetails)
                    }
                }
            } else if (snap.hasCatalog && tab != 0 && readFailure.isEmpty()) {
                val empty = snap.sourceModels.isEmpty() && (tab == 1 || snap.exitModels.isEmpty())
                if (empty) item("empty", contentType = "empty") {
                    if (tab == 1) Empty(s("暂无入口订阅", "No entry subscriptions"),
                        s("支持 Clash、Mihomo 与本地节点", "Supports Clash, Mihomo and local nodes"),
                        s("＋ 导入订阅", "＋ Import")) { import() }
                    else Empty(s("暂无固定出口", "No fixed exits"), s("仅入口线路无需指定固定出口", "Single-hop routes need no exit"),
                        s("＋ 添加固定出口", "＋ Add exit")) { sheets.addExit() }
                }
                items(snap.sourceModels, key = { it.key }, contentType = { "source" }) { model ->
                    Source(
                        model = model,
                        problem = failures[model.attemptKey] ?: model.cachedProblem,
                        isLoading = loading[model.id] == true,
                        swipes = swipes,
                        s = s,
                        onRefresh = onRefreshSource,
                        onEdit = onEditSource,
                        onDelete = onDeleteSource,
                        onDetails = onSourceDetails,
                        onBrowse = onBrowseSource,
                    )
                }
                if (tab == 2) items(snap.exitModels, key = { it.key }, contentType = { "exit" }) { model ->
                    Exit(
                        model = model,
                        probeLabel = probes[model.fingerprint] ?: "SOCKS5",
                        testingLabel = testingLabel,
                        swipes = swipes,
                        s = s,
                        onTest = onTestExit,
                        onShare = onShareExit,
                        onEdit = onEditExit,
                        onDelete = onDeleteExit,
                        onDetails = onExitDetails,
                    )
                }
            }
        }
        val onAddSubscription = remember(this) { { sheets.subscriptionForm(NetworkCatalog.ENTRY) } }
        val onScanQr = remember(this) { { import(true) } }
        val onAddExit = remember(this) { { sheets.addExit() } }
        val onImportConfig = remember(this) { { import() } }
        val onRefreshAll = remember(this) { { refreshAllSources() } }
        val onShareOrExport = remember(this) { { sheets.chooseWindow(true) } }
        val onDiagnostics = remember(this) { { sheets.chooseWindow(false) } }
        val onFilterSpaces = remember(this) { { sheets.filters() } }
        NetworkHeaderMenus(
            adding = adding,
            onAddingChange = { adding = it },
            options = options,
            onOptionsChange = { options = it },
            addAnchor = add,
            moreAnchor = more,
            tab = tab,
            refreshing = refreshing,
            s = s,
            onAddSubscription = onAddSubscription,
            onScanQr = onScanQr,
            onAddExit = onAddExit,
            onImportConfig = onImportConfig,
            onRefreshAll = onRefreshAll,
            onShareOrExport = onShareOrExport,
            onDiagnostics = onDiagnostics,
            onFilterSpaces = onFilterSpaces,
        )
        render(spec)
    }

    @Composable
    private fun NetworkHeaderMenus(
        adding: Boolean,
        onAddingChange: (Boolean) -> Unit,
        options: Boolean,
        onOptionsChange: (Boolean) -> Unit,
        addAnchor: GlasmioMenuAnchorState,
        moreAnchor: GlasmioMenuAnchorState,
        tab: Int,
        refreshing: Boolean,
        s: WorkspaceStrings,
        onAddSubscription: () -> Unit,
        onScanQr: () -> Unit,
        onAddExit: () -> Unit,
        onImportConfig: () -> Unit,
        onRefreshAll: () -> Unit,
        onShareOrExport: () -> Unit,
        onDiagnostics: () -> Unit,
        onFilterSpaces: () -> Unit,
    ) {
        var mountAdding by remember { mutableStateOf(false) }
        var mountOptions by remember { mutableStateOf(false) }
        if (adding) mountAdding = true
        if (options) mountOptions = true
        LaunchedEffect(adding) {
            if (!adding && mountAdding) {
                delay(350L)
                mountAdding = false
            }
        }
        LaunchedEffect(options) {
            if (!options && mountOptions) {
                delay(350L)
                mountOptions = false
            }
        }
        if (!mountAdding && !mountOptions) return
        val menuGapPx = with(androidx.compose.ui.platform.LocalDensity.current) { 10.dp.toPx() }
        val capsuleAnchor = (moreAnchor.bounds ?: addAnchor.bounds)?.let { it.copy(bottom = it.bottom + menuGapPx) }
        if (mountAdding) {
            GlasmioMenu(
                expanded = adding, onExpandedChange = onAddingChange, itemCount = 4,
                externalAnchorBounds = capsuleAnchor, keepAnchorVisible = true, forceBelowAnchor = true,
                morphFromAnchor = false, menuWidth = 188.dp, expandFromAnchor = Alignment.End, anchor = {},
            ) { backdrop, close ->
                GlasmioMenuItem(s("导入订阅链接", "Add subscription"), { close(); onAddSubscription() },
                    systemName = "link", backdrop = backdrop)
                GlasmioMenuItem(s("扫码导入", "Scan QR code"), { close(); onScanQr() }, systemName = "qrcode", backdrop = backdrop)
                GlasmioMenuItem(s("添加固定出口", "Add fixed exit"), { close(); onAddExit() }, systemName = "plus", backdrop = backdrop)
                GlasmioMenuItem(s("导入分享配置", "Import configuration"), { close(); onImportConfig() },
                    systemName = "square.and.arrow.down", backdrop = backdrop)
            }
        }
        if (mountOptions) {
            GlasmioMenu(
                expanded = options, onExpandedChange = onOptionsChange, itemCount = if (tab == 0) 4 else 3,
                externalAnchorBounds = capsuleAnchor, keepAnchorVisible = true, forceBelowAnchor = true,
                morphFromAnchor = false, menuWidth = 188.dp, expandFromAnchor = Alignment.End, anchor = {},
            ) { backdrop, close ->
                GlasmioMenuItem(s("刷新全部订阅", "Refresh all"), { close(); onRefreshAll() },
                    enabled = !refreshing, systemName = "arrow.clockwise", backdrop = backdrop)
                GlasmioMenuItem(s("分享或导出网络配置", "Share or export"), { close(); onShareOrExport() },
                    systemName = "square.and.arrow.up", backdrop = backdrop)
                GlasmioMenuItem(s("网络诊断与测试", "Diagnostics"), { close(); onDiagnostics() },
                    systemName = "network", backdrop = backdrop)
                if (tab == 0) GlasmioMenuItem(s("筛选环境", "Filter spaces"), { close(); onFilterSpaces() },
                    systemName = "line.3.horizontal.decrease", backdrop = backdrop)
            }
        }
    }

    @Composable
    private fun Empty(title: String, description: String, button: String, add: () -> Unit) {
        GlasmioContentUnavailableView(GlasmioContentUnavailableConfiguration.empty(title, description,
            systemName = "network").copy(button = GlasmioContentUnavailableAction(button, add)))
    }

    @Composable
    private fun RowScope.ActionChip(icon: String, label: String, onClick: () -> Unit) {
        val colors = LocalGlassColors.current
        val haptics = LocalHapticFeedback.current
        val dark = colors.isDark
        val actionBg = if (dark) Color(0xFF28282E) else colors.groupedBackground
        val actionBorder = if (dark) Color(0xFF3C3C42) else Color.Transparent
        Row(
            Modifier
                .weight(1f)
                .height(32.dp)
                .clip(CircleShape)
                .background(actionBg)
                .then(if (dark) Modifier.border(0.5.dp, actionBorder, CircleShape) else Modifier)
                .clickable(role = Role.Button) {
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    onClick()
                }
                .padding(horizontal = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SfIcon(icon, null, size = 13.dp, tint = colors.content)
            Text(
                label,
                style = PocketType.chip,
                color = colors.content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    @Composable
    private fun RouteCard(
        model: NetworkWindowUi,
        s: WorkspaceStrings,
        focused: BringIntoViewRequester,
        onMeasure: (String) -> Unit,
        onEdit: (String) -> Unit,
        onDetails: (String) -> Unit,
    ) {
        val colors = LocalGlassColors.current
        val dark = colors.isDark
        val insetShape = remember { ContinuousRoundedRectangle(12.dp) }
        val insetBg = if (dark) Color(0xFF26262B) else colors.groupedBackground
        val insetBorder = if (dark) Color(0xFF3A3A40) else Color.Transparent
        val hairline = if (dark) Color.White.copy(alpha = 0.08f) else colors.separator.copy(alpha = 0.55f)
        val measure = remember(model.key, onMeasure) { { onMeasure(model.key) } }
        val edit = remember(model.key, onEdit) { { onEdit(model.key) } }
        val details = remember(model.key, onDetails) { { onDetails(model.key) } }

        GlasmioCard(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (model.focused) Modifier.bringIntoViewRequester(focused) else Modifier)
                .then(
                    if (model.highlightFocus) Modifier.border(1.5.dp, colors.accent.copy(alpha = 0.7f), PocketCardShape)
                    else Modifier.pocketReduceBorder(PocketCardShape)
                ),
            onClick = edit,
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // Top Row: Emblem + Environment Name & Connection Type + Color-Coded Latency Pill
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    PocketThemeState.revision
                    WorkspaceVectorGlyph(
                        EnvironmentPresentation.glyph(model.slot),
                        Color(EnvironmentWorkspaceStyle.emblemColor(model.slot)),
                        Modifier.size(38.dp),
                    )
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            model.name,
                            style = PocketType.rowTitle,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.content,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            model.modeLabel,
                            style = PocketType.rowSubtitle,
                            color = colors.secondaryContent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    SemanticStatusPill(
                        label = model.latency,
                        tone = model.latencyTone,
                        onClick = details,
                    )
                }

                // Middle Inset Strip: Active Node / Country Flag + Monospace Exit IP
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(insetShape)
                        .background(insetBg)
                        .then(if (dark) Modifier.border(0.5.dp, insetBorder, insetShape) else Modifier)
                        .padding(horizontal = 11.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        model.routeHeadline,
                        fontSize = 13.5.sp,
                        lineHeight = 18.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.content,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (model.ipLine.isNotBlank()) {
                        Text(
                            model.ipLine,
                            style = PocketType.rowSubtitle.copy(fontFamily = FontFamily.Monospace, fontSize = 11.5.sp),
                            color = colors.secondaryContent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // Bottom Inline Action Strip: 测速 | 切换线路 | 详情
                Box(Modifier.fillMaxWidth().height(0.5.dp).background(hairline))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ActionChip("speedometer", s("测速", "Speed"), measure)
                    ActionChip("arrow.left.arrow.right", s("切换线路", "Switch"), edit)
                    ActionChip("info.circle", s("详情", "Details"), details)
                }
            }
        }
    }

    @Composable
    private fun Source(
        model: NetworkSourceUi,
        problem: String?,
        isLoading: Boolean,
        swipes: GlasmioSwipeActionsState,
        s: WorkspaceStrings,
        onRefresh: (String) -> Unit,
        onEdit: (String, String) -> Unit,
        onDelete: (String, String) -> Unit,
        onDetails: (String) -> Unit,
        onBrowse: (String) -> Unit,
    ) {
        val refreshOne = remember(model.key, onRefresh) { { onRefresh(model.key) } }
        val editOne = remember(model.key, model.role, onEdit) { { onEdit(model.key, model.role) } }
        val deleteOne = remember(model.key, model.role, onDelete) { { onDelete(model.key, model.role) } }
        val detailsOne = remember(model.key, onDetails) { { onDetails(model.key) } }
        val browseOne = remember(model.key, onBrowse) { { onBrowse(model.key) } }
        val accent = LocalGlassColors.current.accent
        val action = remember(model.local, s, accent, refreshOne) {
            if (model.local) null else GlasmioSwipeActionsConfiguration(listOf(
                GlasmioContextualAction(title = s("刷新", "Refresh"), systemName = "arrow.clockwise",
                    backgroundColor = accent, handler = refreshOne)))
        }
        val trailingActions = remember(model.local, s, editOne, deleteOne) {
            GlasmioSwipeActionsConfiguration(buildList {
                if (!model.local) add(GlasmioContextualAction(title = s("编辑", "Edit"), systemName = "slider.horizontal.3", handler = editOne))
                add(GlasmioContextualAction(title = s("删除", "Delete"), systemName = "trash",
                    style = GlasmioContextualActionStyle.Destructive, handler = deleteOne))
            }, performsFirstActionWithFullSwipe = false)
        }
        GlasmioGroupedList(Modifier.pocketReduceBorder(PocketGroupedShape)) {
            GlasmioListSwipeActions(state = swipes, leadingSwipeActions = action, trailingSwipeActions = trailingActions) {
                GlasmioListRow(titleContent = { Name(model.name) },
                    subtitleContent = {
                        Column {
                            Caption(model.subtitle)
                            if (!problem.isNullOrBlank()) Text(problem, style = IosTypography.footnote, color = GlasmioTheme.colors.destructive)
                        }
                    },
                    trailing = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SemanticStatusPill(model.badge, StatusTone.NEUTRAL, onClick = detailsOne)
                            if (isLoading) GlasmioProgressIndicator(Modifier.padding(12.dp))
                            else if (!model.local) GlasmioIconButton(refreshOne) { SfIcon("arrow.clockwise", s("更新订阅", "Refresh subscription")) }
                        }
                    },
                    showTopSeparator = false, showDisclosure = false, onClick = browseOne)
            }
        }
    }

    @Composable
    private fun Exit(
        model: NetworkExitUi,
        probeLabel: String,
        testingLabel: String,
        swipes: GlasmioSwipeActionsState,
        s: WorkspaceStrings,
        onTest: (String, String) -> Unit,
        onShare: (String) -> Unit,
        onEdit: (String) -> Unit,
        onDelete: (String) -> Unit,
        onDetails: (String, String) -> Unit,
    ) {
        val test = remember(model.key, model.fingerprint, onTest) { { onTest(model.key, model.fingerprint) } }
        val share = remember(model.key, onShare) { { onShare(model.key) } }
        val edit = remember(model.key, onEdit) { { onEdit(model.key) } }
        val delete = remember(model.key, onDelete) { { onDelete(model.key) } }
        val details = remember(model.key, model.fingerprint, onDetails) { { onDetails(model.key, model.fingerprint) } }
        val probeTone = if (probeLabel == "SOCKS5" || probeLabel == testingLabel) StatusTone.NEUTRAL
            else latencyToneForText(probeLabel)
        val accent = LocalGlassColors.current.accent
        val leadingActions = remember(s, accent, test, share) {
            GlasmioSwipeActionsConfiguration(listOf(
                GlasmioContextualAction(title = s("测试", "Test"), systemName = "network", backgroundColor = accent, handler = test),
                GlasmioContextualAction(title = s("分享", "Share"), systemName = "square.and.arrow.up", handler = share)
            ), performsFirstActionWithFullSwipe = false)
        }
        val trailingActions = remember(s, edit, delete) {
            GlasmioSwipeActionsConfiguration(listOf(
                GlasmioContextualAction(title = s("编辑", "Edit"), systemName = "slider.horizontal.3", handler = edit),
                GlasmioContextualAction(title = s("删除", "Delete"), systemName = "trash",
                    style = GlasmioContextualActionStyle.Destructive, handler = delete)
            ), performsFirstActionWithFullSwipe = false)
        }
        GlasmioGroupedList(Modifier.pocketReduceBorder(PocketGroupedShape)) {
            GlasmioListSwipeActions(state = swipes, leadingSwipeActions = leadingActions, trailingSwipeActions = trailingActions) {
                GlasmioListRow(titleContent = { Name(model.title) },
                    subtitleContent = { Caption(model.endpoint, true) },
                    trailing = { SemanticStatusPill(probeLabel, probeTone, onClick = test) },
                    showTopSeparator = false, showDisclosure = false, onClick = details)
            }
        }
    }

    @Composable
    private fun Name(name: String) {
        Text(name, style = PocketType.rowTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }

    @Composable
    private fun Caption(text: String, mono: Boolean = false) {
        Text(text, style = PocketType.rowSubtitle.copy(
            fontFamily = if (mono) FontFamily.Monospace else null), color = LocalGlassColors.current.secondaryContent,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
