package local.pocketchat

import android.app.Activity
import android.view.WindowManager.LayoutParams.FLAG_SECURE
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogWindowProvider
import com.kyant.capsule.ContinuousRoundedRectangle
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.glass.*
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.scaffold.GlasmioContentUnavailableConfiguration
import io.github.neoruaa.glasmio.scaffold.GlasmioContentUnavailableView
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import local.pocketchat.EnvironmentVaultCodec.Entry

/** Secure the actual sheet window (or the activity when rendered inline), including the exit animation. */
@Composable internal fun SecureSheet(a: Activity) {
    val view = LocalView.current
    DisposableEffect(view) {
        val window = (view.parent as? DialogWindowProvider)?.window ?: a.window
        val original = window.attributes.flags and FLAG_SECURE != 0
        window.addFlags(FLAG_SECURE)
        onDispose {
            if (!original && (window !== a.window || !AppLockManager.isPrivacyBlurEnabled(a))) window.clearFlags(FLAG_SECURE)
        }
    }
}

@Composable internal fun SecretField(
    label: String,
    value: String,
    multiline: Boolean = false,
    masked: Boolean = false,
    monospace: Boolean = true,
    placeholder: String = label,
    keyboardType: KeyboardType? = null,
    change: (String) -> Unit,
) {
    val colors = LocalGlassColors.current
    val dark = colors.isDark
    val warm = AppAppearance.warm()
    val placeholderInk = when {
        dark -> Color(0xFFA8A8B0)
        warm -> Color(0xFF6E5D4E)
        else -> Color(0xFF5C5C62)
    }
    var focused by remember { mutableStateOf(false) }
    val shape = remember { ContinuousRoundedRectangle(12.dp) }
    val stroke = pocketInputWellBorder(colors, focused)
    val family = if (monospace) FontFamily.Monospace else null
    val resolvedKeyboard = keyboardType ?: when {
        masked -> KeyboardType.Password
        monospace -> KeyboardType.Ascii
        else -> KeyboardType.Text
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = PocketType.sectionTitle, color = colors.secondaryContent)
        Box(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(pocketInputWellFill(colors))
                .border(if (focused) 1.dp else 0.5.dp, stroke, shape)
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            BasicTextField(
                value = value,
                onValueChange = change,
                modifier = Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused },
                singleLine = !multiline,
                minLines = if (multiline) 4 else 1,
                maxLines = if (multiline) 10 else 1,
                cursorBrush = SolidColor(colors.accent),
                keyboardOptions = KeyboardOptions(
                    autoCorrectEnabled = false,
                    keyboardType = resolvedKeyboard,
                ),
                visualTransformation = if (masked) PasswordVisualTransformation() else VisualTransformation.None,
                textStyle = GlasmioTheme.textStyles.body.copy(color = colors.content, fontFamily = family),
                decorationBox = { field ->
                    Box {
                        if (value.isEmpty()) Text(
                            placeholder,
                            style = GlasmioTheme.textStyles.body.copy(fontFamily = family),
                            color = placeholderInk,
                        )
                        field()
                    }
                },
            )
        }
    }
}

internal object VaultComposeSheet {
    private val io = EnvironmentVaultUi.VAULT_IO.asCoroutineDispatcher()

