package local.pocketchat

import android.app.Activity
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import io.github.neoruaa.glasmio.core.LocalGlassColors
import io.github.neoruaa.glasmio.glass.LocalBlurBackdrop
import io.github.neoruaa.glasmio.glass.render.Backdrop
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.delay

/** Scrollable children report top-edge scroll progress [0f..1f] to activate native 10dp progressive blur. */
internal val LocalSheetScrollProgress = staticCompositionLocalOf<((Float) -> Unit)?> { null }

/** Scrollable children report whether more content lies below so fitContent sheets fade cleanly above the gesture bar. */
internal val LocalSheetCanScrollForward = staticCompositionLocalOf<((Boolean) -> Unit)?> { null }

/** Computes 0f..1f progressive-blur edge progress from a sheet's LazyListState. */
@Composable
internal fun rememberSheetLazyBlurProgress(state: LazyListState): Float {
    val density = LocalDensity.current
    val edge by remember(state, density) {
        derivedStateOf {
            if (state.firstVisibleItemIndex > 0) 1f
            else (state.firstVisibleItemScrollOffset / with(density) { 28.dp.toPx() }).coerceIn(0f, 1f)
        }
    }
    return edge
}

/** Standard vertical scrolling body for Glasmio sheets so content scrolls cleanly under the blurred top bar. */
@Composable
internal fun GlasmioSheetScrollColumn(
    modifier: Modifier = Modifier,
    spacing: Dp = 14.dp,
    extraBottom: Dp = 28.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scroll = rememberScrollState()
    val sheetPadding = LocalGlasmioSheetContentPadding.current
    val reportBlur = LocalSheetScrollProgress.current
    val reportCanScrollForward = LocalSheetCanScrollForward.current
    val density = LocalDensity.current
    val imeOpen = WindowInsets.ime.getBottom(density) > 0
    val edge by remember(scroll, density) {
        derivedStateOf { (scroll.value / with(density) { 28.dp.toPx() }).coerceIn(0f, 1f) }
    }
    val canScrollForward by remember(scroll) {
        derivedStateOf { scroll.canScrollForward }
    }
    LaunchedEffect(edge, reportBlur) { reportBlur?.invoke(edge) }
    LaunchedEffect(canScrollForward, reportCanScrollForward) { reportCanScrollForward?.invoke(canScrollForward) }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(scroll)
            .padding(
                start = 16.dp,
                end = 16.dp,
                top = sheetPadding.calculateTopPadding() + 8.dp,
                bottom = (if (imeOpen) 0.dp else sheetPadding.calculateBottomPadding()) + extraBottom,
            ),
        verticalArrangement = Arrangement.spacedBy(spacing),
        content = content,
    )
}

/** High-contrast close button for modal sheets when reduceTransparency is enabled, or native glass otherwise. */
@Composable
internal fun PocketSheetCloseButton(label: String, onClick: () -> Unit) {
    PocketThemeState.revision
    val warm = AppAppearance.warm()
    val reduce = AppAppearance.reduceTransparency()
    val palette = LocalGlassColors.current
    if (reduce) {
        val (fill, stroke) = when {
            warm -> Color(0xFFFFFDF9) to Color(0x386A482D)
            palette.isDark -> Color(0xFF343438) to Color(0x52FFFFFF)
            else -> Color.White to Color(0x28000000)
        }
        Box(
            Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(fill, CircleShape)
                .border(0.75.dp, stroke, CircleShape)
                .clickable(onClick = onClick)
                .semantics { contentDescription = label; role = Role.Button },
            contentAlignment = Alignment.Center,
        ) {
            SfIcon("xmark", null, size = 17.dp, tint = palette.content)
        }
    } else {
        GlasmioSheetToolbarButton(onClick = onClick) { SfIcon("xmark", label, size = 17.dp) }
    }
}

/** Presents a Glasmio window from an Activity callback without replacing the current page.
 * The short-lived ComposeView inherits the Activity's lifecycle and saved state owners.
 */
internal object PocketGlasmioDialogs {
    // Keep the page recording scoped to its own window. A sheet can outlive a hub
    // page transition, so invalidate the source as soon as the page is disposed.
    private class PageSource { var value by mutableStateOf<Backdrop?>(null) }

