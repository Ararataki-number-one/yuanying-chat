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
import io.github.neoruaa.glasmio.ui.*

import local.pocketchat.FingerprintLiveReport as Live
import org.json.JSONObject

internal object FingerprintComposeSheet {
    // Retain only the previous observations for this Activity. Never write web telemetry to disk.
    private val last = java.util.WeakHashMap<Activity, Live.Report>()
    private val prior = java.util.WeakHashMap<Activity, Live.Report>()

    @JvmStatic fun settings(a: Activity, current: ChromiumFingerprintStore.State, receipt: JSONObject?,
        observing: Boolean, audit: FingerprintEnvironmentPolicy.AuditReport?, hasReport: Boolean, callback: ChromiumFingerprintUi.Callback) {
        val state = EnvironmentFingerprintFormUi.State.createDefault(true)
        state.applyLoaded(ChromiumFingerprintSpec.from(current.spec()), current.seed)
        PocketGlasmioDialogs.sheet(a, "指纹配置与自检") { close ->
            fun apply(title: String, spec: JSONObject, rotate: Boolean) {
                PocketGlasmioDialogs.alert(a, title, "此环境的全部标签页会重新加载，未提交的内容可能丢失。", "继续", false) {
                    close()
                    callback.save(spec, rotate)
                }
            }
            NetworkSheetBody {
                NetworkNote(Profiles.display(a, current.identity.slot) + " · 配置版本 " + current.revision)
                NetworkNote(ChromiumFingerprintUi.summary(receipt))
                NetworkNote(ChromiumFingerprintUi.effectiveEnvironmentSummary(receipt))
                NetworkNote(ChromiumFingerprintUi.workerSummary(receipt))
                audit?.let {
                    Text(it.summary.orEmpty(), style = IosTypography.headline)
                    it.issues.forEach { issue -> NetworkNote(issue.title + " · " + issue.detail, issue.severity == "warn") }
                }
                NetworkSubmit("检测当前网页", observing) { close(); callback.observe() }
                PocketSheetGroupedList {
                    if (hasReport) GlasmioListRow("查看上次实时检测报告", showTopSeparator = false, onClick = { close(); callback.viewLastReport() })
                    GlasmioListRow("对齐出口地区", showTopSeparator = hasReport, onClick = {
                        val aligned = current.spec().put("timezoneMode", "auto").put("localeMode", "auto").put("hardwareMode", "auto")
                        apply("时区、语言和硬件并发恢复自动选择？", aligned, false)
                    })
                    GlasmioListRow("原生引擎能力", onClick = { PocketGlasmioDialogs.info(a, "指纹保护", ChromiumFingerprintUi.details(receipt)) })
                    GlasmioListRow("更换保护种子", onClick = { apply("更换保护种子？", current.spec(), true) })
                }
                FingerprintFields(a, state, false)
                NetworkSubmit("保存并重新加载") {
                    try { apply("应用指纹设置？", state.toSpecJson(), false) }
                    catch (_: Exception) { PocketGlasmioDialogs.info(a, "配置无效", "请核对指纹字段后重试。") }
                }
            }
        }
    }

    @JvmStatic fun report(a: Activity, caption: String, report: Live.Report, retest: Runnable?, align: Runnable?) {
        val previous = last[a]
        if (previous != null && previous.toPlainText() != report.toPlainText()) prior[a] = previous
        last[a] = report
        val history = prior[a]?.items?.associateBy { it.id }.orEmpty()
        PocketGlasmioDialogs.sheet(a, "指纹实时检测") { close ->
            var filter by remember { mutableIntStateOf(0) }
            NetworkSheetBody {
                PocketSheetCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        SemanticStatusPill("${report.passCount} / ${report.items.size} 项通过", StatusTone.NEUTRAL, onClick = { filter = 1 })
                        Text("${report.score}/100 · ${report.headline}", style = IosTypography.headline)
                        NetworkNote(caption)
                        NetworkNote(report.exitSummary)
                        GlasmioProgressView(report.score / 100f, Modifier.fillMaxWidth())
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GlasmioButton({ copyBrowserText(a, "脱敏报告", report.toPlainText()) }) { Text("复制报告") }
                    GlasmioButton({
                        val intent = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(android.content.Intent.EXTRA_TEXT, report.toPlainText())
                        try { a.startActivity(android.content.Intent.createChooser(intent, "导出报告")) }
                        catch (_: RuntimeException) { PocketGlasmioDialogs.info(a, "导出失败", "没有可用的分享应用") }
                    }) { Text("导出报告") }
                    if (retest != null) GlasmioButton({ close(); retest.run() }) { Text("重新检测") }
                }
                if (report.exitMismatch && align != null) NetworkSubmit("对齐出口并重新加载") { close(); align.run() }
                PocketSegmentedControl(listOf(0 to "全部", 1 to "异常项", 2 to "历史对比"), filter, { filter = it }, Modifier.fillMaxWidth())
                val rows = report.items.filter { filter != 1 || it.verdict != Live.PASS }
                if (rows.isEmpty()) NetworkNote("没有异常项")
                if (filter == 2 && history.isEmpty()) NetworkNote("当前会话尚无其他检测结果")
                else PocketSheetGroupedList {
                    rows.forEach { item ->
                        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(item.label + " · " + item.badgeText, style = IosTypography.headline)
                            val expected = report.expectedValues[item.id]
                            if (filter == 2) NetworkNote("上次  " + (history[item.id]?.observed ?: "未检测"), mono = true)
                            else if (!expected.isNullOrBlank()) NetworkNote("预期  $expected", mono = true)
                            NetworkNote("实测  " + item.observed, mono = true)
                            NetworkNote(item.note, item.verdict == Live.FAIL)
                        }
                    }
                }
            }
        }
    }
}
