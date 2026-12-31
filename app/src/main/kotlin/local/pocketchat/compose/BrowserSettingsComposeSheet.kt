package local.pocketchat

import android.app.Activity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class BrowserSettingsSnapshot(
    val home: String,
    val restore: Boolean,
    val autoHideTopBar: Boolean,
    val favorites: List<BrowserHomePresets.CustomSite>,
    val spaceTitle: String,
    val engineVersion: String,
)

/** Homepage writes stay bound to the identity captured by the original navigation request. */
internal object BrowserSettingsComposeSheet {
    @JvmStatic
    fun show(a: Activity, identity: EnvironmentSpec.Identity, refresh: Runnable?) {
        val s = a.settingsStrings()
        val profile = Profiles.context(a, identity.slot)
        PocketGlasmioDialogs.sheet(a, s("浏览器与网页设置", "Browser and pages"), fitContent = true) { close ->
            val scope = rememberCoroutineScope()
            val presets = remember { BrowserHomePresets.BUILT_IN.toList() }
            var loaded by remember { mutableStateOf(false) }
            var spaceTitle by remember { mutableStateOf("") }
            var engineVersion by remember { mutableStateOf("") }
            var favorites by remember { mutableStateOf<List<BrowserHomePresets.CustomSite>>(emptyList()) }
            var home by remember { mutableStateOf(BrowserHomePresets.CHATGPT.url) }
            var restore by remember { mutableStateOf(true) }
            var autoHideTopBar by remember { mutableStateOf(true) }
            var manual by remember { mutableStateOf(false) }
            var saving by remember { mutableStateOf(false) }
            var error by remember { mutableStateOf("") }
            LaunchedEffect(identity) {
                val snap = withContext(Dispatchers.IO) {
                    BrowserSettingsSnapshot(
                        home = BrowserPreferences.home(profile),
                        restore = BrowserPreferences.restoreTabs(profile),
                        autoHideTopBar = BrowserPreferences.autoHideTopBar(a),
                        favorites = BrowserPreferences.customHomeSites(a).toList(),
                        spaceTitle = Profiles.display(a, identity.slot),
                        engineVersion = BrowserActivity.providerVersion(),
                    )
                }
                favorites = snap.favorites
                home = snap.home
                restore = snap.restore
                autoHideTopBar = snap.autoHideTopBar
                manual = presets.none { it.url == snap.home }
                spaceTitle = snap.spaceTitle
                engineVersion = snap.engineVersion
                loaded = true
            }
            val normalized = remember(home) { BrowserHomePresets.normalizeUrlOrEmpty(home) }
            val match = remember(normalized) { BrowserHomePresets.match(normalized) }
            fun choose(url: String) {
                if (saving) return
                home = url
                error = ""
            }
            SettingsSheetBody {
                PocketSheetGroupedList {
                    GlasmioListRow(
                        titleContent = { Text(spaceTitle.ifEmpty { s("加载中…", "Loading…") }, style = IosTypography.headline) },
                        subtitleContent = {
                            Text(engineVersion,
                                style = IosTypography.footnote.copy(fontFeatureSettings = "tnum"),
                                color = LocalGlassColors.current.secondaryContent)
                        },
                        leading = {
                            PocketThemeState.revision
                            WorkspaceVectorGlyph(EnvironmentPresentation.glyph(identity.slot),
                                androidx.compose.ui.graphics.Color(EnvironmentWorkspaceStyle.emblemColor(identity.slot)), Modifier.size(42.dp))
                        },
                        showDisclosure = false, showTopSeparator = false
                    )
                }
                PocketSheetGroupTitle(s("默认主页", "Homepage"))
                PocketSegmentedControl(
                    items = listOf(false to s("内置主页", "Presets"), true to s("自定义网址", "Custom URL")),
                    selected = manual, onSelected = {
                        if (loaded && !saving) {
                            manual = it
                            if (!it) choose((match ?: BrowserHomePresets.CHATGPT).url)
                        }
                    }, modifier = Modifier.fillMaxWidth()
                )
                if (!manual) {
                    Column {
                        PocketSheetGroupedList {
                            PocketMenuPickerRow(
                                title = s("主页预设", "Preset"),
                                icon = { SfIcon("safari", null, size = 22.dp, tint = LocalGlassColors.current.accent) },
                                selectedValue = match ?: BrowserHomePresets.CHATGPT,
                                values = presets,
                                valueText = { if (s.english && it == BrowserHomePresets.ANTIGRAVITY) "Antigravity" else it.label },
                                onValueSelected = { choose(it.url) },
                                isEnabled = loaded && !saving,
                                showTopSeparator = false,
                                menuWidth = 188.dp,
                            )
                        }
                        PocketGroupedFooter(home)
                    }
                } else {
                    PocketSheetGroupedList {
                        GlasmioTextField(
                            value = home, onValueChange = { choose(it.take(8192)) },
                            modifier = Modifier.fillMaxWidth().padding(12.dp).semantics {
                                contentDescription = s("默认首页网址", "Homepage URL")
                            }, enabled = loaded && !saving, placeholder = "https://example.com/",
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri)
                        )
                        if (normalized.isNotEmpty() && match == null && favorites.none { it.url == normalized }) {
                            GlasmioListRow(s("收藏为常用主页", "Save shortcut"), systemName = "plus",
                                subtitle = BrowserHomePresets.hostLabel(normalized), onClick = {
                                    saveShortcut(a, s, normalized) { favorites = BrowserPreferences.customHomeSites(a).toList() }
                                })
                        }
                    }
                    if (home.isBlank()) {
                        SettingsNotice(s("留空后将使用 ChatGPT 主页。", "Leave blank to use ChatGPT."))
                    }
                    if (favorites.isNotEmpty()) {
                        PocketSheetGroupTitle(s("常用主页", "Saved shortcuts"))
                        PocketSheetGroupedList {
                            favorites.forEachIndexed { index, site ->
                                val checked = normalized == site.url
                                GlasmioListRow(
                                    titleContent = { Text(site.name) },
                                    subtitleContent = { Text(BrowserHomePresets.hostLabel(site.url), style = IosTypography.footnote) },
                                    leading = {
                                        SfIcon(if (checked) "checkmark.circle.fill" else "circle", null,
                                            tint = if (checked) LocalGlassColors.current.accent else LocalGlassColors.current.tertiaryContent)
                                    },
                                    modifier = Modifier.semantics { selected = checked },
                                    onClick = { choose(site.url) }, showDisclosure = false, showTopSeparator = index > 0,
                                    trailing = {
                                        GlasmioButton(onClick = {
                                            PocketGlasmioDialogs.alert(
                                                a, s("移除常用主页？", "Remove shortcut?"), site.name, s("移除", "Remove"), true
                                            ) {
                                                val sites = BrowserHomePresets.removeCustomSite(BrowserPreferences.customHomeSites(a), site.url)
                                                BrowserPreferences.saveCustomHomeSites(a, sites)
                                                favorites = sites.toList()
                                            }
                                        }, destructive = true, size = GlasmioButtonSize.Small) {
                                            SfIcon("trash", s("移除", "Remove"), size = 16.dp)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
                PocketSheetGroupTitle(s("浏览与启动", "Browsing and startup"))
                PocketSheetGroupedList {
                    SettingsToggle(
                        s("下滑网页自动收起顶栏", "Auto-hide top bar on scroll"),
                        autoHideTopBar,
                        s("向下滚动时自动隐藏顶部栏，视野更开阔", "Hide the top bar while scrolling down for more reading space"),
                        first = true,
                    ) { if (loaded && !saving) autoHideTopBar = it }
                    SettingsToggle(s("恢复上次标签页", "Restore tabs"), restore,
                        s("仅应用于此环境", "Only for this space")) { if (loaded && !saving) restore = it }
                }
                SettingsNotice(error, true)
                SettingsPrimary(if (saving) s("正在保存…", "Saving…") else s("保存", "Save"), loaded && !saving) {
                    if (saving || a.isFinishing || a.isDestroyed) return@SettingsPrimary
                    val address = try {
                        BrowserPreferences.normalizeHome(home)
                    } catch (e: IllegalArgumentException) {
                        error = s(e.message.orEmpty(), "Enter a valid public HTTP or HTTPS address.")
                        return@SettingsPrimary
                    }
                    val tabs = restore
                    val autoHide = autoHideTopBar
                    saving = true
                    scope.launch {
                        val ok = try {
                            withContext(Dispatchers.IO) {
                                ProfileCatalog.get(a).withIdentity(identity) {
                                    val savedHome = BrowserPreferences.saveHome(profile, address)
                                    val savedTabs = BrowserPreferences.saveRestoreTabs(profile, tabs)
                                    BrowserPreferences.saveAutoHideTopBar(a, autoHide)
                                    savedHome && savedTabs
                                }
                            }
                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                            throw cancelled
                        } catch (_: Exception) { false }
                        saving = false
                        if (ok) {
                            if (a is BrowserActivity) {
                                if (!tabs) a.library?.clearSavedTabs()
                                a.applyBrowserSettings(address, tabs, autoHide)
                            }
                            close()
                            refresh?.run()
                        } else {
                            error = s("环境已变化或偏好无法保存，请重新打开浏览器设置。", "The space changed or could not be saved. Reopen browser settings.")
                        }
                    }
                }
            }
        }
    }

    private fun saveShortcut(a: Activity, s: WorkspaceStrings, url: String, onSaved: () -> Unit) {
        PocketGlasmioDialogs.sheet(a, s("收藏为常用主页", "Save shortcut")) { close ->
            var name by remember { mutableStateOf(BrowserHomePresets.sanitizeCustomName("", url)) }
            var error by remember { mutableStateOf("") }
            SettingsSheetBody {
                PocketSheetGroupTitle(BrowserHomePresets.hostLabel(url))
                PocketSheetGroupedList {
                    GlasmioTextField(
                        value = name, onValueChange = { name = it.take(BrowserHomePresets.MAX_CUSTOM_NAME_LEN) },
                        placeholder = s("快捷名称", "Name"), modifier = Modifier.fillMaxWidth().padding(12.dp)
                    )
                }
                SettingsNotice(s("所有环境的主页选择器和地址栏都能使用该快捷入口。",
                    "This shortcut will be available in the homepage picker and address bar in every space."))
                SettingsNotice(error, true)
                SettingsPrimary(s("保存收藏", "Save shortcut")) {
                    try {
                        val sites = BrowserHomePresets.upsertCustomSite(BrowserPreferences.customHomeSites(a), name, url)
                        BrowserPreferences.saveCustomHomeSites(a, sites)
                        close()
                        onSaved()
                    } catch (e: IllegalArgumentException) {
                        error = s(e.message.orEmpty(), "Check the address and the number of saved shortcuts.")
                    }
                }
            }
        }
    }
}
