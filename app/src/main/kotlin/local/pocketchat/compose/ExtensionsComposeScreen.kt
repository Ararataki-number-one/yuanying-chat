package local.pocketchat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import com.kyant.capsule.ContinuousRoundedRectangle
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.preference.*
import io.github.neoruaa.glasmio.ui.*

internal data class ExtensionSlot(
    val icon: String, val title: String, val description: String, val boundary: String,
    val launch: ((ExtensionsActivity) -> Unit)? = null,
) {
    fun open(host: ExtensionsActivity) {
        if (launch != null) launch(host)
        else PocketGlasmioDialogs.info(host, title, boundary)
    }
}

internal object ExtensionCatalog {
    fun slots(t: WorkspaceStrings) = listOf(
        ExtensionSlot("chevron.left.forwardslash.chevron.right", t("用户脚本 (Userscript)", "Userscripts"),
            t("按环境独立注入 JS / CSS 增强脚本", "Inject JS and CSS per space"),
            t("计划通过 Chromium 158 在指定站点注入脚本。每个环境单独保存脚本和站点授权。",
                "Planned Chromium 158 injection on approved sites. Each space will keep its own scripts and grants.")),
        ExtensionSlot("puzzlepiece.extension", t("浏览器扩展 (CRX / WebExtension)", "Browser extensions (CRX / WebExtension)"),
            t("独立环境安装、启停与权限隔离", "Install and manage permissions per space"),
            t("计划为每个独立环境槽位保留扩展目录、启用状态和权限清单。当前尚不支持安装。",
                "Each space will have its own directory, activation state and permissions. Installation is pending.")),
        ExtensionSlot("sparkles", t("AI 网页助手与自动化", "AI assistant and automation"),
            t("网页摘要、智能填表与多标签工作流", "Summaries, form filling and tab workflows"),
            t("计划通过 Rust Core 2.0 管理工作流，仅处理当前环境中获得授权的标签页。",
                "Rust Core 2.0 will coordinate workflows limited to authorized tabs in the current space.")),
        ExtensionSlot("network", t("网络规则与请求改写", "Network rules and request rewriting"),
            t("自定义请求头、分流规则与抓包调试", "Headers, routing and request inspection"),
            t("计划在 Chromium 158 的请求处理阶段应用当前环境的规则。规则与调试记录按环境隔离。",
                "Chromium 158 will apply rules during request handling. Rules and logs will stay inside each space.")),
    )
}

internal class ExtensionsComposeScreen(private val host: ExtensionsActivity) {
    private var blocked by mutableStateOf(false)
    private var status by mutableStateOf("")
    private var revision = 0

    fun view() = ComposeView(host).apply { setContent { PocketGlasmioTheme { Workspace() } } }

    fun refresh() {
        blocked = AppSettings.bool(host, BrowserPreferences.DEFAULT_AD_BLOCK, false)
        val ticket = ++revision
        PocketMemoryStore.status(host) {
            if (!host.isDestroyed && ticket == revision) status = it.substringAfterLast('\n')
        }
    }

    @Composable private fun Workspace() {
        val t = workspaceStrings()
        val colors = LocalGlassColors.current
        val slots = remember(t) { ExtensionCatalog.slots(t) }
        val search = { PocketSearchLauncher.show(host) }
        val environments = { WorkspaceNavigation.selectPage(host, AppHub.EXTENSIONS, AppHub.ENVIRONMENTS) }
        val intro = t("面向多环境隔离浏览器的脚本、插件与自动化工作台",
            "Scripts, plugins and automation for isolated browser spaces")
        val title = t("扩展中心", "Extension center")
        val block = t("广告与追踪拦截", "Ad and tracker blocking")
        PocketGlasmioScaffold(host, AppHub.EXTENSIONS, t("扩展", "Extensions"),
            t("浏览器能力与自动化", "Browser tools and automation"),
            listOf(headerIcon("magnifyingglass", t("搜索", "Search"), search))) {
            item("hero") {
                GlasmioCard(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Box(Modifier.size(48.dp).background(colors.accent.copy(alpha = .12f),
                            ContinuousRoundedRectangle(16.dp)), contentAlignment = Alignment.Center) {
                            SfIcon("sparkles", null, size = 26.dp, tint = colors.accent)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(title, style = IosTypography.headline)
                            Text(intro, style = IosTypography.footnote, color = colors.secondaryContent)
                        }
                        GlasmioListValuePill(t("已就绪", "Ready"), onClick = {
                            PocketGlasmioDialogs.info(host, title, t("内置能力已可使用。标有“待开发”的功能尚未开放。",
                                "Built-in tools are available. Planned features are still in development."))
                        })
                    }
                }
            }
            item("builtins") {
                Column {
                    GlasmioPreferenceGroupTitle(t("已内置能力", "Built-in tools"))
                    GlasmioGroupedList {
                        GlasmioSwitchPreference(title = { Text(block) }, switchContentDescription = block,
                            description = t("下次启动浏览器时生效，保留各环境的单独设置。", "Applies on next launch. Space overrides are preserved."),
                            icon = { SfIcon("shield.fill", null, tint = colors.accent) },
                            checked = blocked, onCheckedChange = {
                                AppSettings.put(host, BrowserPreferences.DEFAULT_AD_BLOCK, it.toString())
                                blocked = AppSettings.bool(host, BrowserPreferences.DEFAULT_AD_BLOCK, false)
                            }, showTopSeparator = false)
                        Entry("magnifyingglass", t("全局记忆与命令搜索", "Search memory and commands"), status, action = search)
                        Entry("touchid", t("环境指纹与伪装引擎", "Browser fingerprint"),
                            t("Chromium 158 · 独立硬件与网络环境", "Chromium 158 · Isolated hardware and network")) {
                            val slot = AppSettings.recentSlot(host)
                            if (slot < 0) environments() else host.startActivity(EnvironmentOverviewUi.detailsOpening(host, slot))
                        }
                        Entry("key.fill", t("密码本与 2FA 自动填充", "Passwords and 2FA autofill"),
                            t("按环境隔离加密凭据与动态验证码", "Encrypted credentials and one-time codes per space"), action = environments)
                    }
                }
            }
            item("catalog") {
                Column {
                    GlasmioPreferenceGroupTitle(t("后续重点扩展槽位", "Upcoming extensions"))
                    GlasmioGroupedList {
                        slots.forEachIndexed { index, slot ->
                            Entry(slot.icon, slot.title, slot.description, index == 0,
                                if (slot.launch == null) t("待开发", "Planned") else null) { slot.open(host) }
                        }
                    }
                }
            }
        }
    }

    @Composable private fun Entry(icon: String, label: String, detail: String, first: Boolean = false,
        badge: String? = null, action: () -> Unit) {
        GlasmioPreferenceEntry(title = { Text(label) }, description = detail,
            icon = { SfIcon(icon, null, size = 22.dp, tint = LocalGlassColors.current.accent) },
            trailingContent = {
                if (badge != null) GlasmioListValuePill(badge, onClick = action)
                else SfIcon("chevron.right", null, size = 12.dp, tint = LocalGlassColors.current.tertiaryContent)
            }, showTopSeparator = !first, onClick = action)
    }
}
