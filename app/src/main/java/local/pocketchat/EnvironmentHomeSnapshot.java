package local.pocketchat;

import android.app.ActivityManager;
import android.content.Context;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

/** One worker-owned catalog/process read; search and rendering consume its immutable snapshot. */
final class EnvironmentHomeSnapshot {
  static final class SpaceNetworkSummary {
    final String routeZh;
    final String routeEn;
    final String regionCode;
    final String latencyText;
    final boolean internal;

    SpaceNetworkSummary(String routeZh, String routeEn, String regionCode, String latencyText, boolean internal) {
      this.routeZh = routeZh == null ? "" : routeZh;
      this.routeEn = routeEn == null ? "" : routeEn;
      this.regionCode = regionCode == null ? "" : regionCode;
      this.latencyText = latencyText == null ? "" : latencyText;
      this.internal = internal;
    }

    String stamp() {
      return (internal ? "1" : "0") + "|" + regionCode + "|" + latencyText + "|" + routeZh;
    }
  }

  final EnvironmentSearchIndex search;
  final JSONArray rows;
  final Set<Integer> running;
  final int defaultSlot;
  final boolean stars, detailed;
  final List<BrowserHomePresets.CustomSite> customHomes;
  final Map<Integer, SpaceNetworkSummary> networkSummaries;
  final String fingerprint;

  EnvironmentHomeSnapshot(JSONArray rows, Set<Integer> running, int defaultSlot, boolean stars) {
    this(rows, running, defaultSlot, stars, Collections.emptyList(), Collections.emptyMap());
  }

  EnvironmentHomeSnapshot(JSONArray rows, Set<Integer> running, int defaultSlot, boolean stars,
                          List<BrowserHomePresets.CustomSite> customHomes) {
    this(rows, running, defaultSlot, stars, customHomes, Collections.emptyMap());
  }

  EnvironmentHomeSnapshot(JSONArray rows, Set<Integer> running, int defaultSlot, boolean stars,
                          List<BrowserHomePresets.CustomSite> customHomes,
                          Map<Integer, SpaceNetworkSummary> networkSummaries) {
    this(rows,running,defaultSlot,stars,customHomes,networkSummaries,false);
  }

  private EnvironmentHomeSnapshot(JSONArray rows, Set<Integer> running, int defaultSlot, boolean stars,
                          List<BrowserHomePresets.CustomSite> customHomes,
                          Map<Integer, SpaceNetworkSummary> networkSummaries, boolean detailed) {
    this.stars = stars;
    this.detailed = detailed;
    this.rows = rows;
    search = new EnvironmentSearchIndex(rows);
    this.running = Collections.unmodifiableSet(new HashSet<>(running));
    this.defaultSlot = defaultSlot;
    this.customHomes = customHomes == null ? Collections.emptyList() : Collections.unmodifiableList(new ArrayList<>(customHomes));
    this.networkSummaries = networkSummaries == null ? Collections.emptyMap() : Collections.unmodifiableMap(new HashMap<>(networkSummaries));
    this.fingerprint = detailed + "|" + buildFingerprint(rows, this.running, defaultSlot, stars, this.customHomes, this.networkSummaries);
  }

  private static String buildFingerprint(JSONArray rows, Set<Integer> running, int defaultSlot, boolean stars,
                                         List<BrowserHomePresets.CustomSite> customHomes,
                                         Map<Integer, SpaceNetworkSummary> networkSummaries) {
    StringBuilder sb = new StringBuilder(320);
    sb.append(defaultSlot).append('|').append(stars ? '1' : '0').append('|');
    if (!running.isEmpty()) {
      int[] pids = new int[running.size()];
      int idx = 0;
      for (Integer pid : running) pids[idx++] = pid == null ? 0 : pid;
      Arrays.sort(pids);
      for (int i = 0; i < pids.length; i++) {
        if (i > 0) sb.append(',');
        sb.append(pids[i]);
      }
    }
    sb.append('|').append(rows == null ? "" : rows.toString()).append('|');
    for (BrowserHomePresets.CustomSite site : customHomes) {
      if (site != null) sb.append(site.name).append('\u0001').append(site.url).append('\u0002');
    }
    if (networkSummaries != null && !networkSummaries.isEmpty()) {
      int[] slots = new int[networkSummaries.size()];
      int i = 0;
      for (Integer s : networkSummaries.keySet()) slots[i++] = s == null ? -1 : s;
      Arrays.sort(slots);
      for (int slot : slots) {
        SpaceNetworkSummary item = networkSummaries.get(slot);
        if (item != null) sb.append('#').append(slot).append('=').append(item.stamp());
      }
    }
    return sb.toString();
  }

