package local.pocketchat;

import android.app.Activity;
import android.app.Dialog;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.Intent;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.os.CancellationSignal;
import android.view.WindowManager;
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
  private static final java.util.concurrent.ExecutorService CHECKS =
      java.util.concurrent.Executors.newSingleThreadExecutor(r -> new Thread(r,"privacy-settings"));
  private static final java.util.Map<Activity,Object> pending = new java.util.WeakHashMap<>();
  static boolean checking(Activity a) { return pending.containsKey(a); }
  static void cancelCheck(Activity a) { pending.remove(a); }
  private static WeakReference<Dialog> activeShieldRef = new WeakReference<>(null);
  private static WeakReference<Activity> activeShieldActivityRef = new WeakReference<>(null);
  private static Runnable pendingLegacySuccess, pendingLegacyCancel;

  /** A newly shown Dialog would otherwise sit above the resume-time app lock. */
  static boolean shieldVisible() {
    Dialog shield = activeShieldRef.get();
    return !pending.isEmpty() || shield != null && shield.isShowing();
  }

  static boolean canPresentSheet(ThemedActivity owner) {
    return !owner.isFinishing() && !owner.isDestroyed() && owner.hasWindowFocus()
        && owner.getLifecycle().getCurrentState() == androidx.lifecycle.Lifecycle.State.RESUMED
        && !shieldVisible();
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

  private static void applyPrivacyWindowFlag(Activity a, boolean privacyBlur) {
    if (a == null || a.getWindow() == null) return;
    try {
      if (a instanceof EnvironmentConfigBackupActivity || privacyBlur) a.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
      else a.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
    } catch (RuntimeException ignored) {}
  }

  static void applyPrivacyWindowFlag(Activity a) {
    if (a == null || a.getWindow() == null) return;
    // Default to secure until the fresh resume snapshot is available.
    applyPrivacyWindowFlag(a, true);
  }

  static void markBackgrounded(Context c) {
    if (c == null) return;
    long stoppedAt=System.currentTimeMillis();
    Context app=c.getApplicationContext();
    CHECKS.execute(()->{
      try {
        if (isLockEnabled(app)) AppSettings.put(app, KEY_BG_WALL_MS, String.valueOf(stoppedAt));
      } catch (RuntimeException ignored) {}
    });
  }

  private static long readLong(java.util.Map<String, String> settings, String key) {
    try { return Long.parseLong(AppSettings.str(settings, key, "0")); }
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
    // Do not let an async read create an interval in which the Activity can draw
    // or accept input without a lock decision. Never reuse a cached unlock verdict.
    Object ticket=new Object();
    pending.put(a,ticket);
    applyPrivacyWindowFlag(a,true);
    android.view.View decor=a.getWindow().getDecorView();
    decor.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener(){
      @Override public boolean onPreDraw(){
        if(pending.get(a)==ticket)return false;
        if(decor.getViewTreeObserver().isAlive())decor.getViewTreeObserver().removeOnPreDrawListener(this);
        return true;
      }
    });
    CHECKS.execute(()->{
      java.util.Map<String,String> loaded;
      try { loaded=AppSettings.read(a.getApplicationContext(), KEY_ENABLED, KEY_TIMEOUT_SEC,
          KEY_PRIVACY_BLUR, KEY_BG_WALL_MS, KEY_UNLOCKED_WALL_MS); }
      catch(RuntimeException failed){ loaded=null; }
      final java.util.Map<String,String> settings=loaded;
      a.runOnUiThread(()->{
        if(pending.get(a)!=ticket)return;
        try {
          if(a.isFinishing()||a.isDestroyed())return;
          if(settings==null){a.finish();return;}
          enforceSnapshot(a,settings);
        } finally {
          pending.remove(a);
          decor.invalidate();
        }
      });
    });
  }

  private static void enforceSnapshot(Activity a,java.util.Map<String,String> settings) {
    boolean privacyBlur=AppSettings.bool(settings, KEY_PRIVACY_BLUR, false);
    boolean enabled=AppSettings.bool(settings, KEY_ENABLED, false);
    lastKnownLockEnabled=enabled;
    applyPrivacyWindowFlag(a, privacyBlur);
    if (!enabled) {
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
    long bgAt = readLong(settings, KEY_BG_WALL_MS);
    long unlockedAt = readLong(settings, KEY_UNLOCKED_WALL_MS);
    int timeoutSec;
    try {
      timeoutSec = AppLockPolicy.normalizeTimeoutSec(Integer.parseInt(AppSettings.str(settings, KEY_TIMEOUT_SEC, String.valueOf(AppLockPolicy.TIMEOUT_30S))));
    } catch (RuntimeException ignored) {
      timeoutSec = AppLockPolicy.TIMEOUT_30S;
    }
    // Cross-process unlock grace: if another PocketChat process unlocked within 15s and no newer backgrounding occurred, accept it.
    boolean unlocked = processUnlockedOnce || (unlockedAt > 0L && unlockedAt >= bgAt && (now - unlockedAt) < 15_000L);
    if (!AppLockPolicy.shouldLock(true, unlocked, bgAt, now, timeoutSec)) {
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
    try {
      Dialog shield = new LockShield(a, () -> promptForShield(a));
      activeShieldRef = new WeakReference<>(shield);
      activeShieldActivityRef = new WeakReference<>(a);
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
      showAuthIssue(a, "未设置系统锁屏", "请先在手机「系统设置 → 安全」中设置指纹、面容或锁屏密码，再开启应用锁。");
      if (onCancel != null) onCancel.run();
      return;
    }
    if (sec == DeviceSecurity.UNKNOWN) {
      showAuthIssue(a, "安全验证暂不可用", "无法查询系统锁屏状态，为保障隔离环境安全已保持锁定，请稍后重试。");
      if (onCancel != null) onCancel.run();
      return;
    }
    authInFlight = true;
    try {
      BiometricPrompt.Builder builder = new BiometricPrompt.Builder(a)
          .setTitle(title)
          .setSubtitle(subtitle);
      builder.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK
          | BiometricManager.Authenticators.DEVICE_CREDENTIAL);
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

  private static void showAuthIssue(Activity a, String title, String message) {
    Dialog shield = activeShieldRef.get();
    if (shield instanceof LockShield && shield.isShowing()) {
      ((LockShield) shield).showIssue(message);
    } else {
      PocketGlasmioDialogs.info(a, title, message);
    }
  }

  static void showSettingsSheet(Activity a, Runnable refresh) {
    if (a == null || a.isFinishing() || a.isDestroyed()) return;
    AppLockComposeSheet.show(a, refresh);
  }

  /** The toggle is only committed after the same system prompt used by the resume shield. */
  static void requestEnabledChange(Activity a, boolean enable, Runnable changed, Runnable cancelled) {
    if (enable == isLockEnabled(a) || authInFlight) {
      cancelled.run();
      return;
    }
    authenticate(a, enable ? "验证并开启应用锁" : "验证并关闭应用锁",
        enable ? "验证通过后每次冷启动或离开超时将要求解锁" : "验证通过后关闭应用锁",
        () -> {
          lastKnownLockEnabled = enable;
          AppSettings.put(a, KEY_ENABLED, String.valueOf(enable));
          if (enable) recordUnlocked(a);
          changed.run();
        }, cancelled);
  }
}
