package local.pocketchat

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.IosTypography
import io.github.neoruaa.glasmio.core.LocalGlassColors
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/** Flagship Glasmio sheets for LumaBrowse × PocketChat Device Link (Phase 1). */
internal object DeviceLinkComposeSheets {

    internal fun shortNodeId(nodeId: String): String {
        val clean = nodeId.trim()
        if (clean.length <= 16) return clean
        return clean.take(8) + "…" + clean.takeLast(6)
    }

    internal fun peerTransportLabel(kind: LumaLinkNode.TransportKind, rttMs: Long, s: WorkspaceStrings): String {
        val base = when (kind) {
            LumaLinkNode.TransportKind.DIRECT -> s("局域网 / 直连", "Direct P2P")
            LumaLinkNode.TransportKind.RELAY -> s("中继在线", "Relay online")
            LumaLinkNode.TransportKind.CONNECTING -> s("正在连接…", "Connecting…")
            LumaLinkNode.TransportKind.OFFLINE -> s("离线", "Offline")
        }
        return if (rttMs > 0 && (kind == LumaLinkNode.TransportKind.DIRECT || kind == LumaLinkNode.TransportKind.RELAY)) {
            "$base · ${rttMs}ms"
        } else {
            base
        }
    }

    internal fun peerStatusTone(kind: LumaLinkNode.TransportKind): StatusTone = when (kind) {
        LumaLinkNode.TransportKind.DIRECT -> StatusTone.POSITIVE
        LumaLinkNode.TransportKind.RELAY -> StatusTone.POSITIVE
        LumaLinkNode.TransportKind.CONNECTING -> StatusTone.WARNING
        LumaLinkNode.TransportKind.OFFLINE -> StatusTone.NEUTRAL
    }

