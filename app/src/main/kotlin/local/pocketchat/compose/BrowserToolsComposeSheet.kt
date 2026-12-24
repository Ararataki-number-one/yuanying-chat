package local.pocketchat

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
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
    private data class Tool(val icon: String, val label: String, val active: Boolean, val run: () -> Unit)

    fun show(actions: BrowserActionsUi) {
        val tab = a.selected ?: return
        val url = tab.url.orEmpty()
        val slot = Profiles.slot(a)
        val name = Profiles.display(a, slot)
        val saved = a.library.bookmarked(url)
        val items = buildList {
            fun addTool(icon: String, title: String, active: Boolean = false, run: () -> Unit) {
                add(Tool(icon, title, active, run))
            }
            addTool("bookmark", "书签") { a.showLibrary("bookmarks", "书签") }
            addTool("clock", "历史记录") { a.showLibrary("history", "历史记录") }
            addTool("key.fill", "密码 / 2FA", run = a::showVaultSheet)
            addTool("externaldrive", "Cookie 管理", run = a::showCookieSheet)
            addTool("desktopcomputer", if (tab.desktop) "桌面版" else "移动版", tab.desktop) { a.requestFingerprintDesktop(!tab.desktop) }
            addTool("touchid", "指纹自检", run = a::showFingerprintSettings)
            addTool("network", "DNS 泄漏", run = a::showDnsLeakSheet)
            addTool("shield.fill", if (a.adBlockEnabled) "拦截已开" else "广告拦截", a.adBlockEnabled, a::showAdBlockSheet)
            addTool("magnifyingglass", "页内查找", run = a.chrome::showFind)
            addTool("globe", "页面语言", run = a::showLanguageSheet)
            addTool("arrow.down.circle", "下载中心") { a.files.showDownloads() }
            addTool("square.and.arrow.up", "导出 PCENV", run = a::showBundleExport)
            addTool("network", "网络配置", run = a::openNetworkSettings)
            addTool("square.stack", "环境概览") { EnvironmentSwitcherUi.open(a, ProfileCatalog.get(a).item(slot), "overview", true) }
            addTool("gearshape", "设置") { a.openWorkspace("settings") }
            addTool("star.fill", if (saved) "取消收藏" else "收藏此页", saved) {
                if (url.isNotEmpty()) {
                    if (a.library.bookmarked(url)) a.library.remove("bookmarks", url)
                    else a.library.remember("bookmarks", url, tab.title, 100)
                    a.message(if (a.library.bookmarked(url)) "已收藏此页" else "已取消收藏")
                }
            }
            addTool("qrcode", "扫一扫", run = actions::openQrScanner)
            addTool("link", "复制网址") { copyBrowserText(a, "网址", url) }
            addTool("square.and.arrow.up", "分享网址", run = actions::share)
            addTool("document", "导出 PDF", run = actions::exportPagePdf)
            addTool("magnifyingglass", "缩放 ${a.zoomPercent()}%", run = a::showZoomSheet)
            addTool("arrow.clockwise", "下拉刷新", a.pullToRefreshEnabled, a::togglePullToRefresh)
            addTool("rotate.right", "屏幕方向", run = a::showOrientationSheet)
            addTool("lock.fill", "网站权限", run = a::sitePermissions)
            addTool("safari", "打开主页") { a.go(BrowserPreferences.home(a)) }
            addTool("gearshape", "主页设置") { BrowserSettingsUi.show(a, a::onHomePreferenceChanged) }
            addTool("plus", "桌面快捷方式", run = a::pinCurrentEnvironmentShortcut)
            addTool("square.stack", "环境管理", run = a::showEnvironments)
        }
        closePanel = PocketGlasmioDialogs.sheet(a, "网页工具", Runnable {
            if (a.toolsPanel?.panel === this) a.toolsPanel = null
        }) { close ->
            NetworkSheetBody {
                GlasmioCard(Modifier.fillMaxWidth().clickable { close(); EnvironmentSwitcherUi.show(a) }) {
                    Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        BrowserEmblem(slot)
                        Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                            Text(name, style = IosTypography.headline)
                            NetworkNote(a.chrome.route)
                        }
                        Text("切换环境", color = LocalGlassColors.current.accent, fontSize = 13.sp)
                        SfIcon("chevron.right", null)
                    }
                }
                items.chunked(4).forEach { group ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        group.forEach { tool ->
                            GlassSurface(Modifier.weight(1f).heightIn(min = 72.dp), shape = ContinuousRoundedRectangle(17.dp),
                                onClick = { close(); tool.run() }) {
                                Column(Modifier.fillMaxWidth().padding(vertical = 9.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    SfIcon(tool.icon, null, Modifier.size(23.dp))
                                    Text(tool.label, Modifier.padding(top = 5.dp), fontSize = 11.sp,
                                        color = if (tool.active) LocalGlassColors.current.accent else LocalGlassColors.current.content)
                                }
                            }
                        }
                    }
                }
                GlasmioBottomToolbar {
                    GlasmioIconButton({ close(); a.history(-1) }, enabled = canBack) { SfIcon("chevron.left", "后退") }
                    GlasmioIconButton({ close(); a.history(1) }, enabled = canForward) { SfIcon("chevron.right", "前进") }
                    GlasmioIconButton({ close(); a.reloadOrStop() }) { SfIcon(if (busy) "xmark" else "arrow.clockwise", "停止或刷新") }
                }
                GlasmioGroupedList {
                    GlasmioListRow("内核信息", onClick = { close(); a.engineInfo() })
                    GlasmioListRow("设为系统默认浏览器", onClick = { close(); a.defaultBrowser() })
                    GlasmioListRow("关闭浏览器", onClick = { close(); a.confirmCloseBrowser() })
                }
            }
        }
        a.updateChrome()
    }
}
