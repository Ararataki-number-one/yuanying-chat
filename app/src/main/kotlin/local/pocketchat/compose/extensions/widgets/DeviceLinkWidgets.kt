package local.pocketchat

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.*

@Composable
internal fun ExtensionsController.QuotaWidgetBody(
    s: WorkspaceStrings,
    plugin: PluginCardUi,
    size: String,
    baseAccent: Color,
    accentInk: Color,
    editMode: Boolean,
    coordsHolder: WidgetAnchor,
    onOpenMenu: (Rect?) -> Unit,
) {
    val colors = LocalGlassColors.current
    val dark = colors.isDark
    val title = plugin.displayTitle(s.english)
    var linkRev by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) {
        val l = Runnable { linkRev++ }
        LumaLinkManager.addListener(l)
        onDispose { LumaLinkManager.removeListener(l) }
    }
    val peer = LinkSnapshots.peers.observe(host).firstOrNull()
    val node = peer?.nodeId.orEmpty()
    LaunchedEffect(node) { if (node.isNotEmpty()) LinkStream.refreshQuota(host.applicationContext, node) }
    val quota = remember(linkRev, node) { LinkStream.quota(node) }
    val compact = size == PluginManifest.SIZE_1X1
    val active = quota?.activeName?.ifBlank { null } ?: if (peer == null) "请先配对电脑" else "未设置主号"
    var now by remember(quota) { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(quota) {
        // Recompose at the next real transition rather than polling on an idle dashboard.
        val times = quota?.accounts.orEmpty().flatMap { listOf(it.providerRetryUntilMs, it.cooldownUntilMs) }
        for (deadline in times.distinct().sorted()) {
            while (deadline > now) {
                delay((deadline - now).coerceIn(1L, 60_000L))
                now = System.currentTimeMillis()
            }
        }
    }
    val status = quota?.let { "可用 " + it.availableAt(now) + " / " + it.accounts.size } ?: "等待连接"
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        WidgetTopBar(plugin, title, if (compact) null else active, baseAccent, accentInk,
            compact, editMode, coordsHolder, onOpenMenu, trailing = {
                if (!compact) WidgetMiniChip(status, baseAccent, accentInk, dark)
            })
        if (compact) {
            Text(active, style = PocketType.rowSubtitle, color = colors.content, maxLines = 1, overflow = TextOverflow.Ellipsis)
            SemanticStatusPill(status, StatusTone.NEUTRAL)
        }
        if (size == PluginManifest.SIZE_2X2) {
            QuotaMeter("最低剩余额度", quota?.minimum ?: -1.0)
            if (!editMode) PocketLinkPrimaryButton("查看额度与切号", { AiQuotaRadarSheet.show(host) }, Modifier.fillMaxWidth())
        }
    }
}

@Composable
internal fun ExtensionsController.PcRemoteDesktopWidgetBody(
    s: WorkspaceStrings,
    plugin: PluginCardUi,
    size: String,
    baseAccent: Color,
    accentInk: Color,
    editMode: Boolean,
    coordsHolder: WidgetAnchor,
    onOpenMenu: (Rect?) -> Unit,
) {
    val colors = LocalGlassColors.current
    val dark = colors.isDark
    val title = plugin.displayTitle(s.english)
    var linkRev by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) {
        val l = Runnable { linkRev++ }
        LumaLinkManager.addListener(l)
        onDispose { LumaLinkManager.removeListener(l) }
    }
    val peer = LinkSnapshots.peers.observe(host).firstOrNull()
    LaunchedEffect(peer?.nodeId) {
        if (peer != null) LumaLinkManager.fetchPcControlStatus(host) { _, _, _ -> }
    }
    val result = remember(linkRev, peer) { peer?.let { LumaLinkManager.cachedWindows(it.nodeId) } }
    val status = when {
        peer == null -> s("未配对", "Unpaired")
        result == null -> s("已配对", "Paired")
        else -> s("运行 ", "Running ") + result.runningCount + " / " + result.totalCount + s(" 窗", "")
    }
    val compact = size == PluginManifest.SIZE_1X1
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(11.dp)) {
        WidgetTopBar(plugin, title, if (compact) null else peer?.name, baseAccent, accentInk,
            compact, editMode, coordsHolder, onOpenMenu, trailing = {
                if (!compact) WidgetMiniChip(status, baseAccent, accentInk, dark)
            })
        if (compact) {
            SemanticStatusPill(status, if (result == null) StatusTone.NEUTRAL else StatusTone.POSITIVE)
            if (!editMode) WidgetFullWidthActionPill(s("极速遥控", "Control"), "desktopcomputer", baseAccent)
        } else if (size == PluginManifest.SIZE_2X2) {
            Text(s("管理窗口与代理，或连接电脑的虚拟桌面。", "Manage windows, proxies or a virtual desktop."),
                style = PocketType.rowSubtitle, color = colors.content)
            if (!editMode) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PocketLinkPrimaryButton(s("极速遥控", "Control"), { PcRemoteDesktopSheet.show(host) }, Modifier.weight(1f))
                PocketLinkSecondaryButton(s("虚拟屏串流", "Stream"), { PcRemoteDesktopSheet.show(host, 1) }, Modifier.weight(1f))
            }
        }
    }
}

