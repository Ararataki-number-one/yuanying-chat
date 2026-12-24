package local.pocketchat

import android.database.ContentObserver
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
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
import org.json.JSONArray
import org.json.JSONObject

/** One bounded display request per visible host. All library, verification and deletion I/O stays off main. */
internal class DownloadsComposeScreen(private val host: ThemedActivity, private val actions: SavedFileActions, state: Bundle?) {
    private val prefs = Profiles.global(host).getSharedPreferences("download-discovery", 0)
    private var query by mutableStateOf(DownloadQuery(
        prefs.getString("query", ""), prefs.getString("owner", ""),
        prefs.getInt("kind", 0), prefs.getInt("sort", 0)
    ))
    private var filter by mutableIntStateOf((state?.getInt("filter") ?: 0).coerceIn(0, 3))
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
    private val tick = object : Runnable {
        override fun run() {
            if (watch == null) return
            refresh()
            main.postDelayed(this, 2000)
        }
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
        main.post(tick)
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
        if (!collection.toggle(row)) problem("最多选择 " + DownloadCollection.LIMIT + " 个已保存文件，同一文件只能选择一次。")
        syncSelection()
    }

    private fun useFile(row: JSONObject, open: (JSONObject) -> Unit) {
        if (actions.busy || actions.closed || actions.exporting != null) return
        actions.worker.execute {
            val saved = runCatching { DownloadLibrary.get(host).saved(row) }.getOrNull()
            main.post {
                if (watch != null && !actions.closed && !actions.busy && actions.exporting == null) {
                    if (saved == null) problem("下载记录已变化，请重新选择。") else open(saved)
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
        val files = remember(window) {
            if (window == null) emptyList() else (0 until window.rows.length())
                .mapNotNull { window.rows.optJSONObject(it) }.distinctBy(DownloadListPolicy::key)
        }
        val swipe = rememberGlasmioSwipeActionsState()
        var review by remember { mutableStateOf(false) }
        BackHandler(enabled = collecting) { clearSelection() }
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
        val spec = PocketPage(
            host, AppHub.DOWNLOADS, s("下载", "Downloads"), subtitle = summary, listState = list,
            refreshing = refreshing, onRefresh = ::reload,
            actions = listOf(
                headerIcon("folder", s("保存位置", "Folder")) { DesignDownloads.folder(host) },
                headerIcon(if (collecting) "checkmark.circle.fill" else "checklist",
                    if (collecting) s("完成", "Done") else s("多选", "Select")) {
                    if (collecting) clearSelection() else collecting = true
                }
            )
        ) {
            item { Search(s, result) }
            if (collecting) item { SelectionBar(s, files) { review = true } }
            if (notice.isNotEmpty()) item {
                GlasmioGroupedList {
                    GlasmioListRow(notice, titleColor = GlasmioTheme.colors.destructive,
                        onClick = { notice = "" }, showTopSeparator = false, showDisclosure = false)
                }
            }
            if (readFailed) item {
                GlasmioButton(onClick = ::reload) { Text(s("刷新失败，点击重试", "Refresh failed. Retry")) }
            }
            val stored = result?.update?.getLong("packageStoredBytes") ?: 0L
            if (stored > 0 || result?.update?.getBoolean("packageDeleteRetry") == true) item {
                GlasmioGroupedList {
                    GlasmioListRow(
                        s("管理更新安装包", "Manage update package"), systemName = "app.badge",
                        detail = DownloadTasks.amount(stored), showTopSeparator = false, onClick = { AppUpdates.open(host) }
                    )
                }
            }
            if (result != null && window != null) {
                if (window.total == 0) item {
                    val restricted = query.restricted() || filter != 0
                    GlasmioContentUnavailableView(
                        GlasmioContentUnavailableConfiguration.empty(
                            if (restricted) s("没有匹配的下载", "No matching downloads") else s("还没有下载", "No downloads"),
                            if (restricted) s("试试其他关键词或清除筛选", "Try another search or clear filters.")
                            else s("下载的文件会显示在这里", "Your downloads will appear here."),
                            systemName = "arrow.down.circle"
                        ), Modifier.fillMaxWidth().heightIn(min = 224.dp)
                    )
                } else {
                    if (window.newer) item { SmallAction(s("回到第一条", "First")) { navigate() } }
                    items(files, key = DownloadListPolicy::key) { file -> FileRow(s, result, file, swipe) }
                    if (window.previous.isNotEmpty() || window.next.isNotEmpty()) item {
                        ScrollingActions {
                            if (window.previous.isNotEmpty()) SmallAction(s("上一页", "Previous")) { navigate(window.previous) }
                            if (window.next.isNotEmpty()) SmallAction(s("下一页", "Next")) { navigate(window.next) }
                        }
                    }
                }
            } else if (!readFailed) item {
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
                    items(selected.toList(), key = { it }) { key ->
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
    private fun Search(s: WorkspaceStrings, result: DownloadDisplayCache.Page?) {
        var active by remember { mutableStateOf(false) }
        var text by remember { mutableStateOf(TextFieldValue(query.text)) }
        val focus = LocalFocusManager.current
        fun close() {
            active = false
            focus.clearFocus()
        }
        BackHandler(active, ::close)
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val labels = if (s.english) listOf("All", "Active", "Saved", "Failed") else listOf("全部", "进行中", "已完成", "失败")
            GlasmioSegmentedControl(labels.mapIndexed { i, label -> i to label }, filter, {
                filter = it
                navigate()
            }, Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlasmioSearchBar(
                    query = text,
                    onQueryChange = {
                        text = if (it.text.length <= 200) it else it.copy(text = it.text.take(200))
                        if (text.text != query.text) change(query.text(text.text), debounce = true)
                    },
                    active = active, onActiveChange = { active = it }, onClose = ::close, onSearch = { close() },
                    placeholder = s("搜索文件或环境", "Search files or environments"),
                    closeContentDescription = s("关闭搜索", "Close search"),
                    controlHeight = 44.dp,
                    modifier = Modifier.weight(1f)
                )
                Filters(s, result) {
                    text = TextFieldValue()
                    filter = 0
                    close()
                    change(DownloadQuery.all())
                }
            }
        }
    }

    @Composable
    private fun Filters(s: WorkspaceStrings, result: DownloadDisplayCache.Page?, reset: () -> Unit) {
        var expanded by remember { mutableStateOf(false) }
        val anchor = rememberGlasmioMenuAnchorState()
        val title = s("筛选与排序", "Filter and sort")
        val restricted = query.restricted() || query.sort != 0 || filter != 0
        GlasmioIconButton(
            onClick = { expanded = true },
            size = 44.dp,
            modifier = Modifier.glasmioMenuAnchor(anchor, onOpenMenu = { expanded = true })
        ) {
            SfIcon(
                "line.3.horizontal.decrease",
                title,
                tint = if (restricted) LocalGlassColors.current.accent else LocalGlassColors.current.content,
            )
        }
        if (!expanded) return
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
        GlasmioCascadingMenu(
            anchorBounds = anchor.bounds, menuAnchorState = anchor, title = title,
            expandedDescription = s("已展开", "Expanded"), collapsedDescription = s("已收起", "Collapsed"),
            onDismiss = { expanded = false },
            items = listOf(
                GlasmioCascadingMenuItem(s("文件类型", "File type"), systemName = "text.document",
                    children = kinds.mapIndexed { i, label ->
                        GlasmioCascadingMenuItem(label, checked = query.kind == i, onClick = { change(query.kind(i)) })
                    }),
                GlasmioCascadingMenuItem(s("环境", "Environment"), systemName = "square.stack.3d.up",
                    enabled = owners.isNotEmpty(), children = owners.map { (key, name) ->
                        GlasmioCascadingMenuItem(name, checked = query.owner == key, onClick = { change(query.owner(key)) })
                    }),
                GlasmioCascadingMenuItem(s("排序", "Sort"), systemName = "arrow.up.arrow.down",
                    children = sorts.mapIndexed { i, label ->
                        GlasmioCascadingMenuItem(label, checked = query.sort == i, onClick = { change(query.sort(i)) })
                    }),
                GlasmioCascadingMenuItem(s("清除搜索与筛选", "Reset search and filters"), systemName = "arrow.counterclockwise",
                    enabled = restricted, separatorBefore = true, onClick = reset)
            )
        )
    }

    @Composable
    private fun FileRow(s: WorkspaceStrings, result: DownloadDisplayCache.Page, row: JSONObject, swipe: GlasmioSwipeActionsState) {
        val key = DownloadListPolicy.key(row)
        val state = row.optString("state")
        val saved = state == "saved"
        val selectable = collecting && DownloadCollection.eligible(row)
        val picked = selected.contains(DownloadCollection.key(row))
        val colors = GlasmioTheme.colors
        val time = result.times[key].orEmpty().removePrefix("保存于 ").removePrefix("开始于 ")
        val detail = if (saved) DownloadTasks.amount(DownloadMetadataValues.bytes(row)) else taskLabel(s, row)
        val metadata = listOf(result.environmentLabels[key].orEmpty(), detail, time).filter { it.isNotBlank() }.joinToString(" · ")
        fun share() = useFile(row) { SavedFileActions.share(host, it) }
        fun remove() = useFile(row) { deletion = listOf(it) }
        fun open() = useFile(row) { SavedFileActions.open(host, it) }
        GlasmioGroupedList {
            GlasmioListSwipeActions(
                state = swipe, enabled = saved && !collecting,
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
                    titleContent = { Filename(DownloadMetadataValues.name(row)) },
                    subtitleContent = {
                        Text(metadata, color = colors.secondaryContent, style = IosTypography.footnote.copy(fontFeatureSettings = "tnum"),
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    },
                    leading = {
                        if (selectable) SfIcon(if (picked) "checkmark.circle.fill" else "circle", null,
                            size = 26.dp, tint = if (picked) colors.accent else colors.tertiaryContent)
                        else FileIcon(row, saved)
                    },
                    modifier = Modifier.semantics { if (selectable) this.selected = picked },
                    showDisclosure = false, showTopSeparator = false,
                    onClick = {
                        when {
                            selectable -> toggle(row)
                            saved -> open()
                            else -> DesignDownloads.open(host, row, actions)
                        }
                    },
                    trailing = {
                        if (!collecting || !saved) Row(verticalAlignment = Alignment.CenterVertically) {
                            if (saved) SmallAction(s("打开", "Open"), click = ::open)
                            FileMenu(s, row, saved, ::share, ::remove)
                        }
                    }
                )
            }
            if (!saved) TaskProgress(s, row, state)
        }
    }

    @Composable
    private fun FileIcon(row: JSONObject, saved: Boolean) {
        val symbol = if (!saved) "arrow.down.circle.fill" else when (DownloadQuery.kind(row)) {
            2 -> "photo.fill"
            3 -> "film.fill"
            4 -> "archivebox.fill"
            5 -> "app.badge"
            else -> "text.document.fill"
        }
        val tint = if (saved) GlasmioTheme.colors.accent else cobalt
        Box(Modifier.size(34.dp).clip(ContinuousRoundedRectangle(10.dp)).background(tint.copy(alpha = .12f)),
            contentAlignment = Alignment.Center) { SfIcon(symbol, null, size = 19.dp, tint = tint) }
    }

    // Android only supports middle ellipsis on a single line. Measure a two-line
    // candidate and trim the middle, preserving the suffix and complete Unicode code points.
    @Composable
    private fun Filename(name: String) {
        val measurer = rememberTextMeasurer()
        val style = IosTypography.headline.copy(fontSize = 16.sp)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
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
            Text(visible, style = style, color = GlasmioTheme.colors.content, maxLines = 2,
                modifier = Modifier.clearAndSetSemantics { contentDescription = name })
        }
    }

    @Composable
    private fun FileMenu(s: WorkspaceStrings, row: JSONObject, saved: Boolean, share: () -> Unit, remove: () -> Unit) {
        var expanded by remember { mutableStateOf(false) }
        val controllable = DownloadTaskControls.supported(row)
        val paused = row.optBoolean("paused")
        GlasmioMenu(
            expanded = expanded, onExpandedChange = { expanded = it },
            itemCount = if (saved) 4 else if (controllable) 3 else 1,
            anchor = { open ->
                GlasmioIconButton(open, size = 36.dp) {
                    SfIcon("ellipsis", s("管理 ", "Manage ") + DownloadMetadataValues.name(row), size = 17.dp)
                }
            }
        ) { backdrop, close ->
            if (saved) {
                GlasmioMenuItem(s("分享", "Share"), { share(); close() }, systemName = "square.and.arrow.up", backdrop = backdrop)
                GlasmioMenuItem(s("另存为", "Save As"), { useFile(row) { actions.export(it) }; close() },
                    systemName = "folder", backdrop = backdrop)
                GlasmioMenuItem(s("详细信息", "Details"), { useFile(row) { actions.details(it) }; close() },
                    systemName = "info.circle", backdrop = backdrop)
                GlasmioMenuItem(s("删除", "Delete"), { remove(); close() }, destructive = true, systemName = "trash", backdrop = backdrop)
            } else {
                if (controllable) {
                    GlasmioMenuItem(if (paused) s("继续下载", "Resume") else s("暂停", "Pause"), {
                        DownloadTaskControls.send(host, row, if (paused) DownloadTaskControls.RESUME else DownloadTaskControls.PAUSE)
                        close()
                    }, systemName = if (paused) "play.fill" else "pause.fill", backdrop = backdrop)
                    GlasmioMenuItem(s("取消下载", "Cancel download"), { cancellation = row; close() },
                        destructive = true, systemName = "xmark.circle", backdrop = backdrop)
                }
                GlasmioMenuItem(s("任务详情", "Task details"), { DesignDownloads.open(host, row, actions); close() },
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

    private val cobalt = Color(0xFF3478F6)

    @Composable
    private fun TaskProgress(s: WorkspaceStrings, row: JSONObject, state: String) {
        val total = row.optLong("total", -1)
        val paused = row.optBoolean("paused")
        val busy = DownloadListPolicy.busy(state) && !paused
        val updated = row.optLong("updated")
        val stale = busy && updated > 0 && System.currentTimeMillis() - updated > 15000
        val speed = row.optLong("speed")
        val rate = if (state == "downloading" && busy && !stale && speed > 0) " · ${DownloadTasks.amount(speed)}/s" else ""
        val reason = row.optString("reason")
        val colors = GlasmioTheme.colors
        Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (total > 0) {
                val progress = (row.optLong("received").toFloat() / total).coerceIn(0f, 1f)
                GlasmioProgressView(progress, Modifier.fillMaxWidth(), progressTintColor = cobalt)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (total <= 0 && busy) GlasmioProgressIndicator(color = cobalt, size = 16.dp)
                Text(DownloadTasks.progress(row) + rate, style = IosTypography.footnote.copy(fontFeatureSettings = "tnum"),
                    color = colors.secondaryContent)
            }
            if (reason.isNotEmpty()) Text(reason, color = colors.destructive, style = IosTypography.footnote)
            if (stale) Text(s("进度暂未更新", "Waiting for progress"), color = colors.secondaryContent, style = IosTypography.footnote)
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
