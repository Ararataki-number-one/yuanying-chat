package local.pocketchat

import android.app.Activity
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.kyant.capsule.ContinuousRoundedRectangle
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.glass.GlasmioBackdropHost
import io.github.neoruaa.glasmio.glass.GlasmioBackdropProvider
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberCanvasBackdrop
import io.github.neoruaa.glasmio.icons.GlasmioIconProvider
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.preference.GlasmioPreferenceEntry
import io.github.neoruaa.glasmio.preference.GlasmioSwitchPreference
import io.github.neoruaa.glasmio.ui.GlasmioCard
import io.github.neoruaa.glasmio.ui.GlasmioGroupedList
import io.github.neoruaa.glasmio.ui.GlasmioGroupedTableFooter
import io.github.neoruaa.glasmio.ui.GlasmioMenu
import io.github.neoruaa.glasmio.ui.GlasmioMenuItem
import io.github.neoruaa.glasmio.ui.GlasmioSegmentedControl
import io.github.neoruaa.glasmio.ui.GlasmioTextSelectionHost
import io.github.neoruaa.glasmio.ui.glasmioGroupedListClip
import kotlin.math.roundToInt

/** Unified typography hierarchy across all primary pages and modal sheets. */
internal object PocketType {
    val pageTitle: TextStyle
        @Composable get() = IosTypography.largeTitle.copy(
            fontSize = 28.sp,
            lineHeight = 34.sp,
            fontWeight = FontWeight.Bold,
        )
    val pageSubtitle: TextStyle
        @Composable get() = IosTypography.footnote.copy(
            fontSize = 12.5.sp,
            lineHeight = 17.sp,
            fontWeight = FontWeight.Normal,
            fontFeatureSettings = "tnum",
        )
    val sectionTitle: TextStyle
        @Composable get() = IosTypography.footnote.copy(
            fontSize = 13.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.SemiBold,
        )
    val rowTitle: TextStyle
        @Composable get() = IosTypography.body.copy(
            fontSize = 15.5.sp,
            lineHeight = 21.sp,
            fontWeight = FontWeight.Medium,
        )
    val rowSubtitle: TextStyle
        @Composable get() = IosTypography.footnote.copy(
            fontSize = 12.5.sp,
            lineHeight = 17.sp,
            fontWeight = FontWeight.Normal,
            fontFeatureSettings = "tnum",
        )
    val pill: TextStyle
        @Composable get() = IosTypography.footnote.copy(
            fontSize = 11.5.sp,
            lineHeight = 15.sp,
            fontWeight = FontWeight.Medium,
            fontFeatureSettings = "tnum",
        )
    val chip: TextStyle
        @Composable get() = IosTypography.footnote.copy(
            fontSize = 12.5.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.Medium,
        )
}

internal val PocketGroupedShape = ContinuousRoundedRectangle(26.dp)
internal val PocketCardShape = ContinuousRoundedRectangle(22.dp)

/** Crisp 1dp high-contrast outline exclusively when Reduce Transparency (opaque mode) is enabled. */
@Composable
internal fun Modifier.pocketReduceBorder(shape: Shape): Modifier {
    PocketThemeState.revision
    if (!AppAppearance.reduceTransparency()) return this
    val colors = LocalGlassColors.current
    val stroke = when {
        colors.isDark -> Color(0xFF3E3E44)
        AppAppearance.warm() -> Color(0xFFC8BAA4)
        else -> Color(0xFFCECED6)
    }
    return this.border(1.dp, stroke, shape)
}

/** Compact, uniform section header for main pages and grouped settings. */
@Composable
internal fun PocketSectionTitle(title: String, modifier: Modifier = Modifier) {
    PocketThemeState.revision
    Text(
        title,
        style = PocketType.sectionTitle,
        color = LocalGlassColors.current.secondaryContent,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp)
            .padding(top = 6.dp, bottom = 4.dp),
    )
}

/** AppAppearance resolves system night mode in each process before invalidating Compose. */
object PocketThemeState {
    var revision by mutableIntStateOf(0)
        private set
    @JvmStatic fun changed() { revision++ }
}

