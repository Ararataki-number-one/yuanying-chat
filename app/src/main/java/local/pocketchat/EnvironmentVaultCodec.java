package local.pocketchat;

import java.util.*;

/** Per-environment vault codec. Related sites can be suggested but never authorize autofill. */
final class EnvironmentVaultCodec {
  private EnvironmentVaultCodec() {}

  static final int MAX_ENTRIES = 200;
  static final int MAX_TITLE_LEN = 64;
  static final int MAX_DOMAIN_LEN = 160;
  static final int MAX_USERNAME_LEN = 180;
  static final int MAX_PASSWORD_LEN = 512;
  static final int MAX_TOTP_LEN = 1024;
  static final int MAX_NOTE_LEN = 240;

  static final class Entry {
    final String id;
    final String title;
    final String domain;
    final String username;
    final String password;
    final String totpSecret;
    final String note;
    final long updatedAtMs;

    Entry(String id, String title, String domain, String username, String password,
          String totpSecret, String note, long updatedAtMs) {
      this.id = safeId(id);
      this.title = trimCap(title, MAX_TITLE_LEN);
      String authority = savedAuthority(domain);
      // Keep a legacy display-only domain (for example, an unconverted IDN) on
      // read/write. Never truncate an invalid authority into a valid origin.
      this.domain = authority.isEmpty() && domain != null && domain.length() <= MAX_DOMAIN_LEN
          && !domain.contains("://") && !domain.contains("@") ? domain : authority;
      this.username = trimCap(username, MAX_USERNAME_LEN);
      this.password = password == null ? "" : (password.length() > MAX_PASSWORD_LEN ? password.substring(0, MAX_PASSWORD_LEN) : password);
      this.totpSecret = trimCap(totpSecret, MAX_TOTP_LEN);
      this.note = trimCap(note, MAX_NOTE_LEN);
      this.updatedAtMs = Math.max(0L, updatedAtMs);
    }

    boolean hasTotp() {
      return !totpSecret.isEmpty() && TotpGenerator.isValidSecretOrUri(totpSecret);
    }

    String displayTitle() {
      if (!title.isEmpty()) return title;
      if (!domain.isEmpty()) return domain;
      if (!username.isEmpty()) return username;
      return "未命名账号";
    }
  }

  // Schema 1 stores an authority. Retain www and non-default ports for the origin check.
  static String savedAuthority(String raw) {
    if (raw == null || raw.isEmpty()) return "";
    String origin = extractHttpsOrigin(raw.contains("://") ? raw : "https://" + raw);
    if (origin.isEmpty() || origin.length() - 8 > MAX_DOMAIN_LEN) return "";
    return origin.substring(8);
  }

  private static String normalizeDomain(String raw) {
    if (raw == null) return "";
    String s = raw.trim().toLowerCase(Locale.ROOT);
    if (s.isEmpty()) return "";
    int scheme = s.indexOf("://");
    if (scheme >= 0) s = s.substring(scheme + 3);
    int slash = s.indexOf('/');
    if (slash >= 0) s = s.substring(0, slash);
    int q = s.indexOf('?');
    if (q >= 0) s = s.substring(0, q);
    int hash = s.indexOf('#');
    if (hash >= 0) s = s.substring(0, hash);
    int at = s.lastIndexOf('@');
    if (at >= 0) s = s.substring(at + 1);
    int colon = s.indexOf(':');
    if (colon >= 0 && !s.startsWith("[")) s = s.substring(0, colon);
    while (s.startsWith(".")) s = s.substring(1);
    while (s.endsWith(".")) s = s.substring(0, s.length() - 1);
    if (s.startsWith("www.") && s.length() > 4) s = s.substring(4);
    if (s.length() > 160) s = s.substring(0, 160);
    return s;
  }

  static boolean matchesHost(String entryDomain, String pageHost) {
    String a = normalizeDomain(entryDomain);
    String b = normalizeDomain(pageHost);
    if (a.isEmpty() || b.isEmpty()) return false;
    if (a.equals(b)) return true;
    if (b.endsWith("." + a) || a.endsWith("." + b)) return true;
    String regA = registrableTail(a);
    String regB = registrableTail(b);
    return !regA.isEmpty() && regA.equals(regB);
  }

