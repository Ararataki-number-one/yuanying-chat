package local.pocketchat;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** One-tap sanitized diagnostic report for troubleshooting without leaking credentials, URLs, or IPs. */
final class DiagnosticReport {
  private static final ExecutorService worker=Executors.newSingleThreadExecutor();
  private static final Handler main=new Handler(Looper.getMainLooper());

  private DiagnosticReport() {}

  static void show(Activity a){
    ReferenceUi.Modal d=new ReferenceUi.Modal(a,"诊断报告").subtitle("仅含脱敏运行状态 · 本地生成").asSheet();
    String engineFull=CefriumEngine.chromiumVersion();
    String engineShort=engineFull!=null&&engineFull.contains(".")?engineFull.substring(0,engineFull.indexOf('.')):engineFull;
    LinearLayout specs=ReferenceUi.specStrip(a,new String[][]{
        {"应用版本","v"+AppVersion.name(a)},
        {"内置内核","Chromium "+(engineShort==null||engineShort.isEmpty()?"":engineShort)},
        {"设备系统","Android "+Build.VERSION.RELEASE}
    });
    specs.setBackground(new ReferenceUi.CardSurfaceDrawable(a,16f));
    LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(-1,-2);
    sp.bottomMargin=DesignUi.dp(a,10);
    d.body.addView(specs,sp);

    LinearLayout banner=ReferenceUi.modalBanner(a,"check","已自动脱敏",
        "不含代理账号密码、订阅链接、出口服务器地址、网页记录或登录 Cookie，可放心复制或分享排查。",true);
    LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(-1,-2);
    bp.bottomMargin=DesignUi.dp(a,10);
    d.body.addView(banner,bp);

    LinearLayout card=DesignUi.column(a);
    card.setBackground(new ReferenceUi.RecessedBoxDrawable(a,14f));
    card.setPadding(DesignUi.dp(a,14),DesignUi.dp(a,12),DesignUi.dp(a,14),DesignUi.dp(a,12));
    TextView preview=ReferenceUi.workspaceText(a,"正在收集脱敏诊断信息…",12,ReferenceUi.inkPrimary(),false);
    ReferenceUi.mono(preview);
    preview.setTextIsSelectable(true);
    preview.setLineSpacing(0f,1.30f);
    card.addView(preview,new LinearLayout.LayoutParams(-1,-2));
    d.body.addView(card,new LinearLayout.LayoutParams(-1,-2));

    final String[] report={""};
    d.buttons("分享报告",()->{
      if(report[0].isEmpty())return;
      ReferenceUi.hapticTick(d.root);
      share(a,report[0]);
    },"复制报告",()->{
      if(report[0].isEmpty())return;
      ReferenceUi.hapticConfirm(d.root);
      ClipboardManager cm=(ClipboardManager)a.getSystemService(Context.CLIPBOARD_SERVICE);
      if(cm!=null){
        cm.setPrimaryClip(ClipData.newPlainText("PocketChat 诊断报告",report[0]));
        d.primary().setText("已复制");
      }
    });
    d.show();
    ReferenceUi.staggerReveal(d.body,28,150);
    View shareBtn=d.footer.getChildAt(0);
    if(shareBtn!=null)shareBtn.setEnabled(false);
    d.primary().setEnabled(false);

    Context app=a.getApplicationContext();
    worker.execute(()->{
      String text;
      try{text=build(app);}
      catch(Exception error){text="诊断报告生成失败："+error.getClass().getSimpleName();}
      final String sanitized=sanitize(text);
      main.post(()->{
        if(a.isDestroyed()||!d.isShowing())return;
        report[0]=sanitized;
        preview.setText(sanitized);
        if(shareBtn!=null)shareBtn.setEnabled(true);
        d.primary().setEnabled(true);
        d.resize();
      });
    });
  }

  private static void share(Activity a,String content){
    Intent intent=new Intent(Intent.ACTION_SEND);
    intent.setType("text/plain");
    intent.putExtra(Intent.EXTRA_SUBJECT,"PocketChat 诊断报告 ("+AppVersion.name(a)+")");
    intent.putExtra(Intent.EXTRA_TEXT,content);
    try{a.startActivity(Intent.createChooser(intent,"分享诊断报告"));}
    catch(RuntimeException ignored){}
  }

