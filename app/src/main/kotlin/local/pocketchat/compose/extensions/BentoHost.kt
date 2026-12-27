package local.pocketchat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.*

@Composable
internal fun ExtensionsController.BentoWidgetHost(
    s: WorkspaceStrings,
    plugin: PluginCardUi,
    editMode: Boolean,
    canMovePrev: Boolean,
    canMoveNext: Boolean,
    onOpenMenu: (Rect?) -> Unit,
) {
    val size = plugin.effectiveWidgetSize()
    if (size == PluginManifest.SIZE_DIVIDER || plugin.manifest.kind == PluginManifest.KIND_WIDGET_DIVIDER) {
        BentoDividerWidget(
            s = s,
            plugin = plugin,
            editMode = editMode,
            canMovePrev = canMovePrev,
            canMoveNext = canMoveNext,
        )
        return
    }

    val colors = LocalGlassColors.current
    val dark = colors.isDark
    val haptics = LocalHapticFeedback.current
    val baseAccent = parseAccentColor(plugin.effectiveAccentHex(), colors.accent)
    val accentInk = accentInkForSurface(baseAccent, dark)
    val coordsHolder = remember { WidgetAnchor() }
    val isSquare = size == PluginManifest.SIZE_1X1
    val isBanner = size == PluginManifest.SIZE_2X1

    val cardModifier = Modifier
        .fillMaxWidth()
        .then(
            when {
                isSquare && editMode -> Modifier.height(206.dp)
                isSquare -> Modifier.height(164.dp)
                isBanner && editMode -> Modifier.defaultMinSize(minHeight = 136.dp)
                isBanner -> Modifier.defaultMinSize(minHeight = 92.dp)
                editMode -> Modifier.defaultMinSize(minHeight = 230.dp)
                else -> Modifier.defaultMinSize(minHeight = 186.dp)
            }
        )
        .clip(BENTO_CARD_SHAPE)
        .background(colors.elevatedBackground)
        .background(
            Brush.linearGradient(
                colors = listOf(
                    baseAccent.copy(alpha = if (dark) 0.16f else 0.065f),
                    Color.Transparent,
                ),
                start = Offset(0f, 0f),
                end = Offset(420f, 360f),
            )
        )
        .pocketReduceBorder(BENTO_CARD_SHAPE)
        .then(
            if (!editMode && plugin.manifest.kind != PluginManifest.KIND_WIDGET_TIMER) {
                Modifier.clickable { launchPlugin(plugin) }
            } else Modifier
        )

    Box(cardModifier) {
        Column(
            Modifier
                .fillMaxWidth()
                .then(if (isSquare) Modifier.fillMaxHeight() else Modifier)
                .padding(
                    horizontal = if (isSquare && editMode) 12.dp else 14.dp,
                    vertical = if (isSquare && editMode) 12.dp else 13.dp,
                ),
            verticalArrangement = if (isSquare) Arrangement.SpaceBetween else Arrangement.spacedBy(10.dp),
        ) {
            // Main widget content area
            Box(
                if (isSquare) Modifier.weight(1f).fillMaxWidth().padding(bottom = if (editMode) 8.dp else 0.dp)
                else Modifier.fillMaxWidth()
            ) {
                when (plugin.manifest.kind) {
                    PluginManifest.KIND_CLOUD_DRIVE -> CloudDriveWidgetBody(
                        s = s,
                        plugin = plugin,
                        size = size,
                        baseAccent = baseAccent,
                        accentInk = accentInk,
                        editMode = editMode,
                        coordsHolder = coordsHolder,
                        onOpenMenu = onOpenMenu,
                    )
                    PluginManifest.KIND_VIDEO_DOWNLOADER -> VideoDownloaderWidgetBody(
                        s = s,
                        plugin = plugin,
                        size = size,
                        baseAccent = baseAccent,
                        accentInk = accentInk,
                        editMode = editMode,
                        coordsHolder = coordsHolder,
                        onOpenMenu = onOpenMenu,
                    )
                    PluginManifest.KIND_AI_QUOTA -> QuotaWidgetBody(
                        s, plugin, size, baseAccent, accentInk, editMode, coordsHolder, onOpenMenu,
                    )
                    PluginManifest.KIND_PC_REMOTE_DESKTOP -> PcRemoteDesktopWidgetBody(
                        s, plugin, size, baseAccent, accentInk, editMode, coordsHolder, onOpenMenu,
                    )
                    PluginManifest.KIND_PC_REMOTE_TRANSFER -> PcRemoteTransferWidgetBody(
                        s = s,
                        plugin = plugin,
                        size = size,
                        baseAccent = baseAccent,
                        accentInk = accentInk,
                        editMode = editMode,
                        coordsHolder = coordsHolder,
                        onOpenMenu = onOpenMenu,
                    )
                    PluginManifest.KIND_WIDGET_MEMO -> MemoWidgetBody(
                        s = s,
                        plugin = plugin,
                        size = size,
                        baseAccent = baseAccent,
                        accentInk = accentInk,
                        editMode = editMode,
                        coordsHolder = coordsHolder,
                        onOpenMenu = onOpenMenu,
                    )
                    PluginManifest.KIND_WIDGET_TIMER -> TimerWidgetBody(
                        s = s,
                        plugin = plugin,
                        size = size,
                        baseAccent = baseAccent,
                        accentInk = accentInk,
                        editMode = editMode,
                        coordsHolder = coordsHolder,
                        onOpenMenu = onOpenMenu,
                    )
                    PluginManifest.KIND_WIDGET_CLIPBOARD -> ClipboardWidgetBody(
                        s = s,
                        plugin = plugin,
                        size = size,
                        baseAccent = baseAccent,
                        accentInk = accentInk,
                        editMode = editMode,
                        coordsHolder = coordsHolder,
                        onOpenMenu = onOpenMenu,
                    )
                    else -> CustomCardWidgetBody(
                        s = s,
                        plugin = plugin,
                        size = size,
                        baseAccent = baseAccent,
                        accentInk = accentInk,
                        editMode = editMode,
                        coordsHolder = coordsHolder,
                        onOpenMenu = onOpenMenu,
                    )
                }
            }

            // Compact Edit Mode Control Strip inside card bottom
            if (editMode) {
                BentoEditControlStrip(
                    s = s,
                    currentSize = size,
                    compact = isSquare,
                    canMovePrev = canMovePrev,
                    canMoveNext = canMoveNext,
                    onResize = { nextSize ->
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        resizePlugin(plugin.manifest.id, nextSize)
                    },
                    onMove = { delta ->
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        movePlugin(plugin.manifest.id, delta)
                    },
                    onCustomize = { showWidgetCustomizeSheet(plugin) },
                )
            }
        }

        // Soft-red top-right remove badge in edit mode
        if (editMode) {
            val removeDesc = s("移除 ${plugin.displayTitle(s.english)}", "Remove ${plugin.displayTitle(s.english)}")
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 7.dp, end = 7.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(Color(0xFFDC2626))
                    .clickable(role = Role.Button) {
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        confirmUninstall(plugin, s)
                    }
                    .semantics { contentDescription = removeDesc },
                contentAlignment = Alignment.Center,
            ) {
                SfIcon("minus", null, size = 11.dp, tint = Color.White)
            }
        }
    }
}