  private static String registrableTail(String host) {
    if (host == null || host.isEmpty() || host.indexOf(':') >= 0) return "";
    String[] parts = host.split("\\.");
    if (parts.length < 2) return "";
    // Avoid matching raw IPv4 addresses by tail
    if (parts[parts.length - 1].matches("[0-9]+")) return "";
    if (parts.length >= 3 && parts[parts.length - 1].length() == 2
        && ("co".equals(parts[parts.length - 2]) || "com".equals(parts[parts.length - 2])
            || "org".equals(parts[parts.length - 2]) || "net".equals(parts[parts.length - 2])
            || "gov".equals(parts[parts.length - 2]) || "edu".equals(parts[parts.length - 2])
            || "ac".equals(parts[parts.length - 2]))) {
      return parts[parts.length - 3] + "." + parts[parts.length - 2] + "." + parts[parts.length - 1];
    }
    return parts[parts.length - 2] + "." + parts[parts.length - 1];
  }

  /** Validates raw user input before saving so oversized passwords or invalid TOTP are never silently truncated. */
  static String validateForSave(String title, String domain, String username, String password,
                                String totpSecret, String note) {
    String t = title == null ? "" : title.trim();
    String d = savedAuthority(domain);
    if (domain != null && !domain.isEmpty() && d.isEmpty()) return "请填写有效的网站域名或 HTTPS 地址。";
    String u = username == null ? "" : username.trim();
    String p = password == null ? "" : password;
    String otp = totpSecret == null ? "" : totpSecret.trim();
    String n = note == null ? "" : note.trim();
    if (t.isEmpty() && d.isEmpty() && u.isEmpty()) return "请至少填写名称、域名或账号。";
    if (t.length() > MAX_TITLE_LEN) return "名称最多 " + MAX_TITLE_LEN + " 个字符。";
    if (u.length() > MAX_USERNAME_LEN) return "账号 / 邮箱最多 " + MAX_USERNAME_LEN + " 个字符。";
    if (p.length() > MAX_PASSWORD_LEN) return "密码长度超出上限（最多 " + MAX_PASSWORD_LEN + " 个字符），未执行截断保存。";
    if (otp.length() > MAX_TOTP_LEN) return "2FA 密钥长度超出上限。";
    if (!otp.isEmpty() && !TotpGenerator.isValidSecretOrUri(otp)) {
      return "2FA 密钥格式无效，请输入标准 Base32 密钥或 otpauth://totp/... 链接。";
    }
    if (n.length() > MAX_NOTE_LEN) return "备注最多 " + MAX_NOTE_LEN + " 个字符。";
    return "";
  }

  /** Extracts canonical lowercase HTTPS origin ("https://host" or "https://host:port"); returns "" for non-HTTPS/invalid URLs. */
  static String extractHttpsOrigin(String url) {
    if (url == null || url.length() <= 8 || !url.regionMatches(true, 0, "https://", 0, 8)) return "";
    try {
      java.net.URI uri = new java.net.URI(url);
      if (!"https".equalsIgnoreCase(uri.getScheme())) return "";
      if (uri.getRawUserInfo() != null) return "";
      String host = uri.getHost();
      if (host == null || host.isEmpty()) return "";
      int port = uri.getPort();
      if (port < -1 || port == 0 || port > 65535) return "";
      String lowerHost = host.toLowerCase(Locale.ROOT);
      return (port == -1 || port == 443) ? ("https://" + lowerHost) : ("https://" + lowerHost + ":" + port);
    } catch (Exception invalid) {
      return "";
    }
  }

  /** Use both the browser-compatible Java URI gate and the shared core's network-origin policy. */
  static boolean isStrictAutofillMatch(String entryDomain, String pageUrl) {
    String authority = savedAuthority(entryDomain);
    String saved = "https://" + authority;
    return !authority.isEmpty() && saved.equals(extractHttpsOrigin(pageUrl))
        && PocketRustCore.vaultOriginMatches(saved, pageUrl);
  }

