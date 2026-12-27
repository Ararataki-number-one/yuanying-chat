package local.pocketchat

import android.app.Activity
import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.toColorInt
import com.kyant.capsule.ContinuousRoundedRectangle
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.delay

internal val WIDGET_COLOR_PALETTE: List<Pair<String, Color>> = listOf(
    "#0062CC" to Color(0xFF0062CC),
    "#9A4D1A" to Color(0xFF9A4D1A),
    "#1E7A45" to Color(0xFF1E7A45),
    "#6D45C7" to Color(0xFF6D45C7),
    "#C2355D" to Color(0xFFC2355D),
    "#A86400" to Color(0xFFA86400),
    "#4A5568" to Color(0xFF4A5568),
)

internal val WIDGET_ICON_CHOICES: List<String> = listOf(
    "sparkles",
    "globe",
    "icloud.and.arrow.down",
    "play.rectangle.on.rectangle",
    "checklist",
    "timer",
    "doc.on.clipboard",
    "note.text",
    "wrench.and.screwdriver",
    "bolt.fill",
    "terminal",
    "bookmark.fill",
    "star.fill",
    "folder.fill",
    "lightbulb.fill",
    "paperplane.fill",
)

/** Allows users to create custom Bento desktop widgets (Web Tool / Note Card) or import .pcplugin manifests. */
internal object CustomPluginImportSheet {
    @JvmStatic
    fun show(a: Activity, onInstalled: (() -> Unit)? = null) {
        val s = a.settingsStrings()
        val manager = PluginManager.get(a)
        val envList = readCreatedEnvironments(a)
        val defaultSlot = -1

        PocketGlasmioDialogs.sheet(a, s("新建 / 导入自定义模块", "New / Import Module"), bottomFade = false) { close ->
            val colors = LocalGlassColors.current
            val haptics = LocalHapticFeedback.current
            val sheetCanvas = pluginSheetCanvas()
            val sheetPadding = LocalGlasmioSheetContentPadding.current
            val scroll = rememberScrollState()
            val canScrollDown by remember(scroll) { derivedStateOf { scroll.canScrollForward } }
            val reportBlur = LocalSheetScrollProgress.current
            LaunchedEffect(scroll, reportBlur) {
                snapshotFlow { (scroll.value / 24f).coerceIn(0f, 1f) }.collect {
                    reportBlur?.invoke(it)
                }
            }
            val footerFade = remember(sheetCanvas) {
                Brush.verticalGradient(listOf(Color.Transparent, sheetCanvas))
            }
            val imeOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0

            // 0=Create Module (Web Tool / Note Card), 1=HTTPS URL, 2=Paste JSON
            var mode by remember { mutableIntStateOf(0) }
            var createKind by remember { mutableIntStateOf(0) } // 0=Quick Tool, 1=Note Card

            val nameState = remember { TextFieldState() }
            val toolUrlState = remember { TextFieldState() }
            val descState = remember { TextFieldState() }
            val noteBodyState = remember { TextFieldState() }
            var selectedSize by remember { mutableStateOf(PluginManifest.SIZE_1X1) }
            var selectedIcon by remember { mutableStateOf(WIDGET_ICON_CHOICES.first()) }
            var selectedAccent by remember { mutableStateOf(WIDGET_COLOR_PALETTE.first().first) }
            var selectedSlot by remember { mutableIntStateOf(defaultSlot) }

            val remoteUrlState = remember { TextFieldState() }
            val jsonState = remember { TextFieldState() }

            var busy by remember { mutableStateOf(false) }
            var error by remember { mutableStateOf("") }

            fun submit() {
                if (busy) return
                error = ""
                busy = true
                val cb = object : PluginManager.Callback<PluginStore.InstalledPlugin> {
                    override fun onSuccess(value: PluginStore.InstalledPlugin) {
                        busy = false
                        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                        close()
                        onInstalled?.invoke()
                    }

                    override fun onError(message: String) {
                        busy = false
                        error = message
                    }
                }
                when (mode) {
                    0 -> if (createKind == 0) {
                        manager.createCustomTool(
                            nameState.text.toString(),
                            toolUrlState.text.toString(),
                            selectedIcon,
                            selectedAccent,
                            selectedSlot,
                            descState.text.toString(),
                            selectedSize,
                            cb,
                        )
                    } else {
                        manager.createCustomNoteCard(
                            nameState.text.toString(),
                            noteBodyState.text.toString(),
                            selectedIcon,
                            selectedAccent,
                            selectedSize,
                            cb,
                        )
                    }
                    1 -> manager.installFromUrl(remoteUrlState.text.toString(), selectedSlot, cb)
                    else -> manager.installFromJson(jsonState.text.toString(), cb)
                }
            }

            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(scroll)
                            .padding(
                                start = 16.dp,
                                end = 16.dp,
                                top = sheetPadding.calculateTopPadding() + 8.dp,
                                bottom = 36.dp,
                            ),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        PocketSegmentedControl(
                            items = listOf(
                                0 to s("新建模块", "Create"),
                                1 to s("HTTPS 链接", "HTTPS URL"),
                                2 to s("粘贴 JSON", "Paste JSON"),
                            ),
                            selected = mode,
                            onSelected = { mode = it; error = "" },
                            modifier = Modifier.fillMaxWidth(),
                        )

                        when (mode) {
                            0 -> {
                                // Type switcher: Quick Tool vs Personal Note Card
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    PluginTonalActionPill(
                                        label = s("快捷工具卡片", "Quick Tool"),
                                        icon = "globe",
                                        accent = createKind == 0,
                                    ) {
                                        createKind = 0
                                        if (selectedIcon == "note.text") selectedIcon = "sparkles"
                                        error = ""
                                    }
                                    PluginTonalActionPill(
                                        label = s("桌面灵感卡片", "Note Card"),
                                        icon = "note.text",
                                        accent = createKind == 1,
                                    ) {
                                        createKind = 1
                                        if (selectedIcon == "sparkles" || selectedIcon == "globe") selectedIcon = "note.text"
                                        if (selectedSize == PluginManifest.SIZE_1X1) selectedSize = PluginManifest.SIZE_2X1
                                        error = ""
                                    }
                                }

                                PocketSheetCard(Modifier.fillMaxWidth()) {
                                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        PluginInputWell(
                                            label = if (createKind == 0) s("模块名称", "Module name") else s("卡片标题", "Card title"),
                                            state = nameState,
                                            placeholder = if (createKind == 0) {
                                                s("例如 DeepSeek / 翻译助手 / 文件中转", "e.g. DeepSeek / Translator")
                                            } else {
                                                s("例如 本周灵感 / 常用口令 / 会议要点", "e.g. Ideas / Quick Notes")
                                            },
                                            singleLine = true,
                                        )
                                        if (createKind == 0) {
                                            PluginInputWell(
                                                label = s("入口网址", "Entry URL"),
                                                state = toolUrlState,
                                                placeholder = PluginManifest.SAMPLE_HTTPS_URL,
                                                singleLine = true,
                                                keyboardType = KeyboardType.Uri,
                                            )
                                            PluginInputWell(
                                                label = s("简介（可选）", "Description (optional)"),
                                                state = descState,
                                                placeholder = s("一句话说明此卡片的用途", "Short note for your canvas"),
                                                singleLine = true,
                                            )
                                        } else {
                                            PluginInputWell(
                                                label = s("卡片正文", "Card content"),
                                                state = noteBodyState,
                                                placeholder = s("输入想固定在工作台桌面上的灵感、备忘或清单…", "Pin notes, ideas, or reminders directly on your workspace…"),
                                                singleLine = false,
                                                minLines = 3,
                                                maxLines = 6,
                                            )
                                        }
                                    }
                                }

                                PocketSheetGroupTitle(s("桌面卡片尺寸", "Widget Size"))
                                PocketSheetCard(Modifier.fillMaxWidth()) {
                                    Box(Modifier.fillMaxWidth().padding(12.dp)) {
                                        WidgetSizePicker(s, selectedSize) { selectedSize = it }
                                    }
                                }

                                PocketSheetGroupTitle(s("配色与图标", "Accent & Icon"))
                                PocketSheetCard(Modifier.fillMaxWidth()) {
                                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        WidgetColorPaletteRow(selectedAccent) { selectedAccent = it }
                                        WidgetIconGrid(
                                            selectedIcon = selectedIcon,
                                            accentHex = selectedAccent,
                                            onSelect = { selectedIcon = it },
                                        )
                                    }
                                }

                                if (createKind == 0) {
                                    PocketSheetGroupTitle(s("默认网络与打开方式（可选）", "Route (Optional)"))
                                    PluginEnvironmentChipRow(envList, selectedSlot) { selectedSlot = it }
                                }
                            }

