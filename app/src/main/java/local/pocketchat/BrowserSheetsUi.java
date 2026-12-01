package local.pocketchat;

import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.cefrium.CefriumBrowser;
import com.cefrium.CefriumJsDialogType;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/** Native bottom sheets and modals owned by BrowserActivity (tabs, zoom, menu, library, permissions, engine info). */
final class BrowserSheetsUi {
  private BrowserSheetsUi(){}

  static void showJsDialog(BrowserActivity a,CefriumJsDialogType type,String text,String defaultPrompt,CefriumBrowser.JsDialogCallback callback){
    String title=type==CefriumJsDialogType.PROMPT?"网页输入提示":type==CefriumJsDialogType.CONFIRM?"网页确认":"网页提示";
    ReferenceUi.Modal d=new ReferenceUi.Modal(a,title).hideClose();
    if(text!=null&&!text.isEmpty())d.note(text);
    final EditText input=type==CefriumJsDialogType.PROMPT?ReferenceUi.modalInput(d.body,"输入内容",defaultPrompt==null?"":defaultPrompt,""):null;
    final boolean[] answered={false};
    d.setOnDismissListener(ignored->{if(!answered[0]){answered[0]=true;callback.continueDialog(false,"");}});
    if(type==CefriumJsDialogType.ALERT){
      d.buttons("",()->{},"知道了",()->{if(!answered[0]){answered[0]=true;callback.continueDialog(true,"");}d.dismiss();});
    }else{
      d.buttons("取消",()->{if(!answered[0]){answered[0]=true;callback.continueDialog(false,"");}d.dismiss();},
          "确定",()->{if(!answered[0]){answered[0]=true;callback.continueDialog(true,input==null?"":input.getText().toString());}d.dismiss();});
    }
    d.show();
  }

