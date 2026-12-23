package local.pocketchat;

import java.util.*;

/**
 * Local Rust and Java third-party ad & tracker blocker for the Chromium IO hot path.
 * Never blocks main-frame navigations, first-party requests, or user-whitelisted top-level sites.
 */
final class BrowserTrackerBlocker {
  private BrowserTrackerBlocker() {}
  static final int MAX_WHITELIST_HOSTS = 1024;

  private static final Set<String> BLOCKED_DOMAINS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
      // Major third-party ad networks & SSPs/DSPs
      "doubleclick.net", "googlesyndication.com", "googleadservices.com", "adservice.google.com",
      "taboola.com", "outbrain.com", "criteo.com", "criteo.net", "amazon-adsystem.com",
      "adnxs.com", "pubmatic.com", "rubiconproject.com", "openx.net", "casalemedia.com",
      "moatads.com", "adsrvr.org", "adroll.com", "advertising.com", "smartadserver.com",
      "yieldmo.com", "sharethrough.com", "triplelift.com", "indexww.com", "33across.com",
      "bidswitch.net", "media.net", "revcontent.com", "mgid.com", "popads.net",
      "propellerads.com", "exoclick.com", "zedo.com", "adcolony.com", "unityads.unity3d.com",
      "applovin.com", "vungle.com", "inmobi.com", "mopub.com", "ads.yahoo.com",
      "ads.linkedin.com", "px.ads.linkedin.com", "ads-twitter.com", "ads.tiktok.com",
      "bat.bing.com", "adform.net", "serving-sys.com", "flashtalking.com", "innovid.com",
      "celtra.com", "bidr.io", "turn.com", "mathtag.com", "crwdcntrl.net", "tapad.com",
      "liadm.com", "eyeota.net", "agkn.com", "rlcdn.com", "bluekai.com", "krxd.net", "exelator.com",
      "pos.baidu.com", "cpro.baidu.com", "eclick.baidu.com", "tanx.com", "gdt.qq.com", "e.qq.com",
      // Pure analytics, tracking beacons & session replay recorders
      "google-analytics.com", "googletagmanager.com", "scorecardresearch.com", "quantserve.com",
      "comscore.com", "imrworldwide.com", "hotjar.com", "hotjar.io", "clarity.ms",
      "fullstory.com", "logrocket.com", "mouseflow.com", "crazyegg.com", "luckyorange.com",
      "heap.io", "heapanalytics.com", "mixpanel.com", "amplitude.com", "segment.io",
      "chartbeat.com", "chartbeat.net", "parsely.com", "demdex.net", "omtrdc.net", "2o7.net",
      "branch.io", "appsflyer.com", "adjust.com", "kochava.com", "flurry.com",
      "umeng.com", "cnzz.com", "hm.baidu.com", "mmstat.com", "analytics.tiktok.com",
      "analytics.twitter.com", "newrelic.com", "nr-data.net", "bugsnag.com", "optimizely.com"
  )));

  private static final java.util.concurrent.atomic.AtomicLong RUST_HITS = new java.util.concurrent.atomic.AtomicLong();

  static long rustHitCount() { return RUST_HITS.get(); }

  static int ruleCount() {
    return BLOCKED_DOMAINS.size();
  }

  /** Fast allocation-light host extraction from http(s)/ws(s) URLs. */
  static String extractHost(String url) {
    if (url == null || url.isEmpty()) return "";
    int scheme = url.indexOf("://");
    int start = scheme >= 0 ? scheme + 3 : 0;
    int len = url.length();
    if (start >= len) return "";
    int end = len;
    for (int i = start; i < len; i++) {
      char c = url.charAt(i);
      if (c == '/' || c == '?' || c == '#') { end = i; break; }
    }
    int at = url.lastIndexOf('@', end - 1);
    if (at >= start) start = at + 1;
    if (start >= end) return "";
    if (url.charAt(start) == '[') return ""; // IPv6 literal never matches domain rules
    int colon = url.indexOf(':', start);
    if (colon >= start && colon < end) end = colon;
    while (end > start && url.charAt(end - 1) == '.') end--;
    if (start >= end) return "";
    return url.substring(start, end).toLowerCase(Locale.ROOT);
  }

  /** Normalizes a host for per-site whitelist storage (lowercased, stripping leading www.). */
  static String normalizeSiteHost(String hostOrUrl) {
    if (hostOrUrl == null) return "";
    String trimmed = hostOrUrl.trim();
    if (trimmed.isEmpty()) return "";
    String host = trimmed.contains("://") ? extractHost(trimmed) : trimmed.toLowerCase(Locale.ROOT);
    while (host.endsWith(".")) host = host.substring(0, host.length() - 1);
    if (host.startsWith("www.") && host.length() > 4) host = host.substring(4);
    if (host.isEmpty() || host.length() > 253 || host.indexOf('.') < 0) return "";
    for (int i = 0; i < host.length(); i++) {
      char c = host.charAt(i);
      boolean ok = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '.' || c == '-';
      if (!ok) return "";
    }
    return host;
  }

  static boolean isWhitelisted(String siteHostOrUrl, Set<String> whitelistedSites) {
    if (whitelistedSites == null || whitelistedSites.isEmpty()) return false;
    String norm = normalizeSiteHost(siteHostOrUrl);
    if (norm.isEmpty()) return false;
    if (whitelistedSites.contains(norm)) return true;
    int dot = norm.indexOf('.');
    while (dot > 0 && dot < norm.length() - 1) {
      String suffix = norm.substring(dot + 1);
      if (suffix.indexOf('.') < 0) break;
      if (whitelistedSites.contains(suffix)) return true;
      dot = norm.indexOf('.', dot + 1);
    }
    return false;
  }

  static boolean matchesBlockedDomain(String host) {
    if (host == null || host.isEmpty()) return false;
    if (BLOCKED_DOMAINS.contains(host)) return true;
    int dot = host.indexOf('.');
    while (dot > 0 && dot < host.length() - 1) {
      String suffix = host.substring(dot + 1);
      if (BLOCKED_DOMAINS.contains(suffix)) return true;
      if (suffix.indexOf('.') < 0) break;
      dot = host.indexOf('.', dot + 1);
    }
    return false;
  }

  /** Approximate eTLD+1 comparison so first-party sub-resources are never blocked. */
  static boolean sameSite(String hostA, String hostB) {
    if (hostA == null || hostB == null || hostA.isEmpty() || hostB.isEmpty()) return false;
    if (hostA.equals(hostB)) return true;
    String baseA = baseDomain(hostA), baseB = baseDomain(hostB);
    return !baseA.isEmpty() && baseA.equals(baseB);
  }

  private static String baseDomain(String host) {
    int lastDot = host.lastIndexOf('.');
    if (lastDot <= 0) return host;
    int prevDot = host.lastIndexOf('.', lastDot - 1);
    if (prevDot < 0) return host;
    String tld = host.substring(lastDot + 1);
    String sld = host.substring(prevDot + 1, lastDot);
    // Handle common 2-label public suffixes (.co.uk, .com.cn, .ne.jp, etc.)
    if (tld.length() == 2 && (sld.equals("co") || sld.equals("com") || sld.equals("org") || sld.equals("net") || sld.equals("gov") || sld.equals("edu") || sld.equals("ne") || sld.equals("or"))) {
      int prev2 = host.lastIndexOf('.', prevDot - 1);
      return prev2 < 0 ? host : host.substring(prev2 + 1);
    }
    return host.substring(prevDot + 1);
  }

  /**
   * Decides whether a sub-resource request should be blocked by the lightweight ad/tracker blocker.
   * Safe for high-frequency calls on Chromium's IO thread.
   */
  static boolean shouldBlock(boolean enabled, String requestUrl, String pageUrl, boolean isMainFrame, Set<String> whitelistedSites) {
    if (!enabled || isMainFrame) return false;
    String reqHost = extractHost(requestUrl);
    if (reqHost.isEmpty()) return false;
    String pageHost = extractHost(pageUrl);
    if (!pageHost.isEmpty()) {
      if (isWhitelisted(pageHost, whitelistedSites)) return false;
      if (sameSite(reqHost, pageHost)) return false;
    }
    if (PocketRustCore.isNativeActive() && requestUrl.length() <= 16384) {
      org.json.JSONObject match = PocketRustCore.checkAdblockUrl(requestUrl);
      if (match != null && match.optBoolean("blocked")) {
        RUST_HITS.incrementAndGet();
        return true;
      }
    }
    return matchesBlockedDomain(reqHost);
  }

  static Set<String> parseWhitelist(String raw) {
    if (raw == null || raw.isEmpty()) return Collections.emptySet();
    LinkedHashSet<String> out = new LinkedHashSet<>();
    for (String line : raw.split("[\\r\\n,;]+")) {
      String norm = normalizeSiteHost(line);
      if (!norm.isEmpty()) {
        out.add(norm);
        if (out.size() >= MAX_WHITELIST_HOSTS) break;
      }
    }
    return out.isEmpty() ? Collections.emptySet() : Collections.unmodifiableSet(out);
  }

  static String serializeWhitelist(Set<String> hosts) {
    if (hosts == null || hosts.isEmpty()) return "";
    StringBuilder sb = new StringBuilder();
    int count = 0;
    for (String h : hosts) {
      String norm = normalizeSiteHost(h);
      if (norm.isEmpty()) continue;
      if (sb.length() > 0) sb.append('\n');
      sb.append(norm);
      if (++count >= MAX_WHITELIST_HOSTS) break;
    }
    return sb.toString();
  }
}
