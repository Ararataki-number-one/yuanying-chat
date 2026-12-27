package local.pocketchat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.capsule.ContinuousRoundedRectangle
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.*

@Composable
internal fun ExtensionsController.CustomCardWidgetBody(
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
    val isNote = plugin.manifest.kind == PluginManifest.KIND_WIDGET_NOTE
    val body = if (isNote) plugin.body.ifBlank { s("轻点编辑个人灵感卡片", "Tap to edit note") }
    else plugin.manifest.displayDescription(s.english).ifBlank { plugin.manifest.entryUrl }

    when (size) {
        PluginManifest.SIZE_1X1 -> {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                WidgetTopBar(plugin, title, null, baseAccent, accentInk, true, editMode, coordsHolder, onOpenMenu)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        body,
                        style = PocketType.rowSubtitle.copy(fontSize = 12.sp),
                        color = colors.secondaryContent,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!editMode) {
                        WidgetMiniChip(if (isNote) s("编辑", "Edit") else s("打开", "Open"), baseAccent, accentInk, dark)
                    }
                }
            }
        }
        PluginManifest.SIZE_2X1 -> {
            WidgetTopBar(
                plugin = plugin,
                title = title,
                subtitle = body,
                baseAccent = baseAccent,
                accentInk = accentInk,
                compact = false,
                editMode = editMode,
                coordsHolder = coordsHolder,
                onOpenMenu = onOpenMenu,
                trailing = { WidgetMiniChip(if (isNote) s("编辑", "Edit") else s("打开", "Open"), baseAccent, accentInk, dark) },
            )
        }
        else -> {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                WidgetTopBar(
                    plugin = plugin,
                    title = title,
                    subtitle = if (isNote) s("个人桌面灵感卡片", "Personal Note Card") else plugin.manifest.entryUrl,
                    baseAccent = baseAccent,
                    accentInk = accentInk,
                    compact = false,
                    editMode = editMode,
                    coordsHolder = coordsHolder,
                    onOpenMenu = onOpenMenu,
                )
                Text(
                    body,
                    style = PocketType.rowTitle.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Normal, lineHeight = 20.sp),
                    color = colors.content,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(BENTO_SUB_PILL_SHAPE)
                        .background(pocketInputWellFill(colors))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                )
            }
        }
    }
}

@Composable
internal fun ExtensionsController.BentoDividerWidget(
    s: WorkspaceStrings,
    plugin: PluginCardUi,
    editMode: Boolean,
    canMovePrev: Boolean,
    canMoveNext: Boolean,
) {
    val colors = LocalGlassColors.current
    val dark = colors.isDark
    val haptics = LocalHapticFeedback.current
    val baseAccent = parseAccentColor(plugin.effectiveAccentHex(), colors.accent)
    val accentInk = accentInkForSurface(baseAccent, dark)
    val title = plugin.displayTitle(s.english)

    Column(
        Modifier
            .fillMaxWidth()
            .clip(ContinuousRoundedRectangle(14.dp))
            .then(if (editMode) Modifier.background(colors.elevatedBackground).pocketReduceBorder(ContinuousRoundedRectangle(14.dp)) else Modifier)
            .clickable(role = Role.Button) { showWidgetCustomizeSheet(plugin) }
            .padding(horizontal = if (editMode) 12.dp else 4.dp, vertical = if (editMode) 10.dp else 6.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.width(4.dp).height(15.dp).clip(CircleShape).background(accentInk))
            Text(
                title,
                style = PocketType.sectionTitle.copy(fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold),
                color = colors.content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Box(Modifier.weight(1f).height(0.75.dp).background(colors.separator.copy(alpha = 0.55f)))
            if (editMode) {
                Box(
                    Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFDC2626))
                        .clickable(role = Role.Button) { confirmUninstall(plugin, s) },
                    contentAlignment = Alignment.Center,
                ) {
                    SfIcon("minus", null, size = 11.dp, tint = Color.White)
                }
            }
        }
        if (editMode) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EditIconPill("arrow.left", canMovePrev) {
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    movePlugin(plugin.manifest.id, -1)
                }
                EditIconPill("arrow.right", canMoveNext) {
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    movePlugin(plugin.manifest.id, 1)
                }
                Spacer(Modifier.weight(1f))
                PluginTonalActionPill(s("改标题 / 外观", "Style"), "paintpalette", accent = true) {
                    showWidgetCustomizeSheet(plugin)
                }
            }
        }
    }
}