    @JvmStatic fun show(a: Activity, slot: Int, host: String, browser: BrowserActivity?, target: EnvironmentVaultUi.AutofillTarget?) {
        PocketGlasmioDialogs.sheet(a, "密码本 / 2FA") { close ->
            val name by produceState("", slot) { value = withContext(io) { Profiles.display(a, slot) } }
            val copyScope = rememberCoroutineScope()
            SecureSheet(a)
            val colors = LocalGlassColors.current
            val dark = colors.isDark
            val warm = AppAppearance.warm()
            val haptics = LocalHapticFeedback.current
            val (ctaBg, ctaInk) = pocketPrimaryCtaColors()
            var query by remember { mutableStateOf("") }
            var revision by remember { mutableIntStateOf(0) }
            val result by produceState<EnvironmentVaultStore.LoadResult?>(null, revision) {
                value = null
                value = withContext(io) { EnvironmentVaultStore.loadStrict(a.applicationContext, slot) }
            }
            val loaded = result
            val cleanHost = host.trim()
            val hasBrowserHost = browser != null && cleanHost.isNotEmpty()
            fun strictAutofill(e: Entry): Boolean =
                browser != null && target != null && target.httpsOrigin.isNotEmpty() &&
                    EnvironmentVaultCodec.isStrictAutofillMatch(e.domain, target.url)

            val allSorted = remember(loaded, cleanHost) {
                EnvironmentVaultCodec.sortForHost(loaded?.entries.orEmpty(), cleanHost)
            }
            val (matchedEntries, otherAll) = remember(allSorted, hasBrowserHost, cleanHost, target) {
                if (!hasBrowserHost) emptyList<Entry>() to allSorted
                else allSorted.partition { e ->
                    strictAutofill(e) || EnvironmentVaultCodec.matchesHost(e.domain, cleanHost)
                }
            }
            val trimmedQuery = query.trim()
            val filteredOthers = remember(otherAll, trimmedQuery) {
                if (trimmedQuery.isEmpty()) otherAll
                else otherAll.filter { e ->
                    listOf(e.title, e.domain, e.username, e.note).any { it.contains(trimmedQuery, true) }
                }
            }
            val filteredMatched = remember(matchedEntries, trimmedQuery) {
                if (trimmedQuery.isEmpty()) matchedEntries
                else matchedEntries.filter { e ->
                    listOf(e.title, e.domain, e.username, e.note).any { it.contains(trimmedQuery, true) }
                }
            }

            val sheetPadding = LocalGlasmioSheetContentPadding.current
            val listState = rememberLazyListState()
            val edge = rememberSheetLazyBlurProgress(listState)
            val reportBlur = LocalSheetScrollProgress.current
            LaunchedEffect(edge, reportBlur) { reportBlur?.invoke(edge) }

            val cardShape = remember { ContinuousRoundedRectangle(16.dp) }
            val heroBorder = if (dark) Color(0xFF5EB0FF).copy(alpha = 0.55f)
                else if (warm) Color(0xFF8C4918).copy(alpha = 0.45f)
                else Color(0xFF0062CC).copy(alpha = 0.45f)
            val controlBorder = pocketControlBorder(colors)
            val hairline = if (dark) Color(0xFF3A3A40) else colors.subtleStroke.copy(alpha = 0.6f)
            val secondaryPillBg = if (dark) Color(0xFF28282E) else colors.groupedBackground
            val emblemBg = if (dark) Color(0xFF253244) else if (warm) Color(0xFFF2E5D5) else Color(0xFFE7F1FD)
            val emblemTint = if (dark) Color(0xFF5EB0FF) else if (warm) Color(0xFF8C4918) else Color(0xFF0062CC)

            @Composable
            fun SecondaryActionPill(icon: String, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
                Row(
                    modifier
                        .height(36.dp)
                        .clip(CircleShape)
                        .background(secondaryPillBg)
                        .border(0.75.dp, controlBorder, CircleShape)
                        .clickable(role = Role.Button) {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            onClick()
                        }
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
                ) {
                    SfIcon(icon, null, size = 13.dp, tint = colors.content)
                    Text(label, style = PocketType.chip, color = colors.content, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            @Composable
            fun VaultEntryCard(e: Entry, isHero: Boolean) {
                val canFill = strictAutofill(e)
                val sub = listOf(e.username, if (!isHero) e.domain else "").filter(String::isNotBlank).joinToString(" · ")
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(cardShape)
                        .background(colors.elevatedBackground)
                        .border(if (isHero) 1.dp else 0.5.dp, if (isHero) heroBorder else hairline, cardShape)
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(11.dp),
                ) {
                    // Header: Key Emblem + Title & Account + Compact Edit Pencil
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            Modifier
                                .size(38.dp)
                                .clip(ContinuousRoundedRectangle(11.dp))
                                .background(emblemBg),
                            contentAlignment = Alignment.Center,
                        ) {
                            SfIcon("key.fill", null, size = 18.dp, tint = emblemTint)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                e.displayTitle(),
                                fontSize = if (isHero) 16.sp else 15.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.content,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (sub.isNotBlank()) {
                                Text(
                                    sub,
                                    style = PocketType.rowSubtitle,
                                    color = colors.secondaryContent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Box(
                            Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(secondaryPillBg)
                                .border(0.75.dp, controlBorder, CircleShape)
                                .clickable(role = Role.Button) {
                                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                    editor(a, slot, e, cleanHost, "") { revision++ }
                                }
                                .semantics { contentDescription = "编辑 ${e.displayTitle()}" },
                            contentAlignment = Alignment.Center,
                        ) {
                            SfIcon("pencil", null, size = 14.dp, tint = colors.content)
                        }
                    }

                    // Prominent Large 6-Digit Tabular 2FA Code Card (1-tap anywhere to copy)
                    if (e.hasTotp()) {
                        Code(a, e.totpSecret, hero = isHero)
                    }

                    // Primary 1-Tap Autofill CTA (for strict HTTPS origin match)
                    if (canFill && browser != null && target != null) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .height(44.dp)
                                .clip(CircleShape)
                                .background(ctaBg)
                                .clickable(role = Role.Button) {
                                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                    EnvironmentVaultUi.fill(browser, target, e, close)
                                }
                                .padding(horizontal = 16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
                        ) {
                            SfIcon("checkmark.shield.fill", null, size = 15.dp, tint = ctaInk)
                            Text(
                                "一键填入账密",
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = ctaInk,
                                maxLines = 1,
                            )
                        }
                    }

                    // Sleek Secondary Action Pill Row
                    val hasPass = e.password.isNotEmpty()
                    val hasOtp = e.hasTotp()
                    val hasUser = e.username.isNotEmpty()
                    if (hasPass || hasOtp || hasUser) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (hasPass) {
                                SecondaryActionPill("doc.on.doc", "复制密码", Modifier.weight(1f)) {
                                    EnvironmentVaultUi.copyText(a, "密码", e.password)
                                }
                            }
                            if (hasOtp) {
                                SecondaryActionPill("lock.shield", "复制验证码", Modifier.weight(1f)) {
                                    copyScope.launch {
                                        val stamp = System.currentTimeMillis()
                                        val code = withContext(io) { runCatching { TotpGenerator.generate(e.totpSecret,stamp) }.getOrNull() }
                                        if (code != null && !AppLockManager.shieldVisible() && !a.isDestroyed && !a.isFinishing &&
                                            HotPathPolicy.window(stamp,code.periodSec) == HotPathPolicy.window(System.currentTimeMillis(),code.periodSec))
                                            EnvironmentVaultUi.copyText(a, "2FA 验证码", code.code)
                                    }
                                }
                            } else if (hasUser) {
                                SecondaryActionPill("person.fill", "复制账号", Modifier.weight(1f)) {
                                    EnvironmentVaultUi.copyText(a, "账号", e.username)
                                }
                            }
                        }
                    }
                }
            }

            @Composable
            fun SearchAndAddRow(showAddButton: Boolean = true) {
                var active by remember { mutableStateOf(false) }
                var field by remember { mutableStateOf(TextFieldValue(query)) }
                LaunchedEffect(query) {
                    if (query != field.text) field = TextFieldValue(query)
                }
                val focus = LocalFocusManager.current
                val searchColors = if (!dark && !warm) {
                    colors.copy(secondaryContent = Color(0xFF525258), tertiaryContent = Color(0xFF5C5C62))
                } else colors
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(CircleShape)
                            .border(0.75.dp, controlBorder, CircleShape),
                    ) {
                        CompositionLocalProvider(LocalGlassColors provides searchColors) {
                            GlasmioSearchBar(
                                query = field,
                                onQueryChange = { field = it; query = it.text },
                                active = active,
                                onActiveChange = { active = it },
                                onClose = { active = false; focus.clearFocus(); field = TextFieldValue(""); query = "" },
                                onSearch = { active = false; focus.clearFocus() },
                                placeholder = "搜索网站或账号",
                                closeContentDescription = "关闭搜索",
                                controlHeight = 40.dp,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    if (showAddButton) {
                        Row(
                            Modifier
                                .height(40.dp)
                                .clip(CircleShape)
                                .background(ctaBg)
                                .clickable(role = Role.Button) {
                                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                    editor(a, slot, null, cleanHost, "") { revision++ }
                                }
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            SfIcon("plus", null, size = 13.dp, tint = ctaInk)
                            Text("新增", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = ctaInk, maxLines = 1)
                        }
                    }
                }
            }

            LazyColumn(
                Modifier.fillMaxWidth(),
                state = listState,
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = sheetPadding.calculateTopPadding() + 8.dp,
                    bottom = sheetPadding.calculateBottomPadding() + 28.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (loaded == null) {
                    item("loading", contentType = "loading") { NetworkNote("正在解锁端侧隔离密码本…") }
                } else if (loaded.status == EnvironmentVaultStore.LoadStatus.READ_ERROR) {
                    item("error", contentType = "error") {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            NetworkNote("读取失败，已锁定写入以保护原库。" + loaded.error, true)
                            NetworkSubmit("重试读取") { revision++ }
                        }
                    }
                } else {
                    val showHeroMatch = hasBrowserHost && matchedEntries.isNotEmpty()
                    val showNoMatchPrompt = hasBrowserHost && matchedEntries.isEmpty() && trimmedQuery.isEmpty()

                    // CASE A: Hero Current-Site Matched Cards DEAD FIRST AT THE VERY TOP
                    if (showHeroMatch) {
                        item("heroHeader", contentType = "heroHeader") {
                            val anyStrict = matchedEntries.any(::strictAutofill)
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    "当前网站 · $cleanHost",
                                    style = PocketType.sectionTitle,
                                    color = colors.secondaryContent,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                                )
                                SemanticStatusPill(
                                    label = if (anyStrict) "安全同源" else "关联域名",
                                    tone = if (anyStrict) StatusTone.POSITIVE else StatusTone.WARNING,
                                )
                            }
                        }
                        items(filteredMatched.ifEmpty { if (trimmedQuery.isEmpty()) matchedEntries else emptyList() },
                            key = { "hero:" + it.id }, contentType = { "heroEntry" }) { e ->
                            VaultEntryCard(e, isHero = true)
                        }
                    }

                    // CASE B: Current-Site-First Friendly Prompt Card DEAD FIRST when Browser Host Has 0 Matches
                    if (showNoMatchPrompt) {
                        item("noMatchPrompt", contentType = "noMatchPrompt") {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(cardShape)
                                    .background(colors.elevatedBackground)
                                    .border(0.75.dp, controlBorder, cardShape)
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Row(
                                    Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Box(
                                        Modifier.size(36.dp).clip(ContinuousRoundedRectangle(11.dp)).background(emblemBg),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        SfIcon("globe", null, size = 17.dp, tint = emblemTint)
                                    }
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            "当前网站 $cleanHost 暂无凭据",
                                            fontSize = 14.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.content,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            "保存此站点的账号密码或 2FA，下次打开一键填入",
                                            style = PocketType.rowSubtitle,
                                            color = colors.secondaryContent,
                                            maxLines = 2,
                                        )
                                    }
                                }
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(42.dp)
                                        .clip(CircleShape)
                                        .background(ctaBg)
                                        .clickable(role = Role.Button) {
                                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                            editor(a, slot, null, cleanHost, "") { revision++ }
                                        },
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                                ) {
                                    SfIcon("plus", null, size = 14.dp, tint = ctaInk)
                                    Text("为当前网站新增账号 / 2FA", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = ctaInk)
                                }
                            }
                        }
                    }

                    // Compact Single-Row [🔍 搜索网站或账号] (+ [+ 新增] when not duplicating empty-vault prompt CTA)
                    item("searchAdd", contentType = "searchAdd") {
                        SearchAndAddRow(showAddButton = !showNoMatchPrompt || allSorted.isNotEmpty())
                    }

                    // Other / All Entries List
                    val showOtherHeader = filteredOthers.isNotEmpty()
                    if (showOtherHeader) {
                        item("otherHeader", contentType = "otherHeader") {
                            Text(
                                if (showHeroMatch) "其他凭据 (${filteredOthers.size})" else "全部凭据 (${filteredOthers.size})",
                                style = PocketType.sectionTitle,
                                color = colors.secondaryContent,
                                modifier = Modifier.padding(horizontal = 2.dp, vertical = 2.dp),
                            )
                        }
                        items(filteredOthers, key = { "other:" + it.id }, contentType = { "entry" }) { e ->
                            VaultEntryCard(e, isHero = false)
                        }
                    } else if (trimmedQuery.isNotEmpty() && filteredMatched.isEmpty()) {
                        item("emptySearch", contentType = "empty") {
                            GlasmioContentUnavailableView(
                                GlasmioContentUnavailableConfiguration.search(
                                    "没有匹配的凭据",
                                    "换个网站域名或账号关键词试试。",
                                ),
                                Modifier.fillMaxWidth().heightIn(min = 180.dp),
                            )
                        }
                    } else if (!hasBrowserHost && allSorted.isEmpty()) {
                        item("emptyVault", contentType = "empty") {
                            GlasmioContentUnavailableView(
                                GlasmioContentUnavailableConfiguration.empty(
                                    "还没有保存凭据",
                                    "加密保存账号密码与 2FA 密钥\n在浏览器打开对应站点时自动置顶一键填入",
                                    systemName = "key",
                                ),
                                Modifier.fillMaxWidth().heightIn(min = 200.dp),
                            )
                        }
                    }

                    item("footerNote", contentType = "footerNote") {
                        Text(
                            "$name · AES-256 端侧隔离加密",
                            style = PocketType.rowSubtitle,
                            color = colors.secondaryContent,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                        )
                    }
                }
            }
        }
    }

    @Composable fun Code(a: Activity, secret: String, hero: Boolean = false) {
        val colors = LocalGlassColors.current
        val dark = colors.isDark
        val warm = AppAppearance.warm()
        val haptics = LocalHapticFeedback.current
        var epochSecond by remember(secret) { mutableLongStateOf(System.currentTimeMillis() / 1000L) }
        val period by produceState(-1, secret) {
            value = withContext(io) { runCatching { TotpGenerator.parse(secret).period }.getOrDefault(0) }
        }
        if (period < 0) return
        if (period == 0) { NetworkNote(a.getString(R.string.vault_totp_invalid), true); return }
        val periodMs = period * 1000L
        val window = HotPathPolicy.window(epochSecond * 1000L, period)
        val progress = remember(secret,period) { Animatable(0f) }
        LaunchedEffect(secret,period) {
            while (true) {
                val nowMs = System.currentTimeMillis()
                epochSecond = nowMs / 1000L
                delay((1000L - (nowMs % 1000L) + 10L).coerceIn(50L, 1010L))
            }
        }
        LaunchedEffect(secret,period,window) {
            val remainingMs = periodMs - Math.floorMod(System.currentTimeMillis(),periodMs)
            progress.snapTo(remainingMs.toFloat() / periodMs)
            progress.animateTo(0f, tween(durationMillis = remainingMs.toInt(), easing = LinearEasing))
        }
        val code = key(secret,period,window) {
            val value by produceState<TotpGenerator.Result?>(null) {
                val stamp = epochSecond * 1000L
                value = withContext(io) { runCatching { TotpGenerator.generate(secret, stamp) }.getOrNull() }
            }
            value
        }
        if (code != null) {
            val remaining = HotPathPolicy.remaining(epochSecond * 1000L,period)
            val expiring = remaining <= 5
            val controlBorder = pocketControlBorder(colors)
            val warnInk = if (dark) Color(0xFFFFB340) else if (warm) Color(0xFF8A4708) else Color(0xFF9A4D06)
            val progressColor = if (expiring) warnInk
                else if (dark) Color(0xFF34D38B) else if (warm) Color(0xFF166534) else Color(0xFF117A47)
            val trackColor = when {
                dark -> Color(0xFF2C2C34)
                warm -> Color(0xFFEAE1D2)
                else -> Color(0xFFE4E4EA)
            }
            val wellBg = if (dark) Color(0xFF232328) else colors.groupedBackground
            val copyTint = if (dark) Color(0xFF5EB0FF) else if (warm) Color(0xFF8C4918) else Color(0xFF0062CC)
            val copyBg = if (dark) Color(0xFF253244) else if (warm) Color(0xFFF2E5D5) else Color(0xFFE7F1FD)
            val shape = remember { ContinuousRoundedRectangle(14.dp) }
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(wellBg)
                    .border(0.75.dp, controlBorder, shape)
                    .clickable(role = Role.Button) {
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        if (HotPathPolicy.window(System.currentTimeMillis(),period) == window && !AppLockManager.shieldVisible())
                            EnvironmentVaultUi.copyText(a, "2FA 验证码", code.code)
                    }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            "动态验证码 · 轻点复制",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.secondaryContent,
                            maxLines = 1,
                        )
                        Text(
                            code.formattedCode,
                            fontSize = if (hero) 28.sp else 24.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 2.sp,
                            fontFamily = FontFamily.Monospace,
                            style = IosTypography.largeTitle.copy(fontFeatureSettings = "tnum"),
                            color = if (expiring) warnInk else colors.content,
                            maxLines = 1,
                        )
                    }
                    SemanticStatusPill(
                        label = a.getString(R.string.vault_totp_seconds, remaining),
                        tone = if (expiring) StatusTone.WARNING else StatusTone.POSITIVE,
                    )
                    Box(
                        Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(copyBg)
                            .border(0.75.dp, controlBorder, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        SfIcon("doc.on.doc", "复制验证码", size = 15.dp, tint = copyTint)
                    }
                }
                // Bordered 6dp gauge: >= 3.06:1 capsule outline + >= 3.80:1 fill-vs-track at 60fps.
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(CircleShape)
                        .background(trackColor)
                        .border(1.dp, controlBorder, CircleShape),
                ) {
                    Canvas(Modifier.fillMaxSize().padding(1.dp).clip(CircleShape)) {
                        val fillWidth = size.width * progress.value.coerceIn(0f, 1f)
                        if (fillWidth > 0f) {
                            val radius = size.height / 2f
                            drawRoundRect(
                                color = progressColor,
                                size = Size(fillWidth, size.height),
                                cornerRadius = CornerRadius(radius, radius),
                            )
                        }
                    }
                }
            }
        }
    }

    @JvmStatic fun editor(a: Activity, slot: Int, existing: Entry?, domain: String, seed: String, saved: Runnable) {
        PocketGlasmioDialogs.sheet(a, if (existing == null) "新增凭据" else "编辑凭据", bottomFade = false) { close ->
            SecureSheet(a)
            val colors = LocalGlassColors.current
            val warm = AppAppearance.warm()
            val sheetCanvas = when {
                warm -> colors.groupedBackground
                colors.isDark -> Color(0xFF1C1C1E)
                else -> Color(0xFFF5F5F4)
            }
            val values = remember { mutableStateListOf(existing?.title.orEmpty(), existing?.domain ?: domain,
                existing?.username.orEmpty(), existing?.password.orEmpty(), existing?.totpSecret ?: seed, existing?.note.orEmpty()) }
            var error by remember { mutableStateOf("") }
            var busy by remember { mutableStateOf(false) }
            var reveal by remember { mutableStateOf(false) }
            fun mutate(remove: Boolean) {
                if (busy) return
                val v = values.mapIndexed { i, s -> if (i == 3) s else s.trim() }
                if (!remove) {
                    error = EnvironmentVaultCodec.validateForSave(v[0], v[1], v[2], v[3], v[4], v[5])
                    if (error.isNotEmpty()) return
                }
                busy = true
                EnvironmentVaultUi.VAULT_IO.execute {
                    val result = runCatching {
                        if (remove) EnvironmentVaultStore.delete(a.applicationContext, slot, requireNotNull(existing).id)
                        else EnvironmentVaultStore.upsert(a.applicationContext, slot,
                            Entry(existing?.id.orEmpty(), v[0], v[1], v[2], v[3], v[4], v[5], System.currentTimeMillis()))
                    }
                    a.runOnUiThread {
                        if (!a.isFinishing && !a.isDestroyed) {
                            busy = false
                            if (result.isSuccess) { close(); saved.run() }
                            else error = result.exceptionOrNull()?.message ?: "写入失败，请重试"
                        }
                    }
                }
            }
            val sheetPadding = LocalGlasmioSheetContentPadding.current
            val editorScroll = rememberScrollState()
            val canScrollDown by remember(editorScroll) { derivedStateOf { editorScroll.canScrollForward } }
            val reportBlur = LocalSheetScrollProgress.current
            LaunchedEffect(editorScroll, reportBlur) {
                snapshotFlow { (editorScroll.value / 24f).coerceIn(0f, 1f) }.collect {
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
                            .verticalScroll(editorScroll)
                            .padding(
                                start = 16.dp,
                                end = 16.dp,
                                top = sheetPadding.calculateTopPadding() + 8.dp,
                                bottom = 28.dp,
                            ),
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                "基本信息",
                                style = PocketType.sectionTitle,
                                color = colors.secondaryContent,
                                modifier = Modifier.padding(horizontal = 4.dp),
                            )
                            PocketSheetGroupedList {
                                SecretField("名称", values[0], monospace = false, placeholder = "例如 ChatGPT 主账号") { values[0] = it }
                                SecretField("网站域名", values[1], monospace = false, placeholder = "例如 example.com", keyboardType = KeyboardType.Uri) { values[1] = it }
                                SecretField("账号 / 邮箱", values[2], monospace = false, placeholder = "name@example.com", keyboardType = KeyboardType.Email) { values[2] = it }
                                SecretField("备注", values[5], monospace = false, placeholder = "可选说明") { values[5] = it }
                            }
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                "安全凭据与 2FA",
                                style = PocketType.sectionTitle,
                                color = colors.secondaryContent,
                                modifier = Modifier.padding(horizontal = 4.dp),
                            )
                            PocketSheetGroupedList {
                                SecretField("密码", values[3], masked = !reveal, placeholder = "输入登录密码") { values[3] = it }
                                SecretField("2FA 密钥或 otpauth URI", values[4], masked = !reveal, placeholder = "Base32 密钥或 otpauth://") { values[4] = it }
                                GlasmioListRow(
                                    if (reveal) "隐藏密码与密钥" else "显示密码与密钥",
                                    systemName = if (reveal) "eye.slash" else "eye",
                                    showTopSeparator = false,
                                    showDisclosure = false,
                                    onClick = { reveal = !reveal },
                                )
                                if (values[4].isNotBlank()) Box(Modifier.padding(12.dp)) { Code(a, values[4], hero = true) }
                                else Box(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                                    NetworkNote(a.getString(R.string.vault_totp_hint))
                                }
                            }
                        }
                        if (existing != null) GlasmioButton({
                            PocketGlasmioDialogs.alert(a, "删除凭据？", "同时删除账号、密码及 2FA 密钥。", "删除", true) { mutate(true) }
                        }, Modifier.fillMaxWidth(), destructive = true) { Text("删除凭据") }
                    }
                    if (canScrollDown) {
                        Box(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(28.dp)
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
                    if (error.isNotBlank()) NetworkNote(error, true)
                    NetworkSubmit("保存凭据", busy) { mutate(false) }
                }
            }
        }
    }
}
