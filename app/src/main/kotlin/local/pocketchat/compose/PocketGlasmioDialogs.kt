package local.pocketchat

import android.app.Activity
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.delay
import io.github.neoruaa.glasmio.ui.*
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.glass.LocalBlurBackdrop
import io.github.neoruaa.glasmio.glass.render.Backdrop

/** Presents a Glasmio window from an Activity callback without replacing the current page.
 * The short-lived ComposeView inherits the Activity's lifecycle and saved state owners.
 */
internal object PocketGlasmioDialogs {
    // Keep the page recording scoped to its own window. A sheet can outlive a hub
    // page transition, so invalidate the source as soon as the page is disposed.
    private class PageSource { var value by mutableStateOf<Backdrop?>(null) }

    private fun pageSource(activity: Activity): PageSource {
        val decor = activity.window.decorView
        return decor.getTag(R.id.workspace_modal_backdrop) as? PageSource ?: PageSource().also {
            decor.setTag(R.id.workspace_modal_backdrop, it)
        }
    }

    @Composable
    fun BindBackdrop(activity: Activity, backdrop: Backdrop) {
        DisposableEffect(activity, backdrop) {
            val page = pageSource(activity)
            page.value = backdrop
            onDispose { if (page.value === backdrop) page.value = null }
        }
    }

    fun sheet(
        activity: Activity, title: String, onDismiss: Runnable? = null,
        content: @Composable (close: () -> Unit) -> Unit,
    ): Runnable = present(activity, onDismiss) { shown, close ->
        val s = workspaceStrings()
        GlasmioBottomSheet(
            visible = shown, title = title, onDismissRequest = close,
            topBar = {
                GlasmioSheetTopToolbar(title, actions = {
                    GlasmioSheetToolbarButton(onClick = close) { SfIcon("xmark", s("关闭", "Close")) }
                })
            },
        ) {
            // The toolbar and navigation bar overlay the sheet's viewport.
            Box(
                Modifier.fillMaxWidth().weight(1f).imePadding().padding(LocalGlasmioSheetContentPadding.current),
                contentAlignment = Alignment.TopCenter
            ) {
                Box(Modifier.widthIn(max = 680.dp).fillMaxWidth()) { content(close) }
            }
        }
    }

    @JvmStatic
    fun info(activity: Activity, title: String, message: String) {
        alert(activity, title, message, if (AppLanguage.english(activity)) "OK" else "好", false, null)
    }

    @JvmStatic
    fun alert(
        activity: Activity, title: String, message: String, confirm: String, destructive: Boolean, action: Runnable?,
    ): Runnable = present(activity, null) { shown, close ->
        val s = workspaceStrings()
        var handled by remember { mutableStateOf(false) }
        val buttons = buildList {
            if (action != null) {
                add(GlasmioAlertButtonSpec(s("取消", "Cancel"), close, GlasmioAlertButtonRole.Cancel))
            }
            add(GlasmioAlertButtonSpec(confirm, {
                if (!handled && shown) {
                    handled = true
                    close()
                    if (!activity.isFinishing && !activity.isDestroyed) action?.run()
                }
            }, if (destructive) GlasmioAlertButtonRole.Destructive else GlasmioAlertButtonRole.Default))
        }
        GlasmioAlertDialog(
            visible = shown, onDismissRequest = close, title = title, message = message, buttons = buttons
        )
    }

    fun present(
        activity: Activity, onDismiss: Runnable?,
        window: @Composable (visible: Boolean, close: () -> Unit) -> Unit,
    ): Runnable {
        if (activity.isFinishing || activity.isDestroyed) return Runnable {}
        val page = pageSource(activity)
        val host = ComposeView(activity).apply { id = View.generateViewId() }
        var visible by mutableStateOf(true)
        fun dismiss() {
            if (!visible) return
            visible = false
            onDismiss?.run()
        }
        host.setContent {
            // A cold-start route or an async result must never create a new
            // window above the opaque resume shield. Existing sheets stay underneath it.
            val lifecycle = (activity as LifecycleOwner).lifecycle
            fun ready() = lifecycle.currentState == Lifecycle.State.RESUMED &&
                !activity.isFinishing && !activity.isDestroyed && !AppLockManager.shieldVisible()
            var mounted by remember { mutableStateOf(false) }
            if (mounted || visible && ready()) {
                SideEffect { mounted = true }
                PocketGlasmioTheme(overlay = true) {
                    CompositionLocalProvider(LocalBlurBackdrop provides (page.value ?: LocalBlurBackdrop.current)) {
                        window(visible, ::dismiss)
                    }
                }
            } else if (visible) {
                LaunchedEffect(Unit) {
                    while (visible && !ready()) delay(200)
                    if (visible) mounted = true
                }
            }
            DisposableEffect(Unit) { onDispose { dismiss() } }
            if (!visible) LaunchedEffect(Unit) {
                // Keep the modal mounted throughout Glasmio's dismissal spring.
                if (mounted) delay(650)
                host.post { (host.parent as? ViewGroup)?.removeView(host) }
            }
        }
        activity.addContentView(host, ViewGroup.LayoutParams(-1, -1))
        return Runnable {
            if (Looper.myLooper() == Looper.getMainLooper()) dismiss() else host.post { dismiss() }
        }
    }
}
