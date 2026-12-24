package local.pocketchat;

import java.net.URI;
import java.util.*;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Per-environment DNS/DoH protection policy, custom DoH URL validator,
 * and live DNS leak detector verdict engine (supports bash.ws/dnsleak JSON & edns.ip-api.com JSON).
 */
final class DnsProtectionPolicy {
  private DnsProtectionPolicy() {}

  static final String MODE_AUTO = "auto";
  static final String MODE_CLOUDFLARE = "cloudflare";
  static final String MODE_GOOGLE = "google";
  static final String MODE_QUAD9 = "quad9";
  static final String MODE_CUSTOM = "custom";

  static final String DOH_CLOUDFLARE = "https://cloudflare-dns.com/dns-query";
  static final String DOH_GOOGLE = "https://dns.google/dns-query";
  static final String DOH_QUAD9 = "https://dns.quad9.net/dns-query";

  static final String VERDICT_SAFE = "safe";
  static final String VERDICT_WARN = "warn";
  static final String VERDICT_LEAK = "leak";
  static final String VERDICT_EMPTY = "empty";

  static final class Resolver {
    final String ip;
    final String countryCode;
    final String countryName;
    final String asn;

    Resolver(String ip, String countryCode, String countryName, String asn) {
      this.ip = ip == null ? "" : ip.trim();
      this.countryCode = countryCode == null ? "" : countryCode.trim().toUpperCase(Locale.ROOT);
      this.countryName = countryName == null ? "" : countryName.trim();
      this.asn = asn == null ? "" : asn.trim();
    }
  }

  static final class LeakReport {
    final String verdict;
    final String headline;
    final String detail;
    final List<Resolver> resolvers;
    final String observedExitIp;
    final String observedExitCountry;
    final int dohLatencyMs;
    final String activeDohUrl;
    final boolean forceRemoteProxyDns;

    LeakReport(String verdict, String headline, String detail, List<Resolver> resolvers,
               String observedExitIp, String observedExitCountry,
               int dohLatencyMs, String activeDohUrl, boolean forceRemoteProxyDns) {
      this.verdict = verdict;
      this.headline = headline;
      this.detail = detail;
      this.resolvers = Collections.unmodifiableList(new ArrayList<>(resolvers));
      this.observedExitIp = observedExitIp == null ? "" : observedExitIp;
      this.observedExitCountry = observedExitCountry == null ? "" : observedExitCountry;
      this.dohLatencyMs = dohLatencyMs;
      this.activeDohUrl = activeDohUrl == null ? "" : activeDohUrl;
      this.forceRemoteProxyDns = forceRemoteProxyDns;
    }

    String toSanitizedText() {
      StringBuilder sb = new StringBuilder();
      sb.append("PocketChat DNS 防泄漏检测报告\n");
      sb.append("结论：").append(headline).append('\n');
      sb.append("说明：").append(detail).append('\n');
      sb.append("远端代理解析：").append(forceRemoteProxyDns ? "已强制 (#FixedExit)" : "未强制").append('\n');
      if (!activeDohUrl.isEmpty()) {
        sb.append("加密 DoH：").append(activeDohUrl);
        if (dohLatencyMs > 0) sb.append(" (").append(dohLatencyMs).append("ms)");
        sb.append('\n');
      }
      if (!observedExitCountry.isEmpty()) {
        sb.append("当前出口地区：").append(observedExitCountry).append('\n');
      }
      sb.append("探测到解析节点数：").append(resolvers.size()).append('\n');
      for (int i = 0; i < resolvers.size(); i++) {
        Resolver r = resolvers.get(i);
        sb.append("  ").append(i + 1).append(". ")
            .append(r.countryName.isEmpty() ? (r.countryCode.isEmpty() ? "未知地区" : r.countryCode) : r.countryName);
        if (!r.asn.isEmpty()) sb.append(" · ").append(r.asn);
        sb.append('\n');
      }
      return DiagnosticSanitizer.sanitize(sb.toString());
    }
  }

