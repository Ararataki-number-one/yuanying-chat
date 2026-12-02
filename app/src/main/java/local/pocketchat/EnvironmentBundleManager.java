package local.pocketchat;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

/** Captures and restores encrypted full-environment (.pcenv) bundles across devices cleanly and atomically. */
final class EnvironmentBundleManager {
  private EnvironmentBundleManager() {}

  static final String PENDING_COOKIES_SLOT = "pending-bundle-cookies";

  static final class ExportOptions {
    boolean includeFingerprint = true;
    boolean includeNetwork = true;
    boolean includeAdBlock = true;
    boolean includeCookies = true;
    boolean includeBookmarks = true;
    boolean includeVault = false;
  }

  static EnvironmentBundleCodec.Bundle capture(Context context, int slot, ExportOptions opts, String cookiesJson) throws Exception {
    Context envCtx = Profiles.context(context, slot);
    ProfileCatalog catalog = ProfileCatalog.get(context);
    JSONObject row = catalog.item(slot);
    if (!EnvironmentWorkspacePolicy.eligible(row)) {
      throw new IOException("源环境不可用或正在维护");
    }
    EnvironmentBundleCodec.Bundle b = new EnvironmentBundleCodec.Bundle();
    b.envName = row.optString("name", "环境 " + (slot + 1)).trim();
    b.group = row.optString("group", "").trim();
    b.notes = row.optString("notes", "").trim();
    b.desktop = row.optBoolean("desktopSite", true);
    b.pageZoom = BrowserPreferences.pageZoom(envCtx);
    b.restoreTabs = BrowserPreferences.restoreTabs(envCtx);
    b.homeUrl = BrowserPreferences.home(envCtx);
    b.exportedAtMs = System.currentTimeMillis();
    b.appVersion = AppVersion.name(context);

    ExportOptions o = opts == null ? new ExportOptions() : opts;
    b.includeFingerprint = o.includeFingerprint;
    if (o.includeFingerprint) {
      try {
        JSONObject fp = ChromiumFingerprintStore.load(envCtx).spec();
        b.fingerprintSpecJson = fp == null ? "" : fp.toString();
      } catch (Exception ignored) {
        b.fingerprintSpecJson = "";
      }
    }

    b.includeNetwork = o.includeNetwork;
    if (o.includeNetwork) {
      NetworkDns.UserPolicy dns = NetworkDns.loadPolicy(context, slot);
      b.dnsMode = dns.mode;
      b.dnsCustomDohUrl = dns.customDoh;
      b.dnsForceRemote = dns.forceRemote;
      ProfileChatPrefs prefs = ProfileChatPrefs.read(envCtx, slot);
      b.networkMode = prefs.networkMode == null ? "" : prefs.networkMode;
      b.externalProxy = prefs.proxy == null ? "" : prefs.proxy;
      b.requireExternalVpn = prefs.requireExternalVpn;
      if ("internal".equals(b.networkMode)) {
        try {
          JSONObject net = new SecretStore(envCtx).settings();
          if (net != null && net.length() > 0) b.internalNetworkJson = net.toString();
        } catch (Exception ignored) {}
      }
    }

    b.includeAdBlock = o.includeAdBlock;
    if (o.includeAdBlock) {
      b.adBlockEnabled = BrowserPreferences.adBlockEnabled(envCtx);
      Set<String> wl = BrowserPreferences.adBlockWhitelist(envCtx);
      b.adBlockWhitelistCsv = BrowserTrackerBlocker.serializeWhitelist(wl);
    }

    b.includeCookies = o.includeCookies && cookiesJson != null && !cookiesJson.trim().isEmpty();
    if (b.includeCookies) {
      b.cookiesJson = cookiesJson;
    }

    b.includeBookmarks = o.includeBookmarks;
    if (o.includeBookmarks) {
      try {
        JSONArray bm = new BrowserLibrary(envCtx).list("bookmarks");
        if (bm != null && bm.length() > 0) b.bookmarksJson = bm.toString();
      } catch (Exception ignored) {}
    }

    b.includeVault = o.includeVault;
    if (o.includeVault) {
      List<EnvironmentVaultCodec.Entry> entries = EnvironmentVaultStore.load(context, slot);
      if (!entries.isEmpty()) b.vaultJson = EnvironmentVaultCodec.serialize(entries);
    }
    return b;
  }

