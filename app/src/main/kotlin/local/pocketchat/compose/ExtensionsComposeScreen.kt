package local.pocketchat

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.capsule.ContinuousRoundedRectangle
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.scaffold.GlasmioHeaderAction
import io.github.neoruaa.glasmio.scaffold.GlasmioProgressIndicator
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.*
import androidx.compose.foundation.lazy.LazyColumn
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

private val BENTO_CARD_SHAPE = ContinuousRoundedRectangle(22.dp)
private val BENTO_EMBLEM_SHAPE = ContinuousRoundedRectangle(12.dp)
private val BENTO_SUB_PILL_SHAPE = ContinuousRoundedRectangle(11.dp)

private fun Modifier.extFullBleedHorizontal(bleed: Dp): Modifier = this.layout { measurable, constraints ->
    val bleedPx = bleed.roundToPx()
    val expandedMax = if (constraints.hasBoundedWidth) constraints.maxWidth + bleedPx * 2 else constraints.maxWidth
    val placeable = measurable.measure(constraints.copy(minWidth = expandedMax, maxWidth = expandedMax))
    layout(constraints.maxWidth, placeable.height) {
        placeable.placeRelative(-bleedPx, 0)
    }
}

@Immutable
private data class ManifestUi(val id: String, val kind: String, val category: String, val entryUrl: String,
    val name: String, val en: String, val description: String, val enDescription: String,
    val iconSymbol: String, val accentHex: String, val defaultWidgetSize: String,
    val sizeBytes: Long, val supportedSites: UiRows<String>) {
    fun displayName(english: Boolean) = if (english) en else name
    fun displayDescription(english: Boolean) = if (english) enDescription else description
}
private fun PluginManifest.ui() = ManifestUi(id,kind,category,entryUrl,displayName(false),displayName(true),
    displayDescription(false),displayDescription(true),iconSymbol,accentHex,defaultWidgetSize,sizeBytes,UiRows(supportedSites))

@Immutable
private data class PluginCardUi(val manifest: ManifestUi, val zh: String, val en: String,
    val size: String, val accent: String, val icon: String, val memo: UiRows<MemoItem>,
    val minutes: Int, val body: String, val digest: String) {
    fun displayTitle(english: Boolean) = if (english) en else zh
    fun effectiveWidgetSize() = size
    fun effectiveAccentHex() = accent
    fun effectiveIconSymbol() = icon
}
private fun PluginStore.InstalledPlugin.card(): PluginCardUi {
    val data = record.widgetDataJson
    return PluginCardUi(manifest.ui(),displayTitle(false),displayTitle(true),effectiveWidgetSize(),
        effectiveAccentHex(),effectiveIconSymbol(),
        UiRows(if (manifest.kind == PluginManifest.KIND_WIDGET_MEMO) parseMemoItems(data) else emptyList()),
        if (manifest.kind == PluginManifest.KIND_WIDGET_TIMER) parseTimerMinutes(data) else 25,
        if (manifest.kind == PluginManifest.KIND_WIDGET_NOTE) parseNoteBody(this) else "",record.sha256)
}
private class Anchor(var coordinates: LayoutCoordinates? = null)

@Immutable
private data class MemoItem(
    val id: String,
    val text: String,
    val done: Boolean,
)

private fun parseMemoItems(json: String?): List<MemoItem> {
    if (json.isNullOrBlank()) return emptyList()
    return runCatching {
        val root = JSONObject(json)
        val arr = root.optJSONArray("items") ?: return emptyList()
        val out = ArrayList<MemoItem>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val text = o.optString("text", "").trim()
            if (text.isEmpty()) continue
            val id = o.optString("id", "m$i").ifBlank { "m$i" }
            out.add(MemoItem(id, text, o.optBoolean("done", false)))
        }
        out
    }.getOrDefault(emptyList())
}

private fun serializeMemoItems(items: List<MemoItem>): String {
    val arr = JSONArray()
    items.forEach { item ->
        arr.put(JSONObject().put("id", item.id).put("text", item.text).put("done", item.done))
    }
    return JSONObject().put("items", arr).toString()
}

private fun parseTimerMinutes(json: String?): Int {
    if (json.isNullOrBlank()) return 25
    return runCatching { JSONObject(json).optInt("minutes", 25).coerceIn(1, 180) }.getOrDefault(25)
}

private fun parseNoteBody(plugin: PluginStore.InstalledPlugin): String {
    val raw = plugin.record.widgetDataJson
    if (raw.isNotBlank()) {
        val fromData = runCatching { JSONObject(raw).optString("text", "") }.getOrDefault("")
        if (fromData.isNotBlank()) return fromData
    }
    return plugin.manifest.rules.optString("initialText", plugin.manifest.description)
}

private fun widgetSizeLabel(size: String, s: WorkspaceStrings): String = when (size) {
    PluginManifest.SIZE_2X2 -> "2×2"
    PluginManifest.SIZE_2X1 -> "2×1"
    PluginManifest.SIZE_DIVIDER -> s("分区", "Bar")
    else -> "1×1"
}

/**
 * Shared Personal Modular Bento Desktop Workspace (`工作台 | 组件市场`).
 * Completely decoupled from the Browser; ships with ZERO preinstalled modules.
 * Users assemble lightweight .pcplugin downloaders, live efficiency widgets, and custom cards
 * across 1x1 / 2x1 / 2x2 / divider Bento layouts with custom titles, colors, icons, and order.
 */
internal class ExtensionsComposeScreen(private val host: ThemedActivity) {
    private val manager = PluginManager.get(host)
    private var revision by mutableIntStateOf(0)
    private var activeTab by mutableIntStateOf(0) // 0=工作台, 1=组件市场
    private var editMode by mutableStateOf(false)
    private var marketCategory by mutableStateOf("") // ""=All, "download", "widget"
    private var installingId by mutableStateOf<String?>(null)
    private var notice by mutableStateOf("")
    private var noticeError by mutableStateOf(false)
    private var refreshing by mutableStateOf(false)

    // Live in-canvas Focus Timer state (survives tab switches and scroll recycling)
    private val deadlines = mutableMapOf<String,Long>()
    private val timerRunning = mutableStateMapOf<String, Boolean>()
    private val timerSeconds = mutableStateMapOf<String, Int>()
    private val timerMinutes = mutableStateMapOf<String, Int>()

    // Live Clipboard Radar cache
    private var clipboardSnippet by mutableStateOf("")

    private val listener = PluginManager.Listener { revision++ }

    fun view() = ComposeView(host).apply {
        setContent {
            PocketGlasmioTheme {
                PocketGlasmioScaffold(page(rememberLazyListState()))
            }
        }
    }

    fun refresh() {
        clipboardSnippet = readClipboardText(host).trim()
        manager.refreshCatalog(false, -1, null)
        revision++
    }

    private fun current(card: PluginCardUi) = manager.findInstalled(card.manifest.id)?.takeIf { it.record.sha256 == card.digest }
    private fun launchPlugin(card: PluginCardUi, text: String = "") { current(card)?.let { launchPlugin(it, text) } }
    private fun confirmUninstall(card: PluginCardUi, s: WorkspaceStrings) { current(card)?.let { confirmUninstall(it, s) } }
    private fun showMemoEditorSheet(card: PluginCardUi) { current(card)?.let { showMemoEditorSheet(it) } }
    private fun showWidgetCustomizeSheet(card: PluginCardUi) { current(card)?.let { showWidgetCustomizeSheet(it) } }

    private fun launchPlugin(plugin: PluginStore.InstalledPlugin, prefillText: String = "") {
        val m = plugin.manifest
        when (m.kind) {
            PluginManifest.KIND_CLOUD_DRIVE -> CloudDrivePluginSheet.show(host, plugin, initialInput = prefillText)
            PluginManifest.KIND_VIDEO_DOWNLOADER -> VideoDownloaderPluginSheet.show(host, plugin, initialInput = prefillText)
            PluginManifest.KIND_AI_QUOTA -> AiQuotaRadarSheet.show(host)
            PluginManifest.KIND_PC_REMOTE_DESKTOP -> PcRemoteDesktopSheet.show(host)
            PluginManifest.KIND_PC_REMOTE_TRANSFER -> PcRemoteTransferSheet.show(host, plugin, initialInput = prefillText)
            PluginManifest.KIND_WIDGET_MEMO -> showMemoEditorSheet(plugin)
            PluginManifest.KIND_WIDGET_NOTE -> showNoteEditorSheet(plugin)
            PluginManifest.KIND_WIDGET_DIVIDER -> showWidgetCustomizeSheet(plugin)
            PluginManifest.KIND_WIDGET_TIMER -> showWidgetCustomizeSheet(plugin)
            PluginManifest.KIND_WIDGET_CLIPBOARD -> {
                clipboardSnippet = readClipboardText(host).trim()
                showPluginDetails(m, plugin)
            }
            else -> {
                val url = m.entryUrl.ifBlank { m.homepageUrl }
                if (url.isNotBlank() && BrowserAddressPolicy.allowed(url)) {
                    val targetSlot = plugin.record.defaultSlot.takeIf { it >= 0 }
                        ?: AppSettings.defaultSlot(host).coerceAtLeast(0)
                    val intent = EnvironmentOverviewUi.browserOpening(host, targetSlot).putExtra("url", url)
                    host.startActivity(intent)
                } else {
                    showPluginDetails(m, plugin)
                }
            }
        }
    }

    private fun installCatalogEntry(entry: PluginManifest, s: WorkspaceStrings) {
        if (installingId != null) return
        installingId = entry.id
        notice = ""
        noticeError = false
        manager.installFromCatalog(entry, -1, object : PluginManager.Callback<PluginStore.InstalledPlugin> {
            override fun onSuccess(value: PluginStore.InstalledPlugin) {
                installingId = null
                notice = s("已添加「${entry.displayName(s.english)}」到工作台", "Added ${entry.displayName(s.english)} to Workspace")
                noticeError = false
                revision++
            }

            override fun onError(message: String) {
                installingId = null
                notice = message
                noticeError = true
            }
        })
    }

    private fun confirmUninstall(plugin: PluginStore.InstalledPlugin, s: WorkspaceStrings) {
        val name = plugin.displayTitle(s.english)
        PocketGlasmioDialogs.alert(
            host,
            s("移除「$name」？", "Remove $name?"),
            s("将从工作台移除此模块并清理本地 .pcplugin 包，随时可在组件市场重新添加。",
                "Removes this module from your Workspace and deletes the local .pcplugin package. You can re-add it anytime."),
            s("移除", "Remove"),
            true,
        ) {
            timerRunning.remove(plugin.manifest.id)
            timerSeconds.remove(plugin.manifest.id)
            manager.uninstall(plugin.manifest.id) {
                notice = s("已移除「$name」", "Removed $name")
                noticeError = false
                if (manager.installed().isEmpty()) editMode = false
                revision++
            }
        }
    }

