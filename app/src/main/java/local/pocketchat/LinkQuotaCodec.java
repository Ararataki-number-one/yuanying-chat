package local.pocketchat;

import java.util.*;
import org.json.*;
import static local.pocketchat.LinkEvents.*;

final class LinkQuotaCodec {
  private LinkQuotaCodec() {}

  static JSONObject switchParams(String action, String id, int seconds, String strategy) {
    return J.obj("action", action, "accountId", id, "cooldownSec", seconds, "strategy", strategy);
  }

  static String safe(String text) {
    String value = text.trim();
    if (value.length() > 80 || value.matches("(?is).*(?:bearer\\s+|sk-[a-z0-9_-]{8,}|AIza[a-z0-9_-]{12,}|[a-z0-9_=-]{32,}|https?://|[\\r\\n]).*"))
      return "已隐藏";
    return value;
  }

  static long metric(JSONObject source, String field) {
    return source.isNull(field) ? -1L : Math.max(-1L, source.optLong(field, -1L));
  }
}
