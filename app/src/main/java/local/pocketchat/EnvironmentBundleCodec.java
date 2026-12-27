package local.pocketchat;

import java.io.*;
import org.json.JSONArray;
import org.json.JSONObject;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.*;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/** Android full backups (binary v1) and the portable iPad EnvironmentArchive (UTF-8 v2). */
final class EnvironmentBundleCodec {
  private EnvironmentBundleCodec() {}

  static final int SCHEMA = 1;
  static final int ITERATIONS = 210_000;
  static final int HEADER_BYTES = 40;
  private static final int MAX_V1_BYTES = 4 * 1024 * 1024;
  static final int MAX_ENCRYPTED_BYTES = 49 + ((16 * 1024 * 1024 + 16) * 4 + 2) / 3;
  private static final String PORTABLE = "pocketchat.environment.v2";
  private static final byte[] MAGIC_V2 = "PCENV.v2.".getBytes(StandardCharsets.US_ASCII);
  private static final int MAX_WHITELIST_CHARS = BrowserTrackerBlocker.MAX_WHITELIST_HOSTS * 254;
  static final int MAX_PLAIN_BYTES = 12 * 1024 * 1024;
  static final int MIN_PASSWORD_LEN = 8;
  static final int MAX_PASSWORD_LEN = 256;
  private static final byte[] MAGIC = {'P', 'C', 'E', 'N', 'V', 1, 1, 0};

  static final class Bundle {
    JSONObject portableProfile;
    String portableRegion = "";
    String envName = "";
    String group = "";
    String notes = "";
    boolean desktop = true;
    float pageZoom = 1.0f;
    boolean restoreTabs = true;
    String homeUrl = "";
    long exportedAtMs;
    String appVersion = "";

    boolean includeFingerprint = true;
    String fingerprintSpecJson = "";

    boolean includeNetwork = true;
    String dnsMode = DnsProtectionPolicy.MODE_AUTO;
    String dnsCustomDohUrl = "";
    boolean dnsForceRemote = true;
    String networkMode = "";
    String externalProxy = "";
    boolean requireExternalVpn;
    String internalNetworkJson = "";

    boolean includeAdBlock = true;
    boolean adBlockEnabled;
    String adBlockWhitelistCsv = "";

    boolean includeCookies = true;
    String cookiesJson = "";

    boolean includeBookmarks = true;
    String bookmarksJson = "";

    boolean includeVault = false;
    String vaultJson = "";

    int cookieCount() {
      if (!includeCookies || cookiesJson == null || cookiesJson.trim().isEmpty()) return 0;
      return BrowserCookieCodec.parseImport(cookiesJson).size();
    }

    int vaultCount() {
      if (!includeVault || vaultJson == null || vaultJson.trim().isEmpty()) return 0;
      return EnvironmentVaultCodec.parse(vaultJson).size();
    }

    int bookmarkCount() {
      if (!includeBookmarks || bookmarksJson == null || bookmarksJson.trim().isEmpty()) return 0;
      int count = 0;
      int idx = 0;
      while ((idx = bookmarksJson.indexOf("\"url\"", idx)) >= 0) {
        count++;
        idx += 5;
      }
      return count;
    }

    String previewSummary() {
      List<String> parts = new ArrayList<>();
      parts.add(desktop ? "电脑版" : "手机版");
      if (includeFingerprint && !fingerprintSpecJson.isEmpty()) parts.add("精细指纹");
      if (includeNetwork) {
        String dnsLabel = DnsProtectionPolicy.modeLabel(DnsProtectionPolicy.normalizeMode(dnsMode));
        parts.add("网络/" + dnsLabel);
      }
      int ck = cookieCount();
      if (includeCookies && ck > 0) parts.add(ck + " 条 Cookie");
      int bm = bookmarkCount();
      if (includeBookmarks && bm > 0) parts.add(bm + " 条书签");
      int vt = vaultCount();
      if (includeVault && vt > 0) parts.add(vt + " 条密码/2FA");
      if (includeAdBlock && adBlockEnabled) parts.add("追踪拦截");
      return String.join(" · ", parts);
    }
  }

  static boolean isV2(byte[] raw) {
    if (raw == null || raw.length < MAGIC_V2.length) return false;
    for (int i = 0; i < MAGIC_V2.length; i++) if (raw[i] != MAGIC_V2[i]) return false;
    return true;
  }

  private static boolean validHost(String host) {
    if (host.isEmpty() || host.length() > 253) return false;
    for (String label : host.split("\\.", -1)) {
      if (!label.matches("[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?")) return false;
    }
    return true;
  }

