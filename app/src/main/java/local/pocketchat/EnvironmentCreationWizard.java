package local.pocketchat;

import android.app.Dialog;
import android.content.Context;
import android.os.Build;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Four-step creation wizard for isolated Chromium environments (Basic/Cookies, Network, Fingerprint/OS, Confirm). */
final class EnvironmentCreationWizard {
  private final WindowHomeActivity a;
  final int id,generation;
  final Dialog dialog;
  final EnvironmentFingerprintFormUi.State fpState;
  final String initialFpDigest;
  LinearLayout body,actions;
  ScrollView scrollView;
  TextView stepCaption,stepError;
  EditText name,customHomeInput;
  ReferenceUi.Modal exitPrompt;
  int step,prevStep=-1,sourceType,sourceSlot;
  String title,group="",notes="",homeUrl=BrowserPreferences.DEFAULT_URL;
  boolean makeDefault,customHomeMode;
  JSONObject selectedNetworkRow;
  EnvironmentSpec.Identity shownNetworkSource;

  EnvironmentCreationWizard(WindowHomeActivity activity,int id,int generation){
    this.a=activity;
    this.id=id;this.generation=generation;title="环境 "+(id+1);sourceSlot=AppSettings.defaultSlot(a);
    this.fpState=EnvironmentFingerprintFormUi.State.createDefault(true);
    this.initialFpDigest=fpState.digest();
    dialog=new ThemedDialog(a,AppAppearance.theme()){@Override public void onBackPressed(){EnvironmentCreationWizard.this.back();}};
    dialog.setCanceledOnTouchOutside(false);
  }

  private int dp(int n){return a.dp(n);}

