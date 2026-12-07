package local.pocketchat;

import android.app.Dialog;
import android.content.Context;
import android.os.Build;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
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

/** Three-step creation wizard for isolated Chromium environments, launched from WindowHomeActivity. */
final class EnvironmentCreationWizard {
  private final WindowHomeActivity a;
  final int id,generation;
  final Dialog dialog;
  LinearLayout body,actions;
  TextView stepCaption,stepError;
  EditText name,customHomeInput;
  ReferenceUi.Modal exitPrompt;
  int step,prevStep=-1,sourceType,sourceSlot;
  String title,group="",homeUrl=BrowserPreferences.DEFAULT_URL;
  boolean makeDefault,desktop=true,customHomeMode;
  JSONObject selectedNetworkRow;
  EnvironmentSpec.Identity shownNetworkSource;

  EnvironmentCreationWizard(WindowHomeActivity activity,int id,int generation){
    this.a=activity;
    this.id=id;this.generation=generation;title="环境 "+(id+1);sourceSlot=AppSettings.defaultSlot(a);
    dialog=new ThemedDialog(a,AppAppearance.theme()){@Override public void onBackPressed(){EnvironmentCreationWizard.this.back();}};
    dialog.setCanceledOnTouchOutside(false);
  }

  private int dp(int n){return a.dp(n);}

  void show(){
    LinearLayout screen=DesignUi.screen(a);
    screen.setClipChildren(false);screen.setClipToPadding(false);
    screen.setBackgroundColor(ReferenceUi.canvasBg());
    FrameLayout viewport=new FrameLayout(a);viewport.setClipChildren(true);viewport.setClipToPadding(true);
    ScrollView scroll=new ScrollView(a);scroll.setFillViewport(true);scroll.setClipToPadding(false);NativeControls.prepare(scroll);
    body=DesignUi.column(a);body.setPadding(dp(16),dp(8),dp(16),dp(24));
    scroll.addView(body,new ScrollView.LayoutParams(-1,-2));
    viewport.addView(scroll,new FrameLayout.LayoutParams(-1,-1));

    FrameLayout head=ReferenceUi.horologyHeader(a,"创建环境","步骤 1 / 3 · 基本信息",this::back,scroll);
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
    boolean dirty=!title.equals("环境 "+(id+1))||!group.isEmpty()||sourceType!=0||makeDefault||!desktop||customHomeMode||!BrowserPreferences.DEFAULT_URL.equals(homeUrl);
    if(!dirty){dialog.dismiss();return;}
    if(exitPrompt!=null&&exitPrompt.isShowing())return;
    exitPrompt=new ReferenceUi.Modal(a,"放弃创建环境？").hideClose();
    exitPrompt.body.addView(ReferenceUi.modalWarning(a,"info","未保存的环境配置将被放弃","退出后，本次填写的环境名称、分组与网络来源选择不会保存。"),new LinearLayout.LayoutParams(-1,-2));
    exitPrompt.buttons("继续填写",exitPrompt::dismiss,"放弃创建",()->{exitPrompt.dismiss();dialog.dismiss();});
    exitPrompt.show();
  }

