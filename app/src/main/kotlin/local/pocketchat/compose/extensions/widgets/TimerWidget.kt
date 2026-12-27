package local.pocketchat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.*
import java.util.Locale

@Composable
internal fun ExtensionsController.TimerWidgetBody(
    s: WorkspaceStrings,
    plugin: PluginCardUi,
    size: String,
    baseAccent: Color,
    accentInk: Color,
    editMode: Boolean,
    coordsHolder: WidgetAnchor,
    onOpenMenu: (Rect?) -> Unit,
) {
    val colors = LocalGlassColors.current
    val dark = colors.isDark
    val haptics = LocalHapticFeedback.current
    val id = plugin.manifest.id
    val savedMin = plugin.minutes
    val chosenMin = timerMinutes[id] ?: savedMin
    val remaining = timerSeconds[id] ?: (chosenMin * 60)
    val running = timerRunning[id] == true
    val title = plugin.displayTitle(s.english)

    val formatted = String.format(Locale.ROOT, "%02d:%02d", remaining / 60, remaining % 60)

    fun toggleRun() {
        if (editMode) return
        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        if (remaining <= 0) timerSeconds[id] = chosenMin * 60
        if (!running) deadlines[id] = android.os.SystemClock.elapsedRealtime() + (timerSeconds[id] ?: remaining) * 1000L
        timerRunning[id] = !running
    }

    fun resetTimer(minutes: Int = chosenMin) {
        if (editMode) return
        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        timerRunning[id] = false
        timerMinutes[id] = minutes
        timerSeconds[id] = minutes * 60
        if (minutes != savedMin) {
            saveTimer(id, minutes)
        }
    }

    val warm = AppAppearance.warm()
    val pillBg = accentFillForTintedPill(baseAccent, dark, warm)
    val pillInk = accentInkForTintedPill(baseAccent, dark)

    when (size) {
        PluginManifest.SIZE_1X1 -> {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
                WidgetTopBar(plugin, title, null, baseAccent, accentInk, true, editMode, coordsHolder, onOpenMenu)
                Text(
                    formatted,
                    fontSize = if (editMode) 24.sp else 28.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (running) accentInk else colors.content,
                    style = IosTypography.title2.copy(
                        fontFamily = FontFamily.Monospace,
                        fontFeatureSettings = "tnum",
                    ),
                    maxLines = 1,
                )
                if (!editMode) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            Modifier
                                .weight(1f)
                                .height(32.dp)
                                .clip(CircleShape)
                                .background(if (running) baseAccent else pillBg)
                                .clickable(role = Role.Button) { toggleRun() },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                        ) {
                            SfIcon(
                                if (running) "pause.fill" else "play.fill",
                                null,
                                size = 11.dp,
                                tint = if (running) Color.White else pillInk,
                            )
                            Text(
                                if (running) s("暂停", "Pause") else s("开始", "Start"),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (running) Color.White else pillInk,
                                maxLines = 1,
                            )
                        }
                        Box(
                            Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(pocketInputWellFill(colors))
                                .clickable(role = Role.Button) { resetTimer() }
                                .semantics { contentDescription = s("重置计时", "Reset timer") },
                            contentAlignment = Alignment.Center,
                        ) {
                            SfIcon("arrow.counterclockwise", null, size = 12.5.dp, tint = colors.secondaryContent)
                        }
                    }
                }
            }
        }
        PluginManifest.SIZE_2X1 -> {
            Row(
                Modifier.fillMaxWidth().padding(end = if (editMode) 28.dp else 0.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(
                        Modifier
                            .size(42.dp)
                            .clip(BENTO_EMBLEM_SHAPE)
                            .background(baseAccent.copy(alpha = if (dark) 0.24f else 0.13f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        SfIcon(plugin.effectiveIconSymbol(), null, size = 20.dp, tint = accentInk)
                    }
                    Column {
                        Text(
                            formatted,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (running) accentInk else colors.content,
                            style = IosTypography.title2.copy(
                                fontFamily = FontFamily.Monospace,
                                fontFeatureSettings = "tnum",
                            ),
                        )
                        Text(
                            title + if (running) s(" · 专注中", " · Focusing") else "",
                            style = PocketType.rowSubtitle,
                            color = colors.secondaryContent,
                            maxLines = 1,
                        )
                    }
                }
                if (!editMode) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(pocketInputWellFill(colors))
                                .clickable(role = Role.Button) { resetTimer() },
                            contentAlignment = Alignment.Center,
                        ) {
                            SfIcon("arrow.counterclockwise", null, size = 14.dp, tint = colors.secondaryContent)
                        }
                        Row(
                            Modifier
                                .height(34.dp)
                                .clip(CircleShape)
                                .background(if (running) baseAccent else pillBg)
                                .clickable(role = Role.Button) { toggleRun() }
                                .padding(horizontal = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            SfIcon(if (running) "pause.fill" else "play.fill", null, size = 12.dp, tint = if (running) Color.White else pillInk)
                            Text(
                                if (running) s("暂停", "Pause") else s("开始", "Start"),
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (running) Color.White else pillInk,
                            )
                        }
                    }
                }
            }
        }
        else -> {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                WidgetTopBar(
                    plugin = plugin,
                    title = title,
                    subtitle = if (running) s("专注倒计时运行中", "Focus timer running") else s("选择时长即可开始专注", "Pick duration & focus"),
                    baseAccent = baseAccent,
                    accentInk = accentInk,
                    compact = false,
                    editMode = editMode,
                    coordsHolder = coordsHolder,
                    onOpenMenu = onOpenMenu,
                )
                Text(
                    formatted,
                    fontSize = 40.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (running) accentInk else colors.content,
                    style = IosTypography.largeTitle.copy(
                        fontFamily = FontFamily.Monospace,
                        fontFeatureSettings = "tnum",
                    ),
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(5, 15, 25, 45).forEach { m ->
                        val picked = chosenMin == m
                        Box(
                            Modifier
                                .weight(1f)
                                .height(30.dp)
                                .clip(CircleShape)
                                .background(if (picked) pillBg else pocketInputWellFill(colors))
                                .clickable(enabled = !editMode, role = Role.RadioButton) { resetTimer(m) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "${m}m",
                                fontSize = 12.sp,
                                fontWeight = if (picked) FontWeight.Bold else FontWeight.Medium,
                                color = if (picked) pillInk else colors.secondaryContent,
                            )
                        }
                    }
                }
                if (!editMode) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            Modifier
                                .weight(1f)
                                .height(36.dp)
                                .clip(CircleShape)
                                .background(if (running) baseAccent else pillBg)
                                .clickable(role = Role.Button) { toggleRun() },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                        ) {
                            SfIcon(if (running) "pause.fill" else "play.fill", null, size = 12.dp, tint = if (running) Color.White else pillInk)
                            Text(
                                if (running) s("暂停专注", "Pause") else s("开始专注", "Start Focus"),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (running) Color.White else pillInk,
                            )
                        }
                        PluginTonalActionPill(s("重置", "Reset"), "arrow.counterclockwise") { resetTimer() }
                    }
                }
            }
        }
    }
}
