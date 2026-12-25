package local.pocketchat

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.glass.*
import io.github.neoruaa.glasmio.ui.*

import android.content.Intent
import local.pocketchat.BrowserCookieCodec.Entry

internal object BrowserCookieComposeSheet {
    @JvmStatic fun show(a: BrowserActivity, env: String, url: String?, host: String) {
        val web = a.web() ?: return
        var loaded by mutableStateOf<List<Entry>?>(null)
        var live = true
        PocketGlasmioDialogs.sheet(a, "Cookie 管理", Runnable { live = false }) { close ->
            SecureSheet(a)
            var query by remember { mutableStateOf("") }
            var raw by remember { mutableStateOf("") }
            val parsed = remember(raw) { BrowserCookieCodec.parseImport(raw) }
            val all = loaded.orEmpty()
            val groups = remember(all) { all.groupBy { it.domain.trimStart('.') }.toSortedMap() }
            val site = remember(all) { if (host.isBlank()) emptyList() else BrowserCookieCodec.filterBySite(all, url) }
            fun copy(value: String) {
                BrowserCookieUi.copyText(a, "Cookie", value)
                a.message("已复制 Cookie，请勿公开分享")
            }
            NetworkSheetBody {
                NetworkNote("$env · " + if (loaded == null) "读取中…" else "${all.size} 条 Cookie · ${groups.size} 个域名")
                NetworkNote("导出内容含登录态和 HttpOnly 凭据，仅在可信设备间传输。")
                if (all.isNotEmpty()) PocketSheetGroupedList {
                    GlasmioListRow("复制全部 JSON", showTopSeparator = false, onClick = { copy(BrowserCookieCodec.toJson(all)) })
                    if (site.isNotEmpty()) GlasmioListRow("复制当前站点 · $host", onClick = { copy(BrowserCookieCodec.toJson(site)) })
                    GlasmioListRow("复制 Netscape 格式", onClick = { copy(BrowserCookieCodec.toNetscape(all)) })
                    GlasmioListRow("分享 JSON", onClick = {
                        val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, "$env-cookies.json")
                            .putExtra(Intent.EXTRA_TEXT, BrowserCookieCodec.toJson(all))
                        try { a.startActivity(Intent.createChooser(intent, "导出 Cookie")) }
                        catch (_: RuntimeException) { a.message("无法分享，请尝试复制") }
                    })
                }
                PocketSheetGroupedList {
                    SecretField("导入 JSON / Netscape", raw, multiline = true, placeholder = "粘贴 JSON 数组或 Netscape Cookie 文本") { raw = it }
                    GlasmioListRow("从剪贴板粘贴", onClick = { raw = BrowserCookieUi.readClipboard(a) })
                }
                NetworkNote(when {
                    raw.isBlank() -> a.getString(R.string.cookie_import_waiting)
                    parsed.isEmpty() -> a.getString(R.string.cookie_import_invalid)
                    else -> a.getString(R.string.cookie_import_summary, parsed.size, BrowserCookieCodec.distinctDomains(parsed).size)
                }, raw.isNotBlank() && parsed.isEmpty())
                NetworkSubmit("导入并刷新网页", enabled = parsed.isNotEmpty()) { BrowserCookieUi.applyImport(a, parsed, close) }
                BrowserSearch(query, "筛选域名") { query = it }
                val filteredGroups = remember(groups, query) {
                    val needle = query.trim()
                    if (needle.isEmpty()) groups.entries.toList()
                    else groups.entries.filter { it.key.contains(needle, true) }
                }
                if (filteredGroups.isNotEmpty()) PocketSheetGroupedList {
                    val colors = LocalGlassColors.current
                    filteredGroups.forEachIndexed { index, (domain, entries) ->
                        if (index > 0) Spacer(Modifier.fillMaxWidth().padding(start = 14.dp).height(0.5.dp).background(colors.separator))
                        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(domain, Modifier.weight(1f), style = IosTypography.body)
                            SemanticStatusPill("${entries.size} 条", StatusTone.NEUTRAL, onClick = { copy(BrowserCookieCodec.toJson(entries)) })
                        }
                    }
                }
                val canClear = all.isNotEmpty()
                val disabledColor = disabledActionTextColor(LocalGlassColors.current)
                GlasmioButton({
                    PocketGlasmioDialogs.alert(a, "清空此环境全部 Cookie？", "将退出「$env」内全部网站，其他环境不受影响。", "清空", true) {
                        close()
                        BrowserCookieUi.clearAll(a)
                    }
                }, enabled = canClear, destructive = true, modifier = Modifier.fillMaxWidth()) {
                    if (canClear) Text("清空 Cookie") else Text("清空 Cookie", color = disabledColor)
                }
            }
        }
        BrowserCookieUi.fetchAllCookies(a, web) { if (live && !a.destroyed) loaded = it }
    }
}
