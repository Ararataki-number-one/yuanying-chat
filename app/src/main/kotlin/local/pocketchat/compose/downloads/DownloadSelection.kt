package local.pocketchat

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.scaffold.*
import io.github.neoruaa.glasmio.ui.*

@Composable
internal fun DownloadsController.ScrollingActions(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

@Composable
internal fun DownloadsController.SmallAction(label: String, danger: Boolean = false, click: () -> Unit) {
    GlasmioButton(onClick = click, size = GlasmioButtonSize.Small, destructive = danger) { Text(label) }
}

@Composable
internal fun DownloadsController.SelectionBar(s: WorkspaceStrings, addPage: () -> Unit, review: () -> Unit) {
    ScrollingActions {
        SmallAction(s("选本页", "Select page")) {
            addPage()
        }
        if (selected.isNotEmpty()) {
            SmallAction(s("已选 ", "Selected ") + selected.size, click = review)
            SmallAction(s("分享", "Share")) {
                DownloadCollectionShare.share(host, actions, collection.snapshot(), ::syncSelection)
            }
            SmallAction(s("删除", "Delete"), danger = true) {
                if (!actions.busy && actions.exporting == null) deletion = collection.selected.values.toList()
            }
        }
    }
}

@Composable
internal fun DownloadsController.SelectionReview(s: WorkspaceStrings, visible: Boolean, close: () -> Unit) {
    PocketThemeState.revision
    val warm = AppAppearance.warm()
    val palette = LocalGlassColors.current
    val sheetTitle = s("已选文件", "Selected files")
    val sheetBackground: (@Composable BoxScope.() -> Unit)? = if (warm) {
        val bg = palette.groupedBackground
        { Box(Modifier.matchParentSize().background(bg)) }
    } else null
    GlasmioBottomSheet(
        visible = visible,
        onDismissRequest = close,
        title = sheetTitle,
        contentBackground = sheetBackground,
        topBar = {
            GlasmioSheetTopToolbar(sheetTitle, actions = {
                PocketSheetCloseButton(s("关闭", "Close"), close)
            })
        },
    ) {
        val providers = if (warm) arrayOf(LocalGlassColors provides palette) else emptyArray()
        CompositionLocalProvider(*providers) {
            val padding = LocalGlasmioSheetContentPadding.current
            GlasmioSheetCardList(
                Modifier.fillMaxWidth().weight(1f),
                state = rememberLazyListState(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp,
                    bottom = padding.calculateBottomPadding() + 16.dp)
            ) {
                items(selected.toList(), key = { it }, contentType = { "selectedFile" }) { key ->
                    collection.selected[key]?.let { row ->
                        PocketSheetGroupedList {
                            GlasmioListRow(
                                DownloadMetadataValues.name(row), systemName = "minus.circle",
                                onClick = { toggle(row); if (selected.isEmpty()) close() },
                                showDisclosure = false, showTopSeparator = false
                            )
                        }
                    }
                }
            }
        }
    }
}
