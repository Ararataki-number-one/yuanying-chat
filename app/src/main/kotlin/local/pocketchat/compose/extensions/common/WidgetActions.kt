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
import androidx.compose.ui.graphics.Color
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
internal fun ExtensionsController.WidgetTagPill(label: String) {
    val colors = LocalGlassColors.current
    Text(
        label,
        fontSize = 10.5.sp,
        fontWeight = FontWeight.Medium,
        color = colors.secondaryContent,
        modifier = Modifier
            .clip(CircleShape)
            .background(pocketInputWellFill(colors))
            .padding(horizontal = 7.dp, vertical = 3.dp),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
internal fun ExtensionsController.WidgetFullWidthActionPill(
    label: String,
    icon: String,
    baseAccent: Color,
) {
    val colors = LocalGlassColors.current
    val dark = colors.isDark
    val warm = AppAppearance.warm()
    val bg = accentFillForTintedPill(baseAccent, dark, warm)
    val fg = accentInkForTintedPill(baseAccent, dark)
    Row(
        Modifier
            .fillMaxWidth()
            .height(32.dp)
            .clip(CircleShape)
            .background(bg),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
    ) {
        SfIcon(icon, null, size = 11.dp, tint = fg)
        Text(
            label,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            maxLines = 1,
        )
    }
}

@Composable
internal fun ExtensionsController.WidgetMiniChip(
    label: String,
    baseAccent: Color,
    @Suppress("UNUSED_PARAMETER") accentInk: Color,
    dark: Boolean,
    onClick: (() -> Unit)? = null,
) {
    val warm = AppAppearance.warm()
    val bg = accentFillForTintedPill(baseAccent, dark, warm)
    val fg = accentInkForTintedPill(baseAccent, dark)
    Box(
        Modifier
            .height(26.dp)
            .clip(CircleShape)
            .background(bg)
            .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = fg,
            maxLines = 1,
        )
    }
}
