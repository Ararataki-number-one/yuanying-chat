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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
private data class NetworkWindowUi(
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
private data class NetworkSourceUi(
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
private data class NetworkExitUi(
    val key: String,
    val fingerprint: String,
    val title: String,
    val endpoint: String,
)

// Java workspace changes invalidate the observable revision, including tab and focus.
@Stable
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
        setContent { PocketGlasmioTheme { Page(rememberLazyListState()) } }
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
    fun Page(list: LazyListState, render: @Composable (PocketPage) -> Unit = { PocketGlasmioScaffold(it) }) {
        val activity = ui.a as ThemedActivity
        revision
        val s = workspaceStrings()
        val catalog = ui.catalog
        val tab = ui.tab
        val snapshot = ui.windows
        // WindowNetworkState may hit cold preferences and region caches. A slot replacement
        // invalidates the old action targets immediately, before its background read returns.
        var states by remember(snapshot) { mutableStateOf<List<Pair<JSONObject, WindowNetworkState>>?>(null) }
        LaunchedEffect(snapshot) {
            states = withContext(Dispatchers.IO) { snapshot.networkRows().map { it to ui.state(it) } }
        }
        val loadedWindows = states
        val windows = loadedWindows.orEmpty()
        val visible = remember(windows, ui.filter) { windows.filter { ui.matches(it.second) } }
        val entries = remember(catalog) { catalog?.subscriptions(NetworkCatalog.ENTRY)?.networkRows().orEmpty() }
        val exits = remember(catalog) { catalog?.subscriptions(NetworkCatalog.EXIT)?.networkRows().orEmpty() }
        val manual = remember(catalog) { catalog?.exits()?.networkRows().orEmpty() }
        var counts by remember(catalog) { mutableStateOf<Pair<Map<JSONObject, Int>, Int>?>(null) }
        LaunchedEffect(catalog) {
            if (catalog != null) counts = withContext(Dispatchers.Default) {
                val nodes = (entries + exits).associateWith { NetworkSourceSelection.names(it).size }
                nodes to (exits.sumOf { ui.catalogUi.selectableExitNodes(it) } + manual.size)
            }
        }
        val nodeCounts = counts?.first
        val exitCount = counts?.second
        val configured = remember(windows) {
            windows.count { !NetworkWorkspaceUi.setupOnly(it.second, it.first) &&
                NetworkWorkspaceUi.metadata(it.first).optBoolean("available") && it.second.state != "未配置" }
        }
        val focus = ui.focus
        val multipleWindows = ui.windows.length() > 1
        val (windowModels, windowByKey) = remember(visible, s, focus, multipleWindows) {
            val map = HashMap<String, Pair<JSONObject, WindowNetworkState>>(visible.size)
            val models = visible.map { pair ->
                val (item, state) = pair
                val key = "w:" + state.environmentId + ":" + state.slot
                map[key] = pair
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
                NetworkWindowUi(
                    key = key,
                    slot = state.slot,
                    name = state.name,
                    modeLabel = connectionTypeLabel(state, item, s),
                    routeHeadline = routeHeadline,
                    ipLine = ipLine,
                    latency = rawLatency,
                    latencyTone = tone,
                    focused = state.slot == focus,
                    highlightFocus = state.slot == focus && multipleWindows,
                )
            }
            models to map
        }
        val activeSources = when (tab) { 1 -> entries; 2 -> exits; else -> emptyList() }
        val (sourceModels, sourceByKey) = remember(activeSources, tab, s, nodeCounts) {
            val map = HashMap<String, JSONObject>(activeSources.size)
            val models = activeSources.map { source ->
                val id = source.optString("id")
                val key = "source:$tab:$id"
                map[key] = source
                val local = NetworkCatalog.local(source)
                val role = source.optString("role", NetworkCatalog.ENTRY)
                val nodeCount = nodeCounts?.get(source) ?: 0
                val cachedProblem = source.optString("lastError").takeIf { it.isNotBlank() }?.let {
                    NetworkSubscriptionCatalogPolicy.displayError(it, nodeCount > 0)
                }
                val timestamp = ui.updated(source.optLong("lastSuccessAt", source.optLong("updatedAt")))
                val subtitle = if (local) s("本地节点 · $timestamp", "Local · $timestamp")
                    else if (source.optBoolean("stale")) s("地址已修改 · 上次 $timestamp", "URL edited · $timestamp")
                    else timestamp
                val type = if (nodeCount == 1) source.optJSONArray("nodeDetails")?.optJSONObject(0)?.optString("type")?.uppercase() else null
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
                        nodeCounts == null -> "…"
                        role == NetworkCatalog.EXIT && !type.isNullOrBlank() -> type
                        else -> s("$nodeCount 节点", "$nodeCount nodes")
                    },
                )
            }
            models to map
        }
        val shownExits = if (tab == 2) manual else emptyList()
        val (exitModels, exitByKey) = remember(shownExits) {
            val map = HashMap<String, JSONObject>(shownExits.size)
            val models = shownExits.map { exit ->
                val key = "exit:" + exit.optString("id")
                map[key] = exit
                NetworkExitUi(
                    key = key,
                    fingerprint = NetworkCatalog.endpointFingerprint(exit),
                    title = networkFlag(NetworkCountryHint.code(exit.optString("region"))) + exit.optString("name"),
                    endpoint = exit.optString("host") + ":" + exit.optInt("port"),
                )
            }
            models to map
        }
        val readFailure = ui.readFailure.ifBlank { catalog?.readError().orEmpty() }
        val subtitle = when {
            readFailure.isNotEmpty() -> s("网络库读取失败", "Library unavailable")
            catalog == null || loadedWindows == null || exitCount == null -> s("正在读取网络信息", "Loading network settings")
            else -> s("$configured 个已配置环境 · ${entries.size} 个入口订阅 · $exitCount 个出口节点",
                "$configured configured · ${entries.size} entries · $exitCount exits")
        }
        val swipes = rememberGlasmioSwipeActionsState()
        val add = rememberGlasmioMenuAnchorState()
        val more = rememberGlasmioMenuAnchorState()
        var adding by remember { mutableStateOf(false) }
        var options by remember { mutableStateOf(false) }
        val focused = remember { BringIntoViewRequester() }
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
            item("scopes", contentType = "scopes") {
                PocketSegmentedControl(
                    listOf(0 to s("环境线路", "Routes"), 1 to s("入口订阅", "Entries"), 2 to s("固定出口", "Exits")),
                    tab, { ui.select(it); list.requestScrollToItem(0) }, Modifier.fillMaxWidth()
                )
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
                        showTopSeparator = false, titleColor = GlasmioTheme.colors.destructive, onClick = ui::reload)
                }
            }
            if ((catalog == null || (tab == 0 && loadedWindows == null)) && readFailure.isEmpty()) item("loading", contentType = "loading") {
                GlasmioContentUnavailableView(GlasmioContentUnavailableConfiguration.loading(subtitle))
            }
            if (catalog != null && tab == 0 && loadedWindows != null) {
                if (windowModels.isEmpty()) item("empty", contentType = "empty") {
                    Empty(s("没有匹配的环境", "No matching spaces"), s("请创建环境或更改筛选条件", "Create a space or change filters"),
                        if (ui.filter != 0) s("清除筛选", "Reset filter") else s("查看环境", "Spaces")) {
                        if (ui.filter != 0) ui.select(0) else WorkspaceNavigation.selectPage(activity, AppHub.NETWORK, AppHub.ENVIRONMENTS)
                    }
                } else {
                    items(windowModels, key = { it.key }, contentType = { "window_card" }) { model ->
                        RouteCard(model, windowByKey, s, focused)
                    }
                }
            } else if (catalog != null && tab != 0 && readFailure.isEmpty()) {
                val empty = sourceModels.isEmpty() && (tab == 1 || exitModels.isEmpty())
                if (empty) item("empty", contentType = "empty") {
                    if (tab == 1) Empty(s("暂无入口订阅", "No entry subscriptions"),
                        s("支持 Clash、Mihomo 与本地节点", "Supports Clash, Mihomo and local nodes"),
                        s("＋ 导入订阅", "＋ Import")) { import() }
                    else Empty(s("暂无固定出口", "No fixed exits"), s("仅入口线路无需指定固定出口", "Single-hop routes need no exit"),
                        s("＋ 添加固定出口", "＋ Add exit")) { sheets.addExit() }
                }
                items(sourceModels, key = { it.key }, contentType = { "source" }) { Source(it, sourceByKey, swipes, s) }
                if (tab == 2) items(exitModels, key = { it.key }, contentType = { "exit" }) { Exit(it, exitByKey, swipes, s) }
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
        render(spec)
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
        windowByKey: Map<String, Pair<JSONObject, WindowNetworkState>>,
        s: WorkspaceStrings,
        focused: BringIntoViewRequester,
    ) {
        val colors = LocalGlassColors.current
        val dark = colors.isDark
        val insetShape = remember { ContinuousRoundedRectangle(12.dp) }
        val insetBg = if (dark) Color(0xFF26262B) else colors.groupedBackground
        val insetBorder = if (dark) Color(0xFF3A3A40) else Color.Transparent
        val hairline = if (dark) Color.White.copy(alpha = 0.08f) else colors.separator.copy(alpha = 0.55f)
        val measure: () -> Unit = { windowByKey[model.key]?.second?.let { sheets.operate(it, "measure") } ?: Unit }
        val edit: () -> Unit = { windowByKey[model.key]?.first?.let(ui::edit) }
        val details: () -> Unit = { windowByKey[model.key]?.first?.let(sheets::details) }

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
        sourceByKey: Map<String, JSONObject>,
        swipes: GlasmioSwipeActionsState,
        s: WorkspaceStrings,
    ) {
        val problem = failures[model.attemptKey] ?: model.cachedProblem
        val refreshOne: () -> Unit = { sourceByKey[model.key]?.let { refresh(listOf(it)) } }
        val action = if (model.local) null else GlasmioSwipeActionsConfiguration(listOf(
            GlasmioContextualAction(title = s("刷新", "Refresh"), systemName = "arrow.clockwise",
                backgroundColor = LocalGlassColors.current.accent, handler = refreshOne)))
        GlasmioGroupedList(Modifier.pocketReduceBorder(PocketGroupedShape)) {
            GlasmioListSwipeActions(state = swipes, leadingSwipeActions = action,
                trailingSwipeActions = GlasmioSwipeActionsConfiguration(buildList {
                    if (!model.local) add(GlasmioContextualAction(title = s("编辑", "Edit"), systemName = "slider.horizontal.3") {
                        sourceByKey[model.key]?.let { sheets.subscriptionForm(model.role, it) }
                    })
                    add(GlasmioContextualAction(title = s("删除", "Delete"), systemName = "trash",
                        style = GlasmioContextualActionStyle.Destructive) {
                        sourceByKey[model.key]?.let { sheets.delete(it, model.role) }
                    })
                }, performsFirstActionWithFullSwipe = false)
            ) {
                GlasmioListRow(titleContent = { Name(model.name) },
                    subtitleContent = {
                        Column {
                            Caption(model.subtitle)
                            if (!problem.isNullOrBlank()) Text(problem, style = IosTypography.footnote, color = GlasmioTheme.colors.destructive)
                        }
                    },
                    trailing = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SemanticStatusPill(model.badge, StatusTone.NEUTRAL, onClick = { sourceByKey[model.key]?.let(sheets::sourceDetails) })
                            if (loading[model.id] == true) GlasmioProgressIndicator(Modifier.padding(12.dp))
                            else if (!model.local) GlasmioIconButton(refreshOne) { SfIcon("arrow.clockwise", s("更新订阅", "Refresh subscription")) }
                        }
                    },
                    showTopSeparator = false, showDisclosure = false, onClick = { sourceByKey[model.key]?.let(sheets::browse) })
            }
        }
    }

    @Composable
    private fun Exit(
        model: NetworkExitUi,
        exitByKey: Map<String, JSONObject>,
        swipes: GlasmioSwipeActionsState,
        s: WorkspaceStrings,
    ) {
        val testingLabel = s("测速中", "Testing")
        val test: () -> Unit = {
            val exit = exitByKey[model.key]
            if (exit != null && probes[model.fingerprint] != testingLabel) {
                probes[model.fingerprint] = testingLabel
                sheets.testExit(exit) { probes[model.fingerprint] = it }
            }
        }
        val probeLabel = probes[model.fingerprint] ?: "SOCKS5"
        val probeTone = if (probeLabel == "SOCKS5" || probeLabel == testingLabel) StatusTone.NEUTRAL
            else latencyToneForText(probeLabel)
        GlasmioGroupedList(Modifier.pocketReduceBorder(PocketGroupedShape)) {
            GlasmioListSwipeActions(state = swipes,
                leadingSwipeActions = GlasmioSwipeActionsConfiguration(listOf(
                    GlasmioContextualAction(title = s("测试", "Test"), systemName = "network", backgroundColor = LocalGlassColors.current.accent, handler = test),
                    GlasmioContextualAction(title = s("分享", "Share"), systemName = "square.and.arrow.up") {
                        exitByKey[model.key]?.let { NetworkShareUi.manual(ui.a, it) }
                    }
                ), performsFirstActionWithFullSwipe = false),
                trailingSwipeActions = GlasmioSwipeActionsConfiguration(listOf(
                    GlasmioContextualAction(title = s("编辑", "Edit"), systemName = "slider.horizontal.3") {
                        exitByKey[model.key]?.let(sheets::exitForm)
                    },
                    GlasmioContextualAction(title = s("删除", "Delete"), systemName = "trash",
                        style = GlasmioContextualActionStyle.Destructive) {
                        exitByKey[model.key]?.let { sheets.delete(it, null) }
                    }
                ), performsFirstActionWithFullSwipe = false),
            ) {
                GlasmioListRow(titleContent = { Name(model.title) },
                    subtitleContent = { Caption(model.endpoint, true) },
                    trailing = { SemanticStatusPill(probeLabel, probeTone, onClick = test) },
                    showTopSeparator = false, showDisclosure = false, onClick = { exitByKey[model.key]?.let { sheets.exitDetails(it, test) } })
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
