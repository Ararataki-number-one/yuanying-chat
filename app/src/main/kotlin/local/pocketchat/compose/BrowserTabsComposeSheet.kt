package local.pocketchat

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.capsule.ContinuousRoundedRectangle
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.scaffold.GlasmioOverscrollHost
import io.github.neoruaa.glasmio.ui.*
import kotlin.math.abs
import kotlinx.coroutines.launch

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
            val warm = AppAppearance.warm()
            val haptics = LocalHapticFeedback.current
            val gridCardShape = remember { ContinuousRoundedRectangle(18.dp) }
            val previewShape = remember { ContinuousRoundedRectangle(13.dp) }
            val listCardShape = remember { ContinuousRoundedRectangle(16.dp) }
            var tabs by remember { mutableStateOf(a.tabs.toList()) }
            var batch by remember { mutableStateOf(false) }
            var picked by remember { mutableStateOf(setOf<BrowserActivity.Tab>()) }
            var viewMode by remember { mutableStateOf(BrowserPreferences.tabsViewMode(a)) }

            fun setViewMode(next: String) {
                if (viewMode == next) return
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                viewMode = next
                BrowserPreferences.saveTabsViewMode(a, next)
            }
            fun finishBatch() { batch = false; picked = emptySet() }
            fun refresh() {
                tabs = a.tabs.toList()
                finishBatch()
            }
            fun closeSingle(tab: BrowserActivity.Tab) {
                if (tab !in a.tabs) return
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                a.closeTab(tab)
                refresh()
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
            val allPicked = batch && tabs.isNotEmpty() && picked.size == tabs.size
            val ctaBg = when {
                warm -> Color(0xFF8C4918)
                colors.isDark -> Color(0xFF0068D9)
                else -> accent
            }
            val ctaInk = if (warm) Color(0xFFFFFDF9) else Color.White
            val activeBadgeInk = if (colors.isDark) Color(0xFF5EB0FF) else accent
            val hairline = if (colors.isDark) Color.White.copy(alpha = 0.08f) else colors.separator.copy(alpha = 0.55f)
            val isListMode = viewMode == BrowserPreferences.TABS_MODE_LIST

            BackHandler { if (batch) finishBatch() else close() }

            Column(
                Modifier
                    .fillMaxSize()
                    .background(colors.groupedBackground)
                    .clickable(interactionSource = null, indication = null, onClick = {})
                    .statusBarsPadding()
                    .displayCutoutPadding(),
            ) {
                // 1. Clean Top Header: emblem + env name + count pill + 宫格|列表 toggle + close
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    BrowserEmblem(Profiles.slot(a), 28, circular = true)
                    Text(
                        a.environmentName.text.toString(),
                        Modifier.weight(1f),
                        style = IosTypography.headline,
                        color = colors.content,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    SemanticStatusPill(
                        "${tabs.size} / ${BrowserActivity.MAX_TABS}",
                        StatusTone.NEUTRAL,
                        enabled = canCreate && !batch,
                        onClick = ::create,
                    )
                    TabsModeToggle(
                        isListMode = isListMode,
                        onSelectGrid = { setViewMode(BrowserPreferences.TABS_MODE_GRID) },
                        onSelectList = { setViewMode(BrowserPreferences.TABS_MODE_LIST) },
                    )
                    PocketSheetCloseButton("关闭", close)
                }

                // 2. Main Tab Collection (2-column Grid or compact 1-row List, both with swipe-to-close)
                GlasmioOverscrollHost(Modifier.weight(1f).padding(horizontal = 16.dp)) {
                    if (!isListMode) {
                        LazyVerticalGrid(
                            GridCells.Fixed(2),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            contentPadding = PaddingValues(top = 4.dp, bottom = 14.dp),
                        ) {
                            items(tabCards, key = { it.thumbId }, contentType = { "tab_grid" }) { card ->
                                val tab = tabById[card.thumbId] ?: return@items
                                fun toggle() {
                                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                    picked = if (card.checked) picked - tab else picked + tab
                                }
                                val cardBorderColor = if (card.active || card.checked) {
                                    accent.copy(alpha = if (warm) 0.72f else 0.85f)
                                } else hairline
                                val cardBorderWidth = if (card.active || card.checked) 1.5.dp else 0.5.dp
                                SwipeToCloseContainer(
                                    enabled = !batch,
                                    onDismiss = { closeSingle(tab) },
                                ) {
                                    Column(
                                        Modifier
                                            .clip(gridCardShape)
                                            .background(colors.elevatedBackground)
                                            .border(cardBorderWidth, cardBorderColor, gridCardShape)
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
                                            .padding(6.dp),
                                    ) {
                                        Row(
                                            Modifier.fillMaxWidth().padding(start = 6.dp, end = 2.dp, top = 2.dp, bottom = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            if (card.active) Box(Modifier.size(7.dp).background(accent, CircleShape))
                                            else SfIcon("globe", null, size = 12.5.dp, tint = colors.secondaryContent)
                                            Text(
                                                card.title,
                                                Modifier.weight(1f).padding(horizontal = 6.dp),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 12.5.sp,
                                                color = colors.content,
                                            )
                                            Box(
                                                Modifier
                                                    .size(30.dp)
                                                    .clip(CircleShape)
                                                    .background(if (batch && card.checked) Color.Transparent else colors.groupedBackground.copy(alpha = 0.75f))
                                                    .clickable {
                                                        if (batch) toggle() else closeSingle(tab)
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
                                                .aspectRatio(480f / 720f)
                                                .clip(previewShape)
                                                .background(colors.groupedBackground),
                                        ) {
                                            Preview(a, tab, card.active)
                                        }
                                        if (card.showDomain) {
                                            Text(
                                                card.domain,
                                                Modifier.padding(start = 6.dp, end = 6.dp, top = 5.dp, bottom = 2.dp),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                color = colors.secondaryContent,
                                                fontSize = 11.sp,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    } else {
                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(top = 4.dp, bottom = 14.dp),
                        ) {
                            items(tabCards, key = { it.thumbId }, contentType = { "tab_list" }) { card ->
                                val tab = tabById[card.thumbId] ?: return@items
                                fun toggle() {
                                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                    picked = if (card.checked) picked - tab else picked + tab
                                }
                                val rowBorderColor = if (card.active || card.checked) {
                                    accent.copy(alpha = if (warm) 0.72f else 0.85f)
                                } else hairline
                                val rowBorderWidth = if (card.active || card.checked) 1.5.dp else 0.5.dp
                                SwipeToCloseContainer(
                                    enabled = !batch,
                                    onDismiss = { closeSingle(tab) },
                                ) {
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 58.dp)
                                            .clip(listCardShape)
                                            .background(colors.elevatedBackground)
                                            .border(rowBorderWidth, rowBorderColor, listCardShape)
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
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Box(
                                            Modifier
                                                .size(34.dp)
                                                .clip(ContinuousRoundedRectangle(10.dp))
                                                .background(
                                                    if (card.active) accent.copy(alpha = 0.14f)
                                                    else colors.groupedBackground
                                                ),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (card.active) {
                                                Box(Modifier.size(9.dp).background(accent, CircleShape))
                                            } else {
                                                SfIcon("globe", null, size = 15.dp, tint = colors.secondaryContent)
                                            }
                                        }
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                Text(
                                                    card.title,
                                                    Modifier.weight(1f, fill = false),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    fontWeight = FontWeight.SemiBold,
                                                    fontSize = 14.sp,
                                                    color = colors.content,
                                                )
                                                if (card.active) {
                                                    Text(
                                                        "当前",
                                                        fontSize = 10.5.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = activeBadgeInk,
                                                        modifier = Modifier
                                                            .clip(CircleShape)
                                                            .background(accent.copy(alpha = if (colors.isDark) 0.18f else 0.12f))
                                                            .padding(horizontal = 6.dp, vertical = 1.dp),
                                                    )
                                                }
                                            }
                                            Text(
                                                card.domain.ifBlank { tab.url.orEmpty() },
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                color = colors.secondaryContent,
                                                fontSize = 12.sp,
                                            )
                                        }
                                        Box(
                                            Modifier
                                                .size(32.dp)
                                                .clip(CircleShape)
                                                .background(if (batch && card.checked) Color.Transparent else colors.groupedBackground.copy(alpha = 0.75f))
                                                .clickable {
                                                    if (batch) toggle() else closeSingle(tab)
                                                },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            if (batch) SfIcon(
                                                if (card.checked) "checkmark.circle.fill" else "circle",
                                                if (card.checked) "取消选择" else "选择",
                                                size = 18.dp,
                                                tint = if (card.checked) accent else colors.secondaryContent,
                                            ) else SfIcon("xmark", "关闭标签页", size = 12.5.dp, tint = colors.secondaryContent)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 3. Ergonomic Quark Bottom Thumb Bar: [批量] | [+ 新建] | [关闭其他 / 完成]
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(if (colors.isDark) Color(0xFF141416) else colors.elevatedBackground)
                        .navigationBarsPadding(),
                ) {
                    Box(Modifier.fillMaxWidth().height(0.5.dp).background(hairline))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        // Left thumb action: 批量 / 取消
                        val leftEnabled = batch || tabs.size > 1
                        Box(
                            Modifier
                                .widthIn(min = 76.dp)
                                .height(40.dp)
                                .clip(CircleShape)
                                .alpha(if (leftEnabled) 1f else 0.36f)
                                .clickable(enabled = leftEnabled) {
                                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                    if (batch) finishBatch() else batch = true
                                }
                                .padding(horizontal = 10.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            Text(
                                if (batch) "取消" else "批量",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = colors.content,
                            )
                        }

                        // Center primary CTA: + 新建  or  删除所选 (N)
                        val centerEnabled = if (batch) picked.isNotEmpty() else canCreate
                        val centerBg = if (batch) colors.destructive else ctaBg
                        val centerInk = if (batch) Color.White else ctaInk
                        Row(
                            Modifier
                                .height(40.dp)
                                .clip(CircleShape)
                                .background(centerBg.copy(alpha = if (centerEnabled) 1f else 0.4f))
                                .clickable(enabled = centerEnabled) {
                                    if (batch) deletePicked() else create()
                                }
                                .padding(horizontal = 22.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (batch) {
                                SfIcon("trash", null, size = 14.dp, tint = centerInk)
                                Text(
                                    "删除所选 (${picked.size})",
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = centerInk,
                                )
                            } else {
                                SfIcon("plus", null, size = 14.dp, tint = centerInk)
                                Text(
                                    "新建标签页",
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = centerInk,
                                )
                            }
                        }

                        // Right thumb action: 全选 / 关闭其他 / 完成
                        Box(
                            Modifier
                                .widthIn(min = 76.dp)
                                .height(40.dp)
                                .clip(CircleShape)
                                .clickable {
                                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                    when {
                                        batch -> picked = if (allPicked) emptySet() else tabs.toSet()
                                        tabs.size > 1 -> {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            a.closeTabs(tabs.filterNot { it === a.selected })
                                            refresh()
                                        }
                                        else -> close()
                                    }
                                }
                                .padding(horizontal = 10.dp),
                            contentAlignment = Alignment.CenterEnd,
                        ) {
                            Text(
                                when {
                                    batch -> if (allPicked) "全不选" else "全选"
                                    tabs.size > 1 -> "关闭其他"
                                    else -> "完成"
                                },
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = if (!batch && tabs.size > 1) colors.destructive else colors.content,
                            )
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun TabsModeToggle(
        isListMode: Boolean,
        onSelectGrid: () -> Unit,
        onSelectList: () -> Unit,
    ) {
        val colors = LocalGlassColors.current
        val bg = if (colors.isDark) Color(0xFF242428) else colors.elevatedBackground
        val activeBg = if (colors.isDark) Color(0xFF3A3A40) else colors.groupedBackground
        val activeIconTint = if (colors.isDark) Color(0xFF85C5FF) else colors.accent
        val hairline = if (colors.isDark) Color.White.copy(alpha = 0.08f) else colors.subtleStroke.copy(alpha = 0.6f)
        Row(
            Modifier
                .height(30.dp)
                .clip(CircleShape)
                .background(bg)
                .border(0.5.dp, hairline, CircleShape)
                .padding(2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Box(
                Modifier
                    .size(width = 30.dp, height = 26.dp)
                    .clip(CircleShape)
                    .background(if (!isListMode) activeBg else Color.Transparent)
                    .clickable(role = Role.Tab, onClick = onSelectGrid)
                    .semantics {
                        contentDescription = "宫格视图"
                        selected = !isListMode
                    },
                contentAlignment = Alignment.Center,
            ) {
                SfIcon(
                    "square.grid.2x2",
                    null,
                    size = 13.dp,
                    tint = if (!isListMode) activeIconTint else colors.secondaryContent,
                )
            }
            Box(
                Modifier
                    .size(width = 30.dp, height = 26.dp)
                    .clip(CircleShape)
                    .background(if (isListMode) activeBg else Color.Transparent)
                    .clickable(role = Role.Tab, onClick = onSelectList)
                    .semantics {
                        contentDescription = "列表视图"
                        selected = isListMode
                    },
                contentAlignment = Alignment.Center,
            ) {
                SfIcon(
                    "list.bullet",
                    null,
                    size = 13.dp,
                    tint = if (isListMode) activeIconTint else colors.secondaryContent,
                )
            }
        }
    }

    @Composable
    private fun SwipeToCloseContainer(
        enabled: Boolean,
        onDismiss: () -> Unit,
        content: @Composable () -> Unit,
    ) {
        val offsetX = remember { Animatable(0f) }
        val scope = rememberCoroutineScope()
        val density = LocalDensity.current
        val dismissPx = with(density) { 84.dp.toPx() }
        val fadePx = with(density) { 210.dp.toPx() }
        Box(
            Modifier
                .graphicsLayer {
                    translationX = offsetX.value
                    alpha = (1f - (abs(offsetX.value) / fadePx)).coerceIn(0.35f, 1f)
                }
                .then(
                    if (!enabled) Modifier
                    else Modifier.pointerInput(onDismiss) {
                        detectHorizontalDragGestures(
                            onDragEnd = {
                                if (abs(offsetX.value) >= dismissPx) {
                                    onDismiss()
                                    scope.launch { offsetX.snapTo(0f) }
                                } else {
                                    scope.launch { offsetX.animateTo(0f, spring(dampingRatio = 0.72f, stiffness = 520f)) }
                                }
                            },
                            onDragCancel = {
                                scope.launch { offsetX.animateTo(0f, spring(dampingRatio = 0.72f, stiffness = 520f)) }
                            },
                            onHorizontalDrag = { change, dragAmount ->
                                change.consume()
                                scope.launch {
                                    offsetX.snapTo((offsetX.value + dragAmount).coerceIn(-fadePx, fadePx))
                                }
                            },
                        )
                    }
                )
        ) {
            content()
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
        ) else SfIcon("safari", null, Modifier.align(Alignment.Center), size = 30.dp, tint = LocalGlassColors.current.secondaryContent)
    }
}
