package local.pocketchat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.glass.glasmioMenuAnchor
import io.github.neoruaa.glasmio.glass.rememberGlasmioMenuAnchorState
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.scaffold.*
import io.github.neoruaa.glasmio.ui.*

@Composable
internal fun DownloadsController.QuickFilterStrip(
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
