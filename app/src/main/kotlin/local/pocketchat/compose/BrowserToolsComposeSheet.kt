package local.pocketchat

import androidx.compose.animation.AnimatedVisibility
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
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.*

private data class BrowserToolSpec(
    val id: String,
    val icon: String,
    val label: String,
    val active: Boolean = false,
    val status: String? = null,
    val run: () -> Unit,
)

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

    companion object {
        private const val EMPTY_SENTINEL = "_empty"
        private val DEFAULT_PINNED_IDS = listOf(
            "bookmarks", "history", "vault", "adblock",
            "desktop", "find", "downloads", "network",
        )
        private val DEFAULT_SECONDARY_IDS = listOf(
            "cookies", "fingerprint", "dns", "language",
            "zoom", "pull_refresh", "orientation", "pdf",
            "qrcode", "copy_url", "share", "permissions",
            "home_settings",
        )

        /** Browser [···] opens the native in-place GlasmioMenu anchored to the bottom bar. */
        @JvmStatic fun menu(a: BrowserActivity) {
            if (!a.destroyed && !a.isFinishing) a.chrome.openMenu()
        }

        private fun parseIds(raw: String, valid: Set<String>): List<String> {
            val trimmed = raw.trim()
            if (trimmed.isEmpty() || trimmed == EMPTY_SENTINEL) return emptyList()
            return trimmed.split(',')
                .map { it.trim() }
                .filter { it in valid }
                .distinct()
        }

        private fun resolveOrder(
            pinnedRaw: String,
            secondaryRaw: String,
            allIds: List<String>,
        ): Pair<List<String>, List<String>> {
            val valid = allIds.toSet()
            if (pinnedRaw.isBlank() && secondaryRaw.isBlank()) {
                val pinned = DEFAULT_PINNED_IDS.filter { it in valid }
                val rest = allIds.filter { it !in pinned }
                return pinned to rest
            }
            val pinned = parseIds(pinnedRaw, valid)
            val pinnedSet = pinned.toSet()
            val parsedSecondary = parseIds(secondaryRaw, valid).filter { it !in pinnedSet }
            val seen = (pinned + parsedSecondary).toSet()
            val missing = allIds.filter { it !in seen }
            return pinned to (parsedSecondary + missing)
        }

        private fun encodeIds(ids: List<String>): String =
            if (ids.isEmpty()) EMPTY_SENTINEL else ids.joinToString(",")
    }

    fun show(actions: BrowserActionsUi) {
        val tab = a.selected ?: return
        val url = tab.url.orEmpty()
        val slot = Profiles.slot(a)
        val zoom = a.zoomPercent()
        val catalog = listOf(
            BrowserToolSpec("bookmarks", "bookmark", "书签") { a.showLibrary("bookmarks", "书签") },
            BrowserToolSpec("history", "clock", "历史记录") { a.showLibrary("history", "历史记录") },
            BrowserToolSpec("vault", "key", "密码 / 2FA", run = a::showVaultSheet),
            BrowserToolSpec("adblock", if (a.adBlockEnabled) "shield.fill" else "shield", "广告拦截", a.adBlockEnabled,
                if (a.adBlockEnabled) "已开" else null, a::showAdBlockSheet),
            BrowserToolSpec("desktop", "desktopcomputer", "桌面版", tab.desktop,
                if (tab.desktop) "已开" else null) { a.requestFingerprintDesktop(!tab.desktop) },
            BrowserToolSpec("find", "magnifyingglass", "页内查找", run = a.chrome::showFind),
            BrowserToolSpec("downloads", "arrow.down.circle", "下载中心") { a.files.showDownloads() },
            BrowserToolSpec("network", "network", "网络配置", run = a::openNetworkSettings),
            BrowserToolSpec("cookies", "cylinder.split.1x2", "Cookie", run = a::showCookieSheet),
            BrowserToolSpec("fingerprint", "touchid", "指纹自检", run = a::showFingerprintSettings),
            BrowserToolSpec("dns", "shield.checkered", "DNS 泄漏", run = a::showDnsLeakSheet),
            BrowserToolSpec("language", "translate", "页面语言", run = a::showLanguageSheet),
            BrowserToolSpec("zoom", "textformat.size", "网页缩放", zoom != 100, "$zoom%", a::showZoomSheet),
            BrowserToolSpec("pull_refresh", "arrow.clockwise", "下拉刷新", a.pullToRefreshEnabled,
                if (a.pullToRefreshEnabled) "已开" else null, a::togglePullToRefresh),
            BrowserToolSpec("orientation", "rotate.right", "屏幕方向", run = a::showOrientationSheet),
            BrowserToolSpec("pdf", "document", "导出 PDF", run = actions::exportPagePdf),
            BrowserToolSpec("qrcode", "qrcode", "扫一扫", run = actions::openQrScanner),
            BrowserToolSpec("copy_url", "doc.on.doc", "复制网址") { copyBrowserText(a, "网址", url) },
            BrowserToolSpec("share", "square.and.arrow.up", "分享网址", run = actions::share),
            BrowserToolSpec("permissions", "lock", "网站权限", run = a::sitePermissions),
            BrowserToolSpec("home_settings", "house", "主页设置") { BrowserSettingsUi.show(a, a::onHomePreferenceChanged) },
        )
        val byId = catalog.associateBy { it.id }
        val allIds = (DEFAULT_PINNED_IDS + DEFAULT_SECONDARY_IDS).filter { it in byId }
        val initialOrder = resolveOrder(
            BrowserPreferences.toolsPinnedRaw(a),
            BrowserPreferences.toolsSecondaryRaw(a),
            allIds,
        )

        closePanel = PocketGlasmioDialogs.sheet(a, "网页工具", Runnable {
            if (a.toolsPanel?.panel === this) a.toolsPanel = null
        }, fitContent = true) { close ->
            val colors = LocalGlassColors.current
            val haptics = LocalHapticFeedback.current
            val warm = AppAppearance.warm()
            val dark = colors.isDark
            var bookmarked by remember { mutableStateOf(url.isNotEmpty() && a.library.bookmarked(url)) }
            var pinnedIds by remember { mutableStateOf(initialOrder.first) }
            var secondaryIds by remember { mutableStateOf(initialOrder.second) }
            var moreExpanded by remember { mutableStateOf(false) }
            var editing by remember { mutableStateOf(false) }

            fun persistOrder(nextPinned: List<String>, nextSecondary: List<String>) {
                pinnedIds = nextPinned
                secondaryIds = nextSecondary
                BrowserPreferences.saveToolsOrder(a, encodeIds(nextPinned), encodeIds(nextSecondary))
            }

            fun moveWithin(list: List<String>, index: Int, delta: Int): List<String> {
                val target = index + delta
                if (index !in list.indices || target !in list.indices) return list
                val copy = list.toMutableList()
                val item = copy.removeAt(index)
                copy.add(target, item)
                return copy
            }

            val pinnedTools = remember(pinnedIds) { pinnedIds.mapNotNull { byId[it] } }
            val secondaryTools = remember(secondaryIds) { secondaryIds.mapNotNull { byId[it] } }
            val hairline = if (dark) Color.White.copy(alpha = 0.08f) else colors.subtleStroke.copy(alpha = 0.55f)
            val cardShape = remember { ContinuousRoundedRectangle(15.dp) }
            val pillCtaBg = when {
                warm -> Color(0xFF8C4918)
                dark -> Color(0xFF0068D9)
                else -> colors.accent
            }
            val pillCtaInk = if (warm) Color(0xFFFFFDF9) else Color.White

            GlasmioSheetScrollColumn(spacing = 12.dp, extraBottom = 36.dp) {
                // 1. Compact Environment & Network Card
                PocketSheetCard(Modifier.fillMaxWidth(), onClick = { close(); EnvironmentSwitcherUi.show(a) }) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BrowserEmblem(slot, 28, circular = true)
                        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                            Text(
                                Profiles.display(a, slot),
                                style = IosTypography.subheadline,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.content,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            a.chrome.Telemetry(alignment = Alignment.Start)
                        }
                        Text(
                            "切换",
                            color = colors.accent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        SfIcon("chevron.right", null, Modifier.padding(start = 3.dp), size = 11.dp, tint = colors.accent)
                    }
                }

                // 2. 4-Action Quick Nav Row: 后退 / 前进 / 刷新 / 收藏
                QuickNavRow(
                    bookmarked = bookmarked,
                    canBookmark = url.isNotEmpty(),
                    onToggleBookmark = {
                        if (url.isNotEmpty()) {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            if (a.library.bookmarked(url)) a.library.remove("bookmarks", url)
                            else a.library.remember("bookmarks", url, tab.title, 100)
                            bookmarked = a.library.bookmarked(url)
                            a.message(if (bookmarked) "已收藏此页" else "已取消收藏")
                        }
                    },
                    close = close,
                )

                // 3. Header row with 自定义 / 完成 & 恢复默认
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        if (editing) "自定义工具顺序" else "常用工具",
                        style = PocketType.sectionTitle,
                        color = colors.secondaryContent,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (editing) {
                            Row(
                                Modifier
                                    .height(28.dp)
                                    .clip(CircleShape)
                                    .background(colors.elevatedBackground)
                                    .border(0.5.dp, hairline, CircleShape)
                                    .clickable {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        BrowserPreferences.resetToolsOrder(a)
                                        pinnedIds = DEFAULT_PINNED_IDS.filter { it in byId }
                                        secondaryIds = DEFAULT_SECONDARY_IDS.filter { it in byId }
                                        a.message("已恢复默认工具布局")
                                    }
                                    .padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                SfIcon("arrow.counterclockwise", null, size = 11.dp, tint = colors.secondaryContent)
                                Text("恢复默认", fontSize = 12.sp, fontWeight = FontWeight.Medium, color = colors.secondaryContent)
                            }
                        }
                        Box(
                            Modifier
                                .height(28.dp)
                                .clip(CircleShape)
                                .background(if (editing) pillCtaBg else colors.elevatedBackground)
                                .border(0.5.dp, if (editing) Color.Transparent else hairline, CircleShape)
                                .clickable {
                                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                    editing = !editing
                                }
                                .padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                if (editing) "完成" else "自定义",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (editing) pillCtaInk else colors.accent,
                            )
                        }
                    }
                }

                if (!editing) {
                    // Normal Mode: compact frameless 4-column Quark grid + collapsible 更多工具
                    if (pinnedTools.isNotEmpty()) {
                        FramelessToolGrid(pinnedTools, close)
                    } else {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .clip(cardShape)
                                .background(colors.elevatedBackground)
                                .border(0.5.dp, hairline, cardShape)
                                .padding(horizontal = 14.dp, vertical = 14.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "首屏工具已清空，点击右上角「自定义」可随时置顶",
                                fontSize = 12.5.sp,
                                color = colors.secondaryContent,
                            )
                        }
                    }

                    if (secondaryTools.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .height(40.dp)
                                    .clip(cardShape)
                                    .background(colors.elevatedBackground)
                                    .border(0.5.dp, hairline, cardShape)
                                    .clickable {
                                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                        moreExpanded = !moreExpanded
                                    }
                                    .padding(horizontal = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        "更多工具",
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = colors.content,
                                    )
                                    Text(
                                        "${secondaryTools.size}",
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = colors.secondaryContent,
                                    )
                                }
                                SfIcon(
                                    if (moreExpanded) "chevron.up" else "chevron.down",
                                    if (moreExpanded) "收起更多工具" else "展开更多工具",
                                    size = 13.dp,
                                    tint = colors.secondaryContent,
                                )
                            }
                            AnimatedVisibility(visible = moreExpanded) {
                                FramelessToolGrid(secondaryTools, close)
                            }
                        }
                    }
                } else {
                    // Zero-Restriction Edit Mode: free pin/unpin + ↑/↓ reorder across all 21 tools
                    Text(
                        "自由置顶、移除或上下调整任意工具顺序，无槽位数量限制。",
                        fontSize = 12.sp,
                        color = colors.secondaryContent,
                        modifier = Modifier.padding(horizontal = 2.dp),
                    )
                    CustomizeToolSection(
                        title = "首屏常用 (${pinnedTools.size})",
                        items = pinnedTools,
                        isPinnedSection = true,
                        onMoveUp = { idx ->
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            persistOrder(moveWithin(pinnedIds, idx, -1), secondaryIds)
                        },
                        onMoveDown = { idx ->
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            persistOrder(moveWithin(pinnedIds, idx, 1), secondaryIds)
                        },
                        onTogglePin = { id ->
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            persistOrder(pinnedIds - id, listOf(id) + secondaryIds)
                        },
                    )
                    CustomizeToolSection(
                        title = "更多工具 (${secondaryTools.size})",
                        items = secondaryTools,
                        isPinnedSection = false,
                        onMoveUp = { idx ->
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            persistOrder(pinnedIds, moveWithin(secondaryIds, idx, -1))
                        },
                        onMoveDown = { idx ->
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            persistOrder(pinnedIds, moveWithin(secondaryIds, idx, 1))
                        },
                        onTogglePin = { id ->
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            persistOrder(pinnedIds + id, secondaryIds - id)
                        },
                    )
                }
            }
        }
        a.updateChrome()
    }

    @Composable
    private fun QuickNavRow(
        bookmarked: Boolean,
        canBookmark: Boolean,
        onToggleBookmark: () -> Unit,
        close: () -> Unit,
    ) {
        val colors = LocalGlassColors.current
        val haptics = LocalHapticFeedback.current
        val dark = colors.isDark
        val warm = AppAppearance.warm()
        val hairline = if (dark) Color.White.copy(alpha = 0.08f) else colors.subtleStroke.copy(alpha = 0.55f)
        val starTint = if (bookmarked) (if (warm) Color(0xFFB86B14) else Color(0xFFFF9F0A)) else colors.content
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            @Composable
            fun NavPill(
                icon: String,
                label: String,
                enabled: Boolean = true,
                tint: Color = colors.content,
                action: () -> Unit,
            ) {
                Row(
                    Modifier
                        .weight(1f)
                        .height(40.dp)
                        .clip(CircleShape)
                        .background(colors.elevatedBackground)
                        .border(0.5.dp, hairline, CircleShape)
                        .alpha(if (enabled) 1f else 0.36f)
                        .clickable(enabled = enabled, onClick = action)
                        .padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SfIcon(icon, null, size = 14.dp, tint = tint)
                    Text(
                        label,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (bookmarked && tint != colors.content) tint else colors.content,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            NavPill("chevron.left", "后退", canBack) {
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                close(); a.history(-1)
            }
            NavPill("chevron.right", "前进", canForward) {
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                close(); a.history(1)
            }
            NavPill(if (busy) "xmark" else "arrow.clockwise", if (busy) "停止" else "刷新") {
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                close(); a.reloadOrStop()
            }
            NavPill(
                icon = if (bookmarked) "star.fill" else "star",
                label = if (bookmarked) "已藏" else "收藏",
                enabled = canBookmark,
                tint = starTint,
                action = onToggleBookmark,
            )
        }
    }

    @Composable
    private fun FramelessToolGrid(items: List<BrowserToolSpec>, close: () -> Unit) {
        val colors = LocalGlassColors.current
        val haptics = LocalHapticFeedback.current
        val dark = colors.isDark
        val fontScale = LocalDensity.current.fontScale.coerceIn(1f, 1.35f)
        val tileHeight = (74f + (fontScale - 1f) * 28f).dp
        val tileShape = remember { ContinuousRoundedRectangle(14.dp) }
        val idleWellBg = if (dark) Color(0xFF252529) else colors.elevatedBackground
        val idleWellBorder = if (dark) Color.White.copy(alpha = 0.08f) else colors.subtleStroke.copy(alpha = 0.5f)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items.chunked(4).forEach { rowItems ->
                Row(Modifier.fillMaxWidth().height(tileHeight), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    rowItems.forEach { tool ->
                        val wellBg = if (tool.active) colors.accent else idleWellBg
                        val iconTint = if (tool.active) Color.White else colors.content
                        Column(
                            Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(tileShape)
                                .clickable {
                                    haptics.performHapticFeedback(
                                        if (tool.status != null) HapticFeedbackType.TextHandleMove
                                        else HapticFeedbackType.SegmentTick
                                    )
                                    close()
                                    tool.run()
                                }
                                .padding(top = 4.dp, bottom = 2.dp, start = 2.dp, end = 2.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Top,
                        ) {
                            Box(
                                Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(wellBg)
                                    .then(
                                        if (tool.active) Modifier
                                        else Modifier.border(0.5.dp, idleWellBorder, CircleShape)
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                SfIcon(tool.icon, null, size = 19.dp, tint = iconTint)
                            }
                            Text(
                                tool.label,
                                Modifier.padding(top = 5.dp),
                                fontSize = 11.5.sp,
                                lineHeight = 14.sp,
                                fontWeight = if (tool.active) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (tool.active) colors.accent else colors.content,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    repeat(4 - rowItems.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }

    @Composable
    private fun CustomizeToolSection(
        title: String,
        items: List<BrowserToolSpec>,
        isPinnedSection: Boolean,
        onMoveUp: (Int) -> Unit,
        onMoveDown: (Int) -> Unit,
        onTogglePin: (String) -> Unit,
    ) {
        val colors = LocalGlassColors.current
        val dark = colors.isDark
        val warm = AppAppearance.warm()
        val hairline = if (dark) Color.White.copy(alpha = 0.08f) else colors.subtleStroke.copy(alpha = 0.55f)
        val groupShape = remember { ContinuousRoundedRectangle(16.dp) }
        val wellBg = if (dark) Color(0xFF2B2B30) else colors.groupedBackground
        val unpinBg = when {
            dark -> Color(0xFF341C1C)
            warm -> Color(0xFFF9EBE7)
            else -> Color(0xFFFDECEB)
        }
        val unpinInk = when {
            dark -> Color(0xFFFF6961)
            warm -> Color(0xFFB41E17)
            else -> Color(0xFFC41C14)
        }
        val pinBg = if (dark) Color(0xFF1A2939) else colors.accent.copy(alpha = 0.12f)
        val pinInk = if (dark) Color(0xFF5EB0FF) else colors.accent
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                title,
                style = PocketType.sectionTitle,
                color = colors.secondaryContent,
                modifier = Modifier.padding(horizontal = 2.dp),
            )
            if (items.isEmpty()) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(groupShape)
                        .background(colors.elevatedBackground)
                        .border(0.5.dp, hairline, groupShape)
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("暂无项目", fontSize = 12.5.sp, color = colors.secondaryContent)
                }
            } else {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(groupShape)
                        .background(colors.elevatedBackground)
                        .border(0.5.dp, hairline, groupShape),
                ) {
                    items.forEachIndexed { idx, tool ->
                        if (idx > 0) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(start = 52.dp)
                                    .height(0.5.dp)
                                    .background(colors.separator.copy(alpha = 0.55f))
                            )
                        }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 11.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(9.dp),
                        ) {
                            Box(
                                Modifier.size(30.dp).background(wellBg, CircleShape),
                                contentAlignment = Alignment.Center,
                            ) {
                                SfIcon(tool.icon, null, size = 14.dp, tint = colors.content)
                            }
                            Text(
                                tool.label,
                                Modifier.weight(1f),
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = colors.content,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                val canUp = idx > 0
                                val canDown = idx < items.lastIndex
                                Box(
                                    Modifier
                                        .size(32.dp)
                                        .clip(CircleShape)
                                        .background(wellBg)
                                        .alpha(if (canUp) 1f else 0.32f)
                                        .clickable(enabled = canUp) { onMoveUp(idx) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    SfIcon("arrow.up", "上移", size = 13.dp, tint = colors.content)
                                }
                                Box(
                                    Modifier
                                        .size(32.dp)
                                        .clip(CircleShape)
                                        .background(wellBg)
                                        .alpha(if (canDown) 1f else 0.32f)
                                        .clickable(enabled = canDown) { onMoveDown(idx) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    SfIcon("arrow.down", "下移", size = 13.dp, tint = colors.content)
                                }
                                Row(
                                    Modifier
                                        .height(32.dp)
                                        .clip(CircleShape)
                                        .background(if (isPinnedSection) unpinBg else pinBg)
                                        .clickable { onTogglePin(tool.id) }
                                        .padding(horizontal = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    SfIcon(
                                        if (isPinnedSection) "minus.circle.fill" else "plus.circle.fill",
                                        null,
                                        size = 12.5.dp,
                                        tint = if (isPinnedSection) unpinInk else pinInk,
                                    )
                                    Text(
                                        if (isPinnedSection) "移出" else "置顶",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (isPinnedSection) unpinInk else pinInk,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
