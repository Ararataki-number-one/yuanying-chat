package local.pocketchat

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.glass.GlassEmphasis
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.*
import java.util.function.BiPredicate
import java.util.function.Consumer
import org.json.JSONObject

/** Keep cancellation available while the worker checks the download library. */
internal class HomeMaintenanceAlert(
    private val owner: android.app.Activity, private val name: String, private val deleting: Boolean
) {
    class Confirm { var enabled by mutableStateOf(true) }
    val confirm = Confirm()
    private var close: Runnable? = null
    fun isShowing() = close != null
    fun dismiss() { close?.run() }

    fun show(check: Runnable) {
        close = PocketGlasmioDialogs.present(owner, Runnable { close = null }) { visible, dismiss ->
            val s = workspaceStrings()
            val title = if (deleting) s("删除 $name？", "Delete $name?") else s("重置 $name 的登录？", "Reset sign-in for $name?")
            val message = if (deleting) s(
                "此环境将关闭，登录、草稿、聊天缓存和网络配置会永久删除。正在进行的回复和文件操作会中断。其他环境、订阅、固定出口和已保存的下载文件不受影响。",
                "This closes the space, interrupts replies and file operations, and permanently removes its logins, drafts, chat cache and network settings. Other spaces, subscriptions, saved exits and downloaded files are kept."
            ) else s(
                "此环境将关闭，登录、Cookie、网页存储、本地草稿和聊天缓存会清除。正在进行的回复、上传和下载会中断。名称、模板、网络、偏好和已保存的文件会保留。之后需重新登录。",
                "This closes the space, interrupts replies and transfers, and clears logins, cookies, site storage, drafts and chat cache. Its name, template, network, preferences and saved files are kept. You’ll need to sign in again."
            )
            val action = if (!confirm.enabled) s("正在检查…", "Checking…")
                else if (deleting) s("删除环境", "Delete space") else s("重置登录数据", "Reset sign-in")
            GlasmioAlertDialog(
                visible = visible, title = title, message = message, onDismissRequest = dismiss,
                buttons = listOf(
                    GlasmioAlertButtonSpec(s("取消", "Cancel"), dismiss, GlasmioAlertButtonRole.Cancel),
                    GlasmioAlertButtonSpec(action, {
                        if (confirm.enabled && isShowing()) check.run()
                    }, GlasmioAlertButtonRole.Destructive, enabled = confirm.enabled)
                )
            )
        }
    }
}

