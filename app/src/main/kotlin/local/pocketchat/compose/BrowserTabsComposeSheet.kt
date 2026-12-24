package local.pocketchat

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.capsule.ContinuousRoundedRectangle
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.glass.*
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.*

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import io.github.neoruaa.glasmio.scaffold.GlasmioOverscrollHost

internal object BrowserTabsComposeSheet {
    private val open = java.util.WeakHashMap<BrowserActivity, Boolean>()

    @JvmStatic fun show(a: BrowserActivity) {
        if (open.put(a, true) != null) return
        PocketGlasmioDialogs.present(a, Runnable { open.remove(a) }) { visible, close ->
            if (!visible) return@present
            val colors = LocalGlassColors.current
            var tabs by remember { mutableStateOf(a.tabs.toList()) }
            var batch by remember { mutableStateOf(false) }
            var picked by remember { mutableStateOf(setOf<BrowserActivity.Tab>()) }
            fun finishBatch() { batch = false; picked = emptySet() }
            fun refresh() {
                tabs = a.tabs.toList()
                finishBatch()
            }
            BackHandler { if (batch) finishBatch() else close() }
            Column(Modifier.fillMaxSize().background(colors.groupedBackground).clickable(
                interactionSource = null, indication = null, onClick = {}).safeDrawingPadding().padding(horizontal = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BrowserEmblem(Profiles.slot(a))
                    Text(a.environmentName.text.toString(), Modifier.weight(1f).padding(10.dp),
                        style = IosTypography.headline, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    GlasmioListValuePill("${tabs.size} / ${BrowserActivity.MAX_TABS}", onClick = { if (tabs.size < BrowserActivity.MAX_TABS) { close(); a.newTab(BrowserPreferences.home(a)) } })
                    GlasmioIconButton(close) { SfIcon("xmark", "关闭") }
                }
                GlasmioOverscrollHost(Modifier.weight(1f)) {
                    LazyVerticalGrid(GridCells.Fixed(2), horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 12.dp)) {
                        items(tabs, key = { it.thumbId }) { tab ->
                            val active = tab === a.selected
                            val shape = ContinuousRoundedRectangle(22.dp)
                            val checked = tab in picked
                            Column(Modifier.clip(shape).background(colors.elevatedBackground)
                                .then(if (active || checked) Modifier.border(2.dp, colors.accent, shape) else Modifier)
                                .combinedClickable(onClick = {
                                    if (batch) picked = if (checked) picked - tab else picked + tab
                                    else if (tab in a.tabs) { close(); a.select(tab) }
                                }, onLongClick = { batch = true; picked = picked + tab })) {
                                Box(Modifier.fillMaxWidth().aspectRatio(480f / 768).clip(shape)) {
                                    Preview(a, tab, active)
                                    if (batch) {
                                        Box(Modifier.align(Alignment.TopEnd).padding(10.dp).background(colors.elevatedBackground, CircleShape)) {
                                            SfIcon(if (checked) "checkmark.circle.fill" else "circle", if (checked) "已选" else "选择")
                                        }
                                    } else GlasmioIconButton({ if (tab in a.tabs) { a.closeTab(tab); refresh() } },
                                        Modifier.align(Alignment.TopEnd).padding(6.dp).size(36.dp)) { SfIcon("xmark", "关闭标签页") }
                                }
                                Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                    val site = BrowserHomePresets.match(tab.url.orEmpty())
                                    if (site != null) WorkspaceVectorGlyph(site.glyph, colors.accent, Modifier.size(24.dp))
                                    else SfIcon("globe", null, Modifier.size(20.dp))
                                    val domain = BrowserHomePresets.hostLabel(tab.url.orEmpty())
                                    Column(Modifier.padding(start = 6.dp)) {
                                        Text(tab.title.orEmpty().ifBlank { domain }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                            style = IosTypography.footnote)
                                        Text(domain, maxLines = 1, overflow = TextOverflow.Ellipsis, color = colors.secondaryContent, fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                    }
                }
                GlasmioBottomToolbar(Modifier.fillMaxWidth()) {
                    @Composable fun RowScope.action(text: String, enabled: Boolean = true, run: () -> Unit) {
                        Box(Modifier.weight(1f).clickable(enabled = enabled, onClick = run).padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center) {
                            Text(text, color = if (enabled) colors.accent else colors.secondaryContent, fontSize = 12.sp)
                        }
                    }
                    if (batch) {
                        action("取消") { finishBatch() }
                        action("删除所选 (${picked.size})", picked.isNotEmpty()) { a.closeTabs(picked.toList()); refresh() }
                    } else {
                        action("批量删除", tabs.size > 1) { batch = true }
                        action("+ 新建标签页", tabs.size < BrowserActivity.MAX_TABS) { close(); a.newTab(BrowserPreferences.home(a)) }
                        action("关闭其他", tabs.size > 1) { a.closeTabs(tabs.filterNot { it === a.selected }); refresh() }
                        action("完成", run = close)
                    }
                }
            }
        }
    }

    @Composable private fun BoxScope.Preview(a: BrowserActivity, tab: BrowserActivity.Tab, active: Boolean) {
        fun valid() = tab.thumbnail?.takeIf { !it.isRecycled && TabThumbnailPolicy.matchesTabThumbnailUrl(tab.url, tab.thumbnailUrl) }
        var bitmap by remember(tab) { mutableStateOf(valid()) }
        DisposableEffect(tab, active, tab.url) {
            var live = true
            fun current() = live && !a.destroyed && tab in a.tabs
            fun update() { if (current()) bitmap = valid() }
            update()
            if (bitmap == null) a.tabController?.loadCachedThumbnailAsync(tab) {
                update()
                if (current() && !active && bitmap == null && tab.committedPage && !tab.failed &&
                    !tab.loading && tab.web?.isClosed == false) a.captureTabThumbnail(tab, false, ::update)
            }
            if (active && tab.committedPage && !tab.failed) a.captureTabThumbnail(tab, true, ::update)
            onDispose { live = false }
        }
        val image = bitmap
        if (image != null && image === valid()) Image(image.asImageBitmap(), null, Modifier.fillMaxSize(),
            alignment = Alignment.TopCenter, contentScale = ContentScale.FillWidth)
        else SfIcon("safari", null, Modifier.align(Alignment.Center).size(42.dp))
    }
}
