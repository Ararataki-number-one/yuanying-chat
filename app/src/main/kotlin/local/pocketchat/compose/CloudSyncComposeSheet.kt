package local.pocketchat

import android.app.Activity
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.ui.*

internal object CloudSyncComposeSheet {
    fun show(a: Activity) {
        PocketGlasmioDialogs.sheet(a, "零知识云同步", bottomFade = false) {
            var saved by remember { mutableStateOf<CloudSyncStore?>(null) }
            var loaded by remember { mutableStateOf(false) }
            var error by remember { mutableStateOf("") }
            LaunchedEffect(Unit) {
                CloudSyncManager.readSettings(a) { ok, value, message ->
                    saved = value
                    error = message
                    loaded = ok
                }
            }
            LinkSheetColumn {
                if (loaded) Editor(a, saved) else LinkNote(error.ifEmpty { "正在读取加密设置…" })
            }
        }
    }

    @Composable
    private fun Secret(label: String, state: TextFieldState) {
        var visible by remember { mutableStateOf(false) }
        PluginInputWell(label, state, "点击输入", keyboardType = KeyboardType.Password,
            masked = !visible, trailing = {
                PocketLinkSecondaryButton(if (visible) "隐藏" else "显示", { visible = !visible }, compact = true)
            })
    }

    @Composable
    private fun Editor(a: Activity, saved: CloudSyncStore?) {
        val config = saved?.config
        androidx.compose.runtime.DisposableEffect(config) { onDispose { config?.close() } }
        var s3 by remember { mutableStateOf(config?.provider == CloudSyncClient.PROVIDER_S3) }
        PocketSegmentedControl(items = listOf(false to "WebDAV", true to "S3 / R2"),
            selected = s3, onSelected = { s3 = it }, modifier = Modifier.fillMaxWidth())
        key(s3) {
            val c = config?.takeIf { (it.provider == CloudSyncClient.PROVIDER_S3) == s3 }
            val endpoint = remember { TextFieldState(c?.endpointUrl.orEmpty()) }
            val path = remember { TextFieldState(c?.basePath ?: CloudSyncClient.DEFAULT_PATH) }
            val region = remember { TextFieldState(c?.region ?: "auto") }
            val bucket = remember { TextFieldState(c?.bucket.orEmpty()) }
            val user = remember { TextFieldState(if (s3) c?.accessKeyId.orEmpty() else c?.username.orEmpty()) }
            val secret = remember { TextFieldState(if (s3) c?.secretAccessKey?.concatToString().orEmpty() else c?.password?.concatToString().orEmpty()) }
            val pass = remember { TextFieldState(c?.passphrase?.concatToString().orEmpty()) }
            var automatic by remember { mutableStateOf(c?.autoSyncEnabled == true) }
            var busy by remember { mutableStateOf(false) }
            var status by remember { mutableStateOf(if (c == null) "" else saved.lastSummary.orEmpty()) }
            var manifest by remember { mutableStateOf<CloudSyncClient.Manifest?>(null) }
            var repairToken by remember { mutableStateOf<String?>(null) }
            fun run(action: Int, confirmation: String? = null) {
                if (busy) return
                val id = user.text.toString()
                val credential = secret.text
                val input = CloudSyncClient.Config(if (s3) CloudSyncClient.PROVIDER_S3 else CloudSyncClient.PROVIDER_WEBDAV,
                    endpoint.text.toString(), path.text.toString(), pass.text,
                    if (s3) "" else id, if (s3) "" else credential, region.text.toString(), bucket.text.toString(),
                    if (s3) id else "", if (s3) credential else "", automatic)
                if (automatic && !input.endpointUrl.startsWith("https://")) {
                    input.close()
                    status = "自动同步需要 HTTPS 地址"
                    return
                }
                busy = true
                status = "处理中…"
                manifest = null
                repairToken = null
                val done = LumaLinkManager.ResultCallback<CloudSyncManager.SyncOutcome> { ok, value, error ->
                    busy = false
                    manifest = value?.manifest
                    repairToken = value?.repairToken
                    status = if (ok) value.summary else error
                }
                when (action) {
                    0 -> CloudSyncManager.testConnection(a, input) { ok, value, error ->
                        busy = false
                        manifest = value?.manifest
                        status = if (ok) "连接成功 · 配置已加密保存" else error
                    }
                    1 -> CloudSyncManager.uploadSnapshotNow(a, input, done)
                    3 -> CloudSyncManager.repairSnapshotNow(a, input, checkNotNull(confirmation), done)
                    else -> CloudSyncManager.pullAndMergeSnapshotNow(a, input, done)
                }
            }
            LinkPanel {
                PluginInputWell(if (s3) "Endpoint URL · Path-style" else "服务地址", endpoint,
                    "https://example.org", keyboardType = KeyboardType.Uri)
                if (s3) {
                    PluginInputWell("Region", region, "auto")
                    PluginInputWell("Bucket", bucket, "bucket")
                }
                PluginInputWell(if (s3) "路径前缀" else "同步目录", path, CloudSyncClient.DEFAULT_PATH)
                PluginInputWell(if (s3) "Access Key ID" else "用户名", user, "点击输入")
                Secret(if (s3) "Secret Access Key" else "密码", secret)
                Secret("零知识加密口令 · age v1", pass)
            }
            LinkPanel {
                PocketSwitchPreference(
                    title = { Text("自动加密同步") },
                    checked = automatic, showTopSeparator = false,
                    description = "保存后生效。数据变更 15 秒后静默上传，仅适用 HTTPS。",
                    onCheckedChange = { automatic = it },
                )
                PocketLinkPrimaryButton("保存并测试连接", { run(0) }, Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PocketLinkSecondaryButton("加密上传快照", { run(1) }, Modifier.weight(1f))
                    PocketLinkSecondaryButton("云端拉取合并", { run(2) }, Modifier.weight(1f))
                }
                if (status.isNotBlank()) LinkNote(status)
                repairToken?.let { token ->
                    LinkNote("当前快照缺失或损坏。修复会将本机合并后的数据设为新备份，可能缺少最新更改。若当前快照已恢复，请重新拉取。")
                    PocketLinkSecondaryButton("确认用合并结果修复云端备份", { run(3, token) }, Modifier.fillMaxWidth())
                }
                manifest?.let {
                    val time = remember(it.updatedAtMs) {
                        if (it.updatedAtMs == 0L) "时间未知" else java.text.DateFormat.getDateTimeInstance().format(java.util.Date(it.updatedAtMs))
                    }
                    LinkNote(it.deviceName + " · " + time + "\n" + it.sizeBytes + " B · SHA-256 " + it.snapshotSha256.take(12) + "…")
                }
                LinkNote("端到端 age v1 加密，只同步电脑环境、互通账号库和工作台，不触碰本地 8 个隔离槽位。云端可见清单元数据。上传会保留历史快照。请先拉取并保管好独立口令。")
            }
        }
    }
}
