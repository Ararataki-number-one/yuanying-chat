package local.pocketchat

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.kyant.capsule.ContinuousRoundedRectangle
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.glass.*
import io.github.neoruaa.glasmio.preference.*
import io.github.neoruaa.glasmio.ui.*
import io.github.neoruaa.glasmio.scaffold.GlasmioProgressIndicator
import org.json.JSONArray

/** Payloads are transient and never enter saved instance state, the back stack or logs. */
internal class NetworkImportComposeScreen(private val host: NetworkImportActivity, exit: Boolean) {
    private val input = TextFieldState()
    private var target by mutableStateOf(if (exit) NetworkCatalog.EXIT else NetworkCatalog.ENTRY)
    private var proposal by mutableStateOf<NetworkImportActivity.Proposal?>(null)
    private var status by mutableStateOf("")
    private var problem by mutableStateOf("")
    private var complete by mutableStateOf(false)
    private var savedEntries by mutableIntStateOf(0)
    private var savedExits by mutableIntStateOf(0)
    private var windows by mutableStateOf<JSONArray?>(null)
    fun role(): String = target

    fun reset() {
        status = ""
        problem = ""
        proposal = null
        complete = false
        windows = null
    }

    fun busy(message: String) {
        status = message
        problem = ""
    }

    fun error(message: String) {
        status = ""
        problem = message
    }

    fun preview(value: NetworkImportActivity.Proposal) {
        status = ""
        proposal = value
    }

    fun saved(entries: Int, exits: Int) {
        reset()
        savedEntries = entries
        savedExits = exits
        input.edit { replace(0, length, "") }
        complete = true
    }

    fun environments(items: JSONArray) {
        status = ""
        windows = items
    }

    fun view() = ComposeView(host).apply { setContent { PocketGlasmioTheme { ImportPage() } } }

