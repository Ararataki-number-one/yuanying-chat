package local.pocketchat

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import io.github.neoruaa.glasmio.scaffold.navigation.GlasmioNavHeaderMotion
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.glass.GlassEmphasis
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.scaffold.*
import io.github.neoruaa.glasmio.ui.*
import org.json.JSONObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Immutable
private data class SpaceRowUi(
    val key: String,
    val slot: Int,
    val name: String,
    val favorite: Boolean,
    val isDefault: Boolean,
    val group: String,
    val metadata: String,
    val detailLine: String,
    val liveLabel: String?,
    val hasProblem: Boolean,
    val checked: Boolean,
)

@Immutable
private data class InspectorUi(val slot: Int, val name: String, val hasProblem: Boolean,
    val status: String?, val route: String)

@Immutable
private data class MaintenanceTaskUi(
    val key: String,
    val deleting: Boolean,
    val name: String,
)

/** All actions retain the catalog identity captured by the displayed snapshot. */
@Stable
internal class HomeWorkbenchScreen(private val host: WindowHomeActivity, initial: Int) {
    var tab by mutableIntStateOf(initial)
        private set
    private var transition by mutableIntStateOf(0)
    private var playTime by mutableLongStateOf(0L)
    private val motion = GlasmioNavHeaderMotion(initial).apply { bindClock { playTime } }

    fun select(target: Int) {
        if (target == tab) return
        playTime = 0L
        motion.begin(tab, target, GlasmioNavigationOperation.Tab, GlasmioNavigationPhase.Settling)
        tab = target
        transition++
    }

    private var revision by mutableIntStateOf(0)
    private var refreshing by mutableStateOf(false)
    private var spaceSection by mutableIntStateOf(0) // 0 = 本机环境 (slot 0..7 untouched), 1 = 电脑互通 (unlimited)
    fun refresh() { revision++ }
    fun finishRefresh() { refreshing = false }
    fun selectSpaceSection(section: Int) {
        spaceSection = if (section == 1) 1 else 0
        revision++
    }

    fun view() = ComposeView(host).apply {
        setContent { PocketGlasmioTheme { Workbench() } }
    }

    @Composable
    private fun Workbench() {
        // Keep scroll anchors outside the page branches, including while the list is detached.
        val spaces = rememberLazyListState()
        val downloads = rememberLazyListState()
        val network = rememberLazyListState()
        val settings = rememberLazyListState()
        val extensions = rememberLazyListState()
        val ticket = transition
        LaunchedEffect(ticket) {
            if (ticket == 0) return@LaunchedEffect
            val start = withFrameNanos { it }
            // Glasmio 0.1.7 IosNavigationDurationMillis, in nanoseconds.
            while (ticket == transition && playTime < 350_000_000L) {
                withFrameNanos { if (ticket == transition) playTime = it - start }
            }
            if (ticket == transition) motion.finish(tab)
        }
        BackHandler(tab != AppHub.ENVIRONMENTS) { host.selectTab(AppHub.ENVIRONMENTS) }
        // Move a single scaffold between restartable branches: previous headers,
        // dock motion and per-tab searches must survive a tab change.
        val render = remember { movableContentOf<PocketPage> { PocketGlasmioScaffold(it, motion) } }
        when (tab) {
            AppHub.DOWNLOADS -> host.ensureDownloads().Page(downloads, render)
            AppHub.NETWORK -> host.ensureNetworkUi().screen.Page(network, render)
            AppHub.SETTINGS -> host.ensureSettings().Page(settings, render)
            AppHub.EXTENSIONS -> host.ensureExtensions().Page(extensions, render)
            else -> Environments(spaces, render)
        }
    }

