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
  static final String DRAFT_COOKIES_SLOT = "draft-editor-cookies";
  static final String DRAFT_SEED_SLOT = "draft-editor-seed";
  private static final String PORTABLE_REGION = "pcenvPortableRegion";

  static final class StagedBatch {
    final String batchId;
    final String environmentId;
    final int generation;
    final List<BrowserCookieCodec.Entry> entries;

    StagedBatch(String batchId, String environmentId, int generation, List<BrowserCookieCodec.Entry> entries) {
      this.batchId = batchId == null ? "" : batchId;
      this.environmentId = environmentId == null ? "" : environmentId;
      this.generation = generation;
      this.entries = entries == null ? Collections.emptyList() : entries;
    }

    boolean isEmpty() {
      return entries.isEmpty();
    }

    static StagedBatch empty() {
      return new StagedBatch("", "", -1, Collections.emptyList());
    }
  }

  static final class ExportOptions {
    boolean portable;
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
    ExportOptions o = opts == null ? new ExportOptions() : opts;
    if (o.portable) {
      ChromiumFingerprintStore.State state = ChromiumFingerprintStore.load(envCtx);
      b.portableProfile = PortableFingerprint.export(ChromiumFingerprintSpec.from(state.spec()),
          state.seed, CefriumEngine.chromiumVersion());
      // Region is an imported display label. Never infer it from network state or private notes.
      b.portableRegion = envCtx.getSharedPreferences("chat", Context.MODE_PRIVATE).getString(PORTABLE_REGION, "");
      b.includeNetwork = b.includeBookmarks = b.includeCookies = b.includeVault = false;
      b.adBlockWhitelistCsv = BrowserTrackerBlocker.serializeWhitelist(BrowserPreferences.adBlockWhitelist(envCtx));
      return b;
    }
    b.group = row.optString("group", "").trim();
    b.notes = row.optString("notes", "").trim();
    b.desktop = row.optBoolean("desktopSite", true);
    b.pageZoom = BrowserPreferences.pageZoom(envCtx);
    b.restoreTabs = BrowserPreferences.restoreTabs(envCtx);
    b.homeUrl = BrowserPreferences.home(envCtx);
    b.exportedAtMs = System.currentTimeMillis();
    b.appVersion = AppVersion.name(context);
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
      EnvironmentVaultStore.LoadResult vr = EnvironmentVaultStore.loadStrict(context, slot);
      if (vr.status == EnvironmentVaultStore.LoadStatus.READ_ERROR) {
        throw new IOException("无法读取此环境的加密密码本：" + vr.error);
      }
      if (!vr.entries.isEmpty()) b.vaultJson = EnvironmentVaultCodec.serialize(vr.entries);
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
    if (finalName.length() > 24) finalName = finalName.substring(0, Character.isHighSurrogate(finalName.charAt(23)) ? 23 : 24);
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
        if (bundle.portableProfile != null) edit.putString(PORTABLE_REGION, bundle.portableRegion);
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
            stageCookies(dest, next, parsed);
          }
        }
        return next;
      });
    }
    EnvironmentShortcutHelper.refreshDynamicShortcuts(context);
    return target;
  }

  /** Fast check avoiding AndroidKeyStore wakeups on normal sessions with no staged cookies. */
  static boolean hasStagedCookies(Context envContext) {
    if (envContext == null) return false;
    try {
      return new SecretStore(envContext).file(PENDING_COOKIES_SLOT).isFile();
    } catch (RuntimeException ignored) {
      return false;
    }
  }

  /** Stages encrypted cookies bound to an environment identity and unique batch ID. */
  static void stageCookies(Context envContext, EnvironmentSpec.Identity identity,
                           List<BrowserCookieCodec.Entry> entries) throws Exception {
    if (envContext == null || entries == null || entries.isEmpty()) return;
    String batchId = UUID.randomUUID().toString();
    JSONObject envelope = J.obj(
        "schema", 1,
        "batchId", batchId,
        "environmentId", identity != null ? identity.environmentId : "",
        "generation", identity != null ? identity.generation : -1,
        "cookiesJson", BrowserCookieCodec.toJson(entries));
    new SecretStore(envContext).put(PENDING_COOKIES_SLOT, envelope.toString().getBytes(StandardCharsets.UTF_8));
  }

  /**
   * Peeks staged encrypted cookies WITHOUT removing them. Staged data is only removed after
   * Chromium confirms setCookie + flush via {@link #clearStagedCookiesIfBatch(Context, String)}.
   * Drops stale batches belonging to a retired environment identity or generation.
   */
  static StagedBatch peekStagedCookies(Context envContext, EnvironmentSpec.Identity expected) {
    if (envContext == null) return StagedBatch.empty();
    try {
      SecretStore store = new SecretStore(envContext);
      byte[] raw = store.get(PENDING_COOKIES_SLOT);
      if (raw == null || raw.length == 0) return StagedBatch.empty();
      String text = new String(raw, StandardCharsets.UTF_8).trim();
      if (text.isEmpty()) return StagedBatch.empty();
      if (text.startsWith("{")) {
        JSONObject env = new JSONObject(text);
        String batchId = env.optString("batchId", "");
        String envId = env.optString("environmentId", "");
        int gen = env.optInt("generation", -1);
        if (expected != null && !envId.isEmpty()
            && (!envId.equals(expected.environmentId) || (gen >= 0 && gen != expected.generation))) {
          try { store.remove(PENDING_COOKIES_SLOT); } catch (Exception ignored) {}
          return StagedBatch.empty();
        }
        String cookiesJson = env.optString("cookiesJson", "");
        List<BrowserCookieCodec.Entry> parsed = BrowserCookieCodec.parseImport(cookiesJson);
        if (parsed.isEmpty()) {
          try { store.remove(PENDING_COOKIES_SLOT); } catch (Exception ignored) {}
          return StagedBatch.empty();
        }
        return new StagedBatch(batchId, envId, gen, parsed);
      }
      List<BrowserCookieCodec.Entry> legacy = BrowserCookieCodec.parseImport(text);
      if (legacy.isEmpty()) {
        try { store.remove(PENDING_COOKIES_SLOT); } catch (Exception ignored) {}
        return StagedBatch.empty();
      }
      return new StagedBatch("legacy", "", -1, legacy);
    } catch (Exception ignored) {
      return StagedBatch.empty();
    }
  }

  /** Removes staged cookies only if the stored batch still matches the batch just flushed to Chromium. */
  static void clearStagedCookiesIfBatch(Context envContext, String batchId) {
    if (envContext == null) return;
    try {
      SecretStore store = new SecretStore(envContext);
      byte[] raw = store.get(PENDING_COOKIES_SLOT);
      if (raw == null || raw.length == 0) return;
      String text = new String(raw, StandardCharsets.UTF_8).trim();
      if ("legacy".equals(batchId) || batchId == null || batchId.isEmpty()) {
        if (!text.startsWith("{")) store.remove(PENDING_COOKIES_SLOT);
        return;
      }
      if (text.startsWith("{")) {
        JSONObject env = new JSONObject(text);
        if (batchId.equals(env.optString("batchId", ""))) {
          store.remove(PENDING_COOKIES_SLOT);
        }
      }
    } catch (Exception ignored) {}
  }

  /** Persists sensitive editor draft fields (Cookies text and rotated fingerprint seed) in SecretStore. */
  static void saveEditorDraftSecrets(Context envContext, String cookiesText, String rotatedSeed) throws Exception {
    if (envContext == null) return;
    SecretStore store = new SecretStore(envContext);
    String ck = cookiesText == null ? "" : cookiesText.trim();
    if (ck.isEmpty()) store.remove(DRAFT_COOKIES_SLOT);
    else store.put(DRAFT_COOKIES_SLOT, ck.getBytes(StandardCharsets.UTF_8));

    String sd = rotatedSeed == null ? "" : rotatedSeed.trim();
    if (sd.matches("[0-9a-f]{64}")) store.put(DRAFT_SEED_SLOT, sd.getBytes(StandardCharsets.UTF_8));
    else store.remove(DRAFT_SEED_SLOT);
  }

  static String loadEditorDraftCookies(Context envContext) {
    if (envContext == null) return "";
    try {
      SecretStore store = new SecretStore(envContext);
      if (!store.file(DRAFT_COOKIES_SLOT).isFile()) return "";
      byte[] raw = store.get(DRAFT_COOKIES_SLOT);
      return raw == null ? "" : new String(raw, StandardCharsets.UTF_8).trim();
    } catch (Exception ignored) {
      return "";
    }
  }

  static String loadEditorDraftSeed(Context envContext) {
    if (envContext == null) return "";
    try {
      SecretStore store = new SecretStore(envContext);
      if (!store.file(DRAFT_SEED_SLOT).isFile()) return "";
      byte[] raw = store.get(DRAFT_SEED_SLOT);
      String s = raw == null ? "" : new String(raw, StandardCharsets.UTF_8).trim();
      return s.matches("[0-9a-f]{64}") ? s : "";
    } catch (Exception ignored) {
      return "";
    }
  }

  static void clearEditorDraftSecrets(Context envContext) {
    if (envContext == null) return;
    try {
      SecretStore store = new SecretStore(envContext);
      store.remove(DRAFT_COOKIES_SLOT);
      store.remove(DRAFT_SEED_SLOT);
    } catch (Exception ignored) {}
  }

  /** Legacy helper: peeks and removes staged encrypted cookies. Prefer peekStagedCookies + clearStagedCookiesIfBatch. */
  static List<BrowserCookieCodec.Entry> consumeStagedCookies(Context envContext) {
    StagedBatch batch = peekStagedCookies(envContext, null);
    if (batch.isEmpty()) return Collections.emptyList();
    clearStagedCookiesIfBatch(envContext, batch.batchId);
    return batch.entries;
  }
}