    @Composable
    private fun ImportPage() {
        val s = workspaceStrings()
        val focus = LocalFocusManager.current
        val review = proposal
        val items = windows
        val colors = LocalGlassColors.current
        val saving = status.isNotEmpty()
        LaunchedEffect(saving) { if (saving) focus.clearFocus() }
        PocketGlasmioScaffold(
            host, AppHub.NETWORK, s("导入网络配置", "Import network"),
            back = host::finish
        ) {
            if (problem.isNotEmpty()) item("error", contentType = "error") {
                GlasmioCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp).semantics { liveRegion = LiveRegionMode.Polite }) {
                        Text(if (complete) s("已保存，暂时无法读取环境", "Saved. Spaces unavailable")
                            else s("导入未完成", "Import incomplete"), color = colors.destructive, style = IosTypography.headline)
                        Text(problem, Modifier.padding(top = 6.dp), style = IosTypography.subheadline)
                    }
                }
            }
            if (saving) item("progress", contentType = "progress") {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    GlasmioCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                GlasmioProgressIndicator(color = colors.accent, size = 18.dp)
                                Text(status, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                    style = IosTypography.subheadline.copy(fontFeatureSettings = "tnum"))
                            }
                            // Progress represents completed phases, never an invented byte count.
                            GlasmioProgressView(if (complete) 1f else if (review != null) .5f else 0f, Modifier.fillMaxWidth())
                        }
                    }
                    GlasmioButton(onClick = host::finish, modifier = Modifier.fillMaxWidth()) { Text(s("取消", "Cancel")) }
                }
            } else if (complete) {
                item("saved", contentType = "saved") {
                    GlasmioGroupedList {
                        GlasmioListRow(s("已保存到网络库", "Saved to library"), systemName = "checkmark.circle.fill",
                            subtitle = s("入口 $savedEntries 个 · 出口 $savedExits 个。选择环境后确认线路再应用。",
                                "$savedEntries entries · $savedExits exits. Choose a space to review the route."),
                            showTopSeparator = false, showDisclosure = false)
                    }
                }
                item("spaces", contentType = "spaces") {
                    if (items == null) Primary(s("选择环境", "Choose a space"), action = host::chooseEnvironment)
                    else if (items.length() == 0) PocketGroupedFooter(
                        s("请先创建环境，再从网络库选择这些节点。", "Create a space before assigning nodes."))
                    else GlasmioGroupedList {
                        for (i in 0 until items.length()) {
                            val item = items.optJSONObject(i) ?: continue
                            val row = item.optJSONObject("row") ?: continue
                            val slot = row.optInt("slot")
                            GlasmioListRow(row.optString("name").ifBlank { s("环境 ", "Space ") + (slot + 1) },
                                systemName = "square.3.layers.3d", showTopSeparator = i > 0, onClick = { host.configure(item) })
                        }
                    }
                }
                item("done", contentType = "done") { GlasmioButton(onClick = host::finish, modifier = Modifier.fillMaxWidth()) { Text(s("完成", "Done")) } }
            } else if (review != null) {
                item("summary", contentType = "summary") {
                    val local = review.local
                    val bundle = review.bundle
                    val name = if (local == null) bundle.name else NetworkWorkspaceUi.nodeName(local.names.optString(0))
                    val detail = if (local == null) bundle.summary() else
                        (if (target == NetworkCatalog.EXIT) s("出口来源", "Exit source") else s("本地入口", "Local entry")) +
                            " · " + local.names.length() + s(" 个节点", " nodes")
                    Column {
                        GlasmioPreferenceGroupTitle(s("导入预览", "Preview"))
                        GlasmioGroupedList {
                            GlasmioListRow(name, subtitle = detail, systemName = "globe", showTopSeparator = false, showDisclosure = false)
                        }
                        PocketGroupedFooter(if (bundle != null && bundle.subscriptionUrl.isNotEmpty())
                            s("确认保存后将下载订阅并保留原地址，方便后续刷新。", "Saving downloads the subscription and retains its URL for refresh.")
                            else s("仅保存到网络库。应用到环境前可再次检查线路。", "Review the route before applying it to a space."))
                    }
                }
                item("actions", contentType = "actions") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Primary(s("保存并选择环境", "Save and choose space")) { host.save(true) }
                        GlasmioButton(onClick = { host.save(false) }, modifier = Modifier.fillMaxWidth()) {
                            Text(s("只保存到网络库", "Save to library only"))
                        }
                        GlasmioButton(onClick = host::reset, modifier = Modifier.fillMaxWidth()) { Text(s("重新选择", "Start over")) }
                    }
                }
            } else {
                item("source", contentType = "source") {
                    GlasmioGroupedList {
                        GlasmioListRow(s("选择文件", "Choose file"), systemName = "folder",
                            detail = ".pocketnet · YAML", showTopSeparator = false, onClick = host::pick)
                        GlasmioListRow(s("扫码导入", "Scan QR code"), systemName = "qrcode.viewfinder", onClick = host::scan)
                    }
                }
                item("paste", contentType = "paste") {
                    val hint = s("粘贴订阅链接、分享配置、代理 URI、Clash YAML 或 Base64", "Paste a subscription URL, shared configuration, proxy URI, Clash YAML or Base64")
                    var pasteFocused by remember { mutableStateOf(false) }
                    val wellShape = remember { ContinuousRoundedRectangle(12.dp) }
                    Column {
                        GlasmioPreferenceGroupTitle(s("粘贴配置", "Paste configuration"))
                        GlasmioCard(Modifier.fillMaxWidth()) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp)
                                    .clip(wellShape)
                                    .background(pocketInputWellFill(colors))
                                    .border(
                                        if (pasteFocused) 1.dp else 0.5.dp,
                                        pocketInputWellBorder(colors, pasteFocused),
                                        wellShape,
                                    )
                                    .padding(12.dp),
                            ) {
                                BasicTextField(state = input,
                                    modifier = Modifier.fillMaxWidth()
                                        .onFocusChanged { pasteFocused = it.isFocused }
                                        .semantics { contentDescription = hint },
                                    textStyle = GlasmioTheme.textStyles.footnote.copy(color = colors.content, fontFamily = FontFamily.Monospace),
                                    cursorBrush = SolidColor(colors.accent),
                                    lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 4, maxHeightInLines = 7),
                                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                                    decorator = { field ->
                                        Box {
                                            if (input.text.isEmpty()) Text(hint, color = colors.secondaryContent, style = GlasmioTheme.textStyles.footnote)
                                            field()
                                        }
                                    })
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        GlasmioPreferenceGroupTitle(s("本地节点用途", "Local nodes"))
                        PocketSegmentedControl(
                            items = listOf(NetworkCatalog.ENTRY to s("入口", "Entry"), NetworkCatalog.EXIT to s("固定出口", "Fixed exit")),
                            selected = target, onSelected = { target = it }, modifier = Modifier.fillMaxWidth()
                        )
                        PocketGroupedFooter(s("用途仅适用于本地节点。链接按入口订阅读取，分享配置保留原线路。固定出口仅可选用 SOCKS5。",
                            "Only local nodes use this choice. URLs import as entry subscriptions. Shared routes retain their roles. Fixed exits require SOCKS5."))
                    }
                }
                item("check", contentType = "check") { Primary(s("预览配置", "Preview"), enabled = input.text.isNotBlank()) { host.parse(input.text.toString()) } }
            }
            item("ime", contentType = "ime") { Spacer(Modifier.imePadding()) }
        }
    }

    @Composable
    private fun Primary(label: String, enabled: Boolean = true, action: () -> Unit) {
        val disabledColor = disabledActionTextColor(LocalGlassColors.current)
        GlasmioButton(onClick = action, enabled = enabled, size = GlasmioButtonSize.Large,
            emphasis = GlassEmphasis.Prominent, modifier = Modifier.fillMaxWidth()) {
            if (enabled) Text(label) else Text(label, color = disabledColor)
        }
    }
}
