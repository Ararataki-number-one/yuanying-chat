package local.pocketchat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.platform.ComposeView
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.*
import org.json.JSONObject

internal class ExtensionsController(val host: ThemedActivity) {
    val manager = PluginManager.get(host)
    var revision by mutableIntStateOf(0)
    var activeTab by mutableIntStateOf(0) // 0=工作台, 1=组件市场
    var editMode by mutableStateOf(false)
    var marketCategory by mutableStateOf("") // ""=All, "download", "widget"
    var installingId by mutableStateOf<String?>(null)
    var notice by mutableStateOf("")
    var noticeError by mutableStateOf(false)
    var refreshing by mutableStateOf(false)

    // Live in-canvas Focus Timer state (survives tab switches and scroll recycling)
    val deadlines = mutableMapOf<String,Long>()
    val timerRunning = mutableStateMapOf<String, Boolean>()
    val timerSeconds = mutableStateMapOf<String, Int>()
    val timerMinutes = mutableStateMapOf<String, Int>()

    // Live Clipboard Radar cache
    var clipboardSnippet by mutableStateOf("")

    val listener = PluginManager.Listener { revision++ }

    fun view() = ComposeView(host).apply {
        setContent {
            PocketGlasmioTheme {
                PocketGlasmioScaffold(renderPage(rememberLazyListState()))
            }
        }
    }

    fun refresh() {
        clipboardSnippet = readClipboardText(host).trim()
        manager.refreshCatalog(false, -1, null)
        revision++
    }

    fun current(card: PluginCardUi) = manager.findInstalled(card.manifest.id)?.takeIf { it.record.sha256 == card.digest }
    fun launchPlugin(card: PluginCardUi, text: String = "") { current(card)?.let { launchPlugin(it, text) } }
    fun confirmUninstall(card: PluginCardUi, s: WorkspaceStrings) { current(card)?.let { confirmUninstall(it, s) } }
    fun showMemoEditorSheet(card: PluginCardUi) { current(card)?.let { showMemoEditorSheet(it) } }
    fun showWidgetCustomizeSheet(card: PluginCardUi) { current(card)?.let { showWidgetCustomizeSheet(it) } }

    fun launchPlugin(plugin: PluginStore.InstalledPlugin, prefillText: String = "") {
        val m = plugin.manifest
        when (m.kind) {
            PluginManifest.KIND_CLOUD_DRIVE -> CloudDrivePluginSheet.show(host, plugin, initialInput = prefillText)
            PluginManifest.KIND_VIDEO_DOWNLOADER -> VideoDownloaderPluginSheet.show(host, plugin, initialInput = prefillText)
            PluginManifest.KIND_AI_QUOTA -> AiQuotaRadarSheet.show(host)
            PluginManifest.KIND_PC_REMOTE_DESKTOP -> PcRemoteDesktopSheet.show(host)
            PluginManifest.KIND_PC_REMOTE_TRANSFER -> PcRemoteTransferSheet.show(host, plugin, initialInput = prefillText)
            PluginManifest.KIND_WIDGET_MEMO -> showMemoEditorSheet(plugin)
            PluginManifest.KIND_WIDGET_NOTE -> showNoteEditorSheet(plugin)
            PluginManifest.KIND_WIDGET_DIVIDER -> showWidgetCustomizeSheet(plugin)
            PluginManifest.KIND_WIDGET_TIMER -> showWidgetCustomizeSheet(plugin)
            PluginManifest.KIND_WIDGET_CLIPBOARD -> {
                clipboardSnippet = readClipboardText(host).trim()
                showPluginDetails(m, plugin)
            }
            else -> {
                val url = m.entryUrl.ifBlank { m.homepageUrl }
                if (url.isNotBlank() && BrowserAddressPolicy.allowed(url)) {
                    val targetSlot = plugin.record.defaultSlot.takeIf { it >= 0 }
                        ?: AppSettings.defaultSlot(host).coerceAtLeast(0)
                    val intent = EnvironmentOverviewUi.browserOpening(host, targetSlot).putExtra("url", url)
                    host.startActivity(intent)
                } else {
                    showPluginDetails(m, plugin)
                }
            }
        }
    }

    fun installCatalogEntry(entry: PluginManifest, s: WorkspaceStrings) {
        if (installingId != null) return
        installingId = entry.id
        notice = ""
        noticeError = false
        manager.installFromCatalog(entry, -1, object : PluginManager.Callback<PluginStore.InstalledPlugin> {
            override fun onSuccess(value: PluginStore.InstalledPlugin) {
                installingId = null
                notice = s("已添加「${entry.displayName(s.english)}」到工作台", "Added ${entry.displayName(s.english)} to Workspace")
                noticeError = false
                revision++
            }

            override fun onError(message: String) {
                installingId = null
                notice = message
                noticeError = true
            }
        })
    }

    fun confirmUninstall(plugin: PluginStore.InstalledPlugin, s: WorkspaceStrings) {
        val name = plugin.displayTitle(s.english)
        PocketGlasmioDialogs.alert(
            host,
            s("移除「$name」？", "Remove $name?"),
            s("将从工作台移除此模块并清理本地 .pcplugin 包，随时可在组件市场重新添加。",
                "Removes this module from your Workspace and deletes the local .pcplugin package. You can re-add it anytime."),
            s("移除", "Remove"),
            true,
        ) {
            timerRunning.remove(plugin.manifest.id)
            timerSeconds.remove(plugin.manifest.id)
            manager.uninstall(plugin.manifest.id) {
                notice = s("已移除「$name」", "Removed $name")
                noticeError = false
                if (manager.installed().isEmpty()) editMode = false
                revision++
            }
        }
    }

    fun movePlugin(id: String, delta: Int) = manager.move(id, delta, null)
    fun resizePlugin(id: String, size: String) = manager.updateAppearance(id, null, size, null, null, null)
    fun saveMemo(id: String, before: List<MemoItem>, items: List<MemoItem>) = manager.editMemo(id, { serializeMemoItems(before) }, { serializeMemoItems(items) })
    fun saveTimer(id: String, minutes: Int) = manager.updateWidget(id, { JSONObject().put("minutes", minutes).toString() }, null)
    fun installedPlugin(id: String) = manager.findInstalled(id)
}
