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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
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
    var focused by remember { mutableStateOf(false) }
    val shape = ContinuousRoundedRectangle(12.dp)
    val stroke = if (focused) colors.accent.copy(alpha = 0.65f) else colors.separator
    val family = if (monospace) FontFamily.Monospace else null
    val resolvedKeyboard = keyboardType ?: when {
        masked -> KeyboardType.Password
        monospace -> KeyboardType.Ascii
        else -> KeyboardType.Text
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        NetworkNote(label)
        Box(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(colors.groupedBackground)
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
                            color = colors.tertiaryContent,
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
        val name = Profiles.display(a, slot)
        PocketGlasmioDialogs.sheet(a, "密码本 / 2FA") { close ->
            SecureSheet(a)
            var query by remember { mutableStateOf("") }
            var revision by remember { mutableIntStateOf(0) }
            val result by produceState<EnvironmentVaultStore.LoadResult?>(null, revision) {
                value = null
                value = withContext(io) { EnvironmentVaultStore.loadStrict(a.applicationContext, slot) }
            }
            val loaded = result
            val entries = remember(loaded, query) {
                EnvironmentVaultCodec.sortForHost(loaded?.entries.orEmpty(), host).filter { e ->
                    listOf(e.title, e.domain, e.username, e.note).any { it.contains(query.trim(), true) }
                }
            }
            val sheetPadding = LocalGlasmioSheetContentPadding.current
            val listState = rememberLazyListState()
            val edge = rememberSheetLazyBlurProgress(listState)
            val reportBlur = LocalSheetScrollProgress.current
            LaunchedEffect(edge, reportBlur) { reportBlur?.invoke(edge) }
            LazyColumn(
                Modifier.fillMaxWidth(),
                state = listState,
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = sheetPadding.calculateTopPadding() + 8.dp,
                    bottom = sheetPadding.calculateBottomPadding() + 28.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item("note", contentType = "note") { NetworkNote("$name · AES-256 · 当前站点优先") }
                if (loaded == null) item("loading", contentType = "loading") { NetworkNote("正在解锁…") }
                else if (loaded.status == EnvironmentVaultStore.LoadStatus.READ_ERROR) item("error", contentType = "error") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        NetworkNote("读取失败，已锁定写入以保护原库。" + loaded.error, true)
                        NetworkSubmit("重试读取") { revision++ }
                    }
                } else {
                    item("search", contentType = "search") { BrowserSearch(query, "搜索网站或账号") { query = it } }
                    item("add", contentType = "add") { NetworkSubmit("新增账号与 2FA") { editor(a, slot, null, host, "") { revision++ } } }
                    if (entries.isEmpty()) item("empty", contentType = "empty") {
                        val hasQuery = query.isNotBlank()
                        GlasmioContentUnavailableView(
                            if (hasQuery) GlasmioContentUnavailableConfiguration.search(
                                "没有匹配的凭据",
                                "换个网站域名或账号关键词试试。",
                            ) else GlasmioContentUnavailableConfiguration.empty(
                                "还没有保存凭据",
                                "加密保存账号密码与 2FA 密钥\n按当前站点自动优先排序",
                                systemName = "key",
                            ),
                            Modifier.fillMaxWidth().heightIn(min = 210.dp),
                        )
                    }
                    items(entries, key = { it.id }, contentType = { "entry" }) { e ->
                        PocketSheetGroupedList {
                            GlasmioListRow(
                                e.displayTitle(),
                                subtitle = listOf(e.domain, e.username).filter(String::isNotBlank).joinToString(" · "),
                                systemName = "key",
                                showTopSeparator = false,
                                onClick = { editor(a, slot, e, host, "") { revision++ } },
                            )
                            if (e.hasTotp()) Box(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                                Code(a, e.totpSecret)
                            }
                            Row(
                                Modifier.horizontalScroll(rememberScrollState()).padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (browser != null && target != null && target.httpsOrigin.isNotEmpty() &&
                                    EnvironmentVaultCodec.isStrictAutofillMatch(e.domain, target.url)) {
                                    GlasmioButton({ EnvironmentVaultUi.fill(browser, target, e, close) },
                                        size = GlasmioButtonSize.Medium, emphasis = GlassEmphasis.Prominent) { Text("一键填入") }
                                }
                                if (e.password.isNotEmpty()) GlasmioButton({ EnvironmentVaultUi.copyText(a, "密码", e.password) },
                                    size = GlasmioButtonSize.Medium) { Text("复制密码") }
                                GlasmioButton({ editor(a, slot, e, host, "") { revision++ } },
                                    size = GlasmioButtonSize.Medium) { Text("编辑") }
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable fun Code(a: Activity, secret: String) {
        val colors = LocalGlassColors.current
        var epochSecond by remember(secret) { mutableLongStateOf(System.currentTimeMillis() / 1000L) }
        val progress = remember(secret) {
            Animatable((1f - (System.currentTimeMillis() % 30_000L) / 30_000f).coerceIn(0f, 1f))
        }
        LaunchedEffect(secret) {
            while (true) {
                val nowMs = System.currentTimeMillis()
                epochSecond = nowMs / 1000L
                val waitMs = (1000L - (nowMs % 1000L) + 15L).coerceIn(50L, 1050L)
                delay(waitMs)
            }
        }
        LaunchedEffect(secret) {
            while (true) {
                val nowMs = System.currentTimeMillis()
                val remainingMs = (30_000L - (nowMs % 30_000L)).coerceAtLeast(50L)
                progress.snapTo((remainingMs / 30_000f).coerceIn(0f, 1f))
                progress.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(durationMillis = remainingMs.toInt(), easing = LinearEasing),
                )
            }
        }
        val code = remember(secret, epochSecond) {
            runCatching { TotpGenerator.generate(secret, epochSecond * 1000L) }.getOrNull()
        }
        if (code == null) NetworkNote(a.getString(R.string.vault_totp_invalid), true)
        else {
            val expiring = code.remainingSec <= 5
            val warnColor = if (colors.isDark) Color(0xFFFF9F0A) else Color(0xFFD97706)
            val progressColor = if (expiring) warnColor else colors.accent
            val trackColor = if (colors.isDark) Color.White.copy(alpha = 0.14f) else colors.separator.copy(alpha = 0.55f)
            val shape = remember { ContinuousRoundedRectangle(14.dp) }
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(colors.groupedBackground)
                    .clickable {
                        runCatching { TotpGenerator.generate(secret, System.currentTimeMillis()) }.getOrNull()?.let {
                            EnvironmentVaultUi.copyText(a, "2FA 验证码", it.code)
                        }
                    }
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        code.formattedCode,
                        Modifier.weight(1f),
                        fontSize = 26.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.5.sp,
                        fontFamily = FontFamily.Monospace,
                        color = if (expiring) warnColor else colors.content,
                    )
                    SemanticStatusPill(
                        label = a.getString(R.string.vault_totp_seconds, code.remainingSec),
                        tone = if (expiring) StatusTone.WARNING else StatusTone.POSITIVE,
                    )
                    Box(
                        Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(colors.accent.copy(alpha = if (colors.isDark) 0.18f else 0.10f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        SfIcon(
                            "doc.on.doc",
                            "复制验证码",
                            size = 16.dp,
                            tint = if (colors.isDark) Color(0xFF409CFF) else colors.accent,
                        )
                    }
                }
                // Read progress.value strictly inside DrawScope: 60fps smooth decay with 0 recompositions.
                Canvas(
                    Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(trackColor),
                ) {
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

    @JvmStatic fun editor(a: Activity, slot: Int, existing: Entry?, domain: String, seed: String, saved: Runnable) {
        PocketGlasmioDialogs.sheet(a, if (existing == null) "新增凭据" else "编辑凭据") { close ->
            SecureSheet(a)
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
            NetworkSheetBody {
                Column {
                    PocketSheetGroupTitle("基本信息")
                    PocketSheetGroupedList {
                        SecretField("名称", values[0], monospace = false, placeholder = "例如 ChatGPT 主账号") { values[0] = it }
                        SecretField("网站域名", values[1], monospace = false, placeholder = "例如 example.com", keyboardType = KeyboardType.Uri) { values[1] = it }
                        SecretField("账号 / 邮箱", values[2], monospace = false, placeholder = "name@example.com", keyboardType = KeyboardType.Email) { values[2] = it }
                        SecretField("备注", values[5], monospace = false, placeholder = "可选说明") { values[5] = it }
                    }
                }
                Column {
                    PocketSheetGroupTitle("安全凭据与 2FA")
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
                        if (values[4].isNotBlank()) Box(Modifier.padding(12.dp)) { Code(a, values[4]) }
                        else Box(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                            NetworkNote(a.getString(R.string.vault_totp_hint))
                        }
                    }
                }
                if (error.isNotBlank()) NetworkNote(error, true)
                NetworkSubmit("保存凭据", busy) { mutate(false) }
                if (existing != null) GlasmioButton({
                    PocketGlasmioDialogs.alert(a, "删除凭据？", "同时删除账号、密码及 2FA 密钥。", "删除", true) { mutate(true) }
                }, Modifier.fillMaxWidth(), destructive = true) { Text("删除凭据") }
            }
        }
    }
}
