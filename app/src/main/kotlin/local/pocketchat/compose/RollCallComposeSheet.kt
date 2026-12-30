package local.pocketchat

import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.LocalGlassColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Native Mobile Evening Roll-Call Check-In sheet (works anywhere on 4G/5G/Wi-Fi even when PC is off,
 * plus encrypted Iroh P2P sync and remote triggering with Desktop {@code lulu浏览器}).
 */
internal object RollCallComposeSheet {
    @JvmStatic
    fun show(a: Activity) {
        PocketGlasmioDialogs.sheet(a, "晚点名签到 · 校内外通用", bottomFade = false) {
            var rev by remember { mutableIntStateOf(0) }
            var tab by remember { mutableIntStateOf(0) } // 0=仪表盘, 1=账号登录, 2=位置选点, 3=定时推送
            var statusNote by remember { mutableStateOf("") }
            var statusErr by remember { mutableStateOf(false) }
            var busy by remember { mutableStateOf(false) }

            DisposableEffect(Unit) {
                val listener = Runnable { rev++ }
                RollCallManager.addListener(listener)
                onDispose { RollCallManager.removeListener(listener) }
            }

            val snap by produceState<RollCallManager.Snapshot?>(null, rev) {
                value = withContext(Dispatchers.IO) { RollCallManager.snapshotBlocking(a) }
            }

            LinkSheetColumn {
                PocketSegmentedControl(
                    items = listOf(0 to "仪表盘", 1 to "账号", 2 to "位置", 3 to "定时"),
                    selected = tab,
                    onSelected = {
                        tab = it
                        statusNote = ""
                    },
                    modifier = Modifier.fillMaxWidth(),
                )

                if (statusNote.isNotEmpty()) {
                    LinkPanel {
                        Text(
                            statusNote,
                            style = PocketType.rowSubtitle,
                            color = if (statusErr) LocalGlassColors.current.destructive else LocalGlassColors.current.accent,
                        )
                    }
                }

                val current = snap
                if (current == null) {
                    LinkPanel { LinkNote("正在读取加密晚点名配置…") }
                } else {
                    when (tab) {
                        0 -> DashboardTab(a, current, busy, { b -> busy = b }) { ok, msg ->
                            statusErr = !ok
                            statusNote = msg
                            rev++
                        }
                        1 -> AuthTab(a, current, busy, { b -> busy = b }) { ok, msg ->
                            statusErr = !ok
                            statusNote = msg
                            rev++
                        }
                        2 -> LocationTab(a, current, busy, { b -> busy = b }) { ok, msg ->
                            statusErr = !ok
                            statusNote = msg
                            rev++
                        }
                        else -> ScheduleTab(a, current, busy, { b -> busy = b }) { ok, msg ->
                            statusErr = !ok
                            statusNote = msg
                            rev++
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun DashboardTab(
        a: Activity,
        snap: RollCallManager.Snapshot,
        busy: Boolean,
        setBusy: (Boolean) -> Unit,
        onFeedback: (Boolean, String) -> Unit,
    ) {
        val colors = LocalGlassColors.current
        val peers = LinkSnapshots.peers.observe(a)
        val hasPeer = peers.isNotEmpty()

        LinkPanel {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        if (snap.todayDone) "今日已完成晚点名签到"
                        else if (snap.activeVacation != null) "假期区间 · 自动跳过"
                        else "待签到 · ${snap.todayDate}",
                        style = PocketType.rowTitle.copy(fontWeight = FontWeight.SemiBold),
                        color = colors.content,
                    )
                    LinkNote(
                        "凭据：${if (snap.config.hasAnyCredential()) "已就绪" else "待登录"} · " +
                            "坐标：${if (snap.config.hasLocation()) "已设置" else "待选点"}"
                    )
                }
                SemanticStatusPill(
                    label = if (snap.todayDone) "已签" else if (snap.config.autoEnabled) "自动" else "待签",
                    tone = if (snap.todayDone) StatusTone.POSITIVE else StatusTone.WARNING,
                )
            }

            PocketSwitchPreference(
                title = { Text("本机后台每日自动签到", style = PocketType.rowTitle) },
                checked = snap.config.autoEnabled,
                showTopSeparator = true,
                description = "无需电脑开机，按北京时间定时唤醒手机自动完成晚点名并推送通知。",
                onCheckedChange = { enabled ->
                    if (enabled && Build.VERSION.SDK_INT >= 33 &&
                        a.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                        != PackageManager.PERMISSION_GRANTED
                    ) {
                        a.requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 49703)
                    }
                    val c = snap.config
                    val updated = RollCallModel.Config(
                        enabled, c.username, c.password, c.token, c.cookie,
                        c.longitude, c.latitude, c.actualLocation, c.locations,
                        c.locationJitterM, c.schedule, c.skipRanges, c.notify,
                        System.currentTimeMillis(),
                    )
                    RollCallManager.saveConfigAsync(a, updated) { ok, _, msg -> onFeedback(ok, msg) }
                },
            )

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PocketLinkSecondaryButton("定位预检", {
                    if (busy) return@PocketLinkSecondaryButton
                    setBusy(true)
                    RollCallManager.runAsync(a, "probe", true, false) { ok, _, msg ->
                        setBusy(false)
                        onFeedback(ok, msg)
                    }
                }, Modifier.weight(1f), enabled = !busy && !snap.running)

                PocketLinkPrimaryButton("立即签到", {
                    if (busy) return@PocketLinkPrimaryButton
                    setBusy(true)
                    RollCallManager.runAsync(a, "manual", false, false) { ok, _, msg ->
                        setBusy(false)
                        onFeedback(ok, msg)
                    }
                }, Modifier.weight(1f), enabled = !busy && !snap.running)
            }
        }

        LinkPanel {
            Text(
                "电脑端 lulu浏览器 加密联动",
                style = PocketType.rowTitle.copy(fontWeight = FontWeight.SemiBold),
                color = colors.content,
            )
            LinkNote(
                if (hasPeer) "已配对「${peers.first().name}」：可互相同步凭据/坐标，或远程让校内电脑直接打卡。"
                else "在「设备互联」配对电脑后，可一键同步账号、Token 与坐标（不配对也可手机独立使用）。"
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PocketLinkSecondaryButton("从电脑拉取配置", {
                    if (busy) return@PocketLinkSecondaryButton
                    setBusy(true)
                    RollCallManager.pullConfigFromPcAsync(a) { ok, _, msg ->
                        setBusy(false)
                        onFeedback(ok, msg)
                    }
                }, Modifier.weight(1f), enabled = !busy && hasPeer)
                PocketLinkSecondaryButton("推送配置到电脑", {
                    if (busy) return@PocketLinkSecondaryButton
                    setBusy(true)
                    RollCallManager.pushConfigToPcAsync(a) { ok, _, msg ->
                        setBusy(false)
                        onFeedback(ok, msg)
                    }
                }, Modifier.weight(1f), enabled = !busy && hasPeer)
            }
            if (hasPeer) {
                PocketLinkSecondaryButton("远程触发电脑执行签到", {
                    if (busy) return@PocketLinkSecondaryButton
                    setBusy(true)
                    RollCallManager.triggerOnPcAsync(a, true) { ok, _, msg ->
                        setBusy(false)
                        onFeedback(ok, msg)
                    }
                }, Modifier.fillMaxWidth(), enabled = !busy)
            }
        }

        if (snap.runs.isNotEmpty()) {
            LinkPanel {
                Text("最近执行记录", style = PocketType.rowTitle.copy(fontWeight = FontWeight.SemiBold), color = colors.content)
                for (run in snap.runs.take(5)) {
                    Column(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            "${run.mode} · ${run.status}" + if (run.campus.isNotEmpty()) " · ${run.campus}" else "",
                            style = PocketType.rowSubtitle.copy(fontWeight = FontWeight.Medium),
                            color = if (run.isOk()) colors.content else colors.destructive,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val detail = run.error.ifEmpty { run.logs.lastOrNull().orEmpty() }
                        if (detail.isNotEmpty()) LinkNote(detail)
                    }
                }
            }
        }
    }

    @Composable
    private fun AuthTab(
        a: Activity,
        snap: RollCallManager.Snapshot,
        busy: Boolean,
        setBusy: (Boolean) -> Unit,
        onFeedback: (Boolean, String) -> Unit,
    ) {
        val userState = remember(snap.config.username) { TextFieldState(snap.config.username) }
        val passState = remember { TextFieldState("") }
        val smsState = remember { TextFieldState("") }
        val cookieState = remember { TextFieldState("") }
        val tokenState = remember { TextFieldState("") }
        var cooldown by remember(snap.pendingSmsCooldownSecs) { mutableIntStateOf(snap.pendingSmsCooldownSecs) }

        LaunchedEffect(cooldown) {
            while (cooldown > 0) {
                delay(1000)
                cooldown--
            }
        }

        LinkPanel {
            Text(
                "统一身份认证（校外支持 6 位短信二次验证）",
                style = PocketType.rowTitle.copy(fontWeight = FontWeight.SemiBold),
                color = LocalGlassColors.current.content,
            )
            if (snap.config.token.isNotEmpty()) {
                LinkNote("当前已加密保存 Token：${RollCallModel.maskSecret(snap.config.token)}")
            }
            PluginInputWell("学号", userState, "输入福州大学学号")
            PluginInputWell(
                "统一身份认证密码",
                passState,
                if (snap.config.password.isNotEmpty()) "已加密保存（留空直接复用）" else "输入登录密码",
                keyboardType = KeyboardType.Password,
                masked = true,
            )
            PocketLinkPrimaryButton("登录并获取凭证", {
                if (busy) return@PocketLinkPrimaryButton
                setBusy(true)
                RollCallManager.startSsoAsync(
                    a, userState.text.toString(), passState.text.toString(), true
                ) { ok, _, msg ->
                    setBusy(false)
                    onFeedback(ok, msg)
                }
            }, Modifier.fillMaxWidth(), enabled = !busy)
        }

        if (snap.pendingSmsPhone.isNotEmpty()) {
            LinkPanel {
                Text(
                    "校外短信二次验证 · ${snap.pendingSmsPhone}",
                    style = PocketType.rowTitle.copy(fontWeight = FontWeight.SemiBold),
                    color = LocalGlassColors.current.accent,
                )
                if (snap.pendingSmsTip.isNotEmpty()) LinkNote(snap.pendingSmsTip)
                PluginInputWell("6 位短信验证码", smsState, "输入手机收到的验证码", keyboardType = KeyboardType.Number)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PocketLinkSecondaryButton(
                        if (cooldown > 0) "${cooldown}s 后重发" else "发送验证码",
                        {
                            if (busy || cooldown > 0) return@PocketLinkSecondaryButton
                            setBusy(true)
                            RollCallManager.sendSmsCodeAsync { ok, sec, msg ->
                                setBusy(false)
                                if (ok && sec > 0) cooldown = sec
                                onFeedback(ok, msg)
                            }
                        },
                        Modifier.weight(1f),
                        enabled = !busy && cooldown == 0,
                    )
                    PocketLinkPrimaryButton("提交验证码", {
                        if (busy) return@PocketLinkPrimaryButton
                        setBusy(true)
                        RollCallManager.verifySmsCodeAsync(a, smsState.text.toString()) { ok, _, msg ->
                            setBusy(false)
                            if (ok) smsState.setTextAndPlaceCursorAtEnd("")
                            onFeedback(ok, msg)
                        }
                    }, Modifier.weight(1f), enabled = !busy)
                }
            }
        }

        LinkPanel {
            Text("备用方式：Cookie 换票 / 手动粘贴 Token", style = PocketType.rowTitle, color = LocalGlassColors.current.content)
            PluginInputWell("浏览器 Cookie（SESSION=... 或 cookies）", cookieState, "粘贴 SESSION 值或完整 Cookie")
            PocketLinkSecondaryButton("用 Cookie 换取 Token", {
                if (busy) return@PocketLinkSecondaryButton
                setBusy(true)
                RollCallManager.exchangeCookieAsync(a, cookieState.text.toString()) { ok, _, msg ->
                    setBusy(false)
                    onFeedback(ok, msg)
                }
            }, Modifier.fillMaxWidth(), enabled = !busy)

            PluginInputWell("直接粘贴晚点名 Token", tokenState, "粘贴 token= 后的字母数字串")
            PocketLinkSecondaryButton("保存 Token", {
                val tok = tokenState.text.toString().trim()
                if (tok.isEmpty()) {
                    onFeedback(false, "请先粘贴 Token")
                    return@PocketLinkSecondaryButton
                }
                val c = snap.config
                val updated = RollCallModel.Config(
                    c.autoEnabled, c.username, c.password, tok, c.cookie,
                    c.longitude, c.latitude, c.actualLocation, c.locations,
                    c.locationJitterM, c.schedule, c.skipRanges, c.notify,
                    System.currentTimeMillis(),
                )
                RollCallManager.saveConfigAsync(a, updated) { ok, _, msg ->
                    if (ok) tokenState.setTextAndPlaceCursorAtEnd("")
                    onFeedback(ok, msg)
                }
            }, Modifier.fillMaxWidth(), enabled = !busy)
        }
    }

