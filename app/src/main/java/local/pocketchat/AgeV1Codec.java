package local.pocketchat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Pure-JVM, Android minSdk 31+ compatible implementation of the official age v1 file encryption
 * specification ({@code age-encryption.org/v1}), interoperable byte-for-byte with Rust {@code age 0.13}.
 *
 * <p>Supports:
 * <ul>
 *   <li>{@code scrypt} passphrase stanzas (RFC 7914 {@code r=8, p=1})</li>
 *   <li>{@code X25519} recipient stanzas (RFC 7748 + BIP-173 Bech32 {@code age1...} / {@code AGE-SECRET-KEY-1...})</li>
 *   <li>Binary output and decoding of both binary and ASCII-armored ({@code -----BEGIN AGE ENCRYPTED FILE-----}) inputs</li>
 *   <li>STREAM 64 KiB chunked {@code ChaCha20-Poly1305} authenticated encryption</li>
 * </ul>
 */
final class AgeV1Codec {
  private AgeV1Codec() {}

  static final String VERSION_LINE = "age-encryption.org/v1";
  static final byte[] VERSION_PREFIX_BYTES = (VERSION_LINE + "\n").getBytes(StandardCharsets.US_ASCII);
  static final String ARMOR_BEGIN = "-----BEGIN AGE ENCRYPTED FILE-----";
  static final String ARMOR_END = "-----END AGE ENCRYPTED FILE-----";
  static final byte[] ARMOR_BEGIN_BYTES = ARMOR_BEGIN.getBytes(StandardCharsets.US_ASCII);

  static final int DEFAULT_SCRYPT_WORK_FACTOR = 15; // 2^15 * 1024 = 32 MiB (fast & safe on mobile + desktop)
  static final int MIN_SCRYPT_WORK_FACTOR = 1;
  static final int MAX_SCRYPT_WORK_FACTOR = 20; // Hard DoS cap (1 GiB); runtime also guards against heap exhaustion.
  static final int STREAM_CHUNK_SIZE = 64 * 1024;
  static final int TAG_SIZE = 16;
  static final int FILE_KEY_SIZE = 16;
  static final int MAX_HEADER_BYTES = 1024 * 1024;

  private static final byte[] SCRYPT_LABEL = "age-encryption.org/v1/scrypt".getBytes(StandardCharsets.US_ASCII);
  private static final byte[] X25519_INFO = "age-encryption.org/v1/X25519".getBytes(StandardCharsets.US_ASCII);
  private static final byte[] HEADER_INFO = "header".getBytes(StandardCharsets.US_ASCII);
  private static final byte[] PAYLOAD_INFO = "payload".getBytes(StandardCharsets.US_ASCII);
  private static final byte[] ZERO_NONCE_12 = new byte[12];

  private static final String BECH32_CHARSET = "qpzry9x8gf2tvdw0s3jn54khce6mua7l";
  private static final int[] BECH32_REV = new int[128];
  static {
    Arrays.fill(BECH32_REV, -1);
    for (int i = 0; i < BECH32_CHARSET.length(); i++) {
      BECH32_REV[BECH32_CHARSET.charAt(i)] = i;
    }
  }

  private static final BigInteger CURVE25519_P = BigInteger.ONE.shiftLeft(255).subtract(BigInteger.valueOf(19));
  private static final BigInteger CURVE25519_A24 = BigInteger.valueOf(121665);
  private static final byte[] X25519_BASEPOINT = new byte[32];
  static {
    X25519_BASEPOINT[0] = 9;
  }

  private static final SecureRandom RNG = new SecureRandom();

  static final class X25519KeyPair {
    final byte[] secretKey;
    final byte[] publicKey;
    final String identity;  // AGE-SECRET-KEY-1...
    final String recipient; // age1...

    X25519KeyPair(byte[] secretKey, byte[] publicKey, String identity, String recipient) {
      this.secretKey = secretKey;
      this.publicKey = publicKey;
      this.identity = identity;
      this.recipient = recipient;
    }
  }

  /** Fast format probe: returns true if bytes look like a binary or ASCII-armored age v1 file. */
  static boolean isAgeV1File(byte[] data) {
    if (data == null) return false;
    if (startsWith(data, VERSION_PREFIX_BYTES)) return true;
    int start = 0;
    while (start < data.length && (data[start] == ' ' || data[start] == '\t' || data[start] == '\r' || data[start] == '\n')) {
      start++;
    }
    if (data.length - start < ARMOR_BEGIN_BYTES.length) return false;
    for (int i = 0; i < ARMOR_BEGIN_BYTES.length; i++) {
      if (data[start + i] != ARMOR_BEGIN_BYTES[i]) return false;
    }
    return true;
  }

  /** Generates a fresh X25519 age identity ({@code AGE-SECRET-KEY-1...}) and recipient ({@code age1...}). */
  static X25519KeyPair generateX25519KeyPair() {
    byte[] secret = new byte[32];
    RNG.nextBytes(secret);
    return keyPairFromSecret(secret);
  }

  /** Derives an age X25519 key pair from a 32-byte raw scalar. */
  static X25519KeyPair keyPairFromSecret(byte[] secret32) {
    if (secret32 == null || secret32.length != 32) {
      throw new IllegalArgumentException("X25519 secret key must be 32 bytes");
    }
    byte[] secret = secret32.clone();
    byte[] pub = x25519ScalarMult(secret, X25519_BASEPOINT);
    String identity = bech32Encode("age-secret-key-", convertBits(secret, 8, 5, true)).toUpperCase(Locale.ROOT);
    String recipient = bech32Encode("age", convertBits(pub, 8, 5, true));
    return new X25519KeyPair(secret, pub, identity, recipient);
  }

  /** Parses an {@code age1...} recipient public key into its 32-byte Curve25519 u-coordinate. */
  static byte[] parseX25519Recipient(String recipient) throws IOException {
    if (recipient == null) throw new IOException("Empty age recipient");
    String trimmed = recipient.trim();
    Bech32Decoded decoded = bech32Decode(trimmed);
    if (!"age".equals(decoded.hrp)) throw new IOException("Invalid age recipient HRP");
    byte[] raw = convertBits(decoded.data5, 5, 8, false);
    if (raw.length != 32) throw new IOException("Invalid age recipient key length");
    return raw;
  }

