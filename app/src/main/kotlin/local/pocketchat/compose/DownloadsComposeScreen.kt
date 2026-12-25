package local.pocketchat

import android.database.ContentObserver
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import com.kyant.capsule.ContinuousRoundedRectangle
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.glass.glasmioMenuAnchor
import io.github.neoruaa.glasmio.glass.rememberGlasmioMenuAnchorState
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.scaffold.*
import io.github.neoruaa.glasmio.ui.*
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private enum class DownloadTimeBucket { ACTIVE, TODAY, THIS_WEEK, EARLIER }

@Immutable
private data class DownloadRowUi(
    val key: String,
    val name: String,
    val metadata: String,
    val state: String,
    val saved: Boolean,
    val kind: Int,
    val timeMs: Long,
    val bucket: DownloadTimeBucket,
    val selectable: Boolean,
    val picked: Boolean,
    val iconSymbol: String,
    val controllable: Boolean,
    val paused: Boolean,
    val total: Long,
    val received: Long,
    val busy: Boolean,
    val stale: Boolean,
    val progressText: String,
    val reason: String,
)

@Immutable
private data class DownloadTimeGroup(
    val key: String,
    val title: String,
    val rows: List<DownloadRowUi>,
)

private fun Modifier.fullBleedHorizontal(bleed: Dp): Modifier = this.layout { measurable, constraints ->
    val bleedPx = bleed.roundToPx()
    val expandedMax = if (constraints.hasBoundedWidth) constraints.maxWidth + bleedPx * 2 else constraints.maxWidth
    val placeable = measurable.measure(constraints.copy(minWidth = expandedMax, maxWidth = expandedMax))
    layout(constraints.maxWidth, placeable.height) {
        placeable.placeRelative(-bleedPx, 0)
    }
}

/** One bounded display request per visible host. All library, verification and deletion I/O stays off main. */
internal class DownloadsComposeScreen(private val host: ThemedActivity, private val actions: SavedFileActions, state: Bundle?) {
    private val prefs = Profiles.global(host).getSharedPreferences("download-discovery", 0)
    private var query by mutableStateOf(DownloadQuery(
        prefs.getString("query", ""), prefs.getString("owner", ""),
        prefs.getInt("kind", 0), prefs.getInt("sort", 0)
    ))
    private var filter by mutableIntStateOf((state?.getInt("filter") ?: 0).coerceIn(0, 3))
    private var searchOpen by mutableStateOf(query.text.isNotEmpty())
    private var anchor = state?.getString("downloadAnchor").orEmpty()
    private var viewed = ""
    private var page by mutableStateOf<DownloadDisplayCache.Page?>(null)
    private var notice by mutableStateOf("")
    private var readFailed by mutableStateOf(false)
    private var navigation by mutableIntStateOf(0)
    private val collection = DownloadCollectionSession.get(host).files
    private var collecting by mutableStateOf(state?.getBoolean("downloadCollecting") ?: false)
    private var selected by mutableStateOf(emptySet<String>())
    private var refreshing by mutableStateOf(false)
    private var deletion by mutableStateOf(emptyList<JSONObject>())
    private var cancellation by mutableStateOf<JSONObject?>(null)

    private val main = Handler(Looper.getMainLooper())
    private val reads = DownloadReadGate()
    private val scope = DownloadDisplayCache.Scope()
    private var epoch = 0L
    private var watch: SavedDownloadMetadata.Watch? = null
    private val delayedSearch = Runnable { refresh() }
    private val tick = Runnable {
        if (watch == null) return@Runnable
        refresh()
    }
    private val changes = object : ContentObserver(main) {
        override fun onChange(selfChange: Boolean) {
            DownloadLibraryChanges.revision.incrementAndGet()
            refresh()
        }
    }

    init {
        if (state != null) {
            runCatching { collection.restore(JSONArray(state.getString("downloadCollection", "[]"))) }
                .onFailure { collection.clear() }
        }
        syncSelection()
    }

    fun view() = ComposeView(host).apply {
        setContent { PocketGlasmioTheme { PocketGlasmioScaffold(page(rememberLazyListState())) } }
    }

    fun save(out: Bundle) {
        out.putInt("filter", filter)
        out.putString("downloadAnchor", anchor)
        out.putString("downloadCollection", collection.snapshot().toString())
        out.putBoolean("downloadCollecting", collecting)
    }

    fun resume() {
        if (watch != null) return
        syncSelection()
        host.contentResolver.registerContentObserver(DownloadLibraryChanges.uri(host), false, changes)
        watch = SavedDownloadMetadata.watch(host)
        DownloadLibraryChanges.revision.incrementAndGet()
        main.removeCallbacks(tick)
        refresh()
    }

    fun pause() {
        if (watch == null) return
        host.contentResolver.unregisterContentObserver(changes)
        main.removeCallbacksAndMessages(null)
        watch?.close()
        refreshing = false
        watch = null
        epoch++
        scope.invalidate()
    }

    fun close() = pause()

    fun problem(value: String) {
        notice = value
    }

