package local.pocketchat

import android.app.Activity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.LocalGlassColors
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Interactive zero-key Amap GCJ-02 / OSM tile map picker sheet for Mobile roll-call. */
internal object RollCallMapPickerSheet {
    fun show(
        a: Activity,
        initialLon: String,
        initialLat: String,
        initialAddr: String,
        onPicked: (String, String, String) -> Unit,
    ) {
        PocketGlasmioDialogs.sheet(a, "高德 GCJ-02 地图选点", bottomFade = false) { close ->
            val initLng = RollCallMapHelper.parseOrDefault(initialLon, RollCallMapHelper.DEFAULT_LNG, 70.0)
            val initLat = RollCallMapHelper.parseOrDefault(initialLat, RollCallMapHelper.DEFAULT_LAT, 10.0)
            var centerLng by remember { mutableDoubleStateOf(initLng) }
            var centerLat by remember { mutableDoubleStateOf(initLat) }
            var pickedLng by remember { mutableDoubleStateOf(initLng) }
            var pickedLat by remember { mutableDoubleStateOf(initLat) }
            var zoom by remember { mutableIntStateOf(16) }
            var layer by remember { mutableIntStateOf(0) } // 0=高德街道, 1=高德卫星, 2=OSM
            var tileTick by remember { mutableIntStateOf(0) }
            var tileErrors by remember { mutableIntStateOf(0) }
            var viewportSize by remember { mutableStateOf(IntSize(800, 520)) }
            val addrState = remember { TextFieldState(initialAddr) }
            val colors = LocalGlassColors.current

            LinkSheetColumn {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (preset in RollCallMapHelper.PRESETS) {
                        PocketLinkSecondaryButton(preset.label, {
                            centerLng = preset.lng
                            centerLat = preset.lat
                            pickedLng = preset.lng
                            pickedLat = preset.lat
                            zoom = 16
                        }, compact = true)
                    }
                }

                PocketSegmentedControl(
                    items = listOf(0 to "高德街道", 1 to "高德卫星", 2 to "OSM"),
                    selected = layer,
                    onSelected = {
                        layer = it
                        tileErrors = 0
                    },
                    modifier = Modifier.fillMaxWidth(),
                )

                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(250.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.content.copy(alpha = 0.08f))
                        .onSizeChanged { viewportSize = it }
                        .pointerInput(layer, zoom) {
                            detectDragGestures { change, dragAmount ->
                                change.consume()
                                val mc = if (layer == 2) {
                                    RollCallMapHelper.gcjToWgs(centerLng, centerLat)
                                } else {
                                    doubleArrayOf(centerLng, centerLat)
                                }
                                val cpx = RollCallMapHelper.worldPx(mc[0], mc[1], zoom)
                                val nextMap = RollCallMapHelper.pxToLngLat(
                                    cpx[0] - dragAmount.x,
                                    cpx[1] - dragAmount.y,
                                    zoom,
                                )
                                val nextGcj = if (layer == 2) {
                                    RollCallMapHelper.wgsToGcj(nextMap[0], nextMap[1])
                                } else {
                                    nextMap
                                }
                                centerLng = nextGcj[0]
                                centerLat = nextGcj[1]
                            }
                        }
                        .pointerInput(layer, zoom, viewportSize) {
                            detectTapGestures { offset ->
                                val mc = if (layer == 2) {
                                    RollCallMapHelper.gcjToWgs(centerLng, centerLat)
                                } else {
                                    doubleArrayOf(centerLng, centerLat)
                                }
                                val cpx = RollCallMapHelper.worldPx(mc[0], mc[1], zoom)
                                val tlX = cpx[0] - viewportSize.width / 2.0
                                val tlY = cpx[1] - viewportSize.height / 2.0
                                val mapPt = RollCallMapHelper.pxToLngLat(tlX + offset.x, tlY + offset.y, zoom)
                                val gcj = if (layer == 2) {
                                    RollCallMapHelper.wgsToGcj(mapPt[0], mapPt[1])
                                } else {
                                    mapPt
                                }
                                pickedLng = gcj[0]
                                pickedLat = gcj[1]
                            }
                        },
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        tileTick // observe async tile arrivals
                        val mc = if (layer == 2) {
                            RollCallMapHelper.gcjToWgs(centerLng, centerLat)
                        } else {
                            doubleArrayOf(centerLng, centerLat)
                        }
                        val mp = if (layer == 2) {
                            RollCallMapHelper.gcjToWgs(pickedLng, pickedLat)
                        } else {
                            doubleArrayOf(pickedLng, pickedLat)
                        }
                        val cpx = RollCallMapHelper.worldPx(mc[0], mc[1], zoom)
                        val ppx = RollCallMapHelper.worldPx(mp[0], mp[1], zoom)
                        val tlX = cpx[0] - size.width / 2.0
                        val tlY = cpx[1] - size.height / 2.0
                        val tile = RollCallMapHelper.TILE_SIZE
                        val maxT = (1 shl zoom) - 1
                        val sx = max(0, floor(tlX / tile).toInt())
                        val ex = min(maxT, floor((tlX + size.width) / tile).toInt())
                        val sy = max(0, floor(tlY / tile).toInt())
                        val ey = min(maxT, floor((tlY + size.height) / tile).toInt())

                        for (tx in sx..ex) {
                            for (ty in sy..ey) {
                                val bmp = RollCallMapHelper.getOrFetchTile(
                                    layer, tx, ty, zoom,
                                    { a.runOnUiThread { tileTick++ } },
                                    {
                                        a.runOnUiThread {
                                            if (layer != 2) {
                                                tileErrors++
                                                if (tileErrors >= 4) layer = 2
                                            }
                                        }
                                    },
                                )
                                if (bmp != null && !bmp.isRecycled) {
                                    val left = (tx * tile - tlX).roundToInt()
                                    val top = (ty * tile - tlY).roundToInt()
                                    drawImage(
                                        image = bmp.asImageBitmap(),
                                        dstOffset = IntOffset(left, top),
                                        dstSize = IntSize(tile + 1, tile + 1),
                                    )
                                }
                            }
                        }

                        val pinX = (ppx[0] - tlX).toFloat()
                        val pinY = (ppx[1] - tlY).toFloat()
                        drawCircle(Color.White, radius = 12f, center = Offset(pinX, pinY))
                        drawCircle(Color(0xFFE03E3E), radius = 8.5f, center = Offset(pinX, pinY))
                    }

                    Row(
                        Modifier.align(Alignment.BottomEnd).padding(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        PocketLinkSecondaryButton("－", {
                            zoom = max(RollCallMapHelper.ZOOM_MIN, zoom - 1)
                        }, compact = true)
                        PocketLinkSecondaryButton("＋", {
                            zoom = min(RollCallMapHelper.ZOOM_MAX, zoom + 1)
                        }, compact = true)
                    }
                }

                Text(
                    "GCJ-02: ${RollCallMapHelper.formatCoord(pickedLng)}, ${RollCallMapHelper.formatCoord(pickedLat)} · Z$zoom",
                    style = PocketType.rowSubtitle.copy(fontFamily = FontFamily.Monospace),
                    color = colors.secondaryContent,
                )

                LinkPanel {
                    PluginInputWell(
                        "上报地点文字",
                        addrState,
                        RollCallMapHelper.EXAMPLE_ADDR,
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PocketLinkSecondaryButton("规范化地址", {
                            val norm = RollCallModel.normalizeActualLocation(addrState.text.toString())
                            addrState.setTextAndPlaceCursorAtEnd(norm)
                        }, Modifier.weight(1f))
                        PocketLinkPrimaryButton("采用此坐标", {
                            val lon = RollCallMapHelper.formatCoord(pickedLng)
                            val lat = RollCallMapHelper.formatCoord(pickedLat)
                            val addr = RollCallModel.normalizeActualLocation(addrState.text.toString())
                            onPicked(lon, lat, addr)
                            close()
                        }, Modifier.weight(1f))
                    }
                }
            }
        }
    }
}
