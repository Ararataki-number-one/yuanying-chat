package local.pocketchat

import android.os.Bundle
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import androidx.compose.ui.semantics.*
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.scaffold.*
import io.github.neoruaa.glasmio.ui.*

/** One bounded display request per visible host. All library, verification and deletion I/O stays off main. */
@Stable
internal class DownloadsComposeScreen(host: ThemedActivity, actions: SavedFileActions, state: Bundle?) {
    private val controller = DownloadsController(host, actions, state)

    fun view() = controller.view()
    fun save(out: Bundle) = controller.save(out)
    fun resume() = controller.resume()
    fun pause() = controller.pause()
    fun close() = controller.close()
    fun problem(value: String) = controller.problem(value)
    fun refresh() = controller.refresh()

    @Composable
    fun Page(list: LazyListState, render: @Composable (PocketPage) -> Unit) = controller.RenderPage(list, render)
}
