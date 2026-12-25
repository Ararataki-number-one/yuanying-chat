package local.pocketchat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Standalone host CLI for cross-verifying Android AgeV1Codec & .lpenv bundles directly against
 * LumaBrowse-v2's Rust {@code age 0.13} implementation.
 */
public final class LpenvCrossTestCli {
  public static void main(String[] args) throws Exception {
    if (args.length < 1) {
      System.err.println("Usage: encrypt-pass|decrypt-pass|encrypt-x25519|decrypt-x25519|gen-x25519|verify-lpenv ...");
      System.exit(2);
    }
    switch (args[0]) {
      case "gen-x25519": {
        AgeV1Codec.X25519KeyPair kp = AgeV1Codec.generateX25519KeyPair();
        System.out.println("RECIPIENT=" + kp.recipient);
        System.out.println("IDENTITY=" + kp.identity);
        break;
      }
      case "encrypt-pass": {
        // encrypt-pass <inFile> <outFile> <passphrase> [workFactor]
        byte[] in = Files.readAllBytes(Path.of(args[1]));
        int wf = args.length >= 5 ? Integer.parseInt(args[4]) : AgeV1Codec.DEFAULT_SCRYPT_WORK_FACTOR;
        byte[] out = AgeV1Codec.encryptWithPassphrase(in, args[3].toCharArray(), wf);
        Files.write(Path.of(args[2]), out);
        System.out.println("OK bytes=" + out.length);
        break;
      }
      case "decrypt-pass": {
        // decrypt-pass <inFile> <outFile> <passphrase>
        byte[] in = Files.readAllBytes(Path.of(args[1]));
        byte[] out = AgeV1Codec.decryptWithPassphrase(in, args[3].toCharArray());
        Files.write(Path.of(args[2]), out);
        System.out.println("OK bytes=" + out.length);
        break;
      }
      case "encrypt-x25519": {
        // encrypt-x25519 <inFile> <outFile> <age1...>
        byte[] in = Files.readAllBytes(Path.of(args[1]));
        byte[] out = AgeV1Codec.encryptWithX25519Recipients(in, List.of(args[3]));
        Files.write(Path.of(args[2]), out);
        System.out.println("OK bytes=" + out.length);
        break;
      }
      case "decrypt-x25519": {
        // decrypt-x25519 <inFile> <outFile> <AGE-SECRET-KEY-1...>
        byte[] in = Files.readAllBytes(Path.of(args[1]));
        byte[] out = AgeV1Codec.decryptWithX25519Identity(in, args[3]);
        Files.write(Path.of(args[2]), out);
        System.out.println("OK bytes=" + out.length);
        break;
      }
      case "verify-lpenv": {
        // verify-lpenv <lpenvFile> <passphrase>
        byte[] in = Files.readAllBytes(Path.of(args[1]));
        LumaLinkProtocol.LpenvBundle bundle = LumaLinkProtocol.decryptLpenvWithPassphrase(in, args[2].toCharArray());
        System.out.println("OK " + bundle.summaryText());
        break;
      }
      default:
        throw new IllegalArgumentException("Unknown command: " + args[0]);
    }
  }
}
