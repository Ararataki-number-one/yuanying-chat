package local.pocketchat

import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import androidx.core.view.isVisible
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.glass.*
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberCanvasBackdrop
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.*
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sign

// Each host records only its own strip. The Chromium frame is a sibling, never a backdrop.
@Stable
internal class BrowserChromeCompose(private val a: BrowserActivity) {
    private var nodeLabel by mutableStateOf("网络待连接")
    private var statusText by mutableStateOf("检测中…")
    private var statusColorArgb by mutableIntStateOf(0xFFFF9500.toInt())
    private var healthy by mutableStateOf(false)
    var environmentName by mutableStateOf("")
    private var domain by mutableStateOf("")
    private var secure by mutableStateOf(false)
    private var loading by mutableStateOf(false)
    private var count by mutableIntStateOf(1)
    private var webDark by mutableStateOf(false)
    private var findFocus by mutableIntStateOf(0)
    private var menuOpen by mutableStateOf(false)
    private var lastSyncedUrl: String? = null

    fun openMenu() { menuOpen = true }
    fun dismissMenu() { menuOpen = false }

    private var hiddenTopBar = false
    private var tablet by mutableStateOf(false)
    private var expanded by mutableStateOf(false)
    private var telemetry by mutableStateOf("")
    private var score by mutableIntStateOf(-1)
    private var observing by mutableStateOf(false)
    private var blocked by mutableStateOf("")
    private var verified by mutableStateOf(false)
    private var tracking = false
    private var touchActive = false
    @Volatile private var scrollActive = false
    private var startY = 0f
    private var startX = 0f
    private var lastTopBarToggleMono = 0L
    @Volatile private var lastInteractionMono = 0L
    private var pendingTopBarHidden: Boolean? = null
    private var pendingTopBarApply: Runnable? = null
    private val bounds = android.graphics.Rect()

    fun markUserInteraction() {
        lastInteractionMono = SystemClock.elapsedRealtime()
    }

    fun onPageScrollStarted() {
        scrollActive = true
        lastInteractionMono = SystemClock.elapsedRealtime()
    }

    fun isRecentlyInteracting(windowMs: Long): Boolean {
        return touchActive || scrollActive || (SystemClock.elapsedRealtime() - lastInteractionMono) < windowMs
    }

    private fun cancelPendingTopBarApply() {
        pendingTopBarApply?.let { a.fingerprintMain.removeCallbacks(it) }
        pendingTopBarApply = null
        pendingTopBarHidden = null
    }

    fun setTopBarHidden(hidden: Boolean) {
        hiddenTopBar = hidden
        cancelPendingTopBarApply()
    }

    fun onPageScrollEnded(): Boolean {
        scrollActive = false
        lastInteractionMono = SystemClock.elapsedRealtime()
        if (touchActive || a.destroyed) return false
        val want = pendingTopBarHidden ?: return false
        cancelPendingTopBarApply()
        if (want == hiddenTopBar || a.fullscreenMode || !a.autoHideTopBarEnabled) return false
        val now = SystemClock.elapsedRealtime()
        if (now - lastTopBarToggleMono < 850L) return false
        lastTopBarToggleMono = now
        a.setTopBarAutoHidden(want)
        return true
    }

