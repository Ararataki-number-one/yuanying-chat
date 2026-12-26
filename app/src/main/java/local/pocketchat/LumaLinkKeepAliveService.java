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
  private static boolean foreground;
  private static volatile boolean running;

  static boolean isRunning() { return running; }
  private String lastStatus = "";
  private final Runnable listener = this::updateNotification;

  private static SharedPreferences prefs(Context c) {
    return c.getApplicationContext().getSharedPreferences(CHANNEL, MODE_PRIVATE);
  }
  static boolean enabled(Context c) { return prefs(c).getBoolean("enabled", false); }

  static void visible(Context context, boolean visible) {
    foreground = visible;
    Context app = context.getApplicationContext();
    reconcile(app);
    if (visible) {
      if (enabled(app) && !running && LumaLinkStore.hasTrustedPeers(app)) start(app);
      CloudSyncManager.retryDirty(app);
    }
  }

  static void reconcile(Context app) {
    LinkStream.reconcile(app, foreground || running);
    if (running && !LumaLinkStore.hasTrustedPeers(app))
      app.stopService(new Intent(app, LumaLinkKeepAliveService.class));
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
    if (value && !LumaLinkStore.hasTrustedPeers(a)) return false;
    prefs(a).edit().putBoolean("enabled", value).apply();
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
    if (!running) return;
    LumaLinkStore.TrustedPeer peer = LumaLinkManager.resolvePeerFor(this, "");
    String title = peer != null && LinkStream.connected(peer.nodeId)
        ? "已连接电脑 LumaBrowse · 实时待命" : "LumaBrowse · 正在等待电脑连接";
    if (title.equals(lastStatus)) return;
    NotificationManager manager = getSystemService(NotificationManager.class);
    manager.createNotificationChannel(new NotificationChannel(CHANNEL,"电脑实时互联",NotificationManager.IMPORTANCE_LOW));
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
    try {
      startForeground(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
      lastStatus = title;
    } catch (RuntimeException denied) {
      prefs(this).edit().putBoolean("enabled", false).apply();
      finishService();
    }
  }

  @Override public int onStartCommand(Intent intent, int flags, int startId) {
    if (intent != null && STOP.equals(intent.getAction())) {
      prefs(this).edit().putBoolean("enabled", false).apply();
      finishService();
      return START_NOT_STICKY;
    }
    running = true;
    updateNotification();
    if (!running || !enabled(this) || !LumaLinkStore.hasTrustedPeers(this)) {
      finishService();
      return START_NOT_STICKY;
    }
    LumaLinkManager.addListener(listener);
    reconcile(this);
    LumaLinkManager.notifyListeners();
    return START_NOT_STICKY;
  }

  private void finishService() {
    running = false;
    stopForeground(STOP_FOREGROUND_REMOVE);
    stopSelf();
    if (!foreground) LinkStream.reconcile(this, false);
  }
  @Override public void onTimeout(int startId, int fgsType) { finishService(); }
  @Override public void onDestroy() {
    LumaLinkManager.removeListener(listener);
    running = false;
    if (!foreground) LinkStream.reconcile(this, false);
    LumaLinkManager.notifyListeners();
    super.onDestroy();
  }
  @Override public IBinder onBind(Intent intent) { return null; }
}