internal object HomeManagementSheets {
    @JvmStatic fun menu(
        a: WindowHomeActivity, row: JSONObject, shown: EnvironmentSpec.Identity, reset: Runnable, delete: Runnable
    ) {
        val slot = shown.slot
        val catalog = ProfileCatalog.get(a)
        val favorite = row.optBoolean("favorite")
        val primary = slot == AppSettings.defaultSlot(a)
        val name = row.optString("name")
        val home = BrowserHomePresets.label(BrowserPreferences.home(Profiles.context(a, slot)), a.cachedCustomHomes)
        PocketGlasmioDialogs.sheet(a, name, fitContent = true) { close ->
            val s = workspaceStrings()
            val colors = LocalGlassColors.current
            val haptics = LocalHapticFeedback.current
            var moreExpanded by remember { mutableStateOf(false) }
            fun perform(action: () -> Unit) {
                close()
                if (EnvironmentWorkspacePolicy.sameIdentity(row, catalog.item(slot))) action()
                else a.showProblem(s("环境已变化，请刷新后重新选择", "Space changed. Refresh and select it again."))
            }
            @Composable
            fun rowItem(
                label: String,
                symbol: String? = null,
                detail: String? = null,
                subtitle: String? = null,
                destructive: Boolean = false,
                first: Boolean = false,
                trailing: (@Composable () -> Unit)? = null,
                onClick: () -> Unit,
            ) {
                GlasmioListRow(
                    titleContent = {
                        Text(
                            label,
                            style = PocketType.rowTitle,
                            color = if (destructive) colors.destructive else colors.content,
                        )
                    },
                    subtitleContent = subtitle?.let { sub ->
                        { Text(sub, style = PocketType.rowSubtitle, color = colors.secondaryContent) }
                    },
                    leading = symbol?.let { sym ->
                        { SfIcon(sym, null, size = 21.dp, tint = if (destructive) colors.destructive else colors.accent) }
                    },
                    trailing = trailing ?: detail?.let { det ->
                        { Text(det, style = PocketType.rowSubtitle, color = colors.secondaryContent) }
                    },
                    showTopSeparator = !first,
                    showDisclosure = trailing == null && !destructive,
                    onClick = onClick,
                )
            }
            GlasmioSheetScrollColumn(spacing = 10.dp, extraBottom = 44.dp) {
                val meta = listOfNotNull(
                    s("环境 ${slot + 1}", "Space ${slot + 1}"), row.optString("group").ifBlank { null },
                    if (primary) s("默认启动", "Default") else null
                ).joinToString(" · ")
                Column(Modifier.fillMaxWidth()) {
                    PocketSheetGroupTitle(meta)
                    PocketSheetGroupedList {
                        rowItem(s("网络配置", "Network"), symbol = "network", first = true) {
                            perform { a.openExpected(row, "network", false) }
                        }
                        rowItem(s("密码本与 2FA", "Passwords and 2FA"), symbol = "lock.shield") {
                            perform { EnvironmentVaultUi.showForEnvironment(a, slot) }
                        }
                        rowItem(s("编辑环境", "Edit space"), symbol = "slider.horizontal.3") {
                            perform { a.openExpected(row, "edit", false) }
                        }
                        rowItem(
                            if (favorite) s("取消收藏", "Unfavorite") else s("收藏环境", "Favorite"),
                            symbol = if (favorite) "star.fill" else "star",
                        ) {
                            perform { a.saveMenuChoice(catalog, shown) { catalog.favorite(slot, !favorite) } }
                        }
                        rowItem(s("环境概览", "Space overview"), symbol = "info.circle") {
                            perform { a.openExpected(row, "overview", true) }
                        }
                    }
                }
                Column(Modifier.fillMaxWidth().animateContentSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    PocketSheetGroupedList {
                        rowItem(
                            s("更多管理与维护", "More management & maintenance"),
                            symbol = "ellipsis.circle",
                            subtitle = if (moreExpanded) null else s("默认主页、分组备注、迁移与重置", "Home page, notes, export & reset"),
                            first = true,
                            trailing = {
                                SfIcon(
                                    if (moreExpanded) "chevron.up" else "chevron.down",
                                    null,
                                    size = 14.dp,
                                    tint = colors.tertiaryContent,
                                )
                            },
                        ) {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            moreExpanded = !moreExpanded
                        }
                    }
                    if (moreExpanded) {
                        Column(Modifier.fillMaxWidth()) {
                            PocketSheetGroupTitle(s("配置与迁移", "Config and transfer"))
                            PocketSheetGroupedList {
                                rowItem(s("默认主页", "Home page"), symbol = "safari", detail = home, first = true) {
                                    perform { BrowserSettingsUi.showForEnvironment(a, shown, a::refresh) }
                                }
                                rowItem(s("分组与备注", "Group and notes"), symbol = "text.pad.header") {
                                    perform { a.metadata(row) }
                                }
                                if (!primary) {
                                    rowItem(s("设为默认启动环境", "Set as default space"), symbol = "checkmark.circle") {
                                        perform { a.saveMenuChoice(catalog, shown) { AppSettings.defaultSlot(a, slot) } }
                                    }
                                }
                                rowItem(s("打包迁移", "Export space"), symbol = "arrow.up.document", detail = ".pcenv") {
                                    perform { a.workbench.exportBundle(row) }
                                }
                                rowItem(s("复制环境配置", "Copy space settings"), symbol = "square.stack.3d.up") {
                                    perform { a.copyEnvironment(row) }
                                }
                                rowItem(s("固定到手机桌面", "Add to Home Screen"), symbol = "plus") {
                                    perform {
                                        val ok = EnvironmentShortcutHelper.pinEnvironmentShortcut(a, slot)
                                        a.showNotice(if (ok) s("已请求添加「$name」快捷方式", "Requested a shortcut for $name")
                                            else s("当前桌面不支持固定快捷方式", "Your launcher does not support pinned shortcuts."), !ok)
                                    }
                                }
                            }
                        }
                        Column(Modifier.fillMaxWidth()) {
                            PocketSheetGroupTitle(s("维护", "Maintenance"))
                            PocketSheetGroupedList {
                                rowItem(s("重置登录数据", "Reset sign-in"), destructive = true, first = true) {
                                    perform(reset::run)
                                }
                                rowItem(s("删除环境", "Delete space"), destructive = true) {
                                    perform(delete::run)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @JvmStatic fun confirmExit(a: WindowHomeActivity, dismissed: Runnable, discard: Runnable) {
        PocketGlasmioDialogs.present(a, dismissed) { visible, close ->
            val s = workspaceStrings()
            GlasmioAlertDialog(
                visible = visible, onDismissRequest = close, title = s("放弃创建环境？", "Discard new space?"),
                message = s("本次填写的环境信息、网络来源与指纹设置不会保存。", "Your space details, network sources and fingerprint settings will be lost."),
                buttons = listOf(
                    GlasmioAlertButtonSpec(s("继续填写", "Keep editing"), close, GlasmioAlertButtonRole.Cancel),
                    GlasmioAlertButtonSpec(s("放弃创建", "Discard"), { close(); discard.run() }, GlasmioAlertButtonRole.Destructive)
                )
            )
        }
    }

    private fun String.limited(length: Int) = take(length).dropLastWhile(Char::isHighSurrogate)

    @Composable
    private fun Input(label: String, value: String, limit: Int, hint: String, update: (String) -> Unit) {
        PocketSheetGroupedList {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(label, style = IosTypography.headline)
                GlasmioTextField(value, { update(it.limited(limit)) }, placeholder = hint,
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = label })
            }
        }
    }

    @Composable
    private fun Save(text: String, enabled: Boolean = true, action: () -> Unit) {
        GlasmioButton(onClick = action, enabled = enabled, modifier = Modifier.fillMaxWidth(),
            size = GlasmioButtonSize.Large, emphasis = GlassEmphasis.Prominent) { Text(text) }
    }

    @JvmStatic fun batch(
        a: WindowHomeActivity, initial: String, groups: List<String>, count: Int, hidden: Int, apply: Consumer<String>
    ) {
        val s = WorkspaceStrings(AppLanguage.english(a))
        PocketGlasmioDialogs.sheet(a, s("批量分组", "Group spaces")) { close ->
            var group by remember { mutableStateOf(initial) }
            GlasmioSheetScrollColumn(spacing = 12.dp) {
                Text(s("已选 $count 个环境", "$count selected") +
                    if (hidden > 0) s("（含筛选外 $hidden 个）", " · $hidden outside the filter") else "")
                Input(s("目标分组", "Group"), group, 12, s("最多 12 字，留空为未分组", "Up to 12 characters. Leave empty to ungroup.")) { group = it }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (group.isNotBlank()) GlasmioButton(onClick = { group = "" }) { Text(s("清空分组", "Ungroup")) }
                    groups.forEach { value -> GlasmioButton(onClick = { group = value }) { Text(value) } }
                }
                PocketGroupedFooter(s("备注和配置草稿保持不变。", "Notes and configuration drafts stay unchanged."))
                Save(s("保存分组", "Save group")) { close(); apply.accept(group) }
            }
        }
    }

    @JvmStatic fun copy(a: WindowHomeActivity, initial: String, apply: Consumer<String>) {
        val s = WorkspaceStrings(AppLanguage.english(a))
        val suffix = s(" 副本", " copy")
        PocketGlasmioDialogs.sheet(a, s("复制环境配置", "Copy space settings")) { close ->
            var name by remember { mutableStateOf(initial.limited(24 - suffix.length) + suffix) }
            GlasmioSheetScrollColumn(spacing = 12.dp) {
                Input(s("新环境名称", "New space name"), name, 24, s("请输入 1–24 字名称", "1–24 characters")) { name = it }
                PocketGroupedFooter(s(
                    "复制网络线路、DoH、拦截白名单、书签、主页、缩放与指纹策略。副本会生成独立保护种子，不含登录 Cookie、密码本与浏览历史。",
                    "Copies routes, DoH, allowlist, bookmarks, home page, zoom and fingerprint settings. The copy gets a new seed and excludes cookies, passwords and history."
                ))
                Save(s("创建副本", "Create copy"), name.isNotBlank()) { close(); apply.accept(name.trim()) }
            }
        }
    }

    @JvmStatic fun metadata(a: WindowHomeActivity, row: JSONObject, save: BiPredicate<String, String>) {
        PocketGlasmioDialogs.present(a, null) { visible, close ->
            val s = workspaceStrings()
            val colors = LocalGlassColors.current
            val groupStart = row.optString("group")
            val notesStart = row.optString("notes")
            var group by remember { mutableStateOf(groupStart) }
            val notes = remember { TextFieldState(notesStart) }
            var discard by remember { mutableStateOf(false) }
            var failed by remember { mutableStateOf(false) }
            fun cancel() {
                if (group == groupStart && notes.text.toString() == notesStart) close()
                else discard = true
            }
            val title = s("分组与备注", "Group and notes") + " · " + row.optString("name")
            var topBlur by remember { mutableFloatStateOf(0f) }
            PocketThemeState.revision
            val warm = AppAppearance.warm()
            val sheetBackground: (@Composable BoxScope.() -> Unit)? = if (warm) {
                val bg = colors.groupedBackground
                { Box(Modifier.matchParentSize().background(bg)) }
            } else null
            GlasmioBottomSheet(
                visible = visible, title = title, onDismissRequest = ::cancel,
                topBarBlurProgress = topBlur,
                contentBackground = sheetBackground,
                topBar = {
                    GlasmioSheetTopToolbar(title, actions = {
                        PocketSheetCloseButton(s("关闭", "Close"), ::cancel)
                    })
                },
            ) {
                val providers = buildList {
                    add(LocalSheetScrollProgress provides { topBlur = it })
                    if (warm) add(LocalGlassColors provides colors)
                }.toTypedArray()
                CompositionLocalProvider(*providers) {
                    Box(Modifier.fillMaxWidth().weight(1f).consumeWindowInsets(WindowInsets.ime),
                        contentAlignment = Alignment.TopCenter) {
                        GlasmioSheetScrollColumn(Modifier.widthIn(max = 680.dp), spacing = 12.dp) {
                        Input(s("分组", "Group"), group, 12, s("留空为未分组", "Leave blank to ungroup")) { group = it }
                        val label = s("备注", "Notes")
                        PocketSheetGroupedList {
                            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("$label · ${notes.text.length} / 120", style = IosTypography.headline)
                                BasicTextField(
                                    state = notes,
                                    inputTransformation = InputTransformation { if (length > 120) revertAllChanges() },
                                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = label },
                                    lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 3, maxHeightInLines = 6),
                                    textStyle = IosTypography.body.copy(color = colors.content), cursorBrush = SolidColor(colors.accent)
                                )
                            }
                        }
                        if (failed) Text(s("环境已变化或暂时无法保存，请重新选择。", "Space changed or could not be saved. Select it again."),
                            color = colors.destructive, style = IosTypography.footnote)
                        Save(s("保存", "Save")) {
                            failed = !save.test(group, notes.text.toString())
                            if (!failed) close()
                        }
                    }
                }
                }
            }
            GlasmioAlertDialog(
                visible = visible && discard, onDismissRequest = { discard = false },
                title = s("放弃修改？", "Discard changes?"),
                message = s("当前分组与备注尚未保存。", "Your group and notes have not been saved."),
                buttons = listOf(
                    GlasmioAlertButtonSpec(s("继续编辑", "Keep editing"), { discard = false }, GlasmioAlertButtonRole.Cancel),
                    GlasmioAlertButtonSpec(s("放弃修改", "Discard"), { discard = false; close() }, GlasmioAlertButtonRole.Destructive)
                )
            )
        }
    }
}
