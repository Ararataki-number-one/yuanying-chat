package local.pocketchat;

import java.net.URLDecoder;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Arrays;
import java.util.Locale;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** RFC 6238 TOTP (2FA) & otpauth:// URI parser/generator. */
final class TotpGenerator {
  private TotpGenerator() {}

  static final int DEFAULT_DIGITS = 6;
  static final int DEFAULT_PERIOD = 30;
  static final String DEFAULT_ALGO = "SHA1";

  static final class Spec {
    final String rawSecret;
    final String issuer;
    final String account;
    final String algorithm; // SHA1, SHA256, SHA512
    final int digits;       // 6 or 8
    final int period;       // 15..120

    Spec(String rawSecret, String issuer, String account, String algorithm, int digits, int period) {
      this.rawSecret = rawSecret;
      this.issuer = issuer == null ? "" : issuer;
      this.account = account == null ? "" : account;
      this.algorithm = algorithm;
      this.digits = digits;
      this.period = period;
    }
  }

  static final class Result {
    final String code;
    final String formattedCode;
    final int remainingSec;
    final int periodSec;
    final String issuer;
    final String account;

    Result(String code, int remainingSec, int periodSec, String issuer, String account) {
      this.code = code;
      this.formattedCode = formatGrouped(code);
      this.remainingSec = remainingSec;
      this.periodSec = periodSec;
      this.issuer = issuer == null ? "" : issuer;
      this.account = account == null ? "" : account;
    }
  }

  static String formatGrouped(String code) {
    if (code == null) return "";
    if (code.length() == 6) return code.substring(0, 3) + " " + code.substring(3);
    if (code.length() == 8) return code.substring(0, 4) + " " + code.substring(4);
    return code;
  }

  static boolean isValidSecretOrUri(String raw) {
    try {
      Spec spec = parse(raw);
      byte[] key = decodeBase32(spec.rawSecret);
      Arrays.fill(key, (byte) 0);
      return true;
    } catch (IllegalArgumentException ignored) {
      return false;
    }
  }

  static Spec parse(String input) {
    if (input == null) throw new IllegalArgumentException("2FA 密钥不能为空");
    String s = input.trim();
    if (s.isEmpty() || s.length() > 1024) throw new IllegalArgumentException("2FA 密钥长度无效");
    if (s.toLowerCase(Locale.ROOT).startsWith("otpauth://")) {
      return parseOtpAuthUri(s);
    }
    String normalized = normalizeBase32(s);
    byte[] check = decodeBase32(normalized);
    Arrays.fill(check, (byte) 0);
    return new Spec(normalized, "", "", DEFAULT_ALGO, DEFAULT_DIGITS, DEFAULT_PERIOD);
  }

  private static Spec parseOtpAuthUri(String uri) {
    String rest = uri.substring("otpauth://".length());
    int slash = rest.indexOf('/');
    if (slash <= 0) throw new IllegalArgumentException("无效的 otpauth:// 链接");
    String type = rest.substring(0, slash).toLowerCase(Locale.ROOT);
    if (!"totp".equals(type)) throw new IllegalArgumentException("仅支持 TOTP 类型的 otpauth:// 密钥");
    String afterType = rest.substring(slash + 1);
    int q = afterType.indexOf('?');
    if (q < 0) throw new IllegalArgumentException("otpauth:// 链接缺少密钥参数");
    String label = urlDecode(afterType.substring(0, q));
    String query = afterType.substring(q + 1);

    String issuerFromLabel = "";
    String account = label;
    int colon = label.indexOf(':');
    if (colon >= 0) {
      issuerFromLabel = label.substring(0, colon).trim();
      account = label.substring(colon + 1).trim();
    }

    String secret = "";
    String issuer = issuerFromLabel;
    String algo = DEFAULT_ALGO;
    int digits = DEFAULT_DIGITS;
    int period = DEFAULT_PERIOD;

    for (String pair : query.split("&")) {
      if (pair.isEmpty()) continue;
      int eq = pair.indexOf('=');
      String k = (eq >= 0 ? pair.substring(0, eq) : pair).trim().toLowerCase(Locale.ROOT);
      String v = eq >= 0 ? urlDecode(pair.substring(eq + 1)).trim() : "";
      if ("secret".equals(k)) {
        secret = v;
      } else if ("issuer".equals(k) && !v.isEmpty()) {
        issuer = v;
      } else if ("algorithm".equals(k) && !v.isEmpty()) {
        String up = v.toUpperCase(Locale.ROOT).replace("-", "");
        if ("SHA1".equals(up) || "SHA256".equals(up) || "SHA512".equals(up)) {
          algo = up;
        } else {
          throw new IllegalArgumentException("不支持的 TOTP 算法：" + v);
        }
      } else if ("digits".equals(k) && !v.isEmpty()) {
        try {
          int d = Integer.parseInt(v);
          if (d != 6 && d != 8) throw new IllegalArgumentException("仅支持 6 位或 8 位验证码");
          digits = d;
        } catch (NumberFormatException bad) {
          throw new IllegalArgumentException("无效的 TOTP 位数");
        }
      } else if ("period".equals(k) && !v.isEmpty()) {
        try {
          int p = Integer.parseInt(v);
          if (p < 15 || p > 120) throw new IllegalArgumentException("TOTP 周期需在 15–120 秒之间");
          period = p;
        } catch (NumberFormatException bad) {
          throw new IllegalArgumentException("无效的 TOTP 周期");
        }
      }
    }
    if (secret.isEmpty()) throw new IllegalArgumentException("otpauth:// 链接缺少 secret 参数");
    String normalized = normalizeBase32(secret);
    byte[] check = decodeBase32(normalized);
    Arrays.fill(check, (byte) 0);
    return new Spec(normalized, issuer, account, algo, digits, period);
  }

