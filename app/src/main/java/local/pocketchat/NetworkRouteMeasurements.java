package local.pocketchat;

import static local.pocketchat.NativeNetwork.freshLatency;
import static local.pocketchat.NativeNetwork.hash;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.HttpURLConnection;
import java.net.URLEncoder;
import java.util.*;
import java.util.concurrent.RejectedExecutionException;
import local.pocketchat.NativeNetwork.Callback;
import local.pocketchat.NativeNetwork.ExitRouteReceipt;
import local.pocketchat.NativeNetwork.ProbeResult;
import org.json.JSONArray;
import org.json.JSONObject;

/** Route quality sampling and ranking. Synchronized entry points use the network owner monitor. */
final class NetworkRouteMeasurements {
  private NetworkRouteMeasurements() {}

  static void refreshLatency(NativeNetwork n, boolean foregroundBrowser) {
    if (!foregroundBrowser && n.backgroundIdle()) return;
    if (!n.ready || n.starting || !n.coreAlive() || n.currentEntry.isEmpty() || n.latencyRefreshQueued) return;
    long now = System.currentTimeMillis(), mono = android.os.SystemClock.elapsedRealtime();
    long at = n.latestLatencyAt(n.currentEntry, n.token);
    if (freshLatency(at, now)) return;
    String route = n.probeRouteKey();
    if (route.equals(n.latencyRefreshRoute) && mono >= n.latencyRefreshAttempted
        && mono - n.latencyRefreshAttempted < LatencyRefreshPolicy.INTERVAL)
      return;
    n.latencyRefreshAttempted = mono;
    n.latencyRefreshRoute = route;
    n.latencyRefreshQueued = true;
    final String entry = n.currentEntry, epoch = n.token;
    final long generation = n.maintenanceGeneration;
    n.worker.execute(() -> {
      NetworkWork work = n.beginMaintenance(generation, true);
      boolean probed = false;
      try {
        if (work == null || !n.ready || n.starting || !entry.equals(n.currentEntry) || !epoch.equals(n.token)
            || !route.equals(n.probeRouteKey()))
          return;
        // Health may have measured the same route while this display request waited.
        if (freshLatency(n.latestLatencyAt(entry, epoch), System.currentTimeMillis())) return;
        probed = true;
        ProbeResult result = n.probeMeasured("FixedExit", entry);
        n.maintenanceCheck();
        if (n.ready && !n.starting && n.probeCurrent(result)) {
          n.publishCurrentProbe(result);
          if (result.delay > 0) n.recordProbe(result, result.at);
        }
      } catch (Exception cancelled) { /* A new user operation keeps priority; no failed sample is fabricated. */
      } finally {
        if (work != null) n.finishMaintenance(work);
        synchronized (n) {
          if (!probed && route.equals(n.latencyRefreshRoute)) {
            n.latencyRefreshAttempted = -LatencyRefreshPolicy.INTERVAL;
            n.latencyRefreshRoute = "";
          }
          n.latencyRefreshQueued = false;
        }
        WindowNetworkState.save(n.context, n);
      }
    });
  }

  static void onUnderlyingNetworkChanged(NativeNetwork n) {
    final String entry = n.currentEntry, epoch = n.token;
    final long generation = n.maintenanceGeneration;
    try {
      n.worker.execute(() -> {
        NetworkWork work = n.beginMaintenance(generation, true);
        if (work == null) return;
        boolean needsHealth = false;
        try {
          if (!n.ready || n.starting || n.recoveryBlocked || !n.coreAlive() || !entry.equals(n.currentEntry)
              || !epoch.equals(n.token))
            return;
          ProbeResult sample = n.probeMeasured("FixedExit", entry);
          n.maintenanceCheck();
          if (n.ready && !n.starting && n.probeCurrent(sample)) {
            n.publishCurrentProbe(sample);
            if (sample.delay > 0)
              n.recordProbe(sample, sample.at);
            else
              needsHealth = true;
          }
        } catch (Exception ignored) {
        } finally {
          n.finishMaintenance(work);
          WindowNetworkState.save(n.context, n);
        }
        if (needsHealth && n.ready && !n.starting && !n.recoveryBlocked && !n.routeBusy()) {
          NetworkWork heal = n.beginMaintenance(n.maintenanceGeneration);
          if (heal != null) {
            try {
              n.health(false);
            } finally {
              n.finishMaintenance(heal);
              WindowNetworkState.save(n.context, n);
            }
          }
        }
      });
    } catch (RejectedExecutionException ignored) {
    }
  }

