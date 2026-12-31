package local.pocketchat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.capsule.ContinuousRoundedRectangle
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.scaffold.GlasmioProgressIndicator
import io.github.neoruaa.glasmio.ui.*
import java.util.Collections
import java.util.Random
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import org.json.JSONObject

private const val REGION_FAVORITES = "_favorites"

// Persist taps in order, even when the sheet is closed immediately. A reopened sheet reads
// on this same queue. Jobs capture the application context and values only.
private val nodeSettingsQueue = Dispatchers.IO.limitedParallelism(1)
private val nodeSettingsWrites = CoroutineScope(SupervisorJob() + nodeSettingsQueue)

@Immutable
private data class NetworkNodeRowUi(
    val rawName: String,
    val displayName: String,
    val subtitle: String?,
    val protocolTag: String,
    val regionCode: String,
    val flag: String,
    val badge: String,
    val badgeTone: StatusTone,
    val latencyKey: Int,
)

private fun shortProtocolTag(raw: String): String = when (raw.trim().uppercase()) {
    "SHADOWSOCKS", "SS" -> "SS"
    "SHADOWSOCKSR", "SSR" -> "SSR"
    "HYSTERIA2", "HY2" -> "HY2"
    "HYSTERIA" -> "HY"
    "WIREGUARD", "WG" -> "WG"
    "ANYTLS" -> "ANYTLS"
    "SOCKS5", "SOCKS" -> "SOCKS5"
    else -> raw.trim().uppercase().take(7)
}

@Immutable
private class NodeResults(rows: List<NetworkNodeRowUi>, val favoriteCount: Int) {
    val rows: List<NetworkNodeRowUi> = Collections.unmodifiableList(rows)
}

@Immutable
private class NodeIndex(
    names: List<String>,
    samples: JSONObject,
    detail: (String) -> String,
    protocol: ((String) -> String)?,
    showProtocolAsBadge: Boolean,
) {
    // All metadata is copied from the read-only subscription and sample snapshots once.
    private val rows = names.map { name ->
        val sample = samples.optJSONObject(name)
        val count = sample?.optInt("samples") ?: 0
        val delay = sample?.optInt("delay", -1) ?: -1
        val code = NetworkCountryHint.code(name)
        val tag = shortProtocolTag(protocol?.invoke(name).orEmpty())
        NetworkNodeRowUi(
            rawName = name,
            displayName = NetworkWorkspaceUi.nodeName(name),
            subtitle = detail(name).ifBlank { null },
            protocolTag = tag,
            regionCode = code,
            flag = if (code.isNotBlank()) networkFlag(code).trim() else "",
            badge = if (showProtocolAsBadge && count <= 0 && delay <= 0) tag.ifBlank { "未测" }
                else EntryLatencyPolicy.badgeText(count, delay),
            badgeTone = when (EntryLatencyPolicy.badgeTone(count, delay)) {
                EntryLatencyPolicy.TONE_GREEN -> StatusTone.POSITIVE
                EntryLatencyPolicy.TONE_AMBER -> StatusTone.WARNING
                EntryLatencyPolicy.TONE_RED -> StatusTone.DANGER
                else -> StatusTone.NEUTRAL
            },
            latencyKey = when {
                count == 0 -> Int.MAX_VALUE - 1
                delay > 0 -> delay
                else -> Int.MAX_VALUE
            },
        )
    }
    val regions: List<String> = Collections.unmodifiableList(
        rows.mapNotNull { it.regionCode.takeIf(String::isNotBlank) }.distinct().sorted()
    )

    fun filter(query: String, region: String, byLatency: Boolean, favorites: Set<String>): NodeResults {
        var count = 0
        val pinned = ArrayList<NetworkNodeRowUi>()
        val rest = ArrayList<NetworkNodeRowUi>()
        for (row in rows) {
            val favorite = row.rawName in favorites
            if (favorite) count++
            if (region == REGION_FAVORITES && !favorite) continue
            if (region.isNotEmpty() && region != REGION_FAVORITES && row.regionCode != region) continue
            if (query.isNotEmpty() && !row.rawName.contains(query, true) && !row.regionCode.contains(query, true)) continue
            (if (favorite) pinned else rest).add(row)
        }
        if (byLatency) {
            pinned.sortBy { it.latencyKey }
            rest.sortBy { it.latencyKey }
        }
        return NodeResults(if (pinned.isEmpty()) rest else pinned.apply { addAll(rest) }, count)
    }
}