  void show(){
    LinearLayout screen=DesignUi.screen(a);
    screen.setClipChildren(false);screen.setClipToPadding(false);
    screen.setBackgroundColor(ReferenceUi.canvasBg());
    FrameLayout viewport=new FrameLayout(a);viewport.setClipChildren(true);viewport.setClipToPadding(true);
    scrollView=new ScrollView(a);scrollView.setFillViewport(true);scrollView.setClipToPadding(false);NativeControls.prepare(scrollView);
    body=DesignUi.column(a);body.setPadding(dp(16),dp(8),dp(16),dp(24));
    scrollView.addView(body,new ScrollView.LayoutParams(-1,-2));
    viewport.addView(scrollView,new FrameLayout.LayoutParams(-1,-1));

    FrameLayout head=ReferenceUi.horologyHeader(a,"创建环境","步骤 1 / 4 · 基本信息",this::back,scrollView);
    // Locate the subtitle TextView inside horologyHeader so step caption updates dynamically.
    View rowChild=head.getChildCount()>2?head.getChildAt(2):null;
    if(rowChild instanceof ViewGroup){
      View titlesChild=((ViewGroup)rowChild).getChildAt(((ViewGroup)rowChild).getChildCount()-1);
      if(titlesChild instanceof ViewGroup&&((ViewGroup)titlesChild).getChildCount()>1){
        View subView=((ViewGroup)titlesChild).getChildAt(1);
        if(subView instanceof TextView){stepCaption=(TextView)subView;ReferenceUi.tabular(stepCaption);}
      }
    }
    screen.addView(head,new LinearLayout.LayoutParams(-1,-2));
    screen.addView(viewport,new LinearLayout.LayoutParams(-1,0,1));

    LinearLayout dockHost=DesignUi.column(a);
    dockHost.setClipChildren(false);dockHost.setClipToPadding(false);
    dockHost.setBackground(EnvironmentWorkspaceStyle.scrollEdge(a));
    dockHost.setPadding(dp(16),dp(14),dp(16),dp(12));
    actions=DesignUi.row(a);actions.setClipChildren(false);actions.setClipToPadding(false);
    actions.setPadding(dp(6),dp(6),dp(6),dp(6));
    actions.setBackground(new ReferenceSurfaces.CardSurfaceDrawable(a,20f));
    dockHost.addView(actions,new LinearLayout.LayoutParams(-1,-2));
    screen.addView(dockHost,new LinearLayout.LayoutParams(-1,-2));

    dialog.setContentView(screen);dialog.show();
    Window w=dialog.getWindow();
    if(w!=null){
      w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
      w.setDimAmount(0f);
      if(Build.VERSION.SDK_INT>=30){
        w.setDecorFitsSystemWindows(false);
        screen.setOnApplyWindowInsetsListener((v,ins)->{
          android.graphics.Insets safe=ins.getInsets(
              android.view.WindowInsets.Type.systemBars()
                  |android.view.WindowInsets.Type.displayCutout()
                  |android.view.WindowInsets.Type.ime());
          v.setPadding(safe.left,safe.top,safe.right,safe.bottom);
          return ins;
        });
        screen.requestApplyInsets();
      }else{
        screen.setFitsSystemWindows(true);
      }
      w.setLayout(-1,-1);
      AppAppearance.window(w);
      w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(ReferenceUi.canvasBg()));
      w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
      w.setStatusBarColor(android.graphics.Color.TRANSPARENT);
      w.setNavigationBarColor(android.graphics.Color.TRANSPARENT);
      w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    }
    render();
  }

  void back(){if(step>0){step--;render();}else close();}

  void close(){
    boolean dirty=!title.equals("环境 "+(id+1))||!group.isEmpty()||!notes.isEmpty()
        ||sourceType!=0||makeDefault||customHomeMode||!BrowserPreferences.DEFAULT_URL.equals(homeUrl)
        ||!fpState.digest().equals(initialFpDigest);
    if(!dirty){dialog.dismiss();return;}
    if(exitPrompt!=null&&exitPrompt.isShowing())return;
    exitPrompt=new ReferenceUi.Modal(a,"放弃创建环境？").hideClose();
    exitPrompt.body.addView(ReferenceUi.modalWarning(a,"info","未保存的环境配置将被放弃","退出后，本次填写的环境信息、网络来源与指纹设置不会保存。"),new LinearLayout.LayoutParams(-1,-2));
    exitPrompt.buttons("继续填写",exitPrompt::dismiss,"放弃创建",()->{exitPrompt.dismiss();dialog.dismiss();});
    exitPrompt.show();
  }

  void render(){
    String[] stepNames={"基本信息","网络配置","指纹画像","确认创建"};
    int dir=prevStep<0||prevStep==step?0:(step>prevStep?1:-1);
    prevStep=step;
    if(stepCaption!=null)stepCaption.setText(a.getString(R.string.environment_wizard_step,step+1,stepNames.length,stepNames[step]));
    DesignUi.rebuild(body,false,()->{
      LinearLayout rail=ReferenceUi.stepRail(a,stepNames,step,n->{if(n<step){step=n;render();}});
      LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(-1,-2);tp.bottomMargin=dp(12);
      body.addView(rail,tp);
      if(step==0)basic();
      else if(step==1)network();
      else if(step==2)fingerprint();
      else summary();
    });
    if(scrollView!=null&&dir!=0)scrollView.scrollTo(0,0);
    if(dir!=0)ReferenceUi.animateContentReveal(body,dir);
    actions.removeAllViews();
    Button back=DesignUi.button(a,step==0?"取消创建":"上一步",false,()->{ReferenceUi.hapticTick(actions);this.back();});
    ReferenceUi.stylePill(back,false,false);
    Button next=DesignUi.button(a,step==3?"创建并打开":"下一步",true,()->{ReferenceUi.hapticClick(actions);this.next();});
    ReferenceUi.stylePill(next,true,false);
    actions.addView(back,new LinearLayout.LayoutParams(0,dp(48),1f));
    LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,dp(48),1.28f);p.setMarginStart(dp(8));actions.addView(next,p);
  }

  void basic(){
    ReferenceUi.modalSection(body,"环境标识");
    LinearLayout form=ReferenceUi.modalGroup(a);
    name=ReferenceUi.modalInput(form,"环境名称",title,"例如：工作号、研究专用",true);
    name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(24)});
    watch(name,()->title=name.getText().toString());
    EditText groupInput=ReferenceUi.modalInput(form,"分组",group,"最多 12 字，留空为未分组");
    groupInput.setFilters(new InputFilter[]{new InputFilter.LengthFilter(12)});
    watch(groupInput,()->group=groupInput.getText().toString().trim());
    EditText notesInput=ReferenceUi.modalInput(form,"备注",notes,"可选，最多 120 字用途说明");
    notesInput.setFilters(new InputFilter[]{new InputFilter.LengthFilter(120)});
    notesInput.setSingleLine(false);
    notesInput.setMinLines(2);
    notesInput.setMaxLines(3);
    notesInput.setGravity(Gravity.TOP|Gravity.START);
    watch(notesInput,()->notes=notesInput.getText().toString().trim());
    body.addView(form,new LinearLayout.LayoutParams(-1,-2));
    stepError=ReferenceUi.modalErrorBanner(body);

    ReferenceUi.modalSection(body,"默认主页");
    LinearLayout presetGrid=BrowserSettingsUi.buildBuiltInGrid(
        a,
        customHomeMode?"":homeUrl,
        preset->{customHomeMode=false;homeUrl=preset.url;render();});
    body.addView(presetGrid,new LinearLayout.LayoutParams(-1,-2));

    LinearLayout customCard=ReferenceUi.modalGroup(a);
    LinearLayout.LayoutParams ccLp=new LinearLayout.LayoutParams(-1,-2);ccLp.topMargin=dp(8);
    ReferenceUi.modalChoice(customCard,"自定义主页网址",
        customHomeMode&&!homeUrl.trim().isEmpty()?homeUrl.trim():"输入任意公共 HTTP/HTTPS 网址作为启动页",
        customHomeMode,()->{
          if(!customHomeMode){
            customHomeMode=true;
            if(BrowserHomePresets.isBuiltIn(homeUrl))homeUrl="";
            render();
          }
        });
    if(customHomeMode){
      customHomeInput=ReferenceUi.mono(ReferenceUi.modalInput(customCard,"网址",homeUrl,"例如：https://deepseek.com/"));
      customHomeInput.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
      customHomeInput.setSingleLine(true);
      customHomeInput.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
      customHomeInput.setFilters(new InputFilter[]{new InputFilter.LengthFilter(8192)});
      watch(customHomeInput,()->homeUrl=customHomeInput.getText().toString().trim());
    }else{
      customHomeInput=null;
    }
    body.addView(customCard,ccLp);

    EnvironmentFingerprintFormUi.renderCookiesSection(a,body,fpState,null);
  }

  private void watch(EditText input,Runnable changed){
    input.addTextChangedListener(new TextWatcher(){
      public void beforeTextChanged(CharSequence s,int st,int c,int f){}
      public void onTextChanged(CharSequence s,int st,int b,int c){changed.run();}
      public void afterTextChanged(Editable e){}
    });
  }

  void network(){
    String[] choices={"使用默认环境的网络设置","使用其他环境的网络设置","自己配置网络"};
    String[] hints={"沿用当前默认环境的线路与代理规则","从已有环境复制已保存的网络配置","创建完成后自行选择或配置线路"};
    ReferenceUi.modalSection(body,"网络配置来源");
    LinearLayout choicesBox=ReferenceUi.modalGroup(a);
    for(int i=0;i<choices.length;i++){
      final int n=i;
      ReferenceUi.modalChoice(choicesBox,choices[i],hints[i],sourceType==i,()->{sourceType=n;render();});
    }
    body.addView(choicesBox,new LinearLayout.LayoutParams(-1,-2));
    if(sourceType==1){
      JSONArray rows=ProfileCatalog.get(a).list();
      List<JSONObject> sources=new ArrayList<>();
      int selected=0;
      for(int i=0;i<rows.length();i++){
        JSONObject row=rows.optJSONObject(i);
        EnvironmentSpec.Identity identity=WindowHomeActivity.selectionIdentity(row);
        if(identity==null)continue;
        if(identity.slot==sourceSlot)selected=sources.size();
        sources.add(row);
      }
      selectNetworkSource(sources,selected);
      if(!sources.isEmpty()){
        ReferenceUi.modalSection(body,"选择来源环境");
        LinearLayout sourceCard=ReferenceUi.modalGroup(a);
        for(int i=0;i<sources.size();i++){
          final int pos=i;JSONObject row=sources.get(i);String label=row.optString("name");
          ReferenceUi.modalChoice(sourceCard,label,row.optString("group"),label,true,selected==i,()->{selectNetworkSource(sources,pos);render();});
        }
        body.addView(sourceCard,new LinearLayout.LayoutParams(-1,-2));
      }
    }
    ReferenceUi.modalFooterNote(body,"使用 PocketChat 独立网络配置：只复制所选线路，账号与指纹均按新环境完全隔离。");
  }

  void fingerprint(){
    EnvironmentFingerprintFormUi.renderFingerprintControls(a,body,fpState,null);
  }

  void selectNetworkSource(List<JSONObject> sources,int position){
    selectedNetworkRow=position>=0&&position<sources.size()?sources.get(position):null;
    sourceSlot=selectedNetworkRow==null?-1:selectedNetworkRow.optInt("slot",-1);
  }

  void summary(){
    ReferenceUi.modalSection(body,"配置核对");
    LinearLayout card=ReferenceUi.modalGroup(a);
    String slotTag="槽 "+((id+1)<10?"0":"")+(id+1);
    String homeLabel=BrowserHomePresets.label(homeUrl,a.cachedCustomHomes);
    String osLabel=fpState.desktop?"Windows":"Android";
    DeviceProfileCatalog.Profile dp=fpState.resolvedProfile();
    int cores=fpState.effectiveCores();
    int mem=fpState.effectiveMemory();
    int[] scr=fpState.effectiveScreen();
    LinearLayout strip=ReferenceUi.specStrip(a,new String[][]{{"环境槽位",slotTag},{"终端系统",osLabel},{"默认主页",homeLabel}});
    LinearLayout.LayoutParams stp=new LinearLayout.LayoutParams(-1,-2);stp.setMargins(dp(12),dp(12),dp(12),dp(2));
    card.addView(strip,stp);
    ReferenceUi.modalFieldRow(card,"环境名称",title,false);
    ReferenceUi.modalFieldRow(card,"主页地址",BrowserHomePresets.summary(homeUrl,a.cachedCustomHomes),false);
    if(!group.isEmpty())ReferenceUi.modalFieldRow(card,"分组",group,false);
    if(!notes.isEmpty())ReferenceUi.modalFieldRow(card,"备注",notes,false);
    JSONObject source=null;
    if(sourceType==0){
      int defaultSlot=AppSettings.defaultSlot(a);
      if(defaultSlot>=0)source=ProfileCatalog.get(a).item(defaultSlot);
    }else if(sourceType==1){
      source=selectedNetworkRow;
    }
    shownNetworkSource=WindowHomeActivity.selectionIdentity(source);
    ReferenceUi.modalFieldRow(card,"网络配置",sourceType==2?"创建后手动配置":shownNetworkSource==null?"来源环境暂不可用":source.optString("name"),false);
    ReferenceUi.modalFieldRow(card,"设备与硬件",dp.label+" · "+(cores>0?cores+"核":"真机")+" / "+(mem>0?mem+"G":"真机"),false);
    if(fpState.desktop){
      ReferenceUi.modalFieldRow(card,"桌面分辨率",scr[0]+" × "+scr[1],false);
    }
    String langLabel=FingerprintEnvironmentPolicy.formatLocaleModeLabel(fpState.localeMode,"",AppLanguage.currentUiLanguage(a));
    String tzLabel=FingerprintEnvironmentPolicy.MODE_AUTO.equals(fpState.timezoneMode)
        ?"跟随出口 IP":(FingerprintEnvironmentPolicy.MODE_SYSTEM.equals(fpState.timezoneMode)?"跟随系统":fpState.timezoneMode);
    ReferenceUi.modalFieldRow(card,"语言与时区",langLabel+" · "+tzLabel,false);
    ReferenceUi.modalFieldRow(card,"隐身防护",
        ("protected".equals(fpState.protection)?"保护模式":"兼容模式")
            +" · WebRTC "+(FingerprintEnvironmentPolicy.WEBRTC_BLOCK.equals(fpState.webrtcMode)?"禁止":"仅代理")
            +" · WebGL "+(FingerprintEnvironmentPolicy.WEBGL_OFF.equals(fpState.webglMode)?"关闭":(FingerprintEnvironmentPolicy.WEBGL_HIDE.equals(fpState.webglMode)?"隐藏":"拟真")),false);
    if(fpState.cookiesText!=null&&!fpState.cookiesText.trim().isEmpty()){
      int cookieCount=BrowserCookieCodec.parseImport(fpState.cookiesText).size();
      if(cookieCount>0){
        ReferenceUi.modalFieldRow(card,"预置 Cookies",cookieCount+" 条（首次打开自动导入）",false);
      }
    }
    body.addView(card,new LinearLayout.LayoutParams(-1,-2));
    ReferenceUi.modalSection(body,"启动偏好");
    LinearLayout prefCard=ReferenceUi.modalActionCard(a);
    Switch selected=ReferenceUi.modalSwitchRow(prefCard,"设为默认环境",makeDefault);
    selected.setOnCheckedChangeListener((b,c)->makeDefault=c);
    body.addView(prefCard,new LinearLayout.LayoutParams(-1,-2));
    ReferenceUi.modalFooterNote(body,sourceType==2?"创建后会打开网络配置页。保存网络方式后，即可打开「"+homeLabel+"」。":"创建后将沿用所选网络与指纹画像打开「"+homeLabel+"」，请按需登录账号。");
  }

  void next(){
    if(step==0){
      if(title.trim().isEmpty()||title.trim().length()>24){ReferenceUi.fieldError(name,stepError,"名称需要 1–24 字，请填写后继续。");return;}
      title=title.trim();
      try{
        if(customHomeMode){
          String raw=homeUrl==null?"":homeUrl.trim();
          if(raw.isEmpty())throw new IllegalArgumentException("请填写自定义主页网址，或选择上方预设网站。");
          homeUrl=BrowserPreferences.normalizeHome(raw);
        }else{
          homeUrl=BrowserPreferences.normalizeHome(homeUrl);
        }
      }catch(IllegalArgumentException invalid){
        ReferenceUi.fieldError(customHomeMode?customHomeInput:null,stepError,invalid.getMessage());
        return;
      }
      if(fpState.cookiesText!=null&&!fpState.cookiesText.trim().isEmpty()
          &&BrowserCookieCodec.parseImport(fpState.cookiesText).isEmpty()){
        ReferenceUi.fieldError(null,stepError,"预置 Cookies 格式无法识别，请粘贴有效的 JSON / Netscape 文本或清空后再继续。");
        return;
      }
    }
    if(step<3){step++;render();}else{ReferenceUi.hapticConfirm(actions);create();}
  }

  void create(){
    if(a.preparing)return;
    boolean clone=sourceType!=2;
    EnvironmentSpec.Identity networkSource=shownNetworkSource;
    if(clone&&(networkSource==null||!networkSource.equals(WindowHomeActivity.selectionIdentity(ProfileCatalog.get(a).item(networkSource.slot))))){
      ReferenceUi.message(a,"来源环境暂不可用","请重新选择来源环境，或使用自己配置网络。");
      return;
    }
    final JSONObject fpSpecJson;
    try{
      fpSpecJson=fpState.toSpecJson();
    }catch(Exception invalid){
      ReferenceUi.message(a,"指纹配置无效","请检查指纹设置后重试。");
      return;
    }
    a.showProblem("");a.preparing=true;a.createButton.setEnabled(false);a.preparation.setVisibility(View.VISIBLE);
    Context source=clone?Profiles.context(a,networkSource.slot):Profiles.global(a);dialog.dismiss();
    final boolean desktopSetting=fpState.desktop,setDefault=makeDefault;
    final String proposedTitle=title,proposedGroup=group,proposedNotes=notes,proposedHome=homeUrl;
    final String fpSeed=fpState.seed,proposedCookies=fpState.cookiesText==null?"":fpState.cookiesText.trim();
    new Thread(()->{
      EnvironmentSpec.Identity created=null;
      String error="";
      String postWarn="";
      try{
        created=Profiles.create(source,id,generation,networkSource,proposedTitle,proposedGroup,desktopSetting,setDefault,proposedHome);
        if(created!=null){
          Context dest=Profiles.context(a,created.slot);
          if(!proposedNotes.isEmpty()){
            try{ProfileCatalog.get(a).details(created.slot,proposedGroup,proposedNotes);}catch(Exception ignored){}
          }
          try{
            ChromiumFingerprintStore.initializeCopy(dest,created,fpSpecJson,fpSeed);
            if(!proposedCookies.isEmpty()){
              EnvironmentFingerprintFormUi.stageCookiesIfPresent(dest,created,proposedCookies);
            }
          }catch(Exception postFailure){
            postWarn=postFailure.getMessage()==null?"环境已创建，但指纹或 Cookie 初始化失败，可在编辑页重新保存":postFailure.getMessage();
          }
        }
      }catch(Exception failure){
        error=failure.getMessage()==null?"环境准备失败，请重试":failure.getMessage();
      }
      EnvironmentSpec.Identity result=created;
      String issue=error;
      String warning=postWarn;
      a.handler.post(()->{
        a.preparing=false;
        if(a.isFinishing()||a.isDestroyed())return;
        a.createButton.setEnabled(true);
        a.preparation.setVisibility(View.GONE);
        a.refresh();
        if(result==null){a.showProblem(issue);return;}
        if(!warning.isEmpty())a.showProblem(warning);
        JSONObject current=ProfileCatalog.get(a).item(result.slot);
        if(!result.equals(WindowHomeActivity.selectionIdentity(current))){a.showProblem("环境已变化，请刷新后重新选择");return;}
        a.openExpected(current,clone?"chat":"network",clone);
      });
    },"window-create").start();
  }
}
