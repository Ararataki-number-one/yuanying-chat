package local.pocketchat

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.glass.*
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberCanvasBackdrop
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.*

import androidx.core.net.toUri
import androidx.core.view.isVisible
import android.view.View
import android.view.MotionEvent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sign
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.core.widget.doAfterTextChanged

// Each host records only its own strip. The Chromium frame is a sibling, never a backdrop.
internal class BrowserChromeCompose(private val a: BrowserActivity) {
    private var nodeLabel by mutableStateOf("网络待连接")
    private var statusText by mutableStateOf("检测中…")
    private var statusColorArgb by mutableIntStateOf(0xFFFF9500.toInt())
    private var healthy by mutableStateOf(false)
    private var name by mutableStateOf("")
    private var domain by mutableStateOf("")
    private var secure by mutableStateOf(false)
    private var loading by mutableStateOf(false)
    private var count by mutableIntStateOf(1)
    private var webDark by mutableStateOf(false)
    private var findFocus by mutableIntStateOf(0)
    private var menuOpen by mutableStateOf(false)
    private var lastSyncedUrl = ""
    private var lastParsedHost: String? = null
    private var lastParsedSecure = false

    fun openMenu() { menuOpen = true }
    fun dismissMenu() { menuOpen = false }

    private var compact by mutableStateOf(false)
    private var tablet by mutableStateOf(false)
    private var expanded by mutableStateOf(false)
    private var telemetry by mutableStateOf("")
    private var score by mutableIntStateOf(-1)
    private var observing by mutableStateOf(false)
    private var blocked by mutableStateOf("")
    private var verified by mutableStateOf(false)
    private var tracking = false
    private var startY = 0f
    private var startX = 0f
    private val bounds = android.graphics.Rect()