  static List<String> rankedRoutes(NativeNetwork n) {
    long now = System.currentTimeMillis();
    List<String> ordered = n.quality.ranked(n.names, now);
    if (!n.lowLatency() || ordered.size() < 2) return ordered;
    boolean nativeRanking = PocketRustCore.isNativeActive();
    Map<String, JSONObject> measurements = nativeRanking ? new HashMap<>() : null;
    Map<String, Double> scores = new HashMap<>();
    for (String name : ordered) {
      JSONObject web = n.websiteQuality.stats(name, now);
      boolean mature = web.optInt("samples") >= 3 && web.optInt("latest") > 0;
      JSONObject sample = mature ? web : n.quality.stats(name, now);
      if (nativeRanking) measurements.put(name, sample);
      scores.put(name, (mature ? 0 : 1000000) + sample.optDouble("score"));
    }
    // Stable input order preserves the existing quality score within native buckets.
    ordered.sort(Comparator.comparingDouble(scores::get));
    if (!nativeRanking) return ordered;
    JSONArray candidates = new JSONArray();
    for (String name : ordered) {
      JSONObject sample = measurements.get(name);
      int latest = sample.optInt("latest");
      boolean warm = LatencyProbePolicy.comparable(sample.optString("kind"), latest);
      candidates.put(J.obj("id", Integer.toString(candidates.length()), "verified", warm, "reachable",
          sample.optInt("samples") > 0 ? latest > 0 : null, "rtt_ms", warm ? latest : null, "congested",
          latest >= EntryCongestionPolicy.HIGH_LATENCY_MS, "failure_streak", sample.optInt("failures")));
    }
    // A ranking is only a probe/startup preference. Route checks, leases and switching rules stay in force.
    return EntrySelection.ranked(ordered, PocketRustCore.rankProxyCandidates(candidates.toString(), null));
  }

  static List<String> optimizationBatch(NativeNetwork n) {
    long now = System.currentTimeMillis();
    Map<String, Integer> samples = new HashMap<>(), delays = new HashMap<>();
    for (String name : n.names) {
      JSONObject q = n.quality.stats(name, now);
      samples.put(name, q.optInt("warmSamples"));
      delays.put(name,
          LatencyProbePolicy.comparable(q.optString("kind"), q.optInt("latest")) ? q.optInt("warmLatest") : -1);
    }
    return NetworkOptimizationPolicy.adaptiveBatch(
        n.names, n.rankedRoutes(), n.currentEntry, n.scanCursor++, samples, delays);
  }

  static boolean websiteProbeDue(NativeNetwork n, String entry, long now) {
    JSONObject old = n.probeRouteKey().equals(n.websiteSampleEpoch) ? n.websiteSamples.get(entry) : null;
    return old == null || NetworkOptimizationPolicy.websiteDue(old.optString("status"), old.optLong("at"), now);
  }

  static void measureWebsiteCandidates(NativeNetwork n, List<String> batch) throws Exception {
    for (String name : NetworkOptimizationPolicy.websiteBatch(
             batch, n.quality.ranked(batch, System.currentTimeMillis()), n.currentEntry)) {
      n.maintenanceCheck();
      if (n.quality.stats(name, System.currentTimeMillis()).optInt("latest") > 0
          && n.websiteProbeDue(name, System.currentTimeMillis()))
        n.measureWebsite(name);
    }
  }

