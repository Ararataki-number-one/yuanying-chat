package local.pocketchat;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PersistableBundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import com.cefrium.CefriumBrowser;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Per-environment encrypted Password Vault & live RFC 6238 TOTP (2FA) bottom sheet with 1-tap Chromium autofill. */
final class EnvironmentVaultUi {
  private static final ExecutorService VAULT_IO = Executors.newSingleThreadExecutor(r -> {
    Thread t = new Thread(r, "pocketchat-vault-io");
    t.setDaemon(true);
    t.setPriority(Thread.NORM_PRIORITY - 1);
    return t;
  });

  private EnvironmentVaultUi() {}

  private static void clearTotpSlots(List<TotpSlot> slots) {
    for (TotpSlot item : slots) {
      if (item.barAnim != null) {
        item.barAnim.cancel();
        item.barAnim = null;
      }
      if (item.codeView != null) {
        item.codeView.animate().cancel();
      }
    }
    slots.clear();
  }

  private static final class AutofillTarget {
    final BrowserActivity.Tab tab;
    final long generation;
    final String url;
    final String httpsOrigin;

    AutofillTarget(BrowserActivity.Tab tab, String url) {
      this.tab = tab;
      this.generation = tab != null ? tab.generation : -1L;
      this.url = url == null ? "" : url;
      this.httpsOrigin = EnvironmentVaultCodec.extractHttpsOrigin(this.url);
    }
  }

  static void showForBrowser(BrowserActivity a) {
    if (a == null || a.destroyed || a.isFinishing() || a.isDestroyed()) return;
    int slot = Profiles.slot(a);
    BrowserActivity.Tab tab = a.selected;
    String liveUrl = "";
    if (tab != null) {
      String webUrl = (tab.web != null && !tab.web.isClosed()) ? BrowserActivity.safeUrl(tab.web) : "";
      liveUrl = !webUrl.isEmpty() ? webUrl : (tab.url != null ? tab.url : "");
    }
    String host = EnvironmentVaultCodec.normalizeDomain(liveUrl);
    AutofillTarget target = new AutofillTarget(tab, liveUrl);
    Runnable open = () -> showSheet(a, slot, host, a, target);
    gateBiometricIfEnabled(a, Profiles.display(a, slot), open);
  }

  static void showForEnvironment(Activity a, int slot) {
    if (a == null || a.isFinishing() || a.isDestroyed()) return;
    Runnable open = () -> showSheet(a, slot, "", null, null);
    gateBiometricIfEnabled(a, Profiles.display(a, slot), open);
  }

  /** Opens the credential editor pre-populated with a scanned otpauth://totp/... URI for the active environment. */
  static void showScannedTotpModal(BrowserActivity a, String otpAuthUri) {
    if (a == null || a.destroyed || a.isFinishing() || a.isDestroyed() || otpAuthUri == null || otpAuthUri.trim().isEmpty()) return;
    int slot = Profiles.slot(a);
    String url = a.selected != null && a.selected.url != null ? a.selected.url : "";
    String host = EnvironmentVaultCodec.normalizeDomain(url);
    Runnable open = () -> showEditorModal(a, slot, null, host, otpAuthUri.trim(), () -> {
      if (!a.destroyed && !a.isFinishing() && !a.isDestroyed()) {
        a.showGestureHud("2FA 已保存到「" + Profiles.display(a, slot) + "」密码本");
      }
    });
    gateBiometricIfEnabled(a, Profiles.display(a, slot), open);
  }

  private static void gateBiometricIfEnabled(Activity a, String envName, Runnable onGranted) {
    if (AppLockManager.isLockEnabled(a)
        && AppLockManager.checkDeviceSecurity(a) != AppLockManager.DeviceSecurity.NOT_SET) {
      AppLockManager.authenticate(a, "解锁密码本 · " + envName,
          "验证指纹、面容或设备锁屏密码以访问此环境隔离凭据", onGranted, () -> {});
    } else {
      onGranted.run();
    }
  }

