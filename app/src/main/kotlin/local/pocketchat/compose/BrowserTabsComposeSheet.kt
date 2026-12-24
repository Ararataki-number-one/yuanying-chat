package local.pocketchat

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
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
            fun deletePicked() {
                a.closeTabs(picked.toList())
                refresh()
            }
            fun create() {
                if (a.tabs.size >= BrowserActivity.MAX_TABS) return
                close()
                a.newTab(BrowserPreferences.home(a))
            }
            val canCreate = tabs.size < BrowserActivity.MAX_TABS
            val deleteLabel = "删除所选 (${picked.size})"
            val blue = if (AppAppearance.dark()) Color(0xFF0A84FF) else Color(0xFF007AFF)
            BackHandler { if (batch) finishBatch() else close() }
            Column(Modifier.fillMaxSize().background(colors.groupedBackground).clickable(
                interactionSource = null, indication = null, onClick = {}).safeDrawingPadding().padding(horizontal = 12.dp)) {
                Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    BrowserEmblem(Profiles.slot(a))
                    Text(a.environmentName.text.toString(), Modifier.weight(1f).padding(10.dp),
                        style = IosTypography.headline, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    GlasmioListValuePill("${tabs.size} / ${BrowserActivity.MAX_TABS}", enabled = canCreate && !batch,
                        onClick = ::create)
                    GlasmioIconButton(close) { SfIcon("xmark", "关闭") }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically) {
                    GlasmioButton({ if (batch) finishBatch() else batch = true }, enabled = batch || tabs.size > 1) {
                        Text(if (batch) "取消" else "批量删除")
                    }
                    if (batch) GlasmioButton(::deletePicked, enabled = picked.isNotEmpty(), destructive = true) {
                        Text(deleteLabel)
                    } else if (tabs.size > 1) Text("关闭其他", color = colors.destructive,
                        modifier = Modifier.clickable {
                            a.closeTabs(tabs.filterNot { it === a.selected })
                            refresh()
                        }.padding(12.dp))
                }
                GlasmioOverscrollHost(Modifier.weight(1f)) {
                    LazyVerticalGrid(GridCells.Fixed(2), horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 12.dp)) {
                        items(tabs, key = { it.thumbId }) { tab ->
                            val active = tab === a.selected
                            val shape = ContinuousRoundedRectangle(20.dp)
                            val checked = tab in picked
                            val domain = BrowserHomePresets.hostLabel(tab.url.orEmpty())
                            val title = tab.title.orEmpty().ifBlank { domain.ifBlank { "新建标签页" } }
                            fun toggle() { picked = if (checked) picked - tab else picked + tab }
                            Column(Modifier.clip(shape).background(colors.elevatedBackground)
                                .then(if (active || checked) Modifier.border(2.dp, blue, shape) else Modifier)
                                .combinedClickable(onClick = {
                                    if (batch) toggle()
                                    else if (tab in a.tabs) { close(); a.select(tab) }
                                }, onLongClick = if (tabs.size > 1) ({ batch = true; picked = picked + tab }) else null)
                                .padding(horizontal = 6.dp)) {
                                Row(Modifier.fillMaxWidth().padding(start = 5.dp, top = 6.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    if (active) Box(Modifier.size(8.dp).background(blue, CircleShape))
                                    else SfIcon("globe", null, size = 14.dp, tint = colors.secondaryContent)
                                    Text(title, Modifier.weight(1f).padding(horizontal = 6.dp), maxLines = 1,
                                        overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    GlasmioIconButton({
                                        if (batch) toggle()
                                        else if (tab in a.tabs) { a.closeTab(tab); refresh() }
                                    }, Modifier.size(28.dp)) {
                                        if (batch) SfIcon(if (checked) "checkmark.circle.fill" else "circle",
                                            if (checked) "取消选择" else "选择", size = 18.dp,
                                            tint = if (checked) blue else colors.secondaryContent)
                                        else SfIcon("xmark", "关闭标签页", size = 13.dp)
                                    }
                                }
                                Box(Modifier.fillMaxWidth().aspectRatio(480f / 768f)
                                    .clip(ContinuousRoundedRectangle(14.dp)).background(colors.groupedBackground)) {
                                    Preview(a, tab, active)
                                }
                                Text(domain, Modifier.padding(horizontal = 6.dp, vertical = 8.dp), maxLines = 1,
                                    overflow = TextOverflow.Ellipsis, color = colors.secondaryContent, fontSize = 11.5.sp)
                            }
                        }
                    }
                }
                GlasmioButton(onClick = { if (batch) deletePicked() else create() },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), size = GlasmioButtonSize.Large,
                    emphasis = GlassEmphasis.Prominent, destructive = batch,
                    enabled = if (batch) picked.isNotEmpty() else canCreate) {
                    Text(if (batch) deleteLabel else "+ 新建标签页")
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
        else SfIcon("safari", null, Modifier.align(Alignment.Center), size = 32.dp, tint = LocalGlassColors.current.secondaryContent)
    }
}