  static void closeWebsiteConnections(NativeNetwork n) throws Exception {
    JSONArray connections = n.api("GET", "/connections", null, 3000).optJSONArray("connections");
    if (connections == null) return;
    for (int i = 0; i < connections.length(); i++) {
      JSONObject c = connections.optJSONObject(i);
      JSONArray chains = c == null ? null : c.optJSONArray("chains");
      boolean probe = false;
      if (chains != null)
        for (int j = 0; j < chains.length(); j++)
          if ("WebProbeExit".equals(chains.optString(j))) probe = true;
      if (probe && !c.optString("id").isEmpty())
        n.api("DELETE", "/connections/" + URLEncoder.encode(c.optString("id"), "UTF-8"), null, 3000);
    }
  }

  static JSONObject measureWebsite(NativeNetwork n, String entry) throws Exception {
    n.maintenanceCheck();
    if (!n.names.contains(entry)) throw new IOException("入口不属于允许池");
    String epoch = n.token, route = n.probeRouteKey();
    // Only the probe's own tunnels are closed; the actual FixedExit never changes here.
    JSONObject value;
    try {
      n.closeWebsiteConnections();
      n.api("PUT", "/proxies/WebProbeEntry", J.obj("name", entry), 3000);
      value = WebsiteProbe.run(n, entry, n.webProbePort, n.websiteUrl());
    } catch (InterruptedIOException cancelled) {
      n.maintenanceCheck();
      if (Thread.currentThread().isInterrupted()) throw cancelled;
      value = J.obj("entry", entry, "at", System.currentTimeMillis(), "status", "unreachable");
    } catch (IOException unavailable) {
      value = J.obj("entry", entry, "at", System.currentTimeMillis(), "status", "unreachable");
    }
    n.maintenanceCheck();
    if (!epoch.equals(n.token) || !route.equals(n.probeRouteKey()))
      throw new InterruptedIOException("连接已变化");
    if ("ok".equals(value.optString("status")))
      n.websiteQuality.record(entry, (int) value.optLong("firstMs"), value.optLong("at"));
    // A site-side challenge is inconclusive, rather than a failed proxy sample.
    else if ("unreachable".equals(value.optString("status")))
      n.websiteQuality.record(entry, -1, value.optLong("at"));
    if (!route.equals(n.websiteSampleEpoch)) {
      n.websiteSamples.clear();
      n.websiteSampleEpoch = route;
    }
    n.websiteSamples.put(entry, value);
    if (entry.equals(n.currentEntry)) n.websiteResult = value;
    return value;
  }

  static void measureLatency(NativeNetwork n, Callback cb) {
    long now = android.os.SystemClock.elapsedRealtime();
    if (n.measuringLatency || now - n.lastManualProbe < 5000) {
      n.main.post(() -> cb.done(false, "请稍后再测"));
      return;
    }
    if (!n.ready || n.starting || !n.coreAlive()) {
      n.main.post(() -> cb.done(false, "请先恢复应用网络"));
      return;
    }
    n.measuringLatency = true;
    n.lastManualProbe = now;
    n.cancelMaintenance();
    long generation = n.maintenanceGeneration;
    n.worker.execute(() -> {
      boolean ok = false;
      String text = "线路暂未通过探测，可稍后再试";
      NetworkWork work = n.beginMaintenance(generation, true);
      try {
        if (work == null) throw new IOException("连接已变化");
        if (n.ready && !n.starting && n.coreAlive()) {
          String entry = n.currentEntry;
          ProbeResult result = n.probeMeasured("FixedExit", entry);
          n.maintenanceCheck();
          if (n.ready && n.probeCurrent(result)) {
            n.publishCurrentProbe(result);
            n.recordProbe(result, result.at);
            ok = result.delay > 0;
            if (ok) {
              JSONObject site = n.measureWebsite(entry);
              text = "线路 " + LatencyProbePolicy.label(result.kind(), result.delay) + " · "
                  + WebsiteProbe.line(site, System.currentTimeMillis());
            }
          }
        }
      } catch (Exception cancelled) {
        ok = false;
        text = "测速已暂停，当前操作继续进行";
      } finally {
        if (work != null) n.finishMaintenance(work);
        n.measuringLatency = false;
        WindowNetworkState.save(n.context, n);
      }
      final boolean success = ok;
      final String message = text;
      n.main.post(() -> cb.done(success, message));
    });
  }

