package local.pocketchat;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.*;

/** Environment-scoped homepage and current Chromium provider. */
final class BrowserSettingsUi {
  static final String TITLE="此环境的浏览器与首页";
  private static final String OWNER_SLOT="browserSettingsOwnerSlot";
  private static final String OWNER_GENERATION="browserSettingsOwnerGeneration";
  private static final String OWNER_ID="browserSettingsOwnerId";
  private static final String OPEN_DIALOG="openBrowserSettingsDialog";

  private BrowserSettingsUi() {}

  static EnvironmentSpec.Identity workspaceIdentity(Activity activity){
    try{
      int slot=activity instanceof MainActivity?Profiles.slot(activity):AppSettings.recentSlot(activity);
      return ProfileCatalog.get(activity).identity(slot);
    }catch(Exception unavailable){return null;}
  }

  static void openWorkspace(Activity activity,EnvironmentSpec.Identity expected,Runnable refresh){
    if(activity.isFinishing()||activity.isDestroyed())return;
    if(expected!=null&&expected.slot==Profiles.slot(activity)){
      Intent origin=activity.getIntent();
      boolean fromStandalone=ownerOpening(activity,origin);
      if(fromStandalone&&!expected.equals(ownerIdentity(activity,origin))){unavailable(activity);return;}
      show(activity,expected,refresh);
      return;
    }
    if(!current(activity,expected)){unavailable(activity);return;}
    activity.startActivity(ownerIntent(activity,expected));
  }

  private static Intent ownerIntent(Activity activity,EnvironmentSpec.Identity expected){
    return new Intent(activity,Profiles.activity(expected.slot)).putExtra("openWindowAction","settings")
      .putExtra(OWNER_SLOT,expected.slot).putExtra(OWNER_GENERATION,expected.generation).putExtra(OWNER_ID,expected.environmentId)
      .putExtra(OPEN_DIALOG,true)
      .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
  }

  static boolean ownerOpening(Activity activity,Intent intent){
    if(intent==null||Intent.ACTION_VIEW.equals(intent.getAction())||!"settings".equals(intent.getStringExtra("openWindowAction")))return false;
    int slot=intent.getIntExtra(OWNER_SLOT,-1);
    return slot>0&&slot==Profiles.slot(activity);
  }

  private static EnvironmentSpec.Identity ownerIdentity(Activity activity,Intent intent){
    int slot=intent.getIntExtra(OWNER_SLOT,-1),generation=intent.getIntExtra(OWNER_GENERATION,-1);
    String environmentId=intent.getStringExtra(OWNER_ID);
    if(slot!=Profiles.slot(activity))return null;
    try{return new EnvironmentSpec.Identity(slot,generation,environmentId);}
    catch(RuntimeException unavailable){return null;}
  }

  static void showRequestedOwner(MainActivity activity,Intent intent){
    if(!ownerOpening(activity,intent)||!intent.getBooleanExtra(OPEN_DIALOG,false))return;
    // Keep the native route in the Intent for Activity recreation. The modal
    // itself opens once per request, with the original slot and generation.
    intent.removeExtra(OPEN_DIALOG);
    EnvironmentSpec.Identity expected=ownerIdentity(activity,intent);
    show(activity,expected,()->activity.hub.settings());
  }

  private static boolean current(Activity activity,EnvironmentSpec.Identity expected){
    if(expected==null)return false;
    try{return expected.equals(ProfileCatalog.get(activity).identity(expected.slot));}
    catch(Exception unavailable){return false;}
  }

  private static void unavailable(Activity activity){
    DesignUi.message(activity,TITLE,"此环境暂不可用，请返回环境管理后重试。");
  }

  static void show(Activity activity){show(activity,()->{});}
  static void show(Activity activity,Runnable refresh){
    if(activity.isFinishing()||activity.isDestroyed())return;
    final EnvironmentSpec.Identity expected;
    try{expected=ProfileCatalog.get(activity).identity(Profiles.slot(activity));}
    catch(Exception failure){unavailable(activity);return;}
    show(activity,expected,refresh);
  }

