package local.pocketchat

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.delay

@Composable
internal fun QuotaMeter(label: String, percent: Double) {
    val colors = LocalGlassColors.current
    val value = if (percent < 0) "未提供" else java.lang.String.format(java.util.Locale.ROOT, "%.1f%%", percent)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        LinkNote(label)
        Text(value, style = PocketType.rowTitle, color = colors.content)
    }
    if (percent >= 0) Box(Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(5.dp))
        .background(colors.content.copy(alpha = 0.13f))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth((percent / 100).toFloat()).background(pluginInteractiveAccent()))
    }
}

internal object AiQuotaRadarSheet {
    fun show(a: Activity) {
        PocketGlasmioDialogs.sheet(a, "AI 额度与切号", bottomFade = false) {
            var rev by remember { mutableIntStateOf(0) }
            DisposableEffect(Unit) {
                val listener = Runnable { rev++ }
                LumaLinkManager.addListener(listener)
                onDispose { LumaLinkManager.removeListener(listener) }
            }
            val node = remember(rev) { LumaLinkStore.listTrustedPeers(a).firstOrNull()?.nodeId.orEmpty() }
            LinkSheetColumn {
                if (node.isEmpty()) LinkPanel {
                    LinkNote("先在设备互联中配对电脑，再到 LumaBrowse 添加账号。")
                    PocketLinkPrimaryButton("配对电脑", { DeviceLinkComposeSheets.showDeviceLinkSheet(a) }, Modifier.fillMaxWidth())
                } else key(node) { Accounts(a, node, rev) }
            }
        }
    }

    private fun metric(value: Long): String =
        if (value < 0) "—" else java.text.NumberFormat.getIntegerInstance().format(value)

