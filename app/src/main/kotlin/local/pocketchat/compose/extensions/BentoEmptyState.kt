package local.pocketchat

import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.capsule.ContinuousRoundedRectangle
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.*

@Composable
internal fun ExtensionsController.BentoEmptyBlueprint(
    s: WorkspaceStrings,
    onBrowseMarket: () -> Unit,
    onCustomCreate: () -> Unit,
) {
    val colors = LocalGlassColors.current
    val dark = colors.isDark
    val warm = AppAppearance.warm()
    val dashColor = when {
        dark -> Color(0xFF4A4A54)
        warm -> Color(0xFFC5B49D)
        else -> Color(0xFFBCC3CE)
    }
    val slotFill = when {
        dark -> Color(0xFF222228).copy(alpha = 0.72f)
        warm -> Color(0xFFF6EFE2).copy(alpha = 0.85f)
        else -> Color(0xFFF5F7FB).copy(alpha = 0.90f)
    }
    val ghostInk = colors.tertiaryContent

    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 24.dp, bottom = 24.dp, start = 8.dp, end = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Bento Dashed Widget Blueprint Preview (1x1 + 1x1 over 2x1)
        Column(
            Modifier.widthIn(max = 276.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DashedBlueprintBox(
                    modifier = Modifier.weight(1f).height(94.dp),
                    fill = slotFill,
                    dashColor = dashColor,
                ) {
                    Column(
                        Modifier.fillMaxSize().padding(12.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        SfIcon("checklist", null, size = 18.dp, tint = colors.accent.copy(alpha = 0.78f))
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Box(Modifier.fillMaxWidth(0.75f).height(5.dp).clip(CircleShape).background(ghostInk.copy(alpha = 0.35f)))
                            Box(Modifier.fillMaxWidth(0.50f).height(5.dp).clip(CircleShape).background(ghostInk.copy(alpha = 0.22f)))
                        }
                    }
                }
                DashedBlueprintBox(
                    modifier = Modifier.weight(1f).height(94.dp),
                    fill = slotFill,
                    dashColor = dashColor,
                ) {
                    Column(
                        Modifier.fillMaxSize().padding(12.dp),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        SfIcon("timer", null, size = 18.dp, tint = Color(0xFF1E7A45).let { accentInkForSurface(it, dark) }.copy(alpha = 0.82f))
                        Text(
                            "25:00",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            color = ghostInk.copy(alpha = 0.65f),
                        )
                    }
                }
            }
            DashedBlueprintBox(
                modifier = Modifier.fillMaxWidth().height(72.dp).clickable(role = Role.Button, onClick = onBrowseMarket),
                fill = slotFill,
                dashColor = dashColor,
            ) {
                Row(
                    Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                ) {
                    Box(
                        Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(colors.accent.copy(alpha = if (dark) 0.26f else 0.14f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        SfIcon("plus", null, size = 15.dp, tint = colors.accent)
                    }
                    Text(
                        s("按需拼装下载插件与桌面小组件", "Assemble plugins & desktop widgets"),
                        style = PocketType.rowSubtitle.copy(fontWeight = FontWeight.Medium),
                        color = colors.secondaryContent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Spacer(Modifier.height(2.dp))
        Text(
            s("自由拼装你的个人工作台", "Craft Your Personal Workspace"),
            style = IosTypography.title3.copy(fontWeight = FontWeight.SemiBold),
            color = colors.content,
            textAlign = TextAlign.Center,
        )
        Text(
            s(
                "0 预装按需获取 · 支持 1×1 / 2×1 / 2×2 自由变形、\n自定义配色图标与实时交互小组件",
                "0 preinstalled · Morph freely across 1x1 / 2x1 / 2x2,\ncustomize colors & icons, and run live widgets.",
            ),
            style = PocketType.rowSubtitle.copy(fontSize = 13.5.sp, lineHeight = 19.sp),
            color = colors.secondaryContent,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 310.dp),
        )
        Spacer(Modifier.height(2.dp))
        Box(Modifier.widthIn(max = 264.dp).fillMaxWidth()) {
            NetworkSubmit(s("去组件市场添加", "Browse Marketplace"), action = onBrowseMarket)
        }
        val secBg = when {
            dark -> Color(0xFF28282E)
            warm -> Color(0xFFEFE8DC)
            else -> Color(0xFFECECF2)
        }
        Box(
            Modifier
                .widthIn(max = 264.dp)
                .fillMaxWidth()
                .height(44.dp)
                .clip(CircleShape)
                .background(secBg)
                .clickable(role = Role.Button, onClick = onCustomCreate),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                s("自定义新建模块", "Create Custom Module"),
                fontSize = 14.5.sp,
                fontWeight = FontWeight.Medium,
                color = colors.content,
                maxLines = 1,
            )
        }
    }
}

@Composable
internal fun ExtensionsController.DashedBlueprintBox(
    modifier: Modifier,
    fill: Color,
    dashColor: Color,
    content: @Composable BoxScope.() -> Unit,
) {
    val radius = 18.dp
    Box(modifier.clip(ContinuousRoundedRectangle(radius)).background(fill)) {
        Canvas(Modifier.matchParentSize()) {
            val strokePx = 1.25.dp.toPx()
            val inset = strokePx / 2f
            drawRoundRect(
                color = dashColor,
                topLeft = Offset(inset, inset),
                size = Size(size.width - strokePx, size.height - strokePx),
                cornerRadius = CornerRadius(radius.toPx(), radius.toPx()),
                style = Stroke(
                    width = strokePx,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f), 0f),
                ),
            )
        }
        content()
    }
}

@Composable
internal fun ExtensionsController.DashedAddModuleSlot(s: WorkspaceStrings, onClick: () -> Unit) {
    val colors = LocalGlassColors.current
    val dark = colors.isDark
    val warm = AppAppearance.warm()
    val dashColor = when {
        dark -> Color(0xFF45454F)
        warm -> Color(0xFFC5B49D)
        else -> Color(0xFFC2C8D2)
    }
    val fill = when {
        dark -> Color(0xFF1F1F24).copy(alpha = 0.65f)
        warm -> Color(0xFFF6EFE2).copy(alpha = 0.72f)
        else -> Color(0xFFF6F7FA).copy(alpha = 0.85f)
    }
    DashedBlueprintBox(
        modifier = Modifier
            .fillMaxWidth()
            .height(164.dp)
            .clickable(role = Role.Button, onClick = onClick),
        fill = fill,
        dashColor = dashColor,
    ) {
        Column(
            Modifier.fillMaxSize().padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        ) {
            Box(
                Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(colors.accent.copy(alpha = if (dark) 0.22f else 0.11f)),
                contentAlignment = Alignment.Center,
            ) {
                SfIcon("plus", null, size = 18.dp, tint = colors.accent)
            }
            Text(
                s("添加模块", "Add Module"),
                style = PocketType.rowSubtitle.copy(fontWeight = FontWeight.Medium),
                color = colors.secondaryContent,
                maxLines = 1,
            )
        }
    }
}
