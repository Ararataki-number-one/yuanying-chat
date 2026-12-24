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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.maxLengthTrim
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.LinearProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.*
import top.yukonga.miuix.kmp.preference.ArrowPreference

/** One bounded display request per visible host. All library, verification and deletion I/O stays off main. */
internal class DownloadsComposeScreen(private val host: DownloadCenterActivity, state: Bundle?) {
    private val actions = host.actions
    private val prefs = Profiles.global(host).getSharedPreferences("download-discovery", 0)
    private var query by mutableStateOf(DownloadQuery(
        prefs.getString("query", ""), prefs.getString("owner", ""),
        prefs.getInt("kind", 0), prefs.getInt("sort", 0)
    ))
    private val search = TextFieldState(query.text)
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
    private var showTools by mutableStateOf(state?.getBoolean("downloadToolsExpanded") ?: false)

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
        host.contentResolver.registerContentObserver(DownloadLibraryChanges.uri(host), false, changes)
    }

    fun view() = ComposeView(host).apply {
        setContent { PocketWorkspace(host, AppHub.DOWNLOADS) { Downloads() } }
    }

    fun save(out: Bundle) {
        out.putInt("filter", filter)
        out.putString("downloadAnchor", anchor)
        out.putString("downloadCollection", collection.snapshot().toString())
        out.putBoolean("downloadCollecting", collecting)
        out.putBoolean("downloadToolsExpanded", showTools)
    }

    fun resume() {
        if (watch == null) watch = SavedDownloadMetadata.watch(host)
        DownloadLibraryChanges.revision.incrementAndGet()
        main.removeCallbacks(tick)
        main.post(tick)
    }

    fun pause() {
        main.removeCallbacksAndMessages(null)
        watch?.close()
        watch = null
        epoch++
        scope.invalidate()
    }

    fun close() {
        pause()
        host.contentResolver.unregisterContentObserver(changes)
    }

    fun problem(value: String) {
        notice = value
    }

    fun refresh() {
        if (watch == null || !reads.begin(epoch, DownloadLibraryChanges.revision.get())) return
        val ticket = epoch
        fun complete() {
            reads.complete()
            if (watch != null && reads.replay(epoch)) refresh()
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

    private fun confirmDelete(s: WorkspaceStrings) {
        val rows = collection.selected.values.toList()
        if (rows.isEmpty() || actions.busy || actions.exporting != null) return
        val dialog = ReferenceUi.Modal(host, s("永久删除所选文件？", "Delete selected files permanently?")).asSheet()
        dialog.note(rows.joinToString("\n") { DownloadMetadataValues.name(it) })
        dialog.buttons(s("取消", "Cancel"), dialog::dismiss, s("删除", "Delete") + " (" + rows.size + ")", {
            dialog.dismiss()
            if (!actions.closed && !actions.busy && actions.exporting == null) {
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
        })
        dialog.show()
    }

    @Composable
    private fun Downloads() {
        val s = workspaceStrings()
        val result = page
        val window = result?.window
        val files = remember(window) {
            if (window == null) emptyList() else (0 until window.rows.length())
                .mapNotNull { window.rows.optJSONObject(it) }.distinctBy(DownloadListPolicy::key)
        }
        val list = rememberLazyListState()
        BackHandler(enabled = collecting) { clearSelection() }
        LaunchedEffect(search) {
            snapshotFlow { search.text.toString() }.collect { value ->
                if (value != query.text) change(query.text(value), debounce = true)
            }
        }
        LaunchedEffect(navigation) {
            if (navigation > 0) list.scrollToItem(0)
        }
        LaunchedEffect(files, list) {
            snapshotFlow { list.layoutInfo.visibleItemsInfo.firstOrNull { it.key is String }?.key }
                .collect { viewed = it as? String ?: "" }
        }
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
            WorkspaceHeading(s("下载", "Downloads")) {
                WorkspacePill(s("位置", "Folder")) { DesignDownloads.folder(host) }
                WorkspacePill(if (collecting) s("完成", "Done") else s("多选", "Select")) {
                    if (collecting) clearSelection() else collecting = true
                }
            }
            if (collecting) SelectionBar(s, files)
            LazyColumn(
                Modifier.fillMaxSize(), state = list, verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 26.dp)
            ) {
                item { Search(s, result) }
                if (notice.isNotEmpty()) item {
                    Box(Modifier.clickable { notice = "" }) { WorkspaceNotice(notice, true) }
                }
                if (readFailed) item {
                    WorkspacePill(s("刷新失败，点击重试", "Refresh failed. Retry"), danger = true) { refresh() }
                }
                val stored = result?.update?.getLong("packageStoredBytes") ?: 0L
                if (stored > 0 || result?.update?.getBoolean("packageDeleteRetry") == true) item {
                    PocketCard(Modifier.fillMaxWidth()) {
                        ArrowPreference(
                            title = s("管理更新安装包", "Manage update package"),
                            summary = DownloadTasks.amount(stored), onClick = { AppUpdates.open(host) }
                        )
                    }
                }
                if (result != null && window != null) {
                    if (window.total == 0) item {
                        GroupHeading(s("暂无匹配的文件或任务", "No matching files or tasks"))
                    } else {
                        item {
                            Row(
                                Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                GroupHeading("${window.start + 1}–${window.start + files.size} / ${window.total}")
                                if (window.newer) WorkspacePill(s("回到第一条", "First")) { navigate() }
                            }
                        }
                        items(files, key = DownloadListPolicy::key) { file -> FileCard(s, result, file) }
                        item {
                            ScrollingActions {
                                if (window.previous.isNotEmpty()) WorkspacePill(s("上一页", "Previous")) { navigate(window.previous) }
                                if (window.next.isNotEmpty()) WorkspacePill(s("下一页", "Next")) { navigate(window.next) }
                            }
                        }
                    }
                } else if (!readFailed) item { GroupHeading(s("读取中…", "Loading…")) }
            }
        }
    }

    @Composable
    private fun ScrollingActions(content: @Composable RowScope.() -> Unit) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), content = content)
    }

    @Composable
    private fun SelectionBar(s: WorkspaceStrings, files: List<JSONObject>) {
        ScrollingActions {
            WorkspacePill(s("选本页", "Select page")) {
                for (row in files) {
                    if (DownloadCollection.eligible(row) && !collection.contains(row)) toggle(row)
                }
            }
            if (selected.isNotEmpty()) {
                WorkspacePill(s("已选 ", "Selected ") + selected.size) {
                    val dialog = ReferenceUi.Modal(host, s("已选文件", "Selected files")).asSheet()
                    val group = ReferenceUi.modalGroup(host)
                    for (row in collection.selected.values) {
                        ReferenceUi.modalRowAction(group, "close", DownloadMetadataValues.name(row), false) {
                            toggle(row)
                            dialog.dismiss()
                        }
                    }
                    dialog.body.addView(group)
                    dialog.note(s("点击文件可移出选择。", "Tap a file to remove it."))
                    dialog.show()
                }
                WorkspacePill(s("分享", "Share")) {
                    DownloadCollectionShare.share(host, actions, collection.snapshot(), ::syncSelection)
                }
                WorkspacePill(s("删除", "Delete"), danger = true) { confirmDelete(s) }
            }
        }
        Spacer(Modifier.height(8.dp))
    }

    @Composable
    private fun Search(s: WorkspaceStrings, result: DownloadDisplayCache.Page?) {
        PocketThemeState.revision
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val hint = s("搜索文件或环境", "Search files or environments")
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BasicTextField(
                    state = search, inputTransformation = InputTransformation.maxLengthTrim(200),
                    modifier = Modifier.weight(1f).background(Color(DesignUi.CARD), PocketPill)
                        .semantics { contentDescription = hint }.padding(horizontal = 16.dp, vertical = 13.dp),
                    textStyle = TextStyle(color = Color(DesignUi.TEXT), fontSize = 16.sp),
                    cursorBrush = SolidColor(Color(DesignUi.BLUE)), lineLimits = TextFieldLineLimits.SingleLine,
                    decorator = { input ->
                        Box {
                            if (search.text.isEmpty()) Text(hint, color = Color(DesignUi.MUTED), fontSize = 15.sp)
                            input()
                        }
                    }
                )
                WorkspacePill(s("筛选", "Filters"), active = showTools || query.restricted()) { showTools = !showTools }
            }
            ScrollingActions {
                val states = if (s.english) listOf("All", "Active", "Saved", "Failed") else listOf("全部", "进行中", "已完成", "失败")
                states.forEachIndexed { i, label ->
                    WorkspacePill(label, active = filter == i) { filter = i; navigate() }
                }
            }
            if (showTools) {
                ScrollingActions {
                    val kinds = if (s.english) listOf("All types", "Documents", "Images", "Media", "Archives", "Apps", "Other") else DownloadQuery.KINDS.toList()
                    kinds.forEachIndexed { i, name -> WorkspacePill(name, active = query.kind == i) { change(query.kind(i)) } }
                }
                ScrollingActions {
                    result?.scopes?.forEach { (key, name) -> WorkspacePill(name, active = query.owner == key) { change(query.owner(key)) } }
                }
                ScrollingActions {
                    val sorts = if (s.english) listOf("Active first", "Newest", "Oldest", "Largest", "Name") else DownloadQuery.SORTS.toList()
                    sorts.forEachIndexed { i, title -> WorkspacePill(title, active = query.sort == i) { change(query.sort(i)) } }
                }
            }
            if (query.restricted() || query.sort != 0 || filter != 0) {
                WorkspacePill(s("清除搜索与筛选", "Reset search and filters")) {
                    filter = 0
                    search.clearText()
                    change(DownloadQuery.all())
                }
            }
        }
    }

    @Composable
    private fun FileCard(s: WorkspaceStrings, result: DownloadDisplayCache.Page, row: JSONObject) {
        PocketThemeState.revision
        val key = DownloadListPolicy.key(row)
        val state = row.optString("state")
        val saved = state == "saved"
        val selectable = collecting && DownloadCollection.eligible(row)
        val picked = selected.contains(DownloadCollection.key(row))
        val frame = if (picked) Modifier.border(2.dp, Color(DesignUi.BLUE), PocketLarge) else Modifier
        PocketCard(Modifier.fillMaxWidth().then(frame)) {
            Column(
                Modifier.fillMaxWidth().semantics { if (selectable) this.selected = picked }
                    .clickable {
                        when {
                            selectable -> toggle(row)
                            saved -> useFile(row) { actions.show(it) }
                            else -> DesignDownloads.open(host, row, actions)
                        }
                    }.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val name = DownloadMetadataValues.name(row)
                val symbol = with(MiuixIcons.Symbol) {
                    when (DownloadQuery.kind(row)) {
                        2 -> Image
                        3 -> Video
                        4 -> Folder
                        5 -> AppData
                        else -> File
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    WorkspaceGlyph(symbol)
                    Text(
                        if (picked) "✓  $name" else name, color = Color(DesignUi.TEXT), fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis
                    )
                }
                val detail = if (saved) DownloadTasks.amount(DownloadMetadataValues.bytes(row)) else DownloadTasks.label(state)
                Text(
                    result.environmentLabels[key].orEmpty() + " · " + detail, fontSize = 14.sp,
                    color = Color(if (state == "failed") DesignUi.RED else DesignUi.MUTED)
                )
                Text(result.times[key].orEmpty(), fontSize = 13.sp, color = Color(DesignUi.MUTED))
                if (saved && !collecting) ScrollingActions {
                    WorkspacePill(s("打开", "Open")) { useFile(row) { SavedFileActions.open(host, it) } }
                    WorkspacePill(s("分享", "Share")) { useFile(row) { SavedFileActions.share(host, it) } }
                    WorkspacePill(s("更多", "More")) { useFile(row) { actions.show(it) } }
                }
                if (!saved) TaskProgress(s, row, state)
            }
        }
    }

    @Composable
    private fun TaskProgress(s: WorkspaceStrings, row: JSONObject, state: String) {
        PocketThemeState.revision
        val total = row.optLong("total", -1)
        val busy = DownloadListPolicy.busy(state)
        if (total > 0) {
            val progress = (row.optLong("received").toFloat() / total).coerceIn(0f, 1f)
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
        } else if (busy) LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        Text(DownloadTasks.progress(row), fontSize = 13.sp, color = Color(DesignUi.MUTED))
        val reason = row.optString("reason")
        if (reason.isNotEmpty()) Text(reason, color = Color(DesignUi.RED), fontSize = 14.sp)
        val updated = row.optLong("updated")
        if (busy && updated > 0 && System.currentTimeMillis() - updated > 15000) {
            Text(s("进度暂未更新", "Waiting for progress"), color = Color(DesignUi.MUTED), fontSize = 13.sp)
        }
    }
}
