package local.pocketchat;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.PersistableBundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.cefrium.CefriumBrowser;
import com.cefrium.CefriumCookie;
import com.cefrium.CefriumCookieManager;
import com.cefrium.CefriumProfile;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/** Per-environment Cookie import/export bottom sheet (native CefriumCookieManager primary + CDP fallback). */
final class BrowserCookieUi {
  private BrowserCookieUi() {}

  static void show(BrowserActivity a) {
    if (a == null || a.destroyed || a.isFinishing()) return;
    CefriumBrowser view = a.web();
    if (view == null || view.isClosed()) {
      a.message("请先打开任意网页后再管理此环境的 Cookie");
      return;
    }
    final String envName = Profiles.display(a, Profiles.slot(a));
    final String currentUrl = a.selected != null && a.selected.url != null ? a.selected.url : "";
    final String currentHost = BrowserTrackerBlocker.normalizeSiteHost(currentUrl);

    ReferenceUi.Modal dialog = new ReferenceUi.Modal(a, "Cookie 导入与导出")
        .subtitle(envName + " · 独立 CefriumProfile 隔离存储")
        .asSheet();
    LinearLayout body = dialog.body;

    LinearLayout summaryCard = ReferenceUi.modalGroup(a);
    LinearLayout stripHost = DesignUi.column(a);
    summaryCard.addView(stripHost, new LinearLayout.LayoutParams(-1, -2));
    body.addView(summaryCard, new LinearLayout.LayoutParams(-1, -2));

    TextView envHint = ReferenceUi.workspaceText(a,
        "兼容 Chrome Cookie-Editor / AdsPower JSON 与 Netscape 格式",
        ReferenceUi.SECONDARY_SIZE, ReferenceUi.secondaryInk(), false);
    envHint.setPadding(a.dp(4), a.dp(8), a.dp(4), a.dp(2));
    body.addView(envHint, new LinearLayout.LayoutParams(-1, -2));

    LinearLayout actionsHost = DesignUi.column(a);
    body.addView(actionsHost, new LinearLayout.LayoutParams(-1, -2));

    final List<BrowserCookieCodec.Entry>[] loadedRef = new List[]{Collections.emptyList()};
    final Runnable[] renderRef = {null};
    Runnable render = () -> {
      List<BrowserCookieCodec.Entry> all = loadedRef[0];
      List<BrowserCookieCodec.Entry> siteOnly = currentHost.isEmpty()
          ? Collections.emptyList()
          : BrowserCookieCodec.filterBySite(all, currentHost);
      Set<String> domains = BrowserCookieCodec.distinctDomains(all);

      stripHost.removeAllViews();
      LinearLayout strip = ReferenceUi.specStrip(a, new String[][]{
          {"本环境 Cookie", all.size() + " 条"},
          {"当前站点", siteOnly.size() + " 条"},
          {"涉及域名", domains.size() + " 个"}
      });
      LinearLayout.LayoutParams stp = new LinearLayout.LayoutParams(-1, -2);
      stp.setMargins(a.dp(12), a.dp(12), a.dp(12), a.dp(12));
      stripHost.addView(strip, stp);

      actionsHost.removeAllViews();
      ReferenceUi.modalSection(actionsHost, "导出此环境会话 Cookie");
      LinearLayout exportGroup = ReferenceUi.modalGroup(a);
      ReferenceUi.modalRowAction(exportGroup, "clipboard",
          "复制本环境全部 Cookie（JSON · " + all.size() + " 条）", false, () -> {
            if (all.isEmpty()) { a.message("当前环境暂无可导出的 Cookie"); return; }
            copyText(a, "PocketChat Cookies JSON", BrowserCookieCodec.toJson(all));
            a.showGestureHud("已复制 " + all.size() + " 条 Cookie（JSON）");
          });
      if (!currentHost.isEmpty()) {
        ReferenceUi.modalRowAction(exportGroup, "globe",
            "仅复制当前站点 " + currentHost + "（JSON · " + siteOnly.size() + " 条）", false, () -> {
              if (siteOnly.isEmpty()) { a.message("当前站点暂无 Cookie"); return; }
              copyText(a, currentHost + " Cookies", BrowserCookieCodec.toJson(siteOnly));
              a.showGestureHud("已复制 " + currentHost + " · " + siteOnly.size() + " 条");
            });
      }
      ReferenceUi.modalRowAction(exportGroup, "file",
          "复制 Netscape 格式（.txt · " + all.size() + " 条）", false, () -> {
            if (all.isEmpty()) { a.message("当前环境暂无可导出的 Cookie"); return; }
            copyText(a, "PocketChat Netscape Cookies", BrowserCookieCodec.toNetscape(all));
            a.showGestureHud("已复制 Netscape 格式（" + all.size() + " 条）");
          });
      ReferenceUi.modalRowAction(exportGroup, "share",
          "通过系统分享导出 JSON 文本", false, () -> {
            if (all.isEmpty()) { a.message("当前环境暂无可导出的 Cookie"); return; }
            try {
              Intent share = new Intent(Intent.ACTION_SEND)
                  .setType("text/plain")
                  .putExtra(Intent.EXTRA_SUBJECT, envName + "-cookies.json")
                  .putExtra(Intent.EXTRA_TEXT, BrowserCookieCodec.toJson(all));
              a.startActivity(Intent.createChooser(share, "导出 Cookie（JSON）"));
            } catch (RuntimeException ignored) {
              a.message("暂无可用的系统分享应用");
            }
          });
      actionsHost.addView(exportGroup, new LinearLayout.LayoutParams(-1, -2));

      ReferenceUi.modalSection(actionsHost, "导入到当前环境");
      LinearLayout importGroup = ReferenceUi.modalGroup(a);
      ReferenceUi.modalRowAction(importGroup, "download",
          "粘贴或导入 Cookie（JSON / Netscape）…", false, () -> {
            dialog.dismiss();
            showImportModal(a, envName);
          });
      actionsHost.addView(importGroup, new LinearLayout.LayoutParams(-1, -2));

      LinearLayout clearCard = ReferenceUi.modalActionCard(a);
      ReferenceUi.modalRowAction(clearCard, "trash", "清空此环境全部 Cookie", true, () -> {
        dialog.dismiss();
        confirmClearAll(a, envName);
      });
      LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
      clp.topMargin = a.dp(10);
      actionsHost.addView(clearCard, clp);

      dialog.resize();
      ReferenceUi.animateContentReveal(stripHost, 0);
      ReferenceUi.staggerReveal(actionsHost, 24, 120);
    };
    renderRef[0] = render;

    // Initial loading state
    LinearLayout loadingStrip = ReferenceUi.specStrip(a, new String[][]{
        {"本环境 Cookie", "读取中…"}, {"当前站点", "…"}, {"涉及域名", "…"}
    });
    LinearLayout.LayoutParams lstp = new LinearLayout.LayoutParams(-1, -2);
    lstp.setMargins(a.dp(12), a.dp(12), a.dp(12), a.dp(12));
    stripHost.addView(loadingStrip, lstp);

    ReferenceUi.modalFooterNote(body, "安全提示：导出的 Cookie 包含账号登录态与 HttpOnly 凭据，请仅在可信设备间传输，切勿公开分享。");
    dialog.show();

    fetchAllCookies(a, view, entries -> {
      if (a.destroyed || !dialog.isShowing()) return;
      loadedRef[0] = entries;
      renderRef[0].run();
    });
  }

