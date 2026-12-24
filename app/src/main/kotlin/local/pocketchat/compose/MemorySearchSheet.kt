package local.pocketchat

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun MemorySearchSheet(host: WindowHomeActivity, close: () -> Unit) {
    val t = workspaceStrings()
    val colors = MiuixTheme.colorScheme
    val session = remember(host) { PocketMemoryStore.Search(host) }
    DisposableEffect(session) { onDispose { session.close() } }
    val query = remember { TextFieldState() }
    var kind by remember { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    var hits by remember { mutableStateOf<List<PocketMemoryStore.Hit>?>(null) }
    LaunchedEffect(kind, query.text) {
        hits = null
        session.query(query.text.toString(), kind) { hits = it }
    }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        LaunchedEffect(Unit) { focus.requestFocus() }
        val kinds = linkedMapOf(null to t("全部", "All"), "env" to t("环境", "Spaces"),
            "bookmark" to t("书签", "Bookmarks"), "history" to t("历史", "History"), "note" to t("速记", "Notes"))
        Box(Modifier.fillMaxSize().systemBarsPadding().imePadding().padding(12.dp), contentAlignment = Alignment.BottomCenter) {
            PocketCard(Modifier.widthIn(max = 640.dp).fillMaxWidth().fillMaxHeight(.9f)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(t("全局记忆搜索", "Search memory"), Modifier.weight(1f),
                            fontWeight = FontWeight.Bold, fontSize = 20.sp, color = colors.onSurface)
                        WorkspacePill(t("关闭", "Close"), onClick = close)
                    }
                    val hint = t("搜索环境、书签、历史、速记", "Search spaces, bookmarks, history and notes")
                    BasicTextField(query, Modifier.fillMaxWidth().focusRequester(focus)
                        .background(colors.surfaceVariant, PocketMedium).semantics { contentDescription = hint }.padding(14.dp),
                        textStyle = TextStyle(color = colors.onSurface, fontSize = 16.sp),
                        cursorBrush = SolidColor(colors.primary), inputTransformation = InputTransformation.maxLengthTrim(200),
                        lineLimits = TextFieldLineLimits.SingleLine, decorator = { inner ->
                            Box {
                                if (query.text.isEmpty()) Text(hint, color = colors.onSurfaceSecondary, fontSize = 15.sp, maxLines = 1)
                                inner()
                            }
                        })
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        kinds.forEach { (id, name) -> WorkspacePill(name, kind == id) { kind = id } }
                    }
                    val results = hits
                    if (results.isNullOrEmpty()) {
                        Text(if (results == null) t("正在检索…", "Searching…") else t("没有匹配的记录", "No results"),
                            color = colors.onSurfaceSecondary)
                    } else {
                        key(kind, query.text) {
                            LazyColumn {
                                items(results, key = { it.id }) { item ->
                                    Column(Modifier.fillMaxWidth().clip(PocketSmall).clickable {
                                        close()
                                        item.open(host)
                                    }.padding(12.dp)) {
                                        Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                            color = colors.onSurface, fontWeight = FontWeight.Medium)
                                        Text(listOfNotNull(kinds[item.kind], item.detail.takeIf { it.isNotEmpty() }).joinToString(" · "),
                                            fontSize = 12.sp, color = colors.onSurfaceSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}