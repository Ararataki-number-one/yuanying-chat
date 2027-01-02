package local.pocketchat

import android.view.View
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import com.kyant.capsule.ContinuousRoundedRectangle
import io.github.neoruaa.glasmio.core.LocalGlassColors
import io.github.neoruaa.glasmio.glass.GlasmioBackdropHost
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberCanvasBackdrop
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonRole
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonSpec
import io.github.neoruaa.glasmio.ui.GlasmioAlertDialog
import io.github.neoruaa.glasmio.ui.GlasmioMenu
import io.github.neoruaa.glasmio.ui.GlasmioMenuItem
import io.github.neoruaa.glasmio.ui.GlasmioMenuSeparator
import kotlin.math.abs

/**
 * Flagship Glasmio iOS Liquid Glass browser chrome for the isolated PC-synced Chromium window
 * ({@link SyncedBrowserActivity}), matching {@link BrowserChromeCompose} across Light, Obsidian
 * Dark, Warm Sand, and Reduce Transparency appearances.
 */
@Stable
internal class SyncedBrowserChromeCompose(
    private val host: SyncedBrowserActivity,
    private val onOpenInbox: Runnable,
    private val onDismissInbox: Runnable,
) {
    private var pageTitle by mutableStateOf("电脑互通浏览器")
    private var routeLabel by mutableStateOf("正在连接线路…")
    private var routeTone by mutableIntStateOf(0) // 0=connecting, 1=ready, 2=error
    private var bannerText by mutableStateOf("")
    private var inboxText by mutableStateOf("")
    private var currentUrl by mutableStateOf("")
    private var loadProgress by mutableIntStateOf(0)
    private var openTabCount by mutableIntStateOf(1)
    private var editingUrl by mutableStateOf(false)
    private var editField by mutableStateOf(TextFieldValue(""))
    private var focusTicket by mutableIntStateOf(0)
    private var menuOpen by mutableStateOf(false)
    private var webDark by mutableStateOf(AppAppearance.webDark())

    fun setTitle(value: String?) {
        val clean = value.orEmpty().trim().ifEmpty { "电脑互通浏览器" }
        if (pageTitle != clean) pageTitle = clean
    }

    fun setRoute(value: String?) {
        val clean = value.orEmpty().trim()
        routeLabel = clean
        routeTone = when {
            clean.contains("关闭") || clean.contains("不可用") || clean.contains("失败") -> 2
            clean.contains("正在") -> 0
            clean.isNotEmpty() -> 1
            else -> 0
        }
    }

    fun setUrl(value: String?, force: Boolean) {
        val clean = value.orEmpty()
        currentUrl = clean
        if (force) {
            editingUrl = false
            editField = TextFieldValue(clean, TextRange(clean.length))
        }
    }

    fun focusAddress() {
        editField = TextFieldValue(currentUrl, TextRange(0, currentUrl.length))
        editingUrl = true
        focusTicket++
    }

    fun setProgress(value: Int) {
        loadProgress = value.coerceIn(0, 100)
    }

    fun setTabCount(count: Int) {
        openTabCount = count.coerceAtLeast(1)
    }

    fun setBanner(msg: String?) {
        bannerText = msg.orEmpty().trim()
    }

    fun setInboxLabel(label: String?) {
        inboxText = label.orEmpty().trim()
    }

    fun syncAppearance() {
        webDark = AppAppearance.webDark()
        PocketThemeState.changed()
    }

    private fun strip(content: @Composable () -> Unit): View = ComposeView(host).apply {
        id = View.generateViewId()
        setContent {
            PocketGlassPalette {
                val colors = LocalGlassColors.current
                val sample = if (webDark == AppAppearance.dark()) colors.groupedBackground
                else if (webDark) Color(0xFF1C1C1E) else Color.White
                GlasmioBackdropHost(sampledColor = sample, modifier = Modifier.fillMaxWidth()) {
                    content()
                }
            }
        }
    }

    fun headerView(): View = strip {
        PocketThemeState.revision
        val colors = LocalGlassColors.current
        val warm = AppAppearance.warm()
        val haptics = LocalHapticFeedback.current
        val barBg = if (colors.isDark) Color(0xFF141416) else colors.elevatedBackground
        val pillBg = if (colors.isDark) Color(0xFF222226) else colors.groupedBackground
        val pillBorder = if (colors.isDark) Color.White.copy(alpha = 0.08f) else colors.subtleStroke.copy(alpha = 0.60f)
        val hairline = when {
            colors.isDark -> Color.White.copy(alpha = 0.08f)
            warm -> colors.separator.copy(alpha = 0.35f)
            else -> colors.separator.copy(alpha = 0.50f)
        }
        val (ctaBg, ctaInk) = pocketPrimaryCtaColors()
        val statusDotColor = when (routeTone) {
            1 -> if (colors.isDark) Color(0xFF30D158) else if (warm) Color(0xFF2F6F3E) else Color(0xFF1F8B4C)
            2 -> colors.destructive
            else -> if (colors.isDark) Color(0xFFFF9F0A) else Color(0xFFD97706)
        }

        Column(Modifier.fillMaxWidth().background(barBg)) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // Back + Environment Identity Pill (matches BrowserChromeCompose header)
                Row(
                    Modifier
                        .widthIn(min = 76.dp, max = 148.dp)
                        .height(34.dp)
                        .clip(CircleShape)
                        .background(pillBg)
                        .border(0.5.dp, pillBorder, CircleShape)
                        .clickable(role = Role.Button, onClickLabel = "返回首页") {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            host.persistAndFinish()
                        }
                        .padding(start = 8.dp, end = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    SfIcon("chevron.left", "返回", size = 13.dp, tint = colors.content)
                    Text(
                        pageTitle,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.content,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                // Route Telemetry Column
                Column(
                    Modifier.weight(1f),
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(1.dp, Alignment.CenterVertically),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(Modifier.size(6.dp).background(statusDotColor, CircleShape))
                        Text(
                            routeLabel.ifBlank { "电脑互通线路" },
                            style = TextStyle(
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                fontFeatureSettings = "tnum",
                            ),
                            color = colors.secondaryContent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                // 2FA Vault Pill Button
                Row(
                    Modifier
                        .height(32.dp)
                        .clip(CircleShape)
                        .background(pillBg)
                        .border(0.5.dp, pillBorder, CircleShape)
                        .clickable(role = Role.Button, onClickLabel = "2FA 与账号") {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            host.openSyncedVault()
                        }
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    SfIcon("lock.shield", null, size = 13.dp, tint = colors.accent)
                    Text(
                        "2FA",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.content,
                    )
                }

                // Primary Push-Back CTA Pill
                Box(
                    Modifier
                        .height(32.dp)
                        .clip(CircleShape)
                        .background(ctaBg)
                        .clickable(role = Role.Button, onClickLabel = "回传至电脑") {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            host.pushBackToPc()
                        }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "回传",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = ctaInk,
                    )
                }
            }

            // Thin Progress Bar or Hairline Divider
            if (loadProgress in 1..99) {
                Box(Modifier.fillMaxWidth().height(2.dp).background(hairline)) {
                    Box(
                        Modifier
                            .fillMaxWidth(loadProgress / 100f)
                            .fillMaxHeight()
                            .background(colors.accent),
                    )
                }
            } else {
                Box(Modifier.fillMaxWidth().height(0.5.dp).background(hairline))
            }

            // Calm Status Banner
            if (bannerText.isNotEmpty()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(colors.groupedBackground)
                        .padding(horizontal = 14.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        bannerText,
                        Modifier.weight(1f),
                        style = PocketType.rowSubtitle,
                        color = colors.secondaryContent,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(Modifier.fillMaxWidth().height(0.5.dp).background(hairline))
            }

            // Floating Glasmio Scoped Inbox Capsule (NEVER writes Android global clipboard!)
            if (inboxText.isNotEmpty()) {
                val capShape = remember { ContinuousRoundedRectangle(16.dp) }
                val capBg = if (colors.isDark) Color(0xFF1E222C) else if (warm) Color(0xFFF6EFE3) else Color(0xFFEEF5FF)
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(colors.groupedBackground)
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .clip(capShape)
                        .background(capBg)
                        .border(0.5.dp, pillBorder, capShape)
                        .padding(start = 12.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SfIcon("desktopcomputer", null, size = 15.dp, tint = colors.accent)
                    Text(
                        inboxText,
                        Modifier.weight(1f),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.content,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Box(
                        Modifier
                            .height(28.dp)
                            .clip(CircleShape)
                            .background(ctaBg)
                            .clickable(role = Role.Button) {
                                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                onOpenInbox.run()
                            }
                            .padding(horizontal = 11.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("打开", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = ctaInk)
                    }
                    Box(
                        Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .clickable(role = Role.Button, onClickLabel = "关闭来自电脑的消息") {
                                onDismissInbox.run()
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        SfIcon("xmark", "关闭", size = 13.dp, tint = colors.secondaryContent)
                    }
                }
            }
        }
    }

    fun footerView(): View = strip {
        PocketThemeState.revision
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
        val focusRequester = remember { FocusRequester() }
        LaunchedEffect(editingUrl, focusTicket) {
            if (editingUrl) focusRequester.requestFocus()
        }

        Column(
            Modifier
                .fillMaxWidth()
                .height(48.dp)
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
                    .padding(horizontal = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BarIcon("chevron.left", "后退") {
                    val b = host.tabs.browser
                    if (b != null && b.canGoBack()) {
                        host.resetPageBanner()
                        b.goBack()
                    }
                }
                BarIcon("chevron.right", "前进") {
                    val b = host.tabs.browser
                    if (b != null && b.canGoForward()) {
                        host.resetPageBanner()
                        b.goForward()
                    }
                }

                // Glasmio Floating Address Pill
                val secure = currentUrl.startsWith("https://", ignoreCase = true)
                val displayHost = remember(currentUrl) {
                    currentUrl.toUri().host?.removePrefix("www.")
                        ?: currentUrl.removePrefix("https://").ifBlank { "输入网址或搜索…" }
                }
                Row(
                    Modifier
                        .weight(1f)
                        .padding(horizontal = 4.dp)
                        .height(34.dp)
                        .clip(CircleShape)
                        .background(pillBg)
                        .border(0.5.dp, pillBorder, CircleShape)
                        .clickable(enabled = !editingUrl) {
                            editField = TextFieldValue(currentUrl, TextRange(0, currentUrl.length))
                            editingUrl = true
                            focusTicket++
                        }
                        .padding(start = 11.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SfIcon(
                        if (secure) "lock.fill" else "globe",
                        if (secure) "HTTPS" else "HTTP",
                        size = 12.dp,
                        tint = colors.secondaryContent,
                    )
                    if (editingUrl) {
                        BasicTextField(
                            value = editField,
                            onValueChange = { editField = it },
                            singleLine = true,
                            textStyle = TextStyle(
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Normal,
                                color = colors.content,
                            ),
                            cursorBrush = SolidColor(colors.accent),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Uri,
                                imeAction = ImeAction.Go,
                            ),
                            keyboardActions = KeyboardActions(
                                onGo = {
                                    editingUrl = false
                                    host.tabs.navigateUserInput(editField.text)
                                },
                                onDone = {
                                    editingUrl = false
                                    host.tabs.navigateUserInput(editField.text)
                                },
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 6.dp)
                                .focusRequester(focusRequester),
                        )
                        Box(
                            Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .clickable { editingUrl = false },
                            contentAlignment = Alignment.Center,
                        ) {
                            SfIcon("xmark", "取消", size = 12.5.dp, tint = colors.secondaryContent)
                        }
                    } else {
                        Text(
                            displayHost,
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
                                .clickable {
                                    val b = host.tabs.browser
                                    if (b != null) {
                                        host.resetPageBanner()
                                        b.reload()
                                    }
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            SfIcon("arrow.clockwise", "刷新", size = 13.5.dp, tint = colors.secondaryContent)
                        }
                    }
                }

                // Quark-Style Tabs Counter Box
                TabsCounterButton {
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    DeviceLinkComposeSheets.showTabs(host)
                }

                // Glasmio Overflow Menu (New Tab, Open on PC, 2FA, Push Back)
                GlasmioMenu(
                    expanded = menuOpen,
                    onExpandedChange = { menuOpen = it },
                    itemCount = 4,
                    backdrop = rememberCanvasBackdrop(colors.groupedBackground),
                    keepAnchorVisible = true,
                    morphFromAnchor = false,
                    menuWidth = 204.dp,
                    expandFromAnchor = Alignment.End,
                    viewportBounds = menuViewport,
                    separatorCount = 1,
                    anchor = { open ->
                        BarIcon("ellipsis", "互通菜单", onClick = open)
                    },
                ) { backdrop, close ->
                    GlasmioMenuItem(
                        "新建标签页",
                        { close(); host.tabs.newTab() },
                        systemName = "plus",
                        backdrop = backdrop,
                    )
                    GlasmioMenuItem(
                        "在电脑打开当前页",
                        { close(); host.openOnPc() },
                        systemName = "desktopcomputer",
                        backdrop = backdrop,
                    )
                    GlasmioMenuSeparator()
                    GlasmioMenuItem(
                        "2FA 与账号凭据",
                        { close(); host.openSyncedVault() },
                        systemName = "lock.shield",
                        backdrop = backdrop,
                    )
                    GlasmioMenuItem(
                        "回传最新状态到电脑",
                        { close(); host.pushBackToPc() },
                        systemName = "square.and.arrow.up",
                        backdrop = backdrop,
                    )
                }
            }
        }
    }

    @Composable
    private fun BarIcon(icon: String, label: String, onClick: () -> Unit) {
        val colors = LocalGlassColors.current
        Box(
            Modifier
                .size(width = 38.dp, height = 42.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClickLabel = label, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            SfIcon(icon, label, size = 18.dp, tint = colors.content.copy(alpha = 0.88f))
        }
    }

    @Composable
    private fun TabsCounterButton(onClick: () -> Unit) {
        val ink = LocalGlassColors.current.content.copy(alpha = 0.88f)
        val bounce = remember { Animatable(1f) }
        var previous by remember { mutableIntStateOf(openTabCount) }
        LaunchedEffect(openTabCount) {
            if (previous != openTabCount) {
                previous = openTabCount
                bounce.snapTo(1.18f)
                bounce.animateTo(1f, spring(dampingRatio = 0.48f))
            }
        }
        val tabCountDesc = remember(openTabCount) {
            host.getString(R.string.link_tab_count, openTabCount)
        }
        Box(
            Modifier
                .size(width = 38.dp, height = 42.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = onClick)
                .semantics { contentDescription = tabCountDesc },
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
                    if (openTabCount >= 9) "9+" else openTabCount.coerceAtLeast(1).toString(),
                    color = ink,
                    style = TextStyle(fontSize = 10.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
                )
            }
        }
    }

    companion object {
        @JvmStatic
        fun confirmDiscard(
            host: SyncedBrowserActivity,
            reason: String,
            discard: Runnable,
            onDismiss: Runnable,
        ): Runnable = PocketGlasmioDialogs.present(host, onDismiss) { shown, close ->
            var handled by remember { mutableStateOf(false) }
            GlasmioAlertDialog(
                visible = shown,
                onDismissRequest = close,
                title = "退出当前环境？",
                message = "$reason。退出将放弃未保存的标签和 Cookie 更改，保留已保存的状态。",
                buttons = listOf(
                    GlasmioAlertButtonSpec("留在当前页", close, GlasmioAlertButtonRole.Cancel),
                    GlasmioAlertButtonSpec(
                        "放弃并退出",
                        {
                            if (!handled && shown) {
                                handled = true
                                close()
                                discard.run()
                            }
                        },
                        GlasmioAlertButtonRole.Destructive,
                    ),
                ),
            )
        }
    }
}