    fun refresh() {
        if (watch == null || !reads.begin(epoch, DownloadLibraryChanges.revision.get())) return
        val ticket = epoch
        fun complete() {
            reads.complete()
            if (watch != null && reads.replay(epoch)) refresh() else refreshing = false
        }
        DownloadDisplayCache.request(host, filter, anchor, viewed, query, scope, { result ->
            if (ticket == epoch && result.currentFormat()) {
                page = result
                anchor = result.window.rows.optJSONObject(0)?.let(DownloadListPolicy::key).orEmpty()
                readFailed = false
                var hasActive = false
                for (i in 0 until result.window.rows.length()) {
                    val row = result.window.rows.optJSONObject(i) ?: continue
                    if (DownloadListPolicy.busy(row.optString("state"))) {
                        hasActive = true
                        break
                    }
                }
                main.removeCallbacks(tick)
                if (hasActive && watch != null) main.postDelayed(tick, 2000)
            }
            complete()
        }, {
            if (ticket == epoch) readFailed = true
            complete()
        })
    }

    private fun navigate(target: String = "", debounce: Boolean = false) {
        anchor = target
        viewed = ""
        epoch++
        scope.invalidate()
        navigation++
        page = null
        main.removeCallbacks(delayedSearch)
        if (debounce) main.postDelayed(delayedSearch, 200) else refresh()
    }

    private fun change(next: DownloadQuery, debounce: Boolean = false) {
        query = next
        prefs.edit {
            putString("query", next.text)
            putString("owner", next.owner)
            putInt("kind", next.kind)
            putInt("sort", next.sort)
        }
        navigate(debounce = debounce)
    }

    private fun syncSelection() {
        selected = collection.selected.keys.toSet()
    }

    private fun clearSelection() {
        collection.clear()
        collecting = false
        syncSelection()
    }

    private fun toggle(row: JSONObject) {
        if (actions.busy) return
        if (!collection.toggle(row)) {
            val s = WorkspaceStrings(AppLanguage.english(host))
            problem(s("最多选择 ${DownloadCollection.LIMIT} 个已保存文件，同一文件只能选择一次。",
                "Select up to ${DownloadCollection.LIMIT} saved files. Each file can be selected once."))
        }
        syncSelection()
    }

    private fun useFile(row: JSONObject, open: (JSONObject) -> Unit) {
        if (actions.busy || actions.closed || actions.exporting != null) return
        actions.worker.execute {
            val saved = runCatching { DownloadLibrary.get(host).saved(row) }.getOrNull()
            main.post {
                if (watch != null && !actions.closed && !actions.busy && actions.exporting == null) {
                    if (saved == null) {
                        val s = WorkspaceStrings(AppLanguage.english(host))
                        problem(s("下载记录已变化，请重新选择。", "Download record changed. Please select again."))
                    } else open(saved)
                }
            }
        }
    }

    private fun reload() {
        if (watch == null) return
        refreshing = true
        DownloadLibraryChanges.revision.incrementAndGet()
        refresh()
    }

    private fun deleteSelection(rows: List<JSONObject>, s: WorkspaceStrings) {
        if (rows.isEmpty() || actions.closed || actions.busy || actions.exporting != null) return
        actions.busy = true
        actions.worker.execute {
            val failed = rows.filter {
                actions.closed || runCatching { SavedFileDeletion.remove(host, it) }.isFailure
            }
            actions.main.post {
                actions.busy = false
                if (!actions.closed) {
                    collection.clear()
                    failed.forEach { collection.toggle(it) }
                    collecting = failed.isNotEmpty()
                    syncSelection()
                    notice = if (failed.isEmpty()) "" else s("部分删除失败，已保留选择。", "Some files could not be deleted and remain selected.")
                    refresh()
                }
            }
        }
    }

