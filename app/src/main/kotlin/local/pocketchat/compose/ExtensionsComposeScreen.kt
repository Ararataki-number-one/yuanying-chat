package local.pocketchat

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView

internal class ExtensionsComposeScreen(private val host: ExtensionsActivity) {
    fun view() = ComposeView(host).apply { setContent { PocketGlasmioTheme { Workspace() } } }

    fun refresh() {}

    @Composable private fun Workspace() {
        val t = workspaceStrings()
        PocketGlasmioScaffold(host, AppHub.EXTENSIONS, t("扩展", "Extensions")) {}
    }
}