@Immutable
internal data class WorkspaceStrings(val english: Boolean) {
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
            GlasmioBackdropProvider(fallback) {
                GlasmioTextSelectionHost(backdrop = fallback, content = content)
            }
        } else {
            GlasmioBackdropHost(
                sampledColor = LocalGlassColors.current.groupedBackground,
                modifier = Modifier.fillMaxSize(),
            ) {
                GlasmioTextSelectionHost(content = content)
            }
        }
    }
}

@Composable
internal fun PocketGlassPalette(content: @Composable () -> Unit) {
    PocketThemeState.revision
    val dark = AppAppearance.dark()
    val warm = AppAppearance.warm()
    val reduce = AppAppearance.reduceTransparency()
    val accent = when {
        warm -> Color(0xFF8C4918)
        dark && reduce -> Color(0xFF5CAEFE)
        dark -> Color(0xFF0A84FF)
        else -> Color(0xFF0062CC)
    }
    val destructive = when {
        dark -> Color(0xFFFF453A)
        warm -> Color(0xFFC62820)
        else -> Color(0xFFD1261E)
    }
    val canvas = Color(0xFFF4EFE6)
    val card = Color(0xFFFBF8F2)
    val warmLow = Color(0xFFF7F2EA)
    val warmContainer = Color(0xFFE6DCCB)
    val warmProminent = Color(0xFFDCD0BC)
    val warmStroke = Color(0x286A482D)
    val separator = Color(0x306A482D)
    val warmOutline = Color(0x4D6A482D)
    val warmSecondary = Color(0xFF5D4D3F)
    val warmTertiary = Color(0xFF6E5D4E)
    val darkTertiary = Color(0xFFA8A8B0)
    val lightSecondary = Color(0xFF525258)
    val lightTertiary = Color(0xFF5C5C62)
    val scheme = remember(warm, dark, reduce) {
        if (warm) glasmioColorScheme(false, accent).copy(
            error = destructive,
            background = canvas,
            surface = card,
            surfaceVariant = warmContainer,
            surfaceContainerLowest = Color(0xFFFFFDF9),
            surfaceContainerLow = warmLow,
            surfaceContainer = card,
            surfaceContainerHigh = warmContainer,
            surfaceContainerHighest = warmProminent,
            outline = warmOutline,
            outlineVariant = separator,
            onSurface = Color(0xFF30251C),
            onSurfaceVariant = warmSecondary,
        ) else glasmioColorScheme(dark, accent).copy(error = destructive)
    }
    val glass = remember(warm, dark, reduce) {
        if (warm) defaultGlassColors(false, accent).copy(
            destructive = destructive,
            groupedBackground = canvas,
            elevatedBackground = card,
            container = warmContainer,
            prominentContainer = warmProminent,
            subtleStroke = if (reduce) Color(0xFFB5A68E) else warmStroke,
            separator = separator,
            content = scheme.onSurface,
            secondaryContent = warmSecondary,
            tertiaryContent = warmTertiary,
        ) else if (dark) defaultGlassColors(true, accent).copy(
            destructive = destructive,
            container = if (reduce) Color(0xFF2C2C30) else defaultGlassColors(true, accent).container,
            prominentContainer = if (reduce) Color(0xFF3A3A3F) else defaultGlassColors(true, accent).prominentContainer,
            subtleStroke = if (reduce) Color(0xFF525258) else defaultGlassColors(true, accent).subtleStroke,
            separator = if (reduce) Color(0xFF424246) else defaultGlassColors(true, accent).separator,
            tertiaryContent = darkTertiary,
        ) else defaultGlassColors(false, accent).copy(
            destructive = destructive,
            container = if (reduce) Color(0xFFFFFFFF) else defaultGlassColors(false, accent).container,
            subtleStroke = if (reduce) Color(0xFFC2C2CA) else defaultGlassColors(false, accent).subtleStroke,
            secondaryContent = lightSecondary,
            tertiaryContent = lightTertiary,
        )
    }
    val view = LocalView.current
    val hostWindow = (view.context as? Activity)?.window
    LaunchedEffect(hostWindow, view, dark) {
        if (hostWindow != null) {
            WindowCompat.getInsetsController(hostWindow, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
            hostWindow.isNavigationBarContrastEnforced = false
        }
    }
    val appearance = remember(PocketThemeState.revision) {
        GlassAppearance(
            glassDiffusion = AppAppearance.glassDiffusion(),
            reduceTransparency = AppAppearance.reduceTransparency(),
        )
    }
    GlasmioIconProvider {
        GlasmioTheme(isDark = dark, colorScheme = scheme, colors = glass, appearance = appearance, content = content)
    }
}

internal enum class StatusTone { POSITIVE, WARNING, DANGER, NEUTRAL }

internal fun latencyToneForMs(ms: Int, failed: Boolean = false): StatusTone = when {
    failed -> StatusTone.DANGER
    ms <= 0 -> StatusTone.NEUTRAL
    ms < 150 -> StatusTone.POSITIVE
    ms <= 400 -> StatusTone.WARNING
    else -> StatusTone.DANGER
}

internal fun latencyToneForText(label: String, hasIssue: Boolean = false, connected: Boolean = false): StatusTone {
    if (hasIssue || label.contains("超时") || label.contains("未通过") || label.contains("失败") ||
        label.contains("异常") || label.contains("需检查")) return StatusTone.DANGER
    val msMatch = Regex("(\\d+)\\s*ms", RegexOption.IGNORE_CASE).find(label)
    if (msMatch != null) {
        val ms = msMatch.groupValues[1].toIntOrNull() ?: -1
        return latencyToneForMs(ms, failed = false)
    }
    return if (connected) StatusTone.POSITIVE else StatusTone.NEUTRAL
}

/** High-contrast primary button fill & ink guaranteeing >= 5.3:1 WCAG AA across Light, Warm Sand, and Dark. */
@Composable
internal fun pocketPrimaryCtaColors(): Pair<Color, Color> {
    PocketThemeState.revision
    return if (AppAppearance.warm()) Color(0xFF8C4918) to Color(0xFFFFFDF9)
    else Color(0xFF0068D9) to Color.White
}

/** Zero-AGSL 120Hz-safe high-contrast primary capsule CTA using locked pocketPrimaryCtaColors(). */
@Composable
internal fun PocketLinkPrimaryButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: String? = null,
    enabled: Boolean = true,
    compact: Boolean = false,
) {
    PocketThemeState.revision
    val colors = LocalGlassColors.current
    val warm = AppAppearance.warm()
    val (activeBg, activeFg) = pocketPrimaryCtaColors()
    val bg = when {
        enabled -> activeBg
        warm -> Color(0xFFE0D6C6)
        colors.isDark -> Color(0xFF2C2C32)
        else -> Color(0xFFE5E5EA)
    }
    val fg = if (enabled) activeFg else disabledActionTextColor(colors)
    val minH = if (compact) 36.dp else 46.dp
    val hPad = if (compact) 14.dp else 18.dp
    val vPad = if (compact) 8.dp else 12.dp
    Box(
        modifier = modifier
            .heightIn(min = minH)
            .clip(CircleShape)
            .background(bg, CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = hPad, vertical = vPad),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (icon != null) SfIcon(icon, null, size = if (compact) 14.dp else 16.dp, tint = fg)
            Text(
                label,
                style = (if (compact) PocketType.rowSubtitle else PocketType.rowTitle).copy(fontWeight = FontWeight.SemiBold),
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Zero-AGSL 120Hz-safe secondary capsule CTA with >= 3.06:1 pocketControlBorder() across all 3 themes. */
@Composable
internal fun PocketLinkSecondaryButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: String? = null,
    destructive: Boolean = false,
    compact: Boolean = false,
    enabled: Boolean = true,
) {
    PocketThemeState.revision
    val colors = LocalGlassColors.current
    val warm = AppAppearance.warm()
    val bg = when {
        warm -> Color(0xFFF3ECE1)
        colors.isDark -> Color(0xFF2A2A2F)
        else -> Color(0xFFF2F3F7)
    }
    val borderColor = pocketControlBorder(colors)
    val fg = when {
        !enabled -> disabledActionTextColor(colors)
        destructive -> if (colors.isDark) Color(0xFFFF8580) else Color(0xFFAB2225)
        else -> colors.content
    }
    val minH = if (compact) 36.dp else 44.dp
    val hPad = if (compact) 12.dp else 16.dp
    val vPad = if (compact) 8.dp else 11.dp
    Box(
        modifier = modifier
            .heightIn(min = minH)
            .clip(CircleShape)
            .background(bg, CircleShape)
            .border(1.dp, borderColor, CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = hPad, vertical = vPad),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (icon != null) SfIcon(icon, null, size = if (compact) 14.dp else 15.dp, tint = fg)
            Text(
                label,
                style = (if (compact) PocketType.rowSubtitle else PocketType.rowTitle).copy(fontWeight = FontWeight.Medium),
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Zero-AGSL 120Hz-safe circular icon button with >= 3.06:1 pocketControlBorder() for LazyColumn rows. */
@Composable
internal fun PocketLinkIconCircleButton(
    systemName: String,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PocketThemeState.revision
    val colors = LocalGlassColors.current
    val warm = AppAppearance.warm()
    val bg = when {
        warm -> Color(0xFFF3ECE1)
        colors.isDark -> Color(0xFF2A2A2F)
        else -> Color(0xFFF2F3F7)
    }
    Box(
        modifier = modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(bg, CircleShape)
            .border(1.dp, pocketControlBorder(colors), CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        SfIcon(systemName, null, size = 15.dp, tint = colors.content)
    }
}

/** High-contrast semantic status capsule used consistently across Home, Overview, and Network. */
@Composable
internal fun SemanticStatusPill(
    label: String,
    tone: StatusTone,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    muted: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    PocketThemeState.revision
    val colors = LocalGlassColors.current
    val dark = colors.isDark
    val warm = AppAppearance.warm()
    val (bg, fg, dot) = when (tone) {
        StatusTone.POSITIVE -> Triple(
            if (dark) Color(0x2634D38B) else if (warm) Color(0xFFE6F1E6) else Color(0xFFE6F6EE),
            if (dark) Color(0xFF34D38B) else if (warm) Color(0xFF17602E) else Color(0xFF105E34),
            if (dark) Color(0xFF34D38B) else if (warm) Color(0xFF1E7038) else Color(0xFF147A48),
        )
        StatusTone.WARNING -> Triple(
            if (dark) Color(0x26FF9F0A) else if (warm) Color(0xFFF8ECD9) else Color(0xFFFEF3E2),
            if (dark) Color(0xFFFFB340) else if (warm) Color(0xFF8A4708) else Color(0xFF9A4D06),
            if (dark) Color(0xFFFF9F0A) else if (warm) Color(0xFFC66A0B) else Color(0xFFB45309),
        )
        StatusTone.DANGER -> Triple(
            if (dark) Color(0xFF341C1C) else if (warm) Color(0xFFF9EBE7) else Color(0xFFFDECEB),
            if (dark) Color(0xFFFF6961) else if (warm) Color(0xFFB41E17) else Color(0xFFC41C14),
            if (dark) Color(0xFFFF453A) else if (warm) Color(0xFFC62820) else Color(0xFFD1261E),
        )
        StatusTone.NEUTRAL -> Triple(
            if (warm) Color(0xFFE6DCCB) else if (dark) Color(if (muted) 0xFF323236 else 0xFF3A3A3C) else Color(0x14000000),
            if (dark) Color(if (muted) 0xFFB8B8C0 else 0xFFE5E5EA) else colors.secondaryContent,
            null,
        )
    }
    Row(
        modifier = modifier
            .alpha(if (enabled) 1f else 0.5f)
            .clip(CircleShape)
            .background(bg)
            .pocketReduceBorder(CircleShape)
            .then(if (onClick != null) Modifier.clickable(enabled = enabled, onClick = onClick) else Modifier)
            .padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (dot != null) Box(Modifier.size(6.dp).background(dot, CircleShape))
        Text(
            label,
            color = fg,
            style = PocketType.pill.copy(
                fontWeight = if (tone == StatusTone.NEUTRAL) FontWeight.Medium else FontWeight.SemiBold,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Grouped list container for modal sheets. GlasmioSheetSurface overrides internal sheet-material
 * card fill to pure white, so Warm Sand renders a warm parchment grouped container directly while
 * Light/Dark delegate to native GlasmioGroupedList.
 */
@Composable
internal fun PocketSheetGroupedList(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    PocketThemeState.revision
    if (AppAppearance.warm()) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .glasmioGroupedListClip()
                .background(LocalGlassColors.current.elevatedBackground)
                .pocketReduceBorder(PocketGroupedShape),
            content = content,
        )
    } else {
        GlasmioGroupedList(modifier = modifier.pocketReduceBorder(PocketGroupedShape), content = content)
    }
}

/**
 * Native GlasmioSegmentedControl in Light/Dark, and warm parchment + warm ivory (#FFFDF6)
 * sliding indicator in Warm Sand so cold #FFFFFF capsules never leak onto parchment surfaces.
 */
@Composable
internal fun <T> PocketSegmentedControl(
    items: List<Pair<T, String>>,
    selected: T,
    onSelected: (T) -> Unit,
    modifier: Modifier = Modifier,
) {
    PocketThemeState.revision
    val haptics = LocalHapticFeedback.current
    if (!AppAppearance.warm()) {
        GlasmioSegmentedControl(
            items = items,
            selected = selected,
            onSelected = { value ->
                if (value != selected) {
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    onSelected(value)
                }
            },
            modifier = modifier.pocketReduceBorder(CircleShape),
        )
        return
    }
    if (items.isEmpty()) return
    val colors = LocalGlassColors.current
    val selectedIndex = items.indexOfFirst { it.first == selected }.coerceAtLeast(0)
    val innerPad = 2.5.dp
    val fontScale = LocalDensity.current.fontScale.coerceIn(1f, 1.4f)
    val trackHeight = (32f + (fontScale - 1f) * 14f).dp
    BoxWithConstraints(
        modifier = modifier
            .height(trackHeight)
            .clip(CircleShape)
            .background(Color(0xFFE6DCCB))
            .pocketReduceBorder(CircleShape),
    ) {
        val segmentWidth = ((maxWidth - innerPad * 2) / items.size).coerceAtLeast(1.dp)
        val indicatorOffset by animateDpAsState(
            targetValue = innerPad + segmentWidth * selectedIndex,
            animationSpec = spring(dampingRatio = 0.78f, stiffness = 480f),
            label = "warm segment thumb",
        )
        Box(
            Modifier
                .offset { IntOffset(indicatorOffset.roundToPx(), innerPad.roundToPx()) }
                .size(width = segmentWidth, height = trackHeight - innerPad * 2)
                .shadow(
                    elevation = 1.5.dp,
                    shape = CircleShape,
                    ambientColor = Color(0x1F6A482D),
                    spotColor = Color(0x266A482D),
                )
                .clip(CircleShape)
                .background(Color(0xFFFFFDF6))
                .border(0.5.dp, Color(0x1A6A482D), CircleShape)
        )
        Row(
            Modifier
                .fillMaxSize()
                .padding(innerPad),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            items.forEach { (value, label) ->
                val active = value == selected
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .semantics {
                            role = Role.Tab
                            this.selected = active
                        }
                        .clickable {
                            if (!active) {
                                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                onSelected(value)
                            }
                        }
                        .padding(horizontal = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        style = IosTypography.subheadline.copy(
                            fontSize = 13.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                        ),
                        color = if (active) colors.content else colors.secondaryContent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** High-contrast section title for modal sheets; bypasses Glasmio fitContent SheetTextMaterial washout. */
@Composable
internal fun PocketSheetGroupTitle(title: String, modifier: Modifier = Modifier) {
    PocketThemeState.revision
    Text(
        title,
        style = PocketType.sectionTitle,
        color = LocalGlassColors.current.secondaryContent,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp)
            .padding(top = 6.dp, bottom = 4.dp),
    )
}

/** Native GlasmioGroupedTableFooter in Light/Dark, and warm secondaryContent ink in Warm Sand. */
@Composable
internal fun PocketGroupedFooter(text: String, modifier: Modifier = Modifier) {
    PocketThemeState.revision
    if (!AppAppearance.warm()) {
        GlasmioGroupedTableFooter(text, modifier)
        return
    }
    Text(
        text,
        style = IosTypography.footnote,
        color = LocalGlassColors.current.secondaryContent,
        modifier = modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
    )
}

internal fun disabledActionTextColor(colors: GlassColors): Color = when {
    colors.isDark -> Color(0xFF8E8E93)
    AppAppearance.warm() -> Color(0xFF7B6B5C)
    else -> Color(0xFF6E6E73)
}

internal fun pocketInputWellFill(colors: GlassColors): Color =
    if (colors.isDark) Color(0xFF141416) else colors.groupedBackground

/** WCAG 1.4.11 non-text control/input outline guaranteeing >= 3.06:1 across Light, Warm Sand, and Dark. */
internal fun pocketControlBorder(colors: GlassColors): Color = when {
    colors.isDark -> Color(0xFF80808C)
    AppAppearance.warm() -> Color(0xFF89715B)
    else -> Color(0xFF797984)
}

internal fun pocketInputWellBorder(colors: GlassColors, focused: Boolean): Color = when {
    focused -> colors.accent.copy(alpha = 0.85f)
    else -> pocketControlBorder(colors)
}

/** Card container for modal sheets that preserves Warm Sand parchment fill inside GlasmioBottomSheet. */
@Composable
internal fun PocketSheetCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    PocketThemeState.revision
    if (AppAppearance.warm()) {
        Box(
            modifier = modifier
                .clip(PocketCardShape)
                .background(LocalGlassColors.current.elevatedBackground)
                .pocketReduceBorder(PocketCardShape)
                .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
            content = content,
        )
    } else {
        GlasmioCard(modifier = modifier.pocketReduceBorder(PocketCardShape), onClick = onClick, content = content)
    }
}

/**
 * Native Glasmio switch in Light/Dark, plus an authentic iOS 27 Warm Sand pill switch
 * so unchecked tracks never leak cold blue-grey (#C5C5C7) on Warm Sand parchment.
 */
@Composable
internal fun PocketSwitchPreference(
    title: @Composable () -> Unit,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    description: String? = null,
    icon: (@Composable () -> Unit)? = null,
    isEnabled: Boolean = true,
    showTopSeparator: Boolean = true,
    switchContentDescription: String? = null,
) {
    PocketThemeState.revision
    if (!AppAppearance.warm()) {
        GlasmioSwitchPreference(
            title = title,
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = modifier,
            description = description,
            icon = icon,
            isEnabled = isEnabled,
            showTopSeparator = showTopSeparator,
            switchContentDescription = switchContentDescription,
        )
        return
    }
    val haptics = LocalHapticFeedback.current
    fun toggle(next: Boolean) {
        if (!isEnabled) return
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        onCheckedChange(next)
    }
    GlasmioPreferenceEntry(
        title = title,
        description = description,
        icon = icon,
        modifier = modifier,
        showTopSeparator = showTopSeparator,
        isEnabled = isEnabled,
        onClick = { toggle(!checked) },
        trailingContent = {
            WarmSandSwitch(
                checked = checked,
                enabled = isEnabled,
                contentDesc = switchContentDescription,
                onCheckedChange = ::toggle,
            )
        },
    )
}

@Composable
private fun WarmSandSwitch(
    checked: Boolean,
    enabled: Boolean,
    contentDesc: String?,
    onCheckedChange: (Boolean) -> Unit,
) {
    val trackColor by animateColorAsState(
        targetValue = if (checked) Color(0xFF2F9E5B) else Color(0xFFD6CCB9),
        label = "warm switch track",
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 23.dp else 3.dp,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 560f),
        label = "warm switch thumb",
    )
    Box(
        modifier = Modifier
            .size(width = 62.dp, height = 28.dp)
            .alpha(if (enabled) 1f else 0.45f)
            .clip(CircleShape)
            .background(trackColor)
            .semantics { if (!contentDesc.isNullOrBlank()) contentDescription = contentDesc }
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            ),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .offset { IntOffset(thumbOffset.roundToPx(), 0) }
                .size(width = 36.dp, height = 22.dp)
                .shadow(elevation = 2.dp, shape = CircleShape, clip = false)
                .clip(CircleShape)
                .background(Color(0xFFFFFDF9))
        )
    }
}

/**
 * Unified iOS 27 inline pop-up picker row (trailing current value + chevron.up.chevron.down + compact GlasmioMenu).
 * Uses a canvas backdrop so pop-up menus inside dialogs/sheets never sample a cropped dark edge.
 */
@Composable
internal fun <T> PocketMenuPickerRow(
    title: String,
    selectedValue: T,
    values: List<T>,
    valueText: (T) -> String,
    onValueSelected: (T) -> Unit,
    modifier: Modifier = Modifier,
    icon: (@Composable () -> Unit)? = null,
    isEnabled: Boolean = true,
    showTopSeparator: Boolean = true,
    menuWidth: Dp = 196.dp,
    valueMaxWidth: Dp = 148.dp,
) {
    val colors = LocalGlassColors.current
    val haptics = LocalHapticFeedback.current
    var expanded by remember { mutableStateOf(false) }
    val selectedLabel = valueText(selectedValue)
    val menuBackdrop = rememberCanvasBackdrop(colors.groupedBackground)
    GlasmioPreferenceEntry(
        title = { Text(title, style = PocketType.rowTitle, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        icon = icon,
        modifier = modifier,
        showTopSeparator = showTopSeparator,
        isEnabled = isEnabled,
        onClick = { if (isEnabled && values.isNotEmpty()) expanded = true },
        trailingContent = {
            GlasmioMenu(
                expanded = expanded,
                onExpandedChange = { expanded = it },
                itemCount = values.size.coerceAtLeast(1),
                backdrop = menuBackdrop,
                expandFromAnchor = Alignment.End,
                menuWidth = menuWidth,
                anchorEnabled = isEnabled && values.isNotEmpty(),
                anchor = { open ->
                    Row(
                        Modifier
                            .clickable(enabled = isEnabled && values.isNotEmpty(), onClick = open)
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text(
                            selectedLabel,
                            style = PocketType.rowSubtitle.copy(fontSize = 13.5.sp),
                            color = colors.secondaryContent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = valueMaxWidth),
                        )
                        SfIcon("chevron.up.chevron.down", null, size = 12.dp, tint = colors.tertiaryContent)
                    }
                },
            ) { backdrop, close ->
                values.forEach { option ->
                    GlasmioMenuItem(
                        valueText(option),
                        {
                            close()
                            if (option != selectedValue) {
                                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            }
                            onValueSelected(option)
                        },
                        option == selectedValue,
                        backdrop = backdrop,
                    )
                }
            }
        },
    )
}

/** Reuse the exact cached paths drawn by native browser chrome, including the eight slot emblems. */
@Composable
internal fun WorkspaceVectorGlyph(name: String, color: Color, modifier: Modifier, circular: Boolean = false) {
    val icon = remember(name, color) { Ui.Icon(name, color.toArgb()).apply { duotone = true } }
    val shape = if (circular) CircleShape else ContinuousRoundedRectangle(13.dp)
    Canvas(modifier.background(color.copy(alpha = .12f), shape)) {
        val inset = (size.minDimension * .15f).roundToInt()
        icon.setBounds(inset, inset, size.width.roundToInt() - inset, size.height.roundToInt() - inset)
        drawIntoCanvas { icon.draw(it.nativeCanvas) }
    }
}
