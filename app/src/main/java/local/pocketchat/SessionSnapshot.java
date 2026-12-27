package local.pocketchat;

import java.io.IOException;
import java.util.List;
import org.json.*;

final class SessionSnapshot {
  final String syncUuid;
  final long generation;
  final List<String> tabs;
  final int activeIndex;

  SessionSnapshot(String uuid, long generation, List<String> tabs, int index) {
    this.syncUuid = uuid;
    this.generation = generation;
    this.tabs = List.copyOf(tabs);
    this.activeIndex = Math.max(0, Math.min(tabs.size() - 1, index));
  }

  boolean owns(String uuid, long current) { return generation == current && syncUuid.equals(uuid); }

  static final class Committed {
    final String json, peer;
    final long revision;
    Committed(JSONObject value, String peer) {
      json = value.toString();
      this.peer = peer;
      revision = value.optLong("revision");
    }
  }

  Committed apply(JSONObject existing, CookieCapture.Success cookies, String peer) throws IOException {
    if (!syncUuid.equals(existing.opt("syncUuid"))) throw new IOException("Session mismatch");
    try {
      existing.put("tabs", J.obj("activeIndex", activeIndex, "urls", new JSONArray(tabs)));
      if (cookies != null) existing.put("cookies", LumaLinkProtocol.entriesToSyncCookies(cookies.entries));
      existing.put("revision", Math.addExact(existing.optLong("revision", 1), 1));
      existing.put("updatedAtMs", System.currentTimeMillis());
      return new Committed(existing, peer);
    } catch (JSONException | ArithmeticException failure) { throw new IOException("Invalid session"); }
  }
}
