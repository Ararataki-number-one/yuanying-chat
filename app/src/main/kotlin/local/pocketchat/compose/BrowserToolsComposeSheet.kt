package local.pocketchat

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.style.TextOverflow
import io.github.neoruaa.glasmio.preference.GlasmioPreferenceGroupTitle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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

    private data class Tool(val icon: String, val label: String, val active: Boolean = false,
        val status: String? = null, val run: () -> Unit)

    companion object {
        @JvmStatic fun menu(a: BrowserActivity) {
            if (!a.destroyed && !a.isFinishing) BrowserToolsComposeSheet(a).present(a.actionsUi, true)
        }
    }

    fun show(actions: BrowserActionsUi) = present(actions, false)

    private fun present(actions: BrowserActionsUi, menu: Boolean) {
        val tab = a.selected ?: return
        val url = tab.url.orEmpty()
        val slot = Profiles.slot(a)
        val saved = a.library.bookmarked(url)
        val zoom = a.zoomPercent()
        val bookmarks = Tool("bookmark", "书签") { a.showLibrary("bookmarks", "书签") }
        val history = Tool("clock", "历史记录") { a.showLibrary("history", "历史记录") }
        val vault = Tool("key.fill", "密码 / 2FA", run = a::showVaultSheet)
        val cookies = Tool("externaldrive", "Cookie", run = a::showCookieSheet)
        val blocking = Tool("shield.fill", "广告拦截", a.adBlockEnabled,
            if (a.adBlockEnabled) "已开启" else "已关闭", a::showAdBlockSheet)
        val desktop = Tool("desktopcomputer", "桌面版", tab.desktop, if (tab.desktop) "桌面" else "移动") {
            a.requestFingerprintDesktop(!tab.desktop)
        }
        val fingerprint = Tool("touchid", "指纹自检", run = a::showFingerprintSettings)
        val dns = Tool("network", "DNS 泄漏", run = a::showDnsLeakSheet)
        val language = Tool("globe", "页面语言", run = a::showLanguageSheet)
        val downloads = Tool("arrow.down.circle", "下载中心") { a.files.showDownloads() }
        val network = Tool("network", "网络配置", run = a::openNetworkSettings)
        val magnify = Tool("magnifyingglass", "缩放", zoom != 100, "$zoom%", a::showZoomSheet)
        val export = Tool("square.and.arrow.up", "导出 PCENV", run = a::showBundleExport)
        val pin = Tool("plus", "桌面快捷方式", run = a::pinCurrentEnvironmentShortcut)
        val spaces = Tool("square.stack", "环境管理", run = a::showEnvironments)
        val settings = Tool("gearshape", "应用设置") { a.openWorkspace("settings") }
        val primary = if (menu) listOf(vault, cookies, dns, desktop, magnify, bookmarks, history, downloads)
        else listOf(
            bookmarks, history, vault, cookies,
            blocking, desktop, fingerprint, dns,
            Tool("magnifyingglass", "页内查找", run = a.chrome::showFind), language, downloads, network,
            magnify, Tool("arrow.clockwise", "下拉刷新", a.pullToRefreshEnabled,
                if (a.pullToRefreshEnabled) "已开" else "已关", a::togglePullToRefresh),
            Tool("rotate.right", "屏幕方向", run = a::showOrientationSheet),
            Tool("document", "导出 PDF", run = actions::exportPagePdf),
        )
        val groups = if (menu) listOf(
            "环境与隐私" to listOf(network, fingerprint, language, blocking),
            "迁移与工作区" to listOf(export, pin, spaces),
            "系统与内核" to listOf(settings, Tool("info.circle", "内核信息", run = a::engineInfo),
                Tool("safari", "设为系统默认浏览器", run = a::defaultBrowser)),
        ) else listOf("更多操作" to listOf(
            Tool("star.fill", if (saved) "取消收藏" else "收藏此页", saved) {
                if (url.isNotEmpty()) {
                    if (a.library.bookmarked(url)) a.library.remove("bookmarks", url)
                    else a.library.remember("bookmarks", url, tab.title, 100)
                    a.message(if (a.library.bookmarked(url)) "已收藏此页" else "已取消收藏")
                }
            },
            Tool("qrcode", "扫一扫", run = actions::openQrScanner),
            Tool("link", "复制网址") { copyBrowserText(a, "网址", url) },
            Tool("square.and.arrow.up", "分享网址", run = actions::share), export,
            Tool("square.stack", "环境概览") { EnvironmentSwitcherUi.open(a, ProfileCatalog.get(a).item(slot), "overview", true) },
            Tool("lock.fill", "网站权限", run = a::sitePermissions),
            Tool("house", "主页设置") { BrowserSettingsUi.show(a, a::onHomePreferenceChanged) },
            pin, spaces, settings,
        ))
        closePanel = PocketGlasmioDialogs.sheet(a, if (menu) "浏览器菜单" else "网页工具", Runnable {
            if (a.toolsPanel?.panel === this) a.toolsPanel = null
        }) { close ->
            NetworkSheetBody {
                GlasmioCard(Modifier.fillMaxWidth().clickable { close(); EnvironmentSwitcherUi.show(a) }) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        BrowserEmblem(slot)
                        Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                            Text(Profiles.display(a, slot), style = IosTypography.headline,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (menu) NetworkNote("隔离槽 ${(slot + 1).toString().padStart(2, '0')} · Chromium 158 · $zoom%")
                            else a.chrome.Telemetry(alignment = Alignment.Start)
                        }
                        Text("切换环境", color = LocalGlassColors.current.accent, fontSize = 13.sp)
                        SfIcon("chevron.right", null, Modifier.padding(start = 4.dp), size = 12.dp, tint = LocalGlassColors.current.accent)
                    }
                }
                if (!menu) {
                    Navigation(close)
                    GlasmioPreferenceGroupTitle("常用工具")
                }
                Grid(primary, close)
                groups.forEach { (title, rows) ->
                    Column {
                        GlasmioPreferenceGroupTitle(title)
                        GlasmioGroupedList {
                            rows.forEachIndexed { index, tool ->
                                GlasmioListRow(tool.label, systemName = tool.icon, detail = tool.status,
                                    showTopSeparator = index > 0, onClick = { close(); tool.run() })
                            }
                        }
                    }
                }
                if (menu) GlasmioButton({ close(); a.confirmCloseBrowser() }, Modifier.fillMaxWidth(),
                    destructive = true) { Text("关闭浏览器") }
            }
        }
        if (!menu) a.updateChrome()
    }

    @Composable private fun Navigation(close: () -> Unit) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            @Composable fun button(icon: String, label: String, enabled: Boolean = true, action: () -> Unit) {
                GlassSurface(Modifier.weight(1f).height(44.dp).alpha(if (enabled) 1f else .36f),
                    shape = CircleShape, onClick = if (enabled) ({ close(); action() }) else null) {
                    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically) {
                        SfIcon(icon, null, size = 16.dp)
                        Text(label, fontSize = 14.sp)
                    }
                }
            }
            button("chevron.left", "后退", canBack) { a.history(-1) }
            button("chevron.right", "前进", canForward) { a.history(1) }
            button(if (busy) "xmark" else "arrow.clockwise", if (busy) "停止" else "刷新", action = a::reloadOrStop)
        }
    }

    @Composable private fun Grid(items: List<Tool>, close: () -> Unit) {
        val colors = LocalGlassColors.current
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items.chunked(4).forEach { group ->
                Row(Modifier.fillMaxWidth().height(if (group.any { it.status != null }) 86.dp else 72.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    group.forEach { tool ->
                        val ink = if (tool.active) colors.accent else colors.content
                        GlassSurface(Modifier.weight(1f).fillMaxHeight(), shape = ContinuousRoundedRectangle(17.dp),
                            onClick = { close(); tool.run() }) {
                            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(Modifier.size(32.dp).background(colors.accent.copy(alpha = if (tool.active) .12f else .05f),
                                    CircleShape), contentAlignment = Alignment.Center) {
                                    SfIcon(tool.icon, null, size = 20.dp, tint = ink)
                                }
                                Text(tool.label, Modifier.padding(top = 4.dp), fontSize = 12.sp, lineHeight = 16.sp, color = ink,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                tool.status?.let { Text(it, fontSize = 10.sp, lineHeight = 14.sp, maxLines = 1,
                                    color = if (tool.active) ink else colors.secondaryContent) }
                            }
                        }
                    }
                }
            }
        }
    }
}
