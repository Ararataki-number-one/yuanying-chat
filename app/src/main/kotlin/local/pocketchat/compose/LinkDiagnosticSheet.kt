package local.pocketchat

import android.app.Activity
import android.content.Context
import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.*
import org.json.JSONObject

internal object LinkDiagnosticSheet {
    @Immutable private data class Report(
        val path: String,
        val rtt: Long,
        val rpcMs: Long,
        val events: Boolean,
        val eventsSupported: Boolean,
    )

    private suspend fun diagnose(app: Context, peer: PeerUi, reset: Boolean): Report =
        withContext(Dispatchers.IO) {
            val node = peer.nodeId
            if (reset) LinkStream.reconnect(app, node)
            val started = SystemClock.elapsedRealtime()
            val info = try {
                val currentPeer = LumaLinkStore.findPeer(app, node) ?: return@withContext Report(
                    "暂不可达", -1, -1, false, false)
                val reply = LumaLinkNode.rpcCall(app, currentPeer, LumaLinkProtocol.METHOD_DEVICE_INFO, JSONObject())
                reply.optJSONObject("result")?.takeIf {
                    reply.optBoolean("ok") && it.optString("nodeId", node).equals(node, ignoreCase = true)
                }
            } catch (_: Exception) { null }
            val elapsed = SystemClock.elapsedRealtime() - started
            val path = LumaLinkNode.telemetry(node)
            val caps = info?.optJSONArray("capabilities")
            val supported = info?.optJSONObject("capabilityMap")?.optBoolean("events_stream") == true ||
                (caps != null && (0 until caps.length()).any { caps.optString(it) == "events_stream" })
            if (supported && !LinkStream.connected(node)) {
                withTimeoutOrNull(5_000L) { LinkStream.awaitConnected(node) }
            }
            Report(if (info == null) "暂不可达" else path.pathLabel.ifBlank { "路径未知" },
                if (info == null) -1 else path.rttMs, if (info == null) -1 else elapsed, LinkStream.connected(node), supported)
        }

    @Composable
    private fun Item(title: String, value: String, ready: Boolean) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, Modifier.weight(1f), style = PocketType.rowSubtitle, color = LocalGlassColors.current.content)
            SemanticStatusPill(value, if (ready) StatusTone.POSITIVE else StatusTone.NEUTRAL)
        }
    }

    fun show(activity: Activity) {
        val app = activity.applicationContext
        PocketGlasmioDialogs.sheet(activity, "连接诊断", bottomFade = false) {
            val peer = LinkSnapshots.peers.observe(app).firstOrNull()
            var report by remember { mutableStateOf<Report?>(null) }
            var run by remember { mutableIntStateOf(0) }
            var reset by remember { mutableStateOf(false) }
            val busy = report == null
            var alive by remember { mutableStateOf("") }
            LaunchedEffect(run, peer) {
                report = null
                alive = withContext(Dispatchers.IO) {
                    when {
                        LumaLinkKeepAliveService.paused(app) -> "系统省电暂停"
                        LumaLinkKeepAliveService.enabled(app) -> "已暂停"
                        else -> "未开启"
                    }
                }
                if (peer != null) report = diagnose(app, peer, reset)
            }
            LinkSheetColumn {
                if (peer == null) {
                    LinkPanel { LinkNote("请在设备互联中先配对电脑。") }
                } else {
                    LinkPanel {
                        Text(peer.name, style = PocketType.rowTitle, color = LocalGlassColors.current.content)
                        LinkNote("电脑节点 · " + DeviceLinkComposeSheets.shortNodeId(peer.nodeId))
                        val reportNow = report
                        if (reportNow == null) LinkNote(if (reset) "正在重建 QUIC 连接与订阅…" else "正在实测连接…")
                        else {
                            val up = reportNow.rpcMs >= 0
                            val time = if (reportNow.rtt >= 0) reportNow.rtt.toString() + " ms" else "暂无数据"
                            Item("Iroh 路径", reportNow.path, up)
                            Item("往返延迟 RTT", time, reportNow.rtt >= 0)
                            Item("设备信息 RPC", if (up) "通过 · " + reportNow.rpcMs + " ms" else "请求失败", up)
                            val stream = when {
                                reportNow.events -> "已订阅"
                                up && !reportNow.eventsSupported -> "电脑版本较旧"
                                else -> "未连接"
                            }
                            Item("实时事件流", stream, reportNow.events)
                            val live = LumaLinkKeepAliveService.isRunning()
                            Item("后台保活", when {
                                live -> "运行中"
                                else -> alive
                            }, live)
                            if (!up) LinkNote("请检查电脑是否在线、设备配对和网络设置。")
                            else if (reset) LinkNote(if (reportNow.events) "已重连并恢复订阅" else "已重连，实时流尚未就绪")
                        }
                    }
                    PocketLinkPrimaryButton("重置 QUIC 连接池并重连", {
                        report = null
                        reset = true
                        run++
                    }, Modifier.fillMaxWidth(), enabled = !busy)
                    PocketLinkSecondaryButton("重新诊断", {
                        report = null
                        reset = false
                        run++
                    }, Modifier.fillMaxWidth(), enabled = !busy)
                }
            }
        }
    }
}