  static List<Entry> sortForHost(List<Entry> entries, String currentHost) {
    List<Entry> copy = new ArrayList<>(entries == null ? Collections.emptyList() : entries);
    final String host = normalizeDomain(currentHost);
    Collections.sort(copy, (a, b) -> {
      boolean exactA = !host.isEmpty() && a.domain.equals(currentHost);
      boolean exactB = !host.isEmpty() && b.domain.equals(currentHost);
      if (exactA != exactB) return exactA ? -1 : 1;
      boolean ma = !host.isEmpty() && matchesHost(a.domain, host);
      boolean mb = !host.isEmpty() && matchesHost(b.domain, host);
      if (ma != mb) return ma ? -1 : 1;
      int cmp = Long.compare(b.updatedAtMs, a.updatedAtMs);
      if (cmp != 0) return cmp;
      return a.displayTitle().compareToIgnoreCase(b.displayTitle());
    });
    return copy;
  }

  static String serialize(List<Entry> entries) {
    StringBuilder sb = new StringBuilder();
    sb.append("{\"schema\":1,\"entries\":[");
    int count = 0;
    if (entries != null) {
      for (Entry e : entries) {
        if (e == null) continue;
        if (count > 0) sb.append(',');
        sb.append('{');
        sb.append("\"id\":\"").append(esc(e.id)).append("\",");
        sb.append("\"title\":\"").append(esc(e.title)).append("\",");
        sb.append("\"domain\":\"").append(esc(e.domain)).append("\",");
        sb.append("\"username\":\"").append(esc(e.username)).append("\",");
        sb.append("\"password\":\"").append(esc(e.password)).append("\",");
        sb.append("\"totpSecret\":\"").append(esc(e.totpSecret)).append("\",");
        sb.append("\"note\":\"").append(esc(e.note)).append("\",");
        sb.append("\"updatedAtMs\":").append(e.updatedAtMs);
        sb.append('}');
        count++;
      }
    }
    sb.append("]}");
    return sb.toString();
  }

  static List<Entry> parse(String json) {
    try {
      return parseStrict(json);
    } catch (IllegalArgumentException ignored) {
      return new ArrayList<>();
    }
  }

  /**
   * Strict vault JSON parser: throws {@link IllegalArgumentException} on malformed or truncated payloads
   * so callers never mistake corrupted ciphertext/JSON for an empty vault and overwrite stored entries.
   */
  static List<Entry> parseStrict(String json) {
    if (json == null) throw new IllegalArgumentException("密码本内容为空");
    String trimmed = json.trim();
    if (trimmed.isEmpty() || !trimmed.startsWith("{") || !trimmed.endsWith("}")) {
      throw new IllegalArgumentException("密码本格式损坏（根对象不完整）");
    }
    int arrStart = trimmed.indexOf("\"entries\"");
    if (arrStart < 0) throw new IllegalArgumentException("密码本格式损坏（缺少 entries 字段）");
    int bracket = trimmed.indexOf('[', arrStart);
    if (bracket < 0) throw new IllegalArgumentException("密码本格式损坏（缺少数组起始符）");
    int pos = bracket + 1;
    int len = trimmed.length();
    boolean closedArray = false;
    List<Entry> out = new ArrayList<>();
    LinkedHashSet<String> seenIds = new LinkedHashSet<>();
    while (pos < len) {
      int next = findNextArrayToken(trimmed, pos);
      if (next < 0) break;
      char ch = trimmed.charAt(next);
      if (ch == ']') {
        closedArray = true;
        break;
      }
      if (ch != '{') throw new IllegalArgumentException("密码本格式损坏（无效条目结构）");
      int objEnd = findObjectEnd(trimmed, next);
      if (objEnd < 0) throw new IllegalArgumentException("密码本格式损坏（条目未闭合）");
      String chunk = trimmed.substring(next, objEnd + 1);
      String id = readJsonString(chunk, "id");
      String title = readJsonString(chunk, "title");
      String domain = readJsonString(chunk, "domain");
      String username = readJsonString(chunk, "username");
      String password = readJsonString(chunk, "password");
      String totpSecret = readJsonString(chunk, "totpSecret");
      String note = readJsonString(chunk, "note");
      long updatedAt = readJsonLong(chunk, "updatedAtMs");
      Entry entry = new Entry(id, title, domain, username, password, totpSecret, note, updatedAt);
      if (seenIds.add(entry.id)) {
        out.add(entry);
      }
      pos = objEnd + 1;
    }
    if (!closedArray) throw new IllegalArgumentException("密码本格式损坏（数组未闭合）");
    return out;
  }

