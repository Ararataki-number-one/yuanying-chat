package local.pocketchat

import android.app.Activity
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.capsule.ContinuousRoundedRectangle
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.*
import local.pocketchat.FingerprintLiveReport as Live
import org.json.JSONObject

private data class FingerprintMetricCardData(
    val icon: String,
    val title: String,
    val primary: String,
    val secondary: String,
)

private fun buildFingerprintMetrics(spec: ChromiumFingerprintSpec, receipt: JSONObject?): List<FingerprintMetricCardData> {
    val fields = receipt?.optJSONObject("fields") ?: receipt ?: JSONObject()
    val nativeSetup = fields.optJSONObject("nativeSetup")?.optJSONObject("value")
    val eff = nativeSetup?.optJSONObject("effectiveEnvironment")
    val pageEnv = fields.optJSONObject("pageSelfTest")?.optJSONObject("value")?.optJSONObject("environment")

    // 1. 平台与硬件
    val profileLabel = eff?.optString("deviceProfileLabel").orEmpty().ifBlank {
        when (spec.display) {
            "desktop" -> "桌面版画像"
            else -> "手机版画像"
        }
    }
    val cores = pageEnv?.optInt("hardwareConcurrency", 0)?.takeIf { it > 0 }
        ?: eff?.optInt("hardwareConcurrency", 0)?.takeIf { it > 0 }
        ?: 0
    val hwSub = buildString {
        if (cores > 0) append("${cores} 核 CPU")
        else append(if (spec.hardwareMode == "auto") "CPU 自动匹配" else "CPU ${spec.hardwareMode}")
        if (spec.deviceMemoryMode.isNotBlank() && spec.deviceMemoryMode != "auto") {
            append(" · ${spec.deviceMemoryMode}GB")
        }
    }

    // 2. 图形与 WebGL
    val webglTitle = when (spec.webglMode) {
        FingerprintEnvironmentPolicy.WEBGL_HIDE -> "隐藏显卡"
        FingerprintEnvironmentPolicy.WEBGL_OFF -> "原生直通"
        else -> "拟真显卡"
    }
    val graphicsFlags = listOfNotNull(
        if (spec.canvas) "Canvas" else null,
        if (spec.audio) "Audio" else null,
        if (spec.clientRects) "Rects" else null,
    )
    val graphicsSub = if (graphicsFlags.isEmpty()) "页面微扰已关闭"
        else graphicsFlags.joinToString(" · ") + " 微扰"

    // 3. 地区与语言
    val tz = pageEnv?.optString("timezone").orEmpty().ifBlank { eff?.optString("timezone").orEmpty() }
    val loc = pageEnv?.optString("locale").orEmpty().ifBlank { eff?.optString("locale").orEmpty() }
    val regionPrimary = when {
        tz.isNotBlank() -> tz.substringAfterLast('/').replace('_', ' ')
        spec.timezoneMode == FingerprintEnvironmentPolicy.MODE_AUTO -> "随出口自动对齐"
        spec.timezoneMode == FingerprintEnvironmentPolicy.MODE_SYSTEM -> "跟随系统时区"
        else -> spec.timezoneMode
    }
    val regionSub = when {
        loc.isNotBlank() -> "语言 $loc"
        spec.localeMode == FingerprintEnvironmentPolicy.MODE_AUTO -> "语言随出口对齐"
        spec.localeMode == FingerprintEnvironmentPolicy.MODE_APP -> "跟随应用语言"
        else -> spec.localeMode
    }

    // 4. 进程与防泄漏
    val webrtcTitle = if (spec.webrtcMode == FingerprintEnvironmentPolicy.WEBRTC_BLOCK) "WebRTC 全禁" else "WebRTC 仅代理"
    val workerSub = buildString {
        append(if (spec.workers == "restrict") "Worker 受控" else "Worker 常规")
        if (spec.blockThirdPartyCookies) append(" · 禁第三方 Cookie")
    }

    return listOf(
        FingerprintMetricCardData("desktopcomputer", "平台与硬件", profileLabel, hwSub),
        FingerprintMetricCardData("square.3.layers.3d", "图形与 WebGL", webglTitle, graphicsSub),
        FingerprintMetricCardData("globe", "地区与语言", regionPrimary, regionSub),
        FingerprintMetricCardData("lock.shield.fill", "进程与防泄漏", webrtcTitle, workerSub),
    )
}

internal object FingerprintComposeSheet {
    // Retain only the previous observations for this Activity. Never write web telemetry to disk.
    private val last = java.util.WeakHashMap<Activity, Live.Report>()
    private val prior = java.util.WeakHashMap<Activity, Live.Report>()

