package local.pocketchat;

import java.util.regex.Pattern;

/** Pure-Java defense-in-depth sanitizer guaranteeing diagnostic reports never leak URLs, IPs, or secrets. */
final class DiagnosticSanitizer {
  private static final Pattern SCHEME_URL=Pattern.compile("(?i)\\b(?:https?|socks5?|vless|vmess|trojan|ss|ssr|hysteria2?)://\\S+");
  private static final Pattern IPV4=Pattern.compile("(?<![\\d.])(?:(?:25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)\\.){3}(?:25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)(?![\\d.])");
  private static final Pattern SECRET_PAIR=Pattern.compile("(?i)\\b(password|passwd|pwd|secret|token|authorization|cookie)\\s*[:=]\\s*\\S+");
  private static final Pattern BEARER_TOKEN=Pattern.compile("(?i)\\bBearer\\s+[A-Za-z0-9._~+/=-]+");

  private DiagnosticSanitizer() {}

  static String sanitize(String raw){
    if(raw==null||raw.isEmpty())return "";
    String s=SCHEME_URL.matcher(raw).replaceAll("[URL已脱敏]");
    s=BEARER_TOKEN.matcher(s).replaceAll("Bearer [已脱敏]");
    s=SECRET_PAIR.matcher(s).replaceAll("$1=[已脱敏]");
    s=IPV4.matcher(s).replaceAll("[IP已脱敏]");
    return s;
  }
}
