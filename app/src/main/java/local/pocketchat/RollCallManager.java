package local.pocketchat;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import java.io.IOException;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArraySet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONObject;

/**
 * Main coordinator for Mobile evening roll-call check-in (standalone on 4G/5G anywhere +
 * encrypted Iroh P2P sync &amp; remote trigger with paired Desktop {@code lulu浏览器}).
 */
final class RollCallManager {
  private RollCallManager() {}

  interface Callback<T> {
    void onResult(boolean ok, T value, String message);
  }

  static final class Snapshot {
    final RollCallModel.Config config;
    final RollCallModel.RuntimeState state;
    final List<RollCallModel.RunRecord> runs;
    final boolean running;
    final String todayDate;
    final boolean todayDone;
    final String activeVacation;
    final String pendingSmsPhone;
    final String pendingSmsTip;
    final int pendingSmsCooldownSecs;

    Snapshot(
        RollCallModel.Config config,
        RollCallModel.RuntimeState state,
        List<RollCallModel.RunRecord> runs,
        boolean running,
        String todayDate,
        boolean todayDone,
        String activeVacation,
        String pendingSmsPhone,
        String pendingSmsTip,
        int pendingSmsCooldownSecs) {
      this.config = config;
      this.state = state;
      this.runs = runs;
      this.running = running;
      this.todayDate = todayDate;
      this.todayDone = todayDone;
      this.activeVacation = activeVacation;
      this.pendingSmsPhone = pendingSmsPhone;
      this.pendingSmsTip = pendingSmsTip;
      this.pendingSmsCooldownSecs = pendingSmsCooldownSecs;
    }
  }

  private static final Handler MAIN = new Handler(Looper.getMainLooper());
  private static final ExecutorService WORKER =
      Executors.newFixedThreadPool(
          2,
          r -> {
            Thread t = new Thread(r, "pocket-rollcall");
            t.setDaemon(true);
            return t;
          });
  private static final CopyOnWriteArraySet<Runnable> LISTENERS = new CopyOnWriteArraySet<>();
  private static final AtomicBoolean RUNNING = new AtomicBoolean(false);
  private static final DateTimeFormatter ID_FMT = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss");
  private static final Object SMS_LOCK = new Object();
  private static RollCallAuth.PendingSecondAuth pendingSmsSession;

  static void addListener(Runnable r) {
    if (r != null) LISTENERS.add(r);
  }

  static void removeListener(Runnable r) {
    if (r != null) LISTENERS.remove(r);
  }

  static void scheduleOnStartupAsync(Context context) {
    Context app = context.getApplicationContext();
    WORKER.execute(() -> {
      try { RollCallScheduler.reschedule(app); } catch (RuntimeException ignored) {}
    });
  }

  static void notifyListeners() {
    MAIN.post(
        () -> {
          for (Runnable r : LISTENERS) {
            try { r.run(); } catch (RuntimeException ignored) {}
          }
        });
  }

  static String settingsSummary(Context context) {
    RollCallModel.Config cfg = RollCallStore.loadConfig(context);
    RollCallModel.RuntimeState st = RollCallStore.loadState(context);
    String today = RollCallClient.cstNow().toLocalDate().toString();
    boolean done = today.equals(st.lastSuccessDate) || (today.equals(st.dayDate) && st.dayChecked);
    if (done) return "今日已签到 · " + (cfg.autoEnabled ? "自动签到已开启" : "手动模式");
    if (!cfg.hasAnyCredential()) return "校内外随时随地 · 支持短信验证与地图选点";
    if (cfg.autoEnabled && !cfg.schedule.times.isEmpty()) {
      return "每日自动签到已开启 · " + cfg.schedule.times.get(0);
    }
    return cfg.hasLocation() ? "配置就绪 · 点击预检或立即签到" : "账号已登录 · 请在地图选点";
  }

