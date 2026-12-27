package local.pocketchat

import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.scaffold.*
import io.github.neoruaa.glasmio.ui.*

private val cobalt = Color(0xFF0062CC)

@Composable
internal fun DownloadsController.TaskProgress(s: WorkspaceStrings, model: DownloadRowUi) {
    val colors = LocalGlassColors.current
    val barTint = if (colors.isDark) Color(0xFF6CB7FF) else cobalt
    Column(Modifier.fillMaxWidth().padding(start = 70.dp, end = 16.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)) {
        if (model.total > 0) {
            val progress = (model.received.toFloat() / model.total).coerceIn(0f, 1f)
            GlasmioProgressView(progress, Modifier.fillMaxWidth(), progressTintColor = barTint)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (model.total <= 0 && model.busy) GlasmioProgressIndicator(color = barTint, size = 14.dp)
            Text(model.progressText, style = PocketType.rowSubtitle, color = colors.secondaryContent)
        }
        if (model.reason.isNotEmpty()) Text(model.reason, color = colors.destructive, style = PocketType.rowSubtitle)
        if (model.stale) Text(s("进度暂未更新", "Waiting for progress"), color = colors.secondaryContent, style = PocketType.rowSubtitle)
    }
}

@Composable
internal fun DownloadsController.Confirmations(s: WorkspaceStrings) {
    val files = deletion
    val task = cancellation
    val count = files.size
    val message = if (task != null) DownloadMetadataValues.name(task) else files.take(3)
        .joinToString("\n") { DownloadMetadataValues.name(it) } + if (count > 3) "\n…" else ""
    fun dismiss() {
        deletion = emptyList()
        cancellation = null
    }
    GlasmioAlertDialog(
        visible = count > 0 || task != null, onDismissRequest = ::dismiss,
        title = if (task != null) s("取消下载？", "Cancel download?")
            else s("永久删除 $count 个文件？", if (count == 1) "Delete this file permanently?" else "Delete $count files permanently?"),
        message = message,
        buttons = listOf(
            GlasmioAlertButtonSpec(s("返回", "Back"), ::dismiss, GlasmioAlertButtonRole.Cancel),
            GlasmioAlertButtonSpec(if (task != null) s("取消下载", "Cancel download") else s("删除", "Delete"), {
                dismiss()
                when {
                    task != null -> DownloadTaskControls.send(host, task, DownloadTaskControls.CANCEL)
                    collecting -> deleteSelection(files, s)
                    files.size == 1 -> actions.remove(files.single())
                }
            }, GlasmioAlertButtonRole.Destructive)
        )
    )
}
