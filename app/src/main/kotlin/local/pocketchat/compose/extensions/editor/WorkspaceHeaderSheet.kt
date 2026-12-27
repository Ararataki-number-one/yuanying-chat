package local.pocketchat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.*

internal fun ExtensionsController.showRenameWorkspaceSheet() {
    val s = host.settingsStrings()
    val current = manager.workspaceHeader()
    PocketGlasmioDialogs.sheet(
        host,
        s("自定义空间名称", "Customize Workspace"),
        fitContent = true,
        bottomFade = false,
    ) { close ->
        val sheetCanvas = pluginSheetCanvas()
        val sheetPadding = LocalGlasmioSheetContentPadding.current
        val scroll = rememberScrollState()
        val imeOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0
        val titleState = remember { TextFieldState(current.title) }
        val subState = remember { TextFieldState(current.subtitle) }

        Column(Modifier.fillMaxWidth()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(scroll)
                    .padding(
                        start = 16.dp,
                        end = 16.dp,
                        top = sheetPadding.calculateTopPadding() + 8.dp,
                        bottom = 16.dp,
                    ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                PocketSheetCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        PluginInputWell(
                            label = s("空间标题", "Workspace title"),
                            state = titleState,
                            placeholder = s("工作台", "Workspace"),
                            singleLine = true,
                        )
                        PluginInputWell(
                            label = s("副标题 / 个人签名", "Subtitle / Tagline"),
                            state = subState,
                            placeholder = s("自由拼装你的个人模块空间", "Craft your personal modular canvas"),
                            singleLine = true,
                        )
                    }
                }
                PluginTonalActionPill(s("恢复默认名称", "Reset default"), "arrow.counterclockwise") {
                    titleState.setTextAndPlaceCursorAtEnd("")
                    subState.setTextAndPlaceCursorAtEnd("")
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
                NetworkSubmit(s("保存空间名称", "Save Header")) {
                    manager.setWorkspaceHeader(titleState.text.toString(), subState.text.toString()) {
                        close()
                        revision++
                    }
                }
            }
        }
    }
}