    @Composable
    private fun LocationTab(
        a: Activity,
        snap: RollCallManager.Snapshot,
        busy: Boolean,
        setBusy: (Boolean) -> Unit,
        onFeedback: (Boolean, String) -> Unit,
    ) {
        val lonState = remember(snap.config.longitude) { TextFieldState(snap.config.longitude) }
        val latState = remember(snap.config.latitude) { TextFieldState(snap.config.latitude) }
        val addrState = remember(snap.config.actualLocation) { TextFieldState(snap.config.actualLocation) }
        val jitterState = remember(snap.config.locationJitterM) {
            TextFieldState(snap.config.locationJitterM.toInt().toString())
        }

        fun saveLoc(lon: String, lat: String, addr: String, jitter: Double) {
            setBusy(true)
            val c = snap.config
            val updated = RollCallModel.Config(
                c.autoEnabled, c.username, c.password, c.token, c.cookie,
                lon, lat, addr, c.locations, jitter, c.schedule, c.skipRanges, c.notify,
                System.currentTimeMillis(),
            )
            RollCallManager.saveConfigAsync(a, updated) { ok, _, msg ->
                setBusy(false)
                onFeedback(ok, msg)
            }
        }

        LinkPanel {
            Text("签到定位（GCJ-02 · 无需身处校园）", style = PocketType.rowTitle.copy(fontWeight = FontWeight.SemiBold), color = LocalGlassColors.current.content)
            PocketLinkPrimaryButton("在地图上选点（高德免 Key 瓦片）", {
                RollCallMapPickerSheet.show(
                    a,
                    lonState.text.toString(),
                    latState.text.toString(),
                    addrState.text.toString(),
                ) { nextLon, nextLat, nextAddr ->
                    lonState.setTextAndPlaceCursorAtEnd(nextLon)
                    latState.setTextAndPlaceCursorAtEnd(nextLat)
                    addrState.setTextAndPlaceCursorAtEnd(nextAddr)
                    val j = jitterState.text.toString().toDoubleOrNull() ?: RollCallModel.DEFAULT_JITTER_RADIUS_M
                    saveLoc(nextLon, nextLat, nextAddr, j)
                }
            }, Modifier.fillMaxWidth())

            PluginInputWell("经度 (GCJ-02)", lonState, RollCallMapHelper.EXAMPLE_LON)
            PluginInputWell("纬度 (GCJ-02)", latState, RollCallMapHelper.EXAMPLE_LAT)
            PluginInputWell("随机抖动半径（米，0=不抖动）", jitterState, "200", keyboardType = KeyboardType.Number)
            PluginInputWell("上报地点文字", addrState, RollCallMapHelper.EXAMPLE_ADDR)

            PocketLinkSecondaryButton("保存位置配置", {
                if (busy) return@PocketLinkSecondaryButton
                val j = jitterState.text.toString().toDoubleOrNull() ?: RollCallModel.DEFAULT_JITTER_RADIUS_M
                saveLoc(lonState.text.toString(), latState.text.toString(), addrState.text.toString(), j)
            }, Modifier.fillMaxWidth(), enabled = !busy)
        }
    }

