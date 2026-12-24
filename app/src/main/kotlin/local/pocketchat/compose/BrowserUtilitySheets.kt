package local.pocketchat

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
                GlasmioGroupedList {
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
                    GlasmioGroupedList {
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
                GlasmioGroupedList {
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
                GlasmioCard(Modifier.fillMaxWidth()) {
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
                        )
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            listOf("75%", "100%", "125%", "150%", "175%", "200%").forEach { tick ->
                                Text(
                                    tick,
                                    style = GlasmioTheme.textStyles.caption2.copy(fontFeatureSettings = "tnum"),
                                    color = if (tick == "$percent%") colors.accent else colors.tertiaryContent,
                                    fontWeight = if (tick == "$percent%") FontWeight.SemiBold else FontWeight.Normal,
                                )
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
                            GlasmioStepper(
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
                GlasmioGroupedList {
                    PocketSwitchPreference(title = { Text("轻量广告与追踪拦截") }, checked = enabled,
                        onCheckedChange = { enabled = it }, showTopSeparator = false, switchContentDescription = "广告拦截")
                    if (host.isNotBlank()) PocketSwitchPreference(title = { Text("放行 $host") },
                        checked = BrowserTrackerBlocker.isWhitelisted(host, allowed), switchContentDescription = "放行当前网站",
                        onCheckedChange = { check ->
                            allowed = if (check) allowed + host else allowed.filterNot { host == it || host.endsWith(".$it") }.toSet()
                        })
                }
                if (allowed.isNotEmpty()) GlasmioGroupedList {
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
                GlasmioGroupedList {
                    listOf(
                        BrowserOrientationPolicy.MODE_AUTO to "跟随系统或设备方向自动旋转",
                        BrowserOrientationPolicy.MODE_LANDSCAPE to "适合宽屏桌面网页与视频播放",
                        BrowserOrientationPolicy.MODE_PORTRAIT to "锁定竖屏单手阅读与浏览",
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
                GlasmioCard(Modifier.fillMaxWidth()) {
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
                GlasmioGroupedList {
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
                    GlasmioGroupedList {
                        GlasmioListRow("继续扫一扫", systemName = "qrcode", showTopSeparator = false, onClick = { close(); a.openQrScanner() })
                        GlasmioListRow("复制文本", systemName = "doc.on.doc", onClick = { copyBrowserText(a, "扫码文本", result.rawText); close() })
                        GlasmioListRow("搜索此内容", systemName = "magnifyingglass", onClick = { close(); a.go(QrScanPolicy.searchUrl(result.rawText)) })
                    }
                }
            }
        }
    }
}
