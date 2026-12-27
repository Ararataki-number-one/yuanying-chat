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
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.*

@Composable
internal fun ExtensionsController.WidgetTopBar(
    plugin: PluginCardUi,
    title: String,
    subtitle: String?,
    baseAccent: Color,
    accentInk: Color,
    compact: Boolean,
    editMode: Boolean,
    coordsHolder: WidgetAnchor,
    onOpenMenu: (Rect?) -> Unit,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = LocalGlassColors.current
    val dark = colors.isDark
    val haptics = LocalHapticFeedback.current
    val iconBoxSize = when {
        compact && editMode -> 30.dp
        compact -> 34.dp
        else -> 40.dp
    }
    Row(
        Modifier.fillMaxWidth().padding(end = if (editMode) (if (compact) 22.dp else 28.dp) else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact && editMode) 7.dp else if (compact) 8.dp else 10.dp),
    ) {
        Box(
            Modifier
                .size(iconBoxSize)
                .clip(BENTO_EMBLEM_SHAPE)
                .background(baseAccent.copy(alpha = if (dark) 0.24f else 0.13f)),
            contentAlignment = Alignment.Center,
        ) {
            SfIcon(plugin.effectiveIconSymbol(), null, size = if (compact && editMode) 15.dp else if (compact) 17.dp else 20.dp, tint = accentInk)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(
                title,
                style = PocketType.rowTitle.copy(
                    fontSize = if (compact && editMode) 13.5.sp else if (compact) 14.sp else 15.5.sp,
                    lineHeight = if (compact) 17.5.sp else 20.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = colors.content,
                maxLines = if (compact) 2 else 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    style = PocketType.rowSubtitle.copy(fontSize = 12.sp),
                    color = colors.secondaryContent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (!editMode) {
            if (trailing != null) {
                trailing()
            } else if (!compact) {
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
        }
    }
}
