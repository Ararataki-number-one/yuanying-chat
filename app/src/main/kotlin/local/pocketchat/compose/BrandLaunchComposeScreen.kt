package local.pocketchat

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.IosTypography
import io.github.neoruaa.glasmio.core.LocalGlassColors
import io.github.neoruaa.glasmio.glass.GlassEmphasis
import io.github.neoruaa.glasmio.ui.GlasmioButton
import io.github.neoruaa.glasmio.ui.GlasmioButtonSize

/** Composed only for first use and Settings preview. The Activity owns all routing. */
internal class BrandLaunchComposeScreen(
    private val host: BrandLaunchActivity,
    private val preview: Boolean
) {
    fun view() = ComposeView(host).apply {
        setContent { PocketGlasmioTheme { Launch() } }
    }

    @Composable
    private fun Launch() {
        val s = workspaceStrings()
        val colors = LocalGlassColors.current
        val version = remember(host) { AppVersion.name(host) }
        val disabledColor = disabledActionTextColor(colors)
        var starting by remember { mutableStateOf(false) }
        Box(
            Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()),
            contentAlignment = Alignment.Center
        ) {
            Column(
                Modifier.widthIn(max = 440.dp).fillMaxWidth().padding(horizontal = 24.dp, vertical = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                WorkspaceVectorGlyph("brand", colors.accent, Modifier.size(80.dp))
                Spacer(Modifier.height(20.dp))
                Text(s("元婴期院士", "PocketChat"), style = IosTypography.largeTitle, color = colors.content)
                Spacer(Modifier.height(8.dp))
                Text(
                    s("每个环境独立保存指纹、网络配置与登录状态。", "Each space has its own fingerprint, network settings and sign-ins."),
                    style = IosTypography.body, color = colors.secondaryContent, textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(48.dp))
                Text(
                    if (starting) s("正在为默认环境启用当前网络…", "Connecting the default space…")
                    else s("为默认环境选择网络，稍后可更改。", "Choose a network for the default space. You can change it later."),
                    style = IosTypography.subheadline, color = colors.secondaryContent, textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(16.dp))
                GlasmioButton(
                    onClick = { host.startWithDirectNetwork { starting = true } },
                    enabled = !starting, modifier = Modifier.fillMaxWidth(),
                    emphasis = GlassEmphasis.Prominent, size = GlasmioButtonSize.Large
                ) {
                    val primaryText = if (starting) s("正在初始化…", "Starting…") else s("使用当前网络", "Use current network")
                    if (starting) Text(primaryText, color = disabledColor) else Text(primaryText)
                }
                Spacer(Modifier.height(12.dp))
                GlasmioButton(
                    onClick = host::startWithNetworkSetup, enabled = !starting,
                    modifier = Modifier.fillMaxWidth(), size = GlasmioButtonSize.Large
                ) {
                    val secondaryText = s("导入订阅或配置代理", "Set up a proxy or subscription")
                    if (starting) Text(secondaryText, color = disabledColor) else Text(secondaryText)
                }
                Text(
                    if (preview) s("返回设置", "Back to Settings") else s("稍后配置，保持断网", "Stay offline for now"),
                    Modifier.clickable(enabled = !starting, role = Role.Button) {
                        if (preview) host.finish() else host.route()
                    }.padding(16.dp),
                    style = IosTypography.subheadline, color = if (starting) colors.tertiaryContent else colors.accent
                )
                Text(
                    "PocketChat $version · Chromium 158",
                    style = IosTypography.caption1, color = colors.secondaryContent
                )
            }
        }
    }
}
