package local.pocketchat

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.widget.Toast
import androidx.core.net.toUri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberCanvasBackdrop
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.glass.GlassEmphasis
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.preference.*
import io.github.neoruaa.glasmio.scaffold.GlasmioProgressIndicator
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private fun glassLevels(s: WorkspaceStrings) =
    listOf(s("通透", "Clear"), s("标准", "Standard"), s("磨砂", "Frosted"))

internal fun glassLevel(s: WorkspaceStrings) = glassLevels(s)[(AppAppearance.glassDiffusion() * 2).roundToInt()]

@Composable
private fun OpaqueDisabledSlider(
    selectedIndex: Int,
    tickCount: Int,
    title: String,
    stateLabel: String,
) {
    val colors = LocalGlassColors.current
    val warm = AppAppearance.warm()
    val dark = colors.isDark
    val (trackColor, thumbFill, thumbStroke) = when {
        warm -> Triple(Color(0xFFDFD5C5), Color(0xFFEAE0D0), Color(0xFFBCA98E))
        dark -> Triple(Color(0xFF48484A), Color(0xFF5A5A5E), Color(0xFF8E8E93))
        else -> Triple(Color(0xFFD1D1D6), Color(0xFFEBEBF0), Color(0xFFC0C0C6))
    }
    val dotColor = if (dark) Color(0xFF636366) else if (warm) Color(0xFFC4B6A1) else Color(0xFFC7C7CC)
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(40.dp)
            .semantics {
                contentDescription = title
                stateDescription = stateLabel
                disabled()
            }
    ) {
        val thumbW = 37.dp.toPx()
        val thumbH = 23.dp.toPx()
        val inset = 18.5.dp.toPx()
        val span = (size.width - 2f * inset).coerceAtLeast(0f)
        val trackH = 6.dp.toPx()
        val trackY = size.height / 2f
        drawRoundRect(
            color = trackColor,
            topLeft = Offset(0f, trackY - trackH / 2f),
            size = Size(size.width, trackH),
            cornerRadius = CornerRadius(trackH / 2f, trackH / 2f),
        )
        val dotY = 28.5.dp.toPx()
        val dotR = 1.5.dp.toPx()
        val last = (tickCount - 1).coerceAtLeast(1)
        for (i in 0 until tickCount) {
            drawCircle(dotColor, radius = dotR, center = Offset(inset + span * i / last, dotY))
        }
        val fraction = selectedIndex.coerceIn(0, last).toFloat() / last
        val cx = inset + span * fraction
        val topLeft = Offset(cx - thumbW / 2f, trackY - thumbH / 2f + 0.75.dp.toPx())
        val radius = CornerRadius(thumbH / 2f, thumbH / 2f)
        drawRoundRect(color = thumbFill, topLeft = topLeft, size = Size(thumbW, thumbH), cornerRadius = radius)
        drawRoundRect(
            color = thumbStroke,
            topLeft = topLeft,
            size = Size(thumbW, thumbH),
            cornerRadius = radius,
            style = Stroke(1.dp.toPx()),
        )
    }
}

