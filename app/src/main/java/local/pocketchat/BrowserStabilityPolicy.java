package local.pocketchat;

/** Pure-JVM browser stability, viewport coalescing, error classification, and renderer crash-recovery policy. */
final class BrowserStabilityPolicy {
  static final long CRASH_RECOVERY_WINDOW_MS = 15_000L;
  static final int MAX_AUTO_RECOVERIES_IN_WINDOW = 2;

  private static final int ERR_ABORTED = -3;
  private static final int ERR_TIMED_OUT = -7;
  private static final int ERR_BLOCKED_BY_CLIENT = -20;
  private static final int ERR_BLOCKED_BY_RESPONSE = -27;
  private static final int ERR_CSP_BLOCKED = -30;
  private static final int ERR_CONNECTION_CLOSED = -100;
  private static final int ERR_CONNECTION_RESET = -101;
  private static final int ERR_CONNECTION_REFUSED = -102;
  private static final int ERR_CONNECTION_FAILED = -104;
  private static final int ERR_NAME_NOT_RESOLVED = -105;
  private static final int ERR_INTERNET_DISCONNECTED = -106;
  private static final int ERR_SSL_PROTOCOL_ERROR = -107;
  private static final int ERR_ADDRESS_INVALID = -108;
  private static final int ERR_ADDRESS_UNREACHABLE = -109;
  private static final int ERR_TUNNEL_CONNECTION_FAILED = -111;
  private static final int ERR_SSL_VERSION_OR_CIPHER_MISMATCH = -113;
  private static final int ERR_CONNECTION_TIMED_OUT = -118;
  private static final int ERR_PROXY_CONNECTION_FAILED = -130;
  private static final int ERR_TOO_MANY_REDIRECTS = -310;

  private BrowserStabilityPolicy() {}

  /** Canonical signature used to coalesce identical CDP Emulation.setDeviceMetricsOverride calls. */
  static String viewportSignature(boolean desktop, int widthPx, int heightPx, String profileId, String origin) {
    if (!desktop) return "mobile";
    String p = profileId == null ? "" : profileId.trim();
    String o = origin == null ? "" : origin.trim();
    return "desktop|" + widthPx + "x" + heightPx + "|" + p + "|" + o;
  }

  /** Returns true when a foreground renderer termination may be seamlessly auto-reloaded without looping. */
  static boolean shouldAutoRecoverCrash(int recentRecoveries, long elapsedSinceLastMs) {
    if (recentRecoveries <= 0 || elapsedSinceLastMs < 0L || elapsedSinceLastMs > CRASH_RECOVERY_WINDOW_MS) {
      return true;
    }
    return recentRecoveries < MAX_AUTO_RECOVERIES_IN_WINDOW;
  }

  /** Updates the rolling renderer-recovery counter for the active crash window. */
  static int nextCrashRecoveryCount(int recentRecoveries, long elapsedSinceLastMs) {
    if (recentRecoveries <= 0 || elapsedSinceLastMs < 0L || elapsedSinceLastMs > CRASH_RECOVERY_WINDOW_MS) {
      return 1;
    }
    return recentRecoveries + 1;
  }

  /** Returns true for benign cancelled/blocked sub-errors that should never show a page-failure banner. */
  static boolean isIgnorableLoadError(int errorCode) {
    return errorCode == ERR_ABORTED
        || errorCode == ERR_BLOCKED_BY_CLIENT
        || errorCode == ERR_BLOCKED_BY_RESPONSE
        || errorCode == ERR_CSP_BLOCKED;
  }

  /** Converts Chromium net error codes into actionable user-facing messages. */
  static String describeLoadError(int errorCode, String description) {
    if (errorCode == ERR_INTERNET_DISCONNECTED) {
      return "设备当前未连接网络，请检查网络后刷新重试";
    }
    if (errorCode == ERR_NAME_NOT_RESOLVED) {
      return "无法解析该网站域名，请检查网址或当前代理线路";
    }
    if (errorCode == ERR_CONNECTION_TIMED_OUT || errorCode == ERR_TIMED_OUT) {
      return "连接超时，可切换更快节点或点击刷新重试";
    }
    if (errorCode == ERR_PROXY_CONNECTION_FAILED
        || errorCode == ERR_TUNNEL_CONNECTION_FAILED
        || errorCode == ERR_ADDRESS_INVALID
        || errorCode == ERR_ADDRESS_UNREACHABLE) {
      return "当前代理线路连接异常，请切换节点或检查网络配置";
    }
    if (errorCode == ERR_CONNECTION_REFUSED
        || errorCode == ERR_CONNECTION_RESET
        || errorCode == ERR_CONNECTION_CLOSED
        || errorCode == ERR_CONNECTION_FAILED) {
      return "目标站点中断或拒绝连接，可切换节点或刷新重试";
    }
    if (errorCode == ERR_SSL_PROTOCOL_ERROR
        || errorCode == ERR_SSL_VERSION_OR_CIPHER_MISMATCH
        || (errorCode <= -200 && errorCode >= -219)) {
      return "网站安全连接握手失败，请检查系统时间或代理线路";
    }
    if (errorCode == ERR_TOO_MANY_REDIRECTS) {
      return "网页重定向次数过多，可清除站点 Cookie 后重试";
    }
    if (description != null) {
      String upper = description.toUpperCase(java.util.Locale.ROOT);
      if (upper.contains("PROXY") || upper.contains("TUNNEL")) {
        return "当前代理线路连接异常，请切换节点或检查网络配置";
      }
      if (upper.contains("TIMED_OUT") || upper.contains("TIMEOUT")) {
        return "连接超时，可切换更快节点或点击刷新重试";
      }
    }
    return "网页暂时无法打开，检查网络后可刷新重试";
  }
}