    @Composable
    private fun ScheduleTab(
        a: Activity,
        snap: RollCallManager.Snapshot,
        busy: Boolean,
        setBusy: (Boolean) -> Unit,
        onFeedback: (Boolean, String) -> Unit,
    ) {
        val wsState = remember(snap.config.schedule.windowStart) { TextFieldState(snap.config.schedule.windowStart) }
        val weState = remember(snap.config.schedule.windowEnd) { TextFieldState(snap.config.schedule.windowEnd) }
        val timesState = remember(snap.config.schedule.times) {
            TextFieldState(snap.config.schedule.times.joinToString(", "))
        }
        val tjState = remember(snap.config.schedule.timeJitterMinutes) {
            TextFieldState(snap.config.schedule.timeJitterMinutes.toInt().toString())
        }
        val vacNameState = remember { TextFieldState("") }
        val vacStartState = remember { TextFieldState("") }
        val vacEndState = remember { TextFieldState("") }
        var notifyType by remember(snap.config.notify.notifyType) { mutableStateOf(snap.config.notify.notifyType) }
        val notifyKeyState = remember { TextFieldState("") }

        LinkPanel {
            Text("每日定时计划（北京时间 UTC+8）", style = PocketType.rowTitle.copy(fontWeight = FontWeight.SemiBold), color = LocalGlassColors.current.content)
            PluginInputWell("窗口开始（HH:MM）", wsState, "21:30")
            PluginInputWell("窗口结束（HH:MM）", weState, "23:59")
            PluginInputWell("计划时刻（逗号分隔）", timesState, "21:35, 22:15, 23:00")
            PluginInputWell("随机时间抖动（分钟）", tjState, "5", keyboardType = KeyboardType.Number)
            PocketLinkPrimaryButton("保存定时计划", {
                if (busy) return@PocketLinkPrimaryButton
                setBusy(true)
                val slots = timesState.text.toString().split(',', '，', ' ').map { it.trim() }.filter { it.isNotEmpty() }
                val sched = RollCallModel.ScheduleConfig(
                    wsState.text.toString(),
                    weState.text.toString(),
                    slots,
                    tjState.text.toString().toDoubleOrNull() ?: 5.0,
                )
                val c = snap.config
                val updated = RollCallModel.Config(
                    c.autoEnabled, c.username, c.password, c.token, c.cookie,
                    c.longitude, c.latitude, c.actualLocation, c.locations,
                    c.locationJitterM, sched, c.skipRanges, c.notify, System.currentTimeMillis(),
                )
                RollCallManager.saveConfigAsync(a, updated) { ok, _, msg ->
                    setBusy(false)
                    onFeedback(ok, msg)
                }
            }, Modifier.fillMaxWidth(), enabled = !busy)
        }

        LinkPanel {
            Text("假期跳过区间", style = PocketType.rowTitle.copy(fontWeight = FontWeight.SemiBold), color = LocalGlassColors.current.content)
            for ((idx, vr) in snap.config.skipRanges.withIndex()) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${vr.name.ifEmpty { "假期" }} · ${vr.start} ~ ${vr.end}",
                        style = PocketType.rowSubtitle.copy(fontFamily = FontFamily.Monospace),
                        color = LocalGlassColors.current.content,
                        modifier = Modifier.weight(1f),
                    )
                    PocketLinkSecondaryButton("删除", {
                        val next = snap.config.skipRanges.filterIndexed { i, _ -> i != idx }
                        val c = snap.config
                        val updated = RollCallModel.Config(
                            c.autoEnabled, c.username, c.password, c.token, c.cookie,
                            c.longitude, c.latitude, c.actualLocation, c.locations,
                            c.locationJitterM, c.schedule, next, c.notify, System.currentTimeMillis(),
                        )
                        RollCallManager.saveConfigAsync(a, updated) { ok, _, msg -> onFeedback(ok, msg) }
                    }, compact = true)
                }
            }
            PluginInputWell("假期名称", vacNameState, "寒假")
            PluginInputWell("开始日期", vacStartState, "2027-01-15")
            PluginInputWell("结束日期", vacEndState, "2027-02-25")
            PocketLinkSecondaryButton("添加假期区间", {
                val s = vacStartState.text.toString().trim()
                val e = vacEndState.text.toString().trim()
                if (s.isEmpty() || e.isEmpty()) {
                    onFeedback(false, "请填写起止日期（YYYY-MM-DD）")
                    return@PocketLinkSecondaryButton
                }
                val next = snap.config.skipRanges + RollCallModel.VacationRange(
                    vacNameState.text.toString().ifBlank { "离校假期" }, s, e
                )
                val c = snap.config
                val updated = RollCallModel.Config(
                    c.autoEnabled, c.username, c.password, c.token, c.cookie,
                    c.longitude, c.latitude, c.actualLocation, c.locations,
                    c.locationJitterM, c.schedule, next, c.notify, System.currentTimeMillis(),
                )
                RollCallManager.saveConfigAsync(a, updated) { ok, _, msg ->
                    if (ok) {
                        vacNameState.setTextAndPlaceCursorAtEnd("")
                        vacStartState.setTextAndPlaceCursorAtEnd("")
                        vacEndState.setTextAndPlaceCursorAtEnd("")
                    }
                    onFeedback(ok, msg)
                }
            }, Modifier.fillMaxWidth())
        }

        LinkPanel {
            Text("结果通知与外部推送", style = PocketType.rowTitle.copy(fontWeight = FontWeight.SemiBold), color = LocalGlassColors.current.content)
            PocketSegmentedControl(
                items = listOf("none" to "本机", "serverchan" to "Server酱", "pushplus" to "PushPlus", "bark" to "Bark", "wecom" to "企微"),
                selected = notifyType,
                onSelected = { notifyType = it },
                modifier = Modifier.fillMaxWidth(),
            )
            if (notifyType != "none") {
                PluginInputWell("推送密钥 / Webhook URL", notifyKeyState, "已保存时可留空", keyboardType = KeyboardType.Password, masked = true)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PocketLinkSecondaryButton("推送测试", {
                    if (busy) return@PocketLinkSecondaryButton
                    setBusy(true)
                    RollCallManager.testNotifyAsync(a) { ok, _, msg ->
                        setBusy(false)
                        onFeedback(ok, msg)
                    }
                }, Modifier.weight(1f), enabled = !busy)
                PocketLinkPrimaryButton("保存推送", {
                    val c = snap.config
                    val sec = notifyKeyState.text.toString().trim()
                    val n = RollCallModel.NotifyConfig(
                        notifyType,
                        if (notifyType == "serverchan" && sec.isNotEmpty()) sec else c.notify.serverchanKey,
                        if (notifyType == "pushplus" && sec.isNotEmpty()) sec else c.notify.pushplusToken,
                        if (notifyType == "bark" && sec.isNotEmpty()) sec else c.notify.barkUrl,
                        if (notifyType == "wecom" && sec.isNotEmpty()) sec else c.notify.wecomWebhook,
                    )
                    val updated = RollCallModel.Config(
                        c.autoEnabled, c.username, c.password, c.token, c.cookie,
                        c.longitude, c.latitude, c.actualLocation, c.locations,
                        c.locationJitterM, c.schedule, c.skipRanges, n, System.currentTimeMillis(),
                    )
                    RollCallManager.saveConfigAsync(a, updated) { ok, _, msg ->
                        if (ok) notifyKeyState.setTextAndPlaceCursorAtEnd("")
                        onFeedback(ok, msg)
                    }
                }, Modifier.weight(1f), enabled = !busy)
            }
        }
    }
}
