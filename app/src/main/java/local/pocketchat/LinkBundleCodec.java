package local.pocketchat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import static local.pocketchat.LumaLinkProtocol.*;

final class LinkBundleCodec {
  private LinkBundleCodec() {}

  static byte[] encryptLpenvWithPassphrase(List<JSONObject> environments, char[] passphrase) throws IOException {
    return encryptLpenvWithPassphrase(environments, passphrase, AgeV1Codec.DEFAULT_SCRYPT_WORK_FACTOR);
  }

  static byte[] encryptLpenvWithPassphrase(List<JSONObject> environments, char[] passphrase, int workFactor)
      throws IOException {
    byte[] gz = serializeAndGzipLpenv(environments);
    try {
      return AgeV1Codec.encryptWithPassphrase(gz, passphrase, workFactor);
    } finally {
      Arrays.fill(gz, (byte) 0);
    }
  }

  static byte[] encryptLpenvWithX25519(List<JSONObject> environments, List<String> recipients) throws IOException {
    byte[] gz = serializeAndGzipLpenv(environments);
    try {
      return AgeV1Codec.encryptWithX25519Recipients(gz, recipients);
    } finally {
      Arrays.fill(gz, (byte) 0);
    }
  }

  static LpenvBundle decryptLpenvWithPassphrase(byte[] ciphertext, char[] passphrase) throws IOException {
    byte[] gz = AgeV1Codec.decryptWithPassphrase(ciphertext, passphrase);
    try {
      return gunzipAndParseLpenv(gz);
    } finally {
      Arrays.fill(gz, (byte) 0);
    }
  }

  static LpenvBundle decryptLpenvWithX25519(byte[] ciphertext, String identity) throws IOException {
    byte[] gz = AgeV1Codec.decryptWithX25519Identity(ciphertext, identity);
    try {
      return gunzipAndParseLpenv(gz);
    } finally {
      Arrays.fill(gz, (byte) 0);
    }
  }

  static byte[] serializeAndGzipLpenv(List<JSONObject> environments) throws IOException {
    if (environments == null || environments.isEmpty()) {
      throw new IOException("Cannot export empty .lpenv bundle");
    }
    JSONArray arr = new JSONArray();
    for (JSONObject env : environments) {
      arr.put(normalizeSyncedEnvPayload(env));
    }
    JSONObject root = J.obj(
        "schema", SCHEMA_BUNDLE_V2,
        "exportedAtMs", System.currentTimeMillis(),
        "environments", arr);
    return BundleLimits.compress(root.toString());
  }

  static LpenvBundle gunzipAndParseLpenv(byte[] maybeGzip) throws IOException {
    BundleLimits.Layer.GZIP.check(maybeGzip.length);
    byte[] jsonBytes = maybeGzip.length >= 2 && maybeGzip[0] == (byte) 0x1f && maybeGzip[1] == (byte) 0x8b
        ? BundleLimits.expand(maybeGzip) : maybeGzip;
    try {
      JSONObject root = new JSONObject(new String(jsonBytes, StandardCharsets.UTF_8));
      String schema = root.optString("schema", "");
      if (!SCHEMA_BUNDLE_V2.equals(schema)) {
        throw new IOException("Unsupported .lpenv schema: " + schema);
      }
      long exportedAtMs = root.optLong("exportedAtMs", 0L);
      JSONArray arr = root.optJSONArray("environments");
      if (arr == null || arr.length() == 0) {
        throw new IOException(".lpenv bundle contains no environments");
      }
      List<JSONObject> envs = new ArrayList<>(arr.length());
      for (int i = 0; i < arr.length(); i++) {
        envs.add(normalizeSyncedEnvPayload(arr.optJSONObject(i)));
      }
      return new LpenvBundle(exportedAtMs, envs);
    } catch (JSONException e) {
      throw new IOException("Malformed JSON inside .lpenv bundle", e);
    } finally {
      Arrays.fill(jsonBytes, (byte) 0);
    }
  }
}
