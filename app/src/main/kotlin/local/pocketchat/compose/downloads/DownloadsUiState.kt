package local.pocketchat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.scaffold.*
import io.github.neoruaa.glasmio.ui.*

internal enum class DownloadTimeBucket { ACTIVE, TODAY, THIS_WEEK, EARLIER }
internal enum class GroupPosition { SINGLE, FIRST, MIDDLE, LAST }

internal val GROUP_SINGLE_SHAPE = RoundedCornerShape(24.dp)
internal val GROUP_FIRST_SHAPE = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
internal val GROUP_LAST_SHAPE = RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp)
internal val FORMAT_TILE_SHAPE = RoundedCornerShape(10.dp)
internal val FORMAT_APK_SHAPE = RoundedCornerShape(11.dp)
internal val FORMAT_TAG_SHAPE = RoundedCornerShape(4.dp)

internal enum class FormatBadgeKind {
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
internal data class FormatBadgeSpec(
    val extLabel: String,
    val iconSymbol: String,
    val bannerColor: Color,
    val darkIconTint: Color,
    val badgeKind: FormatBadgeKind,
    val isImage: Boolean = false,
)

@Immutable
internal data class DownloadRowUi(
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
internal sealed interface DownloadListEntry {
    val itemKey: String

    @Immutable
    data class SectionHeader(override val itemKey: String, val title: String) : DownloadListEntry

    @Immutable
    data class FileRow(val model: DownloadRowUi, val position: GroupPosition) : DownloadListEntry {
        override val itemKey: String get() = model.key
    }
}
