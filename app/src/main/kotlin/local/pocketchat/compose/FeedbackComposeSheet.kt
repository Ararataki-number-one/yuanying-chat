package local.pocketchat

import android.app.Activity
import android.content.Intent
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.selection.SelectionContainer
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.kyant.capsule.ContinuousRoundedRectangle
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.delay

/** A local draft and an explicit preview. Only the user can publish the issue on GitHub. */
internal object FeedbackComposeSheet {
    private const val ISSUES_DISPLAY = "github.com/Ararataki-number-one/yuanying-chat/issues"

    private class Draft(val a: Activity) {
        private val saved = J.parse(AppSettings.get(a, FeedbackUi.DRAFT, "{}"))
        var suggestion by mutableStateOf(saved.optBoolean("suggestion"))
        var title by mutableStateOf(saved.optString("title"))
        val detailsField = TextFieldState(saved.optString("details"))
        val details get() = detailsField.text.toString()
        var device by mutableStateOf(saved.optBoolean("system", false))
        // Require an explicit choice for diagnostics each time a draft is opened.
        var diagnostics by mutableStateOf(false)
        val version = AppVersion.name(a)
        val deviceName = Build.MANUFACTURER + " " + Build.MODEL + " / Android " + Build.VERSION.RELEASE
        val summary = DiagnosticReport.sanitize(
            "Android API " + Build.VERSION.SDK_INT + " · " + BrowserActivity.providerVersion() +
                " · " + PocketRustCore.statusSummary()
        )

        fun save() {
            AppSettings.put(a, FeedbackUi.DRAFT, J.obj(
                "suggestion", suggestion, "title", title, "details", details, "system", device
            ).toString())
        }

        fun report(): FeedbackReport {
            val system = listOfNotNull(deviceName.takeIf { device }, summary.takeIf { diagnostics })
            return FeedbackReport(suggestion, title, details, version, system.joinToString("\n"))
        }
    }

    @Composable
    private fun feedbackSheetCanvas(): Color {
        val colors = LocalGlassColors.current
        return when {
            AppAppearance.warm() -> colors.groupedBackground
            colors.isDark -> Color(0xFF1C1C1E)
            else -> Color(0xFFF5F5F4)
        }
    }

