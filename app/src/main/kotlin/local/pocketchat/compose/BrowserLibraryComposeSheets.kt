package local.pocketchat

import android.app.Activity
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.glass.*
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.*

import io.github.neoruaa.glasmio.scaffold.*
import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.util.function.Consumer
import org.json.JSONArray
import org.json.JSONObject

internal fun copyBrowserText(a: Activity, label: String, value: String) {
    if (value.isBlank()) return
    try {
        a.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(label, value))
        android.widget.Toast.makeText(a, "已复制$label", android.widget.Toast.LENGTH_SHORT).show()
    } catch (_: RuntimeException) { PocketGlasmioDialogs.info(a, label, "系统剪贴板暂不可用") }
}

@Composable internal fun BrowserSearch(query: String, hint: String, change: (String) -> Unit) {
    var active by remember { mutableStateOf(false) }
    var field by remember { mutableStateOf(TextFieldValue(query)) }
    GlasmioSearchBar(query = field, onQueryChange = { field = it; change(it.text) }, active = active,
        onActiveChange = { active = it }, onClose = { active = false; field = TextFieldValue(""); change("") },
        onSearch = { active = false }, placeholder = hint, closeContentDescription = "关闭搜索",
        modifier = Modifier.fillMaxWidth())
}

internal fun JSONArray.objects() = (0 until length()).mapNotNull { optJSONObject(it) }

