package local.pocketchat;

import java.util.regex.Pattern;

/** Strip whole endpoints and credentials even when the shared core is unavailable. */
final class DiagnosticSanitizer {
  private static final Pattern SCHEME_URL=Pattern.compile("(?i)[a-z][a-z0-9+.-]{0,31}://\\S+|/sub/\\S+");
  private static final Pattern ACCOUNT=Pattern.compile("(?<!\\S)\\S+@\\S+");
  private static final Pattern IPV4=Pattern.compile("(?<![\\d.])(?:(?:25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)\\.){3}(?:25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)(?![\\d.])");
  private static final Pattern IPV6=Pattern.compile(
      "(?i)\\[?[a-f0-9:]{0,39}::[a-f0-9:.]*|\\[?(?:[a-f0-9]{1,4}:){6,7}[a-f0-9:.]+");
  // Redact quoted JSON fields, multi-word YAML values and folded HTTP headers through
  // their continuation lines. Discard extra text rather than attempt to parse a secret.
  private static final Pattern SECRET_PAIR=Pattern.compile(
      "(?i)(password|passwd|pwd|secret|token|authorization|auth|cookie|uuid|key|passphrase|sessionid)"
      + "[\"']?[ \\t]*[:=][^\\r\\n]*+(?:\\r?\\n[ \\t][^\\r\\n]*+)*+");
  private static final Pattern BEARER_TOKEN=Pattern.compile("(?i)\\b(Bearer|Basic)[ \\t]+\\S+");

  private DiagnosticSanitizer() {}

  static String sanitize(String raw){
    if(raw==null||raw.isEmpty())return "";
    String s=SCHEME_URL.matcher(raw).replaceAll("[URL已脱敏]");
    s=ACCOUNT.matcher(s).replaceAll("[账号已脱敏]");
    s=BEARER_TOKEN.matcher(s).replaceAll("$1 [已脱敏]");
    s=SECRET_PAIR.matcher(s).replaceAll("$1=[已脱敏]");
    s=IPV6.matcher(s).replaceAll("[IP已脱敏]");
    s=IPV4.matcher(s).replaceAll("[IP已脱敏]");
    String sanitized=PocketRustCore.sanitizeDiagnostic(s);
    return sanitized!=null ? sanitized : s;
  }
}