  static String normalizeMode(String raw) {
    if (raw == null) return MODE_AUTO;
    String s = raw.trim().toLowerCase(Locale.ROOT);
    if (MODE_CLOUDFLARE.equals(s)) return MODE_CLOUDFLARE;
    if (MODE_GOOGLE.equals(s)) return MODE_GOOGLE;
    if (MODE_QUAD9.equals(s)) return MODE_QUAD9;
    if (MODE_CUSTOM.equals(s)) return MODE_CUSTOM;
    return MODE_AUTO;
  }

  static String modeLabel(String mode) {
    String m = normalizeMode(mode);
    if (MODE_CLOUDFLARE.equals(m)) return "Cloudflare DoH";
    if (MODE_GOOGLE.equals(m)) return "Google DoH";
    if (MODE_QUAD9.equals(m)) return "Quad9 DoH";
    if (MODE_CUSTOM.equals(m)) return "自定义 DoH";
    return "自动国际 DoH";
  }

  static String modeSummary(String mode, String customUrl, boolean forceRemote) {
    String m = normalizeMode(mode);
    String base = MODE_CUSTOM.equals(m) && isValidCustomDohUrl(customUrl)
        ? ("自定义 DoH (" + extractHost(customUrl) + ")")
        : modeLabel(m);
    return base + (forceRemote ? " · 强制远端" : " · 本地直连");
  }