  private static String mapSameSite(CefriumCookie.SameSite ss) {
    if (ss == null) return "";
    if (ss == CefriumCookie.SameSite.NONE) return "None";
    if (ss == CefriumCookie.SameSite.LAX) return "Lax";
    if (ss == CefriumCookie.SameSite.STRICT) return "Strict";
    return "";
  }

  static void fetchAllCookies(BrowserActivity a, CefriumBrowser view, java.util.function.Consumer<List<BrowserCookieCodec.Entry>> cb) {
    CefriumProfile profile = a.runtime != null ? a.runtime.profile() : null;
    if (profile != null) {
      try {
        CefriumCookieManager cm = profile.getCookieManager();
        if (cm != null) {
          cm.getCookies(null, rawList -> {
            List<BrowserCookieCodec.Entry> out = new ArrayList<>();
            if (rawList != null) {
              for (CefriumCookie ck : rawList) {
                if (ck == null) continue;
                String name = ck.getName();
                String dom = ck.getDomain();
                if (name == null || name.isEmpty() || dom == null || dom.isEmpty()) continue;
                long expMs = ck.getExpiresAtMillis();
                double expSec = expMs > 0L ? (expMs / 1000.0d) : -1d;
                out.add(new BrowserCookieCodec.Entry(
                    name,
                    ck.getValue() == null ? "" : ck.getValue(),
                    dom,
                    ck.getPath(),
                    ck.isSecure(),
                    ck.isHttpOnly(),
                    !dom.startsWith("."),
                    mapSameSite(ck.getSameSite()),
                    expSec));
                if (out.size() >= BrowserCookieCodec.MAX_COOKIES) break;
              }
            }
            a.fingerprintMain.post(() -> cb.accept(out));
          });
          return;
        }
      } catch (RuntimeException ignored) {}
    }
    try {
      view.executeDevToolsMethod("Network.enable", "{}", (eOk, eRes) -> {
        try {
          view.executeDevToolsMethod("Network.getAllCookies", "{}", (ok2, res2) -> {
            List<BrowserCookieCodec.Entry> fallback = (ok2 && res2 != null) ? BrowserCookieCodec.parseCdpCookies(res2) : Collections.emptyList();
            a.fingerprintMain.post(() -> cb.accept(fallback));
          });
        } catch (RuntimeException ignored) {
          a.fingerprintMain.post(() -> cb.accept(Collections.emptyList()));
        }
      });
    } catch (RuntimeException ignored) {
      a.fingerprintMain.post(() -> cb.accept(Collections.emptyList()));
    }
  }

