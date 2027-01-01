package local.pocketchat;

import static local.pocketchat.NativeNetwork.display;
import static local.pocketchat.NativeNetwork.entryOnlyExit;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.Future;
import local.pocketchat.NativeNetwork.Callback;
import local.pocketchat.NativeNetwork.ExitMismatch;
import local.pocketchat.NativeNetwork.ProbeResult;
import local.pocketchat.NativeNetwork.RetainedRouteFailure;
import local.pocketchat.NativeNetwork.RouteTransactionFailure;
import org.json.JSONArray;
import org.json.JSONObject;

/** Explicit browser entry selection and bounded batch probes. Route commits stay in NativeNetwork. */
final class NetworkInteractiveProbes {
  private NetworkInteractiveProbes() {}

  static void selectInteractive(NativeNetwork n, String name, Callback cb) {
    n.cancelMaintenance();
    n.worker.execute(() -> {
      boolean ok = false;
      String text = "入口未切换，原线路保持连接";
      n.switchingEntry = true;
      try {
        if (!n.ready || n.starting || n.recoveryBlocked || !n.coreAlive())
          throw new IOException("请先连接内置网络");
        if (name == null || !n.names.contains(name)) throw new IOException("入口不在当前允许池中");
        if (name.equals(n.currentEntry)) {
          ok = true;
          text = "当前已在使用 " + display(name);
        } else {
          n.selectVerifiedRoute(name, true, null, null, true);
          ok = true;
          text = "已切换入口 · " + display(n.currentEntry);
          n.report(text);
        }
      } catch (Exception failure) {
        if (failure instanceof RetainedRouteFailure) {
          text = failure.getMessage();
        } else if (failure instanceof RouteTransactionFailure) {
          text = n.message;
        } else if (n.verifiedRouteCurrent()) {
          text = failure.getMessage() == null || failure.getMessage().isEmpty() ? "入口未切换，原线路保持连接"
                                                                                : failure.getMessage();
        } else {
          n.stopNow(failure instanceof ExitMismatch ? NetworkDiagnostics.Reason.EXIT_MISMATCH
                                                    : NetworkDiagnostics.Reason.HEALTH_FAILED);
          if (failure instanceof ExitMismatch) n.recoveryBlocked = true;
          text = "出口无法通过核实，连接已停止";
          n.report(text);
        }
      } finally {
        n.switchingEntry = false;
        WindowNetworkState.save(n.context, n);
        n.routeChanged();
      }
      final boolean success = ok;
      final String detail = text;
      n.main.post(() -> cb.done(success, detail));
    });
  }

  static void rescanInteractive(NativeNetwork n, boolean autoSelectFastest, Callback cb) {
    n.cancelMaintenance();
    long generation = n.maintenanceGeneration;
    n.worker.execute(() -> {
      NetworkWork work = n.beginMaintenance(generation, true);
      if (work == null) {
        n.main.post(() -> cb.done(false, "测速已让位于其他网络操作，请稍后再试"));
        return;
      }
      boolean ok = false;
      String text;
      try {
        if (!n.ready || n.starting || n.recoveryBlocked || !n.coreAlive())
          throw new IOException("请先连接内置网络");
        List<String> batch = new ArrayList<>(n.names);
        if (batch.isEmpty()) throw new IOException("当前允许池为空");
        Map<String, int[]> freshSamples = autoSelectFastest ? new HashMap<>(batch.size() * 2) : null;
        int good = measureBatch(n, work, batch, freshSamples);
        if (!autoSelectFastest) {
          ok = good > 0;
          text = ok ? "测速完成 · " + good + "/" + batch.size() + " 个入口可用"
                    : "本轮探测全部超时，已保留当前线路";
        } else {
          List<String> ranked = EntryLatencyPolicy.healthyByLatency(batch, freshSamples);
          if (ranked.isEmpty()) {
            ok = false;
            text = "本轮探测全部超时，已保留当前线路";
          } else {
            n.finishMaintenance(work);
            work = null;
            Selection selection = selectFastest(n, ranked, freshSamples, good, batch.size());
            ok = selection.ok();
            text = selection.message();
          }
        }
      } catch (Exception failure) {
        text = failure.getMessage() == null || failure.getMessage().isEmpty()
            ? "批量测速已暂停，当前线路保持不变"
            : failure.getMessage();
      } finally {
        if (work != null) n.finishMaintenance(work);
        WindowNetworkState.save(n.context, n);
      }
      final boolean success = ok;
      final String detail = text;
      n.main.post(() -> cb.done(success, detail));
    });
  }