  private static void showSheet(Activity a, int slot, String currentHost,
                                BrowserActivity browserActivity, AutofillTarget autofillTarget) {
    if (a == null || a.isFinishing() || a.isDestroyed()) return;
    final String envName = Profiles.display(a, slot);
    ReferenceUi.Modal dialog = new ReferenceUi.Modal(a, "密码本与 2FA")
        .subtitle(envName + " · AES-256 独立加密隔离")
        .asSheet();
    if (dialog.getWindow() != null) {
      dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    }
    LinearLayout body = dialog.body;
    int dp = DesignUi.dp(a, 1);

    LinearLayout stripHost = DesignUi.column(a);
    LinearLayout.LayoutParams hostLp = new LinearLayout.LayoutParams(-1, -2);
    hostLp.bottomMargin = dp * 4;
    body.addView(stripHost, hostLp);

    LinearLayout searchRow = DesignUi.row(a);
    searchRow.setGravity(Gravity.CENTER_VERTICAL);
    searchRow.setAddStatesFromChildren(true);
    searchRow.setBackground(new ReferenceUi.FieldWell(a));
    searchRow.setPadding(dp * 12, 0, dp * 6, 0);
    searchRow.setMinimumHeight(dp * 44);
    searchRow.setVisibility(View.GONE);
    android.widget.ImageView lens = new android.widget.ImageView(a);
    lens.setImageDrawable(new Ui.Icon("search", ReferenceUi.secondaryInk()));
    lens.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    LinearLayout.LayoutParams lensLp = new LinearLayout.LayoutParams(dp * 16, dp * 16);
    lensLp.setMarginEnd(dp * 8);
    searchRow.addView(lens, lensLp);
    EditText searchInput = new EditText(a);
    NativeControls.prepare(searchInput, true);
    searchInput.setHint("搜索站点、名称或账号");
    searchInput.setContentDescription("搜索本环境已保存凭据");
    searchInput.setSingleLine(true);
    searchInput.setBackground(null);
    searchInput.setTextSize(14f);
    searchInput.setTextColor(ReferenceUi.inkPrimary());
    searchInput.setHintTextColor(ReferenceUi.secondaryInk());
    searchInput.setPadding(0, dp * 9, 0, dp * 9);
    searchInput.setMinHeight(dp * 44);
    searchRow.addView(searchInput, new LinearLayout.LayoutParams(0, -2, 1));
    Button clearSearchBtn = ReferenceUi.iconButton(a, "close", "清空凭据搜索", () -> {
      ReferenceUi.hapticTick(searchInput);
      searchInput.setText("");
    });
    clearSearchBtn.setMinimumWidth(0); clearSearchBtn.setMinimumHeight(0);
    clearSearchBtn.setVisibility(View.GONE);
    searchRow.addView(clearSearchBtn, new LinearLayout.LayoutParams(dp * 42, dp * 42));
    LinearLayout.LayoutParams srLp = new LinearLayout.LayoutParams(-1, -2);
    srLp.topMargin = dp * 8;
    body.addView(searchRow, srLp);

    LinearLayout listHost = DesignUi.column(a);
    body.addView(listHost, new LinearLayout.LayoutParams(-1, -2));

    final Handler ticker = new Handler(Looper.getMainLooper());
    final List<TotpSlot> liveTotpViews = new ArrayList<>();
    final boolean[] alive = {true};

    final Runnable tickTask = new Runnable() {
      @Override public void run() {
        if (!alive[0] || !dialog.isShowing() || a.isFinishing() || a.isDestroyed()) return;
        long now = System.currentTimeMillis();
        for (TotpSlot item : liveTotpViews) {
          try {
            TotpGenerator.Result res = TotpGenerator.generate(item.secret, now);
            boolean rolled = !res.formattedCode.equals(item.lastCode);
            item.lastCode = res.formattedCode;
            item.codeView.setText(res.formattedCode);
            if (rolled && ReferenceUi.animationsEnabled()) {
              item.codeView.animate().cancel();
              item.codeView.setAlpha(0.45f);
              item.codeView.setScaleX(1.06f);item.codeView.setScaleY(1.06f);
              item.codeView.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(240).setInterpolator(ReferenceUi.SPRING_BOUNCE).start();
            }
            int tone = totpToneColor(res.remainingSec);
            item.timerView.setText(res.remainingSec + "s");
            item.timerView.setTextColor(tone);
            if (item.lastTone != tone) {
              item.lastTone = tone;
              ReferenceUi.styleProgressBar(item.countdownBar, tone);
            }
            int targetProg = Math.max(0, Math.min(3000, res.remainingSec * 100));
            int nextStepProg = Math.max(0, Math.min(3000, (res.remainingSec - 1) * 100));
            if (item.barAnim != null) { item.barAnim.cancel(); item.barAnim = null; }
            if (ReferenceUi.animationsEnabled()) {
              if (rolled || targetProg > item.countdownBar.getProgress() + 200) {
                item.countdownBar.setProgress(targetProg);
              }
              item.barAnim = android.animation.ObjectAnimator.ofInt(item.countdownBar, "progress",
                  item.countdownBar.getProgress(), nextStepProg);
              item.barAnim.setDuration(980L);
              item.barAnim.setInterpolator(new android.view.animation.LinearInterpolator());
              item.barAnim.start();
            } else {
              item.countdownBar.setProgress(targetProg);
            }
          } catch (Exception ignored) {}
        }
        ticker.postDelayed(this, 1000L);
      }
    };

    final int[] loadGen = {0};
    final Context appCtx = a.getApplicationContext();

    dialog.setOnDismissListener(ignored -> {
      alive[0] = false;
      loadGen[0]++;
      ticker.removeCallbacksAndMessages(null);
      clearTotpSlots(liveTotpViews);
    });

    final Runnable[] renderRef = {null};
    final boolean[] vaultReadError = {false};
    final List<EnvironmentVaultCodec.Entry>[] loadedEntries = new List[]{Collections.emptyList()};
    Runnable renderFiltered = () -> {
      if (!alive[0] || a.isFinishing() || a.isDestroyed() || vaultReadError[0]) return;
      clearTotpSlots(liveTotpViews);
      List<EnvironmentVaultCodec.Entry> all = loadedEntries[0];
      String rawQ = searchInput.getText() == null ? "" : searchInput.getText().toString();
      String q = rawQ.trim().toLowerCase(Locale.ROOT);
      clearSearchBtn.setVisibility(rawQ.isEmpty() ? View.GONE : View.VISIBLE);
      boolean showSearch = all.size() >= 4 || !rawQ.isEmpty();
      searchRow.setVisibility(showSearch ? View.VISIBLE : View.GONE);

      List<EnvironmentVaultCodec.Entry> filtered = new ArrayList<>();
      for (EnvironmentVaultCodec.Entry e : all) {
        if (q.isEmpty()
            || e.title.toLowerCase(Locale.ROOT).contains(q)
            || e.domain.toLowerCase(Locale.ROOT).contains(q)
            || e.username.toLowerCase(Locale.ROOT).contains(q)
            || e.note.toLowerCase(Locale.ROOT).contains(q)) {
          filtered.add(e);
        }
      }

      listHost.removeAllViews();
      if (all.isEmpty()) {
        LinearLayout empty = ReferenceUi.modalEmpty(a, "lock", "此环境尚无保存的账号或 2FA",
            "添加本环境专属的网站账号密码或 otpauth:// 2FA 密钥后，可一键安全填入当前网页，杜绝多账号跨环境串号。");
        LinearLayout.LayoutParams ep = new LinearLayout.LayoutParams(-1, -2);
        ep.topMargin = dp * 10;
        listHost.addView(empty, ep);
      } else if (filtered.isEmpty()) {
        LinearLayout empty = ReferenceUi.modalEmpty(a, "search", "没有匹配的账号或 2FA",
            "试试按网站域名、备注或用户名关键词重新筛选。");
        Button resetBtn = DesignUi.button(a, "清空搜索", false, () -> {
          ReferenceUi.hapticTick(searchInput);
          searchInput.setText("");
        });
        ReferenceUi.stylePill(resetBtn, false, false);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-2, -2);
        rlp.topMargin = dp * 12;
        empty.addView(resetBtn, rlp);
        LinearLayout.LayoutParams ep = new LinearLayout.LayoutParams(-1, -2);
        ep.topMargin = dp * 10;
        listHost.addView(empty, ep);
      } else {
        ReferenceUi.modalSection(listHost, !q.isEmpty()
            ? ("匹配结果 · " + filtered.size() + " 条")
            : (currentHost.isEmpty() ? "本环境已保存凭据" : "凭据列表（当前站点优先）"));
        long now = System.currentTimeMillis();
        for (int i = 0; i < filtered.size(); i++) {
          EnvironmentVaultCodec.Entry e = filtered.get(i);
          boolean matched = !currentHost.isEmpty() && EnvironmentVaultCodec.matchesHost(e.domain, currentHost);
          View card = buildEntryCard(a, slot, e, matched, browserActivity, autofillTarget, dialog, now, liveTotpViews, () -> {
            if (renderRef[0] != null) renderRef[0].run();
          });
          LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1, -2);
          if (i > 0) cp.topMargin = dp * 10;
          listHost.addView(card, cp);
        }
      }
      if (dialog.isShowing()) {
        dialog.resize();
        if (q.isEmpty()) ReferenceUi.staggerReveal(listHost, 28, 160);
      }
      ticker.removeCallbacks(tickTask);
      if (!liveTotpViews.isEmpty()) ticker.postDelayed(tickTask, 1000L);
    };
    searchInput.addTextChangedListener(new TextWatcher() {
      @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
      @Override public void onTextChanged(CharSequence s, int start, int before, int count) { renderFiltered.run(); }
      @Override public void afterTextChanged(Editable s) {}
    });

    java.util.function.Consumer<EnvironmentVaultStore.LoadResult> applyLoadResult = res -> {
      if (!alive[0] || a.isFinishing() || a.isDestroyed()) return;
      clearTotpSlots(liveTotpViews);
      if (res == null || res.status == EnvironmentVaultStore.LoadStatus.READ_ERROR) {
        vaultReadError[0] = true;
        searchRow.setVisibility(View.GONE);
        String errText = (res != null && !res.error.isEmpty()) ? res.error : "密钥库或加密存储暂不可读";
        stripHost.removeAllViews();
        LinearLayout errStrip = ReferenceUi.specStrip(a, new String[][]{
            {"密码本状态", "保护锁定"},
            {"原库保护", "禁止覆盖"},
            {"加密隔离", "AES-256"}
        });
        errStrip.setBackground(new ReferenceUi.CardSurfaceDrawable(a, 16f));
        stripHost.addView(errStrip, new LinearLayout.LayoutParams(-1, -2));

        listHost.removeAllViews();
        LinearLayout warnCard = ReferenceUi.modalWarning(a, "shield",
            "无法读取已加密密码本（原数据已受保护）",
            "原因：" + errText + "。为防止新写入覆盖原有凭据，已暂时锁定新增与修改，请重试读取。");
        LinearLayout.LayoutParams wp = new LinearLayout.LayoutParams(-1, -2);
        wp.topMargin = dp * 10;
        listHost.addView(warnCard, wp);

        Button retryBtn = ReferenceUi.button(a, "重试读取密码本", false, () -> {
          if (renderRef[0] != null) renderRef[0].run();
        });
        ReferenceControls.stylePill(retryBtn, false, false);
        LinearLayout.LayoutParams rbp = new LinearLayout.LayoutParams(-1, -2);
        rbp.topMargin = dp * 10;
        listHost.addView(retryBtn, rbp);

        Button addBtn = dialog.primary();
        if (addBtn != null) { addBtn.setEnabled(false); addBtn.setAlpha(0.5f); }
        if (dialog.isShowing()) dialog.resize();
        ticker.removeCallbacks(tickTask);
        return;
      }

      vaultReadError[0] = false;
      Button addBtn = dialog.primary();
      if (addBtn != null) { addBtn.setEnabled(true); addBtn.setAlpha(1f); }
      List<EnvironmentVaultCodec.Entry> all = EnvironmentVaultCodec.sortForHost(res.entries, currentHost);
      loadedEntries[0] = all;
      int totpCount = 0;
      int matchCount = 0;
      for (EnvironmentVaultCodec.Entry e : all) {
        if (e.hasTotp()) totpCount++;
        if (!currentHost.isEmpty() && EnvironmentVaultCodec.matchesHost(e.domain, currentHost)) matchCount++;
      }

      stripHost.removeAllViews();
      LinearLayout strip = ReferenceUi.specStrip(a, new String[][]{
          {"本环境凭据", all.size() + " 条"},
          {"内置 2FA", totpCount + " 个"},
          {currentHost.isEmpty() ? "加密隔离" : "当前站匹配", currentHost.isEmpty() ? "AES-256" : (matchCount + " 条")}
      });
      strip.setBackground(new ReferenceUi.CardSurfaceDrawable(a, 16f));
      stripHost.addView(strip, new LinearLayout.LayoutParams(-1, -2));

      renderFiltered.run();
    };

    Runnable render = () -> {
      if (!alive[0] || a.isFinishing() || a.isDestroyed()) return;
      final int gen = ++loadGen[0];
      if (stripHost.getChildCount() == 0) {
        LinearLayout loadingStrip = ReferenceUi.specStrip(a, new String[][]{
            {"本环境凭据", "读取中…"},
            {"内置 2FA", "—"},
            {currentHost.isEmpty() ? "加密隔离" : "当前站匹配", "AES-256"}
        });
        loadingStrip.setBackground(new ReferenceUi.CardSurfaceDrawable(a, 16f));
        stripHost.addView(loadingStrip, new LinearLayout.LayoutParams(-1, -2));
      }
      VAULT_IO.execute(() -> {
        EnvironmentVaultStore.LoadResult res = EnvironmentVaultStore.loadStrict(appCtx, slot);
        ticker.post(() -> {
          if (!alive[0] || loadGen[0] != gen || a.isFinishing() || a.isDestroyed() || !dialog.isShowing()) return;
          applyLoadResult.accept(res);
        });
      });
    };
    renderRef[0] = render;

    String foot = AppLockManager.isLockEnabled(a)
        ? "已启用防截屏与生物识别保护；所有凭据仅留存在当前隔离环境本地。"
        : "防截屏已自动开启；建议在「设置 → 应用锁」开启生物识别以叠加解锁验证。";
    ReferenceUi.modalFooterNote(body, foot);
    dialog.buttons("", () -> {}, "新增账号 / 2FA", () -> {
      if (vaultReadError[0]) {
        notifyMsg(a, browserActivity, "请先重试读取原加密密码本后再新增");
        return;
      }
      showEditorModal(a, slot, null, currentHost, () -> {
        if (renderRef[0] != null) renderRef[0].run();
      });
    });
    dialog.show();
    render.run();
  }

  private static int totpToneColor(int remainingSec) {
    if (remainingSec <= 5) return ReferenceUi.redInk();
    if (remainingSec <= 10) return ReferenceUi.amberInk();
    return ReferenceUi.brandAccent();
  }

  private static final class TotpSlot {
    final TextView codeView, timerView;
    final ProgressBar countdownBar;
    final String secret;
    String lastCode;
    int lastTone;
    android.animation.ObjectAnimator barAnim;
    TotpSlot(TextView codeView, TextView timerView, ProgressBar countdownBar, String secret, String initialCode, int initialTone) {
      this.codeView = codeView; this.timerView = timerView; this.countdownBar = countdownBar;
      this.secret = secret; this.lastCode = initialCode; this.lastTone = initialTone;
    }
  }

  private static View buildEntryCard(
      Activity a, int slot, EnvironmentVaultCodec.Entry entry, boolean matched,
      BrowserActivity browserActivity, AutofillTarget autofillTarget, ReferenceUi.Modal parentDialog, long nowMs,
      List<TotpSlot> liveTotpViews, Runnable onMutated) {
    int dp = DesignUi.dp(a, 1);
    LinearLayout card = ReferenceUi.modalGroup(a);
    card.setPadding(dp * 14, dp * 12, dp * 14, dp * 12);

    LinearLayout topRow = DesignUi.row(a);
    topRow.setGravity(Gravity.CENTER_VERTICAL);
    TextView title = ReferenceUi.crisp(ReferenceUi.workspaceText(a, entry.displayTitle(), 15, ReferenceUi.inkPrimary(), true));
    title.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
    title.setMaxLines(1);
    title.setEllipsize(TextUtils.TruncateAt.END);
    topRow.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
    if (matched) {
      topRow.addView(ReferenceUi.microTag(a, "当前网站", 1), new LinearLayout.LayoutParams(-2, -2));
    }
    card.addView(topRow, new LinearLayout.LayoutParams(-1, -2));

    StringBuilder subMeta = new StringBuilder();
    if (!entry.domain.isEmpty()) subMeta.append(entry.domain);
    if (!entry.username.isEmpty()) {
      if (subMeta.length() > 0) subMeta.append(" · ");
      subMeta.append(entry.username);
    }
    if (subMeta.length() > 0) {
      TextView sub = ReferenceUi.tabular(ReferenceUi.workspaceText(a, subMeta.toString(), ReferenceUi.SECONDARY_SIZE, ReferenceUi.secondaryInk(), false));
      sub.setMaxLines(1);
      sub.setEllipsize(TextUtils.TruncateAt.END);
      sub.setPadding(0, dp * 3, 0, 0);
      card.addView(sub, new LinearLayout.LayoutParams(-1, -2));
    }

    if (entry.hasTotp()) {
      TotpGenerator.Result live = null;
      try { live = TotpGenerator.generate(entry.totpSecret, nowMs); } catch (Exception ignored) {}
      if (live != null) {
        int tone = totpToneColor(live.remainingSec);
        LinearLayout otpWell = DesignUi.column(a);
        otpWell.setBackground(new ReferenceUi.RecessedBoxDrawable(a, 12f));
        otpWell.setPadding(dp * 12, dp * 9, dp * 12, dp * 8);
        LinearLayout.LayoutParams owLp = new LinearLayout.LayoutParams(-1, -2);
        owLp.topMargin = dp * 8;

        LinearLayout otpRow = DesignUi.row(a);
        otpRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView otpLabel = ReferenceUi.crisp(ReferenceUi.workspaceText(a, "2FA", 11, ReferenceUi.secondaryInk(), true));
        otpLabel.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
        LinearLayout.LayoutParams olLp = new LinearLayout.LayoutParams(-2, -2);
        olLp.setMarginEnd(dp * 10);
        otpRow.addView(otpLabel, olLp);

        TextView codeTv = ReferenceUi.mono(ReferenceUi.crisp(ReferenceUi.workspaceText(a, live.formattedCode, 20, ReferenceUi.inkPrimary(), true)));
        codeTv.setLetterSpacing(0.08f);
        otpRow.addView(codeTv, new LinearLayout.LayoutParams(0, -2, 1));

        TextView timerTv = ReferenceUi.tabular(ReferenceUi.crisp(ReferenceUi.workspaceText(a, live.remainingSec + "s", 12, tone, true)));
        timerTv.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
        otpRow.addView(timerTv, new LinearLayout.LayoutParams(-2, -2));
        otpWell.addView(otpRow, new LinearLayout.LayoutParams(-1, -2));

        ProgressBar bar = new ProgressBar(a, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(3000);
        bar.setProgress(Math.max(0, Math.min(3000, live.remainingSec * 100)));
        ReferenceUi.styleProgressBar(bar, tone);
        bar.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams barLp = new LinearLayout.LayoutParams(-1, Math.max(dp * 2, Math.round(ReferenceUi.dpF(a, 2.5f))));
        barLp.topMargin = dp * 7;
        otpWell.addView(bar, barLp);

        liveTotpViews.add(new TotpSlot(codeTv, timerTv, bar, entry.totpSecret, live.formattedCode, tone));
        otpWell.setClickable(true);
        otpWell.setFocusable(true);
        otpWell.setContentDescription("点击复制 2FA 动态验证码");
        ReferenceUi.attachPressScale(otpWell, 0.975f);
        otpWell.setOnClickListener(v -> {
          try {
            TotpGenerator.Result fresh = TotpGenerator.generate(entry.totpSecret, System.currentTimeMillis());
            copyText(a, "2FA 验证码", fresh.code);
            ReferenceUi.hapticConfirm(v);
            notifyMsg(a, browserActivity, "已复制 2FA 验证码：" + fresh.formattedCode);
          } catch (Exception ignored) {}
        });
        card.addView(otpWell, owLp);
      }
    }

    // Action row
    LinearLayout actions = DesignUi.row(a);
    actions.setGravity(Gravity.CENTER_VERTICAL);
    actions.setPadding(0, dp * 10, 0, 0);

    boolean strictAutofillAllowed = browserActivity != null
        && autofillTarget != null
        && !autofillTarget.httpsOrigin.isEmpty()
        && EnvironmentVaultCodec.isStrictAutofillMatch(entry.domain, autofillTarget.url);

    if (strictAutofillAllowed) {
      Button fillBtn = DesignUi.button(a, "一键填入", true, () -> {
        if (browserActivity.destroyed || browserActivity.isFinishing() || browserActivity.isDestroyed()) return;
        BrowserActivity.Tab curTab = browserActivity.selected;
        CefriumBrowser web = curTab != null ? curTab.web : null;
        if (curTab == null || web == null || web.isClosed()) {
          browserActivity.message("当前网页尚未就绪");
          return;
        }
        // Final Tab + navigation generation + HTTPS Origin + domain re-check right before injecting secrets.
        String liveWebUrl = BrowserActivity.safeUrl(web);
        String effectiveLiveUrl = !liveWebUrl.isEmpty() ? liveWebUrl : (curTab.url != null ? curTab.url : "");
        String liveOrigin = EnvironmentVaultCodec.extractHttpsOrigin(effectiveLiveUrl);
        if (curTab != autofillTarget.tab
            || curTab.generation != autofillTarget.generation
            || liveOrigin.isEmpty()
            || !liveOrigin.equals(autofillTarget.httpsOrigin)
            || !EnvironmentVaultCodec.isStrictAutofillMatch(entry.domain, effectiveLiveUrl)) {
          parentDialog.dismiss();
          browserActivity.message("网页已切换、跳转或不再是同源 HTTPS 站点，为保护凭据安全已取消自动填入");
          return;
        }
        String otpCode = "";
        if (entry.hasTotp()) {
          try { otpCode = TotpGenerator.generate(entry.totpSecret, System.currentTimeMillis()).code; }
          catch (Exception ignored) {}
        }
        String js = EnvironmentVaultCodec.buildAutofillJs(entry.username, entry.password, otpCode);
        parentDialog.dismiss();
        try {
          web.evaluateJavaScript(js, res -> browserActivity.fingerprintMain.post(() -> {
            if (browserActivity.destroyed || browserActivity.isFinishing() || browserActivity.isDestroyed()) return;
            boolean any = res != null && res.contains("true");
            browserActivity.showGestureHud(any ? "已安全填入本环境凭据" : "未检测到可填写的输入框，已保留在密码本");
          }));
        } catch (RuntimeException ignored) {
          browserActivity.message("网页暂不支持自动填充");
        }
      });
      ReferenceUi.stylePill(fillBtn, true, false);
      fillBtn.setTextSize(12.5f);
      fillBtn.setMinHeight(dp * 36);
      fillBtn.setMinimumHeight(dp * 36);
      fillBtn.setPadding(dp * 13, dp * 4, dp * 13, dp * 4);
      LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(-2, dp * 36);
      flp.setMarginEnd(dp * 6);
      actions.addView(fillBtn, flp);
    }

    if (entry.hasTotp()) {
      Button copyOtp = smallActionBtn(a, "复制 2FA", () -> {
        try {
          TotpGenerator.Result fresh = TotpGenerator.generate(entry.totpSecret, System.currentTimeMillis());
          copyText(a, "2FA 验证码", fresh.code);
          notifyMsg(a, browserActivity, "已复制 2FA：" + fresh.formattedCode);
        } catch (Exception ignored) {}
      });
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp * 36);
      lp.setMarginEnd(dp * 6);
      actions.addView(copyOtp, lp);
    }

    if (!entry.password.isEmpty()) {
      Button copyPw = smallActionBtn(a, "复制密码", () -> {
        copyText(a, "账号密码", entry.password);
        notifyMsg(a, browserActivity, "已复制密码到剪贴板");
      });
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp * 36);
      lp.setMarginEnd(dp * 6);
      actions.addView(copyPw, lp);
    }

    actions.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1));
    Button editBtn = ReferenceUi.link(a, "编辑", () -> showEditorModal(a, slot, entry, entry.domain, onMutated));
    editBtn.setTextSize(12.5f);
    actions.addView(editBtn, new LinearLayout.LayoutParams(-2, dp * 36));
    card.addView(actions, new LinearLayout.LayoutParams(-1, -2));

    return card;
  }

  private static Button smallActionBtn(Activity a, String label, Runnable onClick) {
    int dp = DesignUi.dp(a, 1);
    Button b = DesignUi.button(a, label, false, onClick);
    ReferenceUi.stylePill(b, false, false);
    b.setTextSize(12f);
    b.setMinHeight(dp * 36);
    b.setMinimumHeight(dp * 36);
    b.setPadding(dp * 10, dp * 4, dp * 10, dp * 4);
    return b;
  }

  private static void showEditorModal(
      Activity a, int slot, EnvironmentVaultCodec.Entry existing, String defaultDomain, Runnable onSaved) {
    showEditorModal(a, slot, existing, defaultDomain, "", onSaved);
  }

  private static void showEditorModal(
      Activity a, int slot, EnvironmentVaultCodec.Entry existing, String defaultDomain, String prefillTotp, Runnable onSaved) {
    if (a == null || a.isFinishing() || a.isDestroyed()) return;
    boolean isEdit = existing != null;
    String initialTotp = isEdit ? existing.totpSecret : (prefillTotp == null ? "" : prefillTotp);
    ReferenceUi.Modal d = new ReferenceUi.Modal(a, isEdit ? "编辑凭据" : "新增账号与 2FA").asSheet();
    if (d.getWindow() != null) {
      d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    }
    LinearLayout card = ReferenceUi.modalGroup(a);
    EditText titleInput = ReferenceUi.modalInput(card, "名称", isEdit ? existing.title : "", "例如：GitHub 工作号", true);
    EditText domainInput = ReferenceUi.modalInput(card, "网站域名", isEdit ? existing.domain : defaultDomain, "例如：github.com");
    EditText userInput = ReferenceUi.modalInput(card, "账号 / 邮箱", isEdit ? existing.username : "", "登录用户名或邮箱");
    EditText passInput = ReferenceUi.modalInput(card, "密码", isEdit ? existing.password : "", "可选（仅存本环境加密区）");
    passInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
    final boolean[] passVisible = {false};
    Button[] toggleRef = {null};
    Button passToggle = ReferenceUi.link(a, "显示密码", () -> {
      passVisible[0] = !passVisible[0];
      int selStart = Math.max(0, passInput.getSelectionStart());
      int selEnd = Math.max(0, passInput.getSelectionEnd());
      passInput.setInputType(InputType.TYPE_CLASS_TEXT | (passVisible[0]
          ? InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
          : InputType.TYPE_TEXT_VARIATION_PASSWORD));
      passInput.setSelection(Math.min(selStart, passInput.length()), Math.min(selEnd, passInput.length()));
      if (toggleRef[0] != null) toggleRef[0].setText(passVisible[0] ? "隐藏密码" : "显示密码");
    });
    toggleRef[0] = passToggle;
    passToggle.setTextSize(12f);
    LinearLayout passToggleRow = DesignUi.row(a);
    passToggleRow.setGravity(Gravity.END);
    passToggleRow.setPadding(DesignUi.dp(a, 14), 0, DesignUi.dp(a, 14), DesignUi.dp(a, 4));
    passToggleRow.addView(passToggle, new LinearLayout.LayoutParams(-2, -2));
    card.addView(passToggleRow, new LinearLayout.LayoutParams(-1, -2));
    EditText totpInput = ReferenceUi.modalInput(card, "2FA 密钥 (TOTP)", initialTotp, "粘贴 otpauth://totp/... 或 Base32 密钥");
    EditText noteInput = ReferenceUi.modalInput(card, "备注", isEdit ? existing.note : "", "可选");
    d.body.addView(card, new LinearLayout.LayoutParams(-1, -2));

    TextView totpPreview = ReferenceUi.tabular(ReferenceUi.workspaceText(a, "", ReferenceUi.SECONDARY_SIZE, ReferenceUi.secondaryInk(), false));
    totpPreview.setPadding(DesignUi.dp(a, 4), DesignUi.dp(a, 8), DesignUi.dp(a, 4), 0);
    d.body.addView(totpPreview, new LinearLayout.LayoutParams(-1, -2));

    Runnable refreshTotpPreview = () -> {
      String raw = totpInput.getText() == null ? "" : totpInput.getText().toString().trim();
      if (raw.isEmpty()) {
        totpPreview.setText("提示：留空表示仅保存账号密码；填写 Base32 或 otpauth:// 后自动实时计算 6 位 2FA 码。");
        totpPreview.setTextColor(ReferenceUi.secondaryInk());
      } else {
        try {
          TotpGenerator.Result r = TotpGenerator.generate(raw, System.currentTimeMillis());
          totpPreview.setText("2FA 校验通过 · 当前动态码：" + r.formattedCode + "（剩余 " + r.remainingSec + "s）");
          totpPreview.setTextColor(ReferenceUi.greenInk());
          if (!r.issuer.isEmpty() && titleInput.getText().toString().trim().isEmpty()) {
            titleInput.setText(r.issuer);
          }
          if (!r.account.isEmpty() && userInput.getText().toString().trim().isEmpty()) {
            userInput.setText(r.account);
          }
        } catch (IllegalArgumentException bad) {
          totpPreview.setText("2FA 密钥无效：" + bad.getMessage());
          totpPreview.setTextColor(ReferenceUi.redInk());
        }
      }
    };
    totpInput.addTextChangedListener(new TextWatcher() {
      @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
      @Override public void onTextChanged(CharSequence s, int start, int before, int count) { refreshTotpPreview.run(); }
      @Override public void afterTextChanged(Editable s) {}
    });
    refreshTotpPreview.run();

    TextView errBanner = ReferenceUi.modalErrorBanner(d.body);
    final Handler main = new Handler(Looper.getMainLooper());
    final Context appCtx = a.getApplicationContext();
    final boolean[] mutating = {false};

    if (isEdit) {
      LinearLayout delCard = ReferenceUi.modalActionCard(a);
      ReferenceUi.modalRowAction(delCard, "trash", "删除此条凭据", true, () -> {
        if (mutating[0]) return;
        mutating[0] = true;
        VAULT_IO.execute(() -> {
          String delErr = null;
          try {
            EnvironmentVaultStore.delete(appCtx, slot, existing.id);
          } catch (Exception fail) {
            delErr = fail.getMessage() != null ? fail.getMessage() : "删除失败，请重试";
          }
          final String finalDelErr = delErr;
          main.post(() -> {
            mutating[0] = false;
            if (a.isFinishing() || a.isDestroyed()) return;
            if (finalDelErr == null) {
              d.dismiss();
              if (onSaved != null) onSaved.run();
            } else if (d.isShowing()) {
              ReferenceUi.fieldError(titleInput, errBanner, "删除凭据失败：" + finalDelErr);
              d.resize();
            }
          });
        });
      });
      LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-1, -2);
      dlp.topMargin = DesignUi.dp(a, 10);
      d.body.addView(delCard, dlp);
    }

    d.buttons("取消", d::dismiss, "保存凭据", () -> {
      if (mutating[0]) return;
      String title = titleInput.getText().toString().trim();
      String domain = EnvironmentVaultCodec.normalizeDomain(domainInput.getText().toString());
      String user = userInput.getText().toString().trim();
      String pass = passInput.getText().toString();
      String totp = totpInput.getText().toString().trim();
      String note = noteInput.getText().toString().trim();
      String validationErr = EnvironmentVaultCodec.validateForSave(title, domain, user, pass, totp, note);
      if (!validationErr.isEmpty()) {
        EditText focusField = validationErr.contains("密码") ? passInput
            : validationErr.contains("2FA") ? totpInput
            : validationErr.contains("账号") ? userInput
            : validationErr.contains("备注") ? noteInput : titleInput;
        ReferenceUi.fieldError(focusField, errBanner, validationErr);
        d.resize();
        return;
      }
      EnvironmentVaultCodec.Entry entry = new EnvironmentVaultCodec.Entry(
          isEdit ? existing.id : "", title, domain, user, pass, totp, note, System.currentTimeMillis());
      mutating[0] = true;
      Button saveBtn = d.primary();
      if (saveBtn != null) saveBtn.setEnabled(false);
      VAULT_IO.execute(() -> {
        String errMsg = null;
        try {
          EnvironmentVaultStore.upsert(appCtx, slot, entry);
        } catch (Exception fail) {
          errMsg = fail.getMessage();
        }
        final String finalErr = errMsg;
        main.post(() -> {
          mutating[0] = false;
          if (a.isFinishing() || a.isDestroyed()) return;
          if (saveBtn != null) saveBtn.setEnabled(true);
          if (finalErr == null) {
            ReferenceUi.hapticConfirm(d.root);
            d.dismiss();
            if (onSaved != null) onSaved.run();
          } else if (d.isShowing()) {
            ReferenceUi.fieldError(titleInput, errBanner, "加密保存失败：" + finalErr);
            d.resize();
          }
        });
      });
    });
    d.show();
  }

  private static void copyText(Context c, String label, String text) {
    try {
      ClipboardManager cm = (ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
      if (cm != null) {
        ClipData clip = ClipData.newPlainText(label, text);
        if (Build.VERSION.SDK_INT >= 24) {
          PersistableBundle extras = new PersistableBundle();
          extras.putBoolean(
              Build.VERSION.SDK_INT >= 33 ? ClipDescription.EXTRA_IS_SENSITIVE : "android.content.extra.IS_SENSITIVE",
              true);
          clip.getDescription().setExtras(extras);
        }
        cm.setPrimaryClip(clip);
      }
    } catch (RuntimeException ignored) {}
  }

  private static void notifyMsg(Activity a, BrowserActivity browserActivity, String msg) {
    if (browserActivity != null && !browserActivity.destroyed) {
      browserActivity.showGestureHud(msg);
    } else if (a instanceof WindowHomeActivity) {
      ((WindowHomeActivity) a).showProblem(msg);
    } else {
      android.widget.Toast.makeText(a, msg, android.widget.Toast.LENGTH_SHORT).show();
    }
  }
}