  private static void show(Activity activity,EnvironmentSpec.Identity expected,Runnable refresh){
    if(activity.isFinishing()||activity.isDestroyed())return;
    if(!current(activity,expected)||expected.slot!=Profiles.slot(activity)){unavailable(activity);return;}
    Context profile=Profiles.context(activity,expected.slot);
    ReferenceUi.Modal dialog=new ReferenceUi.Modal(activity,TITLE);
    LinearLayout engineCard=ReferenceUi.modalGroup(activity);
    LinearLayout spec=ReferenceUi.specStrip(activity,new String[][]{
      {"浏览器内核","独立 Chromium"},{"运行引擎","Cefrium "+CefriumEngine.sdkVersion()}
    });
    int inset=DesignUi.dp(activity,12);
    LinearLayout.LayoutParams specLayout=new LinearLayout.LayoutParams(-1,-2);
    specLayout.setMargins(inset,inset,inset,DesignUi.dp(activity,2));
    engineCard.addView(spec,specLayout);
    ReferenceUi.modalFieldRow(engineCard,"所属环境",Profiles.display(activity,expected.slot),false);
    ReferenceUi.modalFieldRow(engineCard,"内置内核",BrowserActivity.providerVersion(),true);
    dialog.body.addView(engineCard,new LinearLayout.LayoutParams(-1,-2));

    ReferenceUi.modalSection(dialog.body,"默认网站");
    LinearLayout homeCard=ReferenceUi.modalGroup(activity);
    EditText home=ReferenceUi.mono(ReferenceUi.modalInput(homeCard,"默认首页网址",BrowserPreferences.home(profile),BrowserPreferences.DEFAULT_URL));
    home.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
    home.setSingleLine(true);
    home.setImeOptions(EditorInfo.IME_ACTION_DONE);
    home.setFilters(new InputFilter[]{new InputFilter.LengthFilter(8192)});
    dialog.body.addView(homeCard,new LinearLayout.LayoutParams(-1,-2));
    TextView problem=ReferenceUi.modalErrorBanner(dialog.body);
    home.addTextChangedListener(new TextWatcher(){
      @Override public void beforeTextChanged(CharSequence s,int start,int count,int after){}
      @Override public void onTextChanged(CharSequence s,int start,int before,int count){}
      @Override public void afterTextChanged(Editable s){
        if(problem.getVisibility()!=View.VISIBLE)return;
        problem.setVisibility(View.GONE);
        dialog.resize();
      }
    });
    LinearLayout actionsCard=ReferenceUi.modalGroup(activity);
    Switch restoreTabsSwitch=ReferenceUi.modalSwitchRow(actionsCard,"重开后恢复上次标签页",BrowserPreferences.restoreTabs(profile));
    actionsCard.addView(ReferenceUi.modalDivider(activity,16));
    ReferenceUi.modalRowAction(actionsCard,"home","恢复默认网站为 ChatGPT",false,()->{
      home.setText(BrowserPreferences.DEFAULT_URL);
      ReferenceUi.hapticClick(home);
    });
    LinearLayout.LayoutParams actionsLayout=new LinearLayout.LayoutParams(-1,-2);
    actionsLayout.topMargin=DesignUi.dp(activity,10);
    dialog.body.addView(actionsCard,actionsLayout);
    dialog.buttons("取消",dialog::dismiss,"保存",()->{
      if(activity.isFinishing()||activity.isDestroyed())return;
      final String address;
      try{address=BrowserPreferences.normalizeHome(home.getText().toString());}
      catch(IllegalArgumentException invalid){ReferenceUi.fieldError(home,problem,invalid.getMessage());dialog.resize();return;}
      final boolean restoreTabs=restoreTabsSwitch.isChecked();
      try{
        boolean saved=ProfileCatalog.get(activity).withIdentity(expected,()->{
          boolean okHome=BrowserPreferences.saveHome(profile,address);
          boolean okTabs=BrowserPreferences.saveRestoreTabs(profile,restoreTabs);
          return okHome&&okTabs;
        });
        if(!saved){ReferenceUi.fieldError(null,problem,"偏好暂时无法保存，请重试。");ReferenceUi.hapticReject(dialog.root);dialog.resize();return;}
        if(!restoreTabs&&activity instanceof BrowserActivity&&((BrowserActivity)activity).library!=null){
          ((BrowserActivity)activity).library.clearSavedTabs();
        }
        ReferenceUi.hapticConfirm(dialog.root);
        dialog.dismiss();refresh.run();
      }catch(Exception changed){ReferenceUi.fieldError(null,problem,"环境已变化或暂时无法保存，请重新打开浏览器设置。");ReferenceUi.hapticReject(dialog.root);dialog.resize();}
    });
    dialog.show();
  }
}