  private static byte[] encryptPortable(Bundle b, char[] password) throws IOException {
    JSONArray hosts = new JSONArray();
    if (b.includeAdBlock) {
      for (String host : BrowserTrackerBlocker.parseWhitelist(b.adBlockWhitelistCsv)) {
        if (validHost(host)) hosts.put(host);
      }
    }
    String name = cap(b.envName, 24).replaceAll("[\\p{Cc}\\p{Cf}]", " ").trim();
    JSONObject archive = J.obj("schema", PORTABLE, "name", name.isEmpty() ? "PocketChat" : name,
        "region", b.portableRegion, "fingerprint", b.portableProfile, "exceptions", hosts);
    return PocketRustCore.sealBundleV2(archive.toString(), password).getBytes(StandardCharsets.UTF_8);
  }

  private static Bundle decryptPortable(byte[] sealed, char[] password) throws IOException {
    if (password == null || password.length == 0 || sealed.length > MAX_ENCRYPTED_BYTES)
      throw new IOException("无效的 PCENV.v2 文件或口令");
    String json = PocketRustCore.openBundleV2(new String(sealed, StandardCharsets.UTF_8), password);
    try {
      JSONObject archive = new JSONObject(json);
      String name = archive.getString("name"), region = archive.getString("region");
      JSONArray exceptions = archive.getJSONArray("exceptions");
      if (!PORTABLE.equals(archive.opt("schema")) || !(archive.opt("name") instanceof String)
          || !(archive.opt("region") instanceof String) || name.trim().isEmpty()
          || name.codePointCount(0, name.length()) > 60 || region.codePointCount(0, region.length()) > 40
          || PortableFingerprint.hasControl(name) || PortableFingerprint.hasControl(region)
          || exceptions.length() > BrowserTrackerBlocker.MAX_WHITELIST_HOSTS)
        throw new IOException("无效的跨端环境配置");
      Set<String> hosts = new LinkedHashSet<>();
      for (int i = 0; i < exceptions.length(); i++) {
        String host = exceptions.getString(i);
        if (!(exceptions.opt(i) instanceof String) || !validHost(host) || !hosts.add(host))
          throw new IOException("无效的拦截白名单");
      }
      Bundle b = new Bundle();
      b.envName = cap(name, 24);
      b.portableRegion = region;
      b.portableProfile = archive.getJSONObject("fingerprint");
      ChromiumFingerprintSpec spec = PortableFingerprint.restore(b.portableProfile);
      b.desktop = spec.desktop();
      b.fingerprintSpecJson = spec.json().toString();
      b.includeNetwork = b.includeCookies = b.includeBookmarks = b.includeVault = false;
      b.adBlockEnabled = true;
      b.adBlockWhitelistCsv = BrowserTrackerBlocker.serializeWhitelist(hosts);
      return b;
    } catch (Exception invalid) {
      throw new IOException("跨端环境包配置无效");
    }
  }

  static boolean isPcenvFile(byte[] raw) {
    if (isV2(raw)) return true;
    if (raw == null || raw.length < HEADER_BYTES + 17) return false;
    for (int i = 0; i < MAGIC.length; i++) {
      if (raw[i] != MAGIC[i]) return false;
    }
    return true;
  }

  static void validatePassword(char[] password) throws IOException {
    if (password == null || password.length < MIN_PASSWORD_LEN || password.length > MAX_PASSWORD_LEN) {
      throw new IOException("加密密码需为 " + MIN_PASSWORD_LEN + "–" + MAX_PASSWORD_LEN + " 个字符");
    }
  }

  static byte[] encrypt(Bundle bundle, char[] password) throws IOException {
    if (bundle == null) throw new IOException("环境迁移包内容为空");
    validatePassword(password);
    if (bundle.portableProfile != null) return encryptPortable(bundle, password);
    byte[] plainJson = encodeJson(bundle).getBytes(StandardCharsets.UTF_8);
    if (plainJson.length > MAX_PLAIN_BYTES) {
      Arrays.fill(plainJson, (byte) 0);
      throw new IOException("环境包明文超过体积上限");
    }
    byte[] compressed = gzip(plainJson);
    Arrays.fill(plainJson, (byte) 0);
    byte[] key = null;
    try {
      if (compressed.length > MAX_V1_BYTES - HEADER_BYTES - 16) {
        throw new IOException("压缩后的环境包超过 4 MB 上限，请取消勾选部分大体积数据");
      }
      byte[] salt = new byte[16];
      byte[] iv = new byte[12];
      SecureRandom rng = new SecureRandom();
      rng.nextBytes(salt);
      rng.nextBytes(iv);
      byte[] header = ByteBuffer.allocate(HEADER_BYTES)
          .put(MAGIC)
          .putInt(ITERATIONS)
          .put(salt)
          .put(iv)
          .array();
      key = deriveKey(password, salt, ITERATIONS);
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
      cipher.updateAAD(header);
      byte[] ct = cipher.doFinal(compressed);
      return ByteBuffer.allocate(header.length + ct.length).put(header).put(ct).array();
    } catch (GeneralSecurityException err) {
      throw new IOException("无法加密环境迁移包", err);
    } finally {
      Arrays.fill(compressed, (byte) 0);
      if (key != null) Arrays.fill(key, (byte) 0);
    }
  }