  /** Strict RFC-8484 DoH endpoint validator (HTTPS only, public host, no credentials/loopback/private IP). */
  static String sanitizeDohUrl(String raw) {
    if (raw == null) return "";
    String s = raw.trim();
    if (s.isEmpty() || s.length() > 256) return "";
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (c <= 0x20 || c == 0x7f || c == '#' || c == '"') return "";
    }
    try {
      URI u = new URI(s);
      if (!"https".equalsIgnoreCase(u.getScheme())) return "";
      if (u.getUserInfo() != null && !u.getUserInfo().isEmpty()) return "";
      String host = u.getHost();
      if (host == null || host.isEmpty()) return "";
      String lowerHost = host.toLowerCase(Locale.ROOT);
      if (lowerHost.equals("localhost") || lowerHost.endsWith(".local") || lowerHost.endsWith(".localhost")) return "";
      if (isLoopbackOrPrivateLiteral(lowerHost)) return "";
      if (lowerHost.indexOf('.') < 0) return "";
      int port = u.getPort();
      if (port != -1 && (port < 1 || port > 65535)) return "";
      String path = u.getRawPath();
      if (path == null || path.isEmpty() || "/".equals(path)) {
        return "https://" + lowerHost + (port > 0 ? ":" + port : "") + "/dns-query";
      }
      return s;
    } catch (Exception invalid) {
      return "";
    }
  }

  static boolean isValidCustomDohUrl(String raw) {
    return !sanitizeDohUrl(raw).isEmpty();
  }

  static String extractHost(String url) {
    try {
      URI u = new URI(url.trim());
      return u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.ROOT);
    } catch (Exception ignored) {
      return "";
    }
  }

  private static boolean isLoopbackOrPrivateLiteral(String host) {
    String h = host.startsWith("[") && host.endsWith("]") ? host.substring(1, host.length() - 1) : host;
    if (h.equals("::1") || h.startsWith("fe80:") || h.startsWith("fc") || h.startsWith("fd")) return true;
    String[] parts = h.split("\\.");
    if (parts.length != 4) return false;
    int[] oct = new int[4];
    for (int i = 0; i < 4; i++) {
      try {
        oct[i] = Integer.parseInt(parts[i]);
        if (oct[i] < 0 || oct[i] > 255) return false;
      } catch (NumberFormatException ignored) {
        return false;
      }
    }
    if (oct[0] == 127 || oct[0] == 10 || oct[0] == 0) return true;
    if (oct[0] == 169 && oct[1] == 254) return true;
    if (oct[0] == 192 && oct[1] == 168) return true;
    return oct[0] == 172 && oct[1] >= 16 && oct[1] <= 31;
  }

  /** Resolves primary & backup DoH servers for Mihomo config (appending #FixedExit when forceRemote is enabled). */
  static List<String> resolveMihomoNameservers(String mode, String customUrl, boolean forceRemote, String autoPrimary, String autoBackup) {
    String m = normalizeMode(mode);
    String primary;
    String backup;
    if (MODE_CLOUDFLARE.equals(m)) {
      primary = DOH_CLOUDFLARE;
      backup = DOH_GOOGLE;
    } else if (MODE_GOOGLE.equals(m)) {
      primary = DOH_GOOGLE;
      backup = DOH_CLOUDFLARE;
    } else if (MODE_QUAD9.equals(m)) {
      primary = DOH_QUAD9;
      backup = DOH_CLOUDFLARE;
    } else if (MODE_CUSTOM.equals(m) && isValidCustomDohUrl(customUrl)) {
      primary = sanitizeDohUrl(customUrl);
      backup = DOH_CLOUDFLARE;
    } else {
      primary = isValidCustomDohUrl(autoPrimary) ? sanitizeDohUrl(autoPrimary) : DOH_CLOUDFLARE;
      backup = isValidCustomDohUrl(autoBackup) && !primary.equals(sanitizeDohUrl(autoBackup))
          ? sanitizeDohUrl(autoBackup)
          : (DOH_CLOUDFLARE.equals(primary) ? DOH_GOOGLE : DOH_CLOUDFLARE);
    }
    String suffix = forceRemote ? "#FixedExit" : "";
    List<String> out = new ArrayList<>(2);
    out.add(primary + suffix);
    if (!backup.equals(primary)) out.add(backup + suffix);
    return out;
  }

  static String primaryDohUrl(String mode, String customUrl) {
    List<String> list = resolveMihomoNameservers(mode, customUrl, false, DOH_CLOUDFLARE, DOH_GOOGLE);
    return list.isEmpty() ? DOH_CLOUDFLARE : list.get(0);
  }

  /** Parses bash.ws /dnsleak/test/<id>?json array response into deduplicated DNS resolvers. */
  static List<Resolver> parseBashWsJson(String json) {
    if (json == null || json.trim().isEmpty()) return Collections.emptyList();
    List<Resolver> out = new ArrayList<>();
    Set<String> seen = new LinkedHashSet<>();
    // Lightweight pure-Java object scanner (avoids org.json dependency on pure-JVM host tests)
    String s = json.trim();
    int i = 0, n = s.length();
    while (i < n) {
      int objStart = s.indexOf('{', i);
      if (objStart < 0) break;
      int objEnd = findMatchingBrace(s, objStart);
      if (objEnd < 0) break;
      String obj = s.substring(objStart, objEnd + 1);
      String type = extractJsonField(obj, "type");
      if ("dns".equalsIgnoreCase(type)) {
        String ip = extractJsonField(obj, "ip");
        String cc = extractJsonField(obj, "country_code");
        String cn = extractJsonField(obj, "country_name");
        String asn = extractJsonField(obj, "asn");
        if (!ip.isEmpty() && seen.add(ip)) {
          out.add(new Resolver(ip, cc, cn, asn));
        }
      }
      i = objEnd + 1;
    }
    return out;
  }

  /** Parses fallback edns.ip-api.com/json response {"dns":{"ip":"...","geo":"Japan - Google LLC"}}. */
  static List<Resolver> parseEdnsIpApiJson(String json) {
    if (json == null || json.trim().isEmpty()) return Collections.emptyList();
    int dnsIdx = json.indexOf("\"dns\"");
    if (dnsIdx < 0) return Collections.emptyList();
    int objStart = json.indexOf('{', dnsIdx);
    if (objStart < 0) return Collections.emptyList();
    int objEnd = findMatchingBrace(json, objStart);
    if (objEnd < 0) return Collections.emptyList();
    String sub = json.substring(objStart, objEnd + 1);
    String ip = extractJsonField(sub, "ip");
    String geo = extractJsonField(sub, "geo");
    if (ip.isEmpty()) return Collections.emptyList();
    String country = geo;
    String asn = "";
    int dash = geo.indexOf(" - ");
    if (dash > 0) {
      country = geo.substring(0, dash).trim();
      asn = geo.substring(dash + 3).trim();
    }
    return Collections.singletonList(new Resolver(ip, guessCountryCode(country), country, asn));
  }

  private static int findMatchingBrace(String s, int start) {
    int depth = 0;
    boolean inStr = false, esc = false;
    for (int i = start; i < s.length(); i++) {
      char c = s.charAt(i);
      if (inStr) {
        if (esc) esc = false;
        else if (c == '\\') esc = true;
        else if (c == '"') inStr = false;
      } else {
        if (c == '"') inStr = true;
        else if (c == '{') depth++;
        else if (c == '}') {
          depth--;
          if (depth == 0) return i;
        }
      }
    }
    return -1;
  }

  private static String extractJsonField(String obj, String key) {
    String pat = "\"" + key + "\"";
    int idx = obj.indexOf(pat);
    if (idx < 0) return "";
    int colon = obj.indexOf(':', idx + pat.length());
    if (colon < 0) return "";
    int p = colon + 1;
    while (p < obj.length() && Character.isWhitespace(obj.charAt(p))) p++;
    if (p >= obj.length() || obj.charAt(p) != '"') return "";
    p++;
    StringBuilder sb = new StringBuilder();
    boolean esc = false;
    while (p < obj.length()) {
      char c = obj.charAt(p++);
      if (esc) {
        if (c == 'n') sb.append('\n');
        else if (c == 't') sb.append('\t');
        else sb.append(c);
        esc = false;
      } else if (c == '\\') {
        esc = true;
      } else if (c == '"') {
        return sb.toString();
      } else {
        sb.append(c);
      }
    }
    return "";
  }

  private static String guessCountryCode(String countryName) {
    if (countryName == null || countryName.isEmpty()) return "";
    String low = countryName.toLowerCase(Locale.ROOT);
    if (low.contains("japan")) return "JP";
    if (low.contains("united states") || low.equals("usa")) return "US";
    if (low.contains("singapore")) return "SG";
    if (low.contains("hong kong")) return "HK";
    if (low.contains("taiwan")) return "TW";
    if (low.contains("korea")) return "KR";
    if (low.contains("united kingdom") || low.contains("britain")) return "GB";
    if (low.contains("germany")) return "DE";
    if (low.contains("netherlands")) return "NL";
    if (low.contains("france")) return "FR";
    if (low.contains("canada")) return "CA";
    if (low.contains("australia")) return "AU";
    if (low.contains("china")) return "CN";
    return "";
  }

  private static boolean isTrustedGlobalAnycastDoh(Resolver r) {
    String asn = r.asn.toLowerCase(Locale.ROOT);
    return asn.contains("cloudflare") || asn.contains("google") || asn.contains("quad9")
        || asn.contains("opendns") || asn.contains("cisco") || asn.contains("nextdns")
        || asn.contains("adguard") || asn.contains("woodynet") || asn.contains("pch");
  }

  private static boolean isDomesticIspLeak(Resolver r, String exitCc) {
    if (exitCc.isEmpty() || "CN".equals(exitCc)) return false;
    if ("CN".equals(r.countryCode)) return true;
    String asn = r.asn.toLowerCase(Locale.ROOT);
    return asn.contains("chinanet") || asn.contains("china telecom") || asn.contains("china unicom")
        || asn.contains("china mobile") || asn.contains("cmnet") || asn.contains("cernet")
        || asn.contains("alibaba") || asn.contains("tencent");
  }

  /** Evaluates DNS leak risk by cross-checking observed DNS resolvers against the verified exit region. */
  static LeakReport evaluateLeak(List<Resolver> resolvers, String exitIp, String exitCountryCode,
                                 int dohLatencyMs, String activeDohUrl, boolean forceRemoteProxyDns,
                                 boolean proxyActive, boolean dohEnabled) {
    String exitCc = exitCountryCode == null ? "" : exitCountryCode.trim().toUpperCase(Locale.ROOT);
    if (resolvers == null || resolvers.isEmpty()) {
      String detail = dohLatencyMs > 0
          ? ("公共 DNS 泄露探针暂未返回节点，但当前加密 DoH（" + extractHost(activeDohUrl) + "）已连通（" + dohLatencyMs + "ms）。")
          : "暂未获取到外部 DNS 泄露探针响应，请确认当前环境线路畅通后重试。";
      return new LeakReport(VERDICT_EMPTY, "外部探针暂不可达", detail, Collections.emptyList(),
          exitIp, exitCc, dohLatencyMs, activeDohUrl, forceRemoteProxyDns);
    }

    int leakCount = 0;
    int crossRegionNonDoh = 0;
    int anycastDohCount = 0;
    JSONArray servers = new JSONArray();
    String mismatchedCountry = null;
    for (Resolver r : resolvers) {
      servers.put(r.ip);
      if (isDomesticIspLeak(r, exitCc)) {
        leakCount++;
      } else if (isTrustedGlobalAnycastDoh(r)) {
        anycastDohCount++;
      } else if (!exitCc.isEmpty() && !r.countryCode.isEmpty() && !exitCc.equals(r.countryCode)) {
        crossRegionNonDoh++;
        mismatchedCountry = r.countryCode;
      }
    }

    if (leakCount > 0) {
      return new LeakReport(
          VERDICT_LEAK,
          "检测到潜在本地 DNS 泄露（" + leakCount + " 个异常节点）",
          "当前出口地区为 " + exitCc + "，但探测到国内运营商或非出口区解析节点。建议开启「强制经由代理远端解析 DNS」并切换为 Cloudflare / Google / Quad9 加密 DoH。",
          resolvers, exitIp, exitCc, dohLatencyMs, activeDohUrl, forceRemoteProxyDns);
    }
    // Anycast points can be in another country. Only pass contradictory regional
    // evidence for non-anycast resolvers. Never downgrade the operator leak above.
    JSONObject risk = PocketRustCore.evaluateDnsLeak(servers.toString(), proxyActive, dohEnabled,
        exitCc, mismatchedCountry);
    if (proxyActive && !dohEnabled && crossRegionNonDoh > 0
        && (risk == null || VERDICT_LEAK.equals(risk.optString("verdict")))) {
      return new LeakReport(VERDICT_LEAK, "代理出口与 DNS 地区不一致，存在泄露风险",
          risk == null ? "未确认加密解析已启用，请检查 DNS 是否经过代理。" : risk.optString("explanation"),
          resolvers, exitIp, exitCc, dohLatencyMs, activeDohUrl, forceRemoteProxyDns);
    }
    if (crossRegionNonDoh > 0) {
      return new LeakReport(
          VERDICT_WARN,
          "存在跨区解析节点（" + resolvers.size() + " 个解析器）",
          "未检测到国内运营商直连泄露，但部分解析节点与出口地区 " + exitCc + " 不一致；可开启强制远端 DoH 进一步收敛。",
          resolvers, exitIp, exitCc, dohLatencyMs, activeDohUrl, forceRemoteProxyDns);
    }
    if (risk != null ? "warning".equals(risk.optString("verdict")) : !dohEnabled) {
      return new LeakReport(VERDICT_WARN, "尚未确认 DNS 保护状态",
          risk == null ? "请核实当前网络的加密解析和代理转发设置。" : risk.optString("explanation"),
          resolvers, exitIp, exitCc, dohLatencyMs, activeDohUrl, forceRemoteProxyDns);
    }
    String dohNote = dohLatencyMs > 0
        ? (" · 加密 DoH 延迟 " + dohLatencyMs + "ms")
        : (anycastDohCount > 0 ? " · 全球加密 Anycast 解析" : "");
    return new LeakReport(
        VERDICT_SAFE,
        "安全 · 未检测到 DNS 泄露（" + resolvers.size() + " 个节点）",
        (exitCc.isEmpty()
            ? "全部探测到的 DNS 解析器均经由当前网络出口或可信加密 DoH 服务完成解析"
            : ("全部 DNS 解析器均与出口地区 " + exitCc + " 或可信全球加密 DoH 保持一致")) + dohNote + "。",
        resolvers, exitIp, exitCc, dohLatencyMs, activeDohUrl, forceRemoteProxyDns);
  }
}