    @JvmStatic
    fun show(a: Activity) {
        val draft = Draft(a)
        val s = a.settingsStrings()
        PocketGlasmioDialogs.sheet(a, s("问题与建议", "Feedback"), draft::save, bottomFade = false) { close ->
            var error by remember { mutableStateOf("") }
            val sheetCanvas = feedbackSheetCanvas()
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
                                bottom = 24.dp,
                            ),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        PocketSegmentedControl(
                            listOf(false to s("问题反馈", "Problem"), true to s("功能建议", "Suggestion")),
                            draft.suggestion,
                            { draft.suggestion = it },
                            Modifier.fillMaxWidth(),
                        )
                        Fields(s, draft) { error = "" }
                        SettingsNotice(
                            s(
                                "反馈将同步打开 GitHub Issues 提交页并附带版本号，请勿填写密码、订阅链接等私密信息。",
                                "Opens a prefilled GitHub Issue with your app version. Omit passwords, subscription links and private info.",
                            )
                        )
                        PocketSheetGroupTitle(s("随附信息", "Include with feedback"))
                        PocketSheetGroupedList {
                            SettingsToggle(s("设备与系统", "Device and OS"), draft.device, draft.deviceName, first = true) { draft.device = it }
                            SettingsToggle(s("脱敏诊断摘要", "Redacted diagnostics"), draft.diagnostics, draft.summary) { draft.diagnostics = it }
                        }
                        PocketSheetGroupedList {
                            GlasmioListRow(
                                s("保存草稿并返回", "Save draft"),
                                systemName = "square.and.arrow.down",
                                showTopSeparator = false,
                                showDisclosure = false,
                                onClick = {
                                    draft.save()
                                    close()
                                },
                            )
                            GlasmioListRow(
                                s("查看反馈与处理进度", "View issues on GitHub"),
                                subtitle = ISSUES_DISPLAY,
                                systemName = "exclamationmark.bubble",
                                onClick = {
                                    draft.save()
                                    if (!openOrCopy(a, FeedbackReport.ISSUES)) {
                                        error = s("未找到可用浏览器，已复制 GitHub Issues 链接。", "No browser found; copied the GitHub Issues link.")
                                    }
                                },
                            )
                            if (draft.title.isNotEmpty() || draft.details.isNotEmpty()) {
                                GlasmioListRow(
                                    s("清空草稿", "Clear draft"),
                                    systemName = "trash",
                                    titleColor = GlasmioTheme.colors.destructive,
                                    showDisclosure = false,
                                    onClick = {
                                        PocketGlasmioDialogs.alert(
                                            a,
                                            s("清空反馈草稿？", "Clear draft?"),
                                            s("标题和详细说明将被清除，无法恢复。", "This permanently clears the title and description."),
                                            s("清空", "Clear"),
                                            true,
                                        ) {
                                            draft.title = ""
                                            draft.detailsField.edit { replace(0, length, "") }
                                            draft.save()
                                            error = ""
                                        }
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
                            bottom = if (imeOpen) 10.dp else sheetPadding.calculateBottomPadding() + 14.dp,
                        ),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SettingsNotice(error, true)
                    NetworkSubmit(s("预览反馈", "Preview feedback")) {
                        draft.save()
                        val report = draft.report()
                        if (report.error().isEmpty()) {
                            error = ""
                            preview(a, report)
                        } else {
                            error = s(report.error(), "Enter both a title and a description within the limits.")
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun Fields(s: WorkspaceStrings, draft: Draft, edited: () -> Unit) {
        val colors = LocalGlassColors.current
        val subject = s("标题", "Title")
        val details = s("详细说明", "Description")
        val wellShape = remember { ContinuousRoundedRectangle(12.dp) }
        val titleBringIntoView = remember { BringIntoViewRequester() }
        val bodyBringIntoView = remember { BringIntoViewRequester() }
        var titleFocused by remember { mutableStateOf(false) }
        var bodyFocused by remember { mutableStateOf(false) }

        LaunchedEffect(titleFocused) {
            if (titleFocused) {
                delay(180)
                titleBringIntoView.bringIntoView()
            }
        }
        LaunchedEffect(bodyFocused, draft.details.length) {
            if (bodyFocused) {
                delay(160)
                bodyBringIntoView.bringIntoView()
            }
        }

        PocketSheetGroupedList {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FieldHeading(subject, draft.title.length, FeedbackReport.TITLE_LIMIT)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .bringIntoViewRequester(titleBringIntoView)
                        .clip(wellShape)
                        .background(pocketInputWellFill(colors))
                        .border(
                            if (titleFocused) 1.25.dp else 0.75.dp,
                            pocketInputWellBorder(colors, titleFocused),
                            wellShape,
                        )
                        .padding(12.dp),
                ) {
                    BasicTextField(
                        value = draft.title,
                        onValueChange = { draft.title = it.take(FeedbackReport.TITLE_LIMIT); edited() },
                        singleLine = true,
                        textStyle = IosTypography.body.copy(color = colors.content),
                        cursorBrush = SolidColor(colors.accent),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { titleFocused = it.isFocused }
                            .semantics { contentDescription = subject },
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        decorationBox = { field ->
                            Box {
                                if (draft.title.isEmpty()) {
                                    Text(
                                        if (draft.suggestion) s("你希望增加什么功能？", "What would you like to add?")
                                        else s("遇到了什么问题？", "What went wrong?"),
                                        color = colors.secondaryContent,
                                        style = IosTypography.body,
                                    )
                                }
                                field()
                            }
                        },
                    )
                }
                FieldHeading(details, draft.details.length, FeedbackReport.DETAIL_LIMIT)
                // GlasmioTextField is single-line. Keep multiline editing and selection for the body.
                LaunchedEffect(draft.details) { edited() }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .bringIntoViewRequester(bodyBringIntoView)
                        .clip(wellShape)
                        .background(pocketInputWellFill(colors))
                        .border(
                            if (bodyFocused) 1.25.dp else 0.75.dp,
                            pocketInputWellBorder(colors, bodyFocused),
                            wellShape,
                        )
                        .padding(12.dp),
                ) {
                    BasicTextField(
                        state = draft.detailsField,
                        inputTransformation = InputTransformation {
                            if (length > FeedbackReport.DETAIL_LIMIT) replace(FeedbackReport.DETAIL_LIMIT, length, "")
                        },
                        textStyle = IosTypography.body.copy(color = colors.content),
                        cursorBrush = SolidColor(colors.accent),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { bodyFocused = it.isFocused }
                            .semantics { contentDescription = details },
                        lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 3, maxHeightInLines = 6),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        decorator = { field ->
                            Box {
                                if (draft.details.isEmpty()) {
                                    Text(
                                        if (draft.suggestion) s("描述使用场景和希望改善的体验…", "Describe the use case and improvement…")
                                        else s("描述操作步骤、预期结果与实际结果…", "Describe the steps, expected result and actual result…"),
                                        color = colors.secondaryContent,
                                        style = IosTypography.body,
                                    )
                                }
                                field()
                            }
                        },
                    )
                }
            }
        }
    }

    @Composable
    private fun FieldHeading(label: String, count: Int, limit: Int) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, modifier = Modifier.weight(1f), style = IosTypography.headline)
            Text(
                "$count / $limit",
                style = IosTypography.caption1.copy(fontFeatureSettings = "tnum"),
                color = if (count >= limit) GlasmioTheme.colors.destructive else LocalGlassColors.current.secondaryContent,
            )
        }
    }

    private fun openOrCopy(a: Activity, url: String): Boolean = try {
        a.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addCategory(Intent.CATEGORY_BROWSABLE))
        true
    } catch (_: android.content.ActivityNotFoundException) {
        FeedbackUi.copy(a, url)
        false
    } catch (_: SecurityException) {
        FeedbackUi.copy(a, url)
        false
    }

    private fun preview(a: Activity, report: FeedbackReport) {
        val s = a.settingsStrings()
        val body = report.body()
        val url = report.url()
        PocketGlasmioDialogs.sheet(a, s("预览公开反馈", "Preview public issue"), bottomFade = false) { close ->
            var error by remember { mutableStateOf("") }
            var copied by remember { mutableStateOf(false) }
            val sheetCanvas = feedbackSheetCanvas()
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
                                bottom = 24.dp,
                            ),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        PocketSheetCard(Modifier.fillMaxWidth()) {
                            SelectionContainer {
                                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Text(report.issueTitle(), style = IosTypography.headline)
                                    Text(body, style = IosTypography.body)
                                }
                            }
                        }
                        SettingsNotice(
                            s(
                                "登录 GitHub 并提交后，标题、正文、分类标签与随附信息将公开。草稿将保存在本机。",
                                "After you sign in and submit on GitHub, the issue, label and included info will be public. Your local draft is kept.",
                            )
                        )
                        if (url == null) {
                            SettingsNotice(
                                s(
                                    "正文较长，打开 GitHub 后请粘贴已复制的内容。",
                                    "This is a long report. Paste the copied body after opening GitHub.",
                                )
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            GlasmioButton(onClick = { FeedbackUi.copy(a, body); copied = true }, modifier = Modifier.weight(1f)) {
                                Text(if (copied) s("已复制", "Copied") else s("复制正文", "Copy"))
                            }
                            GlasmioButton(
                                onClick = {
                                    val share = Intent(Intent.ACTION_SEND).setType("text/plain")
                                        .putExtra(Intent.EXTRA_SUBJECT, report.issueTitle())
                                        .putExtra(Intent.EXTRA_TEXT, body)
                                    try {
                                        a.startActivity(Intent.createChooser(share, s("导出反馈", "Export feedback")))
                                    } catch (_: RuntimeException) {
                                        error = s("无法导出，请复制正文。", "Could not export. Copy the text instead.")
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            ) { Text(s("导出", "Export")) }
                        }
                        GlasmioButton(onClick = close, modifier = Modifier.fillMaxWidth()) {
                            Text(s("返回修改", "Edit"))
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
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SettingsNotice(error, true)
                    NetworkSubmit(
                        if (url == null) s("复制并打开提交页", "Copy and open GitHub")
                        else s("打开 GitHub 提交", "Continue on GitHub")
                    ) {
                        if (url == null) {
                            FeedbackUi.copy(a, body)
                            copied = true
                        }
                        if (!openOrCopy(a, url ?: report.baseUrl())) {
                            error = s("未找到可用浏览器，已复制 GitHub 提交链接。", "No browser found; copied the GitHub link.")
                        }
                    }
                }
            }
        }
    }
}
