package local.pocketchat;

import android.app.Activity;
import android.widget.*;
import java.util.*;
import org.json.*;

/** Edits one captured Chromium policy with cross-signal exit-IP consistency audit, WYSIWYG live report, and native CDP controls. */
final class ChromiumFingerprintUi {
  interface Callback {
    void save(JSONObject specification,boolean rotateSeed);
    void observe();
    default void viewLastReport(){observe();}
    default void openLanguageSheet(){}
  }
  private ChromiumFingerprintUi() {}

  static void show(Activity activity,ChromiumFingerprintStore.State current,JSONObject receipt,boolean observing,Callback callback){
    show(activity,current,receipt,observing,null,false,callback);
  }

  static void show(Activity activity,ChromiumFingerprintStore.State current,JSONObject receipt,boolean observing,
      FingerprintEnvironmentPolicy.AuditReport audit,Callback callback){
    show(activity,current,receipt,observing,audit,false,callback);
  }

  static void show(Activity activity,ChromiumFingerprintStore.State current,JSONObject receipt,boolean observing,
      FingerprintEnvironmentPolicy.AuditReport audit,boolean hasLiveReport,Callback callback){
    if(activity.isFinishing()||activity.isDestroyed())return;
    final ChromiumFingerprintSpec selected;
    try{selected=ChromiumFingerprintSpec.from(current.spec());}
    catch(Exception unavailable){ReferenceUi.message(activity,"Chromium 指纹设置","配置暂时无法读取，原配置已保留。");return;}
    FingerprintComposeSheet.settings(activity,current,receipt,observing,audit,hasLiveReport,callback);
  }

  static void showLiveReport(Activity activity,String envName,FingerprintLiveReport.Report report,Runnable retest,Runnable alignExit){
    if(activity==null||activity.isFinishing()||activity.isDestroyed()||report==null)return;
    String caption=(envName==null||envName.isEmpty()?"当前环境":envName)
        +(report.pageUrl.isEmpty()?"":" · "+report.pageUrl);
    FingerprintComposeSheet.report(activity,caption,report,retest,alignExit);
  }

  static String summary(JSONObject receipt){
    JSONObject fields=fields(receipt);int nativeCount=0,pageCount=0,requested=0,failed=0;
    java.util.Iterator<String> names=fields.keys();while(names.hasNext()){
      JSONObject row=fields.optJSONObject(names.next());if(row==null)continue;
      String state=row.optString("state");if("native-readback".equals(state))nativeCount++;
      else if("page-observed".equals(state))pageCount++;else if("requested".equals(state))requested++;else if("failed".equals(state))failed++;
    }
    if(fields.length()==0)return "配置已保存；尚无当前页面的确认记录。";
    return "原生设置回读 "+nativeCount+" 项 · 页面观测 "+pageCount+" 项"+(requested>0?" · 待观测 "+requested+" 项":"")+(failed>0?" · 失败 "+failed+" 项":"")+"。确认结果对应当前页面及本次运行。";
  }

  static String effectiveEnvironmentSummary(JSONObject receipt){
    JSONObject rows=fields(receipt);
    JSONObject nativeSetup=rows.optJSONObject("nativeSetup");
    JSONObject nativeVal=nativeSetup==null?null:nativeSetup.optJSONObject("value");
    JSONObject eff=nativeVal==null?null:nativeVal.optJSONObject("effectiveEnvironment");
    JSONObject selfTest=rows.optJSONObject("pageSelfTest");
    JSONObject selfVal=selfTest==null?null:selfTest.optJSONObject("value");
    JSONObject pageEnv=selfVal==null?null:selfVal.optJSONObject("environment");
    if(eff==null&&pageEnv==null)return "";
    String tz=pageEnv!=null&&!pageEnv.optString("timezone").isEmpty()?pageEnv.optString("timezone"):(eff==null?"":eff.optString("timezone"));
    String loc=pageEnv!=null&&!pageEnv.optString("locale").isEmpty()?pageEnv.optString("locale"):(eff==null?"":eff.optString("locale"));
    int cores=pageEnv!=null&&pageEnv.optInt("hardwareConcurrency")>0?pageEnv.optInt("hardwareConcurrency"):(eff==null?0:eff.optInt("hardwareConcurrency"));
    String renderer=eff==null?"":eff.optString("webglRenderer");
    String dpLabel=eff==null?"":eff.optString("deviceProfileLabel");
    boolean block3p=eff!=null&&eff.optBoolean("blockThirdPartyCookies");
    StringBuilder sb=new StringBuilder("当前生效环境：");
    if(!dpLabel.isEmpty())sb.append(dpLabel).append("\n");
    sb.append("时区 ").append(tz.isEmpty()?"系统默认":tz);
    sb.append(" · 语言 ").append(loc.isEmpty()?"系统默认":loc);
    if(cores>0)sb.append(" · CPU ").append(cores).append(" 核");
    String geoCoords=eff==null?"":eff.optString("geolocationCoords","");
    if(!geoCoords.isEmpty())sb.append(" · 定位 ").append(geoCoords);
    if(block3p)sb.append(" · 已屏蔽第三方 Cookie");
    if(!renderer.isEmpty())sb.append("\nWebGL 画像：").append(renderer);
    return sb.toString();
  }

