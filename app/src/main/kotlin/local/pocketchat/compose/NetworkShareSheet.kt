package local.pocketchat

import android.app.Activity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.glass.*
import io.github.neoruaa.glasmio.preference.*
import io.github.neoruaa.glasmio.ui.*
import io.github.neoruaa.glasmio.scaffold.GlasmioProgressIndicator
import org.json.JSONArray

/** This state contains display data and callbacks. Snapshot validation stays in NetworkShareUi. */
internal class NetworkShareSheet(private val activity: Activity, private val title: String) {
    private data class Action(val label: String, val run: Runnable)
    private val actions = mutableStateListOf<Action>()
    private val notes = mutableStateListOf<String>()
    private var submit: Action? = null
    private var address = ""
    private var loading by mutableStateOf("")
    private var failure by mutableStateOf("")
    private var active by mutableStateOf(true)
    private var expired = false
    private var close: Runnable? = null
    private var scope: (@Composable () -> Unit)? = null

    fun note(text: String) { notes.add(text) }
    fun action(label: String, run: Runnable) {
        if (label == "查看原因") actions.removeAll { it.label == label }
        actions.add(Action(label, run))
    }
    fun primary(label: String, run: Runnable) { submit = Action(label, run) }
    fun address(value: String) { address = value }
    fun isShowing() = !expired && close != null && !activity.isDestroyed && !activity.isFinishing
    fun isEnabled() = active
    fun setEnabled(value: Boolean) { active = value }
    fun error(text: String) {
        loading = ""
        active = true
        failure = text
    }

    fun dismiss() { close?.run() }
    fun progress(message: String) {
        loading = message
        show()
    }

    fun choose(owner: EnvironmentSpec.Identity, entryOnly: Boolean, versions: JSONArray) {
        var selected by mutableIntStateOf(0)
        var kind by mutableStateOf(if (entryOnly) "entry" else "route")
        active = !versions.optJSONObject(0).optBoolean("unavailable")
        scope = {
            if (!entryOnly) {
                PocketSheetGroupTitle("分享范围")
                PocketSegmentedControl(
                    items = listOf("entry" to "入口订阅", "exit" to "固定出口", "route" to "整条线路"),
                    selected = kind, onSelected = { kind = it }, modifier = Modifier.fillMaxWidth()
                )
            }
            PocketSheetGroupTitle("配置快照")
            PocketSheetGroupedList {
                for (i in 0 until versions.length()) {
                    val source = versions.getJSONObject(i)
                    val available = !source.optBoolean("unavailable")
                    GlasmioListRow(
                        if (source.optString("source") == "saved") "已保存的配置" else "正在运行的配置",
                        detail = if (available) "v" + source.optLong("savedRevision") else "暂不可读取",
                        systemName = if (i == selected) "checkmark.circle.fill" else "circle",
                        showTopSeparator = i > 0, showDisclosure = false,
                        onClick = { selected = i; active = available }
                    )
                }
            }
        }
        primary("准备分享") {
            val source = versions.getJSONObject(selected)
            if (!source.optBoolean("unavailable")) {
                val request = try {
                    NetworkSharePreparation.Request(
                        owner, source.optString("source"), kind, source.optString("version"), ""
                    )
                } catch (_: IllegalArgumentException) {
                    error("配置版本无效，请刷新网络设置后重试。")
                    return@primary
                }
                dismiss()
                NetworkShareUi.chooseEntry(activity, request)
            }
        }
        show()
    }

    fun show() {
        if (activity.isFinishing || activity.isDestroyed) return
        close = PocketGlasmioDialogs.sheet(activity, title, Runnable { close = null }) { cancel ->
            LaunchedEffect(loading) {
                if (loading.isNotEmpty()) {
                    kotlinx.coroutines.delay(SubscriptionTask.IMPORT_MS.toLong())
                    if (isShowing() && loading.isNotEmpty()) {
                        expired = true
                        error("读取配置超时，请关闭后重新选择分享内容。")
                    }
                }
            }
            val colors = LocalGlassColors.current
            val sheetPadding = LocalGlasmioSheetContentPadding.current
            val listState = rememberLazyListState()
            val edge = rememberSheetLazyBlurProgress(listState)
            val reportBlur = LocalSheetScrollProgress.current
            LaunchedEffect(edge, reportBlur) { reportBlur?.invoke(edge) }
            LazyColumn(
                Modifier.fillMaxWidth(),
                state = listState,
                contentPadding = PaddingValues(
                    start = 16.dp, end = 16.dp,
                    top = sheetPadding.calculateTopPadding() + 8.dp,
                    bottom = sheetPadding.calculateBottomPadding() + 24.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (loading.isNotEmpty()) item("loading", contentType = "loading") {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        GlasmioProgressIndicator(color = colors.accent, size = 20.dp)
                        Text(loading, style = IosTypography.body)
                    }
                }
                if (failure.isNotEmpty()) item("failure", contentType = "failure") {
                    Text(failure, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = IosTypography.subheadline, color = colors.destructive)
                }
                if (notes.isNotEmpty()) item("notes", contentType = "notes") {
                    PocketSheetCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            notes.forEach { Text(it, style = IosTypography.subheadline) }
                        }
                    }
                }
                scope?.let { render -> item("scope", contentType = "scope") { Column { render() } } }
                if (address.isNotEmpty()) item("address", contentType = "address") {
                    PocketSheetCard(Modifier.fillMaxWidth()) {
                        Text(address, Modifier.padding(16.dp), style = IosTypography.footnote.copy(
                            fontFamily = FontFamily.Monospace, fontFeatureSettings = "tnum"))
                    }
                }
                if (actions.size <= 8 && actions.isNotEmpty()) item("actionsGroup", contentType = "actionsGroup") {
                    PocketSheetGroupedList {
                        actions.forEachIndexed { index, action -> ActionRow(action, index > 0) }
                    }
                } else itemsIndexed(actions, key = { idx, action -> "$idx:${action.label}" }, contentType = { _, _ -> "actionRow" }) { _, action ->
                    PocketSheetGroupedList { ActionRow(action, false) }
                }
                submit?.let { button ->
                    item("submit", contentType = "submit") {
                        GlasmioButton(onClick = { if (isShowing() && active) button.run.run() },
                            modifier = Modifier.fillMaxWidth(), enabled = active,
                            size = GlasmioButtonSize.Large, emphasis = GlassEmphasis.Prominent) { Text(button.label) }
                    }
                }
                item("cancel", contentType = "cancel") {
                    GlasmioButton(onClick = cancel, modifier = Modifier.fillMaxWidth()) {
                        Text(if (submit == null && loading.isEmpty()) "关闭" else "取消")
                    }
                }
            }
        }
    }

    @Composable
    private fun ActionRow(action: Action, separator: Boolean) {
        val icon = when {
            action.label.startsWith("复制") -> "document"
            action.label.startsWith("重试") -> "arrow.clockwise"
            action.label.contains("分享") -> "square.and.arrow.up"
            action.label.contains("原因") -> "info.circle"
            else -> "network"
        }
        GlasmioListRow(action.label, systemName = icon, enabled = active, showTopSeparator = separator, onClick = {
            if (active && isShowing()) action.run.run()
        })
    }
}