  static Snapshot snapshotBlocking(Context context) {
    Context app = context.getApplicationContext();
    RollCallModel.Config cfg = RollCallStore.loadConfig(app);
    RollCallModel.RuntimeState st = RollCallStore.loadState(app);
    List<RollCallModel.RunRecord> runs = RollCallStore.loadRuns(app);
    ZonedDateTime now = RollCallClient.cstNow();
    String today = now.toLocalDate().toString();
    boolean done = today.equals(st.lastSuccessDate) || (today.equals(st.dayDate) && st.dayChecked);
    String vac = RollCallClient.matchedVacation(cfg, now.toLocalDate());
    String smsPhone = "";
    String smsTip = "";
    int smsCooldown = 0;
    synchronized (SMS_LOCK) {
      if (pendingSmsSession != null
          && System.currentTimeMillis() - pendingSmsSession.createdAtMs < 600_000L) {
        smsPhone = pendingSmsSession.phoneMasked();
        smsTip = pendingSmsSession.tip;
        smsCooldown = pendingSmsSession.resendAfterSecs();
      } else {
        pendingSmsSession = null;
      }
    }
    return new Snapshot(
        cfg, st, runs, RUNNING.get(), today, done, vac, smsPhone, smsTip, smsCooldown);
  }

  static void saveConfigAsync(
      Context context, RollCallModel.Config cfg, Callback<Snapshot> callback) {
    Context app = context.getApplicationContext();
    WORKER.execute(
        () -> {
          try {
            RollCallStore.saveConfig(app, cfg);
            RollCallScheduler.reschedule(app);
            Snapshot snap = snapshotBlocking(app);
            notifyListeners();
            deliver(callback, true, snap, "晚点名配置已加密保存");
          } catch (Exception e) {
            deliver(callback, false, null, e.getMessage() == null ? "保存失败" : e.getMessage());
          }
        });
  }

  static void startSsoAsync(
      Context context,
      String username,
      String password,
      boolean saveCredentials,
      Callback<String> callback) {
    Context app = context.getApplicationContext();
    WORKER.execute(
        () -> {
          try {
            RollCallModel.Config old = RollCallStore.loadConfig(app);
            String u = (username == null || username.trim().isEmpty()) ? old.username : username.trim();
            String p = (password == null || password.isEmpty()) ? old.password : password;
            if (u.isEmpty() || p.isEmpty()) {
              deliver(callback, false, "", "请先填写学号和密码");
              return;
            }
            if (saveCredentials) {
              RollCallStore.saveConfig(app, withAuth(old, u, p, old.token, old.cookie));
            }
            RollCallAuth.AuthOutcome out = RollCallAuth.startSsoLogin(u, p);
            if (out.token != null && !out.token.isEmpty()) {
              synchronized (SMS_LOCK) { pendingSmsSession = null; }
              RollCallModel.Config latest = RollCallStore.loadConfig(app);
              RollCallStore.saveConfig(
                  app,
                  withAuth(
                      latest,
                      saveCredentials ? u : latest.username,
                      saveCredentials ? p : latest.password,
                      out.token,
                      latest.cookie));
              RollCallScheduler.reschedule(app);
              notifyListeners();
              deliver(callback, true, "token_ready", "登录成功，已自动加密保存晚点名 Token");
            } else if (out.pendingSms != null) {
              synchronized (SMS_LOCK) { pendingSmsSession = out.pendingSms; }
              notifyListeners();
              deliver(
                  callback,
                  true,
                  "sms_required",
                  "校外网络触发短信二次验证（" + out.pendingSms.phoneMasked() + "），请点击发送验证码");
            } else {
              deliver(callback, false, "", "未获取到凭证");
            }
          } catch (Exception e) {
            deliver(callback, false, "", e.getMessage() == null ? "SSO 登录失败" : e.getMessage());
          }
        });
  }

