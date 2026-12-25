package local.pocketchat

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.capsule.ContinuousRoundedRectangle
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.glass.*
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.*

internal class BrowserToolsComposeSheet(private val a: BrowserActivity) {
    private var closePanel: Runnable? = null
    private var canBack by mutableStateOf(false)
    private var canForward by mutableStateOf(false)
    private var busy by mutableStateOf(false)

    fun navigationState(back: Boolean, forward: Boolean, loading: Boolean) {
        canBack = back
        canForward = forward
        busy = loading
    }

    fun dismiss() { closePanel?.run() }

    private data class Tool(
        val icon: String,
        val label: String,
        val active: Boolean = false,
        val status: String? = null,
        val run: () -> Unit,
    )

    companion object {
        /** Browser [···] now opens the native in-place GlasmioMenu anchored to the bottom bar. */
        @JvmStatic fun menu(a: BrowserActivity) {
            if (!a.destroyed && !a.isFinishing) a.chrome.openMenu()
        }
    }

    fun show(actions: BrowserActionsUi) {
        val tab = a.selected ?: return
        val url = tab.url.orEmpty()
        val slot = Profiles.slot(a)
        val saved = a.library.bookmarked(url)
        val zoom = a.zoomPercent()
        val primary = listOf(
            Tool("bookmark", "书签") { a.showLibrary("bookmarks", "书签") },
            Tool("clock", "历史记录") { a.showLibrary("history", "历史记录") },
            Tool("key", "密码 / 2FA", run = a::showVaultSheet),
            Tool("cylinder.split.1x2", "Cookie", run = a::showCookieSheet),
            Tool(if (a.adBlockEnabled) "shield.fill" else "shield", "广告拦截", a.adBlockEnabled,
                if (a.adBlockEnabled) "已开启" else "已关闭", a::showAdBlockSheet),
            Tool("desktopcomputer", "桌面版", tab.desktop, if (tab.desktop) "已开启" else "已关闭") {
                a.requestFingerprintDesktop(!tab.desktop)
            },
            Tool("touchid", "指纹自检", run = a::showFingerprintSettings),
            Tool("shield.checkered", "DNS 泄漏", run = a::showDnsLeakSheet),
            Tool("magnifyingglass", "页内查找", run = a.chrome::showFind),
            Tool("translate", "页面语言", run = a::showLanguageSheet),
            Tool("arrow.down.circle", "下载中心") { a.files.showDownloads() },
            Tool("network", "网络配置", run = a::openNetworkSettings),
            Tool("textformat.size", "缩放", zoom != 100, "$zoom%", a::showZoomSheet),
            Tool("arrow.clockwise", "下拉刷新", a.pullToRefreshEnabled,
                if (a.pullToRefreshEnabled) "已开启" else "已关闭", a::togglePullToRefresh),
            Tool("rotate.right", "屏幕方向", run = a::showOrientationSheet),
            Tool("document", "导出 PDF", run = actions::exportPagePdf),
        )
        val pageActions = listOf(
            Tool(if (saved) "star.fill" else "star", if (saved) "取消收藏" else "收藏此页", saved) {
                if (url.isNotEmpty()) {
                    if (a.library.bookmarked(url)) a.library.remove("bookmarks", url)
                    else a.library.remember("bookmarks", url, tab.title, 100)
                    a.message(if (a.library.bookmarked(url)) "已收藏此页" else "已取消收藏")
                }
            },
            Tool("qrcode", "扫一扫", run = actions::openQrScanner),
            Tool("link", "复制网址") { copyBrowserText(a, "网址", url) },
            Tool("square.and.arrow.up", "分享网址", run = actions::share),
            Tool("lock", "网站权限", run = a::sitePermissions),
            Tool("house", "主页设置") { BrowserSettingsUi.show(a, a::onHomePreferenceChanged) },
        )
        closePanel = PocketGlasmioDialogs.sheet(a, "网页工具", Runnable {
            if (a.toolsPanel?.panel === this) a.toolsPanel = null
        }) { close ->
            GlasmioSheetScrollColumn(spacing = 14.dp, extraBottom = 32.dp) {
                PocketSheetCard(Modifier.fillMaxWidth(), onClick = { close(); EnvironmentSwitcherUi.show(a) }) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        BrowserEmblem(slot)
                        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                            Text(Profiles.display(a, slot), style = IosTypography.headline,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            a.chrome.Telemetry(alignment = Alignment.Start)
                        }
                        Text("切换环境", color = LocalGlassColors.current.accent, fontSize = 13.sp,
                            fontWeight = FontWeight.Medium)
                        SfIcon("chevron.right", null, Modifier.padding(start = 4.dp), size = 12.dp,
                            tint = LocalGlassColors.current.accent)
                    }
                }
                Navigation(close)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PocketSheetGroupTitle("常用工具")
                    Grid(primary, close)
                }
                Column {
                    PocketSheetGroupTitle("当前网页")
                    PocketSheetGroupedList {
                        pageActions.forEachIndexed { index, tool ->
                            GlasmioListRow(tool.label, systemName = tool.icon, detail = tool.status,
                                showTopSeparator = index > 0, onClick = { close(); tool.run() })
                        }
                    }
                }
            }
        }
        a.updateChrome()
    }

    @Composable private fun Navigation(close: () -> Unit) {
        val colors = LocalGlassColors.current
        val haptics = LocalHapticFeedback.current
        val dark = colors.isDark
        val hairline = if (dark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.06f)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            @Composable fun button(icon: String, label: String, enabled: Boolean = true, action: () -> Unit) {
                val shape = CircleShape
                Row(
                    Modifier
                        .weight(1f)
                        .heightIn(min = 42.dp)
                        .clip(shape)
                        .background(colors.elevatedBackground)
                        .border(0.5.dp, hairline, shape)
                        .alpha(if (enabled) 1f else .38f)
                        .clickable(enabled = enabled) {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            close()
                            action()
                        }
                        .padding(horizontal = 6.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SfIcon(icon, null, size = 15.dp, tint = colors.content)
                    Text(label, fontSize = 13.5.sp, fontWeight = FontWeight.Medium, color = colors.content,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            button("chevron.left", "后退", canBack) { a.history(-1) }
            button("chevron.right", "前进", canForward) { a.history(1) }
            button(if (busy) "xmark" else "arrow.clockwise", if (busy) "停止" else "刷新", action = a::reloadOrStop)
        }
    }

    @Composable private fun Grid(items: List<Tool>, close: () -> Unit) {
        val colors = LocalGlassColors.current
        val haptics = LocalHapticFeedback.current
        val dark = colors.isDark
        val fontScale = LocalDensity.current.fontScale.coerceIn(1f, 1.4f)
        val tileHeight = (88f + (fontScale - 1f) * 44f).dp
        val tileShape = remember { ContinuousRoundedRectangle(17.dp) }
        val idleBorder = if (dark) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.06f)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items.chunked(4).forEach { group ->
                Row(Modifier.fillMaxWidth().height(tileHeight), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    group.forEach { tool ->
                        val cardBg = if (tool.active) {
                            if (dark) Color(0xFF1A283A) else colors.accent.copy(alpha = 0.08f)
                        } else colors.elevatedBackground
                        val cardBorder = if (tool.active) {
                            colors.accent.copy(alpha = if (dark) 0.42f else 0.28f)
                        } else idleBorder
                        val wellBg = if (tool.active) colors.accent
                        else if (dark) Color(0xFF2C2C2E) else colors.groupedBackground
                        val iconTint = if (tool.active) Color.White else colors.content
                        val labelColor = colors.content
                        val statusColor = if (tool.active) {
                            if (dark) Color(0xFF409CFF) else colors.accent
                        } else colors.secondaryContent
                        Column(
                            Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(tileShape)
                                .background(cardBg)
                                .border(if (tool.active) 0.75.dp else 0.5.dp, cardBorder, tileShape)
                                .clickable {
                                    haptics.performHapticFeedback(
                                        if (tool.status != null) HapticFeedbackType.TextHandleMove
                                        else HapticFeedbackType.SegmentTick
                                    )
                                    close()
                                    tool.run()
                                }
                                .padding(top = 9.dp, start = 4.dp, end = 4.dp, bottom = 9.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Top,
                        ) {
                            Box(
                                Modifier.size(32.dp).background(wellBg, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                SfIcon(tool.icon, null, size = 17.dp, tint = iconTint)
                            }
                            Text(
                                tool.label,
                                Modifier.padding(top = 5.dp),
                                fontSize = 11.5.sp,
                                lineHeight = 14.sp,
                                fontWeight = if (tool.active) FontWeight.SemiBold else FontWeight.Medium,
                                color = labelColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                tool.status.orEmpty(),
                                fontSize = 10.sp,
                                lineHeight = 13.sp,
                                fontWeight = if (tool.active) FontWeight.Medium else FontWeight.Normal,
                                color = statusColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}