  private static int findNextArrayToken(String json, int from) {
    for (int i = from; i < json.length(); i++) {
      char c = json.charAt(i);
      if (c == ' ' || c == '\t' || c == '\r' || c == '\n' || c == ',') continue;
      return i;
    }
    return -1;
  }

  /** Builds a React/Vue-compatible safe JS autofill snippet for the active page (credentials + optional OTP). */
  static String buildAutofillJs(String expectedOrigin, String username, String password, String totpCode) {
    if (expectedOrigin == null || expectedOrigin.isEmpty()
        || !expectedOrigin.equals(extractHttpsOrigin(expectedOrigin))) return "false";
    String u = esc(username == null ? "" : username);
    String p = esc(password == null ? "" : password);
    String t = esc(totpCode == null ? "" : totpCode.replaceAll("\\s+", ""));
    return "(()=>{"
        + "if(window!==window.top||window.location.origin!==\"" + esc(expectedOrigin) + "\")return false;"
        + "const U=\"" + u + "\",P=\"" + p + "\",T=\"" + t + "\";"
        + "const setter=Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value')?.set;"
        + "const vis=(el)=>{try{if(!el||el.disabled||el.readOnly)return false;const r=el.getBoundingClientRect();return r.width>4&&r.height>4&&getComputedStyle(el).visibility!=='hidden';}catch(_){return false;}};"
        + "const fill=(el,val)=>{if(!el||!val)return false;try{el.focus();}catch(_){}"
        + "try{if(setter)setter.call(el,val);else el.value=val;}catch(_){try{el.value=val;}catch(__){return false;}}"
        + "try{el.dispatchEvent(new Event('input',{bubbles:true,composed:true}));"
        + "el.dispatchEvent(new Event('change',{bubbles:true,composed:true}));}catch(_){}return true;};"
        + "const inputs=Array.from(document.querySelectorAll('input')).filter(vis);"
        + "let fu=false,fp=false,ft=false;"
        + "if(P){const pw=inputs.find(i=>(i.type||'').toLowerCase()==='password');if(pw){fp=fill(pw,P);"
        + "if(U){const idx=inputs.indexOf(pw);for(let k=idx-1;k>=0;k--){const c=inputs[k];const ty=(c.type||'text').toLowerCase();"
        + "if(ty==='email'||ty==='text'||ty==='tel'||ty==='username'){fu=fill(c,U);break;}}}}"
        + "}"
        + "if(U&&!fu){const ue=inputs.find(i=>{const ty=(i.type||'text').toLowerCase();const h=((i.name||'')+' '+(i.id||'')+' '+(i.autocomplete||'')+' '+(i.placeholder||'')).toLowerCase();"
        + "return ty==='email'||((ty==='text'||ty==='tel')&&/(user|email|mail|login|account|phone|id)/.test(h));});"
        + "if(ue)fu=fill(ue,U);}"
        + "if(T){const oe=inputs.find(i=>{const ac=(i.autocomplete||'').toLowerCase();const h=((i.name||'')+' '+(i.id||'')+' '+(i.placeholder||'')+' '+(i.getAttribute('aria-label')||'')).toLowerCase();"
        + "return ac==='one-time-code'||/(otp|totp|2fa|mfa|code|token|verify|auth)/.test(h);});"
        + "if(oe)ft=fill(oe,T);}"
        + "return JSON.stringify({user:fu,pass:fp,totp:ft});"
        + "})()";
  }