  static void sendSmsCodeAsync(Callback<Integer> callback) {
    WORKER.execute(
        () -> {
          RollCallAuth.PendingSecondAuth session;
          synchronized (SMS_LOCK) { session = pendingSmsSession; }
          if (session == null) {
            deliver(callback, false, 0, "请先点击「登录并获取凭证」发起短信验证");
            return;
          }
          try {
            RollCallAuth.SmsSendResult res = session.sendCode();
            notifyListeners();
            deliver(
                callback,
                true,
                res.intervalSecs,
                "验证码已发送，有效期 " + res.expireSecs + " 秒");
          } catch (Exception e) {
            deliver(callback, false, 0, e.getMessage() == null ? "发送验证码失败" : e.getMessage());
          }
        });
  }

  static void verifySmsCodeAsync(Context context, String code, Callback<String> callback) {
    Context app = context.getApplicationContext();
    WORKER.execute(
        () -> {
          RollCallAuth.PendingSecondAuth session;
          synchronized (SMS_LOCK) { session = pendingSmsSession; }
          if (session == null) {
            deliver(callback, false, "", "短信验证会话已过期，请重新点击登录");
            return;
          }
          try {
            String tok = session.verifyCode(code);
            synchronized (SMS_LOCK) { pendingSmsSession = null; }
            RollCallModel.Config latest = RollCallStore.loadConfig(app);
            RollCallStore.saveConfig(app, withAuth(latest, latest.username, latest.password, tok, latest.cookie));
            RollCallScheduler.reschedule(app);
            notifyListeners();
            deliver(callback, true, tok, "短信验证成功！已加密保存晚点名 Token");
          } catch (Exception e) {
            deliver(callback, false, "", e.getMessage() == null ? "验证码校验失败" : e.getMessage());
          }
        });
  }

  static void exchangeCookieAsync(Context context, String rawCookie, Callback<String> callback) {
    Context app = context.getApplicationContext();
    WORKER.execute(
        () -> {
          try {
            RollCallModel.Config old = RollCallStore.loadConfig(app);
            String c = (rawCookie == null || rawCookie.trim().isEmpty()) ? old.cookie : rawCookie.trim();
            String tok = RollCallAuth.cookieLogin(c);
            RollCallStore.saveConfig(app, withAuth(old, old.username, old.password, tok, c));
            RollCallScheduler.reschedule(app);
            notifyListeners();
            deliver(callback, true, tok, "Cookie 换票成功，已更新晚点名 Token");
          } catch (Exception e) {
            deliver(callback, false, "", e.getMessage() == null ? "Cookie 换票失败" : e.getMessage());
          }
        });
  }

  static void runAsync(
      Context context, String mode, boolean dryRun, boolean force, Callback<RollCallModel.RunRecord> cb) {
    Context app = context.getApplicationContext();
    WORKER.execute(
        () -> {
          if (!RUNNING.compareAndSet(false, true)) {
            deliver(cb, false, null, "已有一轮签到任务正在执行，请稍候");
            return;
          }
          notifyListeners();
          try {
            RollCallModel.RunRecord rec = executeFlowBlocking(app, mode, dryRun, force, null);
            String msg =
                !rec.error.isEmpty()
                    ? rec.error
                    : (rec.logs.isEmpty() ? rec.status : rec.logs.get(rec.logs.size() - 1));
            deliver(cb, rec.isOk(), rec, msg);
          } finally {
            RUNNING.set(false);
            notifyListeners();
          }
        });
  }

  static void runScheduledInBackground(Context app, Runnable onFinished) {
    WORKER.execute(
        () -> {
          try {
            if (!RUNNING.compareAndSet(false, true)) return;
            try {
              RollCallModel.Config cfg = RollCallStore.loadConfig(app);
              if (!cfg.autoEnabled) return;
              RollCallModel.RunRecord rec = executeFlowBlocking(app, "scheduled", false, false, null);
              if ("success".equals(rec.status)) {
                RollCallScheduler.postLocalNotification(
                    app, "晚点名自动签到成功", "校区：" + rec.campus + " · " + rec.actualLocation);
              } else if ("error".equals(rec.status) || "out_of_range".equals(rec.status)) {
                RollCallScheduler.postLocalNotification(app, "晚点名自动签到失败，请处理", rec.error);
              }
            } finally {
              RUNNING.set(false);
              notifyListeners();
            }
          } finally {
            if (onFinished != null) onFinished.run();
          }
        });
  }

