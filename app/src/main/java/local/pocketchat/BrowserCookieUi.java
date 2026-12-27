package local.pocketchat;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Build;
import android.os.PersistableBundle;
import com.cefrium.CefriumBrowser;
import com.cefrium.CefriumCookie;
import com.cefrium.CefriumCookieManager;
import com.cefrium.CefriumProfile;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
    final String currentUrl = BrowserActivity.safeUrl(view);
    final String currentHost = BrowserTrackerBlocker.extractHost(currentUrl);

    BrowserCookieComposeSheet.show(a, envName, currentUrl, currentHost);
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

  static void applyImport(BrowserActivity a, List<BrowserCookieCodec.Entry> parsed, Runnable dismiss) {
      List<BrowserCookieCodec.Entry> entries = BrowserCookieCodec.mergeImport(parsed);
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
      dismiss.run();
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
  }

  private static void finishImport(BrowserActivity a, CefriumBrowser view, int count) {
    if (a.destroyed) return;
    a.saveCookies();
    if (view != null && !view.isClosed()) {
      try { view.reload(); } catch (RuntimeException ignored) {}
    }
    a.showGestureHud("已导入 " + count + " 条 Cookie 并刷新");
  }

  static void clearAll(BrowserActivity a) {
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
      if (!EnvironmentBundleManager.hasStagedCookies(envCtx)) {
        a.fingerprintMain.removeCallbacks(timeoutGuard);
        releaseWaiters.run();
        return;
      }
      EnvironmentBundleManager.StagedBatch batch = EnvironmentBundleManager.peekStagedCookies(envCtx, expectedIdentity);
      final List<BrowserCookieCodec.Entry> entries = BrowserCookieCodec.mergeImport(batch.entries);
      if (entries.isEmpty()) {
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

  static void copyText(Context c, String label, String text) {
    try {
      ClipboardManager cm = (ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
      if (cm != null) {
        ClipData clip = ClipData.newPlainText(label, text);
        PersistableBundle extras = new PersistableBundle();
        extras.putBoolean(
            Build.VERSION.SDK_INT >= 33 ? ClipDescription.EXTRA_IS_SENSITIVE : "android.content.extra.IS_SENSITIVE",
            true);
        clip.getDescription().setExtras(extras);
        cm.setPrimaryClip(clip);
      }
    } catch (RuntimeException ignored) {}
  }

  static String readClipboard(Context c) {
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
