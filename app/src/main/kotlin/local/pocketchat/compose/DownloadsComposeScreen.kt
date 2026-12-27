package local.pocketchat

import android.content.Context
import android.database.ContentObserver
import android.graphics.BitmapFactory
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import androidx.core.net.toUri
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
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject

private enum class DownloadTimeBucket { ACTIVE, TODAY, THIS_WEEK, EARLIER }
private enum class GroupPosition { SINGLE, FIRST, MIDDLE, LAST }

private val GROUP_SINGLE_SHAPE = RoundedCornerShape(24.dp)
private val GROUP_FIRST_SHAPE = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
private val GROUP_LAST_SHAPE = RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp)
private val FORMAT_TILE_SHAPE = RoundedCornerShape(10.dp)
private val FORMAT_APK_SHAPE = RoundedCornerShape(11.dp)
private val FORMAT_TAG_SHAPE = RoundedCornerShape(4.dp)

private enum class FormatBadgeKind {
    PAPER_DOC,
    PAPER_SHEET,
    PAPER_SLIDE,
    PAPER_ARCHIVE,
    APP_PACKAGE,
    IMAGE_MEDIA,
    VIDEO_MEDIA,
    AUDIO_MEDIA,
    ENV_BUNDLE,
    ACTIVE_TASK,
}

@Immutable
private data class FormatBadgeSpec(
    val extLabel: String,
    val iconSymbol: String,
    val bannerColor: Color,
    val darkIconTint: Color,
    val badgeKind: FormatBadgeKind,
    val isImage: Boolean = false,
)