  static void showTabs(BrowserActivity a){
    ReferenceUi.Modal dialog=new ReferenceUi.Modal(a,"网页窗口").asSheet();
    LinearLayout cap=ReferenceUi.capacityBar(a,Profiles.display(a,Profiles.slot(a))+" · 标签容量",a.tabs.size(),BrowserActivity.MAX_TABS);
    LinearLayout.LayoutParams capLp=new LinearLayout.LayoutParams(-1,-2);capLp.bottomMargin=a.dp(10);
    dialog.body.addView(cap,capLp);
    LinearLayout group=ReferenceUi.modalGroup(a);
    List<BrowserActivity.Tab> currentTabs=new ArrayList<>(a.tabs);
    for(int i=0;i<currentTabs.size();i++){
      if(i>0)group.addView(ReferenceUi.modalDivider(a,56));
      BrowserActivity.Tab tab=currentTabs.get(i);boolean active=tab==a.selected;
      LinearLayout row=DesignUi.row(a);row.setGravity(Gravity.CENTER_VERTICAL);
      row.setPadding(a.dp(14),a.dp(11),a.dp(8),a.dp(11));row.setMinimumHeight(a.dp(60));
      row.setBackground(new RippleDrawable(ColorStateList.valueOf(ReferenceUi.tone(0x140067d8,0x2682b3ff)),new ColorDrawable(Color.TRANSPARENT),new ColorDrawable(Color.WHITE)));
      ImageView icon=new ImageView(a);icon.setImageDrawable(new ReferenceUi.IconTileDrawable(a,"browser",32,false,active));
      icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(a.dp(32),a.dp(32));ip.setMarginEnd(a.dp(12));row.addView(icon,ip);
      LinearLayout copy=DesignUi.column(a);
      TextView title=ReferenceUi.crisp(ReferenceUi.workspaceText(a,tab.title.isEmpty()?tab.url:tab.title,15,active?ReferenceUi.brandBlue():ReferenceUi.inkPrimary(),active));
      title.setTypeface(active?ReferenceUi.TYPE_SEMIBOLD:ReferenceUi.TYPE_MEDIUM);
      title.setMaxLines(1);title.setEllipsize(TextUtils.TruncateAt.END);
      copy.addView(title,new LinearLayout.LayoutParams(-1,-2));
      LinearLayout subLine=DesignUi.row(a);subLine.setGravity(Gravity.CENTER_VERTICAL);subLine.setPadding(0,a.dp(3),0,0);
      if(active){
        LinearLayout badge=DesignUi.row(a);badge.setGravity(Gravity.CENTER_VERTICAL);
        badge.setPadding(a.dp(6),a.dp(1),a.dp(6),a.dp(1));
        badge.setBackground(new ReferenceUi.AdaptiveSurface(a,5,0x140067d8,0x246da4ff));
        ImageView dot=new ImageView(a);dot.setImageDrawable(new ReferenceUi.HaloDotDrawable(a,ReferenceUi.brandAccent()));
        dot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams dlp=new LinearLayout.LayoutParams(a.dp(7),a.dp(7));dlp.setMarginEnd(a.dp(4));
        badge.addView(dot,dlp);
        TextView bTxt=ReferenceUi.crisp(ReferenceUi.workspaceText(a,"当前",ReferenceUi.STATUS_SIZE,ReferenceUi.brandBlue(),true));
        bTxt.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
        badge.addView(bTxt,new LinearLayout.LayoutParams(-2,-2));
        LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(-2,-2);bp.setMarginEnd(a.dp(6));
        subLine.addView(badge,bp);
      }
      TextView urlLine=ReferenceUi.tabular(ReferenceUi.workspaceText(a,tab.url,ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false));
      urlLine.setMaxLines(1);urlLine.setEllipsize(TextUtils.TruncateAt.END);
      subLine.addView(urlLine,new LinearLayout.LayoutParams(0,-2,1));
      copy.addView(subLine,new LinearLayout.LayoutParams(-1,-2));
      row.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
      Button closeTabBtn=ReferenceUi.iconButton(a,"close","关闭标签页 "+tab.url,()->{ReferenceUi.hapticTick(dialog.root);dialog.dismiss();a.closeTab(tab);});
      int closeInset=a.dp(9);
      closeTabBtn.setBackground(new RippleDrawable(ColorStateList.valueOf(ReferenceUi.tone(0x14111827,0x24ffffff)),
          new InsetDrawable(new ReferenceUi.AdaptiveSurface(a,999,0x10111827,0x1affffff),closeInset,closeInset,closeInset,closeInset),
          new InsetDrawable(new ReferenceUi.AdaptiveSurface(a,999,Color.WHITE,Color.WHITE),closeInset,closeInset,closeInset,closeInset)));
      row.addView(closeTabBtn,new LinearLayout.LayoutParams(a.dp(44),a.dp(44)));
      row.setClickable(true);row.setFocusable(true);row.setSelected(active);
      row.setOnClickListener(v->{ReferenceUi.hapticClick(v);dialog.dismiss();if(a.tabs.contains(tab))a.select(tab);});
      group.addView(row,new LinearLayout.LayoutParams(-1,-2));
    }
    dialog.body.addView(group,new LinearLayout.LayoutParams(-1,-2));
    dialog.buttons("返回",dialog::dismiss,"新标签页",()->{dialog.dismiss();a.newTab(BrowserPreferences.home(a));a.focusAddress();});
    dialog.show();
  }

