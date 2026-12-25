package local.pocketchat

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kyant.capsule.ContinuousCapsule
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.glass.*
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberCanvasBackdrop
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.*
import com.cefrium.CefriumBrowser
import com.cefrium.CefriumJsDialogType
import kotlin.math.roundToInt

internal object BrowserUtilitySheets {
    @JvmStatic fun home(a: BrowserActivity) {
        if (a.destroyed || a.isFinishing) return
        val current = BrowserPreferences.home(a)
        val custom = BrowserPreferences.customHomeSites(a)
        val page = BrowserHomePresets.normalizeUrlOrEmpty(a.selected?.url.orEmpty())
        val compact = custom.size <= 2
        PocketGlasmioDialogs.sheet(a, "主页与快捷入口", fitContent = compact, medium = !compact) { close ->
            val colors = LocalGlassColors.current
            GlasmioSheetScrollColumn(spacing = 12.dp, extraBottom = 20.dp) {
                NetworkNote("当前主页：" + BrowserHomePresets.summary(current, custom))
                PocketSheetGroupedList {
                    BrowserHomePresets.BUILT_IN.forEachIndexed { index, site ->
                        val active = site == BrowserHomePresets.match(page) || site.url == current
                        GlasmioListRow(
                            site.label,
                            subtitle = site.domain,
                            showTopSeparator = index > 0,
                            showDisclosure = false,
                            systemName = "safari",
                            trailing = {
                                if (active) SfIcon("checkmark", "当前主页", size = 15.dp, tint = colors.accent)
                            },
                            onClick = { close(); a.go(site.url) },
                        )
                    }
                }
                if (custom.isNotEmpty()) {
                    NetworkNote("已收藏自定义主页")
                    PocketSheetGroupedList {
                        custom.forEachIndexed { index, site ->
                            val active = site.url == current
                            GlasmioListRow(
                                site.name,
                                subtitle = BrowserHomePresets.hostLabel(site.url),
                                systemName = "globe",
                                showTopSeparator = index > 0,
                                showDisclosure = false,
                                trailing = {
                                    if (active) SfIcon("checkmark", "当前主页", size = 15.dp, tint = colors.accent)
                                },
                                onClick = { close(); a.go(site.url) },
                            )
                        }
                    }
                }
                PocketSheetGroupedList {
                    val canSet = page.isNotBlank() && page != current
                    if (canSet) GlasmioListRow("将当前网页设为默认主页", subtitle = BrowserHomePresets.label(page, custom),
                        systemName = "star.fill", showTopSeparator = false, onClick = {
                            close()
                            if (BrowserPreferences.saveHome(a, page)) {
                                a.onHomePreferenceChanged()
                                a.showGestureHud("已设为本环境主页")
                            } else a.message("主页设置暂时无法保存，请重试")
                        })
                    GlasmioListRow("更改或自定义默认主页", systemName = "house", showTopSeparator = canSet,
                        onClick = { close(); BrowserSettingsUi.show(a, a::onHomePreferenceChanged) })
                }
            }
        }
    }

    @JvmStatic fun javascript(a: BrowserActivity, type: CefriumJsDialogType, message: String?, default: String?,
                              callback: CefriumBrowser.JsDialogCallback) {
        val prompt = type == CefriumJsDialogType.PROMPT
        val answered = java.util.concurrent.atomic.AtomicBoolean()
        fun answer(ok: Boolean, value: String) {
            if (answered.compareAndSet(false, true)) callback.continueDialog(ok, value)
        }
        if (a.isDestroyed || a.isFinishing) { answer(false, ""); return }
        val title = if (prompt) "网页输入提示" else if (type == CefriumJsDialogType.ALERT) "网页提示" else "网页确认"
        PocketGlasmioDialogs.sheet(a, title, Runnable { answer(false, "") }, fitContent = true) { close ->
            var input by remember { mutableStateOf(if (prompt) default.orEmpty() else "") }
            NetworkSheetBody {
                Text(message.orEmpty())
                if (prompt) GlasmioTextField(input, { input = it }, placeholder = "输入内容", modifier = Modifier.fillMaxWidth())
                NetworkSubmit("确定") { answer(true, input); close() }
                if (type != CefriumJsDialogType.ALERT) GlasmioButton(close) { Text("取消") }
            }
        }
    }

