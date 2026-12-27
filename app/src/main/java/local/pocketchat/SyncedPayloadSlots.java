package local.pocketchat;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.json.JSONException;
import org.json.JSONObject;

/** SecretStore names for desktop environments, independent of local profile slots. */
final class SyncedPayloadSlots {
  private SyncedPayloadSlots() {}

  enum State { PRESENT, SUMMARY_ONLY, MISSING, FAILED }
  enum ErrorCode { STORAGE, MALFORMED, WRONG_OWNER }
  static final class PayloadRead {
    final State state;
    final JSONObject value;
    final ErrorCode error;
    PayloadRead(State state, JSONObject value, ErrorCode error) {
      this.state = state; this.value = value; this.error = error;
    }
  }

  static PayloadRead read(String uuid, boolean summary, byte[] owned) {
    if (owned == null) return new PayloadRead(summary ? State.SUMMARY_ONLY : State.MISSING, null, null);
    try {
      JSONObject value = decodeOwned(uuid, owned);
      return value == null ? new PayloadRead(State.FAILED, null, ErrorCode.WRONG_OWNER)
          : new PayloadRead(State.PRESENT, value, null);
    } catch (JSONException invalid) { return new PayloadRead(State.FAILED, null, ErrorCode.MALFORMED); }
  }

  static final class Incomplete extends java.io.IOException {
    Incomplete(int count) { super("有 " + count + " 个已保存环境无法读取，已停止备份"); }
  }

  static java.util.List<JSONObject> complete(java.util.List<PayloadRead> reads) throws Incomplete {
    java.util.List<JSONObject> values = new java.util.ArrayList<>();
    int failures = 0;
    for (PayloadRead r : reads) {
      if (r.state == State.PRESENT) values.add(r.value);
      else if (r.state != State.SUMMARY_ONLY) failures++;
    }
    if (failures > 0) throw new Incomplete(failures);
    return values;
  }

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