    // Observe webpage scroll direction without intercepting Chromium touch events, and defer
    // top-bar collapse/reveal until after finger release & fling settle so Chromium's SurfaceView never resizes mid-scroll.
    fun observe(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touchActive = true
                lastInteractionMono = SystemClock.elapsedRealtime()
                cancelPendingTopBarApply()
                startX = event.rawX
                startY = event.rawY
                tracking = !a.fullscreenMode && a.autoHideTopBarEnabled &&
                    a.content?.getGlobalVisibleRect(bounds) == true &&
                    bounds.contains(startX.toInt(), startY.toInt())
            }
            MotionEvent.ACTION_MOVE -> if (tracking) {
                val dy = event.rawY - startY
                val dx = event.rawX - startX
                val absY = abs(dy)
                val absX = abs(dx)
                val threshold = if (dy < 0f) a.dp(92) else a.dp(84)
                if (absY > threshold && absY > absX * 1.45f) {
                    val wantHidden = dy < 0f
                    pendingTopBarHidden = if (wantHidden != hiddenTopBar) wantHidden else null
                    startY = event.rawY
                    startX = event.rawX
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                touchActive = false
                lastInteractionMono = SystemClock.elapsedRealtime()
                tracking = false
                val want = pendingTopBarHidden
                if (want != null && want != hiddenTopBar && !a.fullscreenMode && a.autoHideTopBarEnabled) {
                    val delayMs = if (scrollActive) 900L else 260L
                    val task = Runnable {
                        pendingTopBarApply = null
                        if (!touchActive && !a.destroyed) onPageScrollEnded()
                    }
                    pendingTopBarApply = task
                    a.fingerprintMain.postDelayed(task, delayMs)
                } else {
                    cancelPendingTopBarApply()
                }
            }
        }
    }

    fun inspectorAvailable(available: Boolean, open: Boolean) { tablet = available; expanded = open }
    fun inspectorReading(summary: String, ok: Boolean, result: Int, pending: Boolean, count: String) {
        telemetry = summary
        verified = ok
        score = result
        observing = pending
        blocked = count
    }

    fun inspector() = strip {
        NetworkSheetBody {
            Text(environmentName, style = IosTypography.headline)
            PocketSheetGroupedList {
                GlasmioListRow("网页指纹", subtitle = if (observing) "正在检测…" else if (score < 0) "尚未检测" else "$score / 100",
                    onClick = a::showFingerprintSettings)
                GlasmioListRow(if (verified) "已核验线路" else "节点与延迟", subtitle = telemetry, onClick = { a.networkUi.show() })
                GlasmioListRow("广告与追踪拦截", subtitle = blocked, onClick = a::showAdBlockSheet)
            }
            NetworkSubmit("检测当前网页", observing) { a.fp?.observe(); a.inspector.refresh() }
            GlasmioButton({ EnvironmentSwitcherUi.show(a) }) { Text("切换环境") }
        }
    }

    fun network(nodeLabel: String, statusText: String, statusColorArgb: Int, healthy: Boolean) {
        if (this.nodeLabel != nodeLabel) this.nodeLabel = nodeLabel
        if (this.statusText != statusText) this.statusText = statusText
        if (this.statusColorArgb != statusColorArgb) this.statusColorArgb = statusColorArgb
        if (this.healthy != healthy) this.healthy = healthy
    }

    fun syncAppearance() { webDark = AppAppearance.webDark() }

    fun sync() {
        val tab = a.selected ?: return
        val url = tab.url.orEmpty()
        if (loading != tab.loading && tab.loading) a.setTopBarAutoHidden(false)
        if (url != lastSyncedUrl) {
            lastSyncedUrl = url
            domain = url.toUri().host?.removePrefix("www.")
                ?: url.removePrefix("https://").ifEmpty { "网址或搜索" }
            secure = url.startsWith("https://", true)
        }
        loading = tab.loading
        count = a.tabs.size
        webDark = AppAppearance.webDark()
    }

    private fun strip(content: @Composable () -> Unit) = ComposeView(a).apply {
        id = View.generateViewId()
        setContent {
            PocketGlassPalette {
                val colors = LocalGlassColors.current
                val sample = if (webDark == AppAppearance.dark()) colors.groupedBackground
                    else if (webDark) Color(0xFF1C1C1E) else Color.White
                GlasmioBackdropHost(sampledColor = sample, modifier = Modifier.fillMaxWidth()) { content() }
            }
        }
    }

    @Composable
    fun Telemetry(modifier: Modifier = Modifier, alignment: Alignment.Horizontal = Alignment.End) {
        val colors = LocalGlassColors.current
        Column(
            modifier,
            horizontalAlignment = alignment,
            verticalArrangement = Arrangement.spacedBy(1.dp, Alignment.CenterVertically),
        ) {
            Text(
                nodeLabel,
                style = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
                color = colors.content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Box(
                    Modifier.size(6.dp).background(Color(statusColorArgb), CircleShape)
                        .semantics { contentDescription = if (healthy) "线路正常" else "线路待确认" }
                )
                Text(
                    statusText,
                    style = TextStyle(fontSize = 10.5.sp, fontWeight = FontWeight.Medium, fontFeatureSettings = "tnum"),
                    color = colors.secondaryContent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }

    fun header(): View {
        return strip {
            val colors = LocalGlassColors.current
            val barBg = if (colors.isDark) Color(0xFF141416) else colors.elevatedBackground
            val envBg = if (colors.isDark) Color(0xFF222226) else colors.groupedBackground
            val envBorder = if (colors.isDark) Color.White.copy(alpha = 0.08f) else colors.subtleStroke.copy(alpha = 0.6f)
            Row(
                Modifier
                    .fillMaxSize()
                    .background(barBg)
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    Modifier
                        .widthIn(min = 82.dp, max = 164.dp)
                        .height(32.dp)
                        .clip(CircleShape)
                        .background(envBg)
                        .border(0.5.dp, envBorder, CircleShape)
                        .combinedClickable(
                            onClick = a::openEnvironmentsHome,
                            onLongClick = { EnvironmentSwitcherUi.show(a) },
                            onClickLabel = "回到环境页",
                            onLongClickLabel = "切换环境",
                        )
                        .padding(start = 6.dp, end = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BrowserEmblem(Profiles.slot(a), 20, circular = true)
                    Text(
                        environmentName,
                        Modifier.padding(start = 6.dp),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.content,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Telemetry(Modifier.weight(1f).fillMaxHeight().clickable { a.networkUi.show() })
                if (tablet) {
                    Box(
                        Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .clickable { a.inspector.setOpen(!expanded) },
                        contentAlignment = Alignment.Center,
                    ) {
                        SfIcon("slider.horizontal.3", if (expanded) "收起检查器" else "展开检查器",
                            size = 17.dp, tint = colors.content)
                    }
                }
            }
        }
    }

    @Composable
    private fun QuarkBarIcon(
        icon: String,
        label: String,
        onClick: () -> Unit,
        onLongClick: (() -> Unit)? = null,
        longClickLabel: String? = null,
    ) {
        val colors = LocalGlassColors.current
        val mod = Modifier
            .size(width = 40.dp, height = 42.dp)
            .clip(CircleShape)
            .then(
                if (onLongClick != null) {
                    Modifier.combinedClickable(
                        role = Role.Button,
                        onClick = onClick,
                        onLongClick = onLongClick,
                        onClickLabel = label,
                        onLongClickLabel = longClickLabel,
                    )
                } else {
                    Modifier.clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
                }
            )
        Box(mod, contentAlignment = Alignment.Center) {
            SfIcon(icon, label, size = 19.dp, tint = colors.content.copy(alpha = 0.88f))
        }
    }

    @Composable
    private fun QuarkWindowsButton() {
        val ink = LocalGlassColors.current.content.copy(alpha = 0.88f)
        val bounce = remember { Animatable(1f) }
        var previous by remember { mutableIntStateOf(count) }
        LaunchedEffect(count) {
            if (previous != count) {
                previous = count
                bounce.snapTo(1.18f)
                bounce.animateTo(1f, spring(dampingRatio = .48f))
            }
        }
        Box(
            Modifier
                .size(width = 40.dp, height = 42.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = a::showTabs)
                .semantics { contentDescription = "网页窗口，$count 个标签页" },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .size(18.dp)
                    .graphicsLayer { scaleX = bounce.value; scaleY = scaleX }
                    .border(1.6.dp, ink, RoundedCornerShape(5.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (count >= 9) "9+" else count.coerceAtLeast(1).toString(),
                    color = ink,
                    style = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
                )
            }
        }
    }

    @Composable
    private fun RowScope.AddressPill(pull: State<Offset>, pillBg: Color, pillBorder: Color) {
        val colors = LocalGlassColors.current
        val x = animateFloatAsState(pull.value.x, spring(stiffness = 1600f), label = "tab swipe")
        val y = animateFloatAsState(pull.value.y, spring(stiffness = 1600f), label = "tab wall")
        Row(
            Modifier
                .weight(1f)
                .padding(horizontal = 4.dp)
                .height(34.dp)
                .graphicsLayer { translationX = x.value; translationY = y.value }
                .clip(CircleShape)
                .background(pillBg)
                .border(0.5.dp, pillBorder, CircleShape)
                .combinedClickable(
                    onClick = a::openAddressDialog,
                    onLongClick = { BrowserSheetsUi.showAddressLongPress(a) },
                    onClickLabel = "地址栏",
                    onLongClickLabel = "地址快捷操作",
                )
                .padding(start = 11.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SfIcon(
                if (secure) "lock.fill" else "globe",
                if (secure) "HTTPS" else "HTTP",
                size = 12.dp,
                tint = colors.secondaryContent,
            )
            Text(
                domain.ifBlank { "网址或搜索" },
                Modifier.weight(1f).padding(horizontal = 6.dp),
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = colors.content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Box(
                Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .clickable(onClick = a::reloadOrStop),
                contentAlignment = Alignment.Center,
            ) {
                SfIcon(
                    if (loading) "xmark" else "arrow.clockwise",
                    if (loading) "停止" else "刷新",
                    size = 13.5.dp,
                    tint = colors.secondaryContent,
                )
            }
        }
    }

    fun footer() = strip {
        // Unified drag recognizer across the slim Quark-style bar for tab swipe & upward tab wall.
        val pull = remember { mutableStateOf(Offset.Zero) }
        val colors = LocalGlassColors.current
        val warm = AppAppearance.warm()
        val density = LocalDensity.current
        val haptics = LocalHapticFeedback.current
        val barBg = if (colors.isDark) Color(0xFF141416) else colors.elevatedBackground
        val hairline = when {
            colors.isDark -> Color.White.copy(alpha = 0.08f)
            warm -> colors.separator.copy(alpha = 0.35f)
            else -> colors.separator.copy(alpha = 0.50f)
        }
        val pillBg = when {
            colors.isDark -> Color(0xFF232327)
            warm -> Color(0xFFEDE6DA)
            else -> Color(0xFFF1F2F6)
        }
        val pillBorder = if (colors.isDark) Color.White.copy(alpha = 0.08f) else colors.subtleStroke.copy(alpha = 0.55f)
        var barTop by remember { mutableFloatStateOf(0f) }
        var barRight by remember { mutableFloatStateOf(0f) }
        val menuViewport = if (barTop > 120f && barRight > 0f) {
            Rect(0f, 0f, barRight, (barTop - with(density) { 10.dp.toPx() }).coerceAtLeast(120f))
        } else null
        Column(
            Modifier
                .fillMaxWidth()
                .height(46.dp)
                .background(barBg)
                .onGloballyPositioned { coords ->
                    val b = coords.boundsInWindow()
                    if (abs(b.top - barTop) >= 1f) barTop = b.top
                    if (abs(b.right - barRight) >= 1f) barRight = b.right
                },
        ) {
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(hairline))
            Row(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 6.dp)
                    .pointerInput(Unit) {
                        var distance = Offset.Zero
                        var fired = false
                        var address = false
                        fun damp(value: Float, limit: Int, curve: Int) =
                            sign(value) * limit.dp.toPx() * (1f - exp(-abs(value) / curve.dp.toPx()))
                        detectDragGestures(onDragStart = {
                            distance = Offset.Zero
                            fired = false
                            address = it.x in 86.dp.toPx()..(size.width - 86.dp.toPx())
                        }, onDragCancel = { pull.value = Offset.Zero }, onDragEnd = { pull.value = Offset.Zero }) { change, delta ->
                            if (fired) return@detectDragGestures
                            distance += delta
                            val dx = distance.x
                            val dy = distance.y
                            val horizontal = abs(dx) > abs(dy) * 1.2f
                            val upward = address && -dy > abs(dx) * 1.2f
                            pull.value = when {
                                horizontal -> Offset(damp(dx, 16, 52), 0f)
                                upward -> Offset(0f, damp(dy, 11, 42))
                                else -> Offset.Zero
                            }
                            if ((horizontal && abs(dx) >= 42.dp.toPx()) || (upward && -dy >= 34.dp.toPx())) {
                                change.consume()
                                fired = true
                                pull.value = Offset.Zero
                                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                if (upward) a.showTabs() else a.switchTabBy(if (dx < 0) 1 else -1, true)
                            }
                        }
                    },
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                QuarkBarIcon(
                    icon = "house",
                    label = "主页",
                    onClick = { a.go(a.homeUrl) },
                    onLongClick = { BrowserSheetsUi.showHomeQuickSheet(a) },
                    longClickLabel = "主页与快捷入口",
                )
                QuarkWindowsButton()
                AddressPill(pull, pillBg, pillBorder)
                QuarkBarIcon(
                    icon = "square.grid.2x2",
                    label = "网页工具",
                    onClick = a::toolsSheet,
                )
                GlasmioMenu(
                    expanded = menuOpen,
                    onExpandedChange = { menuOpen = it },
                    itemCount = 9,
                    backdrop = rememberCanvasBackdrop(colors.groupedBackground),
                    keepAnchorVisible = true,
                    morphFromAnchor = false,
                    menuWidth = 216.dp,
                    expandFromAnchor = Alignment.End,
                    viewportBounds = menuViewport,
                    separatorCount = 2,
                    anchor = { open ->
                        QuarkBarIcon(icon = "ellipsis", label = "浏览器菜单", onClick = open)
                    },
                ) { backdrop, close ->
                    val slot = Profiles.slot(a)
                    GlasmioMenuItem("切换环境", { close(); EnvironmentSwitcherUi.show(a) },
                        systemName = "arrow.left.arrow.right", backdrop = backdrop)
                    GlasmioMenuItem("环境概览", {
                        close()
                        EnvironmentSwitcherUi.open(a, ProfileCatalog.get(a).item(slot), "overview", true)
                    }, systemName = "square.text.square", backdrop = backdrop)
                    GlasmioMenuItem(if (PocketRustCore.isNativeActive()) "导出 PCENV.v2" else "导出 PCENV.v1",
                        { close(); a.showBundleExport() },
                        systemName = "arrow.up.document", backdrop = backdrop)
                    GlasmioMenuItem("桌面快捷方式", { close(); a.pinCurrentEnvironmentShortcut() },
                        systemName = "plus.app", backdrop = backdrop)
                    GlasmioMenuItem("环境管理", { close(); a.showEnvironments() },
                        systemName = "square.3.layers.3d", backdrop = backdrop)
                    GlasmioMenuSeparator()
                    GlasmioMenuItem("应用设置", { close(); a.openWorkspace("settings") },
                        systemName = "gearshape", backdrop = backdrop)
                    GlasmioMenuItem("内核信息", { close(); a.engineInfo() },
                        systemName = "cpu", backdrop = backdrop)
                    GlasmioMenuItem("设为默认浏览器", { close(); a.defaultBrowser() },
                        systemName = "safari", backdrop = backdrop)
                    GlasmioMenuSeparator()
                    GlasmioMenuItem("关闭浏览器", { close(); a.confirmCloseBrowser() },
                        destructive = true, systemName = "xmark.circle", backdrop = backdrop)
                }
            }
        }
    }

    fun showFind() {
        a.setTopBarAutoHidden(false)
        ReferenceUi.animateSlideVisibility(a.findBar, true, -8f)
        findFocus++
    }

    var findQuery by mutableStateOf("")
        private set
    var findResult by mutableStateOf("")

    fun clearFind() {
        findQuery = ""
        findResult = ""
    }

    private fun changeFindQuery(text: String) {
        findQuery = text
        a.findAutoFocused = false
        if (text.isEmpty()) findResult = ""
        val browser = a.web()?.takeUnless { it.isClosed } ?: return
        if (text.isEmpty()) browser.stopFinding(true)
        else browser.find(text, true, false, false)
    }

    fun find(): View {
        return strip {
            val focus = remember { androidx.compose.ui.focus.FocusRequester() }
            LaunchedEffect(findFocus) { if (findFocus > 0 && a.findBar.isVisible) focus.requestFocus() }
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlasmioTextField(findQuery, ::changeFindQuery, placeholder = "在网页中查找",
                    modifier = Modifier.weight(1f).focusRequester(focus))
                NetworkNote(findResult)
                for (next in listOf(false, true)) GlasmioIconButton({
                    a.web()?.takeUnless { it.isClosed || findQuery.isEmpty() }?.let {
                        a.findAutoFocused = true
                        it.find(findQuery, next, false, true)
                    }
                }, Modifier.size(38.dp)) { SfIcon(if (next) "chevron.right" else "chevron.left", if (next) "下一项" else "上一项") }
                GlasmioIconButton(a::closeFind, Modifier.size(38.dp)) { SfIcon("xmark", "关闭查找") }
            }
        }
    }
}

@Composable
internal fun BrowserEmblem(slot: Int, size: Int = 28, circular: Boolean = false) {
    PocketThemeState.revision
    WorkspaceVectorGlyph(EnvironmentPresentation.glyph(slot), Color(EnvironmentWorkspaceStyle.emblemColor(slot)),
        Modifier.size(size.dp), circular = circular)
}
