package local.pocketchat;

import android.app.Activity;
import android.app.Dialog;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.os.Build;
import android.os.CancellationSignal;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.CompoundButton;
import android.widget.TextView;
import java.lang.ref.WeakReference;

/** Native Android Biometric / Device-Credential App Lock and FLAG_SECURE recents/screenshot privacy shield. */
final class AppLockManager {
  private AppLockManager() {}

  static final String KEY_ENABLED = "appLockEnabled";
  static final String KEY_TIMEOUT_SEC = "appLockTimeoutSec";
  static final String KEY_PRIVACY_BLUR = "privacyScreenBlur";
  private static final String KEY_BG_WALL_MS = "appLockBackgroundedWallMs";
  private static final String KEY_UNLOCKED_WALL_MS = "appLockUnlockedWallMs";
  static final int REQ_LEGACY_CREDENTIAL = 0x2901;

  enum DeviceSecurity { SECURE, NOT_SET, UNKNOWN }

  private static volatile boolean processUnlockedOnce;
  private static volatile boolean authInFlight;
  private static volatile boolean lastKnownLockEnabled;
  private static WeakReference<Dialog> activeShieldRef = new WeakReference<>(null);
  private static WeakReference<Activity> activeShieldActivityRef = new WeakReference<>(null);
  private static Runnable pendingLegacySuccess, pendingLegacyCancel;

  /** A newly shown Dialog would otherwise sit above the resume-time app lock. */
  static boolean canPresentSheet(ThemedActivity owner) {
    Dialog shield = activeShieldRef.get();
    return !owner.isFinishing() && !owner.isDestroyed() && owner.hasWindowFocus()
        && owner.getLifecycle().getCurrentState() == androidx.lifecycle.Lifecycle.State.RESUMED
        && (shield == null || !shield.isShowing());
  }

  static boolean isLockEnabled(Context c) {
    try {
      boolean enabled = AppSettings.bool(c, KEY_ENABLED, false);
      lastKnownLockEnabled = enabled;
      return enabled;
    } catch (RuntimeException ignored) {
      // Fail-closed: if lock was known enabled and storage throws transiently, keep locked.
      return lastKnownLockEnabled;
    }
  }

  static int timeoutSec(Context c) {
    try { return AppLockPolicy.normalizeTimeoutSec(Integer.parseInt(AppSettings.get(c, KEY_TIMEOUT_SEC, String.valueOf(AppLockPolicy.TIMEOUT_30S)))); }
    catch (RuntimeException ignored) { return AppLockPolicy.TIMEOUT_30S; }
  }

  static boolean isPrivacyBlurEnabled(Context c) {
    try { return AppSettings.bool(c, KEY_PRIVACY_BLUR, false); }
    catch (RuntimeException ignored) { return false; }
  }

  static String settingsSummary(Context c) {
    return AppLockPolicy.settingsSummary(isLockEnabled(c), timeoutSec(c), isPrivacyBlurEnabled(c));
  }

  /** Tri-state OS lock screen check: distinguishes definitely-unset from transient KeyguardManager errors. */
  static DeviceSecurity checkDeviceSecurity(Context c) {
    if (c == null) return DeviceSecurity.UNKNOWN;
    try {
      KeyguardManager km = (KeyguardManager) c.getSystemService(Context.KEYGUARD_SERVICE);
      if (km == null) return DeviceSecurity.UNKNOWN;
      return km.isDeviceSecure() ? DeviceSecurity.SECURE : DeviceSecurity.NOT_SET;
    } catch (RuntimeException ignored) {
      return DeviceSecurity.UNKNOWN;
    }
  }

  static boolean isDeviceSecure(Context c) {
    return checkDeviceSecurity(c) == DeviceSecurity.SECURE;
  }

  static void applyPrivacyWindowFlag(Activity a) {
    if (a == null || a.getWindow() == null) return;
    try {
      if (a instanceof EnvironmentConfigBackupActivity || isPrivacyBlurEnabled(a)) a.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
      else a.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
    } catch (RuntimeException ignored) {}
  }

  static void markBackgrounded(Context c) {
    if (c == null) return;
    try {
      if (isLockEnabled(c)) {
        AppSettings.put(c, KEY_BG_WALL_MS, String.valueOf(System.currentTimeMillis()));
      }
    } catch (RuntimeException ignored) {}
  }

  private static long readLong(Context c, String key) {
    try { return Long.parseLong(AppSettings.get(c, key, "0")); }
    catch (RuntimeException ignored) { return 0L; }
  }

