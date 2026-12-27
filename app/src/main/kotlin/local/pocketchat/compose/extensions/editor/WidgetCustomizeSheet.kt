package local.pocketchat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.*

internal fun ExtensionsController.showWidgetCustomizeSheet(plugin: PluginStore.InstalledPlugin) {
    val s = host.settingsStrings()
    val m = plugin.manifest
    val isDivider = m.kind == PluginManifest.KIND_WIDGET_DIVIDER
    PocketGlasmioDialogs.sheet(host, s("自定义模块外观", "Customize Module"), bottomFade = false) { close ->
        val colors = LocalGlassColors.current
        val dark = colors.isDark
        val haptics = LocalHapticFeedback.current
        val sheetCanvas = pluginSheetCanvas()
        val sheetPadding = LocalGlasmioSheetContentPadding.current
        val scroll = rememberScrollState()
        val canScrollDown by remember(scroll) { derivedStateOf { scroll.canScrollForward } }
        val reportBlur = LocalSheetScrollProgress.current
        LaunchedEffect(scroll, reportBlur) {
            snapshotFlow { (scroll.value / 24f).coerceIn(0f, 1f) }.collect {
                reportBlur?.invoke(it)
            }
        }
        val footerFade = remember(sheetCanvas) {
            Brush.verticalGradient(listOf(Color.Transparent, sheetCanvas))
        }
        val imeOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0

        val titleState = remember { TextFieldState(plugin.record.customTitle) }
        var selectedSize by remember { mutableStateOf(plugin.effectiveWidgetSize()) }
        var selectedAccent by remember { mutableStateOf(plugin.effectiveAccentHex()) }
        var selectedIcon by remember { mutableStateOf(plugin.effectiveIconSymbol()) }

        val previewColor = parseAccentColor(selectedAccent, colors.accent)
        val previewInk = accentInkForSurface(previewColor, dark)
        val previewTitle = titleState.text.toString().trim().ifBlank { m.displayName(s.english) }

        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(scroll)
                        .padding(
                            start = 16.dp,
                            end = 16.dp,
                            top = sheetPadding.calculateTopPadding() + 8.dp,
                            bottom = 36.dp,
                        ),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // Live Preview Banner
                    PocketSheetCard(Modifier.fillMaxWidth()) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .background(
                                    Brush.linearGradient(
                                        listOf(
                                            previewColor.copy(alpha = if (dark) 0.18f else 0.08f),
                                            Color.Transparent,
                                        )
                                    )
                                )
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                Modifier
                                    .size(44.dp)
                                    .clip(BENTO_EMBLEM_SHAPE)
                                    .background(previewColor.copy(alpha = if (dark) 0.24f else 0.13f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                SfIcon(selectedIcon, null, size = 21.dp, tint = previewInk)
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    previewTitle,
                                    style = IosTypography.headline,
                                    color = colors.content,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    s("实时预览 · ${widgetSizeLabel(selectedSize, s)} 尺寸", "Live preview · ${widgetSizeLabel(selectedSize, s)}"),
                                    style = PocketType.rowSubtitle,
                                    color = colors.secondaryContent,
                                )
                            }
                            SemanticStatusPill(widgetSizeLabel(selectedSize, s), StatusTone.NEUTRAL)
                        }
                    }

                    // Custom Title
                    PocketSheetCard(Modifier.fillMaxWidth()) {
                        Box(Modifier.fillMaxWidth().padding(14.dp)) {
                            PluginInputWell(
                                label = s("自定义标题", "Custom Title"),
                                state = titleState,
                                placeholder = m.displayName(s.english),
                                singleLine = true,
                            )
                        }
                    }

                    // Size selector
                    if (!isDivider) {
                        PocketSheetGroupTitle(s("桌面卡片尺寸", "Widget Size"))
                        PocketSheetCard(Modifier.fillMaxWidth()) {
                            Box(Modifier.fillMaxWidth().padding(12.dp)) {
                                WidgetSizePicker(s, selectedSize) { selectedSize = it }
                            }
                        }
                    }

                    // 7-color palette + 16-icon grid
                    PocketSheetGroupTitle(s("主题配色与图标", "Accent Color & Icon"))
                    PocketSheetCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            WidgetColorPaletteRow(selectedAccent) { selectedAccent = it }
                            WidgetIconGrid(selectedIcon, selectedAccent) { selectedIcon = it }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PluginTonalActionPill(s("恢复默认外观", "Reset Defaults"), "arrow.counterclockwise") {
                            titleState.setTextAndPlaceCursorAtEnd("")
                            selectedSize = m.defaultWidgetSize
                            selectedAccent = m.accentHex
                            selectedIcon = m.iconSymbol
                        }
                    }
                }
                if (canScrollDown) {
                    Box(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(24.dp)
                            .background(footerFade),
                    )
                }
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .background(sheetCanvas)
                    .padding(
                        start = 16.dp,
                        end = 16.dp,
                        top = 10.dp,
                        bottom = if (imeOpen) 10.dp else sheetPadding.calculateBottomPadding() + 14.dp,
                    ),
            ) {
                NetworkSubmit(s("保存外观", "Save Appearance")) {
                    haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                    manager.updateAppearance(
                        m.id,
                        titleState.text.toString(),
                        if (isDivider) PluginManifest.SIZE_DIVIDER else selectedSize,
                        selectedAccent,
                        selectedIcon,
                    ) {
                        close()
                        revision++
                    }
                }
            }
        }
    }
}
