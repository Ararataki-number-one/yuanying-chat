package local.pocketchat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

/** Pure-JVM verification suite for AgeV1Codec (RFC 7748, RFC 7914 scrypt, Bech32, STREAM ChaCha20-Poly1305). */
public final class AgeV1CodecTest {
  private static void check(boolean cond, String msg) {
    if (!cond) throw new AssertionError("AgeV1CodecTest failed: " + msg);
  }

  private static byte[] hex(String h) {
    byte[] out = new byte[h.length() / 2];
    for (int i = 0; i < out.length; i++) {
      out[i] = (byte) Integer.parseInt(h.substring(i * 2, i * 2 + 2), 16);
    }
    return out;
  }

  private static void testRfc7748X25519Vectors() {
    // RFC 7748 Section 6.1 official test vectors
    byte[] alicePriv = hex("77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a");
    byte[] alicePubExpected = hex("8520f0098930a754748b7ddcb43ef75a0dbf3a0d26381af4eba4a98eaa9b4e6a");
    byte[] bobPriv = hex("5dab087e624a8a4b79e17f8b83800ee66f3bb1292618b6fd1c2f8b27ff88e0eb");
    byte[] bobPubExpected = hex("de9edb7d7b7dc1b4d35b61c2ece435373f8343c85b78674dadfc7e146f882b4f");
    byte[] sharedExpected = hex("4a5d9d5ba4ce2de1728e3bf480350f25e07e21c947d19e3376f09b3c1e161742");

    byte[] base = new byte[32];
    base[0] = 9;
    byte[] alicePub = AgeV1Codec.x25519ScalarMult(alicePriv, base);
    byte[] bobPub = AgeV1Codec.x25519ScalarMult(bobPriv, base);
    check(Arrays.equals(alicePub, alicePubExpected), "Alice X25519 public key mismatch");
    check(Arrays.equals(bobPub, bobPubExpected), "Bob X25519 public key mismatch");
    check(Arrays.equals(AgeV1Codec.x25519ScalarMult(alicePriv, bobPub), sharedExpected), "Alice->Bob shared secret mismatch");
    check(Arrays.equals(AgeV1Codec.x25519ScalarMult(bobPriv, alicePub), sharedExpected), "Bob->Alice shared secret mismatch");
  }

  private static void testRfc7914ScryptVector() throws Exception {
    // RFC 7914 Section 12 test vector #1: P="", S="", N=16, r=1, p=1, dkLen=64
    byte[] dk = AgeV1Codec.scrypt(new byte[0], new byte[0], 16, 1, 1, 64);
    byte[] expected = hex(
        "77d6576238657b203b19ca42c18a0497f16b4844e3074ae8dfdffa3fede21442"
            + "fcd0069ded0948f8326a753a0fc81f17e8d3e0fb2e0d3628cf35e20c38d18906");
    check(Arrays.equals(dk, expected), "RFC 7914 scrypt test vector #1 mismatch");

    // RFC 7914 test vector #2: P="password", S="NaCl", N=1024, r=8, p=16, dkLen=64
    byte[] dk2 = AgeV1Codec.scrypt("password".getBytes(StandardCharsets.US_ASCII),
        "NaCl".getBytes(StandardCharsets.US_ASCII), 1024, 8, 16, 64);
    byte[] expected2 = hex(
        "fdbabe1c9d3472007856e7190d01e9fe7c6ad7cbc8237830e77376634b373162"
            + "2eaf30d92e22a3886ff109279d9830dac727afb94a83ee6d8360cbdfa2cc0640");
    check(Arrays.equals(dk2, expected2), "RFC 7914 scrypt test vector #2 mismatch");
  }