  static String normalizeBase32(String raw) {
    StringBuilder sb = new StringBuilder(raw.length());
    for (int i = 0; i < raw.length(); i++) {
      char c = raw.charAt(i);
      if (c == ' ' || c == '-' || c == '\t' || c == '\r' || c == '\n' || c == '=') continue;
      sb.append(Character.toUpperCase(c));
    }
    return sb.toString();
  }

  static byte[] decodeBase32(String raw) {
    String s = normalizeBase32(raw == null ? "" : raw);
    if (s.length() < 8 || s.length() > 512) {
      throw new IllegalArgumentException("Base32 密钥长度无效（需至少 8 位）");
    }
    int outLen = (s.length() * 5) / 8;
    if (outLen <= 0) throw new IllegalArgumentException("Base32 密钥无效");
    byte[] out = new byte[outLen];
    int buffer = 0;
    int bitsLeft = 0;
    int idx = 0;
    for (int i = 0; i < s.length(); i++) {
      char c = s.charAt(i);
      int val;
      if (c >= 'A' && c <= 'Z') val = c - 'A';
      else if (c >= '2' && c <= '7') val = 26 + (c - '2');
      else throw new IllegalArgumentException("Base32 密钥包含无效字符：" + c);
      buffer = (buffer << 5) | val;
      bitsLeft += 5;
      if (bitsLeft >= 8) {
        bitsLeft -= 8;
        if (idx < out.length) {
          out[idx++] = (byte) ((buffer >>> bitsLeft) & 0xFF);
        }
      }
    }
    return out;
  }

  static Result generate(String secretOrUri, long nowMillis) {
    Spec spec = parse(secretOrUri);
    long nowSec = Math.floorDiv(nowMillis, 1000L);
    if (nowSec >= 0 && DEFAULT_ALGO.equals(spec.algorithm)
        && spec.period == DEFAULT_PERIOD && spec.digits == DEFAULT_DIGITS && PocketRustCore.isNativeActive()) {
      org.json.JSONObject nativeCode = PocketRustCore.generateTotp(spec.rawSecret, nowSec);
      if (nativeCode != null && nativeCode.optString("code").matches("[0-9]{6}")) {
        return new Result(nativeCode.optString("code"), nativeCode.optInt("remaining_seconds"),
            spec.period, spec.issuer, spec.account);
      }
    }
    long counter = Math.floorDiv(nowSec, spec.period);
    int elapsedInPeriod = (int) Math.floorMod(nowSec, spec.period);
    int remaining = spec.period - elapsedInPeriod;

    byte[] key = decodeBase32(spec.rawSecret);
    try {
      String jcaAlgo = "Hmac" + spec.algorithm;
      Mac mac = Mac.getInstance(jcaAlgo);
      mac.init(new SecretKeySpec(key, jcaAlgo));
      byte[] msg = ByteBuffer.allocate(8).putLong(counter).array();
      byte[] hash = mac.doFinal(msg);
      int offset = hash[hash.length - 1] & 0x0F;
      int binary = ((hash[offset] & 0x7F) << 24)
          | ((hash[offset + 1] & 0xFF) << 16)
          | ((hash[offset + 2] & 0xFF) << 8)
          | (hash[offset + 3] & 0xFF);
      int mod = spec.digits == 8 ? 100_000_000 : 1_000_000;
      int otp = binary % mod;
      String fmt = spec.digits == 8 ? "%08d" : "%06d";
      return new Result(String.format(Locale.US, fmt, otp), remaining, spec.period, spec.issuer, spec.account);
    } catch (GeneralSecurityException err) {
      throw new IllegalStateException("无法计算 TOTP 验证码", err);
    } finally {
      Arrays.fill(key, (byte) 0);
    }
  }

  private static String urlDecode(String s) {
    try {
      return URLDecoder.decode(s, StandardCharsets.UTF_8.name());
    } catch (Exception ignored) {
      return s;
    }
  }
}
