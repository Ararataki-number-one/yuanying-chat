package local.pocketchat;

import java.util.List;
import org.json.*;

abstract class CookieCapture {
  static final class Success extends CookieCapture {
    final List<BrowserCookieCodec.Entry> entries;
    Success(List<BrowserCookieCodec.Entry> entries) { this.entries = List.copyOf(entries); }
  }
  static final class Failure extends CookieCapture {}

  static CookieCapture parse(boolean ok, String raw) {
    if (!ok || raw == null) return new Failure();
    try {
      JSONTokener reader = new JSONTokener(raw);
      Object value = reader.nextValue();
      if (reader.nextClean() != 0 || !(value instanceof JSONObject)) return new Failure();
      JSONObject obj = (JSONObject) value;
      if (obj.has("error")) return new Failure();
      if (obj.has("result")) obj = obj.getJSONObject("result");
      JSONArray rows = obj.getJSONArray("cookies");
      List<BrowserCookieCodec.Entry> cookies = BrowserCookieCodec.parseCdpCookies(obj.toString());
      // Reject truncated or unrepresentable captures rather than replacing a complete cache.
      return cookies.size() == rows.length() ? new Success(cookies) : new Failure();
    } catch (Exception malformed) { return new Failure(); }
  }
}
