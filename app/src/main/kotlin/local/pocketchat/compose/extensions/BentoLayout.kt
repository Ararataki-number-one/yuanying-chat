package local.pocketchat

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.kyant.capsule.ContinuousRoundedRectangle
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.*

internal val BENTO_CARD_SHAPE = ContinuousRoundedRectangle(22.dp)
internal val BENTO_EMBLEM_SHAPE = ContinuousRoundedRectangle(12.dp)
internal val BENTO_SUB_PILL_SHAPE = ContinuousRoundedRectangle(11.dp)

internal fun Modifier.extFullBleedHorizontal(bleed: Dp): Modifier = this.layout { measurable, constraints ->
    val bleedPx = bleed.roundToPx()
    val expandedMax = if (constraints.hasBoundedWidth) constraints.maxWidth + bleedPx * 2 else constraints.maxWidth
    val placeable = measurable.measure(constraints.copy(minWidth = expandedMax, maxWidth = expandedMax))
    layout(constraints.maxWidth, placeable.height) {
        placeable.placeRelative(-bleedPx, 0)
    }
}
