package local.pocketchat;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.RippleDrawable;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.util.List;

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
    ReferenceUi.message(activity,TITLE,"此环境暂不可用，请返回环境管理后重试。");
  }

  static void show(Activity activity){show(activity,()->{});}
  static void show(Activity activity,Runnable refresh){
    if(activity.isFinishing()||activity.isDestroyed())return;
    final EnvironmentSpec.Identity expected;
    try{expected=ProfileCatalog.get(activity).identity(Profiles.slot(activity));}
    catch(Exception failure){unavailable(activity);return;}
    show(activity,expected,refresh,true);
  }

  /** Shared 2-column tactile preset tile used across BrowserSettingsUi, Wizard, and Quick Home Sheet. */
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

  /** In-place 2x2 preset tile grid controller avoiding full-view rebuilds on every URL keystroke. */
  static final class PresetGrid {
    final LinearLayout view;
    private final Activity activity;
    private final LinearLayout[] tiles=new LinearLayout[BrowserHomePresets.BUILT_IN.length];
    private final ImageView[] icons=new ImageView[BrowserHomePresets.BUILT_IN.length];
    private final TextView[] labels=new TextView[BrowserHomePresets.BUILT_IN.length];
    private String lastSelectedId=null;

    PresetGrid(Activity activity,String initialUrl,java.util.function.Consumer<BrowserHomePresets.Preset> onChoose){
      this.activity=activity;
      view=DesignUi.column(activity);
      view.setClipChildren(false);view.setClipToPadding(false);
      BrowserHomePresets.Preset matched=BrowserHomePresets.match(initialUrl);
      lastSelectedId=matched!=null?matched.id:"";
      int gap=DesignUi.dp(activity,8);
      for(int rowIdx=0;rowIdx<BrowserHomePresets.BUILT_IN.length;rowIdx+=2){
        LinearLayout row=DesignUi.row(activity);
        row.setClipChildren(false);row.setClipToPadding(false);
        for(int col=0;col<2&&rowIdx+col<BrowserHomePresets.BUILT_IN.length;col++){
          int idx=rowIdx+col;
          final BrowserHomePresets.Preset preset=BrowserHomePresets.BUILT_IN[idx];
          boolean active=preset.id.equals(lastSelectedId);
          LinearLayout tile=presetTile(activity,preset.glyph,preset.label,preset.domain,active,()->onChoose.accept(preset));
          tiles[idx]=tile;
          icons[idx]=(ImageView)tile.getChildAt(0);
          LinearLayout copy=(LinearLayout)tile.getChildAt(1);
          labels[idx]=(TextView)copy.getChildAt(0);
          LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);
          if(col>0)lp.setMarginStart(gap);
          row.addView(tile,lp);
        }
        LinearLayout.LayoutParams rlp=new LinearLayout.LayoutParams(-1,-2);
        if(rowIdx>0)rlp.topMargin=gap;
        view.addView(row,rlp);
      }
    }

    void updateSelection(String normalizedUrl){
      BrowserHomePresets.Preset matched=BrowserHomePresets.match(normalizedUrl);
      String nextId=matched!=null?matched.id:"";
      if(nextId.equals(lastSelectedId))return;
      lastSelectedId=nextId;
      for(int i=0;i<BrowserHomePresets.BUILT_IN.length;i++){
        BrowserHomePresets.Preset preset=BrowserHomePresets.BUILT_IN[i];
        boolean active=preset.id.equals(nextId);
        LinearLayout tile=tiles[i];
        if(tile==null||tile.isSelected()==active)continue;
        tile.setSelected(active);
        Drawable face=active
            ?new ReferenceUi.AdaptiveSurface(activity,15,0xfff0f6ff,0xff19253a,0x520067d8,0x646da4ff,Math.max(1,Math.round(ReferenceUi.dpF(activity,1.0f))))
            :new ReferenceSurfaces.CardSurfaceDrawable(activity,15f);
        tile.setBackground(new RippleDrawable(
            ColorStateList.valueOf(ReferenceUi.tone(0x140067d8,0x246da4ff)),face,
            new ReferenceUi.AdaptiveSurface(activity,15,Color.WHITE,Color.WHITE)));
        if(labels[i]!=null)labels[i].setTextColor(active?ReferenceUi.brandBlue():ReferenceUi.inkPrimary());
        tile.setContentDescription((active?"已选主页：":"选择主页：")+preset.label+"，"+preset.domain);
        if(active&&tile.isLaidOut()&&ReferenceUi.animationsEnabled()){
          tile.animate().cancel();
          tile.setScaleX(0.965f);tile.setScaleY(0.965f);
          tile.animate().scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(ReferenceUi.SPRING_BOUNCE).start();
          if(icons[i]!=null){
            icons[i].animate().cancel();
            icons[i].setScaleX(0.84f);icons[i].setScaleY(0.84f);
            icons[i].animate().scaleX(1f).scaleY(1f).setDuration(260).setInterpolator(ReferenceUi.SPRING_BOUNCE).start();
          }
        }
      }
    }
  }

  /** Builds a 2x2 ceramic grid for the 4 built-in presets (Antigravity, ChatGPT, Claude, Gemini). */
  static LinearLayout buildBuiltInGrid(Activity activity,String selectedUrl,java.util.function.Consumer<BrowserHomePresets.Preset> onChoose){
    return new PresetGrid(activity,selectedUrl,onChoose).view;
  }

  private static TextView customSiteChip(Activity activity,BrowserHomePresets.CustomSite site,boolean active,Runnable onPick,Runnable onRemove){
    TextView chip=ReferenceUi.crisp(ReferenceUi.workspaceText(activity,site.name,12,active?ReferenceUi.brandBlue():ReferenceUi.inkPrimary(),active));
    chip.setTextSize(TypedValue.COMPLEX_UNIT_SP,12.5f);
    chip.setTypeface(active?ReferenceUi.TYPE_SEMIBOLD:ReferenceUi.TYPE_MEDIUM);
    chip.setSingleLine(true);chip.setEllipsize(TextUtils.TruncateAt.END);
    chip.setMaxWidth(DesignUi.dp(activity,168));
    chip.setPadding(DesignUi.dp(activity,12),DesignUi.dp(activity,7),DesignUi.dp(activity,12),DesignUi.dp(activity,7));
    Drawable face=new ReferenceUi.AdaptiveSurface(activity,16,
        active?0x180067d8:0xffffffff,active?0x286da4ff:0xff1d212b,
        active?0x420067d8:0x160f172a,active?0x566da4ff:0x1effffff);
    chip.setBackground(new RippleDrawable(
        ColorStateList.valueOf(ReferenceUi.tone(0x140067d8,0x246da4ff)),face,
        new ReferenceUi.AdaptiveSurface(activity,16,Color.WHITE,Color.WHITE)));
    chip.setClickable(true);chip.setFocusable(true);chip.setLongClickable(onRemove!=null);chip.setSelected(active);
    chip.setContentDescription("自定义常用主页："+site.name+"，长按可移除");
    ReferenceUi.attachPressScale(chip,0.945f);
    chip.setOnClickListener(v->{ReferenceUi.hapticTick(v);onPick.run();});
    if(onRemove!=null){
      chip.setOnLongClickListener(v->{ReferenceUi.hapticClick(v);onRemove.run();return true;});
    }
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);
    lp.setMarginEnd(DesignUi.dp(activity,7));
    chip.setLayoutParams(lp);
    return chip;
  }

  static void showSaveCustomSiteDialog(Activity activity,String url,Runnable onSaved){
    if(activity.isFinishing()||activity.isDestroyed())return;
    final String normalized;
    try{normalized=BrowserPreferences.normalizeHome(url);}
    catch(IllegalArgumentException invalid){return;}
    if(BrowserHomePresets.isBuiltIn(normalized))return;
    ReferenceUi.Modal prompt=new ReferenceUi.Modal(activity,"收藏为常用主页").subtitle(BrowserHomePresets.hostLabel(normalized));
    LinearLayout card=ReferenceUi.modalGroup(activity);
    EditText nameInput=ReferenceUi.modalInput(card,"快捷名称",BrowserHomePresets.hostLabel(normalized),"例如：DeepSeek、Grok、AI Studio",true);
    nameInput.setSingleLine(true);
    nameInput.setFilters(new InputFilter[]{new InputFilter.LengthFilter(BrowserHomePresets.MAX_CUSTOM_NAME_LEN)});
    nameInput.setImeOptions(EditorInfo.IME_ACTION_DONE);
    prompt.body.addView(card,new LinearLayout.LayoutParams(-1,-2));
    TextView err=ReferenceUi.modalErrorBanner(prompt.body);
    ReferenceUi.modalFooterNote(prompt.body,"收藏后可在全部环境的主页选择器和地址栏快捷入口一键复用。");
    prompt.buttons("取消",prompt::dismiss,"保存收藏",()->{
      try{
        List<BrowserHomePresets.CustomSite> updated=BrowserHomePresets.upsertCustomSite(
            BrowserPreferences.customHomeSites(activity),nameInput.getText().toString(),normalized);
        BrowserPreferences.saveCustomHomeSites(activity,updated);
        ReferenceUi.hapticConfirm(prompt.root);
        prompt.dismiss();
        if(onSaved!=null)onSaved.run();
      }catch(IllegalArgumentException bad){
        ReferenceUi.fieldError(nameInput,err,bad.getMessage());
        prompt.resize();
      }
    });
    prompt.show();
  }

  private static void show(Activity activity,EnvironmentSpec.Identity expected,Runnable refresh,boolean requireSameSlot){
    if(activity.isFinishing()||activity.isDestroyed())return;
    if(!current(activity,expected)||(requireSameSlot&&expected.slot!=Profiles.slot(activity))){unavailable(activity);return;}
    Context profile=Profiles.context(activity,expected.slot);
    ReferenceUi.Modal dialog=new ReferenceUi.Modal(activity,TITLE).subtitle(Profiles.display(activity,expected.slot)).asSheet();

    LinearLayout engineCard=ReferenceUi.modalGroup(activity);
    LinearLayout spec=ReferenceUi.specStrip(activity,new String[][]{
      {"浏览器内核","独立 Chromium"},{"运行引擎","Cefrium "+CefriumEngine.sdkVersion()}
    });
    int inset=DesignUi.dp(activity,12);
    LinearLayout.LayoutParams specLayout=new LinearLayout.LayoutParams(-1,-2);
    specLayout.setMargins(inset,inset,inset,DesignUi.dp(activity,2));
    engineCard.addView(spec,specLayout);
    ReferenceUi.modalFieldRow(engineCard,"内置内核",BrowserActivity.providerVersion(),true);
    dialog.body.addView(engineCard,new LinearLayout.LayoutParams(-1,-2));

    ReferenceUi.modalSection(dialog.body,"常用主页预设");
    LinearLayout presetsHost=DesignUi.column(activity);
    presetsHost.setClipChildren(false);presetsHost.setClipToPadding(false);
    dialog.body.addView(presetsHost,new LinearLayout.LayoutParams(-1,-2));

    LinearLayout customSitesHost=DesignUi.column(activity);
    dialog.body.addView(customSitesHost,new LinearLayout.LayoutParams(-1,-2));

    ReferenceUi.modalSection(dialog.body,"自定义首页网址");
    LinearLayout homeCard=ReferenceUi.modalGroup(activity);
    EditText home=ReferenceUi.mono(ReferenceUi.modalInput(homeCard,"默认首页网址",BrowserPreferences.home(profile),"支持反重力、ChatGPT、Claude、Gemini 或任意网址"));
    home.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
    home.setSingleLine(true);
    home.setImeOptions(EditorInfo.IME_ACTION_DONE);
    home.setFilters(new InputFilter[]{new InputFilter.LengthFilter(8192)});

    LinearLayout homeStatusRow=DesignUi.row(activity);
    homeStatusRow.setGravity(Gravity.CENTER_VERTICAL);
    homeStatusRow.setPadding(DesignUi.dp(activity,14),DesignUi.dp(activity,2),DesignUi.dp(activity,12),DesignUi.dp(activity,12));
    TextView homeStatus=ReferenceUi.crisp(ReferenceUi.workspaceText(activity,"",12,ReferenceUi.secondaryInk(),false));
    homeStatus.setSingleLine(true);homeStatus.setEllipsize(TextUtils.TruncateAt.END);
    homeStatusRow.addView(homeStatus,new LinearLayout.LayoutParams(0,-2,1));
    Button pinCustomBtn=ReferenceUi.link(activity,"＋ 存为常用",()->{});
    pinCustomBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP,12f);
    pinCustomBtn.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
    pinCustomBtn.setTextColor(ReferenceUi.brandBlue());
    pinCustomBtn.setMinHeight(DesignUi.dp(activity,32));pinCustomBtn.setMinimumHeight(DesignUi.dp(activity,32));
    pinCustomBtn.setPadding(DesignUi.dp(activity,10),DesignUi.dp(activity,4),DesignUi.dp(activity,10),DesignUi.dp(activity,4));
    pinCustomBtn.setBackground(new RippleDrawable(
        ColorStateList.valueOf(ReferenceUi.tone(0x140067d8,0x246da4ff)),
        new ReferenceUi.AdaptiveSurface(activity,10,0x140067d8,0x246da4ff),
        new ReferenceUi.AdaptiveSurface(activity,10,Color.WHITE,Color.WHITE)));
    ReferenceUi.attachPressScale(pinCustomBtn,0.95f);
    LinearLayout.LayoutParams pinLp=new LinearLayout.LayoutParams(-2,-2);pinLp.setMarginStart(DesignUi.dp(activity,8));
    homeStatusRow.addView(pinCustomBtn,pinLp);
    homeCard.addView(homeStatusRow,new LinearLayout.LayoutParams(-1,-2));
    dialog.body.addView(homeCard,new LinearLayout.LayoutParams(-1,-2));

    TextView problem=ReferenceUi.modalErrorBanner(dialog.body);

    PresetGrid presetGrid=new PresetGrid(activity,BrowserPreferences.home(profile),preset->{
      home.setText(preset.url);
      home.setSelection(preset.url.length());
    });
    presetsHost.addView(presetGrid.view,new LinearLayout.LayoutParams(-1,-2));

    final String[] lastCustomSig={""};
    final Runnable[] syncUi={null};
    syncUi[0]=()->{
      String raw=home.getText()==null?"":home.getText().toString();
      String normalized=BrowserHomePresets.normalizeUrlOrEmpty(raw);
      List<BrowserHomePresets.CustomSite> customSites=BrowserPreferences.customHomeSites(activity);

      presetGrid.updateSelection(normalized);

      StringBuilder cSig=new StringBuilder(normalized).append('|');
      for(BrowserHomePresets.CustomSite s:customSites)cSig.append(s.name).append('=').append(s.url).append(';');
      String nextCustomSig=cSig.toString();
      if(!nextCustomSig.equals(lastCustomSig[0])){
        lastCustomSig[0]=nextCustomSig;
        customSitesHost.removeAllViews();
        if(!customSites.isEmpty()){
          LinearLayout customWrap=DesignUi.column(activity);
          customWrap.setPadding(0,DesignUi.dp(activity,10),0,0);
          TextView cTitle=ReferenceUi.crisp(ReferenceUi.workspaceText(activity,"已收藏自定义主页（长按移除）",11,ReferenceUi.secondaryInk(),true));
          cTitle.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
          cTitle.setPadding(DesignUi.dp(activity,4),0,DesignUi.dp(activity,4),DesignUi.dp(activity,6));
          customWrap.addView(cTitle);
          HorizontalScrollView hsv=new HorizontalScrollView(activity);
          hsv.setHorizontalScrollBarEnabled(false);
          LinearLayout chipRow=DesignUi.row(activity);
          for(BrowserHomePresets.CustomSite site:customSites){
            boolean on=!normalized.isEmpty()&&normalized.equals(site.url);
            chipRow.addView(customSiteChip(activity,site,on,()->{
              home.setText(site.url);
              home.setSelection(site.url.length());
            },()->{
              BrowserPreferences.saveCustomHomeSites(activity,BrowserHomePresets.removeCustomSite(customSites,site.url));
              if(syncUi[0]!=null)syncUi[0].run();
              dialog.resize();
            }));
          }
          hsv.addView(chipRow);
          customWrap.addView(hsv,new LinearLayout.LayoutParams(-1,-2));
          customSitesHost.addView(customWrap,new LinearLayout.LayoutParams(-1,-2));
        }
      }

      BrowserHomePresets.Preset matched=BrowserHomePresets.match(normalized);
      if(matched!=null){
        homeStatus.setText(activity.getString(R.string.home_preset_match,matched.label,matched.domain));
        pinCustomBtn.setVisibility(View.GONE);
      }else if(!normalized.isEmpty()){
        boolean alreadySaved=false;
        for(BrowserHomePresets.CustomSite site:customSites){
          if(normalized.equals(site.url)){alreadySaved=true;break;}
        }
        homeStatus.setText(activity.getString(R.string.home_custom_page,BrowserHomePresets.hostLabel(normalized)));
        pinCustomBtn.setVisibility(alreadySaved?View.GONE:View.VISIBLE);
      }else{
        homeStatus.setText(R.string.home_default_hint);
        pinCustomBtn.setVisibility(View.GONE);
      }
    };

    pinCustomBtn.setOnClickListener(v->{
      ReferenceUi.hapticTick(v);
      String raw=home.getText()==null?"":home.getText().toString();
      showSaveCustomSiteDialog(activity,raw,()->{
        if(syncUi[0]!=null)syncUi[0].run();
        dialog.resize();
      });
    });

    home.addTextChangedListener(new TextWatcher(){
      @Override public void beforeTextChanged(CharSequence s,int start,int count,int after){}
      @Override public void onTextChanged(CharSequence s,int start,int before,int count){}
      @Override public void afterTextChanged(Editable s){
        if(problem.getVisibility()==View.VISIBLE){
          problem.setVisibility(View.GONE);
          dialog.resize();
        }
        if(syncUi[0]!=null)syncUi[0].run();
      }
    });

    LinearLayout actionsCard=ReferenceUi.modalGroup(activity);
    CompoundButton restoreTabsSwitch=ReferenceUi.modalSwitchRow(actionsCard,"重开后恢复上次标签页",BrowserPreferences.restoreTabs(profile));
    LinearLayout.LayoutParams actionsLayout=new LinearLayout.LayoutParams(-1,-2);
    actionsLayout.topMargin=DesignUi.dp(activity,10);
    dialog.body.addView(actionsCard,actionsLayout);

    syncUi[0].run();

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
        dialog.dismiss();
        if(refresh!=null)refresh.run();
      }catch(Exception changed){ReferenceUi.fieldError(null,problem,"环境已变化或暂时无法保存，请重新打开浏览器设置。");ReferenceUi.hapticReject(dialog.root);dialog.resize();}
    });
    dialog.show();
    ReferenceUi.staggerReveal(presetGrid.view,28,120);
  }
}
