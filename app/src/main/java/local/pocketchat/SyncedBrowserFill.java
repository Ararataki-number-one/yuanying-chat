package local.pocketchat;

import com.cefrium.CefriumBrowser;
import java.io.IOException;
import java.util.function.BooleanSupplier;
import org.json.JSONObject;

/** Bind isolated-world form filling to the same foreground document for every async step. */
final class SyncedBrowserFill {
  private SyncedBrowserFill() {}

  private static boolean sameDocumentUrl(String first, String second) {
    int a = first.indexOf('#'), b = second.indexOf('#');
    int length = a < 0 ? first.length() : a;
    return length == (b < 0 ? second.length() : b) && first.regionMatches(0, second, 0, length);
  }

  static void fill(SyncedBrowserActivity host, LumaLinkProtocol.SyncVaultEntry item) {
    String url = host.tabs.activePage();
    if (LinkEvents.formOrigin(url, item).isEmpty()) { host.showBanner("当前网页与账号来源不匹配"); return; }
    CefriumBrowser source = host.tabs.browser;
    int generation = host.tabs.pageGeneration;
    String reject = "网页已变化或没有可见的匹配输入框，请确认后重试";
    BooleanSupplier valid = () -> !host.destroyed && !host.paused && source == host.tabs.browser
        && generation == host.tabs.pageGeneration && url.equals(host.tabs.activePage());
    Runnable fail = () -> { if (valid.getAsBoolean()) host.showBanner(reject); };
    try {
      source.executeDevToolsMethod("Page.getFrameTree", "{}", (ok,raw) -> SyncedBrowserActivity.STORAGE.execute(() -> {
        try {
          if (!ok) throw new IOException();
          JSONObject frame = new JSONObject(raw).getJSONObject("frameTree").getJSONObject("frame");
          if (!sameDocumentUrl(url, frame.getString("url"))) throw new IOException();
          String world = J.obj("frameId",frame.getString("id"),"worldName","PocketChatForm").toString();
          host.main.post(() -> {
            if (!valid.getAsBoolean()) return;
            try {
              source.executeDevToolsMethod("Page.createIsolatedWorld", world, (created,data) -> SyncedBrowserActivity.STORAGE.execute(() -> {
                try {
                  if (!created) throw new IOException();
                  int contextId = new JSONObject(data).getInt("executionContextId");
                  long stamp = System.currentTimeMillis();
                  TotpGenerator.Result totp = item.totpSecret.isEmpty() ? null : TotpGenerator.generate(item.totpSecret, stamp);
                  String js = LinkEvents.fillScript(url, item, totp == null ? "" : totp.code);
                  String command = J.obj("expression",js,"contextId",contextId,"returnByValue",true,
                      "silent",true,"includeCommandLineAPI",false).toString();
                  host.main.post(() -> {
                    if (!valid.getAsBoolean()) return;
                    if (totp != null && HotPathPolicy.window(stamp,totp.periodSec) !=
                        HotPathPolicy.window(System.currentTimeMillis(),totp.periodSec)) { fail.run(); return; }
                    try {
                      source.executeDevToolsMethod("Runtime.evaluate", command, (done,value) -> SyncedBrowserActivity.STORAGE.execute(() -> {
                        try {
                          boolean filled = done && new JSONObject(value).getJSONObject("result").optBoolean("value");
                          host.main.post(() -> { if (valid.getAsBoolean()) host.showBanner(filled ? "已填入可见字段，请核对后手动提交" : reject); });
                        } catch (Exception invalid) { host.main.post(fail); }
                      }));
                    } catch (RuntimeException unavailable) { fail.run(); }
                  });
                } catch (Exception invalid) { host.main.post(fail); }
              }));
            } catch (RuntimeException unavailable) { fail.run(); }
          });
        } catch (Exception invalid) { host.main.post(fail); }
      }));
    } catch (RuntimeException unavailable) { fail.run(); }
  }

}