  private static void recordUnlocked(Context c) {
    processUnlockedOnce = true;
    try {
      AppSettings.put(c, KEY_BG_WALL_MS, "0");
      AppSettings.put(c, KEY_UNLOCKED_WALL_MS, String.valueOf(System.currentTimeMillis()));
    } catch (RuntimeException ignored) {}
  }

  static void enforceOnResume(Activity a) {
    if (a == null || a.isFinishing() || a.isDestroyed()) return;
    applyPrivacyWindowFlag(a);
    if (!isLockEnabled(a)) {
      dismissShield();
      return;
    }
    DeviceSecurity sec = checkDeviceSecurity(a);
    if (sec == DeviceSecurity.NOT_SET) {
      // Only disable app lock when Android explicitly confirms the user removed their OS lock screen.
      lastKnownLockEnabled = false;
      try { AppSettings.put(a, KEY_ENABLED, "false"); } catch (RuntimeException ignored) {}
      recordUnlocked(a);
      dismissShield();
      return;
    }
    if (sec == DeviceSecurity.UNKNOWN) {
      // System Keyguard service query failed transiently: stay fail-closed and NEVER disable KEY_ENABLED.
      showShieldAndPrompt(a);
      return;
    }
    long now = System.currentTimeMillis();
    long bgAt = readLong(a, KEY_BG_WALL_MS);
    long unlockedAt = readLong(a, KEY_UNLOCKED_WALL_MS);
    // Cross-process unlock grace: if another PocketChat process unlocked within 15s and no newer backgrounding occurred, accept it.
    boolean unlocked = processUnlockedOnce || (unlockedAt > 0L && unlockedAt >= bgAt && (now - unlockedAt) < 15_000L);
    if (!AppLockPolicy.shouldLock(true, unlocked, bgAt, now, timeoutSec(a))) {
      processUnlockedOnce = true;
      if (bgAt > 0L) {
        try { AppSettings.put(a, KEY_BG_WALL_MS, "0"); } catch (RuntimeException ignored) {}
      }
      dismissShield();
      return;
    }
    showShieldAndPrompt(a);
  }

  private static void dismissShield() {
    Dialog d = activeShieldRef.get();
    activeShieldRef = new WeakReference<>(null);
    activeShieldActivityRef = new WeakReference<>(null);
    if (d != null && d.isShowing()) {
      try { d.dismiss(); } catch (RuntimeException ignored) {}
    }
  }

  private static void showShieldAndPrompt(Activity a) {
    Dialog existing = activeShieldRef.get();
    Activity owner = activeShieldActivityRef.get();
    if (existing != null && existing.isShowing()) {
      if (owner == a) {
        if (!authInFlight) promptForShield(a);
        return;
      }
      // Shield belongs to a different/previous Activity: dismiss stale dialog and attach to current Activity.
      dismissShield();
    }
    Dialog shield = new ThemedDialog(a, android.R.style.Theme_DeviceDefault_NoActionBar_Fullscreen);
    shield.setCancelable(false);
    shield.setCanceledOnTouchOutside(false);
    LinearLayout box = DesignUi.column(a);
    box.setGravity(Gravity.CENTER);
    box.setPadding(DesignUi.dp(a, 28), DesignUi.dp(a, 28), DesignUi.dp(a, 28), DesignUi.dp(a, 28));
    box.setBackgroundColor(ReferenceUi.canvasBg());

    ImageView emblem = new ImageView(a);
    emblem.setImageDrawable(new ReferenceUi.IconTileDrawable(a, "shield", 64, false, true));
    box.addView(emblem, new LinearLayout.LayoutParams(DesignUi.dp(a, 64), DesignUi.dp(a, 64)));

    TextView title = ReferenceUi.heroTitle(a, "元婴期院士已锁定");
    title.setGravity(Gravity.CENTER);
    title.setPadding(0, DesignUi.dp(a, 18), 0, DesignUi.dp(a, 6));
    box.addView(title, new LinearLayout.LayoutParams(-1, -2));

    TextView sub = ReferenceUi.workspaceText(a, "验证指纹、面容或设备锁屏密码以访问隔离环境", ReferenceUi.SECONDARY_SIZE, ReferenceUi.secondaryInk(), false);
    sub.setGravity(Gravity.CENTER);
    sub.setPadding(0, 0, 0, DesignUi.dp(a, 24));
    box.addView(sub, new LinearLayout.LayoutParams(-1, -2));

    Button unlockBtn = ReferenceUi.button(a, "立即验证解锁", true, () -> promptForShield(a));
    ReferenceControls.stylePill(unlockBtn, true, false);
    box.addView(unlockBtn, new LinearLayout.LayoutParams(DesignUi.dp(a, 220), -2));

    shield.setContentView(box);
    Window w = shield.getWindow();
    if (w != null) {
      w.setBackgroundDrawable(new ColorDrawable(ReferenceUi.canvasBg()));
      w.addFlags(WindowManager.LayoutParams.FLAG_SECURE);
      w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
      AppAppearance.window(w);
    }
    activeShieldRef = new WeakReference<>(shield);
    activeShieldActivityRef = new WeakReference<>(a);
    try {
      shield.show();
    } catch (RuntimeException failed) {
      // Fail-closed: never leave protected activity UI exposed if the fullscreen lock shield could not show.
      activeShieldRef = new WeakReference<>(null);
      activeShieldActivityRef = new WeakReference<>(null);
      if (!a.isFinishing() && !a.isDestroyed()) {
        try { a.moveTaskToBack(true); } catch (RuntimeException ignored) {}
        try { a.finish(); } catch (RuntimeException ignored) {}
      }
      return;
    }
    if (ReferenceUi.animationsEnabled()) {
      emblem.setScaleX(0.82f); emblem.setScaleY(0.82f); emblem.setAlpha(0f);
      emblem.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(260).setInterpolator(ReferenceUi.SPRING_BOUNCE).start();
    }
    promptForShield(a);
  }

