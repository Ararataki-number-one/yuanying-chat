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
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.*

import androidx.core.net.toUri
import androidx.core.view.isVisible
import android.view.View
import android.view.MotionEvent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.core.widget.doAfterTextChanged

// Each host records only its own strip. The Chromium frame is a sibling, never a backdrop.
internal class BrowserChromeCompose(private val a: BrowserActivity) {
    var route by mutableStateOf("连接中")
        private set
    private var healthy by mutableStateOf(false)
    private var name by mutableStateOf("")
    private var domain by mutableStateOf("")
    private var secure by mutableStateOf(false)
    private var loading by mutableStateOf(false)
    private var back by mutableStateOf(false)
    private var forward by mutableStateOf(false)
    private var count by mutableIntStateOf(1)
    private var webDark by mutableStateOf(false)
    private var findFocus by mutableIntStateOf(0)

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
            GlasmioGroupedList {
                GlasmioListRow("网页指纹", subtitle = if (observing) "正在检测…" else if (score < 0) "尚未检测" else "$score / 100",
                    onClick = a::showFingerprintSettings)
                GlasmioListRow(if (verified) "已核验线路" else "节点与延迟", subtitle = telemetry, onClick = { a.networkUi.show() })
                GlasmioListRow("广告与追踪拦截", subtitle = blocked, onClick = a::showAdBlockSheet)
            }
            NetworkSubmit("检测当前网页", observing) { a.fp?.observe(); a.inspector.refresh() }
            GlasmioButton({ EnvironmentSwitcherUi.show(a) }) { Text("切换环境") }
        }
    }

    fun network(label: String, ok: Boolean) { route = label; healthy = ok }
    fun syncAppearance() { webDark = AppAppearance.webDark() }
    fun sync(canBack: Boolean, canForward: Boolean) {
        val tab = a.selected ?: return
        val url = tab.url.orEmpty()
        if (loading != tab.loading && tab.loading) compact = false
        domain = url.toUri().host?.removePrefix("www.") ?: a.address.text.toString()
        secure = url.startsWith("https://", true)
        loading = tab.loading
        back = canBack
        forward = canForward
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

    fun header(): View {
        name = a.environmentName.text.toString()
        a.environmentName.doAfterTextChanged { name = it.toString() }
        return strip {
            val scale by animateFloatAsState(if (compact) .88f else 1f, label = "environment pill")
            GlassSurface(Modifier.fillMaxWidth().heightIn(max = 38.dp).graphicsLayer {
                scaleX = scale
                scaleY = scale
            }, shape = CircleShape) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).combinedClickable(onClick = { EnvironmentSwitcherUi.show(a) },
                        onLongClick = { a.environmentTouch.performClick() }).padding(vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        BrowserEmblem(Profiles.slot(a))
                        Text(name, Modifier.padding(start = 6.dp), style = IosTypography.subheadline,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Row(Modifier.weight(1f).clickable { a.networkUi.show() }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) {
                        Box(Modifier.size(7.dp).background(if (healthy) Color(0xFF30B66C) else Color(0xFFFF9500), CircleShape))
                        Text(route, Modifier.padding(start = 5.dp), style = IosTypography.footnote.copy(fontFeatureSettings = "tnum"),
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (tablet) GlasmioIconButton({ a.inspector.setOpen(!expanded) }, Modifier.size(34.dp)) {
                        SfIcon("slider.horizontal.3", if (expanded) "收起检查器" else "展开检查器")
                    }
                }
            }
        }
    }

    fun footer() = strip {
        val colors = LocalGlassColors.current
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            GlasmioIconButton({ a.history(-1) }, Modifier.size(40.dp), enabled = back) { SfIcon("chevron.left", "后退") }
            GlasmioIconButton({ a.history(1) }, Modifier.size(40.dp), enabled = forward) { SfIcon("chevron.right", "前进") }
            GlassSurface(Modifier.weight(1f).padding(horizontal = 4.dp).height(46.dp), shape = CircleShape) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).fillMaxHeight().pointerInput(Unit) {
                        var drag = 0f
                        detectVerticalDragGestures(onDragStart = { drag = 0f },
                            onDragEnd = { if (drag < -34.dp.toPx()) a.showTabs() }) { _, dy -> drag += dy }
                    }.combinedClickable(onClick = a::openAddressDialog, onLongClick = { a.address.performLongClick() })
                        .padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        SfIcon(if (secure) "lock.fill" else "globe", if (secure) "HTTPS" else "HTTP", Modifier.size(15.dp))
                        Text(domain.ifBlank { "网址或搜索" }, Modifier.padding(start = 5.dp),
                            style = IosTypography.footnote, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    GlasmioIconButton(a::reloadOrStop, Modifier.size(36.dp)) {
                        SfIcon(if (loading) "xmark" else "arrow.clockwise", if (loading) "停止" else "刷新", Modifier.size(17.dp))
                    }
                }
            }
            Box {
                GlasmioIconButton(a::showTabs, Modifier.size(42.dp)) { SfIcon("square.on.square", "标签页 $count") }
                Text("$count", Modifier.align(Alignment.TopEnd).background(colors.accent, CircleShape)
                    .padding(horizontal = 4.dp), style = TextStyle(fontSize = 11.sp, fontFeatureSettings = "tnum"), color = Color.White)
            }
            GlasmioIconButton(a::toolsSheet, Modifier.size(42.dp)) { SfIcon("ellipsis", "浏览器工具") }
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
internal fun BrowserEmblem(slot: Int) {
    WorkspaceVectorGlyph(EnvironmentPresentation.glyph(slot), Color(EnvironmentWorkspaceStyle.emblemColor(slot)), Modifier.size(28.dp))
}