@Composable
internal fun ExtensionsController.PcRemoteTransferWidgetBody(
    s: WorkspaceStrings,
    plugin: PluginCardUi,
    size: String,
    baseAccent: Color,
    accentInk: Color,
    editMode: Boolean,
    coordsHolder: WidgetAnchor,
    onOpenMenu: (Rect?) -> Unit,
) {
    val colors = LocalGlassColors.current
    val dark = colors.isDark
    val title = plugin.displayTitle(s.english)
    var linkRev by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) {
        val l = Runnable { linkRev++ }
        LumaLinkManager.addListener(l)
        onDispose { LumaLinkManager.removeListener(l) }
    }
    val peer = LinkSnapshots.peers.observe(host).firstOrNull()
    val tasks = remember(linkRev) { SyncedWorkbenchStore.cachedRemoteTasks() }
    val syncSummary = remember(linkRev) { SyncedWorkbenchStore.lastSyncSummary() }
    val peerLabel = peer?.name ?: s("未配对电脑", "No PC Paired")
    val statusText = when {
        peer == null -> s("点击前往配对电脑", "Tap to pair desktop")
        tasks.isNotEmpty() -> s("队列 ${tasks.size} 项 · $peerLabel", "${tasks.size} queued · $peerLabel")
        syncSummary.isNotBlank() -> syncSummary
        else -> s("已连接 $peerLabel · 待命", "Linked to $peerLabel")
    }

    when (size) {
        PluginManifest.SIZE_1X1 -> {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                WidgetTopBar(plugin, title, null, baseAccent, accentInk, true, editMode, coordsHolder, onOpenMenu)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SemanticStatusPill(
                        if (peer != null) s("已连接", "Linked") else s("未配对", "Unpaired"),
                        if (peer != null) StatusTone.POSITIVE else StatusTone.NEUTRAL,
                    )
                    Text(
                        statusText,
                        style = PocketType.rowSubtitle.copy(fontSize = 11.5.sp),
                        color = colors.secondaryContent,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!editMode) {
                    WidgetFullWidthActionPill(s("代下与快传", "Transfer"), "desktopcomputer", baseAccent)
                }
            }
        }
        PluginManifest.SIZE_2X1 -> {
            WidgetTopBar(
                plugin = plugin,
                title = title,
                subtitle = statusText,
                baseAccent = baseAccent,
                accentInk = accentInk,
                compact = false,
                editMode = editMode,
                coordsHolder = coordsHolder,
                onOpenMenu = onOpenMenu,
                trailing = { WidgetMiniChip(s("打开", "Open"), baseAccent, accentInk, dark) },
            )
        }
        else -> {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(11.dp)) {
                WidgetTopBar(
                    plugin = plugin,
                    title = title,
                    subtitle = statusText,
                    baseAccent = baseAccent,
                    accentInk = accentInk,
                    compact = false,
                    editMode = editMode,
                    coordsHolder = coordsHolder,
                    onOpenMenu = onOpenMenu,
                    trailing = {
                        SemanticStatusPill(
                            if (peer != null) s("已配对", "Paired") else s("未配对", "Unpaired"),
                            if (peer != null) StatusTone.POSITIVE else StatusTone.NEUTRAL,
                        )
                    },
                )
                Text(
                    if (peer != null) {
                        s("支持视频/17 家网盘交给电脑代下、/lumapocket/blob/1 断点续传拉回及便签/收藏双向同步。",
                            "Offload video & 17-drive downloads, resume-pull over /lumapocket/blob/1, and sync Bento widgets.")
                    } else {
                        s("配对 Windows LumaBrowse 后，可一键交给电脑高速代下并双向同步桌面工作台。",
                            "Pair Windows LumaBrowse to offload downloads and sync your Bento workspace.")
                    },
                    style = PocketType.rowSubtitle,
                    color = colors.secondaryContent,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!editMode) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PocketLinkPrimaryButton(
                            label = s("远程代下", "Remote DL"),
                            icon = "arrow.up.circle.fill",
                            onClick = { current(plugin)?.let { PcRemoteTransferSheet.show(host, it, initialTab = 0) } },
                            modifier = Modifier.weight(1f),
                            compact = true,
                        )
                        PocketLinkSecondaryButton(
                            label = s("同步工作台", "Sync Bento"),
                            onClick = { current(plugin)?.let { PcRemoteTransferSheet.show(host, it, initialTab = 1) } },
                            modifier = Modifier.weight(1f),
                            compact = true,
                        )
                    }
                }
            }
        }
    }
}