  static void testNotifyAsync(Context context, Callback<String> callback) {
    Context app = context.getApplicationContext();
    WORKER.execute(
        () -> {
          try {
            RollCallModel.Config cfg = RollCallStore.loadConfig(app);
            if ("none".equals(cfg.notify.notifyType)) {
              RollCallScheduler.postLocalNotification(
                  app, "元婴期院士 · 晚点名通知测试", "本机推送通知工作正常。");
              deliver(callback, true, "", "已发送本机测试通知");
              return;
            }
            RollCallClient.sendExternalNotify(
                cfg.notify, "元婴期院士 · 晚点名签到推送测试", "外部推送通道配置正常。");
            deliver(callback, true, "", "外部测试推送发送成功");
          } catch (Exception e) {
            deliver(callback, false, "", e.getMessage() == null ? "推送失败" : e.getMessage());
          }
        });
  }

  /** Pulls full encrypted roll-call config from paired Desktop {@code lulu浏览器} over Iroh P2P. */
  static void pullConfigFromPcAsync(Context context, Callback<Snapshot> callback) {
    Context app = Profiles.global(context).getApplicationContext();
    WORKER.execute(
        () -> {
          try {
            LumaLinkStore.TrustedPeer peer = firstPeer(app);
            JSONObject resp =
                LumaLinkNode.rpcCallBlocking(
                    app, peer, RollCallModel.RPC_METHOD_SYNC, J.obj("direction", "pull"));
            if (!resp.optBoolean("ok", false)) {
              JSONObject err = resp.optJSONObject("error");
              throw new IOException(err != null ? err.optString("message", "电脑端未支持同步") : "电脑端返回错误");
            }
            JSONObject result = resp.optJSONObject("result");
            JSONObject cfgObj = result == null ? null : result.optJSONObject("config");
            if (cfgObj == null) throw new IOException("电脑端未返回配置数据");
            RollCallModel.Config incoming = RollCallModel.Config.fromJson(cfgObj);
            RollCallStore.saveConfig(app, incoming);
            RollCallScheduler.reschedule(app);
            Snapshot snap = snapshotBlocking(app);
            notifyListeners();
            deliver(callback, true, snap, "已从电脑「" + peer.name + "」加密同步晚点名配置与 Token");
          } catch (Exception e) {
            deliver(callback, false, null, e.getMessage() == null ? "从电脑同步失败" : e.getMessage());
          }
        });
  }

  /** Pushes Mobile's current roll-call config (incl. SMS-verified token) to paired Desktop over Iroh P2P. */
  static void pushConfigToPcAsync(Context context, Callback<String> callback) {
    Context app = Profiles.global(context).getApplicationContext();
    WORKER.execute(
        () -> {
          try {
            LumaLinkStore.TrustedPeer peer = firstPeer(app);
            RollCallModel.Config cfg = RollCallStore.loadConfig(app);
            JSONObject params = J.obj("direction", "push", "config", cfg.toJson());
            JSONObject resp =
                LumaLinkNode.rpcCallBlocking(app, peer, RollCallModel.RPC_METHOD_SYNC, params);
            if (!resp.optBoolean("ok", false)) {
              JSONObject err = resp.optJSONObject("error");
              throw new IOException(err != null ? err.optString("message", "推送配置失败") : "推送配置失败");
            }
            deliver(callback, true, "", "已加密同步到电脑「" + peer.name + "」");
          } catch (Exception e) {
            deliver(callback, false, "", e.getMessage() == null ? "推送到电脑失败" : e.getMessage());
          }
        });
  }

