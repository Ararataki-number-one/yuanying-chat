package local.pocketchat

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.ui.*
import org.json.JSONObject

/** Browser-only live controls. Editing the saved configuration always goes through NetworkWindowSheet. */
internal class ChromiumNetworkSheet(private val ui: ChromiumNetworkUi) {
    private val a = ui.activity
    private val runtime = a.runtime
    private val route = runtime?.route
    private var dismiss: Runnable? = null
    private var picker: Runnable? = null
    var details by mutableStateOf("")
    var verification by mutableStateOf("")

    fun show() {
        dismiss = PocketGlasmioDialogs.sheet(a, "网络情况", Runnable {
            picker?.run()
            dismiss = null
            ui.dismissed(this)
        }) { close ->
            NetworkSheetBody {
                PocketSheetGroupedList {
                    Column(Modifier.padding(16.dp)) {
                        NetworkNote(details, mono = true)
                        NetworkNote(verification)
                    }
                }
                if (route?.hasInternal() == true) {
                    PocketSheetGroupedList {
                        GlasmioListRow("切换入口节点", systemName = "network", showTopSeparator = false, onClick = ::switcher)
                        GlasmioListRow("测速并切换至最快入口", onClick = { ui.rescanEntriesNow(true) })
                        GlasmioListRow("批量测速入口", onClick = { ui.rescanEntriesNow(false) })
                    }
                }
                PocketSheetGroupedList {
                    GlasmioListRow("立即测速", showTopSeparator = false, onClick = ui::measureNow)
                    GlasmioListRow("核对当前线路", onClick = ui::checkRoute)
                }
                NetworkSubmit("此环境的网络设置") { close(); a.openNetworkSettings() }
            }
        }
    }

    fun close() { dismiss?.run() }

    private fun switcher() {
        if (picker != null || runtime == null || route == null) return
        var names by mutableStateOf(emptyList<String>())
        var samples by mutableStateOf(JSONObject())
        var current by mutableStateOf("")
        var busy by mutableStateOf(false)
        var status by mutableStateOf("正在读取入口与延迟…")
        fun valid() = !a.destroyed && !a.isFinishing && a.runtime === runtime && runtime.route === route
        fun load() {
            busy = true
            NetworkWorkspaceUi.readSource(a, {
                val network = runtime.network
                if (route.receipt != null && network != null) network.entryPoolSnapshot()
                else {
                    val pool = Profiles.global(a).contentResolver.call(NetworkBridge.uri(a, runtime.slot), "entryPool", null, null)
                    J.parse(pool?.getString("json", "{}") ?: "{}")
                }
            }) { snap, problem ->
                busy = false
                if (!valid()) { status = "当前线路已变化，请重新打开。"; return@readSource }
                if (snap == null) { status = problem; return@readSource }
                names = EntrySelection.strings(snap.optJSONArray("entries")).toList()
                samples = snap.optJSONObject("latencies") ?: JSONObject()
                current = snap.optString("current")
                if (names.isEmpty()) status = "暂无可切换入口，请先连接订阅线路。"
                else if (status.startsWith("正在读取")) status = a.getString(R.string.entry_pool_size, names.size)
            }
        }
        fun apply(action: String, node: String = "") {
            if (busy || node.isNotBlank() && current == node) return
            if (!valid()) { status = "当前线路已变化，请重新打开。"; return }
            if (action != "rescanEntries" && a.files?.hasActiveDownload() == true) {
                ReferenceUi.hapticReject(ui.activity.root)
                status = "当前有文件正在下载，完成后即可切换入口。"
                return
            }
            busy = true
            status = if (node.isEmpty()) "正在测速…" else a.getString(R.string.entry_checking, NetworkWorkspaceUi.nodeName(node))
            val done = NativeNetwork.Callback { ok, message ->
                if (picker != null && !a.destroyed) {
                    busy = false
                    status = message.orEmpty().ifBlank { if (ok) "已完成" else "操作未完成，请重试。" }
                    if (ok) ReferenceUi.hapticConfirm(ui.activity.root) else ReferenceUi.hapticReject(ui.activity.root)
                    ui.switched()
                    load()
                }
            }
            val network = runtime.network
            if (route.receipt != null && network != null) {
                when (action) {
                    "selectEntry" -> network.selectInteractive(node, done)
                    "rescanEntries" -> network.rescanInteractive(done)
                    else -> network.rescanAndSelectFastestInteractive(done)
                }
            } else {
                val args = if (node.isBlank()) null else J.obj("entry", node)
                NetworkBridge.run(a, runtime.slot, action, args, "", a.openedEnvironment) { ok, text, _ -> done.done(ok, text) }
            }
        }
        picker = PocketGlasmioDialogs.sheet(a, "切换入口节点", Runnable { picker = null }) {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    NetworkNodeList(names, samples, !busy, { it == current }, { apply("selectEntry", it) })
                }
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    NetworkNote(status)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GlasmioButton(onClick = { apply("rescanEntries") }, enabled = !busy) { Text("仅测速") }
                        GlasmioButton(onClick = { apply("rescanAndSelectFastest") }, enabled = !busy && names.isNotEmpty()) {
                            Text("测速并切最快")
                        }
                    }
                }
            }
        }
        load()
    }
}
