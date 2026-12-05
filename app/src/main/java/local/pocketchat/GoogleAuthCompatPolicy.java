package local.pocketchat;

import java.net.URI;
import java.util.Locale;

/**
 * Pure-Java policy identifying Google Sign-In / OAuth attestation origins where embedded Chromium
 * must present authentic native Android Chrome signals with zero JS prototype tampering.
 */
final class GoogleAuthCompatPolicy {
  private GoogleAuthCompatPolicy() {}

  /** Returns true if host belongs to Google's sign-in / OAuth / BotGuard attestation surface. */
  static boolean isGoogleAuthHost(String host) {
    if (host == null || host.isEmpty()) return false;
    String h = host.trim().toLowerCase(Locale.ROOT);
    while (h.endsWith(".")) h = h.substring(0, h.length() - 1);
    if (h.isEmpty()) return false;
    if ("accounts.google.com".equals(h)
        || "accounts.youtube.com".equals(h)
        || "gds.google.com".equals(h)
        || "myaccount.google.com".equals(h)
        || "ogs.google.com".equals(h)
        || h.endsWith(".accounts.google.com")) {
      return true;
    }
    // Country-code Google Accounts hosts (e.g. accounts.google.de, accounts.google.co.jp, accounts.google.com.hk)
    if (h.startsWith("accounts.google.")) {
      String suffix = h.substring("accounts.google.".length());
      if ("cat".equals(suffix)) return true;
      if (suffix.length() == 2 && isLowerAscii(suffix.charAt(0)) && isLowerAscii(suffix.charAt(1))) {
        return true;
      }
      if ((suffix.startsWith("co.") || suffix.startsWith("com."))
          && suffix.indexOf('.', suffix.indexOf('.') + 1) < 0) {
        String cc = suffix.substring(suffix.indexOf('.') + 1);
        return cc.length() == 2 && isLowerAscii(cc.charAt(0)) && isLowerAscii(cc.charAt(1));
      }
    }
    return false;
  }

  private static boolean isLowerAscii(char c) {
    return c >= 'a' && c <= 'z';
  }

  /** Returns true if the URL targets a Google Sign-In / OAuth attestation host. */
  static boolean isGoogleAuthUrl(String url) {
    if (url == null || url.isEmpty()) return false;
    try {
      String host = URI.create(url).getHost();
      if (host != null && !host.isEmpty()) return isGoogleAuthHost(host);
    } catch (RuntimeException ignored) {}
    return isGoogleAuthHost(BrowserTrackerBlocker.extractHost(url));
  }

  enum NavigationTransition {
    NONE,
    DEFER_RELOAD_GET,
    DEFER_IN_PLACE
  }

  /**
   * Plans how BrowserActivity should cross a Google Auth identity boundary from Chromium's
   * synchronous NavigationThrottle (onBeforeNavigate) without calling setUserAgentOverride
   * re-entrantly inside the throttle callback (which triggers a native SIGTRAP in libcef.so).
   */
  static NavigationTransition planBeforeNavigateTransition(
      boolean currentActive, String url, String method, boolean isMainFrame) {
    if (!isMainFrame || url == null || url.isEmpty()) return NavigationTransition.NONE;
    boolean want = isGoogleAuthUrl(url);
    if (want == currentActive) return NavigationTransition.NONE;
    String normalizedMethod = method == null ? "" : method.trim();
    if (normalizedMethod.isEmpty() || "GET".equalsIgnoreCase(normalizedMethod)) {
      return NavigationTransition.DEFER_RELOAD_GET;
    }
    return NavigationTransition.DEFER_IN_PLACE;
  }

  /** Authentic reduced Android Chrome User-Agent matching the bundled Chromium version. */
  static String nativeAndroidChromeUserAgent(String chromiumVersion) {
    String ver = (chromiumVersion == null || chromiumVersion.trim().isEmpty())
        ? "158.0.8127.18" : chromiumVersion.trim();
    return "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/"
        + ver + " Mobile Safari/537.36";
  }
}
