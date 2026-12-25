package local.pocketchat

import android.app.Activity
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.glass.*
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.*

import io.github.neoruaa.glasmio.scaffold.GlasmioProgressIndicator
import java.net.HttpURLConnection
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import local.pocketchat.DnsProtectionPolicy as Policy

internal object DnsLeakComposeSheet {
    @JvmStatic fun show(a: Activity, slot: Int, ip: String?, country: String?, route: DnsLeakUi.ProbeRoute, saved: Runnable?) {
        val initial = NetworkDns.loadPolicy(a, slot)
        val cancelled = AtomicBoolean(false)
        val connection = AtomicReference<HttpURLConnection>()
        val done = Runnable {
            cancelled.set(true)
            connection.getAndSet(null)?.let { DnsLeakUi.WORKER.execute { try { it.disconnect() } catch (_: RuntimeException) { /* already closed */ } } }
        }
        PocketGlasmioDialogs.sheet(a, "DNS 泄漏检测", done) { close ->
            var mode by remember { mutableStateOf(initial.mode) }
            var custom by remember { mutableStateOf(initial.customDoh) }
            var remote by remember { mutableStateOf(initial.forceRemote) }
            var report by remember { mutableStateOf<Policy.LeakReport?>(null) }
            var testing by remember { mutableStateOf(false) }
            var saving by remember { mutableStateOf(false) }
            var error by remember { mutableStateOf("") }
            val valid = mode != Policy.MODE_CUSTOM || Policy.isValidCustomDohUrl(custom)
            NetworkSheetBody {
                PocketSheetCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(when {
                            !route.ready -> "线路未就绪"
                            testing -> "正在检测解析器…"
                            report?.verdict == Policy.VERDICT_SAFE -> "无 DNS 泄漏"
                            report?.verdict == Policy.VERDICT_LEAK -> "发现直连风险"
                            else -> report?.headline ?: Profiles.display(a, slot)
                        }, style = IosTypography.headline)
                        val routeMeta = listOf(route.routeLabel, listOfNotNull(ip?.takeIf { it.isNotBlank() }, country?.takeIf { it.isNotBlank() }).joinToString(" "))
                            .filter(String::isNotBlank).joinToString(" · ")
                        if (routeMeta.isNotBlank()) NetworkNote(routeMeta, mono = true)
                        if (!route.ready) NetworkNote(route.blockReason, true)
                        if (testing) GlasmioProgressIndicator(size = 22.dp)
                        report?.let {
                            NetworkNote(it.detail)
                            NetworkNote(it.activeDohUrl + " · " + if (it.dohLatencyMs > 0) "${it.dohLatencyMs} ms" else "未测得", mono = true)
                            GlasmioProgressView(1f, Modifier.fillMaxWidth())
                        }
                    }
                }
                NetworkSubmit("开始检测", testing, route.ready && valid && !saving) {
                    testing = true
                    report = null
                    error = ""
                    val url = Policy.primaryDohUrl(mode, custom)
                    val force = remote
                    DnsLeakUi.WORKER.execute {
                        val result = runCatching { DnsLeakUi.runLiveLeakTest(ip, country, route, url, force, cancelled, connection) }.getOrNull()
                        a.runOnUiThread {
                            if (!cancelled.get()) {
                                report = result
                                testing = false
                                if (result == null) error = "探测失败，请重试"
                            }
                        }
                    }
                }
                report?.let { result ->
                    PocketSheetGroupedList {
                        result.resolvers.forEach { r ->
                            Column(Modifier.padding(12.dp)) {
                                NetworkNote(r.ip, mono = true)
                                NetworkNote(r.countryName + " " + r.countryCode + " " + r.asn)
                            }
                        }
                    }
                }
                val colors = LocalGlassColors.current
                PocketSheetGroupedList {
                    PocketSwitchPreference(title = { Text("强制代理远端解析") }, checked = remote,
                        onCheckedChange = { remote = it; report = null }, switchContentDescription = "远端解析",
                        isEnabled = !testing && !saving, showTopSeparator = false)
                }
                Column {
                    PocketSheetGroupTitle("加密 DNS（DoH）")
                    PocketSheetGroupedList {
                        listOf(Policy.MODE_AUTO, Policy.MODE_CLOUDFLARE, Policy.MODE_GOOGLE, Policy.MODE_QUAD9, Policy.MODE_CUSTOM)
                            .forEachIndexed { idx, id ->
                                val selected = mode == id
                                GlasmioListRow(
                                    Policy.modeLabel(id),
                                    showTopSeparator = idx > 0,
                                    showDisclosure = false,
                                    leading = {
                                        SfIcon(
                                            if (selected) "checkmark.circle.fill" else "circle",
                                            null,
                                            size = 20.dp,
                                            tint = if (selected) colors.accent else colors.tertiaryContent,
                                        )
                                    },
                                    onClick = { if (!testing && !saving) { mode = id; report = null } },
                                )
                            }
                        if (mode == Policy.MODE_CUSTOM) GlasmioTextField(custom, { custom = it.trim(); report = null },
                            enabled = !testing && !saving, placeholder = "公网 HTTPS DoH 地址", modifier = Modifier.fillMaxWidth().padding(12.dp))
                    }
                }
                if (!route.internalCore) NetworkNote("外部 VPN 或系统 DNS 不受内置 DoH 设置控制。")
                val errMsg = if (valid) error else "请输入有效的公网 HTTPS 地址"
                if (errMsg.isNotBlank()) NetworkNote(errMsg, true)
                val dirty = mode != initial.mode || custom != initial.customDoh || remote != initial.forceRemote
                val saveAction: () -> Unit = {
                    saving = true
                    val config = Triple(mode, custom, remote)
                    DnsLeakUi.WORKER.execute {
                        val ok = NetworkDns.savePolicy(a.applicationContext, slot, config.first, config.second, config.third)
                        a.runOnUiThread {
                            saving = false
                            if (!a.isDestroyed && !a.isFinishing) {
                                if (ok) { close(); saved?.run() } else error = "DNS 设置保存失败"
                            }
                        }
                    }
                }
                if (dirty) {
                    NetworkSubmit("保存 DNS 设置", saving, valid && !testing, saveAction)
                } else {
                    val saveActive = !saving && valid && !testing
                    val disabledColor = disabledActionTextColor(colors)
                    GlasmioButton(
                        onClick = saveAction,
                        modifier = Modifier.fillMaxWidth(),
                        size = GlasmioButtonSize.Large,
                        enabled = saveActive,
                        emphasis = GlassEmphasis.Regular,
                    ) {
                        if (saving) GlasmioProgressIndicator(size = 18.dp)
                        if (saveActive) Text("保存 DNS 设置") else Text("保存 DNS 设置", color = disabledColor)
                    }
                }
            }
        }
    }
}