  static int importIntoNewSlot(Context context, EnvironmentBundleCodec.Bundle bundle, String overrideName) throws Exception {
    if (bundle == null) throw new IOException("迁移包为空");
    ProfileCatalog catalog = ProfileCatalog.get(context);
    JSONObject targetRow = WindowHomeActivity.firstEmptySlot(catalog.list());
    if (targetRow == null) throw new IOException("环境槽位已满（最多 8 个），请先删除不用的环境");
    int target = targetRow.optInt("slot", -1);
    int generation = targetRow.optInt("generation", -1);
    if (target < 0 || generation < 0) throw new IOException("目标环境槽位暂不可用");

    EnvironmentResetActivity.verifyRoots(context, target);
    Context dest = Profiles.context(context, target);
    String finalName = (overrideName == null || overrideName.trim().isEmpty()) ? bundle.envName : overrideName.trim();
    if (finalName.isEmpty()) finalName = "环境 " + (target + 1);
    if (finalName.length() > 24) finalName = finalName.substring(0, 24);
    final String envTitle = finalName;

    synchronized (EnvironmentSpecRepository.GATES[target]) {
      catalog.createNew(target, generation, () -> {
        Profiles.FileCheck.requireUnusedBrowser(dest);
        catalog.writeNewPresentation(target, envTitle, bundle.group, bundle.notes, bundle.desktop, false);
        SharedPreferences prefs = dest.getSharedPreferences("chat", 0);
        SecretStore vault = new SecretStore(dest);
        Profiles.clearConfiguration(vault);

        SharedPreferences.Editor edit = EnvironmentEngine.stageNew(prefs.edit().clear())
            .putBoolean("environmentInitialized", true)
            .putBoolean("pageMode", true)
            .putFloat(BrowserPreferences.KEY_PAGE_ZOOM, BrowserPreferences.clampZoom(bundle.pageZoom))
            .putBoolean(BrowserPreferences.KEY_RESTORE_TABS, bundle.restoreTabs);
        if (bundle.homeUrl != null && !bundle.homeUrl.isEmpty() && BrowserAddressPolicy.allowed(bundle.homeUrl)) {
          edit.putString(BrowserPreferences.KEY_HOME, bundle.homeUrl);
        }
        if (bundle.includeAdBlock) {
          edit.putBoolean(BrowserPreferences.KEY_AD_BLOCK_ENABLED, bundle.adBlockEnabled);
          edit.putString(BrowserPreferences.KEY_AD_BLOCK_WHITELIST, bundle.adBlockWhitelistCsv == null ? "" : bundle.adBlockWhitelistCsv);
        }
        if (bundle.includeNetwork) {
          NetworkDns.savePolicy(context, target, bundle.dnsMode, bundle.dnsCustomDohUrl, bundle.dnsForceRemote);
          if ("external".equals(bundle.networkMode)) {
            edit.putString("networkMode", "external")
                .putString("proxy", bundle.externalProxy == null ? "" : bundle.externalProxy)
                .putBoolean("requireExternalVpn", bundle.requireExternalVpn)
                .putBoolean("networkConfigured", true);
          } else if ("internal".equals(bundle.networkMode) && bundle.internalNetworkJson != null && !bundle.internalNetworkJson.isEmpty()) {
            try {
              JSONObject netObj = new JSONObject(bundle.internalNetworkJson);
              NativeNetwork.validate(netObj);
              vault.save(netObj);
              edit.putString("networkMode", "internal").putBoolean("networkConfigured", true);
            } catch (Exception ignored) {
              // If subscription credentials aren't portable, leave unconfigured so user picks a local route safely.
            }
          }
        }
        if (!edit.commit()) throw new IOException("无法保存新环境偏好配置");
        ProfileChatPrefs.invalidate(target);

        EnvironmentSpec.Identity next = catalog.identity(target);
        new EnvironmentSpecRepository(dest).initializeCopy(next, BrowserIdentitySpec.legacy(bundle.desktop, 1).json());

        JSONObject fpJson = null;
        if (bundle.includeFingerprint && bundle.fingerprintSpecJson != null && !bundle.fingerprintSpecJson.isEmpty()) {
          try {
            fpJson = ChromiumFingerprintSpec.from(new JSONObject(bundle.fingerprintSpecJson)).json();
          } catch (Exception ignored) {}
        }
        if (fpJson == null) {
          fpJson = J.obj("schema", 1, "engine", "chromium", "display", bundle.desktop ? "desktop" : "mobile");
        }
        ChromiumFingerprintStore.initializeCopy(dest, next, fpJson);

        if (bundle.includeBookmarks && bundle.bookmarksJson != null && !bundle.bookmarksJson.isEmpty()) {
          try {
            JSONArray arr = new JSONArray(bundle.bookmarksJson);
            BrowserLibrary lib = new BrowserLibrary(dest);
            for (int i = arr.length() - 1; i >= 0; i--) {
              JSONObject row = arr.optJSONObject(i);
              if (row == null) continue;
              String url = row.optString("url", "");
              if (BrowserAddressPolicy.allowedResourceFast(url)) {
                lib.remember("bookmarks", url, row.optString("title", url), BrowserLibrary.limit("bookmarks"));
              }
            }
          } catch (Exception ignored) {}
        }

        if (bundle.includeVault && bundle.vaultJson != null && !bundle.vaultJson.isEmpty()) {
          List<EnvironmentVaultCodec.Entry> entries = EnvironmentVaultCodec.parse(bundle.vaultJson);
          if (!entries.isEmpty()) {
            EnvironmentVaultStore.save(context, target, entries);
          }
        }

        if (bundle.includeCookies && bundle.cookiesJson != null && !bundle.cookiesJson.isEmpty()) {
          List<BrowserCookieCodec.Entry> parsed = BrowserCookieCodec.parseImport(bundle.cookiesJson);
          if (!parsed.isEmpty()) {
            vault.put(PENDING_COOKIES_SLOT, BrowserCookieCodec.toJson(parsed).getBytes(StandardCharsets.UTF_8));
          }
        }
        return next;
      });
    }
    EnvironmentShortcutHelper.refreshDynamicShortcuts(context);
    return target;
  }

  /** Consumes staged encrypted cookies once when a freshly imported environment opens Chromium. */
  static List<BrowserCookieCodec.Entry> consumeStagedCookies(Context envContext) {
    try {
      SecretStore store = new SecretStore(envContext);
      byte[] raw = store.get(PENDING_COOKIES_SLOT);
      if (raw == null || raw.length == 0) return Collections.emptyList();
      store.remove(PENDING_COOKIES_SLOT);
      return BrowserCookieCodec.parseImport(new String(raw, StandardCharsets.UTF_8));
    } catch (Exception ignored) {
      return Collections.emptyList();
    }
  }
}