    @Composable
    private fun DayStat(label: String, value: Long, modifier: Modifier) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            LinkNote(label)
            Text(metric(value), style = PocketType.rowTitle, color = LocalGlassColors.current.content)
        }
    }

    @Composable
    private fun Accounts(a: Activity, node: String, rev: Int) {
        val app = a.applicationContext
        val quota = remember(rev) { LinkStream.quota(node) }
        var busy by remember { mutableStateOf(false) }
        var note by remember { mutableStateOf("") }
        var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
        var automatic by remember(node) { mutableStateOf(false) }
        fun fetch(probe: Boolean) {
            if (busy && !(probe && automatic)) return
            automatic = !probe
            busy = true
            LinkStream.refreshQuota(app, node, probe) { ok ->
                automatic = false
                busy = false
                note = if (ok) "" else "请确认电脑在线并升级至 LumaBrowse 3.5.0"
            }
        }
        fun change(action: String, id: String = "", strategy: String = quota?.strategy ?: "priority") {
            if (busy) return
            busy = true
            LinkStream.switch(app, node, action, id, strategy) { ok ->
                busy = false
                note = when {
                    ok && action == "clear_cooldown" -> "已解除本机冷却"
                    ok -> "电脑已确认操作"
                    action == "clear_cooldown" -> "未解除冷却，请确认电脑端为 3.6.0 或更高版本"
                    else -> "操作未完成，请检查电脑连接与账号状态"
                }
            }
        }
        LaunchedEffect(node) {
            fetch(false)
            while (true) {
                delay(1000)
                now = System.currentTimeMillis()
            }
        }
        LinkPanel {
            val label = quota?.activeName?.ifBlank { "未设置" } ?: "等待连接"
            Text("当前主号 · $label", style = PocketType.rowTitle, color = LocalGlassColors.current.content,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (quota != null) {
                val gateway = if (quota.gatewayRunning) "电脑网关已开启" else "电脑网关已关闭"
                LinkNote("可用 " + quota.availableAt(now) + " / " + quota.accounts.size + "  ·  " + gateway)
                if (quota.todayRequests >= 0 || quota.todayTokens >= 0 || quota.todayFailovers >= 0) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DayStat("今日请求", quota.todayRequests, Modifier.weight(1f))
                        DayStat("自动切号", quota.todayFailovers, Modifier.weight(1f))
                        DayStat("总 Token", quota.todayTokens, Modifier.weight(1.2f))
                    }
                } else LinkNote("升级电脑端至 3.6.0 可查看今日用量")
                QuotaMeter("最低剩余额度", quota.minimum)
            }
            if (busy || note.isNotEmpty()) LinkNote(if (busy) "正在与电脑通信…" else note)
            val hasNext = quota != null && quota.accounts.any { it.id != quota.activeAccountId && it.availableAt(now) }
            PocketLinkPrimaryButton("切到下一个满血号", { change("next_ready") }, Modifier.fillMaxWidth(), enabled = !busy && hasNext)
            PocketLinkSecondaryButton("检测全部额度", { fetch(true) }, Modifier.fillMaxWidth(),
                enabled = (!busy || automatic) && (quota == null || quota.accounts.isEmpty() || quota.accounts.any { it.enabled && !it.providerLimited(now) }))
        }
        if (quota == null) return
        val choices = listOf("priority" to "优先级", "round_robin" to "轮询", "highest_quota" to "最高余量")
        PocketSegmentedControl(items = choices, selected = quota.strategy,
            onSelected = { change("set_strategy", strategy = it) }, modifier = Modifier.fillMaxWidth())
        if (quota.accounts.isEmpty()) LinkNote("请在电脑上添加账号。手机不保存 API 密钥。")
        quota.accounts.forEach { account ->
            LinkPanel {
                val active = quota.activeAccountId == account.id
                val limited = account.providerLimited(now)
                val localStatus = account.statusAt(now)
                val state = if (limited) "服务商限流" else when (localStatus) {
                    "ready" -> "就绪"
                    "low" -> "低额预警"
                    "cooldown" -> "冷却中"
                    "exhausted" -> "已耗尽"
                    else -> "检测异常"
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(account.name, Modifier.weight(1f), style = PocketType.rowTitle, color = LocalGlassColors.current.content)
                    SemanticStatusPill(if (account.enabled) state else "已停用",
                        if (account.availableAt(now)) StatusTone.POSITIVE else StatusTone.NEUTRAL)
                }
                val platform = when (account.provider) {
                    "openai_compatible" -> "OpenAI 兼容"
                    "new_api" -> "New API"
                    else -> account.provider
                }
                LinkNote(listOf(platform, account.maskedKey, account.balanceText).filter { it.isNotBlank() }.joinToString(" · "))
                if (account.modelFilter != null) {
                    LinkNote("模型前缀 · " + account.modelFilter.ifBlank { "全部兼容模型" })
                }
                if (account.avgLatencyMs >= 0) {
                    val latency = if (account.avgLatencyMs > 0) account.avgLatencyMs.toString() + " ms" else "—"
                    LinkNote("平均延迟 " + latency + " · 今日 " + metric(account.todayRequests) + " 次 · " +
                        metric(account.todayTokens) + " Token")
                }
                if (account.status == "error" && account.lastError.isNotEmpty()) LinkNote(account.lastError)
                if (account.remainingPercent >= 0) QuotaMeter("剩余额度", account.remainingPercent)
                val until = when {
                    limited -> account.providerRetryUntilMs
                    localStatus == "cooldown" -> account.cooldownUntilMs
                    else -> account.resetAtMs
                }
                if (until > now) {
                    val seconds = (until - now + 999) / 1000
                    val timing = when {
                        limited -> "等待服务商重置 · "
                        localStatus == "cooldown" -> "距恢复 "
                        else -> "距重置 "
                    }
                    LinkNote(timing + seconds / 60 + " 分 " + seconds % 60 + " 秒")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PocketLinkSecondaryButton(if (active) "当前主号" else "设为主号",
                        { change("activate", account.id) }, Modifier.weight(1f), compact = true, enabled = !busy && !active && account.availableAt(now))
                    if (localStatus == "cooldown" || localStatus == "error") {
                        PocketLinkPrimaryButton("解除冷却", { change("clear_cooldown", account.id) },
                            Modifier.weight(1f), compact = true, enabled = !busy && account.enabled)
                    } else {
                        PocketLinkSecondaryButton("冷却 30 分钟", { change("mark_cooldown", account.id) },
                            Modifier.weight(1f), compact = true, enabled = !busy && account.availableAt(now))
                    }
                }
            }
        }
        LinkPanel {
            Text("近期切换", style = PocketType.rowTitle, color = LocalGlassColors.current.content)
            if (quota.recentSwitches.isEmpty()) LinkNote("暂无记录")
            quota.recentSwitches.forEach { item ->
                val time = java.text.DateFormat.getTimeInstance().format(java.util.Date(item.atMs))
                LinkNote(item.fromName + " → " + item.toName)
                LinkNote(time + " · " + item.reason)
            }
        }
    }
}
