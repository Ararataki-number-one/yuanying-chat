package local.pocketchat;

/**
 * Pure-Java orientation & responsive layout policy for BrowserActivity.
 * Supports system auto-rotation (phone landscape + tablet/foldable), manual lock, and automatic fullscreen video landscape.
 */
final class BrowserOrientationPolicy {
  private BrowserOrientationPolicy() {}

  static final String MODE_AUTO = "auto";
  static final String MODE_PORTRAIT = "portrait";
  static final String MODE_LANDSCAPE = "landscape";

  // Standard Android ActivityInfo.SCREEN_ORIENTATION_* constants (pure-JVM safe).
  static final int ANDROID_PORTRAIT = 1;
  static final int ANDROID_USER = 2;
  static final int ANDROID_SENSOR_LANDSCAPE = 6;

  static String normalize(String raw) {
    if (MODE_PORTRAIT.equalsIgnoreCase(raw)) return MODE_PORTRAIT;
    if (MODE_LANDSCAPE.equalsIgnoreCase(raw)) return MODE_LANDSCAPE;
    return MODE_AUTO;
  }

  static String label(String mode) {
    String norm = normalize(mode);
    if (MODE_PORTRAIT.equals(norm)) return "锁定竖屏";
    if (MODE_LANDSCAPE.equals(norm)) return "锁定横屏";
    return "自动旋转";
  }

  static String nextMode(String current) {
    String norm = normalize(current);
    if (MODE_AUTO.equals(norm)) return MODE_LANDSCAPE;
    if (MODE_LANDSCAPE.equals(norm)) return MODE_PORTRAIT;
    return MODE_AUTO;
  }

  static int androidOrientationValue(String mode, boolean fullscreenVideo) {
    if (fullscreenVideo) return ANDROID_SENSOR_LANDSCAPE;
    String norm = normalize(mode);
    if (MODE_PORTRAIT.equals(norm)) return ANDROID_PORTRAIT;
    if (MODE_LANDSCAPE.equals(norm)) return ANDROID_SENSOR_LANDSCAPE;
    return ANDROID_USER;
  }

  /** Phone held sideways (short vertical viewport): tighten top bar chrome so webpage gets maximum height. */
  static boolean isCompactLandscape(int widthDp, int heightDp) {
    return widthDp > heightDp && heightDp > 0 && heightDp < 520;
  }

  /** Tablet or unfolded foldable width threshold (>= 600dp). */
  static boolean isWideScreen(int widthDp) {
    return widthDp >= 600;
  }

  static boolean isTabletWide(int smallestDp, int widthDp) {
    return smallestDp >= 600 && widthDp >= 720;
  }

  static int managementOrientation(int smallestDp, Class<?> screen, Class<?>... workspaces) {
    if (smallestDp >= 600) {
      for (Class<?> workspace : workspaces) {
        if (workspace.isAssignableFrom(screen)) return ANDROID_USER;
      }
    }
    return ANDROID_PORTRAIT;
  }

  static int topBarHeightDp(int widthDp, int heightDp) {
    return isCompactLandscape(widthDp, heightDp) ? 38 : 46;
  }

  static int envPillMaxWidthDp(int widthDp) {
    return isWideScreen(widthDp) ? 240 : 164;
  }
}
