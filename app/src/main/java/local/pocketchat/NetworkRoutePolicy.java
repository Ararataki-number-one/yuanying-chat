package local.pocketchat;

import java.net.URI;
import java.util.Locale;

/**
 * Pure-Java zero-dependency network subscription URL and exit-mode routing policy.
 * Supports both HTTPS and plaintext HTTP Clash/Mihomo subscriptions (including IP:port),
 * and governs single-hop entry-only vs pinned fixed-exit verification semantics.
 */
final class NetworkRoutePolicy {
  private NetworkRoutePolicy() {}

  static final int MAX_SUBSCRIPTION_URL_LENGTH = 8192;
  static final String EXIT_SOURCE_NONE = "none";
  static final String EXIT_SOURCE_MANUAL = "manual";
  static final String EXIT_SOURCE_SUBSCRIPTION = "subscription";

  /** Returns true if exitSource explicitly configures single-hop entry-only routing (no fixed exit). */
  static boolean isEntryOnlyExit(String exitSource) {
    return EXIT_SOURCE_NONE.equals(exitSource);
  }

  /** Fixed exits (manual, subscribed, or legacy empty exitSource) keep strict IP baseline pinning. */
  static boolean requiresFixedExitPinning(String exitSource) {
    return !isEntryOnlyExit(exitSource);
  }

  /**
   * Determines whether an observed exit IP change must trigger ExitMismatch and block recovery.
   * Entry-only mode legitimately changes exit IP when switching entry nodes or when nodes rotate,
   * whereas manual/subscription fixed-exit mode retains strict baseline IP pinning.
   */
  static boolean shouldRejectExitIpChange(
      String exitSource,
      String baselineFingerprint,
      String currentFingerprint,
      String baselineIp,
      String observedIp) {
    if (!requiresFixedExitPinning(exitSource)) return false;
    if (baselineFingerprint == null || currentFingerprint == null || currentFingerprint.isEmpty()) return false;
    if (!currentFingerprint.equals(baselineFingerprint)) return false;
    if (baselineIp == null || baselineIp.isEmpty() || observedIp == null) return false;
    return !observedIp.equals(baselineIp);
  }

  /**
   * Stable non-empty fingerprint for entry-only routes, scoped to the selected entry subscription
   * so quality/DNS caches isolate cleanly across subscriptions while remaining stable across entry switches.
   */
  static String entryOnlyExitIdentity(String subscriptionUrl, String entrySubscriptionId) {
    String id = entrySubscriptionId == null ? "" : entrySubscriptionId.trim();
    String key = !id.isEmpty() ? id : (subscriptionUrl == null ? "" : subscriptionUrl.trim());
    return Sha256.hash("entry-only|" + key);
  }

  /** Returns true when raw text looks like a pasted single-line HTTP or HTTPS subscription URL. */
  static boolean isSubscriptionUrlCandidate(String raw) {
    if (raw == null) return false;
    String s = raw.trim();
    if (s.isEmpty() || s.length() > MAX_SUBSCRIPTION_URL_LENGTH) return false;
    boolean hasScheme =
        s.regionMatches(true, 0, "https://", 0, 8) || s.regionMatches(true, 0, "http://", 0, 7);
    if (!hasScheme) return false;
    return !containsControlOrWhitespace(s);
  }

  /**
   * Validates and normalizes an HTTP/HTTPS subscription URL (lowercasing scheme only so path/query
   * tokens remain byte-for-byte intact). Returns empty string when invalid.
   */
  static String normalizeSubscriptionUrl(String raw) {
    if (raw == null) return "";
    String s = raw.trim();
    if (s.isEmpty() || s.length() > MAX_SUBSCRIPTION_URL_LENGTH) return "";
    if (containsControlOrWhitespace(s)) return "";
    final URI uri;
    try {
      uri = new URI(s);
    } catch (Exception invalid) {
      return "";
    }
    String scheme = uri.getScheme();
    if (scheme == null) return "";
    String lowerScheme = scheme.toLowerCase(Locale.ROOT);
    if (!"https".equals(lowerScheme) && !"http".equals(lowerScheme)) return "";
    if (uri.getRawUserInfo() != null || uri.getUserInfo() != null) return "";
    String host = uri.getHost();
    if (host == null || host.isEmpty()) return "";
    String rawAuthority = uri.getRawAuthority();
    if (rawAuthority == null || rawAuthority.isEmpty() || rawAuthority.indexOf('@') >= 0) return "";
    if (!validAuthorityPort(rawAuthority, uri.getPort())) return "";
    if (!scheme.equals(lowerScheme)) {
      return lowerScheme + s.substring(scheme.length());
    }
    return s;
  }

  static boolean isValidSubscriptionUrl(String raw) {
    return !normalizeSubscriptionUrl(raw).isEmpty();
  }

  /**
   * Derives a friendly display name for a bare pasted subscription URL
   * (e.g. "tokyo-nodes" from ".../tokyo-nodes.yaml", falling back to host or "入口订阅").
   */
  static String defaultSubscriptionName(String url) {
    String normalized = normalizeSubscriptionUrl(url);
    if (normalized.isEmpty()) return "入口订阅";
    try {
      URI uri = new URI(normalized);
      String path = uri.getPath();
      if (path != null && !path.isEmpty()) {
        int slash = path.lastIndexOf('/');
        String last = slash >= 0 ? path.substring(slash + 1) : path;
        String lower = last.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".yaml") || lower.endsWith(".yml") || lower.endsWith(".conf") || lower.endsWith(".txt")) {
          int dot = last.lastIndexOf('.');
          String stem = dot > 0 ? last.substring(0, dot).trim() : "";
          if (!stem.isEmpty() && stem.length() <= 48 && !stem.matches("[0-9a-fA-F]{24,}")) {
            return stem;
          }
        }
      }
      String host = uri.getHost();
      if (host != null && !host.isEmpty() && host.length() <= 64) {
        return host;
      }
    } catch (Exception ignored) {
    }
    return "入口订阅";
  }

  private static boolean containsControlOrWhitespace(String s) {
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (c <= 0x20 || c == 0x7f || Character.isWhitespace(c) || Character.isISOControl(c)) {
        return true;
      }
    }
    return false;
  }

  private static boolean validAuthorityPort(String rawAuthority, int parsedPort) {
    int portColon;
    if (rawAuthority.startsWith("[")) {
      int close = rawAuthority.indexOf(']');
      if (close < 0) return false;
      if (close == rawAuthority.length() - 1) return parsedPort == -1;
      if (rawAuthority.charAt(close + 1) != ':') return false;
      portColon = close + 1;
    } else {
      portColon = rawAuthority.lastIndexOf(':');
      if (portColon < 0) return parsedPort == -1;
    }
    String portStr = rawAuthority.substring(portColon + 1);
    if (portStr.isEmpty() || portStr.length() > 5) return false;
    for (int i = 0; i < portStr.length(); i++) {
      char c = portStr.charAt(i);
      if (c < '0' || c > '9') return false;
    }
    int port = Integer.parseInt(portStr);
    return port >= 1 && port <= 65535 && parsedPort == port;
  }
}
