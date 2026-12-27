package local.pocketchat

import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.glass.GlasmioBackdropHost
import io.github.neoruaa.glasmio.glass.render.Backdrop
import io.github.neoruaa.glasmio.scaffold.*
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.delay

/** Ctrl-K opens the visible workspace search. Native browser windows host the same search in
 * a transient sibling, without copying or recording the web page as a blur source. */
internal object PocketSearchLauncher {
    private class Binding(val view: View, val search: PocketSearchState)

    @Composable
    fun Bind(host: ThemedActivity, search: PocketSearchState) {
        val view = LocalView.current
        DisposableEffect(host, view, search) {
            val root = host.window.decorView
            val binding = Binding(view, search)
            root.setTag(R.id.workspace_search, binding)
            onDispose {
                if (root.getTag(R.id.workspace_search) === binding) root.setTag(R.id.workspace_search, null)
            }
        }
    }

    @JvmStatic fun show(host: ThemedActivity) {
        if (!AppLockManager.canPresentSheet(host)) return
        val bound = host.window.decorView.getTag(R.id.workspace_search) as? Binding
        if (bound != null && bound.view.isShown) {
            bound.search.open(if (host is WindowHomeActivity) bound.search.query.text else "")
            return
        }
        val overlay = ComposeView(host).apply { id = View.generateViewId() }
        val search = PocketSearchState()
        overlay.setContent {
            PocketGlassPalette {
                GlasmioBackdropHost(modifier = Modifier.fillMaxSize(), sampledColor = LocalGlassColors.current.groupedBackground) { source ->
                    var opened by remember { mutableStateOf(false) }
                    LaunchedEffect(Unit) { search.open(); opened = true }
                    PocketFloatingSearch(host, search, source) { transition ->
                        if (opened && !search.active && transition.settled && transition.progressState.value == 0f) {
                            LaunchedEffect(Unit) {
                                overlay.post {
                                    if (!search.active) (overlay.parent as? ViewGroup)?.removeView(overlay)
                                }
                            }
                        }
                    }
                }
            }
        }
        host.addContentView(overlay, ViewGroup.LayoutParams(-1, -1))
    }
}

@Stable
internal class PocketSearchState {
    var active by mutableStateOf(false)
        private set
    var origin by mutableStateOf<Rect?>(null)
        private set
    var query by mutableStateOf(TextFieldValue())
    var requestId by mutableLongStateOf(0L)
        private set
    fun invalidateResults() { requestId++; submit = null }
    var submit: (() -> Unit)? = null

    fun open(text: String = "", source: Rect? = null) {
        if (active) return
        invalidateResults()
        origin = source
        query = TextFieldValue(text, TextRange(text.length))
        active = true
    }
    fun dismiss() { invalidateResults(); active = false }
}

@Composable
internal fun PocketFloatingSearch(
    host: ThemedActivity, search: PocketSearchState, backdrop: Backdrop,
    content: @Composable (GlasmioSearchTransition) -> Unit,
) {
    val t = workspaceStrings()
    PocketSearchLauncher.Bind(host, search)
    val transition = rememberGlasmioSearchTransition(search.active)
    val showResults by remember(search, transition) {
        derivedStateOf { search.active || transition.progressState.value > 0f }
    }
    GlasmioFloatingSearch(
        active = search.active, query = search.query,
        onQueryChange = { if (it.text.length <= 200) { if(it.text != search.query.text) search.invalidateResults(); search.query = it } },
        onSearch = { if (search.active) search.submit?.invoke() }, onDismiss = search::dismiss,
        placeholder = t("搜索环境、记忆与命令", "Search spaces, memory & commands"),
        cancelLabel = t("取消", "Cancel"), backdrop = backdrop,
        transition = transition, sourceBoundsInWindow = search.origin,
        results = { padding ->
            if (showResults) MemoryResults(host, search, padding)
        },
    ) { content(transition) }
    BackHandler(search.active, search::dismiss)
}