  private static void showImportModal(BrowserActivity a, String envName) {
    if (a.destroyed || a.isFinishing()) return;
    ReferenceUi.Modal d = new ReferenceUi.Modal(a, "导入 Cookie · " + envName).asSheet();
    LinearLayout body = d.body;

    d.note("支持直接粘贴 Chrome Cookie-Editor、EditThisCookie、AdsPower 导出的 JSON，或 Netscape .txt 格式；自动写入当前独立环境（支持 HttpOnly 与跨域名）。");

    LinearLayout card = ReferenceUi.modalGroup(a);
    card.setPadding(a.dp(12), a.dp(12), a.dp(12), a.dp(12));
    EditText input = new EditText(a);
    input.setHint("粘贴 JSON 数组 [{\"name\":...}] 或 Netscape Cookie 文本");
    input.setTextSize(12.5f);
    ReferenceUi.mono(input);
    input.setTextColor(ReferenceUi.inkPrimary());
    input.setHintTextColor(ReferenceUi.secondaryInk());
    input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
    input.setMinLines(5);
    input.setMaxLines(9);
    input.setGravity(Gravity.TOP | Gravity.START);
    input.setBackground(new ReferenceUi.FieldWell(a));
    input.setPadding(a.dp(12), a.dp(10), a.dp(12), a.dp(10));
    card.addView(input, new LinearLayout.LayoutParams(-1, -2));

    LinearLayout toolsRow = DesignUi.row(a);
    toolsRow.setGravity(Gravity.CENTER_VERTICAL);
    toolsRow.setPadding(a.dp(2), a.dp(10), a.dp(2), 0);
    TextView statusText = ReferenceUi.workspaceText(a, "等待输入 Cookie 内容", ReferenceUi.SECONDARY_SIZE, ReferenceUi.secondaryInk(), false);
    toolsRow.addView(statusText, new LinearLayout.LayoutParams(0, -2, 1));
    Button pasteBtn = ReferenceUi.link(a, "从剪贴板粘贴", () -> {
      ReferenceUi.hapticTick(input);
      String clip = readClipboard(a);
      if (clip.isEmpty()) {
        a.message("剪贴板为空");
        return;
      }
      input.setText(clip);
      input.setSelection(clip.length());
    });
    toolsRow.addView(pasteBtn, new LinearLayout.LayoutParams(-2, -2));
    card.addView(toolsRow, new LinearLayout.LayoutParams(-1, -2));
    body.addView(card, new LinearLayout.LayoutParams(-1, -2));

    final List<BrowserCookieCodec.Entry>[] parsedRef = new List[]{Collections.emptyList()};
    Runnable updateStatus = () -> {
      String text = input.getText() == null ? "" : input.getText().toString();
      List<BrowserCookieCodec.Entry> list = BrowserCookieCodec.parseImport(text);
      parsedRef[0] = list;
      if (text.trim().isEmpty()) {
        statusText.setText("等待输入 Cookie 内容");
        statusText.setTextColor(ReferenceUi.secondaryInk());
      } else if (list.isEmpty()) {
        statusText.setText("未识别到有效 Cookie，请检查 JSON 或 Netscape 格式");
        statusText.setTextColor(DesignUi.RED);
      } else {
        Set<String> doms = BrowserCookieCodec.distinctDomains(list);
        statusText.setText("已解析 " + list.size() + " 条有效 Cookie · 涉及 " + doms.size() + " 个域名");
        statusText.setTextColor(ReferenceUi.greenInk());
      }
    };
    input.addTextChangedListener(new TextWatcher() {
      @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
      @Override public void onTextChanged(CharSequence s, int start, int before, int count) { updateStatus.run(); }
      @Override public void afterTextChanged(Editable s) {}
    });

    d.buttons("取消", d::dismiss, "导入并刷新网页", () -> {
      List<BrowserCookieCodec.Entry> entries = parsedRef[0];
      if (entries.isEmpty()) {
        a.message("请先粘贴有效的 Cookie JSON 或 Netscape 内容");
        return;
      }
      CefriumBrowser view = a.web();
      if (view == null || view.isClosed()) {
        a.message("当前标签页不可用，请重试");
        return;
      }
      CefriumProfile profile = a.runtime != null ? a.runtime.profile() : null;
      CefriumCookieManager cm = profile != null ? profile.getCookieManager() : null;
      int total = entries.size();
      d.dismiss();
      if (cm != null) {
        AtomicInteger remaining = new AtomicInteger(total);
        AtomicInteger succeeded = new AtomicInteger(0);
        for (BrowserCookieCodec.Entry e : entries) {
          String url = BrowserCookieCodec.targetUrl(e);
          String header = BrowserCookieCodec.toSetCookieHeader(e);
          if (url.isEmpty() || header.isEmpty()) {
            if (remaining.decrementAndGet() == 0) {
              cm.flush(() -> a.fingerprintMain.post(() -> finishImport(a, view, succeeded.get())));
            }
            continue;
          }
          try {
            cm.setCookie(url, header, ok -> {
              if (Boolean.TRUE.equals(ok)) succeeded.incrementAndGet();
              if (remaining.decrementAndGet() == 0) {
                cm.flush(() -> a.fingerprintMain.post(() -> finishImport(a, view, succeeded.get())));
              }
            });
          } catch (RuntimeException ignored) {
            if (remaining.decrementAndGet() == 0) {
              cm.flush(() -> a.fingerprintMain.post(() -> finishImport(a, view, succeeded.get())));
            }
          }
        }
        return;
      }
      String params = BrowserCookieCodec.toCdpSetCookiesParams(entries);
      try {
        view.executeDevToolsMethod("Network.enable", "{}", (eOk, eRes) -> {
          try {
            view.executeDevToolsMethod("Network.setCookies", params, (ok2, res2) ->
                a.fingerprintMain.post(() -> {
                  if (ok2) finishImport(a, view, total);
                  else a.message("Cookie 导入失败，请确认网页内核就绪后重试");
                }));
          } catch (RuntimeException ignored) {
            a.fingerprintMain.post(() -> a.message("Cookie 导入失败"));
          }
        });
      } catch (RuntimeException ignored) {
        a.message("Cookie 导入失败");
      }
    });
    d.show();
  }

