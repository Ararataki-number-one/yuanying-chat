package local.pocketchat

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.glass.render.Backdrop
import io.github.neoruaa.glasmio.scaffold.*
import io.github.neoruaa.glasmio.ui.*

@Stable
internal class PocketSearchState {
    var active by mutableStateOf(false)
        private set
    var bounds by mutableStateOf<Rect?>(null)
    var origin by mutableStateOf<Rect?>(null)
        private set
    var query by mutableStateOf(TextFieldValue())

    fun open(text: String = "", source: Rect? = bounds) {
        if (active) return
        origin = source
        query = TextFieldValue(text, TextRange(text.length))
        active = true
    }
    fun dismiss() { active = false }
}

@Composable
internal fun PocketFloatingSearch(
    host: ThemedActivity, search: PocketSearchState, backdrop: Backdrop,
    content: @Composable (GlasmioSearchTransition) -> Unit,
) {
    val t = workspaceStrings()
    val transition = rememberGlasmioSearchTransition(search.active)
    GlasmioFloatingSearch(
        active = search.active, query = search.query,
        onQueryChange = { if (it.text.length <= 200) search.query = it },
        onSearch = {}, onDismiss = search::dismiss,
        placeholder = t("搜索记忆与命令", "Search memory & commands"),
        cancelLabel = t("取消", "Cancel"), backdrop = backdrop,
        transition = transition, sourceBoundsInWindow = search.origin,
        results = { padding ->
            if (search.active || transition.progressState.value > 0f)
                MemoryResults(host, search.query.text, padding, search::dismiss)
        },
    ) { content(transition) }
    BackHandler(search.active, search::dismiss)
}

@Composable
private fun MemoryResults(host: ThemedActivity, query: String, padding: PaddingValues, close: () -> Unit) {
    val t = workspaceStrings()
    val kinds = listOf("", "env", "bookmark", "history", "note")
    val labels = listOf(t("全部", "All"), t("环境", "Spaces"), t("书签", "Saved"),
        t("历史", "History"), t("速记", "Notes"))
    var scope by remember { mutableIntStateOf(0) }
    val session = remember(host) { PocketMemoryStore.Search(host) }
    DisposableEffect(session) { onDispose { session.close() } }
    var hits by remember(query, scope) { mutableStateOf<List<PocketMemoryStore.Hit>?>(null) }
    LaunchedEffect(session, query, scope) {
        session.query(query, kinds[scope].ifEmpty { null }) { hits = it }
    }
    val commands = remember(host) { ActionSearchUi.commands(host).associateBy { it.item.id } }
    val items = remember(commands) { commands.values.map { it.item } }
    val recent = remember(items) { ActionSearchPolicy.recent(AppSettings.get(host, ActionSearchUi.RECENTS, ""), items) }
    val matches = remember(query, scope) {
        if (scope == 0) ActionSearchPolicy.search(items, query, recent) else emptyList()
    }
    var note by remember { mutableStateOf<PocketMemoryStore.Hit?>(null) }
    GlasmioAlertDialog(
        visible = note != null, onDismissRequest = { note = null },
        title = note?.detail.orEmpty(), message = note?.title.orEmpty(),
        buttons = listOf(GlasmioAlertButtonSpec(t("完成", "Done"), { note = null })),
    )
    val results = hits
    key(query, scope) {
        LazyColumn(
            modifier = Modifier.fillMaxSize().glasmioHorizontalEdgeToEdge().consumeWindowInsets(padding),
            flingBehavior = rememberGlasmioFlingBehavior(), contentPadding = glasmioHorizontalContentPadding(padding),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                GlasmioSegmentedControl(labels.mapIndexed { i, label -> i to label }, scope,
                    { scope = it }, Modifier.fillMaxWidth())
            }
            if (matches.isNotEmpty()) item {
                GlasmioGroupedList {
                    matches.forEachIndexed { index, action ->
                        GlasmioListRow(action.label, subtitle = action.detail, systemName = "command",
                            showTopSeparator = index > 0, onClick = {
                                close()
                                AppSettings.put(host, ActionSearchUi.RECENTS, ActionSearchPolicy.remember(action.id, recent))
                                commands.getValue(action.id).run.run()
                            })
                    }
                }
            }
            if (results == null) item { Text(t("正在检索…", "Searching…"), color = LocalGlassColors.current.secondaryContent) }
            else if (results.isEmpty() && matches.isEmpty()) item {
                GlasmioContentUnavailableView(GlasmioContentUnavailableConfiguration.search(
                    t("没有匹配的记录", "No results"), t("换个关键词试试", "Try another search.")))
            }
            else items(results, key = { it.id }) { hit ->
                val symbol = when (hit.kind) {
                    "bookmark" -> "bookmark"
                    "history" -> "clock"
                    "note" -> "text.pad.header"
                    else -> "square.stack.3d.up"
                }
                GlasmioGroupedList {
                    GlasmioListRow(hit.title, subtitle = hit.detail.ifEmpty { null }, systemName = symbol,
                        showTopSeparator = false, onClick = {
                            if (hit.kind == "note" && host !is WindowHomeActivity) note = hit
                            else { close(); hit.open(host) }
                        })
                }
            }
        }
    }
}
