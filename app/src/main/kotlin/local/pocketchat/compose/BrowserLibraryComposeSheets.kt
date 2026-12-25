package local.pocketchat

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.kyant.capsule.ContinuousRoundedRectangle
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.glass.*
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.scaffold.*
import io.github.neoruaa.glasmio.ui.*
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
    val isBookmark: Boolean,
    val searchBlob: String,
)

@Immutable
private data class QuickSiteUi(
    val name: String,
    val url: String,
)

private fun looksLikeWebAddress(raw: String): Boolean {
    val s = raw.trim()
    if (s.isEmpty() || s.any { it.isWhitespace() }) return false
    if (s.startsWith("http://", true) || s.startsWith("https://", true)) return true
    return s.contains('.') && !s.startsWith('.') && !s.endsWith('.')
}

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
        val currentTitle = a.selected?.title.orEmpty().trim()
        return PocketGlasmioDialogs.present(a, dismissed) { shown, close ->
            if (shown) Dialog(
                onDismissRequest = close,
                properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
            ) {
                var input by remember { mutableStateOf(TextFieldValue("")) }
                var error by remember { mutableStateOf("") }
                var rows by remember { mutableStateOf<List<AddressRowUi>>(emptyList()) }
                var customSites by remember { mutableStateOf<List<QuickSiteUi>>(emptyList()) }
                val builtInPresets = remember { BrowserHomePresets.BUILT_IN.toList() }
                val clipboardText = remember {
                    val clip = BrowserSheetsUi.clipboardText(a).trim()
                    if (clip.isBlank() ||
                        clip.equals(current, ignoreCase = true) ||
                        clip.removeSuffix("/").equals(current.removeSuffix("/"), ignoreCase = true)
                    ) "" else clip
                }
                val focus = remember { FocusRequester() }
                val colors = LocalGlassColors.current
                val haptics = LocalHapticFeedback.current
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
                    colors.isDark -> Color.Black.copy(alpha = 0.66f)
                    warm -> Color(0xFF1F1A15).copy(alpha = 0.56f)
                    else -> Color.Black.copy(alpha = 0.52f)
                }
                val ctaBg = when {
                    warm -> Color(0xFF8C4918)
                    colors.isDark -> Color(0xFF0068D9)
                    else -> colors.accent
                }
                val ctaInk = if (warm) Color(0xFFFFFDF9) else Color.White
                val cardSurfaceBg = if (colors.isDark) Color(0xFF252529) else colors.groupedBackground
                val subtleBorder = if (colors.isDark) Color.White.copy(alpha = 0.08f) else colors.subtleStroke.copy(alpha = 0.6f)
                val blockShape = remember { ContinuousRoundedRectangle(14.dp) }
                val starGold = if (warm) Color(0xFFB86B14) else Color(0xFFFF9F0A)

                fun submit(value: String) {
                    try {
                        val target = BrowserAddressPolicy.normalizeInput(value.ifBlank { BrowserPreferences.home(a) })
                        if (!a.destroyed && !a.isFinishing) { close(); a.go(target) }
                    } catch (e: IllegalArgumentException) { error = e.message ?: "网址无效" }
                }

                LaunchedEffect(Unit) { focus.requestFocus() }
                LaunchedEffect(Unit) {
                    val (loadedRows, loadedSites) = withContext(Dispatchers.IO) {
                        val seen = LinkedHashSet<String>()
                        val combined = ArrayList<AddressRowUi>()
                        fun appendFrom(key: String, bookmark: Boolean) {
                            for (row in a.library.list(key).objects()) {
                                val url = row.optString("url")
                                if (url.isBlank() || !seen.add(url)) continue
                                val rawTitle = row.optString("title").trim()
                                val host = BrowserHomePresets.hostLabel(url)
                                val sameAsUrl = rawTitle.isEmpty() ||
                                    rawTitle.equals(url, ignoreCase = true) ||
                                    rawTitle.removeSuffix("/").equals(url.removeSuffix("/"), ignoreCase = true)
                                val hostLabel = host.ifBlank { url }
                                val displayTitle = if (sameAsUrl) hostLabel else rawTitle
                                val displaySub = if (displayTitle.equals(hostLabel, ignoreCase = true) ||
                                    displayTitle.equals(url, ignoreCase = true)) null else hostLabel
                                combined.add(
                                    AddressRowUi(
                                        title = displayTitle,
                                        subtitle = displaySub,
                                        url = url,
                                        isBookmark = bookmark,
                                        searchBlob = (rawTitle + "\n" + url).lowercase(),
                                    )
                                )
                            }
                        }
                        appendFrom("bookmarks", true)
                        appendFrom("history", false)
                        val sites = BrowserPreferences.customHomeSites(a)
                            .map { QuickSiteUi(it.name, it.url) }
                        combined to sites
                    }
                    rows = loadedRows
                    customSites = loadedSites
                }

                val trimmedInput = input.text.trim()
                val actionLabel = if (trimmedInput.isEmpty() || looksLikeWebAddress(trimmedInput)) "前往" else "搜索"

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
                            .padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 12.dp),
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
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(11.dp),
                            ) {
                                // 1. Sleek Quark-style top input capsule + QR + 取消
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Row(
                                        Modifier
                                            .weight(1f)
                                            .height(42.dp)
                                            .clip(CircleShape)
                                            .background(cardSurfaceBg)
                                            .border(1.dp, colors.accent.copy(alpha = 0.45f), CircleShape)
                                            .padding(start = 12.dp, end = 5.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        SfIcon(
                                            if (looksLikeWebAddress(trimmedInput)) "globe" else "magnifyingglass",
                                            null,
                                            size = 14.dp,
                                            tint = colors.tertiaryContent,
                                        )
                                        BasicTextField(
                                            value = input,
                                            onValueChange = { input = it; error = "" },
                                            modifier = Modifier
                                                .weight(1f)
                                                .padding(horizontal = 8.dp)
                                                .focusRequester(focus),
                                            singleLine = true,
                                            textStyle = IosTypography.body.copy(fontSize = 14.5.sp, color = colors.content),
                                            cursorBrush = SolidColor(colors.accent),
                                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                                            keyboardActions = KeyboardActions(onGo = { submit(input.text) }),
                                            decorationBox = { field ->
                                                Box(contentAlignment = Alignment.CenterStart) {
                                                    if (input.text.isEmpty()) {
                                                        Text(
                                                            "输入网址或搜索内容",
                                                            style = IosTypography.body.copy(fontSize = 14.sp),
                                                            color = colors.secondaryContent,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                    }
                                                    field()
                                                }
                                            },
                                        )
                                        if (input.text.isNotEmpty()) {
                                            Box(
                                                Modifier
                                                    .size(26.dp)
                                                    .clip(CircleShape)
                                                    .clickable { input = TextFieldValue("") },
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                SfIcon("xmark.circle.fill", "清空", size = 15.dp, tint = colors.tertiaryContent)
                                            }
                                            Spacer(Modifier.width(4.dp))
                                        }
                                        Box(
                                            Modifier
                                                .height(30.dp)
                                                .clip(CircleShape)
                                                .background(ctaBg)
                                                .clickable {
                                                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                                    submit(input.text)
                                                }
                                                .padding(horizontal = 12.dp),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text(
                                                actionLabel,
                                                color = ctaInk,
                                                fontSize = 12.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                            )
                                        }
                                    }
                                    Box(
                                        Modifier
                                            .size(36.dp)
                                            .clip(CircleShape)
                                            .background(cardSurfaceBg)
                                            .border(0.5.dp, subtleBorder, CircleShape)
                                            .clickable { close(); actions.openQrScanner() },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        SfIcon("qrcode", "扫一扫", size = 16.dp, tint = colors.content)
                                    }
                                    Text(
                                        "取消",
                                        color = colors.secondaryContent,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .clickable(onClick = close)
                                            .padding(horizontal = 6.dp, vertical = 8.dp),
                                    )
                                }

                                if (error.isNotBlank()) NetworkNote(error, problem = true)

                                // 2. Conditional 1-tap smart clipboard banner (ONLY when clipboard != current & non-empty)
                                if (clipboardText.isNotEmpty()) {
                                    val clipIsUrl = looksLikeWebAddress(clipboardText)
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .clip(blockShape)
                                            .background(colors.accent.copy(alpha = if (colors.isDark) 0.16f else 0.08f))
                                            .border(0.75.dp, colors.accent.copy(alpha = 0.28f), blockShape)
                                            .clickable {
                                                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                                submit(clipboardText)
                                            }
                                            .padding(horizontal = 11.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Box(
                                            Modifier
                                                .size(28.dp)
                                                .background(colors.accent.copy(alpha = 0.16f), CircleShape),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            SfIcon("doc.on.clipboard", null, size = 14.dp, tint = colors.accent)
                                        }
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                            Text(
                                                if (clipIsUrl) "前往剪贴板中的网址" else "搜索剪贴板中的内容",
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = colors.accent,
                                                maxLines = 1,
                                            )
                                            Text(
                                                clipboardText,
                                                fontSize = 12.5.sp,
                                                color = colors.content,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        SfIcon("arrow.up.right", "前往", size = 13.dp, tint = colors.accent)
                                    }
                                }

                                // 3. Compact current-page strip with 4 crisp actions
                                if (BrowserAddressPolicy.allowed(current)) {
                                    val host = remember(current) { BrowserHomePresets.hostLabel(current) }
                                    val pageTitle = currentTitle.ifBlank { host.ifBlank { current } }
                                    Column(
                                        Modifier
                                            .fillMaxWidth()
                                            .clip(blockShape)
                                            .background(cardSurfaceBg)
                                            .border(0.5.dp, subtleBorder, blockShape)
                                            .padding(horizontal = 11.dp, vertical = 9.dp),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            SfIcon("globe", null, size = 14.dp, tint = colors.secondaryContent)
                                            Column(Modifier.weight(1f)) {
                                                Text(
                                                    pageTitle,
                                                    fontSize = 13.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = colors.content,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                Text(
                                                    current,
                                                    fontSize = 11.sp,
                                                    color = colors.secondaryContent,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            @Composable
                                            fun CurrentPageAction(icon: String, label: String, onClick: () -> Unit) {
                                                Row(
                                                    Modifier
                                                        .weight(1f)
                                                        .height(32.dp)
                                                        .clip(CircleShape)
                                                        .background(colors.elevatedBackground)
                                                        .border(0.5.dp, subtleBorder, CircleShape)
                                                        .clickable {
                                                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                                            onClick()
                                                        }
                                                        .padding(horizontal = 4.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                                                ) {
                                                    SfIcon(icon, null, size = 12.dp, tint = colors.content)
                                                    Text(
                                                        label,
                                                        fontSize = 11.sp,
                                                        fontWeight = FontWeight.Medium,
                                                        color = colors.content,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                            }
                                            CurrentPageAction("doc.on.doc", "复制网址") {
                                                copyBrowserText(a, "网址", current)
                                            }
                                            CurrentPageAction("pencil", "填入编辑") {
                                                input = TextFieldValue(current, TextRange(current.length))
                                                error = ""
                                                focus.requestFocus()
                                            }
                                            CurrentPageAction("square.and.arrow.up", "分享") {
                                                close()
                                                actions.share()
                                            }
                                            CurrentPageAction("house", "设为首页") {
                                                if (BrowserPreferences.saveHome(a, current)) {
                                                    a.message("已设为当前环境主页")
                                                    close()
                                                    a.onHomePreferenceChanged()
                                                } else {
                                                    error = "无法保存主页"
                                                }
                                            }
                                        }
                                    }
                                }

                                // 4. Compact single-row horizontal scrollable quick sites strip
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    @Composable
                                    fun QuickChip(label: String, icon: String? = null, onClick: () -> Unit) {
                                        Row(
                                            Modifier
                                                .height(32.dp)
                                                .clip(CircleShape)
                                                .background(cardSurfaceBg)
                                                .border(0.5.dp, subtleBorder, CircleShape)
                                                .clickable {
                                                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                                    onClick()
                                                }
                                                .padding(horizontal = 11.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        ) {
                                            if (icon != null) {
                                                SfIcon(icon, null, size = 12.dp, tint = colors.secondaryContent)
                                            }
                                            Text(
                                                label,
                                                fontSize = 12.5.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = colors.content,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                    QuickChip("主页", "house") { submit("") }
                                    builtInPresets.forEach { preset ->
                                        QuickChip(preset.label) { submit(preset.url) }
                                    }
                                    customSites.forEach { site ->
                                        QuickChip(site.name) { submit(site.url) }
                                    }
                                }

                                // 5. Live-filtered bookmarks & history suggestions
                                val query = trimmedInput.takeUnless { it.equals(current, ignoreCase = true) }.orEmpty()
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
                                            if (query.isEmpty()) "书签与最近访问" else "匹配结果 (${matched.size})",
                                            style = PocketType.sectionTitle,
                                            color = colors.secondaryContent,
                                            modifier = Modifier.padding(horizontal = 4.dp),
                                        )
                                        Column(
                                            Modifier
                                                .fillMaxWidth()
                                                .clip(blockShape)
                                                .background(cardSurfaceBg)
                                                .border(0.5.dp, subtleBorder, blockShape),
                                        ) {
                                            matched.forEachIndexed { idx, row ->
                                                if (idx > 0) {
                                                    Box(
                                                        Modifier
                                                            .fillMaxWidth()
                                                            .padding(start = 40.dp)
                                                            .height(0.5.dp)
                                                            .background(colors.separator.copy(alpha = 0.55f))
                                                    )
                                                }
                                                Row(
                                                    Modifier
                                                        .fillMaxWidth()
                                                        .clickable {
                                                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                                            submit(row.url)
                                                        }
                                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                                ) {
                                                    SfIcon(
                                                        if (row.isBookmark) "star.fill" else "clock",
                                                        if (row.isBookmark) "书签" else "历史",
                                                        size = 14.dp,
                                                        tint = if (row.isBookmark) starGold else colors.secondaryContent,
                                                    )
                                                    Column(Modifier.weight(1f)) {
                                                        Text(
                                                            row.title,
                                                            fontSize = 13.5.sp,
                                                            fontWeight = FontWeight.Medium,
                                                            color = colors.content,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis,
                                                        )
                                                        if (!row.subtitle.isNullOrBlank()) {
                                                            Text(
                                                                row.subtitle,
                                                                fontSize = 11.5.sp,
                                                                color = colors.secondaryContent,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis,
                                                            )
                                                        }
                                                    }
                                                    SfIcon("arrow.up.right", null, size = 12.dp, tint = colors.tertiaryContent)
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
