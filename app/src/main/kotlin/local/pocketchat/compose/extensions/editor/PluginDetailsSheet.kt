package local.pocketchat

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.*

internal fun ExtensionsController.showPluginDetails(manifest: PluginManifest, installed: PluginStore.InstalledPlugin?) {
    val s = host.settingsStrings()
    PocketGlasmioDialogs.sheet(host, installed?.displayTitle(s.english) ?: manifest.displayName(s.english), bottomFade = false) { close ->
        val colors = LocalGlassColors.current
        val dark = colors.isDark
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
        val currentInstalled = remember(revision) { manager.findInstalled(manifest.id) ?: installed }
        val isInstalling = installingId == manifest.id
        val rawAccent = parseAccentColor(currentInstalled?.effectiveAccentHex() ?: manifest.accentHex, colors.accent)
        val accentInk = accentInkForSurface(rawAccent, dark)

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
                    PocketSheetCard(Modifier.fillMaxWidth()) {
                        Row(
                            Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                Modifier
                                    .size(50.dp)
                                    .clip(BENTO_EMBLEM_SHAPE)
                                    .background(rawAccent.copy(alpha = if (dark) 0.24f else 0.12f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                SfIcon(currentInstalled?.effectiveIconSymbol() ?: manifest.iconSymbol, null, size = 23.dp, tint = accentInk)
                            }
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(
                                    currentInstalled?.displayTitle(s.english) ?: manifest.displayName(s.english),
                                    style = IosTypography.headline,
                                    color = colors.content,
                                )
                                val sizeBytes = currentInstalled?.record?.sizeBytes ?: manifest.sizeBytes
                                Text(
                                    "v${manifest.version} · ${PluginManifest.formatBytes(sizeBytes)} · ${widgetSizeLabel(currentInstalled?.effectiveWidgetSize() ?: manifest.defaultWidgetSize, s)}",
                                    style = PocketType.rowSubtitle,
                                    color = colors.secondaryContent,
                                )
                            }
                        }
                    }

                    if (manifest.displayDescription(s.english).isNotBlank()) {
                        PocketSheetCard(Modifier.fillMaxWidth()) {
                            Text(
                                manifest.displayDescription(s.english),
                                Modifier.padding(14.dp),
                                style = PocketType.rowTitle.copy(fontSize = 14.5.sp, fontWeight = FontWeight.Normal),
                                color = colors.content,
                            )
                        }
                    }

                    if (manifest.supportedSites.isNotEmpty()) {
                        PocketSheetGroupTitle(s("核心特性与支持范围", "Highlights & Capabilities"))
                        PocketSheetCard(Modifier.fillMaxWidth()) {
                            Text(
                                manifest.supportedSites.joinToString(" · "),
                                Modifier.padding(14.dp),
                                style = PocketType.rowSubtitle.copy(fontSize = 13.5.sp, lineHeight = 20.sp),
                                color = colors.content,
                            )
                        }
                    }

                    PocketSheetGroupTitle(s("模块校验与管理", "Integrity & Management"))
                    PocketSheetGroupedList {
                        GlasmioListRow(
                            s("作者与协议", "Author & License"),
                            detail = "${manifest.author} · ${manifest.license}",
                            showTopSeparator = false,
                            showDisclosure = false,
                        )
                        val sha = (currentInstalled?.record?.sha256?.ifBlank { manifest.sha256 } ?: manifest.sha256)
                        if (sha.isNotBlank()) {
                            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text("SHA-256", style = PocketType.sectionTitle, color = colors.secondaryContent)
                                Text(
                                    sha,
                                    style = IosTypography.caption1.copy(fontFamily = FontFamily.Monospace),
                                    color = colors.content,
                                )
                            }
                        }
                        if (currentInstalled != null) {
                            GlasmioListRow(
                                s("自定义尺寸、配色与图标", "Customize Size, Color & Icon"),
                                systemName = "paintpalette",
                                onClick = {
                                    close()
                                    showWidgetCustomizeSheet(currentInstalled)
                                },
                            )
                            GlasmioListRow(
                                s("从工作台移除", "Remove from Workspace"),
                                systemName = "trash",
                                titleColor = GlasmioTheme.colors.destructive,
                                showDisclosure = false,
                                onClick = {
                                    close()
                                    confirmUninstall(currentInstalled, s)
                                },
                            )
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
                        bottom = sheetPadding.calculateBottomPadding() + 14.dp,
                    ),
            ) {
                if (currentInstalled != null) {
                    NetworkSubmit(s("打开模块", "Open Module")) {
                        close()
                        launchPlugin(currentInstalled)
                    }
                } else {
                    NetworkSubmit(
                        if (isInstalling) s("正在校验并添加…", "Verifying & Adding…") else s("添加到工作台", "Add to Workspace"),
                        busy = isInstalling,
                    ) {
                        installCatalogEntry(manifest, s)
                    }
                }
            }
        }
    }
}
