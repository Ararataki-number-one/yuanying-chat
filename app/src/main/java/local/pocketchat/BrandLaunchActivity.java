package local.pocketchat;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;

/** First-run setup. Resolve settings, identity and launch metadata on the same serial worker. */
@android.annotation.SuppressLint("CustomSplashScreen")
public class BrandLaunchActivity extends ThemedActivity {
  private static final ExecutorService STORAGE = Executors.newSingleThreadExecutor(
      work -> new Thread(work, "brand-launch-storage"));
  private boolean busy;

  // UI events own admission. A worker can only post a result to its own live Activity.
  private void resolve(Supplier<Runnable> prepare) {
    if (busy || isFinishing() || isDestroyed()) return;
    busy = true;
    STORAGE.execute(() -> {
      Runnable action;
      try {
        action = prepare.get();
      } catch (RuntimeException unavailable) {
        action = launch(home());
      }
      Runnable ready = action;
      runOnUiThread(() -> {
        if (isFinishing() || isDestroyed()) return;
        busy = false;
        ready.run();
      });
    });
  }

  private Intent home() { return new Intent(this, WindowHomeActivity.class); }

  private Runnable launch(Intent intent) {
    return () -> {
      startActivity(intent);
      finish();
    };
  }

  private void markSeen() {
    AppSettings.put(this, "brandSeen", "true");
    scheduleUpdates();
  }

  private void scheduleUpdates() {
    // Queue behind routing so the first frame does not wait for JobScheduler.
    STORAGE.execute(() -> {
      try { AppUpdates.schedule(this); } catch (RuntimeException ignored) {}
    });
  }

  private Runnable destination(String landing) {
    if (AppSettings.LANDING_LIST.equals(landing)) return launch(home());
    ProfileCatalog catalog = ProfileCatalog.get(this);
    int id = AppSettings.LANDING_LAST_BROWSER.equals(landing) ? AppSettings.recentSlot(this) : -1;
    if (id < 0 || !catalog.available(id)) id = AppSettings.defaultSlot(this);
    if (id < 0 || !catalog.available(id)) return launch(home());
    catalog.opened(id);
    return launch(EnvironmentOverviewUi.opening(this, id).putExtra("forceWebMode", true));
  }

  void route() {
    resolve(() -> {
      markSeen();
      return destination(AppSettings.startupLanding(this));
    });
  }

  void startWithDirectNetwork(Runnable onStarted) {
    if (busy) return;
    if (getIntent().getBooleanExtra("previewBrand", false)) {
      finish();
      return;
    }
    onStarted.run();
    resolve(() -> {
      int slot = Math.max(0, AppSettings.defaultSlot(this));
      EnvironmentSpec.Identity expected;
      String baseline;
      try {
        expected = ProfileCatalog.get(this).identity(slot);
        Context profile = Profiles.context(this, slot);
        baseline = NetworkChanges.hash(profile);
      } catch (Exception unavailable) {
        // Never mutate an unverified or replaced slot.
        return this::route;
      }
      return () -> {
        busy = true;
        NetworkBridge.run(this, slot, "external", J.obj("proxy", "", "requireExternalVpn", false),
            baseline, expected, (ok, message, snapshot) -> {
              if (isFinishing() || isDestroyed()) return;
              busy = false;
              ProfileChatPrefs.invalidate(slot);
              route();
            });
      };
    });
  }

  void startWithNetworkSetup() {
    if (getIntent().getBooleanExtra("previewBrand", false)) {
      finish();
      return;
    }
    resolve(() -> {
      markSeen();
      int slot = Math.max(0, AppSettings.defaultSlot(this));
      return launch(new Intent(this, Profiles.activity(slot))
          .putExtra("openWindowAction", "network")
          .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
    });
  }

  @Override public void onCreate(Bundle state) {
    super.onCreate(state);
    Intent intent = getIntent();
    int slot = intent == null ? -1 : intent.getIntExtra(EnvironmentShortcutHelper.EXTRA_SHORTCUT_SLOT, -1);
    boolean preview = intent != null && intent.getBooleanExtra("previewBrand", false);
    resolve(() -> {
      if (slot >= 0 && slot < Profiles.MAX) {
        markSeen();
        ProfileCatalog catalog = ProfileCatalog.get(this);
        if (!catalog.available(slot)) return launch(home());
        EnvironmentShortcutHelper.reportUsed(this, slot);
        catalog.opened(slot);
        return launch(EnvironmentOverviewUi.browserOpening(this, slot));
      }
      if (!preview) {
        var settings=AppSettings.read(this, "brandSeen", AppSettings.KEY_STARTUP_LANDING, "startupDirect");
        if (AppSettings.bool(settings, "brandSeen", false)) {
          scheduleUpdates();
          return destination(AppSettings.startupLanding(settings));
        }
      }
      return () -> {
        setContentView(new BrandLaunchComposeScreen(this, preview).view());
        AppAppearance.window(getWindow());
      };
    });
  }
}