  static String workerSummary(JSONObject receipt){
    JSONObject rows=fields(receipt),network=rows.optJSONObject("workerNetwork"),page=rows.optJSONObject("workerCreation");
    JSONObject actual=network==null?null:network.optJSONObject("value");
    String nativeState="Service Worker 后续联网：尚无本次原生确认";
    if(actual!=null&&"native-readback".equals(network.optString("state"))&&actual.optBoolean("confirmed")&&actual.optBoolean("nativeReadbackObserved")&&actual.optBoolean("nativeSettingMatches")&&actual.opt("nativeBlockNetworkLoads") instanceof Boolean)
      nativeState="Service Worker 后续联网："+(actual.optBoolean("nativeBlockNetworkLoads")?"已阻止":"已允许")+"（原生回读）";
    String pageState="新建 Worker：尚无当前页面观测";
    if(page!=null){JSONObject value=page.optJSONObject("value");String state=page.optString("state");
      if(value!=null&&"restrict".equals(value.optString("mode"))&&"page-observed".equals(state))pageState="新建 Worker：当前页面守卫已观测，不包含已有 Worker 执行";
      else if("failed".equals(state))pageState="新建 Worker：当前页面守卫自检失败";
      else if(value!=null&&"allow".equals(value.optString("mode")))pageState="新建 Worker：允许；未请求页面创建限制";
    }
    return nativeState+"\n"+pageState;
  }

  private static JSONObject fields(JSONObject receipt){
    if(receipt==null)return new JSONObject();JSONObject fields=receipt.optJSONObject("fields");return fields==null?receipt:fields;
  }

  static String details(JSONObject receipt){
    return summary(receipt)+"\n\n原生引擎能力（Chromium "+CefriumEngine.chromiumVersion()+" / Cefrium "+CefriumEngine.sdkVersion()+"）："
        +"\n• UA 与 Client Hints（UA-CH）、WebRTC 禁用非代理 UDP（DISABLE_NON_PROXIED_UDP）。"
        +"\n• 原生 CDP 时区覆写（Emulation.setTimezoneOverride）、地区语言覆写（Emulation.setLocaleOverride）与 HTTP Accept-Language 请求头同步。"
        +"\n• 原生 CDP 硬件并发数（Emulation.setHardwareConcurrencyOverride）；电脑版自动关闭触摸点暴露（maxTouchPoints=0）并使用桌面级 1x/2x DPR。"
        +"\n\n文档起始隐身防护："
        +"\n• 原生 Function.prototype.toString 隐身伪装，隐藏所有包装函数痕迹。"
        +"\n• Canvas 2D 与 OffscreenCanvas 读出/导出保护（自动豁免用户手动选择的图片上传管线）。"
        +"\n• WebGL 拟真 ANGLE 显卡画像 + readPixels 确定性微扰（或可选隐藏模式）。"
        +"\n• AudioBuffer（copyFromChannel + getChannelData）与 AnalyserNode 完整微扰；ClientRects 亚像素微扰。"
        +"\n• WebRTC 支持「代理兼容（仅走代理且支持语音）」与「完全禁用构造器」两档。"
        +"\n\n已知边界：Worker 线程内深度 JS 注入、AudioWorklet、系统字体枚举及 TLS/HTTP2 协议栈未做独立伪装（直接复用主流原生 Chromium 158 协议栈）。";
  }
}