@Composable
private fun GlassPreferences(a: Activity, s: WorkspaceStrings) {
    PocketThemeState.revision
    val colors = LocalGlassColors.current
    val warm = AppAppearance.warm()
    val dark = colors.isDark
    val levels = glassLevels(s)
    val selected = (AppAppearance.glassDiffusion() * 2).roundToInt()
    val reduce = AppAppearance.reduceTransparency()
    val title = s("玻璃扩散度", "Glass diffusion")
    val opaqueLabel = s("实色模式已接管", "Opaque active")
    val disabledTitle = when {
        warm -> Color(0xFF705F50)
        dark -> Color(0xFF98989F)
        else -> Color(0xFF6E6E73)
    }
    val disabledSubtitle = when {
        warm -> Color(0xFF948271)
        dark -> Color(0xFF7A7A82)
        else -> Color(0xFF8E8E93)
    }
    val disabledTick = when {
        warm -> Color(0xFFB3A597)
        dark -> Color(0xFF626268)
        else -> Color(0xFFAEAEB2)
    }
    PocketSheetGroupTitle(s("液态玻璃质感", "Liquid Glass"))
    PocketSheetGroupedList {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(Modifier.fillMaxWidth().heightIn(min = 28.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f), style = IosTypography.body,
                        color = if (reduce) disabledTitle else colors.content)
                    if (reduce) SemanticStatusPill(opaqueLabel, StatusTone.NEUTRAL, muted = true)
                }
                Text(s("调节悬浮底栏与液态胶囊的磨砂漫反射程度",
                    "Adjust frosted diffusion on floating bars and glass capsules"),
                    style = IosTypography.subheadline,
                    color = if (reduce) disabledSubtitle else colors.secondaryContent)
            }
            if (reduce) {
                OpaqueDisabledSlider(selected, levels.size, title, opaqueLabel)
            } else {
                GlasmioSlider(
                    value = selected / 2f,
                    onValueChange = { AppAppearance.setGlassDiffusion(a, (it * 2).roundToInt() / 2f) },
                    modifier = Modifier.fillMaxWidth().semantics {
                        contentDescription = title
                        stateDescription = levels[selected]
                    },
                    valueRange = 0f..1f,
                    backdrop = rememberCanvasBackdrop(colors.groupedBackground),
                    trackConfiguration = remember { GlasmioSliderTrackConfiguration(numberOfTicks = 3, allowsTickValuesOnly = true) },
                    minimumTrackTintColor = colors.accent,
                    maximumTrackTintColor = if (warm) Color(0xFFDFD5C5) else Color.Unspecified,
                    thumbTintColor = if (warm) Color(0xFFFFFDF6) else Color.Unspecified,
                )
            }
            Layout(modifier = Modifier.fillMaxWidth(), content = {
                levels.forEachIndexed { index, label ->
                    Text(label, style = GlasmioTheme.textStyles.caption2,
                        fontWeight = if (!reduce && index == selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (reduce) disabledTick
                            else if (index == selected) colors.accent else colors.secondaryContent)
                }
            }) { measurables, constraints ->
                val width = constraints.maxWidth
                val insetPx = 18.5.dp.toPx()
                val span = (width - 2 * insetPx).coerceAtLeast(0f)
                val labels = measurables.map { it.measure(constraints.copy(minWidth = 0, maxWidth = width / 3)) }
                val height = labels.maxOf { it.height }
                layout(width, height) {
                    labels.forEachIndexed { index, label ->
                        val center = insetPx + index * span / 2f
                        label.placeRelative((center - label.width / 2f).roundToInt(), (height - label.height) / 2)
                    }
                }
            }
        }
        val reduceTitle = s("降低透明度", "Reduce transparency")
        PocketSwitchPreference(
            title = { Text(reduceTitle) },
            description = s("改用高对比度实色材质替代半透明玻璃",
                "Use higher-contrast opaque surfaces instead of translucent glass"),
            switchContentDescription = reduceTitle,
            checked = reduce,
            onCheckedChange = { AppAppearance.setReduceTransparency(a, it) },
            showTopSeparator = true,
        )
    }
}

internal fun Activity.settingsStrings() = WorkspaceStrings(AppLanguage.english(this))

@Composable
internal fun SettingsSheetBody(content: @Composable ColumnScope.() -> Unit) {
    GlasmioSheetScrollColumn(spacing = 12.dp, content = content)
}

@Composable
internal fun SettingsPrimary(label: String, enabled: Boolean = true, action: () -> Unit) {
    PocketThemeState.revision
    val colors = LocalGlassColors.current
    if (AppAppearance.warm()) {
        val fill = if (enabled) colors.accent else Color(0xFFE0D6C6)
        val fg = if (enabled) Color(0xFFFFFDF9) else disabledActionTextColor(colors)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 50.dp)
                .clip(CircleShape)
                .background(fill, CircleShape)
                .pocketReduceBorder(CircleShape)
                .clickable(enabled = enabled, role = Role.Button, onClick = action)
                .padding(horizontal = 20.dp, vertical = 13.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                label,
                style = PocketType.rowTitle.copy(fontWeight = FontWeight.SemiBold),
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    } else {
        GlasmioButton(
            modifier = Modifier.fillMaxWidth(), emphasis = GlassEmphasis.Prominent,
            size = GlasmioButtonSize.Large, enabled = enabled, onClick = action
        ) {
            if (enabled) Text(label) else Text(label, color = disabledActionTextColor(colors))
        }
    }
}

