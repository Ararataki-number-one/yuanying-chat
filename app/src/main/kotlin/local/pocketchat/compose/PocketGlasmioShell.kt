package local.pocketchat

import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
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

// Glasmio 0.1.7 tab items accept the bounded SfSymbol enum, unlike string-based SfIcon.
@Composable
private fun tabs(page: Int): List<GlasmioTabItem<Int>> {
    val t = workspaceStrings()
    return remember(page, t) {
        listOf(
            GlasmioTabItem(AppHub.CHAT, t("浏览器", "Browser"),
                if (page == AppHub.CHAT) SfSymbol.SafariFilled else SfSymbol.Safari),
            GlasmioTabItem(AppHub.ENVIRONMENTS, t("环境", "Spaces"), SfSymbol.Layers),
            GlasmioTabItem(AppHub.DOWNLOADS, t("下载", "Files"),
                if (page == AppHub.DOWNLOADS) SfSymbol.DownloadFilled else SfSymbol.Download),
            GlasmioTabItem(AppHub.NETWORK, t("网络", "Network"), SfSymbol.RadioWaves),
            GlasmioTabItem(AppHub.SETTINGS, t("设置", "Settings"),
                if (page == AppHub.SETTINGS) SfSymbol.Settings else SfSymbol.Gearshape),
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
) {
    val t = workspaceStrings()
    val style = glasmioNavigationBarStyle()
    val margin = if (style == GlasmioNavigationBarStyle.Horizontal)
        GlasmioAdaptiveNavigationDefaults.HorizontalLayoutSideMargin
    else 12.dp
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var resumeTick by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycle) {
        var paused = false
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) paused = true
            else if (event == Lifecycle.Event.ON_RESUME && paused) {
                paused = false
                resumeTick++
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    GlasmioBackdropProvider(backdrop) {
        key(resumeTick) {
            GlasmioNavigationBarWithTrailingItem(
                items = tabs(page),
                trailingItem = extensions(t),
                selectedKey = page,
                onSelected = select,
                onReselect = select,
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

@Composable
private fun Sidebar(
    state: GlasmioAdaptiveNavigationState, page: Int,
    search: PocketSearchState, select: (Int) -> Unit,
) {
    val t = workspaceStrings()
    var query by remember { mutableStateOf("") }
    var expanded by remember { mutableStateOf(true) }
    val hide = t("收起侧边栏", "Hide sidebar")
    var field by remember { mutableStateOf<Rect?>(null) }
    Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 10.dp)) {
        GlasmioSidebarToolbar(
            leading = { Text("PocketChat", style = IosTypography.headline, modifier = Modifier.padding(start = 12.dp)) },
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
            }, placeholder = t("搜索记忆与命令", "Search memory & commands"))
        }
        GlasmioSidebarSectionHeader(t("工作区", "Workspace"), expanded, { expanded = it })
        if (expanded) (tabs(page) + extensions(t)).filter { it.label.contains(query, true) }.forEach { tab ->
            GlasmioSidebarRow(tab.label, tab.symbol, page == tab.key, onClick = { select(tab.key) })
        }
    }
}

@Composable
internal fun PocketGlasmioScaffold(
    host: ThemedActivity, page: Int, title: String, subtitle: String? = null,
    actions: List<GlasmioHeaderAction> = emptyList(), back: (() -> Unit)? = null,
    select: ((Int) -> Unit)? = null, refreshing: Boolean = false, onRefresh: (() -> Unit)? = null,
    inspector: (@Composable () -> Unit)? = null, listState: LazyListState = rememberLazyListState(),
    content: LazyListScope.(wide: Boolean) -> Unit,
) {
    val t = workspaceStrings()
    val adaptive = rememberGlasmioAdaptiveNavigationState()
    val layout = glasmioNavigationLayout()
    val wide = layout == GlasmioNavigationLayout.TopTabs
    val tabItems = tabs(page)
    val search = remember { PocketSearchState() }
    val navigation = rememberGlasmioNavigationScrollState(scrollState = listState, enabled = !search.active)
    val source = rememberLayerBackdrop()
    val bottom = rememberSharedGlassBackdrop(source, source)
    val modal = rememberDetachedSharedGlassBackdrop(bottom) { true }
    PocketGlasmioDialogs.BindBackdrop(host, modal)
    val insets = dockInsets()
    val clearance = insets.asPaddingValues().calculateBottomPadding() +
        if (wide) 0.dp else glasmioNavigationBarStyle().surfaceHeight + glasmioNavigationBarBottomMargin(insets)
    val motion = remember(page) { GlasmioNavHeaderMotion(page) }
    val collapse = rememberGlasmioHeaderCollapseState(listState)
    val edge = rememberGlasmioHeaderScrollEdgeState(listState)
    val scroll = remember(collapse) { GlasmioHeaderScrollState(collapseProgress = { collapse.value }) }
    val navigate: (Int) -> Unit = { target ->
        if (target == page && back != null) back()
        else if (target == page) { listState.requestScrollToItem(0); navigation.expand() }
        else if (select != null) select(target)
        else WorkspaceNavigation.selectPage(host, page, target)
    }
    GlasmioAdaptiveNavigationScaffold(
        state = adaptive, contentBackdrop = source, layout = layout, extendContentUnderSidebar = wide,
        sidebar = { Sidebar(adaptive, page, search, navigate) },
    ) {
        PocketFloatingSearch(host, search, source) { transition ->
            Box(Modifier.fillMaxSize()) {
                GlasmioNavigationScaffold(
                    contentBackdrop = source, motion = motion,
                    header = {
                        GlasmioHeaderSpec(
                            title = title, subtitle = subtitle,
                            leading = if (back == null) emptyList() else listOf(GlasmioHeaderGroup("back",
                                listOf(headerIcon("chevron.left", t("返回", "Back"), back)))),
                            trailing = if (actions.isEmpty()) emptyList() else listOf(GlasmioHeaderGroup("actions", actions)),
                            scrollState = scroll,
                        )
                    },
                    topBarPreferredWidth = if (wide) minOf(560.dp, GlasmioTabBarDefaults.preferredWidth(tabItems, showsSidebar = true)) else null,
                    topBar = if (wide) ({ available ->
                        // 0.1.7 fixes the trailing glyph to Search. Keep its hit target,
                        // semantics and drag selection, replacing just the 17 dp glyph.
                        var orb by remember { mutableStateOf<Rect?>(null) }
                        Box(Modifier.widthIn(max = minOf(560.dp, available))
                            .onGloballyPositioned { adaptive.tabBarBounds.value = it.boundsInWindow() }) {
                            GlasmioTabBar(
                                items = tabItems, selectedKey = page, searchKey = AppHub.EXTENSIONS,
                                searchLabel = t("扩展", "Extensions"), onSelected = navigate, onReselect = navigate,
                                onSearchClick = { navigate(AppHub.EXTENSIONS) }, onSidebarToggle = adaptive::toggleSidebar,
                                sidebarToggleLabel = if (adaptive.sidebarExpanded) t("收起侧边栏", "Hide sidebar") else t("显示侧边栏", "Show sidebar"),
                                onSearchBoundsChanged = { orb = it },
                            )
                            val bounds = adaptive.tabBarBounds.value
                            val button = orb
                            if (bounds != null && button != null && !button.isEmpty) {
                                val colors = LocalGlassColors.current
                                Box(Modifier.absoluteOffset {
                                    (button.center - bounds.topLeft - androidx.compose.ui.geometry.Offset(13.dp.toPx(), 13.dp.toPx())).round()
                                }.size(26.dp).background(colors.elevatedBackground, CircleShape),
                                    contentAlignment = Alignment.Center) {
                                    SfIcon("sparkles", null, size = 18.dp,
                                        tint = if (page == AppHub.EXTENSIONS) colors.accent else colors.content)
                                }
                            }
                        }
                    }) else null,
                ) { header ->
                    CompositionLocalProvider(LocalBlurBackdrop provides modal) {
                        val body = PaddingValues(start = 16.dp, end = 16.dp,
                            top = header.calculateTopPadding(),
                            bottom = clearance + 28.dp)
                        Box(Modifier.fillMaxSize()) {
                            // PageBody installs GlasmioOverscrollHost and binds GlasmioVerticalScrollBar.
                            GlasmioPageBody(contentPadding = body, scrollBarState = listState,
                                topBarBlurProgress = { edge.value }) { padding ->
                                Box(Modifier.fillMaxSize()) {
                                    Row(Modifier.fillMaxSize().nestedScroll(navigation.nestedScrollConnection)) {
                                        Box(Modifier.weight(1f)) {
                                            val list: @Composable () -> Unit = {
                                                LazyColumn(
                                                    state = listState, flingBehavior = rememberGlasmioFlingBehavior(),
                                                    modifier = Modifier.fillMaxSize().glasmioHorizontalEdgeToEdge().consumeWindowInsets(padding),
                                                    contentPadding = glasmioHorizontalContentPadding(padding),
                                                    verticalArrangement = Arrangement.spacedBy(GlasmioTheme.spacing.section),
                                                ) {
                                                    item(key = "pageTitle") { LargeTitle(title, subtitle, collapse) }
                                                    content(wide)
                                                }
                                            }
                                            if (onRefresh != null) GlasmioPullToRefreshBox(
                                                isRefreshing = refreshing, onRefresh = onRefresh, modifier = Modifier.fillMaxSize(),
                                                indicatorPadding = PaddingValues(top = padding.calculateTopPadding()),
                                            ) { list() }
                                            else list()
                                        }
                                        if (wide && inspector != null) {
                                            Box(Modifier.fillMaxWidth(.29f).widthIn(max = 360.dp).fillMaxHeight()
                                                .padding(top = padding.calculateTopPadding(), end = 16.dp, bottom = clearance + 16.dp)) {
                                                inspector()
                                            }
                                        }
                                    }
                                    if (!wide) {
                                        val canvas = LocalGlassColors.current.groupedBackground
                                        Box(
                                            Modifier
                                                .align(Alignment.BottomCenter)
                                                .fillMaxWidth()
                                                .height(clearance + 44.dp)
                                                .background(
                                                    Brush.verticalGradient(
                                                        0.0f to Color.Transparent,
                                                        0.35f to canvas.copy(alpha = 0.85f),
                                                        0.72f to canvas,
                                                        1.0f to canvas,
                                                    )
                                                )
                                        )
                                    }
                                }
                            }
                            GlasmioPageTitle(page)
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
                        })
                }
            }
        }
    }
}

@Composable
private fun LargeTitle(title: String, subtitle: String?, collapse: State<Float>) {
    Column(Modifier.fillMaxWidth().graphicsLayer {
        val progress = collapse.value.coerceIn(0f, 1f)
        alpha = 1f - progress
        scaleX = 1f - .04f * progress
        scaleY = scaleX
        transformOrigin = TransformOrigin(0f, .5f)
    }.padding(horizontal = 4.dp)) {
        Text(title, style = IosTypography.largeTitle, fontWeight = FontWeight.Bold)
        if (!subtitle.isNullOrBlank()) Text(subtitle, style = IosTypography.footnote.copy(fontFeatureSettings = "tnum"),
            color = LocalGlassColors.current.secondaryContent)
    }
}
