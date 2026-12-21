package local.pocketchat;

import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import org.json.JSONObject;

/** User-facing summaries from the selected environment's existing route evidence. */
final class NetworkDiagnosticsText {
  private static final ExecutorService worker=Executors.newSingleThreadExecutor();
  private static final Handler main=new Handler(Looper.getMainLooper());

  static String windowDiagnostics(Context context,WindowNetworkState window){
    String text="元婴期院士 "+AppVersion.name(context)+"\nAndroid "+Build.VERSION.RELEASE+" · 独立 Chromium "+CefriumEngine.chromiumVersion()
      +"\n窗口编号："+(window.slot+1)+"\n网络状态："+window.state+"\n线路延迟："+window.latency;
    if(!window.internal)return text+"\n线路模式：手机网络 / 外部代理";
    JSONObject runtime=window.runtime;
    boolean current=NativeNetwork.exitIdentity(window.config).equals(runtime.optString("exitId"))
      &&NativeNetwork.hash(window.config.optString("subscriptionUrl")).equals(runtime.optString("subscriptionId"))
      &&window.entry.equals(runtime.optString("delayEntry"));
    JSONObject website=runtime.optJSONObject("website");
    String response=current&&website!=null&&window.entry.equals(website.optString("entry"))
      ?WebsiteProbe.line(website,window.now):"网站响应未测";
    String routeDesc=NativeNetwork.entryOnlyExit(window.config)?"订阅入口 → 检测网站（单跳）":"入口 → 固定出口 → 检测网站";
    return text+"\n线路模式："+routeDesc+"\n检测方式：HEAD"
      +"\nChatGPT 网站："+response+"\n网站首响应只反映网络响应耗时。";
  }

  static void windowDiagnosticsAsync(Context context,WindowNetworkState window,Consumer<String> callback){
    Context app=context.getApplicationContext();
    worker.execute(()->{
      String text=windowDiagnostics(app,window);
      Context profile=Profiles.context(app,window.slot);
      try{
        String journal=NetworkDiagnosticStore.summary(profile,window.environmentId,window.environmentGeneration);
        JSONObject owner=ProfileCatalog.get(profile).item(window.slot);
        boolean current=owner.optBoolean("created")&&!owner.optBoolean("deleting")&&!owner.optBoolean("resetting")
          &&window.environmentId.equals(owner.optString("environmentId"))
          &&window.environmentGeneration==owner.optLong("generation");
        text=current?text+"\n\n"+journal:"环境已变化，诊断不可用";
      }catch(Exception unavailable){
        text+="\n\n网络事件诊断暂不可用";
      }
      String result=text;main.post(()->callback.accept(result));
    });
  }
}
