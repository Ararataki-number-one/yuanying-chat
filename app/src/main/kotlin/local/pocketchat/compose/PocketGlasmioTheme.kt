package local.pocketchat

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.kyant.capsule.ContinuousRoundedRectangle
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.glass.GlasmioBackdropHost
import io.github.neoruaa.glasmio.glass.GlasmioBackdropProvider
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberCanvasBackdrop
import io.github.neoruaa.glasmio.icons.GlasmioIconProvider
import kotlin.math.roundToInt

/** AppAppearance resolves system night mode in each process before invalidating Compose. */
object PocketThemeState {
    var revision by mutableIntStateOf(0)
        private set
    @JvmStatic fun changed() { revision++ }
}

internal class WorkspaceStrings(val english: Boolean) {
    operator fun invoke(zh: String, en: String) = if (english) en else zh
}

@Composable
internal fun workspaceStrings(): WorkspaceStrings {
    val context = LocalContext.current
    return remember(context, PocketThemeState.revision, LocalConfiguration.current) {
        WorkspaceStrings(AppLanguage.english(context))
    }
}

@Composable
internal fun PocketGlasmioTheme(overlay: Boolean = false, content: @Composable () -> Unit) {
    PocketGlassPalette {
        if (overlay) {
            val fallback = rememberCanvasBackdrop(LocalGlassColors.current.groupedBackground)
            GlasmioBackdropProvider(fallback, content)
        } else {
            GlasmioBackdropHost(
                sampledColor = LocalGlassColors.current.groupedBackground,
                modifier = Modifier.fillMaxSize(),
            ) { content() }
        }
    }
}

@Composable
internal fun PocketGlassPalette(content: @Composable () -> Unit) {
    PocketThemeState.revision
    val dark = AppAppearance.dark()
    val warm = AppAppearance.warm()
    val accent = when {
        warm -> Color(0xFF8C4918)
        dark -> Color(0xFF0A84FF)
        else -> Color(0xFF007AFF)
    }
    val destructive = if (dark) Color(0xFFFF453A) else Color(0xFFFF3B30)
    val canvas = Color(0xFFF4EFE6)
    val card = Color(0xFFFBF8F2)
    val separator = Color(0x306A482D)
    val scheme = remember(warm, dark) {
        if (warm) glasmioColorScheme(false, accent).copy(error = destructive,
            background = canvas, surface = card, surfaceContainer = card, outlineVariant = separator,
            onSurface = Color(0xFF30251C), onSurfaceVariant = Color(0xFF705F50),
        ) else glasmioColorScheme(dark, accent).copy(error = destructive)
    }
    val glass = remember(warm, dark) {
        if (warm) defaultGlassColors(false, accent).copy(destructive = destructive,
            groupedBackground = canvas, elevatedBackground = card, separator = separator,
            content = scheme.onSurface, secondaryContent = scheme.onSurfaceVariant,
        ) else defaultGlassColors(dark, accent).copy(destructive = destructive)
    }
    GlasmioIconProvider {
        GlasmioTheme(isDark = dark, colorScheme = scheme, colors = glass, content = content)
    }
}

/** Reuse the exact cached paths drawn by native browser chrome, including the eight slot emblems. */
@Composable
internal fun WorkspaceVectorGlyph(name: String, color: Color, modifier: Modifier) {
    val icon = remember(name, color) { Ui.Icon(name, color.toArgb()).apply { duotone = true } }
    Canvas(modifier.background(color.copy(alpha = .12f), ContinuousRoundedRectangle(13.dp))) {
        val inset = (size.minDimension * .15f).roundToInt()
        icon.setBounds(inset, inset, size.width.roundToInt() - inset, size.height.roundToInt() - inset)
        drawIntoCanvas { icon.draw(it.nativeCanvas) }
    }
}
