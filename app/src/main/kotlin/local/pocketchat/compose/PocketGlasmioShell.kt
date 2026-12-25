package local.pocketchat

import android.content.SharedPreferences
import android.database.ContentObserver
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.glass.*
import io.github.neoruaa.glasmio.glass.render.Backdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberLayerBackdrop
import io.github.neoruaa.glasmio.icons.*
import io.github.neoruaa.glasmio.scaffold.*
import io.github.neoruaa.glasmio.scaffold.navigation.GlasmioNavHeaderMotion
import io.github.neoruaa.glasmio.ui.*

private fun extensions(t: WorkspaceStrings) =
    GlasmioTabItem(AppHub.EXTENSIONS, t("扩展", "Extensions"), SfSymbol.Sparkles)

internal fun headerIcon(name: String, label: String, click: () -> Unit) =
    GlasmioHeaderAction(key = name, visualKey = name, contentDescription = label, onClick = click) { SfIcon(name, null) }

@Composable
internal fun wideWorkbench() = glasmioNavigationLayout() == GlasmioNavigationLayout.TopTabs

internal val LocalWideTwoColumns = compositionLocalOf { true }

// Glasmio 0.1.7 tab items accept the bounded SfSymbol enum, unlike string-based SfIcon.
@Composable
private fun tabs(page: Int): List<GlasmioTabItem<Int>> {
    val t = workspaceStrings()
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var activeDownloads by remember { mutableIntStateOf(0) }
    var updateAvailable by remember { mutableStateOf(false) }
    LaunchedEffect(context, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            // Conflate invalidations during a read. Only one query per source can run at once.
            launch {
                val changes = Channel<Unit>(Channel.CONFLATED)
                val observer = object : ContentObserver(null) {
                    override fun onChange(selfChange: Boolean) { changes.trySend(Unit) }
                }
                val resolver = context.contentResolver
                resolver.registerContentObserver(DownloadLibraryChanges.uri(context), false, observer)
                try {
                    changes.trySend(Unit)
                    for (event in changes) {
                        activeDownloads = withContext(Dispatchers.IO) {
                            runCatching { DownloadLibrary.get(context).activeCount() }.getOrDefault(0)
                        }
                    }
                } finally {
                    resolver.unregisterContentObserver(observer)
                }
            }
            launch {
                val changes = Channel<Unit>(Channel.CONFLATED)
                val prefs = withContext(Dispatchers.IO) { AppUpdateManager.cachedPreferences(context) }
                val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                    if (key == null || key == "latestMetadata" || key == "metadata" || key == "channel")
                        changes.trySend(Unit)
                }
                prefs.registerOnSharedPreferenceChangeListener(listener)
                try {
                    changes.trySend(Unit)
                    for (event in changes) {
                        updateAvailable = withContext(Dispatchers.IO) {
                            AppUpdateManager.cachedUpdateAvailable(context, prefs)
                        }
                    }
                } finally {
                    prefs.unregisterOnSharedPreferenceChangeListener(listener)
                }
            }
        }
    }
    return remember(page, t, activeDownloads, updateAvailable) {
        listOf(
            GlasmioTabItem(AppHub.CHAT, t("浏览器", "Browser"),
                if (page == AppHub.CHAT) SfSymbol.SafariFilled else SfSymbol.Safari),
            GlasmioTabItem(AppHub.ENVIRONMENTS, t("环境", "Spaces"), SfSymbol.Layers),
            GlasmioTabItem(AppHub.DOWNLOADS, t("下载", "Files"),
                if (page == AppHub.DOWNLOADS) SfSymbol.DownloadFilled else SfSymbol.Download,
                badge = if (activeDownloads > 0) GlasmioBarButtonItemBadge.badgeWithCount(activeDownloads) else null),
            GlasmioTabItem(AppHub.NETWORK, t("网络", "Network"), SfSymbol.RadioWaves),
            GlasmioTabItem(AppHub.SETTINGS, t("设置", "Settings"),
                if (page == AppHub.SETTINGS) SfSymbol.Settings else SfSymbol.Gearshape,
                badge = if (updateAvailable) GlasmioBarButtonItemBadge.indicatorBadge() else null),
        )
    }
}