  /** Remotely triggers Desktop {@code lulu浏览器} to run a probe or check-in over Iroh P2P. */
  static void triggerOnPcAsync(Context context, boolean checkin, Callback<String> callback) {
    Context app = Profiles.global(context).getApplicationContext();
    WORKER.execute(
        () -> {
          try {
            LumaLinkStore.TrustedPeer peer = firstPeer(app);
            JSONObject params = J.obj("action", checkin ? "checkin" : "probe", "force", false);
            JSONObject resp =
                LumaLinkNode.rpcCallBlocking(app, peer, RollCallModel.RPC_METHOD_TRIGGER, params);
            if (!resp.optBoolean("ok", false)) {
              JSONObject err = resp.optJSONObject("error");
              throw new IOException(err != null ? err.optString("message", "远程触发失败") : "远程触发失败");
            }
            JSONObject result = resp.optJSONObject("result");
            boolean ok = result != null && result.optBoolean("ok", false);
            String msg = result != null ? result.optString("message", ok ? "电脑端执行完成" : "电脑端执行失败") : "已完成";
            deliver(callback, ok, msg, "电脑端「" + peer.name + "」：" + msg);
          } catch (Exception e) {
            deliver(callback, false, "", e.getMessage() == null ? "远程触发电脑失败" : e.getMessage());
          }
        });
  }

