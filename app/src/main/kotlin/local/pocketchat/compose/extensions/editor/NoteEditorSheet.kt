package local.pocketchat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.*
import org.json.JSONObject

internal fun ExtensionsController.showNoteEditorSheet(plugin: PluginStore.InstalledPlugin) {
    val s = host.settingsStrings()
    PocketGlasmioDialogs.sheet(host, plugin.displayTitle(s.english), bottomFade = false) { close ->
        val sheetCanvas = pluginSheetCanvas()
        val sheetPadding = LocalGlasmioSheetContentPadding.current
        val scroll = rememberScrollState()
        val imeOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0
        val body by produceState<String?>(null, plugin) { value = withContext(Dispatchers.Default) { parseNoteBody(plugin) } }
        val initial = body ?: return@sheet
        val bodyState = remember { TextFieldState(initial) }
        var saving by remember { mutableStateOf(false) }

        Column(Modifier.fillMaxSize()) {
            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(scroll)
                    .padding(
                        start = 16.dp,
                        end = 16.dp,
                        top = sheetPadding.calculateTopPadding() + 8.dp,
                        bottom = 24.dp,
                    ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                PocketSheetCard(Modifier.fillMaxWidth()) {
                    Box(Modifier.fillMaxWidth().padding(14.dp)) {
                        PluginInputWell(
                            label = s("卡片正文", "Card Content"),
                            state = bodyState,
                            placeholder = s("输入想固定在工作台的内容…", "Write your note…"),
                            singleLine = false,
                            minLines = 5,
                            maxLines = 12,
                        )
                    }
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
                        bottom = if (imeOpen) 10.dp else sheetPadding.calculateBottomPadding() + 14.dp,
                    ),
            ) {
                NetworkSubmit(s("保存内容", "Save Note")) {
                    val text = bodyState.text.toString().trim()
                    if (!saving) {
                        saving = true
                        manager.saveNote(plugin.manifest.id, text) { saved ->
                            saving = false
                            if (!host.isDestroyed && !host.isFinishing) {
                                if (saved && text == bodyState.text.toString().trim()) {
                                    close()
                                    revision++
                                } else if (!saved) {
                                    android.widget.Toast.makeText(host, s("便签超出容量或保存失败，草稿已保留", "Save failed. Draft retained."), android.widget.Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