@Composable
private fun dockInsets(): WindowInsets {
    val safe = WindowInsets.navigationBars.union(WindowInsets.displayCutout.only(WindowInsetsSides.Bottom))
    return if (glasmioNavigationBarStyle() == GlasmioNavigationBarStyle.Horizontal)
        safe.only(WindowInsetsSides.Bottom) else safe
}

/** The same dock is also mounted in the management footer inside each profile process. */
@Composable
internal fun PocketDock(
    page: Int, backdrop: Backdrop, navigation: GlasmioNavigationScrollState,
    select: (Int) -> Unit, modifier: Modifier = Modifier,
    insets: WindowInsets = dockInsets(),
    items: List<GlasmioTabItem<Int>> = tabs(page),
) {
    val t = workspaceStrings()
    val style = glasmioNavigationBarStyle()
    val margin = if (style == GlasmioNavigationBarStyle.Horizontal)
        GlasmioAdaptiveNavigationDefaults.HorizontalLayoutSideMargin
    else 12.dp
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var resumeTick by remember { mutableIntStateOf(0) }
    var resetDockOnResume by remember { mutableStateOf(false) }
    DisposableEffect(lifecycle) {
        var paused = false
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) paused = true
            else if (event == Lifecycle.Event.ON_RESUME && paused) {
                paused = false
                if (resetDockOnResume) {
                    resetDockOnResume = false
                    resumeTick++
                }
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val onSelectTab: (Int) -> Unit = remember(select) {
        { target ->
            if (target == AppHub.CHAT) resetDockOnResume = true
            select(target)
        }
    }
    val density = LocalDensity.current
    val dockDensity = remember(density) {
        Density(density.density, fontScale = density.fontScale.coerceAtMost(1.06f))
    }
    GlasmioBackdropProvider(backdrop) {
        CompositionLocalProvider(LocalDensity provides dockDensity) {
            key(resumeTick) {
                GlasmioNavigationBarWithTrailingItem(
                    items = items,
                    trailingItem = extensions(t),
                    selectedKey = page,
                    onSelected = onSelectTab,
                    onReselect = onSelectTab,
                    onExpand = navigation::expand,
                    compactProgress = navigation.compactProgress,
                    style = style,
                    detachTrailingItem = true,
                    backdrop = backdrop,
                    modifier = modifier.fillMaxWidth()
                        .padding(horizontal = margin)
                        .padding(bottom = glasmioNavigationBarBottomMargin(insets))
                        .glasmioNavigationScrollHint(navigation.scrollHintProgress)
                        .windowInsetsPadding(insets),
                )
            }
        }
    }
}

private fun sidebarIconName(key: Int, active: Boolean): String = when (key) {
    AppHub.CHAT -> if (active) "safari.fill" else "safari"
    AppHub.ENVIRONMENTS -> "square.3.layers.3d"
    AppHub.DOWNLOADS -> if (active) "arrow.down.circle.fill" else "arrow.down.circle"
    AppHub.NETWORK -> "dot.radiowaves.left.and.right"
    AppHub.SETTINGS -> if (active) "gear" else "gearshape"
    else -> "sparkles"
}

@Composable
private fun Sidebar(
    state: GlasmioAdaptiveNavigationState, page: Int,
    search: PocketSearchState, select: (Int) -> Unit, items: List<GlasmioTabItem<Int>>,
) {
    val t = workspaceStrings()
    val colors = LocalGlassColors.current
    var query by remember { mutableStateOf("") }
    var expanded by remember { mutableStateOf(true) }
    val hide = t("收起侧边栏", "Hide sidebar")
    var field by remember { mutableStateOf<Rect?>(null) }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 10.dp)) {
            GlasmioSidebarToolbar(
                leading = { Text(t("元婴期院士", "PocketChat"), style = IosTypography.headline, modifier = Modifier.padding(start = 12.dp)) },
                trailing = {
                    GlasmioIconButton(onClick = { state.sidebarExpanded = false },
                        modifier = Modifier.semantics { contentDescription = hide }) { GlasmioSidebarToggleIcon() }
                },
            )
            Box(Modifier.onGloballyPositioned { field = it.boundsInWindow() }) {
                GlasmioSidebarSearchField(query, { query = it }, onSearch = {
                    state.sidebarExpanded = false
                    search.open(query, field)
                    query = ""
                }, placeholder = t("搜索环境、记忆与命令", "Search spaces, memory & commands"))
            }
            GlasmioSidebarSectionHeader(t("工作区", "Workspace"), expanded, { expanded = it })
            if (expanded) (items + extensions(t)).filter { it.label.contains(query, true) }.forEach { tab ->
                val active = page == tab.key
                val rowColors = if (active) colors.copy(content = colors.accent) else colors
                CompositionLocalProvider(LocalGlassColors provides rowColors) {
                    GlasmioSidebarRow(
                        title = tab.label,
                        selected = active,
                        onClick = { select(tab.key) },
                        leading = {
                            SfIcon(
                                sidebarIconName(tab.key, active),
                                null,
                                size = 18.dp,
                                tint = if (active) colors.accent else colors.secondaryContent,
                            )
                        },
                    )
                }
            }
        }
        val sidebarDivider = if (!colors.isDark && !AppAppearance.warm()) Color(0xFFDCDCE2) else colors.separator
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .width(0.5.dp)
                .background(sidebarDivider)
        )
    }
}

