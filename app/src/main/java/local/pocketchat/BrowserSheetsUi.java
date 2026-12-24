package local.pocketchat;

import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import com.cefrium.CefriumBrowser;
import com.cefrium.CefriumJsDialogType;

/** Native bottom sheets and modals owned by BrowserActivity (tabs, zoom, menu, library, permissions, engine info). */
final class BrowserSheetsUi {
  private BrowserSheetsUi(){}

  static void showJsDialog(BrowserActivity a,CefriumJsDialogType type,String text,String defaultPrompt,CefriumBrowser.JsDialogCallback callback){
    BrowserUtilitySheets.javascript(a,type,text,defaultPrompt,callback);
  }

  static void showTabs(BrowserActivity a){
    BrowserTabsUi.show(a);
  }

  static Runnable showZoomSheet(BrowserActivity a,Runnable previous,Runnable onDismissed){
    if(a.destroyed||a.isFinishing())return null;
    if(previous!=null)previous.run();
    return BrowserUtilitySheets.zoom(a,onDismissed);
  }

  static void showMenu(BrowserActivity a){BrowserToolsComposeSheet.menu(a);}
  static void showAdBlockSheet(BrowserActivity a){BrowserUtilitySheets.blocker(a);}
  static void showOrientationSheet(BrowserActivity a){BrowserUtilitySheets.orientation(a);}
  static void showLinkMenu(BrowserActivity a,String url){BrowserUtilitySheets.link(a,url,false);}

  static void showLibrary(BrowserActivity a,String key,String title){BrowserLibraryComposeSheets.library(a,key,title);}

  static void showEngineInfo(BrowserActivity a){
    String fpShort=a.fp==null||a.fp.state==null?"待确认":"v"+a.fp.state.revision;
    String[][] sections={
      {"browser","独立 Chromium 引擎","直接内置 Chromium "+CefriumEngine.chromiumVersion()+"（Cefrium "+CefriumEngine.sdkVersion()+"），不依赖手机系统 WebView。默认打开电脑版视口，支持原生双指缩放、顶部下拉刷新、底栏左右滑动秒切标签、横屏/折叠屏自适应与视频全屏自动横屏，并在同源切换时自动去重冗余视口同步。"},
      {"shield","指纹与自检边界","支持 Windows 11 / macOS / Linux 多平台桌面成套画像与原生 CDP 接管 UA、Client Hints、时区、多语言优先级（含 Accept-Language / Intl）与 CPU 核数，配合桌面屏幕尺寸与 pointer/hover 媒体查询对齐、WebGL/WebGPU 拟真与能力上限一致化、Canvas/measureText、Audio/Analyser、Element/Range ClientRects 稳定微扰、空白 iframe 防逃逸、同源/Blob Worker 线程指纹补注、桌面电源/外设隐身、WebRTC 防泄漏与 toString 伪装，并可在指纹设置中生成 16 项实时自检报告；TLS / HTTP2 复用内置原生 Chromium 协议栈，Service Worker、AudioWorklet 与系统字体枚举仍以原生边界为准。"},
      {"globe","网络与隔离范围","每个环境对应独立 CefriumProfile 数据目录与 Cookie，独立绑定应用内线路、HTTP/HTTPS/SOCKS5 代理或系统网络；支持按环境可选开启纯本地广告与追踪拦截及站点白名单；下载（含 Blob 文件）走内核原生网络栈，后台标签按需唤醒并自动 LRU 休眠释放内存。"},
      {"lock","权限与扩展限制","摄像头、麦克风和大致位置按网站逐次授权。Chrome 商店 .crx 扩展暂不支持。"}
    };
    StringBuilder note=new StringBuilder(BrowserActivity.providerVersion()+" · Blink / V8 · 指纹 "+fpShort);
    for(String[] section:sections)note.append("\n\n").append(section[1]).append("\n").append(section[2]);
    PocketGlasmioDialogs.info(a,"独立 Chromium 内核",note.toString());
  }

  static void showSitePermissions(BrowserActivity a){
    BrowserActivity.Tab tab=a.selected;if(tab==null)return;
    CefriumBrowser view=tab.web;long navigation=tab.generation;
    boolean secure=tab.url!=null&&tab.url.startsWith("https://");
    PocketGlasmioDialogs.alert(a,"当前网站权限",(secure?"HTTPS · ":"非 HTTPS · ")+tab.url+
        "\n摄像头、麦克风和大致位置按次确认。重载会停止媒体访问，未提交的网页输入可能丢失。","结束网页并重载",true,()->{
      if(!a.pageNavigationCurrent(tab,view,tab,navigation)){a.message("网页已变化，请重新打开当前网站权限");return;}
      a.exitFullscreenMode();
      if(!a.pageNavigationCurrent(tab,view,tab,navigation))return;
      a.retire(tab);tab.savedNavigation=null;a.showSelected();a.updateChrome();
    });
  }

  static void showExternalLinkConfirm(BrowserActivity a,String url){
    Uri uri;try{uri=Uri.parse(url);}catch(RuntimeException invalid){return;}String scheme=uri.getScheme();
    if(!"mailto".equalsIgnoreCase(scheme)&&!"tel".equalsIgnoreCase(scheme)&&!"sms".equalsIgnoreCase(scheme)){a.message("已阻止此链接类型");return;}
    PocketGlasmioDialogs.alert(a,"打开外部应用？",url,"打开",false,()->{
      try{a.startActivity(new Intent(Intent.ACTION_VIEW,uri).addCategory(Intent.CATEGORY_BROWSABLE));}
      catch(ActivityNotFoundException missing){a.message("没有可以打开此链接的应用");}
    });
  }

  static void showAddressLongPress(BrowserActivity a){
    String currentUrl=a.selected!=null&&a.selected.url!=null?a.selected.url:"";
    String clipRaw=clipboardText(a);
    String clipTarget=null;
    if(!clipRaw.isEmpty()){
      try{
        String normalized=BrowserAddressPolicy.normalizeInput(clipRaw);
        if(!normalized.equals(currentUrl))clipTarget=normalized;
      }catch(IllegalArgumentException ignored){}
    }
    if(clipTarget==null){
      if(!currentUrl.isEmpty()){
        ClipboardManager cm=(ClipboardManager)a.getSystemService(Context.CLIPBOARD_SERVICE);
        if(cm!=null)cm.setPrimaryClip(ClipData.newPlainText("网址",currentUrl));
        a.message("已复制当前网址");
      }
      return;
    }
    BrowserUtilitySheets.link(a,clipTarget,true);
  }

  static void showHomeQuickSheet(BrowserActivity a){BrowserUtilitySheets.home(a);}
  static void showQrResultSheet(BrowserActivity a,QrScanPolicy.Result parsed){
    if(a!=null&&!a.destroyed&&!a.isFinishing()&&parsed!=null&&parsed.kind!=QrScanPolicy.Kind.EMPTY)BrowserUtilitySheets.qr(a,parsed);
  }

  static String clipboardText(Context c){
    try{
      ClipboardManager cm=(ClipboardManager)c.getSystemService(Context.CLIPBOARD_SERVICE);
      if(cm==null||!cm.hasPrimaryClip())return "";
      ClipData clip=cm.getPrimaryClip();
      if(clip==null||clip.getItemCount()==0)return "";
      CharSequence seq=clip.getItemAt(0).coerceToText(c);
      if(seq==null)return "";
      String s=seq.toString().trim();
      return s.length()>2048?"":s;
    }catch(RuntimeException ignored){return "";}
  }
}