    private fun showRenameWorkspaceSheet() {
        val s = host.settingsStrings()
        val current = manager.workspaceHeader()
        PocketGlasmioDialogs.sheet(
            host,
            s("自定义空间名称", "Customize Workspace"),
            fitContent = true,
            bottomFade = false,
        ) { close ->
            val sheetCanvas = pluginSheetCanvas()
            val sheetPadding = LocalGlasmioSheetContentPadding.current
            val scroll = rememberScrollState()
            val imeOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0
            val titleState = remember { TextFieldState(current.title) }
            val subState = remember { TextFieldState(current.subtitle) }

            Column(Modifier.fillMaxWidth()) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(scroll)
                        .padding(
                            start = 16.dp,
                            end = 16.dp,
                            top = sheetPadding.calculateTopPadding() + 8.dp,
                            bottom = 16.dp,
                        ),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    PocketSheetCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            PluginInputWell(
                                label = s("空间标题", "Workspace title"),
                                state = titleState,
                                placeholder = s("工作台", "Workspace"),
                                singleLine = true,
                            )
                            PluginInputWell(
                                label = s("副标题 / 个人签名", "Subtitle / Tagline"),
                                state = subState,
                                placeholder = s("自由拼装你的个人模块空间", "Craft your personal modular canvas"),
                                singleLine = true,
                            )
                        }
                    }
                    PluginTonalActionPill(s("恢复默认名称", "Reset default"), "arrow.counterclockwise") {
                        titleState.setTextAndPlaceCursorAtEnd("")
                        subState.setTextAndPlaceCursorAtEnd("")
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
                ) {
                    NetworkSubmit(s("保存空间名称", "Save Header")) {
                        manager.setWorkspaceHeader(titleState.text.toString(), subState.text.toString()) {
                            close()
                            revision++
                        }
                    }
                }
            }
        }
    }

    private fun showWidgetCustomizeSheet(plugin: PluginStore.InstalledPlugin) {
        val s = host.settingsStrings()
        val m = plugin.manifest
        val isDivider = m.kind == PluginManifest.KIND_WIDGET_DIVIDER
        PocketGlasmioDialogs.sheet(host, s("自定义模块外观", "Customize Module"), bottomFade = false) { close ->
            val colors = LocalGlassColors.current
            val dark = colors.isDark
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

            val titleState = remember { TextFieldState(plugin.record.customTitle) }
            var selectedSize by remember { mutableStateOf(plugin.effectiveWidgetSize()) }
            var selectedAccent by remember { mutableStateOf(plugin.effectiveAccentHex()) }
            var selectedIcon by remember { mutableStateOf(plugin.effectiveIconSymbol()) }

            val previewColor = parseAccentColor(selectedAccent, colors.accent)
            val previewInk = accentInkForSurface(previewColor, dark)
            val previewTitle = titleState.text.toString().trim().ifBlank { m.displayName(s.english) }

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
                        // Live Preview Banner
                        PocketSheetCard(Modifier.fillMaxWidth()) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .background(
                                        Brush.linearGradient(
                                            listOf(
                                                previewColor.copy(alpha = if (dark) 0.18f else 0.08f),
                                                Color.Transparent,
                                            )
                                        )
                                    )
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    Modifier
                                        .size(44.dp)
                                        .clip(BENTO_EMBLEM_SHAPE)
                                        .background(previewColor.copy(alpha = if (dark) 0.24f else 0.13f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    SfIcon(selectedIcon, null, size = 21.dp, tint = previewInk)
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(
                                        previewTitle,
                                        style = IosTypography.headline,
                                        color = colors.content,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        s("实时预览 · ${widgetSizeLabel(selectedSize, s)} 尺寸", "Live preview · ${widgetSizeLabel(selectedSize, s)}"),
                                        style = PocketType.rowSubtitle,
                                        color = colors.secondaryContent,
                                    )
                                }
                                SemanticStatusPill(widgetSizeLabel(selectedSize, s), StatusTone.NEUTRAL)
                            }
                        }

                        // Custom Title
                        PocketSheetCard(Modifier.fillMaxWidth()) {
                            Box(Modifier.fillMaxWidth().padding(14.dp)) {
                                PluginInputWell(
                                    label = s("自定义标题", "Custom Title"),
                                    state = titleState,
                                    placeholder = m.displayName(s.english),
                                    singleLine = true,
                                )
                            }
                        }

                        // Size selector
                        if (!isDivider) {
                            PocketSheetGroupTitle(s("桌面卡片尺寸", "Widget Size"))
                            PocketSheetCard(Modifier.fillMaxWidth()) {
                                Box(Modifier.fillMaxWidth().padding(12.dp)) {
                                    WidgetSizePicker(s, selectedSize) { selectedSize = it }
                                }
                            }
                        }

                        // 7-color palette + 16-icon grid
                        PocketSheetGroupTitle(s("主题配色与图标", "Accent Color & Icon"))
                        PocketSheetCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                                WidgetColorPaletteRow(selectedAccent) { selectedAccent = it }
                                WidgetIconGrid(selectedIcon, selectedAccent) { selectedIcon = it }
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PluginTonalActionPill(s("恢复默认外观", "Reset Defaults"), "arrow.counterclockwise") {
                                titleState.setTextAndPlaceCursorAtEnd("")
                                selectedSize = m.defaultWidgetSize
                                selectedAccent = m.accentHex
                                selectedIcon = m.iconSymbol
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
                ) {
                    NetworkSubmit(s("保存外观", "Save Appearance")) {
                        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                        manager.updateAppearance(
                            m.id,
                            titleState.text.toString(),
                            if (isDivider) PluginManifest.SIZE_DIVIDER else selectedSize,
                            selectedAccent,
                            selectedIcon,
                        ) {
                            close()
                            revision++
                        }
                    }
                }
            }
        }
    }

    private fun showMemoEditorSheet(plugin: PluginStore.InstalledPlugin) {
        val s = host.settingsStrings()
        PocketGlasmioDialogs.sheet(host, plugin.displayTitle(s.english), bottomFade = false) { close ->
            val colors = LocalGlassColors.current
            val haptics = LocalHapticFeedback.current
            val sheetCanvas = pluginSheetCanvas()
            val sheetPadding = LocalGlasmioSheetContentPadding.current
            val scroll = rememberScrollState()
            val imeOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0

            val loaded by produceState<List<MemoItem>?>(null, plugin) {
                value = withContext(Dispatchers.Default) { parseMemoItems(plugin.record.widgetDataJson) }
            }
            val initial = loaded ?: return@sheet
            var items by remember { mutableStateOf(initial) }
            val inputState = remember { TextFieldState() }

            fun persist(next: List<MemoItem>) {
                items = next
                manager.updateWidget(plugin.manifest.id, { serializeMemoItems(next) }, null)
            }

            fun addNew() {
                val txt = inputState.text.toString().trim()
                if (txt.isEmpty()) return
                val id = "m" + (System.currentTimeMillis() % 1_000_000L)
                persist(listOf(MemoItem(id, txt, false)) + items)
                inputState.setTextAndPlaceCursorAtEnd("")
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            }

            Column(Modifier.fillMaxSize()) {
                Column(
                    Modifier
                        .weight(1f)
                        .verticalScroll(scroll)
                        .padding(
                            start = 16.dp,
                            end = 16.dp,
                            top = sheetPadding.calculateTopPadding() + 8.dp,
                            bottom = 24.dp,
                        ),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    PocketSheetCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            PluginInputWell(
                                label = s("新增待办 / 灵感", "Add item"),
                                state = inputState,
                                placeholder = s("输入后点添加，同步显示在工作台桌面", "Type a note or task…"),
                                singleLine = true,
                                trailing = {
                                    PluginTonalActionPill(s("添加", "Add"), "plus", accent = true) { addNew() }
                                },
                            )
                        }
                    }

                    if (items.isNotEmpty()) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                s("共 ${items.size} 条 · ${items.count { it.done }} 条已完成", "${items.size} items · ${items.count { it.done }} done"),
                                style = PocketType.rowSubtitle,
                                color = colors.secondaryContent,
                            )
                            if (items.any { it.done }) {
                                Text(
                                    s("清理已完成", "Clear done"),
                                    style = PocketType.chip.copy(fontWeight = FontWeight.SemiBold),
                                    color = colors.accent,
                                    modifier = Modifier.clickable(role = Role.Button) {
                                        persist(items.filter { !it.done })
                                    },
                                )
                            }
                        }

                        val keys = remember(items) {
                            val occurrences = mutableMapOf<String,Int>()
                            items.map { it.id + ":" + occurrences.merge(it.id,1,Int::plus) }
                        }
                        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                            itemsIndexed(items, key = { i, _ -> keys[i] }, contentType = { _, _ -> "memo" }) { idx, item ->
                                if (idx > 0) {
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(start = 48.dp, end = 14.dp)
                                            .height(0.5.dp)
                                            .background(colors.separator.copy(alpha = 0.55f)),
                                    )
                                }
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                            persist(items.map { if (it.id == item.id) it.copy(done = !it.done) else it })
                                        }
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    SfIcon(
                                        if (item.done) "checkmark.circle.fill" else "circle",
                                        null,
                                        size = 20.dp,
                                        tint = if (item.done) colors.accent else colors.tertiaryContent,
                                    )
                                    Text(
                                        item.text,
                                        style = PocketType.rowTitle.copy(
                                            textDecoration = if (item.done) TextDecoration.LineThrough else TextDecoration.None,
                                        ),
                                        color = if (item.done) colors.secondaryContent else colors.content,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Box(
                                        Modifier
                                            .size(28.dp)
                                            .clip(CircleShape)
                                            .clickable(role = Role.Button) {
                                                persist(items.filter { it.id != item.id })
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        SfIcon("xmark", null, size = 12.dp, tint = colors.tertiaryContent)
                                    }
                                }
                            }
                        }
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
                ) {
                    NetworkSubmit(s("完成", "Done")) { close() }
                }
            }
        }
    }

    private fun showNoteEditorSheet(plugin: PluginStore.InstalledPlugin) {
        val s = host.settingsStrings()
        PocketGlasmioDialogs.sheet(host, plugin.displayTitle(s.english), bottomFade = false) { close ->
            val sheetCanvas = pluginSheetCanvas()
            val sheetPadding = LocalGlasmioSheetContentPadding.current
            val scroll = rememberScrollState()
            val imeOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0
            val body by produceState<String?>(null, plugin) { value = withContext(Dispatchers.Default) { parseNoteBody(plugin) } }
            val initial = body ?: return@sheet
            val bodyState = remember { TextFieldState(initial) }

            Column(Modifier.fillMaxSize()) {
                Column(
                    Modifier
                        .weight(1f)
                        .verticalScroll(scroll)
                        .padding(
                            start = 16.dp,
                            end = 16.dp,
                            top = sheetPadding.calculateTopPadding() + 8.dp,
                            bottom = 24.dp,
                        ),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    PocketSheetCard(Modifier.fillMaxWidth()) {
                        Box(Modifier.fillMaxWidth().padding(14.dp)) {
                            PluginInputWell(
                                label = s("卡片正文", "Card Content"),
                                state = bodyState,
                                placeholder = s("输入想固定在工作台的内容…", "Write your note…"),
                                singleLine = false,
                                minLines = 5,
                                maxLines = 12,
                            )
                        }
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
                ) {
                    NetworkSubmit(s("保存内容", "Save Note")) {
                        val text = bodyState.text.toString().trim()
                        manager.updateWidget(plugin.manifest.id, { JSONObject().put("text", text).toString() }) {
                            close()
                            revision++
                        }
                    }
                }
            }
        }
    }

    private fun showPluginDetails(manifest: PluginManifest, installed: PluginStore.InstalledPlugin?) {
        val s = host.settingsStrings()
        PocketGlasmioDialogs.sheet(host, installed?.displayTitle(s.english) ?: manifest.displayName(s.english), bottomFade = false) { close ->
            val colors = LocalGlassColors.current
            val dark = colors.isDark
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
            val currentInstalled = remember(revision) { manager.findInstalled(manifest.id) ?: installed }
            val isInstalling = installingId == manifest.id
            val rawAccent = parseAccentColor(currentInstalled?.effectiveAccentHex() ?: manifest.accentHex, colors.accent)
            val accentInk = accentInkForSurface(rawAccent, dark)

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
                        PocketSheetCard(Modifier.fillMaxWidth()) {
                            Row(
                                Modifier.fillMaxWidth().padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    Modifier
                                        .size(50.dp)
                                        .clip(BENTO_EMBLEM_SHAPE)
                                        .background(rawAccent.copy(alpha = if (dark) 0.24f else 0.12f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    SfIcon(currentInstalled?.effectiveIconSymbol() ?: manifest.iconSymbol, null, size = 23.dp, tint = accentInk)
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(
                                        currentInstalled?.displayTitle(s.english) ?: manifest.displayName(s.english),
                                        style = IosTypography.headline,
                                        color = colors.content,
                                    )
                                    val sizeBytes = currentInstalled?.record?.sizeBytes ?: manifest.sizeBytes
                                    Text(
                                        "v${manifest.version} · ${PluginManifest.formatBytes(sizeBytes)} · ${widgetSizeLabel(currentInstalled?.effectiveWidgetSize() ?: manifest.defaultWidgetSize, s)}",
                                        style = PocketType.rowSubtitle,
                                        color = colors.secondaryContent,
                                    )
                                }
                            }
                        }

                        if (manifest.displayDescription(s.english).isNotBlank()) {
                            PocketSheetCard(Modifier.fillMaxWidth()) {
                                Text(
                                    manifest.displayDescription(s.english),
                                    Modifier.padding(14.dp),
                                    style = PocketType.rowTitle.copy(fontSize = 14.5.sp, fontWeight = FontWeight.Normal),
                                    color = colors.content,
                                )
                            }
                        }

                        if (manifest.supportedSites.isNotEmpty()) {
                            PocketSheetGroupTitle(s("核心特性与支持范围", "Highlights & Capabilities"))
                            PocketSheetCard(Modifier.fillMaxWidth()) {
                                Text(
                                    manifest.supportedSites.joinToString(" · "),
                                    Modifier.padding(14.dp),
                                    style = PocketType.rowSubtitle.copy(fontSize = 13.5.sp, lineHeight = 20.sp),
                                    color = colors.content,
                                )
                            }
                        }

                        PocketSheetGroupTitle(s("模块校验与管理", "Integrity & Management"))
                        PocketSheetGroupedList {
                            GlasmioListRow(
                                s("作者与协议", "Author & License"),
                                detail = "${manifest.author} · ${manifest.license}",
                                showTopSeparator = false,
                                showDisclosure = false,
                            )
                            val sha = (currentInstalled?.record?.sha256?.ifBlank { manifest.sha256 } ?: manifest.sha256)
                            if (sha.isNotBlank()) {
                                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text("SHA-256", style = PocketType.sectionTitle, color = colors.secondaryContent)
                                    Text(
                                        sha,
                                        style = IosTypography.caption1.copy(fontFamily = FontFamily.Monospace),
                                        color = colors.content,
                                    )
                                }
                            }
                            if (currentInstalled != null) {
                                GlasmioListRow(
                                    s("自定义尺寸、配色与图标", "Customize Size, Color & Icon"),
                                    systemName = "paintpalette",
                                    onClick = {
                                        close()
                                        showWidgetCustomizeSheet(currentInstalled)
                                    },
                                )
                                GlasmioListRow(
                                    s("从工作台移除", "Remove from Workspace"),
                                    systemName = "trash",
                                    titleColor = GlasmioTheme.colors.destructive,
                                    showDisclosure = false,
                                    onClick = {
                                        close()
                                        confirmUninstall(currentInstalled, s)
                                    },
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
                            bottom = sheetPadding.calculateBottomPadding() + 14.dp,
                        ),
                ) {
                    if (currentInstalled != null) {
                        NetworkSubmit(s("打开模块", "Open Module")) {
                            close()
                            launchPlugin(currentInstalled)
                        }
                    } else {
                        NetworkSubmit(
                            if (isInstalling) s("正在校验并添加…", "Verifying & Adding…") else s("添加到工作台", "Add to Workspace"),
                            busy = isInstalling,
                        ) {
                            installCatalogEntry(manifest, s)
                        }
                    }
                }
            }
        }
    }

    @Composable
    fun page(list: LazyListState): PocketPage {
        DisposableEffect(manager) {
            manager.addListener(listener)
            refresh()
            onDispose { manager.removeListener(listener) }
        }
        revision
        PocketThemeState.revision
        val s = workspaceStrings()
        val colors = LocalGlassColors.current
        val dark = colors.isDark
        val warm = AppAppearance.warm()
        val haptics = LocalHapticFeedback.current

        val local = remember(revision) { manager.snapshot() }
        val installed = local.installed
        val cards by produceState(emptyMap<String,PluginCardUi>(), local) {
            value = withContext(Dispatchers.Default) { installed.associate { it.manifest.id to it.card() } }
        }
        val indexById = remember(installed) { installed.mapIndexed { index, p -> p.manifest.id to index }.toMap() }
        val installedById = remember(installed) { installed.associateBy { it.manifest.id } }
        val bentoRows = remember(installed) { PluginStore.packBentoRows(installed) }
        val header = local.header
        val catalog = remember(revision) { manager.catalog() }

        // Keep live timer countdown ticking cleanly whenever any timer widget is running
        val anyTimerRunning = timerRunning.values.any { it }
        LaunchedEffect(anyTimerRunning) {
            while (timerRunning.values.any { it }) {
                delay(1000L)
                val activeIds = timerRunning.filterValues { it }.keys.toList()
                activeIds.forEach { tid ->
                    val cur = ((deadlines.getOrDefault(tid,0L) - android.os.SystemClock.elapsedRealtime() + 999) / 1000).toInt()
                    if (cur > 0) {
                        timerSeconds[tid] = cur
                    } else {
                        timerSeconds[tid] = 0
                        timerRunning[tid] = false
                    }
                }
            }
        }

        val filteredCatalog = remember(catalog, marketCategory) {
            when (marketCategory) {
                PluginManifest.CAT_DOWNLOAD -> catalog.plugins.filter { it.category == PluginManifest.CAT_DOWNLOAD }
                PluginManifest.CAT_WIDGET -> catalog.plugins.filter {
                    it.category == PluginManifest.CAT_WIDGET || it.category == PluginManifest.CAT_PRODUCTIVITY
                }
                else -> catalog.plugins
            }
        }

        // Single screen-level hoisted GlasmioMenu (0 per-row menus!)
        var activeMenuPlugin by remember { mutableStateOf<PluginStore.InstalledPlugin?>(null) }
        var lastMenuPlugin by remember { mutableStateOf<PluginStore.InstalledPlugin?>(null) }
        var menuAnchorBounds by remember { mutableStateOf<Rect?>(null) }

        BackHandler(editMode) { editMode = false }

        // Keep top header consistently anchored at scroll=0 when entering Edit Mode
        LaunchedEffect(editMode) {
            if (editMode) list.scrollToItem(0)
        }

        val workspaceTitle = header.title.ifBlank { s("工作台", "Workspace") }
        val subtitle = if (activeTab == 0) {
            header.subtitle.ifBlank {
                if (installed.isEmpty()) s("0 预装 · 按需下载", "0 preinstalled · On demand")
                else s("已拼装 ${installed.size} 个模块 · 自由调节大小与配色", "${installed.size} modules · Bento canvas")
            }
        } else {
            s("轻量化 .pcplugin 模块 · 0 预装按需获取", "Lightweight .pcplugin modules · 0 preinstalled")
        }

        val actions = if (editMode) {
            val doneLabel = s("完成", "Done")
            listOf(GlasmioHeaderAction("done", doneLabel, doneLabel, { editMode = false }) {
                Text(doneLabel, style = IosTypography.headline, maxLines = 1)
            })
        } else buildList {
            add(headerIcon("plus", s("新建 / 导入自定义模块", "New / Import Custom Module")) {
                CustomPluginImportSheet.show(host) {
                    activeTab = 0
                    revision++
                }
            })
            if (activeTab == 0 && installed.isNotEmpty()) {
                add(headerIcon("slider.horizontal.3", s("编辑桌面布局", "Edit Desktop Layout")) {
                    editMode = true
                })
            }
        }

        val spec = PocketPage(
            host = host,
            page = AppHub.EXTENSIONS,
            title = workspaceTitle,
            subtitle = subtitle,
            actions = actions,
            refreshing = refreshing,
            onRefresh = {
                refreshing = true
                clipboardSnippet = readClipboardText(host).trim()
                manager.refreshCatalog(true, -1) { refreshing = false }
            },
            listState = list,
        ) { wide ->
            // Dual-tab segmented control: 工作台 | 组件市场
            item("extTabs", contentType = "extTabs") {
                PocketSegmentedControl(
                    items = listOf(
                        0 to s("工作台", "Workspace"),
                        1 to s("组件市场", "Marketplace"),
                    ),
                    selected = activeTab,
                    onSelected = { next ->
                        activeTab = next
                        if (next != 0) editMode = false
                        notice = ""
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (notice.isNotBlank()) {
                item("extNotice", contentType = "notice") {
                    Text(
                        notice,
                        style = PocketType.rowSubtitle,
                        color = if (noticeError) colors.destructive else colors.secondaryContent,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                }
            }

            if (activeTab == 0) {
                // TAB 1: 自由拼装 Bento 桌面工作台
                if (installed.isEmpty()) {
                    item("extEmpty", contentType = "empty") {
                        BentoEmptyBlueprint(
                            s = s,
                            onBrowseMarket = { activeTab = 1 },
                            onCustomCreate = {
                                CustomPluginImportSheet.show(host) {
                                    activeTab = 0
                                    revision++
                                }
                            },
                        )
                    }
                } else {
                    if (editMode) {
                        item("editBanner", contentType = "editBanner") {
                            val linkAccent = pluginInteractiveAccent()
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(ContinuousRoundedRectangle(16.dp))
                                    .background(if (dark) Color(0xFF1B2B40) else if (warm) Color(0xFFEFE3D4) else Color(0xFFE8F1FD))
                                    .padding(horizontal = 13.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                SfIcon("slider.horizontal.3", null, size = 15.dp, tint = linkAccent)
                                Text(
                                    s("编辑桌面布局", "Edit Desktop Layout"),
                                    style = PocketType.rowTitle.copy(fontSize = 14.sp),
                                    color = colors.content,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                PluginTonalActionPill(s("重命名空间", "Rename"), "pencil", accent = true) {
                                    showRenameWorkspaceSheet()
                                }
                            }
                        }
                    }

                    // Flattened 2-column Bento rows rendered smoothly inside LazyColumn
                    items(bentoRows, key = { it.rowKey }, contentType = { if (it.isPair) "bentoPair" else "bentoFull" }) { row ->
                        if (row.isPair) {
                            val leftIdx = indexById.getValue(row.primary.manifest.id)
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Box(Modifier.weight(1f)) {
                                    BentoWidgetHost(
                                        s = s,
                                        plugin = cards[row.primary.manifest.id] ?: return@items,
                                        editMode = editMode,
                                        canMovePrev = leftIdx > 0,
                                        canMoveNext = leftIdx in 0 until installed.lastIndex,
                                        onOpenMenu = { bounds ->
                                            activeMenuPlugin = row.primary
                                            lastMenuPlugin = row.primary
                                            menuAnchorBounds = bounds
                                        },
                                    )
                                }
                                if (row.secondary != null) {
                                    val rightPlugin = row.secondary
                                    val rightIdx = indexById.getValue(rightPlugin.manifest.id)
                                    Box(Modifier.weight(1f)) {
                                        BentoWidgetHost(
                                            s = s,
                                            plugin = cards[rightPlugin.manifest.id] ?: return@items,
                                            editMode = editMode,
                                            canMovePrev = rightIdx > 0,
                                            canMoveNext = rightIdx in 0 until installed.lastIndex,
                                            onOpenMenu = { bounds ->
                                                activeMenuPlugin = rightPlugin
                                                lastMenuPlugin = rightPlugin
                                                menuAnchorBounds = bounds
                                            },
                                        )
                                    }
                                } else {
                                    Box(Modifier.weight(1f)) {
                                        if (!editMode) {
                                            DashedAddModuleSlot(s) { activeTab = 1 }
                                        } else {
                                            Spacer(Modifier.height(206.dp))
                                        }
                                    }
                                }
                            }
                        } else {
                            val idx = indexById.getValue(row.primary.manifest.id)
                            BentoWidgetHost(
                                s = s,
                                plugin = cards[row.primary.manifest.id] ?: return@items,
                                editMode = editMode,
                                canMovePrev = idx > 0,
                                canMoveNext = idx in 0 until installed.lastIndex,
                                onOpenMenu = { bounds ->
                                    activeMenuPlugin = row.primary
                                    lastMenuPlugin = row.primary
                                    menuAnchorBounds = bounds
                                },
                            )
                        }
                    }

                    if (editMode) {
                        item("finishEdit", contentType = "finishEdit") {
                            Box(Modifier.padding(top = 4.dp)) {
                                NetworkSubmit(s("完成桌面编辑", "Done Editing")) { editMode = false }
                            }
                        }
                    } else {
                        item("canvasFooter", contentType = "footer") {
                            val linkAccent = pluginInteractiveAccent()
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Row(
                                    Modifier
                                        .weight(1f)
                                        .clip(ContinuousRoundedRectangle(16.dp))
                                        .background(colors.elevatedBackground)
                                        .pocketReduceBorder(ContinuousRoundedRectangle(16.dp))
                                        .clickable(role = Role.Button) { activeTab = 1 }
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    SfIcon("square.grid.2x2", null, size = 16.dp, tint = linkAccent)
                                    Text(
                                        s("添加官方模块", "Add Module"),
                                        style = PocketType.rowTitle.copy(fontSize = 13.5.sp),
                                        color = colors.content,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Row(
                                    Modifier
                                        .weight(1f)
                                        .clip(ContinuousRoundedRectangle(16.dp))
                                        .background(colors.elevatedBackground)
                                        .pocketReduceBorder(ContinuousRoundedRectangle(16.dp))
                                        .clickable(role = Role.Button) {
                                            CustomPluginImportSheet.show(host) {
                                                activeTab = 0
                                                revision++
                                            }
                                        }
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    SfIcon("plus", null, size = 16.dp, tint = linkAccent)
                                    Text(
                                        s("自定义卡片", "Custom Card"),
                                        style = PocketType.rowTitle.copy(fontSize = 13.5.sp),
                                        color = colors.content,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                // TAB 2: 组件市场
                item("marketFilters", contentType = "marketFilters") {
                    val (activeBg, activeInk) = pocketPrimaryCtaColors()
                    val inactiveBg = if (dark) Color(0xFF252529) else colors.elevatedBackground
                    val borderStroke = if (dark) Color(0xFF3A3A40) else colors.subtleStroke.copy(alpha = 0.6f)
                    val rowMod = if (!wide) {
                        Modifier.fillMaxWidth().extFullBleedHorizontal(16.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp)
                    } else {
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    }
                    Row(rowMod, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        listOf(
                            "" to s("全部 (${catalog.plugins.size})", "All (${catalog.plugins.size})"),
                            PluginManifest.CAT_DOWNLOAD to s("下载插件", "Downloaders"),
                            PluginManifest.CAT_WIDGET to s("效率小组件", "Widgets"),
                        ).forEach { (cat, label) ->
                            val selectedCat = marketCategory == cat
                            Box(
                                Modifier
                                    .height(34.dp)
                                    .clip(CircleShape)
                                    .background(if (selectedCat) activeBg else inactiveBg)
                                    .then(if (!selectedCat) Modifier.border(0.75.dp, borderStroke, CircleShape) else Modifier)
                                    .clickable(role = Role.Tab) {
                                        if (!selectedCat) {
                                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                            marketCategory = cat
                                        }
                                    }
                                    .semantics { selected = selectedCat }
                                    .padding(horizontal = 14.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    label,
                                    fontSize = 13.sp,
                                    fontWeight = if (selectedCat) FontWeight.SemiBold else FontWeight.Medium,
                                    color = if (selectedCat) activeInk else colors.content,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }

                itemsIndexed(filteredCatalog, key = { _, entry -> "cat:" + entry.id }, contentType = { _, _ -> "catalogPlugin" }) { _, entry ->
                    val inst = installedById[entry.id]
                    MarketplacePluginCard(
                        s = s,
                        entry = entry.ui(),
                        installed = inst != null,
                        installing = installingId == entry.id,
                        onCardClick = { showPluginDetails(entry, inst) },
                        onInstall = { installCatalogEntry(entry, s) },
                        onOpen = {
                            if (inst != null) {
                                activeTab = 0
                                if (inst.manifest.kind == PluginManifest.KIND_CLOUD_DRIVE ||
                                    inst.manifest.kind == PluginManifest.KIND_VIDEO_DOWNLOADER) {
                                    launchPlugin(inst)
                                }
                            }
                        },
                    )
                }

                item("marketSecurityNote", contentType = "marketNote") {
                    Text(
                        s(
                            "所有官方模块均为轻量化 JSON 清单包（< 4 KB），默认 0 预装，下载时强制校验 SHA-256，与浏览器环境完全解耦。",
                            "Official modules are lightweight JSON manifests (< 4 KB), 0 preinstalled, verified via SHA-256, and decoupled from the Browser.",
                        ),
                        style = PocketType.rowSubtitle,
                        color = colors.secondaryContent,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                    )
                }
            }
        }

        // Single screen-level hoisted GlasmioMenu for widget quick actions
        val menuPlugin = activeMenuPlugin ?: lastMenuPlugin
        if (menuPlugin != null) {
            GlasmioMenu(
                expanded = activeMenuPlugin != null,
                onExpandedChange = { open -> if (!open) activeMenuPlugin = null },
                itemCount = 3,
                externalAnchorBounds = menuAnchorBounds,
                keepAnchorVisible = true,
                morphFromAnchor = false,
                menuWidth = 186.dp,
                expandFromAnchor = Alignment.End,
                anchor = {},
            ) { backdrop, close ->
                GlasmioMenuItem(
                    s("自定义尺寸与外观", "Customize Widget"),
                    {
                        close()
                        showWidgetCustomizeSheet(menuPlugin)
                    },
                    systemName = "paintpalette",
                    backdrop = backdrop,
                )
                GlasmioMenuItem(
                    s("模块详情与校验", "Details & SHA-256"),
                    {
                        close()
                        showPluginDetails(menuPlugin.manifest, menuPlugin)
                    },
                    systemName = "info.circle",
                    backdrop = backdrop,
                )
                GlasmioMenuItem(
                    s("移除模块", "Remove"),
                    {
                        close()
                        confirmUninstall(menuPlugin, s)
                    },
                    destructive = true,
                    systemName = "trash",
                    backdrop = backdrop,
                )
            }
        }

        return spec
    }

    @Composable
    private fun BentoEmptyBlueprint(
        s: WorkspaceStrings,
        onBrowseMarket: () -> Unit,
        onCustomCreate: () -> Unit,
    ) {
        val colors = LocalGlassColors.current
        val dark = colors.isDark
        val warm = AppAppearance.warm()
        val dashColor = when {
            dark -> Color(0xFF4A4A54)
            warm -> Color(0xFFC5B49D)
            else -> Color(0xFFBCC3CE)
        }
        val slotFill = when {
            dark -> Color(0xFF222228).copy(alpha = 0.72f)
            warm -> Color(0xFFF6EFE2).copy(alpha = 0.85f)
            else -> Color(0xFFF5F7FB).copy(alpha = 0.90f)
        }
        val ghostInk = colors.tertiaryContent

        Column(
            Modifier
                .fillMaxWidth()
                .padding(top = 24.dp, bottom = 24.dp, start = 8.dp, end = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Bento Dashed Widget Blueprint Preview (1x1 + 1x1 over 2x1)
            Column(
                Modifier.widthIn(max = 276.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    DashedBlueprintBox(
                        modifier = Modifier.weight(1f).height(94.dp),
                        fill = slotFill,
                        dashColor = dashColor,
                    ) {
                        Column(
                            Modifier.fillMaxSize().padding(12.dp),
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            SfIcon("checklist", null, size = 18.dp, tint = colors.accent.copy(alpha = 0.78f))
                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Box(Modifier.fillMaxWidth(0.75f).height(5.dp).clip(CircleShape).background(ghostInk.copy(alpha = 0.35f)))
                                Box(Modifier.fillMaxWidth(0.50f).height(5.dp).clip(CircleShape).background(ghostInk.copy(alpha = 0.22f)))
                            }
                        }
                    }
                    DashedBlueprintBox(
                        modifier = Modifier.weight(1f).height(94.dp),
                        fill = slotFill,
                        dashColor = dashColor,
                    ) {
                        Column(
                            Modifier.fillMaxSize().padding(12.dp),
                            verticalArrangement = Arrangement.SpaceBetween,
                        ) {
                            SfIcon("timer", null, size = 18.dp, tint = Color(0xFF1E7A45).let { accentInkForSurface(it, dark) }.copy(alpha = 0.82f))
                            Text(
                                "25:00",
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                color = ghostInk.copy(alpha = 0.65f),
                            )
                        }
                    }
                }
                DashedBlueprintBox(
                    modifier = Modifier.fillMaxWidth().height(72.dp).clickable(role = Role.Button, onClick = onBrowseMarket),
                    fill = slotFill,
                    dashColor = dashColor,
                ) {
                    Row(
                        Modifier.fillMaxSize().padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                    ) {
                        Box(
                            Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(colors.accent.copy(alpha = if (dark) 0.26f else 0.14f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            SfIcon("plus", null, size = 15.dp, tint = colors.accent)
                        }
                        Text(
                            s("按需拼装下载插件与桌面小组件", "Assemble plugins & desktop widgets"),
                            style = PocketType.rowSubtitle.copy(fontWeight = FontWeight.Medium),
                            color = colors.secondaryContent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Spacer(Modifier.height(2.dp))
            Text(
                s("自由拼装你的个人工作台", "Craft Your Personal Workspace"),
                style = IosTypography.title3.copy(fontWeight = FontWeight.SemiBold),
                color = colors.content,
                textAlign = TextAlign.Center,
            )
            Text(
                s(
                    "0 预装按需获取 · 支持 1×1 / 2×1 / 2×2 自由变形、\n自定义配色图标与实时交互小组件",
                    "0 preinstalled · Morph freely across 1x1 / 2x1 / 2x2,\ncustomize colors & icons, and run live widgets.",
                ),
                style = PocketType.rowSubtitle.copy(fontSize = 13.5.sp, lineHeight = 19.sp),
                color = colors.secondaryContent,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 310.dp),
            )
            Spacer(Modifier.height(2.dp))
            Box(Modifier.widthIn(max = 264.dp).fillMaxWidth()) {
                NetworkSubmit(s("去组件市场添加", "Browse Marketplace"), action = onBrowseMarket)
            }
            val secBg = when {
                dark -> Color(0xFF28282E)
                warm -> Color(0xFFEFE8DC)
                else -> Color(0xFFECECF2)
            }
            Box(
                Modifier
                    .widthIn(max = 264.dp)
                    .fillMaxWidth()
                    .height(44.dp)
                    .clip(CircleShape)
                    .background(secBg)
                    .clickable(role = Role.Button, onClick = onCustomCreate),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    s("自定义新建模块", "Create Custom Module"),
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.content,
                    maxLines = 1,
                )
            }
        }
    }

    @Composable
    private fun DashedBlueprintBox(
        modifier: Modifier,
        fill: Color,
        dashColor: Color,
        content: @Composable BoxScope.() -> Unit,
    ) {
        val radius = 18.dp
        Box(modifier.clip(ContinuousRoundedRectangle(radius)).background(fill)) {
            Canvas(Modifier.matchParentSize()) {
                val strokePx = 1.25.dp.toPx()
                val inset = strokePx / 2f
                drawRoundRect(
                    color = dashColor,
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - strokePx, size.height - strokePx),
                    cornerRadius = CornerRadius(radius.toPx(), radius.toPx()),
                    style = Stroke(
                        width = strokePx,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f), 0f),
                    ),
                )
            }
            content()
        }
    }

    @Composable
    private fun DashedAddModuleSlot(s: WorkspaceStrings, onClick: () -> Unit) {
        val colors = LocalGlassColors.current
        val dark = colors.isDark
        val warm = AppAppearance.warm()
        val dashColor = when {
            dark -> Color(0xFF45454F)
            warm -> Color(0xFFC5B49D)
            else -> Color(0xFFC2C8D2)
        }
        val fill = when {
            dark -> Color(0xFF1F1F24).copy(alpha = 0.65f)
            warm -> Color(0xFFF6EFE2).copy(alpha = 0.72f)
            else -> Color(0xFFF6F7FA).copy(alpha = 0.85f)
        }
        DashedBlueprintBox(
            modifier = Modifier
                .fillMaxWidth()
                .height(164.dp)
                .clickable(role = Role.Button, onClick = onClick),
            fill = fill,
            dashColor = dashColor,
        ) {
            Column(
                Modifier.fillMaxSize().padding(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
            ) {
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(colors.accent.copy(alpha = if (dark) 0.22f else 0.11f)),
                    contentAlignment = Alignment.Center,
                ) {
                    SfIcon("plus", null, size = 18.dp, tint = colors.accent)
                }
                Text(
                    s("添加模块", "Add Module"),
                    style = PocketType.rowSubtitle.copy(fontWeight = FontWeight.Medium),
                    color = colors.secondaryContent,
                    maxLines = 1,
                )
            }
        }
    }

    @Composable
    private fun BentoWidgetHost(
        s: WorkspaceStrings,
        plugin: PluginCardUi,
        editMode: Boolean,
        canMovePrev: Boolean,
        canMoveNext: Boolean,
        onOpenMenu: (Rect?) -> Unit,
    ) {
        val size = plugin.effectiveWidgetSize()
        if (size == PluginManifest.SIZE_DIVIDER || plugin.manifest.kind == PluginManifest.KIND_WIDGET_DIVIDER) {
            BentoDividerWidget(
                s = s,
                plugin = plugin,
                editMode = editMode,
                canMovePrev = canMovePrev,
                canMoveNext = canMoveNext,
            )
            return
        }

        val colors = LocalGlassColors.current
        val dark = colors.isDark
        val haptics = LocalHapticFeedback.current
        val baseAccent = parseAccentColor(plugin.effectiveAccentHex(), colors.accent)
        val accentInk = accentInkForSurface(baseAccent, dark)
        val coordsHolder = remember { Anchor() }
        val isSquare = size == PluginManifest.SIZE_1X1
        val isBanner = size == PluginManifest.SIZE_2X1

        val cardModifier = Modifier
            .fillMaxWidth()
            .then(
                when {
                    isSquare && editMode -> Modifier.height(206.dp)
                    isSquare -> Modifier.height(164.dp)
                    isBanner && editMode -> Modifier.defaultMinSize(minHeight = 136.dp)
                    isBanner -> Modifier.defaultMinSize(minHeight = 92.dp)
                    editMode -> Modifier.defaultMinSize(minHeight = 230.dp)
                    else -> Modifier.defaultMinSize(minHeight = 186.dp)
                }
            )
            .clip(BENTO_CARD_SHAPE)
            .background(colors.elevatedBackground)
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        baseAccent.copy(alpha = if (dark) 0.16f else 0.065f),
                        Color.Transparent,
                    ),
                    start = Offset(0f, 0f),
                    end = Offset(420f, 360f),
                )
            )
            .pocketReduceBorder(BENTO_CARD_SHAPE)
            .then(
                if (!editMode && plugin.manifest.kind != PluginManifest.KIND_WIDGET_TIMER) {
                    Modifier.clickable { launchPlugin(plugin) }
                } else Modifier
            )

        Box(cardModifier) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .then(if (isSquare) Modifier.fillMaxHeight() else Modifier)
                    .padding(
                        horizontal = if (isSquare && editMode) 12.dp else 14.dp,
                        vertical = if (isSquare && editMode) 12.dp else 13.dp,
                    ),
                verticalArrangement = if (isSquare) Arrangement.SpaceBetween else Arrangement.spacedBy(10.dp),
            ) {
                // Main widget content area
                Box(
                    if (isSquare) Modifier.weight(1f).fillMaxWidth().padding(bottom = if (editMode) 8.dp else 0.dp)
                    else Modifier.fillMaxWidth()
                ) {
                    when (plugin.manifest.kind) {
                        PluginManifest.KIND_CLOUD_DRIVE -> CloudDriveWidgetBody(
                            s = s,
                            plugin = plugin,
                            size = size,
                            baseAccent = baseAccent,
                            accentInk = accentInk,
                            editMode = editMode,
                            coordsHolder = coordsHolder,
                            onOpenMenu = onOpenMenu,
                        )
                        PluginManifest.KIND_VIDEO_DOWNLOADER -> VideoDownloaderWidgetBody(
                            s = s,
                            plugin = plugin,
                            size = size,
                            baseAccent = baseAccent,
                            accentInk = accentInk,
                            editMode = editMode,
                            coordsHolder = coordsHolder,
                            onOpenMenu = onOpenMenu,
                        )
                        PluginManifest.KIND_AI_QUOTA -> QuotaWidgetBody(
                            s, plugin, size, baseAccent, accentInk, editMode, coordsHolder, onOpenMenu,
                        )
                        PluginManifest.KIND_PC_REMOTE_DESKTOP -> PcRemoteDesktopWidgetBody(
                            s, plugin, size, baseAccent, accentInk, editMode, coordsHolder, onOpenMenu,
                        )
                        PluginManifest.KIND_PC_REMOTE_TRANSFER -> PcRemoteTransferWidgetBody(
                            s = s,
                            plugin = plugin,
                            size = size,
                            baseAccent = baseAccent,
                            accentInk = accentInk,
                            editMode = editMode,
                            coordsHolder = coordsHolder,
                            onOpenMenu = onOpenMenu,
                        )
                        PluginManifest.KIND_WIDGET_MEMO -> MemoWidgetBody(
                            s = s,
                            plugin = plugin,
                            size = size,
                            baseAccent = baseAccent,
                            accentInk = accentInk,
                            editMode = editMode,
                            coordsHolder = coordsHolder,
                            onOpenMenu = onOpenMenu,
                        )
                        PluginManifest.KIND_WIDGET_TIMER -> TimerWidgetBody(
                            s = s,
                            plugin = plugin,
                            size = size,
                            baseAccent = baseAccent,
                            accentInk = accentInk,
                            editMode = editMode,
                            coordsHolder = coordsHolder,
                            onOpenMenu = onOpenMenu,
                        )
                        PluginManifest.KIND_WIDGET_CLIPBOARD -> ClipboardWidgetBody(
                            s = s,
                            plugin = plugin,
                            size = size,
                            baseAccent = baseAccent,
                            accentInk = accentInk,
                            editMode = editMode,
                            coordsHolder = coordsHolder,
                            onOpenMenu = onOpenMenu,
                        )
                        else -> CustomCardWidgetBody(
                            s = s,
                            plugin = plugin,
                            size = size,
                            baseAccent = baseAccent,
                            accentInk = accentInk,
                            editMode = editMode,
                            coordsHolder = coordsHolder,
                            onOpenMenu = onOpenMenu,
                        )
                    }
                }

                // Compact Edit Mode Control Strip inside card bottom
                if (editMode) {
                    BentoEditControlStrip(
                        s = s,
                        currentSize = size,
                        compact = isSquare,
                        canMovePrev = canMovePrev,
                        canMoveNext = canMoveNext,
                        onResize = { nextSize ->
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            manager.updateAppearance(plugin.manifest.id, null, nextSize, null, null, null)
                        },
                        onMove = { delta ->
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            manager.move(plugin.manifest.id, delta, null)
                        },
                        onCustomize = { showWidgetCustomizeSheet(plugin) },
                    )
                }
            }

            // Soft-red top-right remove badge in edit mode
            if (editMode) {
                val removeDesc = s("移除 ${plugin.displayTitle(s.english)}", "Remove ${plugin.displayTitle(s.english)}")
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 7.dp, end = 7.dp)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFDC2626))
                        .clickable(role = Role.Button) {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            confirmUninstall(plugin, s)
                        }
                        .semantics { contentDescription = removeDesc },
                    contentAlignment = Alignment.Center,
                ) {
                    SfIcon("minus", null, size = 11.dp, tint = Color.White)
                }
            }
        }
    }

    @Composable
    private fun WidgetTopBar(
        plugin: PluginCardUi,
        title: String,
        subtitle: String?,
        baseAccent: Color,
        accentInk: Color,
        compact: Boolean,
        editMode: Boolean,
        coordsHolder: Anchor,
        onOpenMenu: (Rect?) -> Unit,
        trailing: (@Composable () -> Unit)? = null,
    ) {
        val colors = LocalGlassColors.current
        val dark = colors.isDark
        val haptics = LocalHapticFeedback.current
        val iconBoxSize = when {
            compact && editMode -> 30.dp
            compact -> 34.dp
            else -> 40.dp
        }
        Row(
            Modifier.fillMaxWidth().padding(end = if (editMode) (if (compact) 22.dp else 28.dp) else 0.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (compact && editMode) 7.dp else if (compact) 8.dp else 10.dp),
        ) {
            Box(
                Modifier
                    .size(iconBoxSize)
                    .clip(BENTO_EMBLEM_SHAPE)
                    .background(baseAccent.copy(alpha = if (dark) 0.24f else 0.13f)),
                contentAlignment = Alignment.Center,
            ) {
                SfIcon(plugin.effectiveIconSymbol(), null, size = if (compact && editMode) 15.dp else if (compact) 17.dp else 20.dp, tint = accentInk)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    title,
                    style = PocketType.rowTitle.copy(
                        fontSize = if (compact && editMode) 13.5.sp else if (compact) 14.sp else 15.5.sp,
                        lineHeight = if (compact) 17.5.sp else 20.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = colors.content,
                    maxLines = if (compact) 2 else 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        subtitle,
                        style = PocketType.rowSubtitle.copy(fontSize = 12.sp),
                        color = colors.secondaryContent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (!editMode) {
                if (trailing != null) {
                    trailing()
                } else if (!compact) {
                    Box(
                        Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .onGloballyPositioned { coordsHolder.coordinates = it }
                            .clickable(role = Role.Button) {
                                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                onOpenMenu(coordsHolder.coordinates?.takeIf { it.isAttached }?.boundsInWindow())
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        SfIcon("ellipsis", null, size = 14.dp, tint = colors.tertiaryContent)
                    }
                }
            }
        }
    }

    @Composable
    private fun CloudDriveWidgetBody(
        s: WorkspaceStrings,
        plugin: PluginCardUi,
        size: String,
        baseAccent: Color,
        accentInk: Color,
        editMode: Boolean,
        coordsHolder: Anchor,
        onOpenMenu: (Rect?) -> Unit,
    ) {
        val colors = LocalGlassColors.current
        val dark = colors.isDark
        val title = plugin.displayTitle(s.english)
        when (size) {
            PluginManifest.SIZE_1X1 -> {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                    WidgetTopBar(plugin, title, null, baseAccent, accentInk, true, editMode, coordsHolder, onOpenMenu)
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            WidgetTagPill(s("蓝奏·123", "Lanzou"))
                            WidgetTagPill(s("夸克·直链", "Direct"))
                        }
                        if (!editMode) {
                            Text(
                                s("多网盘直存下载中心", "Save to Downloads"),
                                style = PocketType.rowSubtitle.copy(fontSize = 11.5.sp),
                                color = colors.secondaryContent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (!editMode) {
                        WidgetFullWidthActionPill(s("粘贴解析", "Paste & Parse"), "magnifyingglass", baseAccent)
                    }
                }
            }
            PluginManifest.SIZE_2X1 -> {
                WidgetTopBar(
                    plugin = plugin,
                    title = title,
                    subtitle = s("蓝奏云 · 123云盘 · 多网盘口令直存下载中心", "Lanzou · 123Pan · Multi-drive to Downloads"),
                    baseAccent = baseAccent,
                    accentInk = accentInk,
                    compact = false,
                    editMode = editMode,
                    coordsHolder = coordsHolder,
                    onOpenMenu = onOpenMenu,
                    trailing = { WidgetMiniChip(s("解析", "Open"), baseAccent, accentInk, dark) },
                )
            }
            else -> {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    WidgetTopBar(
                        plugin = plugin,
                        title = title,
                        subtitle = s("手机直连或可选环境代理 · 直存下载中心", "Direct or space proxy · Saves to Downloads"),
                        baseAccent = baseAccent,
                        accentInk = accentInk,
                        compact = false,
                        editMode = editMode,
                        coordsHolder = coordsHolder,
                        onOpenMenu = onOpenMenu,
                    )
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf(
                            s("蓝奏云", "Lanzou"),
                            s("123云盘", "123Pan"),
                            s("夸克 / 百度", "Quark / Baidu"),
                            s("HTTP 直链", "Direct"),
                        ).forEach { tag ->
                            Text(
                                tag,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = colors.secondaryContent,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(pocketInputWellFill(colors))
                                    .padding(horizontal = 9.dp, vertical = 4.dp),
                                maxLines = 1,
                            )
                        }
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(BENTO_SUB_PILL_SHAPE)
                            .background(pocketInputWellFill(colors))
                            .border(0.75.dp, pocketControlBorder(colors).copy(alpha = 0.65f), BENTO_SUB_PILL_SHAPE)
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            SfIcon("magnifyingglass", null, size = 14.dp, tint = colors.tertiaryContent)
                            Text(
                                s("粘贴网盘分享口令或直链…", "Paste share link or code…"),
                                style = PocketType.rowSubtitle,
                                color = colors.secondaryContent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        WidgetMiniChip(s("解析", "Parse"), baseAccent, accentInk, dark)
                    }
                }
            }
        }
    }

    @Composable
    private fun VideoDownloaderWidgetBody(
        s: WorkspaceStrings,
        plugin: PluginCardUi,
        size: String,
        baseAccent: Color,
        accentInk: Color,
        editMode: Boolean,
        coordsHolder: Anchor,
        onOpenMenu: (Rect?) -> Unit,
    ) {
        val colors = LocalGlassColors.current
        val dark = colors.isDark
        val title = plugin.displayTitle(s.english)
        when (size) {
            PluginManifest.SIZE_1X1 -> {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                    WidgetTopBar(plugin, title, null, baseAccent, accentInk, true, editMode, coordsHolder, onOpenMenu)
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            WidgetTagPill(s("B站·抖音", "Bilibili"))
                            WidgetTagPill(s("小红书·HLS", "HLS"))
                        }
                        if (!editMode) {
                            Text(
                                s("原生 MediaMuxer 合流", "Native MP4 remux"),
                                style = PocketType.rowSubtitle.copy(fontSize = 11.5.sp),
                                color = colors.secondaryContent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    if (!editMode) {
                        WidgetFullWidthActionPill(s("粘贴解析", "Paste & Parse"), "play.fill", baseAccent)
                    }
                }
            }
            PluginManifest.SIZE_2X1 -> {
                WidgetTopBar(
                    plugin = plugin,
                    title = title,
                    subtitle = s("B站 DASH · 小红书图集 · 抖音 · 原生 MediaMuxer", "Bilibili DASH · Galleries · Native MediaMuxer"),
                    baseAccent = baseAccent,
                    accentInk = accentInk,
                    compact = false,
                    editMode = editMode,
                    coordsHolder = coordsHolder,
                    onOpenMenu = onOpenMenu,
                    trailing = { WidgetMiniChip(s("解析", "Open"), baseAccent, accentInk, dark) },
                )
            }
            else -> {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    WidgetTopBar(
                        plugin = plugin,
                        title = title,
                        subtitle = s("原生 MediaMuxer 无损合流 MP4 · 支持高清图集", "Native MediaMuxer lossless MP4 & galleries"),
                        baseAccent = baseAccent,
                        accentInk = accentInk,
                        compact = false,
                        editMode = editMode,
                        coordsHolder = coordsHolder,
                        onOpenMenu = onOpenMenu,
                    )
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf(
                            s("B站 1080P", "Bilibili 1080P"),
                            s("小红书图集", "Galleries"),
                            s("抖音无水印", "Douyin"),
                            "HLS",
                            "M4A",
                        ).forEach { tag ->
                            Text(
                                tag,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = colors.secondaryContent,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(pocketInputWellFill(colors))
                                    .padding(horizontal = 9.dp, vertical = 4.dp),
                                maxLines = 1,
                            )
                        }
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(BENTO_SUB_PILL_SHAPE)
                            .background(pocketInputWellFill(colors))
                            .border(0.75.dp, pocketControlBorder(colors).copy(alpha = 0.65f), BENTO_SUB_PILL_SHAPE)
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            SfIcon("play.rectangle.on.rectangle", null, size = 14.dp, tint = colors.tertiaryContent)
                            Text(
                                s("粘贴视频 / 图集 / .m3u8 分享口令…", "Paste video, gallery, or .m3u8 link…"),
                                style = PocketType.rowSubtitle,
                                color = colors.secondaryContent,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        WidgetMiniChip(s("解析", "Parse"), baseAccent, accentInk, dark)
                    }
                }
            }
        }
    }

    @Composable
    private fun QuotaWidgetBody(
        s: WorkspaceStrings,
        plugin: PluginCardUi,
        size: String,
        baseAccent: Color,
        accentInk: Color,
        editMode: Boolean,
        coordsHolder: Anchor,
        onOpenMenu: (Rect?) -> Unit,
    ) {
        val colors = LocalGlassColors.current
        val dark = colors.isDark
        val title = plugin.displayTitle(s.english)
        var linkRev by remember { mutableIntStateOf(0) }
        DisposableEffect(Unit) {
            val l = Runnable { linkRev++ }
            LumaLinkManager.addListener(l)
            onDispose { LumaLinkManager.removeListener(l) }
        }
        val peer = LinkSnapshots.peers.observe(host).firstOrNull()
        val node = peer?.nodeId.orEmpty()
        LaunchedEffect(node) { if (node.isNotEmpty()) LinkStream.refreshQuota(host.applicationContext, node) }
        val quota = remember(linkRev, node) { LinkStream.quota(node) }
        val compact = size == PluginManifest.SIZE_1X1
        val active = quota?.activeName?.ifBlank { null } ?: if (peer == null) "请先配对电脑" else "未设置主号"
        var now by remember(quota) { mutableLongStateOf(System.currentTimeMillis()) }
        LaunchedEffect(quota) {
            // Recompose at the next real transition rather than polling on an idle dashboard.
            val times = quota?.accounts.orEmpty().flatMap { listOf(it.providerRetryUntilMs, it.cooldownUntilMs) }
            for (deadline in times.distinct().sorted()) {
                while (deadline > now) {
                    delay((deadline - now).coerceIn(1L, 60_000L))
                    now = System.currentTimeMillis()
                }
            }
        }
        val status = quota?.let { "可用 " + it.availableAt(now) + " / " + it.accounts.size } ?: "等待连接"
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            WidgetTopBar(plugin, title, if (compact) null else active, baseAccent, accentInk,
                compact, editMode, coordsHolder, onOpenMenu, trailing = {
                    if (!compact) WidgetMiniChip(status, baseAccent, accentInk, dark)
                })
            if (compact) {
                Text(active, style = PocketType.rowSubtitle, color = colors.content, maxLines = 1, overflow = TextOverflow.Ellipsis)
                SemanticStatusPill(status, StatusTone.NEUTRAL)
            }
            if (size == PluginManifest.SIZE_2X2) {
                QuotaMeter("最低剩余额度", quota?.minimum ?: -1.0)
                if (!editMode) PocketLinkPrimaryButton("查看额度与切号", { AiQuotaRadarSheet.show(host) }, Modifier.fillMaxWidth())
            }
        }
    }

    @Composable
    private fun PcRemoteDesktopWidgetBody(
        s: WorkspaceStrings,
        plugin: PluginCardUi,
        size: String,
        baseAccent: Color,
        accentInk: Color,
        editMode: Boolean,
        coordsHolder: Anchor,
        onOpenMenu: (Rect?) -> Unit,
    ) {
        val colors = LocalGlassColors.current
        val dark = colors.isDark
        val title = plugin.displayTitle(s.english)
        var linkRev by remember { mutableIntStateOf(0) }
        DisposableEffect(Unit) {
            val l = Runnable { linkRev++ }
            LumaLinkManager.addListener(l)
            onDispose { LumaLinkManager.removeListener(l) }
        }
        val peer = LinkSnapshots.peers.observe(host).firstOrNull()
        LaunchedEffect(peer?.nodeId) {
            if (peer != null) LumaLinkManager.fetchPcControlStatus(host) { _, _, _ -> }
        }
        val result = remember(linkRev, peer) { peer?.let { LumaLinkManager.cachedWindows(it.nodeId) } }
        val status = when {
            peer == null -> s("未配对", "Unpaired")
            result == null -> s("已配对", "Paired")
            else -> s("运行 ", "Running ") + result.runningCount + " / " + result.totalCount + s(" 窗", "")
        }
        val compact = size == PluginManifest.SIZE_1X1
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(11.dp)) {
            WidgetTopBar(plugin, title, if (compact) null else peer?.name, baseAccent, accentInk,
                compact, editMode, coordsHolder, onOpenMenu, trailing = {
                    if (!compact) WidgetMiniChip(status, baseAccent, accentInk, dark)
                })
            if (compact) {
                SemanticStatusPill(status, if (result == null) StatusTone.NEUTRAL else StatusTone.POSITIVE)
                if (!editMode) WidgetFullWidthActionPill(s("极速遥控", "Control"), "desktopcomputer", baseAccent)
            } else if (size == PluginManifest.SIZE_2X2) {
                Text(s("管理窗口与代理，或连接电脑的虚拟桌面。", "Manage windows, proxies or a virtual desktop."),
                    style = PocketType.rowSubtitle, color = colors.content)
                if (!editMode) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PocketLinkPrimaryButton(s("极速遥控", "Control"), { PcRemoteDesktopSheet.show(host) }, Modifier.weight(1f))
                    PocketLinkSecondaryButton(s("虚拟屏串流", "Stream"), { PcRemoteDesktopSheet.show(host, 1) }, Modifier.weight(1f))
                }
            }
        }
    }

    @Composable
    private fun PcRemoteTransferWidgetBody(
        s: WorkspaceStrings,
        plugin: PluginCardUi,
        size: String,
        baseAccent: Color,
        accentInk: Color,
        editMode: Boolean,
        coordsHolder: Anchor,
        onOpenMenu: (Rect?) -> Unit,
    ) {
        val colors = LocalGlassColors.current
        val dark = colors.isDark
        val title = plugin.displayTitle(s.english)
        var linkRev by remember { mutableIntStateOf(0) }
        DisposableEffect(Unit) {
            val l = Runnable { linkRev++ }
            LumaLinkManager.addListener(l)
            onDispose { LumaLinkManager.removeListener(l) }
        }
        val peer = LinkSnapshots.peers.observe(host).firstOrNull()
        val tasks = remember(linkRev) { SyncedWorkbenchStore.cachedRemoteTasks() }
        val syncSummary = remember(linkRev) { SyncedWorkbenchStore.lastSyncSummary() }
        val peerLabel = peer?.name ?: s("未配对电脑", "No PC Paired")
        val statusText = when {
            peer == null -> s("点击前往配对电脑", "Tap to pair desktop")
            tasks.isNotEmpty() -> s("队列 ${tasks.size} 项 · $peerLabel", "${tasks.size} queued · $peerLabel")
            syncSummary.isNotBlank() -> syncSummary
            else -> s("已连接 $peerLabel · 待命", "Linked to $peerLabel")
        }

        when (size) {
            PluginManifest.SIZE_1X1 -> {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                    WidgetTopBar(plugin, title, null, baseAccent, accentInk, true, editMode, coordsHolder, onOpenMenu)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        SemanticStatusPill(
                            if (peer != null) s("已连接", "Linked") else s("未配对", "Unpaired"),
                            if (peer != null) StatusTone.POSITIVE else StatusTone.NEUTRAL,
                        )
                        Text(
                            statusText,
                            style = PocketType.rowSubtitle.copy(fontSize = 11.5.sp),
                            color = colors.secondaryContent,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (!editMode) {
                        WidgetFullWidthActionPill(s("代下与快传", "Transfer"), "desktopcomputer", baseAccent)
                    }
                }
            }
            PluginManifest.SIZE_2X1 -> {
                WidgetTopBar(
                    plugin = plugin,
                    title = title,
                    subtitle = statusText,
                    baseAccent = baseAccent,
                    accentInk = accentInk,
                    compact = false,
                    editMode = editMode,
                    coordsHolder = coordsHolder,
                    onOpenMenu = onOpenMenu,
                    trailing = { WidgetMiniChip(s("打开", "Open"), baseAccent, accentInk, dark) },
                )
            }
            else -> {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(11.dp)) {
                    WidgetTopBar(
                        plugin = plugin,
                        title = title,
                        subtitle = statusText,
                        baseAccent = baseAccent,
                        accentInk = accentInk,
                        compact = false,
                        editMode = editMode,
                        coordsHolder = coordsHolder,
                        onOpenMenu = onOpenMenu,
                        trailing = {
                            SemanticStatusPill(
                                if (peer != null) s("已配对", "Paired") else s("未配对", "Unpaired"),
                                if (peer != null) StatusTone.POSITIVE else StatusTone.NEUTRAL,
                            )
                        },
                    )
                    Text(
                        if (peer != null) {
                            s("支持视频/17 家网盘交给电脑代下、/lumapocket/blob/1 断点续传拉回及便签/收藏双向同步。",
                                "Offload video & 17-drive downloads, resume-pull over /lumapocket/blob/1, and sync Bento widgets.")
                        } else {
                            s("配对 Windows LumaBrowse 后，可一键交给电脑高速代下并双向同步桌面工作台。",
                                "Pair Windows LumaBrowse to offload downloads and sync your Bento workspace.")
                        },
                        style = PocketType.rowSubtitle,
                        color = colors.secondaryContent,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!editMode) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PocketLinkPrimaryButton(
                                label = s("远程代下", "Remote DL"),
                                icon = "arrow.up.circle.fill",
                                onClick = { current(plugin)?.let { PcRemoteTransferSheet.show(host, it, initialTab = 0) } },
                                modifier = Modifier.weight(1f),
                                compact = true,
                            )
                            PocketLinkSecondaryButton(
                                label = s("同步工作台", "Sync Bento"),
                                onClick = { current(plugin)?.let { PcRemoteTransferSheet.show(host, it, initialTab = 1) } },
                                modifier = Modifier.weight(1f),
                                compact = true,
                            )
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun MemoWidgetBody(
        s: WorkspaceStrings,
        plugin: PluginCardUi,
        size: String,
        baseAccent: Color,
        accentInk: Color,
        editMode: Boolean,
        coordsHolder: Anchor,
        onOpenMenu: (Rect?) -> Unit,
    ) {
        val colors = LocalGlassColors.current
        val dark = colors.isDark
        val haptics = LocalHapticFeedback.current
        val items = plugin.memo
        val openCount = remember(items) { items.count { !it.done } }
        val doneCount = items.size - openCount
        val title = plugin.displayTitle(s.english)

        fun toggleItem(itemId: String) {
            if (editMode) return
            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            val next = items.map { if (it.id == itemId) it.copy(done = !it.done) else it }
            manager.updateWidget(plugin.manifest.id, { serializeMemoItems(next) }, null)
        }

        when (size) {
            PluginManifest.SIZE_1X1 -> {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                    WidgetTopBar(plugin, title, null, baseAccent, accentInk, true, editMode, coordsHolder, onOpenMenu)
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            s("$openCount 项待办", "$openCount open"),
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = accentInk,
                            maxLines = 1,
                        )
                        val firstOpen = items.firstOrNull { !it.done }?.text ?: s("全部已完成，点此新增", "All done · Tap to add")
                        Text(
                            firstOpen,
                            style = PocketType.rowSubtitle.copy(fontSize = 12.sp),
                            color = colors.secondaryContent,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            PluginManifest.SIZE_2X1 -> {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    WidgetTopBar(
                        plugin = plugin,
                        title = title,
                        subtitle = s("$doneCount/${items.size} 已完成", "$doneCount/${items.size} done"),
                        baseAccent = baseAccent,
                        accentInk = accentInk,
                        compact = false,
                        editMode = editMode,
                        coordsHolder = coordsHolder,
                        onOpenMenu = onOpenMenu,
                        trailing = {
                            Box(
                                Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(baseAccent.copy(alpha = if (dark) 0.24f else 0.12f))
                                    .clickable(role = Role.Button) { showMemoEditorSheet(plugin) },
                                contentAlignment = Alignment.Center,
                            ) {
                                SfIcon("plus", null, size = 14.dp, tint = accentInk)
                            }
                        },
                    )
                    items.take(2).forEach { item ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(ContinuousRoundedRectangle(9.dp))
                                .clickable(enabled = !editMode) { toggleItem(item.id) }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            SfIcon(
                                if (item.done) "checkmark.circle.fill" else "circle",
                                null,
                                size = 17.dp,
                                tint = if (item.done) accentInk else colors.tertiaryContent,
                            )
                            Text(
                                item.text,
                                style = PocketType.rowSubtitle.copy(
                                    fontSize = 13.sp,
                                    textDecoration = if (item.done) TextDecoration.LineThrough else TextDecoration.None,
                                ),
                                color = if (item.done) colors.secondaryContent else colors.content,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            else -> {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    WidgetTopBar(
                        plugin = plugin,
                        title = title,
                        subtitle = s("$doneCount / ${items.size} 已完成 · 桌面即时勾选", "$doneCount / ${items.size} done · Tap to check"),
                        baseAccent = baseAccent,
                        accentInk = accentInk,
                        compact = false,
                        editMode = editMode,
                        coordsHolder = coordsHolder,
                        onOpenMenu = onOpenMenu,
                        trailing = {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .background(baseAccent.copy(alpha = if (dark) 0.24f else 0.13f))
                                        .clickable(role = Role.Button) { showMemoEditorSheet(plugin) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    SfIcon("plus", null, size = 14.dp, tint = accentInk)
                                }
                                Box(
                                    Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .onGloballyPositioned { coordsHolder.coordinates = it }
                                        .clickable(role = Role.Button) {
                                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                            onOpenMenu(coordsHolder.coordinates?.takeIf { it.isAttached }?.boundsInWindow())
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    SfIcon("ellipsis", null, size = 14.dp, tint = colors.tertiaryContent)
                                }
                            }
                        },
                    )
                    if (items.isEmpty()) {
                        Text(
                            s("轻点右上角 + 添加第一条待办或灵感", "Tap + to add your first note or task"),
                            style = PocketType.rowSubtitle,
                            color = colors.secondaryContent,
                            modifier = Modifier.padding(vertical = 8.dp),
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            items.take(3).forEach { item ->
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(BENTO_SUB_PILL_SHAPE)
                                        .background(pocketInputWellFill(colors))
                                        .clickable(enabled = !editMode) { toggleItem(item.id) }
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                                ) {
                                    SfIcon(
                                        if (item.done) "checkmark.circle.fill" else "circle",
                                        null,
                                        size = 18.dp,
                                        tint = if (item.done) accentInk else colors.tertiaryContent,
                                    )
                                    Text(
                                        item.text,
                                        style = PocketType.rowTitle.copy(
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.Normal,
                                            textDecoration = if (item.done) TextDecoration.LineThrough else TextDecoration.None,
                                        ),
                                        color = if (item.done) colors.secondaryContent else colors.content,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun TimerWidgetBody(
        s: WorkspaceStrings,
        plugin: PluginCardUi,
        size: String,
        baseAccent: Color,
        accentInk: Color,
        editMode: Boolean,
        coordsHolder: Anchor,
        onOpenMenu: (Rect?) -> Unit,
    ) {
        val colors = LocalGlassColors.current
        val dark = colors.isDark
        val haptics = LocalHapticFeedback.current
        val id = plugin.manifest.id
        val savedMin = plugin.minutes
        val chosenMin = timerMinutes[id] ?: savedMin
        val remaining = timerSeconds[id] ?: (chosenMin * 60)
        val running = timerRunning[id] == true
        val title = plugin.displayTitle(s.english)

        val formatted = String.format(Locale.ROOT, "%02d:%02d", remaining / 60, remaining % 60)

        fun toggleRun() {
            if (editMode) return
            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            if (remaining <= 0) timerSeconds[id] = chosenMin * 60
            if (!running) deadlines[id] = android.os.SystemClock.elapsedRealtime() + (timerSeconds[id] ?: remaining) * 1000L
            timerRunning[id] = !running
        }

        fun resetTimer(minutes: Int = chosenMin) {
            if (editMode) return
            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            timerRunning[id] = false
            timerMinutes[id] = minutes
            timerSeconds[id] = minutes * 60
            if (minutes != savedMin) {
                manager.updateWidget(id, { JSONObject().put("minutes", minutes).toString() }, null)
            }
        }

        val warm = AppAppearance.warm()
        val pillBg = accentFillForTintedPill(baseAccent, dark, warm)
        val pillInk = accentInkForTintedPill(baseAccent, dark)

        when (size) {
            PluginManifest.SIZE_1X1 -> {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                    WidgetTopBar(plugin, title, null, baseAccent, accentInk, true, editMode, coordsHolder, onOpenMenu)
                    Text(
                        formatted,
                        fontSize = if (editMode) 24.sp else 28.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (running) accentInk else colors.content,
                        style = IosTypography.title2.copy(
                            fontFamily = FontFamily.Monospace,
                            fontFeatureSettings = "tnum",
                        ),
                        maxLines = 1,
                    )
                    if (!editMode) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                Modifier
                                    .weight(1f)
                                    .height(32.dp)
                                    .clip(CircleShape)
                                    .background(if (running) baseAccent else pillBg)
                                    .clickable(role = Role.Button) { toggleRun() },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                            ) {
                                SfIcon(
                                    if (running) "pause.fill" else "play.fill",
                                    null,
                                    size = 11.dp,
                                    tint = if (running) Color.White else pillInk,
                                )
                                Text(
                                    if (running) s("暂停", "Pause") else s("开始", "Start"),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (running) Color.White else pillInk,
                                    maxLines = 1,
                                )
                            }
                            Box(
                                Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(pocketInputWellFill(colors))
                                    .clickable(role = Role.Button) { resetTimer() }
                                    .semantics { contentDescription = s("重置计时", "Reset timer") },
                                contentAlignment = Alignment.Center,
                            ) {
                                SfIcon("arrow.counterclockwise", null, size = 12.5.dp, tint = colors.secondaryContent)
                            }
                        }
                    }
                }
            }
            PluginManifest.SIZE_2X1 -> {
                Row(
                    Modifier.fillMaxWidth().padding(end = if (editMode) 28.dp else 0.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(
                            Modifier
                                .size(42.dp)
                                .clip(BENTO_EMBLEM_SHAPE)
                                .background(baseAccent.copy(alpha = if (dark) 0.24f else 0.13f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            SfIcon(plugin.effectiveIconSymbol(), null, size = 20.dp, tint = accentInk)
                        }
                        Column {
                            Text(
                                formatted,
                                fontSize = 26.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (running) accentInk else colors.content,
                                style = IosTypography.title2.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontFeatureSettings = "tnum",
                                ),
                            )
                            Text(
                                title + if (running) s(" · 专注中", " · Focusing") else "",
                                style = PocketType.rowSubtitle,
                                color = colors.secondaryContent,
                                maxLines = 1,
                            )
                        }
                    }
                    if (!editMode) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(pocketInputWellFill(colors))
                                    .clickable(role = Role.Button) { resetTimer() },
                                contentAlignment = Alignment.Center,
                            ) {
                                SfIcon("arrow.counterclockwise", null, size = 14.dp, tint = colors.secondaryContent)
                            }
                            Row(
                                Modifier
                                    .height(34.dp)
                                    .clip(CircleShape)
                                    .background(if (running) baseAccent else pillBg)
                                    .clickable(role = Role.Button) { toggleRun() }
                                    .padding(horizontal = 13.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                SfIcon(if (running) "pause.fill" else "play.fill", null, size = 12.dp, tint = if (running) Color.White else pillInk)
                                Text(
                                    if (running) s("暂停", "Pause") else s("开始", "Start"),
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (running) Color.White else pillInk,
                                )
                            }
                        }
                    }
                }
            }
            else -> {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    WidgetTopBar(
                        plugin = plugin,
                        title = title,
                        subtitle = if (running) s("专注倒计时运行中", "Focus timer running") else s("选择时长即可开始专注", "Pick duration & focus"),
                        baseAccent = baseAccent,
                        accentInk = accentInk,
                        compact = false,
                        editMode = editMode,
                        coordsHolder = coordsHolder,
                        onOpenMenu = onOpenMenu,
                    )
                    Text(
                        formatted,
                        fontSize = 40.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (running) accentInk else colors.content,
                        style = IosTypography.largeTitle.copy(
                            fontFamily = FontFamily.Monospace,
                            fontFeatureSettings = "tnum",
                        ),
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(5, 15, 25, 45).forEach { m ->
                            val picked = chosenMin == m
                            Box(
                                Modifier
                                    .weight(1f)
                                    .height(30.dp)
                                    .clip(CircleShape)
                                    .background(if (picked) pillBg else pocketInputWellFill(colors))
                                    .clickable(enabled = !editMode, role = Role.RadioButton) { resetTimer(m) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "${m}m",
                                    fontSize = 12.sp,
                                    fontWeight = if (picked) FontWeight.Bold else FontWeight.Medium,
                                    color = if (picked) pillInk else colors.secondaryContent,
                                )
                            }
                        }
                    }
                    if (!editMode) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                Modifier
                                    .weight(1f)
                                    .height(36.dp)
                                    .clip(CircleShape)
                                    .background(if (running) baseAccent else pillBg)
                                    .clickable(role = Role.Button) { toggleRun() },
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                            ) {
                                SfIcon(if (running) "pause.fill" else "play.fill", null, size = 12.dp, tint = if (running) Color.White else pillInk)
                                Text(
                                    if (running) s("暂停专注", "Pause") else s("开始专注", "Start Focus"),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (running) Color.White else pillInk,
                                )
                            }
                            PluginTonalActionPill(s("重置", "Reset"), "arrow.counterclockwise") { resetTimer() }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun ClipboardWidgetBody(
        s: WorkspaceStrings,
        plugin: PluginCardUi,
        size: String,
        baseAccent: Color,
        accentInk: Color,
        editMode: Boolean,
        coordsHolder: Anchor,
        onOpenMenu: (Rect?) -> Unit,
    ) {
        val colors = LocalGlassColors.current
        val dark = colors.isDark
        val title = plugin.displayTitle(s.english)
        val clip = clipboardSnippet
        val hasPcPeer = LinkSnapshots.peers.observe(host).isNotEmpty()
        val pcClipInbox = remember(revision) { SyncedWorkbenchStore.latestClipboardInbox() }
        val effectiveClip = clip.ifBlank { pcClipInbox?.content.orEmpty() }
        val cloudTarget = if (effectiveClip.isNotBlank() && CloudDriveResolver.looksLikeCloudShare(effectiveClip)) {
            manager.findInstalled(PluginManifest.ID_CLOUD_DRIVE)
        } else null
        val mediaTarget = if (effectiveClip.isNotBlank() && MediaLinkResolver.looksLikeMediaShare(effectiveClip)) {
            manager.findInstalled(PluginManifest.ID_VIDEO_MEDIA)
        } else null
        val preview = when {
            clip.isNotBlank() -> clip
            pcClipInbox != null -> s("来自电脑：", "From PC: ") + pcClipInbox.content
            else -> s("剪贴板暂无文本，复制链接后自动雷达识别", "Clipboard empty · Copy links to detect")
        }

        when (size) {
            PluginManifest.SIZE_1X1 -> {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                    WidgetTopBar(plugin, title, null, baseAccent, accentInk, true, editMode, coordsHolder, onOpenMenu)
                    Text(
                        preview,
                        style = PocketType.rowSubtitle.copy(fontSize = 12.sp),
                        color = colors.secondaryContent,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!editMode) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            WidgetMiniChip(s("刷新", "Scan"), baseAccent, accentInk, dark) {
                                clipboardSnippet = readClipboardText(host).trim()
                            }
                        }
                    }
                }
            }
            PluginManifest.SIZE_2X1 -> {
                WidgetTopBar(
                    plugin = plugin,
                    title = title,
                    subtitle = preview,
                    baseAccent = baseAccent,
                    accentInk = accentInk,
                    compact = false,
                    editMode = editMode,
                    coordsHolder = coordsHolder,
                    onOpenMenu = onOpenMenu,
                    trailing = {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            when {
                                cloudTarget != null -> WidgetMiniChip(s("网盘解析", "Parse"), baseAccent, accentInk, dark) {
                                    launchPlugin(cloudTarget, effectiveClip)
                                }
                                mediaTarget != null -> WidgetMiniChip(s("视频解析", "Parse"), baseAccent, accentInk, dark) {
                                    launchPlugin(mediaTarget, effectiveClip)
                                }
                                hasPcPeer && effectiveClip.isNotBlank() -> WidgetMiniChip(s("电脑代下", "PC DL"), baseAccent, accentInk, dark) {
                                    val kind = if (CloudDriveResolver.looksLikeCloudShare(effectiveClip)) "cloud" else "video"
                                    PcRemoteTransferSheet.show(host, null, initialTab = 0, initialInput = effectiveClip, initialKind = kind)
                                }
                                else -> WidgetMiniChip(s("刷新", "Scan"), baseAccent, accentInk, dark) {
                                    clipboardSnippet = readClipboardText(host).trim()
                                }
                            }
                            if (hasPcPeer && (cloudTarget != null || mediaTarget != null)) {
                                WidgetMiniChip(s("电脑代下", "PC DL"), baseAccent, accentInk, dark) {
                                    val kind = if (cloudTarget != null) "cloud" else "video"
                                    PcRemoteTransferSheet.show(host, null, initialTab = 0, initialInput = effectiveClip, initialKind = kind)
                                }
                            }
                            if (clip.isNotBlank()) {
                                Box(
                                    Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .background(pocketInputWellFill(colors))
                                        .clickable(role = Role.Button) {
                                            clearClipboardText(host)
                                            clipboardSnippet = ""
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    SfIcon("trash", null, size = 12.dp, tint = colors.secondaryContent)
                                }
                            }
                        }
                    },
                )
            }
            else -> {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    WidgetTopBar(
                        plugin = plugin,
                        title = title,
                        subtitle = s("实时剪贴板预览 · 智能识别分享链接", "Live clipboard · Smart link radar"),
                        baseAccent = baseAccent,
                        accentInk = accentInk,
                        compact = false,
                        editMode = editMode,
                        coordsHolder = coordsHolder,
                        onOpenMenu = onOpenMenu,
                    )
                    Text(
                        preview,
                        style = PocketType.rowSubtitle.copy(fontSize = 13.sp, lineHeight = 19.sp),
                        color = colors.content,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(BENTO_SUB_PILL_SHAPE)
                            .background(pocketInputWellFill(colors))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    )
                    if (!editMode) {
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            PluginTonalActionPill(s("刷新雷达", "Refresh"), "arrow.clockwise", accent = true) {
                                clipboardSnippet = readClipboardText(host).trim()
                            }
                            if (cloudTarget != null) {
                                PluginTonalActionPill(s("网盘解析", "Cloud Parse"), "icloud.and.arrow.down", accent = true) {
                                    launchPlugin(cloudTarget, effectiveClip)
                                }
                            } else if (mediaTarget != null) {
                                PluginTonalActionPill(s("视频解析", "Media Parse"), "play.rectangle.on.rectangle", accent = true) {
                                    launchPlugin(mediaTarget, effectiveClip)
                                }
                            }
                            if (hasPcPeer && effectiveClip.isNotBlank()) {
                                PocketLinkSecondaryButton(
                                    label = s("交给电脑高速代下", "Offload to PC"),
                                    onClick = {
                                        val kind = if (CloudDriveResolver.looksLikeCloudShare(effectiveClip)) "cloud" else "video"
                                        PcRemoteTransferSheet.show(host, null, initialTab = 0, initialInput = effectiveClip, initialKind = kind)
                                    },
                                    compact = true,
                                )
                            }
                            if (clip.isNotBlank()) {
                                PluginTonalActionPill(s("清空", "Clear"), "trash") {
                                    clearClipboardText(host)
                                    clipboardSnippet = ""
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun CustomCardWidgetBody(
        s: WorkspaceStrings,
        plugin: PluginCardUi,
        size: String,
        baseAccent: Color,
        accentInk: Color,
        editMode: Boolean,
        coordsHolder: Anchor,
        onOpenMenu: (Rect?) -> Unit,
    ) {
        val colors = LocalGlassColors.current
        val dark = colors.isDark
        val title = plugin.displayTitle(s.english)
        val isNote = plugin.manifest.kind == PluginManifest.KIND_WIDGET_NOTE
        val body = if (isNote) plugin.body.ifBlank { s("轻点编辑个人灵感卡片", "Tap to edit note") }
        else plugin.manifest.displayDescription(s.english).ifBlank { plugin.manifest.entryUrl }

        when (size) {
            PluginManifest.SIZE_1X1 -> {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                    WidgetTopBar(plugin, title, null, baseAccent, accentInk, true, editMode, coordsHolder, onOpenMenu)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            body,
                            style = PocketType.rowSubtitle.copy(fontSize = 12.sp),
                            color = colors.secondaryContent,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!editMode) {
                            WidgetMiniChip(if (isNote) s("编辑", "Edit") else s("打开", "Open"), baseAccent, accentInk, dark)
                        }
                    }
                }
            }
            PluginManifest.SIZE_2X1 -> {
                WidgetTopBar(
                    plugin = plugin,
                    title = title,
                    subtitle = body,
                    baseAccent = baseAccent,
                    accentInk = accentInk,
                    compact = false,
                    editMode = editMode,
                    coordsHolder = coordsHolder,
                    onOpenMenu = onOpenMenu,
                    trailing = { WidgetMiniChip(if (isNote) s("编辑", "Edit") else s("打开", "Open"), baseAccent, accentInk, dark) },
                )
            }
            else -> {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    WidgetTopBar(
                        plugin = plugin,
                        title = title,
                        subtitle = if (isNote) s("个人桌面灵感卡片", "Personal Note Card") else plugin.manifest.entryUrl,
                        baseAccent = baseAccent,
                        accentInk = accentInk,
                        compact = false,
                        editMode = editMode,
                        coordsHolder = coordsHolder,
                        onOpenMenu = onOpenMenu,
                    )
                    Text(
                        body,
                        style = PocketType.rowTitle.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Normal, lineHeight = 20.sp),
                        color = colors.content,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(BENTO_SUB_PILL_SHAPE)
                            .background(pocketInputWellFill(colors))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    )
                }
            }
        }
    }

    @Composable
    private fun BentoDividerWidget(
        s: WorkspaceStrings,
        plugin: PluginCardUi,
        editMode: Boolean,
        canMovePrev: Boolean,
        canMoveNext: Boolean,
    ) {
        val colors = LocalGlassColors.current
        val dark = colors.isDark
        val haptics = LocalHapticFeedback.current
        val baseAccent = parseAccentColor(plugin.effectiveAccentHex(), colors.accent)
        val accentInk = accentInkForSurface(baseAccent, dark)
        val title = plugin.displayTitle(s.english)

        Column(
            Modifier
                .fillMaxWidth()
                .clip(ContinuousRoundedRectangle(14.dp))
                .then(if (editMode) Modifier.background(colors.elevatedBackground).pocketReduceBorder(ContinuousRoundedRectangle(14.dp)) else Modifier)
                .clickable(role = Role.Button) { showWidgetCustomizeSheet(plugin) }
                .padding(horizontal = if (editMode) 12.dp else 4.dp, vertical = if (editMode) 10.dp else 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(Modifier.width(4.dp).height(15.dp).clip(CircleShape).background(accentInk))
                Text(
                    title,
                    style = PocketType.sectionTitle.copy(fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold),
                    color = colors.content,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Box(Modifier.weight(1f).height(0.75.dp).background(colors.separator.copy(alpha = 0.55f)))
                if (editMode) {
                    Box(
                        Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFDC2626))
                            .clickable(role = Role.Button) { confirmUninstall(plugin, s) },
                        contentAlignment = Alignment.Center,
                    ) {
                        SfIcon("minus", null, size = 11.dp, tint = Color.White)
                    }
                }
            }
            if (editMode) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    EditIconPill("arrow.left", canMovePrev) {
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        manager.move(plugin.manifest.id, -1, null)
                    }
                    EditIconPill("arrow.right", canMoveNext) {
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        manager.move(plugin.manifest.id, 1, null)
                    }
                    Spacer(Modifier.weight(1f))
                    PluginTonalActionPill(s("改标题 / 外观", "Style"), "paintpalette", accent = true) {
                        showWidgetCustomizeSheet(plugin)
                    }
                }
            }
        }
    }

    @Composable
    private fun BentoEditControlStrip(
        s: WorkspaceStrings,
        currentSize: String,
        compact: Boolean,
        canMovePrev: Boolean,
        canMoveNext: Boolean,
        onResize: (String) -> Unit,
        onMove: (Int) -> Unit,
        onCustomize: () -> Unit,
    ) {
        val colors = LocalGlassColors.current
        val dark = colors.isDark
        val warm = AppAppearance.warm()
        val (activeBg, activeInk) = pocketPrimaryCtaColors()
        val sizes = listOf(
            PluginManifest.SIZE_1X1 to "1×1",
            PluginManifest.SIZE_2X1 to "2×1",
            PluginManifest.SIZE_2X2 to "2×2",
        )
        val styleBg = when {
            dark -> Color(0xFF1A3350)
            warm -> Color(0xFFEFE2D2)
            else -> Color(0xFFE6F0FC)
        }
        val styleInk = when {
            dark -> Color(0xFF8CC8FF)
            warm -> Color(0xFF7A3E12)
            else -> Color(0xFF0052AD)
        }

        // Unified segmented size selector capsule (eliminates cramped micro-gaps in 1x1 cards)
        @Composable
        fun SizeSegmentedCapsule(modifier: Modifier = Modifier) {
            Row(
                modifier
                    .height(32.dp)
                    .clip(CircleShape)
                    .background(pocketInputWellFill(colors))
                    .padding(2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                sizes.forEach { (code, label) ->
                    val active = currentSize == code
                    Box(
                        Modifier
                            .then(if (compact) Modifier.weight(1f) else Modifier.widthIn(min = 42.dp))
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(if (active) activeBg else Color.Transparent)
                            .clickable(role = Role.RadioButton) { if (!active) onResize(code) }
                            .padding(horizontal = if (compact) 2.dp else 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            label,
                            fontSize = 11.5.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            color = if (active) activeInk else colors.secondaryContent,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        @Composable
        fun MoveAndStyleRow(modifier: Modifier = Modifier) {
            Row(
                modifier,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                EditIconPill("arrow.left", canMovePrev, size = 34.dp) { onMove(-1) }
                EditIconPill("arrow.right", canMoveNext, size = 34.dp) { onMove(1) }
                Row(
                    Modifier
                        .then(if (compact) Modifier.weight(1f) else Modifier)
                        .height(34.dp)
                        .clip(CircleShape)
                        .background(styleBg)
                        .clickable(role = Role.Button, onClick = onCustomize)
                        .padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                ) {
                    SfIcon("paintpalette", null, size = 12.5.dp, tint = styleInk)
                    Text(
                        s("外观", "Style"),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = styleInk,
                        maxLines = 1,
                    )
                }
            }
        }

        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Box(Modifier.fillMaxWidth().height(0.5.dp).background(colors.separator.copy(alpha = 0.45f)))
            if (compact) {
                SizeSegmentedCapsule(Modifier.fillMaxWidth())
                MoveAndStyleRow(Modifier.fillMaxWidth())
            } else {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SizeSegmentedCapsule()
                    MoveAndStyleRow()
                }
            }
        }
    }

    @Composable
    private fun EditIconPill(icon: String, enabled: Boolean, size: Dp = 32.dp, onClick: () -> Unit) {
        val colors = LocalGlassColors.current
        Box(
            Modifier
                .size(size)
                .clip(CircleShape)
                .background(pocketInputWellFill(colors))
                .alpha(if (enabled) 1f else 0.36f)
                .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            SfIcon(icon, null, size = 12.dp, tint = colors.content)
        }
    }

    @Composable
    private fun WidgetTagPill(label: String) {
        val colors = LocalGlassColors.current
        Text(
            label,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Medium,
            color = colors.secondaryContent,
            modifier = Modifier
                .clip(CircleShape)
                .background(pocketInputWellFill(colors))
                .padding(horizontal = 7.dp, vertical = 3.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }

    @Composable
    private fun WidgetFullWidthActionPill(
        label: String,
        icon: String,
        baseAccent: Color,
    ) {
        val colors = LocalGlassColors.current
        val dark = colors.isDark
        val warm = AppAppearance.warm()
        val bg = accentFillForTintedPill(baseAccent, dark, warm)
        val fg = accentInkForTintedPill(baseAccent, dark)
        Row(
            Modifier
                .fillMaxWidth()
                .height(32.dp)
                .clip(CircleShape)
                .background(bg),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
        ) {
            SfIcon(icon, null, size = 11.dp, tint = fg)
            Text(
                label,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = fg,
                maxLines = 1,
            )
        }
    }

    @Composable
    private fun WidgetMiniChip(
        label: String,
        baseAccent: Color,
        @Suppress("UNUSED_PARAMETER") accentInk: Color,
        dark: Boolean,
        onClick: (() -> Unit)? = null,
    ) {
        val warm = AppAppearance.warm()
        val bg = accentFillForTintedPill(baseAccent, dark, warm)
        val fg = accentInkForTintedPill(baseAccent, dark)
        Box(
            Modifier
                .height(26.dp)
                .clip(CircleShape)
                .background(bg)
                .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
                .padding(horizontal = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                label,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = fg,
                maxLines = 1,
            )
        }
    }

    @Composable
    private fun MarketplacePluginCard(
        s: WorkspaceStrings,
        entry: ManifestUi,
        installed: Boolean,
        installing: Boolean,
        onCardClick: () -> Unit,
        onInstall: () -> Unit,
        onOpen: () -> Unit,
    ) {
        val colors = LocalGlassColors.current
        val dark = colors.isDark
        val warm = AppAppearance.warm()
        val baseAccent = parseAccentColor(entry.accentHex, colors.accent)
        val accentInk = accentInkForSurface(baseAccent, dark)
        val (primaryBg, primaryInk) = pocketPrimaryCtaColors()
        val installedBg = when {
            dark -> Color(0xFF28282E)
            warm -> Color(0xFFEFE8DC)
            else -> Color(0xFFECECF2)
        }
        val catLabel = if (entry.category == PluginManifest.CAT_DOWNLOAD) s("下载插件", "Downloader") else s("效率小组件", "Widget")

        Column(
            Modifier
                .fillMaxWidth()
                .clip(PocketCardShape)
                .background(colors.elevatedBackground)
                .pocketReduceBorder(PocketCardShape)
                .clickable(onClick = onCardClick)
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(BENTO_EMBLEM_SHAPE)
                        .background(baseAccent.copy(alpha = if (dark) 0.24f else 0.12f)),
                    contentAlignment = Alignment.Center,
                ) {
                    SfIcon(entry.iconSymbol, null, size = 21.dp, tint = accentInk)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            entry.displayName(s.english),
                            style = PocketType.rowTitle.copy(fontSize = 15.5.sp),
                            color = colors.content,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        val badgeBg = accentFillForTintedPill(baseAccent, dark, warm)
                        val badgeInk = accentInkForTintedPill(baseAccent, dark)
                        Text(
                            widgetSizeLabel(entry.defaultWidgetSize, s),
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = badgeInk,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(badgeBg)
                                .padding(horizontal = 7.dp, vertical = 2.dp),
                            maxLines = 1,
                        )
                    }
                    Text(
                        "$catLabel · ${PluginManifest.formatBytes(entry.sizeBytes)} · SHA-256",
                        style = PocketType.rowSubtitle,
                        color = colors.secondaryContent,
                        maxLines = 1,
                    )
                }
                when {
                    installing -> {
                        Row(
                            Modifier
                                .height(34.dp)
                                .clip(CircleShape)
                                .background(installedBg)
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            GlasmioProgressIndicator(modifier = Modifier.size(14.dp))
                            Text(s("校验中", "Adding"), fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = colors.secondaryContent)
                        }
                    }
                    installed -> {
                        Row(
                            Modifier
                                .height(34.dp)
                                .clip(CircleShape)
                                .background(installedBg)
                                .clickable(role = Role.Button, onClick = onOpen)
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            SfIcon("checkmark", null, size = 12.dp, tint = colors.accent)
                            Text(
                                s("已添加", "Added"),
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.content,
                                maxLines = 1,
                            )
                        }
                    }
                    else -> {
                        Box(
                            Modifier
                                .height(34.dp)
                                .clip(CircleShape)
                                .background(primaryBg)
                                .clickable(role = Role.Button, onClick = onInstall)
                                .padding(horizontal = 14.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                s("添加", "Add"),
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = primaryInk,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            Text(
                entry.displayDescription(s.english),
                style = PocketType.rowSubtitle.copy(fontSize = 13.sp, lineHeight = 18.5.sp),
                color = colors.secondaryContent,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )

            if (entry.supportedSites.isNotEmpty()) {
                Text(
                    entry.supportedSites.joinToString(" · "),
                    style = IosTypography.caption1.copy(fontSize = 11.5.sp),
                    color = colors.tertiaryContent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
