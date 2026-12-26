package local.pocketchat

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Plugin #2: Video & Media Downloader sheet launched strictly from the Extensions workbench.
 * Supports share-copy auto extraction (Bilibili, Xiaohongshu, Douyin, Weibo, HLS .m3u8, direct media),
 * environment proxy routing via AppUpdateRoute, Android native MediaMuxer lossless DASH MP4 remux,
 * HLS sequential merging, gallery batch download, and transactional saving to Downloads.
 */
internal object VideoDownloaderPluginSheet {
    @OptIn(ExperimentalLayoutApi::class)
    @JvmStatic
    fun show(
        a: Activity,
        plugin: PluginStore.InstalledPlugin? = null,
        initialInput: String = "",
        initialResult: MediaLinkResolver.MediaResult? = null,
    ) {
        val s = a.settingsStrings()
        val envList = readCreatedEnvironments(a)
        val initialSlot = plugin?.record?.defaultSlot?.takeIf { slot -> slot >= 0 && envList.any { it.slot == slot } }
            ?: -1
        val defaultUa = plugin?.manifest?.rules?.optString("defaultUserAgent", "")?.ifBlank { PluginRouteClient.DEFAULT_UA }
            ?: PluginRouteClient.DEFAULT_UA
        val clipboardHint = if (initialInput.isBlank()) {
            val clip = readClipboardText(a)
            if (MediaLinkResolver.looksLikeMediaShare(clip)) clip else ""
        } else ""

        PocketGlasmioDialogs.sheet(a, s("视频与图文下载", "Video & Media Downloader"), bottomFade = false) { close ->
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

            val inputState = remember { TextFieldState(initialInput) }
            val cookieState = remember { TextFieldState() }
            val uaState = remember { TextFieldState(defaultUa) }
            var showAdvanced by remember { mutableStateOf(false) }
            var clipBanner by remember { mutableStateOf(clipboardHint) }
            var selectedSlot by remember { mutableIntStateOf(initialSlot) }

            var resolving by remember { mutableStateOf(false) }
            var result by remember { mutableStateOf(initialResult) }
            var selectedStreamId by remember { mutableStateOf(initialResult?.streams?.firstOrNull()?.id.orEmpty()) }
            var selectedImageIds by remember {
                mutableStateOf(initialResult?.images?.map { it.id }?.toSet().orEmpty())
            }
            var error by remember { mutableStateOf("") }

            var downloading by remember { mutableStateOf(false) }
            var downloadStage by remember { mutableStateOf("") }
            var downloadFraction by remember { mutableFloatStateOf(0f) }
            var savedLabel by remember { mutableStateOf("") }
            var pcOffloading by remember { mutableStateOf(false) }
            var pcOffloadNotice by remember { mutableStateOf("") }
            val hasPcPeer = remember { LumaLinkStore.hasTrustedPeers(a) }
            val cancelFlag = remember { AtomicBoolean(false) }
            var activeTransfer by remember { mutableStateOf<BrowserDownloadTransfer?>(null) }

            DisposableEffect(Unit) {
                onDispose {
                    cancelFlag.set(true)
                    activeTransfer?.cancel()
                }
            }

            val parsedPreview by remember {
                derivedStateOf { MediaLinkResolver.extractLink(inputState.text.toString()) }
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
                val extracted = MediaLinkResolver.extractLink(inputState.text.toString())
                if (extracted == null) {
                    error = s("请先粘贴视频、图集分享口令或 .m3u8 / 媒体直链", "Paste a video/gallery share link or direct media URL")
                    return
                }
                error = ""
                savedLabel = ""
                resolving = true
                scope.launch {
                    val outcome = withContext(Dispatchers.IO) {
                        runCatching {
                            val route = PluginRouteClient.bind(a, selectedSlot, false)
                            val client = object : MediaLinkResolver.HttpClient {
                                override fun resolveRedirect(url: String, headers: Map<String, String>): String =
                                    PluginRouteClient.resolveRedirectUrl(route, url, headers)

                                override fun get(url: String, headers: Map<String, String>): CloudDriveResolver.HttpResponse {
                                    val r = PluginRouteClient.get(route, url, headers, 1536 * 1024)
                                    return CloudDriveResolver.HttpResponse(r.status, r.finalUrl, r.contentType, r.contentDisposition, r.contentLength, r.text())
                                }

                                override fun headOrProbe(url: String, headers: Map<String, String>): CloudDriveResolver.HttpResponse {
                                    val r = PluginRouteClient.headOrProbe(route, url, headers)
                                    return CloudDriveResolver.HttpResponse(r.status, r.finalUrl, r.contentType, r.contentDisposition, r.contentLength, "")
                                }
                            }
                            MediaLinkResolver.resolve(
                                extracted,
                                uaState.text.toString().ifBlank { defaultUa },
                                cookieState.text.toString(),
                                client,
                            )
                        }
                    }
                    resolving = false
                    outcome.onSuccess { res ->
                        result = res
                        selectedStreamId = res.streams.firstOrNull()?.id.orEmpty()
                        selectedImageIds = res.images.map { it.id }.toSet()
                        error = ""
                    }.onFailure { err ->
                        error = err.message ?: s("媒体解析失败，请稍后重试", "Failed to resolve media")
                    }
                }
            }

            fun startDownload() {
                val res = result ?: return
                if (downloading) return
                val stream = res.streams.firstOrNull { it.id == selectedStreamId } ?: res.streams.firstOrNull()
                val images = res.images.filter { it.id in selectedImageIds }
                if (stream == null && images.isEmpty()) return

                cancelFlag.set(false)
                downloading = true
                error = ""
                savedLabel = ""
                downloadFraction = 0f

                scope.launch {
                    val outcome = withContext(Dispatchers.IO) {
                        runCatching {
                            val route = PluginRouteClient.bind(a, selectedSlot, false)
                            val ua = uaState.text.toString().ifBlank { defaultUa }
                            val cookie = cookieState.text.toString()
                            val safeBaseTitle = DownloadFileFormat.safeName(res.title.ifBlank { "PocketChat_Media" })

                            if (stream != null) {
                                when {
                                    stream.isHls -> {
                                        withContext(Dispatchers.Main) {
                                            downloadStage = s("正在解析并拉取 HLS 分片…", "Fetching HLS segments…")
                                        }
                                        HlsSegmentDownloader.downloadAndSave(
                                            a,
                                            route,
                                            stream.videoUrl,
                                            safeBaseTitle,
                                            stream.userAgent.ifBlank { ua },
                                            stream.referer,
                                            cookie,
                                            { cancelFlag.get() },
                                        ) { done, total, bytes ->
                                            a.runOnUiThread {
                                                downloadFraction = if (total > 0) done.toFloat() / total.toFloat() else 0.5f
                                                downloadStage = s(
                                                    "正在下载 HLS 分片 $done / $total · ${PluginManifest.formatBytes(bytes)}",
                                                    "Downloading HLS $done / $total · ${PluginManifest.formatBytes(bytes)}",
                                                )
                                            }
                                        }
                                        s("已合并 HLS 视频并保存至下载中心", "Saved merged HLS video to Downloads")
                                    }

                                    stream.needsDashMux() -> {
                                        val cacheDir = PluginRouteClient.pluginCacheDir(a)
                                        var vFile: File? = null
                                        var aFile: File? = null
                                        var outMp4: File? = null
                                        try {
                                            val transferV = BrowserDownloadTransfer()
                                            activeTransfer = transferV
                                            val routeV = object : BrowserDownloadTransfer.Route {
                                                override fun current() = !cancelFlag.get()
                                                override fun open(target: java.net.URL) = route.open(target).apply {
                                                    if (stream.referer.isNotEmpty()) setRequestProperty("Referer", stream.referer)
                                                }
                                            }
                                            withContext(Dispatchers.Main) {
                                                downloadStage = s("正在下载视频轨…", "Downloading video track…")
                                            }
                                            val vRes = transferV.fetch(
                                                stream.videoUrl,
                                                stream.userAgent.ifBlank { ua },
                                                "",
                                                "video/mp4",
                                                -1L,
                                                cacheDir,
                                                routeV,
                                                { cookie },
                                            ) { received, total ->
                                                val p = if (total > 0) (received.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0.35f
                                                a.runOnUiThread {
                                                    downloadFraction = p * 0.65f
                                                    val pct = if (total > 0) " ${(p * 100).toInt()}%" else " ${PluginManifest.formatBytes(received)}"
                                                    downloadStage = s("正在下载视频轨$pct", "Downloading video track$pct")
                                                }
                                            }
                                            vFile = vRes.file

                                            val transferA = BrowserDownloadTransfer()
                                            activeTransfer = transferA
                                            withContext(Dispatchers.Main) {
                                                downloadStage = s("正在下载音频轨…", "Downloading audio track…")
                                            }
                                            val aRes = transferA.fetch(
                                                stream.audioUrl,
                                                stream.userAgent.ifBlank { ua },
                                                "",
                                                "audio/mp4",
                                                -1L,
                                                cacheDir,
                                                routeV,
                                                { cookie },
                                            ) { received, total ->
                                                val p = if (total > 0) (received.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0.5f
                                                a.runOnUiThread {
                                                    downloadFraction = 0.65f + p * 0.20f
                                                    val pct = if (total > 0) " ${(p * 100).toInt()}%" else " ${PluginManifest.formatBytes(received)}"
                                                    downloadStage = s("正在下载音频轨$pct", "Downloading audio track$pct")
                                                }
                                            }
                                            aFile = aRes.file

                                            withContext(Dispatchers.Main) {
                                                downloadFraction = 0.90f
                                                downloadStage = s("正在通过原生 MediaMuxer 无损封装 MP4…", "Losslessly muxing MP4 via MediaMuxer…")
                                            }
                                            outMp4 = File.createTempFile("dash-muxed-", ".mp4", cacheDir)
                                            DashMediaMuxer.muxToMp4(vFile, aFile, outMp4) { cancelFlag.get() }
                                            val finalName = if (safeBaseTitle.lowercase().endsWith(".mp4")) safeBaseTitle else "$safeBaseTitle.mp4"
                                            PluginRouteClient.saveLocalFileToDownloads(a, route.slot, outMp4, finalName, "video/mp4", res.pageUrl)
                                            s("已完成无损封装并保存至下载中心", "Muxed & saved MP4 to Downloads")
                                        } finally {
                                            vFile?.delete()
                                            aFile?.delete()
                                            outMp4?.delete()
                                        }
                                    }

                                    else -> {
                                        val transfer = BrowserDownloadTransfer()
                                        activeTransfer = transfer
                                        val dlUrl = if (stream.isAudioOnly) stream.audioUrl else stream.videoUrl
                                        val suffix = "." + stream.ext.ifBlank { "mp4" }
                                        val finalName = if (safeBaseTitle.lowercase().endsWith(suffix)) safeBaseTitle else safeBaseTitle + suffix
                                        withContext(Dispatchers.Main) {
                                            downloadStage = s("正在下载 $finalName…", "Downloading $finalName…")
                                        }
                                        PluginRouteClient.downloadAndSave(
                                            a,
                                            route,
                                            dlUrl,
                                            finalName,
                                            stream.mime,
                                            stream.userAgent.ifBlank { ua },
                                            stream.referer,
                                            cookie,
                                            transfer,
                                        ) { received, total ->
                                            val p = if (total > 0) (received.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0.5f
                                            a.runOnUiThread {
                                                downloadFraction = p
                                                val pct = if (total > 0) " ${(p * 100).toInt()}%" else " ${PluginManifest.formatBytes(received)}"
                                                downloadStage = s("正在下载 $finalName$pct", "Downloading $finalName$pct")
                                            }
                                        }
                                        s("已保存至下载中心", "Saved to Downloads")
                                    }
                                }
                            } else {
                                var count = 0
                                for ((idx, img) in images.withIndex()) {
                                    if (cancelFlag.get()) throw java.io.IOException("下载已取消")
                                    val transfer = BrowserDownloadTransfer()
                                    activeTransfer = transfer
                                    withContext(Dispatchers.Main) {
                                        downloadFraction = idx.toFloat() / images.size.toFloat()
                                        downloadStage = s("正在保存图片 ${idx + 1}/${images.size}…", "Saving image ${idx + 1}/${images.size}…")
                                    }
                                    PluginRouteClient.downloadAndSave(
                                        a, route, img.url, img.name, img.mime, ua, img.referer, cookie, transfer,
                                    ) { _, _ -> }
                                    count++
                                }
                                s("已保存 $count 张高清图片至下载中心", "Saved $count image(s) to Downloads")
                            }
                        }
                    }
                    activeTransfer = null
                    downloading = false
                    outcome.onSuccess { msg ->
                        savedLabel = msg
                        downloadFraction = 1f
                        downloadStage = msg
                        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                    }.onFailure { err ->
                        error = err.message ?: s("下载失败，请稍后重试", "Download failed")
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
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (clipBanner.isNotBlank()) {
                            val bannerBg = if (dark) Color(0xFF282038) else if (warm) Color(0xFFEFE3D4) else Color(0xFFF3EEFF)
                            val bannerInk = if (dark) Color(0xFFC084FC) else if (warm) Color(0xFF8C4918) else Color(0xFF7C3AED)
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(ContinuousRoundedRectangle(14.dp))
                                    .background(bannerBg)
                                    .clickable(role = Role.Button) {
                                        inputState.setTextAndPlaceCursorAtEnd(clipBanner.trim())
                                        clipBanner = ""
                                        error = ""
                                    }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                SfIcon("doc.on.clipboard", null, size = 16.dp, tint = bannerInk)
                                Text(
                                    s("检测到剪贴板视频 / 图文口令，轻点一键填入", "Media link in clipboard — tap to fill"),
                                    style = PocketType.chip.copy(fontWeight = FontWeight.SemiBold),
                                    color = bannerInk,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                SfIcon("chevron.right", null, size = 12.dp, tint = bannerInk)
                            }
                        }

                        // Share Copy / Link Input Card
                        PocketSheetCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                PluginInputWell(
                                    label = s("粘贴分享口令或视频 / 图集 / .m3u8 链接", "Paste Share Text or Media URL"),
                                    state = inputState,
                                    placeholder = s("支持 B站、小红书、抖音、微博、HLS(.m3u8) 与直链…", "Bilibili, Xiaohongshu, Douyin, Weibo, HLS, or direct media…"),
                                    singleLine = false,
                                    minLines = 2,
                                    maxLines = 4,
                                )
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    val preview = parsedPreview
                                    if (preview != null) {
                                        SemanticStatusPill(
                                            preview.platform.label(s.english) + (if (preview.bvid.isNotEmpty()) " · ${preview.bvid}" else ""),
                                            StatusTone.NEUTRAL,
                                        )
                                    } else {
                                        Spacer(Modifier.width(1.dp))
                                    }
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        PluginTonalActionPill(label = s("粘贴", "Paste"), icon = "doc.on.clipboard") {
                                            val clip = readClipboardText(a)
                                            if (clip.isNotBlank()) {
                                                inputState.setTextAndPlaceCursorAtEnd(clip.trim())
                                                clipBanner = ""
                                                error = ""
                                            }
                                        }
                                        PluginTonalActionPill(
                                            label = if (resolving) s("解析中", "Parsing") else s("解析", "Resolve"),
                                            icon = "magnifyingglass",
                                            accent = true,
                                            enabled = !resolving && !downloading,
                                        ) { startResolve() }
                                    }
                                }
                            }
                        }

                        // Network Route Selector
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            PocketSheetGroupTitle(s("网络通道（默认直连，海外站点可选代理环境）", "Network Route (Direct default, optional proxy)"))
                            PluginEnvironmentChipRow(envList, selectedSlot) { selectedSlot = it }
                        }

                        // Collapsible Cookie / UA
                        val linkAccent = pluginInteractiveAccent()
                        PocketSheetGroupedList {
                            GlasmioListRow(
                                s("高级：附加站点 Cookie 解锁高画质", "Advanced: Site Cookie & User-Agent"),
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
                                        label = s("站点 Cookie（可选）", "Site Cookie (optional)"),
                                        state = cookieState,
                                        placeholder = s("粘贴已登录环境的 Cookie（仅内存生效）", "Session cookie (in-memory only)"),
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
                                }
                            }
                        }

                        if (resolving) {
                            PocketSheetCard(Modifier.fillMaxWidth()) {
                                Row(
                                    Modifier.fillMaxWidth().padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                                ) {
                                    GlasmioProgressIndicator()
                                    Text(s("正在解析媒体元数据与清晰度流…", "Resolving media streams…"), style = PocketType.rowTitle)
                                }
                            }
                        }

                        // Structured Preview Card + Quality / Gallery Selection
                        val res = result
                        if (res != null) {
                            PocketSheetCard(Modifier.fillMaxWidth()) {
                                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        val emblemBg = if (dark) Color(0xFF282038) else if (warm) Color(0xFFEFE3D4) else Color(0xFFF3EEFF)
                                        val emblemTint = if (dark) Color(0xFFC084FC) else if (warm) Color(0xFF8C4918) else Color(0xFF7C3AED)
                                        Box(
                                            Modifier
                                                .size(44.dp)
                                                .clip(ContinuousRoundedRectangle(12.dp))
                                                .background(emblemBg),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            SfIcon(
                                                if (res.streams.isEmpty() && res.images.isNotEmpty()) "photo.on.rectangle" else "play.rectangle.fill",
                                                null,
                                                size = 20.dp,
                                                tint = emblemTint,
                                            )
                                        }
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                SemanticStatusPill(res.platform.label(s.english), StatusTone.POSITIVE)
                                                if (res.durationLabel.isNotBlank()) {
                                                    SemanticStatusPill(res.durationLabel, StatusTone.NEUTRAL)
                                                }
                                            }
                                            Text(
                                                res.title.ifBlank { s("未命名媒体", "Untitled Media") },
                                                style = PocketType.rowTitle.copy(fontWeight = FontWeight.SemiBold),
                                                color = colors.content,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            if (res.author.isNotBlank()) {
                                                Text(
                                                    res.author,
                                                    style = PocketType.rowSubtitle,
                                                    color = colors.secondaryContent,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    }

                                    if (res.streams.isNotEmpty()) {
                                        Spacer(Modifier.fillMaxWidth().height(0.5.dp).background(colors.separator.copy(alpha = 0.55f)))
                                        Text(
                                            s("选择画质 / 音轨", "Choose Quality / Audio"),
                                            style = PocketType.sectionTitle,
                                            color = colors.secondaryContent,
                                        )
                                        val (activeBg, activeInk) = pocketPrimaryCtaColors()
                                        val inactiveBg = if (dark) Color(0xFF282930) else pocketInputWellFill(colors)
                                        val controlBorder = if (dark) Color(0xFF484952) else pocketControlBorder(colors)
                                        FlowRow(
                                            Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            res.streams.forEach { st ->
                                                val active = st.id == selectedStreamId || (selectedStreamId.isEmpty() && st == res.streams.first())
                                                Row(
                                                    Modifier
                                                        .height(34.dp)
                                                        .clip(CircleShape)
                                                        .background(if (active) activeBg else inactiveBg)
                                                        .then(
                                                            if (!active) Modifier.border(0.75.dp, controlBorder.copy(alpha = 0.72f), CircleShape)
                                                            else Modifier
                                                        )
                                                        .clickable(role = Role.RadioButton) {
                                                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                                            selectedStreamId = st.id
                                                        }
                                                        .semantics { selected = active }
                                                        .padding(horizontal = 12.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                                ) {
                                                    SfIcon(
                                                        if (st.isAudioOnly) "music.note" else "film",
                                                        null,
                                                        size = 12.5.dp,
                                                        tint = if (active) activeInk else linkAccent,
                                                    )
                                                    val sizeHint = if (st.sizeBytes > 0) " · ${PluginManifest.formatBytes(st.sizeBytes)}" else ""
                                                    Text(
                                                        st.qualityBadge.ifBlank { st.label } + sizeHint,
                                                        fontSize = 12.5.sp,
                                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                                        color = if (active) activeInk else colors.content,
                                                        maxLines = 1,
                                                    )
                                                }
                                            }
                                        }
                                        val activeStream = res.streams.firstOrNull { it.id == selectedStreamId } ?: res.streams.first()
                                        Text(
                                            activeStream.label,
                                            style = PocketType.rowSubtitle,
                                            color = colors.secondaryContent,
                                        )
                                    }

                                    if (res.images.isNotEmpty()) {
                                        Spacer(Modifier.fillMaxWidth().height(0.5.dp).background(colors.separator.copy(alpha = 0.55f)))
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Text(
                                                s("高清图集（${selectedImageIds.size}/${res.images.size}）", "Gallery (${selectedImageIds.size}/${res.images.size})"),
                                                style = PocketType.sectionTitle,
                                                color = colors.secondaryContent,
                                            )
                                            val allPicked = selectedImageIds.size == res.images.size
                                            Text(
                                                if (allPicked) s("取消全选", "Clear") else s("全选", "Select all"),
                                                style = PocketType.chip.copy(fontWeight = FontWeight.SemiBold),
                                                color = linkAccent,
                                                modifier = Modifier
                                                    .clickable(role = Role.Button) {
                                                        selectedImageIds = if (allPicked) emptySet() else res.images.map { it.id }.toSet()
                                                    }
                                                    .padding(horizontal = 4.dp, vertical = 2.dp),
                                            )
                                        }
                                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                            res.images.forEach { img ->
                                                val picked = img.id in selectedImageIds
                                                Row(
                                                    Modifier
                                                        .fillMaxWidth()
                                                        .clip(ContinuousRoundedRectangle(10.dp))
                                                        .background(pocketInputWellFill(colors))
                                                        .clickable {
                                                            selectedImageIds = if (picked) selectedImageIds - img.id else selectedImageIds + img.id
                                                        }
                                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                                ) {
                                                    SfIcon("photo.fill", null, size = 16.dp, tint = linkAccent)
                                                    Text(img.name, style = PocketType.rowSubtitle, color = colors.content, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                    SfIcon(
                                                        if (picked) "checkmark.circle.fill" else "circle",
                                                        null,
                                                        size = 18.dp,
                                                        tint = if (picked) linkAccent else colors.tertiaryContent,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    if (res.notice.isNotBlank()) {
                                        Text(
                                            res.notice,
                                            style = IosTypography.caption1.copy(lineHeight = 16.5.sp),
                                            color = colors.secondaryContent,
                                        )
                                    }
                                }
                            }

                            if (res.requiresAuth && res.streams.isEmpty() && res.images.isEmpty() && res.pageUrl.isNotBlank()) {
                                PluginTonalActionPill(
                                    label = s("在所选环境中打开原网页", "Open page in selected space"),
                                    icon = "safari",
                                    accent = true,
                                ) { openInSelectedEnvironment(res.pageUrl) }
                            }
                        }

                        if (downloading || savedLabel.isNotBlank()) {
                            PocketSheetCard(Modifier.fillMaxWidth()) {
                                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            downloadStage,
                                            style = PocketType.rowSubtitle.copy(fontWeight = FontWeight.Medium),
                                            color = colors.content,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (savedLabel.isNotBlank() && !downloading) {
                                            PluginTonalActionPill(
                                                label = s("查看下载", "View"),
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
                    val canDownload = res != null && (res.streams.isNotEmpty() || selectedImageIds.isNotEmpty())
                    when {
                        downloading -> {
                            NetworkSubmit(s("正在下载并封装至下载中心…", "Downloading to Downloads…"), busy = true) {}
                        }
                        canDownload -> {
                            val label = if (res.streams.isNotEmpty()) {
                                s("下载到下载中心", "Download to Downloads")
                            } else {
                                s("下载选中图片 (${selectedImageIds.size})", "Save Selected Images (${selectedImageIds.size})")
                            }
                            NetworkSubmit(label) { startDownload() }
                        }
                        res != null && res.requiresAuth && res.pageUrl.isNotBlank() -> {
                            NetworkSubmit(s("在环境中打开原网页", "Open in Space Browser")) {
                                openInSelectedEnvironment(res.pageUrl)
                            }
                        }
                        else -> {
                            NetworkSubmit(s("解析视频 / 图文链接", "Resolve Media Link"), busy = resolving) {
                                startResolve()
                            }
                        }
                    }
                    if (hasPcPeer && !downloading) {
                        PocketLinkSecondaryButton(
                            label = if (pcOffloading) s("正在提交至电脑代下…", "Submitting to PC…")
                            else s("交给电脑高速代下", "Offload to PC (yt-dlp)"),
                            enabled = !pcOffloading,
                            onClick = {
                                val raw = inputState.text.toString().trim()
                                if (raw.isEmpty()) {
                                    error = s("请先粘贴视频或图文链接", "Paste a media link first")
                                    return@PocketLinkSecondaryButton
                                }
                                pcOffloading = true
                                error = ""
                                pcOffloadNotice = ""
                                LumaLinkManager.submitRemoteDownload(a, "video", raw, "", "", false) { ok, _, msg ->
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
}