                            1 -> {
                                PocketSheetCard(Modifier.fillMaxWidth()) {
                                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        PluginInputWell(
                                            label = s("公开 HTTPS 模块清单地址", "Public HTTPS .pcplugin URL"),
                                            state = remoteUrlState,
                                            placeholder = PluginManifest.SAMPLE_PLUGIN_URL,
                                            singleLine = false,
                                            minLines = 2,
                                            maxLines = 4,
                                            keyboardType = KeyboardType.Uri,
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            PluginTonalActionPill(
                                                label = s("粘贴剪贴板", "Paste"),
                                                icon = "doc.on.clipboard",
                                            ) {
                                                val clip = readClipboardText(a)
                                                if (clip.isNotBlank()) {
                                                    remoteUrlState.setTextAndPlaceCursorAtEnd(clip.trim())
                                                    error = ""
                                                }
                                            }
                                        }
                                    }
                                }
                                PocketSheetGroupTitle(s("下载网络通道", "Download Route"))
                                PluginEnvironmentChipRow(envList, selectedSlot) { selectedSlot = it }
                                SettingsNotice(
                                    s(
                                        "仅支持公开 HTTPS 轻量化 JSON 规则包（≤ 256 KB），严格禁止下载或执行二进制代码与本地文件协议。",
                                        "Only public HTTPS lightweight JSON manifests (<= 256 KB) are allowed. Executable binaries and file:// links are strictly blocked.",
                                    )
                                )
                            }

                            else -> {
                                PocketSheetCard(Modifier.fillMaxWidth()) {
                                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        PluginInputWell(
                                            label = s("粘贴 .pcplugin JSON 清单", "Paste .pcplugin JSON"),
                                            state = jsonState,
                                            placeholder = s("粘贴符合 schemaVersion 1 规范的 JSON 文本…", "Paste schemaVersion 1 JSON…"),
                                            singleLine = false,
                                            minLines = 5,
                                            maxLines = 10,
                                            monospace = true,
                                        )
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            PluginTonalActionPill(
                                                label = s("粘贴剪贴板", "Paste"),
                                                icon = "doc.on.clipboard",
                                            ) {
                                                val clip = readClipboardText(a)
                                                if (clip.isNotBlank()) {
                                                    jsonState.setTextAndPlaceCursorAtEnd(clip)
                                                    error = ""
                                                }
                                            }
                                            PluginTonalActionPill(
                                                label = s("填入示例模板", "Sample"),
                                                icon = "doc.text",
                                            ) {
                                                runCatching {
                                                    PluginManifest.buildCustomWebToolJson(
                                                        "custom-deepseek-web",
                                                        s("DeepSeek 网页版", "DeepSeek Web"),
                                                        "https://chat.deepseek.com/",
                                                        "sparkles",
                                                        "#0062CC",
                                                        -1,
                                                        s("个人工作台快捷卡片", "Personal workspace shortcut card"),
                                                        PluginManifest.SIZE_1X1,
                                                    )
                                                }.getOrNull()?.let { sample ->
                                                    jsonState.setTextAndPlaceCursorAtEnd(sample)
                                                    error = ""
                                                }
                                            }
                                        }
                                    }
                                }
                                SettingsNotice(
                                    s(
                                        "安装前会自动校验字段格式、SHA-256 与安全链接策略，并立即添加到你的「工作台」。",
                                        "Schema, SHA-256 integrity, and safe URL policy are validated before adding to your Workspace.",
                                    )
                                )
                            }
                        }
                    }

                    if (canScrollDown) {
                        Box(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(24.dp)
                                .background(footerFade),
                        )
                    }
                }

                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(sheetCanvas)
                        .padding(
                            start = 16.dp,
                            end = 16.dp,
                            top = 10.dp,
                            bottom = if (imeOpen) 10.dp else sheetPadding.calculateBottomPadding() + 14.dp,
                        ),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SettingsNotice(error, true)
                    val ctaTitle = when (mode) {
                        0 -> s("添加到工作台", "Add to Workspace")
                        1 -> s("下载并添加模块", "Download & Add")
                        else -> s("校验并添加 JSON", "Validate & Add")
                    }
                    NetworkSubmit(ctaTitle, busy = busy) { submit() }
                }
            }
        }
    }
}