  static Bundle decrypt(byte[] sealed, char[] password) throws IOException {
    if (isV2(sealed)) return decryptPortable(sealed, password);
    validatePassword(password);
    if (sealed == null || sealed.length < HEADER_BYTES + 17 || sealed.length > MAX_V1_BYTES) {
      throw new IOException("无效的 .pcenv 环境包文件（体积异常或格式不符）");
    }
    if (!isPcenvFile(sealed)) {
      throw new IOException("此文件不是有效的 PocketChat .pcenv 迁移包");
    }
    byte[] key = null;
    byte[] compressed = null;
    byte[] plain = null;
    try {
      ByteBuffer buf = ByteBuffer.wrap(sealed);
      byte[] magic = new byte[8];
      buf.get(magic);
      int iterations = buf.getInt();
      if (iterations < 100_000 || iterations > 600_000) {
        throw new IOException("不支持的加密迭代参数");
      }
      byte[] salt = new byte[16];
      byte[] iv = new byte[12];
      buf.get(salt);
      buf.get(iv);
      key = deriveKey(password, salt, iterations);
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
      cipher.updateAAD(Arrays.copyOf(sealed, HEADER_BYTES));
      compressed = cipher.doFinal(sealed, HEADER_BYTES, sealed.length - HEADER_BYTES);
      plain = gunzip(compressed, MAX_PLAIN_BYTES);
      return decodeJson(new String(plain, StandardCharsets.UTF_8));
    } catch (GeneralSecurityException err) {
      throw new IOException("解密失败：密码错误或迁移包已被篡改损坏");
    } finally {
      if (key != null) Arrays.fill(key, (byte) 0);
      if (compressed != null) Arrays.fill(compressed, (byte) 0);
      if (plain != null) Arrays.fill(plain, (byte) 0);
    }
  }

  static byte[] readBounded(InputStream in) throws IOException {
    if (in == null) throw new IOException("无法读取迁移包输入流");
    // A fragmented stream may not contain the full age header in its first read.
    byte[] prefix = new byte[128];
    int used = 0;
    while (used < prefix.length) {
      int n = in.read(prefix, used, prefix.length - used);
      if (n < 0) break;
      used += n;
    }
    int limit = AgeV1Codec.isAgeV1File(prefix) ? BundleLimits.Layer.CIPHERTEXT.bytes
        : isV2(prefix) ? MAX_ENCRYPTED_BYTES : MAX_V1_BYTES;
    try (BundleLimits.Buffer out = new BundleLimits.Buffer(BundleLimits.Layer.CIPHERTEXT)) {
      out.write(prefix, 0, used);
      byte[] buf = new byte[8192];
      for (int n; (n = in.read(buf)) >= 0;) {
        if (used + n > limit) throw new BundleLimits.TooLarge(BundleLimits.Layer.CIPHERTEXT);
        out.write(buf, 0, n);
        used += n;
      }
      return out.copy();
    }
  }

  private static byte[] deriveKey(char[] password, byte[] salt, int iterations) throws GeneralSecurityException {
    PBEKeySpec spec = new PBEKeySpec(password, salt, iterations, 256);
    try {
      return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
    } finally {
      spec.clearPassword();
    }
  }

  private static byte[] gzip(byte[] raw) throws IOException {
    ByteArrayOutputStream baos = new ByteArrayOutputStream();
    try (GZIPOutputStream gz = new GZIPOutputStream(baos)) {
      gz.write(raw);
    }
    return baos.toByteArray();
  }

  private static byte[] gunzip(byte[] gzBytes, int maxOut) throws IOException {
    ByteArrayOutputStream baos = new ByteArrayOutputStream();
    try (GZIPInputStream gz = new GZIPInputStream(new ByteArrayInputStream(gzBytes))) {
      byte[] buf = new byte[8192];
      int total = 0;
      int n;
      while ((n = gz.read(buf)) != -1) {
        if (total + n > maxOut) throw new IOException("解压后的环境包超过体积上限");
        baos.write(buf, 0, n);
        total += n;
      }
    }
    return baos.toByteArray();
  }