  private static void finishImport(BrowserActivity a, CefriumBrowser view, int count) {
    if (a.destroyed) return;
    a.saveCookies();
    if (view != null && !view.isClosed()) {
      try { view.reload(); } catch (RuntimeException ignored) {}
    }
    a.showGestureHud("已导入 " + count + " 条 Cookie 并刷新");
  }

  private static void confirmClearAll(BrowserActivity a, String envName) {
    ReferenceUi.Modal confirm = new ReferenceUi.Modal(a, "清空此环境全部 Cookie？").hideClose();
    confirm.body.addView(ReferenceUi.modalImpactPair(a,
        "将退出「" + envName + "」内全部网站登录态",
        "此环境保存的所有网站 Cookie 与登录会话将被立即清除。",
        "其他隔离环境不受影响",
        "指纹配置、代理线路、书签收藏与已下载文件均安全保留。"), new LinearLayout.LayoutParams(-1, -2));
    confirm.buttons("取消", confirm::dismiss, "清空 Cookie", () -> {
      confirm.dismiss();
      CefriumProfile profile = a.runtime != null ? a.runtime.profile() : null;
      if (profile == null) {
        a.message("当前环境内核未就绪");
        return;
      }
      try {
        profile.getCookieManager().removeAllCookies(removed -> {
          profile.getCookieManager().flush(() -> a.fingerprintMain.post(() -> {
            if (a.destroyed) return;
            CefriumBrowser cur = a.web();
            if (cur != null && !cur.isClosed()) {
              try { cur.reload(); } catch (RuntimeException ignored) {}
            }
            a.showGestureHud("已清空此环境 Cookie");
          }));
        });
      } catch (RuntimeException ignored) {
        a.message("清空 Cookie 失败");
      }
    });
    confirm.show();
  }

