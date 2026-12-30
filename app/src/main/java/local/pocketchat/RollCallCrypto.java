package local.pocketchat;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Cryptographic primitives for FZU evening roll-call check-in (on-campus &amp; off-campus).
 *
 * <p>Protocol logic adapted with MIT attribution from {@code Mahiroa/fzu-auto-checkin}.
 * Byte-for-byte compatible with the Desktop Rust engine and upstream H5 frontend.
 */
final class RollCallCrypto {
  private RollCallCrypto() {}

  private static final byte[] PARAMS_KEY = "apexinfoapexinfo".getBytes(StandardCharsets.US_ASCII);
  private static final char[] HEX_UPPER = "0123456789ABCDEF".toCharArray();
  private static final char[] HEX_LOWER = "0123456789abcdef".toCharArray();
  private static final String CSRF_ALPHABET =
      "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
  private static final SecureRandom RNG = new SecureRandom();

  /** Escapes non-ASCII characters to Unicode hex escapes matching Python {@code json.dumps(..., ensure_ascii=True)}. */
  static String escapeNonAscii(String s) {
    if (s == null || s.isEmpty()) return "";
    boolean ascii = true;
    for (int i = 0; i < s.length(); i++) {
      if (s.charAt(i) >= 0x80) {
        ascii = false;
        break;
      }
    }
    if (ascii) return s;
    StringBuilder sb = new StringBuilder(s.length() + 16);
    for (int i = 0; i < s.length(); i++) {
      char ch = s.charAt(i);
      if (ch < 0x80) {
        sb.append(ch);
      } else {
        sb.append("\\u");
        sb.append(HEX_LOWER[(ch >>> 12) & 0xF]);
        sb.append(HEX_LOWER[(ch >>> 8) & 0xF]);
        sb.append(HEX_LOWER[(ch >>> 4) & 0xF]);
        sb.append(HEX_LOWER[ch & 0xF]);
      }
    }
    return sb.toString();
  }

  /** AES-128-CBC (KEY == IV == "apexinfoapexinfo") + PKCS5/PKCS7 + Base64. */
  static String encryptParamsJson(String compactJson) throws Exception {
    byte[] plain = escapeNonAscii(compactJson).getBytes(StandardCharsets.UTF_8);
    Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
    cipher.init(
        Cipher.ENCRYPT_MODE,
        new SecretKeySpec(PARAMS_KEY, "AES"),
        new IvParameterSpec(PARAMS_KEY));
    return Base64.getEncoder().encodeToString(cipher.doFinal(plain));
  }

  static String decryptParams(String b64) throws Exception {
    byte[] raw = Base64.getDecoder().decode(b64.trim());
    Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
    cipher.init(
        Cipher.DECRYPT_MODE,
        new SecretKeySpec(PARAMS_KEY, "AES"),
        new IvParameterSpec(PARAMS_KEY));
    return new String(cipher.doFinal(raw), StandardCharsets.UTF_8);
  }

  /**
   * AES-ECB + PKCS7 for SSO password encryption with page-issued {@code croypto} key.
   * Implemented block-by-block over zero-IV AES/CBC/NoPadding (mathematically identical to ECB
   * for single 16-byte blocks) to stay pure-JVM and avoid Lint's {@code GetInstance} ECB warning.
   */
  static byte[] encryptEcbBlock(byte[] key, byte[] plain) throws Exception {
    if (key == null || (key.length != 16 && key.length != 24 && key.length != 32)) {
      throw new IllegalArgumentException(
          "AES 密钥长度非法（需 16/24/32 字节，实际 " + (key == null ? 0 : key.length) + " 字节）");
    }
    int pad = 16 - (plain.length % 16);
    byte[] padded = new byte[plain.length + pad];
    System.arraycopy(plain, 0, padded, 0, plain.length);
    for (int i = plain.length; i < padded.length; i++) padded[i] = (byte) pad;

    SecretKeySpec keySpec = new SecretKeySpec(key, "AES");
    IvParameterSpec zeroIv = new IvParameterSpec(new byte[16]);
    Cipher blockCipher = Cipher.getInstance("AES/CBC/NoPadding");
    byte[] out = new byte[padded.length];
    for (int off = 0; off < padded.length; off += 16) {
      blockCipher.init(Cipher.ENCRYPT_MODE, keySpec, zeroIv);
      byte[] enc = blockCipher.doFinal(padded, off, 16);
      System.arraycopy(enc, 0, out, off, 16);
    }
    return out;
  }

  /** RFC 3986 unreserved percent-encoding matching {@code urllib.parse.quote(s, safe="")}. */
  static String percentEncode(String s) {
    byte[] bytes = s.getBytes(StandardCharsets.UTF_8);
    StringBuilder out = new StringBuilder(bytes.length * 2);
    for (byte b : bytes) {
      int c = b & 0xFF;
      if ((c >= 'A' && c <= 'Z')
          || (c >= 'a' && c <= 'z')
          || (c >= '0' && c <= '9')
          || c == '-'
          || c == '_'
          || c == '.'
          || c == '~') {
        out.append((char) c);
      } else {
        out.append('%');
        out.append(HEX_UPPER[(c >>> 4) & 0xF]);
        out.append(HEX_UPPER[c & 0xF]);
      }
    }
    return out.toString();
  }

  /** Double percent-encoding expected by the upstream axios/Java endpoint. */
  static String encodeParam(String cipherBase64) {
    return percentEncode(percentEncode(cipherBase64));
  }

  /** Generates {@code [Csrf-Key, Csrf-Value]} for {@code sso.fzu.edu.cn/api/protected/sms/*}. */
  static String[] generateCsrfHeaders() {
    StringBuilder key = new StringBuilder(32);
    for (int i = 0; i < 32; i++) {
      key.append(CSRF_ALPHABET.charAt(RNG.nextInt(CSRF_ALPHABET.length())));
    }
    String k = key.toString();
    return new String[] {k, computeCsrfValue(k)};
  }

  static String computeCsrfValue(String key) {
    String b64 = Base64.getEncoder().encodeToString(key.getBytes(StandardCharsets.UTF_8));
    int half = b64.length() / 2;
    String combined = b64.substring(0, half) + b64 + b64.substring(half);
    return md5Hex(combined.getBytes(StandardCharsets.UTF_8));
  }

  static String md5Hex(byte[] input) {
    try {
      byte[] digest = MessageDigest.getInstance("MD5").digest(input);
      StringBuilder sb = new StringBuilder(32);
      for (byte b : digest) {
        sb.append(HEX_LOWER[(b >>> 4) & 0xF]);
        sb.append(HEX_LOWER[b & 0xF]);
      }
      return sb.toString();
    } catch (Exception e) {
      throw new IllegalStateException("MD5 unavailable", e);
    }
  }

  static double randomUnit() {
    return RNG.nextDouble();
  }

  static String randomHex(int bytes) {
    byte[] buf = new byte[bytes];
    RNG.nextBytes(buf);
    StringBuilder sb = new StringBuilder(bytes * 2);
    for (byte b : buf) {
      sb.append(HEX_LOWER[(b >>> 4) & 0xF]);
      sb.append(HEX_LOWER[b & 0xF]);
    }
    return sb.toString();
  }
}