  /** Parses an {@code AGE-SECRET-KEY-1...} identity into its 32-byte raw secret key. */
  static byte[] parseX25519Identity(String identity) throws IOException {
    if (identity == null) throw new IOException("Empty age identity");
    String trimmed = identity.trim();
    Bech32Decoded decoded = bech32Decode(trimmed);
    if (!"age-secret-key-".equals(decoded.hrp)) throw new IOException("Invalid age secret key HRP");
    byte[] raw = convertBits(decoded.data5, 5, 8, false);
    if (raw.length != 32) throw new IOException("Invalid age secret key length");
    return raw;
  }

  /** Encrypts plaintext using an {@code age v1} {@code scrypt} passphrase stanza with default work factor (15). */
  static byte[] encryptWithPassphrase(byte[] plaintext, char[] passphrase) throws IOException {
    return encryptWithPassphrase(plaintext, passphrase, DEFAULT_SCRYPT_WORK_FACTOR);
  }

  /** Encrypts plaintext using an {@code age v1} {@code scrypt} passphrase stanza with explicit work factor (log2 N). */
  static byte[] encryptWithPassphrase(byte[] plaintext, char[] passphrase, int workFactor) throws IOException {
    if (plaintext == null) throw new IOException("Plaintext is null");
    BundleLimits.Layer.GZIP.check(plaintext.length);
    if (passphrase == null || passphrase.length == 0) throw new IOException("Passphrase must not be empty");
    if (workFactor < MIN_SCRYPT_WORK_FACTOR || workFactor > MAX_SCRYPT_WORK_FACTOR) {
      throw new IOException("Unsupported scrypt work factor: " + workFactor);
    }
    byte[] passBytes = charsToUtf8(passphrase);
    byte[] fileKey = new byte[FILE_KEY_SIZE];
    byte[] salt = new byte[16];
    byte[] wrapKey = null;
    try {
      RNG.nextBytes(fileKey);
      RNG.nextBytes(salt);
      wrapKey = deriveScryptWrapKey(passBytes, salt, workFactor);
      byte[] wrapped = chacha20Poly1305Encrypt(wrapKey, ZERO_NONCE_12, fileKey);

      List<Stanza> stanzas = new ArrayList<>(1);
      stanzas.add(new Stanza("scrypt",
          Arrays.asList(b64NoPadEncode(salt), Integer.toString(workFactor)),
          wrapped));
      return sealHeaderAndPayload(fileKey, stanzas, plaintext);
    } catch (GeneralSecurityException e) {
      throw new IOException("age scrypt encryption failed", e);
    } finally {
      Arrays.fill(passBytes, (byte) 0);
      Arrays.fill(fileKey, (byte) 0);
      if (wrapKey != null) Arrays.fill(wrapKey, (byte) 0);
    }
  }

  /** Encrypts plaintext for one or more {@code age1...} X25519 recipients. */
  static byte[] encryptWithX25519Recipients(byte[] plaintext, List<String> recipients) throws IOException {
    if (plaintext == null) throw new IOException("Plaintext is null");
    BundleLimits.Layer.GZIP.check(plaintext.length);
    if (recipients == null || recipients.isEmpty()) throw new IOException("At least one X25519 recipient is required");
    byte[] fileKey = new byte[FILE_KEY_SIZE];
    try {
      RNG.nextBytes(fileKey);
      List<Stanza> stanzas = new ArrayList<>(recipients.size());
      for (String rec : recipients) {
        byte[] recipientPub = parseX25519Recipient(rec);
        byte[] ephSecret = new byte[32];
        byte[] shared = null;
        byte[] wrapKey = null;
        try {
          RNG.nextBytes(ephSecret);
          byte[] ephShare = x25519ScalarMult(ephSecret, X25519_BASEPOINT);
          shared = x25519ScalarMult(ephSecret, recipientPub);
          if (isAllZero(shared)) throw new IOException("Invalid low-order X25519 recipient public key");
          byte[] salt = new byte[64];
          System.arraycopy(ephShare, 0, salt, 0, 32);
          System.arraycopy(recipientPub, 0, salt, 32, 32);
          wrapKey = hkdfSha256(shared, salt, X25519_INFO, 32);
          byte[] wrapped = chacha20Poly1305Encrypt(wrapKey, ZERO_NONCE_12, fileKey);
          stanzas.add(new Stanza("X25519", List.of(b64NoPadEncode(ephShare)), wrapped));
        } finally {
          Arrays.fill(ephSecret, (byte) 0);
          if (shared != null) Arrays.fill(shared, (byte) 0);
          if (wrapKey != null) Arrays.fill(wrapKey, (byte) 0);
        }
      }
      return sealHeaderAndPayload(fileKey, stanzas, plaintext);
    } catch (GeneralSecurityException e) {
      throw new IOException("age X25519 encryption failed", e);
    } finally {
      Arrays.fill(fileKey, (byte) 0);
    }
  }

  /** Decrypts a binary or ASCII-armored {@code age v1} file encrypted with a {@code scrypt} passphrase. */
  static byte[] decryptWithPassphrase(byte[] ciphertext, char[] passphrase) throws IOException {
    if (ciphertext == null || ciphertext.length == 0) throw new IOException("Empty age ciphertext");
    if (passphrase == null || passphrase.length == 0) throw new IOException("Passphrase must not be empty");
    byte[] binary = unwrapArmorIfNeeded(ciphertext);
    ParsedHeader header = parseHeader(binary);
    if (header.stanzas.size() != 1 || !"scrypt".equals(header.stanzas.get(0).type)) {
      throw new IOException("Not a valid age scrypt file");
    }
    Stanza stanza = header.stanzas.get(0);
    if (stanza.args.size() != 2) throw new IOException("Malformed scrypt stanza arguments");
    byte[] salt = b64NoPadDecodeStrict(stanza.args.get(0));
    if (salt.length != 16) throw new IOException("Invalid scrypt salt length");
    int workFactor = parseWorkFactorStrict(stanza.args.get(1));
    if (stanza.body.length != FILE_KEY_SIZE + TAG_SIZE) {
      throw new IOException("Invalid scrypt stanza body length");
    }

    byte[] passBytes = charsToUtf8(passphrase);
    byte[] wrapKey = null;
    byte[] fileKey = null;
    try {
      wrapKey = deriveScryptWrapKey(passBytes, salt, workFactor);
      fileKey = chacha20Poly1305Decrypt(wrapKey, ZERO_NONCE_12, stanza.body);
      if (fileKey.length != FILE_KEY_SIZE) throw new IOException("Invalid file key size");
      verifyHeaderMac(fileKey, header);
      return decryptStreamPayload(fileKey, binary, header.payloadOffset);
    } catch (GeneralSecurityException e) {
      throw new IOException("Passphrase incorrect or ciphertext corrupted", e);
    } finally {
      Arrays.fill(passBytes, (byte) 0);
      if (wrapKey != null) Arrays.fill(wrapKey, (byte) 0);
      if (fileKey != null) Arrays.fill(fileKey, (byte) 0);
    }
  }

