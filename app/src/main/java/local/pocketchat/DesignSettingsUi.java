package local.pocketchat;

import android.app.*;
import android.content.Context;
import android.widget.*;
import org.json.*;
import java.util.*;

/** App-wide settings live here; profile options belong to the environment editor. */
final class DesignSettingsUi {
  static void render(Activity a,LinearLayout box,Runnable refresh){
    renderIdentityHero(a,box,refresh);
    SettingsWorkspaceStyle.section(box,"启动与外观","");
    LinearLayout appearance=SettingsWorkspaceStyle.group(a);box.addView(appearance);
    int defaultSlot=AppSettings.defaultSlot(a);
    group(a,appearance,"默认环境与启动入口","默认："+(defaultSlot<0?"暂不可用":Profiles.display(a,defaultSlot)),"window",()->defaultEntry(a,refresh));
    group(a,appearance,"白天与黑夜","网页深色同步 · 品牌启动页","appearance",()->appearance(a,refresh));
    group(a,appearance,"应用锁与隐私防窥",AppLockManager.settingsSummary(a),"shield",()->AppLockManager.showSettingsSheet(a,refresh));
    SettingsWorkspaceStyle.section(box,"当前环境","仅当前环境");
    LinearLayout environment=SettingsWorkspaceStyle.group(a);box.addView(environment);
    EnvironmentSpec.Identity target=BrowserSettingsUi.workspaceIdentity(a);
    String browserDetail="环境暂不可用";
    if(target!=null){
      Context profile=Profiles.context(a,target.slot);
      browserDetail=Profiles.display(a,target.slot)+" · 主页 "+BrowserPreferences.homeLabel(profile);
    }
    group(a,environment,BrowserSettingsUi.TITLE,browserDetail,"browser",()->BrowserSettingsUi.openWorkspace(a,target,refresh));
    SettingsWorkspaceStyle.section(box,"下载与通知","");
    LinearLayout background=SettingsWorkspaceStyle.group(a);box.addView(background);
    group(a,background,"下载完成提醒",AppSettings.backgroundCompletionNotice(a)?"离开应用后提醒下载完成":"已关闭","bell",()->completionReminders(a,refresh));
    group(a,background,"通知与电池设置","下载提醒与代理连接","battery",()->FeatureDialogs.backgroundSettings(a));
    SettingsWorkspaceStyle.section(box,"配置备份","");
    LinearLayout backup=SettingsWorkspaceStyle.group(a);box.addView(backup);
    group(a,backup,"环境配置备份","密码加密模板与偏好 · 恢复为新环境","backup",()->a.startActivity(new android.content.Intent(a,EnvironmentConfigBackupActivity.class)));
    SettingsWorkspaceStyle.section(box,"帮助与应用","");
    LinearLayout help=SettingsWorkspaceStyle.group(a);box.addView(help);
    group(a,help,"问题与建议","提交反馈 · 查看处理进度","feedback",()->FeedbackUi.open(a));
    group(a,help,"导出诊断报告","已脱敏系统与线路诊断 · 一键复制或分享","activity",()->DiagnosticReport.show(a));
    group(a,help,"应用更新",AppUpdateManager.settingsSummary(a),"download",()->AppUpdates.open(a));
    group(a,help,"关于与使用帮助","版本与使用说明","info",()->about(a));
    group(a,help,"功能支持范围","查看支持的功能","shield",()->capabilities(a));
  }
  private static void renderIdentityHero(Activity a,LinearLayout box,Runnable refresh){
    LinearLayout hero=DesignUi.column(a);
    hero.setPadding(DesignUi.dp(a,16),DesignUi.dp(a,15),DesignUi.dp(a,16),DesignUi.dp(a,15));
    hero.setBackground(new ReferenceSurfaces.CardSurfaceDrawable(a,22f));

    // Top clickable brand identity strip
    LinearLayout head=DesignUi.row(a);
    head.setGravity(android.view.Gravity.CENTER_VERTICAL);
    head.setBackground(new android.graphics.drawable.RippleDrawable(
        android.content.res.ColorStateList.valueOf(ReferenceUi.tone(0x10111827,0x1cffffff)),null,
        new ReferenceSurfaces.AdaptiveSurface(a,14,android.graphics.Color.WHITE,android.graphics.Color.WHITE)));
    ImageView mark=new ImageView(a);
    mark.setImageDrawable(new ReferenceSurfaces.IconTileDrawable(a,"brand",44,false,true));
    mark.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    head.addView(mark,new LinearLayout.LayoutParams(DesignUi.dp(a,44),DesignUi.dp(a,44)));

    LinearLayout copy=DesignUi.column(a);copy.setPadding(DesignUi.dp(a,13),0,DesignUi.dp(a,8),0);
    TextView name=ReferenceUi.heroTitle(a,"元婴期院士");
    copy.addView(name);
    String rawVer=CefriumEngine.chromiumVersion();
    String major=rawVer!=null&&rawVer.contains(".")?rawVer.substring(0,rawVer.indexOf('.')):"158";
    TextView meta=ReferenceUi.tabular(ReferenceUi.crisp(ReferenceUi.workspaceText(a,"内置 Chromium "+major+" · 多环境独立隔离",ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false)));
    meta.setPadding(0,DesignUi.dp(a,4),0,0);
    copy.addView(meta);
    head.addView(copy,new LinearLayout.LayoutParams(0,-2,1));

    TextView verTag=ReferenceUi.mono(ReferenceUi.microTag(a,"v"+AppVersion.name(a),0));
    LinearLayout.LayoutParams vtLp=new LinearLayout.LayoutParams(-2,-2);vtLp.setMarginEnd(DesignUi.dp(a,6));
    head.addView(verTag,vtLp);

    ImageView chev=new ImageView(a);
    chev.setImageDrawable(new Ui.Icon("chevron-right",ReferenceUi.chevronInk()));
    chev.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    head.addView(chev,new LinearLayout.LayoutParams(DesignUi.dp(a,14),DesignUi.dp(a,14)));
    head.setClickable(true);head.setFocusable(true);
    head.setContentDescription("元婴期院士，版本 "+AppVersion.name(a)+"，查看关于与使用帮助");
    ReferenceUi.attachPressScale(head,0.985f);
    head.setOnClickListener(v->{ReferenceUi.hapticTick(v);about(a);});
    hero.addView(head,new LinearLayout.LayoutParams(-1,-2));

    // Hairline separator inset cleanly inside card
    android.view.View sep=new android.view.View(a);
    sep.setBackgroundColor(ReferenceUi.dividerColor());
    sep.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    LinearLayout.LayoutParams sepLp=new LinearLayout.LayoutParams(-1,Math.max(1,Math.round(ReferenceUi.dpF(a,0.55f))));
    sepLp.topMargin=DesignUi.dp(a,13);sepLp.bottomMargin=DesignUi.dp(a,11);
    sepLp.setMarginStart(DesignUi.dp(a,2));sepLp.setMarginEnd(DesignUi.dp(a,2));
    hero.addView(sep,sepLp);

    // Embedded 1-tap Appearance Segmented Switcher with smooth spring-gliding thumb
    FrameLayout trackStage=new FrameLayout(a);
    trackStage.setPadding(DesignUi.dp(a,4),DesignUi.dp(a,4),DesignUi.dp(a,4),DesignUi.dp(a,4));
    trackStage.setBackground(new ReferenceSurfaces.SegmentedTrackDrawable(a));
    android.view.View thumb=new android.view.View(a);
    thumb.setBackground(new ReferenceSurfaces.SegmentedThumbDrawable(a));
    thumb.setVisibility(android.view.View.INVISIBLE);
    thumb.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    trackStage.addView(thumb,new FrameLayout.LayoutParams(0,0));

    LinearLayout track=DesignUi.row(a);
    track.setBackgroundColor(android.graphics.Color.TRANSPARENT);
    String activeMode=AppAppearance.mode();
    String[] shortLabels={"跟随系统","白天","黑夜"};
    int activeIdx=0;
    for(int i=0;i<AppAppearance.MODES.length;i++){
      final String modeKey=AppAppearance.MODES[i];
      boolean on=modeKey.equals(activeMode);
      if(on)activeIdx=i;
      Button seg=DesignUi.button(a,shortLabels[i],false,()->{
        ReferenceUi.hapticTick(hero);
        AppAppearance.choose(a,modeKey);
        if(refresh!=null)refresh.run();
      });
      seg.setAllCaps(false);
      seg.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,13f);
      seg.setTypeface(on?ReferenceUi.TYPE_SEMIBOLD:ReferenceUi.TYPE_MEDIUM);
      seg.setTextColor(on?ReferenceUi.inkPrimary():ReferenceUi.secondaryInk());
      seg.setSingleLine(true);
      seg.setMinHeight(DesignUi.dp(a,36));seg.setMinimumHeight(DesignUi.dp(a,36));
      seg.setPadding(DesignUi.dp(a,8),DesignUi.dp(a,6),DesignUi.dp(a,8),DesignUi.dp(a,6));
      seg.setBackground(new android.graphics.drawable.RippleDrawable(
          android.content.res.ColorStateList.valueOf(ReferenceUi.tone(0x10111827,0x1cffffff)),
          new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT),
          new ReferenceSurfaces.AdaptiveSurface(a,11,android.graphics.Color.WHITE,android.graphics.Color.WHITE)));
      seg.setSelected(on);
      seg.setContentDescription("外观模式："+AppAppearance.LABELS[i]+(on?"，当前已选":""));
      ReferenceUi.attachPressScale(seg,0.96f);
      NativeControls.markPrepared(seg);
      LinearLayout.LayoutParams slp=new LinearLayout.LayoutParams(0,DesignUi.dp(a,36),1);
      if(i>0)slp.setMarginStart(DesignUi.dp(a,4));
      track.addView(seg,slp);
    }
    trackStage.addView(track,new FrameLayout.LayoutParams(-1,-2));
    ReferenceControls.attachSlidingThumb(thumb,track,"settings.appearance",activeIdx);
    hero.addView(trackStage,new LinearLayout.LayoutParams(-1,-2));

    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
    lp.bottomMargin=DesignUi.dp(a,12);
    box.addView(hero,lp);
  }
  static void group(Activity a,LinearLayout box,String title,String detail,String icon,Runnable click){SettingsWorkspaceStyle.row(a,box,title,detail,icon,click);}
  private static void capabilityItem(LinearLayout group,String glyph,String title,String detail,String badge,int badgeTone){
    Context c=group.getContext();
    if(group.getChildCount()>0)group.addView(ReferenceUi.modalDivider(c,58));
    LinearLayout row=DesignUi.row(c);row.setGravity(android.view.Gravity.TOP);
    row.setPadding(DesignUi.dp(c,16),DesignUi.dp(c,13),DesignUi.dp(c,16),DesignUi.dp(c,13));
    ImageView icon=new ImageView(c);icon.setImageDrawable(new ReferenceUi.IconTileDrawable(c,glyph,30,false,false));
    icon.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(DesignUi.dp(c,30),DesignUi.dp(c,30));ip.topMargin=0;ip.setMarginEnd(DesignUi.dp(c,12));
    row.addView(icon,ip);
    LinearLayout copy=DesignUi.column(c);
    LinearLayout head=DesignUi.row(c);head.setGravity(android.view.Gravity.CENTER_VERTICAL);
    TextView h=ReferenceUi.crisp(ReferenceUi.workspaceText(c,title,15,ReferenceUi.inkPrimary(),true));
    h.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
    head.addView(h,new LinearLayout.LayoutParams(0,-2,1));
    if(badge!=null&&!badge.isEmpty()){
      int fg=badgeTone==2?ReferenceUi.greenInk():badgeTone==1?ReferenceUi.brandBlue():ReferenceUi.secondaryInk();
      ReferenceUi.AdaptiveSurface bg=badgeTone==2
          ?new ReferenceUi.AdaptiveSurface(c,7,0x180f7344,0x2634d38b)
          :badgeTone==1
              ?new ReferenceUi.AdaptiveSurface(c,7,0x160067d8,0x266da4ff)
              :new ReferenceUi.AdaptiveSurface(c,7,0x12111827,0x1cffffff);
      TextView pill=ReferenceUi.crisp(ReferenceUi.workspaceText(c,badge,ReferenceUi.STATUS_SIZE,fg,true));
      pill.setTypeface(ReferenceUi.TYPE_SEMIBOLD);pill.setLetterSpacing(0.025f);
      pill.setPadding(DesignUi.dp(c,7),DesignUi.dp(c,2),DesignUi.dp(c,7),DesignUi.dp(c,2));
      pill.setBackground(bg);pill.setSingleLine(true);
      LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(-2,-2);bp.setMarginStart(DesignUi.dp(c,8));
      head.addView(pill,bp);
    }
    copy.addView(head,new LinearLayout.LayoutParams(-1,-2));
    TextView sub=ReferenceUi.prose(ReferenceUi.workspaceText(c,detail,ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false));
    ReferenceUi.balancedBreaks(sub);
    sub.setPadding(0,DesignUi.dp(c,4),0,0);copy.addView(sub);
    row.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
    group.addView(row,new LinearLayout.LayoutParams(-1,-2));
  }
  static void about(Activity a){
    ReferenceUi.Modal d=new ReferenceUi.Modal(a,"关于与使用帮助").asSheet();
    LinearLayout hero=ReferenceUi.modalGroup(a);
    LinearLayout head=DesignUi.row(a);head.setPadding(DesignUi.dp(a,16),DesignUi.dp(a,14),DesignUi.dp(a,16),DesignUi.dp(a,14));
    ImageView mark=new ImageView(a);mark.setImageDrawable(new ReferenceUi.IconTileDrawable(a,"brand",36,false,true));
    mark.setImportantForAccessibility(android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    LinearLayout.LayoutParams mp=new LinearLayout.LayoutParams(DesignUi.dp(a,36),DesignUi.dp(a,36));mp.setMarginEnd(DesignUi.dp(a,12));
    head.addView(mark,mp);
    LinearLayout titles=DesignUi.column(a);
    titles.addView(ReferenceUi.heroTitle(a,"元婴期院士"));
    TextView ver=ReferenceUi.tabular(ReferenceUi.crisp(ReferenceUi.workspaceText(a,"版本 "+AppVersion.name(a)+" · Android Chromium 浏览器",ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false)));
    ver.setPadding(0,DesignUi.dp(a,3),0,0);titles.addView(ver);
    head.addView(titles,new LinearLayout.LayoutParams(0,-2,1));
    hero.addView(head,new LinearLayout.LayoutParams(-1,-2));
    d.body.addView(hero,new LinearLayout.LayoutParams(-1,-2));
    ReferenceUi.modalSection(d.body,"使用说明");
    LinearLayout notes=ReferenceUi.modalGroup(a);
    ReferenceUi.modalTopicItem(notes,"browser","独立 Chromium","直接内置真实 Chromium "+CefriumEngine.chromiumVersion()+" 引擎 (Cefrium "+CefriumEngine.sdkVersion()+")，不依赖手机系统 WebView。支持反重力、ChatGPT、Claude、Gemini 与自定义默认主页，也可随时访问任意网站。");
    ReferenceUi.modalTopicItem(notes,"window","独立环境","每个环境分别保存网页登录和网络配置。可在环境设置中修改首页。");
    ReferenceUi.modalTopicItem(notes,"file","下载中心","在下载中心查看和管理已保存的文件。下载完成提醒可在设置中开启。");
    d.body.addView(notes,new LinearLayout.LayoutParams(-1,-2));
    d.show();
  }
  static void capabilities(Activity a){
    ReferenceUi.Modal d=new ReferenceUi.Modal(a,"功能支持范围").asSheet();
    LinearLayout summaryStrip=ReferenceUi.specStrip(a,new String[][]{{"浏览器","Chromium"},{"独立隔离","8 环境"},{"权限策略","按次确认"}});
    summaryStrip.setBackground(new ReferenceUi.CardSurfaceDrawable(a,16f));
    LinearLayout.LayoutParams sLp=new LinearLayout.LayoutParams(-1,-2);sLp.bottomMargin=DesignUi.dp(a,4);
    d.body.addView(summaryStrip,sLp);
    ReferenceUi.modalSection(d.body,"核心能力");
    LinearLayout core=ReferenceUi.modalGroup(a);
    capabilityItem(core,"browser","Chromium 浏览器","支持多标签、收藏历史、页内查找与文件上传下载。","系统组件",1);
    capabilityItem(core,"shield","环境自检","可查看当前页面的浏览器信息和已测项目。检查结果以页面实测为准。","按需检查",1);
    capabilityItem(core,"window","多环境隔离","最多支持 8 个隔离环境，网页登录与数据互不干扰。","独立存储",2);
    d.body.addView(core,new LinearLayout.LayoutParams(-1,-2));
    ReferenceUi.modalSection(d.body,"网站权限与网络");
    LinearLayout limits=ReferenceUi.modalGroup(a);
    ReferenceUi.modalTopicItem(limits,"lock","网站权限","相机、麦克风和大致位置按网站请求授权。");
    ReferenceUi.modalTopicItem(limits,"globe","环境线路","在网络中心查看此环境的连接状态。应用代理覆盖网页请求，设备级 VPN 由 Android 管理。");
    d.body.addView(limits,new LinearLayout.LayoutParams(-1,-2));
    d.show();
  }
  static void completionReminders(Activity a,Runnable refresh){
    ReferenceUi.Modal d=new ReferenceUi.Modal(a,"下载完成提醒").asSheet();
    LinearLayout card=ReferenceUi.modalActionCard(a);
    Switch enabled=ReferenceUi.modalSwitchRow(card,"离开应用后提醒下载完成",AppSettings.backgroundCompletionNotice(a));
    d.body.addView(card,new LinearLayout.LayoutParams(-1,-2));
    ReferenceUi.modalFooterNote(d.body,"下载完成后可提醒；网页回复状态请直接查看原网页。使用应用时保持安静；系统仍可能显示后台服务的静默提示。");
    enabled.setOnCheckedChangeListener((button,value)->{AppSettings.put(a,"backgroundCompletionNotice",String.valueOf(value));if(value){DownloadNotifications.channels(a);if(android.os.Build.VERSION.SDK_INT>=33&&a.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED)a.requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},91);}refresh.run();});
    d.buttons("",()->{},"完成",d::dismiss);d.show();
  }
  static void defaultEntry(Activity a,Runnable refresh){
    JSONArray rows=ProfileCatalog.get(a).list();
    List<EnvironmentSpec.Identity> choices=new ArrayList<>();List<String> titles=new ArrayList<>();
    int current=AppSettings.defaultSlot(a),initialSelected=0;
    for(int i=0;i<rows.length();i++){
      JSONObject row=rows.optJSONObject(i);
      if(row==null||!AppSettings.selectable(row))continue;
      try{
        EnvironmentSpec.Identity identity=new EnvironmentSpec.Identity(row.optInt("slot"),row.optInt("generation"),row.optString("environmentId"));
        if(identity.slot==current)initialSelected=choices.size();
        choices.add(identity);titles.add(row.optString("name"));
      }catch(IllegalArgumentException unavailable){}
    }
    if(choices.isEmpty()){ReferenceUi.message(a,"默认环境与启动入口","暂无可用环境，请返回环境管理后重试。");return;}
    ReferenceUi.Modal d=new ReferenceUi.Modal(a,"默认环境与启动入口").asSheet();
    final int[] selected={initialSelected};
    ReferenceUi.modalSection(d.body,"默认启动环境");
    LinearLayout envGroup=ReferenceUi.modalGroup(a);
    final Runnable[] renderChoices={null};
    renderChoices[0]=()->{
      envGroup.removeAllViews();
      for(int i=0;i<titles.size();i++){
        final int idx=i;String name=titles.get(i);
        ReferenceUi.modalChoice(envGroup,name,"",name,true,selected[0]==i,()->{selected[0]=idx;renderChoices[0].run();});
      }
    };
    renderChoices[0].run();
    d.body.addView(envGroup,new LinearLayout.LayoutParams(-1,-2));
    ReferenceUi.modalSection(d.body,"启动行为");
    LinearLayout behavior=ReferenceUi.modalActionCard(a);
    Switch direct=ReferenceUi.modalSwitchRow(behavior,"启动时显示默认环境的仪表盘",AppSettings.bool(a,"startupDirect",true));
    d.body.addView(behavior,new LinearLayout.LayoutParams(-1,-2));
    ReferenceUi.modalFooterNote(d.body,"关闭后先进入环境管理。底部“浏览器”会回到正在使用的环境。");
    TextView issue=ReferenceUi.modalErrorBanner(d.body);
    d.buttons("取消",d::dismiss,"保存",()->{
      int position=selected[0];
      if(position<0||position>=choices.size())return;
      EnvironmentSpec.Identity identity=choices.get(position);
      boolean saved=false;
      try{saved=AppSettings.saveStartup(a,identity.slot,identity.generation,identity.environmentId,direct.isChecked());}
      catch(RuntimeException unavailable){}
      if(!saved){
        ReferenceUi.fieldError(null,issue,"环境已变化或设置暂时无法保存，请重新选择或重试。");
        ReferenceUi.hapticReject(d.root);d.resize();return;
      }
      ReferenceUi.hapticConfirm(d.root);
      d.dismiss();refresh.run();
    });
    d.show();
  }
  static void appearance(Activity a,Runnable refresh){
    ReferenceUi.Modal d=new ReferenceUi.Modal(a,"白天与黑夜").asSheet();
    LinearLayout modes=ReferenceUi.modalGroup(a);
    final Runnable[] renderModes={null};
    String[] modeHints={"随系统深浅色与定时设置自动切换","始终使用浅色应用界面","始终使用深色应用界面"};
    renderModes[0]=()->{
      modes.removeAllViews();
      String active=AppAppearance.mode();
      for(int i=0;i<AppAppearance.MODES.length;i++){
        final String modeKey=AppAppearance.MODES[i];
        ReferenceUi.modalChoice(modes,AppAppearance.LABELS[i],modeHints[i],active.equals(modeKey),()->{
          AppAppearance.choose(a,modeKey);refresh.run();renderModes[0].run();
        });
      }
    };
    renderModes[0].run();
    d.body.addView(modes,new LinearLayout.LayoutParams(-1,-2));
    ReferenceUi.modalSection(d.body,"网页配色");
    ReferenceUi.StatusStrip webColors=new ReferenceUi.StatusStrip(a,ReferenceUi.brandAccent(),"网页配色随深浅色同步通知内置 Chromium 引擎。");
    d.body.addView(webColors.view,new LinearLayout.LayoutParams(-1,-2));
    LinearLayout launchCard=ReferenceUi.modalGroup(a);
    ReferenceUi.modalRowAction(launchCard,"appearance","查看品牌启动页",false,()->{d.dismiss();a.startActivity(new android.content.Intent(a,BrandLaunchActivity.class).putExtra("previewBrand",true));});
    LinearLayout.LayoutParams launchLp=new LinearLayout.LayoutParams(-1,-2);
    launchLp.topMargin=DesignUi.dp(a,10);
    d.body.addView(launchCard,launchLp);
    d.buttons("",()->{},"完成",d::dismiss);d.show();
  }
}