    @Composable
    fun page(list: LazyListState): PocketPage {
        val s = workspaceStrings()
        val result = page
        val window = result?.window
        var activeCount by remember { mutableIntStateOf(0) }
        LaunchedEffect(result?.revision) {
            activeCount = withContext(Dispatchers.IO) {
                runCatching { DownloadLibrary.get(host).activeCount() }.getOrDefault(0)
            }
        }
        val files = remember(window) {
            if (window == null) emptyList() else (0 until window.rows.length())
                .mapNotNull { window.rows.optJSONObject(it) }.distinctBy(DownloadListPolicy::key)
        }
        val (rowModels, rowByKey) = remember(result, files, s, collecting, selected) {
            if (result == null) return@remember emptyList<DownloadRowUi>() to emptyMap<String, JSONObject>()
            val now = System.currentTimeMillis()
            val cal = Calendar.getInstance().apply {
                timeInMillis = now
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val startOfToday = cal.timeInMillis
            val startOfWeek = startOfToday - 6L * 86_400_000L
            val todayFmt = SimpleDateFormat("HH:mm", Locale.US)
            val olderFmt = SimpleDateFormat("MM/dd HH:mm", Locale.US)
            val map = HashMap<String, JSONObject>(files.size)
            val models = files.map { row ->
                val key = DownloadListPolicy.key(row)
                map[key] = row
                val state = row.optString("state")
                val saved = state == "saved"
                val kind = DownloadQuery.kind(row)
                val timeMs = row.optLong("time").takeIf { it > 0L }
                    ?: row.optLong("updated").takeIf { it > 0L }
                    ?: row.optLong("savedAt").takeIf { it > 0L }
                    ?: row.optLong("created")
                val isBusyState = DownloadListPolicy.busy(state)
                val bucket = when {
                    !saved && isBusyState -> DownloadTimeBucket.ACTIVE
                    timeMs >= startOfToday -> DownloadTimeBucket.TODAY
                    timeMs >= startOfWeek -> DownloadTimeBucket.THIS_WEEK
                    else -> DownloadTimeBucket.EARLIER
                }
                val selectable = collecting && DownloadCollection.eligible(row)
                val picked = selected.contains(DownloadCollection.key(row))
                val time = when {
                    timeMs >= startOfToday -> todayFmt.format(Date(timeMs))
                    timeMs > 0L -> olderFmt.format(Date(timeMs))
                    else -> result.times[key].orEmpty().removePrefix("保存于 ").removePrefix("开始于 ")
                }
                val detail = if (saved) DownloadTasks.amount(DownloadMetadataValues.bytes(row)) else taskLabel(s, row)
                val metadata = listOf(detail, result.environmentLabels[key].orEmpty(), time)
                    .filter { it.isNotBlank() }.joinToString(" · ")
                val iconSymbol = when {
                    !saved && isBusyState -> "arrow.down.circle.fill"
                    !saved -> "xmark.circle"
                    kind == 2 -> "photo.fill"
                    kind == 3 -> "film.fill"
                    kind == 4 -> "archivebox.fill"
                    kind == 5 -> "app.badge"
                    else -> "text.document.fill"
                }
                val paused = row.optBoolean("paused")
                val busy = isBusyState && !paused
                val updated = row.optLong("updated")
                val stale = busy && updated > 0 && now - updated > 15000
                val speed = row.optLong("speed")
                val rate = if (state == "downloading" && busy && !stale && speed > 0) " · ${DownloadTasks.amount(speed)}/s" else ""
                DownloadRowUi(
                    key = key,
                    name = DownloadMetadataValues.name(row),
                    metadata = metadata,
                    state = state,
                    saved = saved,
                    kind = kind,
                    timeMs = timeMs,
                    bucket = bucket,
                    selectable = selectable,
                    picked = picked,
                    iconSymbol = iconSymbol,
                    controllable = DownloadTaskControls.supported(row),
                    paused = paused,
                    total = row.optLong("total", -1),
                    received = row.optLong("received"),
                    busy = busy,
                    stale = stale,
                    progressText = if (saved) "" else DownloadTasks.progress(row) + rate,
                    reason = if (saved) "" else row.optString("reason"),
                )
            }
            models to map
        }
        val groupedSections = remember(rowModels, query.sort, s) {
            if (rowModels.isEmpty()) emptyList()
            else if (query.sort >= 2) {
                listOf(DownloadTimeGroup("sorted", "", rowModels))
            } else {
                val buckets = LinkedHashMap<DownloadTimeBucket, MutableList<DownloadRowUi>>()
                for (row in rowModels) {
                    buckets.getOrPut(row.bucket) { mutableListOf() }.add(row)
                }
                buckets.map { (bucket, items) ->
                    val title = when (bucket) {
                        DownloadTimeBucket.ACTIVE -> s("正在下载", "Active")
                        DownloadTimeBucket.TODAY -> s("今天", "Today")
                        DownloadTimeBucket.THIS_WEEK -> s("本周", "This week")
                        DownloadTimeBucket.EARLIER -> s("更早", "Earlier")
                    }
                    DownloadTimeGroup("group:${bucket.name}", title, items)
                }
            }
        }
        val swipe = rememberGlasmioSwipeActionsState()
        var review by remember { mutableStateOf(false) }
        BackHandler(enabled = collecting) { clearSelection() }
        BackHandler(enabled = !collecting && searchOpen && query.text.isEmpty()) { searchOpen = false }
        LaunchedEffect(navigation) {
            if (navigation > 0) { list.requestScrollToItem(0); navigation = 0 }
        }
        LaunchedEffect(list, files) {
            val keys = files.mapTo(mutableSetOf(), DownloadListPolicy::key)
            snapshotFlow { list.layoutInfo.visibleItemsInfo.firstOrNull { it.key in keys }?.key }
                .collect { viewed = it as? String ?: "" }
        }
        val summary = when {
            collecting -> s("已选 ${selected.size} 个文件", "${selected.size} selected")
            readFailed -> s("刷新失败", "Unable to refresh")
            window == null -> s("读取中…", "Loading…")
            window.total > files.size -> "${window.start + 1}–${window.start + files.size} / ${window.total}"
            else -> s("${window.total} 个项目", if (window.total == 1) "1 item" else "${window.total} items")
        }
        val searchActive = searchOpen || query.text.isNotEmpty()
        val spec = PocketPage(
            host, AppHub.DOWNLOADS, s("下载", "Downloads"), subtitle = summary, listState = list,
            refreshing = refreshing, onRefresh = ::reload,
            actions = listOf(
                GlasmioHeaderAction(
                    key = "magnifyingglass",
                    visualKey = if (searchActive) "magnifyingglass_active" else "magnifyingglass",
                    contentDescription = s("搜索下载", "Search downloads"),
                    onClick = {
                        if (searchOpen && query.text.isEmpty()) searchOpen = false else searchOpen = true
                    },
                ) {
                    val headerColors = LocalGlassColors.current
                    SfIcon(
                        "magnifyingglass",
                        null,
                        tint = if (searchActive) headerColors.accent else headerColors.content,
                    )
                },
                headerIcon("folder", s("保存位置", "Folder")) { DesignDownloads.folder(host) },
                headerIcon(if (collecting) "checkmark.circle.fill" else "checklist",
                    if (collecting) s("完成", "Done") else s("多选", "Select")) {
                    if (collecting) clearSelection() else collecting = true
                }
            )
        ) { wide ->
            // 1. Expandable Inline Search Bar (hidden by default with zero phantom spacing)
            if (searchOpen || query.text.isNotEmpty()) {
                item("inlineSearch", contentType = "inlineSearch") {
                    InlineSearchBar(s)
                }
            }
            // 2. Single-Row Edge-to-Edge Quick File-Type & Status Filter Chips
            item("filterStrip", contentType = "filterStrip") {
                QuickFilterStrip(s, result, activeCount, wide)
            }
            if (collecting) item("selectionBar", contentType = "selectionBar") { SelectionBar(s, files) { review = true } }
            if (notice.isNotEmpty()) item("notice", contentType = "notice") {
                GlasmioGroupedList(Modifier.pocketReduceBorder(PocketGroupedShape)) {
                    GlasmioListRow(notice, titleColor = GlasmioTheme.colors.destructive,
                        onClick = { notice = "" }, showTopSeparator = false, showDisclosure = false)
                }
            }
            if (readFailed) item("retry", contentType = "retry") {
                GlasmioButton(onClick = ::reload) { Text(s("刷新失败，点击重试", "Refresh failed. Retry")) }
            }
            val stored = result?.update?.getLong("packageStoredBytes") ?: 0L
            if (stored > 0 || result?.update?.getBoolean("packageDeleteRetry") == true) item("updatePackage", contentType = "updatePackage") {
                GlasmioGroupedList(Modifier.pocketReduceBorder(PocketGroupedShape)) {
                    GlasmioListRow(
                        s("管理更新安装包", "Manage update package"), systemName = "app.badge",
                        detail = DownloadTasks.amount(stored), showTopSeparator = false, onClick = { AppUpdates.open(host) }
                    )
                }
            }
            if (result != null && window != null) {
                if (window.total == 0) item("empty", contentType = "empty") {
                    val restricted = query.restricted() || filter != 0
                    Box(
                        Modifier.fillMaxWidth().fillParentMaxHeight(0.72f),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(Modifier.widthIn(max = 320.dp)) {
                            GlasmioContentUnavailableView(
                                GlasmioContentUnavailableConfiguration.empty(
                                    if (restricted) s("没有匹配的下载", "No matching downloads") else s("还没有下载", "No downloads"),
                                    if (restricted) s("试试其他关键词\n或切换上方筛选标签", "Try another keyword\nor clear filters.")
                                    else s("在浏览器中下载的安装包、文档与图片\n会按时间自动归类", "Downloaded APKs, docs, and media\nare grouped by date automatically."),
                                    systemName = "arrow.down.circle"
                                ).let { cfg ->
                                    if (restricted) cfg.copy(button = GlasmioContentUnavailableAction(s("清除筛选", "Reset filters")) {
                                        filter = 0
                                        searchOpen = false
                                        change(DownloadQuery.all())
                                    }) else cfg
                                },
                                Modifier.fillMaxWidth(),
                            )
                        }
                    }
                } else {
                    if (window.newer) item("first", contentType = "first") { SmallAction(s("回到第一条", "First")) { navigate() } }
                    items(groupedSections, key = { it.key }, contentType = { "downloadGroup" }) { group ->
                        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            if (group.title.isNotBlank()) {
                                PocketSectionTitle(group.title)
                            }
                            GlasmioGroupedList(Modifier.pocketReduceBorder(PocketGroupedShape)) {
                                group.rows.forEachIndexed { idx, model ->
                                    FileRowItem(s, model, rowByKey, swipe, showTopSeparator = idx > 0)
                                }
                            }
                        }
                    }
                    if (window.previous.isNotEmpty() || window.next.isNotEmpty()) item("pager", contentType = "pager") {
                        ScrollingActions {
                            if (window.previous.isNotEmpty()) SmallAction(s("上一页", "Previous")) { navigate(window.previous) }
                            if (window.next.isNotEmpty()) SmallAction(s("下一页", "Next")) { navigate(window.next) }
                        }
                    }
                }
            } else if (!readFailed) item("loading", contentType = "loading") {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    GlasmioProgressIndicator()
                }
            }
        }
        SelectionReview(s, review) { review = false }
        Confirmations(s)
        return spec
    }

    @Composable
    private fun InlineSearchBar(s: WorkspaceStrings) {
        var active by remember { mutableStateOf(false) }
        var text by remember { mutableStateOf(TextFieldValue(query.text)) }
        LaunchedEffect(query.text) {
            if (query.text != text.text) text = TextFieldValue(query.text)
        }
        val focus = LocalFocusManager.current
        val colors = LocalGlassColors.current
        val controlBorder = pocketControlBorder(colors)
        val searchColors = if (!colors.isDark && !AppAppearance.warm()) {
            colors.copy(secondaryContent = Color(0xFF525258), tertiaryContent = Color(0xFF5C5C62))
        } else colors
        fun close() {
            active = false
            focus.clearFocus()
            if (text.text.isNotEmpty()) {
                text = TextFieldValue()
                change(query.text(""))
            }
            searchOpen = false
        }
        BackHandler(active, ::close)
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                Modifier
                    .weight(1f)
                    .clip(CircleShape)
                    .border(0.75.dp, controlBorder, CircleShape),
            ) {
                CompositionLocalProvider(LocalGlassColors provides searchColors) {
                    GlasmioSearchBar(
                        query = text,
                        onQueryChange = {
                            text = if (it.text.length <= 200) it else it.copy(text = it.text.take(200))
                            if (text.text != query.text) change(query.text(text.text), debounce = true)
                        },
                        active = active,
                        onActiveChange = { active = it },
                        onClose = ::close,
                        onSearch = { active = false; focus.clearFocus() },
                        placeholder = s("搜索文件名、类型或环境", "Search files, types, or spaces"),
                        closeContentDescription = s("关闭搜索", "Close search"),
                        controlHeight = 42.dp,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            Box(
                Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(colors.elevatedBackground)
                    .border(0.75.dp, controlBorder, CircleShape)
                    .clickable(role = Role.Button, onClick = ::close)
                    .semantics { contentDescription = s("收起搜索", "Dismiss search") },
                contentAlignment = Alignment.Center,
            ) {
                SfIcon("xmark", null, size = 14.dp, tint = colors.content)
            }
        }
    }

    @Composable
    private fun QuickFilterStrip(
        s: WorkspaceStrings,
        result: DownloadDisplayCache.Page?,
        activeCount: Int,
        wide: Boolean,
    ) {
        val colors = LocalGlassColors.current
        val dark = colors.isDark
        val haptics = LocalHapticFeedback.current
        val (activeBg, activeInk) = pocketPrimaryCtaColors()
        val inactiveBg = if (dark) Color(0xFF252529) else colors.elevatedBackground
        val hairline = if (dark) Color(0xFF3A3A40) else colors.subtleStroke.copy(alpha = 0.6f)
        var filterMenuOpen by remember { mutableStateOf(false) }
        val anchor = rememberGlasmioMenuAnchorState()
        val extraFilterActive = query.owner.isNotEmpty() || query.sort != 0 || query.kind == 6

        fun selectPreset(nextFilter: Int, nextKind: Int) {
            if (filter == nextFilter && query.kind == nextKind) return
            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            filter = nextFilter
            if (query.kind != nextKind) change(query.kind(nextKind)) else navigate()
        }

        val rowModifier = if (!wide) {
            Modifier.fillMaxWidth().fullBleedHorizontal(16.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp)
        } else {
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
        }

        Row(
            rowModifier,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            @Composable
            fun QuickChip(
                label: String,
                selected: Boolean,
                leadingIcon: String? = null,
                modifier: Modifier = Modifier,
                onClick: () -> Unit,
            ) {
                Row(
                    modifier
                        .height(34.dp)
                        .clip(CircleShape)
                        .background(if (selected) activeBg else inactiveBg)
                        .border(0.5.dp, if (selected) Color.Transparent else hairline, CircleShape)
                        .clickable(role = Role.Tab, onClick = onClick)
                        .semantics { this.selected = selected }
                        .padding(horizontal = 13.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    if (leadingIcon != null) {
                        SfIcon(
                            leadingIcon,
                            null,
                            size = 12.5.dp,
                            tint = if (selected) activeInk else colors.content,
                        )
                    }
                    Text(
                        label,
                        fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) activeInk else colors.content,
                        maxLines = 1,
                    )
                }
            }

            QuickChip(s("全部", "All"), filter == 0 && query.kind == 0) { selectPreset(0, 0) }
            QuickChip(
                label = if (activeCount > 0) s("进行中 ($activeCount)", "Active ($activeCount)") else s("进行中", "Active"),
                selected = filter == 1,
            ) { selectPreset(1, 0) }
            QuickChip(s("安装包", "APKs"), filter == 0 && query.kind == 5) { selectPreset(0, 5) }
            QuickChip(s("图片", "Images"), filter == 0 && query.kind == 2) { selectPreset(0, 2) }
            QuickChip(s("视频", "Videos"), filter == 0 && query.kind == 3) { selectPreset(0, 3) }
            QuickChip(s("文档", "Docs"), filter == 0 && query.kind == 1) { selectPreset(0, 1) }
            QuickChip(s("压缩包", "Archives"), filter == 0 && query.kind == 4) { selectPreset(0, 4) }
            QuickChip(s("失败", "Failed"), filter == 3) { selectPreset(3, 0) }
            QuickChip(
                label = s("筛选/排序", "Sort"),
                selected = extraFilterActive,
                leadingIcon = "line.3.horizontal.decrease",
                modifier = Modifier.glasmioMenuAnchor(anchor, onOpenMenu = { filterMenuOpen = true }),
            ) {
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                filterMenuOpen = true
            }
        }

        if (filterMenuOpen) {
            val kinds = if (s.english) listOf("All types", "Documents", "Images", "Media", "Archives", "Apps", "Other")
                else DownloadQuery.KINDS.toList()
            val sorts = if (s.english) listOf("Active first", "Newest", "Oldest", "Largest", "Name")
                else DownloadQuery.SORTS.toList()
            val owners = result?.scopes.orEmpty().map { (key, name) ->
                key to when (key) {
                    "" -> s(name, "All environments")
                    "historical" -> s(name, "Past environments")
                    "unknown" -> s(name, "Unknown owner")
                    else -> name
                }
            }
            val restricted = query.restricted() || query.sort != 0 || filter != 0
            GlasmioCascadingMenu(
                anchorBounds = anchor.bounds,
                menuAnchorState = anchor,
                title = s("筛选与排序", "Filter and sort"),
                expandedDescription = s("已展开", "Expanded"),
                collapsedDescription = s("已收起", "Collapsed"),
                onDismiss = { filterMenuOpen = false },
                items = listOf(
                    GlasmioCascadingMenuItem(s("环境", "Environment"), systemName = "square.stack.3d.up",
                        enabled = owners.isNotEmpty(), children = owners.map { (key, name) ->
                            GlasmioCascadingMenuItem(name, checked = query.owner == key, onClick = { change(query.owner(key)) })
                        }),
                    GlasmioCascadingMenuItem(s("排序", "Sort"), systemName = "arrow.up.arrow.down",
                        children = sorts.mapIndexed { i, label ->
                            GlasmioCascadingMenuItem(label, checked = query.sort == i, onClick = { change(query.sort(i)) })
                        }),
                    GlasmioCascadingMenuItem(s("全部类型", "All types"), systemName = "text.document",
                        children = kinds.mapIndexed { i, label ->
                            GlasmioCascadingMenuItem(label, checked = query.kind == i, onClick = {
                                filter = 0
                                change(query.kind(i))
                            })
                        }),
                    GlasmioCascadingMenuItem(s("清除搜索与筛选", "Reset search and filters"), systemName = "arrow.counterclockwise",
                        enabled = restricted, separatorBefore = true, onClick = {
                            filter = 0
                            searchOpen = false
                            change(DownloadQuery.all())
                        }),
                ),
            )
        }
    }

    @Composable
    private fun ScrollingActions(content: @Composable RowScope.() -> Unit) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }

    @Composable
    private fun SmallAction(label: String, danger: Boolean = false, click: () -> Unit) {
        GlasmioButton(onClick = click, size = GlasmioButtonSize.Small, destructive = danger) { Text(label) }
    }

    @Composable
    private fun SelectionBar(s: WorkspaceStrings, files: List<JSONObject>, review: () -> Unit) {
        ScrollingActions {
            SmallAction(s("选本页", "Select page")) {
                for (row in files) {
                    if (DownloadCollection.eligible(row) && !collection.contains(row)) toggle(row)
                }
            }
            if (selected.isNotEmpty()) {
                SmallAction(s("已选 ", "Selected ") + selected.size, click = review)
                SmallAction(s("分享", "Share")) {
                    DownloadCollectionShare.share(host, actions, collection.snapshot(), ::syncSelection)
                }
                SmallAction(s("删除", "Delete"), danger = true) {
                    if (!actions.busy && actions.exporting == null) deletion = collection.selected.values.toList()
                }
            }
        }
    }

    @Composable
    private fun SelectionReview(s: WorkspaceStrings, visible: Boolean, close: () -> Unit) {
        PocketThemeState.revision
        val warm = AppAppearance.warm()
        val palette = LocalGlassColors.current
        val sheetTitle = s("已选文件", "Selected files")
        val sheetBackground: (@Composable BoxScope.() -> Unit)? = if (warm) {
            val bg = palette.groupedBackground
            { Box(Modifier.matchParentSize().background(bg)) }
        } else null
        GlasmioBottomSheet(
            visible = visible,
            onDismissRequest = close,
            title = sheetTitle,
            contentBackground = sheetBackground,
            topBar = {
                GlasmioSheetTopToolbar(sheetTitle, actions = {
                    PocketSheetCloseButton(s("关闭", "Close"), close)
                })
            },
        ) {
            val providers = if (warm) arrayOf(LocalGlassColors provides palette) else emptyArray()
            CompositionLocalProvider(*providers) {
                val padding = LocalGlasmioSheetContentPadding.current
                GlasmioSheetCardList(
                    Modifier.fillMaxWidth().weight(1f),
                    state = rememberLazyListState(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp,
                        bottom = padding.calculateBottomPadding() + 16.dp)
                ) {
                    items(selected.toList(), key = { it }, contentType = { "selectedFile" }) { key ->
                        collection.selected[key]?.let { row ->
                            PocketSheetGroupedList {
                                GlasmioListRow(
                                    DownloadMetadataValues.name(row), systemName = "minus.circle",
                                    onClick = { toggle(row); if (selected.isEmpty()) close() },
                                    showDisclosure = false, showTopSeparator = false
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun FileRowItem(
        s: WorkspaceStrings,
        model: DownloadRowUi,
        rowByKey: Map<String, JSONObject>,
        swipe: GlasmioSwipeActionsState,
        showTopSeparator: Boolean,
    ) {
        val colors = LocalGlassColors.current
        val haptics = LocalHapticFeedback.current
        fun currentRow(): JSONObject? = rowByKey[model.key]
        fun share() { currentRow()?.let { row -> useFile(row) { SavedFileActions.share(host, it) } } }
        fun remove() { currentRow()?.let { row -> useFile(row) { deletion = listOf(it) } } }
        fun open() { currentRow()?.let { row -> useFile(row) { SavedFileActions.open(host, it) } } }
        fun togglePause() {
            currentRow()?.let { row ->
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                DownloadTaskControls.send(
                    host,
                    row,
                    if (model.paused) DownloadTaskControls.RESUME else DownloadTaskControls.PAUSE,
                )
            }
        }

        GlasmioListSwipeActions(
            state = swipe, enabled = model.saved && !collecting,
            trailingSwipeActions = GlasmioSwipeActionsConfiguration(
                listOf(
                    GlasmioContextualAction(style = GlasmioContextualActionStyle.Destructive,
                        systemName = "trash", contentDescription = s("删除", "Delete"), handler = ::remove),
                    GlasmioContextualAction(systemName = "square.and.arrow.up", backgroundColor = colors.accent,
                        contentDescription = s("分享", "Share"), handler = ::share)
                ), performsFirstActionWithFullSwipe = false
            )
        ) {
            GlasmioListRow(
                titleContent = { Filename(model.name) },
                subtitleContent = {
                    Text(
                        model.metadata,
                        modifier = Modifier.padding(end = 8.dp),
                        color = colors.secondaryContent,
                        style = PocketType.rowSubtitle,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                leading = {
                    if (model.selectable) SfIcon(if (model.picked) "checkmark.circle.fill" else "circle", null,
                        size = 26.dp, tint = if (model.picked) colors.accent else colors.secondaryContent)
                    else FileTypeBadge(model)
                },
                modifier = Modifier.semantics { if (model.selectable) this.selected = model.picked },
                showDisclosure = false,
                showTopSeparator = showTopSeparator,
                onClick = {
                    val row = currentRow() ?: return@GlasmioListRow
                    when {
                        model.selectable -> toggle(row)
                        model.saved -> open()
                        else -> DesignDownloads.open(host, row, actions)
                    }
                },
                trailing = {
                    if (!collecting || !model.saved) Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (model.saved) {
                            GlasmioIconButton(onClick = ::share, size = 34.dp) {
                                SfIcon(
                                    "square.and.arrow.up",
                                    s("分享 ", "Share ") + model.name,
                                    size = 16.dp,
                                    tint = colors.content,
                                )
                            }
                        } else if (model.controllable) {
                            GlasmioIconButton(onClick = ::togglePause, size = 34.dp) {
                                SfIcon(
                                    if (model.paused) "play.fill" else "pause.fill",
                                    if (model.paused) s("继续下载", "Resume") else s("暂停", "Pause"),
                                    size = 15.dp,
                                    tint = if (colors.isDark) Color(0xFF5EB0FF) else colors.accent,
                                )
                            }
                        }
                        FileMenu(s, model, ::currentRow, ::share, ::remove)
                    }
                }
            )
        }
        if (!model.saved) TaskProgress(s, model)
    }

    @Composable
    private fun FileTypeBadge(model: DownloadRowUi) {
        val colors = LocalGlassColors.current
        val dark = colors.isDark
        val warm = AppAppearance.warm()
        val isBusyState = DownloadListPolicy.busy(model.state)
        val tint = when {
            !model.saved && isBusyState -> if (dark) Color(0xFF5EB0FF) else Color(0xFF0068D9)
            !model.saved -> if (dark) Color(0xFFFF6961) else if (warm) Color(0xFFB41E17) else Color(0xFFC41C14)
            model.kind == 5 -> if (dark) Color(0xFF34D38B) else Color(0xFF15803D) // APK Emerald
            model.kind == 2 -> if (dark) Color(0xFFFFB340) else Color(0xFFB45309) // Image Amber
            model.kind == 3 -> if (dark) Color(0xFFBF5AF2) else Color(0xFF7C3AED) // Video Purple
            model.kind == 4 -> if (dark) Color(0xFFFF9F0A) else Color(0xFF8C4918) // Archive Terracotta
            model.kind == 1 -> if (dark) Color(0xFF5EB0FF) else Color(0xFF0068D9) // Document Cobalt
            else -> if (dark) Color(0xFFA8A8B0) else if (warm) Color(0xFF5D4D3F) else Color(0xFF525258)
        }
        val bgAlpha = if (dark) 0.22f else 0.14f
        Box(
            Modifier
                .size(40.dp)
                .clip(ContinuousRoundedRectangle(12.dp))
                .background(tint.copy(alpha = bgAlpha)),
            contentAlignment = Alignment.Center,
        ) {
            SfIcon(model.iconSymbol, null, size = 20.dp, tint = tint)
        }
    }

    // Android only supports middle ellipsis on a single line. Measure a two-line
    // candidate and trim the middle, preserving the suffix and complete Unicode code points.
    @Composable
    private fun Filename(name: String) {
        val measurer = rememberTextMeasurer()
        val style = PocketType.rowTitle
        BoxWithConstraints(Modifier.fillMaxWidth().padding(end = 8.dp)) {
            val width = constraints.maxWidth
            val visible = remember(name, style, width, measurer) {
                fun fits(text: String) = !measurer.measure(text, style, maxLines = 2,
                    constraints = Constraints(maxWidth = width)).hasVisualOverflow
                if (fits(name)) name else {
                    val count = name.codePointCount(0, name.length)
                    var low = 0
                    var high = count
                    var best = "…"
                    while (low < high) {
                        val keep = (low + high) / 2
                        val suffix = minOf(keep, maxOf(7, keep / 3))
                        val candidate = name.substring(0, name.offsetByCodePoints(0, keep - suffix)) + "…" +
                            name.substring(name.offsetByCodePoints(name.length, -suffix))
                        if (fits(candidate)) {
                            best = candidate
                            low = keep + 1
                        } else high = keep
                    }
                    best
                }
            }
            Text(visible, style = style, color = LocalGlassColors.current.content, maxLines = 2,
                modifier = Modifier.clearAndSetSemantics { contentDescription = name })
        }
    }

    @Composable
    private fun FileMenu(
        s: WorkspaceStrings,
        model: DownloadRowUi,
        rowProvider: () -> JSONObject?,
        share: () -> Unit,
        remove: () -> Unit,
    ) {
        val colors = LocalGlassColors.current
        var expanded by remember { mutableStateOf(false) }
        GlasmioMenu(
            expanded = expanded, onExpandedChange = { expanded = it },
            itemCount = if (model.saved) 4 else if (model.controllable) 3 else 1,
            anchor = { open ->
                GlasmioIconButton(open, size = 34.dp) {
                    SfIcon("ellipsis", s("管理 ", "Manage ") + model.name, size = 16.dp, tint = colors.content)
                }
            }
        ) { backdrop, close ->
            if (model.saved) {
                GlasmioMenuItem(s("分享", "Share"), { share(); close() }, systemName = "square.and.arrow.up", backdrop = backdrop)
                GlasmioMenuItem(s("另存为", "Save As"), { rowProvider()?.let { row -> useFile(row) { actions.export(it) } }; close() },
                    systemName = "folder", backdrop = backdrop)
                GlasmioMenuItem(s("详细信息", "Details"), { rowProvider()?.let { row -> useFile(row) { actions.details(it) } }; close() },
                    systemName = "info.circle", backdrop = backdrop)
                GlasmioMenuItem(s("删除", "Delete"), { remove(); close() }, destructive = true, systemName = "trash", backdrop = backdrop)
            } else {
                if (model.controllable) {
                    GlasmioMenuItem(if (model.paused) s("继续下载", "Resume") else s("暂停", "Pause"), {
                        rowProvider()?.let { row ->
                            DownloadTaskControls.send(host, row, if (model.paused) DownloadTaskControls.RESUME else DownloadTaskControls.PAUSE)
                        }
                        close()
                    }, systemName = if (model.paused) "play.fill" else "pause.fill", backdrop = backdrop)
                    GlasmioMenuItem(s("取消下载", "Cancel download"), { cancellation = rowProvider(); close() },
                        destructive = true, systemName = "xmark.circle", backdrop = backdrop)
                }
                GlasmioMenuItem(s("任务详情", "Task details"), { rowProvider()?.let { DesignDownloads.open(host, it, actions) }; close() },
                    systemName = "info.circle", backdrop = backdrop)
            }
        }
    }

    private fun taskLabel(s: WorkspaceStrings, row: JSONObject): String {
        val state = row.optString("state")
        if (state == "downloading" && row.optBoolean("paused")) return s("已暂停", "Paused")
        return s(DownloadTasks.label(state), when (state) {
            "preparing" -> "Connecting"
            "downloading" -> "Downloading"
            "paused" -> "Paused"
            "choosing" -> "Choose destination"
            "saving" -> "Saving"
            "cancelled" -> "Cancelled"
            else -> "Failed"
        })
    }

    private val cobalt = Color(0xFF0068D9)

    @Composable
    private fun TaskProgress(s: WorkspaceStrings, model: DownloadRowUi) {
        val colors = LocalGlassColors.current
        val barTint = if (colors.isDark) Color(0xFF5EB0FF) else cobalt
        Column(Modifier.fillMaxWidth().padding(start = 68.dp, end = 16.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)) {
            if (model.total > 0) {
                val progress = (model.received.toFloat() / model.total).coerceIn(0f, 1f)
                GlasmioProgressView(progress, Modifier.fillMaxWidth(), progressTintColor = barTint)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (model.total <= 0 && model.busy) GlasmioProgressIndicator(color = barTint, size = 14.dp)
                Text(model.progressText, style = PocketType.rowSubtitle, color = colors.secondaryContent)
            }
            if (model.reason.isNotEmpty()) Text(model.reason, color = colors.destructive, style = PocketType.rowSubtitle)
            if (model.stale) Text(s("进度暂未更新", "Waiting for progress"), color = colors.secondaryContent, style = PocketType.rowSubtitle)
        }
    }

    @Composable
    private fun Confirmations(s: WorkspaceStrings) {
        val files = deletion
        val task = cancellation
        val count = files.size
        val message = if (task != null) DownloadMetadataValues.name(task) else files.take(3)
            .joinToString("\n") { DownloadMetadataValues.name(it) } + if (count > 3) "\n…" else ""
        fun dismiss() {
            deletion = emptyList()
            cancellation = null
        }
        GlasmioAlertDialog(
            visible = count > 0 || task != null, onDismissRequest = ::dismiss,
            title = if (task != null) s("取消下载？", "Cancel download?")
                else s("永久删除 $count 个文件？", if (count == 1) "Delete this file permanently?" else "Delete $count files permanently?"),
            message = message,
            buttons = listOf(
                GlasmioAlertButtonSpec(s("返回", "Back"), ::dismiss, GlasmioAlertButtonRole.Cancel),
                GlasmioAlertButtonSpec(if (task != null) s("取消下载", "Cancel download") else s("删除", "Delete"), {
                    dismiss()
                    when {
                        task != null -> DownloadTaskControls.send(host, task, DownloadTaskControls.CANCEL)
                        collecting -> deleteSelection(files, s)
                        files.size == 1 -> actions.remove(files.single())
                    }
                }, GlasmioAlertButtonRole.Destructive)
            )
        )
    }
}