  /** Decrypts a binary or ASCII-armored {@code age v1} file using an {@code AGE-SECRET-KEY-1...} X25519 identity. */
  static byte[] decryptWithX25519Identity(byte[] ciphertext, String identity) throws IOException {
    if (ciphertext == null || ciphertext.length == 0) throw new IOException("Empty age ciphertext");
    byte[] secret = parseX25519Identity(identity);
    byte[] ourPub = x25519ScalarMult(secret, X25519_BASEPOINT);
    byte[] binary = unwrapArmorIfNeeded(ciphertext);
    ParsedHeader header = parseHeader(binary);
    byte[] fileKey = null;
    try {
      for (Stanza stanza : header.stanzas) {
        if ("scrypt".equals(stanza.type) && header.stanzas.size() > 1) {
          throw new IOException("Invalid age header: scrypt stanza must be sole recipient");
        }
        if (!"X25519".equals(stanza.type)) continue;
        if (stanza.args.size() != 1 || stanza.body.length != FILE_KEY_SIZE + TAG_SIZE) {
          throw new IOException("Malformed X25519 stanza");
        }
        byte[] ephShare = b64NoPadDecodeStrict(stanza.args.get(0));
        if (ephShare.length != 32) throw new IOException("Invalid X25519 ephemeral share length");
        byte[] shared = x25519ScalarMult(secret, ephShare);
        if (isAllZero(shared)) {
          Arrays.fill(shared, (byte) 0);
          continue;
        }
        byte[] salt = new byte[64];
        System.arraycopy(ephShare, 0, salt, 0, 32);
        System.arraycopy(ourPub, 0, salt, 32, 32);
        byte[] wrapKey = null;
        try {
          wrapKey = hkdfSha256(shared, salt, X25519_INFO, 32);
          byte[] candidate = chacha20Poly1305Decrypt(wrapKey, ZERO_NONCE_12, stanza.body);
          if (candidate.length == FILE_KEY_SIZE) {
            fileKey = candidate;
            break;
          }
          Arrays.fill(candidate, (byte) 0);
        } catch (GeneralSecurityException wrongKey) {
          // Try next recipient stanza.
        } finally {
          Arrays.fill(shared, (byte) 0);
          if (wrapKey != null) Arrays.fill(wrapKey, (byte) 0);
        }
      }
      if (fileKey == null) throw new IOException("No matching X25519 identity found in age header");
      verifyHeaderMac(fileKey, header);
      return decryptStreamPayload(fileKey, binary, header.payloadOffset);
    } catch (GeneralSecurityException e) {
      throw new IOException("age X25519 decryption failed", e);
    } finally {
      Arrays.fill(secret, (byte) 0);
      if (fileKey != null) Arrays.fill(fileKey, (byte) 0);
    }
  }

  /** Wraps binary age v1 bytes into standard ASCII Armor ({@code -----BEGIN AGE ENCRYPTED FILE-----}). */
  static String armor(byte[] binaryAge) throws IOException {
    long encoded = ((binaryAge.length + 2L) / 3) * 4;
    BundleLimits.Layer.CIPHERTEXT.check(ARMOR_BEGIN.length() + ARMOR_END.length() + 2L + encoded + (encoded + 63) / 64);
    String b64 = Base64.getEncoder().encodeToString(binaryAge);
    StringBuilder sb = new StringBuilder(ARMOR_BEGIN.length() + ARMOR_END.length() + b64.length() + (b64.length() / 64) + 16);
    sb.append(ARMOR_BEGIN).append('\n');
    for (int i = 0; i < b64.length(); i += 64) {
      sb.append(b64, i, Math.min(b64.length(), i + 64)).append('\n');
    }
    sb.append(ARMOR_END).append('\n');
    return sb.toString();
  }

  // ---- Header construction & parsing ----

  private static final class Stanza {
    final String type;
    final List<String> args;
    final byte[] body;

    Stanza(String type, List<String> args, byte[] body) {
      this.type = type;
      this.args = args;
      this.body = body;
    }
  }

  private static final class ParsedHeader {
    final List<Stanza> stanzas;
    final byte[] headerWithoutMac;
    final byte[] headerMac;
    final int payloadOffset;

    ParsedHeader(List<Stanza> stanzas, byte[] headerWithoutMac, byte[] headerMac, int payloadOffset) {
      this.stanzas = stanzas;
      this.headerWithoutMac = headerWithoutMac;
      this.headerMac = headerMac;
      this.payloadOffset = payloadOffset;
    }
  }

