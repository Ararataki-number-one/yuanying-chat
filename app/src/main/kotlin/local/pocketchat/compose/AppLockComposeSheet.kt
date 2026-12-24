package local.pocketchat

import android.app.Activity
import androidx.core.graphics.drawable.toDrawable
import android.view.WindowManager
import androidx.activity.ComponentDialog
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindowProvider
import io.github.neoruaa.glasmio.core.*
import io.github.neoruaa.glasmio.glass.GlassEmphasis
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.preference.*
import io.github.neoruaa.glasmio.ui.*

/** Own lifecycle and saved state for both ComponentActivity windows and the plain QR Activity.
 * The opaque secure window is installed before prompting and survives cancellation.
 */
internal class LockShield(owner: Activity, unlock: Runnable) :
    ComponentDialog(owner, android.R.style.Theme_DeviceDefault_NoActionBar_Fullscreen) {
    private var issue by mutableStateOf("")

    fun showIssue(message: String) { issue = message }

    init {
        setCancelable(false)
        setCanceledOnTouchOutside(false)
        requireNotNull(window).apply {
            addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
            AppAppearance.window(this)
            setBackgroundDrawable(ReferenceUi.canvasBg().toDrawable())
            setDecorFitsSystemWindows(false)
            statusBarColor = android.graphics.Color.TRANSPARENT
            navigationBarColor = android.graphics.Color.TRANSPARENT
        }
        setContentView(ComposeView(context).apply {
            setContent {
                PocketGlasmioTheme {
                    BackHandler { /* Only authenticated dismissal is allowed. */ }
                    val s = workspaceStrings()
                    val colors = LocalGlassColors.current
                    Box(
                        Modifier.fillMaxSize().background(colors.groupedBackground).safeDrawingPadding()
                            .verticalScroll(rememberScrollState()).padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            Modifier.widthIn(max = 360.dp).fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            SfIcon("lock.shield.fill", null, size = 72.dp, tint = colors.accent)
                            Text(s("元婴期院士已锁定", "PocketChat is locked"),
                                style = IosTypography.title2, textAlign = TextAlign.Center)
                            Text(s("验证指纹、面容或设备锁屏密码以访问隔离环境。", "Use biometrics or your device passcode to access your spaces."),
                                color = colors.secondaryContent, style = IosTypography.subheadline, textAlign = TextAlign.Center)
                            if (issue.isNotEmpty()) Text(issue, color = colors.destructive,
                                style = IosTypography.footnote, textAlign = TextAlign.Center,
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                            GlasmioButton(
                                onClick = { issue = ""; unlock.run() },
                                emphasis = GlassEmphasis.Prominent, size = GlasmioButtonSize.Large,
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(s("立即验证解锁", "Unlock")) }
                        }
                    }
                }
            }
        })
    }
}

internal object AppLockComposeSheet {
    @JvmStatic
    fun show(owner: Activity, refresh: Runnable?) {
        val title = if (AppLanguage.english(owner)) "App lock and privacy" else "应用锁与隐私防窥"
        PocketGlasmioDialogs.sheet(owner, title) { close ->
            val s = workspaceStrings()
            val colors = LocalGlassColors.current
            val lockLabel = s("应用锁", "App lock")
            val privacyLabel = s("防截屏与多任务预览保护", "Block screenshots and app previews")
            var locked by remember { mutableStateOf(AppLockManager.isLockEnabled(owner)) }
            var authenticating by remember { mutableStateOf(false) }
            var privacyEnabled by remember { mutableStateOf(AppLockManager.isPrivacyBlurEnabled(owner)) }
            var timeout by remember { mutableIntStateOf(AppLockManager.timeoutSec(owner)) }
            // The open settings sheet may have inherited FLAG_SECURE before the user changed it.
            val sheet = (LocalView.current.parent as? DialogWindowProvider)?.window
            SideEffect {
                if (privacyEnabled) sheet?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    SfIcon("lock.shield.fill", null, size = 44.dp, tint = colors.accent)
                    Column {
                        Text(if (locked) s("应用锁已开启", "App lock is on") else s("应用锁未开启", "App lock is off"),
                            style = IosTypography.headline)
                        Text(s("仅由系统验证指纹、面容或锁屏密码。", "Only the system checks your biometrics or passcode."),
                            style = IosTypography.footnote, color = colors.secondaryContent)
                    }
                }
                Spacer(Modifier.height(18.dp))
                GlasmioGroupedList {
                    GlasmioSwitchPreference(
                        title = { Text(lockLabel) }, switchContentDescription = lockLabel,
                        description = s("每次启动或离开超时后验证身份。", "Require authentication on launch and after the timeout."),
                        checked = locked, isEnabled = !authenticating, showTopSeparator = false,
                        onCheckedChange = { enable ->
                            if (!authenticating) {
                                authenticating = true
                                AppLockManager.requestEnabledChange(owner, enable, {
                                    locked = AppLockManager.isLockEnabled(owner)
                                    authenticating = false
                                    refresh?.run()
                                }, {
                                    locked = AppLockManager.isLockEnabled(owner)
                                    authenticating = false
                                })
                            }
                        }
                    )
                    GlasmioSwitchPreference(
                        title = { Text(privacyLabel) }, switchContentDescription = privacyLabel,
                        checked = privacyEnabled, onCheckedChange = {
                            AppSettings.put(owner, AppLockManager.KEY_PRIVACY_BLUR, it.toString())
                            AppLockManager.applyPrivacyWindowFlag(owner)
                            privacyEnabled = AppLockManager.isPrivacyBlurEnabled(owner)
                            refresh?.run()
                        }
                    )
                }
                GlasmioPreferenceGroupTitle(s("离开应用后自动锁定", "Lock after leaving the app"))
                GlasmioSegmentedControl(
                    items = listOf(
                        AppLockPolicy.TIMEOUT_IMMEDIATE to s("立即", "Immediately"),
                        AppLockPolicy.TIMEOUT_30S to s("30 秒", "30 sec"),
                        AppLockPolicy.TIMEOUT_5M to s("5 分钟", "5 min")
                    ),
                    selected = timeout, onSelected = {
                        AppSettings.put(owner, AppLockManager.KEY_TIMEOUT_SEC, it.toString())
                        timeout = AppLockManager.timeoutSec(owner)
                        refresh?.run()
                    }, modifier = Modifier.fillMaxWidth()
                )
                GlasmioGroupedTableFooter(
                    if (locked) s("计时从应用进入后台时开始。", "The timer starts when the app enters the background.")
                    else s("开启应用锁后，所选时间才会生效。", "This timeout takes effect once app lock is on.")
                )
                Spacer(Modifier.height(18.dp))
                GlasmioButton(onClick = close, modifier = Modifier.fillMaxWidth(),
                    size = GlasmioButtonSize.Large, emphasis = GlassEmphasis.Prominent) {
                    Text(s("完成", "Done"))
                }
            }
        }
    }
}