    /** Primary Device Link management sheet accessible from Settings and Home「电脑互通」. */
    @JvmStatic
    fun showDeviceLinkSheet(activity: Activity) {
        val s = workspaceStringsFor(activity)
        PocketGlasmioDialogs.sheet(activity, s("设备互联 · LumaBrowse", "Device Link · LumaBrowse")) { close ->
            val t = workspaceStrings()
            val colors = LocalGlassColors.current
            var tick by remember { mutableIntStateOf(0) }
            var statusMessage by remember { mutableStateOf("") }
            var statusError by remember { mutableStateOf(false) }
            var busy by remember { mutableStateOf(false) }
            var localNodeId by remember { mutableStateOf("") }

            DisposableEffect(Unit) {
                val listener = Runnable {
                    tick++
                }
                LumaLinkManager.addListener(listener)
                run {
                    LumaLinkManager.ensureNodeStartedAsync(activity) { ok, id, msg ->
                        if (ok && id.isNotEmpty()) {
                            localNodeId = id
                        } else if (!ok && msg.isNotEmpty()) {
                            statusError = true
                            statusMessage = msg
                        }
                        tick++
                    }
                }
                onDispose { LumaLinkManager.removeListener(listener) }
            }

            tick // in-memory telemetry only
            val peers = LinkSnapshots.peers.observe(activity)
            val syncedEnvCount = LinkSnapshots.environments.observe(activity).size
            val vaultCount = LinkSnapshots.vaultCount.observe(activity)
            val deviceName by produceState("", activity) {
                value = withContext(Dispatchers.IO) { LumaLinkStore.deviceName(activity) }
            }
            var preferenceRevision by remember { mutableIntStateOf(0) }
            val keepState by produceState(false to false, LumaLinkKeepAliveService.isRunning(), peers, preferenceRevision) {
                value = withContext(Dispatchers.IO) {
                    LumaLinkKeepAliveService.enabled(activity) to LumaLinkKeepAliveService.paused(activity)
                }
            }

            GlasmioSheetScrollColumn {
                // Local Node Identity Card
                PocketSheetCard(Modifier.fillMaxWidth()) {
                    Column(
                        Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(colors.accent.copy(alpha = if (colors.isDark) 0.22f else 0.12f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                SfIcon("desktopcomputer", null, size = 20.dp, tint = pluginInteractiveAccent())
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    deviceName,
                                    style = PocketType.rowTitle.copy(fontWeight = FontWeight.SemiBold),
                                    color = colors.content,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    if (localNodeId.isNotEmpty()) {
                                        t("本机公钥 ", "Node ID ") + shortNodeId(localNodeId)
                                    } else {
                                        t("正在初始化端到端加密节点…", "Starting encrypted P2P node…")
                                    },
                                    style = PocketType.rowSubtitle.copy(fontFamily = FontFamily.Monospace),
                                    color = colors.secondaryContent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            SemanticStatusPill(
                                label = if (localNodeId.isNotEmpty()) t("已就绪", "Ready") else t("启动中", "Starting"),
                                tone = if (localNodeId.isNotEmpty()) StatusTone.POSITIVE else StatusTone.WARNING,
                            )
                        }

                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            PocketLinkPrimaryButton(
                                label = t("扫码连接电脑", "Scan PC QR"),
                                icon = "qrcode",
                                onClick = {
                                    close()
                                    startQrPairingFlow(activity)
                                },
                                modifier = Modifier.weight(1f),
                            )
                            PocketLinkSecondaryButton(
                                label = t("粘贴配对链接", "Paste link"),
                                icon = "link",
                                onClick = {
                                    close()
                                    showPastePairUriSheet(activity, "")
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        PocketLinkSecondaryButton(
                            label = t("晚点名自动签到（校内外通用）", "Evening Roll-Call Check-in"),
                            icon = "checklist",
                            onClick = {
                                close()
                                RollCallComposeSheet.show(activity)
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }

                if (statusMessage.isNotBlank()) {
                    PocketSheetCard(Modifier.fillMaxWidth()) {
                        Text(
                            statusMessage,
                            Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            style = PocketType.rowSubtitle,
                            color = if (statusError) colors.destructive else colors.content,
                        )
                    }
                }

                // Trusted PCs Section
                PocketSheetGroupTitle(t("已配对电脑 (${peers.size})", "Paired computers (${peers.size})"))
                if (peers.isEmpty()) {
                    PocketSheetCard(Modifier.fillMaxWidth()) {
                        Column(
                            Modifier.fillMaxWidth().padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                t("尚未绑定 LumaBrowse 电脑", "No computer paired yet"),
                                style = PocketType.rowTitle.copy(fontWeight = FontWeight.Medium),
                                color = colors.content,
                            )
                            Text(
                                t(
                                    "在 Windows 电脑打开 LumaBrowse「手机互联」，扫码或粘贴一次性配对链接即可建立加密直连。",
                                    "Open Device Link in LumaBrowse on Windows and scan the pairing QR code or paste its link."
                                ),
                                style = PocketType.rowSubtitle,
                                color = colors.secondaryContent,
                            )
                        }
                    }
                } else {
                    PocketSheetGroupedList {
                        peers.forEachIndexed { idx, peer ->
                            val tele = LumaLinkNode.telemetry(peer.nodeId)
                            val badge = peerTransportLabel(tele.kind, tele.rttMs, t)
                            val tone = peerStatusTone(tele.kind)
                            Column(Modifier.fillMaxWidth()) {
                                if (idx > 0) {
                                    Spacer(
                                        Modifier.fillMaxWidth().padding(start = 16.dp).height(0.5.dp)
                                            .background(colors.separator)
                                    )
                                }
                                Column(
                                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        SfIcon("desktopcomputer", null, size = 20.dp, tint = pluginInteractiveAccent())
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                peer.name,
                                                style = PocketType.rowTitle.copy(fontWeight = FontWeight.SemiBold),
                                                color = colors.content,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                shortNodeId(peer.nodeId),
                                                style = PocketType.rowSubtitle.copy(fontFamily = FontFamily.Monospace),
                                                color = colors.secondaryContent,
                                                maxLines = 1,
                                            )
                                        }
                                        SemanticStatusPill(badge, tone)
                                    }
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        PocketLinkPrimaryButton(
                                            label = t("立即同步", "Sync now"),
                                            compact = true,
                                            enabled = !busy,
                                            onClick = {
                                                if (busy) return@PocketLinkPrimaryButton
                                                busy = true
                                                statusError = false
                                                statusMessage = t("正在与电脑同步环境与 2FA…", "Syncing environments and 2FA…")
                                                LumaLinkManager.syncAllPeers(activity) { ok, _, msg ->
                                                    busy = false
                                                    statusError = !ok
                                                    statusMessage = msg
                                                    tick++
                                                }
                                            },
                                            modifier = Modifier.weight(1f),
                                        )
                                        PocketLinkSecondaryButton(
                                            label = t("同步 2FA", "Sync 2FA"),
                                            compact = true,
                                            enabled = !busy,
                                            onClick = {
                                                if (busy) return@PocketLinkSecondaryButton
                                                busy = true
                                                statusError = false
                                                statusMessage = t("正在同步 2FA 账号库…", "Syncing 2FA vault…")
                                                LumaLinkManager.syncVaultNow(activity) { ok, _, msg ->
                                                    busy = false
                                                    statusError = !ok
                                                    statusMessage = msg
                                                    tick++
                                                }
                                            },
                                            modifier = Modifier.weight(1f),
                                        )
                                        PocketLinkSecondaryButton(
                                            label = t("解绑", "Unpair"),
                                            compact = true,
                                            destructive = true,
                                            onClick = {
                                                PocketGlasmioDialogs.alert(
                                                    activity,
                                                    t("解除配对？", "Unpair computer?"),
                                                    t(
                                                        "将移除「${peer.name}」的信任公钥。已同步到本机的缓存与原有 8 个本机环境不受影响。",
                                                        "Removes trust for ${peer.name}. Local spaces remain untouched."
                                                    ),
                                                    t("解除配对", "Unpair"),
                                                    true,
                                                ) {
                                                    LumaLinkManager.unpairPeer(activity, peer.nodeId)
                                                    tick++
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                PocketLinkSecondaryButton(t("连接诊断", "Connection diagnostics"), {
                    LinkDiagnosticSheet.show(activity)
                }, Modifier.fillMaxWidth(), compact = true)
                val keepAlive = keepState.first
                PocketSheetGroupedList {
                    PocketSwitchPreference(
                        title = { Text(t("后台常驻保活", "Stay connected in background")) },
                        checked = keepAlive, showTopSeparator = false,
                        description = if (keepState.second)
                            t("已因系统省电暂停，点此重新开启", "Paused by Android. Tap to resume.")
                        else t("需配对电脑。Android 15 后台同步每天共享 6 小时，到时暂停，可手动重新开启。",
                            "Pair first. Android 15 shares 6 background hours per day. Turn it back on to resume."),
                        onCheckedChange = { on ->
                            preferenceRevision++
                            if (!LumaLinkKeepAliveService.setEnabled(activity, on))
                                statusMessage = t("请确认配对状态和系统权限", "Check pairing and system permissions")
                            tick++
                        },
                    )
                }

                // Quick Sync Data & Offline Bundle Section
                val cloudStatus = LinkSnapshots.cloud.observe(activity)
                PocketSheetGroupTitle(t("互通数据与离线兜底", "Synced data & offline fallback"))
                PocketSheetGroupedList {
                    GlasmioListRow(
                        title = t("零知识云同步（WebDAV / S3 · R2）", "Encrypted sync · WebDAV / S3 / R2"),
                        subtitle = cloudStatus,
                        systemName = "lock.shield",
                        showTopSeparator = false,
                        onClick = { CloudSyncComposeSheet.show(activity) },
                    )
                    GlasmioListRow(
                        title = t("跨端同步账号与 2FA 库", "Synced accounts & 2FA"),
                        subtitle = t(
                            "共 $vaultCount 条账号 · $syncedEnvCount 个电脑同步环境（冲突自动保留副本）",
                            "$vaultCount credentials · $syncedEnvCount synced PC spaces"
                        ),
                        systemName = "lock.shield",
                        showTopSeparator = true,
                        onClick = {
                            close()
                            showSyncedVaultSheet(activity, null)
                        },
                    )
                    GlasmioListRow(
                        title = t("跨端加密包导入导出", "Cross-device encrypted bundle"),
                        subtitle = t(
                            "离线标准 age 格式（${LumaLinkProtocol.LPENV_EXTENSION}），与 Windows 电脑无损互导",
                            "Standard age offline format (${LumaLinkProtocol.LPENV_EXTENSION}) for Windows transfer"
                        ),
                        systemName = "externaldrive.badge.icloud",
                        onClick = {
                            close()
                            activity.startActivity(Intent(activity, EnvironmentConfigBackupActivity::class.java))
                        },
                    )
                }

                Text(
                    t(
                        "安全说明：本机 8 个原生环境槽位完全隔离不变；电脑互通采用 Iroh QUIC + TLS 1.3 + Ed25519 公钥端到端加密，未配对设备所有非配对通道均以 403 直接拒绝。",
                        "Privacy: Original 8 local spaces are untouched. Device Link uses end-to-end encrypted Iroh QUIC with Ed25519 mutual trust."
                    ),
                    style = PocketType.rowSubtitle,
                    color = colors.secondaryContent,
                )
            }
        }
    }

    /** Paste or confirm a lumapocket://pair/v2 URI (zero duplicate imePadding; PluginInputWell handles IME cleanly). */
    @JvmStatic
    fun showPastePairUriSheet(activity: Activity, initialUri: String) {
        val s = workspaceStringsFor(activity)
        PocketGlasmioDialogs.sheet(activity, s("连接电脑 LumaBrowse", "Pair with LumaBrowse")) { close ->
            val t = workspaceStrings()
            val colors = LocalGlassColors.current
            val uriState = rememberTextFieldState(initialUri)
            var pairing by remember { mutableStateOf(false) }
            var errorMsg by remember { mutableStateOf("") }
            var successMsg by remember { mutableStateOf("") }

            val rawText = uriState.text.toString().trim()
            val parsedPreview = remember(rawText) {
                if (rawText.isEmpty()) null
                else try { LumaLinkProtocol.parsePairingUri(rawText) } catch (_: Exception) { null }
            }

            GlasmioSheetScrollColumn {
                PocketSheetCard(Modifier.fillMaxWidth()) {
                    Column(
                        Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                t("电脑端配对链接", "Desktop pairing link"),
                                style = PocketType.sectionTitle,
                                color = colors.content,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            PocketLinkSecondaryButton(
                                label = t("粘贴", "Paste"),
                                compact = true,
                                onClick = {
                                    val cm = activity.getSystemService(ClipboardManager::class.java)
                                    val clip = cm?.primaryClip?.getItemAt(0)?.coerceToText(activity)?.toString()?.trim().orEmpty()
                                    if (clip.isNotEmpty()) {
                                        uriState.edit { replace(0, length, clip) }
                                        errorMsg = ""
                                    }
                                },
                            )
                        }
                        PluginInputWell(
                            label = "",
                            state = uriState,
                            placeholder = t("粘贴 LumaBrowse 生成的一次性配对链接…", "Paste one-time LumaBrowse pairing URI…"),
                            singleLine = false,
                            minLines = 3,
                            maxLines = 4,
                            monospace = true,
                        )

                        if (parsedPreview != null) {
                            val expired = parsedPreview.isExpired(System.currentTimeMillis() / 1000L)
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(PocketCardShape)
                                    .background(colors.accent.copy(alpha = if (colors.isDark) 0.14f else 0.08f))
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        parsedPreview.name,
                                        style = PocketType.rowTitle.copy(fontWeight = FontWeight.SemiBold),
                                        color = colors.content,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    SemanticStatusPill(
                                        label = if (expired) t("已过期", "Expired") else t("格式有效", "Valid"),
                                        tone = if (expired) StatusTone.DANGER else StatusTone.POSITIVE,
                                    )
                                }
                                Text(
                                    t("电脑公钥：", "Node ID: ") + shortNodeId(parsedPreview.nodeId)
                                        + t(" · 直连地址 ", " · LAN addrs ") + parsedPreview.addrs.size,
                                    style = PocketType.rowSubtitle.copy(fontFamily = FontFamily.Monospace),
                                    color = colors.secondaryContent,
                                    maxLines = 2,
                                )
                            }
                        }

                        if (errorMsg.isNotBlank()) {
                            Text(errorMsg, style = PocketType.rowSubtitle, color = colors.destructive)
                        }
                        if (successMsg.isNotBlank()) {
                            Text(successMsg, style = PocketType.rowSubtitle, color = pluginInteractiveAccent())
                        }

                        val pairBtnEnabled = !pairing && rawText.isNotEmpty()
                        PocketLinkPrimaryButton(
                            label = if (pairing) t("正在加密握手配对…", "Pairing via encrypted QUIC…")
                            else t("确认配对并连接电脑", "Pair & connect computer"),
                            enabled = pairBtnEnabled,
                            onClick = {
                                if (pairing) return@PocketLinkPrimaryButton
                                val input = uriState.text.toString().trim()
                                if (input.isEmpty()) {
                                    errorMsg = t("请先粘贴电脑端配对链接", "Please paste a desktop pairing link")
                                    return@PocketLinkPrimaryButton
                                }
                                pairing = true
                                errorMsg = ""
                                successMsg = ""
                                LumaLinkManager.pairWithUri(activity, input) { ok, _, msg ->
                                    pairing = false
                                    if (ok) {
                                        successMsg = msg
                                        if (activity is WindowHomeActivity) {
                                            activity.switchToPcSyncTab()
                                        }
                                        close()
                                    } else {
                                        errorMsg = msg
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                Text(
                    t(
                        "提示：请在电脑端 LumaBrowse 弹窗中点击「允许配对」，双方将持久保存 Ed25519 公钥，后续自动支持局域网毫秒直连与外网打洞。",
                        "Approve the confirmation dialog in LumaBrowse on your PC to save permanent Ed25519 trust."
                    ),
                    style = PocketType.rowSubtitle,
                    color = colors.secondaryContent,
                )
            }
        }
    }

    /** Anti-collision Handoff confirmation sheet when the target environment is currently open on PC. */
    @JvmStatic
    fun showHandoffSheet(activity: Activity, record: SyncedEnvironmentUi) {
        val s = workspaceStringsFor(activity)
        PocketGlasmioDialogs.sheet(activity, s("防撞号接力确认", "Handoff confirmation"), fitContent = true) { close ->
            val t = workspaceStrings()
            val colors = LocalGlassColors.current
            var busy by remember { mutableStateOf(false) }
            var notice by remember { mutableStateOf("") }

            GlasmioSheetScrollColumn {
                PocketSheetCard(Modifier.fillMaxWidth()) {
                    Column(
                        Modifier.fillMaxWidth().padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            SemanticStatusPill(t("电脑运行中", "Running on PC"), StatusTone.WARNING)
                            Text(
                                record.name,
                                style = PocketType.rowTitle.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.content,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            t(
                                "检测到该环境正在电脑端 LumaBrowse 运行。推荐使用「从电脑接力」：自动提取实时 CDP Cookie 与打开标签并关闭电脑窗口，避免双端同号风控。",
                                "This environment is currently running on your computer. Handoff pulls live CDP cookies & tabs and cleanly closes the desktop window to avoid session collision."
                            ),
                            style = PocketType.rowSubtitle,
                            color = colors.secondaryContent,
                        )
                        if (notice.isNotBlank()) {
                            Text(notice, style = PocketType.rowSubtitle, color = colors.destructive)
                        }
                    }
                }

                PocketLinkPrimaryButton(
                    label = if (busy) t("正在从电脑接力最新会话…", "Acquiring handoff from PC…")
                    else t("从电脑接力并关闭电脑窗口", "Handoff & close PC window"),
                    enabled = !busy,
                    onClick = {
                        if (busy) return@PocketLinkPrimaryButton
                        busy = true
                        notice = ""
                        LumaLinkManager.acquireHandoffFromPc(activity, record.syncUuid) { ok, _, msg ->
                            busy = false
                            if (ok) {
                                close()
                                SyncedBrowserActivity.launch(activity, record.syncUuid, false, null, true)
                            } else {
                                notice = msg
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )

                PocketLinkSecondaryButton(
                    label = t("仅镜像只读打开（可能有撞号风险）", "Open mirror read-only"),
                    enabled = !busy,
                    onClick = {
                        if (busy) return@PocketLinkSecondaryButton
                        busy = true
                        LumaLinkManager.pullSingleEnv(activity, record.syncUuid) { _, _, _ ->
                            busy = false
                            close()
                            SyncedBrowserActivity.launch(activity, record.syncUuid, true, null)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    /** Context menu sheet for a synced desktop environment row. */
    @JvmStatic
    fun showSyncedEnvMenuSheet(activity: Activity, record: SyncedEnvironmentUi, onChanged: () -> Unit) {
        val s = workspaceStringsFor(activity)
        PocketGlasmioDialogs.sheet(activity, record.name, fitContent = true) { close ->
            val t = workspaceStrings()
            val app = activity.applicationContext
            GlasmioSheetScrollColumn {
                PocketSheetGroupedList {
                    GlasmioListRow(
                        title = if (record.pcRunning) t("从电脑接力打开", "Handoff from PC") else t("打开电脑互通浏览器", "Open synced browser"),
                        subtitle = if (record.preferPcTunnel) t("当前出口：电脑同 IP 隧道", "Route: PC same-IP tunnel")
                        else t("当前出口：独立同步代理", "Route: Standalone synced proxy"),
                        systemName = "safari",
                        showTopSeparator = false,
                        onClick = {
                            close()
                            if (record.pcRunning) showHandoffSheet(activity, record)
                            else SyncedBrowserActivity.launch(activity, record.syncUuid, false, null)
                        },
                    )
                    GlasmioListRow(
                        title = if (record.preferPcTunnel) t("切换为独立代理（离线可用）", "Switch to standalone proxy")
                        else t("切换为电脑同 IP 隧道（推荐）", "Switch to PC same-IP tunnel"),
                        subtitle = t("仅影响此同步环境，不改动本机 8 个环境", "Applies only to this synced space"),
                        systemName = "network",
                        onClick = {
                            LumaLinkManager.mutate({ SyncedEnvironmentCatalog.get(app).setPreferPcTunnel(record.syncUuid, !record.preferPcTunnel) }, { onChanged() })
                            close()
                        },
                    )
                    GlasmioListRow(
                        title = if (record.pinned) t("取消置顶本地缓存", "Unpin local cache")
                        else t("置顶并保留本地缓存", "Pin local cache"),
                        subtitle = t("置顶后不参与 LRU 自动清理", "Pinned spaces are excluded from LRU eviction"),
                        systemName = "star.fill",
                        onClick = {
                            LumaLinkManager.mutate({ SyncedEnvironmentCatalog.get(app).setPinned(record.syncUuid, !record.pinned) }, { onChanged() })
                            close()
                        },
                    )
                    GlasmioListRow(
                        title = t("加密回传最新 Cookie 与标签至电脑", "Push latest session to PC"),
                        subtitle = t("保留电脑 46 项桌面指纹原样不动", "Preserves all 46 desktop fingerprint fields"),
                        systemName = "arrow.up.document",
                        onClick = {
                            close()
                            LumaLinkManager.pushEnvToPc(activity, record.syncUuid, false) { _, _, msg ->
                                if (activity is WindowHomeActivity) activity.showNotice(msg, false)
                                onChanged()
                            }
                        },
                    )
                    GlasmioListRow(
                        title = t("查看同步账号与 2FA", "Synced accounts & 2FA"),
                        systemName = "lock.shield",
                        onClick = {
                            close()
                            showSyncedVaultSheet(activity, record.syncUuid)
                        },
                    )
                    GlasmioListRow(
                        title = t("移除此电脑同步环境", "Remove synced space"),
                        subtitle = t("仅清理本机隔离缓存，不影响电脑端与本机 8 槽位", "Deletes only local PC-sync cache"),
                        systemName = "trash",
                        onClick = {
                            close()
                            PocketGlasmioDialogs.alert(
                                activity,
                                t("移除同步环境？", "Remove synced space?"),
                                t(
                                    "将仅清理「${record.name}」在本机的缓存目录与加密记录，电脑端原环境及手机本机 8 个环境均不受影响。",
                                    "Clears only the local synced cache for ${record.name}."
                                ),
                                t("移除", "Remove"),
                                true,
                            ) {
                                LumaLinkManager.mutate({ SyncedEnvironmentCatalog.get(app).delete(record.syncUuid) }, { onChanged() })
                            }
                        },
                    )
                }
            }
        }
    }

    @JvmStatic
    fun showTabs(activity: SyncedBrowserActivity) {
        PocketGlasmioDialogs.sheet(activity, "当前环境标签", bottomFade = false) { close ->
            val tabs = remember { activity.tabNames() }
            val padding = LocalGlasmioSheetContentPadding.current
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 560.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp,
                    bottom = padding.calculateBottomPadding() + 20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(tabs, key = { it.id }, contentType = { "linked-tab" }) { tab ->
                    val name = tab.title
                    LinkPanel {
                        Text(name, style = PocketType.rowTitle, color = LocalGlassColors.current.content,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PocketLinkPrimaryButton(if (tab.active) "当前标签" else "切换",
                                { close(); activity.switchTabById(tab.id) }, Modifier.weight(1f), compact = true)
                            PocketLinkSecondaryButton("关闭标签", { close(); activity.closeTabById(tab.id) },
                                Modifier.weight(1f), compact = true)
                        }
                    }
                }
            }
        }
    }

    /** FLAG_SECURE 1Password-style synced vault & live 6-digit 2FA viewer. */
    @JvmStatic
    fun showSyncedVaultSheet(activity: Activity, filterSyncUuid: String?) {
        val s = workspaceStringsFor(activity)
        PocketGlasmioDialogs.sheet(activity, s("同步账号与 2FA", "Synced accounts & 2FA")) { close ->
            SecureSheet(activity)
            val t = workspaceStrings()
            val colors = LocalGlassColors.current
            var tick by remember { mutableIntStateOf(0) }
            var copiedToast by remember { mutableStateOf("") }
            var syncing by remember { mutableStateOf(false) }
            val lifecycle = LocalLifecycleOwner.current.lifecycle
            var resumed by remember { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
            DisposableEffect(lifecycle) {
                val observer = LifecycleEventObserver { _, _ ->
                    resumed = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                    if (!resumed) copiedToast = ""
                }
                lifecycle.addObserver(observer)
                onDispose { lifecycle.removeObserver(observer) }
            }
            val vaultEpoch by LinkSnapshots.vaultCount.epoch.collectAsState()
            val peerEpoch by LinkSnapshots.peers.epoch.collectAsState()
            val authorized by produceState(false, resumed, peerEpoch) {
                value = false
                if (resumed) {
                    while (AppLockManager.shieldVisible()) delay(200)
                    value = true
                }
            }
            if (!resumed || !authorized || AppLockManager.shieldVisible()) return@sheet
            val entries by produceState<List<LumaLinkProtocol.SyncVaultEntry>>(emptyList(), tick, vaultEpoch, peerEpoch) {
                value = emptyList()
                value = withContext(Dispatchers.IO) { SyncedVaultStore.listActive(activity) }
            }
            val padding = LocalGlasmioSheetContentPadding.current
            LazyColumn(Modifier.fillMaxWidth().heightIn(max = 600.dp),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp,
                    bottom = padding.calculateBottomPadding() + 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item("vault-header", contentType = "header") {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        if (copiedToast.isNotEmpty()) copiedToast
                        else t("已加密同步 ${entries.size} 条账号与 2FA 密钥", "${entries.size} encrypted synced entries"),
                        style = PocketType.rowSubtitle,
                        color = if (copiedToast.isNotEmpty()) pluginInteractiveAccent() else colors.secondaryContent,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    PocketLinkSecondaryButton(
                        label = if (syncing) t("同步中…", "Syncing…") else t("立即同步", "Sync"),
                        compact = true,
                        enabled = !syncing,
                        onClick = {
                            if (syncing) return@PocketLinkSecondaryButton
                            syncing = true
                            LumaLinkManager.syncVaultNow(activity) { _, _, msg ->
                                syncing = false
                                copiedToast = msg
                                tick++
                            }
                        },
                    )
                }

                }
                if (entries.isEmpty()) item("vault-empty", contentType = "empty") {
                    PocketSheetCard(Modifier.fillMaxWidth()) {
                        Column(
                            Modifier.fillMaxWidth().padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                t("暂无已同步账号与 2FA", "No synced accounts yet"),
                                style = PocketType.rowTitle.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.content,
                            )
                            Text(
                                t(
                                    "与电脑 LumaBrowse 同步或导入跨端加密包后，账号与 2FA 动态验证码将自动出现在此处（已开启防截屏保护）。",
                                    "Accounts and live 2FA codes synced from LumaBrowse appear here with screen privacy enabled."
                                ),
                                style = PocketType.rowSubtitle,
                                color = colors.secondaryContent,
                            )
                        }
                    }
                } else {
                    items(entries, key = { "credential:" + it.id }, contentType = { "account" }) { entry ->
                        var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
                        val period by produceState(0, entry) {
                            value = withContext(Dispatchers.Default) {
                                runCatching { TotpGenerator.parse(entry.totpSecret)?.period ?: 0 }.getOrDefault(0)
                            }
                        }
                        LaunchedEffect(period) {
                            while (period > 0) {
                                now = System.currentTimeMillis()
                                delay(1000L - Math.floorMod(now, 1000L))
                            }
                        }
                        val window = if (period > 0) HotPathPolicy.window(now, period) else 0L
                        val generated by produceState<Pair<Long, TotpGenerator.Result>?>(null, entry, period, window) {
                            value = null
                            if (period > 0) {
                                val stamp = now
                                value = withContext(Dispatchers.Default) {
                                    runCatching { TotpGenerator.generate(entry.totpSecret, stamp) }.getOrNull()?.let { window to it }
                                }
                            }
                        }
                        val totp = generated?.takeIf { it.first == window }?.second
                        val remaining = if (period > 0) HotPathPolicy.remaining(now, period) else 0
                        PocketSheetCard(Modifier.fillMaxWidth()) {
                            Column(
                                Modifier.fillMaxWidth().padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            entry.title.ifBlank { entry.domain.ifBlank { t("未命名账号", "Account") } },
                                            style = PocketType.rowTitle.copy(fontWeight = FontWeight.SemiBold),
                                            color = colors.content,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (entry.username.isNotBlank()) {
                                            Text(
                                                entry.username,
                                                style = PocketType.rowSubtitle,
                                                color = colors.secondaryContent,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    if (totp != null) {
                                        SemanticStatusPill(
                                            label = "${remaining}s",
                                            tone = if (remaining <= 5) StatusTone.WARNING else StatusTone.POSITIVE,
                                        )
                                    }
                                }
                                if (activity is SyncedBrowserActivity && activity.canFill(entry)) {
                                    PocketLinkPrimaryButton("一键填表", {
                                        close()
                                        activity.fillVisibleFields(entry)
                                    }, Modifier.fillMaxWidth())
                                }
                                if (totp != null) {
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .clip(PocketCardShape)
                                            .background(colors.accent.copy(alpha = if (colors.isDark) 0.16f else 0.08f))
                                            .clickable {
                                                if (HotPathPolicy.window(System.currentTimeMillis(),period) != window) {
                                                    now = System.currentTimeMillis()
                                                    return@clickable
                                                }
                                                copySensitive(activity, totp.code)
                                                copiedToast = t("已复制 2FA 验证码", "Copied 2FA")
                                            }
                                            .padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            totp.formattedCode,
                                            style = IosTypography.title2.copy(
                                                fontWeight = FontWeight.Bold,
                                                fontFamily = FontFamily.Monospace,
                                                fontFeatureSettings = "tnum",
                                            ),
                                            color = pluginInteractiveAccent(),
                                        )
                                        Text(
                                            t("点按复制", "Tap to copy"),
                                            style = PocketType.rowSubtitle,
                                            color = colors.secondaryContent,
                                        )
                                    }
                                }
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    if (entry.username.isNotBlank()) {
                                        PocketLinkSecondaryButton(
                                            label = t("复制账号", "Copy user"),
                                            compact = true,
                                            onClick = {
                                                copySensitive(activity, entry.username)
                                                copiedToast = t("已复制用户名", "Username copied")
                                            },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                    if (entry.password.isNotBlank()) {
                                        PocketLinkSecondaryButton(
                                            label = t("复制密码", "Copy pass"),
                                            compact = true,
                                            onClick = {
                                                copySensitive(activity, entry.password)
                                                copiedToast = t("已复制密码（敏感剪贴板）", "Password copied")
                                            },
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    item("vault-safety", contentType = "safety") {
                    PocketSheetCard(Modifier.fillMaxWidth()) {
                        Row(
                            Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            SfIcon("lock.shield", null, size = 18.dp, tint = pluginInteractiveAccent())
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    t("端到端加密与 RFC 6238 安全保护", "End-to-end encryption & TOTP privacy"),
                                    style = PocketType.rowSubtitle.copy(fontWeight = FontWeight.SemiBold),
                                    color = colors.content,
                                )
                                Text(
                                    t(
                                        "所有凭据与 2FA 密钥由 AndroidKeyStore AES-256-GCM 加密存盘，动态验证码纯本地离线计算；跨端修改冲突自动保留副本，不覆盖旧密码。",
                                        "Credentials and 2FA seeds are encrypted via AndroidKeyStore AES-256-GCM; TOTP codes compute locally offline and sync conflicts always preserve copies."
                                    ),
                                    style = PocketType.rowSubtitle,
                                    color = colors.secondaryContent,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    }

    private fun startQrPairingFlow(activity: Activity) {
        if (activity is WindowHomeActivity) {
            activity.startDeviceLinkQrScan()
        } else {
            try {
                activity.startActivity(
                    Intent(activity, WindowHomeActivity::class.java)
                        .putExtra(WindowHomeActivity.EXTRA_HUB_TAB, AppHub.ENVIRONMENTS)
                        .putExtra(WindowHomeActivity.EXTRA_START_LUMA_QR, true)
                        .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                )
            } catch (_: Exception) {
                showPastePairUriSheet(activity, "")
            }
        }
    }

    private fun copySensitive(activity: Activity, value: String) {
        val cm = activity.getSystemService(ClipboardManager::class.java) ?: return
        val clip = ClipData.newPlainText("PocketChat", value)
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            val extras = android.os.PersistableBundle()
            extras.putBoolean("android.content.extra.IS_SENSITIVE", true)
            clip.description.extras = extras
        }
        cm.setPrimaryClip(clip)
    }

    private fun workspaceStringsFor(activity: Activity): WorkspaceStrings =
        WorkspaceStrings(AppLanguage.english(activity))
}
