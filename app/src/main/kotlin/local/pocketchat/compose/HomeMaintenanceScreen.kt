package local.pocketchat

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.scaffold.GlasmioProgressIndicator
import io.github.neoruaa.glasmio.ui.*

/** Dedicated maintenance process. There must be no workspace navigation during cleanup. */
internal class HomeMaintenanceScreen(private val host: ThemedActivity, private val deleting: Boolean) {
    private var working by mutableStateOf(true)

    fun view() = ComposeView(host).apply {
        setContent {
            PocketGlasmioTheme {
                val s = workspaceStrings()
                val colors = LocalGlassColors.current
                Box(
                    Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    GlasmioCard(Modifier.widthIn(max = 440.dp).fillMaxWidth()) {
                        Column(
                            Modifier.fillMaxWidth().padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            if (working) GlasmioProgressIndicator(color = colors.accent, size = 32.dp)
                            val title = when {
                                !working -> s("维护尚未完成", "Maintenance incomplete")
                                deleting -> s("正在清理环境数据…", "Removing space data…")
                                else -> s("正在重置登录与网页数据…", "Resetting sign-in and site data…")
                            }
                            Text(title, style = IosTypography.headline, textAlign = TextAlign.Center,
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                            Text(
                                if (deleting) s("其他环境、订阅库与已保存下载文件会保留。", "Other spaces, subscriptions and saved files are kept.")
                                else s("环境名称、网络线路与已保存下载文件会保留。", "Your space name, routes and saved files are kept."),
                                color = colors.secondaryContent, style = IosTypography.subheadline, textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
        }
    }

    fun begin() { working = true }

    fun issue(error: String): Issue {
        working = false
        return Issue(error)
    }

    inner class Issue(private val message: String) {
        private lateinit var primary: Pair<String, Runnable>
        private var secondary: Pair<String, Runnable>? = null

        fun setPositiveButton(label: String, run: Runnable) { primary = label to run }
        fun setNegativeButton(label: String, run: Runnable) { secondary = label to run }

        fun show() {
            PocketGlasmioDialogs.present(host, null) { visible, close ->
                val s = workspaceStrings()
                var handled by remember { mutableStateOf(false) }
                fun perform(button: Pair<String, Runnable>) {
                    if (handled || !visible) return
                    handled = true
                    close()
                    button.second.run()
                }
                fun label(text: String) = if (text == "重试") s(text, "Retry") else s(text, "Back to spaces")
                GlasmioAlertDialog(
                    visible = visible, onDismissRequest = { perform(secondary ?: primary) },
                    title = if (deleting) s("删除未完成", "Couldn’t remove space") else s("登录重置未完成", "Couldn’t reset sign-in"),
                    message = message,
                    buttons = buildList {
                        secondary?.let { add(GlasmioAlertButtonSpec(label(it.first), { perform(it) }, GlasmioAlertButtonRole.Cancel)) }
                        add(GlasmioAlertButtonSpec(label(primary.first), { perform(primary) }))
                    }
                )
            }
        }
    }
}