@Composable
internal fun SettingsNotice(message: String, error: Boolean = false) {
    if (message.isNotBlank()) {
        Text(
            message, Modifier.padding(horizontal = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
            color = if (error) GlasmioTheme.colors.destructive else LocalGlassColors.current.secondaryContent,
            style = IosTypography.footnote
        )
    }
}

@Composable
internal fun SettingsToggle(label: String, value: Boolean, detail: String, first: Boolean = false, change: (Boolean) -> Unit) {
    PocketSwitchPreference(
        title = { Text(label, style = PocketType.rowTitle) }, checked = value, description = detail,
        showTopSeparator = !first, switchContentDescription = label, onCheckedChange = change
    )
}

internal object SettingsComposeSheets {
    private const val GITHUB_REPO_URL = "https://github.com/Ararataki-number-one/yuanying-chat"
    private const val GITHUB_RELEASES_URL = "$GITHUB_REPO_URL/releases"
    private const val GITHUB_LICENSE_URL = "$GITHUB_REPO_URL/blob/main/LICENSE"
    private const val GITHUB_REPO_DISPLAY = "github.com/Ararataki-number-one/yuanying-chat"
    private const val GITHUB_RELEASES_DISPLAY = "github.com/Ararataki-number-one/yuanying-chat/releases"

    private fun openExternalUrl(a: Activity, url: String, s: WorkspaceStrings) {
        val opened = try {
            a.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addCategory(Intent.CATEGORY_BROWSABLE))
            true
        } catch (_: android.content.ActivityNotFoundException) {
            false
        } catch (_: SecurityException) {
            false
        }
        if (!opened) {
            a.getSystemService(ClipboardManager::class.java)
                ?.setPrimaryClip(ClipData.newPlainText("PocketChat", url))
            Toast.makeText(
                a,
                s("未找到可用浏览器，已复制链接", "No browser found; link copied"),
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    @JvmStatic
    fun advancedAndAbout(
        a: Activity,
        version: String,
        initialReminders: Boolean,
        initialMemoryStatus: String,
        refresh: Runnable,
    ) {
        val s = a.settingsStrings()
        PocketGlasmioDialogs.sheet(a, s("高级与关于", "Advanced and about")) {
            var reminders by remember { mutableStateOf(initialReminders) }
            var memoryStatus by remember { mutableStateOf(initialMemoryStatus) }
            var rebuilding by remember { mutableStateOf(false) }
            var showNotes by remember { mutableStateOf(false) }
            val colors = LocalGlassColors.current
            LaunchedEffect(Unit) {
                PocketMemoryStore.status(a) { text ->
                    if (!a.isDestroyed) memoryStatus = text.substringAfterLast('\n')
                }
            }
            val indexDetail = when {
                rebuilding -> s("正在重建索引…", "Rebuilding index…")
                memoryStatus.isEmpty() -> s("正在读取索引…", "Checking index…")
                else -> memoryStatus.substringAfter(" · ", s("暂不可用", "Unavailable")).let {
                    s(it, it.replace("已索引 ", "").replace(" 条", " items indexed"))
                } + s(" · 轻点重建", " · Tap to rebuild")
            }
            SettingsSheetBody {
                PocketSheetCard(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        WorkspaceVectorGlyph("brand", colors.accent, Modifier.size(44.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                s("元婴期院士", "PocketChat") + if (version.isNotBlank()) " $version" else "",
                                style = PocketType.rowTitle.copy(fontWeight = FontWeight.SemiBold),
                            )
                            Text(
                                remember { BrowserActivity.providerVersion() },
                                color = colors.secondaryContent,
                                style = PocketType.rowSubtitle,
                            )
                        }
                    }
                }
                PocketSheetGroupTitle(s("引擎与通知", "Engine and notifications"))
                PocketSheetGroupedList {
                    GlasmioPreferenceEntry(
                        title = { Text(s("全局记忆索引", "Global memory index"), style = PocketType.rowTitle) },
                        description = indexDetail,
                        icon = { SfIcon("magnifyingglass", null, size = 21.dp, tint = colors.accent) },
                        trailingContent = { SfIcon("chevron.right", null, size = 12.dp, tint = colors.tertiaryContent) },
                        showTopSeparator = false,
                        isEnabled = !rebuilding,
                        onClick = {
                            if (!rebuilding) {
                                rebuilding = true
                                PocketMemoryStore.rebuild(a) {
                                    rebuilding = false
                                    if (!a.isDestroyed && !a.isFinishing) {
                                        PocketMemoryStore.status(a) { text ->
                                            if (!a.isDestroyed) memoryStatus = text.substringAfterLast('\n')
                                        }
                                        refresh.run()
                                    }
                                }
                            }
                        }
                    )
                    val reminderTitle = s("下载完成提醒", "Download notifications")
                    PocketSwitchPreference(
                        title = { Text(reminderTitle, style = PocketType.rowTitle) },
                        icon = { SfIcon("arrow.down.circle", null, size = 21.dp, tint = colors.accent) },
                        switchContentDescription = reminderTitle,
                        checked = reminders,
                        onCheckedChange = { enabled ->
                            reminders = enabled
                            DesignSettingsUi.setCompletionReminders(a, enabled, refresh)
                        }
                    )
                    GlasmioPreferenceEntry(
                        title = { Text(s("通知与电池设置", "Notifications and battery"), style = PocketType.rowTitle) },
                        icon = { SfIcon("bell.badge", null, size = 21.dp, tint = colors.accent) },
                        trailingContent = { SfIcon("chevron.right", null, size = 12.dp, tint = colors.tertiaryContent) },
                        onClick = { FeatureDialogs.backgroundSettings(a) }
                    )
                }
                PocketSheetGroupTitle(s("诊断与信息", "Diagnostics and info"))
                PocketSheetGroupedList {
                    GlasmioPreferenceEntry(
                        title = { Text(s("导出脱敏诊断报告", "Export redacted diagnostics"), style = PocketType.rowTitle) },
                        icon = { SfIcon("text.page.badge.magnifyingglass", null, size = 21.dp, tint = colors.accent) },
                        trailingContent = { SfIcon("chevron.right", null, size = 12.dp, tint = colors.tertiaryContent) },
                        showTopSeparator = false,
                        onClick = { DiagnosticReport.show(a) }
                    )
                    GlasmioPreferenceEntry(
                        title = { Text(s("版本说明", "Release notes"), style = PocketType.rowTitle) },
                        description = version.ifBlank { null },
                        icon = { SfIcon("sparkles", null, size = 21.dp, tint = colors.accent) },
                        trailingContent = { SfIcon("chevron.right", null, size = 12.dp, tint = colors.tertiaryContent) },
                        onClick = { showNotes = true }
                    )
                    GlasmioPreferenceEntry(
                        title = { Text(s("问题与建议", "Feedback"), style = PocketType.rowTitle) },
                        icon = { SfIcon("exclamationmark.bubble", null, size = 21.dp, tint = colors.accent) },
                        trailingContent = { SfIcon("chevron.right", null, size = 12.dp, tint = colors.tertiaryContent) },
                        onClick = { FeedbackUi.open(a) }
                    )
                    GlasmioPreferenceEntry(
                        title = { Text(s("功能支持范围", "Supported features"), style = PocketType.rowTitle) },
                        icon = { SfIcon("info.circle", null, size = 21.dp, tint = colors.accent) },
                        trailingContent = { SfIcon("chevron.right", null, size = 12.dp, tint = colors.tertiaryContent) },
                        onClick = { DesignSettingsUi.capabilities(a) }
                    )
                }
            }
            GlasmioAlertDialog(
                visible = showNotes,
                onDismissRequest = { showNotes = false },
                title = "PocketChat $version",
                message = s(
                    "全新「工作台 | 组件市场」桌面小组件式自由模块化空间上线（与浏览器完全解耦，默认 0 预装，不增加主包体积）：支持 1×1 / 2×1 / 2×2 多尺寸 Bento 桌面网格实时变形、自定义空间标题、自由调序，以及为任意模块定制名称、7 套高对比配色与 16 款精致图标。\n\n首批上线 6 款轻量化 .pcplugin 官方模块（< 4 KB，SHA-256 强制校验）：网盘解析下载、视频与图文下载（内置 Android 原生 MediaMuxer 无损合流 MP4，默认手机直连并可选环境代理）、桌面便签与待办（桌面即时勾选）、专注计时器（卡片内实时倒计时）、剪贴板雷达与自定义分区标题，同时支持新建自定义工具与桌面灵感卡片。",
                    "Introducing the Bento Desktop Widget Workspace & Marketplace (decoupled from the Browser, 0 preinstalled): morph modules across 1x1 / 2x1 / 2x2 sizes, customize workspace header, reorder freely, and personalize titles, 7 high-contrast accents, and 16 SF Symbols.\n\nFirst-wave includes 6 lightweight SHA-256 verified .pcplugin modules (< 4 KB): Cloud Drive Downloader, Video & Media Downloader (native Android MediaMuxer lossless MP4 remux, direct default with optional space proxy), interactive Memo & Checklist, live Focus Timer, Clipboard Radar, and Section Divider, plus custom tool & note cards."
                ),
                buttons = listOf(GlasmioAlertButtonSpec(s("好", "OK"), { showNotes = false }))
            )
        }
    }
    @JvmStatic
    fun about(a: Activity) {
        val s = a.settingsStrings()
        PocketGlasmioDialogs.sheet(a, s("关于与使用帮助", "About and help")) {
            SettingsSheetBody {
                val colors = LocalGlassColors.current
                val rawEngine = remember { PocketRustCore.statusSummary() }
                val engineTitle = remember(rawEngine) { rawEngine.substringBefore(" (") }
                val engineDetail = remember(rawEngine) {
                    val caps = rawEngine.substringAfter(" (", "").removeSuffix(")").trim()
                    val mods = PocketRustCore.modulesSummary()
                    listOf(caps, mods).filter { it.isNotBlank() }.joinToString("\n")
                }
                PocketSheetCard(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        WorkspaceVectorGlyph("brand", colors.accent, Modifier.size(56.dp))
                        Column {
                            Text(s("元婴期院士", "PocketChat"), style = IosTypography.headline)
                            Text("PocketChat · " + remember { AppVersion.display(a) },
                                color = colors.secondaryContent, style = IosTypography.subheadline.copy(fontFeatureSettings = "tnum"))
                        }
                    }
                }
                PocketSheetGroupTitle(s("开源项目", "Open Source"))
                PocketSheetGroupedList {
                    GlasmioListRow(
                        s("GitHub 开源仓库", "GitHub Repository"),
                        subtitle = GITHUB_REPO_DISPLAY,
                        systemName = "link",
                        showTopSeparator = false,
                        onClick = { openExternalUrl(a, GITHUB_REPO_URL, s) },
                    )
                    GlasmioListRow(
                        s("历史版本与更新", "Releases"),
                        subtitle = GITHUB_RELEASES_DISPLAY,
                        systemName = "arrow.down.circle",
                        onClick = { openExternalUrl(a, GITHUB_RELEASES_URL, s) },
                    )
                    GlasmioListRow(
                        s("问题反馈 (Issues)", "Report Issue"),
                        subtitle = s("同步提交至 GitHub Issues", "Submit bugs & ideas to GitHub Issues"),
                        systemName = "exclamationmark.bubble",
                        onClick = { FeedbackUi.open(a) },
                    )
                    GlasmioListRow(
                        s("开源协议", "License"),
                        detail = "GPL-3.0",
                        systemName = "doc.text",
                        onClick = { openExternalUrl(a, GITHUB_LICENSE_URL, s) },
                    )
                }
                PocketSheetGroupTitle(s("浏览与管理", "Browsing and management"))
                PocketSheetGroupedList {
                    GlasmioListRow(s("内置浏览器", "Built-in browser"), subtitle = remember { BrowserActivity.providerVersion() },
                        systemName = "safari", showTopSeparator = false, showDisclosure = false)
                    GlasmioListRow(s("独立环境", "Isolated spaces"), systemName = "square.stack.3d.up",
                        subtitle = s("每个环境独立保存登录状态、网络配置和主页。", "Each space keeps its own logins, network settings and homepage."),
                        showDisclosure = false)
                    GlasmioListRow(s("下载中心", "Downloads"), systemName = "arrow.down.circle",
                        subtitle = s("在「下载」中管理文件，在设置中开启下载完成提醒。", "Manage files in Files and turn on download notifications in Settings."),
                        showDisclosure = false)
                }
                PocketSheetGroupTitle(s("本地引擎", "Local engine"))
                PocketSheetGroupedList {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 13.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        SfIcon("cpu", null, size = 21.dp, tint = colors.accent, modifier = Modifier.padding(top = 2.dp))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                engineTitle,
                                style = PocketType.rowTitle,
                                color = colors.content,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (engineDetail.isNotBlank()) {
                                Text(
                                    engineDetail,
                                    style = PocketType.rowSubtitle,
                                    color = colors.secondaryContent,
                                    maxLines = 4,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    @JvmStatic
    fun capabilities(a: Activity) {
        val s = a.settingsStrings()
        PocketGlasmioDialogs.sheet(a, s("功能支持范围", "Supported features")) {
            SettingsSheetBody {
                PocketSheetGroupTitle(s("浏览与隔离", "Browser and isolation"))
                PocketSheetGroupedList {
                    GlasmioListRow("Chromium", systemName = "safari", showTopSeparator = false, showDisclosure = false,
                        subtitle = s("多标签、书签、历史、页内查找、文件上传和下载。", "Tabs, bookmarks, history, find on page, uploads and downloads."))
                    GlasmioListRow(s("环境自检", "Space checks"), systemName = "shield.lefthalf.filled", showDisclosure = false,
                        subtitle = s("查看当前页面检测到的浏览器信息，结果以网页实测为准。", "See the browser information measured by the current page."))
                    GlasmioListRow(s("多环境隔离", "Isolated spaces"), systemName = "square.stack.3d.up", showDisclosure = false,
                        subtitle = s("最多 8 个环境，分别保存网页登录状态和数据。", "Up to eight spaces with separate logins and data."))
                }
                PocketSheetGroupTitle(s("网站权限与网络", "Permissions and network"))
                PocketSheetGroupedList {
                    GlasmioListRow(s("网站权限", "Site permissions"), systemName = "lock.shield", showTopSeparator = false,
                        subtitle = s("网站使用相机、麦克风或大致位置时需请求授权。", "Sites must request camera, microphone and approximate location access."),
                        showDisclosure = false)
                    GlasmioListRow(s("环境线路", "Space routes"), systemName = "globe", showDisclosure = false,
                        subtitle = s("在「网络」中管理网页代理。设备级 VPN 由 Android 管理。", "Manage browser proxies in Network. Android manages device VPNs."))
                }
            }
        }
    }

    private data class StartupSpace(val identity: EnvironmentSpec.Identity, val name: String)

    @JvmStatic
    fun startup(a: Activity, refresh: Runnable) {
        val s = a.settingsStrings()
        val title = s("启动与默认环境", "Startup and default space")
        val rows = ProfileCatalog.get(a).list()
        val choices = (0 until rows.length()).mapNotNull { index ->
            val row = rows.optJSONObject(index)?.takeIf(AppSettings::selectable) ?: return@mapNotNull null
            val key = try {
                EnvironmentSpec.Identity(row.getInt("slot"), row.getInt("generation"), row.getString("environmentId"))
            } catch (_: Exception) { return@mapNotNull null }
            StartupSpace(key, row.optString("name"))
        }
        if (choices.isEmpty()) {
            PocketGlasmioDialogs.info(a, title, s("暂无可用环境，请先创建环境。", "Create a space first."))
            return
        }
        val current = AppSettings.defaultSlot(a)
        val initialLanding = AppSettings.startupLanding(a)
        PocketGlasmioDialogs.sheet(a, title, fitContent = true) { close ->
            var choice by remember { mutableStateOf(choices.find { it.identity.slot == current } ?: choices.first()) }
            var landing by remember { mutableStateOf(initialLanding) }
            var error by remember { mutableStateOf("") }
            val colors = LocalGlassColors.current
            val landingHint = when (landing) {
                AppSettings.LANDING_LIST -> s(
                    "打开应用时直接进入「环境」列表，按需选择要打开的环境。",
                    "Start on the Spaces list so you can pick a space each time."
                )
                AppSettings.LANDING_LAST_BROWSER -> s(
                    "自动恢复上次使用的浏览器环境；无记录时回退下方默认环境。",
                    "Reopen the last used browser space, falling back to the default space."
                )
                else -> s(
                    "启动后直接打开下方选定的默认环境浏览器。",
                    "Launch straight into the default browser space selected below."
                )
            }
            SettingsSheetBody {
                PocketSheetGroupTitle(s("启动时进入", "On launch"))
                PocketSheetCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        PocketSegmentedControl(
                            items = listOf(
                                AppSettings.LANDING_LIST to s("环境列表", "Spaces"),
                                AppSettings.LANDING_LAST_BROWSER to s("上次环境", "Last used"),
                                AppSettings.LANDING_DEFAULT_BROWSER to s("默认环境", "Default"),
                            ),
                            selected = landing,
                            onSelected = { landing = it; error = "" },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(landingHint, style = PocketType.rowSubtitle, color = colors.secondaryContent)
                    }
                }
                PocketSheetGroupTitle(s("默认环境", "Default space"))
                PocketSheetGroupedList {
                    choices.forEachIndexed { i, row ->
                        val slot = row.identity.slot
                        val checked = choice == row
                        GlasmioListRow(
                            titleContent = { Text(row.name, style = PocketType.rowTitle) },
                            leading = {
                                PocketThemeState.revision
                                WorkspaceVectorGlyph(EnvironmentPresentation.glyph(slot),
                                    Color(EnvironmentWorkspaceStyle.emblemColor(slot)), Modifier.size(34.dp))
                            },
                            trailing = { if (checked) SfIcon("checkmark", null, tint = colors.accent) },
                            showDisclosure = false, showTopSeparator = i > 0,
                            modifier = Modifier.semantics { selected = checked },
                            onClick = { choice = row; error = "" }
                        )
                    }
                }
                SettingsNotice(error, true)
                SettingsPrimary(s("保存", "Save")) {
                    val id = choice.identity
                    val saved = try {
                        AppSettings.saveStartup(a, id.slot, id.generation, id.environmentId, landing)
                    } catch (_: RuntimeException) { false }
                    if (saved) {
                        close()
                        refresh.run()
                    } else {
                        error = s("环境已变化或无法保存，请重新选择后重试。", "The space changed or could not be saved. Choose again and retry.")
                    }
                }
            }
        }
    }

    @JvmStatic
    fun background(a: Activity, allowed: Boolean, unrestricted: Boolean, notices: Runnable, battery: Runnable) {
        val s = a.settingsStrings()
        PocketGlasmioDialogs.sheet(a, s("通知与电池设置", "Notifications and battery")) { close ->
            SettingsSheetBody {
                PocketSheetGroupTitle(s("系统权限", "System permissions"))
                PocketSheetGroupedList {
                    GlasmioListRow(s("系统通知", "Notifications"), systemName = "bell.badge",
                        detail = if (allowed) s("已开启", "On") else s("未开启", "Off"),
                        showTopSeparator = false, onClick = { close(); notices.run() })
                    GlasmioListRow(s("电池优化", "Battery optimization"), systemName = "battery.100percent",
                        detail = if (unrestricted) s("已忽略", "Ignored") else s("已启用", "Active"),
                        onClick = { close(); battery.run() })
                }
                SettingsNotice(s("下载完成提醒仅在后台发送。省电策略或强制停止可能中断下载与代理连接。代理服务运行时可能显示静默通知。",
                    "Download alerts only appear in the background. Battery limits and force stops may interrupt downloads and proxy connections. A running proxy may show a silent notification."))
            }
        }
    }

    @JvmStatic
    fun appearance(a: Activity) {
        val s = a.settingsStrings()
        PocketGlasmioDialogs.sheet(a, s("外观与显示", "Appearance & display")) { close ->
            PocketThemeState.revision
            val modes = listOf(
                AppearanceColors.SYSTEM to s("自动", "Auto"), AppearanceColors.LIGHT to s("浅色", "Light"),
                AppearanceColors.DARK to s("曜石", "Dark"), AppearanceColors.WARM to s("暖砂", "Warm")
            )
            val selectedMode = AppAppearance.mode()
            val cardMode = AppSettings.homeCardMode(a)
            val syncTitle = s("网页跟随应用外观", "Match page colors to app")
            SettingsSheetBody {
                PocketSheetGroupTitle(s("应用外观", "App appearance"))
                PocketSheetGroupedList {
                    modes.forEachIndexed { i, (key, label) ->
                        val checked = selectedMode == key
                        GlasmioListRow(
                            titleContent = { Text(label, style = PocketType.rowTitle) },
                            leading = { PaletteSample(key) },
                            trailing = { if (checked) SfIcon("checkmark", null, tint = LocalGlassColors.current.accent) },
                            modifier = Modifier.semantics { selected = checked }, showDisclosure = false,
                            showTopSeparator = i > 0, onClick = { AppAppearance.choose(a, key) }
                        )
                    }
                }
                GlassPreferences(a, s)
                PocketSheetGroupTitle(s("首页卡片视图", "Home space cards"))
                PocketSheetCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        PocketSegmentedControl(
                            items = listOf(
                                AppSettings.HOME_MODE_COMPACT to s("简洁模式", "Compact"),
                                AppSettings.HOME_MODE_DETAILED to s("详细模式", "Detailed"),
                            ),
                            selected = cardMode,
                            onSelected = { AppSettings.setHomeCardMode(a, it) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Text(
                            if (cardMode == AppSettings.HOME_MODE_DETAILED) s(
                                "展示节点线路摘要、延迟与快捷入口芯片，一步切换网络或查看密码本。",
                                "Shows route details, latency and quick action chips for network, overview and passwords."
                            ) else s(
                                "单行紧凑列表，一屏容纳更多环境。",
                                "Compact single-line rows fit more spaces on screen."
                            ),
                            style = PocketType.rowSubtitle,
                            color = LocalGlassColors.current.secondaryContent,
                        )
                    }
                }
                PocketSheetGroupTitle(s("浏览器与启动", "Browser and startup"))
                PocketSheetGroupedList {
                    PocketSwitchPreference(
                        title = { Text(syncTitle, style = PocketType.rowTitle) },
                        icon = { SfIcon("safari", null, size = 21.dp, tint = LocalGlassColors.current.accent) },
                        description = s("关闭后，深色网站将跟随系统外观", "When off, dark sites follow your device appearance"),
                        switchContentDescription = syncTitle,
                        checked = AppAppearance.syncWeb(),
                        onCheckedChange = { AppAppearance.syncWeb(a, it) },
                        showTopSeparator = false,
                    )
                    GlasmioListRow(
                        titleContent = { Text(s("预览品牌启动页", "Preview launch screen"), style = PocketType.rowTitle) },
                        leading = { SfIcon("sparkles", null, size = 21.dp, tint = LocalGlassColors.current.accent) },
                        onClick = {
                            close()
                            a.startActivity(Intent(a, BrandLaunchActivity::class.java).putExtra("previewBrand", true))
                        }
                    )
                }
            }
        }
    }

    @Composable
    private fun PaletteSample(mode: String) {
        val palette = AppearanceColors.palette(mode, false)
        fun tone(rgb: Long, id: Int = palette) = Color(AppearanceColors.color(rgb.toInt(), id))
        Canvas(Modifier.size(32.dp)) {
            drawCircle(tone(0xffffffff))
            drawArc(if (mode == AppearanceColors.SYSTEM) tone(0xfff4f7fb, AppearanceColors.NIGHT)
                else tone(0xff2468f2), -45f, 180f, true)
            drawCircle(tone(0xff172033), size.width * .11f, Offset(size.width * .35f, size.height * .35f))
            drawCircle(Color(0x40787880), style = Stroke(1.dp.toPx()))
        }
    }

    @JvmStatic
    fun diagnostics(a: Activity) {
        val s = a.settingsStrings()
        PocketGlasmioDialogs.sheet(a, s("脱敏诊断报告", "Redacted diagnostics")) {
            var report by remember { mutableStateOf<String?>(null) }
            var error by remember { mutableStateOf("") }
            var copied by remember { mutableStateOf(false) }
            var attempt by remember { mutableIntStateOf(0) }
            LaunchedEffect(attempt) {
                try {
                    report = withContext(Dispatchers.IO) {
                        DiagnosticReport.sanitize(DiagnosticReport.build(a.applicationContext))
                    }
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    error = s("报告生成失败", "Could not generate report") + " · " + failure.javaClass.simpleName
                }
            }
            SettingsSheetBody {
                SettingsNotice(s("本地生成。代理凭据、订阅链接和 IP 地址已脱敏。分享前请核对报告。",
                    "Generated locally. Proxy credentials, subscription links and IP addresses are redacted. Review before sharing."))
                val body = report
                when {
                    error.isNotBlank() -> {
                        SettingsNotice(error, true)
                        SettingsPrimary(s("重试", "Retry")) { error = ""; attempt++ }
                    }
                    body == null -> Row(
                        Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally)
                    ) {
                        GlasmioProgressIndicator()
                        Text(s("正在收集…", "Collecting…"))
                    }
                    else -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            GlasmioButton(onClick = { DiagnosticReport.share(a, body) }, modifier = Modifier.weight(1f)) {
                                Text(s("分享", "Share"))
                            }
                            GlasmioButton(onClick = {
                                a.getSystemService(ClipboardManager::class.java)?.let {
                                    it.setPrimaryClip(ClipData.newPlainText("PocketChat", body))
                                    copied = true
                                }
                            }, modifier = Modifier.weight(1f), emphasis = GlassEmphasis.Prominent) {
                                Text(if (copied) s("已复制", "Copied") else s("复制", "Copy"))
                            }
                        }
                        PocketSheetCard(Modifier.fillMaxWidth()) {
                            SelectionContainer {
                                Text(body, Modifier.padding(16.dp),
                                    style = IosTypography.footnote.copy(fontFamily = FontFamily.Monospace, fontFeatureSettings = "tnum"))
                            }
                        }
                    }
                }
            }
        }
    }
}
