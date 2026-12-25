package local.pocketchat;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

/** First-run network setup. Returning launches and shortcuts go directly to their destination. */
@android.annotation.SuppressLint("CustomSplashScreen") // Interactive first-use setup and shortcut routing.
public class BrandLaunchActivity extends ThemedActivity {
  private boolean busy;

  void route() {
    AppUpdates.schedule(this);
    AppSettings.put(this, "brandSeen", "true");
    String landing = AppSettings.startupLanding(this);
    ProfileCatalog catalog = ProfileCatalog.get(this);
    if (AppSettings.LANDING_LIST.equals(landing)) {
      startActivity(new Intent(this, WindowHomeActivity.class));
    } else if (AppSettings.LANDING_LAST_BROWSER.equals(landing)) {
      int id = AppSettings.recentSlot(this);
      if (id < 0 || !catalog.available(id)) id = AppSettings.defaultSlot(this);
      if (id >= 0 && catalog.available(id)) {
        catalog.opened(id);
        startActivity(EnvironmentOverviewUi.opening(this, id).putExtra("forceWebMode", true));
      } else {
        startActivity(new Intent(this, WindowHomeActivity.class));
      }
    } else {
      int id = AppSettings.defaultSlot(this);
      if (id >= 0 && catalog.available(id)) {
        catalog.opened(id);
        startActivity(EnvironmentOverviewUi.opening(this, id).putExtra("forceWebMode", true));
      } else {
        startActivity(new Intent(this, WindowHomeActivity.class));
      }
    }
    finish();
  }

  void startWithDirectNetwork(Runnable onStarted) {
    if (busy) return;
    int slot = Math.max(0, AppSettings.defaultSlot(this));
    if (getIntent().getBooleanExtra("previewBrand", false)) {
      finish();
      return;
    }
    busy = true;
    onStarted.run();

    EnvironmentSpec.Identity expected = null;
    String baseline = "";
    try {
      expected = ProfileCatalog.get(this).identity(slot);
      Context profile = Profiles.context(this, slot);
      baseline = NetworkChanges.hash(profile);
    } catch (Exception ignored) {}

    NetworkBridge.run(this, slot, "external", J.obj("proxy", "", "requireExternalVpn", false),
        baseline, expected, (ok, message, snapshot) -> {
          if (isFinishing() || isDestroyed()) return;
          busy = false;
          ProfileChatPrefs.invalidate(slot);
          route();
        });
  }

  void startWithNetworkSetup() {
    if (busy) return;
    if (getIntent().getBooleanExtra("previewBrand", false)) {
      finish();
      return;
    }
    AppUpdates.schedule(this);
    AppSettings.put(this, "brandSeen", "true");
    int slot = Math.max(0, AppSettings.defaultSlot(this));
    startActivity(new Intent(this, Profiles.activity(slot))
        .putExtra("openWindowAction", "network")
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
    finish();
  }

  @Override public void onCreate(Bundle state) {
    super.onCreate(state);
    int shortcutSlot = getIntent() == null ? -1 : getIntent().getIntExtra(EnvironmentShortcutHelper.EXTRA_SHORTCUT_SLOT, -1);
    if (shortcutSlot >= 0 && shortcutSlot < Profiles.MAX) {
      AppUpdates.schedule(this);
      AppSettings.put(this, "brandSeen", "true");
      if (ProfileCatalog.get(this).available(shortcutSlot)) {
        EnvironmentShortcutHelper.reportUsed(this, shortcutSlot);
        ProfileCatalog.get(this).opened(shortcutSlot);
        startActivity(EnvironmentOverviewUi.browserOpening(this, shortcutSlot));
      } else {
        startActivity(new Intent(this, WindowHomeActivity.class));
      }
      finish();
      return;
    }
    boolean preview = getIntent().getBooleanExtra("previewBrand", false);
    if (AppSettings.bool(this, "brandSeen", false) && !preview) {
      route();
      return;
    }
    setContentView(new BrandLaunchComposeScreen(this, preview).view());
    AppAppearance.window(getWindow());
  }
}