  private static int measureBatch(
      NativeNetwork n, NetworkWork work, List<String> batch, Map<String, int[]> freshSamples) throws Exception {
    int good = 0;
    JSONArray measured = new JSONArray();
    List<Future<ProbeResult>> tasks = new ArrayList<>(2);
    for (int offset = 0; offset < batch.size(); offset += 2) {
      n.maintenanceCheck();
      tasks.clear();
      int end = Math.min(offset + 2, batch.size());
      try {
        for (int j = offset; j < end; j++) {
          String entryName = batch.get(j);
          List<String> pool = n.names;
          final int index = j < pool.size() && entryName.equals(pool.get(j)) ? j : pool.indexOf(entryName);
          if (index < 0) throw new IOException("入口池已变化");
          n.api("PUT", "/proxies/ProbeEntry" + index, J.obj("name", entryName), 3000);
          Future<ProbeResult> task = n.probes.submit(() -> {
            n.maintenance.set(work);
            try {
              return n.probeMeasured("ProbeExit" + index, entryName);
            } finally {
              n.maintenance.remove();
            }
          });
          tasks.add(task);
          work.add(task);
        }
        for (int i = 0; i < tasks.size(); i++) {
          ProbeResult result = tasks.get(i).get();
          n.maintenanceCheck();
          String entryName = batch.get(offset + i);
          if (!n.probeCurrent(result) || !entryName.equals(result.binding.entry))
            throw new IOException("测速线路已变化");
          long now = System.currentTimeMillis();
          n.recordProbe(result, now);
          if (freshSamples != null) freshSamples.put(entryName, new int[] {1, result.delay});
          JSONObject stats = n.quality.stats(entryName, now);
          measured.put(J.obj("name", display(entryName), "internalName", entryName, "delay", result.delay,
              "samples", stats.optInt("samples"), "successRate", stats.optDouble("rate"), "mean",
              stats.optLong("mean"), "jitter", stats.optLong("jitter"), "score", stats.optDouble("score"),
              "kind", result.kind(), "probe", result.publicSummary()));
          if (result.delay > 0) good++;
        }
      } finally {
        for (int i = 0; i < tasks.size(); i++) {
          Future<ProbeResult> task = tasks.get(i);
          if (!task.isDone()) task.cancel(true);
        }
      }
    }
    n.results = measured;
    n.lastScan = System.currentTimeMillis();
    return good;
  }

  private record Selection(boolean ok, String message) {}

  private static Selection selectFastest(
      NativeNetwork n, List<String> ranked, Map<String, int[]> freshSamples, int good, int total) {
    boolean ok = false;
    String text = "批量测速未完成";
    String fastest = ranked.get(0);
    int fastestDelay = EntryLatencyPolicy.delayOf(freshSamples, fastest);
    if (fastest.equals(n.currentEntry)) {
      ok = true;
      text = "测速完成 · 当前入口 " + display(n.currentEntry) + " 已是最低延迟（" + fastestDelay + "ms）";
    } else {
      n.switchingEntry = true;
      try {
        int attempts = Math.min(3, ranked.size());
        String lastFailure = "";
        for (int idx = 0; idx < attempts; idx++) {
          String candidate = ranked.get(idx);
          int candDelay = EntryLatencyPolicy.delayOf(freshSamples, candidate);
          if (candidate.equals(n.currentEntry)) {
            ok = true;
            text =
                "测速完成 · 当前入口 " + display(n.currentEntry) + " 已是最快可用节点（" + candDelay + "ms）";
            break;
          }
          try {
            n.selectVerifiedRoute(candidate, true, null, null, true);
            ok = true;
            text = "已测速并切至最低延迟入口 · " + display(n.currentEntry) + "（" + candDelay + "ms）";
            n.report(text);
            break;
          } catch (Exception switchFailure) {
            lastFailure = switchFailure.getMessage() == null ? "" : switchFailure.getMessage();
            if (!n.verifiedRouteCurrent()) {
              if (!(switchFailure instanceof RouteTransactionFailure)) {
                n.stopNow(switchFailure instanceof ExitMismatch ? NetworkDiagnostics.Reason.EXIT_MISMATCH
                                                                : NetworkDiagnostics.Reason.HEALTH_FAILED);
                if (switchFailure instanceof ExitMismatch) n.recoveryBlocked = true;
              }
              text = n.message == null || n.message.isEmpty()
                  ? (entryOnlyExit(n.settings) ? "出口核验未通过，连接已停止"
                                               : "固定出口核验未通过，连接已停止")
                  : n.message;
              break;
            }
          }
        }
        if (!ok && n.verifiedRouteCurrent()) {
          text = "测速完成（" + good + "/" + total + " 可用），但更低延迟入口未通过"
              + (entryOnlyExit(n.settings) ? "出口核验" : "固定出口核验") + "，已保留原线路"
              + (lastFailure.isEmpty() ? "" : "：" + lastFailure);
        }
      } finally {
        n.switchingEntry = false;
      }
    }
    return new Selection(ok, text);
  }
}
