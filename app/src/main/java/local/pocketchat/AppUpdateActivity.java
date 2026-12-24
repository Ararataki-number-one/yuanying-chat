package local.pocketchat;

import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

/** Foreground UI owner only. The provider owns transfer, verification and package lifetime. */
public class AppUpdateActivity extends ThemedActivity {
  private final Handler handler = new Handler(Looper.getMainLooper());
  private final Runnable tick = new Runnable() {
    @Override public void run() {
      refresh();
      handler.postDelayed(this, 1000);
    }
  };

  int originSlot;
  ReleaseHistory history;
  private long historyClient;
  boolean historyExpanded;
  int historyVisible = 10;
  private AppUpdateComposeScreen screen;
  private String installMessage = "";
  private long pendingInstall;
  private String expectedPackageUri = "";
  private boolean permissionPending;

  @Override public void onCreate(Bundle state) {
    super.onCreate(state);
    originSlot = getIntent().getIntExtra("originSlot", -1);
    if (state != null) {
      originSlot = state.getInt("originSlot", originSlot);
      pendingInstall = state.getLong("install");
      expectedPackageUri = state.getString("expectedPackageUri", "");
      installMessage = state.getString("installMessage", "");
      permissionPending = state.getBoolean("permission");
      historyExpanded = state.getBoolean("historyExpanded");
      historyVisible = Math.max(10, Math.min(100, state.getInt("historyVisible", 10)));
    }
    if (!AppUpdates.validSlot(originSlot)) originSlot = AppSettings.defaultSlot(this);
    history = ReleaseHistory.get(this);
    screen = new AppUpdateComposeScreen(this);
    setContentView(screen.view());
  }

  @Override protected void onResume() {
    super.onResume();
    attachHistory();
    handler.removeCallbacks(tick);
    handler.post(tick);
    AppUpdates.schedule(this);
    if (permissionPending) {
      permissionPending = false;
      // The package may have changed while Android's permission page was open.
      if (getPackageManager().canRequestPackageInstalls()) verifyForInstall(expectedPackageUri);
      else installMessage = "尚未允许安装更新，可稍后再次点击安装";
    }
  }

  @Override protected void onPause() {
    handler.removeCallbacks(tick);
    history.detach(historyClient);
    historyClient = 0;
    super.onPause();
  }

  @Override protected void onSaveInstanceState(Bundle state) {
    state.putInt("originSlot", originSlot);
    state.putLong("install", pendingInstall);
    state.putString("expectedPackageUri", expectedPackageUri);
    state.putString("installMessage", installMessage);
    state.putBoolean("permission", permissionPending);
    state.putBoolean("historyExpanded", historyExpanded);
    state.putInt("historyVisible", historyVisible);
    super.onSaveInstanceState(state);
  }

  private void refresh() {
    Bundle b = AppUpdates.call(this, "status", null);
    String state = b.getString("state", "");
    if (pendingInstall > 0) {
      if (!expectedPackageUri.equals(b.getString("packageUri", ""))) {
        pendingInstall = 0;
        installMessage = "安装包已变化，请重新确认安装";
      } else if (b.getLong("verifyRequestedSerial") != pendingInstall ||
          (!"ready".equals(state) && !"verifying".equals(state))) {
        pendingInstall = 0;
      } else if ("ready".equals(state) && b.getLong("verifiedSerial") == pendingInstall &&
                 AppLockManager.canPresentSheet(this)) {
        pendingInstall = 0;
        install(b.getString("uri", ""));
      }
    }
    screen.bind(b, installMessage, pendingInstall > 0, originSlot);
  }

  void action(String name) {
    installMessage = "";
    Bundle extras = new Bundle();
    if (AppUpdates.validSlot(originSlot)) extras.putInt("originSlot", originSlot);
    AppUpdates.call(this, name, extras);
    refresh();
  }

  void setPreference(String key, boolean value) {
    Bundle request = new Bundle();
    request.putBoolean(key, value);
    AppUpdates.call(this, "settings", request);
    refresh();
  }

  void setChannel(String channel) {
    Bundle request = new Bundle();
    request.putString("channel", channel);
    if (AppUpdates.validSlot(originSlot)) request.putInt("originSlot", originSlot);
    Bundle result = AppUpdates.call(this, "channel", request);
    installMessage = result.getString("channelError", "");
    pendingInstall = 0;
    permissionPending = false;
    refresh();
  }

  void chooseRoute(int slot) {
    // A paused/active download must continue on the scope recorded by AppUpdateManager.
    if (slot == originSlot || !AppUpdates.validSlot(slot) || !ProfileCatalog.get(this).available(slot)
        || !AppUpdates.call(this, "status", null).getBoolean("canChangeChannel")) return;
    originSlot = slot;
    AppUpdates.remember(this, slot);
    history.detach(historyClient);
    attachHistory();
    refresh();
  }

  private void attachHistory() {
    historyClient = history.attach(originSlot);
    if (historyExpanded) history.load(historyClient, historyVisible, false);
  }

  void toggleHistory() {
    historyExpanded = !historyExpanded;
    if (historyExpanded) history.load(historyClient, historyVisible, false);
    else {
      history.detach(historyClient);
      attachHistory();
    }
    refresh();
  }

  void loadHistory(boolean force) {
    if (!force) historyVisible = Math.min(100, historyVisible + 10);
    history.load(historyClient, historyVisible, force);
    refresh();
  }

  void deletePackage(long code, String packageUri) {
    pendingInstall = 0;
    permissionPending = false;
    Bundle extras = new Bundle();
    extras.putLong("code", code);
    extras.putString("packageUri", packageUri);
    Bundle result = AppUpdates.call(this, "deletePackage", extras);
    installMessage = result.getString("deleteError", "");
    refresh();
  }

  void verifyForInstall(String packageUri) {
    if (pendingInstall > 0) return;
    if (packageUri.isEmpty() || !packageUri.equals(AppUpdates.call(this, "status", null).getString("uri"))) {
      installMessage = "安装包已变化，请重新确认安装";
      refresh();
      return;
    }
    expectedPackageUri = packageUri;
    installMessage = "";
    Bundle result = AppUpdates.call(this, "verify", null);
    pendingInstall = result.getLong("requestedSerial");
    if (pendingInstall == 0) installMessage = result.getString("message", "暂时无法核验安装包");
    refresh();
  }

  void openInstallSettings() {
    try {
      permissionPending = true;
      startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
    } catch (Exception e) {
      permissionPending = false;
      installMessage = "请在手机设置中允许本应用安装未知应用";
      refresh();
    }
  }

  private void install(String target) {
    if (target.isEmpty()) {
      installMessage = "安装包尚未准备好，请重新下载";
      return;
    }
    if (!getPackageManager().canRequestPackageInstalls()) {
      screen.requestPermission();
      return;
    }
    try {
      Uri uri = Uri.parse(target);
      Intent intent = new Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
          .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
      intent.setClipData(ClipData.newRawUri("应用更新", uri));
      startActivity(intent);
    } catch (Exception e) {
      installMessage = "无法打开安装界面，请检查系统安装权限后重试";
    }
  }
}
