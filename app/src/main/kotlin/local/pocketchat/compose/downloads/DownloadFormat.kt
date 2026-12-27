package local.pocketchat

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Dp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.scaffold.*
import io.github.neoruaa.glasmio.ui.*
import java.util.Locale

internal fun formatExtensionOf(name: String): String {
    val clean = name.trim()
    val dot = clean.lastIndexOf('.')
    if (dot <= 0 || dot >= clean.length - 1) return ""
    val ext = clean.substring(dot + 1).trim()
    if (ext.length > 8 || !ext.all { it.isLetterOrDigit() }) return ""
    return ext.uppercase(Locale.ROOT)
}

internal fun resolveFormatBadge(name: String, kind: Int, saved: Boolean, isBusy: Boolean, s: WorkspaceStrings): FormatBadgeSpec {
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
internal fun compactDisplayName(name: String): String {
    if (name.length <= 44) return name
    val dot = name.lastIndexOf('.')
    val keepTail = if (dot in 1 until name.length - 1 && name.length - dot <= 10) {
        (name.length - dot + 6).coerceAtMost(18)
    } else 10
    val keepHead = (38 - keepTail).coerceAtLeast(16)
    if (keepHead + keepTail + 1 >= name.length) return name
    return name.substring(0, keepHead) + "…" + name.substring(name.length - keepTail)
}

internal fun Modifier.fullBleedHorizontal(bleed: Dp): Modifier = this.layout { measurable, constraints ->
    val bleedPx = bleed.roundToPx()
    val expandedMax = if (constraints.hasBoundedWidth) constraints.maxWidth + bleedPx * 2 else constraints.maxWidth
    val placeable = measurable.measure(constraints.copy(minWidth = expandedMax, maxWidth = expandedMax))
    layout(constraints.maxWidth, placeable.height) {
        placeable.placeRelative(-bleedPx, 0)
    }
}