  private static byte[] sealHeaderAndPayload(byte[] fileKey, List<Stanza> stanzas, byte[] plaintext)
      throws IOException, GeneralSecurityException {
    ByteArrayOutputStream headerPrefix = new ByteArrayOutputStream(256);
    headerPrefix.write(VERSION_PREFIX_BYTES);
    for (Stanza s : stanzas) {
      headerPrefix.write("-> ".getBytes(StandardCharsets.US_ASCII));
      headerPrefix.write(s.type.getBytes(StandardCharsets.US_ASCII));
      for (String arg : s.args) {
        headerPrefix.write(' ');
        headerPrefix.write(arg.getBytes(StandardCharsets.US_ASCII));
      }
      headerPrefix.write('\n');
      String bodyB64 = b64NoPadEncode(s.body);
      int pos = 0;
      while (pos + 64 <= bodyB64.length()) {
        headerPrefix.write(bodyB64.substring(pos, pos + 64).getBytes(StandardCharsets.US_ASCII));
        headerPrefix.write('\n');
        pos += 64;
      }
      // Per age spec, stanza body ALWAYS ends with a short line (< 64 chars), even if empty.
      headerPrefix.write(bodyB64.substring(pos).getBytes(StandardCharsets.US_ASCII));
      headerPrefix.write('\n');
    }
    headerPrefix.write("---".getBytes(StandardCharsets.US_ASCII));
    byte[] withoutMac = headerPrefix.toByteArray();

    byte[] macKey = hkdfSha256(fileKey, new byte[0], HEADER_INFO, 32);
    byte[] mac;
    try {
      mac = hmacSha256(macKey, withoutMac);
    } finally {
      Arrays.fill(macKey, (byte) 0);
    }

    byte[] streamNonce = new byte[16];
    RNG.nextBytes(streamNonce);
    byte[] payloadKey = hkdfSha256(fileKey, streamNonce, PAYLOAD_INFO, 32);

    try {
      long chunks = Math.max(1, (plaintext.length + STREAM_CHUNK_SIZE - 1L) / STREAM_CHUNK_SIZE);
      BundleLimits.Layer.CIPHERTEXT.check(withoutMac.length + 45L + 16 + plaintext.length + chunks * TAG_SIZE);
      ByteArrayOutputStream out = new ByteArrayOutputStream(withoutMac.length + 64 + plaintext.length + 64);
      out.write(withoutMac);
      out.write(' ');
      out.write(b64NoPadEncode(mac).getBytes(StandardCharsets.US_ASCII));
      out.write('\n');
      out.write(streamNonce);

      byte[] chunkNonce = new byte[12];
      long chunkIndex = 0;
      int offset = 0;
      if (plaintext.length == 0) {
        fillStreamNonce(chunkNonce, 0L, true);
        out.write(chacha20Poly1305Encrypt(payloadKey, chunkNonce, new byte[0]));
      } else {
        while (offset < plaintext.length) {
          int take = Math.min(STREAM_CHUNK_SIZE, plaintext.length - offset);
          boolean isFinal = (offset + take) == plaintext.length;
          fillStreamNonce(chunkNonce, chunkIndex, isFinal);
          byte[] chunk = Arrays.copyOfRange(plaintext, offset, offset + take);
          try { out.write(chacha20Poly1305Encrypt(payloadKey, chunkNonce, chunk)); }
          finally { Arrays.fill(chunk, (byte) 0); }
          offset += take;
          chunkIndex++;
        }
      }
      return out.toByteArray();
    } finally {
      Arrays.fill(payloadKey, (byte) 0);
    }
  }

  private static ParsedHeader parseHeader(byte[] data) throws IOException {
    if (!startsWith(data, VERSION_PREFIX_BYTES)) {
      throw new IOException("Invalid age header version line");
    }
    int pos = VERSION_PREFIX_BYTES.length;
    List<Stanza> stanzas = new ArrayList<>();

    while (true) {
      if (pos >= data.length || pos > MAX_HEADER_BYTES) {
        throw new IOException("Unterminated age header");
      }
      int lineStart = pos;
      int nl = findByte(data, (byte) '\n', pos, Math.min(data.length, MAX_HEADER_BYTES));
      if (nl < 0) throw new IOException("Malformed age header: missing newline");
      String line = new String(data, pos, nl - pos, StandardCharsets.US_ASCII);
      pos = nl + 1;

      if (line.startsWith("--- ")) {
        if (stanzas.isEmpty()) throw new IOException("age header has no recipient stanzas");
        byte[] mac = b64NoPadDecodeStrict(line.substring(4));
        if (mac.length != 32) throw new IOException("Invalid age header MAC length");
        byte[] headerWithoutMac = Arrays.copyOf(data, lineStart + 3);
        return new ParsedHeader(stanzas, headerWithoutMac, mac, pos);
      }

      if (!line.startsWith("-> ")) {
        throw new IOException("Unexpected line in age header");
      }
      String[] parts = line.substring(3).split(" ", -1);
      if (parts.length < 1 || parts[0].isEmpty()) {
        throw new IOException("Malformed stanza header");
      }
      for (String p : parts) {
        validateStanzaToken(p);
      }
      String type = parts[0];
      List<String> args = new ArrayList<>(Math.max(0, parts.length - 1));
      for (int i = 1; i < parts.length; i++) args.add(parts[i]);

      StringBuilder bodyB64 = new StringBuilder();
      while (true) {
        if (pos >= data.length || pos > MAX_HEADER_BYTES) {
          throw new IOException("Unterminated stanza body");
        }
        int bodyNl = findByte(data, (byte) '\n', pos, Math.min(data.length, MAX_HEADER_BYTES));
        if (bodyNl < 0) throw new IOException("Missing newline in stanza body");
        String bodyLine = new String(data, pos, bodyNl - pos, StandardCharsets.US_ASCII);
        pos = bodyNl + 1;
        if (bodyLine.length() > 64) throw new IOException("Stanza body line exceeds 64 chars");
        bodyB64.append(bodyLine);
        if (bodyLine.length() < 64) break;
      }
      byte[] bodyBytes = bodyB64.length() == 0 ? new byte[0] : b64NoPadDecodeStrict(bodyB64.toString());
      stanzas.add(new Stanza(type, args, bodyBytes));
    }
  }

  private static void verifyHeaderMac(byte[] fileKey, ParsedHeader header)
      throws IOException, GeneralSecurityException {
    byte[] macKey = hkdfSha256(fileKey, new byte[0], HEADER_INFO, 32);
    try {
      byte[] expected = hmacSha256(macKey, header.headerWithoutMac);
      if (!MessageDigest.isEqual(expected, header.headerMac)) {
        throw new IOException("age header MAC verification failed");
      }
    } finally {
      Arrays.fill(macKey, (byte) 0);
    }
  }