  static String build(Context context){
    Context app=Profiles.global(context);
    long now=System.currentTimeMillis();
    StringBuilder out=new StringBuilder(2048);
    String timestamp=new SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z",Locale.US).format(new Date(now));
    out.append("=== PocketChat 诊断报告（已脱敏） ===\n");
    out.append("生成时间：").append(timestamp).append('\n');

    long versionCode=0;
    try{
      PackageInfo pi=app.getPackageManager().getPackageInfo(app.getPackageName(),0);
      versionCode=Build.VERSION.SDK_INT>=28?pi.getLongVersionCode():pi.versionCode;
    }catch(Exception ignored){}
    String abis=Build.SUPPORTED_ABIS==null||Build.SUPPORTED_ABIS.length==0?"unknown":Arrays.toString(Build.SUPPORTED_ABIS);
    out.append("\n[应用与内核]\n");
    out.append("版本：").append(AppVersion.name(app)).append(" (").append(versionCode).append(")\n");
    out.append("渠道：").append(AppVersion.channel(app)).append('\n');
    out.append("内核：Chromium ").append(CefriumEngine.chromiumVersion()).append(" / Cefrium ").append(CefriumEngine.sdkVersion()).append('\n');
    out.append(PocketMemoryStore.summary(PocketMemoryStore.count(app))).append('\n');
    out.append(PocketRustCore.modulesSummary()).append('\n');
    out.append("系统：Android ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")\n");
    out.append("设备：").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n');
    out.append("架构：").append(abis).append('\n');
    out.append("外观：").append(AppAppearance.label()).append(" (").append(AppAppearance.mode()).append(")\n");

    Runtime rt=Runtime.getRuntime();
    long usedMb=(rt.totalMemory()-rt.freeMemory())/(1024L*1024L);
    long totalMb=rt.totalMemory()/(1024L*1024L);
    long maxMb=rt.maxMemory()/(1024L*1024L);
    List<String> procs=activeProcesses(app);
    out.append("\n[运行资源]\n");
    out.append("主进程堆：").append(usedMb).append(" MB / 已分配 ").append(totalMb).append(" MB / 上限 ").append(maxMb).append(" MB\n");
    out.append("活跃进程（").append(procs.size()).append("）：").append(procs.isEmpty()?"无":String.join(", ",procs)).append('\n');

    JSONArray windows=WindowNetworkState.windows(app);
    out.append("\n[环境概览（").append(windows.length()).append('/').append(Profiles.MAX).append("）]\n");
    for(int i=0;i<windows.length();i++){
      JSONObject item=windows.optJSONObject(i);
      if(item==null)continue;
      JSONObject row=item.optJSONObject("row");
      JSONObject cfg=item.optJSONObject("config");
      JSONObject runtime=item.optJSONObject("runtime");
      if(row==null)continue;
      WindowNetworkState s=new WindowNetworkState(app,row,cfg==null?new JSONObject():cfg,runtime==null?new JSONObject():runtime,item.optBoolean("live"),now);
      Context profile=Profiles.context(app,s.slot);
      ProfileChatPrefs prefs=ProfileChatPrefs.read(app,s.slot);
      String modeLabel=!prefs.networkConfigured?"未配置":s.internal?"内置订阅链":(!prefs.proxy.isEmpty()?"应用专用代理":"手机网络 / VPN");
      String countryCode=s.ip.isEmpty()?"":NetworkRegion.countryCode(profile,s.ip);
      // Never export a user-defined exit label or an arbitrary provider response.
      String exitRegion=countryCode.isEmpty()?"未标注":NodeRegion.country(countryCode);
      String exitVerify=s.ip.isEmpty()?"未核验":"已核验（IP已脱敏）";

      out.append("\n# 环境 ").append(String.format(Locale.US,"%02d",s.slot+1));
      if(s.slot==AppSettings.defaultSlot(app))out.append(" [默认]");
      out.append('\n');
      out.append("  模式：").append(modeLabel).append(" · 状态：").append(s.state).append('\n');
      if(s.internal){
        out.append("  入口策略：").append(s.entryMode).append('\n');
        out.append("  出口状态：").append(exitVerify).append(" · 地区：").append(exitRegion);
        if(!countryCode.isEmpty())out.append(" (").append(countryCode).append(')');
        out.append('\n');
        String admission=runtime==null?"":runtime.optString("admission");
        if(!admission.isEmpty())out.append("  核验准入：").append(admission).append('\n');
      }
      out.append("  线路延迟：").append(s.latency).append('\n');
      JSONObject site=runtime==null?null:runtime.optJSONObject("website");
      if(s.internal&&site!=null&&site.length()>0){
        out.append("  网站探测：").append(WebsiteProbe.line(site,now)).append('\n');
      }
      int savedTabs=0;
      try{
        EnvironmentSpec.Identity id=new EnvironmentSpec.Identity(s.slot,(int)s.environmentGeneration,s.environmentId);
        BrowserLibrary.SavedTabs restored=new BrowserLibrary(profile).restoreTabs(id);
        savedTabs=restored==null?0:restored.urls.size();
      }catch(Exception ignored){}
      out.append("  浏览器：").append(BrowserPreferences.engine(profile).label)
          .append(" · 恢复标签：").append(BrowserPreferences.restoreTabs(profile)?"开":"关")
          .append("（已存 ").append(savedTabs).append(" 个）\n");
      try{
        String journal=NetworkDiagnosticStore.summary(profile,s.environmentId,s.environmentGeneration);
        if(journal!=null&&!journal.trim().isEmpty()){
          String compact=journal.trim().replace("\n","\n    ");
          out.append("  近期事件：\n    ").append(compact).append('\n');
        }
      }catch(Exception ignored){}
    }
    return out.toString();
  }

  private static List<String> activeProcesses(Context app){
    List<String> list=new ArrayList<>();
    try{
      ActivityManager am=app.getSystemService(ActivityManager.class);
      List<ActivityManager.RunningAppProcessInfo> all=am==null?null:am.getRunningAppProcesses();
      String pkg=app.getPackageName();
      if(all!=null)for(ActivityManager.RunningAppProcessInfo p:all){
        if(p.uid!=android.os.Process.myUid()||p.processName==null)continue;
        if(pkg.equals(p.processName))list.add("main");
        else if(p.processName.startsWith(pkg))list.add(p.processName.substring(pkg.length()));
      }
    }catch(Exception ignored){}
    return list;
  }

  /** Defense-in-depth scrubbing to guarantee no URLs, IPs, or secret tokens ever leak. */
  static String sanitize(String raw){return DiagnosticSanitizer.sanitize(raw);}
}