  static RollCallModel.RunRecord executeFlowBlocking(
      Context app, String modeIn, boolean dryRun, boolean force, String baseUrlOverride) {
    long started = System.currentTimeMillis();
    ZonedDateTime nowCst = RollCallClient.cstNow();
    String today = nowCst.toLocalDate().toString();
    String id = ID_FMT.format(nowCst) + "-" + RollCallCrypto.randomHex(2);
    String mode = dryRun ? "probe" : modeIn;
    List<String> logs = new ArrayList<>();
    RollCallModel.Config cfg = RollCallStore.loadConfig(app);
    RollCallModel.RuntimeState prevState = RollCallStore.loadState(app);

    if (!force && !dryRun) {
      String vac = RollCallClient.matchedVacation(cfg, nowCst.toLocalDate());
      if (vac != null) {
        logs.add("今日处于假期「" + vac + "」内，自动跳过");
        return finish(app, cfg, prevState, id, mode, "vacation", started, "", false, 0, 0, "", "", logs, today);
      }
    }
    if (!cfg.hasAnyCredential()) {
      logs.add("未配置凭据（Token / Cookie / 学号密码），跳过");
      return finish(app, cfg, prevState, id, mode, "skipped", started, "", false, 0, 0, "", "", logs, today);
    }

    String token = cfg.token;
    boolean mintedNow = false;
    if (token.isEmpty()) {
      try {
        token = mintSilent(cfg, logs);
        mintedNow = true;
        cfg = withAuth(cfg, cfg.username, cfg.password, token, cfg.cookie);
        RollCallStore.saveConfig(app, cfg);
      } catch (Exception e) {
        String err = RollCallModel.scrubSecrets(e.getMessage(), cfg);
        logs.add("自动换取 Token 失败：" + err);
        return finish(app, cfg, prevState, id, mode, "error", started, "", false, 0, 0, "", err, logs, today);
      }
    }

    RollCallClient client = new RollCallClient(baseUrlOverride, token);
    JSONObject initObj = null;
    RollCallClient.ProtocolException initErr = null;
    try {
      initObj = client.initPlan();
    } catch (RollCallClient.ProtocolException e) {
      initErr = e;
    }

    String mintFail = "";
    if (initErr != null && !mintedNow && cfg.hasLoginCredential()) {
      logs.add("init 失败，尝试自动刷新 Token 后重试…");
      try {
        String fresh = mintSilent(cfg, logs);
        if (!fresh.isEmpty() && !fresh.equals(token)) {
          cfg = withAuth(cfg, cfg.username, cfg.password, fresh, cfg.cookie);
          RollCallStore.saveConfig(app, cfg);
          client = new RollCallClient(baseUrlOverride, fresh);
          initObj = client.initPlan();
          initErr = null;
        }
      } catch (Exception me) {
        mintFail = me.getMessage() == null ? "" : me.getMessage();
      }
    }

    if (initErr != null) {
      String detail = initErr.getMessage();
      if (!mintFail.isEmpty()) detail += "；刷新 Token 失败：" + mintFail;
      String scrubbed = RollCallModel.scrubSecrets(detail, cfg);
      String status = "token_rejected".equals(initErr.kind) ? "error" : "no_plan";
      logs.add("获取今日计划失败：" + scrubbed);
      return finish(app, cfg, prevState, id, mode, status, started, "", false, 0, 0, "", scrubbed, logs, today);
    }

    RollCallClient.ParsedPlan plan;
    try {
      plan = RollCallClient.parseInit(initObj);
    } catch (RollCallClient.ProtocolException e) {
      String err = RollCallModel.scrubSecrets(e.getMessage(), cfg);
      logs.add("解析 init 失败：" + err);
      return finish(app, cfg, prevState, id, mode, "error", started, "", false, 0, 0, "", err, logs, today);
    }

    RollCallModel.RuntimeState cachedState =
        new RollCallModel.RuntimeState(
            plan.checked ? today : prevState.lastSuccessDate,
            System.currentTimeMillis(),
            prevState.lastSlotKey,
            today,
            plan.start,
            plan.end,
            plan.polygonCount,
            plan.checked);
    RollCallStore.saveState(app, cachedState);
    logs.add("今日计划：状态=" + plan.fstate + "，时段 " + plan.start + "-" + plan.end + "，围栏 " + plan.polygonCount + " 个");

    if (!dryRun && plan.checked) {
      logs.add("学校端显示今日已完成签到，无需重复提交");
      return finish(app, cfg, cachedState, id, mode, "already_checked", started, "", false, 0, 0, "", "", logs, today);
    }
    if (!plan.hasPlan || plan.polygonCount == 0) {
      logs.add("今日暂无晚点名计划（schoolData 为空）");
      return finish(app, cfg, cachedState, id, mode, "no_plan", started, "", false, 0, 0, "", "", logs, today);
    }

    if (dryRun) {
      try {
        RollCallClient.ResolvedPlace place = RollCallClient.resolveLocation(cfg, null);
        double[] pt =
            cfg.locationJitterM > 0
                ? RollCallClient.jitterLocation(place.lon, place.lat, cfg.locationJitterM, null)
                : new double[] {place.lon, place.lat};
        List<RollCallClient.CampusHit> hits = client.checkLocation(pt[0], pt[1], plan.rangeJson);
        if (!hits.isEmpty()) {
          String cname = hits.get(0).name.isEmpty() ? hits.get(0).id : hits.get(0).name;
          logs.add(String.format(Locale.ROOT, "定位预检通过（未真打卡）：命中「%s」(%.5f, %.5f)", cname, pt[0], pt[1]));
          return finish(app, cfg, cachedState, id, mode, "probe_ok", started, cname, false, pt[0], pt[1], place.actualLocation, "", logs, today);
        }
        String err = String.format(Locale.ROOT, "定位预检未命中学校围栏（%.5f, %.5f），请在地图重新选点", pt[0], pt[1]);
        logs.add(err);
        return finish(app, cfg, cachedState, id, mode, "out_of_range", started, "", false, pt[0], pt[1], place.actualLocation, err, logs, today);
      } catch (RollCallClient.ProtocolException e) {
        String err = RollCallModel.scrubSecrets(e.getMessage(), cfg);
        logs.add("预检失败：" + err);
        return finish(app, cfg, cachedState, id, mode, "error", started, "", false, 0, 0, "", err, logs, today);
      }
    }

    try {
      RollCallClient.CheckinOutcome out = RollCallClient.doCheckin(client, cfg, plan, null, logs);
      RollCallModel.RuntimeState doneState =
          new RollCallModel.RuntimeState(
              today, System.currentTimeMillis(), cachedState.lastSlotKey,
              today, plan.start, plan.end, plan.polygonCount, true);
      RollCallStore.saveState(app, doneState);
      logs.add(String.format(Locale.ROOT, "晚点名签到成功！校区=%s 坐标=%.5f,%.5f 迟到=%b",
          out.campus, out.place.lon, out.place.lat, out.isLate));
      return finish(app, cfg, doneState, id, mode, "success", started, out.campus, out.isLate,
          out.place.lon, out.place.lat, out.place.actualLocation, "", logs, today);
    } catch (RollCallClient.ProtocolException e) {
      String status = "out_of_range".equals(e.kind) ? "out_of_range" : ("no_plan".equals(e.kind) ? "no_plan" : "error");
      String err = RollCallModel.scrubSecrets(e.getMessage(), cfg);
      logs.add("签到失败：" + err);
      return finish(app, cfg, cachedState, id, mode, status, started, "", false, 0, 0, "", err, logs, today);
    }
  }

