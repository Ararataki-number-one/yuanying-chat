package local.pocketchat;

/** Pure-Java timeout, locking decision, and display summary policy for Biometric / Device-Credential App Lock. */
final class AppLockPolicy {
  private AppLockPolicy() {}

  static final int TIMEOUT_IMMEDIATE = 0;
  static final int TIMEOUT_30S = 30;
  static final int TIMEOUT_5M = 300;

  static int normalizeTimeoutSec(int sec) {
    if (sec <= 0) return TIMEOUT_IMMEDIATE;
    if (sec >= 180) return TIMEOUT_5M;
    return TIMEOUT_30S;
  }

  static String timeoutLabel(int sec) {
    int norm = normalizeTimeoutSec(sec);
    if (norm == TIMEOUT_IMMEDIATE) return "切后台立即锁定";
    if (norm == TIMEOUT_5M) return "离开 5 分钟后锁定";
    return "离开 30 秒后锁定";
  }

  static String timeoutShort(int sec) {
    int norm = normalizeTimeoutSec(sec);
    if (norm == TIMEOUT_IMMEDIATE) return "立即";
    if (norm == TIMEOUT_5M) return "5 分钟";
    return "30 秒";
  }

  /**
   * Decides whether the app must require biometric / device-credential authentication before exposing UI.
   * Safe across cold launches, background grace windows, and backward clock jumps.
   */
  static boolean shouldLock(boolean lockEnabled, boolean unlockedOnce, long backgroundedAtMs, long nowMs, int timeoutSec) {
    if (!lockEnabled) return false;
    if (!unlockedOnce) return true;
    if (backgroundedAtMs <= 0L) return false;
    int norm = normalizeTimeoutSec(timeoutSec);
    if (norm == TIMEOUT_IMMEDIATE) return true;
    if (nowMs < backgroundedAtMs) return true; // Clock jump safety
    return (nowMs - backgroundedAtMs) >= norm * 1000L;
  }

  static String settingsSummary(boolean lockEnabled, int timeoutSec, boolean privacyBlur) {
    if (lockEnabled && privacyBlur) {
      return "应用锁已开启（" + timeoutShort(timeoutSec) + "）· 防截屏已开";
    }
    if (lockEnabled) {
      return "应用锁已开启 · " + timeoutLabel(timeoutSec);
    }
    if (privacyBlur) {
      return "已开启防截屏与多任务隐私模糊";
    }
    return "未开启 · 支持指纹 / 面容与防截屏";
  }
}
