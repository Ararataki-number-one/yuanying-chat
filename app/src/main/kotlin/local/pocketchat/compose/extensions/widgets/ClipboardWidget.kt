package local.pocketchat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.*

@Composable
internal fun ExtensionsController.ClipboardWidgetBody(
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
    val clip = clipboardSnippet
    val hasPcPeer = LinkSnapshots.peers.observe(host).isNotEmpty()
    var inboxVersion by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) {
        val subscription = InboxSubscription { inboxVersion++ }
        val listener = SyncedWorkbenchStore.InboxListener { subscription.changed() }
        SyncedWorkbenchStore.addInboxListener(listener)
        inboxVersion++
        onDispose {
            subscription.dispose()
            SyncedWorkbenchStore.removeInboxListener(listener)
        }
    }
    val pcClipInbox = remember(inboxVersion) { SyncedWorkbenchStore.latestClipboardInbox() }
    val effectiveClip = clip.ifBlank { pcClipInbox?.content.orEmpty() }
    val cloudTarget = if (effectiveClip.isNotBlank() && CloudDriveResolver.looksLikeCloudShare(effectiveClip)) {
        installedPlugin(PluginManifest.ID_CLOUD_DRIVE)
    } else null
    val mediaTarget = if (effectiveClip.isNotBlank() && MediaLinkResolver.looksLikeMediaShare(effectiveClip)) {
        installedPlugin(PluginManifest.ID_VIDEO_MEDIA)
    } else null
    val preview = when {
        clip.isNotBlank() -> clip
        pcClipInbox != null -> s("来自电脑：", "From PC: ") + pcClipInbox.content
        else -> s("剪贴板暂无文本，复制链接后自动雷达识别", "Clipboard empty · Copy links to detect")
    }

    when (size) {
        PluginManifest.SIZE_1X1 -> {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                WidgetTopBar(plugin, title, null, baseAccent, accentInk, true, editMode, coordsHolder, onOpenMenu)
                Text(
                    preview,
                    style = PocketType.rowSubtitle.copy(fontSize = 12.sp),
                    color = colors.secondaryContent,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!editMode) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        WidgetMiniChip(s("刷新", "Scan"), baseAccent, accentInk, dark) {
                            inboxVersion++
                            clipboardSnippet = readClipboardText(host).trim()
                        }
                    }
                }
            }
        }
        PluginManifest.SIZE_2X1 -> {
            WidgetTopBar(
                plugin = plugin,
                title = title,
                subtitle = preview,
                baseAccent = baseAccent,
                accentInk = accentInk,
                compact = false,
                editMode = editMode,
                coordsHolder = coordsHolder,
                onOpenMenu = onOpenMenu,
                trailing = {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        when {
                            cloudTarget != null -> WidgetMiniChip(s("网盘解析", "Parse"), baseAccent, accentInk, dark) {
                                launchPlugin(cloudTarget, effectiveClip)
                            }
                            mediaTarget != null -> WidgetMiniChip(s("视频解析", "Parse"), baseAccent, accentInk, dark) {
                                launchPlugin(mediaTarget, effectiveClip)
                            }
                            hasPcPeer && effectiveClip.isNotBlank() -> WidgetMiniChip(s("电脑代下", "PC DL"), baseAccent, accentInk, dark) {
                                val kind = if (CloudDriveResolver.looksLikeCloudShare(effectiveClip)) "cloud" else "video"
                                PcRemoteTransferSheet.show(host, null, initialTab = 0, initialInput = effectiveClip, initialKind = kind)
                            }
                            else -> WidgetMiniChip(s("刷新", "Scan"), baseAccent, accentInk, dark) {
                                inboxVersion++
                            clipboardSnippet = readClipboardText(host).trim()
                            }
                        }
                        if (hasPcPeer && (cloudTarget != null || mediaTarget != null)) {
                            WidgetMiniChip(s("电脑代下", "PC DL"), baseAccent, accentInk, dark) {
                                val kind = if (cloudTarget != null) "cloud" else "video"
                                PcRemoteTransferSheet.show(host, null, initialTab = 0, initialInput = effectiveClip, initialKind = kind)
                            }
                        }
                        if (clip.isNotBlank()) {
                            Box(
                                Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(pocketInputWellFill(colors))
                                    .clickable(role = Role.Button) {
                                        clearClipboardText(host)
                                        clipboardSnippet = ""
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                SfIcon("trash", null, size = 12.dp, tint = colors.secondaryContent)
                            }
                        }
                    }
                },
            )
        }
        else -> {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                WidgetTopBar(
                    plugin = plugin,
                    title = title,
                    subtitle = s("实时剪贴板预览 · 智能识别分享链接", "Live clipboard · Smart link radar"),
                    baseAccent = baseAccent,
                    accentInk = accentInk,
                    compact = false,
                    editMode = editMode,
                    coordsHolder = coordsHolder,
                    onOpenMenu = onOpenMenu,
                )
                Text(
                    preview,
                    style = PocketType.rowSubtitle.copy(fontSize = 13.sp, lineHeight = 19.sp),
                    color = colors.content,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(BENTO_SUB_PILL_SHAPE)
                        .background(pocketInputWellFill(colors))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                )
                if (!editMode) {
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        PluginTonalActionPill(s("刷新雷达", "Refresh"), "arrow.clockwise", accent = true) {
                            inboxVersion++
                            clipboardSnippet = readClipboardText(host).trim()
                        }
                        if (cloudTarget != null) {
                            PluginTonalActionPill(s("网盘解析", "Cloud Parse"), "icloud.and.arrow.down", accent = true) {
                                launchPlugin(cloudTarget, effectiveClip)
                            }
                        } else if (mediaTarget != null) {
                            PluginTonalActionPill(s("视频解析", "Media Parse"), "play.rectangle.on.rectangle", accent = true) {
                                launchPlugin(mediaTarget, effectiveClip)
                            }
                        }
                        if (hasPcPeer && effectiveClip.isNotBlank()) {
                            PocketLinkSecondaryButton(
                                label = s("交给电脑高速代下", "Offload to PC"),
                                onClick = {
                                    val kind = if (CloudDriveResolver.looksLikeCloudShare(effectiveClip)) "cloud" else "video"
                                    PcRemoteTransferSheet.show(host, null, initialTab = 0, initialInput = effectiveClip, initialKind = kind)
                                },
                                compact = true,
                            )
                        }
                        if (clip.isNotBlank()) {
                            PluginTonalActionPill(s("清空", "Clear"), "trash") {
                                clearClipboardText(host)
                                clipboardSnippet = ""
                            }
                        }
                    }
                }
            }
        }
    }
}
