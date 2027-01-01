package local.pocketchat;

import android.content.Context;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Storage-thread preparation. Persist the replacement marker before injecting any cookies. */
final class SyncedBrowserTarget {
  static final String COOKIE_VERSIONS="synced-cookie-versions";
  static final class InvalidRoute extends IOException {
    private static final long serialVersionUID = 1L;
  }

  final String start;
  final List<String> urls;
  final int selected;
  final List<String[]> headers;
  final SyncedBrowserSession.Cookies mode;
  final JSONObject standard;

  SyncedBrowserTarget(Context host, String uuid, String explicitUrl, boolean handoff,
      JSONObject payload, SyncedEnvironmentCatalog.Record owner) throws IOException {
    urls = new ArrayList<>();
    JSONObject saved = payload == null ? null : payload.optJSONObject("tabs");
    JSONArray rows = saved == null ? null : saved.optJSONArray("urls");
    int index = -1;
    for (int i=0; rows != null && i<rows.length(); i++) {
      String url = rows.optString(i, "");
      if (!BrowserAddressPolicy.allowed(url)) continue;
      if (i == saved.optInt("activeIndex")) index = urls.size();
      urls.add(url);
    }
    selected = index;
    start = resolveStartUrl(explicitUrl, payload, owner);
    headers = new ArrayList<>();
    var versions = host.getSharedPreferences(COOKIE_VERSIONS, 0);
    mode = SyncedBrowserSession.plan(handoff, payload != null && owner != null,
        owner == null ? "" : owner.payloadToken, versions.getString(uuid, null));
    // Persist before mutating the profile. A failed handoff must never turn into a merge on retry.
    if (handoff && !versions.edit().putString(uuid, SyncedBrowserSession.REPLACING).commit())
      throw new IOException("无法记录接力状态");
    if (mode != SyncedBrowserSession.Cookies.KEEP) {
      for (var cookie : LumaLinkProtocol.syncCookiesToEntries(payload.optJSONArray("cookies"))) {
        String url = BrowserCookieCodec.targetUrl(cookie), line = BrowserCookieCodec.toSetCookieHeader(cookie);
        if (url.isEmpty() || line.isEmpty()) throw new IOException("Cookie 格式无效");
        headers.add(new String[]{url, line});
      }
    }
    JSONObject net = payload == null ? null : payload.optJSONObject("network");
    standard = net == null ? null : net.optJSONObject("standard");
    if ((payload != null && !payload.isNull("network") && net == null)
        || (net != null && !net.isNull("standard") && (standard == null || standard.length() == 0))) {
      throw new InvalidRoute();
    }
  }

  private static String resolveStartUrl(String explicitUrl, JSONObject payload, SyncedEnvironmentCatalog.Record record) {
    if (explicitUrl != null && BrowserAddressPolicy.allowed(explicitUrl)) return explicitUrl;
    if (payload != null) {
      JSONObject tabs = payload.optJSONObject("tabs");
      if (tabs != null) {
        JSONArray urls = tabs.optJSONArray("urls");
        int idx = Math.max(0, tabs.optInt("activeIndex", 0));
        if (urls != null && urls.length() > 0) {
          String u = urls.optString(Math.min(idx, urls.length() - 1), "");
          if (BrowserAddressPolicy.allowed(u)) return u;
        }
      }
      JSONObject id = payload.optJSONObject("identity");
      if (id != null) {
        String h = id.optString("homeUrl", "");
        if (BrowserAddressPolicy.allowed(h)) return h;
      }
    }
    return record != null && BrowserAddressPolicy.allowed(record.homeUrl)
        ? record.homeUrl
        : BrowserAddressPolicy.home();
  }

}
