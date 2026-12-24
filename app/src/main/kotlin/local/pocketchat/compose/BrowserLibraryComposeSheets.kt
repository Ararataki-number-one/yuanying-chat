package local.pocketchat

import android.app.Activity
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.capsule.ContinuousRoundedRectangle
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
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import java.util.function.Consumer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

@Immutable
private data class AddressRowUi(
    val title: String,
    val subtitle: String?,
    val url: String,
    val searchBlob: String,
)

@Immutable
private data class QuickSiteUi(
    val name: String,
    val url: String,
)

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
    @OptIn(ExperimentalLayoutApi::class)
    @JvmStatic fun address(a: BrowserActivity, actions: BrowserActionsUi, dismissed: Runnable): Runnable {
        val current = a.selected?.url ?: BrowserPreferences.home(a)
        return PocketGlasmioDialogs.present(a, dismissed) { shown, close ->
            if (shown) Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
                var input by remember { mutableStateOf(TextFieldValue(current, TextRange(0, current.length))) }
                var error by remember { mutableStateOf("") }
                var rows by remember { mutableStateOf<List<AddressRowUi>>(emptyList()) }
                var customSites by remember { mutableStateOf<List<QuickSiteUi>>(emptyList()) }
                val builtInPresets = remember { BrowserHomePresets.BUILT_IN.toList() }
                val focus = remember { FocusRequester() }
                val colors = LocalGlassColors.current
                val warm = AppAppearance.warm()
                val dialogView = LocalView.current
                DisposableEffect(dialogView) {
                    val dialogWindow = (dialogView.parent as? DialogWindowProvider)?.window
                    val activityWindow = a.window
                    if (dialogWindow != null) {
                        WindowCompat.getInsetsController(dialogWindow, dialogView).isAppearanceLightStatusBars = false
                    }
                    if (activityWindow != null) {
                        WindowCompat.getInsetsController(activityWindow, activityWindow.decorView).isAppearanceLightStatusBars = false
                    }
                    onDispose {
                        if (activityWindow != null && !a.isDestroyed) {
                            WindowCompat.getInsetsController(activityWindow, activityWindow.decorView).isAppearanceLightStatusBars = !AppAppearance.dark()
                        }
                    }
                }
                val backdropScrim = when {
                    colors.isDark -> Color.Black.copy(alpha = 0.64f)
                    warm -> Color(0xFF1F1A15).copy(alpha = 0.58f)
                    else -> Color.Black.copy(alpha = 0.54f)
                }
                val suggestionShape = remember { ContinuousRoundedRectangle(14.dp) }
                val suggestionBg = if (colors.isDark) Color(0xFF2C2C2E) else colors.groupedBackground
                fun submit(value: String) {
                    try {
                        val target = BrowserAddressPolicy.normalizeInput(value.ifBlank { BrowserPreferences.home(a) })
                        if (!a.destroyed && !a.isFinishing) { close(); a.go(target) }
                    } catch (e: IllegalArgumentException) { error = e.message ?: "网址无效" }
                }
                LaunchedEffect(Unit) { focus.requestFocus() }
                LaunchedEffect(Unit) {
                    val (loadedRows, loadedSites) = withContext(Dispatchers.IO) {
                        val combined = listOf("bookmarks", "history")
                            .flatMap { a.library.list(it).objects() }
                            .distinctBy { it.optString("url") }
                            .map { row ->
                                val url = row.optString("url")
                                val rawTitle = row.optString("title").trim()
                                val host = BrowserHomePresets.hostLabel(url)
                                val sameAsUrl = rawTitle.isEmpty() ||
                                    rawTitle.equals(url, ignoreCase = true) ||
                                    rawTitle.removeSuffix("/").equals(url.removeSuffix("/"), ignoreCase = true)
                                val displayTitle = if (sameAsUrl) host.ifBlank { url } else rawTitle
                                val displaySub = if (displayTitle.equals(url, ignoreCase = true)) null else url
                                AddressRowUi(
                                    title = displayTitle,
                                    subtitle = displaySub,
                                    url = url,
                                    searchBlob = (rawTitle + "\n" + url).lowercase(),
                                )
                            }
                        val sites = BrowserPreferences.customHomeSites(a)
                            .map { QuickSiteUi(it.name, it.url) }
                        combined to sites
                    }
                    rows = loadedRows
                    customSites = loadedSites
                }
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(backdropScrim)
                        .clickable(interactionSource = null, indication = null, onClick = close),
                ) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .safeDrawingPadding()
                            .imePadding()
                            .padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 12.dp),
                        contentAlignment = Alignment.TopCenter,
                    ) {
                        PocketSheetCard(
                            Modifier
                                .widthIn(max = 620.dp)
                                .fillMaxWidth()
                                .clickable(interactionSource = null, indication = null, onClick = {}),
                        ) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .verticalScroll(rememberScrollState())
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Row(
                                    Modifier
                                        .weight(1f)
                                        .height(44.dp)
                                        .clip(CircleShape)
                                        .background(colors.groupedBackground)
                                        .border(1.dp, colors.accent.copy(alpha = 0.45f), CircleShape)
                                        .padding(start = 14.dp, end = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    BasicTextField(
                                        value = input,
                                        onValueChange = { input = it; error = "" },
                                        modifier = Modifier.weight(1f).focusRequester(focus),
                                        singleLine = true,
                                        textStyle = IosTypography.body.copy(color = colors.content),
                                        cursorBrush = SolidColor(colors.accent),
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                                        keyboardActions = KeyboardActions(onGo = { submit(input.text) }),
                                        decorationBox = { field ->
                                            Box(contentAlignment = Alignment.CenterStart) {
                                                if (input.text.isEmpty()) Text("网址或搜索", style = IosTypography.body, color = colors.secondaryContent)
                                                field()
                                            }
                                        },
                                    )
                                    if (input.text.isNotEmpty()) {
                                        Box(
                                            Modifier.size(28.dp).clip(CircleShape).clickable { input = TextFieldValue("") },
                                            contentAlignment = Alignment.Center,
                                        ) { SfIcon("xmark.circle.fill", "清空", size = 16.dp, tint = colors.tertiaryContent) }
                                    }
                                }
                                GlasmioIconButton({ close(); actions.openQrScanner() }, Modifier.size(40.dp)) {
                                    SfIcon("qrcode", "扫一扫", size = 18.dp)
                                }
                                GlasmioIconButton(close, Modifier.size(40.dp)) {
                                    SfIcon("chevron.down", "收起", size = 17.dp)
                                }
                            }
                            if (error.isNotBlank()) NetworkNote(error, problem = true)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                GlasmioButton(
                                    onClick = { submit(input.text) },
                                    size = GlasmioButtonSize.Medium,
                                    emphasis = if (input.text.isNotBlank()) GlassEmphasis.Prominent else GlassEmphasis.Regular,
                                ) { Text("前往") }
                                GlasmioButton({ copyBrowserText(a, "网址", current) }, size = GlasmioButtonSize.Medium) {
                                    Text("复制当前网址")
                                }
                                GlasmioButton({
                                    val pasted = BrowserSheetsUi.clipboardText(a)
                                    if (pasted.isBlank()) error = "剪贴板为空" else submit(pasted)
                                }, size = GlasmioButtonSize.Medium) { Text("粘贴并前往") }
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("快捷站点", style = IosTypography.footnote, color = colors.secondaryContent,
                                    modifier = Modifier.padding(horizontal = 4.dp))
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    GlasmioButton({ submit("") }, size = GlasmioButtonSize.Small) { Text("主页") }
                                    if (BrowserAddressPolicy.allowed(current)) GlasmioButton({
                                        if (BrowserPreferences.saveHome(a, current)) {
                                            close()
                                            a.onHomePreferenceChanged()
                                        } else error = "无法保存主页"
                                    }, size = GlasmioButtonSize.Small) { Text("设为默认主页") }
                                    builtInPresets.forEach {
                                        GlasmioButton({ submit(it.url) }, size = GlasmioButtonSize.Small) { Text(it.label) }
                                    }
                                    customSites.forEach {
                                        GlasmioButton({ submit(it.url) }, size = GlasmioButtonSize.Small) { Text(it.name) }
                                    }
                                }
                            }
                            val query = input.text.takeUnless { it == current }.orEmpty().trim()
                            val matched = remember(rows, query) {
                                if (query.isEmpty()) rows.take(8)
                                else {
                                    val needle = query.lowercase()
                                    rows.filter { it.searchBlob.contains(needle) }.take(8)
                                }
                            }
                            if (matched.isNotEmpty()) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        "最近与书签",
                                        style = IosTypography.footnote,
                                        color = colors.secondaryContent,
                                        modifier = Modifier.padding(horizontal = 4.dp),
                                    )
                                    Column(
                                        Modifier
                                            .fillMaxWidth()
                                            .clip(suggestionShape)
                                            .background(suggestionBg),
                                    ) {
                                        matched.forEachIndexed { idx, row ->
                                            GlasmioListRow(row.title, subtitle = row.subtitle,
                                                showTopSeparator = idx > 0, onClick = { submit(row.url) })
                                        }
                                    }
                                }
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
                else PocketSheetGroupedList {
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
                PocketSheetGroupedList {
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
                PocketSegmentedControl(listOf(false to "常用", true to "全部语言"), all, { all = it }, Modifier.fillMaxWidth())
                PocketSheetGroupedList {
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