/** A page supplies only its header and list. The shell stays at one Compose call site. */
internal class PocketPage(
    val host: ThemedActivity, val page: Int, val title: String, val subtitle: String? = null,
    val actions: List<GlasmioHeaderAction> = emptyList(), val select: ((Int) -> Unit)? = null,
    val refreshing: Boolean = false, val onRefresh: (() -> Unit)? = null,
    val inspector: (@Composable () -> Unit)? = null, val listState: LazyListState,
    val subtitleTrailing: (@Composable () -> Unit)? = null,
    val itemSpacing: Dp = 12.dp,
    val content: LazyListScope.(wide: Boolean) -> Unit,
)

@Composable
internal fun PocketGlasmioScaffold(spec: PocketPage, motion: GlasmioNavHeaderMotion? = null) {
    PocketGlasmioScaffold(
        spec.host, spec.page, spec.title, spec.subtitle, spec.actions, select = spec.select,
        refreshing = spec.refreshing, onRefresh = spec.onRefresh, inspector = spec.inspector,
        listState = spec.listState, headerMotion = motion, subtitleTrailing = spec.subtitleTrailing,
        itemSpacing = spec.itemSpacing,
        content = spec.content,
    )
}

@Composable
internal fun PocketGlasmioScaffold(
    host: ThemedActivity, page: Int, title: String, subtitle: String? = null,
    actions: List<GlasmioHeaderAction> = emptyList(), back: (() -> Unit)? = null,
    select: ((Int) -> Unit)? = null, refreshing: Boolean = false, onRefresh: (() -> Unit)? = null,
    inspector: (@Composable () -> Unit)? = null, listState: LazyListState = rememberLazyListState(),
    headerMotion: GlasmioNavHeaderMotion? = null,
    subtitleTrailing: (@Composable () -> Unit)? = null,
    itemSpacing: Dp = 12.dp,
    content: LazyListScope.(wide: Boolean) -> Unit,
) {
    val t = workspaceStrings()
    val adaptive = rememberGlasmioAdaptiveNavigationState()
    val layout = glasmioNavigationLayout()
    val wide = layout == GlasmioNavigationLayout.TopTabs
    val tabItems = tabs(page)
    val wideTabItems = remember(tabItems, t) { tabItems + extensions(t) }
    val queries = remember { mutableMapOf<Int, PocketSearchState>() }
    val search = queries.getOrPut(page) { PocketSearchState() }
    var topSearchOrb by remember { mutableStateOf<Rect?>(null) }
    DisposableEffect(search) { onDispose { search.dismiss() } }
    val navigation = rememberGlasmioNavigationScrollState(scrollState = listState, enabled = !search.active)
    LaunchedEffect(page) { navigation.expand() }
    val source = rememberLayerBackdrop()
    val bottom = rememberSharedGlassBackdrop(source, source)
    val modal = rememberDetachedSharedGlassBackdrop(bottom) { true }
    PocketGlasmioDialogs.BindBackdrop(host, modal)
    val insets = dockInsets()
    val clearance = insets.asPaddingValues().calculateBottomPadding() +
        if (wide) 0.dp else glasmioNavigationBarStyle().surfaceHeight + glasmioNavigationBarBottomMargin(insets)
    val motion = headerMotion ?: remember { GlasmioNavHeaderMotion(page) }
    val collapse = rememberGlasmioHeaderCollapseState(listState)
    val scroll = remember(collapse) { GlasmioHeaderScrollState(collapseProgress = { collapse.value }) }
    val hideHeaderActions by remember(navigation, collapse, wide) {
        derivedStateOf {
            !wide && (navigation.isCompact || navigation.compactProgress.value > 0.35f) && collapse.value > 0.35f
        }
    }
    val visibleActions = if (hideHeaderActions) emptyList() else actions
    val currentHeader = remember(title, subtitle, back, visibleActions, scroll, t) {
        GlasmioHeaderSpec(
            title = title, subtitle = subtitle,
            leading = if (back == null) emptyList() else listOf(GlasmioHeaderGroup("back",
                listOf(headerIcon("chevron.left", t("返回", "Back"), back)))),
            trailing = if (visibleActions.isEmpty()) emptyList() else listOf(GlasmioHeaderGroup("actions", visibleActions)),
            scrollState = scroll,
        )
    }
    // Glasmio asks for both endpoints during a transition, including the outgoing actions.
    val headers = remember { mutableMapOf<Any, GlasmioHeaderSpec>() }
    SideEffect { headers[page] = currentHeader }
    val navigate: (Int) -> Unit = remember(page, back, select, host, listState, navigation, search) {
        { target ->
            if (target < 0) search.open(source = topSearchOrb)
            else if (target == page && back != null) back()
            else if (target == page) { listState.requestScrollToItem(0); navigation.expand() }
            else if (select != null) select(target)
            else WorkspaceNavigation.selectPage(host, page, target)
        }
    }
    GlasmioAdaptiveNavigationScaffold(
        state = adaptive, contentBackdrop = source, layout = layout, extendContentUnderSidebar = wide,
        sidebar = { Sidebar(adaptive, page, search, navigate, tabItems) },
    ) {
        PocketFloatingSearch(host, search, source) { transition ->
            Box(Modifier.fillMaxSize()) {
                GlasmioNavigationScaffold(
                    contentBackdrop = source, motion = motion,
                    header = { key -> if (key == page) currentHeader else headers[key] ?: currentHeader },
                    topBarPreferredWidth = if (wide) minOf(620.dp, GlasmioTabBarDefaults.preferredWidth(wideTabItems, showsSidebar = true)) else null,
                    topBar = if (wide) ({ available ->
                        Box(Modifier.widthIn(max = minOf(620.dp, available))
                            .onGloballyPositioned { adaptive.tabBarBounds.value = it.boundsInWindow() }) {
                            GlasmioTabBar(
                                items = wideTabItems, selectedKey = page, searchKey = -1,
                                searchLabel = t("搜索记忆与命令", "Search memory & commands"),
                                onSelected = navigate, onReselect = navigate,
                                onSearchClick = { search.open(source = topSearchOrb) },
                                onSidebarToggle = adaptive::toggleSidebar,
                                sidebarToggleLabel = if (adaptive.sidebarExpanded) t("收起侧边栏", "Hide sidebar") else t("显示侧边栏", "Show sidebar"),
                                onSearchBoundsChanged = { topSearchOrb = it },
                            )
                        }
                    }) else null,
                ) { header ->
                    CompositionLocalProvider(LocalBlurBackdrop provides modal) {
                        val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
                        val animatedTop = if (wide) {
                            val targetTop = if (adaptive.sidebarExpanded) statusTop + 20.dp else header.calculateTopPadding()
                            animateDpAsState(targetValue = targetTop, label = "wide sidebar top").value
                        } else {
                            header.calculateTopPadding()
                        }
                        val startPad by animateDpAsState(
                            targetValue = if (wide && adaptive.sidebarExpanded) 24.dp else 16.dp,
                            label = "wide sidebar start",
                        )
                        val body = PaddingValues(start = startPad, end = 16.dp,
                            top = animatedTop,
                            bottom = clearance + 48.dp)
                        Box(Modifier.fillMaxSize()) {
                            // PageBody installs GlasmioOverscrollHost and binds GlasmioVerticalScrollBar.
                            GlasmioPageBody(contentPadding = body, scrollBarState = listState,
                                topBarBlurProgress = { 0f }) { padding ->
                                BoxWithConstraints(Modifier.fillMaxSize()) {
                                    val inspectorWidth = (maxWidth * 0.30f).coerceIn(316.dp.coerceAtMost(maxWidth * 0.48f), 360.dp)
                                    val centerWidth = if (wide && inspector != null) maxWidth - inspectorWidth else maxWidth
                                    val twoColumns = !wide || centerWidth >= 600.dp
                                    Row(Modifier.fillMaxSize().nestedScroll(navigation.nestedScrollConnection)) {
                                        Box(Modifier.weight(1f)) {
                                            CompositionLocalProvider(LocalWideTwoColumns provides twoColumns) {
                                                key(page) {
                                                    val list: @Composable () -> Unit = {
                                                        LazyColumn(
                                                            state = listState, flingBehavior = rememberGlasmioFlingBehavior(),
                                                            modifier = Modifier.fillMaxSize().glasmioHorizontalEdgeToEdge().consumeWindowInsets(padding),
                                                            contentPadding = glasmioHorizontalContentPadding(padding),
                                                            verticalArrangement = Arrangement.spacedBy(itemSpacing),
                                                        ) {
                                                            item(key = "pageTitle", contentType = "pageTitle") { LargeTitle(title, subtitle, subtitleTrailing, collapse) }
                                                            content(wide)
                                                        }
                                                    }
                                                    if (onRefresh != null) GlasmioPullToRefreshBox(
                                                        isRefreshing = refreshing, onRefresh = onRefresh, modifier = Modifier.fillMaxSize(),
                                                        indicatorPadding = PaddingValues(top = padding.calculateTopPadding()),
                                                    ) { list() }
                                                    else list()
                                                }
                                            }
                                        }
                                        if (wide && inspector != null) {
                                            Box(Modifier.width(inspectorWidth).fillMaxHeight()
                                                .padding(top = header.calculateTopPadding(), end = 16.dp, bottom = clearance + 16.dp)) {
                                                inspector()
                                            }
                                        }
                                    }
                                    if (!wide) {
                                        PocketThemeState.revision
                                        val reduce = AppAppearance.reduceTransparency()
                                        val canvas = LocalGlassColors.current.groupedBackground
                                        val bottomScrim = remember(canvas, reduce) {
                                            if (reduce) {
                                                Brush.verticalGradient(
                                                    0.0f to Color.Transparent,
                                                    0.24f to canvas.copy(alpha = 0.90f),
                                                    0.44f to canvas,
                                                    1.0f to canvas,
                                                )
                                            } else {
                                                Brush.verticalGradient(
                                                    0.0f to Color.Transparent,
                                                    0.24f to canvas.copy(alpha = 0.88f),
                                                    0.42f to canvas,
                                                    1.0f to canvas,
                                                )
                                            }
                                        }
                                        Box(
                                            Modifier
                                                .align(Alignment.BottomCenter)
                                                .fillMaxWidth()
                                                .height(clearance + 44.dp)
                                                .background(bottomScrim)
                                        )
                                    }
                                }
                            }
                            if (!wide) CollapsedHeaderTitle(title, collapse, back != null, visibleActions.size)
                        }
                    }
                }
                if (!wide) {
                    PocketDock(page, bottom, navigation, navigate,
                        Modifier.align(Alignment.BottomCenter).graphicsLayer {
                            val progress = transition.progressState.value.coerceIn(0f, 1f)
                            alpha = 1f - progress
                            scaleX = 1f - .08f * progress
                            scaleY = scaleX
                            transformOrigin = TransformOrigin(1f, 1f)
                        }, items = tabItems)
                }
            }
        }
    }
}

