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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.scaffold.GlasmioProgressIndicator
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.*

@Composable
internal fun ExtensionsController.MarketplacePluginCard(
    s: WorkspaceStrings,
    entry: ManifestUi,
    installed: Boolean,
    installing: Boolean,
    onCardClick: () -> Unit,
    onInstall: () -> Unit,
    onOpen: () -> Unit,
) {
    val colors = LocalGlassColors.current
    val dark = colors.isDark
    val warm = AppAppearance.warm()
    val baseAccent = parseAccentColor(entry.accentHex, colors.accent)
    val accentInk = accentInkForSurface(baseAccent, dark)
    val (primaryBg, primaryInk) = pocketPrimaryCtaColors()
    val installedBg = when {
        dark -> Color(0xFF28282E)
        warm -> Color(0xFFEFE8DC)
        else -> Color(0xFFECECF2)
    }
    val catLabel = if (entry.category == PluginManifest.CAT_DOWNLOAD) s("下载插件", "Downloader") else s("效率小组件", "Widget")

    Column(
        Modifier
            .fillMaxWidth()
            .clip(PocketCardShape)
            .background(colors.elevatedBackground)
            .pocketReduceBorder(PocketCardShape)
            .clickable(onClick = onCardClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier
                    .size(44.dp)
                    .clip(BENTO_EMBLEM_SHAPE)
                    .background(baseAccent.copy(alpha = if (dark) 0.24f else 0.12f)),
                contentAlignment = Alignment.Center,
            ) {
                SfIcon(entry.iconSymbol, null, size = 21.dp, tint = accentInk)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        entry.displayName(s.english),
                        style = PocketType.rowTitle.copy(fontSize = 15.5.sp),
                        color = colors.content,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    val badgeBg = accentFillForTintedPill(baseAccent, dark, warm)
                    val badgeInk = accentInkForTintedPill(baseAccent, dark)
                    Text(
                        widgetSizeLabel(entry.defaultWidgetSize, s),
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = badgeInk,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(badgeBg)
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                        maxLines = 1,
                    )
                }
                Text(
                    "$catLabel · ${PluginManifest.formatBytes(entry.sizeBytes)} · SHA-256",
                    style = PocketType.rowSubtitle,
                    color = colors.secondaryContent,
                    maxLines = 1,
                )
            }
            when {
                installing -> {
                    Row(
                        Modifier
                            .height(34.dp)
                            .clip(CircleShape)
                            .background(installedBg)
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        GlasmioProgressIndicator(modifier = Modifier.size(14.dp))
                        Text(s("校验中", "Adding"), fontSize = 12.5.sp, fontWeight = FontWeight.Medium, color = colors.secondaryContent)
                    }
                }
                installed -> {
                    Row(
                        Modifier
                            .height(34.dp)
                            .clip(CircleShape)
                            .background(installedBg)
                            .clickable(role = Role.Button, onClick = onOpen)
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        SfIcon("checkmark", null, size = 12.dp, tint = colors.accent)
                        Text(
                            s("已添加", "Added"),
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.content,
                            maxLines = 1,
                        )
                    }
                }
                else -> {
                    Box(
                        Modifier
                            .height(34.dp)
                            .clip(CircleShape)
                            .background(primaryBg)
                            .clickable(role = Role.Button, onClick = onInstall)
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            s("添加", "Add"),
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = primaryInk,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        Text(
            entry.displayDescription(s.english),
            style = PocketType.rowSubtitle.copy(fontSize = 13.sp, lineHeight = 18.5.sp),
            color = colors.secondaryContent,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )

        if (entry.supportedSites.isNotEmpty()) {
            Text(
                entry.supportedSites.joinToString(" · "),
                style = IosTypography.caption1.copy(fontSize = 11.5.sp),
                color = colors.tertiaryContent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
