package local.pocketchat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.*
import androidx.compose.foundation.lazy.LazyColumn

internal fun ExtensionsController.showMemoEditorSheet(plugin: PluginStore.InstalledPlugin) {
    val s = host.settingsStrings()
    PocketGlasmioDialogs.sheet(host, plugin.displayTitle(s.english), bottomFade = false) { close ->
        val colors = LocalGlassColors.current
        val haptics = LocalHapticFeedback.current
        val sheetCanvas = pluginSheetCanvas()
        val sheetPadding = LocalGlasmioSheetContentPadding.current
        val scroll = rememberScrollState()
        val imeOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0

        val loaded by produceState<List<MemoItem>?>(null, plugin) {
            value = withContext(Dispatchers.Default) { parseMemoItems(plugin.record.widgetDataJson) }
        }
        val initial = loaded ?: return@sheet
        var items by remember { mutableStateOf(initial) }
        val inputState = remember { TextFieldState() }

        fun persist(next: List<MemoItem>) {
            items = next
            saveMemo(plugin.manifest.id, next)
        }

        fun addNew() {
            val txt = inputState.text.toString().trim()
            if (txt.isEmpty()) return
            val id = "m" + (System.currentTimeMillis() % 1_000_000L)
            persist(listOf(MemoItem(id, txt, false)) + items)
            inputState.setTextAndPlaceCursorAtEnd("")
            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        }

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
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        PluginInputWell(
                            label = s("新增待办 / 灵感", "Add item"),
                            state = inputState,
                            placeholder = s("输入后点添加，同步显示在工作台桌面", "Type a note or task…"),
                            singleLine = true,
                            trailing = {
                                PluginTonalActionPill(s("添加", "Add"), "plus", accent = true) { addNew() }
                            },
                        )
                    }
                }

                if (items.isNotEmpty()) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            s("共 ${items.size} 条 · ${items.count { it.done }} 条已完成", "${items.size} items · ${items.count { it.done }} done"),
                            style = PocketType.rowSubtitle,
                            color = colors.secondaryContent,
                        )
                        if (items.any { it.done }) {
                            Text(
                                s("清理已完成", "Clear done"),
                                style = PocketType.chip.copy(fontWeight = FontWeight.SemiBold),
                                color = colors.accent,
                                modifier = Modifier.clickable(role = Role.Button) {
                                    persist(items.filter { !it.done })
                                },
                            )
                        }
                    }

                    val keys = remember(items) {
                        val occurrences = mutableMapOf<String,Int>()
                        items.map { it.id + ":" + occurrences.merge(it.id,1,Int::plus) }
                    }
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
                        itemsIndexed(items, key = { i, _ -> keys[i] }, contentType = { _, _ -> "memo" }) { idx, item ->
                            if (idx > 0) {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(start = 48.dp, end = 14.dp)
                                        .height(0.5.dp)
                                        .background(colors.separator.copy(alpha = 0.55f)),
                                )
                            }
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                        persist(items.map { if (it.id == item.id) it.copy(done = !it.done) else it })
                                    }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                SfIcon(
                                    if (item.done) "checkmark.circle.fill" else "circle",
                                    null,
                                    size = 20.dp,
                                    tint = if (item.done) colors.accent else colors.tertiaryContent,
                                )
                                Text(
                                    item.text,
                                    style = PocketType.rowTitle.copy(
                                        textDecoration = if (item.done) TextDecoration.LineThrough else TextDecoration.None,
                                    ),
                                    color = if (item.done) colors.secondaryContent else colors.content,
                                    modifier = Modifier.weight(1f),
                                )
                                Box(
                                    Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .clickable(role = Role.Button) {
                                            persist(items.filter { it.id != item.id })
                                        },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    SfIcon("xmark", null, size = 12.dp, tint = colors.tertiaryContent)
                                }
                            }
                        }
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
                NetworkSubmit(s("完成", "Done")) { close() }
            }
        }
    }
}
