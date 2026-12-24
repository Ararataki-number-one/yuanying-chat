package local.pocketchat

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.glass.*
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.*

import android.content.Intent
import androidx.lifecycle.Lifecycle
import org.json.JSONObject

internal class EnvironmentDashboardCompose(
    private val a: MainActivity, private val identity: EnvironmentSpec.Identity,
    private val inspect: Runnable, private val queryIp: Runnable, private val inspectIdentity: Runnable,
    private val details: Runnable, private val enter: Runnable, private val cookies: Runnable, private val back: Runnable
) {
    private val slot = identity.slot
    private var snapshot by mutableStateOf<EnvironmentOverviewInfo.Snapshot?>(null)
    private var metadata by mutableStateOf(JSONObject())

    fun render(value: EnvironmentOverviewInfo.Snapshot, row: JSONObject?) {
        snapshot = value
        metadata = row ?: JSONObject()
    }

    fun view() = ComposeView(a).apply {
        setContent {
            PocketGlasmioTheme {
                Column(Modifier.fillMaxSize().background(LocalGlassColors.current.groupedBackground).safeDrawingPadding()) {
                    GlasmioSheetTopToolbar("环境概览", actions = {
                        GlasmioSheetToolbarButton(onClick = back::run) { SfIcon("xmark", "关闭") }
                    })
                    Box(Modifier.weight(1f)) { snapshot?.let { Content(it) } }
                    Box(Modifier.padding(14.dp)) { NetworkSubmit("继续浏览", action = enter::run) }
                }
            }
        }
    }

    private fun guarded(run: () -> Unit) {
        if (!EnvironmentEditorUi.editorCurrent(a, identity)) { back.run(); EnvironmentEditorUi.unavailable(a); return }
        run()
    }

    @Composable private fun Content(v: EnvironmentOverviewInfo.Snapshot) {
        val name = metadata.optString("name")
        val active = remember(metadata) { EnvironmentPresentation.active(metadata, EnvironmentSwitcherUi.live(a)) }
        NetworkSheetBody {
            GlasmioCard(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    BrowserEmblem(slot)
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Text(name, style = IosTypography.headline)
                        NetworkNote(listOf(metadata.optString("group"), metadata.optString("notes")).filter(String::isNotBlank).joinToString(" · "))
                    }
                    GlasmioListValuePill(if (active) "运行中" else "待启动", onClick = enter::run)
                }
            }
            GlasmioCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    NetworkNote(if (v.verified) "出口 IP · 已核验" else if (v.checking) "出口 IP · 正在检测" else "出口 IP · 未核验")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(v.ipValue, Modifier.weight(1f), fontFamily = FontFamily.Monospace, fontSize = 19.sp)
                        if (v.ip.isNotBlank()) GlasmioIconButton({ copyBrowserText(a, "出口 IP", v.ip) }) { SfIcon("doc.on.doc", "复制出口 IP") }
                    }
                    Text(EnvironmentOverviewDashboard.flag(v.regionCode, v.region) + " " + v.region.ifBlank { "地区未取得" })
                    NetworkNote(listOf(v.connection, v.ipTime, v.ipSource, v.regionSource).filter(String::isNotBlank).distinct().joinToString(" · "))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GlasmioButton(inspect::run) { Text("核验线路") }
                        GlasmioButton(queryIp::run) { Text("查询 IP") }
                    }
                }
            }
            GlasmioGroupedList {
                GlasmioListRow("网络线路", subtitle = DesignNetworkUi.mode(a), systemName = "network", onClick = {
                    guarded { back.run(); a.hub.networkFor(slot); a.hub.networkWorkspace.openEditor(slot, false) }
                })
                GlasmioListRow("编辑指纹", subtitle = v.language + " · " + v.zone, systemName = "touchid", onClick = {
                    guarded { back.run(); EnvironmentEditorUi.editTab(a, EnvironmentEditorUi.BROWSER) }
                })
                GlasmioListRow("实时自检", subtitle = v.browser + " · " + v.agent, systemName = "checkmark.shield", onClick = inspectIdentity::run)
                GlasmioListRow("密码本 / 2FA", systemName = "key.fill", onClick = { guarded { EnvironmentVaultUi.showForEnvironment(a, slot) } })
                GlasmioListRow("Cookie", systemName = "externaldrive", onClick = cookies::run)
                GlasmioListRow("下载与存储", subtitle = DefaultDownloads.description(a), systemName = "folder", onClick = { guarded { EnvironmentEditorUi.storage(a) } })
                GlasmioListRow(if (PocketRustCore.isNativeActive()) "导出 PCENV.v2" else "导出 PCENV.v1", systemName = "arrow.up.document",
                    onClick = { guarded { a.startActivity(EnvironmentConfigBackupActivity.exportIntent(a, identity, false)) } })
                GlasmioListRow("环境信息与来源", subtitle = BrowserPreferences.homeLabel(a), systemName = "info.circle", onClick = details::run)
            }
            GlasmioGroupedList {
                for (deleting in listOf(false, true)) {
                    GlasmioListRow(titleContent = {
                        Text(if (deleting) "删除环境" else "重置登录数据", color = LocalGlassColors.current.destructive)
                    }, onClick = { guarded { maintenance(name, deleting) } })
                }
            }
        }
    }

    private fun maintenance(name: String, deleting: Boolean) {
        val alert = HomeMaintenanceAlert(a, name, deleting)
        alert.show {
            alert.confirm.enabled = false
            Thread({
                val check = runCatching {
                    ProfileCatalog.get(a).withIdentity(identity) {
                        DownloadLibrary.get(a).preflightRemoval(slot)
                        true
                    }
                }
                a.handler.post {
                    if (!alert.isShowing() || a.isDestroyed || a.isFinishing) return@post
                    alert.confirm.enabled = true
                    if (!a.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) || AppLockManager.shieldVisible()) return@post
                    alert.dismiss()
                    guarded {
                        try {
                            check(check.getOrThrow())
                            val expected = if (deleting) ProfileCatalog.get(a).beginDelete(identity) else identity
                            val target = if (deleting) EnvironmentDeleteActivity::class.java else EnvironmentResetActivity::class.java
                            a.startActivity(Intent(a, target).putExtra("slot", slot)
                                .putExtra("confirmedGeneration", expected.generation)
                                .putExtra("confirmedEnvironmentId", expected.environmentId).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            back.run()
                        } catch (_: Exception) { PocketGlasmioDialogs.info(a, "操作未完成", "请核对环境与下载记录后重试。") }
                    }
                }
            }, "environment-maintenance-preflight").start()
        }
    }
}