  static JSONObject entryPoolSnapshot(NativeNetwork n) {
    List<String> entries;
    String subscription, current;
    synchronized (n) {
      entries = new ArrayList<>(n.names);
      subscription = n.settings == null ? null : n.settings.optString("subscriptionUrl");
      current = n.currentEntry;
    }
    // Do not hold the network monitor across hashing, quality locking and JSON encoding.
    String subHash = subscription == null ? "" : hash(subscription);
    return J.obj("entries", new JSONArray(entries), "current", current == null ? "" : current, "latencies",
        n.quality.snapshotForSubscription(subHash, System.currentTimeMillis()));
  }

  static NetworkHealthPolicy.TargetEvidence secondaryHealth(NativeNetwork n, ProbeResult primary)
      throws Exception {
    n.maintenanceCheck();
    if (n.routeBusy() || !n.probeCurrent(primary) || !n.verifiedRouteCurrent())
      return NetworkHealthPolicy.TargetEvidence.INCONCLUSIVE;
    HttpURLConnection c = n.openProbeConnection(n.websiteUrl(), n.proxyPort);
    n.track(c);
    try {
      c.setRequestMethod("HEAD");
      c.setConnectTimeout(3000);
      c.setReadTimeout(3000);
      c.setInstanceFollowRedirects(false);
      c.setUseCaches(false);
      c.setRequestProperty("User-Agent", "PocketChat-RouteHealth/1.6");
      int code = c.getResponseCode();
      n.maintenanceCheck();
      if (!n.probeCurrent(primary) || !n.verifiedRouteCurrent())
        return NetworkHealthPolicy.TargetEvidence.INCONCLUSIVE;
      n.healthTargetCode = code;
      return NetworkHealthPolicy.response(code);
    } catch (IOException unavailable) {
      n.maintenanceCheck();
      if (Thread.currentThread().isInterrupted() || !n.probeCurrent(primary) || !n.verifiedRouteCurrent())
        return NetworkHealthPolicy.TargetEvidence.INCONCLUSIVE;
      return NetworkHealthPolicy.failure(unavailable);
    } finally {
      n.untrack(c);
      c.disconnect();
    }
  }

  static void diagnoseReadOnly(NativeNetwork n, Callback cb) {
    long now = android.os.SystemClock.elapsedRealtime();
    if (n.readOnlyDiagnosticQueued || now - n.lastReadOnlyDiagnostic < 120000) {
      n.main.post(() -> cb.done(false, "只读网络检查正在等待下次采样"));
      return;
    }
    n.readOnlyDiagnosticQueued = true;
    n.lastReadOnlyDiagnostic = now;
    n.worker.execute(() -> {
      boolean ok = false;
      String detail = "连接状态尚未确认，当前操作继续保留";
      try {
        ExitRouteReceipt before = n.verifiedRoute;
        if (before != null && n.ready && n.coreAlive() && n.verifiedRouteCurrent()) {
          ProbeResult sample = n.probeMeasured("FixedExit", n.currentEntry);
          if (before == n.verifiedRoute && n.probeCurrent(sample) && n.verifiedRouteCurrent()) {
            ok = sample.delay > 0;
            detail = ok ? "当前线路探测可达；网页回复状态仍待确认" : "当前线路探测未通过；已保留当前回复和连接";
          }
        }
      } catch (Exception unavailable) {
        detail = "只读网络检查暂未完成，当前操作继续保留";
      } finally {
        n.readOnlyDiagnosticQueued = false;
      }
      final boolean success = ok;
      final String text = detail;
      n.main.post(() -> cb.done(success, text));
    });
  }
}
