package local.pocketchat

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.kyant.capsule.ContinuousCapsule
import com.kyant.capsule.ContinuousRoundedRectangle
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.darkColorScheme
import top.yukonga.miuix.kmp.theme.lightColorScheme

internal val PocketLarge = ContinuousRoundedRectangle(24.dp)
internal val PocketMedium = ContinuousRoundedRectangle(18.dp)
internal val PocketSmall = ContinuousRoundedRectangle(14.dp)
internal val PocketPill = ContinuousCapsule

/** Updated after the Activity palette is installed, including system night-mode changes. */
object PocketThemeState {
    var revision by mutableIntStateOf(0)
        private set
    @JvmStatic fun changed() { revision++ }
}

@Composable
internal fun PocketComposeTheme(content: @Composable () -> Unit) {
    val colors = remember(PocketThemeState.revision) {
        val base = if (AppAppearance.dark()) darkColorScheme() else lightColorScheme()
        val text = Color(DesignUi.TEXT)
        val muted = Color(DesignUi.MUTED)
        val accent = Color(DesignUi.BLUE)
        base.copy(
            primary = accent, primaryVariant = accent, onPrimary = Color(ReferenceUi.primaryOnSolid()),
            primaryContainer = Color(ReferenceUi.BLUE_SOFT), onPrimaryContainer = accent,
            background = Color(DesignUi.BG), onBackground = text, onBackgroundVariant = muted,
            surface = Color(DesignUi.CARD), onSurface = text, surfaceVariant = Color(DesignUi.FIELD),
            onSurfaceSecondary = muted, onSurfaceVariantSummary = muted, onSurfaceVariantActions = accent,
            surfaceContainer = Color(DesignUi.CARD), onSurfaceContainer = text,
            onSurfaceContainerVariant = muted, surfaceContainerHigh = Color(DesignUi.FIELD),
            outline = Color(DesignUi.LINE), dividerLine = Color(DesignUi.LINE), error = Color(DesignUi.RED)
        )
    }
    MiuixTheme(colors = colors, content = content)
}

@Composable
internal fun PocketCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    // Clip once with Capsule. Disable Miuix's internal circular corner mask.
    Card(modifier = modifier.clip(PocketLarge), cornerRadius = 0.dp,
        insideMargin = PaddingValues(0.dp), content = content)
}