@Composable
private fun CollapsedHeaderTitle(title: String, collapse: State<Float>, hasLeading: Boolean, trailingCount: Int) {
    if (title.isBlank()) return
    val colors = LocalGlassColors.current
    val canvas = colors.groupedBackground
    val featherBrush = remember(canvas) {
        Brush.verticalGradient(
            0.0f to canvas,
            1.0f to Color.Transparent,
        )
    }
    val topInsets = WindowInsets.statusBars.union(WindowInsets.captionBar.only(WindowInsetsSides.Top))
    val horizontalSafe = when {
        trailingCount >= 3 -> 156.dp
        trailingCount == 2 -> 112.dp
        hasLeading || trailingCount > 0 -> 64.dp
        else -> 24.dp
    }
    Box(
        Modifier
            .fillMaxWidth()
            .glasmioAdaptiveContent()
            .graphicsLayer {
                val progress = collapse.value.coerceIn(0f, 1f)
                alpha = if (progress <= 0.01f) 0f else progress
            },
    ) {
        Column(Modifier.fillMaxWidth()) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(canvas)
                    .windowInsetsPadding(topInsets)
                    .height(50.dp),
            )
            Spacer(Modifier.fillMaxWidth().height(16.dp).background(featherBrush))
        }
        Box(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(topInsets)
                .height(GlasmioToolbarDefaults.Height)
                .padding(horizontal = horizontalSafe),
            contentAlignment = Alignment.Center,
        ) {
            GlasmioToolbarTitle(
                text = title,
                style = IosTypography.headline.copy(fontWeight = FontWeight.SemiBold),
                modifier = Modifier.fillMaxWidth().graphicsLayer {
                    val progress = collapse.value.coerceIn(0f, 1f)
                    translationY = (1f - progress) * 6.dp.toPx()
                },
                color = colors.content,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun LargeTitle(
    title: String,
    subtitle: String?,
    subtitleTrailing: (@Composable () -> Unit)?,
    collapse: State<Float>,
) {
    Column(Modifier.fillMaxWidth().graphicsLayer {
        val progress = collapse.value.coerceIn(0f, 1f)
        alpha = 1f - progress
        scaleX = 1f - .04f * progress
        scaleY = scaleX
        transformOrigin = TransformOrigin(0f, .5f)
    }.padding(horizontal = 4.dp)) {
        Text(title, style = PocketType.pageTitle)
        if (!subtitle.isNullOrBlank() || subtitleTrailing != null) {
            Row(
                Modifier.fillMaxWidth().padding(top = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        subtitle,
                        Modifier.weight(1f),
                        style = PocketType.pageSubtitle,
                        color = LocalGlassColors.current.secondaryContent,
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }
                subtitleTrailing?.invoke()
            }
        }
    }
}
