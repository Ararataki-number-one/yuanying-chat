package local.pocketchat;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.util.Locale;

/** Pure-JVM QR/barcode payload classifier for safe routing into browser tabs, 2FA vault, or text actions. */
final class QrScanPolicy {
  private static final int MAX_PAYLOAD_LENGTH = 8192;

  private QrScanPolicy() {}

  enum Kind { EMPTY, URL, TOTP, LUMA_PAIR, TEXT }

  static final class Result {
    final Kind kind;
    final String rawText;
    final String normalizedUrl;
    final String totpIssuer;
    final String totpAccount;
    final String safetyHint;

    Result(Kind kind, String rawText, String normalizedUrl, String totpIssuer, String totpAccount, String safetyHint) {
      this.kind = kind;
      this.rawText = rawText == null ? "" : rawText;
      this.normalizedUrl = normalizedUrl == null ? "" : normalizedUrl;
      this.totpIssuer = totpIssuer == null ? "" : totpIssuer;
      this.totpAccount = totpAccount == null ? "" : totpAccount;
      this.safetyHint = safetyHint == null ? "" : safetyHint;
    }
  }

  static Result classify(String raw) {
    if (raw == null) return new Result(Kind.EMPTY, "", "", "", "", "");
    String trimmed = raw.trim();
    if (trimmed.isEmpty()) return new Result(Kind.EMPTY, "", "", "", "", "");
    if (trimmed.length() > MAX_PAYLOAD_LENGTH) {
      trimmed = trimmed.substring(0, MAX_PAYLOAD_LENGTH);
    }

    String lower = trimmed.toLowerCase(Locale.ROOT);

    // 1. LumaBrowse × PocketChat pairing URI -> lumapocket://pair/v2?...
    if (LumaLinkProtocol.looksLikePairingUri(trimmed)) {
      try {
        LumaLinkProtocol.PairingUri pair = LumaLinkProtocol.parsePairingUri(trimmed);
        return new Result(Kind.LUMA_PAIR, trimmed, "", pair.name, pair.nodeId, "");
      } catch (java.io.IOException invalid) {
        return new Result(Kind.TEXT, trimmed, "", "", "", "检测到设备互联二维码，但参数不完整，已按文本展示");
      }
    }

    // 2. RFC 6238 otpauth://totp/... -> route directly into the current environment's 2FA vault.
    if (lower.startsWith("otpauth://totp/")) {
      try {
        TotpGenerator.Spec spec = TotpGenerator.parse(trimmed);
        return new Result(Kind.TOTP, trimmed, "", spec.issuer, spec.account, "");
      } catch (IllegalArgumentException ignored) {
        return new Result(Kind.TEXT, trimmed, "", "", "", "检测到 2FA 二维码，但参数不完整，已按文本展示");
      }
    }

    // 2. Explicit http(s):// or protocol-relative // URLs -> validate strictly via BrowserAddressPolicy.
    if (lower.startsWith("https://") || lower.startsWith("http://") || trimmed.startsWith("//")) {
      try {
        String normalized = BrowserAddressPolicy.normalizeInput(trimmed);
        if (BrowserAddressPolicy.allowed(normalized)) {
          return new Result(Kind.URL, trimmed, normalized, "", "", "");
        }
      } catch (IllegalArgumentException ignored) {
        return new Result(Kind.TEXT, trimmed, "", "", "", "已拦截内网或异常链接，请仅按纯文本核对");
      }
    }

    // 3. Explicit non-HTTP/HTTPS schemes (javascript:, file:, data:, intent:, mailto:, wifi:, etc.) -> safe text only.
    if (hasExplicitScheme(trimmed)) {
      String hint = (lower.startsWith("javascript:") || lower.startsWith("file:") || lower.startsWith("data:") || lower.startsWith("intent:"))
          ? "非网页安全协议，已按纯文本展示"
          : "";
      return new Result(Kind.TEXT, trimmed, "", "", "", hint);
    }

    // 4. Clean bare web domains (e.g. "antigravity.google/start", "chatgpt.com") without spaces or '@'.
    if (looksLikeBareWebDomain(trimmed)) {
      try {
        String normalized = BrowserAddressPolicy.normalizeInput("https://" + trimmed);
        if (BrowserAddressPolicy.allowed(normalized)) {
          return new Result(Kind.URL, trimmed, normalized, "", "", "");
        }
      } catch (IllegalArgumentException ignored) {
        // Fall through to safe TEXT presentation.
      }
    }

    return new Result(Kind.TEXT, trimmed, "", "", "", "");
  }

  /** Builds a safe Google search URL for arbitrary scanned text without ever throwing on special chars or schemes. */
  static String searchUrl(String text) {
    String clean = text == null ? "" : text.replace('\r', ' ').replace('\n', ' ').trim();
    if (clean.isEmpty()) return BrowserAddressPolicy.home();
    if (clean.length() > 512) clean = clean.substring(0, 512);
    try {
      return "https://www.google.com/search?q=" + URLEncoder.encode(clean, "UTF-8");
    } catch (UnsupportedEncodingException impossible) {
      throw new IllegalStateException(impossible);
    }
  }

  private static boolean hasExplicitScheme(String value) {
    int colon = value.indexOf(':');
    if (colon <= 0) return false;
    // Allow bare host:port like "example.com:8443/path" when there is a dot before the colon.
    int dot = value.indexOf('.');
    int slash = value.indexOf('/');
    if (dot > 0 && dot < colon && (slash < 0 || colon < slash)) {
      return false;
    }
    char first = value.charAt(0);
    if (!Character.isLetter(first)) return false;
    for (int i = 1; i < colon; i++) {
      char c = value.charAt(i);
      if (!(Character.isLetterOrDigit(c) || c == '+' || c == '-' || c == '.')) return false;
    }
    return true;
  }

  private static boolean looksLikeBareWebDomain(String value) {
    if (value.length() < 4 || value.length() > 2048) return false;
    for (int i = 0; i < value.length(); i++) {
      char c = value.charAt(i);
      if (Character.isWhitespace(c) || c < 0x21 || c == 0x7f) return false;
    }
    int end = value.length();
    for (char d : new char[]{'/', '?', '#'}) {
      int idx = value.indexOf(d);
      if (idx >= 0) end = Math.min(end, idx);
    }
    String authority = value.substring(0, end);
    if (authority.isEmpty() || authority.indexOf('@') >= 0) return false;
    int colon = authority.indexOf(':');
    String host = colon >= 0 ? authority.substring(0, colon) : authority;
    int lastDot = host.lastIndexOf('.');
    if (lastDot <= 0 || lastDot >= host.length() - 2) return false;
    String tld = host.substring(lastDot + 1);
    if (tld.length() < 2 || tld.length() > 24) return false;
    for (int i = 0; i < tld.length(); i++) {
      char c = tld.charAt(i);
      if (!((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z'))) return false;
    }
    return true;
  }
}