@Immutable
private data class DownloadRowUi(
    val key: String,
    val name: String,
    val displayName: String,
    val uri: String,
    val metadata: String,
    val state: String,
    val saved: Boolean,
    val kind: Int,
    val isApk: Boolean,
    val bucket: DownloadTimeBucket,
    val badge: FormatBadgeSpec,
    val publication: String,
    val selectable: Boolean,
    val picked: Boolean,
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
private sealed interface DownloadListEntry {
    val itemKey: String

    @Immutable
    data class SectionHeader(override val itemKey: String, val title: String) : DownloadListEntry

    @Immutable
    data class FileRow(val model: DownloadRowUi, val position: GroupPosition) : DownloadListEntry {
        override val itemKey: String get() = model.key
    }
}

private object DownloadThumbCache {
    private val cache = object : LruCache<String, android.graphics.Bitmap>(HotPathPolicy.IMAGE_BYTES) {
        override fun sizeOf(key: String, value: android.graphics.Bitmap) = value.allocationByteCount
    }
    private val missing = LruCache<String, Long>(128)
    private val locks = Array(32) { Mutex() }
    private val decoders = Dispatchers.IO.limitedParallelism(2)
    fun peek(key: String): ImageBitmap? = cache.get(key)?.asImageBitmap()

    suspend fun load(context: Context, model: DownloadRowUi): ImageBitmap? {
        val key = model.publication
        if (model.uri.isBlank()) return null
        return locks[key.hashCode() and 31].withLock {
            peek(key)?.let { return@withLock it }
            if ((missing.get(key) ?: 0L) > android.os.SystemClock.elapsedRealtime()) return@withLock null
            val decoded = withContext(decoders) {
                runCatching {
                    val uri = model.uri.toUri()
                    val resolver = context.contentResolver
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                    val sample = HotPathPolicy.sample(bounds.outWidth, bounds.outHeight)
                    if (sample == 0) return@runCatching null
                    val opts = BitmapFactory.Options().apply { inSampleSize = sample; inScaled = false }
                    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
                        ?.takeIf { it.allocationByteCount <= HotPathPolicy.IMAGE_BYTES }
                }.getOrNull()
            }
            if (decoded == null) missing.put(key, android.os.SystemClock.elapsedRealtime() + 60_000L)
            else cache.put(key, decoded)
            decoded?.asImageBitmap()
        }
    }
}

private fun formatExtensionOf(name: String): String {
    val clean = name.trim()
    val dot = clean.lastIndexOf('.')
    if (dot <= 0 || dot >= clean.length - 1) return ""
    val ext = clean.substring(dot + 1).trim()
    if (ext.length > 8 || !ext.all { it.isLetterOrDigit() }) return ""
    return ext.uppercase(Locale.ROOT)
}

private fun resolveFormatBadge(name: String, kind: Int, saved: Boolean, isBusy: Boolean, s: WorkspaceStrings): FormatBadgeSpec {
    if (!saved) {
        return if (isBusy) FormatBadgeSpec(
            extLabel = s("下载", "DL"),
            iconSymbol = "arrow.down.circle.fill",
            bannerColor = Color(0xFF0062CC),
            darkIconTint = Color(0xFF6CB7FF),
            badgeKind = FormatBadgeKind.ACTIVE_TASK,
        ) else FormatBadgeSpec(
            extLabel = s("失败", "ERR"),
            iconSymbol = "exclamationmark.circle.fill",
            bannerColor = Color(0xFFD13438),
            darkIconTint = Color(0xFFFF7A72),
            badgeKind = FormatBadgeKind.ACTIVE_TASK,
        )
    }
    val ext = formatExtensionOf(name)
    return when {
        ext == "APK" || ext == "APKS" || ext == "XAPK" || kind == 5 -> FormatBadgeSpec(
            extLabel = if (ext == "APKS") "APKS" else "APK",
            iconSymbol = "shippingbox.fill",
            bannerColor = Color(0xFF15803D),
            darkIconTint = Color(0xFF4ADE80),
            badgeKind = FormatBadgeKind.APP_PACKAGE,
        )
        ext == "PDF" -> FormatBadgeSpec(
            extLabel = "PDF",
            iconSymbol = "doc.text.fill",
            bannerColor = Color(0xFFD13438),
            darkIconTint = Color(0xFFFF7A72),
            badgeKind = FormatBadgeKind.PAPER_DOC,
        )
        ext == "DOC" || ext == "DOCX" || ext == "RTF" -> FormatBadgeSpec(
            extLabel = "DOC",
            iconSymbol = "doc.text.fill",
            bannerColor = Color(0xFF2563EB),
            darkIconTint = Color(0xFF6CB7FF),
            badgeKind = FormatBadgeKind.PAPER_DOC,
        )
        ext == "XLS" || ext == "XLSX" || ext == "CSV" -> FormatBadgeSpec(
            extLabel = if (ext == "CSV") "CSV" else "XLS",
            iconSymbol = "tablecells.fill",
            bannerColor = Color(0xFF15803D),
            darkIconTint = Color(0xFF4ADE80),
            badgeKind = FormatBadgeKind.PAPER_SHEET,
        )
        ext == "PPT" || ext == "PPTX" -> FormatBadgeSpec(
            extLabel = "PPT",
            iconSymbol = "doc.fill",
            bannerColor = Color(0xFFC2410C),
            darkIconTint = Color(0xFFFB923C),
            badgeKind = FormatBadgeKind.PAPER_SLIDE,
        )
        ext == "PCENV" -> FormatBadgeSpec(
            extLabel = "ENV",
            iconSymbol = "square.3.layers.3d",
            bannerColor = Color(0xFF8C4918),
            darkIconTint = Color(0xFFD6A06B),
            badgeKind = FormatBadgeKind.ENV_BUNDLE,
        )
        ext == "ZIP" || ext == "RAR" || ext == "7Z" || ext == "TAR" || ext == "GZ" || ext == "XZ" || ext == "BZ2" || kind == 4 -> FormatBadgeSpec(
            extLabel = ext.take(4).ifBlank { "ZIP" },
            iconSymbol = "archivebox.fill",
            bannerColor = Color(0xFFB45309),
            darkIconTint = Color(0xFFFFB340),
            badgeKind = FormatBadgeKind.PAPER_ARCHIVE,
        )
        ext == "PNG" || ext == "JPG" || ext == "JPEG" || ext == "WEBP" || ext == "GIF" || ext == "HEIC" || ext == "HEIF" || ext == "BMP" || ext == "SVG" || ext == "AVIF" || kind == 2 -> FormatBadgeSpec(
            extLabel = when (ext) {
                "JPEG" -> "JPG"
                "" -> "IMG"
                else -> ext.take(4)
            },
            iconSymbol = "photo.fill",
            bannerColor = Color(0xFFB45309),
            darkIconTint = Color(0xFFFFB340),
            badgeKind = FormatBadgeKind.IMAGE_MEDIA,
            isImage = true,
        )
        ext == "MP3" || ext == "WAV" || ext == "FLAC" || ext == "M4A" || ext == "OGG" || ext == "AAC" -> FormatBadgeSpec(
            extLabel = ext.take(4),
            iconSymbol = "music.note",
            bannerColor = Color(0xFFBE185D),
            darkIconTint = Color(0xFFF472B6),
            badgeKind = FormatBadgeKind.AUDIO_MEDIA,
        )
        ext == "MP4" || ext == "MKV" || ext == "MOV" || ext == "WEBM" || ext == "AVI" || kind == 3 -> FormatBadgeSpec(
            extLabel = ext.take(4).ifBlank { "VID" },
            iconSymbol = "play.fill",
            bannerColor = Color(0xFF7C3AED),
            darkIconTint = Color(0xFFC084FC),
            badgeKind = FormatBadgeKind.VIDEO_MEDIA,
        )
        ext == "TXT" || ext == "MD" || ext == "JSON" || ext == "LOG" || ext == "XML" || ext == "YAML" || ext == "YML" || ext == "EPUB" || kind == 1 -> FormatBadgeSpec(
            extLabel = ext.take(4).ifBlank { "TXT" },
            iconSymbol = "doc.text.fill",
            bannerColor = Color(0xFF4B5563),
            darkIconTint = Color(0xFFCBD5E1),
            badgeKind = FormatBadgeKind.PAPER_DOC,
        )
        else -> FormatBadgeSpec(
            extLabel = ext.take(4).ifBlank { "FILE" },
            iconSymbol = "doc.fill",
            bannerColor = Color(0xFF4B5563),
            darkIconTint = Color(0xFFCBD5E1),
            badgeKind = FormatBadgeKind.PAPER_DOC,
        )
    }
}

/** O(1) display filename preserving extension suffix for very long filenames without TextMeasurer subcomposition. */
private fun compactDisplayName(name: String): String {
    if (name.length <= 44) return name
    val dot = name.lastIndexOf('.')
    val keepTail = if (dot in 1 until name.length - 1 && name.length - dot <= 10) {
        (name.length - dot + 6).coerceAtMost(18)
    } else 10
    val keepHead = (38 - keepTail).coerceAtLeast(16)
    if (keepHead + keepTail + 1 >= name.length) return name
    return name.substring(0, keepHead) + "…" + name.substring(name.length - keepTail)
}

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
    private val prefs by lazy { Profiles.global(host).getSharedPreferences("download-discovery", 0) }
    private var query by mutableStateOf(DownloadQuery.all())
    private var loaded = false
    private var filter by mutableIntStateOf((state?.getInt("filter") ?: 0).coerceIn(0, 3))
    private var searchOpen by mutableStateOf(query.text.isNotEmpty())
    private var anchor = state?.getString("downloadAnchor").orEmpty()
    private var viewed = ""
    private var page by mutableStateOf<DownloadDisplayCache.Page?>(null)
    private var projection by mutableStateOf<Projection?>(null)
    private var notice by mutableStateOf("")
    private var infoNotice by mutableStateOf("")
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
    private var draft: String? = null
    private var selectionJson = "[]"
    private val delayedSearch = Runnable { commitDraft() }
    private fun commitDraft() {
        val text = draft ?: return
        draft = null
        if (text != query.text) change(query.text(text))
    }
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
        main.removeCallbacksAndMessages(null)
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
        fun complete() {
            reads.complete()
            if (watch != null && reads.replay(epoch)) refresh() else refreshing = false
        }
        val sort = query.sort
        DownloadDisplayCache.request(host, filter, anchor, viewed, query, scope, { result ->
            if (ticket != epoch || !result.currentFormat()) {
                complete()
            } else {
                DownloadDisplayCache.worker.execute {
                    val mapped = runCatching { project(result, WorkspaceStrings(AppLanguage.english(host)), sort) }.getOrNull()
                    main.post {
                        if (ticket == epoch && watch != null) {
                            readFailed = mapped == null
                            if (mapped != null) {
                                // Publish rows and commands together. Never clear list keys during progress ticks.
                                projection = mapped
                                page = result
                                anchor = mapped.rows.keys.firstOrNull().orEmpty()
                                main.removeCallbacks(tick)
                                if (mapped.entries.any { it is DownloadListEntry.FileRow &&
                                        DownloadListPolicy.busy(it.model.state) }) main.postDelayed(tick, 2000)
                            }
                        }
                        complete()
                    }
                }
            }
        }, {
            if (ticket == epoch) readFailed = true
            complete()
        })
    }

    private fun navigate(target: String = "") {
        anchor = target
        viewed = ""
        epoch++
        scope.invalidate()
        navigation++
        page = null
        projection = null
        main.removeCallbacks(delayedSearch)
        refresh()
    }

    private fun change(next: DownloadQuery) {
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

    private fun syncSelection() {
        selected = collection.selected.keys.toSet()
        selectionJson = collection.snapshot().toString()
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

    private class Projection(
        val english: Boolean, val window: DownloadPageWindow, val files: List<JSONObject>, val entries: UiRows<DownloadListEntry>,
        val rows: Map<String, JSONObject>, val scopes: UiRows<Pair<String,String>>
    )

    // Worker-confined page cache: unchanged saved rows survive unrelated progress invalidations.
    private data class RowStamp(val day: Long, val zone: String, val english: Boolean,
        val label: String, val row: String)
    private val savedRows = object : LinkedHashMap<RowStamp, DownloadRowUi>(128, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<RowStamp, DownloadRowUi>?) = size > 120
    }
    private fun project(result: DownloadDisplayCache.Page, s: WorkspaceStrings, sort: Int): Projection {
        val window = result.window
        val files = (0 until window.rows.length()).mapNotNull { window.rows.optJSONObject(it) }
            .distinctBy(DownloadListPolicy::key)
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
        val map = LinkedHashMap<String, JSONObject>(files.size)
        val models = files.map { row ->
            val key = DownloadListPolicy.key(row)
            map[key] = row
            val state = row.optString("state")
            val saved = state == "saved"
            val stamp = if (saved) RowStamp(startOfToday, result.zone.id, s.english,
                result.environmentLabels[key].orEmpty(), row.toString()) else null
            if (stamp != null) savedRows[stamp]?.let { return@map it }
            val kind = DownloadQuery.kind(row)
            val rawName = DownloadMetadataValues.name(row)
            val ext = formatExtensionOf(rawName)
            val isApk = saved && (kind == 5 || ext == "APK" || ext == "APKS" || ext == "XAPK")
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
            val selectable = DownloadCollection.eligible(row)
            val publication = DownloadCollection.key(row)
            val time = when {
                timeMs >= startOfToday -> todayFmt.format(Date(timeMs))
                timeMs > 0L -> olderFmt.format(Date(timeMs))
                else -> result.times[key].orEmpty().removePrefix("保存于 ").removePrefix("开始于 ")
            }
            val detail = if (saved) DownloadTasks.amount(DownloadMetadataValues.bytes(row)) else taskLabel(s, row)
            val metadata = listOf(detail, result.environmentLabels[key].orEmpty(), time)
                .filter { it.isNotBlank() }.joinToString(" · ")
            val paused = row.optBoolean("paused")
            val busy = isBusyState && !paused
            val updated = row.optLong("updated")
            val stale = busy && updated > 0 && now - updated > 15000
            val speed = row.optLong("speed")
            val rate = if (state == "downloading" && busy && !stale && speed > 0) " · ${DownloadTasks.amount(speed)}/s" else ""
            DownloadRowUi(
                key = key,
                name = rawName,
                displayName = compactDisplayName(rawName),
                uri = row.optString("uri"),
                metadata = metadata,
                state = state,
                saved = saved,
                kind = kind,
                isApk = isApk,
                bucket = bucket,
                badge = resolveFormatBadge(rawName, kind, saved, isBusyState, s),
                selectable = selectable,
                picked = false,
                publication = publication,
                controllable = DownloadTaskControls.supported(row),
                paused = paused,
                total = row.optLong("total", -1),
                received = row.optLong("received"),
                busy = busy,
                stale = stale,
                progressText = if (saved) "" else DownloadTasks.progress(row) + rate,
                reason = if (saved) "" else row.optString("reason"),
            ).also { if (stamp != null) savedRows[stamp] = it }
        }

        fun appendGroup(out: MutableList<DownloadListEntry>, headerKey: String?, title: String?, rows: List<DownloadRowUi>) {
            if (rows.isEmpty()) return
            if (!headerKey.isNullOrBlank() && !title.isNullOrBlank()) {
                out.add(DownloadListEntry.SectionHeader(headerKey, title))
            }
            val lastIdx = rows.lastIndex
            rows.forEachIndexed { idx, model ->
                val pos = when {
                    lastIdx == 0 -> GroupPosition.SINGLE
                    idx == 0 -> GroupPosition.FIRST
                    idx == lastIdx -> GroupPosition.LAST
                    else -> GroupPosition.MIDDLE
                }
                out.add(DownloadListEntry.FileRow(model, pos))
            }
        }

        val entries = ArrayList<DownloadListEntry>(models.size + 4)
        if (sort >= 2) {
            appendGroup(entries, null, null, models)
        } else {
            val buckets = LinkedHashMap<DownloadTimeBucket, MutableList<DownloadRowUi>>()
            for (row in models) {
                buckets.getOrPut(row.bucket) { mutableListOf() }.add(row)
            }
            for ((bucket, rowsInBucket) in buckets) {
                val title = when (bucket) {
                    DownloadTimeBucket.ACTIVE -> s("正在下载", "Active")
                    DownloadTimeBucket.TODAY -> s("今天", "Today")
                    DownloadTimeBucket.THIS_WEEK -> s("本周", "This week")
                    DownloadTimeBucket.EARLIER -> s("更早", "Earlier")
                }
                appendGroup(entries, "hdr:${bucket.name}", title, rowsInBucket)
            }
        }
        return Projection(s.english,window, files, UiRows(entries), map, UiRows(result.scopes.map { it.key to it.value }))
    }

    @Composable
    fun page(list: LazyListState): PocketPage {
        val s = workspaceStrings()
        val result = page
        val window = result?.window
        val activeCount = result?.activeCount ?: 0
        LaunchedEffect(s, result?.zone) {
            if (result != null && projection?.english != s.english) refresh()
            while (true) {
                val nextDay = Calendar.getInstance().apply {
                    add(Calendar.DAY_OF_YEAR, 1)
                    set(Calendar.HOUR_OF_DAY, 0)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                }
                delay((nextDay.timeInMillis - System.currentTimeMillis()).coerceAtLeast(1000L))
                refresh()
            }
        }
        val visiblePage = projection?.takeIf { it.window === window }
        val files = visiblePage?.files.orEmpty()
        val flatEntries = visiblePage?.entries.orEmpty()
        val rowByKey = visiblePage?.rows.orEmpty()
        val lookup by rememberUpdatedState(rowByKey)
        val current = remember { { model: DownloadRowUi -> lookup[model.key]?.takeIf { DownloadCollection.key(it) == model.publication } } }
        // Single screen-level hoisted overflow menu state (0 per-row menus while scrolling!)
        var activeMenuModel by remember { mutableStateOf<DownloadRowUi?>(null) }
        var lastMenuModel by remember { mutableStateOf<DownloadRowUi?>(null) }
        var menuAnchorBounds by remember { mutableStateOf<Rect?>(null) }

        var review by remember { mutableStateOf(false) }
        BackHandler(enabled = collecting) { clearSelection() }
        BackHandler(enabled = !collecting && searchOpen && query.text.isEmpty()) { searchOpen = false }
        LaunchedEffect(navigation) {
            if (navigation > 0) { list.requestScrollToItem(0); navigation = 0 }
        }
        LaunchedEffect(list) {
            snapshotFlow {
                list.layoutInfo.visibleItemsInfo.firstOrNull { it.contentType == "downloadRow" }?.key as? String ?: ""
            }.distinctUntilChanged().collect { viewed = it }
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
            itemSpacing = 0.dp,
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
                    Box(Modifier.padding(top = 10.dp)) { InlineSearchBar(s) }
                }
            }
            // 2. Single-Row Edge-to-Edge Quick File-Type & Status Filter Chips
            item("filterStrip", contentType = "filterStrip") {
                Box(Modifier.padding(top = 12.dp, bottom = 6.dp)) {
                    QuickFilterStrip(s, visiblePage?.scopes, activeCount, wide)
                }
            }
            if (collecting) item("selectionBar", contentType = "selectionBar") {
                Box(Modifier.padding(bottom = 8.dp)) { SelectionBar(s, { if (!actions.busy) { collection.addPage(files); syncSelection() } }) { review = true } }
            }
            if (infoNotice.isNotEmpty()) item("infoNotice", contentType = "infoNotice") {
                Box(Modifier.padding(bottom = 10.dp)) {
                    GlasmioGroupedList(Modifier.pocketReduceBorder(PocketGroupedShape)) {
                        GlasmioListRow(
                            infoNotice,
                            systemName = "desktopcomputer",
                            onClick = { infoNotice = "" },
                            showTopSeparator = false,
                            showDisclosure = false,
                        )
                    }
                }
            }
            if (notice.isNotEmpty()) item("notice", contentType = "notice") {
                Box(Modifier.padding(bottom = 10.dp)) {
                    GlasmioGroupedList(Modifier.pocketReduceBorder(PocketGroupedShape)) {
                        GlasmioListRow(notice, titleColor = GlasmioTheme.colors.destructive,
                            onClick = { notice = "" }, showTopSeparator = false, showDisclosure = false)
                    }
                }
            }
            if (readFailed) item("retry", contentType = "retry") {
                Box(Modifier.padding(bottom = 10.dp)) {
                    GlasmioButton(onClick = ::reload) { Text(s("刷新失败，点击重试", "Refresh failed. Retry")) }
                }
            }
            val stored = result?.update?.getLong("packageStoredBytes") ?: 0L
            if (stored > 0 || result?.update?.getBoolean("packageDeleteRetry") == true) item("updatePackage", contentType = "updatePackage") {
                Box(Modifier.padding(bottom = 10.dp)) {
                    GlasmioGroupedList(Modifier.pocketReduceBorder(PocketGroupedShape)) {
                        GlasmioListRow(
                            s("管理更新安装包", "Manage update package"), systemName = "app.badge",
                            detail = DownloadTasks.amount(stored), showTopSeparator = false, onClick = { AppUpdates.open(host) }
                        )
                    }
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
                    if (window.newer) item("first", contentType = "first") {
                        Box(Modifier.padding(bottom = 8.dp)) { SmallAction(s("回到第一条", "First")) { navigate() } }
                    }
                    items(
                        items = flatEntries,
                        key = { it.itemKey },
                        contentType = { if (it is DownloadListEntry.SectionHeader) "sectionHeader" else "downloadRow" },
                    ) { entry ->
                        when (entry) {
                            is DownloadListEntry.SectionHeader -> {
                                PocketSectionTitle(
                                    entry.title,
                                    Modifier.padding(top = 4.dp, bottom = 2.dp),
                                )
                            }
                            is DownloadListEntry.FileRow -> {
                                VirtualizedDownloadRow(
                                    s = s,
                                    model = entry.model.copy(
                                        selectable = collecting && entry.model.selectable,
                                        picked = entry.model.publication in selected),
                                    position = entry.position,
                                    rowByKey = current,
                                    onOpenMenu = { model, bounds ->
                                        lastMenuModel = model
                                        menuAnchorBounds = bounds
                                        activeMenuModel = model
                                    },
                                )
                            }
                        }
                    }
                    if (window.previous.isNotEmpty() || window.next.isNotEmpty()) item("pager", contentType = "pager") {
                        Box(Modifier.padding(top = 4.dp, bottom = 8.dp)) {
                            ScrollingActions {
                                if (window.previous.isNotEmpty()) SmallAction(s("上一页", "Previous")) { navigate(window.previous) }
                                if (window.next.isNotEmpty()) SmallAction(s("下一页", "Next")) { navigate(window.next) }
                            }
                        }
                    }
                }
            } else if (!readFailed) item("loading", contentType = "loading") {
                Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                    GlasmioProgressIndicator()
                }
            }
        }

        // Single hoisted overflow menu (only expanded when user taps '···')
        LaunchedEffect(activeMenuModel) {
            if (activeMenuModel == null) { delay(350); lastMenuModel = null }
        }
        val menuModel = activeMenuModel ?: lastMenuModel
        if (menuModel != null) {
            val hasPcPeer = activeMenuModel != null && LinkSnapshots.peers.observe(host).isNotEmpty()
            val itemCount = if (menuModel.saved) (if (hasPcPeer) 5 else 4) else if (menuModel.controllable) 3 else 1
            GlasmioMenu(
                expanded = activeMenuModel != null,
                onExpandedChange = { if (!it) activeMenuModel = null },
                itemCount = itemCount,
                externalAnchorBounds = menuAnchorBounds,
                keepAnchorVisible = true,
                morphFromAnchor = false,
                menuWidth = if (hasPcPeer) 184.dp else 176.dp,
                expandFromAnchor = Alignment.End,
                anchor = {},
            ) { backdrop, close ->
                val targetRow = rowByKey[menuModel.key]?.takeIf { DownloadCollection.key(it) == menuModel.publication }
                if (menuModel.saved) {
                    if (hasPcPeer) {
                        GlasmioMenuItem(s("发到电脑", "Send to PC"), {
                            close()
                            targetRow?.let { row ->
                                useFile(row) { savedRow ->
                                    notice = ""
                                    infoNotice = s("正在加密发往电脑…", "Sending to PC…")
                                    LumaLinkManager.sendDownloadedFileToPc(
                                        host, "", savedRow, LumaLinkProtocol.SCOPE_WORKBENCH
                                    ) { ok, _, msg ->
                                        if (ok) {
                                            infoNotice = msg
                                            notice = ""
                                        } else {
                                            infoNotice = ""
                                            notice = msg
                                        }
                                    }
                                }
                            }
                        }, systemName = "desktopcomputer", backdrop = backdrop)
                    }
                    GlasmioMenuItem(s("分享", "Share"), {
                        close()
                        targetRow?.let { row -> useFile(row) { SavedFileActions.share(host, it) } }
                    }, systemName = "square.and.arrow.up", backdrop = backdrop)
                    GlasmioMenuItem(s("另存为", "Save As"), {
                        close()
                        targetRow?.let { row -> useFile(row) { actions.export(it) } }
                    }, systemName = "folder", backdrop = backdrop)
                    GlasmioMenuItem(s("详细信息", "Details"), {
                        close()
                        targetRow?.let { row -> useFile(row) { actions.details(it) } }
                    }, systemName = "info.circle", backdrop = backdrop)
                    GlasmioMenuItem(s("删除", "Delete"), {
                        close()
                        targetRow?.let { row -> useFile(row) { deletion = listOf(it) } }
                    }, destructive = true, systemName = "trash", backdrop = backdrop)
                } else {
                    if (menuModel.controllable) {
                        GlasmioMenuItem(if (menuModel.paused) s("继续下载", "Resume") else s("暂停", "Pause"), {
                            close()
                            targetRow?.let { row ->
                                DownloadTaskControls.send(host, row, if (menuModel.paused) DownloadTaskControls.RESUME else DownloadTaskControls.PAUSE)
                            }
                        }, systemName = if (menuModel.paused) "play.fill" else "pause.fill", backdrop = backdrop)
                        GlasmioMenuItem(s("取消下载", "Cancel download"), {
                            close()
                            cancellation = targetRow
                        }, destructive = true, systemName = "xmark.circle", backdrop = backdrop)
                    }
                    GlasmioMenuItem(s("任务详情", "Task details"), {
                        close()
                        targetRow?.let { DesignDownloads.open(host, it, actions) }
                    }, systemName = "info.circle", backdrop = backdrop)
                }
            }
        }

        SelectionReview(s, review) { review = false }
        Confirmations(s)
        return spec
    }

    @Composable
    private fun VirtualizedDownloadRow(
        s: WorkspaceStrings,
        model: DownloadRowUi,
        position: GroupPosition,
        rowByKey: (DownloadRowUi) -> JSONObject?,
        onOpenMenu: (DownloadRowUi, Rect?) -> Unit,
    ) {
        val colors = LocalGlassColors.current
        val dark = colors.isDark
        val warm = AppAppearance.warm()
        val haptics = LocalHapticFeedback.current

        val rowShape = when (position) {
            GroupPosition.SINGLE -> GROUP_SINGLE_SHAPE
            GroupPosition.FIRST -> GROUP_FIRST_SHAPE
            GroupPosition.MIDDLE -> RectangleShape
            GroupPosition.LAST -> GROUP_LAST_SHAPE
        }
        val showTopDivider = position == GroupPosition.MIDDLE || position == GroupPosition.LAST
        val bottomGap = if (position == GroupPosition.SINGLE || position == GroupPosition.LAST) 10.dp else 0.dp

        val neutralPillFill = when {
            dark -> Color(0xFF2C2C32)
            warm -> Color(0xFFEFE8DC)
            else -> Color(0xFFF0F0F5)
        }
        val neutralPillInk = when {
            dark -> Color(0xFFF2F2F7)
            warm -> Color(0xFF30251C)
            else -> Color(0xFF1C1C1E)
        }
        val accentPillFill = when {
            dark -> Color(0xFF1B2F47)
            warm -> Color(0xFFEFE3D4)
            else -> Color(0xFFE8F1FD)
        }
        val accentPillInk = when {
            dark -> Color(0xFF6CB7FF)
            warm -> Color(0xFF8C4918)
            else -> Color(0xFF0062CC)
        }
        val moreTint = when {
            dark -> Color(0xFFA8A8B0)
            warm -> Color(0xFF6E5D4E)
            else -> Color(0xFF5C5C62)
        }
        val dividerColor = if (dark) Color.White.copy(alpha = 0.08f) else colors.separator.copy(alpha = 0.50f)
        val coordsHolder = remember { arrayOfNulls<LayoutCoordinates>(1) }

        fun openOrInstall() {
            val row = rowByKey(model) ?: return
            if (model.saved) useFile(row) { SavedFileActions.open(host, it) }
            else DesignDownloads.open(host, row, actions)
        }

        fun togglePause() {
            val row = rowByKey(model) ?: return
            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            DownloadTaskControls.send(
                host,
                row,
                if (model.paused) DownloadTaskControls.RESUME else DownloadTaskControls.PAUSE,
            )
        }

        Column(
            Modifier
                .fillMaxWidth()
                .padding(bottom = bottomGap)
                .clip(rowShape)
                .background(colors.elevatedBackground)
                .pocketReduceBorder(rowShape),
        ) {
            if (showTopDivider) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 68.dp, end = 14.dp)
                        .height(0.5.dp)
                        .background(dividerColor),
                )
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable {
                        val row = rowByKey(model) ?: return@clickable
                        when {
                            model.selectable -> toggle(row)
                            model.saved -> useFile(row) { SavedFileActions.open(host, it) }
                            else -> DesignDownloads.open(host, row, actions)
                        }
                    }
                    .semantics { if (model.selectable) this.selected = model.picked }
                    .padding(start = 14.dp, end = 10.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Leading: multi-select radio OR 42dp flagship folded-paper / media tile
                if (model.selectable) {
                    Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) {
                        SfIcon(
                            if (model.picked) "checkmark.circle.fill" else "circle",
                            null,
                            size = 25.dp,
                            tint = if (model.picked) colors.accent else colors.secondaryContent,
                        )
                    }
                } else {
                    DownloadFormatBadge(model)
                }

                // Middle: Pre-trimmed filename (max 2 lines) + crisp single-line metadata
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        model.displayName,
                        fontSize = 15.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.content,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clearAndSetSemantics { contentDescription = model.name },
                    )
                    Text(
                        model.metadata,
                        style = PocketType.rowSubtitle,
                        color = colors.secondaryContent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                // Trailing: calm borderless tonal pill [打开 / 安装] + borderless [···] icon
                if (!collecting || !model.saved) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (model.saved) {
                            val ctaLabel = if (model.isApk) s("安装", "Install") else s("打开", "Open")
                            val pillFill = if (model.isApk) accentPillFill else neutralPillFill
                            val pillInk = if (model.isApk) accentPillInk else neutralPillInk
                            Box(
                                Modifier
                                    .height(30.dp)
                                    .clip(CircleShape)
                                    .background(pillFill)
                                    .clickable(role = Role.Button) {
                                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                        openOrInstall()
                                    }
                                    .padding(horizontal = 13.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    ctaLabel,
                                    fontSize = 12.5.sp,
                                    fontWeight = if (model.isApk) FontWeight.SemiBold else FontWeight.Medium,
                                    color = pillInk,
                                    maxLines = 1,
                                )
                            }
                        } else if (model.controllable) {
                            val ctlLabel = if (model.paused) s("继续", "Resume") else s("暂停", "Pause")
                            Box(
                                Modifier
                                    .height(30.dp)
                                    .clip(CircleShape)
                                    .background(accentPillFill)
                                    .clickable(role = Role.Button, onClick = ::togglePause)
                                    .padding(horizontal = 13.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    ctlLabel,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = accentPillInk,
                                    maxLines = 1,
                                )
                            }
                        }

                        Box(
                            Modifier
                                .size(34.dp)
                                .onGloballyPositioned { coordsHolder[0] = it }
                                .clip(CircleShape)
                                .clickable(role = Role.Button) {
                                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                    onOpenMenu(model, coordsHolder[0]?.takeIf { it.isAttached }?.boundsInWindow())
                                }
                                .semantics { contentDescription = s("管理 ", "Manage ") + model.name },
                            contentAlignment = Alignment.Center,
                        ) {
                            SfIcon("ellipsis", null, size = 16.dp, tint = moreTint)
                        }
                    }
                }
            }

            if (!model.saved) {
                TaskProgress(s, model)
            }
        }
    }

    @Composable
    private fun FormatTagPill(label: String, color: Color, modifier: Modifier = Modifier) {
        Box(
            modifier
                .width(29.dp)
                .height(14.dp)
                .clip(FORMAT_TAG_SHAPE)
                .background(color),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                label,
                color = Color.White,
                fontSize = if (label.length >= 4) 7.5.sp else 8.5.sp,
                lineHeight = 10.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = if (label.length >= 4) 0.1.sp else 0.35.sp,
                maxLines = 1,
            )
        }
    }

    @Composable
    private fun PaperSheetBadge(spec: FormatBadgeSpec) {
        val colors = LocalGlassColors.current
        val dark = colors.isDark
        val warm = AppAppearance.warm()
        val paperFill = when {
            dark -> Color(0xFF2A2A31)
            warm -> Color(0xFFFFFDF8)
            else -> Color.White
        }
        val paperStroke = when {
            dark -> Color(0xFF464652)
            warm -> Color(0xFFD6CBB9)
            else -> Color(0xFFD8D8E0)
        }
        val foldFill = when {
            dark -> Color(0xFF3A3A44)
            warm -> Color(0xFFEDE4D5)
            else -> Color(0xFFEBEBF0)
        }
        val detailInk = when {
            dark -> Color(0xFF565664)
            warm -> Color(0xFFDAD0BE)
            else -> Color(0xFFD4D4DC)
        }
        val sheetPath = remember { Path() }
        val foldPath = remember { Path() }

        Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(width = 34.dp, height = 40.dp)) {
                Canvas(Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val r = 5.dp.toPx()
                    val fold = 8.5.dp.toPx()
                    val crease = 1.5.dp.toPx()

                    sheetPath.reset()
                    sheetPath.moveTo(r, 0f)
                    sheetPath.lineTo(w - fold, 0f)
                    sheetPath.lineTo(w, fold)
                    sheetPath.lineTo(w, h - r)
                    sheetPath.quadraticTo(w, h, w - r, h)
                    sheetPath.lineTo(r, h)
                    sheetPath.quadraticTo(0f, h, 0f, h - r)
                    sheetPath.lineTo(0f, r)
                    sheetPath.quadraticTo(0f, 0f, r, 0f)
                    sheetPath.close()

                    foldPath.reset()
                    foldPath.moveTo(w - fold, 0f)
                    foldPath.lineTo(w - fold, fold - crease)
                    foldPath.quadraticTo(w - fold, fold, w - fold + crease, fold)
                    foldPath.lineTo(w, fold)
                    foldPath.close()

                    drawPath(sheetPath, color = paperFill)
                    drawPath(foldPath, color = foldFill)
                    drawPath(sheetPath, color = paperStroke, style = Stroke(width = 0.75.dp.toPx()))
                    drawPath(foldPath, color = paperStroke.copy(alpha = 0.75f), style = Stroke(width = 0.6.dp.toPx()))

                    val strokePx = 1.5.dp.toPx()
                    when (spec.badgeKind) {
                        FormatBadgeKind.PAPER_SHEET -> {
                            val gx = 6.dp.toPx()
                            val gy = 7.5.dp.toPx()
                            val gw = 14.5.dp.toPx()
                            val gh = 9.dp.toPx()
                            val thin = 1.15.dp.toPx()
                            drawRect(detailInk, topLeft = Offset(gx, gy), size = Size(gw, gh), style = Stroke(thin))
                            drawLine(detailInk, Offset(gx, gy + gh * 0.5f), Offset(gx + gw, gy + gh * 0.5f), thin)
                            drawLine(detailInk, Offset(gx + gw * 0.5f, gy), Offset(gx + gw * 0.5f, gy + gh), thin)
                        }
                        FormatBadgeKind.PAPER_SLIDE -> {
                            val sx = 6.dp.toPx()
                            val sy = 7.5.dp.toPx()
                            val sw = 15.dp.toPx()
                            val sh = 8.5.dp.toPx()
                            val thin = 1.2.dp.toPx()
                            drawRect(detailInk, topLeft = Offset(sx, sy), size = Size(sw, sh), style = Stroke(thin))
                            drawLine(detailInk, Offset(sx + sw * 0.5f, sy + sh), Offset(sx + sw * 0.5f, sy + sh + 2.dp.toPx()), thin, StrokeCap.Round)
                        }
                        FormatBadgeKind.PAPER_ARCHIVE -> {
                            val cx = 13.5.dp.toPx()
                            val tick = 2.4.dp.toPx()
                            for (i in 0..3) {
                                val y = (5.5f + i * 3.1f).dp.toPx()
                                val dx = if (i % 2 == 0) -tick else 0f
                                drawLine(detailInk, Offset(cx + dx, y), Offset(cx + dx + tick, y), strokePx, StrokeCap.Round)
                            }
                        }
                        else -> {
                            val lx = 6.dp.toPx()
                            drawLine(detailInk, Offset(lx, 9.5.dp.toPx()), Offset(18.5.dp.toPx(), 9.5.dp.toPx()), strokePx, StrokeCap.Round)
                            drawLine(detailInk, Offset(lx, 14.dp.toPx()), Offset(23.dp.toPx(), 14.dp.toPx()), strokePx, StrokeCap.Round)
                        }
                    }
                }
                FormatTagPill(
                    label = spec.extLabel,
                    color = spec.bannerColor,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 4.dp),
                )
            }
        }
    }

    @Composable
    private fun DownloadFormatBadge(model: DownloadRowUi) {
        val colors = LocalGlassColors.current
        val dark = colors.isDark
        val spec = model.badge

        when (spec.badgeKind) {
            FormatBadgeKind.PAPER_DOC,
            FormatBadgeKind.PAPER_SHEET,
            FormatBadgeKind.PAPER_SLIDE,
            FormatBadgeKind.PAPER_ARCHIVE -> {
                PaperSheetBadge(spec)
                return
            }
            else -> Unit
        }

        val context = LocalContext.current
        var thumb by remember(model.publication, spec.isImage, model.saved) {
            mutableStateOf(if (spec.isImage && model.saved) DownloadThumbCache.peek(model.publication) else null)
        }
        if (spec.isImage && model.saved && thumb == null) {
            LaunchedEffect(model.publication) {
                thumb = DownloadThumbCache.load(context.applicationContext, model)
            }
        }

        val currentThumb = thumb
        if (currentThumb != null) {
            Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .size(38.dp)
                        .clip(FORMAT_TILE_SHAPE)
                        .border(0.5.dp, if (dark) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.10f), FORMAT_TILE_SHAPE),
                ) {
                    Image(
                        bitmap = currentThumb,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                    FormatTagPill(
                        label = spec.extLabel,
                        color = spec.bannerColor.copy(alpha = 0.90f),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 3.dp),
                    )
                }
            }
            return
        }

        val tileShape = if (spec.badgeKind == FormatBadgeKind.APP_PACKAGE) FORMAT_APK_SHAPE else FORMAT_TILE_SHAPE
        val tileFill = when (spec.badgeKind) {
            FormatBadgeKind.APP_PACKAGE -> if (dark) Color(0xFF1B3428) else Color(0xFFE8F6EE)
            FormatBadgeKind.IMAGE_MEDIA -> if (dark) Color(0xFF31261B) else Color(0xFFFAF2E6)
            FormatBadgeKind.VIDEO_MEDIA -> if (dark) Color(0xFF282038) else Color(0xFFF3EEFF)
            FormatBadgeKind.AUDIO_MEDIA -> if (dark) Color(0xFF361E2B) else Color(0xFFFCEBF2)
            FormatBadgeKind.ENV_BUNDLE -> if (dark) Color(0xFF30241A) else Color(0xFFF5ECE2)
            else -> spec.bannerColor.copy(alpha = if (dark) 0.22f else 0.12f)
        }
        val tileRim = if (dark) spec.darkIconTint.copy(alpha = 0.28f) else spec.bannerColor.copy(alpha = 0.22f)
        val iconTint = if (dark) spec.darkIconTint else spec.bannerColor

        Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .size(38.dp)
                    .clip(tileShape)
                    .background(tileFill)
                    .border(0.75.dp, tileRim, tileShape),
            ) {
                Box(
                    Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    SfIcon(spec.iconSymbol, null, size = 14.5.dp, tint = iconTint)
                }
                FormatTagPill(
                    label = spec.extLabel,
                    color = spec.bannerColor,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 3.dp),
                )
            }
        }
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
            if (text.text.isNotEmpty() || draft != null || query.text.isNotEmpty()) {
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
                            draft = text.text
                            main.removeCallbacks(delayedSearch)
                            main.postDelayed(delayedSearch, 200)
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
        scopes: UiRows<Pair<String,String>>?,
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
            val owners = scopes.orEmpty().map { (key, name) ->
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
    private fun SelectionBar(s: WorkspaceStrings, addPage: () -> Unit, review: () -> Unit) {
        ScrollingActions {
            SmallAction(s("选本页", "Select page")) {
                addPage()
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

    private val cobalt = Color(0xFF0062CC)

    @Composable
    private fun TaskProgress(s: WorkspaceStrings, model: DownloadRowUi) {
        val colors = LocalGlassColors.current
        val barTint = if (colors.isDark) Color(0xFF6CB7FF) else cobalt
        Column(Modifier.fillMaxWidth().padding(start = 70.dp, end = 16.dp, bottom = 12.dp),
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
