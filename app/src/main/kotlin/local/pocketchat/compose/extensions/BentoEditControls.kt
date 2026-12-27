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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.*

@Composable
internal fun ExtensionsController.BentoEditControlStrip(
    s: WorkspaceStrings,
    currentSize: String,
    compact: Boolean,
    canMovePrev: Boolean,
    canMoveNext: Boolean,
    onResize: (String) -> Unit,
    onMove: (Int) -> Unit,
    onCustomize: () -> Unit,
) {
    val colors = LocalGlassColors.current
    val dark = colors.isDark
    val warm = AppAppearance.warm()
    val (activeBg, activeInk) = pocketPrimaryCtaColors()
    val sizes = listOf(
        PluginManifest.SIZE_1X1 to "1×1",
        PluginManifest.SIZE_2X1 to "2×1",
        PluginManifest.SIZE_2X2 to "2×2",
    )
    val styleBg = when {
        dark -> Color(0xFF1A3350)
        warm -> Color(0xFFEFE2D2)
        else -> Color(0xFFE6F0FC)
    }
    val styleInk = when {
        dark -> Color(0xFF8CC8FF)
        warm -> Color(0xFF7A3E12)
        else -> Color(0xFF0052AD)
    }

    // Unified segmented size selector capsule (eliminates cramped micro-gaps in 1x1 cards)
    @Composable
    fun SizeSegmentedCapsule(modifier: Modifier = Modifier) {
        Row(
            modifier
                .height(32.dp)
                .clip(CircleShape)
                .background(pocketInputWellFill(colors))
                .padding(2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            sizes.forEach { (code, label) ->
                val active = currentSize == code
                Box(
                    Modifier
                        .then(if (compact) Modifier.weight(1f) else Modifier.widthIn(min = 42.dp))
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(if (active) activeBg else Color.Transparent)
                        .clickable(role = Role.RadioButton) { if (!active) onResize(code) }
                        .padding(horizontal = if (compact) 2.dp else 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        fontSize = 11.5.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        color = if (active) activeInk else colors.secondaryContent,
                        maxLines = 1,
                    )
                }
            }
        }
    }

    @Composable
    fun MoveAndStyleRow(modifier: Modifier = Modifier) {
        Row(
            modifier,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EditIconPill("arrow.left", canMovePrev, size = 34.dp) { onMove(-1) }
            EditIconPill("arrow.right", canMoveNext, size = 34.dp) { onMove(1) }
            Row(
                Modifier
                    .then(if (compact) Modifier.weight(1f) else Modifier)
                    .height(34.dp)
                    .clip(CircleShape)
                    .background(styleBg)
                    .clickable(role = Role.Button, onClick = onCustomize)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
            ) {
                SfIcon("paintpalette", null, size = 12.5.dp, tint = styleInk)
                Text(
                    s("外观", "Style"),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = styleInk,
                    maxLines = 1,
                )
            }
        }
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.separator.copy(alpha = 0.45f)))
        if (compact) {
            SizeSegmentedCapsule(Modifier.fillMaxWidth())
            MoveAndStyleRow(Modifier.fillMaxWidth())
        } else {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SizeSegmentedCapsule()
                MoveAndStyleRow()
            }
        }
    }
}

@Composable
internal fun ExtensionsController.EditIconPill(icon: String, enabled: Boolean, size: Dp = 32.dp, onClick: () -> Unit) {
    val colors = LocalGlassColors.current
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(pocketInputWellFill(colors))
            .alpha(if (enabled) 1f else 0.36f)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        SfIcon(icon, null, size = 12.dp, tint = colors.content)
    }
}
