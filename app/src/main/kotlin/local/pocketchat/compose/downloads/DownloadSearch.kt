package local.pocketchat

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.scaffold.*
import io.github.neoruaa.glasmio.ui.*

@Composable
internal fun DownloadsController.InlineSearchBar(s: WorkspaceStrings) {
    var active by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf(TextFieldValue(query.text)) }
    LaunchedEffect(query.text) {
        if (query.text != text.text) text = TextFieldValue(query.text)
    }
    val focus = LocalFocusManager.current
    val colors = LocalGlassColors.current
    val controlBorder = pocketControlBorder(colors)
    val searchColors = if (!colors.isDark && !AppAppearance.warm()) {
        colors.copy(secondaryContent = Color(0xFF525258), tertiaryContent = Color(0xFF5C5C62))
    } else colors
    fun close() {
        active = false
        focus.clearFocus()
        if (text.text.isNotEmpty() || draft != null || query.text.isNotEmpty()) {
            text = TextFieldValue()
            change(query.text(""))
        }
        searchOpen = false
    }
    BackHandler(active, ::close)
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier
                .weight(1f)
                .clip(CircleShape)
                .border(0.75.dp, controlBorder, CircleShape),
        ) {
            CompositionLocalProvider(LocalGlassColors provides searchColors) {
                GlasmioSearchBar(
                    query = text,
                    onQueryChange = {
                        text = if (it.text.length <= 200) it else it.copy(text = it.text.take(200))
                        draft = text.text
                        main.removeCallbacks(delayedSearch)
                        main.postDelayed(delayedSearch, 200)
                    },
                    active = active,
                    onActiveChange = { active = it },
                    onClose = ::close,
                    onSearch = { active = false; focus.clearFocus() },
                    placeholder = s("搜索文件名、类型或环境", "Search files, types, or spaces"),
                    closeContentDescription = s("关闭搜索", "Close search"),
                    controlHeight = 42.dp,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        Box(
            Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(colors.elevatedBackground)
                .border(0.75.dp, controlBorder, CircleShape)
                .clickable(role = Role.Button, onClick = ::close)
                .semantics { contentDescription = s("收起搜索", "Dismiss search") },
            contentAlignment = Alignment.Center,
        ) {
            SfIcon("xmark", null, size = 14.dp, tint = colors.content)
        }
    }
}