  // Encodes Bundle into flat deterministic JSON with Base64-wrapped opaque JSON sub-blobs for rock-solid zero-dep parsing.
  static String encodeJson(Bundle b) {
    StringBuilder sb = new StringBuilder(1024);
    sb.append('{');
    sb.append("\"schema\":").append(SCHEMA).append(',');
    sb.append("\"envName\":\"").append(esc(cap(b.envName, 24))).append("\",");
    sb.append("\"group\":\"").append(esc(cap(b.group, 12))).append("\",");
    sb.append("\"notes\":\"").append(esc(cap(b.notes, 120))).append("\",");
    sb.append("\"desktop\":").append(b.desktop).append(',');
    sb.append("\"pageZoom\":").append(String.format(Locale.US, "%.2f", b.pageZoom)).append(',');
    sb.append("\"restoreTabs\":").append(b.restoreTabs).append(',');
    sb.append("\"homeUrl\":\"").append(esc(cap(b.homeUrl, 512))).append("\",");
    sb.append("\"exportedAtMs\":").append(b.exportedAtMs).append(',');
    sb.append("\"appVersion\":\"").append(esc(cap(b.appVersion, 32))).append("\",");
    sb.append("\"includeFingerprint\":").append(b.includeFingerprint).append(',');
    sb.append("\"fpB64\":\"").append(b.includeFingerprint ? b64(b.fingerprintSpecJson) : "").append("\",");
    sb.append("\"includeNetwork\":").append(b.includeNetwork).append(',');
    sb.append("\"dnsMode\":\"").append(esc(DnsProtectionPolicy.normalizeMode(b.dnsMode))).append("\",");
    sb.append("\"dnsCustomDohUrl\":\"").append(esc(DnsProtectionPolicy.sanitizeDohUrl(b.dnsCustomDohUrl))).append("\",");
    sb.append("\"dnsForceRemote\":").append(b.dnsForceRemote).append(',');
    sb.append("\"networkMode\":\"").append(esc(cap(b.networkMode, 24))).append("\",");
    sb.append("\"externalProxy\":\"").append(esc(cap(b.externalProxy, 256))).append("\",");
    sb.append("\"requireExternalVpn\":").append(b.requireExternalVpn).append(',');
    sb.append("\"netB64\":\"").append(b.includeNetwork ? b64(b.internalNetworkJson) : "").append("\",");
    sb.append("\"includeAdBlock\":").append(b.includeAdBlock).append(',');
    sb.append("\"adBlockEnabled\":").append(b.adBlockEnabled).append(',');
    sb.append("\"adBlockWhitelistCsv\":\"").append(esc(cap(b.adBlockWhitelistCsv, MAX_WHITELIST_CHARS))).append("\",");
    sb.append("\"includeCookies\":").append(b.includeCookies).append(',');
    sb.append("\"cookiesB64\":\"").append(b.includeCookies ? b64(b.cookiesJson) : "").append("\",");
    sb.append("\"includeBookmarks\":").append(b.includeBookmarks).append(',');
    sb.append("\"bookmarksB64\":\"").append(b.includeBookmarks ? b64(b.bookmarksJson) : "").append("\",");
    sb.append("\"includeVault\":").append(b.includeVault).append(',');
    sb.append("\"vaultB64\":\"").append(b.includeVault ? b64(b.vaultJson) : "").append("\"");
    sb.append('}');
    return sb.toString();
  }

