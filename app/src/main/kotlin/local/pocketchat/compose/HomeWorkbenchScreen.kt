package local.pocketchat

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical

/** The Activity keeps all catalog mutations, selection identities and lifecycle scheduling. */
internal class HomeWorkbenchScreen(private val host: WindowHomeActivity) {
    private var revision by mutableIntStateOf(0)
    fun refresh() { revision++ }

    fun view() = ComposeView(host).apply {
        setContent { PocketComposeTheme { Workbench() } }
    }

    @Composable
    private fun Workbench() {
        revision
        var searching by remember { mutableStateOf(false) }
        val t = workspaceStrings()
        val wide = wideWorkbench()
        val selecting = host.selecting
        val inspector = host.workbench
        val inspected = inspector.inspected
        val filter = host.activeFilter
        val grid = rememberLazyGridState()
        BackHandler(selecting || filter.isNotEmpty()) {
            if (selecting) host.setSelecting(false) else filter("")
        }
        GlassWorkspace(host, AppHub.ENVIRONMENTS, !selecting, starsEnabled = host.snapshot?.stars == true, select = { page ->
            if (page == AppHub.NETWORK && inspected != null && (wide || host.lastWindow() < 0)) {
                host.openExpected(inspected, "network", false)
            } else if (page == AppHub.ENVIRONMENTS) {
                grid.requestScrollToItem(0)
            } else WorkspaceNavigation.selectPage(host, AppHub.ENVIRONMENTS, page)
        }, overlays = { layer ->
            Row(Modifier.align(Alignment.TopEnd).padding(end = 12.dp, top = 12.dp)) {
                val icons = MiuixIcons.Symbol
                if (!selecting) {
                    LiquidGlassActionPill(layer, icons.Search, t("全局记忆搜索", "Search memory")) { searching = true }
                    LiquidGlassActionPill(layer, icons.Theme, t("切换主题", "Change theme")) { AppAppearance.showPicker(host) }
                }
                LiquidGlassActionPill(layer, if (selecting) icons.Close1 else icons.MultiSelect,
                    t(if (selecting) "完成" else "多选", if (selecting) "Done" else "Select"), selecting) {
                    host.setSelecting(!selecting)
                }
                if (!selecting && !host.preparing) {
                    LiquidGlassActionPill(layer, icons.Add, t("新建环境", "Create environment"), true) { host.createWindow() }
                }
            }
        }) {
            revision
            val colors = MiuixTheme.colorScheme
            Column(Modifier.fillMaxSize().padding(horizontal = if (wide) 12.dp else 16.dp)) {
                Column(Modifier.heightIn(min = 76.dp).padding(top = 8.dp, end = if (selecting) 52.dp else 185.dp)) {
                    Text(t("环境", "Spaces"), Modifier.semantics { heading() }, color = colors.onBackground,
                        fontWeight = FontWeight.Bold, fontSize = 28.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(if (selecting) t("已选 ${host.selectedIds.size} 个", "${host.selectedIds.size} selected")
                        else t("${inspector.total} 个环境 · ${inspector.activeCount} 运行中",
                            "${inspector.activeCount} of ${inspector.total} active"),
                        fontSize = 12.sp, color = colors.onBackgroundVariant)
                }
                if (selecting) SelectionTools(t)
                if (host.preparing) WorkspaceNotice(t("正在准备新环境…", "Preparing environment…"))
                WorkspaceNotice(host.notice, host.noticeError)
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val rows = host.shown.toList()
                    val tasks = host.maintenance.toList()
                    val filters = host.filters.toList()
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(if (wide) 2 else 1), state = grid,
                        modifier = Modifier.weight(1f).fillMaxHeight().overScrollVertical(),
                        overscrollEffect = null,
                        contentPadding = PaddingValues(top = 8.dp, bottom = if (!wide && !selecting) 102.dp else 20.dp),
                        verticalArrangement = Arrangement.spacedBy(11.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        item("metrics", span = { GridItemSpan(maxLineSpan) }) { Metrics(t) { searching = true } }
                        if (filters.isNotEmpty()) item("filters", span = { GridItemSpan(maxLineSpan) }) {
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                filters.forEach { key ->
                                    val label = when (key) {
                                        "" -> t("全部", "All")
                                        WindowHomeActivity.FILTER_FAVORITE -> t("★ 收藏", "★ Favorites")
                                        else -> key
                                    }
                                    WorkspacePill(label, key == filter) { filter(key) }
                                }
                            }
                        }
                        items(tasks, key = { "task" + EnvironmentPresentation.key(it) }) { row ->
                            WorkspacePill((if (row.optBoolean("deleting")) t("继续清理", "Delete") else t("继续重置", "Reset")) +
                                " · " + row.optString("name")) { host.resumeMaintenance(row) }
                        }
                        items(rows, key = { EnvironmentPresentation.key(it) }) { row ->
                            EnvironmentCard(row, wide, selecting, t)
                        }
                        if (host.snapshot != null && rows.isEmpty() && tasks.isEmpty()) {
                            item("start", span = { GridItemSpan(maxLineSpan) }) {
                                PocketCard(Modifier.fillMaxWidth()) {
                                    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(t("还没有环境", "No environments"), color = colors.onSurface, fontWeight = FontWeight.Bold)
                                        Spacer(Modifier.height(12.dp))
                                        WorkspacePill(t("新建环境", "Create environment"), true) { host.createWindow() }
                                    }
                                }
                            }
                        }
                    }
                    if (wide && inspected != null && !selecting) Inspector(inspected, t)
                }
            }
        }
        if (searching) MemorySearchSheet(host) { searching = false }
    }

    private fun filter(value: String) {
        host.activeFilter = value
        host.renderCached()
    }

    @Composable
    private fun Metrics(t: WorkspaceStrings, search: () -> Unit) {
        revision
        val m = host.workbench
        val colors = MiuixTheme.colorScheme
        val rust = PocketRustCore.isNativeActive()
        val labels = listOf(t("运行中", "Active"), t("核验线路", "Verified"), t("指纹防护", "Shield"),
            (if (rust) "FTS5" else "Java") + " · " + if (host.indexed < 0) "—" else host.indexed.toString())
        val values = listOf(m.activeCount.toString(), m.verifiedCount.toString(), m.shieldCount.toString(),
            if (rust) "0.2.0" else t("回退", "Local"))
        PocketCard(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                for (i in labels.indices) {
                    if (i > 0) Spacer(Modifier.width(1.dp).height(30.dp).background(colors.dividerLine))
                    Column(Modifier.weight(1f).then(if (i == 3) Modifier.clickable(onClick = search) else Modifier)
                        .padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(values[i], color = if (i == 3) colors.primary else colors.onSurface,
                            fontSize = if (i == 3) 17.sp else 21.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold)
                        Text(labels[i], color = colors.onSurfaceSecondary, fontSize = 11.sp)
                    }
                }
            }
        }
    }

    @Composable
    private fun EnvironmentCard(row: JSONObject, wide: Boolean, selecting: Boolean, t: WorkspaceStrings) {
        revision
        PocketThemeState.revision
        val slot = row.optInt("slot")
        val colors = MiuixTheme.colorScheme
        val now = System.currentTimeMillis()
        val active = EnvironmentPresentation.active(row, host.live())
        val fresh = EnvironmentPresentation.fresh(row, now)
        val checked = if (selecting) host.selectedIds.contains(slot) else wide && host.workbench.inspected === row
        val tint = Color(EnvironmentWorkspaceStyle.emblemColor(slot))
        val stateColor = when {
            row.optString("problem").isNotEmpty() -> colors.error
            active && fresh -> Color(DesignUi.GREEN)
            else -> colors.onSurfaceSecondary
        }
        val title = row.optString("name")
        PocketCard(Modifier.fillMaxWidth().clip(PocketLarge)
            .then(if (checked) Modifier.border(2.dp, colors.primary, PocketLarge) else Modifier)
            .semantics { selected = checked }.combinedClickable(
                onClick = {
                    when {
                        selecting -> host.toggleSelection(row)
                        wide -> host.workbench.inspect(row)
                        else -> host.openExpected(row, "chat", true)
                    }
                }, onLongClick = { host.toggleSelection(row) }, onLongClickLabel = t("多选", "Select")
            )) {
            Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(40.dp).background(tint.copy(alpha = .13f), PocketSmall),
                        contentAlignment = Alignment.Center) {
                        Text(if (selecting && checked) "✓" else (slot + 1).toString().padStart(2, '0'),
                            fontWeight = FontWeight.Bold, color = tint, fontSize = 16.sp)
                    }
                    Column(Modifier.weight(1f).padding(start = 10.dp)) {
                        Text((if (row.optBoolean("favorite")) "★ " else "") + title, color = colors.onSurface,
                            fontSize = 16.sp, fontWeight = FontWeight.SemiBold, overflow = TextOverflow.Ellipsis, maxLines = 1)
                        val tags = listOfNotNull(row.optString("group").ifBlank { null },
                            if (host.snapshot.defaultSlot == slot) t("默认", "Default") else null,
                            if (row.optString("draft").isNotEmpty()) t("有草稿", "Draft") else null)
                        Text(tags.joinToString(" · ").ifEmpty { WindowHomeActivity.recentUse(row.optLong("opened"), now) },
                            maxLines = 1, overflow = TextOverflow.Ellipsis, color = colors.onSurfaceSecondary, fontSize = 12.sp)
                    }
                    if (!selecting) Box(Modifier.size(42.dp).clip(PocketPill).clickable { host.menu(row) },
                        contentAlignment = Alignment.Center) {
                        SymbolGlyph(MiuixIcons.Symbol.More, t("管理", "Manage ") + title, colors.onSurfaceSecondary)
                    }
                }
                Spacer(Modifier.height(11.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(EnvironmentPresentation.status(row, active, fresh),
                        Modifier.background(stateColor.copy(alpha = .11f), PocketPill).padding(horizontal = 9.dp, vertical = 5.dp),
                        fontSize = 11.sp, color = stateColor, fontWeight = FontWeight.Medium)
                    Text(EnvironmentPresentation.network(row, active, fresh), Modifier.weight(1f),
                        maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp, color = colors.onSurfaceSecondary)
                    if (!selecting && !wide) WorkspacePill(t("打开", "Open"), true) {
                        host.workbench.openBrowser(row)
                    }
                }
            }
        }
    }

    @Composable
    private fun Inspector(row: JSONObject, t: WorkspaceStrings) {
        revision
        val m = host.workbench
        val colors = MiuixTheme.colorScheme
        Column(Modifier.fillMaxWidth(.29f).widthIn(min = 188.dp, max = 328.dp)
            .verticalScroll(rememberScrollState()).padding(vertical = 8.dp)) {
            PocketCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(t("环境检查器", "Inspector"), color = colors.primary, fontSize = 13.sp)
                    Text(row.optString("name"), fontSize = 21.sp, color = colors.onSurface, fontWeight = FontWeight.Bold)
                    for ((label, value) in listOf(t("代理线路", "Route") to m.route, t("指纹防护", "Fingerprint") to m.shield)) {
                        Text(label, color = colors.onSurfaceSecondary, fontSize = 12.sp)
                        Text(value, fontSize = 14.sp, color = colors.onSurface)
                    }
                    WorkspacePill(t("打开浏览器", "Open browser"), true) { m.openBrowser(row) }
                    WorkspacePill(t("编辑环境", "Edit")) { host.openExpected(row, "edit", false) }
                    WorkspacePill(t("网络配置", "Network")) { host.openExpected(row, "network", false) }
                    WorkspacePill(t("速记与分组", "Note & group")) { host.metadata(row) }
                    WorkspacePill(if (PocketRustCore.isNativeActive()) "PCENV.v2" else "PCENV.v1") { m.exportBundle(row) }
                }
            }
        }
    }

    @Composable
    private fun SelectionTools(t: WorkspaceStrings) {
        revision
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val ids = host.selectedIds
            val all = ids.containsAll(host.visibleIds)
            WorkspacePill(if (all) t("取消全选", "Deselect") else t("全选", "Select all"), all) { host.selectVisible() }
            if (ids.isNotEmpty()) {
                WorkspacePill(t("批量分组", "Group")) { host.batchGroup() }
                WorkspacePill(t("收藏", "Favorite")) { host.batchFavorite(true) }
                WorkspacePill(t("取消收藏", "Unfavorite")) { host.batchFavorite(false) }
            }
        }
    }
}