  void render(){
    String[] stepNames={"基本信息","网络来源","确认创建"};
    int dir=prevStep<0||prevStep==step?0:(step>prevStep?1:-1);
    prevStep=step;
    if(stepCaption!=null)stepCaption.setText(a.getString(R.string.environment_wizard_step,step+1,stepNames.length,stepNames[step]));
    DesignUi.rebuild(body,false,()->{
      LinearLayout rail=ReferenceUi.stepRail(a,stepNames,step,n->{if(n<step){step=n;render();}});
      LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(-1,-2);tp.bottomMargin=dp(12);
      body.addView(rail,tp);
      if(step==0)basic();else if(step==1)network();else summary();
    });
    if(dir!=0)ReferenceUi.animateContentReveal(body,dir);
    actions.removeAllViews();
    Button back=DesignUi.button(a,step==0?"取消创建":"上一步",false,()->{ReferenceUi.hapticTick(actions);this.back();});
    ReferenceUi.stylePill(back,false,false);
    Button next=DesignUi.button(a,step==2?"创建并打开":"下一步",true,()->{ReferenceUi.hapticClick(actions);this.next();});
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
    EditText input=ReferenceUi.modalInput(form,"分组",group,"最多 12 字，留空为未分组");
    input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(12)});
    input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
    watch(input,()->group=input.getText().toString().trim());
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

    ReferenceUi.modalSection(body,"网页显示方式");
    LinearLayout modeCard=ReferenceUi.modalGroup(a);
    ReferenceUi.modalChoice(modeCard,"手机版网站","适合单手阅读与快速回复",!desktop,()->{desktop=false;render();});
    ReferenceUi.modalChoice(modeCard,"电脑版网站","展示电脑版网页，支持双指缩放",desktop,()->{desktop=true;render();});
    body.addView(modeCard,new LinearLayout.LayoutParams(-1,-2));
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
    ReferenceUi.modalFooterNote(body,"只复制网络设置，账号需要在新环境单独登录。");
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
    LinearLayout strip=ReferenceUi.specStrip(a,new String[][]{{"环境槽位",slotTag},{"默认主页",homeLabel},{"网页显示",BrowserDisplay.label(desktop)}});
    LinearLayout.LayoutParams stp=new LinearLayout.LayoutParams(-1,-2);stp.setMargins(dp(12),dp(12),dp(12),dp(2));
    card.addView(strip,stp);
    ReferenceUi.modalFieldRow(card,"环境名称",title,false);
    ReferenceUi.modalFieldRow(card,"主页地址",BrowserHomePresets.summary(homeUrl,a.cachedCustomHomes),false);
    if(!group.isEmpty())ReferenceUi.modalFieldRow(card,"分组",group,false);
    JSONObject source=null;
    if(sourceType==0){
      int defaultSlot=AppSettings.defaultSlot(a);
      if(defaultSlot>=0)source=ProfileCatalog.get(a).item(defaultSlot);
    }else if(sourceType==1){
      source=selectedNetworkRow;
    }
    shownNetworkSource=WindowHomeActivity.selectionIdentity(source);
    ReferenceUi.modalFieldRow(card,"网络来源",sourceType==2?"创建后手动配置":shownNetworkSource==null?"来源环境暂不可用":source.optString("name"),false);
    body.addView(card,new LinearLayout.LayoutParams(-1,-2));
    ReferenceUi.modalSection(body,"启动偏好");
    LinearLayout prefCard=ReferenceUi.modalActionCard(a);
    Switch selected=ReferenceUi.modalSwitchRow(prefCard,"设为默认环境",makeDefault);
    selected.setOnCheckedChangeListener((b,c)->makeDefault=c);
    body.addView(prefCard,new LinearLayout.LayoutParams(-1,-2));
    ReferenceUi.modalFooterNote(body,sourceType==2?"创建后会打开网络配置页。保存网络方式后，即可打开「"+homeLabel+"」。":"创建后将沿用所选网络打开「"+homeLabel+"」，请单独登录账号。");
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
    }
    if(step<2){step++;render();}else{ReferenceUi.hapticConfirm(actions);create();}
  }

  void create(){
    if(a.preparing)return;
    boolean clone=sourceType!=2;
    EnvironmentSpec.Identity networkSource=shownNetworkSource;
    if(clone&&(networkSource==null||!networkSource.equals(WindowHomeActivity.selectionIdentity(ProfileCatalog.get(a).item(networkSource.slot))))){
      ReferenceUi.message(a,"来源环境暂不可用","请重新选择来源环境，或使用自己配置网络。");
      return;
    }
    a.showProblem("");a.preparing=true;a.createButton.setEnabled(false);a.preparation.setVisibility(View.VISIBLE);
    Context source=clone?Profiles.context(a,networkSource.slot):Profiles.global(a);dialog.dismiss();
    final boolean desktopSetting=desktop,setDefault=makeDefault;
    final String proposedTitle=title,proposedGroup=group,proposedHome=homeUrl;
    new Thread(()->{
      EnvironmentSpec.Identity created=null;
      String error="";
      try{
        created=Profiles.create(source,id,generation,networkSource,proposedTitle,proposedGroup,desktopSetting,setDefault,proposedHome);
      }catch(Exception failure){
        error=failure.getMessage()==null?"环境准备失败，请重试":failure.getMessage();
      }
      EnvironmentSpec.Identity result=created;
      String issue=error;
      a.handler.post(()->{
        a.preparing=false;
        if(a.isFinishing()||a.isDestroyed())return;
        a.createButton.setEnabled(true);
        a.preparation.setVisibility(View.GONE);
        a.refresh();
        if(result==null){a.showProblem(issue);return;}
        JSONObject current=ProfileCatalog.get(a).item(result.slot);
        if(!result.equals(WindowHomeActivity.selectionIdentity(current))){a.showProblem("环境已变化，请刷新后重新选择");return;}
        a.openExpected(current,clone?"chat":"network",clone);
      });
    },"window-create").start();
  }
}
