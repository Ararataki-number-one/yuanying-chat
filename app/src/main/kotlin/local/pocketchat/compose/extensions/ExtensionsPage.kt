package local.pocketchat

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.capsule.ContinuousRoundedRectangle
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.scaffold.GlasmioHeaderAction
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.*
import androidx.compose.foundation.lazy.LazyColumn

@Composable
internal fun ExtensionsController.RenderPage(list: LazyListState, render: @Composable (PocketPage) -> Unit = { PocketGlasmioScaffold(it) }) {
    DisposableEffect(manager) {
        manager.addListener(listener)
        refresh()
        onDispose { manager.removeListener(listener) }
    }
    revision
    PocketThemeState.revision
    val s = workspaceStrings()
    val colors = LocalGlassColors.current
    val dark = colors.isDark
    val warm = AppAppearance.warm()
    val haptics = LocalHapticFeedback.current

    val local = remember(revision) { manager.snapshot() }
    val installed = local.installed
    val cards by produceState(emptyMap<String,PluginCardUi>(), local) {
        value = withContext(Dispatchers.Default) { installed.associate { it.manifest.id to it.card() } }
    }
    val indexById = remember(installed) { installed.mapIndexed { index, p -> p.manifest.id to index }.toMap() }
    val installedById = remember(installed) { installed.associateBy { it.manifest.id } }
    val bentoRows = remember(installed) { PluginStore.packBentoRows(installed) }
    val header = local.header
    val catalog = remember(revision) { manager.catalog() }

    // Keep live timer countdown ticking cleanly whenever any timer widget is running
    val anyTimerRunning = timerRunning.values.any { it }
    LaunchedEffect(anyTimerRunning) {
        while (timerRunning.values.any { it }) {
            delay(1000L)
            val activeIds = timerRunning.filterValues { it }.keys.toList()
            activeIds.forEach { tid ->
                val cur = ((deadlines.getOrDefault(tid,0L) - android.os.SystemClock.elapsedRealtime() + 999) / 1000).toInt()
                if (cur > 0) {
                    timerSeconds[tid] = cur
                } else {
                    timerSeconds[tid] = 0
                    timerRunning[tid] = false
                }
            }
        }
    }

    val filteredCatalog = remember(catalog, marketCategory) {
        when (marketCategory) {
            PluginManifest.CAT_DOWNLOAD -> catalog.plugins.filter { it.category == PluginManifest.CAT_DOWNLOAD }
            PluginManifest.CAT_WIDGET -> catalog.plugins.filter {
                it.category == PluginManifest.CAT_WIDGET || it.category == PluginManifest.CAT_PRODUCTIVITY
            }
            else -> catalog.plugins
        }
    }

    // Single screen-level hoisted GlasmioMenu (0 per-row menus!)
    var activeMenuPlugin by remember { mutableStateOf<PluginStore.InstalledPlugin?>(null) }
    var lastMenuPlugin by remember { mutableStateOf<PluginStore.InstalledPlugin?>(null) }
    var menuAnchorBounds by remember { mutableStateOf<Rect?>(null) }

    BackHandler(editMode) { editMode = false }

    // Keep top header consistently anchored at scroll=0 when entering Edit Mode
    LaunchedEffect(editMode) {
        if (editMode) list.scrollToItem(0)
    }

    val workspaceTitle = header.title.ifBlank { s("工作台", "Workspace") }
    val subtitle = if (activeTab == 0) {
        header.subtitle.ifBlank {
            if (installed.isEmpty()) s("0 预装 · 按需下载", "0 preinstalled · On demand")
            else s("已拼装 ${installed.size} 个模块 · 自由调节大小与配色", "${installed.size} modules · Bento canvas")
        }
    } else {
        s("轻量化 .pcplugin 模块 · 0 预装按需获取", "Lightweight .pcplugin modules · 0 preinstalled")
    }

    val actions = if (editMode) {
        val doneLabel = s("完成", "Done")
        listOf(GlasmioHeaderAction("done", doneLabel, doneLabel, { editMode = false }) {
            Text(doneLabel, style = IosTypography.headline, maxLines = 1)
        })
    } else buildList {
        add(headerIcon("plus", s("新建 / 导入自定义模块", "New / Import Custom Module")) {
            CustomPluginImportSheet.show(host) {
                activeTab = 0
                revision++
            }
        })
        if (activeTab == 0 && installed.isNotEmpty()) {
            add(headerIcon("slider.horizontal.3", s("编辑桌面布局", "Edit Desktop Layout")) {
                editMode = true
            })
        }
    }

    val spec = PocketPage(
        host = host,
        page = AppHub.EXTENSIONS,
        title = workspaceTitle,
        subtitle = subtitle,
        actions = actions,
        refreshing = refreshing,
        onRefresh = {
            refreshing = true
            clipboardSnippet = readClipboardText(host).trim()
            manager.refreshCatalog(true, -1) { refreshing = false }
        },
        listState = list,
    ) { wide ->
        // Dual-tab segmented control: 工作台 | 组件市场
        item("extTabs", contentType = "extTabs") {
            PocketSegmentedControl(
                items = listOf(
                    0 to s("工作台", "Workspace"),
                    1 to s("组件市场", "Marketplace"),
                ),
                selected = activeTab,
                onSelected = { next ->
                    activeTab = next
                    if (next != 0) editMode = false
                    notice = ""
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }

        if (notice.isNotBlank()) {
            item("extNotice", contentType = "notice") {
                Text(
                    notice,
                    style = PocketType.rowSubtitle,
                    color = if (noticeError) colors.destructive else colors.secondaryContent,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }

        if (activeTab == 0) {
            // TAB 1: 自由拼装 Bento 桌面工作台
            if (installed.isEmpty()) {
                item("extEmpty", contentType = "empty") {
                    BentoEmptyBlueprint(
                        s = s,
                        onBrowseMarket = { activeTab = 1 },
                        onCustomCreate = {
                            CustomPluginImportSheet.show(host) {
                                activeTab = 0
                                revision++
                            }
                        },
                    )
                }
            } else {
                if (editMode) {
                    item("editBanner", contentType = "editBanner") {
                        val linkAccent = pluginInteractiveAccent()
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(ContinuousRoundedRectangle(16.dp))
                                .background(if (dark) Color(0xFF1B2B40) else if (warm) Color(0xFFEFE3D4) else Color(0xFFE8F1FD))
                                .padding(horizontal = 13.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            SfIcon("slider.horizontal.3", null, size = 15.dp, tint = linkAccent)
                            Text(
                                s("编辑桌面布局", "Edit Desktop Layout"),
                                style = PocketType.rowTitle.copy(fontSize = 14.sp),
                                color = colors.content,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            PluginTonalActionPill(s("重命名空间", "Rename"), "pencil", accent = true) {
                                showRenameWorkspaceSheet()
                            }
                        }
                    }
                }

                // Flattened 2-column Bento rows rendered smoothly inside LazyColumn
                items(bentoRows, key = { it.rowKey }, contentType = { if (it.isPair) "bentoPair" else "bentoFull" }) { row ->
                    if (row.isPair) {
                        val leftIdx = indexById.getValue(row.primary.manifest.id)
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Box(Modifier.weight(1f)) {
                                BentoWidgetHost(
                                    s = s,
                                    plugin = cards[row.primary.manifest.id] ?: return@items,
                                    editMode = editMode,
                                    canMovePrev = leftIdx > 0,
                                    canMoveNext = leftIdx in 0 until installed.lastIndex,
                                    onOpenMenu = { bounds ->
                                        activeMenuPlugin = row.primary
                                        lastMenuPlugin = row.primary
                                        menuAnchorBounds = bounds
                                    },
                                )
                            }
                            if (row.secondary != null) {
                                val rightPlugin = row.secondary
                                val rightIdx = indexById.getValue(rightPlugin.manifest.id)
                                Box(Modifier.weight(1f)) {
                                    BentoWidgetHost(
                                        s = s,
                                        plugin = cards[rightPlugin.manifest.id] ?: return@items,
                                        editMode = editMode,
                                        canMovePrev = rightIdx > 0,
                                        canMoveNext = rightIdx in 0 until installed.lastIndex,
                                        onOpenMenu = { bounds ->
                                            activeMenuPlugin = rightPlugin
                                            lastMenuPlugin = rightPlugin
                                            menuAnchorBounds = bounds
                                        },
                                    )
                                }
                            } else {
                                Box(Modifier.weight(1f)) {
                                    if (!editMode) {
                                        DashedAddModuleSlot(s) { activeTab = 1 }
                                    } else {
                                        Spacer(Modifier.height(206.dp))
                                    }
                                }
                            }
                        }
                    } else {
                        val idx = indexById.getValue(row.primary.manifest.id)
                        BentoWidgetHost(
                            s = s,
                            plugin = cards[row.primary.manifest.id] ?: return@items,
                            editMode = editMode,
                            canMovePrev = idx > 0,
                            canMoveNext = idx in 0 until installed.lastIndex,
                            onOpenMenu = { bounds ->
                                activeMenuPlugin = row.primary
                                lastMenuPlugin = row.primary
                                menuAnchorBounds = bounds
                            },
                        )
                    }
                }

                if (editMode) {
                    item("finishEdit", contentType = "finishEdit") {
                        Box(Modifier.padding(top = 4.dp)) {
                            NetworkSubmit(s("完成桌面编辑", "Done Editing")) { editMode = false }
                        }
                    }
                } else {
                    item("canvasFooter", contentType = "footer") {
                        val linkAccent = pluginInteractiveAccent()
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                Modifier
                                    .weight(1f)
                                    .clip(ContinuousRoundedRectangle(16.dp))
                                    .background(colors.elevatedBackground)
                                    .pocketReduceBorder(ContinuousRoundedRectangle(16.dp))
                                    .clickable(role = Role.Button) { activeTab = 1 }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                SfIcon("square.grid.2x2", null, size = 16.dp, tint = linkAccent)
                                Text(
                                    s("添加官方模块", "Add Module"),
                                    style = PocketType.rowTitle.copy(fontSize = 13.5.sp),
                                    color = colors.content,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Row(
                                Modifier
                                    .weight(1f)
                                    .clip(ContinuousRoundedRectangle(16.dp))
                                    .background(colors.elevatedBackground)
                                    .pocketReduceBorder(ContinuousRoundedRectangle(16.dp))
                                    .clickable(role = Role.Button) {
                                        CustomPluginImportSheet.show(host) {
                                            activeTab = 0
                                            revision++
                                        }
                                    }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                SfIcon("plus", null, size = 16.dp, tint = linkAccent)
                                Text(
                                    s("自定义卡片", "Custom Card"),
                                    style = PocketType.rowTitle.copy(fontSize = 13.5.sp),
                                    color = colors.content,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        } else {
            // TAB 2: 组件市场
            item("marketFilters", contentType = "marketFilters") {
                val (activeBg, activeInk) = pocketPrimaryCtaColors()
                val inactiveBg = if (dark) Color(0xFF252529) else colors.elevatedBackground
                val borderStroke = if (dark) Color(0xFF3A3A40) else colors.subtleStroke.copy(alpha = 0.6f)
                val rowMod = if (!wide) {
                    Modifier.fillMaxWidth().extFullBleedHorizontal(16.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp)
                } else {
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                }
                Row(rowMod, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    listOf(
                        "" to s("全部 (${catalog.plugins.size})", "All (${catalog.plugins.size})"),
                        PluginManifest.CAT_DOWNLOAD to s("下载插件", "Downloaders"),
                        PluginManifest.CAT_WIDGET to s("效率小组件", "Widgets"),
                    ).forEach { (cat, label) ->
                        val selectedCat = marketCategory == cat
                        Box(
                            Modifier
                                .height(34.dp)
                                .clip(CircleShape)
                                .background(if (selectedCat) activeBg else inactiveBg)
                                .then(if (!selectedCat) Modifier.border(0.75.dp, borderStroke, CircleShape) else Modifier)
                                .clickable(role = Role.Tab) {
                                    if (!selectedCat) {
                                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                        marketCategory = cat
                                    }
                                }
                                .semantics { selected = selectedCat }
                                .padding(horizontal = 14.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                label,
                                fontSize = 13.sp,
                                fontWeight = if (selectedCat) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (selectedCat) activeInk else colors.content,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            itemsIndexed(filteredCatalog, key = { _, entry -> "cat:" + entry.id }, contentType = { _, _ -> "catalogPlugin" }) { _, entry ->
                val inst = installedById[entry.id]
                MarketplacePluginCard(
                    s = s,
                    entry = entry.ui(),
                    installed = inst != null,
                    installing = installingId == entry.id,
                    onCardClick = { showPluginDetails(entry, inst) },
                    onInstall = { installCatalogEntry(entry, s) },
                    onOpen = {
                        if (inst != null) {
                            activeTab = 0
                            if (inst.manifest.kind == PluginManifest.KIND_CLOUD_DRIVE ||
                                inst.manifest.kind == PluginManifest.KIND_VIDEO_DOWNLOADER) {
                                launchPlugin(inst)
                            }
                        }
                    },
                )
            }

            item("marketSecurityNote", contentType = "marketNote") {
                Text(
                    s(
                        "所有官方模块均为轻量化 JSON 清单包（< 4 KB），默认 0 预装，下载时强制校验 SHA-256，与浏览器环境完全解耦。",
                        "Official modules are lightweight JSON manifests (< 4 KB), 0 preinstalled, verified via SHA-256, and decoupled from the Browser.",
                    ),
                    style = PocketType.rowSubtitle,
                    color = colors.secondaryContent,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                )
            }
        }
    }

    // Single screen-level hoisted GlasmioMenu for widget quick actions
    val menuPlugin = activeMenuPlugin ?: lastMenuPlugin
    if (menuPlugin != null) {
        GlasmioMenu(
            expanded = activeMenuPlugin != null,
            onExpandedChange = { open -> if (!open) activeMenuPlugin = null },
            itemCount = 3,
            externalAnchorBounds = menuAnchorBounds,
            keepAnchorVisible = true,
            morphFromAnchor = false,
            menuWidth = 186.dp,
            expandFromAnchor = Alignment.End,
            anchor = {},
        ) { backdrop, close ->
            GlasmioMenuItem(
                s("自定义尺寸与外观", "Customize Widget"),
                {
                    close()
                    showWidgetCustomizeSheet(menuPlugin)
                },
                systemName = "paintpalette",
                backdrop = backdrop,
            )
            GlasmioMenuItem(
                s("模块详情与校验", "Details & SHA-256"),
                {
                    close()
                    showPluginDetails(menuPlugin.manifest, menuPlugin)
                },
                systemName = "info.circle",
                backdrop = backdrop,
            )
            GlasmioMenuItem(
                s("移除模块", "Remove"),
                {
                    close()
                    confirmUninstall(menuPlugin, s)
                },
                destructive = true,
                systemName = "trash",
                backdrop = backdrop,
            )
        }
    }

    render(spec)
}
