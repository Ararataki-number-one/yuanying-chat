package local.pocketchat

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.scaffold.*
import io.github.neoruaa.glasmio.ui.*

@Composable
internal fun DownloadsController.FormatTagPill(label: String, color: Color, modifier: Modifier = Modifier) {
    Box(
        modifier
            .width(29.dp)
            .height(14.dp)
            .clip(FORMAT_TAG_SHAPE)
            .background(color),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = Color.White,
            fontSize = if (label.length >= 4) 7.5.sp else 8.5.sp,
            lineHeight = 10.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = if (label.length >= 4) 0.1.sp else 0.35.sp,
            maxLines = 1,
        )
    }
}

@Composable
internal fun DownloadsController.PaperSheetBadge(spec: FormatBadgeSpec) {
    val colors = LocalGlassColors.current
    val dark = colors.isDark
    val warm = AppAppearance.warm()
    val paperFill = when {
        dark -> Color(0xFF2A2A31)
        warm -> Color(0xFFFFFDF8)
        else -> Color.White
    }
    val paperStroke = when {
        dark -> Color(0xFF464652)
        warm -> Color(0xFFD6CBB9)
        else -> Color(0xFFD8D8E0)
    }
    val foldFill = when {
        dark -> Color(0xFF3A3A44)
        warm -> Color(0xFFEDE4D5)
        else -> Color(0xFFEBEBF0)
    }
    val detailInk = when {
        dark -> Color(0xFF565664)
        warm -> Color(0xFFDAD0BE)
        else -> Color(0xFFD4D4DC)
    }
    val sheetPath = remember { Path() }
    val foldPath = remember { Path() }

    Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.size(width = 34.dp, height = 40.dp)) {
            Canvas(Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val r = 5.dp.toPx()
                val fold = 8.5.dp.toPx()
                val crease = 1.5.dp.toPx()

                sheetPath.reset()
                sheetPath.moveTo(r, 0f)
                sheetPath.lineTo(w - fold, 0f)
                sheetPath.lineTo(w, fold)
                sheetPath.lineTo(w, h - r)
                sheetPath.quadraticTo(w, h, w - r, h)
                sheetPath.lineTo(r, h)
                sheetPath.quadraticTo(0f, h, 0f, h - r)
                sheetPath.lineTo(0f, r)
                sheetPath.quadraticTo(0f, 0f, r, 0f)
                sheetPath.close()

                foldPath.reset()
                foldPath.moveTo(w - fold, 0f)
                foldPath.lineTo(w - fold, fold - crease)
                foldPath.quadraticTo(w - fold, fold, w - fold + crease, fold)
                foldPath.lineTo(w, fold)
                foldPath.close()

                drawPath(sheetPath, color = paperFill)
                drawPath(foldPath, color = foldFill)
                drawPath(sheetPath, color = paperStroke, style = Stroke(width = 0.75.dp.toPx()))
                drawPath(foldPath, color = paperStroke.copy(alpha = 0.75f), style = Stroke(width = 0.6.dp.toPx()))

                val strokePx = 1.5.dp.toPx()
                when (spec.badgeKind) {
                    FormatBadgeKind.PAPER_SHEET -> {
                        val gx = 6.dp.toPx()
                        val gy = 7.5.dp.toPx()
                        val gw = 14.5.dp.toPx()
                        val gh = 9.dp.toPx()
                        val thin = 1.15.dp.toPx()
                        drawRect(detailInk, topLeft = Offset(gx, gy), size = Size(gw, gh), style = Stroke(thin))
                        drawLine(detailInk, Offset(gx, gy + gh * 0.5f), Offset(gx + gw, gy + gh * 0.5f), thin)
                        drawLine(detailInk, Offset(gx + gw * 0.5f, gy), Offset(gx + gw * 0.5f, gy + gh), thin)
                    }
                    FormatBadgeKind.PAPER_SLIDE -> {
                        val sx = 6.dp.toPx()
                        val sy = 7.5.dp.toPx()
                        val sw = 15.dp.toPx()
                        val sh = 8.5.dp.toPx()
                        val thin = 1.2.dp.toPx()
                        drawRect(detailInk, topLeft = Offset(sx, sy), size = Size(sw, sh), style = Stroke(thin))
                        drawLine(detailInk, Offset(sx + sw * 0.5f, sy + sh), Offset(sx + sw * 0.5f, sy + sh + 2.dp.toPx()), thin, StrokeCap.Round)
                    }
                    FormatBadgeKind.PAPER_ARCHIVE -> {
                        val cx = 13.5.dp.toPx()
                        val tick = 2.4.dp.toPx()
                        for (i in 0..3) {
                            val y = (5.5f + i * 3.1f).dp.toPx()
                            val dx = if (i % 2 == 0) -tick else 0f
                            drawLine(detailInk, Offset(cx + dx, y), Offset(cx + dx + tick, y), strokePx, StrokeCap.Round)
                        }
                    }
                    else -> {
                        val lx = 6.dp.toPx()
                        drawLine(detailInk, Offset(lx, 9.5.dp.toPx()), Offset(18.5.dp.toPx(), 9.5.dp.toPx()), strokePx, StrokeCap.Round)
                        drawLine(detailInk, Offset(lx, 14.dp.toPx()), Offset(23.dp.toPx(), 14.dp.toPx()), strokePx, StrokeCap.Round)
                    }
                }
            }
            FormatTagPill(
                label = spec.extLabel,
                color = spec.bannerColor,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 4.dp),
            )
        }
    }
}