  static Bundle decodeJson(String json) throws IOException {
    if (json == null || !json.trim().startsWith("{")) throw new IOException("迁移包 JSON 结构无效");
    long schema = readLong(json, "schema", -1);
    if (schema != SCHEMA) throw new IOException("不支持的迁移包版本（schema=" + schema + "）");
    Bundle b = new Bundle();
    b.envName = cap(readString(json, "envName"), 24);
    if (b.envName.isEmpty()) b.envName = "导入环境";
    b.group = cap(readString(json, "group"), 12);
    b.notes = cap(readString(json, "notes"), 120);
    b.desktop = readBool(json, "desktop", true);
    b.pageZoom = (float) readDouble(json, "pageZoom", 1.0);
    if (b.pageZoom < 0.5f || b.pageZoom > 2.5f) b.pageZoom = 1.0f;
    b.restoreTabs = readBool(json, "restoreTabs", true);
    b.homeUrl = cap(readString(json, "homeUrl"), 512);
    b.exportedAtMs = Math.max(0L, readLong(json, "exportedAtMs", 0L));
    b.appVersion = cap(readString(json, "appVersion"), 32);

    b.includeFingerprint = readBool(json, "includeFingerprint", false);
    b.fingerprintSpecJson = b.includeFingerprint ? unb64(readString(json, "fpB64")) : "";

    b.includeNetwork = readBool(json, "includeNetwork", false);
    b.dnsMode = DnsProtectionPolicy.normalizeMode(readString(json, "dnsMode"));
    b.dnsCustomDohUrl = DnsProtectionPolicy.sanitizeDohUrl(readString(json, "dnsCustomDohUrl"));
    b.dnsForceRemote = readBool(json, "dnsForceRemote", true);
    b.networkMode = cap(readString(json, "networkMode"), 24);
    b.externalProxy = cap(readString(json, "externalProxy"), 256);
    b.requireExternalVpn = readBool(json, "requireExternalVpn", false);
    b.internalNetworkJson = b.includeNetwork ? unb64(readString(json, "netB64")) : "";

    b.includeAdBlock = readBool(json, "includeAdBlock", false);
    b.adBlockEnabled = readBool(json, "adBlockEnabled", false);
    b.adBlockWhitelistCsv = cap(readString(json, "adBlockWhitelistCsv"), MAX_WHITELIST_CHARS);

    b.includeCookies = readBool(json, "includeCookies", false);
    b.cookiesJson = b.includeCookies ? unb64(readString(json, "cookiesB64")) : "";

    b.includeBookmarks = readBool(json, "includeBookmarks", false);
    b.bookmarksJson = b.includeBookmarks ? unb64(readString(json, "bookmarksB64")) : "";

    b.includeVault = readBool(json, "includeVault", false);
    b.vaultJson = b.includeVault ? unb64(readString(json, "vaultB64")) : "";
    return b;
  }

  private static String b64(String raw) {
    if (raw == null || raw.isEmpty()) return "";
    return Base64.getEncoder().encodeToString(raw.getBytes(StandardCharsets.UTF_8));
  }

  private static String unb64(String raw) throws IOException {
    if (raw == null || raw.isEmpty()) return "";
    try {
      return new String(Base64.getDecoder().decode(raw), StandardCharsets.UTF_8);
    } catch (IllegalArgumentException bad) {
      throw new IOException("迁移包内部编码损坏");
    }
  }

  private static String cap(String s, int max) {
    if (s == null) return "";
    String t = s.trim();
    if (t.length() <= max) return t;
    return t.substring(0, Character.isHighSurrogate(t.charAt(max - 1)) ? max - 1 : max);
  }

  private static String esc(String s) {
    return EnvironmentVaultCodec.esc(s);
  }

  private static String readString(String obj, String key) {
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

  private static boolean readBool(String obj, String key, boolean fallback) {
    String token = "\"" + key + "\"";
    int idx = obj.indexOf(token);
    if (idx < 0) return fallback;
    int colon = obj.indexOf(':', idx + token.length());
    if (colon < 0) return fallback;
    int pos = colon + 1;
    while (pos < obj.length() && Character.isWhitespace(obj.charAt(pos))) pos++;
    if (obj.startsWith("true", pos)) return true;
    if (obj.startsWith("false", pos)) return false;
    return fallback;
  }

  private static long readLong(String obj, String key, long fallback) {
    String token = "\"" + key + "\"";
    int idx = obj.indexOf(token);
    if (idx < 0) return fallback;
    int colon = obj.indexOf(':', idx + token.length());
    if (colon < 0) return fallback;
    int pos = colon + 1;
    while (pos < obj.length() && Character.isWhitespace(obj.charAt(pos))) pos++;
    int end = pos;
    while (end < obj.length() && (Character.isDigit(obj.charAt(end)) || (end == pos && obj.charAt(end) == '-'))) end++;
    if (end == pos) return fallback;
    try { return Long.parseLong(obj.substring(pos, end)); }
    catch (NumberFormatException ignored) { return fallback; }
  }

  private static double readDouble(String obj, String key, double fallback) {
    String token = "\"" + key + "\"";
    int idx = obj.indexOf(token);
    if (idx < 0) return fallback;
    int colon = obj.indexOf(':', idx + token.length());
    if (colon < 0) return fallback;
    int pos = colon + 1;
    while (pos < obj.length() && Character.isWhitespace(obj.charAt(pos))) pos++;
    int end = pos;
    while (end < obj.length() && (Character.isDigit(obj.charAt(end)) || obj.charAt(end) == '.' || (end == pos && obj.charAt(end) == '-'))) end++;
    if (end == pos) return fallback;
    try { return Double.parseDouble(obj.substring(pos, end)); }
    catch (NumberFormatException ignored) { return fallback; }
  }
}
