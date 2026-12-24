package local.pocketchat

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.symbol.VariableSymbol

internal class WorkspaceStrings(val english: Boolean) {
    operator fun invoke(zh: String, en: String) = if (english) en else zh
}

@Composable
internal fun workspaceStrings(): WorkspaceStrings {
    val context = LocalContext.current
    return remember(context, PocketThemeState.revision, LocalConfiguration.current) {
        WorkspaceStrings(AppLanguage.english(context))
    }
}

@Composable
internal fun WorkspaceHeading(title: String, actions: @Composable RowScope.() -> Unit) {
    PocketThemeState.revision
    Row(
        Modifier.fillMaxWidth().padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            title, Modifier.weight(1f).semantics { heading() }, color = Color(DesignUi.TEXT),
            fontSize = 28.sp, fontWeight = FontWeight.Bold
        )
        actions()
    }
}

@Composable
internal fun GroupHeading(title: String) {
    PocketThemeState.revision
    Text(
        title, Modifier.padding(start = 8.dp, top = 4.dp).semantics { heading() },
        color = Color(DesignUi.MUTED), fontSize = 14.sp, fontWeight = FontWeight.Medium
    )
}

@Composable
internal fun WorkspacePill(
    label: String,
    active: Boolean? = null,
    danger: Boolean = false,
    onClick: () -> Unit
) {
    PocketThemeState.revision
    val ink = Color(if (danger) DesignUi.RED else DesignUi.BLUE)
    val background = if (active == true) ink.copy(alpha = .16f) else Color(DesignUi.FIELD)
    Box(
        Modifier.heightIn(min = 44.dp).clip(PocketPill).background(background)
            .semantics { if (active != null) selected = active }
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 15.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
            overflow = TextOverflow.Ellipsis, color = if (active == false) Color(DesignUi.MUTED) else ink
        )
    }
}

@Composable
internal fun WorkspaceNotice(message: String, error: Boolean = false) {
    if (message.isEmpty()) return
    PocketThemeState.revision
    val ink = Color(if (error) DesignUi.RED else DesignUi.BLUE)
    Text(
        message,
        Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }
            .background(ink.copy(alpha = .10f), PocketMedium).padding(16.dp),
        color = ink, fontSize = 14.sp
    )
}


@Composable
internal fun WorkspaceGlyph(icon: VariableSymbol) {
    PocketThemeState.revision
    val accent = Color(DesignUi.BLUE)
    Box(
        Modifier.size(36.dp).background(accent.copy(alpha = .1f), PocketSmall),
        contentAlignment = Alignment.Center
    ) {
        SymbolGlyph(icon, null, accent)
    }
}
