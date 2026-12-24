package local.pocketchat

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.capsule.ContinuousRoundedRectangle
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.glass.*
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.scaffold.GlasmioOverscrollHost
import io.github.neoruaa.glasmio.ui.*

@Immutable
private data class TabCardUi(
    val thumbId: String,
    val title: String,
    val domain: String,
    val showDomain: Boolean,
    val active: Boolean,
    val checked: Boolean,
)

internal object BrowserTabsComposeSheet {
    private val open = java.util.WeakHashMap<BrowserActivity, Boolean>()

    @JvmStatic fun show(a: BrowserActivity) {
        if (open.put(a, true) != null) return
        PocketGlasmioDialogs.present(a, Runnable { open.remove(a) }) { visible, close ->
            if (!visible) return@present
            val colors = LocalGlassColors.current
            val accent = colors.accent
            val haptics = LocalHapticFeedback.current
            val cardShape = remember { ContinuousRoundedRectangle(20.dp) }
            val previewShape = remember { ContinuousRoundedRectangle(14.dp) }
            var tabs by remember { mutableStateOf(a.tabs.toList()) }
            var batch by remember { mutableStateOf(false) }
            var picked by remember { mutableStateOf(setOf<BrowserActivity.Tab>()) }
            fun finishBatch() { batch = false; picked = emptySet() }
            fun refresh() {
                tabs = a.tabs.toList()
                finishBatch()
            }
            fun deletePicked() {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                a.closeTabs(picked.toList())
                refresh()
            }
            fun create() {
                if (a.tabs.size >= BrowserActivity.MAX_TABS) return
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                close()
                a.newTab(BrowserPreferences.home(a))
            }
            val selectedTab = a.selected
            val (tabCards, tabById) = remember(tabs, selectedTab, picked) {
                val map = HashMap<String, BrowserActivity.Tab>(tabs.size)
                val cards = tabs.map { tab ->
                    map[tab.thumbId] = tab
                    val domain = BrowserHomePresets.hostLabel(tab.url.orEmpty())
                    val title = tab.title.orEmpty().ifBlank { domain.ifBlank { "新建标签页" } }
                    TabCardUi(
                        thumbId = tab.thumbId,
                        title = title,
                        domain = domain,
                        showDomain = domain.isNotBlank() && !title.equals(domain, ignoreCase = true),
                        active = tab === selectedTab,
                        checked = tab in picked,
                    )
                }
                cards to map
            }
            val canCreate = tabs.size < BrowserActivity.MAX_TABS
            val deleteLabel = "删除所选 (${picked.size})"
            BackHandler { if (batch) finishBatch() else close() }
            Column(
                Modifier
                    .fillMaxSize()
                    .background(colors.groupedBackground)
                    .clickable(interactionSource = null, indication = null, onClick = {})
                    .safeDrawingPadding()
                    .padding(horizontal = 16.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BrowserEmblem(Profiles.slot(a), 30, circular = true)
                    Text(
                        a.environmentName.text.toString(),
                        Modifier.weight(1f).padding(horizontal = 10.dp),
                        style = IosTypography.headline,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        SemanticStatusPill(
                            "${tabs.size} / ${BrowserActivity.MAX_TABS}",
                            StatusTone.NEUTRAL,
                            enabled = canCreate && !batch,
                            onClick = ::create,
                        )
                        PocketSheetCloseButton("关闭", close)
                    }
                }
                if (batch || tabs.size > 1) {
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        GlasmioButton({
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            if (batch) finishBatch() else batch = true
                        }, size = GlasmioButtonSize.Small) {
                            Text(if (batch) "取消" else "批量删除")
                        }
                        if (batch) {
                            GlasmioButton(::deletePicked, enabled = picked.isNotEmpty(),
                                size = GlasmioButtonSize.Small, destructive = true) {
                                Text(deleteLabel)
                            }
                        } else {
                            Text(
                                "关闭其他",
                                color = colors.destructive,
                                style = IosTypography.subheadline,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        a.closeTabs(tabs.filterNot { it === a.selected })
                                        refresh()
                                    }
                                    .padding(start = 10.dp, end = 2.dp, top = 6.dp, bottom = 6.dp),
                            )
                        }
                    }
                }
                GlasmioOverscrollHost(Modifier.weight(1f)) {
                    LazyVerticalGrid(
                        GridCells.Fixed(2),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        contentPadding = PaddingValues(top = 8.dp, bottom = 14.dp),
                    ) {
                        items(tabCards, key = { it.thumbId }, contentType = { "tab" }) { card ->
                            val tab = tabById[card.thumbId] ?: return@items
                            fun toggle() {
                                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                picked = if (card.checked) picked - tab else picked + tab
                            }
                            val cardBorderColor = if (card.active || card.checked) accent.copy(alpha = if (AppAppearance.warm()) 0.65f else 0.85f)
                            else colors.separator.copy(alpha = 0.6f)
                            val cardBorderWidth = if (card.active || card.checked) 1.5.dp else 0.5.dp
                            Column(
                                Modifier
                                    .clip(cardShape)
                                    .background(colors.elevatedBackground)
                                    .border(cardBorderWidth, cardBorderColor, cardShape)
                                    .combinedClickable(
                                        onClick = {
                                            if (batch) toggle()
                                            else if (tab in a.tabs) { close(); a.select(tab) }
                                        },
                                        onLongClick = if (tabs.size > 1) ({
                                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                            batch = true
                                            picked = picked + tab
                                        }) else null,
                                    )
                                    .padding(6.dp)
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(start = 6.dp, end = 2.dp, top = 2.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (card.active) Box(Modifier.size(7.dp).background(accent, CircleShape))
                                    else SfIcon("globe", null, size = 13.dp, tint = colors.secondaryContent)
                                    Text(
                                        card.title,
                                        Modifier.weight(1f).padding(horizontal = 6.dp),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 13.sp,
                                        color = colors.content,
                                    )
                                    Box(
                                        Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .background(if (batch && card.checked) Color.Transparent else colors.groupedBackground.copy(alpha = 0.7f))
                                            .clickable {
                                                if (batch) toggle()
                                                else if (tab in a.tabs) {
                                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    a.closeTab(tab)
                                                    refresh()
                                                }
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (batch) SfIcon(
                                            if (card.checked) "checkmark.circle.fill" else "circle",
                                            if (card.checked) "取消选择" else "选择",
                                            size = 18.dp,
                                            tint = if (card.checked) accent else colors.secondaryContent,
                                        ) else SfIcon("xmark", "关闭标签页", size = 12.dp, tint = colors.secondaryContent)
                                    }
                                }
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(480f / 768f)
                                        .clip(previewShape)
                                        .background(colors.groupedBackground)
                                ) {
                                    Preview(a, tab, card.active)
                                }
                                if (card.showDomain) {
                                    Text(
                                        card.domain,
                                        Modifier.padding(start = 6.dp, end = 6.dp, top = 6.dp, bottom = 2.dp),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        color = colors.secondaryContent,
                                        fontSize = 11.5.sp,
                                    )
                                }
                            }
                        }
                    }
                }
                GlasmioButton(
                    onClick = { if (batch) deletePicked() else create() },
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 10.dp),
                    size = GlasmioButtonSize.Large,
                    emphasis = GlassEmphasis.Prominent,
                    destructive = batch,
                    enabled = if (batch) picked.isNotEmpty() else canCreate,
                ) {
                    if (batch) {
                        Text(deleteLabel)
                    } else {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            SfIcon("plus", null, size = 15.dp, tint = Color.White)
                            Text("新建标签页")
                        }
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
        val imageBitmap = remember(image) { image?.takeUnless { it.isRecycled }?.asImageBitmap() }
        if (image != null && imageBitmap != null && image === valid()) Image(
            imageBitmap, null, Modifier.fillMaxSize(),
            alignment = Alignment.TopCenter, contentScale = ContentScale.FillWidth,
        ) else SfIcon("safari", null, Modifier.align(Alignment.Center), size = 32.dp, tint = LocalGlassColors.current.secondaryContent)
    }
}
