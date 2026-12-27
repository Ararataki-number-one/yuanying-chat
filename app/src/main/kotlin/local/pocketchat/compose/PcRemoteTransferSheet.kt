package local.pocketchat

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.capsule.ContinuousRoundedRectangle
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.scaffold.GlasmioProgressIndicator
import io.github.neoruaa.glasmio.ui.*
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Plugin #7: PC Remote Transfer & Cross-Device Workbench Sync sheet.
 *
 * - Tab 0 (`远程代下队列`): Submit video (yt-dlp) or 17-drive cloud links to paired Windows LumaBrowse,
 *   monitor live transfer progress, and pull completed files via `/lumapocket/blob/1` with .part resume
 *   + mandatory SHA-256 verification directly into Downloads.
 * - Tab 1 (`工作台互通`): Bidirectional `workbench.sync` for Bento memos/checklists, cloud drive bookmarks,
 *   and custom web tools with 1-tap Parse / Offload actions.
 *
 * Strictly zero duplicate `.imePadding()`, zero AGSL inside scrolling rows, and >= 4.5:1 / >= 3.05:1 WCAG AA.
 */
internal object PcRemoteTransferSheet {
    private val SUB_CARD_SHAPE = ContinuousRoundedRectangle(14.dp)

    @JvmStatic
    fun show(
        a: Activity,
        plugin: PluginStore.InstalledPlugin? = null,
        initialTab: Int = 0,
        initialInput: String = "",
        initialKind: String = "video",
    ) {
        val s = a.settingsStrings()
        PocketGlasmioDialogs.sheet(a, s("电脑代下与快传", "PC Remote Transfer"), bottomFade = false) { close ->
            val colors = LocalGlassColors.current
            val dark = colors.isDark
            val warm = AppAppearance.warm()
            val haptics = LocalHapticFeedback.current
            val sheetCanvas = pluginSheetCanvas()
            val sheetPadding = LocalGlasmioSheetContentPadding.current
            val scroll = rememberScrollState()
            val canScrollDown by remember(scroll) { derivedStateOf { scroll.canScrollForward } }
            val reportBlur = LocalSheetScrollProgress.current
            LaunchedEffect(scroll, reportBlur) {
                snapshotFlow { (scroll.value / 24f).coerceIn(0f, 1f) }.collect {
                    reportBlur?.invoke(it)
                }
            }
            val footerFade = remember(sheetCanvas) {
                Brush.verticalGradient(listOf(Color.Transparent, sheetCanvas))
            }
            val imeOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0

            var activeTab by remember { mutableIntStateOf(initialTab.coerceIn(0, 1)) }
            var linkRev by remember { mutableIntStateOf(0) }
            DisposableEffect(Unit) {
                val listener = Runnable { linkRev++ }
                LumaLinkManager.addListener(listener)
                onDispose { LumaLinkManager.removeListener(listener) }
            }

            val peers = LinkSnapshots.peers.observe(a)
            val primaryPeer = peers.firstOrNull()
            val telemetry = remember(linkRev, primaryPeer?.nodeId) {
                if (primaryPeer != null) LumaLinkNode.telemetry(primaryPeer.nodeId)
                else LumaLinkNode.PeerTelemetry(LumaLinkNode.TransportKind.OFFLINE, -1L, 0L)
            }

            // Tab 0 state: Remote Download submission + live queue + blob pull-back
            val linkState = remember { TextFieldState(initialInput) }
            var submitKind by remember { mutableStateOf(if (initialKind == "cloud") "cloud" else "video") }
            var autoPullBack by remember { mutableStateOf(false) }
            var submitting by remember { mutableStateOf(false) }
            var loadingQueue by remember { mutableStateOf(false) }
            var tasks by remember {
                mutableStateOf<List<LumaLinkProtocol.RemoteDownloadTask>>(
                    SyncedWorkbenchStore.cachedRemoteTasks().toList()
                )
            }
            var pullingTaskId by remember { mutableStateOf<String?>(null) }
            var pullFraction by remember { mutableFloatStateOf(0f) }
            var pullBytesText by remember { mutableStateOf("") }
            var savedFromPull by remember { mutableStateOf("") }
            var queueError by remember { mutableStateOf("") }
            var queueNotice by remember { mutableStateOf("") }
            LaunchedEffect(linkRev, primaryPeer?.nodeId) {
                tasks = SyncedWorkbenchStore.cachedRemoteTasks().toList()
                if (primaryPeer != null && LinkStream.autoPullFailed(primaryPeer.nodeId))
                    queueError = "自动拉回未完成，请在队列中手动重试"
            }

            // Tab 1 state: Bidirectional Workbench Sync
            var syncingWorkbench by remember { mutableStateOf(false) }
            var workbenchNotice by remember { mutableStateOf("") }
            var workbenchError by remember { mutableStateOf("") }
            val boardEpoch by LinkSnapshots.boardRevision.collectAsState()
            val board by produceState<SyncedWorkbenchStore.Snapshot?>(null, boardEpoch) {
                value = withContext(Dispatchers.IO) { SyncedWorkbenchStore.loadLocalSnapshot(a) }
            }
            val memos = remember(board) { board?.memos.orEmpty().filterNot { it.deleted } }
            val cloudBookmarks = remember(board) { board?.cloudBookmarks.orEmpty().filterNot { it.deleted } }
            val webTools = remember(board) { board?.webTools.orEmpty().filterNot { it.deleted } }
            val environments = LinkSnapshots.environments.observe(a)

            fun refreshQueue() {
                if (primaryPeer == null || loadingQueue) return
                loadingQueue = true
                queueError = ""
                LumaLinkManager.fetchRemoteDownloadStatus(a, "", 20) { ok, list, msg ->
                    loadingQueue = false
                    if (ok && list != null) tasks = list
                    if (!ok && msg.isNotBlank()) queueError = msg
                }
            }

            fun submitTask(overrideKind: String? = null, overrideRaw: String? = null) {
                if (submitting) return
                val raw = (overrideRaw ?: linkState.text.toString()).trim()
                if (raw.isEmpty()) {
                    queueError = s("请先粘贴视频或网盘分享链接", "Paste a video or cloud-drive share link first")
                    return
                }
                val kind = overrideKind ?: submitKind
                submitting = true
                queueError = ""
                queueNotice = ""
                LumaLinkManager.submitRemoteDownload(a, kind, raw, "", "", autoPullBack) { ok, _, msg ->
                    submitting = false
                    if (ok) {
                        queueNotice = msg
                        if (overrideRaw == null) linkState.setTextAndPlaceCursorAtEnd("")
                        refreshQueue()
                    } else {
                        queueError = msg
                    }
                }
            }

            fun pullTaskFile(task: LumaLinkProtocol.RemoteDownloadTask) {
                if (pullingTaskId != null || primaryPeer == null) return
                pullingTaskId = task.taskId
                pullFraction = 0f
                pullBytesText = ""
                savedFromPull = ""
                queueError = ""
                queueNotice = ""
                val envName = if (task.syncUuid.isNotBlank()) {
                    environments.firstOrNull { it.syncUuid == task.syncUuid }?.name.orEmpty()
                } else ""
                val sourceLabel = if (envName.isNotBlank()) "来自电脑 · $envName" else "来自电脑 · 工作台"
                val fileName = task.fileName.ifBlank { task.title.ifBlank { "pc_download.bin" } }
                LumaLinkManager.pullRemoteBlobToDownloads(
                    a,
                    primaryPeer.nodeId,
                    task.blobTicketId,
                    fileName,
                    task.sha256,
                    "application/octet-stream",
                    sourceLabel,
                    { done, total ->
                        pullFraction = if (total > 0L) (done.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0.5f
                        pullBytesText = "${PluginManifest.formatBytes(done)} / ${PluginManifest.formatBytes(total)}"
                    },
                ) { ok, _, msg ->
                    pullingTaskId = null
                    if (ok) {
                        savedFromPull = msg
                        queueNotice = msg
                    } else {
                        queueError = msg
                    }
                }
            }

            fun triggerWorkbenchSync() {
                if (syncingWorkbench) return
                syncingWorkbench = true
                workbenchError = ""
                workbenchNotice = ""
                LumaLinkManager.syncWorkbenchNow(a) { ok, _, msg ->
                    syncingWorkbench = false
                    linkRev++
                    if (ok) workbenchNotice = msg else workbenchError = msg
                }
            }

            LaunchedEffect(primaryPeer?.nodeId) {
                if (primaryPeer != null) refreshQueue()
            }

            val controlBorder = pocketControlBorder(colors)
            val linkAccent = pluginInteractiveAccent()
            val subCardBg = if (dark) Color(0xFF25262B) else if (warm) Color(0xFFF3ECE1) else Color(0xFFF4F5F8)

            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(scroll)
                            .padding(
                                start = 16.dp,
                                end = 16.dp,
                                top = sheetPadding.calculateTopPadding() + 8.dp,
                                bottom = 28.dp,
                            ),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        // Peer Connection Banner
                        PocketSheetCard(Modifier.fillMaxWidth()) {
                            Row(
                                Modifier.fillMaxWidth().padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    Modifier
                                        .size(40.dp)
                                        .clip(ContinuousRoundedRectangle(12.dp))
                                        .background(colors.accent.copy(alpha = if (dark) 0.22f else 0.12f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    SfIcon("desktopcomputer", null, size = 19.dp, tint = linkAccent)
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        primaryPeer?.name ?: s("尚未配对 Windows 电脑", "No PC Paired"),
                                        style = PocketType.rowTitle.copy(fontWeight = FontWeight.SemiBold),
                                        color = colors.content,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        if (primaryPeer != null) {
                                            val rtt = if (telemetry.rttMs >= 0) " · ${telemetry.rttMs}ms" else ""
                                            s("Iroh 加密 · 断点续传与 SHA-256$rtt", "Iroh E2EE · Resumable SHA-256$rtt")
                                        } else {
                                            s("先在「环境 → 电脑互通」扫码绑定 LumaBrowse", "Pair LumaBrowse in Spaces → PC Link first")
                                        },
                                        style = PocketType.rowSubtitle,
                                        color = colors.secondaryContent,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                val (statusText, statusTone) = when {
                                    primaryPeer == null -> s("未配对", "Unpaired") to StatusTone.NEUTRAL
                                    telemetry.kind == LumaLinkNode.TransportKind.DIRECT -> s("直连", "Direct") to StatusTone.POSITIVE
                                    telemetry.kind == LumaLinkNode.TransportKind.RELAY -> s("中继", "Relay") to StatusTone.POSITIVE
                                    else -> s("已配对", "Paired") to StatusTone.POSITIVE
                                }
                                SemanticStatusPill(statusText, statusTone)
                            }
                        }

                        if (primaryPeer == null) {
                            PocketSheetCard(Modifier.fillMaxWidth()) {
                                Column(
                                    Modifier.fillMaxWidth().padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(
                                        s("配对电脑后即可使用远程代下与隔空快传", "Pair your PC to unlock Remote Transfer"),
                                        style = PocketType.rowTitle.copy(fontWeight = FontWeight.SemiBold),
                                        color = colors.content,
                                    )
                                    Text(
                                        s("支持将 B站/YouTube/小红书 与 17 家网盘链接交给电脑高速代下，拉回手机下载中心并同步 Bento 便签与网盘收藏。",
                                            "Offload videos & 17 cloud drives to desktop LumaBrowse, pull files with SHA-256 verification, and sync Bento widgets."),
                                        style = PocketType.rowSubtitle,
                                        color = colors.secondaryContent,
                                    )
                                    PocketLinkPrimaryButton(
                                        label = s("前往配对电脑", "Pair Desktop Now"),
                                        icon = "qrcode.viewfinder",
                                        onClick = {
                                            close()
                                            DeviceLinkComposeSheets.showDeviceLinkSheet(a)
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                }
                            }
                        } else {
                            // Top Segmented Switcher
                            PocketSegmentedControl(
                                items = listOf(
                                    0 to s("远程代下队列", "Remote Queue"),
                                    1 to s("工作台互通", "Workbench Sync"),
                                ),
                                selected = activeTab,
                                onSelected = { activeTab = it },
                                modifier = Modifier.fillMaxWidth(),
                            )

                            if (activeTab == 0) {
                                // ---- TAB 0: Remote Download Submission + Live Queue ----
                                PocketSheetCard(Modifier.fillMaxWidth()) {
                                    Column(
                                        Modifier.fillMaxWidth().padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Text(
                                                s("分享链接或下载口令", "Share link or URL"),
                                                style = PocketType.rowTitle.copy(fontWeight = FontWeight.SemiBold),
                                                color = colors.content,
                                            )
                                            PocketLinkSecondaryButton(
                                                label = s("粘贴", "Paste"),
                                                onClick = {
                                                    val clip = readClipboardText(a).trim()
                                                    if (clip.isNotEmpty()) {
                                                        linkState.setTextAndPlaceCursorAtEnd(clip)
                                                        if (CloudDriveResolver.looksLikeCloudShare(clip)) submitKind = "cloud"
                                                        else if (MediaLinkResolver.looksLikeMediaShare(clip)) submitKind = "video"
                                                        queueError = ""
                                                    }
                                                },
                                                compact = true,
                                            )
                                        }
                                        PluginInputWell(
                                            label = "",
                                            state = linkState,
                                            placeholder = s("粘贴 B站 / 抖音 / 小红书 / 17 家网盘分享链接…", "Paste video or cloud-drive link…"),
                                            singleLine = false,
                                            minLines = 2,
                                            maxLines = 3,
                                        )

                                        // Kind selector pills
                                        val (ctaBg, ctaInk) = pocketPrimaryCtaColors()
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            listOf(
                                                "video" to s("视频（yt-dlp）", "Video (yt-dlp)"),
                                                "cloud" to s("网盘（17 家）", "Cloud (17 Drives)"),
                                            ).forEach { (k, lbl) ->
                                                val picked = submitKind == k
                                                Box(
                                                    Modifier
                                                        .weight(1f)
                                                        .height(34.dp)
                                                        .clip(CircleShape)
                                                        .background(if (picked) ctaBg else subCardBg)
                                                        .then(if (!picked) Modifier.border(0.75.dp, controlBorder, CircleShape) else Modifier)
                                                        .clickable(role = Role.RadioButton) {
                                                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                                            submitKind = k
                                                        }
                                                        .semantics { selected = picked },
                                                    contentAlignment = Alignment.Center,
                                                ) {
                                                    Text(
                                                        lbl,
                                                        fontSize = 12.5.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = if (picked) ctaInk else colors.content,
                                                        maxLines = 1,
                                                    )
                                                }
                                            }
                                        }

                                        // Optional auto-pull toggle row
                                        Row(
                                            Modifier
                                                .fillMaxWidth()
                                                .clip(SUB_CARD_SHAPE)
                                                .background(subCardBg)
                                                .clickable {
                                                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                                    autoPullBack = !autoPullBack
                                                }
                                                .padding(horizontal = 12.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Column(Modifier.weight(1f)) {
                                                Text(
                                                    s("下完自动拉回手机下载中心", "Auto-pull to Downloads when done"),
                                                    style = PocketType.rowTitle.copy(fontSize = 13.5.sp),
                                                    color = colors.content,
                                                )
                                                Text(
                                                    s("电脑完成后经 /lumapocket/blob/1 校验 SHA-256 传回", "Streams back over /lumapocket/blob/1 with SHA-256"),
                                                    style = PocketType.rowSubtitle.copy(fontSize = 11.5.sp),
                                                    color = colors.secondaryContent,
                                                )
                                            }
                                            SfIcon(
                                                if (autoPullBack) "checkmark.circle.fill" else "circle",
                                                null,
                                                size = 22.dp,
                                                tint = if (autoPullBack) linkAccent else colors.tertiaryContent,
                                            )
                                        }

                                        PocketLinkPrimaryButton(
                                            label = if (submitting) s("正在提交至电脑队列…", "Submitting to PC…")
                                            else s("提交给电脑高速代下", "Submit to PC Queue"),
                                            icon = "arrow.up.circle.fill",
                                            enabled = !submitting,
                                            onClick = { submitTask() },
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                }

                                if (queueError.isNotBlank()) SettingsNotice(queueError, true)
                                if (queueNotice.isNotBlank()) {
                                    PocketSheetCard(Modifier.fillMaxWidth()) {
                                        Row(
                                            Modifier.fillMaxWidth().padding(12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            SfIcon("checkmark.seal.fill", null, size = 18.dp, tint = if (dark) Color(0xFF34D38B) else Color(0xFF17602E))
                                            Text(
                                                queueNotice,
                                                style = PocketType.rowSubtitle.copy(fontWeight = FontWeight.Medium),
                                                color = colors.content,
                                                modifier = Modifier.weight(1f),
                                            )
                                            if (savedFromPull.isNotBlank()) {
                                                PocketLinkSecondaryButton(
                                                    label = s("查看下载", "Downloads"),
                                                    onClick = {
                                                        close()
                                                        WorkspaceNavigation.selectPage(a, AppHub.EXTENSIONS, AppHub.DOWNLOADS)
                                                    },
                                                    compact = true,
                                                )
                                            }
                                        }
                                    }
                                }

                                // Queue Header + Refresh
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        s("电脑传输队列（${tasks.size}）", "PC Transfer Queue (${tasks.size})"),
                                        style = PocketType.sectionTitle,
                                        color = colors.secondaryContent,
                                    )
                                    PocketLinkSecondaryButton(
                                        label = if (loadingQueue) s("刷新中…", "Refreshing…") else s("刷新队列", "Refresh"),
                                        enabled = !loadingQueue,
                                        onClick = ::refreshQueue,
                                        compact = true,
                                    )
                                }

                                if (loadingQueue && tasks.isEmpty()) {
                                    PocketSheetCard(Modifier.fillMaxWidth()) {
                                        Box(Modifier.fillMaxWidth().padding(22.dp), contentAlignment = Alignment.Center) {
                                            GlasmioProgressIndicator()
                                        }
                                    }
                                } else if (tasks.isEmpty()) {
                                    PocketSheetCard(Modifier.fillMaxWidth()) {
                                        Column(
                                            Modifier.fillMaxWidth().padding(18.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            SfIcon("tray", null, size = 24.dp, tint = colors.tertiaryContent)
                                            Text(
                                                s("电脑传输队列为空", "PC transfer queue is empty"),
                                                style = PocketType.rowTitle,
                                                color = colors.content,
                                            )
                                            Text(
                                                s("粘贴视频或网盘链接提交后，这里会实时显示电脑下载进度与拉回按钮。",
                                                    "Submitted video or cloud-drive tasks will appear here with live progress and pull-back buttons."),
                                                style = PocketType.rowSubtitle,
                                                color = colors.secondaryContent,
                                            )
                                        }
                                    }
                                } else {
                                    tasks.forEach { task ->
                                        val isPulling = pullingTaskId == task.taskId
                                        val (pillText, pillTone) = when {
                                            task.isCompleted() -> s("已完成", "Done") to StatusTone.POSITIVE
                                            task.isFailed() -> s("失败", "Failed") to StatusTone.DANGER
                                            task.status == "running" || task.status == "downloading" ->
                                                "${task.percent.toInt()}%" to StatusTone.WARNING
                                            else -> s("排队中", "Queued") to StatusTone.NEUTRAL
                                        }
                                        PocketSheetCard(Modifier.fillMaxWidth()) {
                                            Column(
                                                Modifier.fillMaxWidth().padding(14.dp),
                                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                Row(
                                                    Modifier.fillMaxWidth(),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                ) {
                                                    Text(
                                                        task.title.ifBlank { task.fileName.ifBlank { task.taskId } },
                                                        style = PocketType.rowTitle.copy(fontWeight = FontWeight.SemiBold),
                                                        color = colors.content,
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f),
                                                    )
                                                    SemanticStatusPill(pillText, pillTone)
                                                }
                                                val sourceBadge = if (task.source == "cloud") s("网盘代下", "Cloud") else s("视频代下", "Video")
                                                val sizeMeta = if (task.totalBytes > 0L) {
                                                    if (task.isCompleted()) PluginManifest.formatBytes(task.totalBytes)
                                                    else "${PluginManifest.formatBytes(task.downloadedBytes)} / ${PluginManifest.formatBytes(task.totalBytes)}"
                                                } else ""
                                                val metaLine = listOf(sourceBadge, sizeMeta, task.speedText, task.etaText)
                                                    .filter { it.isNotBlank() }
                                                    .joinToString(" · ")
                                                if (metaLine.isNotBlank()) {
                                                    Text(
                                                        metaLine,
                                                        style = PocketType.rowSubtitle.copy(fontFeatureSettings = "tnum"),
                                                        color = colors.secondaryContent,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }

                                                // Progress bar when downloading or pulling back
                                                if (!task.isCompleted() && !task.isFailed() || isPulling) {
                                                    val frac = if (isPulling) pullFraction
                                                    else (task.percent.toFloat() / 100f).coerceIn(0.04f, 1f)
                                                    Box(
                                                        Modifier
                                                            .fillMaxWidth()
                                                            .height(6.dp)
                                                            .clip(CircleShape)
                                                            .background(if (dark) Color(0xFF2C2C34) else Color(0xFFE4E4EA)),
                                                    ) {
                                                        Box(
                                                            Modifier
                                                                .fillMaxHeight()
                                                                .fillMaxWidth(frac)
                                                                .clip(CircleShape)
                                                                .background(if (isPulling) Color(0xFF17803D) else pocketPrimaryCtaColors().first),
                                                        )
                                                    }
                                                }

                                                if (task.error.isNotBlank()) {
                                                    Text(task.error, style = PocketType.rowSubtitle, color = colors.destructive)
                                                }

                                                if (task.canPullBack()) {
                                                    PocketLinkPrimaryButton(
                                                        label = if (isPulling) {
                                                            s("拉回校验中 $pullBytesText…", "Pulling $pullBytesText…")
                                                        } else {
                                                            s("拉回下载中心", "Pull to Downloads")
                                                        },
                                                        icon = "arrow.down.circle.fill",
                                                        enabled = pullingTaskId == null,
                                                        onClick = { pullTaskFile(task) },
                                                        modifier = Modifier.fillMaxWidth(),
                                                        compact = true,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            } else {
                                // ---- TAB 1: Bidirectional Bento Workbench Sync ----
                                PocketSheetCard(Modifier.fillMaxWidth()) {
                                    Column(
                                        Modifier.fillMaxWidth().padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            SyncMetricTile(s("便签/待办", "Memos"), memos.size.toString(), Modifier.weight(1f), subCardBg)
                                            SyncMetricTile(s("网盘收藏", "Bookmarks"), cloudBookmarks.size.toString(), Modifier.weight(1f), subCardBg)
                                            SyncMetricTile(s("快捷工具", "Web Tools"), webTools.size.toString(), Modifier.weight(1f), subCardBg)
                                        }
                                        Text(
                                            s("基于时间戳与墓碑增量双向合并；双方并发修改便签或网盘提取码时自动保留冲突副本，不静默丢数据。",
                                                "Incremental tombstone-safe merge; concurrent edits preserve conflict copies without losing notes or extract codes."),
                                            style = PocketType.rowSubtitle,
                                            color = colors.secondaryContent,
                                        )
                                        PocketLinkPrimaryButton(
                                            label = if (syncingWorkbench) s("正在双向同步工作台…", "Syncing Workbench…")
                                            else s("立即双向同步", "Sync Workbench Now"),
                                            icon = "arrow.triangle.2.circlepath",
                                            enabled = !syncingWorkbench,
                                            onClick = ::triggerWorkbenchSync,
                                            modifier = Modifier.fillMaxWidth(),
                                        )
                                    }
                                }

                                if (workbenchError.isNotBlank()) SettingsNotice(workbenchError, true)
                                if (workbenchNotice.isNotBlank()) {
                                    PocketSheetCard(Modifier.fillMaxWidth()) {
                                        Row(
                                            Modifier.fillMaxWidth().padding(12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            SfIcon("checkmark.seal.fill", null, size = 18.dp, tint = if (dark) Color(0xFF34D38B) else Color(0xFF17602E))
                                            Text(workbenchNotice, style = PocketType.rowSubtitle.copy(fontWeight = FontWeight.Medium), color = colors.content)
                                        }
                                    }
                                }

                                // Synced Cloud Drive Bookmarks
                                PocketSheetGroupTitle(s("跨端网盘收藏夹（${cloudBookmarks.size}）", "Synced Cloud Bookmarks (${cloudBookmarks.size})"))
                                if (cloudBookmarks.isEmpty()) {
                                    PocketSheetCard(Modifier.fillMaxWidth()) {
                                        Text(
                                            s("暂无同步的网盘收藏，点击上方「立即双向同步」拉取电脑端网盘收藏夹。",
                                                "No synced cloud bookmarks yet. Tap Sync Workbench Now to pull from PC."),
                                            style = PocketType.rowSubtitle,
                                            color = colors.secondaryContent,
                                            modifier = Modifier.padding(14.dp),
                                        )
                                    }
                                } else {
                                    cloudBookmarks.forEach { bm ->
                                        PocketSheetCard(Modifier.fillMaxWidth()) {
                                            Column(
                                                Modifier.fillMaxWidth().padding(14.dp),
                                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                            ) {
                                                Row(
                                                    Modifier.fillMaxWidth(),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                ) {
                                                    Text(
                                                        bm.title.ifBlank { bm.cleanUrl },
                                                        style = PocketType.rowTitle.copy(fontWeight = FontWeight.SemiBold),
                                                        color = colors.content,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.weight(1f),
                                                    )
                                                    if (bm.providerName.isNotBlank()) {
                                                        SemanticStatusPill(bm.providerName, StatusTone.POSITIVE)
                                                    }
                                                }
                                                Text(
                                                    bm.cleanUrl + if (bm.extractCode.isNotBlank()) " · 提取码 ${bm.extractCode}" else "",
                                                    style = PocketType.rowSubtitle.copy(fontFamily = FontFamily.Monospace),
                                                    color = colors.secondaryContent,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Row(
                                                    Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                ) {
                                                    PocketLinkSecondaryButton(
                                                        label = s("手机解析", "Parse Here"),
                                                        onClick = {
                                                            close()
                                                            CloudDrivePluginSheet.show(a, null, bm.cleanUrl, bm.extractCode)
                                                        },
                                                        modifier = Modifier.weight(1f),
                                                        compact = true,
                                                    )
                                                    PocketLinkPrimaryButton(
                                                        label = s("电脑代下", "PC Offload"),
                                                        onClick = {
                                                            val raw = if (bm.extractCode.isNotBlank()) "${bm.cleanUrl} 提取码:${bm.extractCode}" else bm.cleanUrl
                                                            activeTab = 0
                                                            submitKind = "cloud"
                                                            submitTask("cloud", raw)
                                                        },
                                                        modifier = Modifier.weight(1f),
                                                        compact = true,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                // Synced Memos & Web Tools overview
                                if (memos.isNotEmpty()) {
                                    PocketSheetGroupTitle(s("同步便签与待办（${memos.size}）", "Synced Memos (${memos.size})"))
                                    PocketSheetCard(Modifier.fillMaxWidth()) {
                                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            memos.take(4).forEach { m ->
                                                val doneCount = m.items.count { it.done }
                                                val summary = when {
                                                    m.items.isNotEmpty() -> s("清单 $doneCount/${m.items.size} · ${m.items.first().text}", "$doneCount/${m.items.size} · ${m.items.first().text}")
                                                    m.content.isNotBlank() -> m.content.lineSequence().firstOrNull().orEmpty()
                                                    else -> s("空白便签", "Empty memo")
                                                }
                                                Column(
                                                    Modifier
                                                        .fillMaxWidth()
                                                        .clip(SUB_CARD_SHAPE)
                                                        .background(subCardBg)
                                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                                ) {
                                                    Text(
                                                        m.title.ifBlank { s("桌面便签", "Memo") },
                                                        style = PocketType.rowTitle.copy(fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold),
                                                        color = colors.content,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                    Text(
                                                        summary,
                                                        style = PocketType.rowSubtitle,
                                                        color = colors.secondaryContent,
                                                        maxLines = 2,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }

                                if (webTools.isNotEmpty()) {
                                    PocketSheetGroupTitle(s("同步快捷工具卡（${webTools.size}）", "Synced Web Tools (${webTools.size})"))
                                    PocketSheetCard(Modifier.fillMaxWidth()) {
                                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            webTools.take(6).forEach { tool ->
                                                Row(
                                                    Modifier
                                                        .fillMaxWidth()
                                                        .clip(SUB_CARD_SHAPE)
                                                        .background(subCardBg)
                                                        .clickable {
                                                            if (BrowserAddressPolicy.allowed(tool.url)) {
                                                                val slot = AppSettings.defaultSlot(a).coerceAtLeast(0)
                                                                close()
                                                                a.startActivity(EnvironmentOverviewUi.browserOpening(a, slot).putExtra("url", tool.url))
                                                            }
                                                        }
                                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                ) {
                                                    SfIcon(tool.icon, null, size = 18.dp, tint = linkAccent)
                                                    Column(Modifier.weight(1f)) {
                                                        Text(tool.title.ifBlank { tool.url }, style = PocketType.rowTitle.copy(fontSize = 13.5.sp), color = colors.content, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                        Text(tool.url, style = PocketType.rowSubtitle, color = colors.secondaryContent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    }
                                                    SfIcon("arrow.up.right", null, size = 13.dp, tint = colors.tertiaryContent)
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (canScrollDown) {
                        Box(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(24.dp)
                                .background(footerFade),
                        )
                    }
                }

                // Bottom inset spacer (zero duplicate .imePadding())
                Spacer(Modifier.height(if (imeOpen) 6.dp else sheetPadding.calculateBottomPadding() + 8.dp))
            }
        }
    }

    @Composable
    private fun SyncMetricTile(label: String, value: String, modifier: Modifier, bg: Color) {
        val colors = LocalGlassColors.current
        Column(
            modifier
                .clip(SUB_CARD_SHAPE)
                .background(bg)
                .padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                value,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = colors.content,
                style = IosTypography.title3.copy(fontFeatureSettings = "tnum"),
            )
            Text(
                label,
                style = PocketType.rowSubtitle.copy(fontSize = 11.5.sp),
                color = colors.secondaryContent,
                maxLines = 1,
            )
        }
    }
}