@Composable
internal fun WidgetSizePicker(
    s: WorkspaceStrings,
    selectedSize: String,
    onSelect: (String) -> Unit,
) {
    val colors = LocalGlassColors.current
    val dark = colors.isDark
    val haptics = LocalHapticFeedback.current
    val (activeBg, activeInk) = pocketPrimaryCtaColors()
    val inactiveBg = if (dark) Color(0xFF26262C) else pocketInputWellFill(colors)
    val borderColor = pocketControlBorder(colors)
    val options = listOf(
        Triple(PluginManifest.SIZE_1X1, "1×1", s("小方卡", "Square")),
        Triple(PluginManifest.SIZE_2X1, "2×1", s("横幅卡", "Wide")),
        Triple(PluginManifest.SIZE_2X2, "2×2", s("大方卡", "Large")),
    )
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        options.forEach { (code, dimLabel, title) ->
            val active = selectedSize == code
            val shape = ContinuousRoundedRectangle(13.dp)
            Column(
                Modifier
                    .weight(1f)
                    .clip(shape)
                    .background(if (active) activeBg else inactiveBg)
                    .then(if (!active) Modifier.border(0.75.dp, borderColor.copy(alpha = 0.65f), shape) else Modifier)
                    .clickable(role = Role.RadioButton) {
                        if (!active) {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            onSelect(code)
                        }
                    }
                    .semantics { selected = active }
                    .padding(vertical = 9.dp, horizontal = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    dimLabel,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (active) activeInk else colors.content,
                    maxLines = 1,
                )
                Text(
                    title,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (active) activeInk.copy(alpha = 0.88f) else colors.secondaryContent,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
internal fun WidgetColorPaletteRow(
    selectedHex: String,
    onSelect: (String) -> Unit,
) {
    val colors = LocalGlassColors.current
    val dark = colors.isDark
    val warm = AppAppearance.warm()
    val haptics = LocalHapticFeedback.current
    val haloColor = colors.content.copy(alpha = 0.78f)
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WIDGET_COLOR_PALETTE.forEach { (hex, c) ->
            val active = hex.equals(selectedHex, ignoreCase = true)
            Box(
                Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .then(
                        if (active) Modifier.border(2.dp, haloColor, CircleShape)
                        else Modifier
                    )
                    .clickable(role = Role.RadioButton) {
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        onSelect(hex)
                    }
                    .semantics { selected = active; contentDescription = hex },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(if (active) 30.dp else 32.dp)
                        .clip(CircleShape)
                        .background(c)
                        .border(0.75.dp, Color.White.copy(alpha = 0.35f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (active) SfIcon("checkmark", null, size = 13.dp, tint = Color.White)
                }
            }
        }
    }
}

@Composable
internal fun WidgetIconGrid(
    selectedIcon: String,
    accentHex: String,
    onSelect: (String) -> Unit,
) {
    val colors = LocalGlassColors.current
    val haptics = LocalHapticFeedback.current
    val accentColor = accentInkForSurface(parseAccentColor(accentHex, colors.accent), colors.isDark)
    val rows = remember { WIDGET_ICON_CHOICES.chunked(8) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { rowIcons ->
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                rowIcons.forEach { sym ->
                    val active = sym == selectedIcon
                    val shape = ContinuousRoundedRectangle(11.dp)
                    Box(
                        Modifier
                            .weight(1f)
                            .aspectRatio(1f)
                            .clip(shape)
                            .background(if (active) accentColor.copy(alpha = if (colors.isDark) 0.24f else 0.14f) else pocketInputWellFill(colors))
                            .border(
                                if (active) 1.5.dp else 0.75.dp,
                                if (active) accentColor else pocketControlBorder(colors),
                                shape,
                            )
                            .clickable(role = Role.RadioButton) {
                                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                onSelect(sym)
                            }
                            .semantics { selected = active; contentDescription = sym },
                        contentAlignment = Alignment.Center,
                    ) {
                        SfIcon(sym, null, size = 17.dp, tint = if (active) accentColor else colors.content)
                    }
                }
            }
        }
    }
}

@Immutable
internal data class PluginEnvChoice(
    val slot: Int,
    val name: String,
    val routeLabel: String,
)

internal fun readCreatedEnvironments(a: Activity): List<PluginEnvChoice> {
    val s = a.settingsStrings()
    val out = ArrayList<PluginEnvChoice>()
    out.add(PluginEnvChoice(-1, s("手机直连", "Direct"), s("独立运行", "Standalone")))
    val rows = ProfileCatalog.get(a).list()
    for (i in 0 until rows.length()) {
        val row = rows.optJSONObject(i) ?: continue
        if (!row.optBoolean("created") || row.optBoolean("deleting") || row.optBoolean("resetting")) continue
        val slot = row.optInt("slot", 0)
        val name = row.optString("name", if (slot == 0) s("默认环境", "Default") else s("环境 ${slot + 1}", "Space ${slot + 1}"))
        val mode = row.optString("mode", "")
        val route = when (mode) {
            "内置网络" -> s("内置代理", "Proxy")
            "手机网络", "" -> s("直连", "Direct")
            else -> mode
        }
        out.add(PluginEnvChoice(slot, name, route))
    }
    return out
}

internal fun readClipboardText(a: Activity): String {
    return try {
        val cm = a.getSystemService(ClipboardManager::class.java)
        val clip = cm?.primaryClip
        if (clip != null && clip.itemCount > 0) {
            clip.getItemAt(0).let { it.text?.toString() ?: it.uri?.toString().orEmpty() }
        } else ""
    } catch (_: RuntimeException) {
        ""
    }
}

internal fun clearClipboardText(a: Activity) {
    try {
        val cm = a.getSystemService(ClipboardManager::class.java)
        cm?.setPrimaryClip(android.content.ClipData.newPlainText("", ""))
    } catch (_: RuntimeException) {}
}

@Composable
internal fun pluginSheetCanvas(): Color {
    val colors = LocalGlassColors.current
    return when {
        AppAppearance.warm() -> colors.groupedBackground
        colors.isDark -> Color(0xFF1C1C1E)
        else -> Color(0xFFF5F5F4)
    }
}

internal fun parseAccentColor(hex: String?, fallback: Color): Color {
    if (hex.isNullOrBlank()) return fallback
    return runCatching {
        Color(hex.trim().toColorInt())
    }.getOrDefault(fallback)
}

/** Ensures curated deep accent hues stay WCAG AA (>= 6.5:1) legible as foreground ink on Obsidian Dark cards. */
internal fun accentInkForSurface(base: Color, dark: Boolean): Color {
    return if (dark) lerp(base, Color.White, 0.50f) else base
}

/** High-contrast foreground ink for tonal pills on Light/Warm/Dark cards (>= 5.8:1 across all themes). */
internal fun accentInkForTintedPill(base: Color, dark: Boolean): Color {
    return if (dark) lerp(base, Color.White, 0.58f) else lerp(base, Color.Black, 0.26f)
}

/** Clean tonal pill surface fill that pairs with [accentInkForTintedPill] to guarantee WCAG AA contrast. */
internal fun accentFillForTintedPill(base: Color, dark: Boolean, warm: Boolean): Color {
    return when {
        dark -> lerp(Color(0xFF1A1D24), base, 0.24f)
        warm -> lerp(Color(0xFFFAF5EC), base, 0.11f)
        else -> lerp(Color(0xFFFFFFFF), base, 0.10f)
    }
}

/** High-contrast interactive blue link/icon tint for dark cards without losing brand identity on Light/Warm. */
@Composable
internal fun pluginInteractiveAccent(): Color {
    val colors = LocalGlassColors.current
    return if (colors.isDark) Color(0xFF7CC4FF) else colors.accent
}

@Composable
internal fun PluginInputWell(
    label: String,
    state: TextFieldState,
    placeholder: String,
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = 4,
    monospace: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    masked: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
) {
    val colors = LocalGlassColors.current
    val wellShape = remember { ContinuousRoundedRectangle(12.dp) }
    val bringIntoView = remember { BringIntoViewRequester() }
    var focused by remember { mutableStateOf(false) }
    val imeOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0

    LaunchedEffect(focused, imeOpen) {
        if (focused) {
            delay(180)
            bringIntoView.bringIntoView()
        }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .bringIntoViewRequester(bringIntoView),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (label.isNotBlank()) {
            Text(
                label,
                style = PocketType.sectionTitle,
                color = colors.content,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(
            Modifier
                .fillMaxWidth()
                .clip(wellShape)
                .background(pocketInputWellFill(colors))
                .border(
                    if (focused) 1.25.dp else 0.75.dp,
                    pocketInputWellBorder(colors, focused),
                    wellShape,
                )
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            BasicTextField(
                state = state,
                textStyle = IosTypography.body.copy(
                    color = colors.content,
                    fontSize = if (monospace) 12.5.sp else 15.sp,
                    fontFamily = if (monospace) FontFamily.Monospace else IosTypography.fontFamily,
                ),
                cursorBrush = SolidColor(colors.accent),
                lineLimits = if (singleLine) TextFieldLineLimits.SingleLine
                else TextFieldLineLimits.MultiLine(minHeightInLines = minLines, maxHeightInLines = maxLines),
                outputTransformation = if (masked) androidx.compose.foundation.text.input.OutputTransformation {
                    replace(0, length, "•".repeat(length))
                } else null,
                keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                modifier = Modifier
                    .weight(1f)
                    .onFocusChanged { focused = it.isFocused }
                    .semantics { if (label.isNotBlank()) contentDescription = label },
                decorator = { inner ->
                    Box {
                        if (state.text.isEmpty()) {
                            Text(
                                placeholder,
                                style = IosTypography.body.copy(
                                    fontSize = if (monospace) 12.5.sp else 14.5.sp,
                                    fontFamily = if (monospace) FontFamily.Monospace else IosTypography.fontFamily,
                                ),
                                color = colors.secondaryContent,
                                maxLines = if (singleLine) 1 else 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        inner()
                    }
                },
            )
            trailing?.invoke()
        }
    }
}

@Composable
internal fun PluginTonalActionPill(
    label: String,
    icon: String? = null,
    accent: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val colors = LocalGlassColors.current
    val dark = colors.isDark
    val warm = AppAppearance.warm()
    val haptics = LocalHapticFeedback.current
    val bg = when {
        !enabled -> if (dark) Color(0xFF25252A) else if (warm) Color(0xFFEAE2D5) else Color(0xFFEAEAEF)
        accent -> if (dark) Color(0xFF1A3350) else if (warm) Color(0xFFEFE2D2) else Color(0xFFE6F0FC)
        else -> if (dark) Color(0xFF2C2C32) else if (warm) Color(0xFFEFE8DC) else Color(0xFFF0F0F5)
    }
    val fg = when {
        !enabled -> disabledActionTextColor(colors)
        accent -> if (dark) Color(0xFF8CC8FF) else if (warm) Color(0xFF7A3E12) else Color(0xFF0052AD)
        else -> if (dark) Color(0xFFF2F2F7) else if (warm) Color(0xFF30251C) else Color(0xFF1C1C1E)
    }
    Row(
        Modifier
            .height(32.dp)
            .clip(CircleShape)
            .background(bg)
            .clickable(enabled = enabled, role = Role.Button) {
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                onClick()
            }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (icon != null) SfIcon(icon, null, size = 13.dp, tint = fg)
        Text(
            label,
            fontSize = 12.5.sp,
            fontWeight = if (accent) FontWeight.SemiBold else FontWeight.Medium,
            color = fg,
            maxLines = 1,
        )
    }
}

@Composable
internal fun PluginEnvironmentChipRow(
    envs: List<PluginEnvChoice>,
    selectedSlot: Int,
    onSelect: (Int) -> Unit,
) {
    val colors = LocalGlassColors.current
    val dark = colors.isDark
    val warm = AppAppearance.warm()
    val haptics = LocalHapticFeedback.current
    val (activeBg, activeInk) = pocketPrimaryCtaColors()
    val inactiveBg = if (dark) Color(0xFF26262C) else colors.elevatedBackground
    val controlBorder = pocketControlBorder(colors)

    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        envs.forEach { env ->
            val active = env.slot == selectedSlot
            Row(
                Modifier
                    .height(34.dp)
                    .clip(CircleShape)
                    .background(if (active) activeBg else inactiveBg)
                    .then(
                        if (!active) Modifier.border(0.75.dp, if (warm) controlBorder.copy(alpha = 0.7f) else controlBorder.copy(alpha = 0.55f), CircleShape)
                        else Modifier
                    )
                    .clickable(role = Role.RadioButton) {
                        if (!active) {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            onSelect(env.slot)
                        }
                    }
                    .semantics { selected = active }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                SfIcon(
                    if (env.slot < 0) "bolt.fill" else "network",
                    null,
                    size = 13.dp,
                    tint = if (active) activeInk else if (dark) Color(0xFF7CC4FF) else colors.accent,
                )
                Text(
                    "${env.name} · ${env.routeLabel}",
                    fontSize = 12.5.sp,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (active) activeInk else colors.content,
                    maxLines = 1,
                )
            }
        }
    }
}