@Composable
private fun MemoryResults(host: ThemedActivity, search: PocketSearchState, padding: PaddingValues) {
    val t = workspaceStrings()
    val query = search.query.text
    val kinds = remember { listOf("", "env", "bookmark", "history", "note") }
    val scopeItems = remember(t) {
        listOf(
            0 to t("全部", "All"),
            1 to t("环境", "Spaces"),
            2 to t("书签", "Saved"),
            3 to t("历史", "History"),
            4 to t("速记", "Notes"),
        )
    }
    var scope by remember { mutableIntStateOf(0) }
    val listState = rememberLazyListState()
    LaunchedEffect(scope) { listState.scrollToItem(0) }
    val session = remember(host) { PocketMemoryStore.Search(host) }
    DisposableEffect(session) { onDispose { session.close() } }
    val requestId = search.requestId
    val ticket = remember(query,scope,requestId) { SearchTicket(query,scope,requestId) }
    var hits by remember(query, scope, requestId) { mutableStateOf<List<PocketMemoryStore.Hit>?>(null) }
    var failure by remember(query, scope, requestId) { mutableStateOf(PocketRustCore.MemoryError.NONE) }
    LaunchedEffect(session, query, scope, requestId) {
        if (!search.active) return@LaunchedEffect
        if (query.isNotBlank()) delay(60L)
        session.query(query, kinds[scope].ifEmpty { null }) { rows, error ->
            if (search.active && ticket.current(search.query.text,scope,search.requestId)) {
                hits = rows
                failure = error
            }
        }
    }
    val commands = remember(host) { ActionSearchUi.commands(host).associateBy { it.item.id } }
    val items = remember(commands, t) {
        commands.values.map { if (t.english) englishCommand(it.item) else it.item }
    }
    val recent = remember(items) { ActionSearchPolicy.recent(AppSettings.get(host, ActionSearchUi.RECENTS, ""), items) }
    val matches = remember(query, scope, items) {
        if (scope == 0) ActionSearchPolicy.search(items, query, recent) else emptyList()
    }
    var note by remember { mutableStateOf<PocketMemoryStore.Hit?>(null) }
    GlasmioAlertDialog(
        visible = note != null, onDismissRequest = { note = null },
        title = note?.detail.orEmpty(), message = note?.title.orEmpty(),
        buttons = listOf(GlasmioAlertButtonSpec(t("完成", "Done"), { note = null })),
    )
    val results = hits
    fun execute(action: ActionSearchPolicy.Item) {
        if (!search.active || !ticket.current(search.query.text,scope,search.requestId)) return
        search.dismiss()
        AppSettings.put(host, ActionSearchUi.RECENTS, ActionSearchPolicy.remember(action.id, recent))
        commands.getValue(action.id).run.run()
    }
    fun open(hit: PocketMemoryStore.Hit) {
        if (!search.active || !ticket.current(search.query.text,scope,search.requestId)) return
        if (hit.kind == "note" && host !is WindowHomeActivity) note = hit
        else { search.dismiss(); hit.open(host) }
    }
    DisposableEffect(search, query, scope, requestId, matches, results) {
        search.submit = {
            if (ticket.current(search.query.text,scope,search.requestId)) {
                if (matches.isNotEmpty()) execute(matches.first())
                else results?.firstOrNull()?.let(::open)
            }
        }
        onDispose { search.submit = null }
    }
    val dir = LocalLayoutDirection.current
    val basePadding = glasmioHorizontalContentPadding(padding)
    val contentPadding = PaddingValues(
        start = basePadding.calculateStartPadding(dir) + 16.dp,
        top = basePadding.calculateTopPadding() + 12.dp,
        end = basePadding.calculateEndPadding(dir) + 16.dp,
        bottom = basePadding.calculateBottomPadding() + 20.dp,
    )
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize().consumeWindowInsets(padding),
        flingBehavior = rememberGlasmioFlingBehavior(), contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item("scopeHeader", contentType = "scopeHeader") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                PocketSegmentedControl(scopeItems, scope, { if (scope != it) { search.invalidateResults(); scope = it } }, Modifier.fillMaxWidth())
                if (scope == 0) {
                    val count = if (results.isNullOrEmpty()) {
                        t(host.getString(R.string.action_matches, matches.size,
                            if (query.isBlank() && recent.isNotEmpty()) " · 最近使用优先" else ""),
                            "${matches.size} commands")
                    } else t(host.getString(R.string.memory_matches, results.size, matches.size),
                        "${results.size} results · ${matches.size} commands")
                    Text(count, style = GlasmioTheme.textStyles.footnote.copy(fontFeatureSettings = "tnum"),
                        color = LocalGlassColors.current.secondaryContent,
                        modifier = Modifier.padding(horizontal = 20.dp))
                }
            }
        }
        if (matches.isNotEmpty()) item("commands", contentType = "commands") {
            val secondary = LocalGlassColors.current.secondaryContent
            Column {
                PocketSheetGroupTitle(t("快捷命令", "Commands"))
                PocketSheetGroupedList {
                    matches.forEachIndexed { index, action ->
                        GlasmioListRow(
                            titleContent = {
                                Text(action.label, style = IosTypography.body.copy(fontWeight = FontWeight.Medium),
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            },
                            subtitleContent = action.detail.takeIf { it.isNotEmpty() }?.let { detail ->
                                {
                                    Text(detail, style = IosTypography.footnote, color = secondary,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            },
                            systemName = commandSymbol(action.id),
                            showTopSeparator = index > 0, onClick = { execute(action) },
                        )
                    }
                }
            }
        }
        if (failure != PocketRustCore.MemoryError.NONE) item("failure") {
            Text(when (failure) {
                PocketRustCore.MemoryError.STORAGE_UNAVAILABLE -> t("记忆库正忙，请稍后重试", "Memory is busy. Try again shortly.")
                PocketRustCore.MemoryError.INVALID_INPUT -> t("请缩短搜索内容", "Try a shorter query.")
                else -> t("记忆库读取失败，请检查存储", "Could not read memory. Check storage.")
            })
        } else if (results == null) item("loading", contentType = "loading") {
            Text(t("正在检索…", "Searching…"), style = GlasmioTheme.textStyles.subheadline,
                color = LocalGlassColors.current.secondaryContent)
        } else if (results.isEmpty() && matches.isEmpty()) item("empty", contentType = "empty") {
            GlasmioContentUnavailableView(GlasmioContentUnavailableConfiguration.search(
                t("没有匹配的记录", "No results"), t("换个关键词试试", "Try another search.")))
        } else if (results.isNotEmpty()) item("memoryResults", contentType = "memoryResults") {
            val secondary = LocalGlassColors.current.secondaryContent
            Column {
                PocketSheetGroupTitle(t("记忆与记录", "Memory & records"))
                PocketSheetGroupedList {
                    results.forEachIndexed { index, hit ->
                        val symbol = when (hit.kind) {
                            "bookmark" -> "bookmark"
                            "history" -> "clock"
                            "note" -> "text.pad.header"
                            else -> "square.3.layers.3d"
                        }
                        GlasmioListRow(
                            titleContent = {
                                Text(hit.title, style = IosTypography.body.copy(fontWeight = FontWeight.Medium),
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            },
                            subtitleContent = hit.detail.takeIf { it.isNotEmpty() }?.let { detail ->
                                {
                                    Text(detail, style = IosTypography.footnote, color = secondary,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            },
                            systemName = symbol,
                            showTopSeparator = index > 0, onClick = { open(hit) },
                        )
                    }
                }
            }
        }
    }
}

private fun commandSymbol(id: String): String = when (id) {
    "switch" -> "arrow.left.arrow.right"
    "tabs" -> "square.on.square"
    "vault" -> "lock.shield"
    "cookies" -> "cylinder.split.1x2"
    "network" -> "network"
    "dns" -> "shield.checkered"
    "fingerprint" -> "touchid"
    "chat" -> "safari"
    "edit" -> "slider.horizontal.3"
    "environments" -> "square.stack.3d.up"
    "downloads" -> "arrow.down.circle"
    "settings" -> "gearshape"
    "backup" -> "externaldrive"
    "updates" -> "arrow.clockwise"
    "feedback" -> "exclamationmark.bubble"
    else -> "command"
}

private fun englishCommand(item: ActionSearchPolicy.Item): ActionSearchPolicy.Item {
    val (title, detail) = when (item.id) {
        "switch" -> "Switch spaces" to "Open another isolated space"
        "tabs" -> "Tabs" to "View, switch or manage tabs"
        "vault" -> "Passwords and 2FA" to "Accounts and one-time codes in this space"
        "cookies" -> "Import and export cookies" to "Manage cookies in this space"
        "network" -> "Network settings" to "Manage proxies and routes for this space"
        "dns" -> "DNS protection and DoH" to "Check the current DNS and DoH settings"
        "fingerprint" -> "Chromium fingerprint" to "Check and adjust fingerprint settings"
        "chat" -> "Return to browser" to "Resume browsing in this space"
        "edit" -> "Edit space" to "Name, group and browser preferences"
        "environments" -> "Manage spaces" to "Switch spaces or manage their accounts"
        "downloads" -> "Downloads" to "Find files and filter by space"
        "settings" -> "App settings" to "Startup, appearance and notifications"
        "backup" -> "Space backups" to "Export or restore an encrypted backup"
        "updates" -> "Check for updates" to "View versions and release channels"
        "feedback" -> "Feedback" to "Report an issue or suggest a feature"
        else -> return item
    }
    return ActionSearchPolicy.Item(item.id, title, detail, item.label + " " + item.detail + " " + item.aliases)
}
