package local.pocketchat

import android.app.Activity
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.glass.*
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.*

import android.view.WindowManager.LayoutParams.FLAG_SECURE
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.input.*
import androidx.compose.ui.window.DialogWindowProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.asCoroutineDispatcher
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

@Composable internal fun SecretField(label: String, value: String, multiline: Boolean = false, masked: Boolean = false,
                                    change: (String) -> Unit) {
    val colors = LocalGlassColors.current
    Column(Modifier.fillMaxWidth().padding(12.dp)) {
        NetworkNote(label)
        BasicTextField(value, change, Modifier.fillMaxWidth().padding(8.dp), singleLine = !multiline,
            minLines = if (multiline) 5 else 1, maxLines = if (multiline) 12 else 1,
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = if (masked) KeyboardType.Password else KeyboardType.Ascii),
            visualTransformation = if (masked) PasswordVisualTransformation() else VisualTransformation.None,
            textStyle = IosTypography.body.copy(color = colors.content, fontFamily = FontFamily.Monospace))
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
            LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item { NetworkNote("$name · AES-256 · 当前站点优先") }
                if (loaded == null) item { NetworkNote("正在解锁…") }
                else if (loaded.status == EnvironmentVaultStore.LoadStatus.READ_ERROR) item {
                    NetworkNote("读取失败，已锁定写入以保护原库。" + loaded.error, true)
                    NetworkSubmit("重试读取") { revision++ }
                } else {
                    item { BrowserSearch(query, "搜索网站或账号") { query = it } }
                    item { NetworkSubmit("新增账号与 2FA") { editor(a, slot, null, host, "") { revision++ } } }
                    if (entries.isEmpty()) item { NetworkNote("没有匹配的凭据") }
                    items(entries, key = { it.id }) { e ->
                        GlasmioGroupedList {
                            GlasmioListRow(e.displayTitle(), subtitle = e.domain + " · " + e.username,
                                systemName = "key.fill", onClick = { editor(a, slot, e, host, "") { revision++ } })
                            if (e.hasTotp()) Code(a, e.totpSecret)
                            Row(Modifier.horizontalScroll(rememberScrollState()).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (browser != null && target != null && target.httpsOrigin.isNotEmpty() &&
                                    EnvironmentVaultCodec.isStrictAutofillMatch(e.domain, target.url)) {
                                    GlasmioButton({ EnvironmentVaultUi.fill(browser, target, e, close) }) { Text("一键填入") }
                                }
                                if (e.password.isNotEmpty()) GlasmioButton({ EnvironmentVaultUi.copyText(a, "密码", e.password) }) { Text("复制密码") }
                                GlasmioButton({ editor(a, slot, e, host, "") { revision++ } }) { Text("编辑") }
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable fun Code(a: Activity, secret: String) {
        var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
        LaunchedEffect(secret) { while (true) { now = System.currentTimeMillis(); delay(100) } }
        val code = remember(secret, now / 1000) { runCatching { TotpGenerator.generate(secret, now) }.getOrNull() }
        if (code == null) NetworkNote(a.getString(R.string.vault_totp_invalid), true)
        else Column(Modifier.fillMaxWidth().clickable {
            runCatching { TotpGenerator.generate(secret, System.currentTimeMillis()) }.getOrNull()?.let {
                EnvironmentVaultUi.copyText(a, "2FA 验证码", it.code)
            }
        }.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(code.formattedCode, Modifier.weight(1f), fontSize = 24.sp, fontFamily = FontFamily.Monospace)
                NetworkNote(a.getString(R.string.vault_totp_seconds, code.remainingSec))
                SfIcon("doc.on.doc", "复制验证码")
            }
            GlasmioProgressView(1f - now % 30000 / 30000f, Modifier.fillMaxWidth())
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
                GlasmioGroupedList {
                    listOf("名称", "网站域名", "账号 / 邮箱", "密码", "2FA 密钥或 otpauth URI", "备注").forEachIndexed { i, label ->
                        if (i == 3 || i == 4) SecretField(label, values[i], masked = !reveal) { values[i] = it }
                        else GlasmioTextField(values[i], { values[i] = it }, placeholder = label, modifier = Modifier.fillMaxWidth().padding(10.dp))
                    }
                    GlasmioListRow(if (reveal) "隐藏密码与密钥" else "显示密码与密钥", onClick = { reveal = !reveal })
                    if (values[4].isNotBlank()) Code(a, values[4]) else NetworkNote(a.getString(R.string.vault_totp_hint))
                }
                NetworkNote(error, true)
                NetworkSubmit("保存凭据", busy) { mutate(false) }
                if (existing != null) GlasmioButton({
                    PocketGlasmioDialogs.alert(a, "删除凭据？", "同时删除账号、密码及 2FA 密钥。", "删除", true) { mutate(true) }
                }) { Text("删除凭据", color = LocalGlassColors.current.destructive) }
            }
        }
    }
}
