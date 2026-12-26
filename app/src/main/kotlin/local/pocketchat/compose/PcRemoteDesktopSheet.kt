package local.pocketchat

import android.app.Activity
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.ui.*
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.core.net.toUri

@Composable
internal fun LinkSheetColumn(content: @Composable ColumnScope.() -> Unit) {
    val padding = LocalGlasmioSheetContentPadding.current
    Column(
        // The Glasmio title and close affordance stay outside the scrolling viewport.
        Modifier.fillMaxSize().background(pluginSheetCanvas())
            .padding(top = padding.calculateTopPadding())
            .clipToBounds().verticalScroll(rememberScrollState())
            .padding(16.dp, 8.dp, 16.dp, 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content,
    )
}

@Composable
internal fun LinkPanel(content: @Composable ColumnScope.() -> Unit) {
    val colors = LocalGlassColors.current
    val shape = RoundedCornerShape(18.dp)
    val fill = when {
        colors.isDark -> androidx.compose.ui.graphics.Color(0xFF202126)
        AppAppearance.warm() -> androidx.compose.ui.graphics.Color(0xFFFFFCF7)
        else -> androidx.compose.ui.graphics.Color.White
    }
    Column(
        Modifier.fillMaxWidth().background(fill, shape)
            .border(1.dp, pocketControlBorder(colors), shape).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

@Composable
internal fun LinkNote(value: String) {
    Text(value, color = LocalGlassColors.current.content, style = PocketType.rowSubtitle)
}

internal object PcRemoteDesktopSheet {
    fun show(a: Activity, initialTab: Int = 0) {
        PocketGlasmioDialogs.sheet(a, "电脑桌面远控", bottomFade = false) { close ->
            var tab by remember { mutableIntStateOf(initialTab) }
            var tick by remember { mutableIntStateOf(0) }
            DisposableEffect(Unit) {
                val listener = Runnable { tick++ }
                LumaLinkManager.addListener(listener)
                onDispose { LumaLinkManager.removeListener(listener) }
            }
            val peer = remember(tick) { LumaLinkStore.listTrustedPeers(a).firstOrNull() }
            LinkSheetColumn {
                if (peer == null) {
                    LinkPanel {
                        LinkNote("先在 Windows 上打开 LumaBrowse，再扫描配对码。")
                        PocketLinkPrimaryButton("配对电脑", { close(); DeviceLinkComposeSheets.showDeviceLinkSheet(a) })
                    }
                } else key(peer.nodeId) {
                    val telemetry = remember(tick) { LumaLinkNode.telemetry(peer.nodeId) }
                    LinkPanel {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(peer.name, Modifier.weight(1f), color = LocalGlassColors.current.content,
                                style = PocketType.rowTitle, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val rtt = telemetry.rttMs
                            SemanticStatusPill(if (rtt >= 0) "已连接 · $rtt ms" else "已配对",
                                if (rtt >= 0) StatusTone.POSITIVE else StatusTone.NEUTRAL)
                        }
                    }
                    PocketSegmentedControl(items = listOf(0 to "无画面极速遥控", 1 to "虚拟屏高帧串流"),
                        selected = tab, onSelected = { tab = it }, modifier = Modifier.fillMaxWidth())
                    if (tab == 0) Windows(a, peer.nodeId, tick) else Streaming(a)
                }
            }
        }
    }

    @Composable
    private fun Windows(a: Activity, node: String, tick: Int) {
        var result by remember { mutableStateOf(LumaLinkManager.cachedWindows(node)) }
        LaunchedEffect(tick) { LumaLinkManager.cachedWindows(node)?.let { result = it } }
        var notice by remember { mutableStateOf("") }
        var confirm by remember { mutableStateOf(false) }
        var health by remember { mutableStateOf<Map<String, LumaLinkProtocol.Health>>(emptyMap()) }
        var pendingGroup by remember { mutableStateOf<Pair<String,String>?>(null) }
        var groupsOpen by remember { mutableStateOf(false) }
        var busy by remember { mutableStateOf(false) }
        fun run(action: String, item: LumaLinkProtocol.PcControlProfile? = null, proxy: String = "") {
            if (busy) return
            busy = true
            confirm = false
            LumaLinkManager.sendPcControlAction(a, action, item?.profileId ?: 0L, item?.syncUuid.orEmpty(), proxy, "grid") {
                ok, value, error ->
                busy = false
                // A command acknowledgement has no window snapshot. Keep the last list until status arrives.
                if (ok && !value.updatesWindows(action)) {
                    run("status")
                    return@sendPcControlAction
                }
                result = value
                notice = if (!ok) error else if (value.profiles.isEmpty()) "暂无电脑窗口" else ""
            }
        }
        fun summary(request: org.json.JSONObject) {
            if (busy || LumaLinkManager.resolvePeerFor(a, "")?.nodeId != node) return
            busy = true
            confirm = false
            pendingGroup = null
            val probe = request.optString("action") == "health_check"
            if (probe) health = emptyMap()
            LumaLinkManager.requestControlSummary(a, request) { ok, value, _ ->
                busy = false
                if (!ok || value == null) {
                    notice = "请求未完成，请确认电脑在线并升级至 3.6.0"
                } else if (probe) {
                    health = value.byUuid
                    notice = "已体检 " + value.checkedCount + " 个环境 · 正常 " + value.healthyCount + " 个"
                } else {
                    notice = "已处理 " + value.affectedCount + " 个窗口" + if (value.capped) " · 本次最多启动 6 个" else ""
                    LumaLinkManager.fetchPcControlStatus(a) { success, fresh, _ -> if (success) result = fresh }
                }
            }
        }
        LaunchedEffect(node) { run("status") }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PocketLinkPrimaryButton("代理体检", { groupsOpen = false; summary(LumaLinkProtocol.healthCheck("", 10)) },
                Modifier.weight(1f), compact = true, enabled = !busy)
            PocketLinkSecondaryButton(if (groupsOpen) "收起分组" else "分组管控", {
                groupsOpen = !groupsOpen
                pendingGroup = null
                confirm = false
                notice = ""
            }, Modifier.weight(1f), compact = true, enabled = !busy)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PocketLinkSecondaryButton("刷新状态", { run("status") }, Modifier.weight(1f), compact = true)
            PocketLinkSecondaryButton("平铺整理", { run("arrange_windows") }, Modifier.weight(1f), compact = true)
            PocketLinkSecondaryButton("一键全关", { pendingGroup = null; groupsOpen = false; confirm = true }, Modifier.weight(1f), destructive = true, compact = true)
        }
        if (confirm) LinkPanel {
            LinkNote("关闭此电脑上的所有窗口？未保存的工作可能丢失。")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PocketLinkSecondaryButton("取消", { confirm = false }, Modifier.weight(1f))
                PocketLinkPrimaryButton("确认全部关闭", { run("close_all") }, Modifier.weight(1f))
            }
        }
        if (busy) LinkNote("正在与电脑通信…") else if (notice.isNotBlank()) LinkNote(notice)
        if (groupsOpen) {
            val groups = result?.profiles.orEmpty().filter { it.syncToPhone && it.group.isNotBlank() }.groupBy { it.group }
            if (groups.isEmpty()) LinkNote("暂无可操作的窗口分组")
            groups.forEach { (name, rows) ->
                LinkPanel {
                    Text(name, style = PocketType.rowTitle, color = LocalGlassColors.current.content)
                    LinkNote("已同步 · 运行 " + rows.count { it.running } + " / " + rows.size + " 窗")
                    val next = pendingGroup?.takeIf { it.first == name }
                    if (next == null) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PocketLinkSecondaryButton("启动分组", { pendingGroup = name to "open" },
                                Modifier.weight(1f), compact = true, enabled = !busy)
                            PocketLinkSecondaryButton("关闭分组", { pendingGroup = name to "close" },
                                Modifier.weight(1f), compact = true, destructive = true, enabled = !busy)
                        }
                    } else {
                        val open = next.second == "open"
                        LinkNote(if (open) "确定启动该分组的已同步环境？一次最多启动 6 个窗口。"
                            else "确定关闭该分组下所有运行中的已同步窗口？未保存的工作可能丢失。")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PocketLinkSecondaryButton("取消", { pendingGroup = null }, Modifier.weight(1f), compact = true)
                            PocketLinkPrimaryButton(if (open) "确认启动" else "确认关闭", {
                                summary(LumaLinkProtocol.batchGroup(name, next.second))
                            }, Modifier.weight(1f), compact = true, enabled = !busy)
                        }
                    }
                }
            }
            return
        }
        result?.profiles?.forEach { item ->
            LinkPanel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(item.name.ifBlank { "窗口 " + item.profileId }, Modifier.weight(1f),
                        style = PocketType.rowTitle, color = LocalGlassColors.current.content)
                    SemanticStatusPill(if (item.running) "运行中" else "已停止",
                        if (item.running) StatusTone.POSITIVE else StatusTone.NEUTRAL)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (item.group.isNotBlank()) SemanticStatusPill(item.group, StatusTone.NEUTRAL)
                    LinkNote(item.proxySummary.substringAfterLast('@').ifBlank { "直连" })
                }
                health[item.syncUuid]?.let { row ->
                    val country = row.countryCode.ifBlank { "正常" }
                    val latency = if (row.latencyMs < 0) "" else " · " + row.latencyMs + " ms"
                    SemanticStatusPill(if (row.healthy) country + latency else "异常",
                        if (row.healthy) StatusTone.POSITIVE else StatusTone.NEUTRAL)
                }
                val address = item.activeUrl.toUri().host.orEmpty()
                LinkNote(item.tabCount.toString() + " 个标签页" + if (address.isBlank()) "" else "  ·  $address")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PocketLinkPrimaryButton(if (item.running) "安全关闭" else "启动",
                        { run(if (item.running) "close_profile" else "open_profile", item) }, Modifier.weight(1f))
                    PocketLinkSecondaryButton("热切代理", {
                        if (!busy) proxySheet(a, item.name) { run("hot_swap_proxy", item, it) }
                    }, Modifier.weight(1f))
                }
            }
        }
    }

    private fun proxySheet(a: Activity, name: String, submit: (String) -> Unit) {
        PocketGlasmioDialogs.sheet(a, "热切代理", bottomFade = false) { close ->
            val state = remember { TextFieldState() }
            LinkSheetColumn {
                LinkPanel {
                    LinkNote("目标窗口 · $name")
                    PluginInputWell("新代理地址", state, "socks5://host:port 或 http://host:port",
                        keyboardType = KeyboardType.Password, masked = true, trailing = {
                            PocketLinkSecondaryButton("粘贴", {
                                val clip = a.getSystemService(ClipboardManager::class.java).primaryClip
                                if (clip != null && clip.itemCount > 0) {
                                    state.setTextAndPlaceCursorAtEnd(clip.getItemAt(0).text?.toString().orEmpty())
                                }
                            }, compact = true)
                        })
                    PocketLinkPrimaryButton("确认热切代理", {
                        val value = state.text.toString().trim()
                        if (value.isNotEmpty()) { submit(value); close() }
                    }, Modifier.fillMaxWidth())
                }
            }
        }
    }

    @Composable
    private fun Streaming(a: Activity) {
        var info by remember { mutableStateOf<LumaLinkProtocol.ApolloCompanionInfo?>(null) }
        var message by remember { mutableStateOf("") }
        fun refresh() {
            message = "正在检测 Apollo…"
            LumaLinkManager.fetchApolloCompanionInfo(a) { _, value, error ->
                info = value
                message = error
            }
        }
        LaunchedEffect(Unit) { refresh() }
        PocketLinkSecondaryButton("刷新串流状态", { refresh() }, Modifier.fillMaxWidth())
        if (message.isNotEmpty()) LinkNote(message)
        val data = info ?: return
        val launch = listOf("com.limelight.noir", "com.limelight.artemis", "com.limelight")
            .firstNotNullOfOrNull { a.packageManager.getLaunchIntentForPackage(it) }
        LinkPanel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(data.serviceName.ifBlank { "Apollo" } + "  " + data.version, Modifier.weight(1f),
                    color = LocalGlassColors.current.content, style = PocketType.rowTitle)
                SemanticStatusPill(when {
                    data.running -> "运行中"
                    data.installed -> "已安装未运行"
                    else -> "电脑未安装"
                }, if (data.running) StatusTone.POSITIVE else StatusTone.NEUTRAL)
            }
            if (data.virtualDisplayRecommended) SemanticStatusPill("推荐使用虚拟显示器", StatusTone.NEUTRAL)
            LinkNote("HTTPS " + data.httpsPort + "   ·   HTTP " + data.httpPort)
            data.networkEndpoints.forEach { target ->
                val host = target.address
                val local = target.kind == "lan"
                SemanticStatusPill(if (local) "局域网直连" else "异地 5G 组网直连 · " + target.kind,
                    if (local) StatusTone.NEUTRAL else StatusTone.POSITIVE)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(host, Modifier.weight(1f), color = LocalGlassColors.current.content, style = PocketType.rowTitle)
                    PocketLinkSecondaryButton(if (launch == null) "复制电脑地址" else "复制并唤起", {
                        val addr = if (host.contains(':')) "[" + host.trim('[', ']') + "]" else host
                        a.getSystemService(ClipboardManager::class.java)
                            .setPrimaryClip(ClipData.newPlainText("Apollo", addr + ":" + data.httpPort))
                        if (launch != null) runCatching { a.startActivity(launch) }.onFailure { message = "串流客户端不可用" }
                    }, compact = true)
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                data.apps.forEach { SemanticStatusPill(it, StatusTone.NEUTRAL) }
            }
        }
        LinkPanel {
            LinkNote(data.guidance.ifBlank { "打开串流客户端，添加电脑地址并在电脑端确认配对码。" })
            fun open(intent: Intent) {
                runCatching { a.startActivity(intent) }.onFailure { message = "未找到可打开此链接的应用" }
            }
            fun download(url: String, repo: String) {
                val uri = url.toUri().takeIf { it.scheme == "https" && !it.host.isNullOrBlank() && it.userInfo == null }
                    ?: "https://github.com/$repo/releases".toUri()
                open(Intent(Intent.ACTION_VIEW, uri))
            }
            if (launch != null) {
                PocketLinkPrimaryButton("唤起 Artemis / Moonlight 连接虚拟屏", { open(launch) }, Modifier.fillMaxWidth())
            } else {
                PocketLinkPrimaryButton("下载 Artemis", {
                    download(data.artemisDownloadUrl, "ClassicOldSong/moonlight-android")
                }, Modifier.fillMaxWidth())
                PocketLinkSecondaryButton("下载 Moonlight", {
                    download(data.moonlightDownloadUrl, "moonlight-stream/moonlight-android")
                }, Modifier.fillMaxWidth())
            }
            if (launch == null || !data.installed) PocketLinkSecondaryButton("电脑端下载 Apollo", {
                download(data.downloadUrl, "ClassicOldSong/Apollo")
            }, Modifier.fillMaxWidth())
        }
    }
}