  private static SpaceNetworkSummary readSummary(Context context, JSONObject row, boolean deep) {
    int slot = row.optInt("slot", -1);
    if (slot < 0) return null;
    ProfileChatPrefs prefs = ProfileChatPrefs.read(context, slot);
    boolean internal = "internal".equals(prefs.networkMode);
    String regionCode = "";
    String latencyText = "";
    String routeZh;
    String routeEn;

    if (!internal) {
      if (!prefs.proxy.isEmpty()) {
        routeZh = "应用专用代理";
        routeEn = "App proxy";
      } else if (prefs.requireExternalVpn) {
        routeZh = "手机网络 / VPN";
        routeEn = "Device network / VPN";
      } else {
        routeZh = "直连网络";
        routeEn = "Direct network";
      }
    } else {
      String entry = prefs.lastGoodEntry == null ? "" : prefs.lastGoodEntry.trim();
      if (!entry.isEmpty()) {
        String cleanEntry = NetworkWorkspaceUi.nodeName(entry);
        routeZh = "内置线路 · " + cleanEntry;
        routeEn = "Built-in · " + cleanEntry;
        regionCode = NetworkCountryHint.code(entry);
      } else {
        routeZh = "内置网络";
        routeEn = "Built-in network";
      }
    }

    if (deep) {
      try {
        Context profile = Profiles.context(context, slot);
        SecretStore vault = new SecretStore(profile);
        if (internal) {
          JSONObject cfg = vault.settings();
          if (cfg != null && cfg.length() > 0) {
            String entryRaw = cfg.optString("entry");
            if (entryRaw.isEmpty()) entryRaw = prefs.lastGoodEntry == null ? "" : prefs.lastGoodEntry;
            String entryName = entryRaw.isEmpty() ? "" : NetworkWorkspaceUi.nodeName(entryRaw);
            boolean entryOnly = NetworkRoutePolicy.isEntryOnlyExit(cfg.optString("exitSource"));
            if (entryOnly && !entryName.isEmpty()) {
              routeZh = "仅入口 · " + entryName;
              routeEn = "Entry only · " + entryName;
            } else if (!entryName.isEmpty()) {
              String exitName = NetworkWorkspaceUi.displayExit(cfg);
              routeZh = entryName + " → " + exitName;
              routeEn = entryName + " → " + exitName;
            }
            String exitRegion = cfg.optString("exitRegion");
            if (!exitRegion.isEmpty()) regionCode = NetworkCountryHint.code(exitRegion);
            if (regionCode.isEmpty() && !entryRaw.isEmpty()) regionCode = NetworkCountryHint.code(entryRaw);
          }
        }
        byte[] rawUi = vault.get("network-ui");
        if (rawUi != null) {
          JSONObject saved = J.parse(new String(rawUi, StandardCharsets.UTF_8));
          if ("chromium".equals(saved.optString("runtimeKind")) && WindowNetworkState.sameEnvironment(row, saved)) {
            int delay = saved.optInt("delay", -1);
            if (delay <= 0) delay = saved.optInt("healthDelay", -1);
            if (delay > 0 && delay < 60000) latencyText = delay + "ms";
            String ip = saved.optString("ip");
            if (!ip.isEmpty()) {
              String reg = NetworkRegion.region(profile, ip);
              String code = NetworkCountryHint.code(reg);
              if (!code.isEmpty()) regionCode = code;
            }
          }
        }
      } catch (Exception ignored) {}
    }

    return new SpaceNetworkSummary(routeZh, routeEn, regionCode, latencyText, internal);
  }

  static EnvironmentHomeSnapshot read(Context context) {
    JSONArray rows = ProfileCatalog.get(context).list();
    Set<Integer> running = new HashSet<>();
    try {
      ActivityManager manager = context.getSystemService(ActivityManager.class);
      List<ActivityManager.RunningAppProcessInfo> processes = manager == null ? null : manager.getRunningAppProcesses();
      if (processes != null) for (ActivityManager.RunningAppProcessInfo process : processes) running.add(process.pid);
    } catch (RuntimeException unavailable) {}
    Map<String, String> allSettings = AppSettings.read(context, AppSettings.KEY_HOME_CARD_MODE,
        "starBackground", BrowserHomePresets.SETTING_CUSTOM_SITES);
    boolean detailed = AppSettings.HOME_MODE_DETAILED.equals(AppSettings.homeCardMode(allSettings));
    Map<Integer, SpaceNetworkSummary> summaries = new HashMap<>();
    for (int i = 0; i < rows.length(); i++) {
      JSONObject row = rows.optJSONObject(i);
      if (row == null || !EnvironmentWorkspacePolicy.eligible(row)) continue;
      SpaceNetworkSummary summary = readSummary(context, row, detailed);
      if (summary != null) summaries.put(row.optInt("slot"), summary);
    }
    return new EnvironmentHomeSnapshot(
        rows,
        running,
        AppSettings.defaultSlot(context),
        AppSettings.bool(allSettings, "starBackground", false),
        BrowserHomePresets.parseCustomSites(AppSettings.str(allSettings, BrowserHomePresets.SETTING_CUSTOM_SITES, "")),
        summaries, detailed
    );
  }
}
