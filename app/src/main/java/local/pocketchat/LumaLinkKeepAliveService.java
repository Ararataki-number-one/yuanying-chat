package local.pocketchat;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.os.*;

/** Opt-in only. The Android 15 dataSync limit takes precedence over the saved preference. */
public final class LumaLinkKeepAliveService extends Service {
  private static final int ID = 4815;
  private static final String CHANNEL = "lumalink-events";
  private static final String STOP = "local.pocketchat.STOP_LINK";
  private static volatile boolean foreground;
  private static final Handler UI = new Handler(Looper.getMainLooper());
  private static final java.util.concurrent.ExecutorService IO = java.util.concurrent.Executors.newSingleThreadExecutor();
  private static final java.util.concurrent.atomic.AtomicLong requests = new java.util.concurrent.atomic.AtomicLong();
  private static volatile String primary = "";
  private static volatile boolean running;

  static boolean isRunning() { return running; }
  private String lastStatus = "";
  private final Handler main = new Handler(Looper.getMainLooper());
  private final KeepAlivePolicy updates = new KeepAlivePolicy();
  private final Runnable refresh = () -> {
    if (!running) return;
    updates.dispatched(SystemClock.elapsedRealtime());
    updateNotification();
  };
  private final Runnable listener = () -> {
    if (!running) return;
    long delay = updates.schedule(SystemClock.elapsedRealtime());
    if (delay >= 0) main.postDelayed(refresh, delay);
  };

  private static SharedPreferences prefs(Context c) {
    return c.getApplicationContext().getSharedPreferences(CHANNEL, MODE_PRIVATE);
  }
  private static KeepAlivePolicy.State state(Context c) {
    SharedPreferences p = prefs(c);
    return KeepAlivePolicy.restore(p.getBoolean("enabled", false), p.getBoolean("systemPaused", false));
  }

  static boolean enabled(Context c) { return state(c) == KeepAlivePolicy.State.ENABLED; }
  static boolean paused(Context c) { return state(c) == KeepAlivePolicy.State.SYSTEM_PAUSED; }

  private static void save(Context c, KeepAlivePolicy.State state) {
    prefs(c).edit().putBoolean("enabled", state == KeepAlivePolicy.State.ENABLED)
        .putBoolean("systemPaused", state == KeepAlivePolicy.State.SYSTEM_PAUSED).apply();
  }

  static void visible(Context context, boolean visible) {
    foreground = visible;
    Context app = context.getApplicationContext();
    reconcile(app);
    if (visible) IO.execute(() -> CloudSyncManager.retryDirty(app));
  }

  static void reconcile(Context context) {
    Context app = context.getApplicationContext();
    long request = requests.incrementAndGet();
    IO.execute(() -> {
      if (request != requests.get()) return;
      var peers = LumaLinkStore.listTrustedPeers(app);
      boolean wanted = enabled(app);
      if (request != requests.get()) return;
      primary = peers.isEmpty() ? "" : peers.get(0).nodeId;
      LinkStream.reconcile(app, foreground || running, peers);
      UI.post(() -> {
        if (request != requests.get()) return;
        if (running && (peers.isEmpty() || !wanted)) app.stopService(new Intent(app, LumaLinkKeepAliveService.class));
        else if (foreground && !running && wanted && !peers.isEmpty()) start(app);
      });
    });
  }

  private static boolean start(Context app) {
    try {
      app.startForegroundService(new Intent(app, LumaLinkKeepAliveService.class));
      return true;
    } catch (RuntimeException denied) {
      prefs(app).edit().putBoolean("enabled", false).apply();
      LumaLinkManager.notifyListeners();
      return false;
    }
  }

  static boolean setEnabled(Activity a, boolean value) {
    if (value && LinkSnapshots.primaryId().isEmpty()) return false;
    save(a, value ? KeepAlivePolicy.State.ENABLED : KeepAlivePolicy.State.OFF);
    if (value) {
      if (!start(a)) return false;
      if (Build.VERSION.SDK_INT >= 33 && a.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
          != PackageManager.PERMISSION_GRANTED) a.requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, ID);
    } else {
      a.stopService(new Intent(a, LumaLinkKeepAliveService.class));
    }
    LumaLinkManager.notifyListeners();
    return true;
  }

  private void updateNotification() {
    try {
      publishNotification();
    } catch (RuntimeException denied) {
      prefs(this).edit().putBoolean("enabled", false).apply();
      finishService();
    }
  }

  private void publishNotification() {
    String title = !primary.isEmpty() && LinkStream.connected(primary)
        ? "已连接电脑 LumaBrowse · 实时待命" : "LumaBrowse · 正在等待电脑连接";
    if (title.equals(lastStatus)) return;
    NotificationManager manager = getSystemService(NotificationManager.class);
    if (lastStatus.isEmpty()) manager.createNotificationChannel(new NotificationChannel(CHANNEL,"电脑实时互联",NotificationManager.IMPORTANCE_LOW));
    PendingIntent stop = PendingIntent.getService(this,ID,new Intent(this,getClass()).setAction(STOP),
        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    PendingIntent home = PendingIntent.getActivity(this, ID,
        new Intent(this, WindowHomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT),
        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    Notification n = new Notification.Builder(this, CHANNEL)
        .setContentIntent(home).setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
        .setSmallIcon(android.R.drawable.stat_notify_sync).setOnlyAlertOnce(true).setOngoing(true)
        .setContentTitle(title).setShowWhen(false).setVisibility(Notification.VISIBILITY_PRIVATE)
        .addAction(new Notification.Action.Builder((android.graphics.drawable.Icon)null, "断开", stop).build()).build();
    if (lastStatus.isEmpty()) startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
    else if (Build.VERSION.SDK_INT < 33 ||
        checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
      manager.notify(ID, n);
    } else {
      return;
    }
    lastStatus = title;
  }

  @Override public int onStartCommand(Intent intent, int flags, int startId) {
    if (intent != null && STOP.equals(intent.getAction())) {
      prefs(this).edit().putBoolean("enabled", false).apply();
      finishService();
      return START_NOT_STICKY;
    }
    if (running) return START_NOT_STICKY;
    running = true;
    refresh.run();
    if (!running) return START_NOT_STICKY;
    LumaLinkManager.addListener(listener);
    reconcile(this);
    LumaLinkManager.notifyListeners();
    return START_NOT_STICKY;
  }

  private void finishService() {
    running = false;
    main.removeCallbacks(refresh);
    LumaLinkManager.removeListener(listener);
    lastStatus = "";
    try { stopForeground(STOP_FOREGROUND_REMOVE); }
    catch (RuntimeException ignored) { /* Already demoted by the system. */ }
    finally { stopSelf(); }
    LumaLinkManager.notifyListeners();
    reconcile(this);
  }
  @Override public void onTimeout(int startId, int fgsType) {
    KeepAlivePolicy.onTimeout(state -> save(this, state), this::finishService);
  }
  @Override public void onDestroy() {
    main.removeCallbacks(refresh);
    LumaLinkManager.removeListener(listener);
    running = false;
    reconcile(this);
    LumaLinkManager.notifyListeners();
    super.onDestroy();
  }
  @Override public IBinder onBind(Intent intent) { return null; }
}