  private static byte[] decryptStreamPayload(byte[] fileKey, byte[] data, int payloadOffset)
      throws IOException, GeneralSecurityException {
    int remaining = data.length - payloadOffset;
    if (remaining < 16 + TAG_SIZE) {
      throw new IOException("Truncated age STREAM payload");
    }
    byte[] streamNonce = Arrays.copyOfRange(data, payloadOffset, payloadOffset + 16);
    byte[] payloadKey = hkdfSha256(fileKey, streamNonce, PAYLOAD_INFO, 32);
    int pos = payloadOffset + 16;
    int maxCipherChunk = STREAM_CHUNK_SIZE + TAG_SIZE;
    BundleLimits.Buffer out = new BundleLimits.Buffer(BundleLimits.Layer.GZIP);
    byte[] chunkNonce = new byte[12];
    long chunkIndex = 0;

    try {
      while (pos < data.length) {
        int left = data.length - pos;
        boolean isFinal = left <= maxCipherChunk;
        int take = isFinal ? left : maxCipherChunk;
        if (take < TAG_SIZE) throw new IOException("Truncated STREAM chunk");
        // Final chunk may only be empty (TAG_SIZE bytes) when it is the very first chunk.
        if (isFinal && take == TAG_SIZE && chunkIndex > 0) {
          throw new IOException("Invalid empty non-initial final chunk in age STREAM");
        }
        fillStreamNonce(chunkNonce, chunkIndex, isFinal);
        byte[] cipherChunk = Arrays.copyOfRange(data, pos, pos + take);
        byte[] plainChunk = chacha20Poly1305Decrypt(payloadKey, chunkNonce, cipherChunk);
        try { out.write(plainChunk); } finally { Arrays.fill(plainChunk, (byte) 0); }
        pos += take;
        chunkIndex++;
      }
      return out.copy();
    } finally {
      out.close();
      Arrays.fill(payloadKey, (byte) 0);
    }
  }

  private static byte[] unwrapArmorIfNeeded(byte[] input) throws IOException {
    BundleLimits.Layer.CIPHERTEXT.check(input.length);
    if (startsWith(input, VERSION_PREFIX_BYTES)) return input;
    String text = new String(input, StandardCharsets.US_ASCII).trim();
    if (!text.startsWith(ARMOR_BEGIN) || !text.endsWith(ARMOR_END)) {
      throw new IOException("Input is neither binary age v1 nor valid ASCII-armored age file");
    }
    String[] lines = text.split("\\r?\\n");
    if (lines.length < 3 || !ARMOR_BEGIN.equals(lines[0]) || !ARMOR_END.equals(lines[lines.length - 1])) {
      throw new IOException("Malformed age ASCII armor boundaries");
    }
    StringBuilder b64 = new StringBuilder();
    for (int i = 1; i < lines.length - 1; i++) {
      String line = lines[i];
      if (line.length() > 64) throw new IOException("Armor line exceeds 64 chars");
      b64.append(line);
    }
    try {
      return Base64.getDecoder().decode(b64.toString());
    } catch (IllegalArgumentException bad) {
      throw new IOException("Invalid Base64 inside age ASCII armor", bad);
    }
  }

  private static void fillStreamNonce(byte[] nonce12, long chunkIndex, boolean isFinal) {
    Arrays.fill(nonce12, (byte) 0);
    // 11-byte big-endian counter in nonce[0..10] (chunkIndex is 64-bit unsigned; fills bytes 3..10)
    for (int i = 0; i < 8; i++) {
      nonce12[10 - i] = (byte) ((chunkIndex >>> (i * 8)) & 0xFF);
    }
    nonce12[11] = isFinal ? (byte) 1 : (byte) 0;
  }

  // ---- AEAD / HKDF / HMAC ----