internal object BrowserLibraryComposeSheets {
    @JvmStatic fun address(a: BrowserActivity, actions: BrowserActionsUi, dismissed: Runnable): Runnable {
        val current = a.selected?.url ?: BrowserPreferences.home(a)
        val rows = listOf("bookmarks", "history").flatMap { a.library.list(it).objects() }.distinctBy { it.optString("url") }
        return PocketGlasmioDialogs.present(a, dismissed) { shown, close ->
            if (shown) Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
                var input by remember { mutableStateOf(TextFieldValue(current, TextRange(0, current.length))) }
                var error by remember { mutableStateOf("") }
                val focus = remember { FocusRequester() }
                val colors = LocalGlassColors.current
                fun submit(value: String) {
                    try {
                        val target = BrowserAddressPolicy.normalizeInput(value.ifBlank { BrowserPreferences.home(a) })
                        if (!a.destroyed && !a.isFinishing) { close(); a.go(target) }
                    } catch (e: IllegalArgumentException) { error = e.message ?: "网址无效" }
                }
                LaunchedEffect(Unit) { focus.requestFocus() }
                Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(12.dp), contentAlignment = Alignment.TopCenter) {
                    GlasmioCard(Modifier.widthIn(max = 620.dp).fillMaxWidth()) {
                        NetworkSheetBody {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                BasicTextField(input, { input = it; error = "" },
                                    Modifier.weight(1f).focusRequester(focus).background(colors.groupedBackground, CircleShape).padding(14.dp),
                                    singleLine = true, textStyle = IosTypography.body.copy(color = colors.content),
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                                    keyboardActions = KeyboardActions(onGo = { submit(input.text) }),
                                    decorationBox = { field -> if (input.text.isEmpty()) NetworkNote("网址或搜索"); field() })
                                GlasmioIconButton({ input = TextFieldValue("") }) { SfIcon("xmark", "清空") }
                                GlasmioIconButton({ close(); actions.openQrScanner() }) { SfIcon("qrcode", "扫一扫") }
                                GlasmioIconButton(close) { SfIcon("chevron.down", "收起") }
                            }
                            NetworkNote(error, problem = true)
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                GlasmioButton({ submit(input.text) }) { Text("前往") }
                                GlasmioButton({ copyBrowserText(a, "网址", current) }) { Text("复制当前网址") }
                                GlasmioButton({
                                    val pasted = BrowserSheetsUi.clipboardText(a)
                                    if (pasted.isBlank()) error = "剪贴板为空" else submit(pasted)
                                }) { Text("粘贴并前往") }
                            }
                            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                GlasmioButton({ submit("") }) { Text("主页") }
                                if (BrowserAddressPolicy.allowed(current)) GlasmioButton({
                                    if (BrowserPreferences.saveHome(a, current)) {
                                        close()
                                        a.onHomePreferenceChanged()
                                    } else error = "无法保存主页"
                                }) { Text("将当前页设为主页") }
                                BrowserHomePresets.BUILT_IN.forEach { GlasmioButton({ submit(it.url) }) { Text(it.label) } }
                                BrowserPreferences.customHomeSites(a).forEach { GlasmioButton({ submit(it.url) }) { Text(it.name) } }
                            }
                            val query = input.text.takeUnless { it == current }.orEmpty()
                            GlasmioGroupedList {
                                rows.filter { matches(it, query) }.take(8).forEach { row ->
                                    GlasmioListRow(row.optString("title"), subtitle = row.optString("url"),
                                        onClick = { submit(row.optString("url")) })
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun matches(row: JSONObject, query: String) =
        listOf("title", "url").any { row.optString(it).contains(query.trim(), true) }

    @JvmStatic fun library(a: BrowserActivity, key: String, title: String) {
        PocketGlasmioDialogs.sheet(a, title) { close ->
            var query by remember { mutableStateOf("") }
            var rows by remember { mutableStateOf(a.library.list(key).objects()) }
            val swipes = rememberGlasmioSwipeActionsState()
            NetworkSheetBody {
                BrowserSearch(query, "搜索标题或网址") { query = it }
                val results = rows.filter { matches(it, query) }
                if (results.isEmpty()) GlasmioContentUnavailableView(GlasmioContentUnavailableConfiguration.search("暂无记录", "没有匹配的网页"))
                else GlasmioGroupedList {
                    results.forEach { row ->
                        val url = row.optString("url")
                        key(url) {
                            GlasmioListSwipeActions(state = swipes, trailingSwipeActions = GlasmioSwipeActionsConfiguration(listOf(
                                GlasmioContextualAction(title = "删除", systemName = "trash", backgroundColor = LocalGlassColors.current.destructive) {
                                    PocketGlasmioDialogs.alert(a, "删除记录？", url, "删除", true) {
                                        a.library.remove(key, url)
                                        rows = a.library.list(key).objects()
                                    }
                                }))) { GlasmioListRow(row.optString("title"), subtitle = url, onClick = { close(); a.go(url) }) }
                        }
                    }
                }
                if (key == "history" && rows.isNotEmpty()) GlasmioButton({
                    PocketGlasmioDialogs.alert(a, "清空浏览历史？", "保留登录状态和书签。", "清空", true) {
                        a.library.clearHistory()
                        rows = emptyList()
                    }
                }) { Text("清空浏览历史", color = LocalGlassColors.current.destructive) }
            }
        }
    }

    @JvmStatic fun switcher(a: Activity) {
        val rows = ProfileCatalog.get(a).list().objects().filter(EnvironmentWorkspacePolicy::eligible)
            .sortedByDescending { it.optLong("opened") }
        val live = EnvironmentSwitcherUi.live(a)
        PocketGlasmioDialogs.sheet(a, "切换环境") { close ->
            var query by remember { mutableStateOf("") }
            NetworkSheetBody {
                BrowserSearch(query, "搜索名称、分组、备注或编号") { query = it }
                val filtered = rows.filter { EnvironmentWorkspacePolicy.matches(it, query) }
                NetworkNote(a.getString(if (query.isBlank()) R.string.environments_recent else R.string.environments_found, filtered.size))
                GlasmioGroupedList {
                    filtered.forEach { row ->
                        val slot = row.optInt("slot")
                        val current = slot == Profiles.slot(a)
                        GlasmioListRow(row.optString("name"), subtitle = listOf(row.optString("group"),
                            EnvironmentWorkspacePolicy.task(row, live, System.currentTimeMillis())).filter { it.isNotBlank() }.joinToString(" · "),
                            systemName = if (current) "checkmark" else "square.stack", onClick = {
                                if (current || EnvironmentSwitcherUi.open(a, row, "chat", true)) close()
                                else PocketGlasmioDialogs.info(a, "环境已变化", "请重新选择。")
                            })
                    }
                }
            }
        }
    }

    @JvmStatic fun language(a: Activity, summary: String, initial: String, country: String?, app: String?,
        modes: Array<Array<String>>, chips: Array<Array<String>>, apply: Consumer<String>?) {
        PocketGlasmioDialogs.sheet(a, "网页语言") { close ->
            var mode by remember { mutableStateOf(initial) }
            var all by remember { mutableStateOf(false) }
            val custom = FingerprintEnvironmentPolicy.isCustomLocaleMode(mode)
            val candidate = if (custom) FingerprintEnvironmentPolicy.normalizeLocaleList(mode.trim()) else mode
            val ok = candidate.isNotEmpty() && FingerprintEnvironmentPolicy.isValidLocaleMode(candidate)
            NetworkSheetBody {
                NetworkNote(summary)
                GlasmioSegmentedControl(listOf(false to "常用", true to "全部语言"), all, { all = it }, Modifier.fillMaxWidth())
                GlasmioGroupedList {
                    val options = if (all) FingerprintEnvironmentPolicy.LANGUAGE_PRESETS.map { it.code to it.label }
                        else modes.map { it[0] to it[1] }
                    options.forEach { (id, label) ->
                        GlasmioListRow(label, systemName = if (id == mode) "checkmark" else "circle", onClick = { mode = id })
                    }
                }
                GlasmioTextField(if (custom) mode else "", { mode = it }, placeholder = "zh-CN,en-US,ja-JP", modifier = Modifier.fillMaxWidth())
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    chips.forEach { chip -> GlasmioButton({
                        mode = ((if (custom) mode.split(",") else emptyList()) + chip[0]).distinct().take(6).joinToString(",")
                    }) { Text(chip[1]) } }
                }
                if (!ok) NetworkNote(a.getString(R.string.language_invalid_tag), true)
                else {
                    val effective = FingerprintEnvironmentPolicy.resolveEffectiveLocale(candidate, country, app)
                    NetworkNote("Accept-Language · " + FingerprintEnvironmentPolicy.acceptLanguagesForLocale(effective), mono = true)
                }
                NetworkSubmit("应用并重新加载", enabled = ok) { close(); apply?.accept(candidate) }
            }
        }
    }
}
