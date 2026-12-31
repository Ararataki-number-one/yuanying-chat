package local.pocketchat

import android.database.ContentObserver
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.*
import androidx.core.content.edit
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.scaffold.*
import io.github.neoruaa.glasmio.ui.*
import org.json.JSONArray
import org.json.JSONObject

internal class DownloadsController(val host: ThemedActivity, val actions: SavedFileActions, state: Bundle?) {
    private val mapper = DownloadRowMapper()
    private val prefs by lazy { Profiles.global(host).getSharedPreferences("download-discovery", 0) }
    var query by mutableStateOf(DownloadQuery.all())
    private var loaded = false
    var filter by mutableIntStateOf((state?.getInt("filter") ?: 0).coerceIn(0, 3))
    var searchOpen by mutableStateOf(query.text.isNotEmpty())
    var anchor = state?.getString("downloadAnchor").orEmpty()
    var viewed = ""
    // Only events look up raw rows. Unchanged display snapshots skip recomposition.
    private var commands = emptyMap<String, JSONObject>()
    fun resolve(model: DownloadRowUi) = commands[model.key]?.takeIf { DownloadCollection.key(it) == model.publication }
    fun selectPage() {
        if (!actions.busy) {
            collection.addPage(commands.values.toList())
            syncSelection()
        }
    }
    var projection by mutableStateOf<DownloadProjection?>(null)
    var notice by mutableStateOf("")
    var infoNotice by mutableStateOf("")
    var readFailed by mutableStateOf(false)
    var navigation by mutableIntStateOf(0)
    val collection = DownloadCollectionSession.get(host).files
    var collecting by mutableStateOf(state?.getBoolean("downloadCollecting") ?: false)
    var selected by mutableStateOf(emptySet<String>())
    var refreshing by mutableStateOf(false)
    var deletion by mutableStateOf(emptyList<JSONObject>())
    var cancellation by mutableStateOf<JSONObject?>(null)

    val main = Handler(Looper.getMainLooper())
    private val reads = DownloadReadGate()
    private val scope = DownloadDisplayCache.Scope()
    private var epoch = 0L
    private var watch: SavedDownloadMetadata.Watch? = null
    var draft: String? = null
    private var selectionJson = "[]"
    val delayedSearch = Runnable { commitDraft() }
    private fun commitDraft() {
        val text = draft ?: return
        draft = null
        if (text != query.text) change(query.text(text))
    }
    val tick = Runnable {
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
        setContent { PocketGlasmioTheme { RenderPage(rememberLazyListState()) } }
    }

    fun save(out: Bundle) {
        out.putInt("filter", filter)
        out.putString("downloadAnchor", anchor)
        out.putString("downloadCollection", selectionJson)
        out.putBoolean("downloadCollecting", collecting)
    }

    fun resume() {
        if (watch != null) return
        syncSelection()
        host.contentResolver.registerContentObserver(DownloadLibraryChanges.uri(host), false, changes)
        watch = SavedDownloadMetadata.watch(host)
        DownloadLibraryChanges.revision.incrementAndGet()
        main.removeCallbacks(tick)
        if (loaded) refresh() else {
            DownloadDisplayCache.worker.execute {
                val saved = DownloadQuery(prefs.getString("query",""),prefs.getString("owner",""),
                    prefs.getInt("kind",0),prefs.getInt("sort",0))
                main.post {
                    if (!loaded && watch != null) {
                        query = saved
                        searchOpen = searchOpen || saved.text.isNotEmpty()
                        loaded = true
                        refresh()
                    }
                }
            }
        }
    }

    fun pause() {
        if (watch == null) return
        host.contentResolver.unregisterContentObserver(changes)
        main.removeCallbacks(tick)
        main.removeCallbacks(delayedSearch)
        watch?.close()
        refreshing = false
        watch = null
        commitDraft()
        epoch++
        scope.invalidate()
    }

    fun close() = pause()

    fun problem(value: String) {
        notice = value
    }

    fun refresh() {
        if (watch == null || !loaded || !reads.begin(epoch, DownloadLibraryChanges.revision.get())) return
        val ticket = epoch
        var completed = false
        fun complete() {
            if (completed) return
            completed = true
            reads.complete()
            if (watch != null && reads.replay(epoch)) refresh() else refreshing = false
        }
        val sort = query.sort
        try {
        DownloadDisplayCache.request(host, filter, anchor, viewed, query, scope, { result ->
            if (ticket != epoch || !result.currentFormat()) {
                complete()
            } else {
                try { DownloadDisplayCache.worker.execute {
                    val mapped = runCatching { mapper.project(result, WorkspaceStrings(AppLanguage.english(host)), sort) }.getOrNull()
                    main.post {
                        try {
                        if (ticket == epoch && watch != null) {
                            readFailed = mapped == null
                            if (mapped != null) {
                                // Publish rows and commands together. Never clear list keys during progress ticks.
                                commands = mapped.second
                                projection = mapped.first
                                anchor = commands.keys.firstOrNull().orEmpty()
                                main.removeCallbacks(tick)
                                if (mapped.first.busy) main.postDelayed(tick, 2000)
                            }
                        }
                        } finally { complete() }
                    }
                } } catch (busy: java.util.concurrent.RejectedExecutionException) { complete() }
            }
        }, {
            if (ticket == epoch) readFailed = true
            complete()
        })
        } catch (busy: java.util.concurrent.RejectedExecutionException) { complete() }
    }

    fun navigate(target: String = "") {
        anchor = target
        viewed = ""
        epoch++
        scope.invalidate()
        navigation++
        commands = emptyMap()
        projection = null
        main.removeCallbacks(delayedSearch)
        refresh()
    }

    fun change(next: DownloadQuery) {
        draft = null
        query = next
        loaded = true
        DownloadDisplayCache.worker.execute { prefs.edit {
            putString("query", next.text)
            putString("owner", next.owner)
            putInt("kind", next.kind)
            putInt("sort", next.sort)
        } }
        navigate()
    }

    fun syncSelection() {
        selected = collection.selected.keys.toSet()
        selectionJson = collection.snapshot().toString()
    }

    fun clearSelection() {
        collection.clear()
        collecting = false
        syncSelection()
    }

    fun toggle(row: JSONObject) {
        if (actions.busy) return
        if (!collection.toggle(row)) {
            val s = WorkspaceStrings(AppLanguage.english(host))
            problem(s("最多选择 ${DownloadCollection.LIMIT} 个已保存文件，同一文件只能选择一次。",
                "Select up to ${DownloadCollection.LIMIT} saved files. Each file can be selected once."))
        }
        syncSelection()
    }

    fun useFile(row: JSONObject, open: (JSONObject) -> Unit) {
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

    fun reload() {
        if (watch == null) return
        refreshing = true
        DownloadLibraryChanges.revision.incrementAndGet()
        refresh()
    }

    fun deleteSelection(rows: List<JSONObject>, s: WorkspaceStrings) {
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
}