    @JvmStatic fun zoom(a: BrowserActivity, dismissed: Runnable): Runnable =
        PocketGlasmioDialogs.sheet(a, "网页缩放", dismissed, fitContent = true) { close ->
            val colors = LocalGlassColors.current
            var percent by remember { mutableIntStateOf(a.zoomPercent().coerceIn(75, 200)) }
            fun applyPercent(next: Int) {
                val clamped = next.coerceIn(75, 200)
                a.setPageZoom(clamped / 100f)
                percent = a.zoomPercent().coerceIn(75, 200)
            }
            val sliderBackdrop = rememberCanvasBackdrop(colors.groupedBackground)
            val trackConfig = remember {
                GlasmioSliderTrackConfiguration(numberOfTicks = 6, allowsTickValuesOnly = false)
            }
            GlasmioSheetScrollColumn(spacing = 14.dp, extraBottom = 20.dp) {
                PocketSheetCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    "$percent%",
                                    style = GlasmioTheme.textStyles.title1.copy(
                                        fontWeight = FontWeight.Bold,
                                        fontFeatureSettings = "tnum",
                                    ),
                                    color = colors.content,
                                )
                                Text(
                                    BrowserDisplay.label(a.selected?.desktop != false) + " · 即时生效",
                                    style = GlasmioTheme.textStyles.footnote,
                                    color = colors.secondaryContent,
                                )
                            }
                            GlasmioButton(
                                onClick = { applyPercent(100) },
                                enabled = percent != 100,
                                size = GlasmioButtonSize.Small,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    SfIcon("arrow.counterclockwise", null, size = 13.dp)
                                    Text("重置 100%")
                                }
                            }
                        }
                        val warm = AppAppearance.warm()
                        GlasmioSlider(
                            value = (percent / 100f).coerceIn(0.75f, 2.0f),
                            onValueChange = { raw ->
                                val stepped = ((raw * 20f).roundToInt() * 5).coerceIn(75, 200)
                                if (stepped != percent) applyPercent(stepped)
                            },
                            modifier = Modifier.fillMaxWidth(),
                            valueRange = 0.75f..2.0f,
                            backdrop = sliderBackdrop,
                            trackConfiguration = trackConfig,
                            minimumTrackTintColor = colors.accent,
                            maximumTrackTintColor = if (warm) Color(0xFFDFD5C5) else Color.Unspecified,
                            thumbTintColor = if (warm) Color(0xFFFFFDF6) else Color.Unspecified,
                        )
                        val tickValues = remember { listOf(75, 100, 125, 150, 175, 200) }
                        Layout(
                            modifier = Modifier.fillMaxWidth(),
                            content = {
                                tickValues.forEach { tick ->
                                    Text(
                                        "$tick%",
                                        style = GlasmioTheme.textStyles.caption2.copy(fontFeatureSettings = "tnum"),
                                        color = if (tick == percent) colors.accent else colors.secondaryContent,
                                        fontWeight = if (tick == percent) FontWeight.SemiBold else FontWeight.Normal,
                                        maxLines = 1,
                                    )
                                }
                            },
                        ) { measurables, constraints ->
                            val placeables = measurables.map { it.measure(constraints.copy(minWidth = 0)) }
                            val width = constraints.maxWidth
                            val height = placeables.maxOfOrNull { it.height } ?: 0
                            val insetPx = 18.5.dp.toPx()
                            val span = (width - insetPx * 2f).coerceAtLeast(0f)
                            layout(width, height) {
                                placeables.forEachIndexed { index, placeable ->
                                    val fraction = if (placeables.size <= 1) 0f else index.toFloat() / (placeables.size - 1)
                                    val centerX = insetPx + span * fraction
                                    val x = (centerX - placeable.width / 2f).roundToInt()
                                        .coerceIn(0, (width - placeable.width).coerceAtLeast(0))
                                    placeable.placeRelative(x, (height - placeable.height) / 2)
                                }
                            }
                        }
                        Spacer(Modifier.fillMaxWidth().height(0.5.dp).background(colors.separator))
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                "精细步进 (±5%)",
                                style = GlasmioTheme.textStyles.subheadline,
                                color = colors.content,
                            )
                            ZoomStepper(
                                value = (percent / 5).coerceIn(15, 40),
                                onValueChange = { applyPercent(it * 5) },
                                range = 15..40,
                                decreaseContentDescription = "缩小 5%",
                                increaseContentDescription = "放大 5%",
                            )
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(75, 100, 125, 150, 200).forEach { p ->
                        GlasmioButton(
                            onClick = { applyPercent(p) },
                            modifier = Modifier.weight(1f),
                            size = GlasmioButtonSize.Small,
                            emphasis = if (percent == p) GlassEmphasis.Prominent else GlassEmphasis.Regular,
                        ) { Text("$p%", maxLines = 1, overflow = TextOverflow.Clip) }
                    }
                }
                NetworkSubmit("完成", action = close)
            }
        }

    @JvmStatic fun blocker(a: BrowserActivity) {
        val host = BrowserTrackerBlocker.normalizeSiteHost(a.selected?.url.orEmpty())
        PocketGlasmioDialogs.sheet(a, "广告与追踪拦截", medium = true) { close ->
            var enabled by remember { mutableStateOf(a.adBlockEnabled) }
            var allowed by remember { mutableStateOf(a.adBlockWhitelist.toSet()) }
            NetworkSheetBody {
                NetworkNote("当前页拦截 ${a.selected?.blockedCount?.get() ?: 0} 次 · ${BrowserTrackerBlocker.ruleCount()} 个规则域名")
                PocketSheetGroupedList {
                    PocketSwitchPreference(title = { Text("轻量广告与追踪拦截") }, checked = enabled,
                        onCheckedChange = { enabled = it }, showTopSeparator = false, switchContentDescription = "广告拦截")
                    if (host.isNotBlank()) PocketSwitchPreference(title = { Text("放行 $host") },
                        checked = BrowserTrackerBlocker.isWhitelisted(host, allowed), switchContentDescription = "放行当前网站",
                        onCheckedChange = { check ->
                            allowed = if (check) allowed + host else allowed.filterNot { host == it || host.endsWith(".$it") }.toSet()
                        })
                }
                if (allowed.isNotEmpty()) PocketSheetGroupedList {
                    allowed.forEachIndexed { idx, entry ->
                        GlasmioListRow(entry, subtitle = "点按移出白名单", showTopSeparator = idx > 0,
                            onClick = { allowed = allowed - entry })
                    }
                }
                NetworkSubmit("保存并刷新") { close(); a.applyAdBlockSettings(enabled, LinkedHashSet(allowed)) }
            }
        }
    }

    @JvmStatic fun orientation(a: BrowserActivity) {
        PocketGlasmioDialogs.sheet(a, "屏幕方向", fitContent = true) { close ->
            val colors = LocalGlassColors.current
            GlasmioSheetScrollColumn(spacing = 12.dp, extraBottom = 20.dp) {
                PocketSheetGroupedList {
                    listOf(
                        BrowserOrientationPolicy.MODE_AUTO to "跟随系统或设备方向自动旋转",
                        BrowserOrientationPolicy.MODE_LANDSCAPE to "适合宽屏桌面网页与视频播放",
                        BrowserOrientationPolicy.MODE_PORTRAIT to "适合单手阅读与浏览",
                    ).forEachIndexed { index, (mode, desc) ->
                        val active = a.orientationMode == mode
                        GlasmioListRow(
                            BrowserOrientationPolicy.label(mode),
                            subtitle = desc,
                            showTopSeparator = index > 0,
                            showDisclosure = false,
                            trailing = {
                                if (active) SfIcon("checkmark", "当前方向", size = 15.dp, tint = colors.accent)
                            },
                            onClick = { close(); a.applyOrientationMode(mode) },
                        )
                    }
                }
            }
        }
    }

    @JvmStatic fun link(a: BrowserActivity, url: String, paste: Boolean) {
        PocketGlasmioDialogs.sheet(a, if (paste) "地址栏快捷操作" else "链接", fitContent = true) { close ->
            GlasmioSheetScrollColumn(spacing = 12.dp, extraBottom = 20.dp) {
                PocketSheetCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            BrowserHomePresets.hostLabel(url).ifBlank { "网址" },
                            style = GlasmioTheme.textStyles.headline,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        NetworkNote(url, mono = true)
                    }
                }
                PocketSheetGroupedList {
                    GlasmioListRow(
                        if (paste) "粘贴并前往" else "在当前标签页打开",
                        systemName = if (paste) "doc.on.clipboard" else "safari",
                        showTopSeparator = false,
                        onClick = { close(); a.go(url) },
                    )
                    GlasmioListRow(
                        "在新标签页打开",
                        systemName = "plus.square.on.square",
                        onClick = { close(); a.newTab(url) },
                    )
                    GlasmioListRow(
                        if (paste) "复制当前网址" else "复制链接",
                        systemName = "doc.on.doc",
                        onClick = {
                            copyBrowserText(a, "网址", if (paste) a.selected?.url.orEmpty() else url)
                            close()
                        },
                    )
                    if (paste) GlasmioListRow(
                        "打开网页窗口",
                        systemName = "square.on.square",
                        onClick = { close(); a.showTabs() },
                    )
                }
            }
        }
    }

    @JvmStatic fun qr(a: BrowserActivity, result: QrScanPolicy.Result) {
        if (result.kind == QrScanPolicy.Kind.LUMA_PAIR) {
            DeviceLinkComposeSheets.showPastePairUriSheet(a, result.rawText)
            return
        }
        val totp = result.kind == QrScanPolicy.Kind.TOTP
        PocketGlasmioDialogs.sheet(a, if (totp) "识别到 2FA 密钥" else "扫码结果", fitContent = true) { close ->
            SecureSheet(a)
            NetworkSheetBody {
                if (totp) {
                    Text(result.totpIssuer, style = GlasmioTheme.textStyles.headline)
                    NetworkNote(result.totpAccount)
                    VaultComposeSheet.Code(a, result.rawText)
                    NetworkSubmit("存入当前环境密码本") { close(); EnvironmentVaultUi.showScannedTotpModal(a, result.rawText) }
                } else {
                    NetworkNote(result.safetyHint)
                    androidx.compose.foundation.text.selection.SelectionContainer { Text(result.rawText) }
                    PocketSheetGroupedList {
                        GlasmioListRow("继续扫一扫", systemName = "qrcode", showTopSeparator = false, onClick = { close(); a.openQrScanner() })
                        GlasmioListRow("复制文本", systemName = "doc.on.doc", onClick = { copyBrowserText(a, "扫码文本", result.rawText); close() })
                        GlasmioListRow("搜索此内容", systemName = "magnifyingglass", onClick = { close(); a.go(QrScanPolicy.searchUrl(result.rawText)) })
                    }
                }
            }
        }
    }

    @Composable
    private fun ZoomStepper(
        value: Int,
        onValueChange: (Int) -> Unit,
        range: IntRange,
        decreaseContentDescription: String,
        increaseContentDescription: String,
    ) {
        if (!AppAppearance.warm()) {
            GlasmioStepper(
                value = value,
                onValueChange = onValueChange,
                range = range,
                decreaseContentDescription = decreaseContentDescription,
                increaseContentDescription = increaseContentDescription,
            )
            return
        }
        val colors = LocalGlassColors.current
        val haptic = LocalHapticFeedback.current
        val canDec = value > range.first
        val canInc = value < range.last
        Row(
            Modifier
                .width(94.dp)
                .height(32.dp)
                .clip(ContinuousCapsule)
                .background(Color(0xFFEBE2D3)),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .semantics { contentDescription = decreaseContentDescription }
                    .clickable(enabled = canDec, role = Role.Button) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onValueChange((value - 1).coerceIn(range))
                    },
                contentAlignment = Alignment.Center,
            ) {
                val tint = if (canDec) colors.content else colors.tertiaryContent
                Canvas(Modifier.size(13.dp)) {
                    val y = size.height / 2f
                    drawLine(tint, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.6.dp.toPx(), cap = StrokeCap.Round)
                }
            }
            Spacer(Modifier.width(0.5.dp).height(16.dp).background(colors.separator))
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .semantics { contentDescription = increaseContentDescription }
                    .clickable(enabled = canInc, role = Role.Button) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onValueChange((value + 1).coerceIn(range))
                    },
                contentAlignment = Alignment.Center,
            ) {
                val tint = if (canInc) colors.content else colors.tertiaryContent
                Canvas(Modifier.size(13.dp)) {
                    val c = size.width / 2f
                    val stroke = 1.6.dp.toPx()
                    drawLine(tint, Offset(0f, c), Offset(size.width, c), strokeWidth = stroke, cap = StrokeCap.Round)
                    drawLine(tint, Offset(c, 0f), Offset(c, size.height), strokeWidth = stroke, cap = StrokeCap.Round)
                }
            }
        }
    }
}