  private static RollCallModel.RunRecord finish(
      Context app,
      RollCallModel.Config cfg,
      RollCallModel.RuntimeState st,
      String id,
      String mode,
      String status,
      long startedMs,
      String campus,
      boolean isLate,
      double lon,
      double lat,
      String actualLocation,
      String error,
      List<String> logs,
      String today) {
    long finished = System.currentTimeMillis();
    RollCallModel.RunRecord rec =
        new RollCallModel.RunRecord(
            id, mode, status, startedMs, finished, campus, isLate, lon, lat, actualLocation, error, logs);
    RollCallStore.appendRun(app, rec);
    if (!"probe".equals(mode) && ("success".equals(status) || "error".equals(status) || "out_of_range".equals(status))) {
      if (!"none".equals(cfg.notify.notifyType)) {
        String title =
            "success".equals(status)
                ? "晚点名签到成功"
                : ("out_of_range".equals(status) ? "晚点名定位不在学校围栏内" : "晚点名签到失败");
        String body = error.isEmpty() ? String.join("\n", logs) : error;
        try { RollCallClient.sendExternalNotify(cfg.notify, title, body); } catch (Exception ignored) {}
      }
    }
    return rec;
  }

  private static String mintSilent(RollCallModel.Config cfg, List<String> logs) throws Exception {
    if (!cfg.cookie.isEmpty()) {
      try {
        String tok = RollCallAuth.cookieLogin(cfg.cookie);
        logs.add("已通过 Cookie 自动换取 Token");
        return tok;
      } catch (Exception e) {
        if (cfg.username.isEmpty() || cfg.password.isEmpty()) throw e;
      }
    }
    if (!cfg.username.isEmpty() && !cfg.password.isEmpty()) {
      RollCallAuth.AuthOutcome out = RollCallAuth.startSsoLogin(cfg.username, cfg.password);
      if (out.token != null && !out.token.isEmpty()) {
        logs.add("已通过账号密码 SSO 自动换取 Token");
        return out.token;
      }
      if (out.pendingSms != null) {
        throw new IOException(
            "校外网络触发短信二次验证（" + out.pendingSms.phoneMasked() + "），请在晚点名页面输入 6 位短信验证码完成登录");
      }
    }
    throw new IOException("未配置可用 Cookie 或学号密码");
  }

  private static LumaLinkStore.TrustedPeer firstPeer(Context app) throws IOException {
    List<LumaLinkStore.TrustedPeer> peers = LumaLinkStore.listTrustedPeers(app);
    if (peers.isEmpty()) throw new IOException("尚未配对电脑「lulu浏览器」，请先在「设备互联」扫码配对");
    return peers.get(0);
  }

  private static RollCallModel.Config withAuth(
      RollCallModel.Config base, String u, String p, String tok, String cookie) {
    return new RollCallModel.Config(
        base.autoEnabled, u, p, tok, cookie,
        base.longitude, base.latitude, base.actualLocation, base.locations,
        base.locationJitterM, base.schedule, base.skipRanges, base.notify,
        System.currentTimeMillis());
  }

  private static <T> void deliver(Callback<T> cb, boolean ok, T value, String msg) {
    if (cb == null) return;
    MAIN.post(() -> cb.onResult(ok, value, msg == null ? "" : msg));
  }
}
