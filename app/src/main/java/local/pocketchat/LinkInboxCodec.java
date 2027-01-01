package local.pocketchat;

import java.io.IOException;
import org.json.JSONObject;
import static local.pocketchat.LumaLinkProtocol.*;

final class LinkInboxCodec {
  private LinkInboxCodec() {}

  static boolean isScopedEnvInbox(String scope) {
    if (scope == null) return false;
    String s = scope.trim();
    return !s.isEmpty() && !SCOPE_CLIPBOARD.equalsIgnoreCase(s);
  }

  static boolean allowsSystemClipboardWrite(String scope) {
    return !isScopedEnvInbox(scope) && SCOPE_CLIPBOARD.equalsIgnoreCase(scope == null ? "" : scope.trim());
  }

  static InboxItem parseInboxItem(JSONObject o) throws IOException {
    if (o == null) throw new IOException("inbox.send payload is empty");
    String content = o.optString("content", "").trim();
    if (content.isEmpty()) throw new IOException("inbox.send content is empty");
    if (content.length() > 64 * 1024) throw new IOException("inbox.send content exceeds 64 KiB limit");
    return new InboxItem(
        o.optString("id", ""),
        o.optString("scope", SCOPE_CLIPBOARD),
        o.optString("kind", "text"),
        content,
        o.optString("title", ""),
        o.optLong("createdAtMs", System.currentTimeMillis()));
  }

  static JSONObject encode(InboxItem value) {
    return J.obj(
        "id", value.id,
        "scope", value.scope,
        "kind", value.kind,
        "content", value.content,
        "title", value.title,
        "createdAtMs", value.createdAtMs);
  }
}
