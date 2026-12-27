package local.pocketchat

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.scaffold.*
import io.github.neoruaa.glasmio.ui.*
import java.util.Calendar
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.delay

@Composable
internal fun DownloadsController.renderPage(list: LazyListState): PocketPage {
    val s = workspaceStrings()
    val result = page
    val window = result?.window
    val activeCount = result?.activeCount ?: 0
    LaunchedEffect(s, result?.zone) {
        if (result != null && projection?.english != s.english) refresh()
        while (true) {
            val nextDay = Calendar.getInstance().apply {
                add(Calendar.DAY_OF_YEAR, 1)
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
            }
            delay((nextDay.timeInMillis - System.currentTimeMillis()).coerceAtLeast(1000L))
            refresh()
        }
    }
    val visiblePage = projection?.takeIf { it.window === window }
    val files = visiblePage?.files.orEmpty()
    val flatEntries = visiblePage?.entries.orEmpty()
    val rowByKey = visiblePage?.rows.orEmpty()
    val lookup by rememberUpdatedState(rowByKey)
    val current = remember { { model: DownloadRowUi -> lookup[model.key]?.takeIf { DownloadCollection.key(it) == model.publication } } }
    // Single screen-level hoisted overflow menu state (0 per-row menus while scrolling!)
    var activeMenuModel by remember { mutableStateOf<DownloadRowUi?>(null) }
    var lastMenuModel by remember { mutableStateOf<DownloadRowUi?>(null) }
    var menuAnchorBounds by remember { mutableStateOf<Rect?>(null) }

    var review by remember { mutableStateOf(false) }
    BackHandler(enabled = collecting) { clearSelection() }
    BackHandler(enabled = !collecting && searchOpen && query.text.isEmpty()) { searchOpen = false }
    LaunchedEffect(navigation) {
        if (navigation > 0) { list.requestScrollToItem(0); navigation = 0 }
    }
    LaunchedEffect(list) {
        snapshotFlow {
            list.layoutInfo.visibleItemsInfo.firstOrNull { it.contentType == "downloadRow" }?.key as? String ?: ""
        }.distinctUntilChanged().collect { viewed = it }
    }
    val summary = when {
        collecting -> s("已选 ${selected.size} 个文件", "${selected.size} selected")
        readFailed -> s("刷新失败", "Unable to refresh")
        window == null -> s("读取中…", "Loading…")
        window.total > files.size -> "${window.start + 1}–${window.start + files.size} / ${window.total}"
        else -> s("${window.total} 个项目", if (window.total == 1) "1 item" else "${window.total} items")
    }
    val searchActive = searchOpen || query.text.isNotEmpty()
    val spec = PocketPage(
        host, AppHub.DOWNLOADS, s("下载", "Downloads"), subtitle = summary, listState = list,
        refreshing = refreshing, onRefresh = ::reload,
        itemSpacing = 0.dp,
        actions = listOf(
            GlasmioHeaderAction(
                key = "magnifyingglass",
                visualKey = if (searchActive) "magnifyingglass_active" else "magnifyingglass",
                contentDescription = s("搜索下载", "Search downloads"),
                onClick = {
                    if (searchOpen && query.text.isEmpty()) searchOpen = false else searchOpen = true
                },
            ) {
                val headerColors = LocalGlassColors.current
                SfIcon(
                    "magnifyingglass",
                    null,
                    tint = if (searchActive) headerColors.accent else headerColors.content,
                )
            },
            headerIcon("folder", s("保存位置", "Folder")) { DesignDownloads.folder(host) },
            headerIcon(if (collecting) "checkmark.circle.fill" else "checklist",
                if (collecting) s("完成", "Done") else s("多选", "Select")) {
                if (collecting) clearSelection() else collecting = true
            }
        )
    ) { wide ->
        // 1. Expandable Inline Search Bar (hidden by default with zero phantom spacing)
        if (searchOpen || query.text.isNotEmpty()) {
            item("inlineSearch", contentType = "inlineSearch") {
                Box(Modifier.padding(top = 10.dp)) { InlineSearchBar(s) }
            }
        }
        // 2. Single-Row Edge-to-Edge Quick File-Type & Status Filter Chips
        item("filterStrip", contentType = "filterStrip") {
            Box(Modifier.padding(top = 12.dp, bottom = 6.dp)) {
                QuickFilterStrip(s, visiblePage?.scopes, activeCount, wide)
            }
        }
        if (collecting) item("selectionBar", contentType = "selectionBar") {
            Box(Modifier.padding(bottom = 8.dp)) { SelectionBar(s, { if (!actions.busy) { collection.addPage(files); syncSelection() } }) { review = true } }
        }
        if (infoNotice.isNotEmpty()) item("infoNotice", contentType = "infoNotice") {
            Box(Modifier.padding(bottom = 10.dp)) {
                GlasmioGroupedList(Modifier.pocketReduceBorder(PocketGroupedShape)) {
                    GlasmioListRow(
                        infoNotice,
                        systemName = "desktopcomputer",
                        onClick = { infoNotice = "" },
                        showTopSeparator = false,
                        showDisclosure = false,
                    )
                }
            }
        }
        if (notice.isNotEmpty()) item("notice", contentType = "notice") {
            Box(Modifier.padding(bottom = 10.dp)) {
                GlasmioGroupedList(Modifier.pocketReduceBorder(PocketGroupedShape)) {
                    GlasmioListRow(notice, titleColor = GlasmioTheme.colors.destructive,
                        onClick = { notice = "" }, showTopSeparator = false, showDisclosure = false)
                }
            }
        }
        if (readFailed) item("retry", contentType = "retry") {
            Box(Modifier.padding(bottom = 10.dp)) {
                GlasmioButton(onClick = ::reload) { Text(s("刷新失败，点击重试", "Refresh failed. Retry")) }
            }
        }
        val stored = result?.update?.getLong("packageStoredBytes") ?: 0L
        if (stored > 0 || result?.update?.getBoolean("packageDeleteRetry") == true) item("updatePackage", contentType = "updatePackage") {
            Box(Modifier.padding(bottom = 10.dp)) {
                GlasmioGroupedList(Modifier.pocketReduceBorder(PocketGroupedShape)) {
                    GlasmioListRow(
                        s("管理更新安装包", "Manage update package"), systemName = "app.badge",
                        detail = DownloadTasks.amount(stored), showTopSeparator = false, onClick = { AppUpdates.open(host) }
                    )
                }
            }
        }
        if (result != null && window != null) {
            if (window.total == 0) item("empty", contentType = "empty") {
                val restricted = query.restricted() || filter != 0
                Box(
                    Modifier.fillMaxWidth().fillParentMaxHeight(0.72f),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.widthIn(max = 320.dp)) {
                        GlasmioContentUnavailableView(
                            GlasmioContentUnavailableConfiguration.empty(
                                if (restricted) s("没有匹配的下载", "No matching downloads") else s("还没有下载", "No downloads"),
                                if (restricted) s("试试其他关键词\n或切换上方筛选标签", "Try another keyword\nor clear filters.")
                                else s("在浏览器中下载的安装包、文档与图片\n会按时间自动归类", "Downloaded APKs, docs, and media\nare grouped by date automatically."),
                                systemName = "arrow.down.circle"
                            ).let { cfg ->
                                if (restricted) cfg.copy(button = GlasmioContentUnavailableAction(s("清除筛选", "Reset filters")) {
                                    filter = 0
                                    searchOpen = false
                                    change(DownloadQuery.all())
                                }) else cfg
                            },
                            Modifier.fillMaxWidth(),
                        )
                    }
                }
            } else {
                if (window.newer) item("first", contentType = "first") {
                    Box(Modifier.padding(bottom = 8.dp)) { SmallAction(s("回到第一条", "First")) { navigate() } }
                }
                items(
                    items = flatEntries,
                    key = { it.itemKey },
                    contentType = { if (it is DownloadListEntry.SectionHeader) "sectionHeader" else "downloadRow" },
                ) { entry ->
                    when (entry) {
                        is DownloadListEntry.SectionHeader -> {
                            PocketSectionTitle(
                                entry.title,
                                Modifier.padding(top = 4.dp, bottom = 2.dp),
                            )
                        }
                        is DownloadListEntry.FileRow -> {
                            VirtualizedDownloadRow(
                                s = s,
                                model = entry.model.copy(
                                    selectable = collecting && entry.model.selectable,
                                    picked = entry.model.publication in selected),
                                position = entry.position,
                                rowByKey = current,
                                onOpenMenu = { model, bounds ->
                                    lastMenuModel = model
                                    menuAnchorBounds = bounds
                                    activeMenuModel = model
                                },
                            )
                        }
                    }
                }
                if (window.previous.isNotEmpty() || window.next.isNotEmpty()) item("pager", contentType = "pager") {
                    Box(Modifier.padding(top = 4.dp, bottom = 8.dp)) {
                        ScrollingActions {
                            if (window.previous.isNotEmpty()) SmallAction(s("上一页", "Previous")) { navigate(window.previous) }
                            if (window.next.isNotEmpty()) SmallAction(s("下一页", "Next")) { navigate(window.next) }
                        }
                    }
                }
            }
        } else if (!readFailed) item("loading", contentType = "loading") {
            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                GlasmioProgressIndicator()
            }
        }
    }

    // Single hoisted overflow menu (only expanded when user taps '···')
    LaunchedEffect(activeMenuModel) {
        if (activeMenuModel == null) { delay(350); lastMenuModel = null }
    }
    val menuModel = activeMenuModel ?: lastMenuModel
    if (menuModel != null) {
        val recipient = if (activeMenuModel != null) LinkSnapshots.peers.observe(host).firstOrNull() else null
        val hasPcPeer = recipient != null
        val itemCount = if (menuModel.saved) (if (hasPcPeer) 5 else 4) else if (menuModel.controllable) 3 else 1
        GlasmioMenu(
            expanded = activeMenuModel != null,
            onExpandedChange = { if (!it) activeMenuModel = null },
            itemCount = itemCount,
            externalAnchorBounds = menuAnchorBounds,
            keepAnchorVisible = true,
            morphFromAnchor = false,
            menuWidth = if (hasPcPeer) 184.dp else 176.dp,
            expandFromAnchor = Alignment.End,
            anchor = {},
        ) { backdrop, close ->
            val targetRow = rowByKey[menuModel.key]?.takeIf { DownloadCollection.key(it) == menuModel.publication }
            if (menuModel.saved) {
                if (recipient != null) {
                    GlasmioMenuItem(s("发到 " + recipient.name, "Send to " + recipient.name), {
                        close()
                        targetRow?.let { row ->
                            useFile(row) { savedRow ->
                                notice = ""
                                infoNotice = s("正在加密发往电脑…", "Sending to PC…")
                                LumaLinkManager.sendDownloadedFileToPc(
                                    host, recipient.nodeId, recipient.epoch, savedRow, LumaLinkProtocol.SCOPE_WORKBENCH
                                ) { ok, _, msg ->
                                    if (ok) {
                                        infoNotice = msg
                                        notice = ""
                                    } else {
                                        infoNotice = ""
                                        notice = msg
                                    }
                                }
                            }
                        }
                    }, systemName = "desktopcomputer", backdrop = backdrop)
                }
                GlasmioMenuItem(s("分享", "Share"), {
                    close()
                    targetRow?.let { row -> useFile(row) { SavedFileActions.share(host, it) } }
                }, systemName = "square.and.arrow.up", backdrop = backdrop)
                GlasmioMenuItem(s("另存为", "Save As"), {
                    close()
                    targetRow?.let { row -> useFile(row) { actions.export(it) } }
                }, systemName = "folder", backdrop = backdrop)
                GlasmioMenuItem(s("详细信息", "Details"), {
                    close()
                    targetRow?.let { row -> useFile(row) { actions.details(it) } }
                }, systemName = "info.circle", backdrop = backdrop)
                GlasmioMenuItem(s("删除", "Delete"), {
                    close()
                    targetRow?.let { row -> useFile(row) { deletion = listOf(it) } }
                }, destructive = true, systemName = "trash", backdrop = backdrop)
            } else {
                if (menuModel.controllable) {
                    GlasmioMenuItem(if (menuModel.paused) s("继续下载", "Resume") else s("暂停", "Pause"), {
                        close()
                        targetRow?.let { row ->
                            DownloadTaskControls.send(host, row, if (menuModel.paused) DownloadTaskControls.RESUME else DownloadTaskControls.PAUSE)
                        }
                    }, systemName = if (menuModel.paused) "play.fill" else "pause.fill", backdrop = backdrop)
                    GlasmioMenuItem(s("取消下载", "Cancel download"), {
                        close()
                        cancellation = targetRow
                    }, destructive = true, systemName = "xmark.circle", backdrop = backdrop)
                }
                GlasmioMenuItem(s("任务详情", "Task details"), {
                    close()
                    targetRow?.let { DesignDownloads.open(host, it, actions) }
                }, systemName = "info.circle", backdrop = backdrop)
            }
        }
    }

    SelectionReview(s, review) { review = false }
    Confirmations(s)
    return spec
}
