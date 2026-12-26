package local.pocketchat

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.capsule.ContinuousRoundedRectangle
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.scaffold.GlasmioProgressIndicator
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Plugin #1: Cloud Drive Downloader sheet launched strictly from the Extensions workbench.
 * Supports clipboard smart extraction (URL + 4-char password), isolated environment proxy routing,
 * Lanzou / 123Pan / Direct HTTP resolving, honest auth fallback, and transactional saving to Downloads.
 */
internal object CloudDrivePluginSheet {
    private val FILE_BADGE_SHAPE = RoundedCornerShape(9.dp)

    @JvmStatic
    fun show(
        a: Activity,
        plugin: PluginStore.InstalledPlugin? = null,
        initialInput: String = "",
        initialPassword: String = "",
        initialResult: CloudDriveResolver.ResolveResult? = null,
    ) {
        val s = a.settingsStrings()
        val envList = readCreatedEnvironments(a)
        val initialSlot = plugin?.record?.defaultSlot?.takeIf { slot -> slot >= 0 && envList.any { it.slot == slot } }
            ?: -1
        val defaultUa = plugin?.manifest?.rules?.optString("defaultUserAgent", "")?.ifBlank { PluginRouteClient.DEFAULT_UA }
            ?: PluginRouteClient.DEFAULT_UA
        val clipboardHint = if (initialInput.isBlank()) {
            val clip = readClipboardText(a)
            if (CloudDriveResolver.looksLikeCloudShare(clip)) clip else ""
        } else ""

        PocketGlasmioDialogs.sheet(a, s("网盘解析下载", "Cloud Drive Downloader"), bottomFade = false) { close ->
            val colors = LocalGlassColors.current
            val dark = colors.isDark
            val warm = AppAppearance.warm()
            val haptics = LocalHapticFeedback.current
            val scope = rememberCoroutineScope()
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

            val linkState = remember { TextFieldState(initialInput) }
            val pwdState = remember { TextFieldState(initialPassword) }
            val cookieState = remember { TextFieldState() }
            val uaState = remember { TextFieldState(defaultUa) }
            var showAdvanced by remember { mutableStateOf(false) }
            var clipBanner by remember { mutableStateOf(clipboardHint) }
            var selectedSlot by remember { mutableIntStateOf(initialSlot) }

            var resolving by remember { mutableStateOf(false) }
            var result by remember { mutableStateOf(initialResult) }
            var selectedIds by remember {
                mutableStateOf(
                    initialResult?.files?.filter { !it.requiresWebFallback }?.map { it.id }?.toSet().orEmpty()
                )
            }
            var error by remember { mutableStateOf("") }

            var downloading by remember { mutableStateOf(false) }
            var downloadStatus by remember { mutableStateOf("") }
            var downloadFraction by remember { mutableFloatStateOf(0f) }
            var savedCount by remember { mutableIntStateOf(0) }
            var pcOffloading by remember { mutableStateOf(false) }
            var pcOffloadNotice by remember { mutableStateOf("") }
            val hasPcPeer = remember { LumaLinkStore.hasTrustedPeers(a) }
            var activeTransfer by remember { mutableStateOf<BrowserDownloadTransfer?>(null) }

            DisposableEffect(Unit) {
                onDispose { activeTransfer?.cancel() }
            }

            val parsedPreview by remember {
                derivedStateOf {
                    CloudDriveResolver.extractShare(linkState.text.toString(), pwdState.text.toString())
                }
            }

            fun applyShareText(raw: String) {
                val extracted = CloudDriveResolver.extractShare(raw, "")
                if (extracted != null) {
                    linkState.setTextAndPlaceCursorAtEnd(extracted.url)
                    if (extracted.password.isNotEmpty() && pwdState.text.isEmpty()) {
                        pwdState.setTextAndPlaceCursorAtEnd(extracted.password)
                    }
                } else {
                    linkState.setTextAndPlaceCursorAtEnd(raw.trim())
                }
                clipBanner = ""
                error = ""
            }

            fun openInSelectedEnvironment(url: String) {
                if (url.isBlank() || !BrowserAddressPolicy.allowed(url)) return
                val targetSlot = selectedSlot.takeIf { it >= 0 } ?: AppSettings.defaultSlot(a).coerceAtLeast(0)
                val intent = EnvironmentOverviewUi.browserOpening(a, targetSlot).putExtra("url", url)
                close()
                a.startActivity(intent)
            }

            fun startResolve() {
                if (resolving || downloading) return
                val share = CloudDriveResolver.extractShare(linkState.text.toString(), pwdState.text.toString())
                if (share == null) {
                    error = s("请先粘贴有效的网盘分享链接或 HTTP 下载地址", "Paste a valid cloud-drive share link or HTTP URL")
                    return
                }
                if (share.password.isNotEmpty() && pwdState.text.isEmpty()) {
                    pwdState.setTextAndPlaceCursorAtEnd(share.password)
                }
                error = ""
                savedCount = 0
                resolving = true
                scope.launch {
                    val outcome = withContext(Dispatchers.IO) {
                        runCatching {
                            val route = PluginRouteClient.bind(a, selectedSlot, false)
                            val client = object : CloudDriveResolver.HttpClient {
                                override fun get(url: String, headers: Map<String, String>): CloudDriveResolver.HttpResponse {
                                    val r = PluginRouteClient.get(route, url, headers, 1024 * 1024)
                                    return CloudDriveResolver.HttpResponse(r.status, r.finalUrl, r.contentType, r.contentDisposition, r.contentLength, r.text())
                                }

                                override fun postForm(url: String, headers: Map<String, String>, formBody: String): CloudDriveResolver.HttpResponse {
                                    val r = PluginRouteClient.postForm(route, url, headers, formBody, 1024 * 1024)
                                    return CloudDriveResolver.HttpResponse(r.status, r.finalUrl, r.contentType, r.contentDisposition, r.contentLength, r.text())
                                }

                                override fun headOrProbe(url: String, headers: Map<String, String>): CloudDriveResolver.HttpResponse {
                                    val r = PluginRouteClient.headOrProbe(route, url, headers)
                                    return CloudDriveResolver.HttpResponse(r.status, r.finalUrl, r.contentType, r.contentDisposition, r.contentLength, "")
                                }
                            }
                            CloudDriveResolver.resolve(
                                share,
                                uaState.text.toString().ifBlank { defaultUa },
                                cookieState.text.toString(),
                                client,
                            )
                        }
                    }
                    resolving = false
                    outcome.onSuccess { res ->
                        result = res
                        selectedIds = res.files.filter { !it.requiresWebFallback }.map { it.id }.toSet()
                        error = ""
                    }.onFailure { err ->
                        error = err.message ?: s("链接解析失败，请稍后重试", "Failed to resolve link")
                    }
                }
            }

            fun downloadSelected() {
                val res = result ?: return
                val targets = res.files.filter { it.id in selectedIds && !it.requiresWebFallback && it.downloadUrl.isNotEmpty() }
                if (targets.isEmpty() || downloading) return
                downloading = true
                error = ""
                savedCount = 0
                downloadFraction = 0f
                scope.launch {
                    val outcome = withContext(Dispatchers.IO) {
                        runCatching {
                            val route = PluginRouteClient.bind(a, selectedSlot, false)
                            val ua = uaState.text.toString().ifBlank { defaultUa }
                            val cookie = cookieState.text.toString()
                            var done = 0
                            for ((index, item) in targets.withIndex()) {
                                val transfer = BrowserDownloadTransfer()
                                activeTransfer = transfer
                                var dlUrl = item.downloadUrl
                                if (item.extraNote == "lanzou_item") {
                                    val subShare = CloudDriveResolver.extractShare(dlUrl, pwdState.text.toString())
                                    if (subShare != null) {
                                        val client = object : CloudDriveResolver.HttpClient {
                                            override fun get(url: String, headers: Map<String, String>): CloudDriveResolver.HttpResponse {
                                                val r = PluginRouteClient.get(route, url, headers, 1024 * 1024)
                                                return CloudDriveResolver.HttpResponse(r.status, r.finalUrl, r.contentType, r.contentDisposition, r.contentLength, r.text())
                                            }
                                            override fun postForm(url: String, headers: Map<String, String>, formBody: String): CloudDriveResolver.HttpResponse {
                                                val r = PluginRouteClient.postForm(route, url, headers, formBody, 1024 * 1024)
                                                return CloudDriveResolver.HttpResponse(r.status, r.finalUrl, r.contentType, r.contentDisposition, r.contentLength, r.text())
                                            }
                                            override fun headOrProbe(url: String, headers: Map<String, String>): CloudDriveResolver.HttpResponse {
                                                val r = PluginRouteClient.headOrProbe(route, url, headers)
                                                return CloudDriveResolver.HttpResponse(r.status, r.finalUrl, r.contentType, r.contentDisposition, r.contentLength, "")
                                            }
                                        }
                                        val subRes = CloudDriveResolver.resolveLanzou(subShare, ua, cookie, client)
                                        if (subRes.files.isNotEmpty() && subRes.files[0].downloadUrl.isNotEmpty()) {
                                            dlUrl = subRes.files[0].downloadUrl
                                        }
                                    }
                                }
                                withContext(Dispatchers.Main) {
                                    downloadStatus = s(
                                        "正在下载 ${index + 1}/${targets.size} · ${item.name}",
                                        "Downloading ${index + 1}/${targets.size} · ${item.name}",
                                    )
                                }
                                PluginRouteClient.downloadAndSave(
                                    a,
                                    route,
                                    dlUrl,
                                    item.name,
                                    item.mime,
                                    item.userAgent.ifBlank { ua },
                                    item.referer,
                                    cookie,
                                    transfer,
                                ) { received, total ->
                                    val itemFrac = if (total > 0) (received.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0.5f
                                    val overall = (index + itemFrac) / targets.size.toFloat()
                                    a.runOnUiThread {
                                        downloadFraction = overall
                                        val pct = if (total > 0) " ${(itemFrac * 100).toInt()}%" else " ${PluginManifest.formatBytes(received)}"
                                        downloadStatus = s(
                                            "正在下载 ${index + 1}/${targets.size} · ${item.name}$pct",
                                            "Downloading ${index + 1}/${targets.size} · ${item.name}$pct",
                                        )
                                    }
                                }
                                done++
                            }
                            done
                        }
                    }
                    activeTransfer = null
                    downloading = false
                    outcome.onSuccess { count ->
                        savedCount = count
                        downloadFraction = 1f
                        downloadStatus = s("已保存 $count 个文件至下载中心", "Saved $count file(s) to Downloads")
                        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                    }.onFailure { err ->
                        error = err.message ?: s("下载未完成，请重试", "Download failed")
                    }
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
                                bottom = 24.dp,
                            ),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (clipBanner.isNotBlank()) {
                            val bannerBg = if (dark) Color(0xFF1B2F47) else if (warm) Color(0xFFEFE3D4) else Color(0xFFE8F1FD)
                            val bannerInk = if (dark) Color(0xFF6CB7FF) else if (warm) Color(0xFF8C4918) else Color(0xFF0062CC)
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(ContinuousRoundedRectangle(14.dp))
                                    .background(bannerBg)
                                    .clickable(role = Role.Button) { applyShareText(clipBanner) }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                SfIcon("doc.on.clipboard", null, size = 16.dp, tint = bannerInk)
                                Text(
                                    s("检测到剪贴板网盘链接，轻点一键填入", "Cloud link in clipboard — tap to fill"),
                                    style = PocketType.chip.copy(fontWeight = FontWeight.SemiBold),
                                    color = bannerInk,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                SfIcon("chevron.right", null, size = 12.dp, tint = bannerInk)
                            }
                        }

                        // Link + Password Input Card
                        PocketSheetCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                PluginInputWell(
                                    label = s("网盘分享口令 / 链接", "Share Text or Link"),
                                    state = linkState,
                                    placeholder = s("支持蓝奏云、123云盘、夸克、百度、阿里或直链…", "Paste Lanzou, 123Pan, Quark, Baidu, or direct URL…"),
                                    singleLine = false,
                                    minLines = 2,
                                    maxLines = 4,
                                )
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Box(Modifier.weight(1f)) {
                                        PluginInputWell(
                                            label = "",
                                            state = pwdState,
                                            placeholder = s("提取码（自动拆分，可留空）", "Password (auto-extracted)"),
                                            singleLine = true,
                                        )
                                    }
                                    PluginTonalActionPill(
                                        label = s("粘贴", "Paste"),
                                        icon = "doc.on.clipboard",
                                    ) {
                                        val clip = readClipboardText(a)
                                        if (clip.isNotBlank()) applyShareText(clip)
                                    }
                                    PluginTonalActionPill(
                                        label = if (resolving) s("解析中", "Parsing") else s("解析", "Resolve"),
                                        icon = "magnifyingglass",
                                        accent = true,
                                        enabled = !resolving && !downloading,
                                    ) { startResolve() }
                                }
                                val preview = parsedPreview
                                if (preview != null) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        SemanticStatusPill(preview.provider.label(s.english), StatusTone.NEUTRAL)
                                        if (preview.password.isNotEmpty()) {
                                            SemanticStatusPill(s("提取码 ${preview.password}", "Code ${preview.password}"), StatusTone.POSITIVE)
                                        }
                                    }
                                }
                            }
                        }

                        // Network Route (Direct standalone default, optional environment proxy)
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            PocketSheetGroupTitle(s("网络通道（默认直连，可选环境代理）", "Network Route (Direct default, optional proxy)"))
                            PluginEnvironmentChipRow(envList, selectedSlot) { selectedSlot = it }
                        }

                        // Collapsible Advanced Cookie / Login helper
                        val linkAccent = pluginInteractiveAccent()
                        PocketSheetGroupedList {
                            GlasmioListRow(
                                s("高级：附加网盘 Cookie / User-Agent", "Advanced: Cookie & User-Agent"),
                                leading = { SfIcon("slider.horizontal.3", null, size = 20.dp, tint = linkAccent) },
                                showTopSeparator = false,
                                showDisclosure = false,
                                trailing = {
                                    SfIcon(
                                        if (showAdvanced) "chevron.up" else "chevron.down",
                                        null,
                                        size = 12.dp,
                                        tint = colors.tertiaryContent,
                                    )
                                },
                                onClick = { showAdvanced = !showAdvanced },
                            )
                            if (showAdvanced) {
                                Column(
                                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    PluginInputWell(
                                        label = s("网盘 Cookie（可选）", "Drive Cookie (optional)"),
                                        state = cookieState,
                                        placeholder = s("粘贴目标网盘登录 Cookie（仅本次使用不落盘）", "Session cookie (in-memory only)"),
                                        singleLine = false,
                                        minLines = 2,
                                        maxLines = 3,
                                        monospace = true,
                                    )
                                    PluginInputWell(
                                        label = "User-Agent",
                                        state = uaState,
                                        placeholder = "Mozilla/5.0 ...",
                                        singleLine = true,
                                    )
                                    val loginUrl = parsedPreview?.provider?.loginUrl.orEmpty().ifBlank { "https://pan.quark.cn/" }
                                    PluginTonalActionPill(
                                        label = s("去所选环境登录网盘", "Sign in inside selected space"),
                                        icon = "safari",
                                        accent = true,
                                    ) { openInSelectedEnvironment(loginUrl) }
                                }
                            }
                        }

                        // Resolving indicator
                        if (resolving) {
                            PocketSheetCard(Modifier.fillMaxWidth()) {
                                Row(
                                    Modifier.fillMaxWidth().padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                                ) {
                                    GlasmioProgressIndicator()
                                    Text(s("正在通过所选环境网络解析链接…", "Resolving link via selected space…"), style = PocketType.rowTitle)
                                }
                            }
                        }

                        // Resolved Files List (2-row header so release titles never truncate!)
                        val res = result
                        if (res != null) {
                            Column(
                                Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    SemanticStatusPill(
                                        res.provider.label(s.english),
                                        if (res.files.isNotEmpty()) StatusTone.POSITIVE else StatusTone.WARNING,
                                    )
                                    val selectableIds = res.files.filter { !it.requiresWebFallback }.map { it.id }.toSet()
                                    if (selectableIds.size > 1) {
                                        val allSelected = selectedIds.containsAll(selectableIds)
                                        Text(
                                            if (allSelected) s("取消全选", "Clear") else s("全选", "Select all"),
                                            style = PocketType.chip.copy(fontWeight = FontWeight.SemiBold),
                                            color = linkAccent,
                                            modifier = Modifier
                                                .clickable(role = Role.Button) {
                                                    selectedIds = if (allSelected) emptySet() else selectableIds
                                                }
                                                .padding(horizontal = 6.dp, vertical = 2.dp),
                                        )
                                    }
                                }
                                Text(
                                    res.shareTitle.ifBlank { s("解析结果", "Resolved files") },
                                    style = PocketType.rowTitle.copy(fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                                    color = colors.content,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            if (res.notice.isNotBlank()) {
                                SettingsNotice(res.notice)
                            }

                            if (res.files.isNotEmpty()) {
                                PocketSheetGroupedList {
                                    res.files.forEachIndexed { idx, file ->
                                        val picked = file.id in selectedIds
                                        val ext = DownloadFileFormat.extension(file.name).uppercase(Locale.ROOT).take(4).ifBlank { "FILE" }
                                        val badgeColor = fileBadgeColorFor(ext)
                                        if (idx > 0) {
                                            Box(
                                                Modifier
                                                    .fillMaxWidth()
                                                    .padding(start = 62.dp, end = 14.dp)
                                                    .height(0.5.dp)
                                                    .background(colors.separator.copy(alpha = 0.55f)),
                                            )
                                        }
                                        Row(
                                            Modifier
                                                .fillMaxWidth()
                                                .clickable(enabled = !file.requiresWebFallback) {
                                                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                                    selectedIds = if (picked) selectedIds - file.id else selectedIds + file.id
                                                }
                                                .semantics { selected = picked }
                                                .padding(horizontal = 14.dp, vertical = 11.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(11.dp),
                                        ) {
                                            Box(
                                                Modifier
                                                    .size(38.dp)
                                                    .clip(FILE_BADGE_SHAPE)
                                                    .background(badgeColor.copy(alpha = if (dark) 0.24f else 0.12f))
                                                    .border(0.75.dp, badgeColor.copy(alpha = 0.35f), FILE_BADGE_SHAPE),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Text(
                                                    ext,
                                                    color = if (dark) Color.White else badgeColor,
                                                    fontSize = 9.5.sp,
                                                    fontWeight = FontWeight.ExtraBold,
                                                    maxLines = 1,
                                                )
                                            }
                                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                                Text(
                                                    file.name,
                                                    style = PocketType.rowTitle,
                                                    color = colors.content,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                                val meta = listOf(
                                                    file.sizeLabel,
                                                    if (file.requiresWebFallback) s("需网页会话下载", "Requires web auth") else s("可直连下载", "Direct ready"),
                                                ).filter { it.isNotBlank() }.joinToString(" · ")
                                                Text(meta, style = PocketType.rowSubtitle, color = colors.secondaryContent, maxLines = 1)
                                            }
                                            if (!file.requiresWebFallback) {
                                                SfIcon(
                                                    if (picked) "checkmark.circle.fill" else "circle",
                                                    null,
                                                    size = 22.dp,
                                                    tint = if (picked) linkAccent else colors.tertiaryContent,
                                                )
                                            }
                                        }
                                    }
                                }
                            } else if (res.requiresAuth) {
                                PocketSheetCard(Modifier.fillMaxWidth()) {
                                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Text(
                                            s("建议在所选隔离环境中打开网页下载", "Open in selected space to download"),
                                            style = PocketType.rowTitle.copy(fontWeight = FontWeight.SemiBold),
                                            color = colors.content,
                                        )
                                        Text(
                                            s("打开后将使用当前环境的独立登录态与代理线路，下载文件仍会自动汇入下载中心。",
                                                "Uses the selected space's login session and proxy route; downloaded files still appear in Downloads."),
                                            style = PocketType.rowSubtitle,
                                            color = colors.secondaryContent,
                                        )
                                        PluginTonalActionPill(
                                            label = s("在环境中打开网页下载", "Open share page in space"),
                                            icon = "safari",
                                            accent = true,
                                        ) { openInSelectedEnvironment(res.shareUrl) }
                                    }
                                }
                            }
                        }

                        // Download progress / saved banner
                        if (downloading || savedCount > 0) {
                            PocketSheetCard(Modifier.fillMaxWidth()) {
                                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            downloadStatus,
                                            style = PocketType.rowSubtitle.copy(fontWeight = FontWeight.Medium),
                                            color = colors.content,
                                            modifier = Modifier.weight(1f),
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (savedCount > 0 && !downloading) {
                                            PluginTonalActionPill(
                                                label = s("去下载中心查看", "View Downloads"),
                                                icon = "arrow.down.circle",
                                                accent = true,
                                            ) {
                                                close()
                                                WorkspaceNavigation.selectPage(a, AppHub.EXTENSIONS, AppHub.DOWNLOADS)
                                            }
                                        }
                                    }
                                    if (downloading) {
                                        Box(
                                            Modifier
                                                .fillMaxWidth()
                                                .height(6.dp)
                                                .clip(CircleShape)
                                                .background(if (dark) Color(0xFF2C2C34) else Color(0xFFE4E4EA)),
                                        ) {
                                            Box(
                                                Modifier
                                                    .fillMaxHeight()
                                                    .fillMaxWidth(downloadFraction.coerceIn(0.05f, 1f))
                                                    .clip(CircleShape)
                                                    .background(colors.accent),
                                            )
                                        }
                                    }
                                }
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

                // Pinned opaque unwashed bottom CTA footer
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
                    if (pcOffloadNotice.isNotBlank()) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                pcOffloadNotice,
                                style = PocketType.rowSubtitle.copy(fontWeight = FontWeight.Medium),
                                color = if (dark) Color(0xFF34D38B) else Color(0xFF17602E),
                                modifier = Modifier.weight(1f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            PocketLinkSecondaryButton(
                                label = s("查看队列", "Queue"),
                                onClick = {
                                    close()
                                    PcRemoteTransferSheet.show(a, null, initialTab = 0)
                                },
                                compact = true,
                            )
                        }
                    }
                    val res = result
                    val readyCount = res?.files?.count { it.id in selectedIds && !it.requiresWebFallback } ?: 0
                    when {
                        downloading -> {
                            NetworkSubmit(s("正在下载保存至下载中心…", "Downloading to Downloads…"), busy = true) {}
                        }
                        res != null && readyCount > 0 -> {
                            NetworkSubmit(s("加入下载中心 ($readyCount)", "Save to Downloads ($readyCount)")) {
                                downloadSelected()
                            }
                        }
                        res != null && res.requiresAuth && res.shareUrl.isNotBlank() -> {
                            NetworkSubmit(s("在环境中打开网页下载", "Open in Space Browser")) {
                                openInSelectedEnvironment(res.shareUrl)
                            }
                        }
                        else -> {
                            NetworkSubmit(s("解析网盘链接", "Resolve Share Link"), busy = resolving) {
                                startResolve()
                            }
                        }
                    }
                    if (hasPcPeer && !downloading) {
                        PocketLinkSecondaryButton(
                            label = if (pcOffloading) s("正在提交至电脑代下…", "Submitting to PC…")
                            else s("交给电脑高速代下", "Offload to PC (17 Drives)"),
                            enabled = !pcOffloading,
                            onClick = {
                                val urlPart = linkState.text.toString().trim()
                                val pwdPart = pwdState.text.toString().trim()
                                if (urlPart.isEmpty()) {
                                    error = s("请先粘贴网盘分享链接", "Paste a cloud-drive link first")
                                    return@PocketLinkSecondaryButton
                                }
                                val raw = if (pwdPart.isNotEmpty() && !urlPart.contains(pwdPart)) {
                                    "$urlPart 提取码:$pwdPart"
                                } else urlPart
                                pcOffloading = true
                                error = ""
                                pcOffloadNotice = ""
                                LumaLinkManager.submitRemoteDownload(a, "cloud", raw, "", "", false) { ok, _, msg ->
                                    pcOffloading = false
                                    if (ok) pcOffloadNotice = msg else error = msg
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }
    }

    private fun fileBadgeColorFor(ext: String): Color = when (ext) {
        "APK", "APKS" -> Color(0xFF15803D)
        "PDF" -> Color(0xFFD13438)
        "DOC", "DOCX" -> Color(0xFF2563EB)
        "XLS", "XLSX", "CSV" -> Color(0xFF15803D)
        "PPT", "PPTX" -> Color(0xFFC2410C)
        "ZIP", "RAR", "7Z", "TAR" -> Color(0xFFB45309)
        "MP4", "MKV", "MOV" -> Color(0xFF7C3AED)
        "MP3", "M4A", "FLAC", "WAV" -> Color(0xFFBE185D)
        "PNG", "JPG", "WEBP" -> Color(0xFFB45309)
        else -> Color(0xFF4B5563)
    }
}
