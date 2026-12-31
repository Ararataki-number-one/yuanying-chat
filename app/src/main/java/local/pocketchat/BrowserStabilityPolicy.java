package local.pocketchat;

/** Pure-JVM browser stability, viewport coalescing, error classification, and renderer crash-recovery policy. */
final class BrowserStabilityPolicy {
  static final long CRASH_RECOVERY_WINDOW_MS = 15_000L;
  static final int MAX_AUTO_RECOVERIES_IN_WINDOW = 2;
  static final long EVIDENCE_CACHE_TTL_MS = 400L;
  static final long VIEWPORT_RESIZE_DEBOUNCE_MS = 48L;
  static final long BACKGROUND_HIBERNATION_DELAY_MS = 6_000L;
  static final long CRASH_RECOVERY_DELAY_MS = 180L;
  static final long OOM_RECOVERY_DELAY_MS = 280L;
  static final long PROXY_ERROR_COOLDOWN_MS = 8_000L;
  static final long PDF_EXPORT_TIMEOUT_MS = 30_000L;
  static final int QR_GALLERY_MAX_EDGE_PX = 1280;
  private static final long[] ROUTE_RECONNECT_BACKOFF_MS = {800L, 2000L, 4000L};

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

  /** Canonical signature used to coalesce redundant desktop viewport / zoom updates. */
  static String viewportSignature(boolean desktop, int widthPx, int heightPx, String profileId, String origin) {
    if (!desktop) return "mobile";
    String p = profileId == null ? "" : profileId.trim();
    String o = origin == null ? "" : origin.trim();
    return "desktop|" + widthPx + "x" + heightPx + "|" + p + "|" + o;
  }

  /**
   * Computes the native Chromium browser zoom factor for Desktop mode on a narrow phone surface
   * without using DevTools Emulation.setDeviceMetricsOverride(scale < 1), whose ScreenMetricsEmulator
   * breaks Viz kHitTestAsk / InputTargetClient::FrameSinkIdAt routing into cross-origin OOPIFs
   * (such as Antigravity Remote Control overlapped by the fixed OneGoogleBar avatar).
   */
  static double desktopZoomFactor(float surfaceDipWidth, int targetDesktopWidth, float pageZoom) {
    float dipW = (Float.isFinite(surfaceDipWidth) && surfaceDipWidth > 120f) ? surfaceDipWidth : 390f;
    int minDesktopW = targetDesktopWidth >= 640 ? targetDesktopWidth : 1080;
    int targetW = Math.max(minDesktopW, Math.round(dipW));
    double baseScale = Math.min(1.0, dipW / (double) targetW);
    double safeZoom = (Float.isFinite(pageZoom) && pageZoom > 0f)
        ? Math.max(0.50, Math.min(2.50, pageZoom))
        : 1.0;
    return Math.max(0.25, Math.min(5.0, baseScale * safeZoom));
  }

  /** Converts a positive browser zoom factor (0.25..5.0) to Chromium's log1.2 zoom level. */
  static double zoomFactorToCefriumLevel(double zoomFactor) {
    double safe = Double.isFinite(zoomFactor) ? Math.max(0.25, Math.min(5.0, zoomFactor)) : 1.0;
    return Math.log(safe) / Math.log(1.2);
  }

  /**
   * Returns true when Chromium's per-host zoom level must be re-applied (including resetting to 100% / 0.0
   * on host changes so Chromium's persisted per_host_zoom_levels never leaves a previously zoomed site stuck).
   */
  static boolean shouldApplyPageZoom(float appliedZoom, float targetZoom, String lastZoomHost, String currentHost) {
    if (Float.isNaN(appliedZoom) || Math.abs(appliedZoom - targetZoom) > 0.001f) return true;
    String cur = currentHost == null ? "" : currentHost.trim().toLowerCase(java.util.Locale.ROOT);
    String prev = lastZoomHost == null ? "" : lastZoomHost.trim().toLowerCase(java.util.Locale.ROOT);
    return !cur.isEmpty() && !cur.equals(prev);
  }

