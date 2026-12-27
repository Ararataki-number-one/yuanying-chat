package local.pocketchat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject

internal fun PluginManifest.ui() = ManifestUi(id,kind,category,entryUrl,displayName(false),displayName(true),
    displayDescription(false),displayDescription(true),iconSymbol,accentHex,defaultWidgetSize,sizeBytes,UiRows(supportedSites))

internal fun PluginStore.InstalledPlugin.card(): PluginCardUi {
    val data = record.widgetDataJson
    return PluginCardUi(manifest.ui(),displayTitle(false),displayTitle(true),effectiveWidgetSize(),
        effectiveAccentHex(),effectiveIconSymbol(),
        UiRows(if (manifest.kind == PluginManifest.KIND_WIDGET_MEMO) parseMemoItems(data) else emptyList()),
        if (manifest.kind == PluginManifest.KIND_WIDGET_TIMER) parseTimerMinutes(data) else 25,
        if (manifest.kind == PluginManifest.KIND_WIDGET_NOTE) parseNoteBody(this) else "",record.sha256)
}

internal fun parseMemoItems(json: String?): List<MemoItem> {
    if (json.isNullOrBlank()) return emptyList()
    return runCatching {
        val root = JSONObject(json)
        val arr = root.optJSONArray("items") ?: return emptyList()
        val out = ArrayList<MemoItem>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val text = o.optString("text", "").trim()
            if (text.isEmpty()) continue
            val id = o.optString("id", "m$i").ifBlank { "m$i" }
            out.add(MemoItem(id, text, o.optBoolean("done", false)))
        }
        out
    }.getOrDefault(emptyList())
}

internal fun serializeMemoItems(items: List<MemoItem>): String {
    val arr = JSONArray()
    items.forEach { item ->
        arr.put(JSONObject().put("id", item.id).put("text", item.text).put("done", item.done))
    }
    return JSONObject().put("items", arr).toString()
}

internal fun parseTimerMinutes(json: String?): Int {
    if (json.isNullOrBlank()) return 25
    return runCatching { JSONObject(json).optInt("minutes", 25).coerceIn(1, 180) }.getOrDefault(25)
}

internal fun parseNoteBody(plugin: PluginStore.InstalledPlugin): String {
    val raw = plugin.record.widgetDataJson
    if (raw.isNotBlank()) {
        val fromData = runCatching { JSONObject(raw).optString("text", "") }.getOrDefault("")
        if (fromData.isNotBlank()) return fromData
    }
    return plugin.manifest.rules.optString("initialText", plugin.manifest.description)
}

internal fun widgetSizeLabel(size: String, s: WorkspaceStrings): String = when (size) {
    PluginManifest.SIZE_2X2 -> "2×2"
    PluginManifest.SIZE_2X1 -> "2×1"
    PluginManifest.SIZE_DIVIDER -> s("分区", "Bar")
    else -> "1×1"
}
