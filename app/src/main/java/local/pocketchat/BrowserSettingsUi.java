package local.pocketchat;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.*;

/** Environment-scoped homepage (Antigravity, ChatGPT, Claude, Gemini, or custom URL) and Chromium provider. */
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
      show(activity,expected,refresh,true);
      return;
    }
    if(!current(activity,expected)){unavailable(activity);return;}
    activity.startActivity(ownerIntent(activity,expected));
  }

  /** Opens homepage & browser settings directly for any slot (used by Home card menus). */
  static void showForEnvironment(Activity activity,EnvironmentSpec.Identity expected,Runnable refresh){
    show(activity,expected,refresh,false);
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
    show(activity,expected,()->activity.hub.settings(),true);
  }

  private static boolean current(Activity activity,EnvironmentSpec.Identity expected){
    if(expected==null)return false;
    try{return expected.equals(ProfileCatalog.get(activity).identity(expected.slot));}
    catch(Exception unavailable){return false;}
  }

  private static void unavailable(Activity activity){
    boolean english=AppLanguage.english(activity);
    PocketGlasmioDialogs.info(activity,english?"Browser and pages":TITLE,
        english?"This space is unavailable. Return to Spaces and try again.":"此环境暂不可用，请返回环境管理后重试。");
  }

  static void show(Activity activity){show(activity,()->{});}
  static void show(Activity activity,Runnable refresh){
    if(activity.isFinishing()||activity.isDestroyed())return;
    final EnvironmentSpec.Identity expected;
    try{expected=ProfileCatalog.get(activity).identity(Profiles.slot(activity));}
    catch(Exception failure){unavailable(activity);return;}
    show(activity,expected,refresh,true);
  }

  /** Native tiles remain shared by the environment wizard and quick homepage panel. */
  static LinearLayout presetTile(Activity activity,String glyph,String title,String domain,boolean selected,Runnable onClick){
    LinearLayout tile=DesignUi.row(activity);
    tile.setGravity(Gravity.CENTER_VERTICAL);
    tile.setPadding(DesignUi.dp(activity,11),DesignUi.dp(activity,10),DesignUi.dp(activity,10),DesignUi.dp(activity,10));
    tile.setMinimumHeight(DesignUi.dp(activity,56));
    Drawable face=selected
        ?new ReferenceUi.AdaptiveSurface(activity,15,0xfff0f6ff,0xff19253a,0x520067d8,0x646da4ff,Math.max(1,Math.round(ReferenceUi.dpF(activity,1.0f))))
        :new ReferenceSurfaces.CardSurfaceDrawable(activity,15f);
    tile.setBackground(new RippleDrawable(
        ColorStateList.valueOf(ReferenceUi.tone(0x140067d8,0x246da4ff)),face,
        new ReferenceUi.AdaptiveSurface(activity,15,Color.WHITE,Color.WHITE)));

    ImageView icon=new ImageView(activity);
    icon.setImageDrawable(new ReferenceSurfaces.IconTileDrawable(activity,glyph,32,false,false));
    icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(DesignUi.dp(activity,32),DesignUi.dp(activity,32));
    ip.setMarginEnd(DesignUi.dp(activity,10));
    tile.addView(icon,ip);

    LinearLayout copy=DesignUi.column(activity);
    TextView lbl=ReferenceUi.crisp(ReferenceUi.workspaceText(activity,title,13,selected?ReferenceUi.brandBlue():ReferenceUi.inkPrimary(),true));
    lbl.setTextSize(TypedValue.COMPLEX_UNIT_SP,13.5f);
    lbl.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
    lbl.setSingleLine(true);lbl.setEllipsize(TextUtils.TruncateAt.END);
    copy.addView(lbl);
    TextView sub=ReferenceUi.tabular(ReferenceUi.crisp(ReferenceUi.workspaceText(activity,domain,10,ReferenceUi.secondaryInk(),false)));
    sub.setTextSize(TypedValue.COMPLEX_UNIT_SP,10.5f);
    sub.setSingleLine(true);sub.setEllipsize(TextUtils.TruncateAt.END);
    sub.setPadding(0,DesignUi.dp(activity,2),0,0);
    copy.addView(sub);
    tile.addView(copy,new LinearLayout.LayoutParams(0,-2,1));

    tile.setClickable(true);tile.setFocusable(true);tile.setSelected(selected);
    tile.setContentDescription((selected?"已选主页：":"选择主页：")+title+"，"+domain);
    ReferenceUi.attachPressScale(tile,0.955f);
    tile.setOnClickListener(v->{ReferenceUi.hapticTick(v);onClick.run();});
    return tile;
  }

  static LinearLayout buildBuiltInGrid(Activity activity,String selectedUrl,java.util.function.Consumer<BrowserHomePresets.Preset> onChoose){
    LinearLayout grid=DesignUi.column(activity);
    BrowserHomePresets.Preset selected=BrowserHomePresets.match(selectedUrl);
    int gap=DesignUi.dp(activity,8);
    for(int index=0;index<BrowserHomePresets.BUILT_IN.length;index+=2){
      LinearLayout row=DesignUi.row(activity);
      for(int column=0;column<2&&index+column<BrowserHomePresets.BUILT_IN.length;column++){
        BrowserHomePresets.Preset preset=BrowserHomePresets.BUILT_IN[index+column];
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);
        if(column>0)lp.setMarginStart(gap);
        row.addView(presetTile(activity,preset.glyph,preset.label,preset.domain,preset==selected,()->onChoose.accept(preset)),lp);
      }
      LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
      if(index>0)lp.topMargin=gap;
      grid.addView(row,lp);
    }
    return grid;
  }

  private static void show(Activity activity,EnvironmentSpec.Identity expected,Runnable refresh,boolean requireSameSlot){
    if(activity.isFinishing()||activity.isDestroyed())return;
    if(!current(activity,expected)||(requireSameSlot&&expected.slot!=Profiles.slot(activity))){unavailable(activity);return;}
    BrowserSettingsComposeSheet.show(activity,expected,refresh);
  }
}