    private fun pageSource(activity: Activity): PageSource {
        val decor = activity.window.decorView
        return decor.getTag(R.id.workspace_modal_backdrop) as? PageSource ?: PageSource().also {
            decor.setTag(R.id.workspace_modal_backdrop, it)
        }
    }

    @Composable
    fun BindBackdrop(activity: Activity, backdrop: Backdrop) {
        DisposableEffect(activity, backdrop) {
            val page = pageSource(activity)
            page.value = backdrop
            onDispose { if (page.value === backdrop) page.value = null }
        }
    }

    fun sheet(
        activity: Activity,
        title: String,
        onDismiss: Runnable? = null,
        fitContent: Boolean = false,
        medium: Boolean = false,
        bottomFade: Boolean = true,
        content: @Composable (close: () -> Unit) -> Unit,
    ): Runnable = present(activity, onDismiss) { shown, close ->
        val s = workspaceStrings()
        var topBlur by remember { mutableFloatStateOf(0f) }
        var canScrollForward by remember { mutableStateOf(false) }
        PocketThemeState.revision
        val warm = AppAppearance.warm()
        val palette = LocalGlassColors.current
        val closeLabel = s("关闭", "Close")
        val topBar: @Composable () -> Unit = {
            GlasmioSheetTopToolbar(title, actions = { PocketSheetCloseButton(closeLabel, close) })
        }
        val body: @Composable ColumnScope.() -> Unit = {
            val sheetView = LocalView.current
            val dark = palette.isDark
            LaunchedEffect(sheetView, dark) {
                val sheetWindow = generateSequence(sheetView.parent) { it.parent }
                    .filterIsInstance<DialogWindowProvider>()
                    .firstOrNull()
                    ?.window
                if (sheetWindow != null) {
                    WindowCompat.getInsetsController(sheetWindow, sheetView).apply {
                        isAppearanceLightNavigationBars = !dark
                        isAppearanceLightStatusBars = !dark
                    }
                    sheetWindow.isNavigationBarContrastEnforced = false
                }
            }
            // Do not pad the outer host with LocalGlasmioSheetContentPadding; let scrollable
            // children consume it internally so rows slide beneath the progressive-blur header.
            // GlasmioSheetSurface overrides LocalGlassColors to cold light sheet defaults;
            // restore Warm Sand's full GlassColors and preserve AA secondary/tertiary ink across Light/Dark sheets.
            val sheetColors = LocalGlassColors.current
            val providers = buildList {
                add(LocalSheetScrollProgress provides { topBlur = it })
                add(LocalSheetCanScrollForward provides { canScrollForward = it })
                if (warm) {
                    add(LocalGlassColors provides palette)
                } else {
                    add(
                        LocalGlassColors provides sheetColors.copy(
                            secondaryContent = palette.secondaryContent,
                            tertiaryContent = palette.tertiaryContent,
                        )
                    )
                }
            }.toTypedArray()
            val sheetCanvas = when {
                warm -> palette.groupedBackground
                palette.isDark -> Color(0xFF1C1C1E)
                else -> Color(0xFFF5F5F4)
            }
            CompositionLocalProvider(*providers) {
                // GlasmioBottomSheet already shrinks & lifts the entire sheet above WindowInsets.ime.
                // Consume IME here instead of adding a second imePadding(), which caused double-IME collapse.
                val imeOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0
                val containerModifier = if (fitContent) Modifier.fillMaxWidth().consumeWindowInsets(WindowInsets.ime)
                else Modifier.fillMaxWidth().weight(1f).consumeWindowInsets(WindowInsets.ime)
                Box(containerModifier, contentAlignment = Alignment.TopCenter) {
                    Box(Modifier.widthIn(max = 680.dp).fillMaxWidth()) { content(close) }
                    if (bottomFade && (!fitContent || canScrollForward)) {
                        val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
                        val bottomFade = remember(sheetCanvas) {
                            Brush.verticalGradient(
                                0.0f to Color.Transparent,
                                0.35f to sheetCanvas.copy(alpha = 0.88f),
                                0.58f to sheetCanvas,
                                1.0f to sheetCanvas,
                            )
                        }
                        Box(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(if (imeOpen) 28.dp else navBottom + 36.dp)
                                .background(bottomFade)
                        )
                    }
                }
            }
        }
        val sheetBgColor: Color? = when {
            warm -> palette.groupedBackground
            fitContent -> if (palette.isDark) Color(0xFF1C1C1E) else Color(0xFFF5F5F4)
            else -> null
        }
        val sheetBackground: (@Composable BoxScope.() -> Unit)? = sheetBgColor?.let { bg ->
            { Box(Modifier.matchParentSize().background(bg)) }
        }
        when {
            fitContent -> GlasmioBottomSheet(
                visible = shown,
                fitContent = true,
                title = title,
                onDismissRequest = close,
                topBarBlurProgress = topBlur,
                topBar = topBar,
                contentBackground = sheetBackground,
                content = body,
            )
            medium -> GlasmioBottomSheet(
                visible = shown,
                skipPartiallyExpanded = false,
                sheetState = rememberGlasmioSheetState(
                    skipPartiallyExpanded = false,
                    initialValue = GlasmioSheetValue.Medium,
                ),
                title = title,
                onDismissRequest = close,
                topBarBlurProgress = topBlur,
                topBar = topBar,
                contentBackground = sheetBackground,
                content = body,
            )
            else -> GlasmioBottomSheet(
                visible = shown,
                title = title,
                onDismissRequest = close,
                topBarBlurProgress = topBlur,
                topBar = topBar,
                contentBackground = sheetBackground,
                content = body,
            )
        }
    }

