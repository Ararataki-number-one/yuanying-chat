package local.pocketchat

import android.view.View
import android.view.ViewTreeObserver
import android.widget.FrameLayout
import android.widget.LinearLayout
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.ComposeView
import io.github.neoruaa.glasmio.glass.GlasmioBackdropHost
import io.github.neoruaa.glasmio.scaffold.*
import io.github.neoruaa.glasmio.ui.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The footer remains measured by AppHub. Search needs a sibling outside its IME-hidden slot. */
internal class PocketHubBridge(private val hub: AppHub) {
    private val search = PocketSearchState()
    private var page by mutableIntStateOf(AppHub.CHAT)
    private var revision by mutableIntStateOf(0)
    private val dock = ComposeView(hub.a).apply { id = R.id.workspace_dock }
    private val overlay = ComposeView(hub.a).apply { id = R.id.workspace_search }

    init {
        hub.bar.addView(dock, LinearLayout.LayoutParams(-1, -2))
        hub.workspace.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        dock.setContent {
            if (page == AppHub.DOWNLOADS) PocketGlassPalette {
                // ReferenceUi.insets already applies the system bars to the native root.
                val insets = WindowInsets(0)
                val height = glasmioNavigationBarStyle().surfaceHeight + glasmioNavigationBarBottomMargin(insets)
                val navigation = nativeNavigation(page)
                GlasmioBackdropHost(
                    modifier = Modifier.fillMaxWidth().height(height),
                    sampledContent = { PanelSource(dock) },
                ) { source ->
                    PocketDock(page, source, navigation, search, hub::select,
                        Modifier.align(Alignment.BottomCenter), insets)
                }
            }
        }
        overlay.setContent {
            if (page == AppHub.DOWNLOADS) PocketGlassPalette {
                // Keep the transition mounted before the tap. At rest there is no
                // copied panel, input target or focusable element above native rows.
                var animating by remember { mutableStateOf(false) }
                GlasmioBackdropHost(
                    modifier = Modifier.fillMaxSize(),
                    sampledContent = { if (search.active || animating) PanelSource(overlay) },
                ) { source ->
                    PocketFloatingSearch(hub.a, search, source) { transition ->
                        val moving = !transition.settled || transition.progressState.value > 0f
                        SideEffect {
                            animating = moving
                            overlay.visibility = if (moving || search.active) View.VISIBLE else View.INVISIBLE
                        }
                    }
                }
            }
        }
    }

    private fun findScroll(view: View): android.widget.ScrollView? {
        if (view is android.widget.ScrollView) return view
        if (view is android.view.ViewGroup) {
            for (index in 0 until view.childCount) findScroll(view.getChildAt(index))?.let { return it }
        }
        return null
    }

    /** Report the native scroller's consumed distance without intercepting its touch events. */
    @Composable
    private fun nativeNavigation(target: Int): GlasmioNavigationScrollState {
        fun scroller() = when (target) {
            AppHub.DOWNLOADS -> hub.downloadScreen?.let { findScroll(it) }
            else -> null
        }
        val scroll = remember(target) {
            object : ScrollableState by ScrollableState({ 0f }) {
                override val canScrollForward get() = scroller()?.canScrollVertically(1) == true
                override val canScrollBackward get() = scroller()?.canScrollVertically(-1) == true
            }
        }
        val navigation = rememberGlasmioNavigationScrollState(scrollState = scroll, enabled = !search.active)
        val scope = rememberCoroutineScope()
        DisposableEffect(navigation, target) {
            val observer = hub.panel.viewTreeObserver
            val connection = navigation.nestedScrollConnection
            var last = scroller()?.scrollY ?: 0
            var settle: Job? = null
            val listener = ViewTreeObserver.OnScrollChangedListener {
                val y = scroller()?.scrollY ?: 0
                val delta = last - y
                last = y
                if (delta != 0) {
                    val movement = Offset(0f, delta.toFloat())
                    connection.onPreScroll(movement, NestedScrollSource.UserInput)
                    connection.onPostScroll(movement, Offset.Zero, NestedScrollSource.UserInput)
                    if (y == 0) navigation.expand()
                    settle?.cancel()
                    settle = scope.launch {
                        delay(100)
                        connection.onPostFling(Velocity.Zero, Velocity.Zero)
                    }
                }
            }
            observer.addOnScrollChangedListener(listener)
            onDispose {
                settle?.cancel()
                if (observer.isAlive) observer.removeOnScrollChangedListener(listener)
            }
        }
        return navigation
    }

    @Composable
    private fun PanelSource(view: View) {
        Canvas(Modifier.fillMaxSize()) {
            revision
            drawIntoCanvas { hub.panel.drawBehind(it.nativeCanvas, view, 0f) }
        }
    }

    fun invalidateSource() { revision++ }

    fun show(target: Int) {
        if (target != page) search.dismiss()
        page = target
        val visible = if (target != AppHub.DOWNLOADS) View.GONE else View.VISIBLE
        dock.visibility = visible
        overlay.visibility = if (target != AppHub.DOWNLOADS) View.GONE else if (search.active) View.VISIBLE else View.INVISIBLE
    }
}