@Composable
internal fun DownloadsController.DownloadFormatBadge(model: DownloadRowUi) {
    val colors = LocalGlassColors.current
    val dark = colors.isDark
    val spec = model.badge

    when (spec.badgeKind) {
        FormatBadgeKind.PAPER_DOC,
        FormatBadgeKind.PAPER_SHEET,
        FormatBadgeKind.PAPER_SLIDE,
        FormatBadgeKind.PAPER_ARCHIVE -> {
            PaperSheetBadge(spec)
            return
        }
        else -> Unit
    }

    val context = LocalContext.current
    var thumb by remember(model.publication, spec.isImage, model.saved) {
        mutableStateOf(if (spec.isImage && model.saved) DownloadThumbCache.peek(model.publication) else null)
    }
    if (spec.isImage && model.saved && thumb == null) {
        LaunchedEffect(model.publication) {
            thumb = DownloadThumbCache.load(context.applicationContext, model)
        }
    }

    val currentThumb = thumb
    if (currentThumb != null) {
        Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier
                    .size(38.dp)
                    .clip(FORMAT_TILE_SHAPE)
                    .border(0.5.dp, if (dark) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.10f), FORMAT_TILE_SHAPE),
            ) {
                Image(
                    bitmap = currentThumb,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                FormatTagPill(
                    label = spec.extLabel,
                    color = spec.bannerColor.copy(alpha = 0.90f),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 3.dp),
                )
            }
        }
        return
    }

    val tileShape = if (spec.badgeKind == FormatBadgeKind.APP_PACKAGE) FORMAT_APK_SHAPE else FORMAT_TILE_SHAPE
    val tileFill = when (spec.badgeKind) {
        FormatBadgeKind.APP_PACKAGE -> if (dark) Color(0xFF1B3428) else Color(0xFFE8F6EE)
        FormatBadgeKind.IMAGE_MEDIA -> if (dark) Color(0xFF31261B) else Color(0xFFFAF2E6)
        FormatBadgeKind.VIDEO_MEDIA -> if (dark) Color(0xFF282038) else Color(0xFFF3EEFF)
        FormatBadgeKind.AUDIO_MEDIA -> if (dark) Color(0xFF361E2B) else Color(0xFFFCEBF2)
        FormatBadgeKind.ENV_BUNDLE -> if (dark) Color(0xFF30241A) else Color(0xFFF5ECE2)
        else -> spec.bannerColor.copy(alpha = if (dark) 0.22f else 0.12f)
    }
    val tileRim = if (dark) spec.darkIconTint.copy(alpha = 0.28f) else spec.bannerColor.copy(alpha = 0.22f)
    val iconTint = if (dark) spec.darkIconTint else spec.bannerColor

    Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .size(38.dp)
                .clip(tileShape)
                .background(tileFill)
                .border(0.75.dp, tileRim, tileShape),
        ) {
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                SfIcon(spec.iconSymbol, null, size = 14.5.dp, tint = iconTint)
            }
            FormatTagPill(
                label = spec.extLabel,
                color = spec.bannerColor,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 3.dp),
            )
        }
    }
}
