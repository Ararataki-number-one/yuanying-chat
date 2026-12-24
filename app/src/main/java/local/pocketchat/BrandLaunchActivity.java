package local.pocketchat;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** 15-second flagship first-run onboarding: 1-tap direct-network start or proxy/subscription setup. */
@android.annotation.SuppressLint("CustomSplashScreen") // Interactive first-use setup and shortcut routing.
public class BrandLaunchActivity extends ThemedActivity {
  private boolean busy;

  void route() {
    AppUpdates.schedule(this);
    AppSettings.put(this, "brandSeen", "true");
    int id = AppSettings.defaultSlot(this);
    if (AppSettings.bool(this, "startupDirect", true) && id >= 0 && ProfileCatalog.get(this).available(id)) {
      ProfileCatalog.get(this).opened(id);
      startActivity(EnvironmentOverviewUi.opening(this, id).putExtra("forceWebMode", true));
    } else {
      startActivity(new Intent(this, WindowHomeActivity.class));
    }
    finish();
  }

  private void startWithDirectNetwork(Button primaryBtn, Button secondaryBtn, TextView statusHint) {
    if (busy) return;
    int slot = Math.max(0, AppSettings.defaultSlot(this));
    if (getIntent().getBooleanExtra("previewBrand", false)) {
      finish();
      return;
    }
    busy = true;
    primaryBtn.setEnabled(false);
    secondaryBtn.setEnabled(false);
    primaryBtn.setText("正在初始化默认环境…");
    statusHint.setText("正在为默认环境启用手机当前网络（稍后随时可切换代理或订阅）");
    statusHint.setVisibility(View.VISIBLE);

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

  private void startWithNetworkSetup() {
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
    int dp = DesignUi.dp(this, 1);
    LinearLayout root = DesignUi.screen(this);
    root.setBackgroundColor(ReferenceUi.canvasBg());
    ScrollView scroll = new ScrollView(this);
    scroll.setFillViewport(true);
    LinearLayout content = DesignUi.column(this);
    content.setPadding(dp * 20, dp * 20, dp * 20, dp * 20);

    // Hero badge + title
    LinearLayout hero = DesignUi.column(this);
    hero.setGravity(Gravity.CENTER_HORIZONTAL);
    ImageView emblem = new ImageView(this);
    emblem.setImageDrawable(new ReferenceUi.IconTileDrawable(this, "brand", 58, false, true));
    hero.addView(emblem, new LinearLayout.LayoutParams(dp * 58, dp * 58));

    TextView title = ReferenceUi.displayTitle(this, "元婴期院士", true);
    title.setGravity(Gravity.CENTER);
    title.setPadding(0, dp * 12, 0, dp * 5);
    hero.addView(title, new LinearLayout.LayoutParams(-1, -2));

    TextView subtitle = ReferenceUi.workspaceText(this,
        "独立 Chromium 158 多环境隐私浏览器\n支持反重力、ChatGPT、Claude、Gemini 与自定义主页",
        13, ReferenceUi.secondaryInk(), false);
    subtitle.setGravity(Gravity.CENTER);
    subtitle.setLineSpacing(dp * 2, 1f);
    hero.addView(subtitle, new LinearLayout.LayoutParams(-1, -2));
    content.addView(hero, new LinearLayout.LayoutParams(-1, -2));

    // Spec strip card
    LinearLayout specCard = ReferenceUi.modalGroup(this);
    LinearLayout strip = ReferenceUi.specStrip(this, new String[][]{
        {"独立内核", "Chromium 158"},
        {"多 AI 主页", "可自由定制"},
        {"环境隔离", "独立 Profile"}
    });
    LinearLayout.LayoutParams stp = new LinearLayout.LayoutParams(-1, -2);
    stp.setMargins(dp * 10, dp * 10, dp * 10, dp * 10);
    specCard.addView(strip, stp);
    LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(-1, -2);
    spLp.topMargin = dp * 14;
    content.addView(specCard, spLp);

    // Feature overview card
    LinearLayout card = ReferenceUi.modalGroup(this);
    String[][] items = {
        {"browser", "多平台成套桌面指纹与多主页", "内置反重力、ChatGPT、Claude、Gemini 与自定义主页；Windows / macOS / Linux 成套画像，覆盖 iframe 与 Worker 一致性。"},
        {"globe", "单环境防泄漏网络", "各环境独立绑定代理订阅、HTTP/SOCKS5 或手机直连；支持批量测速、一键切最快入口与广告追踪可选拦截。"},
        {"shield", "应用锁与隐私防窥", "支持系统指纹/面容应用锁、多任务防截屏模糊，以及 94%+ 内核复用增量更新。"}
    };
    for (String[] item : items) {
      ReferenceUi.modalTopicItem(card, item[0], item[1], item[2]);
    }
    LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(-1, -2);
    cardLp.topMargin = dp * 12;
    content.addView(card, cardLp);

    TextView statusHint = ReferenceUi.workspaceText(this, "", ReferenceUi.SECONDARY_SIZE, ReferenceUi.brandBlue(), false);
    statusHint.setGravity(Gravity.CENTER);
    statusHint.setPadding(dp * 6, dp * 10, dp * 6, 0);
    statusHint.setVisibility(View.GONE);
    content.addView(statusHint, new LinearLayout.LayoutParams(-1, -2));

    // Two unmistakable 1-tap start paths
    final Button[] primaryRef = {null};
    final Button[] secondaryRef = {null};
    Button primary = ReferenceUi.button(this, "立即体验 · 使用手机当前网络", true, () ->
        startWithDirectNetwork(primaryRef[0], secondaryRef[0], statusHint));
    ReferenceControls.stylePill(primary, true, false);
    primaryRef[0] = primary;
    LinearLayout.LayoutParams p1 = new LinearLayout.LayoutParams(-1, -2);
    p1.topMargin = dp * 14;
    content.addView(primary, p1);

    Button secondary = ReferenceUi.button(this, "导入代理订阅 / 配置专属线路", false, this::startWithNetworkSetup);
    ReferenceControls.stylePill(secondary, false, false);
    secondaryRef[0] = secondary;
    LinearLayout.LayoutParams p2 = new LinearLayout.LayoutParams(-1, -2);
    p2.topMargin = dp * 8;
    content.addView(secondary, p2);

    Button skip = ReferenceUi.link(this, preview ? "返回设置" : "稍后配置（保持严控断网进入）", () -> {
      if (preview) finish();
      else route();
    });
    skip.setTextSize(ReferenceUi.SECONDARY_SIZE);
    LinearLayout.LayoutParams skLp = new LinearLayout.LayoutParams(-2, -2);
    skLp.gravity = Gravity.CENTER_HORIZONTAL;
    skLp.topMargin = dp * 4;
    content.addView(skip, skLp);

    TextView version = ReferenceUi.tabular(ReferenceUi.workspaceText(this,
        "版本 " + AppVersion.name(this) + " · 独立 Chromium " + CefriumEngine.chromiumVersion(),
        12, ReferenceUi.secondaryInk(), false));
    version.setGravity(Gravity.CENTER);
    version.setPadding(0, dp * 4, 0, dp * 4);
    content.addView(version, new LinearLayout.LayoutParams(-1, -2));

    scroll.addView(content);
    root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
    setContentView(root);
    ReferenceUi.insets(this, root);
    AppAppearance.window(getWindow());
    content.post(() -> {
      ReferenceUi.staggerReveal(content, 36, 200);
      if (ReferenceUi.animationsEnabled()) {
        emblem.setScaleX(0.84f); emblem.setScaleY(0.84f);
        emblem.animate().scaleX(1f).scaleY(1f).setDuration(300).setInterpolator(ReferenceUi.SPRING_BOUNCE).start();
      }
    });
  }
}
