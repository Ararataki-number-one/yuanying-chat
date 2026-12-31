package local.pocketchat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.*
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.*

/**
 * Shared Personal Modular Bento Desktop Workspace (`工作台 | 组件市场`).
 * Completely decoupled from the Browser; ships with ZERO preinstalled modules.
 * Users assemble lightweight .pcplugin downloaders, live efficiency widgets, and custom cards
 * across 1x1 / 2x1 / 2x2 / divider Bento layouts with custom titles, colors, icons, and order.
 */
@Stable
internal class ExtensionsComposeScreen(host: ThemedActivity) {
    private val controller = ExtensionsController(host)

    fun view() = controller.view()
    fun refresh() = controller.refresh()

    @Composable
    fun Page(list: LazyListState, render: @Composable (PocketPage) -> Unit) = controller.RenderPage(list, render)
}
