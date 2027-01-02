package local.pocketchat

import android.app.Activity
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.glass.*
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.preference.*
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import local.pocketchat.EnvironmentFingerprintFormUi as Form
import local.pocketchat.FingerprintEnvironmentPolicy as Policy
import org.json.JSONObject

/** Snapshot state stays in memory. Only the Java persistence boundary writes drafts. */
internal class EnvironmentEditorCompose(
    private val a: Activity, private val fp: Form.State, initial: JSONObject,
    private val wizard: EnvironmentCreationWizard?, initialTab: Int
) {
    private var name by mutableStateOf(initial.optString("name"))
    private var group by mutableStateOf(initial.optString("group"))
    private var notes by mutableStateOf(initial.optString("notes"))
    private var wifi by mutableStateOf(initial.optBoolean("wifiDownloads", AppPrefs.enabled(a, "wifiDownloads")))
    private var clean by mutableStateOf(initial.optBoolean("cleanTemporaryCache", AppPrefs.enabled(a, "cleanTemporaryCache")))
    private var tab by mutableIntStateOf(if (initialTab == EnvironmentEditorUi.BROWSER) 1 else 0)
    private var busy by mutableStateOf(false)
    private var ready by mutableStateOf(wizard != null)
    private var error by mutableStateOf("")
    private var dismiss: Runnable? = null
    private var home by mutableStateOf(wizard?.homeUrl.orEmpty())
    private var makeDefault by mutableStateOf(false)
    private var source by mutableIntStateOf(0)
    private val sources = if (wizard == null) emptyList() else ProfileCatalog.get(a).list().objects()
        .filter { WindowHomeActivity.selectionIdentity(it) != null }
    private val defaultSource = sources.find { it.optInt("slot") == wizard?.sourceSlot }
    private var selected by mutableStateOf(defaultSource ?: sources.firstOrNull())
    private fun networkSource() = when (source) { 0 -> defaultSource; 1 -> selected; else -> null }

    fun metadata() = J.obj("name", name.trim(), "group", group.trim(), "notes", notes.trim(),
        "wifiDownloads", wifi, "cleanTemporaryCache", clean)
    fun loaded() { ready = true; error = "" }
    fun fail(message: String) { busy = false; error = message }
    fun dismiss() { dismiss?.run() }

    private fun syncWizard(w: EnvironmentCreationWizard) {
        w.title = name.trim()
        w.group = group.trim()
        w.notes = notes.trim()
        w.homeUrl = home
        w.makeDefault = makeDefault
        w.sourceType = source
        w.shownNetworkSource = WindowHomeActivity.selectionIdentity(networkSource())
    }

    fun show(exit: Runnable, draft: Runnable?, network: Runnable?, retry: Runnable?, save: Runnable, closed: Runnable?) {
        dismiss = PocketGlasmioDialogs.present(a, closed) { shown, close ->
            if (!shown) return@present
            fun back() {
                if (busy) return
                if (!ready) { close(); return }
                wizard?.let { syncWizard(it) }
                exit.run()
            }
            Dialog(onDismissRequest = ::back, properties = DialogProperties(usePlatformDefaultWidth = false,
                dismissOnClickOutside = false, securePolicy = SecureFlagPolicy.SecureOn)) {
                val colors = LocalGlassColors.current
                val topFade = remember(colors.groupedBackground) {
                    Brush.verticalGradient(listOf(colors.groupedBackground, Color.Transparent))
                }
                val bottomFade = remember(colors.groupedBackground) {
                    Brush.verticalGradient(listOf(Color.Transparent, colors.groupedBackground))
                }
                Box(Modifier.fillMaxSize().background(colors.groupedBackground).safeDrawingPadding().imePadding()) {
                    if (!ready || busy) {
                        Column(
                            Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 128.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            NetworkNote(if (busy) "正在保存…" else if (error.isEmpty()) "正在读取加密配置…" else "")
                            if (!busy && error.isNotEmpty() && retry != null) {
                                GlasmioButton({ error = ""; retry.run() }) { Text("重试读取") }
                            }
                        }
                    } else key(tab) {
                        Column(
                            Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(start = 16.dp, end = 16.dp, top = 118.dp, bottom = 112.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                        ) {
                            when (tab) {
                                0 -> Basic(network)
                                1 -> FingerprintFields(a, fp)
                                else -> Cookies()
                            }
                        }
                    }
                    Column(Modifier.align(Alignment.TopCenter).fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().background(colors.groupedBackground)) {
                            GlasmioSheetTopToolbar(
                                title = if (wizard == null) "编辑环境" else "新建环境",
                                navigation = {
                                    GlasmioSheetToolbarButton(
                                        onClick = ::back,
                                        modifier = Modifier.semantics { contentDescription = "返回" },
                                    ) {
                                        SfIcon("chevron.left", "返回")
                                    }
                                },
                                actions = {
                                    if (draft != null && ready && !busy) {
                                        GlasmioButton(draft::run, size = GlasmioButtonSize.Small) { Text("存草稿") }
                                    }
                                },
                            )
                            Box(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp)) {
                                PocketSegmentedControl(
                                    listOf(0 to "基础与网络", 1 to "设备指纹", 2 to "预置 Cookie"),
                                    tab,
                                    { tab = it },
                                    Modifier.fillMaxWidth(),
                                )
                            }
                        }
                        Spacer(Modifier.fillMaxWidth().height(20.dp).background(topFade))
                    }
                    Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                        Spacer(Modifier.fillMaxWidth().height(24.dp).background(bottomFade))
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .background(colors.groupedBackground)
                                .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (error.isNotBlank()) NetworkNote(error, true)
                            NetworkSubmit(if (wizard == null) "保存并应用" else "创建环境", busy, ready) {
                                error = ""
                                val cookies = fp.cookiesText.trim()
                                when {
                                    name.isBlank() || name.trim().length > 24 -> { tab = 0; fail("名称需要 1–24 字") }
                                    cookies.isNotEmpty() && BrowserCookieCodec.parseImport(cookies).isEmpty() -> {
                                        tab = 2; fail(a.getString(R.string.cookie_preset_invalid))
                                    }
                                    wizard != null -> {
                                        syncWizard(wizard)
                                        try {
                                            require(home.isNotBlank()) { "请填写主页网址" }
                                            wizard.homeUrl = BrowserPreferences.normalizeHome(home)
                                            val src = networkSource()?.optString("name") ?: "创建后自行配置"
                                            PocketGlasmioDialogs.alert(a, "创建「${wizard.title}」？",
                                                "${fp.resolvedProfile().label} · ${wizard.homeUrl}\n网络来源 · $src\n预置 Cookie · ${BrowserCookieCodec.parseImport(cookies).size} 条",
                                                "创建", false, save)
                                        } catch (e: IllegalArgumentException) { tab = 0; fail(e.message ?: "主页无效") }
                                    }
                                    else -> { busy = true; save.run() }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable private fun Basic(network: Runnable?) {
        val colors = LocalGlassColors.current
        var sceneRevision by remember { mutableIntStateOf(0) }
        sceneRevision
        val screen = fp.effectiveScreen()
        val quickScenes = remember {
            listOf(
                Triple("跨境店铺", DeviceProfileCatalog.OS_WINDOWS, Policy.WEBRTC_BLOCK),
                Triple("社媒多号", DeviceProfileCatalog.OS_ANDROID, Policy.WEBRTC_PROXY),
                Triple("高隐私防关联", DeviceProfileCatalog.OS_WINDOWS, Policy.WEBRTC_BLOCK),
            )
        }
        GlasmioCard(Modifier.fillMaxWidth().pocketReduceBorder(PocketCardShape)) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            name.trim().ifEmpty { if (wizard == null) "当前环境" else "未命名新环境" },
                            style = PocketType.rowTitle,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.content,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            "${fp.resolvedProfile().label} · ${screen[0]}×${screen[1]} · ${fp.effectiveCores()}C/${fp.effectiveMemory()}G",
                            style = PocketType.rowSubtitle,
                            color = colors.secondaryContent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    SemanticStatusPill(
                        label = if (fp.protection == "protected") "防护已启" else "兼容模式",
                        tone = if (fp.protection == "protected") StatusTone.POSITIVE else StatusTone.WARNING,
                    )
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    quickScenes.forEachIndexed { idx, (label, os, webrtc) ->
                        val chipBg = if (colors.isDark) Color(0xFF26262B) else colors.groupedBackground
                        Box(
                            Modifier
                                .weight(1f)
                                .height(30.dp)
                                .clip(CircleShape)
                                .background(chipBg)
                                .clickable(role = Role.Button) {
                                    fp.selectOs(os)
                                    fp.webrtcMode = webrtc
                                    fp.canvas = true
                                    fp.audio = true
                                    fp.clientRects = true
                                    fp.protection = "protected"
                                    fp.blockThirdPartyCookies = idx == 2
                                    fp.workers = if (idx == 2) "restrict" else "allow"
                                    sceneRevision++
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                label,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                color = colors.content,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
        Column {
            GlasmioPreferenceGroupTitle("环境信息")
            GlasmioGroupedList(Modifier.pocketReduceBorder(PocketGroupedShape)) {
                Field("环境名称 · " + a.getString(R.string.secondary_character_count, name.length, 24), name, first = true) { name = it.take(24) }
                Field("分组", group) { group = it.take(12) }
                Field("备注", notes) { notes = it.take(120) }
            }
        }
        if (wizard != null) {
            Column {
                GlasmioPreferenceGroupTitle("网络与启动")
                GlasmioGroupedList {
                    PocketMenuPickerRow(
                        title = "网络来源",
                        selectedValue = source,
                        values = listOf(0, 1, 2),
                        valueText = { listOf("默认环境", "其他环境", "自己配置")[it] },
                        onValueSelected = { source = it },
                        showTopSeparator = false,
                        menuWidth = 176.dp,
                    )
                    if (source == 1 && sources.isNotEmpty()) {
                        PocketMenuPickerRow(
                            title = "复制线路",
                            selectedValue = selected ?: sources.first(),
                            values = sources,
                            valueText = { it.optString("name") },
                            onValueSelected = { selected = it },
                            menuWidth = 196.dp,
                        )
                    }
                    Toggle("设为默认环境", makeDefault) { makeDefault = it }
                }
                PocketGroupedFooter("只复制网络配置，指纹与登录数据独立。选择「自己配置」会在创建后打开网络线路。")
            }
            Column {
                GlasmioPreferenceGroupTitle("默认主页")
                GlasmioGroupedList(Modifier.pocketReduceBorder(PocketGroupedShape)) {
                    Field("默认主页或自定义网址", home, first = true) { home = it }
                    BrowserHomePresets.BUILT_IN.forEach { preset ->
                        val active = home.trim().equals(preset.url, ignoreCase = true)
                        GlasmioListRow(
                            preset.label,
                            subtitle = preset.domain,
                            showDisclosure = false,
                            trailing = {
                                if (active) SfIcon("checkmark", "已选择", size = 15.dp, tint = colors.accent)
                            },
                            onClick = { home = preset.url },
                        )
                    }
                    wizard.a.cachedCustomHomes.forEach { custom ->
                        val active = home.trim().equals(custom.url, ignoreCase = true)
                        GlasmioListRow(
                            custom.name,
                            subtitle = BrowserHomePresets.hostLabel(custom.url),
                            showDisclosure = false,
                            trailing = {
                                if (active) SfIcon("checkmark", "已选择", size = 15.dp, tint = colors.accent)
                            },
                            onClick = { home = custom.url },
                        )
                    }
                }
            }
        } else {
            var networkMode by remember { mutableStateOf("") }
            var homeLabel by remember { mutableStateOf("") }
            LaunchedEffect(Unit) {
                val (mode, homeText) = withContext(Dispatchers.IO) {
                    DesignNetworkUi.mode(a as MainActivity) to BrowserPreferences.homeLabel(a)
                }
                networkMode = mode
                homeLabel = homeText
            }
            Column {
                GlasmioPreferenceGroupTitle("网络与存储")
                GlasmioGroupedList {
                    GlasmioListRow("配置网络", subtitle = if (networkMode.isEmpty()) "跳转前自动保存草稿" else "$networkMode · 跳转前自动保存草稿",
                        systemName = "network", showTopSeparator = false, onClick = { network?.run() })
                    GlasmioListRow("浏览器与首页", subtitle = homeLabel.ifBlank { null },
                        systemName = "safari", onClick = { BrowserSettingsUi.show(a) })
                    Toggle("仅在 Wi-Fi 下载", wifi) { wifi = it }
                    Toggle("清理旧临时文件", clean) { clean = it }
                    GlasmioListRow("下载位置与存储", systemName = "folder", onClick = { EnvironmentEditorUi.storage(a as MainActivity) })
                }
            }
        }
    }

    @Composable private fun Cookies() {
        var raw by remember { mutableStateOf(fp.cookiesText) }
        fun update(text: String) { raw = text; fp.cookiesText = text }
        NetworkNote("仅用于当前环境。保存后在浏览器启动时导入，不要公开分享登录凭据。")
        GlasmioGroupedList {
            SecretField("JSON / Netscape", raw, multiline = true) { update(it) }
            GlasmioListRow("粘贴剪贴板", systemName = "doc.on.clipboard", onClick = { update(BrowserCookieUi.readClipboard(a)) })
            GlasmioListRow("清空输入", systemName = "trash", onClick = { update("") })
        }
        if (raw.isNotBlank()) {
            val entries = remember(raw) { BrowserCookieCodec.parseImport(raw) }
            NetworkNote(a.getString(R.string.cookie_count_recognized, entries.size) + " · ${BrowserCookieCodec.distinctDomains(entries).size} 个域名", entries.isEmpty())
        }
    }

    companion object {
        @JvmStatic fun create(w: EnvironmentCreationWizard): EnvironmentEditorCompose {
            val page = EnvironmentEditorCompose(w.a, w.fpState, J.obj("name", w.title), w, 0)
            page.show(w::close, null, null, null, w::create, null)
            return page
        }

        @JvmStatic fun choose(a: Activity, title: String, primary: String, secondary: String,
                              first: Runnable, second: Runnable, cancel: Runnable?, destructive: Boolean) {
            PocketGlasmioDialogs.present(a, null) { shown, close ->
                val back = { close(); cancel?.run(); Unit }
                GlasmioAlertDialog(visible = shown, title = title, message = "草稿不会改变运行中的环境。",
                    onDismissRequest = back, buttons = listOf(
                        GlasmioAlertButtonSpec(primary, { close(); first.run() }),
                        GlasmioAlertButtonSpec(secondary, { close(); second.run() },
                            if (destructive) GlasmioAlertButtonRole.Destructive else GlasmioAlertButtonRole.Default),
                        GlasmioAlertButtonSpec("取消", back, GlasmioAlertButtonRole.Cancel)))
            }
        }
    }
}

@Composable private fun Field(label: String, value: String, first: Boolean = false, update: (String) -> Unit) {
    val colors = LocalGlassColors.current
    Column(Modifier.fillMaxWidth()) {
        if (!first) {
            Spacer(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp)
                    .height(0.5.dp)
                    .background(colors.separator),
            )
        }
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(label, style = PocketType.rowSubtitle, fontWeight = FontWeight.Medium, color = colors.secondaryContent)
            GlasmioTextField(value, update, placeholder = label, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable private fun Toggle(label: String, checked: Boolean, update: (Boolean) -> Unit) {
    PocketSwitchPreference(title = { Text(label) }, checked = checked, onCheckedChange = update, switchContentDescription = label)
}

@Composable internal fun FingerprintFields(a: Activity, state: Form.State, allowRandomize: Boolean = true) {
    var revision by remember { mutableIntStateOf(0) }
    revision
    fun change(action: () -> Unit) { action(); revision++ }
    @Composable fun choice(
        title: String,
        current: String,
        values: Array<String>,
        labels: Array<String>,
        first: Boolean = false,
        set: (String) -> Unit,
    ) {
        val options = values.zip(labels).toMap()
        PocketMenuPickerRow(
            title = title,
            selectedValue = current,
            values = (values.toList() + current).distinct(),
            valueText = { options[it] ?: it },
            onValueSelected = { value -> change { set(value) } },
            showTopSeparator = !first,
            menuWidth = 210.dp,
            valueMaxWidth = 186.dp,
        )
    }
    fun custom(label: String, value: String, valid: (String) -> Boolean, set: (String) -> Unit) {
        PocketGlasmioDialogs.sheet(a, label, fitContent = true) { close ->
            var text by remember { mutableStateOf(value) }
            GlasmioSheetScrollColumn(spacing = 12.dp, extraBottom = 20.dp) {
                PocketSheetGroupedList { Field(label, text, first = true) { text = it } }
                NetworkSubmit("应用", enabled = valid(text.trim())) { change { set(text.trim()) }; close() }
            }
        }
    }
    val profiles = DeviceProfileCatalog.profilesForOs(state.osFamily).associate { it.id to it.label }.toMutableMap()
    if (!state.desktop) profiles[DeviceProfileCatalog.PROFILE_GENERIC] = "通用 Android"
    profiles[DeviceProfileCatalog.PROFILE_AUTO] = "按环境自动"
    val screen = state.effectiveScreen()
    PocketSheetCard(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(state.resolvedProfile().label, style = GlasmioTheme.textStyles.headline, modifier = Modifier.weight(1f))
                if (allowRandomize) {
                    GlasmioButton({ change { state.randomize() } }, size = GlasmioButtonSize.Small) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            SfIcon("shuffle", null, size = 13.dp)
                            Text("随机画像")
                        }
                    }
                }
            }
            NetworkNote("${screen[0]} × ${screen[1]} · CPU ${state.effectiveCores()} 核 · RAM ${state.effectiveMemory()} GB", mono = true)
        }
    }
    Column {
        PocketSheetGroupTitle("设备与硬件")
        PocketSheetGroupedList {
            choice("操作系统", state.osFamily, arrayOf(DeviceProfileCatalog.OS_WINDOWS, DeviceProfileCatalog.OS_ANDROID),
                arrayOf("Windows 电脑端", "Android 手机端"), first = true, set = state::selectOs)
            choice("设备与显卡", state.deviceProfile, profiles.keys.toTypedArray(), profiles.values.toTypedArray()) { state.deviceProfile = it }
            choice("分辨率", state.resolutionMode, Form.RES_VALUES, Form.RES_LABELS) { state.resolutionMode = it }
            GlasmioListRow("自定义分辨率", onClick = {
                custom("宽 x 高，例如 1920x1080", state.resolutionMode, Policy::isValidResolutionMode) { state.resolutionMode = it }
            })
            choice("CPU", state.hardwareMode, Form.HW_VALUES, Form.HW_LABELS) { state.hardwareMode = it }
            choice("RAM", state.deviceMemoryMode, Form.MEM_VALUES + "16", Form.MEM_LABELS + "16 GB") { state.deviceMemoryMode = it }
        }
    }
    Column {
        PocketSheetGroupTitle("区域与语言")
        PocketSheetGroupedList {
            choice("时区", state.timezoneMode, Form.TZ_VALUES, Form.TZ_LABELS, first = true) { state.timezoneMode = it }
            GlasmioListRow("自定义时区", onClick = { custom("IANA 时区", state.timezoneMode, Policy::isValidIanaTimezone) { state.timezoneMode = it } })
            GlasmioListRow("网页语言", subtitle = state.localeMode, onClick = {
                BrowserLanguageUi.show(a, "当前环境", state.localeMode, "") { value -> change { state.localeMode = value } }
            })
            choice("定位", state.geolocationMode, Form.GEO_VALUES, Form.GEO_LABELS) { state.geolocationMode = it }
            GlasmioListRow("自定义定位", onClick = { custom("custom:纬度,经度", state.geolocationMode, Policy::isValidGeolocationMode) { state.geolocationMode = it } })
        }
    }
    Column {
        PocketSheetGroupTitle("指纹与防护")
        PocketSheetGroupedList {
            choice("WebGL", state.webglMode, Form.WEBGL_VALUES, Form.WEBGL_LABELS, first = true) { state.webglMode = it }
            choice("WebRTC", state.webrtcMode, Form.WEBRTC_VALUES, Form.WEBRTC_LABELS) { state.webrtcMode = it }
            choice("Worker", state.workers, Form.WORKER_VALUES, Form.WORKER_LABELS) { state.workers = it }
            choice("保护策略", state.protection, Form.PROT_VALUES, Form.PROT_LABELS) { state.protection = it }
            choice("禁止跟踪", state.doNotTrackMode, Form.DNT_VALUES, Form.DNT_LABELS) { state.doNotTrackMode = it }
            Toggle("Canvas", state.canvas) { change { state.canvas = it } }
            Toggle("Audio", state.audio) { change { state.audio = it } }
            Toggle("ClientRects", state.clientRects) { change { state.clientRects = it } }
            Toggle("阻止第三方 Cookie", state.blockThirdPartyCookies) { change { state.blockThirdPartyCookies = it } }
        }
    }
}