  private static void promptForShield(Activity a) {
    if (authInFlight || a.isFinishing() || a.isDestroyed()) return;
    authenticate(a, "解锁元婴期院士", "请验证指纹、面容或设备锁屏密码",
        () -> { recordUnlocked(a); dismissShield(); },
        () -> {});
  }

  static void authenticate(Activity a, String title, String subtitle, Runnable onSuccess, Runnable onCancel) {
    if (a == null || a.isFinishing() || a.isDestroyed()) {
      if (onCancel != null) onCancel.run();
      return;
    }
    DeviceSecurity sec = checkDeviceSecurity(a);
    if (sec == DeviceSecurity.NOT_SET) {
      ReferenceUi.message(a, "未设置系统锁屏", "请先在手机「系统设置 → 安全」中设置指纹、面容或锁屏密码，再开启应用锁。");
      if (onCancel != null) onCancel.run();
      return;
    }
    if (sec == DeviceSecurity.UNKNOWN) {
      ReferenceUi.message(a, "安全验证暂不可用", "无法查询系统锁屏状态，为保障隔离环境安全已保持锁定，请稍后重试。");
      if (onCancel != null) onCancel.run();
      return;
    }
    authInFlight = true;
    if (Build.VERSION.SDK_INT >= 29) {
      try {
        BiometricPrompt.Builder builder = new BiometricPrompt.Builder(a)
            .setTitle(title)
            .setSubtitle(subtitle);
        if (Build.VERSION.SDK_INT >= 30) {
          builder.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK
              | BiometricManager.Authenticators.DEVICE_CREDENTIAL);
        } else {
          @SuppressWarnings("deprecation")
          BiometricPrompt.Builder compat = builder.setDeviceCredentialAllowed(true);
          builder = compat;
        }
        builder.build().authenticate(new CancellationSignal(), a.getMainExecutor(), new BiometricPrompt.AuthenticationCallback() {
          @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
            authInFlight = false;
            if (onSuccess != null) onSuccess.run();
          }
          @Override public void onAuthenticationError(int errorCode, CharSequence errString) {
            authInFlight = false;
            if (onCancel != null) onCancel.run();
          }
          @Override public void onAuthenticationFailed() {}
        });
        return;
      } catch (RuntimeException ignored) {
        // Fall through to KeyguardManager credential intent if OEM BiometricPrompt throws.
      }
    }
    try {
      KeyguardManager km = (KeyguardManager) a.getSystemService(Context.KEYGUARD_SERVICE);
      @SuppressWarnings("deprecation")
      Intent intent = km == null ? null : km.createConfirmDeviceCredentialIntent(title, subtitle);
      if (intent != null) {
        pendingLegacySuccess = onSuccess;
        pendingLegacyCancel = onCancel;
        a.startActivityForResult(intent, REQ_LEGACY_CREDENTIAL);
        return;
      }
    } catch (RuntimeException ignored) {}
    authInFlight = false;
    if (onCancel != null) onCancel.run();
  }

  static boolean handleActivityResult(int requestCode, int resultCode) {
    if (requestCode != REQ_LEGACY_CREDENTIAL) return false;
    authInFlight = false;
    Runnable ok = pendingLegacySuccess, cancel = pendingLegacyCancel;
    pendingLegacySuccess = null;
    pendingLegacyCancel = null;
    if (resultCode == Activity.RESULT_OK) {
      if (ok != null) ok.run();
    } else {
      if (cancel != null) cancel.run();
    }
    return true;
  }

  static void showSettingsSheet(Activity a, Runnable refresh) {
    if (a == null || a.isFinishing() || a.isDestroyed()) return;
    ReferenceUi.Modal dialog = new ReferenceUi.Modal(a, "应用锁与隐私防窥").asSheet();
    LinearLayout body = dialog.body;

    LinearLayout stripHost = DesignUi.column(a);
    LinearLayout.LayoutParams hostLp = new LinearLayout.LayoutParams(-1, -2);
    hostLp.bottomMargin = DesignUi.dp(a, 4);
    body.addView(stripHost, hostLp);

    ReferenceUi.modalSection(body, "安全开关（全局生效）");
    LinearLayout switchCard = ReferenceUi.modalGroup(a);
    body.addView(switchCard, new LinearLayout.LayoutParams(-1, -2));

    ReferenceUi.modalSection(body, "切后台自动锁定时间");
    LinearLayout timeoutGroup = ReferenceUi.modalGroup(a);
    body.addView(timeoutGroup, new LinearLayout.LayoutParams(-1, -2));

    final Runnable[] renderRef = {null};
    Runnable render = () -> {
      boolean locked = isLockEnabled(a);
      int sec = timeoutSec(a);
      boolean blur = isPrivacyBlurEnabled(a);

      stripHost.removeAllViews();
      LinearLayout strip = ReferenceUi.specStrip(a, new String[][]{
          {"应用锁", locked ? "已开启" : "已关闭"},
          {"自动锁定", locked ? AppLockPolicy.timeoutShort(sec) : "未启用"},
          {"防截屏", blur ? "已开启" : "已关闭"}
      });
      strip.setBackground(new ReferenceUi.CardSurfaceDrawable(a, 16f));
      stripHost.addView(strip, new LinearLayout.LayoutParams(-1, -2));

      switchCard.removeAllViews();
      CompoundButton lockSwitch = ReferenceUi.modalSwitchRow(switchCard, "生物识别 / 锁屏密码应用锁", locked);
      lockSwitch.setOnCheckedChangeListener((btn, wantOn) -> {
        if (wantOn == isLockEnabled(a)) return;
        // Revert visually until system authentication completes cleanly.
        lockSwitch.setChecked(!wantOn);
        authenticate(a,
            wantOn ? "验证并开启应用锁" : "验证并关闭应用锁",
            wantOn ? "验证通过后每次冷启动或离开超时将要求解锁" : "验证通过后关闭应用锁",
            () -> {
              lastKnownLockEnabled = wantOn;
              AppSettings.put(a, KEY_ENABLED, String.valueOf(wantOn));
              if (wantOn) recordUnlocked(a);
              if (refresh != null) refresh.run();
              if (renderRef[0] != null) renderRef[0].run();
            },
            () -> {});
      });

      CompoundButton blurSwitch = ReferenceUi.modalSwitchRow(switchCard, "防截屏与多任务预览隐私防窥", blur);
      blurSwitch.setOnCheckedChangeListener((btn, wantBlur) -> {
        AppSettings.put(a, KEY_PRIVACY_BLUR, String.valueOf(wantBlur));
        applyPrivacyWindowFlag(a);
        if (refresh != null) refresh.run();
        if (renderRef[0] != null) renderRef[0].run();
      });

      timeoutGroup.removeAllViews();
      timeoutGroup.setAlpha(locked ? 1f : (AppAppearance.dark() ? 0.74f : 0.70f));
      int[] opts = {AppLockPolicy.TIMEOUT_IMMEDIATE, AppLockPolicy.TIMEOUT_30S, AppLockPolicy.TIMEOUT_5M};
      String[] descs = {
          "切回桌面或切换其他应用后立即锁定，最高安全级别",
          "离开应用超过 30 秒后重新验证，兼顾切 App 复制验证码与隐私",
          "离开应用超过 5 分钟后重新验证，适合高频切换场景"
      };
      for (int i = 0; i < opts.length; i++) {
        final int target = opts[i];
        ReferenceUi.modalChoice(timeoutGroup, AppLockPolicy.timeoutLabel(target), descs[i], sec == target, () -> {
          AppSettings.put(a, KEY_TIMEOUT_SEC, String.valueOf(target));
          if (refresh != null) refresh.run();
          if (renderRef[0] != null) renderRef[0].run();
        });
      }
      dialog.resize();
    };
    renderRef[0] = render;
    render.run();

    ReferenceUi.modalFooterNote(body, "应用锁调用 Android 系统原生生物识别与设备凭据框架，不采集或存储任何指纹与密码；防截屏使用系统 FLAG_SECURE，开启后系统任务列表自动隐藏内容预览。");
    dialog.buttons("", () -> {}, "完成", dialog::dismiss);
    dialog.show();
  }
}
