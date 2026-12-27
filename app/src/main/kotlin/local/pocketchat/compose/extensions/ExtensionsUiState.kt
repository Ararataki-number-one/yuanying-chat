package local.pocketchat

import androidx.compose.runtime.Immutable
import androidx.compose.ui.layout.LayoutCoordinates

@Immutable
internal data class ManifestUi(val id: String, val kind: String, val category: String, val entryUrl: String,
    val name: String, val en: String, val description: String, val enDescription: String,
    val iconSymbol: String, val accentHex: String, val defaultWidgetSize: String,
    val sizeBytes: Long, val supportedSites: UiRows<String>) {
    fun displayName(english: Boolean) = if (english) en else name
    fun displayDescription(english: Boolean) = if (english) enDescription else description
}

@Immutable
internal data class PluginCardUi(val manifest: ManifestUi, val zh: String, val en: String,
    val size: String, val accent: String, val icon: String, val memo: UiRows<MemoItem>,
    val minutes: Int, val body: String, val digest: String) {
    fun displayTitle(english: Boolean) = if (english) en else zh
    fun effectiveWidgetSize() = size
    fun effectiveAccentHex() = accent
    fun effectiveIconSymbol() = icon
}

internal class WidgetAnchor(var coordinates: LayoutCoordinates? = null)

@Immutable
internal data class MemoItem(
    val id: String,
    val text: String,
    val done: Boolean,
)
