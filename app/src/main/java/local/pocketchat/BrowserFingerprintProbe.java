package local.pocketchat;

import android.os.Handler;
import android.os.SystemClock;
import com.cefrium.CefriumBrowser;
import org.json.JSONException;
import org.json.JSONObject;

/** One foreground page probe. All delayed callbacks share this probe as their cancellation token. */
final class BrowserFingerprintProbe implements Runnable {
  private static final String START = "(()=>{const p=globalThis.__pocketchatStartLiveProbes;return typeof "
                                      + "p==='function'?String(p()):'sync';})()";
  private static final String READ =
      "JSON.stringify((()=>{const f=globalThis.__pocketchatChromiumFingerprintObserve;if(typeof "
      + "f!=='function')throw new Error('Document-start self-test unavailable');return f();})())";

  private final BrowserFingerprintController owner;
  private final BrowserActivity.Tab tab;
  private final CefriumBrowser view;
  private final ChromiumFingerprintStore.State policy;
  private final ChromiumFingerprintStore.Binding binding;
  private final String url;
  private final long generation;

  BrowserFingerprintProbe(BrowserFingerprintController owner, BrowserActivity.Tab tab, CefriumBrowser view,
      ChromiumFingerprintStore.State policy, ChromiumFingerprintStore.Binding binding, String url,
      long generation) {
    this.owner = owner;
    this.tab = tab;
    this.view = view;
    this.policy = policy;
    this.binding = binding;
    this.url = url;
    this.generation = generation;
  }

  void start() {
    Handler main = owner.a.fingerprintMain;
    main.postAtTime(this, this, SystemClock.uptimeMillis() + 9500);
    try {
      view.evaluateJavaScript(START, started -> {
        if (!current()) return;
        long delay = started != null && started.contains("async") ? 1250L : 120L;
        main.postAtTime(this::read, this, SystemClock.uptimeMillis() + delay);
      });
    } catch (RuntimeException unavailable) {
      finish(null, "当前网页已不可用");
    }
  }

  @Override
  public void run() {
    finish(null, "当前网页自测未响应");
  }

  private boolean current() {
    return owner.observationCurrent(tab, view, policy, binding, url, generation);
  }

  private void read() {
    if (!current()) return;
    try {
      view.evaluateJavaScript(READ, raw -> {
        if (!current()) return;
        JSONObject result;
        try {
          result = BrowserFingerprintController.parseObservation(raw);
        } catch (Exception invalid) {
          finish(null, "当前网页未提供有效的文档自测确认");
          return;
        }
        finish(result, null);
      });
    } catch (RuntimeException unavailable) {
      finish(null, "当前网页已不可用");
    }
  }

  private void finish(JSONObject result, String error) {
    owner.finishObservation(tab, view, policy, binding, url, generation, result, error);
  }

  static void record(BrowserFingerprintController owner, BrowserActivity.Tab tab, CefriumBrowser view,
      ChromiumFingerprintStore.State expectedState, ChromiumFingerprintStore.Binding b, String url,
      long completedGeneration, JSONObject result, String err) {
    BrowserActivity a = owner.a;
    boolean failed =
        err != null || result != null && FingerprintObservation.failed(result, owner.spec.restrictWorkers());
    JSONObject fields = owner.nativeFields(tab.fingerprint.fields);
    try {
      fields.put("pageSelfTest",
          J.obj("state", failed ? "failed" : "page-observed", "value",
              result == null ? J.obj("error", err) : result));
      JSONObject worker = result == null ? null : result.optJSONObject("workerCreation");
      if (worker != null)
        fields.put("workerCreation",
            J.obj("state",
                "not-requested".equals(worker.optString("state")) ? "saved" : worker.optString("state"),
                "value", worker));
    } catch (JSONException impossible) {
      return;
    }
    final boolean pause = failed && (owner.spec.protectedMode() || owner.spec.restrictWorkers());
    if (pause && !owner.pauseObservation(tab, view, expectedState, b, url, completedGeneration)) return;
    owner.jobs.record(expectedState, b, fields,
        savedReceipt -> {
          if (!owner.observationCurrent(tab, view, expectedState, b, url, completedGeneration)) return;
          owner.receipt = savedReceipt;
          if (pause) a.message(tab.fingerprintError);
          else if (err != null) a.message("网页自测失败：" + err);
          else a.message("当前网页自测已完成，可查看实时指纹检测报告");
          if (!pause && err == null && a.foreground && !a.destroyed) {
            FingerprintLiveReport.Report report = owner.buildLiveReport(savedReceipt, url);
            a.recordInspectorScore(tab, report);
            if (report != null) owner.showLiveReportModal(report, expectedState);
          }
        },
        failure -> {
          if (!owner.observationCurrent(tab, view, expectedState, b, url, completedGeneration)) return;
          a.message((pause ? tab.fingerprintError + "\n" : "") + "自测结果未保存："
              + BrowserFingerprintController.problem(failure));
        });
  }
}
