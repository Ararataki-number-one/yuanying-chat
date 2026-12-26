package local.pocketchat;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.json.JSONException;
import org.json.JSONObject;

/** SecretStore names for desktop environments, independent of local profile slots. */
final class SyncedPayloadSlots {
  private SyncedPayloadSlots() {}

  static String secretSlotKey(String uuid) {
    return slot(Sha256.hash(uuid));
  }

  static String legacySecretSlotKey(String uuid) {
    // 4.5.0 encoded only the first twelve bytes. This key does not establish ownership.
    String hex = Sha256.hex(uuid.getBytes(StandardCharsets.UTF_8));
    return slot(hex.substring(0, Math.min(24, hex.length())));
  }

  private static String slot(String hex) {
    StringBuilder alpha = new StringBuilder("pc-env-");
    for (int i = 0; i < hex.length(); i++) {
      char c = hex.charAt(i);
      alpha.append(c >= '0' && c <= '9' ? (char) ('g' + (c - '0')) : c);
    }
    return alpha.toString();
  }

  static JSONObject decodeOwned(String uuid, byte[] raw) throws JSONException {
    if (raw == null) return null;
    try {
      JSONObject payload = new JSONObject(new String(raw, StandardCharsets.UTF_8));
      return uuid.equals(payload.opt("syncUuid")) ? payload : null;
    } finally {
      Arrays.fill(raw, (byte) 0);
    }
  }
}
