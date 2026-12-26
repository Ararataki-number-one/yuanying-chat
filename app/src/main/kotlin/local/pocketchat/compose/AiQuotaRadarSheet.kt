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

    @Composable
    private fun Accounts(a: Activity, node: String, rev: Int) {
        val app = a.applicationContext
        val quota = remember(rev) { LinkStream.quota(node) }
        var busy by remember { mutableStateOf(false) }
        var note by remember { mutableStateOf("") }
        var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
        fun fetch(probe: Boolean) {
            if (busy) return
            busy = true
            LinkStream.refreshQuota(app, node, probe) { ok ->
                busy = false
                note = if (ok) "" else "请确认电脑在线并升级至 LumaBrowse 3.5.0"
            }
        }
        fun change(action: String, id: String = "", strategy: String = quota?.strategy ?: "priority") {
            if (busy) return
            busy = true
            LinkStream.switch(app, node, action, id, strategy) { ok ->
                busy = false
                note = if (ok) "电脑已确认操作" else "操作未完成，请检查电脑连接与账号状态"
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
                LinkNote("可用 " + quota.available + " / " + quota.accounts.size + "  ·  " + gateway)
                QuotaMeter("最低剩余额度", quota.minimum)
            }
            if (busy || note.isNotEmpty()) LinkNote(if (busy) "正在与电脑通信…" else note)
            PocketLinkPrimaryButton("切到下一个满血号", { change("next_ready") }, Modifier.fillMaxWidth(), enabled = !busy)
            PocketLinkSecondaryButton("检测全部额度", { fetch(true) }, Modifier.fillMaxWidth(), enabled = !busy)
        }
        if (quota == null) return
        val choices = listOf("priority" to "优先级", "round_robin" to "轮询", "highest_quota" to "最高余量")
        PocketSegmentedControl(items = choices, selected = quota.strategy,
            onSelected = { change("set_strategy", strategy = it) }, modifier = Modifier.fillMaxWidth())
        if (quota.accounts.isEmpty()) LinkNote("请在电脑上添加账号。手机不保存 API 密钥。")
        quota.accounts.forEach { account ->
            LinkPanel {
                val active = quota.activeAccountId == account.id
                val state = when (account.status) {
                    "ready" -> "就绪"
                    "low" -> "低额预警"
                    "cooldown" -> "冷却中"
                    "exhausted" -> "已耗尽"
                    else -> "检测异常"
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(account.name, Modifier.weight(1f), style = PocketType.rowTitle, color = LocalGlassColors.current.content)
                    SemanticStatusPill(if (account.enabled) state else "已停用",
                        if (account.available()) StatusTone.POSITIVE else StatusTone.NEUTRAL)
                }
                val platform = when (account.provider) {
                    "openai_compatible" -> "OpenAI 兼容"
                    "new_api" -> "New API"
                    else -> account.provider
                }
                LinkNote(listOf(platform, account.maskedKey, account.balanceText).filter { it.isNotBlank() }.joinToString(" · "))
                if (account.status == "error" && account.lastError.isNotEmpty()) LinkNote(account.lastError)
                if (account.remainingPercent >= 0) QuotaMeter("剩余额度", account.remainingPercent)
                val until = maxOf(account.cooldownUntilMs, account.resetAtMs.takeIf { account.status != "cooldown" } ?: 0)
                if (until > now) {
                    val seconds = (until - now + 999) / 1000
                    val timing = if (account.status == "cooldown") "距恢复 " else "距重置 "
                    LinkNote(timing + seconds / 60 + " 分 " + seconds % 60 + " 秒")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PocketLinkSecondaryButton(if (active) "当前主号" else "设为主号",
                        { change("activate", account.id) }, Modifier.weight(1f), compact = true, enabled = !busy && !active && account.available())
                    PocketLinkSecondaryButton("冷却 30 分钟", { change("mark_cooldown", account.id) },
                        Modifier.weight(1f), compact = true, enabled = !busy && account.enabled)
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
