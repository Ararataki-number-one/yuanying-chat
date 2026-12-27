package local.pocketchat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.scaffold.*
import io.github.neoruaa.glasmio.ui.*
import org.json.JSONObject

@Composable
internal fun DownloadsController.VirtualizedDownloadRow(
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
