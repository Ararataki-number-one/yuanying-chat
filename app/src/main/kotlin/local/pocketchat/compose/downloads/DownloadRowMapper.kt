package local.pocketchat

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.semantics.*
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.scaffold.*
import io.github.neoruaa.glasmio.ui.*
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import org.json.JSONObject

@Immutable
internal data class DownloadProjection(
    val english: Boolean, val zone: String, val total: Int, val start: Int, val fileCount: Int,
    val previous: String, val next: String, val newer: Boolean, val activeCount: Int,
    val stored: Long, val storedLabel: String, val retry: Boolean, val busy: Boolean,
    val entries: UiRows<DownloadListEntry>, val scopes: UiRows<Pair<String, String>>,
)

internal class DownloadRowMapper {
    // Worker-confined page cache: unchanged saved rows survive unrelated progress invalidations.
    private data class RowStamp(val day: Long, val zone: String, val english: Boolean,
        val label: String, val row: String)
    private val savedRows = object : LinkedHashMap<RowStamp, DownloadRowUi>(128, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<RowStamp, DownloadRowUi>?) = size > 120
    }
    fun project(result: DownloadDisplayCache.Page, s: WorkspaceStrings, sort: Int): Pair<DownloadProjection, Map<String, JSONObject>> {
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
        val stored = result.update?.getLong("packageStoredBytes") ?: 0L
        val snapshot = DownloadProjection(
            s.english, result.zone.id, window.total, window.start, files.size, window.previous, window.next,
            window.newer, result.activeCount, stored, if (stored > 0) DownloadTasks.amount(stored) else "",
            result.update?.getBoolean("packageDeleteRetry") == true, models.any { DownloadListPolicy.busy(it.state) },
            UiRows(entries), UiRows(result.scopes.map { it.key to it.value }),
        )
        return snapshot to map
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
}