    @Composable
    private fun Environments(list: LazyListState, render: @Composable (PocketPage) -> Unit) {
        revision
        val t = workspaceStrings()
        val pcMode = spaceSection == 1
        if (pcMode) DisposableEffect(host) {
            val listener = Runnable { refresh() }
            LumaLinkManager.addListener(listener)
            LumaLinkManager.startIfPaired(host)
            onDispose { LumaLinkManager.removeListener(listener) }
        }
        val model = host.workbench
        val selecting = !pcMode && host.selecting
        val inspected = if (pcMode) null else model.inspected
        val filters = remember(revision) { UiRows(host.filters.toList()) }
        val filter = host.activeFilter
        val notice = host.notice
        val noticeError = host.noticeError
        val preparing = host.preparing
        val swipes = rememberGlasmioSwipeActionsState()
        val selectedCount = host.selectedIds.size
        val syncedPeers = if (pcMode) LinkSnapshots.peers.observe(host) else emptyList()
        val syncedEnvs = if (pcMode) LinkSnapshots.environments.observe(host) else emptyList()
        val pcSearch = remember(pcMode) { TextFieldState() }
        val query by remember(pcSearch) { derivedStateOf { pcSearch.text.toString().trim().lowercase() } }
        val filteredEnvs = if (query.isEmpty()) syncedEnvs else key(syncedEnvs, query) {
            produceState<List<SyncedEnvironmentUi>>(emptyList()) {
                value = withContext(Dispatchers.Default) { UiRows(syncedEnvs.filter { it.search.contains(query) }) }
            }.value
        }
        val primaryPeer = syncedPeers.firstOrNull()
        val primaryTele = remember(revision, primaryPeer?.nodeId) {
            LumaLinkNode.telemetry(primaryPeer?.nodeId)
        }
        val subtitle = when {
            pcMode && primaryPeer != null -> t(
                "${syncedEnvs.size} 个同步环境 · ${primaryPeer.name} · ${DeviceLinkComposeSheets.peerTransportLabel(primaryTele.kind, primaryTele.rttMs, t)}",
                "${syncedEnvs.size} synced · ${primaryPeer.name} · ${DeviceLinkComposeSheets.peerTransportLabel(primaryTele.kind, primaryTele.rttMs, t)}"
            )
            pcMode && syncedEnvs.isNotEmpty() -> t(
                "${syncedEnvs.size} 个已导入电脑环境 · 独立隔离",
                "${syncedEnvs.size} imported PC spaces · Isolated"
            )
            pcMode -> t("未配对电脑 · 独立隔离不影响本机 8 槽位", "Not paired · Isolated from 8 local spaces")
            selecting -> t("已选 ${selectedCount} 个", "$selectedCount selected")
            else -> t(
                "${model.total} / ${Profiles.MAX} 个环境 · ${model.activeCount} 个运行中",
                "${model.total} / ${Profiles.MAX} spaces · ${model.activeCount} running"
            )
        }
        val wide = wideWorkbench()
        PocketThemeState.revision
        val detailed = host.detailedCards
        val (spaceRows, rowByKey) = remember(revision, t, selecting, wide, detailed) {
            val now = System.currentTimeMillis()
            val defaultSlot = host.snapshot?.defaultSlot ?: -1
            val summaries = host.snapshot?.networkSummaries.orEmpty()
            val rawRows = host.shown.toList()
            val byKey = HashMap<String, JSONObject>(rawRows.size)
            val uiList = rawRows.map { row ->
                val rowKey = EnvironmentPresentation.key(row)
                byKey[rowKey] = row
                val slot = row.optInt("slot")
                val problem = row.optString("problem").isNotBlank()
                val checked = if (selecting) slot in host.selectedIds else wide && row === model.inspected
                val isDefault = defaultSlot == slot
                val group = row.optString("group").trim()
                val recentText = recentUse(row, t, now)
                val summary = summaries[slot]
                val routeText = if (summary != null) {
                    networkFlag(summary.regionCode) + (if (t.english) summary.routeEn else summary.routeZh)
                } else {
                    network(row, t)
                }
                val meta = listOfNotNull(
                    if (isDefault) t("默认", "Default") else null,
                    group.ifBlank { null },
                    routeText.ifBlank { null },
                    recentText,
                ).joinToString(" · ")
                val detailLine = listOfNotNull(
                    routeText.ifBlank { null },
                    summary?.latencyText?.ifBlank { null },
                    recentText.ifBlank { null },
                ).joinToString(" · ")
                SpaceRowUi(
                    key = rowKey,
                    slot = slot,
                    name = row.optString("name"),
                    favorite = row.optBoolean("favorite"),
                    isDefault = isDefault,
                    group = group,
                    metadata = meta,
                    detailLine = detailLine,
                    liveLabel = status(row, t),
                    hasProblem = problem,
                    checked = checked,
                )
            }
            UiRows(uiList) to byKey
        }
        val (taskRows, taskByKey) = remember(revision) {
            val rawTasks = host.maintenance.toList()
            val byKey = HashMap<String, JSONObject>(rawTasks.size)
            val uiList = rawTasks.map { row ->
                val taskKey = EnvironmentPresentation.key(row)
                byKey[taskKey] = row
                MaintenanceTaskUi(taskKey, row.optBoolean("deleting"), row.optString("name"))
            }
            UiRows(uiList) to byKey
        }
        val tabletPairs = remember(spaceRows, wide) { spaceRows.chunked(2) }
        val actions = remember(pcMode, selecting, t, wide, preparing) {
            if (pcMode) {
                listOf(
                    headerIcon("arrow.trianglehead.2.clockwise.rotate.90", t("同步电脑环境", "Sync PC spaces")) {
                        LumaLinkManager.syncAllPeers(host) { ok, _, msg ->
                            host.showNotice(msg, !ok)
                            refresh()
                        }
                    },
                    headerIcon("desktopcomputer", t("设备互联", "Device Link")) {
                        DeviceLinkComposeSheets.showDeviceLinkSheet(host)
                    },
                )
            } else if (selecting) {
                val done = t("完成", "Done")
                listOf(GlasmioHeaderAction("done", done, done, { host.setSelecting(false) }) {
                    Text(done, style = IosTypography.headline, maxLines = 1)
                })
            } else buildList {
                if (!wide) add(headerIcon("magnifyingglass", t("搜索", "Search")) { PocketSearchLauncher.show(host) })
                if (!preparing) add(headerIcon("plus", t("新建环境", "Create environment")) { host.createWindow() })
            }
        }

        BackHandler(selecting || filter.isNotEmpty() || pcMode) {
            when {
                pcMode -> selectSpaceSection(0)
                selecting -> host.setSelecting(false)
                else -> filter("")
            }
        }
        LaunchedEffect(selecting, filter, pcMode) { swipes.close() }
        val spec = PocketPage(
            host, AppHub.ENVIRONMENTS, t("环境", "Spaces"), subtitle, actions,
            refreshing = refreshing,
            onRefresh = {
                refreshing = true
                if (pcMode) {
                    LumaLinkManager.syncAllPeers(host) { ok, _, msg ->
                        finishRefresh()
                        host.showNotice(msg, !ok)
                        refresh()
                    }
                } else {
                    host.refresh()
                }
            },
            listState = list,
            subtitleTrailing = if (!pcMode && !selecting && !wide && spaceRows.isNotEmpty()) ({
                CardModeToggle(detailed, t) { nextDetailed ->
                    host.detailedCards = nextDetailed
                    refresh()
                    host.snapshotWorker.execute { AppSettings.setHomeCardMode(
                        host,
                        if (nextDetailed) AppSettings.HOME_MODE_DETAILED else AppSettings.HOME_MODE_COMPACT
                    ) }
                    host.requestSnapshot()
                }
            }) else null,
            inspector = if (!pcMode && !selecting && inspected != null) ({
                Inspector(InspectorUi(inspected.optInt("slot"), inspected.optString("name"),
                    inspected.optString("problem").isNotBlank(), status(inspected,t), network(inspected,t)),t) { inspected }
            }) else null,
        ) { tablet ->
            if (!selecting) {
                item("spaceSectionSwitcher", contentType = "spaceSectionSwitcher") {
                    PocketSegmentedControl(
                        items = listOf(
                            0 to t("本机环境", "Local spaces"),
                            1 to t("电脑互通", "PC Link"),
                        ),
                        selected = spaceSection,
                        onSelected = { selectSpaceSection(it) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            if (notice.isNotBlank()) item("notice", contentType = "notice") {
                val colors = LocalGlassColors.current
                Text(notice, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = if (noticeError) colors.destructive else colors.secondaryContent, style = IosTypography.subheadline)
            }
            if (pcMode) {
                if (primaryPeer == null && syncedEnvs.isEmpty()) {
                    item("pcUnpairedEmpty", contentType = "pcUnpairedEmpty") {
                        PcSyncUnpairedCard(t)
                    }
                } else {
                    if (primaryPeer != null) {
                        item("pcStatusCard", contentType = "pcStatusCard") {
                            PcSyncStatusCard(primaryPeer, primaryTele, syncedEnvs.size, t)
                        }
                    }
                    if (syncedEnvs.isEmpty()) {
                        item("pcPairedNoEnvs", contentType = "pcPairedNoEnvs") {
                            PcSyncEmptyListCard(t)
                        }
                    } else {
                        item("pcEnvironmentSearch", contentType = "pcEnvironmentSearch") {
                            PluginInputWell(t("搜索电脑环境", "Search PC spaces"), pcSearch,
                                t("输入名称或分组", "Name or group"), trailing = {
                                    if (pcSearch.text.isNotEmpty()) {
                                        PocketLinkSecondaryButton(t("清空", "Clear"), {
                                            pcSearch.setTextAndPlaceCursorAtEnd("")
                                        }, compact = true)
                                    }
                                })
                        }
                        if (query.isNotEmpty()) item("pcMatchCount", contentType = "pcMatchCount") {
                            Text(if (filteredEnvs.isEmpty()) t("没有匹配的环境", "No matching spaces")
                                else t("找到 " + filteredEnvs.size + " 个环境", "Matches: " + filteredEnvs.size),
                                style = PocketType.rowSubtitle, color = LocalGlassColors.current.content)
                        }
                        items(filteredEnvs, key = { "pc_" + it.syncUuid }, contentType = { "pcSyncedEnv" }) { rec ->
                            PcSyncedEnvCard(rec, t)
                        }
                    }
                }
            } else {
            if (selecting) item("selection", contentType = "selection") { SelectionTools(t) }
            if (preparing) item("preparing", contentType = "preparing") {
                Text(t("正在准备新环境…", "Preparing environment…"), style = IosTypography.subheadline)
            }
            if (filters.isNotEmpty()) item("filters", contentType = "filters") { Filters(t, filters, filter) }
            items(taskRows, key = { "task" + it.key }, contentType = { "task" }) { task ->
                val action = if (task.deleting) t("继续清理", "Resume deletion")
                    else t("继续重置", "Resume reset")
                GlasmioGroupedList(Modifier.pocketReduceBorder(PocketGroupedShape)) {
                    GlasmioListRow(action, subtitle = task.name, showTopSeparator = false,
                        onClick = { taskByKey[task.key]?.let(host::renderMaintenance) })
                }
            }
            if (spaceRows.isEmpty() && taskRows.isEmpty() && host.snapshot != null && !preparing) {
                item("empty", contentType = "empty") { EmptySpaces(t) }
            } else if (tablet) {
                item("tabletSpaces", contentType = "tabletSpaces") {
                    val twoColumns = LocalWideTwoColumns.current
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (twoColumns) {
                            tabletPairs.forEach { pair ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    pair.forEach { uiRow ->
                                        key(uiRow.key) {
                                            GlasmioCard(Modifier.weight(1f).pocketReduceBorder(PocketCardShape)) {
                                                Space(uiRow, { rowByKey[uiRow.key] }, true, false, false, selecting, swipes, t)
                                            }
                                        }
                                    }
                                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                                }
                            }
                        } else {
                            spaceRows.forEach { uiRow ->
                                key(uiRow.key) {
                                    GlasmioCard(Modifier.fillMaxWidth().pocketReduceBorder(PocketCardShape)) {
                                        Space(uiRow, { rowByKey[uiRow.key] }, true, false, false, selecting, swipes, t)
                                    }
                                }
                            }
                        }
                    }
                }
            } else if (spaceRows.isNotEmpty() && detailed) {
                items(spaceRows, key = { it.key }, contentType = { "detailedSpace" }) { uiRow ->
                    GlasmioCard(Modifier.fillMaxWidth().pocketReduceBorder(PocketCardShape)) {
                        Space(uiRow, { rowByKey[uiRow.key] }, false, true, false, selecting, swipes, t)
                    }
                }
            } else if (spaceRows.isNotEmpty()) item("environments", contentType = "environments") {
                // At most Profiles.MAX rows. One group keeps the inset hairlines and swipe corners continuous.
                GlasmioGroupedList(Modifier.pocketReduceBorder(PocketGroupedShape)) {
                    spaceRows.forEachIndexed { index, uiRow ->
                        key(uiRow.key) { Space(uiRow, { rowByKey[uiRow.key] }, false, false, index > 0, selecting, swipes, t) }
                    }
                }
            }
            }
        }
        render(spec)
    }

    @Composable
    private fun PcSyncUnpairedCard(t: WorkspaceStrings) {
        val colors = LocalGlassColors.current
        GlasmioCard(Modifier.fillMaxWidth().pocketReduceBorder(PocketCardShape)) {
            Column(
                Modifier.fillMaxWidth().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(colors.accent.copy(alpha = if (colors.isDark) 0.22f else 0.12f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        SfIcon("desktopcomputer", null, size = 22.dp, tint = pluginInteractiveAccent())
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            t("与电脑 LumaBrowse 加密互通", "Link with LumaBrowse PC"),
                            style = PocketType.rowTitle.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.content,
                        )
                        Text(
                            t("不限数量同步环境 · 同 IP 隧道 · 防撞号接力", "Unlimited synced spaces · Same-IP tunnel · Handoff"),
                            style = PocketType.rowSubtitle,
                            color = colors.secondaryContent,
                        )
                    }
                }
                Text(
                    t(
                        "独立运行于本机 8 个环境之外：电脑端一键勾选同步窗口后，手机端可 100% 复用电脑住宅代理出口 IP，并在 2FA 账号库中直接查看实时验证码。",
                        "Completely isolated from your 8 local spaces. Reuse your computer's exact proxy exit IP over encrypted QUIC and sync accounts & 2FA seamlessly."
                    ),
                    style = IosTypography.subheadline,
                    color = colors.secondaryContent,
                )
                PocketLinkPrimaryButton(
                    label = t("扫码连接电脑", "Scan PC QR code"),
                    icon = "qrcode",
                    onClick = { host.startDeviceLinkQrScan() },
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PocketLinkSecondaryButton(
                        label = t("粘贴配对链接", "Paste link"),
                        onClick = { DeviceLinkComposeSheets.showPastePairUriSheet(host, "") },
                        modifier = Modifier.weight(1f),
                    )
                    PocketLinkSecondaryButton(
                        label = t("导入跨端包", "Import bundle"),
                        onClick = { host.startActivity(android.content.Intent(host, EnvironmentConfigBackupActivity::class.java)) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }

    @Composable
    private fun PcSyncStatusCard(
        peer: PeerUi,
        tele: LumaLinkNode.PeerTelemetry,
        envCount: Int,
        t: WorkspaceStrings,
    ) {
        val colors = LocalGlassColors.current
        val badge = DeviceLinkComposeSheets.peerTransportLabel(tele.kind, tele.rttMs, t)
        val tone = DeviceLinkComposeSheets.peerStatusTone(tele.kind)
        GlasmioCard(Modifier.fillMaxWidth().pocketReduceBorder(PocketCardShape)) {
            Column(
                Modifier.fillMaxWidth().padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    SfIcon("desktopcomputer", null, size = 22.dp, tint = pluginInteractiveAccent())
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            peer.name,
                            style = PocketType.rowTitle.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.content,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            t("已同步 $envCount 个环境 · 与本机隔离", "$envCount synced · Isolated"),
                            style = PocketType.rowSubtitle,
                            color = colors.secondaryContent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    SemanticStatusPill(badge, tone)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PocketLinkPrimaryButton(
                        label = t("立即同步", "Sync now"),
                        compact = true,
                        onClick = {
                            LumaLinkManager.syncAllPeers(host) { ok, _, msg ->
                                host.showNotice(msg, !ok)
                                refresh()
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                    PocketLinkSecondaryButton(
                        label = t("2FA 账号库", "2FA Vault"),
                        compact = true,
                        onClick = { DeviceLinkComposeSheets.showSyncedVaultSheet(host, null) },
                        modifier = Modifier.weight(1f),
                    )
                    PocketLinkSecondaryButton(
                        label = t("管理", "Manage"),
                        compact = true,
                        onClick = { DeviceLinkComposeSheets.showDeviceLinkSheet(host) },
                    )
                }
            }
        }
    }

    @Composable
    private fun PcSyncEmptyListCard(t: WorkspaceStrings) {
        val colors = LocalGlassColors.current
        GlasmioCard(Modifier.fillMaxWidth().pocketReduceBorder(PocketCardShape)) {
            Column(
                Modifier.fillMaxWidth().padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    t("电脑端暂未勾选同步环境", "No desktop environments synced yet"),
                    style = PocketType.rowTitle.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.content,
                )
                Text(
                    t(
                        "在电脑 LumaBrowse 右键任意窗口选择「同步到手机」，或点击右上角刷新同步，即可直接在这里一键打开。",
                        "In LumaBrowse on Windows, toggle Sync to Phone on any profile and tap Sync above."
                    ),
                    style = PocketType.rowSubtitle,
                    color = colors.secondaryContent,
                )
            }
        }
    }

    @Composable
    private fun PcSyncedEnvCard(rec: SyncedEnvironmentUi, t: WorkspaceStrings) {
        val colors = LocalGlassColors.current
        val routeText = if (rec.preferPcTunnel) t("电脑同 IP 隧道", "PC same-IP tunnel")
        else t("独立同步代理", "Standalone proxy")
        val geo = rec.geo
        val metaParts = buildList {
            if (rec.groupName.isNotBlank()) add(rec.groupName)
            if (geo.isNotBlank()) add(geo)
            if (rec.cookieCount > 0) add("${rec.cookieCount}\u00A0Cookie")
            if (rec.vaultCount > 0) add("${rec.vaultCount}\u00A0账号")
            if (rec.openTabCount > 0) add("${rec.openTabCount}\u00A0标签")
        }
        val initialChar = rec.name.trim().firstOrNull()?.toString() ?: "电"
        GlasmioCard(Modifier.fillMaxWidth().pocketReduceBorder(PocketCardShape)) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clickable {
                        if (rec.pcRunning) DeviceLinkComposeSheets.showHandoffSheet(host, rec)
                        else SyncedBrowserActivity.launch(host, rec.syncUuid, false, null)
                    }
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(colors.accent.copy(alpha = if (colors.isDark) 0.22f else 0.12f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            initialChar,
                            style = PocketType.rowTitle.copy(fontWeight = FontWeight.Bold),
                            color = pluginInteractiveAccent(),
                        )
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                rec.name,
                                style = PocketType.rowTitle.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.content,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            if (rec.pinned) {
                                SfIcon("star.fill", null, size = 12.dp, tint = pluginInteractiveAccent())
                            }
                        }
                        if (metaParts.isNotEmpty()) {
                            Text(
                                metaParts.joinToString(" · "),
                                style = PocketType.rowSubtitle,
                                color = colors.secondaryContent,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    PocketLinkIconCircleButton(
                        systemName = "ellipsis",
                        contentDescription = t("更多操作", "More"),
                        onClick = { DeviceLinkComposeSheets.showSyncedEnvMenuSheet(host, rec) { refresh() } },
                    )
                }
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SemanticStatusPill(
                        label = routeText,
                        tone = if (rec.preferPcTunnel) StatusTone.POSITIVE else StatusTone.NEUTRAL,
                    )
                    if (rec.pcRunning) {
                        SemanticStatusPill(t("电脑运行中", "Running on PC"), StatusTone.WARNING)
                    } else if (rec.handedOff) {
                        SemanticStatusPill(t("已接力", "Handed off"), StatusTone.POSITIVE)
                    }
                    Spacer(Modifier.weight(1f))
                    PocketLinkPrimaryButton(
                        label = if (rec.pcRunning) t("接力", "Handoff") else t("打开", "Open"),
                        compact = true,
                        onClick = {
                            if (rec.pcRunning) DeviceLinkComposeSheets.showHandoffSheet(host, rec)
                            else SyncedBrowserActivity.launch(host, rec.syncUuid, false, null)
                        },
                    )
                }
            }
        }
    }

    private fun filter(value: String) {
        host.activeFilter = value
        host.renderCached()
    }

    @Composable
    private fun Filters(t: WorkspaceStrings, values: UiRows<String>, current: String) {
        val haptics = LocalHapticFeedback.current
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            values.forEach { value ->
                val label = when (value) {
                    "" -> t("全部", "All")
                    WindowHomeActivity.FILTER_FAVORITE -> t("★ 收藏", "★ Favorites")
                    else -> value
                }
                val active = value == current
                GlasmioButton(
                    onClick = {
                        if (!active) {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            filter(value)
                        }
                    },
                    modifier = Modifier.semantics { selected = active },
                    size = GlasmioButtonSize.Medium,
                    emphasis = if (active) GlassEmphasis.Prominent else GlassEmphasis.Regular,
                ) { Text(label) }
            }
        }
    }

    @Composable
    private fun SelectionTools(t: WorkspaceStrings) {
        revision
        val all = host.visibleIds.isNotEmpty() && host.selectedIds.containsAll(host.visibleIds)
        val any = host.selectedIds.isNotEmpty()
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlasmioButton(onClick = host::selectVisible, size = GlasmioButtonSize.Small) {
                Text(if (all) t("取消全选", "Deselect all") else t("全选", "Select all"))
            }
            GlasmioButton(onClick = { host.batchGroup() }, enabled = any, size = GlasmioButtonSize.Small) {
                Text(t("批量分组", "Group"))
            }
            GlasmioButton(onClick = { host.batchFavorite(true) }, enabled = any, size = GlasmioButtonSize.Small) {
                Text(t("收藏", "Favorite"))
            }
            GlasmioButton(onClick = { host.batchFavorite(false) }, enabled = any, size = GlasmioButtonSize.Small) {
                Text(t("取消收藏", "Unfavorite"))
            }
        }
    }

    @Composable
    private fun EmptySpaces(t: WorkspaceStrings) {
        Column(Modifier.fillMaxWidth().padding(top = 48.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            GlasmioContentUnavailableView(
                GlasmioContentUnavailableConfiguration.empty(
                    t("还没有环境", "No environments yet"),
                    t("创建独立浏览器环境，隔离指纹、代理与登录状态",
                        "Create separate browser environments with independent fingerprints, proxies and sign-ins."),
                    systemName = "square.stack.3d.up",
                ),
            )
            GlasmioButton(onClick = host::createWindow, emphasis = GlassEmphasis.Prominent,
                size = GlasmioButtonSize.Large) { Text(t("新建环境", "Create environment")) }
        }
    }

    private fun network(row: JSONObject, t: WorkspaceStrings): String = when (val mode = row.optString("mode")) {
        "内置网络" -> t(mode, "Built-in network")
        "手机网络" -> t(mode, "Device network")
        "" -> t("暂无线路", "No route")
        else -> mode
    }

    private fun recentUse(row: JSONObject, t: WorkspaceStrings, now: Long): String {
        val opened = row.optLong("opened")
        if (!t.english) return WindowHomeActivity.recentUse(opened, now)
        val elapsed = (now - opened).coerceAtLeast(0)
        return when {
            opened <= 0 -> "Never opened"
            elapsed < 60_000 -> "Just now"
            elapsed < 3_600_000 -> "${elapsed / 60_000}m ago"
            elapsed < 86_400_000 -> "${elapsed / 3_600_000}h ago"
            elapsed < 604_800_000 -> "${elapsed / 86_400_000}d ago"
            else -> WindowHomeActivity.recentUse(opened, now)
        }
    }

    private fun status(row: JSONObject, t: WorkspaceStrings): String? = when {
        row.optString("problem").isNotBlank() -> t("需处理", "Review")
        row.optInt("slot") in host.workbench.activeSlots -> t("运行中", "Running")
        else -> null
    }

    @Composable
    private fun Emblem(slot: Int) {
        PocketThemeState.revision
        WorkspaceVectorGlyph(EnvironmentPresentation.glyph(slot), Color(EnvironmentWorkspaceStyle.emblemColor(slot)),
            Modifier.size(40.dp))
    }

    @Composable
    private fun CardModeToggle(detailed: Boolean, t: WorkspaceStrings, onSelect: (Boolean) -> Unit) {
        PocketThemeState.revision
        val colors = LocalGlassColors.current
        val haptics = LocalHapticFeedback.current
        val trackBg = when {
            colors.isDark -> Color(0xFF1F1F23)
            AppAppearance.warm() -> Color(0xFFE6DCCB)
            else -> Color(0xFFE5E5EA)
        }
        val thumbBg = when {
            colors.isDark -> Color(0xFF3A3A3F)
            AppAppearance.warm() -> Color(0xFFFFFDF6)
            else -> Color.White
        }
        Row(
            Modifier
                .clip(CircleShape)
                .background(trackBg)
                .pocketReduceBorder(CircleShape)
                .padding(2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            listOf(false to t("简洁", "Compact"), true to t("详细", "Detailed")).forEach { (isDet, label) ->
                val active = isDet == detailed
                Box(
                    Modifier
                        .clip(CircleShape)
                        .then(if (active) Modifier.background(thumbBg) else Modifier)
                        .semantics {
                            role = Role.Tab
                            selected = active
                        }
                        .clickable {
                            if (!active) {
                                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                onSelect(isDet)
                            }
                        }
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        label,
                        style = PocketType.pill.copy(
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                        ),
                        color = if (active) colors.content else colors.secondaryContent,
                        maxLines = 1,
                    )
                }
            }
        }
    }

    @Composable
    private fun QuickActionChip(symbol: String, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
        PocketThemeState.revision
        val colors = LocalGlassColors.current
        val chipBg = when {
            colors.isDark -> Color(0xFF28282C)
            AppAppearance.warm() -> Color(0xFFEEE7DA)
            else -> Color(0xFFF0F0F5)
        }
        Row(
            modifier = modifier
                .heightIn(min = 34.dp)
                .clip(CircleShape)
                .background(chipBg)
                .pocketReduceBorder(CircleShape)
                .clickable(onClick = onClick)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
        ) {
            SfIcon(symbol, null, size = 13.5.dp, tint = colors.accent)
            Text(
                label,
                style = PocketType.chip,
                color = colors.content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    @Composable
    private fun Space(
        ui: SpaceRowUi, currentRow: () -> JSONObject?, tablet: Boolean, detailed: Boolean, separator: Boolean, selecting: Boolean,
        swipes: GlasmioSwipeActionsState, t: WorkspaceStrings,
    ) {
        val colors = LocalGlassColors.current
        val title: @Composable () -> Unit = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                if (ui.favorite) {
                    SfIcon("star.fill", t("已收藏", "Favorite"), size = 13.dp, tint = colors.accent)
                }
                Text(ui.name, style = PocketType.rowTitle, color = colors.content,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (detailed && ui.isDefault) {
                    Text(
                        t("默认", "Default"),
                        style = PocketType.pill,
                        color = if (colors.isDark) Color(0xFF409CFF) else colors.accent,
                        maxLines = 1,
                    )
                }
            }
        }
        val subtitle: @Composable () -> Unit = {
            Text(if (detailed) ui.detailLine else ui.metadata, style = PocketType.rowSubtitle,
                color = colors.secondaryContent, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        val menu: @Composable () -> Unit = {
            if (selecting) SfIcon(if (ui.checked) "checkmark.circle.fill" else "circle",
                null, tint = if (ui.checked) colors.accent else colors.tertiaryContent)
            else SpaceMenu(ui.name, currentRow, t)
        }
        val modifier = Modifier.fillMaxWidth()
            .then(if (ui.checked) Modifier.background(colors.accent.copy(alpha = .10f)) else Modifier)
            .semantics { selected = ui.checked }
            .combinedClickable(
                onClick = {
                    val row = currentRow() ?: return@combinedClickable
                    when {
                        selecting -> host.toggleSelection(row)
                        tablet -> host.workbench.inspect(row)
                        else -> host.workbench.openBrowser(row)
                    }
                },
                onLongClick = { currentRow()?.let(host::toggleSelection) },
                onLongClickLabel = t("多选", "Select"),
            )
        GlasmioListSwipeActions(
            state = swipes, enabled = !selecting,
            leadingSwipeActions = GlasmioSwipeActionsConfiguration(listOf(
                GlasmioContextualAction(
                    title = if (ui.favorite) t("取消收藏", "Unfavorite") else t("收藏", "Favorite"),
                    systemName = "star.fill", backgroundColor = Color(0xFFFF9500),
                ) {
                    val row = currentRow() ?: return@GlasmioContextualAction
                    val identity = WindowHomeActivity.selectionIdentity(row)
                    if (identity != null) {
                        val catalog = ProfileCatalog.get(host)
                        host.saveMenuChoice(catalog, identity) { catalog.favorite(ui.slot, !ui.favorite) }
                    }
                },
            )),
            trailingSwipeActions = GlasmioSwipeActionsConfiguration(listOf(
                GlasmioContextualAction(title = t("网络", "Network"), systemName = "network",
                    backgroundColor = colors.accent) { currentRow()?.let { host.openExpected(it, "network", false) } },
                GlasmioContextualAction(title = t("编辑", "Edit"), systemName = "slider.horizontal.3") {
                    currentRow()?.let { host.openExpected(it, "edit", false) }
                },
            ), performsFirstActionWithFullSwipe = false),
        ) {
            if (tablet) {
                Column(modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween) {
                        Emblem(ui.slot)
                        menu()
                    }
                    title()
                    subtitle()
                    if (ui.liveLabel != null && !selecting) {
                        Box(Modifier.padding(top = 4.dp), contentAlignment = Alignment.CenterStart) {
                            StatusPill(ui.hasProblem, ui.liveLabel, currentRow)
                        }
                    }
                }
            } else if (detailed) {
                Column(modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Emblem(ui.slot)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            title()
                            subtitle()
                        }
                        if (!selecting) {
                            if (ui.liveLabel != null) {
                                StatusPill(ui.hasProblem, ui.liveLabel, currentRow)
                            } else {
                                SemanticStatusPill(t("未运行", "Idle"), StatusTone.NEUTRAL, muted = true)
                            }
                        }
                        menu()
                    }
                    if (!selecting) {
                        Spacer(Modifier.fillMaxWidth().height(0.5.dp).background(colors.separator))
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            QuickActionChip("network", t("切换网络", "Network"), Modifier.weight(1f)) {
                                currentRow()?.let { host.openExpected(it, "network", false) }
                            }
                            QuickActionChip("info.circle", t("环境概览", "Overview"), Modifier.weight(1f)) {
                                currentRow()?.let { host.openExpected(it, "overview", true) }
                            }
                            QuickActionChip("lock.shield", t("密码本", "Vault"), Modifier.weight(1f)) {
                                currentRow()?.let { vault(it, t) }
                            }
                        }
                    }
                }
            } else {
                GlasmioListRow(
                    titleContent = title, subtitleContent = subtitle, modifier = modifier,
                    leading = { Emblem(ui.slot) }, showTopSeparator = separator, showDisclosure = false,
                    trailing = {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (ui.liveLabel != null && !selecting) StatusPill(ui.hasProblem, ui.liveLabel, currentRow)
                            menu()
                        }
                    },
                )
            }
        }
    }

    @Composable
    private fun StatusPill(hasProblem: Boolean, label: String, rowProvider: () -> JSONObject?) {
        SemanticStatusPill(
            label = label,
            tone = if (hasProblem) StatusTone.WARNING else StatusTone.POSITIVE,
            onClick = {
                val row = rowProvider() ?: return@SemanticStatusPill
                if (hasProblem) host.openExpected(row, "network", false)
                else host.workbench.openBrowser(row)
            },
        )
    }

    private fun vault(row: JSONObject, t: WorkspaceStrings) {
        val slot = row.optInt("slot")
        host.snapshotWorker.execute {
            val valid = EnvironmentWorkspacePolicy.sameIdentity(row, ProfileCatalog.get(host).item(slot))
            host.runOnUiThread {
                if (!host.isDestroyed && !host.isFinishing) {
                    if (valid) EnvironmentVaultUi.showForEnvironment(host, slot)
                    else host.showProblem(t("环境已变化，请刷新后重新选择", "The environment changed. Refresh and try again."))
                }
            }
        }
    }

    private fun exportTitle(t: WorkspaceStrings) =
        t("导出 ", "Export ") + if (PocketRustCore.isNativeActive()) "PCENV.v2" else "PCENV.v1"

    @Composable
    private fun SpaceMenu(name: String, rowProvider: () -> JSONObject?, t: WorkspaceStrings) {
        var expanded by remember { mutableStateOf(false) }
        // GlasmioMenu hosts the native GlasmioContextMenu and owns the anchor morph.
        GlasmioMenu(
            expanded = expanded, onExpandedChange = { expanded = it }, itemCount = 7,
            anchor = { open ->
                GlasmioIconButton(open, modifier = Modifier.size(36.dp)) {
                    SfIcon("ellipsis", t("管理 ", "Manage ") + name)
                }
            },
        ) { backdrop, close ->
            GlasmioMenuItem(t("打开浏览器", "Open browser"), { close(); rowProvider()?.let(host.workbench::openBrowser) },
                systemName = "safari", backdrop = backdrop)
            GlasmioMenuItem(t("网络配置", "Network"), { close(); rowProvider()?.let { host.openExpected(it, "network", false) } },
                systemName = "network", backdrop = backdrop)
            GlasmioMenuItem(t("编辑环境", "Edit environment"), { close(); rowProvider()?.let { host.openExpected(it, "edit", false) } },
                systemName = "slider.horizontal.3", backdrop = backdrop)
            GlasmioMenuItem(t("密码本 / 2FA", "Passwords / 2FA"), { close(); rowProvider()?.let { vault(it, t) } },
                systemName = "lock.shield", backdrop = backdrop)
            GlasmioMenuItem(t("速记与分组", "Notes & group"), { close(); rowProvider()?.let(host::metadata) },
                systemName = "text.pad.header", backdrop = backdrop)
            GlasmioMenuItem(exportTitle(t), { close(); rowProvider()?.let(host.workbench::exportBundle) },
                systemName = "arrow.up.document", backdrop = backdrop)
            GlasmioMenuItem(t("更多管理…", "More actions…"), { close(); rowProvider()?.let(host::menu) },
                systemName = "ellipsis.circle", backdrop = backdrop)
        }
    }

    @Composable
    private fun Inspector(ui: InspectorUi, t: WorkspaceStrings, current: () -> JSONObject) {
        revision
        val colors = LocalGlassColors.current
        val model = host.workbench
        val live = ui.status
        val protection = when {
            !model.fingerprintReady -> t("待网页确认", "Awaiting page")
            model.protectedMode -> t("防护模式", "Protected")
            else -> t("兼容模式", "Compatibility")
        }
        val device = if (model.desktop) t("电脑版", "Desktop") else t("手机版", "Mobile")
        val score = if (model.score >= 0) " · ${model.score} / 100" else ""
        val route = if (model.verified) t("内置网络 · 已核验", "Built-in network · Verified") else ui.route
        val scroll = rememberScrollState()
        GlasmioCard(Modifier.fillMaxWidth().pocketReduceBorder(PocketCardShape)) {
            Box(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().verticalScroll(scroll)) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Emblem(ui.slot)
                            Column(Modifier.weight(1f)) {
                                Text(ui.name, style = IosTypography.headline, color = colors.content,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(live ?: t("未运行", "Inactive"), style = IosTypography.footnote,
                                    color = if (ui.hasProblem) colors.destructive else colors.secondaryContent)
                            }
                        }
                        Reading(t("代理线路", "Route"), route)
                        Reading(t("出口 IP", "Exit IP"), model.exitIp.ifBlank { "—" }, monospace = true)
                        Reading(t("指纹防护", "Fingerprint"), "$device · $protection$score")
                        GlasmioButton(
                            onClick = { model.openBrowser(current()) }, emphasis = GlassEmphasis.Prominent,
                            size = GlasmioButtonSize.Large, modifier = Modifier.fillMaxWidth(),
                        ) { Text(t("打开浏览器", "Open browser")) }
                    }
                    GlasmioListRow(t("网络配置", "Network"), systemName = "network", showTopSeparator = false,
                        onClick = { host.openExpected(current(), "network", false) })
                    GlasmioListRow(t("编辑环境", "Edit environment"), systemName = "slider.horizontal.3",
                        onClick = { host.openExpected(current(), "edit", false) })
                    GlasmioListRow(t("密码本 / 2FA", "Passwords / 2FA"), systemName = "lock.shield",
                        onClick = { vault(current(), t) })
                    GlasmioListRow(t("速记与分组", "Notes & group"), systemName = "text.pad.header",
                        onClick = { host.metadata(current()) })
                    GlasmioListRow(exportTitle(t), systemName = "arrow.up.document", onClick = { model.exportBundle(current()) })
                }
                val more by remember(scroll) { derivedStateOf { scroll.canScrollForward } }
                if (more) {
                    val fadeBrush = remember(colors.elevatedBackground) {
                        Brush.verticalGradient(
                            0.0f to Color.Transparent,
                            1.0f to colors.elevatedBackground,
                        )
                    }
                    Box(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(24.dp)
                            .background(fadeBrush)
                    )
                }
            }
        }
    }

    @Composable
    private fun Reading(label: String, value: String, monospace: Boolean = false) {
        val colors = LocalGlassColors.current
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Spacer(Modifier.fillMaxWidth().height(0.5.dp).background(colors.separator))
            Text(label, style = IosTypography.footnote, color = colors.secondaryContent)
            Text(value, style = IosTypography.subheadline, color = colors.content,
                fontFamily = if (monospace) FontFamily.Monospace else IosTypography.fontFamily)
        }
    }
}
