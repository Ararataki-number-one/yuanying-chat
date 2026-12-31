package local.pocketchat;

import android.app.*;
import android.content.*;
import android.content.res.*;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.*;
import android.os.Build;
import android.view.*;
import android.widget.*;
import java.util.*;

/** App-wide, event-driven appearance. Never recreates a browser or reloads a document. */
final class AppAppearance {
  static final String KEY="appearanceMode";
  static final String[] MODES={AppearanceColors.SYSTEM,AppearanceColors.LIGHT,AppearanceColors.DARK,AppearanceColors.WARM};
  static final String[] LABELS={"跟随系统","原装极简浅色","曜石深色","暖砂创作者"};
  private static int currentPalette=AppearanceColors.DAY;
  private static String mode="system";
  private static boolean dark;
  private static boolean installed;
  private static boolean paletteReady;
  private static int loadTicket;
  private static final java.util.concurrent.ExecutorService IO =
      java.util.concurrent.Executors.newSingleThreadExecutor(r -> new Thread(r,"appearance-read"));
  private static final android.os.Handler UI=new android.os.Handler(android.os.Looper.getMainLooper());
  private static boolean lastSystemNight;
  private static final Set<Activity> activities=Collections.newSetFromMap(new WeakHashMap<>());
  private static final Set<Dialog> dialogs=Collections.newSetFromMap(new WeakHashMap<>());
  static boolean dark(){return dark;}
  static boolean warm(){return currentPalette==AppearanceColors.SAND;}
  static int paletteId(){return currentPalette;}
  static void showPicker(Activity a){AppearancePicker.show(a);}
  private static final String WEB_SYNC="syncWebAppearance";
  private static boolean syncWeb=true,webDark;
  private static final String DIFFUSION="glassDiffusion", REDUCE="reduceTransparency";
  private static float glassDiffusion=0.5f;
  private static boolean reduceTransparency;
  static float glassDiffusion(){return glassDiffusion;}
  static boolean reduceTransparency(){return reduceTransparency;}
  private static float normalizeDiffusion(float value){
    return Float.isFinite(value)?Math.max(0f,Math.min(1f,value)):0.5f;
  }
  static void setGlassDiffusion(Context context,float value){
    float next=normalizeDiffusion(value);
    if(next!=glassDiffusion)saveAppearance(context,DIFFUSION,Float.toString(next));
  }
  static void setReduceTransparency(Context context,boolean value){
    if(value!=reduceTransparency)saveAppearance(context,REDUCE,Boolean.toString(value));
  }
  static boolean syncWeb(){return syncWeb;}
  static boolean webDark(){return webDark;}
  static void syncWeb(Context context,boolean enabled){
    saveAppearance(context,WEB_SYNC,String.valueOf(enabled));
  }
  private static void saveAppearance(Context context,String key,String value){
    AppSettings.put(context,key,value);
    refresh(context,null,true);
    context.sendBroadcast(new Intent(context.getPackageName()+".APPEARANCE_CHANGED").setPackage(context.getPackageName()));
  }
  static void resizeSheets(Activity owner){
    for(Dialog d:new ArrayList<>(dialogs)){
      if(d instanceof ReferenceModal&&d.isShowing()&&((ReferenceModal)d).a==owner){
        ReferenceModal modal=(ReferenceModal)d;
        modal.root.post(()->{if(modal.isShowing())modal.resize();});
      }
    }
  }
  static String mode(){return mode;}
  static String label(){return LABELS[Arrays.asList(MODES).indexOf(mode)];}
  static int color(int value){return AppearanceColors.color(value,currentPalette);}
  static int text(int value){return AppearanceColors.text(value,currentPalette);}
  static int theme(){return dark?R.style.AppThemeDark:warm()?R.style.AppThemeWarm:R.style.AppThemeLight;}
  private static int alertTheme(){return dark?R.style.ChatDialogDark:warm()?R.style.ChatDialogWarm:R.style.ChatDialogTheme;}
  static void install(Application app){
    // UI preferences belong to the application's own activity processes.
    if(android.os.Process.myUid()!=app.getApplicationInfo().uid)return;
    if(!AppearanceColors.ownsUi(app.getPackageName(),Application.getProcessName()))return;
    installed=true;
    AppLanguage.cacheFrom(app.getString(R.string.app_ui_language));
    refresh(app,null,true);
    IntentFilter filter=new IntentFilter(app.getPackageName()+".APPEARANCE_CHANGED");
    BroadcastReceiver receiver=new BroadcastReceiver(){@Override public void onReceive(Context c,Intent i){refresh(c,null,true);}};
    if(Build.VERSION.SDK_INT>=33)app.registerReceiver(receiver,filter,Context.RECEIVER_NOT_EXPORTED);else app.registerReceiver(receiver,filter);
  }
  static void choose(Context a,String value){
    String selected=AppearanceColors.mode(value);if(selected.equals(mode))return;
    saveAppearance(a,KEY,selected);
  }
  static void refresh(Context context){refresh(context,null,false);}
  static void refresh(Context context,Configuration overrideConfig){refresh(context,overrideConfig,false);}
  private static void refresh(Context context,Configuration overrideConfig,boolean forceDisk){
    if(!installed)return;
    if(forceDisk){
      Context app=context.getApplicationContext();
      int ticket=++loadTicket;
      IO.execute(()->{
        try{
          Map<String,String> settings=AppSettings.read(app,KEY,WEB_SYNC,DIFFUSION,REDUCE,"starBackground",AppLanguage.SETTING);
          UI.post(()->{if(ticket==loadTicket)applySettings(app,null,settings);});
        }catch(RuntimeException ignored){/* Retain platform defaults until the next refresh. */}
      });
    }
    applySettings(context,overrideConfig,null);
  }
  private static void applySettings(Context context,Configuration overrideConfig,Map<String,String> all){
    Configuration cfg=overrideConfig!=null?overrideConfig:context.getResources().getConfiguration();
    boolean system=(cfg.uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_YES;
    if(all==null&&paletteReady&&system==lastSystemNight)return;
    lastSystemNight=system;
    String selected;
    boolean sync;
    float diffusion=0.5f;
    boolean reduced;
    boolean languageChanged=false;
    if(all!=null){
      DesignUi.Stars.setting(AppSettings.bool(all,"starBackground",false));
      selected=AppearanceColors.mode(AppSettings.str(all,KEY,"system"));
      sync=AppSettings.bool(all,WEB_SYNC,true);
      try{diffusion=normalizeDiffusion(Float.parseFloat(AppSettings.str(all,DIFFUSION,"0.5")));}
      catch(NumberFormatException ignored){}
      reduced=AppSettings.bool(all,REDUCE,false);
      String prevLang=AppLanguage.currentUiLanguage(context);
      AppLanguage.cacheFrom(AppSettings.str(all,AppLanguage.SETTING,context.getString(R.string.app_ui_language)));
      languageChanged=!prevLang.equals(AppLanguage.currentUiLanguage(context));
    }else{
      selected=mode;
      sync=syncWeb;
      diffusion=glassDiffusion;
      reduced=reduceTransparency;
    }
    int next=AppearanceColors.palette(selected,system);
    boolean pagesDark=sync?next==AppearanceColors.NIGHT:system;
    boolean materialChanged=glassDiffusion!=diffusion||reduceTransparency!=reduced;
    glassDiffusion=diffusion;reduceTransparency=reduced;
    boolean changed=next!=currentPalette||!selected.equals(mode)||syncWeb!=sync||webDark!=pagesDark;
    syncWeb=sync;webDark=pagesDark;
    mode=selected;currentPalette=next;dark=next==AppearanceColors.NIGHT;
    if(!paletteReady||changed){palette();paletteReady=true;}
    if(changed||materialChanged||languageChanged)PocketThemeState.changed();
    if(!changed)return;
    for(Activity a:new ArrayList<>(activities))if(!a.isDestroyed()){
      a.setTheme(theme());window(a.getWindow());apply(a.getWindow().getDecorView());
      if(a instanceof ThemedActivity)((ThemedActivity)a).onAppearanceChanged();
      if(a instanceof BrowserActivity)((BrowserActivity)a).syncDarkMode();
    }
    for(Dialog d:new ArrayList<>(dialogs))if(d.isShowing()){dialogWindow(d);apply(d.getWindow().getDecorView(),true);}
  }
  private static void palette(){
    DesignUi.BG=color(0xfff4f7fb);DesignUi.CARD=color(Color.WHITE);DesignUi.FIELD=color(0xfff8fafc);DesignUi.LINE=color(0xffe0e7f0);
    DesignUi.TEXT=color(0xff172033);DesignUi.MUTED=color(0xff64748b);DesignUi.BLUE=DesignUi.CYAN=DesignUi.PURPLE=color(0xff2468f2);DesignUi.GREEN=color(0xff16845b);DesignUi.RED=color(0xffc93747);
    DesignUi.GLASS_INK=DesignUi.TEXT;DesignUi.GLASS_MUTED=(DesignUi.TEXT&0x00ffffff)|0xd6000000;
    ReferenceUi.BG=DesignUi.BG;ReferenceUi.CHAT_BG=color(0xfff9fbfe);ReferenceUi.WHITE=DesignUi.CARD;ReferenceUi.TEXT=DesignUi.TEXT;
    ReferenceUi.MUTED=DesignUi.MUTED;ReferenceUi.LINE=DesignUi.LINE;ReferenceUi.BLUE=DesignUi.BLUE;ReferenceUi.BLUE_SOFT=color(0xffedf4ff);ReferenceUi.GREEN=DesignUi.GREEN;ReferenceUi.ORANGE=color(0xffa96c0a);ReferenceUi.RED=DesignUi.RED;
    Ui.INK=color(0xff1e293b);Ui.MUTED=DesignUi.MUTED;Ui.PAPER=color(0xfff4f6fa);Ui.SOFT=color(0xffeaf1ff);
  }
  static void attach(Activity a){refresh(a);activities.add(a);a.setTheme(theme());}
  static void detach(Activity a){activities.remove(a);}
  static void window(Window w){
    if(w==null)return;
    Window.Callback owner=w.getCallback();
    boolean edge=owner instanceof WindowHomeActivity||owner instanceof DownloadCenterActivity
        ||owner instanceof AppSettingsActivity||owner instanceof EnvironmentConfigBackupActivity
        ||owner instanceof BrandLaunchActivity||owner instanceof NetworkImportActivity
        ||owner instanceof AppUpdateActivity||owner instanceof EnvironmentResetActivity||owner instanceof EnvironmentDeleteActivity
        ||owner instanceof MainActivity&&((MainActivity)owner).hub!=null&&((MainActivity)owner).hub.ownsInsets();
    if(edge)w.setDecorFitsSystemWindows(false);
    w.setStatusBarColor(edge?Color.TRANSPARENT:ReferenceUi.CHAT_BG);
    w.setNavigationBarColor(edge?Color.TRANSPARENT:DesignUi.CARD);
    int flags=View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
    View decor=w.getDecorView();decor.setSystemUiVisibility(dark?decor.getSystemUiVisibility()&~flags:decor.getSystemUiVisibility()|flags);
    w.setNavigationBarContrastEnforced(false);w.setStatusBarContrastEnforced(false);decor.setForceDarkAllowed(false);
    Runnable applyBars=()->{
      androidx.core.view.WindowInsetsControllerCompat ctrl=androidx.core.view.WindowCompat.getInsetsController(w,decor);
      ctrl.setAppearanceLightStatusBars(!dark);
      ctrl.setAppearanceLightNavigationBars(!dark);
    };
    applyBars.run();
    decor.post(applyBars);
    int windowBg=edge?(dark?0xFF000000:warm()?0xFFF4EFE6:0xFFF2F2F7):DesignUi.BG;
    w.setBackgroundDrawable(new ColorDrawable(windowBg));
  }
  static void watch(Dialog d){dialogs.add(d);}
  static void dialogBlur(Window window,Context context){
    int radius=Ui.dp(context,18);
    WindowManager.LayoutParams attributes=window.getAttributes();
    attributes.flags|=WindowManager.LayoutParams.FLAG_BLUR_BEHIND;
    attributes.setBlurBehindRadius(radius);
    window.setAttributes(attributes);
    window.setBackgroundBlurRadius(radius);
  }
  static void shown(Dialog d){watch(d);dialogWindow(d);apply(d.getWindow().getDecorView(),true);NativeControls.form(d.getWindow().getDecorView());}
  // Framework/OEM dialogs don't expose their optional title ID in android.R.
  @android.annotation.SuppressLint("DiscouragedApi")
  private static int platformAlertTitle(Context c){
    return c.getResources().getIdentifier("alertTitle","id","android");
  }
  private static void dialogWindow(Dialog d){
    if(d.getWindow()==null)return;
    d.getContext().setTheme(d instanceof AlertDialog?alertTheme():theme());
    d.getWindow().addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
    d.getWindow().setStatusBarColor(Color.TRANSPARENT);d.getWindow().setNavigationBarColor(Color.TRANSPARENT);
    if(d instanceof ReferenceModal){
      d.getWindow().setDimAmount(dark?.64f:.56f);
      ((ReferenceModal)d).footerBoundaryColor.setColor(ReferenceUi.dividerColor());
    }
    if(d instanceof AlertDialog){
      AlertDialog ad=(AlertDialog)d;
      Context ctx=ad.getContext();
      ad.getWindow().setBackgroundDrawable(new ReferenceUi.CardSurfaceDrawable(ctx,24f,0xfff2f3f6,0xff121318));
      ad.getWindow().setDimAmount(dark?.64f:.56f);
      dialogBlur(ad.getWindow(),ctx);
      int titleId=platformAlertTitle(ctx);
      if(titleId!=0){
        View tv=ad.findViewById(titleId);
        if(tv instanceof TextView){
          TextView title=(TextView)tv;
          title.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,18.5f);
          title.setTypeface(ReferenceUi.TYPE_TITLE);
          title.setLetterSpacing(-0.020f);
          title.setTextColor(ReferenceUi.inkPrimary());
          ReferenceUi.crisp(title);
        }
      }
      int[] ids={AlertDialog.BUTTON_NEUTRAL,AlertDialog.BUTTON_NEGATIVE,AlertDialog.BUTTON_POSITIVE};
      ViewParent barParent=null;
      int gap=Ui.dp(ctx,8);
      for(int id:ids){
        Button btn=ad.getButton(id);
        if(btn==null||btn.getVisibility()!=View.VISIBLE)continue;
        boolean primary=id==AlertDialog.BUTTON_POSITIVE;
        String label=btn.getText()==null?"":btn.getText().toString();
        boolean destructive=ReferenceUi.isDestructiveLabel(label);
        ReferenceUi.stylePill(btn,primary,destructive);
        btn.setMinHeight(Ui.dp(ctx,44));btn.setMinimumHeight(Ui.dp(ctx,44));
        btn.setPadding(Ui.dp(ctx,16),Ui.dp(ctx,8),Ui.dp(ctx,16),Ui.dp(ctx,8));
        if(btn.getLayoutParams() instanceof ViewGroup.MarginLayoutParams){
          ViewGroup.MarginLayoutParams lp=(ViewGroup.MarginLayoutParams)btn.getLayoutParams();
          lp.setMarginStart(gap);
          btn.setLayoutParams(lp);
        }
        if(barParent==null)barParent=btn.getParent();
      }
      if(barParent instanceof View){
        View bar=(View)barParent;
        bar.setPadding(Ui.dp(ctx,12),Ui.dp(ctx,8),Ui.dp(ctx,18),Ui.dp(ctx,16));
      }
    }
    int flags=View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;View decor=d.getWindow().getDecorView();
    decor.setSystemUiVisibility(dark?decor.getSystemUiVisibility()&~flags:decor.getSystemUiVisibility()|flags);
    decor.setForceDarkAllowed(false);
    if(d.getWindow().getInsetsController()!=null)
      d.getWindow().getInsetsController().setSystemBarsAppearance(dark?0:WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS|WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS|WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS);
  }
  static AlertDialog.Builder dialog(Context c){
    return new AlertDialog.Builder(c,alertTheme()){
      @Override public AlertDialog create(){AlertDialog d=super.create();watch(d);d.getWindow().getDecorView().addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
        @Override public void onViewAttachedToWindow(View v){shown(d);}
        @Override public void onViewDetachedFromWindow(View v){}
      });return d;}
    };
  }
  /** Called only on an appearance event / initial window presentation, not each frame. */
  static void apply(View v){
    apply(v,v.getContext() instanceof AppUpdateActivity || v.getContext() instanceof EnvironmentConfigBackupActivity);
  }
  private static void apply(View v,boolean secondary){
    if(v instanceof com.cefrium.CefriumSurfaceContainer||v instanceof androidx.compose.ui.platform.ComposeView)return;
    NativeControls.prepare(v,secondary);
    drawable(v.getBackground());
    if(v instanceof TextView){
      TextView t=(TextView)v;
      if(Boolean.TRUE.equals(t.getTag(ReferenceControls.HOROLOGY_PRIMARY_PILL_TAG))){
        t.setTextColor(ReferenceUi.primaryOnSolid());
      }else{
        t.setTextColor(colors(t.getTextColors(),true));
      }
      t.setHintTextColor(colors(t.getHintTextColors(),true));t.setLinkTextColor(colors(t.getLinkTextColors(),true));
      for(Drawable icon:t.getCompoundDrawables())drawable(icon);
      for(Drawable icon:t.getCompoundDrawablesRelative())drawable(icon);
    }
    if(v instanceof ImageView&&((ImageView)v).getDrawable() instanceof Ui.Icon)drawable(((ImageView)v).getDrawable());
    if(v instanceof CompoundButton control){
      control.setButtonTintList(controlColors());
      if(secondary)ReferenceUi.styleSwitch(control);
      else ReferenceControls.styleSwitch(control,controlColors(),new ColorStateList(
          new int[][]{{android.R.attr.state_checked},{}},new int[]{color(0xff8fb4ff),DesignUi.LINE}));
    }
    if(v instanceof ProgressBar){
      ProgressBar pb=(ProgressBar)v;
      pb.setIndeterminateTintList(ColorStateList.valueOf(secondary?ReferenceUi.brandAccent():DesignUi.BLUE));
      if(!Integer.valueOf(ReferenceUi.HOROLOGY_PROGRESS_TAG).equals(pb.getTag())){
        pb.setProgressTintList(ColorStateList.valueOf(secondary?ReferenceUi.brandAccent():DesignUi.BLUE));
      }
    }
    if(v instanceof ViewGroup){ViewGroup group=(ViewGroup)v;for(int i=0;i<group.getChildCount();i++)apply(group.getChildAt(i),secondary);}
    v.invalidate();
  }
  private static ColorStateList controlColors(){return new ColorStateList(new int[][]{{-android.R.attr.state_enabled},{android.R.attr.state_checked},{}},new int[]{DesignUi.LINE,DesignUi.BLUE,DesignUi.MUTED});}
  private static ColorStateList colors(ColorStateList source,boolean foreground){
    if(source==null)return ColorStateList.valueOf(DesignUi.TEXT);
    int[][] states={{-android.R.attr.state_enabled},{android.R.attr.state_pressed},{android.R.attr.state_checked},{android.R.attr.state_selected},{android.R.attr.state_focused},{}};
    int[] values=new int[states.length];for(int i=0;i<values.length;i++){
      // A query containing only "pressed" (or no states) also matches a
      // disabled selector. Enabled samples must carry their enabled state.
      int[] query;
      if(i==0)query=states[i];
      else{query=new int[states[i].length+2];query[0]=android.R.attr.state_enabled;query[1]=android.R.attr.state_window_focused;System.arraycopy(states[i],0,query,2,states[i].length);}
      int value=source.getColorForState(query,source.getDefaultColor());values[i]=foreground?text(value):color(value);
    }return new ColorStateList(states,values);
  }
  private static void drawable(Drawable d){
    if(d instanceof ReferenceSurfaces.AdaptiveSurface)((ReferenceSurfaces.AdaptiveSurface)d).sync();
    else if(d instanceof NativeControls.Field)((NativeControls.Field)d).refresh();
    else if(d instanceof GlassRipple)((GlassRipple)d).refresh();
    else if(d instanceof LiquidGlassDrawable)((LiquidGlassDrawable)d).refresh();
    else if(d instanceof Surface)((Surface)d).refresh();
    else if(d instanceof ColorDrawable)((ColorDrawable)d).setColor(color(((ColorDrawable)d).getColor()));
    else if(d instanceof Ui.Icon){Ui.Icon icon=(Ui.Icon)d;icon.color=text(icon.color);icon.invalidateSelf();}
    if(d instanceof LayerDrawable){LayerDrawable layers=(LayerDrawable)d;for(int i=0;i<layers.getNumberOfLayers();i++)drawable(layers.getDrawable(i));}
    else if(d instanceof InsetDrawable)drawable(((InsetDrawable)d).getDrawable());
  }
  static final class Surface extends GradientDrawable {
    int fill,border,width;
    Surface(int fill){this.fill=fill;refresh();}
    @Override public void setStroke(int width,int border){this.width=width;this.border=border;super.setStroke(width,color(border));}
    void refresh(){super.setColor(color(fill));super.setStroke(width,color(border));invalidateSelf();}
  }
  /** Keeps the shared material on the existing appearance/ripple path. */
  static final class Glass extends LiquidGlassDrawable {
    Glass(Context c,int radius){super(c,radius);}
  }
  /** Preserve native state/visibility dispatch; liquid content owns its visible feedback. */
  static final class GlassRipple extends RippleDrawable {
    private final LiquidGlassDrawable material;
    private final Rect opticalDirtyBounds=new Rect();
    GlassRipple(Drawable content,Drawable mask){
      super(ColorStateList.valueOf(content instanceof LiquidGlassDrawable?Color.TRANSPARENT:ink()),content,mask);
      material=content instanceof LiquidGlassDrawable?(LiquidGlassDrawable)content:null;
    }
    @Override public Rect getDirtyBounds(){
      if(material==null)return super.getDirtyBounds();
      // RippleDrawable clips its content to its dirty bounds. Include the
      // material's optical margin while keeping the touch mask unchanged.
      opticalDirtyBounds.set(super.getDirtyBounds());
      opticalDirtyBounds.union(material.getDirtyBounds());return opticalDirtyBounds;
    }
    @Override public void setHotspot(float x,float y){
      super.setHotspot(x,y);
      // RippleDrawable consumes hotspots instead of forwarding them to content.
      if(material!=null)material.setHotspot(x,y);
    }
    private static int ink(){return dark()?0x24ffffff:0x18000000;}
    void refresh(){setColor(ColorStateList.valueOf(material==null?ink():Color.TRANSPARENT));}
  }
}
