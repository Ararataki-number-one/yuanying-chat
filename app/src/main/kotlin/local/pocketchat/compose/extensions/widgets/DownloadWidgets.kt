package local.pocketchat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.*

@Composable
internal fun ExtensionsController.CloudDriveWidgetBody(
    s: WorkspaceStrings,
    plugin: PluginCardUi,
    size: String,
    baseAccent: Color,
    accentInk: Color,
    editMode: Boolean,
    coordsHolder: WidgetAnchor,
    onOpenMenu: (Rect?) -> Unit,
) {
    val colors = LocalGlassColors.current
    val dark = colors.isDark
    val title = plugin.displayTitle(s.english)
    when (size) {
        PluginManifest.SIZE_1X1 -> {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                WidgetTopBar(plugin, title, null, baseAccent, accentInk, true, editMode, coordsHolder, onOpenMenu)
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        WidgetTagPill(s("蓝奏·123", "Lanzou"))
                        WidgetTagPill(s("夸克·直链", "Direct"))
                    }
                    if (!editMode) {
                        Text(
                            s("多网盘直存下载中心", "Save to Downloads"),
                            style = PocketType.rowSubtitle.copy(fontSize = 11.5.sp),
                            color = colors.secondaryContent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (!editMode) {
                    WidgetFullWidthActionPill(s("粘贴解析", "Paste & Parse"), "magnifyingglass", baseAccent)
                }
            }
        }
        PluginManifest.SIZE_2X1 -> {
            WidgetTopBar(
                plugin = plugin,
                title = title,
                subtitle = s("蓝奏云 · 123云盘 · 多网盘口令直存下载中心", "Lanzou · 123Pan · Multi-drive to Downloads"),
                baseAccent = baseAccent,
                accentInk = accentInk,
                compact = false,
                editMode = editMode,
                coordsHolder = coordsHolder,
                onOpenMenu = onOpenMenu,
                trailing = { WidgetMiniChip(s("解析", "Open"), baseAccent, accentInk, dark) },
            )
        }
        else -> {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                WidgetTopBar(
                    plugin = plugin,
                    title = title,
                    subtitle = s("手机直连或可选环境代理 · 直存下载中心", "Direct or space proxy · Saves to Downloads"),
                    baseAccent = baseAccent,
                    accentInk = accentInk,
                    compact = false,
                    editMode = editMode,
                    coordsHolder = coordsHolder,
                    onOpenMenu = onOpenMenu,
                )
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(
                        s("蓝奏云", "Lanzou"),
                        s("123云盘", "123Pan"),
                        s("夸克 / 百度", "Quark / Baidu"),
                        s("HTTP 直链", "Direct"),
                    ).forEach { tag ->
                        Text(
                            tag,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.secondaryContent,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(pocketInputWellFill(colors))
                                .padding(horizontal = 9.dp, vertical = 4.dp),
                            maxLines = 1,
                        )
                    }
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(BENTO_SUB_PILL_SHAPE)
                        .background(pocketInputWellFill(colors))
                        .border(0.75.dp, pocketControlBorder(colors).copy(alpha = 0.65f), BENTO_SUB_PILL_SHAPE)
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        SfIcon("magnifyingglass", null, size = 14.dp, tint = colors.tertiaryContent)
                        Text(
                            s("粘贴网盘分享口令或直链…", "Paste share link or code…"),
                            style = PocketType.rowSubtitle,
                            color = colors.secondaryContent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    WidgetMiniChip(s("解析", "Parse"), baseAccent, accentInk, dark)
                }
            }
        }
    }
}

@Composable
internal fun ExtensionsController.VideoDownloaderWidgetBody(
    s: WorkspaceStrings,
    plugin: PluginCardUi,
    size: String,
    baseAccent: Color,
    accentInk: Color,
    editMode: Boolean,
    coordsHolder: WidgetAnchor,
    onOpenMenu: (Rect?) -> Unit,
) {
    val colors = LocalGlassColors.current
    val dark = colors.isDark
    val title = plugin.displayTitle(s.english)
    when (size) {
        PluginManifest.SIZE_1X1 -> {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                WidgetTopBar(plugin, title, null, baseAccent, accentInk, true, editMode, coordsHolder, onOpenMenu)
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        WidgetTagPill(s("B站·抖音", "Bilibili"))
                        WidgetTagPill(s("小红书·HLS", "HLS"))
                    }
                    if (!editMode) {
                        Text(
                            s("原生 MediaMuxer 合流", "Native MP4 remux"),
                            style = PocketType.rowSubtitle.copy(fontSize = 11.5.sp),
                            color = colors.secondaryContent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (!editMode) {
                    WidgetFullWidthActionPill(s("粘贴解析", "Paste & Parse"), "play.fill", baseAccent)
                }
            }
        }
        PluginManifest.SIZE_2X1 -> {
            WidgetTopBar(
                plugin = plugin,
                title = title,
                subtitle = s("B站 DASH · 小红书图集 · 抖音 · 原生 MediaMuxer", "Bilibili DASH · Galleries · Native MediaMuxer"),
                baseAccent = baseAccent,
                accentInk = accentInk,
                compact = false,
                editMode = editMode,
                coordsHolder = coordsHolder,
                onOpenMenu = onOpenMenu,
                trailing = { WidgetMiniChip(s("解析", "Open"), baseAccent, accentInk, dark) },
            )
        }
        else -> {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                WidgetTopBar(
                    plugin = plugin,
                    title = title,
                    subtitle = s("原生 MediaMuxer 无损合流 MP4 · 支持高清图集", "Native MediaMuxer lossless MP4 & galleries"),
                    baseAccent = baseAccent,
                    accentInk = accentInk,
                    compact = false,
                    editMode = editMode,
                    coordsHolder = coordsHolder,
                    onOpenMenu = onOpenMenu,
                )
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(
                        s("B站 1080P", "Bilibili 1080P"),
                        s("小红书图集", "Galleries"),
                        s("抖音无水印", "Douyin"),
                        "HLS",
                        "M4A",
                    ).forEach { tag ->
                        Text(
                            tag,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.secondaryContent,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(pocketInputWellFill(colors))
                                .padding(horizontal = 9.dp, vertical = 4.dp),
                            maxLines = 1,
                        )
                    }
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(BENTO_SUB_PILL_SHAPE)
                        .background(pocketInputWellFill(colors))
                        .border(0.75.dp, pocketControlBorder(colors).copy(alpha = 0.65f), BENTO_SUB_PILL_SHAPE)
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        SfIcon("play.rectangle.on.rectangle", null, size = 14.dp, tint = colors.tertiaryContent)
                        Text(
                            s("粘贴视频 / 图集 / .m3u8 分享口令…", "Paste video, gallery, or .m3u8 link…"),
                            style = PocketType.rowSubtitle,
                            color = colors.secondaryContent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    WidgetMiniChip(s("解析", "Parse"), baseAccent, accentInk, dark)
                }
            }
        }
    }
}