    // Observe direction without intercepting a single Chromium touch or resizing its surface.
    fun observe(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = event.rawX
                startY = event.rawY
                tracking = !a.fullscreenMode && a.content?.getGlobalVisibleRect(bounds) == true &&
                    bounds.contains(startX.toInt(), startY.toInt())
            }
            MotionEvent.ACTION_MOVE -> if (tracking) {
                val delta = event.rawY - startY
                if (kotlin.math.abs(delta) > a.dp(32) && kotlin.math.abs(delta) > kotlin.math.abs(event.rawX - startX)) {
                    compact = delta < 0
                    startY = event.rawY
                }
            }
            else -> tracking = false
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
            Text(name, style = IosTypography.headline)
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
        this.nodeLabel = nodeLabel
        this.statusText = statusText
        this.statusColorArgb = statusColorArgb
        this.healthy = healthy
    }
    fun syncAppearance() { webDark = AppAppearance.webDark() }
    fun sync() {
        val tab = a.selected ?: return
        val url = tab.url.orEmpty()
        if (loading != tab.loading && tab.loading) compact = false
        if (url != lastSyncedUrl) {
            lastSyncedUrl = url
            lastParsedHost = if (url.isEmpty()) null else url.toUri().host?.removePrefix("www.")
            lastParsedSecure = url.startsWith("https://", true)
        }
        domain = lastParsedHost ?: a.address.text.toString()
        secure = lastParsedSecure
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
        Column(modifier, horizontalAlignment = alignment, verticalArrangement = Arrangement.spacedBy(1.dp, Alignment.CenterVertically)) {
            Text(nodeLabel, style = TextStyle(fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = "tnum"), color = colors.content, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                Box(Modifier.size(6.dp).background(Color(statusColorArgb), CircleShape)
                    .semantics { contentDescription = if (healthy) "线路正常" else "线路待确认" })
                Text(statusText, style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium,
                    fontFeatureSettings = "tnum"), color = colors.secondaryContent, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }

    fun header(): View {
        name = a.environmentName.text.toString()
        a.environmentName.doAfterTextChanged { name = it.toString() }
        return strip {
            val scale by animateFloatAsState(if (compact) .88f else 1f, label = "browser header")
            Row(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 4.dp).graphicsLayer {
                scaleX = scale
                scaleY = scale
            }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GlassSurface(Modifier.widthIn(min = 88.dp, max = 168.dp).fillMaxHeight(), shape = CircleShape) {
                    Row(Modifier.fillMaxHeight().clip(CircleShape)
                        .combinedClickable(onClick = a::openEnvironmentsHome, onLongClick = { EnvironmentSwitcherUi.show(a) },
                            onClickLabel = "回到环境页", onLongClickLabel = "切换环境")
                        .padding(start = 7.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        BrowserEmblem(Profiles.slot(a), 24, circular = true)
                        Text(name, Modifier.padding(start = 7.dp), fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Telemetry(Modifier.weight(1f).fillMaxHeight().clickable { a.networkUi.show() })
                if (tablet) GlasmioIconButton({ a.inspector.setOpen(!expanded) }, Modifier.size(34.dp)) {
                    SfIcon("slider.horizontal.3", if (expanded) "收起检查器" else "展开检查器")
                }
            }
        }
    }

    @Composable private fun Windows() {
        val ink = LocalGlassColors.current.content
        val bounce = remember { Animatable(1f) }
        var previous by remember { mutableIntStateOf(count) }
        LaunchedEffect(count) {
            if (previous != count) {
                previous = count
                bounce.snapTo(1.18f)
                bounce.animateTo(1f, spring(dampingRatio = .48f))
            }
        }
        GlassSurface(Modifier.size(42.dp).semantics { contentDescription = "网页窗口，$count 个标签页" },
            shape = CircleShape, onClick = a::showTabs) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Box(Modifier.size(18.dp).graphicsLayer { scaleX = bounce.value; scaleY = scaleX }
                    .border(1.6.dp, ink, RoundedCornerShape(5.dp)), contentAlignment = Alignment.Center) {
                    Text(if (count >= 9) "9+" else count.coerceAtLeast(1).toString(), color = ink,
                        style = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"))
                }
            }
        }
    }

    fun footer() = strip {
        // One recognizer for the entire bar prevents the native parent and the pill firing twice.
        var pull by remember { mutableStateOf(Offset.Zero) }
        val x by animateFloatAsState(pull.x, spring(stiffness = 1600f), label = "tab swipe")
        val y by animateFloatAsState(pull.y, spring(stiffness = 1600f), label = "tab wall")
        val colors = LocalGlassColors.current
        val density = LocalDensity.current
        val haptics = LocalHapticFeedback.current
        var barTop by remember { mutableFloatStateOf(0f) }
        var barRight by remember { mutableFloatStateOf(0f) }
        val menuViewport = if (barTop > 120f && barRight > 0f) {
            Rect(0f, 0f, barRight, (barTop - with(density) { 10.dp.toPx() }).coerceAtLeast(120f))
        } else null
        Row(Modifier.fillMaxWidth().onGloballyPositioned { coords ->
            val b = coords.boundsInWindow()
            if (abs(b.top - barTop) >= 1f) barTop = b.top
            if (abs(b.right - barRight) >= 1f) barRight = b.right
        }.padding(horizontal = 12.dp, vertical = 4.dp).pointerInput(Unit) {
            var distance = Offset.Zero
            var fired = false
            var address = false
            fun damp(value: Float, limit: Int, curve: Int) =
                sign(value) * limit.dp.toPx() * (1f - exp(-abs(value) / curve.dp.toPx()))
            detectDragGestures(onDragStart = {
                distance = Offset.Zero
                fired = false
                address = it.x in 96.dp.toPx()..(size.width - 96.dp.toPx())
            }, onDragCancel = { pull = Offset.Zero }, onDragEnd = { pull = Offset.Zero }) { change, delta ->
                if (fired) return@detectDragGestures
                distance += delta
                val dx = distance.x
                val dy = distance.y
                val horizontal = abs(dx) > abs(dy) * 1.2f
                val upward = address && -dy > abs(dx) * 1.2f
                pull = when {
                    horizontal -> Offset(damp(dx, 16, 52), 0f)
                    upward -> Offset(0f, damp(dy, 11, 42))
                    else -> Offset.Zero
                }
                if ((horizontal && abs(dx) >= 42.dp.toPx()) || (upward && -dy >= 34.dp.toPx())) {
                    change.consume()
                    fired = true
                    pull = Offset.Zero
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    if (upward) a.showTabs() else a.switchTabBy(if (dx < 0) 1 else -1, true)
                }
            }
        }, horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
            GlassSurface(Modifier.size(42.dp), shape = CircleShape) {
                Box(Modifier.fillMaxSize().clip(CircleShape).combinedClickable(
                    onClick = { a.go(BrowserPreferences.home(a)) },
                    onLongClick = { BrowserSheetsUi.showHomeQuickSheet(a) }, onLongClickLabel = "主页与快捷入口"),
                    contentAlignment = Alignment.Center) { SfIcon("house", "主页") }
            }
            Windows()
            GlassSurface(Modifier.weight(1f).height(42.dp).graphicsLayer { translationX = x; translationY = y },
                shape = CircleShape) {
                Row(Modifier.fillMaxSize().combinedClickable(onClick = a::openAddressDialog,
                    onLongClick = { BrowserSheetsUi.showAddressLongPress(a) }).padding(start = 12.dp, end = 5.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    SfIcon(if (secure) "lock.fill" else "globe", if (secure) "HTTPS" else "HTTP",
                        size = 13.dp, tint = colors.secondaryContent)
                    Text(domain.ifBlank { "网址或搜索" }, Modifier.weight(1f).padding(horizontal = 6.dp),
                        fontSize = 13.5.sp, color = colors.content, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Box(Modifier.size(32.dp).clip(CircleShape).clickable(onClick = a::reloadOrStop),
                        contentAlignment = Alignment.Center) {
                        SfIcon(if (loading) "xmark" else "arrow.clockwise", if (loading) "停止" else "刷新",
                            size = 14.dp, tint = colors.secondaryContent)
                    }
                }
            }
            GlasmioIconButton(a::toolsSheet, Modifier.size(42.dp)) { SfIcon("square.grid.2x2", "网页工具") }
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
                    GlasmioIconButton(open, Modifier.size(42.dp)) { SfIcon("ellipsis", "浏览器菜单") }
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

    fun showFind() {
        ReferenceUi.animateSlideVisibility(a.findBar, true, -8f)
        findFocus++
    }

    fun find(): View {
        var query by mutableStateOf("")
        var result by mutableStateOf("")
        a.findText.doAfterTextChanged { query = it.toString() }
        a.findCount.doAfterTextChanged { result = it.toString() }
        return strip {
            val focus = remember { androidx.compose.ui.focus.FocusRequester() }
            LaunchedEffect(findFocus) { if (findFocus > 0 && a.findBar.isVisible) focus.requestFocus() }
            Row(verticalAlignment = Alignment.CenterVertically) {
                GlasmioTextField(query, { a.findText.setText(it) }, placeholder = "在网页中查找",
                    modifier = Modifier.weight(1f).focusRequester(focus))
                NetworkNote(result)
                for (next in listOf(false, true)) GlasmioIconButton({
                    a.web()?.takeUnless { it.isClosed || query.isEmpty() }?.let {
                        a.findAutoFocused = true
                        it.find(query, next, false, true)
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
