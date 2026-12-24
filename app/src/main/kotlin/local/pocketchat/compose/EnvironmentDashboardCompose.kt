package local.pocketchat

import android.content.Intent
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.glass.*
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

private val CHROME_VERSION_REGEX = Regex("Chrome/(\\d+)")

@Immutable
private data class OverviewRowLabels(
    val running: Boolean = false,
    val networkMode: String = "",
    val downloadsDesc: String = "",
    val homeLabel: String = "",
)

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
                val colors = LocalGlassColors.current
                val topFade = remember(colors.groupedBackground) {
                    Brush.verticalGradient(listOf(colors.groupedBackground, Color.Transparent))
                }
                val bottomFade = remember(colors.groupedBackground) {
                    Brush.verticalGradient(listOf(Color.Transparent, colors.groupedBackground))
                }
                var rowLabels by remember { mutableStateOf(OverviewRowLabels()) }
                LaunchedEffect(snapshot, metadata) {
                    val row = metadata
                    rowLabels = withContext(Dispatchers.IO) {
                        OverviewRowLabels(
                            running = EnvironmentPresentation.active(row, EnvironmentSwitcherUi.live(a)),
                            networkMode = DesignNetworkUi.mode(a),
                            downloadsDesc = DefaultDownloads.description(a),
                            homeLabel = BrowserPreferences.homeLabel(a),
                        )
                    }
                }
                Box(Modifier.fillMaxSize().background(colors.groupedBackground).safeDrawingPadding()) {
                    snapshot?.let { Content(it, rowLabels) }
                    Column(Modifier.align(Alignment.TopCenter).fillMaxWidth()) {
                        Box(Modifier.fillMaxWidth().background(colors.groupedBackground)) {
                            GlasmioSheetTopToolbar("环境概览", actions = {
                                PocketSheetCloseButton("关闭", back::run)
                            })
                        }
                        Spacer(Modifier.fillMaxWidth().height(24.dp).background(topFade))
                    }
                    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                        Spacer(Modifier.fillMaxWidth().height(28.dp).background(bottomFade))
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .background(colors.groupedBackground)
                                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 14.dp)
                        ) {
                            NetworkSubmit(if (rowLabels.running) "继续浏览" else "打开浏览器", action = enter::run)
                        }
                    }
                }
            }
        }
    }

    private fun guarded(run: () -> Unit) {
        if (!EnvironmentEditorUi.editorCurrent(a, identity)) { back.run(); EnvironmentEditorUi.unavailable(a); return }
        run()
    }

    private fun compactSelfCheckSubtitle(browser: String, agent: String): String {
        val browserShort = browser
            .replace(" · 独立 Chromium", "")
            .replace(" (", " ")
            .replace(")", "")
            .trim()
        if (agent.isBlank() || agent == "尚未观测") return browserShort.ifBlank { "待自检" }
        val os = when {
            agent.contains("Windows", ignoreCase = true) -> "Windows"
            agent.contains("Macintosh", ignoreCase = true) || agent.contains("Mac OS", ignoreCase = true) -> "macOS"
            agent.contains("Android", ignoreCase = true) -> "Android"
            agent.contains("Linux", ignoreCase = true) -> "Linux"
            else -> ""
        }
        val chrome = CHROME_VERSION_REGEX.find(agent)?.groupValues?.getOrNull(1)?.let { "Chrome $it" }.orEmpty()
        return listOf(browserShort, os, chrome).filter(String::isNotBlank).joinToString(" · ")
            .ifBlank { browserShort.ifBlank { "已观测" } }
    }

    @Composable private fun Content(v: EnvironmentOverviewInfo.Snapshot, rowLabels: OverviewRowLabels) {
        val colors = LocalGlassColors.current
        val name = metadata.optString("name")
        val subline = listOf(metadata.optString("group"), metadata.optString("notes"))
            .filter(String::isNotBlank).joinToString(" · ")
        val active = rowLabels.running
        val hasIp = v.ip.isNotBlank()
        val ipTone = when {
            v.verified -> StatusTone.POSITIVE
            v.checking -> StatusTone.WARNING
            hasIp -> StatusTone.WARNING
            else -> StatusTone.NEUTRAL
        }
        val ipStateLabel = when {
            v.verified -> "已核验"
            v.checking -> "检测中"
            hasIp -> "上次核实"
            else -> "未核验"
        }
        val flag = EnvironmentOverviewDashboard.flag(v.regionCode, v.region)
        val regionSourceDedup = v.regionSource.takeUnless {
            it.isNotBlank() && v.ipSource.contains(it, ignoreCase = true)
        }.orEmpty()
        val connectionClean = if (v.region.isNotBlank()) {
            v.connection.replace(" · ${v.region}", "").replace("${v.region} · ", "").trim()
        } else v.connection
        val ipMeta = listOf(connectionClean, v.ipTime, v.ipSource, regionSourceDedup)
            .filter { it.isNotBlank() && !it.equals(v.region, ignoreCase = true) }
            .distinct().joinToString(" · ")
        val fpSubtitle = listOf(v.language, v.zone)
            .filter { it.isNotBlank() && it != "尚未观测" }.joinToString(" · ")
        val checkSubtitle = remember(v.browser, v.agent) { compactSelfCheckSubtitle(v.browser, v.agent) }
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 66.dp, bottom = 124.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            GlasmioCard(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    BrowserEmblem(slot)
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(name, style = IosTypography.headline, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (subline.isNotBlank()) NetworkNote(subline)
                    }
                    SemanticStatusPill(
                        label = if (active) "运行中" else "待启动",
                        tone = if (active) StatusTone.POSITIVE else StatusTone.NEUTRAL,
                        onClick = enter::run,
                    )
                }
            }
            GlasmioCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(v.ipLabel.ifBlank { "出口 IP" }, style = IosTypography.footnote,
                            fontWeight = FontWeight.Medium, color = colors.secondaryContent)
                        SemanticStatusPill(ipStateLabel, ipTone)
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        if (hasIp) {
                            Text(v.ip, Modifier.weight(1f), fontFamily = FontFamily.Monospace,
                                fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = colors.content,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            GlasmioIconButton({ copyBrowserText(a, "出口 IP", v.ip) }) {
                                SfIcon("doc.on.doc", "复制出口 IP")
                            }
                        } else {
                            Text(if (v.checking) "正在核验出口…" else "轻点下方核验线路获取",
                                style = IosTypography.subheadline, color = colors.secondaryContent)
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (flag == "◎") {
                            SfIcon("mappin.and.ellipse", null, size = 14.dp, tint = colors.secondaryContent)
                        } else {
                            Text(flag, fontSize = 15.sp)
                        }
                        Text(v.region.ifBlank { "地区未取得" }, style = IosTypography.subheadline,
                            color = if (v.region.isBlank()) colors.secondaryContent else colors.content)
                    }
                    if (ipMeta.isNotBlank()) NetworkNote(ipMeta)
                    Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GlasmioButton(inspect::run, Modifier.weight(1f), emphasis = GlassEmphasis.Prominent) {
                            Text("核验线路")
                        }
                        GlasmioButton(
                            queryIp::run,
                            Modifier.weight(1f),
                            navigationSurfaceColor = if (colors.isDark) Color(0xFF323236) else null,
                        ) {
                            Text("查询 IP")
                        }
                    }
                }
            }
            GlasmioGroupedList {
                GlasmioListRow("网络线路", subtitle = rowLabels.networkMode.ifBlank { null }, systemName = "network",
                    showTopSeparator = false, onClick = {
                        guarded { back.run(); a.hub.networkFor(slot); a.hub.networkWorkspace.openEditor(slot, false) }
                    })
                GlasmioListRow("编辑指纹", subtitle = fpSubtitle.ifBlank { null }, systemName = "touchid", onClick = {
                    guarded { back.run(); EnvironmentEditorUi.editTab(a, EnvironmentEditorUi.BROWSER) }
                })
                GlasmioListRow("实时自检", subtitle = checkSubtitle, systemName = "checkmark.shield", onClick = inspectIdentity::run)
                GlasmioListRow("密码本 / 2FA", systemName = "key", onClick = { guarded { EnvironmentVaultUi.showForEnvironment(a, slot) } })
                GlasmioListRow("Cookie", systemName = "cylinder.split.1x2", onClick = cookies::run)
                GlasmioListRow("下载与存储", subtitle = rowLabels.downloadsDesc.ifBlank { null }, systemName = "folder", onClick = { guarded { EnvironmentEditorUi.storage(a) } })
                GlasmioListRow(if (PocketRustCore.isNativeActive()) "导出 PCENV.v2" else "导出 PCENV.v1", systemName = "arrow.up.document",
                    onClick = { guarded { a.startActivity(EnvironmentConfigBackupActivity.exportIntent(a, identity, false)) } })
                GlasmioListRow("环境信息与来源", subtitle = rowLabels.homeLabel.ifBlank { null }, systemName = "info.circle", onClick = details::run)
            }
            GlasmioGroupedList {
                listOf(false, true).forEachIndexed { index, deleting ->
                    GlasmioListRow(titleContent = {
                        Text(if (deleting) "删除环境" else "重置登录数据", color = colors.destructive)
                    }, showTopSeparator = index > 0, showDisclosure = false,
                        onClick = { guarded { maintenance(name, deleting) } })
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
