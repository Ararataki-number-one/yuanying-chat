package local.pocketchat;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Build;
import android.os.PersistableBundle;
import com.cefrium.CefriumBrowser;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Per-environment encrypted Password Vault & live RFC 6238 TOTP (2FA) bottom sheet with 1-tap Chromium autofill. */
final class EnvironmentVaultUi {
  static final ExecutorService VAULT_IO = Executors.newSingleThreadExecutor(r -> {
    Thread t = new Thread(r, "pocketchat-vault-io");
    t.setDaemon(true);
    t.setPriority(Thread.NORM_PRIORITY - 1);
    return t;
  });

  private EnvironmentVaultUi() {}

  static final class AutofillTarget {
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
      liveUrl = webUrl != null && !webUrl.isEmpty() ? webUrl : (tab.url != null ? tab.url : "");
    }
    String host = EnvironmentVaultCodec.savedAuthority(liveUrl);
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
    String host = EnvironmentVaultCodec.savedAuthority(url);
    Runnable open = () -> VaultComposeSheet.editor(a, slot, null, host, otpAuthUri.trim(), () -> {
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
    VaultComposeSheet.show(a, slot, currentHost, browserActivity, autofillTarget);
  }

  static void fill(BrowserActivity browserActivity, AutofillTarget autofillTarget,
                   EnvironmentVaultCodec.Entry entry, Runnable dismiss) {
        if (browserActivity.destroyed || browserActivity.isFinishing() || browserActivity.isDestroyed()) return;
        BrowserActivity.Tab curTab = browserActivity.selected;
        CefriumBrowser web = curTab != null ? curTab.web : null;
        if (curTab == null || web == null || web.isClosed()) {
          browserActivity.message("当前网页尚未就绪");
          return;
        }
        // Final Tab + navigation generation + HTTPS Origin + domain re-check right before injecting secrets.
        String effectiveLiveUrl = BrowserActivity.safeUrl(web);
        String liveOrigin = EnvironmentVaultCodec.extractHttpsOrigin(effectiveLiveUrl);
        if (curTab != autofillTarget.tab
            || curTab.generation != autofillTarget.generation
            || liveOrigin.isEmpty()
            || !liveOrigin.equals(autofillTarget.httpsOrigin)
            || !EnvironmentVaultCodec.isStrictAutofillMatch(entry.domain, effectiveLiveUrl)) {
          dismiss.run();
          browserActivity.message("网页已切换、跳转或不再是同源 HTTPS 站点，为保护凭据安全已取消自动填入");
          return;
        }
        VAULT_IO.execute(() -> {
          long stamp=System.currentTimeMillis();
          TotpGenerator.Result otp=null;
          if(entry.hasTotp()){
            try { otp=TotpGenerator.generate(entry.totpSecret, stamp); }
            catch (Exception ignored) {}
          }
          String js=EnvironmentVaultCodec.buildAutofillJs(liveOrigin,entry.username,entry.password,otp==null?"":otp.code);
          int period=otp==null?0:otp.periodSec;
          browserActivity.fingerprintMain.post(()->{
            if(browserActivity.destroyed||!browserActivity.foreground||AppLockManager.shieldVisible()
                ||browserActivity.selected!=curTab||curTab.web!=web||web.isClosed()
                ||curTab.generation!=autofillTarget.generation||!effectiveLiveUrl.equals(BrowserActivity.safeUrl(web))
                ||(period>0&&HotPathPolicy.window(stamp,period)!=HotPathPolicy.window(System.currentTimeMillis(),period)))return;
            submit(browserActivity,dismiss,web,js);
          });
        });
  }

  private static void submit(BrowserActivity browserActivity,Runnable dismiss,CefriumBrowser web,String js){
        dismiss.run();
        try {
          web.evaluateJavaScript(js, res -> browserActivity.fingerprintMain.post(() -> {
            if (browserActivity.destroyed || browserActivity.isFinishing() || browserActivity.isDestroyed()) return;
            boolean any = res != null && res.contains("true");
            browserActivity.showGestureHud(any ? "已安全填入本环境凭据" : "未检测到可填写的输入框，已保留在密码本");
          }));
        } catch (RuntimeException ignored) {
          browserActivity.message("网页暂不支持自动填充");
        }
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
