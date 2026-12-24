package local.pocketchat

import android.os.Build
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.*
import top.yukonga.miuix.kmp.symbol.VariableSymbol
import top.yukonga.miuix.kmp.symbol.rememberSymbolPainter
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun wideWorkbench(): Boolean {
    val c = LocalConfiguration.current
    val size = LocalWindowInfo.current.containerSize
    val width = with(LocalDensity.current) { size.width.toDp().value.toInt() }
    return BrowserOrientationPolicy.isTabletWide(c.smallestScreenWidthDp, width) && size.width > size.height
}

@Composable
internal fun SymbolGlyph(symbol: VariableSymbol, label: String?, color: Color, modifier: Modifier = Modifier) {
    Icon(painter = rememberSymbolPainter(symbol), contentDescription = label,
        modifier = modifier.size(22.dp), tint = color)
}

@Composable
private fun Modifier.glass(layer: LayerBackdrop?, active: Boolean = false): Modifier {
    val colors = MiuixTheme.colorScheme
    val ink = if (active) colors.primary else colors.surface
    if (layer == null || Build.VERSION.SDK_INT < 33) {
        return shadow(if (active) 0.dp else 5.dp, PocketPill)
            .background(if (active) colors.primaryContainer else ink.copy(alpha = .96f), PocketPill)
            .border(1.dp, colors.outline.copy(alpha = .53f), PocketPill)
    }
    val veil = ink.copy(alpha = if (active) .22f else .74f)
    return drawBackdrop(
        backdrop = layer, shape = { PocketPill },
        effects = {
            vibrancy()
            blur(if (active) 4.dp.toPx() else 14.dp.toPx())
            lens(10.dp.toPx(), 16.dp.toPx(), depthEffect = true, chromaticAberration = active)
        },
        onDrawSurface = { drawRect(veil) }
    )
}

@Composable
internal fun LiquidGlassActionPill(
    layer: LayerBackdrop?, icon: VariableSymbol, label: String, active: Boolean = false, click: () -> Unit
) {
    val colors = MiuixTheme.colorScheme
    Box(Modifier.size(48.dp).padding(2.dp).glass(layer, active).clip(PocketPill)
        .clickable(role = Role.Button, onClick = click), contentAlignment = Alignment.Center) {
        SymbolGlyph(icon, label, if (active) colors.primary else colors.onSurface)
    }
}

private val destinations = intArrayOf(AppHub.ENVIRONMENTS, AppHub.NETWORK, AppHub.DOWNLOADS, AppHub.SETTINGS)

@Composable
private fun NavItems(layer: LayerBackdrop?, page: Int, rail: Boolean, en: Boolean, select: (Int) -> Unit) {
    val colors = MiuixTheme.colorScheme
    val labels = if (en) listOf("Spaces", "Network", "Files", "Settings") else listOf("环境", "网络", "下载", "设置")
    val symbols = with(MiuixIcons.Symbol) { listOf(Layers, GlobalVpn, Download, Settings) }
    var target by remember(page) { mutableIntStateOf(page) }
    val owner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(owner, page) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) target = page
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    BoxWithConstraints(Modifier.glass(layer).padding(5.dp).selectableGroup()) {
        val w = if (rail) 62.dp else maxWidth / 4
        val h = if (rail) 68.dp else 56.dp
        val shift by animateDpAsState((if (rail) h else w) * destinations.indexOf(target).coerceAtLeast(0),
            spring(dampingRatio = .76f, stiffness = 470f), label = "selected destination")
        Box(Modifier.offset {
            if (rail) IntOffset(0, shift.roundToPx()) else IntOffset(shift.roundToPx(), 0)
        }.size(w, h).glass(layer, true))
        destinations.forEachIndexed { i, id ->
            val selected = id == target
            val tint = if (selected) colors.primary else colors.onSurface
            Column(Modifier.offset(if (rail) 0.dp else w * i, if (rail) h * i else 0.dp)
                .size(w, h).clip(PocketPill).selectable(selected, role = Role.Tab) {
                    target = id
                    select(id)
                    if (id == AppHub.NETWORK && page == AppHub.ENVIRONMENTS) target = page
                }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                SymbolGlyph(symbols[i], null, tint)
                Text(labels[i], color = tint, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            }
        }
        Spacer(if (rail) Modifier.size(w, h * 4) else Modifier.size(w * 4, h))
    }
}

@Composable
internal fun LiquidGlassCapsuleDock(layer: LayerBackdrop?, page: Int, en: Boolean, select: (Int) -> Unit) {
    Box(Modifier.widthIn(max = 440.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        NavItems(layer, page, false, en, select)
    }
}

@Composable
internal fun LiquidGlassNavRail(layer: LayerBackdrop?, page: Int, en: Boolean, select: (Int) -> Unit) {
    Box(Modifier.padding(start = 10.dp).verticalScroll(rememberScrollState())) {
        NavItems(layer, page, true, en, select)
    }
}

/** Only Compose content is recorded. Chromium surfaces are hosted in separate windows. */
@Composable
internal fun GlassWorkspace(
    activity: ThemedActivity, page: Int, showNav: Boolean = true, starsEnabled: Boolean = false,
    select: (Int) -> Unit = { WorkspaceNavigation.selectPage(activity, page, it) },
    overlays: @Composable BoxScope.(LayerBackdrop?) -> Unit = {},
    content: @Composable (Boolean) -> Unit
) {
    val wide = wideWorkbench()
    val en = remember(PocketThemeState.revision, LocalConfiguration.current) { AppLanguage.english(activity) }
    val layer = if (Build.VERSION.SDK_INT >= 33) rememberLayerBackdrop() else null
    val colors = MiuixTheme.colorScheme
    val stars = remember(activity) { if (activity is WindowHomeActivity) DesignUi.Stars(activity) else null }
    Box(Modifier.fillMaxSize().background(colors.background).systemBarsPadding().displayCutoutPadding().imePadding()) {
        Box(Modifier.fillMaxSize().then(if (layer != null) Modifier.layerBackdrop(layer) else Modifier)
            .background(Brush.linearGradient(listOf(colors.primaryContainer, colors.background, colors.background,
                colors.primary.copy(alpha = .09f))))
            .drawBehind {
                if (stars != null && starsEnabled) drawIntoCanvas { canvas ->
                    stars.setBounds(0, 0, size.width.toInt(), size.height.toInt())
                    stars.draw(canvas.nativeCanvas)
                }
            }.padding(start = if (wide && showNav) 90.dp else 0.dp)) {
            content(wide)
        }
        overlays(layer)
        if (showNav && wide) Box(Modifier.align(Alignment.CenterStart)) { LiquidGlassNavRail(layer, page, en, select) }
        if (showNav && !wide) Box(Modifier.align(Alignment.BottomCenter)) { LiquidGlassCapsuleDock(layer, page, en, select) }
    }
}

@Composable
internal fun PocketWorkspace(activity: ThemedActivity, page: Int, content: @Composable () -> Unit) {
    PocketComposeTheme {
        GlassWorkspace(activity, page) { wide ->
            Box(Modifier.fillMaxSize().padding(bottom = if (wide) 0.dp else 86.dp)) { content() }
        }
    }
}