  static ReferenceUi.Modal showZoomSheet(BrowserActivity a,ReferenceUi.Modal previous,Runnable onDismissed){
    if(a.destroyed||a.isFinishing())return null;
    if(previous!=null&&previous.isShowing())previous.dismiss();
    boolean desktop=a.selected==null||a.selected.desktop;
    ReferenceUi.Modal d=new ReferenceUi.Modal(a,"网页缩放").asSheet();
    d.setOnDismissListener(ignored->onDismissed.run());
    TextView sub=ReferenceUi.workspaceText(a,Profiles.display(a,Profiles.slot(a))+" · "+BrowserDisplay.label(desktop)+" · 调整后立即生效",ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false);
    sub.setPadding(0,0,0,a.dp(12));
    d.body.addView(sub,new LinearLayout.LayoutParams(-1,-2));

    LinearLayout card=ReferenceUi.modalGroup(a);
    card.setPadding(a.dp(14),a.dp(14),a.dp(14),a.dp(14));
    LinearLayout stepper=DesignUi.row(a);
    stepper.setGravity(Gravity.CENTER_VERTICAL);
    TextView amount=ReferenceUi.tabular(ReferenceUi.text(a,"",24,ReferenceUi.inkPrimary(),true));
    amount.setGravity(Gravity.CENTER);
    final Button[] minusRef={null},plusRef={null};
    final float[] presets={0.75f,1.00f,1.25f,1.50f,1.75f,2.00f};
    final Button[] presetBtns=new Button[presets.length];
    Runnable refresh=()->{
      int pct=a.zoomPercent();
      float curZoom=a.viewport.pageZoom;
      amount.setText(pct+"%");
      if(minusRef[0]!=null){boolean ok=curZoom>BrowserPreferences.ZOOM_MIN+0.001f;minusRef[0].setEnabled(ok);minusRef[0].setAlpha(ok?1f:.38f);}
      if(plusRef[0]!=null){boolean ok=curZoom<BrowserPreferences.ZOOM_MAX-0.001f;plusRef[0].setEnabled(ok);plusRef[0].setAlpha(ok?1f:.38f);}
      for(int i=0;i<presets.length;i++){
        Button pb=presetBtns[i];if(pb==null)continue;
        boolean active=Math.abs(curZoom-presets[i])<0.025f;
        pb.setTextColor(active?Color.WHITE:ReferenceUi.inkPrimary());
        pb.setBackground(DesignUi.surface(a,active?ReferenceUi.brandBlue():ReferenceUi.recessedBg(),12,Color.TRANSPARENT));
      }
    };
    Button minus=DesignUi.button(a,"−",false,()->{ReferenceUi.hapticTick(d.root);a.setPageZoom(a.viewport.pageZoom-0.10f);refresh.run();});
    minus.setTextSize(20);minus.setContentDescription("缩小网页");minusRef[0]=minus;
    stepper.addView(minus,new LinearLayout.LayoutParams(a.dp(56),a.dp(48)));
    stepper.addView(amount,new LinearLayout.LayoutParams(0,a.dp(48),1));
    Button plus=DesignUi.button(a,"+",false,()->{ReferenceUi.hapticTick(d.root);a.setPageZoom(a.viewport.pageZoom+0.10f);refresh.run();});
    plus.setTextSize(20);plus.setContentDescription("放大网页");plusRef[0]=plus;
    stepper.addView(plus,new LinearLayout.LayoutParams(a.dp(56),a.dp(48)));
    card.addView(stepper,new LinearLayout.LayoutParams(-1,-2));

    LinearLayout presetRow=DesignUi.row(a);
    presetRow.setPadding(0,a.dp(12),0,0);
    for(int i=0;i<presets.length;i++){
      final float val=presets[i];
      String lbl=Math.round(val*100)+"%";
      Button pb=DesignUi.button(a,lbl,false,()->{ReferenceUi.hapticClick(d.root);a.setPageZoom(val);refresh.run();});
      pb.setTextSize(12);pb.setMinHeight(a.dp(36));pb.setMinimumHeight(a.dp(36));
      pb.setPadding(a.dp(2),a.dp(4),a.dp(2),a.dp(4));
      presetBtns[i]=pb;
      LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,a.dp(36),1);
      if(i>0)lp.setMarginStart(a.dp(6));
      presetRow.addView(pb,lp);
    }
    card.addView(presetRow,new LinearLayout.LayoutParams(-1,-2));
    d.body.addView(card,new LinearLayout.LayoutParams(-1,-2));
    ReferenceUi.modalFooterNote(d.body,"支持 50%–250% 缩放，自动记住当前环境设置且不重新加载网页；页面内仍可双指缩放。");
    d.buttons("恢复 100%",()->{ReferenceUi.hapticClick(d.root);a.setPageZoom(BrowserPreferences.ZOOM_DEFAULT);refresh.run();},"完成",d::dismiss);
    refresh.run();
    d.show();
    if(d.getWindow()!=null){
      d.getWindow().setDimAmount(AppAppearance.dark()?.20f:.08f);
      if(Build.VERSION.SDK_INT>=31){
        d.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND);
        d.getWindow().setBackgroundBlurRadius(0);
      }
    }
    return d;
  }

  static void showMenu(BrowserActivity a){
    ReferenceUi.Modal dialog=new ReferenceUi.Modal(a,"浏览器菜单").asSheet();
    TextView envCaption=ReferenceUi.workspaceText(a,"当前环境："+Profiles.display(a,Profiles.slot(a)),ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false);
    envCaption.setPadding(0,0,0,a.dp(12));dialog.body.addView(envCaption,new LinearLayout.LayoutParams(-1,-2));
    ReferenceUi.modalSection(dialog.body,"当前环境");
    a.action(dialog,"此环境的网络设置",a::openNetworkSettings);
    a.action(dialog,BrowserSettingsUi.TITLE,()->BrowserSettingsUi.show(a));
    if(a.selected!=null){
      a.action(dialog,a.selected.desktop?"当前为电脑版 · 切换手机版":"当前为手机版 · 切换电脑版",
          ()->a.requestFingerprintDesktop(!a.selected.desktop));
    }
    a.action(dialog,"网页缩放 · "+a.zoomPercent()+"%",a::showZoomSheet);
    a.action(dialog,"Chromium 指纹配置与当前网页自测",a::showFingerprintSettings);
    a.action(dialog,"内核信息",a::engineInfo);
    ReferenceUi.modalSection(dialog.body,"浏览与工作区");
    a.action(dialog,"收藏夹",()->a.showLibrary("bookmarks","收藏夹"));
    a.action(dialog,"浏览历史",()->a.showLibrary("history","浏览历史"));
    a.action(dialog,"下载文件",a.files::showDownloads);
    a.action(dialog,"下载中心",()->a.startActivity(new Intent(a,DownloadCenterActivity.class)
      .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)));
    a.action(dialog,"环境管理",a::showEnvironments);
    a.action(dialog,"设置",()->a.openWorkspace("settings"));
    a.action(dialog,"设为系统默认浏览器",a::defaultBrowser);
    a.action(dialog,"关闭浏览器",a::confirmCloseBrowser);
    dialog.show();
  }

  static void showLinkMenu(BrowserActivity a,String url){
    ReferenceUi.Modal dialog=new ReferenceUi.Modal(a,"链接").asSheet();
    boolean secure=url!=null&&url.startsWith("https://"),plainHttp=url!=null&&url.startsWith("http://");
    LinearLayout urlCard=ReferenceUi.modalGroup(a);urlCard.setPadding(a.dp(14),a.dp(12),a.dp(14),a.dp(12));
    LinearLayout head=DesignUi.row(a);head.setGravity(Gravity.CENTER_VERTICAL);head.setPadding(a.dp(2),0,a.dp(2),a.dp(8));
    TextView cap=ReferenceUi.crisp(ReferenceUi.workspaceText(a,"目标链接",ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),true));
    cap.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
    head.addView(cap,new LinearLayout.LayoutParams(0,-2,1));
    if(secure||plainHttp)head.addView(ReferenceUi.microTag(a,secure?"HTTPS":"HTTP",secure?1:-1),new LinearLayout.LayoutParams(-2,-2));
    urlCard.addView(head,new LinearLayout.LayoutParams(-1,-2));
    LinearLayout well=DesignUi.column(a);well.setBackground(new ReferenceUi.RecessedBoxDrawable(a,12f));
    well.setPadding(a.dp(12),a.dp(10),a.dp(12),a.dp(10));
    TextView link=ReferenceUi.mono(ReferenceUi.workspaceText(a,url,ReferenceUi.SECONDARY_SIZE,ReferenceUi.inkPrimary(),false));
    link.setMaxLines(3);link.setEllipsize(TextUtils.TruncateAt.END);link.setTextIsSelectable(true);
    well.addView(link,new LinearLayout.LayoutParams(-1,-2));
    urlCard.addView(well,new LinearLayout.LayoutParams(-1,-2));
    dialog.body.addView(urlCard,new LinearLayout.LayoutParams(-1,-2));
    a.action(dialog,"在新标签页打开",()->a.newTab(url));
    a.action(dialog,"在当前标签页打开",()->a.go(url));
    a.action(dialog,"复制链接",()->{ReferenceUi.hapticConfirm(dialog.root);((ClipboardManager)a.getSystemService(Context.CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("链接",url));});
    dialog.show();
  }

  static void showLibrary(BrowserActivity a,String key,String title){
    JSONArray rows=a.library.list(key);boolean history="history".equals(key);
    ReferenceUi.Modal dialog=new ReferenceUi.Modal(a,title).asSheet();
    if(rows.length()==0){
      dialog.body.addView(ReferenceUi.modalEmpty(a,history?"book":"star","暂无记录",
          history?"访问网页后会按时间记录在此处。":"在网页工具中点击“收藏此页”即可添加到收藏夹。"),new LinearLayout.LayoutParams(-1,-2));
    }else{
      TextView count=ReferenceUi.tabular(ReferenceUi.workspaceText(a,rows.length()+(history?" 条浏览历史":" 条网页收藏"),ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false));
      count.setPadding(0,0,0,a.dp(12));
      dialog.body.addView(count,new LinearLayout.LayoutParams(-1,-2));
      LinearLayout group=ReferenceUi.modalGroup(a);
      for(int i=0;i<rows.length();i++){
        if(i>0)group.addView(ReferenceUi.modalDivider(a,56));
        JSONObject row=rows.optJSONObject(i);String targetUrl=row.optString("url");
        LinearLayout item=DesignUi.row(a);item.setGravity(Gravity.CENTER_VERTICAL);
        item.setPadding(a.dp(16),a.dp(11),a.dp(14),a.dp(11));item.setMinimumHeight(a.dp(58));
        item.setBackground(new RippleDrawable(ColorStateList.valueOf(ReferenceUi.tone(0x140067d8,0x2682b3ff)),new ColorDrawable(Color.TRANSPARENT),new ColorDrawable(Color.WHITE)));
        ImageView icon=new ImageView(a);icon.setImageDrawable(new ReferenceUi.IconTileDrawable(a,history?"globe":"star",28,false,false));
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(a.dp(28),a.dp(28));ip.setMarginEnd(a.dp(12));item.addView(icon,ip);
        LinearLayout copy=DesignUi.column(a);
        TextView name=ReferenceUi.crisp(ReferenceUi.workspaceText(a,row.optString("title"),15,ReferenceUi.inkPrimary(),true));
        name.setTypeface(ReferenceUi.TYPE_MEDIUM);name.setMaxLines(1);name.setEllipsize(TextUtils.TruncateAt.END);copy.addView(name);
        TextView urlText=ReferenceUi.tabular(ReferenceUi.workspaceText(a,targetUrl,ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false));urlText.setMaxLines(1);urlText.setEllipsize(TextUtils.TruncateAt.END);urlText.setPadding(0,a.dp(3),0,0);copy.addView(urlText);
        item.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
        ImageView arrow=new ImageView(a);arrow.setImageDrawable(new Ui.Icon("chevron-right",ReferenceUi.chevronInk()));
        arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams ap=new LinearLayout.LayoutParams(a.dp(14),a.dp(14));ap.setMarginStart(a.dp(8));item.addView(arrow,ap);
        item.setClickable(true);item.setFocusable(true);
        item.setOnClickListener(v->{ReferenceUi.hapticClick(v);dialog.dismiss();a.go(targetUrl);});
        group.addView(item,new LinearLayout.LayoutParams(-1,-2));
      }
      dialog.body.addView(group,new LinearLayout.LayoutParams(-1,-2));
      if(history){
        LinearLayout clearCard=ReferenceUi.modalActionCard(a);
        ReferenceUi.modalRowAction(clearCard,"trash","清空浏览历史",true,()->{
          dialog.dismiss();
          ReferenceUi.Modal confirm=new ReferenceUi.Modal(a,"清空浏览历史？").hideClose();
          confirm.body.addView(ReferenceUi.modalImpactPair(a,"将清空全部浏览历史","此环境保存的访问网址记录将被永久清除。","网站登录状态会安全保留","已登录的网站会话、Cookie 与收藏夹不受影响。"),new LinearLayout.LayoutParams(-1,-2));
          confirm.buttons("取消",confirm::dismiss,"清空",()->{confirm.dismiss();a.library.clearHistory();});
          confirm.show();
        });
        LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-1,-2);cp.topMargin=a.dp(10);
        dialog.body.addView(clearCard,cp);
      }
    }
    dialog.buttons("关闭",dialog::dismiss,"",()->{});dialog.show();
  }

  static void showEngineInfo(BrowserActivity a){
    String fpShort=a.fp==null||a.fp.state==null?"待确认":"v"+a.fp.state.revision;
    ReferenceUi.Modal d=new ReferenceUi.Modal(a,"独立 Chromium 内核");
    LinearLayout spec=ReferenceUi.modalGroup(a);
    LinearLayout strip=ReferenceUi.specStrip(a,new String[][]{{"引擎","Blink / V8"},{"隔离","独立 Profile"},{"指纹版本",fpShort}});
    LinearLayout.LayoutParams stp=new LinearLayout.LayoutParams(-1,-2);stp.setMargins(a.dp(12),a.dp(12),a.dp(12),a.dp(2));
    spec.addView(strip,stp);
    ReferenceUi.modalFieldRow(spec,"内置内核",BrowserActivity.providerVersion(),true);
    d.body.addView(spec,new LinearLayout.LayoutParams(-1,-2));
    ReferenceUi.modalSection(d.body,"说明与边界");
    LinearLayout notes=ReferenceUi.modalGroup(a);
    String[][] sections={
      {"browser","独立 Chromium 引擎","直接内置 Chromium "+CefriumEngine.chromiumVersion()+"（Cefrium "+CefriumEngine.sdkVersion()+"），不依赖手机系统 WebView。默认打开电脑版视口，支持原生双指缩放。"},
      {"shield","指纹与自检边界","原生桌面 UA / Client Hints、文档起始脚本注册与 WebRTC 禁用非代理 UDP 独立生效；Worker、OffscreenCanvas、字体、时区、硬件与 TLS 仍不宣称完整伪装。"},
      {"globe","网络与隔离范围","每个环境对应独立 CefriumProfile 数据目录与 Cookie，独立绑定应用内线路、HTTP/HTTPS/SOCKS5 代理或系统网络；下载（含 Blob 文件）走内核原生网络栈。"},
      {"lock","权限与扩展限制","摄像头、麦克风和大致位置按网站逐次授权。Chrome 商店 .crx 扩展暂不支持。"}
    };
    for(String[] s:sections)ReferenceUi.modalTopicItem(notes,s[0],s[1],s[2]);
    d.body.addView(notes,new LinearLayout.LayoutParams(-1,-2));
    d.buttons("关闭",d::dismiss,"",()->{});d.show();
  }

  static void showSitePermissions(BrowserActivity a){
    BrowserActivity.Tab tab=a.selected;if(tab==null)return;
    CefriumBrowser view=tab.web;long navigation=tab.generation;
    boolean secure=tab.url!=null&&tab.url.startsWith("https://");
    ReferenceUi.Modal d=new ReferenceUi.Modal(a,"当前网站权限");
    LinearLayout siteCard=ReferenceUi.modalGroup(a);
    LinearLayout urlBlock=DesignUi.column(a);urlBlock.setTag("horology.spec");
    urlBlock.setPadding(a.dp(12),a.dp(12),a.dp(12),a.dp(4));
    LinearLayout urlHead=DesignUi.row(a);urlHead.setGravity(Gravity.CENTER_VERTICAL);urlHead.setPadding(a.dp(4),0,a.dp(4),a.dp(8));
    TextView urlKey=ReferenceUi.crisp(ReferenceUi.workspaceText(a,"当前网址",ReferenceUi.ACTION_SIZE,ReferenceUi.specKeyInk(),false));
    urlKey.setTypeface(ReferenceUi.TYPE_REGULAR);
    urlHead.addView(urlKey,new LinearLayout.LayoutParams(0,-2,1));
    urlHead.addView(ReferenceUi.microTag(a,secure?"HTTPS":"HTTP",secure?1:-1),new LinearLayout.LayoutParams(-2,-2));
    urlBlock.addView(urlHead,new LinearLayout.LayoutParams(-1,-2));
    LinearLayout urlWell=DesignUi.column(a);urlWell.setBackground(new ReferenceUi.RecessedBoxDrawable(a,12f));
    urlWell.setPadding(a.dp(12),a.dp(9),a.dp(12),a.dp(9));
    TextView urlVal=ReferenceUi.mono(ReferenceUi.workspaceText(a,tab.url,ReferenceUi.SECONDARY_SIZE,ReferenceUi.inkPrimary(),false));
    urlVal.setTextIsSelectable(true);
    urlWell.addView(urlVal,new LinearLayout.LayoutParams(-1,-2));
    urlBlock.addView(urlWell,new LinearLayout.LayoutParams(-1,-2));
    siteCard.addView(urlBlock,new LinearLayout.LayoutParams(-1,-2));
    LinearLayout posture=ReferenceUi.permissionPostureStrip(a,new String[][]{{"摄像头","按次确认"},{"麦克风","按次确认"},{"大致位置","按次确认"}});
    LinearLayout.LayoutParams pp=new LinearLayout.LayoutParams(-1,-2);pp.setMargins(a.dp(12),a.dp(4),a.dp(12),a.dp(2));
    siteCard.addView(posture,pp);
    LinearLayout policyRow=ReferenceUi.modalFieldRow(siteCard,"授权策略","摄像头、麦克风和大致位置在网站请求时逐次确认；系统授权不等于自动允许网站。",false);
    if(policyRow.getChildCount()>1&&policyRow.getChildAt(1) instanceof TextView){
      TextView pv=(TextView)policyRow.getChildAt(1);
      pv.setTextColor(ReferenceUi.secondaryInk());pv.setTypeface(ReferenceUi.TYPE_REGULAR);
      pv.setTextSize(TypedValue.COMPLEX_UNIT_SP,13f);ReferenceUi.prose(pv);
    }
    d.body.addView(siteCard,new LinearLayout.LayoutParams(-1,-2));
    LinearLayout warn=ReferenceUi.modalWarning(a,"info","结束网页会丢失未提交输入","结束当前网页可停止此页已开始的媒体访问；未提交的网页输入可能丢失。");
    LinearLayout.LayoutParams wp=new LinearLayout.LayoutParams(-1,-2);wp.topMargin=a.dp(10);
    d.body.addView(warn,wp);
    d.buttons("返回",d::dismiss,"结束网页并重载",()->{
      d.dismiss();
      if(!a.pageNavigationCurrent(tab,view,tab,navigation)){a.message("网页已变化，请重新打开当前网站权限");return;}
      a.exitFullscreenMode();
      if(!a.pageNavigationCurrent(tab,view,tab,navigation))return;
      a.retire(tab);tab.savedNavigation=null;a.showSelected();a.updateChrome();
    });
    d.show();
  }

  static void showExternalLinkConfirm(BrowserActivity a,String url){
    Uri uri;try{uri=Uri.parse(url);}catch(RuntimeException invalid){return;}String scheme=uri.getScheme();
    if(!"mailto".equalsIgnoreCase(scheme)&&!"tel".equalsIgnoreCase(scheme)&&!"sms".equalsIgnoreCase(scheme)){a.message("已阻止此链接类型");return;}
    ReferenceUi.Modal d=new ReferenceUi.Modal(a,"打开外部应用？").hideClose();
    LinearLayout card=ReferenceUi.modalGroup(a);card.setPadding(a.dp(14),a.dp(12),a.dp(14),a.dp(12));
    LinearLayout head=DesignUi.row(a);head.setGravity(Gravity.CENTER_VERTICAL);head.setPadding(a.dp(2),0,a.dp(2),a.dp(8));
    TextView lbl=ReferenceUi.crisp(ReferenceUi.workspaceText(a,"目标链接",ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),true));
    lbl.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
    head.addView(lbl,new LinearLayout.LayoutParams(0,-2,1));
    head.addView(ReferenceUi.microTag(a,scheme.toUpperCase(Locale.ROOT),2),new LinearLayout.LayoutParams(-2,-2));
    card.addView(head,new LinearLayout.LayoutParams(-1,-2));
    LinearLayout well=DesignUi.column(a);well.setBackground(new ReferenceUi.RecessedBoxDrawable(a,12f));
    well.setPadding(a.dp(12),a.dp(10),a.dp(12),a.dp(10));
    TextView target=ReferenceUi.mono(ReferenceUi.workspaceText(a,url,ReferenceUi.ACTION_SIZE,ReferenceUi.inkPrimary(),false));
    target.setTextIsSelectable(true);
    well.addView(target,new LinearLayout.LayoutParams(-1,-2));
    card.addView(well,new LinearLayout.LayoutParams(-1,-2));
    d.body.addView(card,new LinearLayout.LayoutParams(-1,-2));
    ReferenceUi.modalFooterNote(d.body,"将交给手机中对应的外部应用处理此链接。");
    d.buttons("取消",d::dismiss,"打开",()->{d.dismiss();try{a.startActivity(new Intent(Intent.ACTION_VIEW,uri).addCategory(Intent.CATEGORY_BROWSABLE));}catch(ActivityNotFoundException missing){a.message("没有可以打开此链接的应用");}});
    d.show();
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
    final String goTarget=clipTarget;
    ReferenceUi.Modal d=new ReferenceUi.Modal(a,"地址栏快捷操作").asSheet();
    String preview=goTarget.startsWith("https://")?goTarget.substring(8):goTarget;
    if(preview.length()>42)preview=preview.substring(0,42)+"…";
    a.action(d,"粘贴并前往 · "+preview,()->a.go(goTarget));
    if(!currentUrl.isEmpty()){
      a.action(d,"复制当前网址",()->{
        ClipboardManager cm=(ClipboardManager)a.getSystemService(Context.CLIPBOARD_SERVICE);
        if(cm!=null)cm.setPrimaryClip(ClipData.newPlainText("网址",currentUrl));
        a.message("已复制当前网址");
      });
    }
    a.action(d,"打开网页窗口（"+a.tabs.size()+"/"+BrowserActivity.MAX_TABS+"）",a::showTabs);
    d.show();
  }

  static void addQuickAddressChips(BrowserActivity a,LinearLayout parent,String currentUrl,java.util.function.Consumer<String> onSelect){
    java.util.LinkedHashMap<String,String> chips=new java.util.LinkedHashMap<>();
    String clipRaw=clipboardText(a);
    String pasteTarget=null;
    if(!clipRaw.isEmpty()){
      try{
        String normalized=BrowserAddressPolicy.normalizeInput(clipRaw);
        if(!normalized.equals(currentUrl))pasteTarget=normalized;
      }catch(IllegalArgumentException ignored){}
    }
    if(a.library!=null){
      java.util.HashSet<String> seenLabels=new java.util.HashSet<>();
      JSONArray bm=a.library.list("bookmarks");
      for(int i=0;i<bm.length()&&chips.size()<4;i++){
        JSONObject row=bm.optJSONObject(i);if(row==null)continue;
        String u=row.optString("url");
        if(u.isEmpty()||u.equals(currentUrl)||chips.containsKey(u))continue;
        String lbl=shortLabel(row.optString("title"),u);
        seenLabels.add(lbl.toLowerCase(java.util.Locale.ROOT));
        chips.put(u,"★ "+lbl);
      }
      JSONArray hist=a.library.list("history");
      for(int i=0;i<hist.length()&&chips.size()<7;i++){
        JSONObject row=hist.optJSONObject(i);if(row==null)continue;
        String u=row.optString("url");
        if(u.isEmpty()||u.equals(currentUrl)||chips.containsKey(u))continue;
        String lbl=shortLabel("",u);
        if(!seenLabels.add(lbl.toLowerCase(java.util.Locale.ROOT)))continue;
        chips.put(u,lbl);
      }
    }
    if(pasteTarget==null&&chips.isEmpty())return;
    android.widget.HorizontalScrollView hsv=new android.widget.HorizontalScrollView(a);
    hsv.setHorizontalScrollBarEnabled(false);
    LinearLayout row=DesignUi.row(a);
    row.setPadding(0,a.dp(8),0,a.dp(2));
    if(pasteTarget!=null){
      final String target=pasteTarget;
      row.addView(quickChip(a,"粘贴并前往",true,()->onSelect.accept(target)));
    }
    for(java.util.Map.Entry<String,String> entry:chips.entrySet()){
      final String target=entry.getKey();
      row.addView(quickChip(a,entry.getValue(),false,()->onSelect.accept(target)));
    }
    hsv.addView(row);
    parent.addView(hsv,new LinearLayout.LayoutParams(-1,-2));
  }

  private static TextView quickChip(BrowserActivity a,String label,boolean accent,Runnable onClick){
    TextView chip=ReferenceUi.crisp(ReferenceUi.workspaceText(a,label,12,accent?ReferenceUi.brandBlue():ReferenceUi.inkPrimary(),accent));
    chip.setSingleLine(true);chip.setMaxLines(1);chip.setEllipsize(TextUtils.TruncateAt.END);
    chip.setMaxWidth(a.dp(160));
    chip.setPadding(a.dp(10),a.dp(6),a.dp(10),a.dp(6));
    chip.setBackground(new ReferenceUi.AdaptiveSurface(a,14,accent?0x160067d8:0x10111827,accent?0x266da4ff:0x1cffffff));
    chip.setClickable(true);chip.setFocusable(true);
    chip.setOnClickListener(v->{ReferenceUi.hapticClick(v);onClick.run();});
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);
    lp.setMarginEnd(a.dp(6));
    chip.setLayoutParams(lp);
    return chip;
  }

  private static String shortLabel(String title,String url){
    String candidate=title==null?"":title.trim();
    if(candidate.isEmpty()){
      try{Uri u=Uri.parse(url);if(u!=null&&u.getHost()!=null)candidate=u.getHost().replaceFirst("^www\\.","");}
      catch(RuntimeException ignored){}
    }
    if(candidate.isEmpty())candidate=url;
    return candidate.length()>18?candidate.substring(0,18)+"…":candidate;
  }

  private static String clipboardText(Context c){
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