    @JvmStatic fun settings(
        a: Activity,
        current: ChromiumFingerprintStore.State,
        receipt: JSONObject?,
        observing: Boolean,
        audit: FingerprintEnvironmentPolicy.AuditReport?,
        hasReport: Boolean,
        callback: ChromiumFingerprintUi.Callback,
    ) {
        val loadedSpec = ChromiumFingerprintSpec.from(current.spec())
        val state = EnvironmentFingerprintFormUi.State.createDefault(true)
        state.applyLoaded(loadedSpec, current.seed)
        val envName = Profiles.display(a, current.identity.slot)
        val metrics = buildFingerprintMetrics(loadedSpec, receipt)
        val protectedMode = loadedSpec.protection == "protected"
        val rawSummary = ChromiumFingerprintUi.summary(receipt)
        val rawEffective = ChromiumFingerprintUi.effectiveEnvironmentSummary(receipt)
        val rawWorker = ChromiumFingerprintUi.workerSummary(receipt)

        PocketGlasmioDialogs.sheet(a, "指纹配置与自检") { close ->
            val colors = LocalGlassColors.current
            val haptics = LocalHapticFeedback.current
            val dark = colors.isDark
            val cardShape = remember { ContinuousRoundedRectangle(15.dp) }
            val hairline = if (dark) Color.White.copy(alpha = 0.08f) else colors.subtleStroke.copy(alpha = 0.55f)
            val iconWellBg = if (dark) Color(0xFF28282D) else colors.groupedBackground
            var showRawDetails by remember { mutableStateOf(false) }

            fun apply(title: String, spec: JSONObject, rotate: Boolean) {
                PocketGlasmioDialogs.alert(a, title, "此环境的全部标签页会重新加载，未提交的内容可能丢失。", "继续", false) {
                    close()
                    callback.save(spec, rotate)
                }
            }

            NetworkSheetBody {
                // 1. Hero Protection Card
                PocketSheetCard(Modifier.fillMaxWidth()) {
                    Column(
                        Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            BrowserEmblem(current.identity.slot, 36, circular = true)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    envName,
                                    style = PocketType.rowTitle,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.content,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    "配置版本 v${current.revision} · 独立 Chromium 158",
                                    style = PocketType.rowSubtitle,
                                    color = colors.secondaryContent,
                                    maxLines = 1,
                                )
                            }
                            SemanticStatusPill(
                                label = if (protectedMode) "防护已启用" else "兼容模式",
                                tone = if (protectedMode) StatusTone.POSITIVE else StatusTone.WARNING,
                            )
                        }
                        NetworkSubmit(if (observing) "正在检测当前网页…" else "检测当前网页", observing) {
                            close()
                            callback.observe()
                        }
                    }
                }