    @JvmStatic
    fun info(activity: Activity, title: String, message: String) {
        alert(activity, title, message, if (AppLanguage.english(activity)) "OK" else "好", false, null)
    }

    @JvmStatic
    fun alert(
        activity: Activity, title: String, message: String, confirm: String, destructive: Boolean, action: Runnable?,
    ): Runnable = present(activity, null) { shown, close ->
        val s = workspaceStrings()
        var handled by remember { mutableStateOf(false) }
        val buttons = buildList {
            if (action != null) {
                add(GlasmioAlertButtonSpec(s("取消", "Cancel"), close, GlasmioAlertButtonRole.Cancel))
            }
            add(GlasmioAlertButtonSpec(confirm, {
                if (!handled && shown) {
                    handled = true
                    close()
                    if (!activity.isFinishing && !activity.isDestroyed) action?.run()
                }
            }, if (destructive) GlasmioAlertButtonRole.Destructive else GlasmioAlertButtonRole.Default))
        }
        GlasmioAlertDialog(
            visible = shown, onDismissRequest = close, title = title, message = message, buttons = buttons
        )
    }

    fun present(
        activity: Activity, onDismiss: Runnable?,
        window: @Composable (visible: Boolean, close: () -> Unit) -> Unit,
    ): Runnable {
        if (activity.isFinishing || activity.isDestroyed) return Runnable {}
        val page = pageSource(activity)
        val host = ComposeView(activity).apply { id = View.generateViewId() }
        var visible by mutableStateOf(true)
        fun dismiss() {
            if (!visible) return
            visible = false
            onDismiss?.run()
        }
        host.setContent {
            // A cold-start route or an async result must never create a new
            // window above the opaque resume shield. Existing sheets stay underneath it.
            val lifecycle = (activity as LifecycleOwner).lifecycle
            fun ready() = lifecycle.currentState == Lifecycle.State.RESUMED &&
                !activity.isFinishing && !activity.isDestroyed && !AppLockManager.shieldVisible()
            var mounted by remember { mutableStateOf(false) }
            if (mounted || visible && ready()) {
                SideEffect { mounted = true }
                PocketGlasmioTheme(overlay = true) {
                    CompositionLocalProvider(LocalBlurBackdrop provides (page.value ?: LocalBlurBackdrop.current)) {
                        window(visible, ::dismiss)
                    }
                }
            } else if (visible) {
                LaunchedEffect(Unit) {
                    while (visible && !ready()) delay(200)
                    if (visible) mounted = true
                }
            }
            DisposableEffect(Unit) { onDispose { dismiss() } }
            if (!visible) LaunchedEffect(Unit) {
                // Keep the modal mounted throughout Glasmio's dismissal spring.
                if (mounted) delay(650)
                host.post { (host.parent as? ViewGroup)?.removeView(host) }
            }
        }
        activity.addContentView(host, ViewGroup.LayoutParams(-1, -1))
        return Runnable {
            if (Looper.myLooper() == Looper.getMainLooper()) dismiss() else host.post { dismiss() }
        }
    }
}