  /**
   * Returns true when desktop Emulation.setDeviceMetricsOverride must be sent, ensuring cross-origin /
   * COOP RenderFrameHost commits always re-confirm metrics instead of relying on pre-commit onLoadStart state.
   */
  static boolean shouldSyncDesktopMetrics(
      boolean applied,
      boolean dimsChanged,
      boolean originChanged,
      boolean signatureChanged,
      boolean documentCommitted,
      String committedOrigin,
      String lastDesktopOrigin) {
    if (!applied || dimsChanged || originChanged || signatureChanged) return true;
    if (!documentCommitted) return false;
    String cur = committedOrigin == null ? "" : committedOrigin.trim();
    String prev = lastDesktopOrigin == null ? "" : lastDesktopOrigin.trim();
    return !cur.isEmpty() && !cur.equals(prev);
  }

  /** Validates a visualViewport.scale reading before locking mobile page scale during IME typing. */
  static double sanitizeMobileImeScale(double scale) {
    if (Double.isNaN(scale) || Double.isInfinite(scale) || scale < 0.25 || scale > 4.0) {
      return Double.NaN;
    }
    return Math.rint(scale * 10000.0) / 10000.0;
  }

  /** Returns true when mobile IME typing scale stabilization should be active. */
  static boolean shouldLockMobileImeScale(boolean desktop, boolean googleAuthCompatActive, boolean keyboardVisible, double scale) {
    return !desktop && !googleAuthCompatActive && keyboardVisible && !Double.isNaN(sanitizeMobileImeScale(scale));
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

  /**
   * Returns true when two HTTP(S) URLs share the exact same scheme, lowercase host, and effective port.
   * Used to avoid tearing down fingerprint bindings or cancelling file uploads on SPA pushState/hash changes.
   */
  static boolean sameOrigin(String firstUrl, String secondUrl) {
    String a = originKey(firstUrl);
    String b = originKey(secondUrl);
    return !a.isEmpty() && a.equals(b);
  }

  private static String originKey(String url) {
    if (url == null) return "";
    int sep = url.indexOf("://");
    if (sep <= 0) return "";
    String scheme = url.substring(0, sep).toLowerCase(java.util.Locale.ROOT);
    if (!"http".equals(scheme) && !"https".equals(scheme)) return "";
    int start = sep + 3;
    int end = url.length();
    for (int i = start; i < url.length(); i++) {
      char c = url.charAt(i);
      if (c == '/' || c == '?' || c == '#') { end = i; break; }
    }
    if (end <= start) return "";
    String authority = url.substring(start, end).toLowerCase(java.util.Locale.ROOT);
    int at = authority.lastIndexOf('@');
    if (at >= 0) authority = authority.substring(at + 1);
    if (authority.isEmpty()) return "";
    String host = authority;
    int port = "https".equals(scheme) ? 443 : 80;
    if (authority.startsWith("[")) {
      int close = authority.indexOf(']');
      if (close <= 1) return "";
      host = authority.substring(0, close + 1);
      if (close + 1 < authority.length() && authority.charAt(close + 1) == ':') {
        try { port = Integer.parseInt(authority.substring(close + 2)); } catch (NumberFormatException bad) { return ""; }
      }
    } else {
      int colon = authority.lastIndexOf(':');
      if (colon > 0) {
        host = authority.substring(0, colon);
        try { port = Integer.parseInt(authority.substring(colon + 1)); } catch (NumberFormatException bad) { return ""; }
      }
    }
    return scheme + "://" + host + ":" + port;
  }

  /** Bounded backoff delay (ms) for automatic transient route recovery, or -1 when retries are exhausted. */
  static long routeReconnectDelayMs(int attempt) {
    if (attempt < 0 || attempt >= ROUTE_RECONNECT_BACKOFF_MS.length) return -1L;
    return ROUTE_RECONNECT_BACKOFF_MS[attempt];
  }

  /**
   * Returns true when rendered tabs should stay intact on screen (with IO traffic fail-closed blocked)
   * across a transient network/proxy interruption instead of wiping WebContents and losing user drafts.
   */
  static boolean shouldPreserveTabsOnRouteLoss(boolean createdSurface, boolean closingBrowser, boolean hasLiveTabs, boolean configChanged) {
    return createdSurface && !closingBrowser && hasLiveTabs && !configChanged;
  }

  /** Delay before recreating a terminated foreground renderer; OOM waits slightly longer for OS RSS reclaim. */
  static long crashRecoveryDelayMs(boolean oom) {
    return oom ? OOM_RECOVERY_DELAY_MS : CRASH_RECOVERY_DELAY_MS;
  }

  /** Hot-tab ceiling immediately after a renderer crash: OOM trims background tabs down to 1 before reload. */
  static int maxHotTabsAfterCrash(boolean oom) {
    return oom ? 1 : TabHibernationPolicy.MAX_HOT_TABS;
  }

  /** Returns true when a foreground renderer hang notice should be shown or updated. */
  static boolean shouldFlagUnresponsive(boolean isSelectedTab, boolean foreground, boolean alreadyFlagged) {
    return isSelectedTab && foreground && !alreadyFlagged;
  }

  /** Returns true for Chromium network errors that point specifically to a broken/restarted proxy tunnel. */
  static boolean isProxyRouteError(int errorCode) {
    return errorCode == ERR_PROXY_CONNECTION_FAILED || errorCode == ERR_TUNNEL_CONNECTION_FAILED;
  }

  /** Throttles proxy-error recovery probes so burst sub-resource failures trigger at most one check per window. */
  static boolean shouldTriggerProxyRecovery(long lastAttemptMono, long nowMono, boolean isDirect) {
    if (isDirect) return false;
    return lastAttemptMono <= 0L || nowMono < lastAttemptMono || (nowMono - lastAttemptMono) >= PROXY_ERROR_COOLDOWN_MS;
  }

  /** Wraps a monotonic Activity request counter cleanly inside [first, last] so long sessions never exhaust codes. */
  static int nextRequestCode(int rawSequence, int first, int last) {
    if (last < first) return first;
    int span = (last - first) + 1;
    return first + Math.floorMod(rawSequence - first, span);
  }

  /** Deduplicates redundant CefriumBrowser.onResume() transitions (which unmute/resume media and toggle visibility). */
  static boolean shouldResumeSurface(boolean currentlyResumed, boolean foreground) {
    return foreground && !currentlyResumed;
  }

  /** Deduplicates redundant CefriumBrowser.onPause() transitions. */
  static boolean shouldPauseSurface(boolean currentlyResumed, boolean foreground) {
    return !foreground && currentlyResumed;
  }

  /** Returns true when an in-flight PDF print callback has exceeded its safety timeout. */
  static boolean isPdfExportTimedOut(boolean exporting, long startedMono, long nowMono) {
    return exporting && startedMono > 0L && nowMono >= startedMono && (nowMono - startedMono) >= PDF_EXPORT_TIMEOUT_MS;
  }

  /** Computes a power-of-2 BitmapFactory inSampleSize capping the decoded gallery image longest edge at <= maxEdgePx. */
  static int galleryDecodeSampleSize(int width, int height, int maxEdgePx) {
    if (width <= 0 || height <= 0 || maxEdgePx <= 0) return 1;
    int maxDim = Math.max(width, height);
    int sample = 1;
    while (maxDim / sample > maxEdgePx && sample < 1024) {
      sample *= 2;
    }
    return sample;
  }

  /** Returns true when Process-level trim memory should reap zero-frame idle Chromium renderer processes. */
  static boolean shouldReapRenderersOnAppTrim(int trimLevel) {
    return trimLevel == 10 || trimLevel == 15 || trimLevel >= 20;
  }

  /** Upper bound for decoded map tiles, charged by allocation bytes. */
  static int mapTileBudget(long heapBytes) {
    return (int) Math.max(4L << 20, Math.min(12L << 20, heapBytes / 24));
  }

  /** Background owners can evict the extra surface and overview cache under pressure. */
  static int effectiveTrim(int level, boolean foreground) {
    if (!foreground && level >= 10 && level < 40) return 40;
    return level;
  }

  /** Ignores trailing <100% progress ticks emitted after Chromium already reported loading finished. */
  static boolean shouldAcceptProgressUpdate(boolean tabLoading, int progressValue) {
    return tabLoading || progressValue >= 100;
  }

  /** Rebuilds the address bar SpannableString whenever the URL text changes OR light/dark theme flips. */
  static boolean shouldRestyleAddressBar(boolean displayChanged, boolean themeChanged) {
    return displayChanged || themeChanged;
  }
}