  private static byte[] chacha20Poly1305Encrypt(byte[] key32, byte[] nonce12, byte[] plaintext)
      throws GeneralSecurityException {
    Cipher cipher = Cipher.getInstance("ChaCha20-Poly1305");
    cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key32, "ChaCha20"), new IvParameterSpec(nonce12));
    return cipher.doFinal(plaintext);
  }

  private static byte[] chacha20Poly1305Decrypt(byte[] key32, byte[] nonce12, byte[] ciphertext)
      throws GeneralSecurityException {
    Cipher cipher = Cipher.getInstance("ChaCha20-Poly1305");
    cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key32, "ChaCha20"), new IvParameterSpec(nonce12));
    return cipher.doFinal(ciphertext);
  }

  private static byte[] hmacSha256(byte[] key, byte[] data) throws GeneralSecurityException {
    Mac mac = Mac.getInstance("HmacSHA256");
    mac.init(new SecretKeySpec(key.length == 0 ? new byte[32] : key, "HmacSHA256"));
    return mac.doFinal(data);
  }

  private static byte[] hkdfSha256(byte[] ikm, byte[] salt, byte[] info, int outLen)
      throws GeneralSecurityException {
    byte[] prk = hmacSha256(salt.length == 0 ? new byte[32] : salt, ikm);
    try {
      Mac mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(prk, "HmacSHA256"));
      byte[] okm = new byte[outLen];
      byte[] t = new byte[0];
      int offset = 0;
      int counter = 1;
      while (offset < outLen) {
        mac.reset();
        mac.update(t);
        mac.update(info);
        mac.update((byte) counter);
        t = mac.doFinal();
        int take = Math.min(t.length, outLen - offset);
        System.arraycopy(t, 0, okm, offset, take);
        offset += take;
        counter++;
      }
      return okm;
    } finally {
      Arrays.fill(prk, (byte) 0);
    }
  }

  // ---- Pure-Java RFC 7914 scrypt (r = 8, p = 1) ----

  private static byte[] deriveScryptWrapKey(byte[] password, byte[] salt16, int workFactor)
      throws IOException, GeneralSecurityException {
    if (workFactor < MIN_SCRYPT_WORK_FACTOR || workFactor > MAX_SCRYPT_WORK_FACTOR) {
      throw new IOException("scrypt work factor out of range: " + workFactor);
    }
    int n = 1 << workFactor;
    long neededBytes = (long) n * 1024L;
    long maxHeap = Runtime.getRuntime().maxMemory();
    if (maxHeap != Long.MAX_VALUE && neededBytes > (maxHeap * 3L) / 4L) {
      throw new IOException("scrypt work factor 2^" + workFactor + " exceeds available memory budget");
    }
    byte[] labeledSalt = new byte[SCRYPT_LABEL.length + salt16.length];
    System.arraycopy(SCRYPT_LABEL, 0, labeledSalt, 0, SCRYPT_LABEL.length);
    System.arraycopy(salt16, 0, labeledSalt, SCRYPT_LABEL.length, salt16.length);
    return scrypt(password, labeledSalt, n, 8, 1, 32);
  }

  static byte[] scrypt(byte[] password, byte[] salt, int N, int r, int p, int dkLen)
      throws GeneralSecurityException {
    int blockBytes = 128 * r;
    byte[] b = pbkdf2HmacSha256(password, salt, 1, p * blockBytes);
    int wordsPerBlock = 32 * r;
    int[] x = new int[wordsPerBlock];
    int[] y = new int[wordsPerBlock];
    int[] v = new int[N * wordsPerBlock];
    int[] salsaBuf = new int[16];
    int[] salsaWork = new int[16];
    try {
      for (int i = 0; i < p; i++) {
        int base = i * blockBytes;
        for (int w = 0; w < wordsPerBlock; w++) {
          int o = base + (w << 2);
          x[w] = (b[o] & 0xFF) | ((b[o + 1] & 0xFF) << 8) | ((b[o + 2] & 0xFF) << 16) | ((b[o + 3] & 0xFF) << 24);
        }
        smix(x, y, v, N, r, salsaBuf, salsaWork);
        for (int w = 0; w < wordsPerBlock; w++) {
          int o = base + (w << 2);
          int val = x[w];
          b[o] = (byte) val;
          b[o + 1] = (byte) (val >>> 8);
          b[o + 2] = (byte) (val >>> 16);
          b[o + 3] = (byte) (val >>> 24);
        }
      }
      return pbkdf2HmacSha256(password, b, 1, dkLen);
    } finally {
      Arrays.fill(b, (byte) 0);
      Arrays.fill(x, 0);
      Arrays.fill(y, 0);
      Arrays.fill(v, 0);
      Arrays.fill(salsaBuf, 0);
      Arrays.fill(salsaWork, 0);
    }
  }

  private static void smix(int[] x, int[] y, int[] v, int N, int r, int[] buf, int[] work) {
    int words = 32 * r;
    int mask = N - 1;
    for (int i = 0; i < N; i++) {
      System.arraycopy(x, 0, v, i * words, words);
      blockMix(x, y, r, buf, work);
      System.arraycopy(y, 0, x, 0, words);
    }
    for (int i = 0; i < N; i++) {
      int j = x[words - 16] & mask;
      int vOff = j * words;
      for (int k = 0; k < words; k++) x[k] ^= v[vOff + k];
      blockMix(x, y, r, buf, work);
      System.arraycopy(y, 0, x, 0, words);
    }
  }

  private static void blockMix(int[] in, int[] out, int r, int[] x, int[] work) {
    int twoR = r << 1;
    System.arraycopy(in, (twoR - 1) << 4, x, 0, 16);
    for (int i = 0; i < twoR; i++) {
      int inOff = i << 4;
      for (int k = 0; k < 16; k++) x[k] ^= in[inOff + k];
      salsa20_8(x, work);
      int outIdx = ((i & 1) == 0 ? (i >>> 1) : (r + (i >>> 1))) << 4;
      System.arraycopy(x, 0, out, outIdx, 16);
    }
  }

  private static void salsa20_8(int[] b, int[] x) {
    System.arraycopy(b, 0, x, 0, 16);
    for (int i = 8; i > 0; i -= 2) {
      x[ 4] ^= Integer.rotateLeft(x[ 0] + x[12],  7);
      x[ 8] ^= Integer.rotateLeft(x[ 4] + x[ 0],  9);
      x[12] ^= Integer.rotateLeft(x[ 8] + x[ 4], 13);
      x[ 0] ^= Integer.rotateLeft(x[12] + x[ 8], 18);

      x[ 9] ^= Integer.rotateLeft(x[ 5] + x[ 1],  7);
      x[13] ^= Integer.rotateLeft(x[ 9] + x[ 5],  9);
      x[ 1] ^= Integer.rotateLeft(x[13] + x[ 9], 13);
      x[ 5] ^= Integer.rotateLeft(x[ 1] + x[13], 18);

      x[14] ^= Integer.rotateLeft(x[10] + x[ 6],  7);
      x[ 2] ^= Integer.rotateLeft(x[14] + x[10],  9);
      x[ 6] ^= Integer.rotateLeft(x[ 2] + x[14], 13);
      x[10] ^= Integer.rotateLeft(x[ 6] + x[ 2], 18);

      x[ 3] ^= Integer.rotateLeft(x[15] + x[11],  7);
      x[ 7] ^= Integer.rotateLeft(x[ 3] + x[15],  9);
      x[11] ^= Integer.rotateLeft(x[ 7] + x[ 3], 13);
      x[15] ^= Integer.rotateLeft(x[11] + x[ 7], 18);

      x[ 1] ^= Integer.rotateLeft(x[ 0] + x[ 3],  7);
      x[ 2] ^= Integer.rotateLeft(x[ 1] + x[ 0],  9);
      x[ 3] ^= Integer.rotateLeft(x[ 2] + x[ 1], 13);
      x[ 0] ^= Integer.rotateLeft(x[ 3] + x[ 2], 18);

      x[ 6] ^= Integer.rotateLeft(x[ 5] + x[ 4],  7);
      x[ 7] ^= Integer.rotateLeft(x[ 6] + x[ 5],  9);
      x[ 4] ^= Integer.rotateLeft(x[ 7] + x[ 6], 13);
      x[ 5] ^= Integer.rotateLeft(x[ 4] + x[ 7], 18);

      x[11] ^= Integer.rotateLeft(x[10] + x[ 9],  7);
      x[ 8] ^= Integer.rotateLeft(x[11] + x[10],  9);
      x[ 9] ^= Integer.rotateLeft(x[ 8] + x[11], 13);
      x[10] ^= Integer.rotateLeft(x[ 9] + x[ 8], 18);

      x[12] ^= Integer.rotateLeft(x[15] + x[14],  7);
      x[13] ^= Integer.rotateLeft(x[12] + x[15],  9);
      x[14] ^= Integer.rotateLeft(x[13] + x[12], 13);
      x[15] ^= Integer.rotateLeft(x[14] + x[13], 18);
    }
    for (int i = 0; i < 16; i++) b[i] += x[i];
  }

  private static byte[] pbkdf2HmacSha256(byte[] password, byte[] salt, int iterations, int dkLen)
      throws GeneralSecurityException {
    Mac mac = Mac.getInstance("HmacSHA256");
    mac.init(new SecretKeySpec(password.length == 0 ? new byte[1] : password, "HmacSHA256"));
    int hLen = 32;
    int blocks = (dkLen + hLen - 1) / hLen;
    byte[] out = new byte[dkLen];
    byte[] blockIdx = new byte[4];
    int offset = 0;
    for (int i = 1; i <= blocks; i++) {
      blockIdx[0] = (byte) (i >>> 24);
      blockIdx[1] = (byte) (i >>> 16);
      blockIdx[2] = (byte) (i >>> 8);
      blockIdx[3] = (byte) i;
      mac.reset();
      mac.update(salt);
      mac.update(blockIdx);
      byte[] u = mac.doFinal();
      byte[] t = u.clone();
      for (int iter = 1; iter < iterations; iter++) {
        mac.reset();
        u = mac.doFinal(u);
        for (int k = 0; k < hLen; k++) t[k] ^= u[k];
      }
      int take = Math.min(hLen, dkLen - offset);
      System.arraycopy(t, 0, out, offset, take);
      offset += take;
    }
    return out;
  }

  // ---- Pure-Java RFC 7748 X25519 (Curve25519 Montgomery ladder) ----

  static byte[] x25519ScalarMult(byte[] scalar32, byte[] uCoord32) {
    byte[] k = Arrays.copyOf(scalar32, 32);
    k[0] &= (byte) 248;
    k[31] &= (byte) 127;
    k[31] |= (byte) 64;

    byte[] uBytes = Arrays.copyOf(uCoord32, 32);
    uBytes[31] &= (byte) 127; // RFC 7748: mask MSB of u-coordinate
    BigInteger x1 = decodeLittleEndian(uBytes).mod(CURVE25519_P);
    BigInteger x2 = BigInteger.ONE;
    BigInteger z2 = BigInteger.ZERO;
    BigInteger x3 = x1;
    BigInteger z3 = BigInteger.ONE;
    int swap = 0;

    for (int t = 254; t >= 0; t--) {
      int kt = (k[t >>> 3] >>> (t & 7)) & 1;
      swap ^= kt;
      if (swap != 0) {
        BigInteger tx = x2; x2 = x3; x3 = tx;
        BigInteger tz = z2; z2 = z3; z3 = tz;
      }
      swap = kt;

      BigInteger a = x2.add(z2).mod(CURVE25519_P);
      BigInteger aa = a.multiply(a).mod(CURVE25519_P);
      BigInteger b = x2.subtract(z2).mod(CURVE25519_P);
      BigInteger bb = b.multiply(b).mod(CURVE25519_P);
      BigInteger e = aa.subtract(bb).mod(CURVE25519_P);
      BigInteger c = x3.add(z3).mod(CURVE25519_P);
      BigInteger d = x3.subtract(z3).mod(CURVE25519_P);
      BigInteger da = d.multiply(a).mod(CURVE25519_P);
      BigInteger cb = c.multiply(b).mod(CURVE25519_P);

      BigInteger sum = da.add(cb).mod(CURVE25519_P);
      x3 = sum.multiply(sum).mod(CURVE25519_P);
      BigInteger diff = da.subtract(cb).mod(CURVE25519_P);
      z3 = x1.multiply(diff.multiply(diff).mod(CURVE25519_P)).mod(CURVE25519_P);
      x2 = aa.multiply(bb).mod(CURVE25519_P);
      z2 = e.multiply(aa.add(CURVE25519_A24.multiply(e)).mod(CURVE25519_P)).mod(CURVE25519_P);
    }
    if (swap != 0) {
      BigInteger tx = x2; x2 = x3; x3 = tx;
      BigInteger tz = z2; z2 = z3; z3 = tz;
    }
    Arrays.fill(k, (byte) 0);
    BigInteger res = x2.multiply(z2.modPow(CURVE25519_P.subtract(BigInteger.valueOf(2)), CURVE25519_P)).mod(CURVE25519_P);
    return encodeLittleEndian32(res);
  }

  private static BigInteger decodeLittleEndian(byte[] le) {
    byte[] be = new byte[le.length];
    for (int i = 0; i < le.length; i++) be[le.length - 1 - i] = le[i];
    return new BigInteger(1, be);
  }

  private static byte[] encodeLittleEndian32(BigInteger value) {
    byte[] be = value.toByteArray();
    byte[] out = new byte[32];
    int beStart = (be.length > 32 && be[0] == 0) ? 1 : 0;
    int len = be.length - beStart;
    for (int i = 0; i < len && i < 32; i++) {
      out[i] = be[be.length - 1 - i];
    }
    return out;
  }

  // ---- BIP-173 Bech32 (age uses Bech32, NOT Bech32m) ----

  private static final class Bech32Decoded {
    final String hrp;
    final byte[] data5;
    Bech32Decoded(String hrp, byte[] data5) {
      this.hrp = hrp;
      this.data5 = data5;
    }
  }

  private static int bech32Polymod(byte[] values) {
    int chk = 1;
    for (byte v : values) {
      int top = chk >>> 25;
      chk = ((chk & 0x1ffffff) << 5) ^ (v & 0xFF);
      if ((top & 1) != 0) chk ^= 0x3b6a57b2;
      if ((top & 2) != 0) chk ^= 0x26508e6d;
      if ((top & 4) != 0) chk ^= 0x1ea119fa;
      if ((top & 8) != 0) chk ^= 0x3d4233dd;
      if ((top & 16) != 0) chk ^= 0x2a1462b3;
    }
    return chk;
  }

  private static byte[] bech32HrpExpand(String hrp) {
    byte[] out = new byte[hrp.length() * 2 + 1];
    for (int i = 0; i < hrp.length(); i++) {
      int c = hrp.charAt(i);
      out[i] = (byte) (c >>> 5);
      out[hrp.length() + 1 + i] = (byte) (c & 31);
    }
    out[hrp.length()] = 0;
    return out;
  }

  private static String bech32Encode(String hrp, byte[] data5) {
    byte[] hrpExp = bech32HrpExpand(hrp);
    byte[] combined = new byte[hrpExp.length + data5.length + 6];
    System.arraycopy(hrpExp, 0, combined, 0, hrpExp.length);
    System.arraycopy(data5, 0, combined, hrpExp.length, data5.length);
    int polymod = bech32Polymod(combined) ^ 1;
    StringBuilder sb = new StringBuilder(hrp.length() + 1 + data5.length + 6);
    sb.append(hrp).append('1');
    for (byte d : data5) sb.append(BECH32_CHARSET.charAt(d & 31));
    for (int i = 0; i < 6; i++) sb.append(BECH32_CHARSET.charAt((polymod >>> (5 * (5 - i))) & 31));
    return sb.toString();
  }

  private static Bech32Decoded bech32Decode(String input) throws IOException {
    if (input.length() < 8 || input.length() > 128) throw new IOException("Invalid Bech32 length");
    boolean hasLower = false, hasUpper = false;
    for (int i = 0; i < input.length(); i++) {
      char c = input.charAt(i);
      if (c < 33 || c > 126) throw new IOException("Invalid Bech32 character");
      if (c >= 'a' && c <= 'z') hasLower = true;
      if (c >= 'A' && c <= 'Z') hasUpper = true;
    }
    if (hasLower && hasUpper) throw new IOException("Mixed-case Bech32 string rejected");
    String lower = input.toLowerCase(Locale.ROOT);
    int sep = lower.lastIndexOf('1');
    if (sep < 1 || sep + 7 > lower.length()) throw new IOException("Invalid Bech32 separator position");
    String hrp = lower.substring(0, sep);
    int dataLen = lower.length() - sep - 1;
    byte[] dataAndChecksum = new byte[dataLen];
    for (int i = 0; i < dataLen; i++) {
      char c = lower.charAt(sep + 1 + i);
      int val = (c < 128) ? BECH32_REV[c] : -1;
      if (val < 0) throw new IOException("Invalid Bech32 data character");
      dataAndChecksum[i] = (byte) val;
    }
    byte[] hrpExp = bech32HrpExpand(hrp);
    byte[] check = new byte[hrpExp.length + dataAndChecksum.length];
    System.arraycopy(hrpExp, 0, check, 0, hrpExp.length);
    System.arraycopy(dataAndChecksum, 0, check, hrpExp.length, dataAndChecksum.length);
    if (bech32Polymod(check) != 1) throw new IOException("Invalid Bech32 checksum");
    return new Bech32Decoded(hrp, Arrays.copyOf(dataAndChecksum, dataLen - 6));
  }

  private static byte[] convertBits(byte[] data, int fromBits, int toBits, boolean pad) {
    int acc = 0;
    int bits = 0;
    int maxv = (1 << toBits) - 1;
    ByteArrayOutputStream out = new ByteArrayOutputStream((data.length * fromBits) / toBits + 1);
    for (byte b : data) {
      int value = b & 0xFF;
      if ((value >>> fromBits) != 0) throw new IllegalArgumentException("Invalid bit group");
      acc = (acc << fromBits) | value;
      bits += fromBits;
      while (bits >= toBits) {
        bits -= toBits;
        out.write((acc >>> bits) & maxv);
      }
    }
    if (pad) {
      if (bits > 0) out.write((acc << (toBits - bits)) & maxv);
    } else if (bits >= fromBits || ((acc << (toBits - bits)) & maxv) != 0) {
      throw new IllegalArgumentException("Invalid Bech32 bit padding");
    }
    return out.toByteArray();
  }

  // ---- Helpers ----

  private static String b64NoPadEncode(byte[] raw) {
    return Base64.getEncoder().withoutPadding().encodeToString(raw);
  }

  private static byte[] b64NoPadDecodeStrict(String b64) throws IOException {
    if (b64.indexOf('=') >= 0) throw new IOException("Non-canonical padded Base64 in age header");
    try {
      byte[] decoded = Base64.getDecoder().decode(b64);
      if (!b64.equals(b64NoPadEncode(decoded))) {
        throw new IOException("Non-canonical Base64 encoding in age header");
      }
      return decoded;
    } catch (IllegalArgumentException bad) {
      throw new IOException("Invalid Base64 in age header", bad);
    }
  }

  private static int parseWorkFactorStrict(String s) throws IOException {
    if (s == null || s.isEmpty() || s.length() > 2 || (s.length() > 1 && s.charAt(0) == '0')) {
      throw new IOException("Invalid scrypt work factor format");
    }
    for (int i = 0; i < s.length(); i++) {
      if (s.charAt(i) < '0' || s.charAt(i) > '9') throw new IOException("Non-numeric scrypt work factor");
    }
    int wf = Integer.parseInt(s);
    if (wf < MIN_SCRYPT_WORK_FACTOR || wf > MAX_SCRYPT_WORK_FACTOR) {
      throw new IOException("Unsupported scrypt work factor: " + wf);
    }
    return wf;
  }

  private static void validateStanzaToken(String token) throws IOException {
    if (token.isEmpty()) throw new IOException("Empty stanza token");
    for (int i = 0; i < token.length(); i++) {
      char c = token.charAt(i);
      if (c < 33 || c > 126) throw new IOException("Invalid ASCII character in stanza header");
    }
  }

  private static boolean startsWith(byte[] data, byte[] prefix) {
    if (data.length < prefix.length) return false;
    for (int i = 0; i < prefix.length; i++) {
      if (data[i] != prefix[i]) return false;
    }
    return true;
  }

  private static int findByte(byte[] data, byte target, int from, int limit) {
    for (int i = from; i < limit; i++) {
      if (data[i] == target) return i;
    }
    return -1;
  }

  private static boolean isAllZero(byte[] bytes) {
    int acc = 0;
    for (byte b : bytes) acc |= (b & 0xFF);
    return acc == 0;
  }

  static byte[] charsToUtf8(char[] chars) {
    java.nio.ByteBuffer bb = StandardCharsets.UTF_8.encode(java.nio.CharBuffer.wrap(chars));
    byte[] out = new byte[bb.remaining()];
    bb.get(out);
    if (bb.hasArray()) Arrays.fill(bb.array(), (byte) 0);
    return out;
  }
}