/** FlClash/CMFA/Shadowrocket-grade node selector: 2-column grid + list toggle, favorites, colored latency pills. */
@Composable
internal fun NetworkNodeList(
    names: List<String>,
    samples: JSONObject,
    enabled: Boolean,
    chosen: (String) -> Boolean,
    select: (String) -> Unit,
    detail: (String) -> String = { "" },
    share: ((String) -> Unit)? = null,
    protocol: ((String) -> String)? = null,
    showProtocolAsBadge: Boolean = false,
    favScope: String = "",
    onScanAll: (() -> Unit)? = null,
    onScanFastest: (() -> Unit)? = null,
    scanBusy: Boolean = false,
    controls: @Composable () -> Unit = {},
) {
    val context = Profiles.global(LocalContext.current)
    var query by remember { mutableStateOf(TextFieldValue()) }
    var debouncedQuery by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        snapshotFlow { query.text.trim() }.collectLatest {
            if (it.isNotEmpty()) delay(50L)
            debouncedQuery = it
        }
    }
    var active by remember { mutableStateOf(false) }
    var region by remember { mutableStateOf("") }
    var latencySort by remember { mutableStateOf(false) }
    var viewMode by remember(context, favScope) { mutableStateOf<String?>(null) }
    var favorites by remember(context, favScope) { mutableStateOf(emptySet<String>()) }
    LaunchedEffect(context, favScope) {
        val (mode, saved) = withContext(nodeSettingsQueue) {
            AppSettings.networkNodeViewMode(context) to AppSettings.favoriteNodes(context, favScope).toSet()
        }
        favorites = saved
        viewMode = mode
    }
    var index by remember(names, favScope) { mutableStateOf<NodeIndex?>(null) }
    LaunchedEffect(names, favScope, samples, detail, protocol, showProtocolAsBadge) {
        index = withContext(Dispatchers.Default) { NodeIndex(names, samples, detail, protocol, showProtocolAsBadge) }
    }
    val source = index
    // No preference mutation is admitted until the first ordered read completes.
    if (viewMode == null || source == null) {
        GlasmioProgressIndicator(Modifier.padding(16.dp))
        return
    }

    val focus = LocalFocusManager.current
    val haptics = LocalHapticFeedback.current
    val colors = LocalGlassColors.current
    val dark = colors.isDark
    val warm = AppAppearance.warm()

    fun clearSearch() { focus.clearFocus(); active = false }
    fun setMode(next: String) {
        if (viewMode == next) return
        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        viewMode = next
        nodeSettingsWrites.launch { AppSettings.setNetworkNodeViewMode(context, next) }
    }
    fun toggleFavorite(rawName: String) {
        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        val add = rawName !in favorites
        favorites = if (add) favorites + rawName else favorites - rawName
        if (favScope.isNotBlank()) nodeSettingsWrites.launch {
            val current = AppSettings.favoriteNodes(context, favScope)
            if (add) current.add(rawName) else current.remove(rawName)
            AppSettings.saveFavoriteNodes(context, favScope, current)
        }
    }

    val grouped = source.regions
    val filterText = debouncedQuery
    val filterRegion = region
    val sort = latencySort
    val pinned = favorites
    var results by remember { mutableStateOf<NodeResults?>(null) }
    LaunchedEffect(source, filterText, filterRegion, sort, pinned) {
        results = withContext(Dispatchers.Default) { source.filter(filterText, filterRegion, sort, pinned) }
    }
    val filtered = results
    val rows = filtered?.rows.orEmpty()
    val favCount = filtered?.favoriteCount ?: 0
    val isListMode = viewMode == AppSettings.NODE_VIEW_LIST
    val sheetPadding = LocalGlasmioSheetContentPadding.current
    val listState = rememberLazyListState()
    NodeScrollEdge(listState)

    val starGold = if (dark) Color(0xFFFFB340) else if (warm) Color(0xFFB86B14) else Color(0xFFD97706)
    val searchColors = if (!dark && !warm) {
        colors.copy(secondaryContent = Color(0xFF525258), tertiaryContent = Color(0xFF5C5C62))
    } else colors
    val unselectedStarTint = if (!dark && !warm) Color(0xFF5C5C62) else colors.secondaryContent
    val protocolTagInk = if (!dark && !warm) Color(0xFF525258) else colors.secondaryContent
    val chipBg = if (dark) Color(0xFF252529) else colors.elevatedBackground
    val hairline = if (dark) Color.White.copy(alpha = 0.08f) else colors.subtleStroke.copy(alpha = 0.55f)
    val cardShape = remember { ContinuousRoundedRectangle(15.dp) }
    val tagShape = remember { ContinuousRoundedRectangle(6.dp) }

    LazyColumn(
        Modifier.fillMaxWidth(),
        state = listState,
        contentPadding = PaddingValues(
            top = sheetPadding.calculateTopPadding() + 8.dp,
            bottom = 14.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 1. Search Bar + Persisted 宫格 | 列表 Toggle
        item("search_bar", contentType = "search") {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CompositionLocalProvider(LocalGlassColors provides searchColors) {
                    GlasmioSearchBar(
                        query = query,
                        onQueryChange = { query = it },
                        active = active,
                        onActiveChange = { active = it },
                        onClose = ::clearSearch,
                        onSearch = { clearSearch() },
                        placeholder = "搜索节点或地区",
                        closeContentDescription = "关闭搜索",
                        modifier = Modifier.weight(1f),
                    )
                }
                NodeViewModeToggle(
                    isListMode = isListMode,
                    onGrid = { setMode(AppSettings.NODE_VIEW_GRID) },
                    onList = { setMode(AppSettings.NODE_VIEW_LIST) },
                )
            }
        }

        // 2. Clean FlClash Action Bar: 全部测速 | 按延迟排序 | 自动选最快
        item("action_bar", contentType = "action_bar") {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onScanAll != null) {
                    FlClashAction("speedometer", "全部测速", actionEnabled = enabled && !scanBusy, onClick = onScanAll)
                }
                FlClashAction(
                    icon = "arrow.up.arrow.down",
                    label = if (latencySort) "延迟优先" else "按延迟排序",
                    highlighted = latencySort,
                    actionEnabled = enabled,
                ) { latencySort = !latencySort }
                if (onScanFastest != null) {
                    FlClashAction("bolt.fill", "自动选最快", actionEnabled = enabled && !scanBusy, onClick = onScanFastest)
                }
            }
        }

        // 3. Region + ★ 收藏 Filter Strip (full edge-to-edge scroll viewport)
        item("region_filters", contentType = "filters") {
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilterChip("全部 (${names.size})", region == "") { region = "" }
                FilterChip(
                    label = if (favCount > 0) "收藏 ($favCount)" else "收藏",
                    isSelected = region == REGION_FAVORITES,
                    starIcon = true,
                ) { region = REGION_FAVORITES }
                grouped.forEach { code ->
                    key(code) { FilterChip(networkFlag(code) + code, region == code) { region = code } }
                }
            }
        }

        // 4. Optional Picker Mode Controls
        item("controls", contentType = "controls") {
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { controls() }
        }

        if (filtered == null) {
            item("loading", contentType = "loading") { GlasmioProgressIndicator(Modifier.padding(16.dp)) }
        } else if (rows.isEmpty()) {
            item("empty", contentType = "empty") {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .clip(cardShape)
                        .background(chipBg)
                        .border(0.5.dp, hairline, cardShape)
                        .padding(vertical = 22.dp, horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (region == REGION_FAVORITES) "暂无收藏节点，点节点卡片右上角星标即可置顶收藏"
                        else "没有匹配的节点",
                        style = PocketType.rowSubtitle,
                        color = colors.secondaryContent,
                    )
                }
            }
        } else if (!isListMode) {
            // 2-Column FlClash Compact Card Grid
            items((rows.size + 1) / 2, key = { "grid:" + rows[it * 2].rawName }, contentType = { "node_grid_row" }) { pairIndex ->
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    for (i in pairIndex * 2 until minOf(rows.size, pairIndex * 2 + 2)) {
                        val row = rows[i]
                        val isChosen by remember(row.rawName, chosen) { derivedStateOf { chosen(row.rawName) } }
                        val isFavorite = row.rawName in pinned
                        val selectedBorder = if (dark) Color(0xFF5EB0FF) else colors.accent
                        val cardBg = when {
                            isChosen && dark -> Color(0xFF182433)
                            isChosen && warm -> Color(0xFFF6EDE2)
                            isChosen -> Color(0xFFEFF6FF)
                            else -> colors.elevatedBackground
                        }
                        val tagBg = if (dark) Color(0xFF2B2B30) else colors.groupedBackground
                        Column(
                            Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clip(cardShape)
                                .background(cardBg)
                                .border(
                                    width = if (isChosen) 1.5.dp else 0.5.dp,
                                    color = if (isChosen) selectedBorder else hairline,
                                    shape = cardShape,
                                )
                                .clickable(enabled = enabled) {
                                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                    select(row.rawName)
                                }
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            // Card Top Bar: Flag + Protocol Tag + Favorite Star
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                if (row.flag.isNotBlank()) {
                                    Text(row.flag, fontSize = 15.sp)
                                } else {
                                    SfIcon("globe", null, size = 13.dp, tint = colors.secondaryContent)
                                }
                                if (row.protocolTag.isNotBlank()) {
                                    Text(
                                        row.protocolTag,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = protocolTagInk,
                                        modifier = Modifier
                                            .clip(tagShape)
                                            .background(tagBg)
                                            .padding(horizontal = 5.dp, vertical = 2.dp),
                                        maxLines = 1,
                                    )
                                }
                                Spacer(Modifier.weight(1f))
                                Box(
                                    Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .clickable(role = Role.Button) { toggleFavorite(row.rawName) }
                                        .semantics {
                                            contentDescription = if (isFavorite) "取消收藏 ${row.displayName}" else "收藏 ${row.displayName}"
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    SfIcon(
                                        if (isFavorite) "star.fill" else "star",
                                        null,
                                        size = 14.dp,
                                        tint = if (isFavorite) starGold else unselectedStarTint,
                                    )
                                }
                            }

                            // Card Body: Clean 2-Line Node Name
                            Text(
                                row.displayName,
                                Modifier.padding(top = 6.dp, bottom = 8.dp),
                                fontSize = 13.5.sp,
                                lineHeight = 18.sp,
                                fontWeight = if (isChosen) FontWeight.SemiBold else FontWeight.Medium,
                                color = colors.content,
                                minLines = 2,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )

                            // Card Footer: Color-Coded Latency Pill + Checkmark
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                SemanticStatusPill(
                                    label = row.badge,
                                    tone = row.badgeTone,
                                    enabled = enabled,
                                )
                                if (isChosen) {
                                    SfIcon(
                                        "checkmark.circle.fill",
                                        "已选择",
                                        size = 17.dp,
                                        tint = if (dark) Color(0xFF5EB0FF) else colors.accent,
                                    )
                                }
                            }
                        }
                    }
                    if (pairIndex * 2 + 1 >= rows.size) Spacer(Modifier.weight(1f))
                }
            }
        } else {
            // Compact 1-Row List View Mode
            items(rows, key = { "list:" + it.rawName }, contentType = { "node_list_row" }) { row ->
                val isChosen by remember(row.rawName, chosen) { derivedStateOf { chosen(row.rawName) } }
                val isFavorite = row.rawName in pinned
                val selectedBorder = if (dark) Color(0xFF5EB0FF) else colors.accent
                val rowBg = when {
                    isChosen && dark -> Color(0xFF182433)
                    isChosen && warm -> Color(0xFFF6EDE2)
                    isChosen -> Color(0xFFEFF6FF)
                    else -> colors.elevatedBackground
                }
                val tagBg = if (dark) Color(0xFF2B2B30) else colors.groupedBackground
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .clip(cardShape)
                        .background(rowBg)
                        .border(
                            width = if (isChosen) 1.5.dp else 0.5.dp,
                            color = if (isChosen) selectedBorder else hairline,
                            shape = cardShape,
                        )
                        .clickable(enabled = enabled) {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            select(row.rawName)
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                ) {
                    when {
                        isChosen -> SfIcon("checkmark.circle.fill", "已选择", size = 18.dp, tint = selectedBorder)
                        row.flag.isNotBlank() -> Text(row.flag, fontSize = 16.sp)
                        else -> SfIcon("globe", null, size = 15.dp, tint = colors.secondaryContent)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            row.displayName,
                            fontSize = 14.sp,
                            fontWeight = if (isChosen) FontWeight.SemiBold else FontWeight.Medium,
                            color = colors.content,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (row.protocolTag.isNotBlank()) {
                                Text(
                                    row.protocolTag,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = protocolTagInk,
                                    modifier = Modifier
                                        .clip(tagShape)
                                        .background(tagBg)
                                        .padding(horizontal = 5.dp, vertical = 1.dp),
                                )
                            }
                            if (!row.subtitle.isNullOrBlank()) {
                                Text(
                                    row.subtitle,
                                    fontSize = 11.5.sp,
                                    color = colors.secondaryContent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    SemanticStatusPill(label = row.badge, tone = row.badgeTone, enabled = enabled)
                    Box(
                        Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .clickable(role = Role.Button) { toggleFavorite(row.rawName) }
                            .semantics {
                                contentDescription = if (isFavorite) "取消收藏 ${row.displayName}" else "收藏 ${row.displayName}"
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        SfIcon(
                            if (isFavorite) "star.fill" else "star",
                            null,
                            size = 15.dp,
                            tint = if (isFavorite) starGold else unselectedStarTint,
                        )
                    }
                    if (share != null) {
                        Box(
                            Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .clickable(role = Role.Button) { share(row.rawName) }
                                .semantics { contentDescription = "分享节点" },
                            contentAlignment = Alignment.Center,
                        ) {
                            SfIcon("square.and.arrow.up", null, size = 14.dp, tint = colors.secondaryContent)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.FlClashAction(
    icon: String,
    label: String,
    highlighted: Boolean = false,
    actionEnabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = LocalGlassColors.current
    val haptics = LocalHapticFeedback.current
    val dark = colors.isDark
    val chipBg = if (dark) Color(0xFF252529) else colors.elevatedBackground
    val hairline = if (dark) Color.White.copy(alpha = 0.08f) else colors.subtleStroke.copy(alpha = 0.55f)
    val (activeChipBg, activeChipInk) = pocketPrimaryCtaColors()
    Row(
        Modifier
            .weight(1f)
            .height(36.dp)
            .clip(CircleShape)
            .background(if (highlighted) activeChipBg else chipBg)
            .border(0.5.dp, if (highlighted) Color.Transparent else hairline, CircleShape)
            .alpha(if (actionEnabled) 1f else 0.45f)
            .clickable(enabled = actionEnabled, role = Role.Button) {
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                onClick()
            }
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
    ) {
        SfIcon(icon, null, size = 13.dp, tint = if (highlighted) activeChipInk else colors.content)
        Text(
            label,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (highlighted) activeChipInk else colors.content,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun FilterChip(
    label: String,
    isSelected: Boolean,
    starIcon: Boolean = false,
    onClick: () -> Unit,
) {
    val colors = LocalGlassColors.current
    val haptics = LocalHapticFeedback.current
    val dark = colors.isDark
    val chipBg = if (dark) Color(0xFF252529) else colors.elevatedBackground
    val hairline = if (dark) Color.White.copy(alpha = 0.08f) else colors.subtleStroke.copy(alpha = 0.55f)
    val (activeChipBg, activeChipInk) = pocketPrimaryCtaColors()
    val starGold = if (dark) Color(0xFFFFB340) else if (AppAppearance.warm()) Color(0xFFB86B14) else Color(0xFFD97706)
    Row(
        Modifier
            .height(32.dp)
            .clip(CircleShape)
            .background(if (isSelected) activeChipBg else chipBg)
            .border(0.5.dp, if (isSelected) Color.Transparent else hairline, CircleShape)
            .clickable(role = Role.Tab) {
                if (!isSelected) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                onClick()
            }
            .padding(horizontal = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (starIcon) {
            SfIcon(
                "star.fill",
                null,
                size = 11.5.dp,
                tint = if (isSelected) activeChipInk else starGold,
            )
        }
        Text(
            label,
            fontSize = 12.5.sp,
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
            color = if (isSelected) activeChipInk else colors.content,
            maxLines = 1,
        )
    }
}

@Composable
private fun NodeScrollEdge(listState: LazyListState) {
    val edge = rememberSheetLazyBlurProgress(listState)
    val reportBlur = LocalSheetScrollProgress.current
    LaunchedEffect(edge, reportBlur) { reportBlur?.invoke(edge) }
}

@Composable
private fun NodeViewModeToggle(
    isListMode: Boolean,
    onGrid: () -> Unit,
    onList: () -> Unit,
) {
    val colors = LocalGlassColors.current
    val warm = AppAppearance.warm()
    val bg = if (colors.isDark) Color(0xFF242428) else colors.elevatedBackground
    val activeBg = when {
        colors.isDark -> Color(0xFF3A3A40)
        warm -> colors.groupedBackground
        else -> Color(0xFFEAEAEF)
    }
    val activeBorder = when {
        colors.isDark -> Color(0xFF4E4E56)
        warm -> Color(0xFFD6C8B4)
        else -> Color(0xFFD1D1D6)
    }
    val activeIconTint = if (colors.isDark) Color(0xFF85C5FF) else colors.accent
    val hairline = if (colors.isDark) Color.White.copy(alpha = 0.08f) else colors.subtleStroke.copy(alpha = 0.6f)
    Row(
        Modifier
            .height(34.dp)
            .clip(CircleShape)
            .background(bg)
            .border(0.5.dp, hairline, CircleShape)
            .padding(2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Box(
            Modifier
                .size(width = 32.dp, height = 30.dp)
                .clip(CircleShape)
                .background(if (!isListMode) activeBg else Color.Transparent)
                .then(if (!isListMode && activeBorder != Color.Transparent) Modifier.border(0.5.dp, activeBorder, CircleShape) else Modifier)
                .clickable(role = Role.Tab, onClick = onGrid)
                .semantics { contentDescription = "宫格视图"; selected = !isListMode },
            contentAlignment = Alignment.Center,
        ) {
            SfIcon("square.grid.2x2", null, size = 14.dp, tint = if (!isListMode) activeIconTint else colors.secondaryContent)
        }
        Box(
            Modifier
                .size(width = 32.dp, height = 30.dp)
                .clip(CircleShape)
                .background(if (isListMode) activeBg else Color.Transparent)
                .then(if (isListMode && activeBorder != Color.Transparent) Modifier.border(0.5.dp, activeBorder, CircleShape) else Modifier)
                .clickable(role = Role.Tab, onClick = onList)
                .semantics { contentDescription = "列表视图"; selected = isListMode },
            contentAlignment = Alignment.Center,
        ) {
            SfIcon("list.bullet", null, size = 14.dp, tint = if (isListMode) activeIconTint else colors.secondaryContent)
        }
    }
}

// The worker owns the copy and builds both indexes before handing them to the picker.
internal class PickerSource(raw: JSONObject) {
    val source = NetworkCatalog.copy(raw)
    val names = NetworkSourceSelection.names(source)
    val nodes = source.optJSONArray("nodeDetails")?.networkRows()?.associateBy { it.optString("name") }.orEmpty()
}

// The subscription is an isolated copy. Observable picker state lives in snapshot delegates.
@Stable
internal class NetworkNodePicker(
    private val ui: NetworkWorkspaceUi, prepared: PickerSource,
    private val draft: NetworkDraft?, private val changed: () -> Unit, window: WindowNetworkState?,
) {
    private val a = ui.a
    private val source = prepared.source
    private val role = source.optString("role", NetworkCatalog.ENTRY)
    private val exit = role == NetworkCatalog.EXIT
    private val id = source.optString("id")
    private val favScope = NativeNetwork.hash(source.optString("url")).ifBlank { id }
    private val names = prepared.names
    private val nodes = prepared.nodes
    private var owner = window
    private var samples by mutableStateOf(JSONObject())
    private var status by mutableStateOf("")
    private var mode by mutableStateOf(draft?.mode ?: "manual")
    private var pool by mutableStateOf(draft?.pool?.intersect(names.toSet()).orEmpty())
    private var selected by mutableStateOf(when {
        draft == null -> ""
        exit -> if (draft.exitSubscriptionId == id) draft.exitNodeName else ""
        else -> draft.entry.takeIf { it in names && (!pooled || it in pool) }.orEmpty()
    })
    private var busy by mutableStateOf(window == null && !exit)
    private var opened = true
    private val pooled get() = NetworkOptimizationPolicy.pooled(mode)
    private lateinit var dismiss: Runnable

    fun show() {
        dismiss = PocketGlasmioDialogs.sheet(a, source.optString("name"), Runnable { opened = false }) { close ->
            val sheetPadding = LocalGlasmioSheetContentPadding.current
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    if (exit) ExitNodePickerSheet() else EntryPickerSheet()
                }
                Column(
                    Modifier.padding(
                        start = 16.dp, end = 16.dp, top = 10.dp,
                        bottom = sheetPadding.calculateBottomPadding() + 14.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    NetworkNote(status)
                    if (draft != null) NetworkSubmit("确认选择", busy) { confirm() }
                    else GlasmioButton(onClick = { close(); ui.sheets.sourceDetails(source) }, modifier = Modifier.fillMaxWidth()) {
                        Text("订阅详情与管理")
                    }
                }
            }
        }
        if (owner != null || exit) {
            loadSamples()
            return
        }
        val snapshot = ui.windows
        NetworkWorkspaceUi.readSource(a, { snapshot.networkRows().map(ui::state) }) { candidates, _ ->
            if (!opened || !ui.active()) return@readSource
            owner = candidates?.asSequence()
                ?.filter { it.internal && ui.diagnosticWindowCurrent(it) && ui.references(it.config, role, id) }
                ?.maxByOrNull { it.connected }
            busy = false
            loadSamples()
        }
    }

    private fun loadSamples() {
        if (exit) return
        val key = NativeNetwork.hash(source.optString("url"))
        val slot = owner?.slot ?: 0
        NetworkWorkspaceUi.readSource(a, {
            val primary = RouteQuality.readForSlot(a, slot, key)
            if (primary.length() > 0 || !NetworkCatalog.local(source)) primary
            else RouteQuality.readForSlot(a, slot, "")
        }) { data, _ ->
            if (opened && ui.active() && data != null) samples = data
        }
    }

    private fun scan(fastest: Boolean) {
        val owner = this.owner
        if (owner == null || !ui.diagnosticWindowCurrent(owner) || !ui.references(owner.config, role, id) ||
            owner.config.optString("subscriptionUrl") != source.optString("url")) {
            status = "请先在环境中启用此订阅，即可一键测速全部节点。"
            return
        }
        busy = true
        status = if (fastest) "正在测速并匹配最快节点…" else "正在测速当前订阅节点…"
        NetworkBridge.run(a, owner.slot, if (fastest) "rescanAndSelectFastest" else "rescanEntries",
            null, null, NetworkWorkspaceUi.identity(owner)) { ok, text, snapshot ->
            if (!opened || !ui.active()) return@run
            busy = false
            status = text
            if (ok) {
                val node = snapshot?.optString("entry").orEmpty()
                if (fastest && node in names) {
                    selected = node
                    if (pooled) pool = pool + node
                }
                loadSamples()
                ui.reload()
            }
        }
    }

    private fun share(name: String) = NetworkShareUi.nodeMenu(a, source, name)

    private fun protocolOf(name: String): String =
        nodes[name]?.optString("type")?.uppercase().orEmpty()

    private fun detail(name: String): String {
        val node = nodes[name] ?: return ""
        val endpoint = node.optString("server").ifBlank { node.optString("host") }
        val port = node.optInt("port")
        val addr = if (endpoint.isNotEmpty() && port > 0) "$endpoint:$port" else ""
        return addr + if (exit && !NetworkSourceSelection.socks5(node)) " · 仅支持作为入口" else ""
    }

    @Composable
    private fun ExitNodePickerSheet() {
        NetworkNodeList(
            names = names,
            samples = samples,
            enabled = !busy,
            chosen = { it == selected },
            select = {
                if (draft == null) share(it)
                else if (NetworkSourceSelection.socks5(nodes[it])) { selected = it; status = "" }
                else status = a.getString(R.string.network_exit_socks_only)
            },
            detail = ::detail,
            share = ::share,
            protocol = { protocolOf(it).ifBlank { "未知" } },
            showProtocolAsBadge = true,
            favScope = favScope,
        ) {
            NetworkNote(if (source.optBoolean("stale")) "地址已修改，显示上次成功读取的节点。" else "固定出口仅支持 SOCKS5 节点。")
        }
    }

    @Composable
    private fun EntryPickerSheet() {
        NetworkNodeList(
            names = names,
            samples = samples,
            enabled = !busy,
            chosen = { if (pooled) it in pool else it == selected },
            select = {
                if (draft == null) share(it)
                else if (pooled) {
                    pool = if (it in pool) pool - it else pool + it
                    if (selected !in pool) selected = ""
                } else selected = it
            },
            detail = ::detail,
            share = ::share,
            protocol = ::protocolOf,
            favScope = favScope,
            onScanAll = { scan(false) },
            onScanFastest = { scan(true) },
            scanBusy = busy,
        ) {
            if (source.optBoolean("stale")) NetworkNote("地址已修改，显示上次成功读取的节点。", true)
            if (draft != null) {
                PocketSegmentedControl(
                    listOf("latency" to "自动优选", "manual" to "手动指定", "random" to "随机"),
                    mode,
                    { if (!busy) { mode = it; if (pooled && selected !in pool) selected = "" } },
                    Modifier.fillMaxWidth(),
                )
                if (pooled) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        GlasmioButton(onClick = { pool = names.toSet() }, enabled = !busy, size = GlasmioButtonSize.Small) { Text("全选") }
                        GlasmioButton(onClick = { pool = emptySet(); selected = "" }, enabled = !busy, size = GlasmioButtonSize.Small) { Text("清空") }
                        if (mode == "random") GlasmioButton(
                            onClick = { selected = EntrySelection.random(pool, Random()) },
                            enabled = !busy && pool.isNotEmpty(),
                            size = GlasmioButtonSize.Small,
                        ) { Text("重新随机") }
                    }
                    NetworkNote("已选 ${pool.size} 个节点" + if (selected.isNotBlank()) " · " + NetworkWorkspaceUi.nodeName(selected) else "")
                }
            }
        }
    }

    /** Reopen the catalog before confirmation. Never trust a stale name or alias. */
    private fun confirm() {
        val target = draft ?: return
        if (busy) return
        val chosen = selected
        val allowed = pool
        val selection = mode
        val key = NetworkSourceSelection.fingerprint(source, chosen)
        if (exit && chosen.isBlank()) { status = "请选择有效的 SOCKS5 节点。"; return }
        if (!exit && ((pooled && allowed.isEmpty()) || (selection != "latency" && chosen !in names) ||
            (selection == "random" && chosen !in allowed))) {
            status = if (selection == "random") "勾选节点后，请点击重新随机。" else "请至少选择一个入口。"
            return
        }
        busy = true
        NetworkWorkspaceUi.readSource(a, { task ->
            val catalog = NetworkWorkspaceUi.openCatalog(a, task)
            val current = catalog.subscription(role, id)
            if (current == null || current.optString("url") != source.optString("url") ||
                source.optLong("addressRevision") != current.optLong("addressRevision") ||
                !NetworkWorkspaceUi.hasCurrentCacheMetadata(current))
                throw SubscriptionTask.Failure("[read] 订阅已变化或暂不可用，请重新选择。")
            if (exit) {
                if (!NetworkSourceSelection.socks5(NetworkSourceSelection.node(current, key, chosen)))
                    throw SubscriptionTask.Failure("[read] 请重新选择有效的 SOCKS5 出口节点。")
            } else {
                val available = NetworkSourceSelection.names(current).toSet()
                for (name in allowed + chosen) {
                    if (name.isEmpty()) continue
                    val expected = NetworkSourceSelection.fingerprint(source, name)
                    if (name !in available || expected.isEmpty() || expected != NetworkSourceSelection.fingerprint(current, name))
                        throw SubscriptionTask.Failure("[read] 节点已更新，请重新打开选择入口。")
                }
            }
            catalog
        }) { catalog, problem ->
            if (!opened || !ui.active()) return@readSource
            busy = false
            if (problem.isNotEmpty()) { status = problem; return@readSource }
            val owner = this.owner
            if (owner == null || !ui.diagnosticWindowCurrent(owner)) { status = "环境已变化，请重新打开。"; return@readSource }
            ui.catalog = catalog
            if (exit) {
                target.exitSubscription(id, catalog)
                target.exitNode(key, chosen, catalog)
            } else {
                target.mode = selection
                target.replaceEntries(allowed, catalog)
                target.chooseEntry(chosen, catalog)
                target.normalize(catalog)
            }
            dismiss.run()
            changed()
            ui.render()
        }
    }
}