                // 2. 2x2 Structured Key Metric Cards Grid
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    metrics.chunked(2).forEach { pair ->
                        Row(
                            Modifier.fillMaxWidth().height(IntrinsicSize.Max),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            pair.forEach { metric ->
                                Column(
                                    Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .clip(cardShape)
                                        .background(colors.elevatedBackground)
                                        .border(0.5.dp, hairline, cardShape)
                                        .padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                                    ) {
                                        Box(
                                            Modifier.size(26.dp).background(iconWellBg, CircleShape),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            SfIcon(metric.icon, null, size = 13.dp, tint = colors.accent)
                                        }
                                        Text(
                                            metric.title,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = colors.secondaryContent,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Text(
                                        metric.primary,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.content,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        metric.secondary,
                                        fontSize = 11.5.sp,
                                        lineHeight = 15.sp,
                                        color = colors.secondaryContent,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }

                // 3. Structured Audit Alert Card (only when issues exist)
                if (audit != null && audit.issues.isNotEmpty()) {
                    val warnBg = if (dark) Color(0xFF282114) else if (AppAppearance.warm()) Color(0xFFF8ECD9) else Color(0xFFFEF3E2)
                    val warnInk = if (dark) Color(0xFFFFB340) else if (AppAppearance.warm()) Color(0xFF8A4708) else Color(0xFF9A4D06)
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(cardShape)
                            .background(warnBg)
                            .border(0.5.dp, warnInk.copy(alpha = 0.25f), cardShape)
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            SfIcon("exclamationmark.triangle.fill", null, size = 15.dp, tint = warnInk)
                            Text(
                                audit.summary.orEmpty().ifBlank { "环境一致性提醒" },
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = warnInk,
                                modifier = Modifier.weight(1f),
                            )
                        }
                        audit.issues.forEach { issue ->
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                SemanticStatusPill(
                                    label = if (issue.severity == "warn") "注意" else "提示",
                                    tone = if (issue.severity == "warn") StatusTone.WARNING else StatusTone.NEUTRAL,
                                )
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                    Text(issue.title, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = colors.content)
                                    Text(issue.detail, fontSize = 11.5.sp, lineHeight = 16.sp, color = colors.secondaryContent)
                                }
                            }
                        }
                    }
                }

                // 4. Collapsible 原始引擎明细 Row
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(cardShape)
                        .background(colors.elevatedBackground)
                        .border(0.5.dp, hairline, cardShape),
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable(role = Role.Button) {
                                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                showRawDetails = !showRawDetails
                            }
                            .padding(horizontal = 13.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            SfIcon("cpu", null, size = 15.dp, tint = colors.secondaryContent)
                            Text(
                                "原始引擎明细",
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = colors.content,
                            )
                        }
                        SfIcon(
                            if (showRawDetails) "chevron.up" else "chevron.down",
                            if (showRawDetails) "收起明细" else "展开明细",
                            size = 13.dp,
                            tint = colors.secondaryContent,
                        )
                    }
                    AnimatedVisibility(visible = showRawDetails) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(start = 13.dp, end = 13.dp, bottom = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(Modifier.fillMaxWidth().height(0.5.dp).background(hairline))
                            NetworkNote(rawSummary)
                            if (rawEffective.isNotBlank()) NetworkNote(rawEffective)
                            if (rawWorker.isNotBlank()) NetworkNote(rawWorker)
                        }
                    }
                }

                // 5. Quick Actions
                PocketSheetGroupedList {
                    if (hasReport) GlasmioListRow("查看上次实时检测报告", systemName = "checkmark.shield", showTopSeparator = false,
                        onClick = { close(); callback.viewLastReport() })
                    GlasmioListRow("对齐出口地区", systemName = "globe", showTopSeparator = hasReport, onClick = {
                        val aligned = current.spec().put("timezoneMode", "auto").put("localeMode", "auto").put("hardwareMode", "auto")
                        apply("时区、语言和硬件并发恢复自动选择？", aligned, false)
                    })
                    GlasmioListRow("原生引擎能力", systemName = "info.circle",
                        onClick = { PocketGlasmioDialogs.info(a, "指纹保护", ChromiumFingerprintUi.details(receipt)) })
                    GlasmioListRow("更换保护种子", systemName = "arrow.clockwise",
                        onClick = { apply("更换保护种子？", current.spec(), true) })
                }

                // 6. Editable Detailed Fields & Save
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
            val colors = LocalGlassColors.current
            val haptics = LocalHapticFeedback.current
            val dark = colors.isDark
            val cardShape = remember { ContinuousRoundedRectangle(15.dp) }
            val insetShape = remember { ContinuousRoundedRectangle(10.dp) }
            val hairline = if (dark) Color.White.copy(alpha = 0.08f) else colors.subtleStroke.copy(alpha = 0.55f)
            val insetBg = if (dark) Color(0xFF1A1A1E) else colors.groupedBackground
            val trackBg = when {
                dark -> Color(0xFF2C2C32)
                AppAppearance.warm() -> Color(0xFFE6DCCB)
                else -> Color(0xFFE5E5EA)
            }
            val scoreTone = when {
                report.score >= 85 && report.failCount == 0 -> StatusTone.POSITIVE
                report.score >= 60 -> StatusTone.WARNING
                else -> StatusTone.DANGER
            }
            val barColor = when (scoreTone) {
                StatusTone.POSITIVE -> if (dark) Color(0xFF34D38B) else Color(0xFF14965A)
                StatusTone.WARNING -> if (dark) Color(0xFFFFB340) else Color(0xFFD97706)
                else -> if (dark) Color(0xFFFF6961) else Color(0xFFC62820)
            }

            NetworkSheetBody {
                // 1. Hero Score Card
                PocketSheetCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    "${report.score}",
                                    fontSize = 34.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = colors.content,
                                    style = IosTypography.largeTitle.copy(fontFeatureSettings = "tnum"),
                                )
                                Text(
                                    "/ 100",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.secondaryContent,
                                    modifier = Modifier.padding(bottom = 5.dp),
                                )
                            }
                            SemanticStatusPill(report.headline.ifBlank { "自检完成" }, scoreTone)
                        }

                        // Color-coded progress bar
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(CircleShape)
                                .background(trackBg),
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth((report.score / 100f).coerceIn(0.04f, 1f))
                                    .fillMaxHeight()
                                    .clip(CircleShape)
                                    .background(barColor),
                            )
                        }

                        // Color-coded Pass / Warn / Fail counters
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            SemanticStatusPill("通过 ${report.passCount}", StatusTone.POSITIVE, onClick = { filter = 0 })
                            SemanticStatusPill("提示 ${report.warnCount}", if (report.warnCount > 0) StatusTone.WARNING else StatusTone.NEUTRAL, onClick = { filter = 1 })
                            SemanticStatusPill("异常 ${report.failCount}", if (report.failCount > 0) StatusTone.DANGER else StatusTone.NEUTRAL, onClick = { filter = 1 })
                        }

                        if (caption.isNotBlank() || report.exitSummary.isNotBlank()) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                if (caption.isNotBlank()) {
                                    Text(caption, style = PocketType.rowSubtitle, color = colors.secondaryContent, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                if (report.exitSummary.isNotBlank()) {
                                    Text(
                                        report.exitSummary.replace("） ·", "）·"),
                                        style = PocketType.rowSubtitle,
                                        color = colors.secondaryContent,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }

                        // Compact Action Pills: 复制 | 导出 | 重测
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            @Composable
                            fun ReportAction(icon: String, label: String, onClick: () -> Unit) {
                                Row(
                                    Modifier
                                        .weight(1f)
                                        .height(34.dp)
                                        .clip(CircleShape)
                                        .background(insetBg)
                                        .border(0.5.dp, hairline, CircleShape)
                                        .clickable(role = Role.Button) {
                                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                            onClick()
                                        }
                                        .padding(horizontal = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
                                ) {
                                    SfIcon(icon, null, size = 13.dp, tint = colors.content)
                                    Text(label, style = PocketType.chip, color = colors.content, maxLines = 1)
                                }
                            }
                            ReportAction("doc.on.doc", "复制") {
                                copyBrowserText(a, "脱敏报告", report.toPlainText())
                            }
                            ReportAction("square.and.arrow.up", "导出") {
                                val intent = Intent(Intent.ACTION_SEND).setType("text/plain")
                                    .putExtra(Intent.EXTRA_TEXT, report.toPlainText())
                                try { a.startActivity(Intent.createChooser(intent, "导出报告")) }
                                catch (_: RuntimeException) { PocketGlasmioDialogs.info(a, "导出失败", "没有可用的分享应用") }
                            }
                            if (retest != null) {
                                ReportAction("arrow.clockwise", "重测") { close(); retest.run() }
                            }
                        }
                    }
                }

                if (report.exitMismatch && align != null) {
                    NetworkSubmit("对齐出口并重新加载") { close(); align.run() }
                }

                PocketSegmentedControl(
                    listOf(0 to "全部 (${report.items.size})", 1 to "异常项", 2 to "历史对比"),
                    filter,
                    { filter = it },
                    Modifier.fillMaxWidth(),
                )

                val rows = report.items.filter { filter != 1 || it.verdict != Live.PASS }
                if (rows.isEmpty()) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(cardShape)
                            .background(colors.elevatedBackground)
                            .border(0.5.dp, hairline, cardShape)
                            .padding(vertical = 18.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("全部检测项均已通过，无异常", style = PocketType.rowSubtitle, color = colors.secondaryContent)
                    }
                } else if (filter == 2 && history.isEmpty()) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(cardShape)
                            .background(colors.elevatedBackground)
                            .border(0.5.dp, hairline, cardShape)
                            .padding(vertical = 18.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("当前会话尚无其他历史检测结果", style = PocketType.rowSubtitle, color = colors.secondaryContent)
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                        rows.forEach { item ->
                            val itemTone = when (item.verdict) {
                                Live.PASS -> StatusTone.POSITIVE
                                Live.WARN -> StatusTone.WARNING
                                else -> StatusTone.DANGER
                            }
                            val expected = report.expectedValues[item.id]
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(cardShape)
                                    .background(colors.elevatedBackground)
                                    .border(0.5.dp, hairline, cardShape)
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        item.label,
                                        Modifier.weight(1f).padding(end = 8.dp),
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.content,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    SemanticStatusPill(item.badgeText.ifBlank { item.verdict }, itemTone)
                                }

                                // Structured 预期 / 实测 comparison block
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(insetShape)
                                        .background(insetBg)
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    @Composable
                                    fun CompareLine(tag: String, value: String) {
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.Top,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Text(
                                                tag,
                                                fontSize = 11.5.sp,
                                                lineHeight = 18.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = colors.secondaryContent,
                                                modifier = Modifier.width(30.dp).alignByBaseline(),
                                            )
                                            Text(
                                                value,
                                                fontSize = 11.5.sp,
                                                lineHeight = 18.sp,
                                                fontFamily = FontFamily.Monospace,
                                                color = colors.content,
                                                modifier = Modifier.weight(1f).alignByBaseline(),
                                                maxLines = 3,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    if (filter == 2) {
                                        CompareLine("上次", history[item.id]?.observed ?: "未检测")
                                    } else if (!expected.isNullOrBlank()) {
                                        CompareLine("预期", expected)
                                    }
                                    CompareLine("实测", item.observed.ifBlank { "无返回" })
                                }

                                if (item.note.isNotBlank()) {
                                    Text(
                                        item.note,
                                        fontSize = 12.sp,
                                        lineHeight = 16.sp,
                                        color = if (item.verdict == Live.FAIL) colors.destructive else colors.secondaryContent,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