  private static String safeId(String raw) {
    if (raw != null) {
      String clean = raw.trim();
      if (!clean.isEmpty() && clean.length() <= 64 && clean.matches("[A-Za-z0-9_\\-]+")) return clean;
    }
    return UUID.randomUUID().toString();
  }

  private static String trimCap(String s, int max) {
    if (s == null) return "";
    String t = s.trim();
    return t.length() > max ? t.substring(0, max) : t;
  }

  static String esc(String s) {
    if (s == null || s.isEmpty()) return "";
    StringBuilder sb = new StringBuilder(s.length() + 8);
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      if (c == '\\') sb.append("\\\\");
      else if (c == '"') sb.append("\\\"");
      else if (c == '\n') sb.append("\\n");
      else if (c == '\r') sb.append("\\r");
      else if (c == '\t') sb.append("\\t");
      else if (c == '\u2028') sb.append("\\u2028");
      else if (c == '\u2029') sb.append("\\u2029");
      else if (c < 0x20) sb.append(String.format(Locale.US, "\\u%04x", (int) c));
      else sb.append(c);
    }
    return sb.toString();
  }

  private static int findObjectEnd(String json, int start) {
    int depth = 0;
    boolean inStr = false;
    for (int i = start; i < json.length(); i++) {
      char c = json.charAt(i);
      if (c == '"') {
        int bs = 0;
        for (int j = i - 1; j >= start && json.charAt(j) == '\\'; j--) bs++;
        if ((bs & 1) == 0) inStr = !inStr;
      } else if (!inStr) {
        if (c == '{') depth++;
        else if (c == '}') {
          depth--;
          if (depth == 0) return i;
        }
      }
    }
    return -1;
  }

  private static String readJsonString(String obj, String key) {
    String token = "\"" + key + "\"";
    int idx = obj.indexOf(token);
    if (idx < 0) return "";
    int colon = obj.indexOf(':', idx + token.length());
    if (colon < 0) return "";
    int pos = colon + 1;
    while (pos < obj.length() && Character.isWhitespace(obj.charAt(pos))) pos++;
    if (pos >= obj.length() || obj.charAt(pos) != '"') return "";
    pos++;
    StringBuilder sb = new StringBuilder();
    while (pos < obj.length()) {
      char c = obj.charAt(pos++);
      if (c == '"') break;
      if (c == '\\' && pos < obj.length()) {
        char next = obj.charAt(pos++);
        if (next == '"') sb.append('"');
        else if (next == '\\') sb.append('\\');
        else if (next == '/') sb.append('/');
        else if (next == 'n') sb.append('\n');
        else if (next == 'r') sb.append('\r');
        else if (next == 't') sb.append('\t');
        else if (next == 'u' && pos + 4 <= obj.length()) {
          try {
            sb.append((char) Integer.parseInt(obj.substring(pos, pos + 4), 16));
            pos += 4;
          } catch (NumberFormatException ignored) {}
        } else sb.append(next);
      } else {
        sb.append(c);
      }
    }
    return sb.toString();
  }

  private static long readJsonLong(String obj, String key) {
    String token = "\"" + key + "\"";
    int idx = obj.indexOf(token);
    if (idx < 0) return 0L;
    int colon = obj.indexOf(':', idx + token.length());
    if (colon < 0) return 0L;
    int pos = colon + 1;
    while (pos < obj.length() && Character.isWhitespace(obj.charAt(pos))) pos++;
    int end = pos;
    while (end < obj.length() && (Character.isDigit(obj.charAt(end)) || (end == pos && obj.charAt(end) == '-'))) end++;
    if (end == pos) return 0L;
    try { return Long.parseLong(obj.substring(pos, end)); }
    catch (NumberFormatException ignored) { return 0L; }
  }
}
