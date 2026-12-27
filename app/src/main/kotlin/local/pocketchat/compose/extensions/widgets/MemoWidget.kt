package local.pocketchat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.capsule.ContinuousRoundedRectangle
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.*

@Composable
internal fun ExtensionsController.MemoWidgetBody(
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
    val haptics = LocalHapticFeedback.current
    val items = plugin.memo
    val openCount = remember(items) { items.count { !it.done } }
    val doneCount = items.size - openCount
    val title = plugin.displayTitle(s.english)

    fun toggleItem(itemId: String) {
        if (editMode) return
        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        val next = items.map { if (it.id == itemId) it.copy(done = !it.done) else it }
        saveMemo(plugin.manifest.id, items, next)
    }

    when (size) {
        PluginManifest.SIZE_1X1 -> {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                WidgetTopBar(plugin, title, null, baseAccent, accentInk, true, editMode, coordsHolder, onOpenMenu)
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        s("$openCount 项待办", "$openCount open"),
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = accentInk,
                        maxLines = 1,
                    )
                    val firstOpen = items.firstOrNull { !it.done }?.text ?: s("全部已完成，点此新增", "All done · Tap to add")
                    Text(
                        firstOpen,
                        style = PocketType.rowSubtitle.copy(fontSize = 12.sp),
                        color = colors.secondaryContent,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        PluginManifest.SIZE_2X1 -> {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                WidgetTopBar(
                    plugin = plugin,
                    title = title,
                    subtitle = s("$doneCount/${items.size} 已完成", "$doneCount/${items.size} done"),
                    baseAccent = baseAccent,
                    accentInk = accentInk,
                    compact = false,
                    editMode = editMode,
                    coordsHolder = coordsHolder,
                    onOpenMenu = onOpenMenu,
                    trailing = {
                        Box(
                            Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(baseAccent.copy(alpha = if (dark) 0.24f else 0.12f))
                                .clickable(role = Role.Button) { showMemoEditorSheet(plugin) },
                            contentAlignment = Alignment.Center,
                        ) {
                            SfIcon("plus", null, size = 14.dp, tint = accentInk)
                        }
                    },
                )
                items.take(2).forEach { item ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(ContinuousRoundedRectangle(9.dp))
                            .clickable(enabled = !editMode) { toggleItem(item.id) }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SfIcon(
                            if (item.done) "checkmark.circle.fill" else "circle",
                            null,
                            size = 17.dp,
                            tint = if (item.done) accentInk else colors.tertiaryContent,
                        )
                        Text(
                            item.text,
                            style = PocketType.rowSubtitle.copy(
                                fontSize = 13.sp,
                                textDecoration = if (item.done) TextDecoration.LineThrough else TextDecoration.None,
                            ),
                            color = if (item.done) colors.secondaryContent else colors.content,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        else -> {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                WidgetTopBar(
                    plugin = plugin,
                    title = title,
                    subtitle = s("$doneCount / ${items.size} 已完成 · 桌面即时勾选", "$doneCount / ${items.size} done · Tap to check"),
                    baseAccent = baseAccent,
                    accentInk = accentInk,
                    compact = false,
                    editMode = editMode,
                    coordsHolder = coordsHolder,
                    onOpenMenu = onOpenMenu,
                    trailing = {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(baseAccent.copy(alpha = if (dark) 0.24f else 0.13f))
                                    .clickable(role = Role.Button) { showMemoEditorSheet(plugin) },
                                contentAlignment = Alignment.Center,
                            ) {
                                SfIcon("plus", null, size = 14.dp, tint = accentInk)
                            }
                            Box(
                                Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .onGloballyPositioned { coordsHolder.coordinates = it }
                                    .clickable(role = Role.Button) {
                                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                        onOpenMenu(coordsHolder.coordinates?.takeIf { it.isAttached }?.boundsInWindow())
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                SfIcon("ellipsis", null, size = 14.dp, tint = colors.tertiaryContent)
                            }
                        }
                    },
                )
                if (items.isEmpty()) {
                    Text(
                        s("轻点右上角 + 添加第一条待办或灵感", "Tap + to add your first note or task"),
                        style = PocketType.rowSubtitle,
                        color = colors.secondaryContent,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items.take(3).forEach { item ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(BENTO_SUB_PILL_SHAPE)
                                    .background(pocketInputWellFill(colors))
                                    .clickable(enabled = !editMode) { toggleItem(item.id) }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(9.dp),
                            ) {
                                SfIcon(
                                    if (item.done) "checkmark.circle.fill" else "circle",
                                    null,
                                    size = 18.dp,
                                    tint = if (item.done) accentInk else colors.tertiaryContent,
                                )
                                Text(
                                    item.text,
                                    style = PocketType.rowTitle.copy(
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.Normal,
                                        textDecoration = if (item.done) TextDecoration.LineThrough else TextDecoration.None,
                                    ),
                                    color = if (item.done) colors.secondaryContent else colors.content,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