  private static void testPassphraseAndArmor() throws Exception {
    byte[] msg = "LumaBrowse × PocketChat age v1 passphrase payload 测试数据!".getBytes(StandardCharsets.UTF_8);
    char[] pass = "PocketChat-Luma-2026!".toCharArray();

    byte[] ct = AgeV1Codec.encryptWithPassphrase(msg, pass, 10);
    check(AgeV1Codec.isAgeV1File(ct), "Binary age probe must be true");
    check(Arrays.equals(msg, AgeV1Codec.decryptWithPassphrase(ct, pass)), "Passphrase roundtrip failed");

    // ASCII armor roundtrip
    byte[] armored = AgeV1Codec.armor(ct).getBytes(StandardCharsets.US_ASCII);
    check(AgeV1Codec.isAgeV1File(armored), "Armored age probe must be true");
    check(Arrays.equals(msg, AgeV1Codec.decryptWithPassphrase(armored, pass)), "Armored decrypt failed");

    // Wrong passphrase must fail
    boolean rejected = false;
    try {
      AgeV1Codec.decryptWithPassphrase(ct, "WrongPassphrase!".toCharArray());
    } catch (IOException expected) {
      rejected = true;
    }
    check(rejected, "Wrong passphrase must be rejected");

    // Tampered payload byte must fail authentication
    byte[] tampered = ct.clone();
    tampered[tampered.length - 1] ^= 0x01;
    boolean tamperRejected = false;
    try {
      AgeV1Codec.decryptWithPassphrase(tampered, pass);
    } catch (IOException expected) {
      tamperRejected = true;
    }
    check(tamperRejected, "Tampered ciphertext must be rejected");
  }

  private static void testX25519AndStreamBoundaries() throws Exception {
    AgeV1Codec.X25519KeyPair kp1 = AgeV1Codec.generateX25519KeyPair();
    AgeV1Codec.X25519KeyPair kp2 = AgeV1Codec.generateX25519KeyPair();
    check(kp1.recipient.startsWith("age1"), "Recipient must start with age1");
    check(kp1.identity.startsWith("AGE-SECRET-KEY-1"), "Identity must start with AGE-SECRET-KEY-1");
    check(Arrays.equals(kp1.publicKey, AgeV1Codec.parseX25519Recipient(kp1.recipient)), "Bech32 pub roundtrip");
    check(Arrays.equals(kp1.secretKey, AgeV1Codec.parseX25519Identity(kp1.identity)), "Bech32 sec roundtrip");

    // Test 0-byte, exact 64 KiB boundary, and multi-chunk 150 KiB payloads
    int[] sizes = {0, 1, 65535, 65536, 65537, 150000};
    for (int sz : sizes) {
      byte[] plain = new byte[sz];
      for (int i = 0; i < sz; i++) plain[i] = (byte) ((i * 31 + 17) & 0xFF);
      byte[] ct = AgeV1Codec.encryptWithX25519Recipients(plain, List.of(kp1.recipient, kp2.recipient));
      check(Arrays.equals(plain, AgeV1Codec.decryptWithX25519Identity(ct, kp1.identity)), "X25519 kp1 failed size=" + sz);
      check(Arrays.equals(plain, AgeV1Codec.decryptWithX25519Identity(ct, kp2.identity)), "X25519 kp2 failed size=" + sz);
    }

    // Unrelated identity must be rejected
    AgeV1Codec.X25519KeyPair kp3 = AgeV1Codec.generateX25519KeyPair();
    byte[] ct = AgeV1Codec.encryptWithX25519Recipients("secret".getBytes(StandardCharsets.UTF_8), List.of(kp1.recipient));
    boolean rejected = false;
    try {
      AgeV1Codec.decryptWithX25519Identity(ct, kp3.identity);
    } catch (IOException expected) {
      rejected = true;
    }
    check(rejected, "Unrelated X25519 identity must be rejected");
  }

  public static void main(String[] args) throws Exception {
    testRfc7748X25519Vectors();
    testRfc7914ScryptVector();
    testPassphraseAndArmor();
    testX25519AndStreamBoundaries();
    System.out.println("  [OK] AgeV1CodecTest (RFC 7748 + RFC 7914 + scrypt + X25519 + Armor + 64KiB STREAM boundaries)");
  }
}