  private static final Map<Integer, List<Runnable>> STAGED_IMPORT_WAITERS = new HashMap<>();
  private static final long STAGED_COOKIE_WAIT_TIMEOUT_MS = 2500L;

  /** Triggers staged cookie import opportunistically (deduplicated per slot). */
  static void consumeStagedBundleCookies(BrowserActivity a) {
    ensureStagedCookiesImported(a, null);
  }

  /**
   * Single-flight staged cookie importer: peeks encrypted staged cookies without deleting them,
   * injects via CefriumCookieManager.setCookie + flush, and only clears PENDING_COOKIES_SLOT
   * AFTER Chromium confirms flush completion. Invokes {@code onReady} once flushed (or immediately
   * if no staged cookies are present, or after a bounded safety timeout so navigation never wedges).
   */
  static void ensureStagedCookiesImported(BrowserActivity a, Runnable onReady) {
    if (a == null || a.destroyed || a.runtime == null) {
      if (onReady != null) onReady.run();
      return;
    }
    final int slot = Profiles.slot(a);
    final Context envCtx = Profiles.context(a, slot);
    if (!EnvironmentBundleManager.hasStagedCookies(envCtx)) {
      if (onReady != null) onReady.run();
      return;
    }
    final CefriumProfile profile = a.runtime.profile();
    final CefriumCookieManager cm;
    try {
      cm = profile != null ? profile.getCookieManager() : null;
    } catch (RuntimeException ignored) {
      if (onReady != null) onReady.run();
      return;
    }
    if (cm == null) {
      if (onReady != null) onReady.run();
      return;
    }
    synchronized (STAGED_IMPORT_WAITERS) {
      List<Runnable> existing = STAGED_IMPORT_WAITERS.get(slot);
      if (existing != null) {
        if (onReady != null) existing.add(onReady);
        return;
      }
      List<Runnable> waiters = new ArrayList<>(2);
      if (onReady != null) waiters.add(onReady);
      STAGED_IMPORT_WAITERS.put(slot, waiters);
    }

    final EnvironmentSpec.Identity expectedIdentity = a.runtime.identity;
    final AtomicBoolean releasedWaiters = new AtomicBoolean(false);
    final Runnable releaseWaiters = () -> {
      if (!releasedWaiters.compareAndSet(false, true)) return;
      List<Runnable> pending;
      synchronized (STAGED_IMPORT_WAITERS) {
        pending = STAGED_IMPORT_WAITERS.remove(slot);
      }
      if (pending == null || pending.isEmpty()) return;
      a.fingerprintMain.post(() -> {
        if (a.destroyed) return;
        for (Runnable r : pending) {
          if (r != null) r.run();
        }
      });
    };

    final Runnable timeoutGuard = releaseWaiters;
    a.fingerprintMain.postDelayed(timeoutGuard, STAGED_COOKIE_WAIT_TIMEOUT_MS);

    new Thread(() -> {
      EnvironmentBundleManager.StagedBatch batch = EnvironmentBundleManager.peekStagedCookies(envCtx, expectedIdentity);
      if (batch.isEmpty()) {
        a.fingerprintMain.removeCallbacks(timeoutGuard);
        releaseWaiters.run();
        return;
      }
      a.fingerprintMain.post(() -> {
        if (a.destroyed) {
          a.fingerprintMain.removeCallbacks(timeoutGuard);
          releaseWaiters.run();
          return;
        }
        final List<BrowserCookieCodec.Entry> entries = batch.entries;
        final AtomicInteger remaining = new AtomicInteger(entries.size());
        final AtomicInteger succeeded = new AtomicInteger(0);
        final AtomicInteger attempted = new AtomicInteger(0);
        final AtomicBoolean flushStarted = new AtomicBoolean(false);

        final Runnable triggerFlush = () -> {
          if (!flushStarted.compareAndSet(false, true)) return;
          try {
            cm.flush(() -> {
              a.fingerprintMain.removeCallbacks(timeoutGuard);
              final int okCount = succeeded.get();
              final int triedCount = attempted.get();
              // Only clear PENDING_COOKIES_SLOT after Chromium confirms flush completion!
              if (okCount > 0 || triedCount == 0) {
                new Thread(() -> EnvironmentBundleManager.clearStagedCookiesIfBatch(envCtx, batch.batchId),
                    "pcenv-cookie-clear").start();
              }
              releaseWaiters.run();
              if (okCount > 0 && !a.destroyed) {
                a.fingerprintMain.post(() -> {
                  if (!a.destroyed) a.showGestureHud("已自动导入 " + okCount + " 条预置 Cookie");
                });
              }
            });
          } catch (RuntimeException ignored) {
            a.fingerprintMain.removeCallbacks(timeoutGuard);
            releaseWaiters.run();
          }
        };

        for (BrowserCookieCodec.Entry e : entries) {
          String url = BrowserCookieCodec.targetUrl(e);
          String header = BrowserCookieCodec.toSetCookieHeader(e);
          if (url.isEmpty() || header.isEmpty()) {
            if (remaining.decrementAndGet() == 0) triggerFlush.run();
            continue;
          }
          attempted.incrementAndGet();
          try {
            cm.setCookie(url, header, ok -> {
              if (Boolean.TRUE.equals(ok)) succeeded.incrementAndGet();
              if (remaining.decrementAndGet() == 0) triggerFlush.run();
            });
          } catch (RuntimeException ignored) {
            if (remaining.decrementAndGet() == 0) triggerFlush.run();
          }
        }
      });
    }, "pcenv-cookie-restore").start();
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

  private static String readClipboard(Context c) {
    try {
      ClipboardManager cm = (ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
      if (cm == null || !cm.hasPrimaryClip()) return "";
      ClipData clip = cm.getPrimaryClip();
      if (clip == null || clip.getItemCount() == 0) return "";
      CharSequence seq = clip.getItemAt(0).coerceToText(c);
      return seq == null ? "" : seq.toString().trim();
    } catch (RuntimeException ignored) {
      return "";
    }
  }
}
