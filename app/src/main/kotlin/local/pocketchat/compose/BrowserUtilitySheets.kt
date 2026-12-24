package local.pocketchat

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

import io.github.neoruaa.glasmio.preference.GlasmioSwitchPreference
import com.cefrium.CefriumBrowser
import com.cefrium.CefriumJsDialogType

internal object BrowserUtilitySheets {
    @JvmStatic fun home(a: BrowserActivity) {
        if (a.destroyed || a.isFinishing) return
        val current = BrowserPreferences.home(a)
        val custom = BrowserPreferences.customHomeSites(a)
        val page = BrowserHomePresets.normalizeUrlOrEmpty(a.selected?.url.orEmpty())
        PocketGlasmioDialogs.sheet(a, "主页与快捷入口", medium = true) { close ->
            NetworkSheetBody {
                NetworkNote("当前主页：" + BrowserHomePresets.summary(current, custom))
                GlasmioGroupedList {
                    BrowserHomePresets.BUILT_IN.forEachIndexed { index, site ->
                        GlasmioListRow(site.label, subtitle = site.domain, showTopSeparator = index > 0,
                            systemName = if (site == BrowserHomePresets.match(page)) "checkmark.circle.fill" else "safari",
                            onClick = { close(); a.go(site.url) })
                    }
                }
                if (custom.isNotEmpty()) {
                    NetworkNote("已收藏自定义主页")
                    GlasmioGroupedList {
                        custom.forEachIndexed { index, site ->
                            GlasmioListRow(site.name, subtitle = BrowserHomePresets.hostLabel(site.url),
                                systemName = if (site.url == current) "checkmark.circle.fill" else "globe",
                                showTopSeparator = index > 0, onClick = { close(); a.go(site.url) })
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
            var percent by remember { mutableIntStateOf(a.zoomPercent()) }
            fun set(value: Float) { a.setPageZoom(value); percent = a.zoomPercent() }
            NetworkSheetBody {
                NetworkNote(BrowserDisplay.label(a.selected?.desktop != false) + " · 即时应用")
                GlasmioBottomToolbar {
                    GlasmioIconButton({ set(a.viewport.pageZoom - .10f) }) { SfIcon("minus.circle", "缩小") }
                    Text("$percent%", Modifier.weight(1f), textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        style = IosTypography.headline.copy(fontFeatureSettings = "tnum"))
                    GlasmioIconButton({ set(a.viewport.pageZoom + .10f) }) { SfIcon("plus", "放大") }
                }
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    for (p in 75..200 step 25) GlasmioButton({ set(p / 100f) }) { Text("$p%") }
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
                    GlasmioSwitchPreference(title = { Text("轻量广告与追踪拦截") }, checked = enabled,
                        onCheckedChange = { enabled = it }, switchContentDescription = "广告拦截")
                    if (host.isNotBlank()) GlasmioSwitchPreference(title = { Text("放行 $host") },
                        checked = BrowserTrackerBlocker.isWhitelisted(host, allowed), switchContentDescription = "放行当前网站",
                        onCheckedChange = { check ->
                            allowed = if (check) allowed + host else allowed.filterNot { host == it || host.endsWith(".$it") }.toSet()
                        })
                }
                if (allowed.isNotEmpty()) GlasmioGroupedList {
                    allowed.forEach { entry ->
                        GlasmioListRow(entry, subtitle = "点按移出白名单", onClick = { allowed = allowed - entry })
                    }
                }
                NetworkSubmit("保存并刷新") { close(); a.applyAdBlockSettings(enabled, LinkedHashSet(allowed)) }
            }
        }
    }

    @JvmStatic fun orientation(a: BrowserActivity) {
        PocketGlasmioDialogs.sheet(a, "屏幕方向", fitContent = true) { close ->
            NetworkSheetBody {
                GlasmioGroupedList {
                    listOf(BrowserOrientationPolicy.MODE_AUTO, BrowserOrientationPolicy.MODE_LANDSCAPE,
                        BrowserOrientationPolicy.MODE_PORTRAIT).forEach { mode ->
                        GlasmioListRow(BrowserOrientationPolicy.label(mode),
                            systemName = if (a.orientationMode == mode) "checkmark" else "circle",
                            onClick = { close(); a.applyOrientationMode(mode) })
                    }
                }
            }
        }
    }

    @JvmStatic fun link(a: BrowserActivity, url: String, paste: Boolean) {
        PocketGlasmioDialogs.sheet(a, if (paste) "地址栏快捷操作" else "链接", fitContent = true) { close ->
            NetworkSheetBody {
                NetworkNote(url, mono = true)
                GlasmioGroupedList {
                    GlasmioListRow(if (paste) "粘贴并前往" else "在当前标签页打开", onClick = { close(); a.go(url) })
                    GlasmioListRow("在新标签页打开", onClick = { close(); a.newTab(url) })
                    GlasmioListRow(if (paste) "复制当前网址" else "复制链接", onClick = {
                        copyBrowserText(a, "网址", if (paste) a.selected?.url.orEmpty() else url)
                        close()
                    })
                    if (paste) GlasmioListRow("打开网页窗口", onClick = { close(); a.showTabs() })
                }
            }
        }
    }

    @JvmStatic fun qr(a: BrowserActivity, result: QrScanPolicy.Result) {
        val totp = result.kind == QrScanPolicy.Kind.TOTP
        PocketGlasmioDialogs.sheet(a, if (totp) "识别到 2FA 密钥" else "扫码结果") { close ->
            SecureSheet(a)
            NetworkSheetBody {
                if (totp) {
                    Text(result.totpIssuer)
                    NetworkNote(result.totpAccount)
                    VaultComposeSheet.Code(a, result.rawText)
                    NetworkSubmit("存入当前环境密码本") { close(); EnvironmentVaultUi.showScannedTotpModal(a, result.rawText) }
                } else {
                    NetworkNote(result.safetyHint)
                    androidx.compose.foundation.text.selection.SelectionContainer { Text(result.rawText) }
                    GlasmioGroupedList {
                        GlasmioListRow("继续扫一扫", onClick = { close(); a.openQrScanner() })
                        GlasmioListRow("复制文本", onClick = { copyBrowserText(a, "扫码文本", result.rawText); close() })
                        GlasmioListRow("搜索此内容", onClick = { close(); a.go(QrScanPolicy.searchUrl(result.rawText)) })
                    }
                }
            }
        }
    }
}
