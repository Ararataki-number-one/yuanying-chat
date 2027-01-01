package local.pocketchat;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import static local.pocketchat.LumaLinkProtocol.*;

final class LinkEnvironmentCodec {
  private LinkEnvironmentCodec() {}

  /**
   * Normalizes a {@code SyncedEnvPayload} JSON object while preserving {@code fingerprints.desktop}
   * and {@code fingerprints.mobile} 100% verbatim (zero field stripping or mutation).
   */
  static JSONObject normalizeSyncedEnvPayload(JSONObject raw) throws IOException {
    if (raw == null) throw new IOException("SyncedEnvPayload is null");
    String syncUuid = raw.optString("syncUuid", "").trim();
    if (syncUuid.isEmpty()) throw new IOException("SyncedEnvPayload missing syncUuid");
    JSONObject copy;
    try {
      copy = new JSONObject(raw.toString());
      copy.put("schema", SCHEMA_ENV_V2);
      copy.put("syncUuid", syncUuid);
      copy.put("revision", Math.max(0L, raw.optLong("revision", 0L)));
      copy.put("updatedAtMs", Math.max(0L, raw.optLong("updatedAtMs", System.currentTimeMillis())));
      if (!copy.has("identity") || copy.optJSONObject("identity") == null) {
        copy.put("identity", J.obj("name", "未命名环境"));
      }
      if (!copy.has("fingerprints") || copy.optJSONObject("fingerprints") == null) {
        copy.put("fingerprints", new JSONObject());
      }
      if (copy.has("cookies")) {
        copy.put("cookies", normalizeSyncCookies(copy.optJSONArray("cookies")));
      } else {
        copy.put("cookies", new JSONArray());
      }
      if (copy.has("vault") && copy.optJSONArray("vault") != null) {
        JSONArray inVault = copy.optJSONArray("vault");
        JSONArray normVault = new JSONArray();
        for (int i = 0; i < inVault.length(); i++) {
          SyncVaultEntry e = SyncVaultEntry.fromJson(inVault.optJSONObject(i));
          if (e != null) normVault.put(e.toJson());
        }
        copy.put("vault", normVault);
      } else {
        copy.put("vault", new JSONArray());
      }
      if (!copy.has("bookmarks") || copy.optJSONArray("bookmarks") == null) {
        copy.put("bookmarks", new JSONArray());
      }
      if (!copy.has("tabs") || copy.optJSONObject("tabs") == null) {
        copy.put("tabs", J.obj("activeIndex", 0, "urls", new JSONArray()));
      }
    } catch (JSONException e) {
      throw new IOException("Malformed SyncedEnvPayload JSON", e);
    }
    return copy;
  }

  static JSONObject preserveDesktopFingerprint(JSONObject existingPayload, JSONObject updatedPayload)
      throws IOException {
    JSONObject normalized = normalizeSyncedEnvPayload(updatedPayload);
    if (existingPayload == null) return normalized;
    JSONObject existingFp = existingPayload.optJSONObject("fingerprints");
    if (existingFp != null && existingFp.has("desktop") && !existingFp.isNull("desktop")) {
      try {
        JSONObject fp = normalized.optJSONObject("fingerprints");
        if (fp == null) {
          fp = new JSONObject();
          normalized.put("fingerprints", fp);
        }
        Object desktopRaw = existingFp.get("desktop");
        fp.put("desktop", desktopRaw instanceof JSONObject
            ? new JSONObject(desktopRaw.toString())
            : desktopRaw);
      } catch (JSONException e) {
        throw new IOException("Failed to preserve desktop fingerprint", e);
      }
    }
    return normalized;
  }

  static JSONObject buildLocalSlotPayload(String syncUuid, String name, String group, String note,
      boolean favorite, String homeUrl, List<BrowserCookieCodec.Entry> cookies,
      List<SyncVaultEntry> vaultEntries, JSONArray bookmarks, JSONObject mobileFingerprint,
      String proxyUrl, List<String> openUrls) throws IOException {
    JSONObject identity = J.obj(
        "name", (name == null || name.isBlank()) ? "PocketChat 环境" : name.trim(),
        "group", group == null ? "" : group.trim(),
        "note", note == null ? "" : note.trim(),
        "tags", new JSONArray(),
        "color", 1,
        "favorite", favorite,
        "homeUrl", (homeUrl == null || homeUrl.isBlank()) ? BrowserAddressPolicy.home() : homeUrl.trim(),
        "startupPages", new JSONArray(),
        "restoreTabs", true,
        "pageZoomPercent", 100);

    JSONObject fingerprints = new JSONObject();
    try {
      fingerprints.put("sharedPolicy", J.obj(
          "timezoneMode", "auto",
          "languageMode", "auto",
          "geolocationMode", "prompt",
          "webrtcPolicy", "disabled",
          "doNotTrack", "default",
          "protections", J.obj("canvas", true, "webgl", true, "audio", true, "clientRects", true)));
      if (mobileFingerprint != null) fingerprints.put("mobile", mobileFingerprint);
    } catch (JSONException ignored) {}

    JSONArray vaultArr = new JSONArray();
    if (vaultEntries != null) {
      for (SyncVaultEntry e : vaultEntries) if (e != null) vaultArr.put(e.toJson());
    }

    JSONObject network = J.obj("preferPcTunnel", true, "fallbackMode", "standard");
    if (proxyUrl != null && !proxyUrl.trim().isEmpty()) {
      try {
        java.net.URI u = new java.net.URI(proxyUrl.trim());
        String scheme = u.getScheme() == null ? "http" : u.getScheme().toLowerCase(Locale.ROOT);
        if ("socks".equals(scheme)) scheme = "socks5";
        if (u.getHost() != null && u.getPort() > 0) {
          network.put("standard", J.obj("scheme", scheme, "host", u.getHost(), "port", u.getPort()));
        }
      } catch (Exception ignored) {}
    }

    JSONArray urlArr = new JSONArray();
    if (openUrls != null) {
      for (String u : openUrls) if (u != null && !u.trim().isEmpty()) urlArr.put(u.trim());
    }

    JSONObject payload = J.obj(
        "schema", SCHEMA_ENV_V2,
        "syncUuid", syncUuid,
        "revision", 1L,
        "updatedAtMs", System.currentTimeMillis(),
        "identity", identity,
        "fingerprints", fingerprints,
        "cookies", entriesToSyncCookies(cookies),
        "vault", vaultArr,
        "bookmarks", bookmarks == null ? new JSONArray() : bookmarks,
        "network", network,
        "tabs", J.obj("activeIndex", 0, "urls", urlArr));
    return normalizeSyncedEnvPayload(payload);
  }
}
