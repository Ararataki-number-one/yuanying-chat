package local.pocketchat;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.Build;
import android.text.Layout;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.*;
import android.view.animation.PathInterpolator;
import android.widget.*;

/** Shared native UI tokens, typography, haptics, insets, and compatibility facade for ReferenceSurfaces / ReferenceControls / ReferenceModal. */
final class ReferenceUi {
  static int BG=DesignUi.BG,CHAT_BG=0xfff9fbfe,WHITE=0xffffffff,TEXT=DesignUi.TEXT,
    MUTED=DesignUi.MUTED,LINE=DesignUi.LINE,BLUE=DesignUi.BLUE,BLUE_SOFT=0xffedf4ff,
    GREEN=DesignUi.GREEN,ORANGE=0xffa96c0a,RED=DesignUi.RED;
  static final int PAGE_TITLE_SIZE=30,CARD_TITLE_SIZE=16,EMPTY_TITLE_SIZE=18,
    BODY_SIZE=14,SECONDARY_SIZE=12,STATUS_SIZE=11,ACTION_SIZE=13,TAB_SIZE=14;
  static final int HOROLOGY_PROGRESS_TAG=ReferenceControls.HOROLOGY_PROGRESS_TAG;

  static int dp(Context c,int n){return Ui.dp(c,n);}
  static float dpF(Context c,float n){return n*c.getResources().getDisplayMetrics().density;}
  static TextView text(Context c,String value,int size,int color,boolean strong){TextView v=DesignUi.text(c,value,size,color);if(strong)v.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));return v;}
  static TextView workspaceText(Context c,String value,int size,int color,boolean strong){TextView view=text(c,value,size,color,strong);readable(view);return view;}
  /** Include the actual CJK fallback metrics, including on enlarged labels. */
  static void readable(TextView view){
    view.setIncludeFontPadding(true);
    if(Build.VERSION.SDK_INT>=28)view.setFallbackLineSpacing(true);
    view.setLineSpacing(dp(view.getContext(),2),1f);
  }
  static void single(TextView v){v.setSingleLine(true);v.setEllipsize(TextUtils.TruncateAt.END);}
  static Drawable surface(Context c,int color,int radius,int border){return DesignUi.surface(c,color,radius,border);}
  static Button button(Context c,String label,boolean primary,Runnable run){return DesignUi.button(c,label,primary,run);}
  static Button iconButton(Context c,String glyph,String label,Runnable run){Button b=new Ui.IconButton(c,glyph,label,false);b.setOnClickListener(v->run.run());b.setMinimumHeight(dp(c,48));b.setMinimumWidth(dp(c,48));return b;}
  static Button small(Context c,String label,boolean primary,Runnable run){Button b=button(c,label,false,run);b.setTextSize(13);b.setTextColor(primary?BLUE:TEXT);b.setPadding(dp(c,13),0,dp(c,13),0);b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x182468f2),new InsetDrawable(surface(c,primary?BLUE_SOFT:DesignUi.FIELD,12,Color.TRANSPARENT),0,dp(c,6),0,dp(c,6)),null));b.setPadding(dp(c,13),0,dp(c,13),0);return b;}
  static Button link(Context c,String label,Runnable run){Button b=button(c,label,false,run);b.setTextColor(BLUE);b.setPadding(dp(c,4),0,dp(c,4),0);b.setBackground(Ui.ripple(c,Color.TRANSPARENT,9));return b;}
  static Button more(Context c,Runnable run){Button b=new Ui.IconButton(c,"more","更多",false);b.setOnClickListener(v->run.run());b.setMinHeight(dp(c,48));b.setMinimumHeight(dp(c,48));return b;}

  static final PathInterpolator DAMPED=new PathInterpolator(0.2f,0f,0f,1f);
  static final PathInterpolator SPRING_OUT=new PathInterpolator(0.18f,1f,0.32f,1f);
  static final android.view.animation.OvershootInterpolator SPRING_BOUNCE=new android.view.animation.OvershootInterpolator(1.15f);
  static final Typeface TYPE_DISPLAY=buildType(700),TYPE_TITLE=buildType(650),TYPE_SEMIBOLD=buildType(600),
      TYPE_MEDIUM=buildType(500),TYPE_REGULAR=buildType(400),TYPE_MONO=buildMono();
  private static Typeface buildType(int weight){
    if(Build.VERSION.SDK_INT>=28)return Typeface.create(Typeface.DEFAULT,weight,false);
    return Typeface.create(weight>=600?"sans-serif-medium":"sans-serif",weight>=650?Typeface.BOLD:Typeface.NORMAL);
  }
  private static Typeface buildMono(){
    if(Build.VERSION.SDK_INT>=28)return Typeface.create(Typeface.MONOSPACE,500,false);
    return Typeface.MONOSPACE;
  }
  static Typeface type(int weight){
    if(weight>=700)return TYPE_DISPLAY;
    if(weight>=650)return TYPE_TITLE;
    if(weight>=600)return TYPE_SEMIBOLD;
    if(weight>=500)return TYPE_MEDIUM;
    return TYPE_REGULAR;
  }

  /** Single-line titles, buttons, chips and labels: remove extra font padding for optical centering. */
  static <T extends TextView> T crisp(T view){
    view.setIncludeFontPadding(false);
    if(Build.VERSION.SDK_INT>=28)view.setFallbackLineSpacing(true);
    view.setLineSpacing(0f,1f);
    return view;
  }
  @android.annotation.SuppressLint("InlinedApi")
  static void balancedBreaks(TextView view){
    // Natural greedy CJK wrapping avoids slicing 2-char Chinese words with lopsided right whitespace.
    view.setBreakStrategy(android.graphics.text.LineBreaker.BREAK_STRATEGY_SIMPLE);
  }
  /** Multi-line CJK prose and banners: airy 1.45x line height + balanced wrapping to eliminate orphans. */
  static <T extends TextView> T prose(T view){
    view.setIncludeFontPadding(false);
    if(Build.VERSION.SDK_INT>=28)view.setFallbackLineSpacing(true);
    view.setLineSpacing(dpF(view.getContext(),3.5f),1.08f);
    balancedBreaks(view);
    view.setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NONE);
    return view;
  }
  static <T extends TextView> T tabular(T view){view.setFontFeatureSettings("tnum");return view;}
  static <T extends TextView> T mono(T view){
    view.setTypeface(TYPE_MONO);
    view.setFontFeatureSettings("tnum, zero");
    view.setLetterSpacing(-0.015f);
    return view;
  }
  static TextView displayTitle(Context c,String value,boolean subPage){
    TextView v=new TextView(c);v.setText(value);
    v.setTextSize(TypedValue.COMPLEX_UNIT_SP,subPage?22.5f:32f);
    v.setTypeface(TYPE_DISPLAY);v.setLetterSpacing(subPage?-0.026f:-0.032f);
    v.setTextColor(inkPrimary());crisp(v);
    if(Build.VERSION.SDK_INT>=28)v.setAccessibilityHeading(true);
    return v;
  }
  static TextView heroTitle(Context c,String value){
    TextView v=new TextView(c);v.setText(value);
    v.setTextSize(TypedValue.COMPLEX_UNIT_SP,18.5f);
    v.setTypeface(TYPE_TITLE);v.setLetterSpacing(-0.020f);
    v.setTextColor(inkPrimary());crisp(v);return v;
  }
  static TextView cardTitle(Context c,String value){
    TextView v=new TextView(c);v.setText(value);
    v.setTextSize(TypedValue.COMPLEX_UNIT_SP,16.5f);
    v.setTypeface(TYPE_SEMIBOLD);v.setLetterSpacing(-0.015f);
    v.setTextColor(inkPrimary());crisp(v);return v;
  }
  static TextView subTitle(Context c,String value,boolean subPage){
    TextView v=new TextView(c);v.setText(value);
    v.setTextSize(TypedValue.COMPLEX_UNIT_SP,subPage?12.5f:13f);
    v.setTypeface(TYPE_REGULAR);v.setLetterSpacing(0.003f);
    v.setTextColor(secondaryInk());crisp(v);single(v);return v;
  }

  static void hapticTick(View v){if(v!=null)v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);}
  static void hapticClick(View v){if(v!=null)v.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK);}
  static void hapticConfirm(View v){if(v!=null)v.performHapticFeedback(Build.VERSION.SDK_INT>=30?HapticFeedbackConstants.CONFIRM:HapticFeedbackConstants.VIRTUAL_KEY);}
  static boolean animationsEnabled(){return ValueAnimator.areAnimatorsEnabled();}
  static final android.view.animation.OvershootInterpolator POP=new android.view.animation.OvershootInterpolator(1.6f);
  private static final int STAGGER_DONE_TAG=0x50435354;
  private static final int PRESS_SCALE_TAG=0x50435053;

  /** Tactile press compression with elastic spring rebound respecting reduced-motion; never consumes touch events. */
  @android.annotation.SuppressLint("ClickableViewAccessibility") // Framework dispatch still owns every click.
  static void attachPressScale(View v,float downScale){
    if(v==null||Boolean.TRUE.equals(v.getTag(PRESS_SCALE_TAG)))return;
    v.setTag(PRESS_SCALE_TAG,Boolean.TRUE);
    v.setOnTouchListener((view,ev)->{
      if(!view.isEnabled()||!animationsEnabled())return false;
      int act=ev.getActionMasked();
      if(act==MotionEvent.ACTION_DOWN){
        view.animate().cancel();
        view.animate().scaleX(downScale).scaleY(downScale).setDuration(70).setInterpolator(DAMPED).start();
      }else if(act==MotionEvent.ACTION_UP||act==MotionEvent.ACTION_CANCEL){
        view.animate().cancel();
        view.animate().scaleX(1f).scaleY(1f).setDuration(235).setInterpolator(SPRING_BOUNCE).start();
      }
      return false;
    });
    v.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){
      @Override public void onViewAttachedToWindow(View view){}
      @Override public void onViewDetachedFromWindow(View view){
        view.animate().cancel();
        view.setScaleX(1f);view.setScaleY(1f);
      }
    });
  }

  /** Crisp small-object pop for checkmarks and badges when toggled on. */
  static void popCheck(View v){
    if(v==null||!animationsEnabled())return;
    v.animate().cancel();
    v.setScaleX(0.62f);v.setScaleY(0.62f);v.setAlpha(0f);
    v.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(190).setInterpolator(POP).start();
  }

  /** One-shot gentle entrance stagger for freshly opened sheet/card stacks; never replays on re-render. */
  static void staggerReveal(ViewGroup container,int stepMs,int maxDelayMs){
    if(container==null||!animationsEnabled()||Boolean.TRUE.equals(container.getTag(STAGGER_DONE_TAG)))return;
    container.setTag(STAGGER_DONE_TAG,Boolean.TRUE);
    float offset=dpF(container.getContext(),8f);
    int visibleIdx=0;
    for(int i=0;i<container.getChildCount();i++){
      View child=container.getChildAt(i);
      if(child.getVisibility()!=View.VISIBLE)continue;
      int delay=Math.min(maxDelayMs,visibleIdx*stepMs);
      visibleIdx++;
      child.setAlpha(0f);
      child.setTranslationY(offset);
      child.setScaleX(0.986f);
      child.setScaleY(0.986f);
      child.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
          .setStartDelay(delay).setDuration(235).setInterpolator(SPRING_OUT).start();
    }
  }

  /** Silky directional micro-glide for workspace page swaps, wizard steps, and tab switches. */
  static void animateContentReveal(View view,int direction){
    if(view==null||!animationsEnabled())return;
    view.animate().cancel();
    float dx=direction==0?0f:dpF(view.getContext(),direction>0?12f:-12f);
    float dy=direction==0?dpF(view.getContext(),5f):0f;
    view.setAlpha(0f);
    view.setTranslationX(dx);
    view.setTranslationY(dy);
    view.animate().alpha(1f).translationX(0f).translationY(0f)
        .setDuration(205).setInterpolator(SPRING_OUT).start();
  }

  /** One-shot rhythmic fill reveal across segmented capacity bars. */
  static void animateCapacitySegments(ViewGroup rail){
    if(rail==null||!animationsEnabled()||Boolean.TRUE.equals(rail.getTag(STAGGER_DONE_TAG)))return;
    rail.setTag(STAGGER_DONE_TAG,Boolean.TRUE);
    int n=rail.getChildCount();
    for(int i=0;i<n;i++){
      View seg=rail.getChildAt(i);
      seg.setAlpha(0.35f);
      seg.setScaleY(0.45f);
      seg.animate().alpha(1f).scaleY(1f)
          .setStartDelay(Math.min(160,i*20)).setDuration(210).setInterpolator(SPRING_OUT).start();
    }
  }

  /** Seamless dock-anchored crossfade when switching top-level workspace activities. */
  @SuppressWarnings("deprecation")
  static void applyTabCrossfade(Activity a){
    if(a==null)return;
    if(!animationsEnabled()){a.overridePendingTransition(0,0);return;}
    a.overridePendingTransition(R.anim.tab_fade_in,R.anim.tab_fade_out);
  }

  /** Smooth slide + fade visibility toggle for collapsible toolbars (find bar, selection bar, congestion bar). */
  static void animateSlideVisibility(View v,boolean show,float offsetDp){
    if(v==null)return;
    if(!animationsEnabled()){
      v.animate().cancel();
      v.setAlpha(1f);v.setTranslationY(0f);
      v.setVisibility(show?View.VISIBLE:View.GONE);
      return;
    }
    float dy=dpF(v.getContext(),offsetDp);
    if(show){
      if(v.getVisibility()==View.VISIBLE&&v.getAlpha()>=0.99f&&Math.abs(v.getTranslationY())<0.5f)return;
      v.animate().cancel();
      v.setVisibility(View.VISIBLE);
      v.setAlpha(0f);
      v.setTranslationY(dy);
      v.animate().alpha(1f).translationY(0f).setDuration(180).setInterpolator(DAMPED).start();
    }else{
      if(v.getVisibility()!=View.VISIBLE)return;
      v.animate().cancel();
      v.animate().alpha(0f).translationY(dy).setDuration(145).setInterpolator(DAMPED).withEndAction(()->{
        if(v.getAlpha()<=0.05f){v.setVisibility(View.GONE);v.setAlpha(1f);v.setTranslationY(0f);}
      }).start();
    }
  }

  static void hapticReject(View v){
    if(v==null)return;
    v.performHapticFeedback(Build.VERSION.SDK_INT>=30?HapticFeedbackConstants.REJECT:HapticFeedbackConstants.LONG_PRESS);
    if(!animationsEnabled())return;
    float d=dpF(v.getContext(),5f);
    ObjectAnimator a=ObjectAnimator.ofFloat(v,View.TRANSLATION_X,0f,-d,d,-d*.6f,d*.6f,0f);
    a.setDuration(260);a.setInterpolator(DAMPED);a.start();
  }
  static void styleDualButton(Button b){
    if(b==null)return;Context c=b.getContext();
    b.setPadding(dp(c,10),b.getPaddingTop(),dp(c,10),b.getPaddingBottom());
    b.setSingleLine(true);crisp(b);
    b.setAutoSizeTextTypeUniformWithConfiguration(12,14,1,TypedValue.COMPLEX_UNIT_SP);
  }

  static int tone(int light,int dark){return AppAppearance.color(AppAppearance.dark()?dark:light);}
  static int canvasBg(){return tone(0xfff2f3f6,0xff0d0e12);}
  static int cardBg(){return tone(0xffffffff,0xff1b1e26);}
  static int recessedBg(){return tone(0xfff3f4f8,0xff111319);}
  static int frostBg(){return tone(0xfff7f8fa,0xff13151c);}
  static int inkPrimary(){return tone(0xff141518,0xfff3f4f7);}
  static int secondaryInk(){return tone(0xff565b66,0xffa4aab6);}
  static int specKeyInk(){return tone(0xff565b66,0xffa4aab6);}
  static int brandAccent(){return tone(0xff0067d8,0xff6da4ff);}
  static int brandBlue(){return tone(0xff0052b4,0xff8cbaff);}
  static final int ACTIVE_CHIP_LIGHT=0xff0067d8,ACTIVE_CHIP_DARK=0xff1a64d4;
  static int activeChipSolid(){return AppAppearance.color(0xff1268ff);}
  static int brandBlueSolid(){return tone(0xff16171a,0xfff6f7f9);}
  static int primaryOnSolid(){return AppAppearance.dark()?0xff111216:Color.WHITE;}
  static int greenInk(){return tone(0xff0f7344,0xff34d38b);}
  static int amberAccent(){return tone(0xffd97706,0xffff852e);}
  static int amberInk(){return tone(0xffb54200,0xffffaa66);}
  static int redInk(){return tone(0xffc41c24,0xffff7a82);}
  static int redSolid(){return tone(0xffdc2626,0xffd42a36);}
  static int chevronInk(){return tone(0xff8c919c,0xff787f8d);}
  static int dividerColor(){return AppAppearance.warm()?DesignUi.LINE:tone(0x1a0f172a,0x1effffff);}
  static boolean isDestructiveLabel(String label){
    if(label==null||label.isEmpty())return false;
    return label.startsWith("删除")||label.startsWith("清空")||label.startsWith("放弃")||label.startsWith("重置")
        ||label.startsWith("立即切换")||label.startsWith("关闭浏览器")||label.startsWith("关闭并取消")
        ||label.startsWith("结束网页")||label.equals("取消下载")||label.equals("取消待应用设置");
  }

  static LinearLayout card(Context c){return DesignUi.card(c);}
  static void add(LinearLayout box,View card){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(box.getContext(),10);box.addView(card,p);}
  static TextView secondary(Context c,String value){TextView t=text(c,value,13,MUTED,false);t.setMaxLines(3);t.setEllipsize(TextUtils.TruncateAt.END);t.setPadding(0,dp(c,5),0,0);return t;}

  // --- Surface type aliases (implemented in ReferenceSurfaces) ---
  static final class AdaptiveSurface extends ReferenceSurfaces.AdaptiveSurface {
    AdaptiveSurface(Context c,int radiusDp,int lightFill,int darkFill){super(c,radiusDp,lightFill,darkFill);}
    AdaptiveSurface(Context c,int radiusDp,int lightFill,int darkFill,int lightStroke,int darkStroke){super(c,radiusDp,lightFill,darkFill,lightStroke,darkStroke);}
    AdaptiveSurface(Context c,int radiusDp,int lightFill,int darkFill,int lightStroke,int darkStroke,int strokePx){super(c,radiusDp,lightFill,darkFill,lightStroke,darkStroke,strokePx);}
  }
  static final class CardSurfaceDrawable extends ReferenceSurfaces.CardSurfaceDrawable {
    CardSurfaceDrawable(Context c,float radiusDp){super(c,radiusDp);}
    CardSurfaceDrawable(Context c,float radiusDp,int lightBg,int darkBg){super(c,radiusDp,lightBg,darkBg);}
  }
  static class RecessedBoxDrawable extends ReferenceSurfaces.RecessedBoxDrawable {
    RecessedBoxDrawable(Context c,float radiusDp){super(c,radiusDp);}
  }
  static class FieldWell extends ReferenceSurfaces.FieldWell {
    FieldWell(Context c){super(c);}
    FieldWell(Context c,boolean danger){super(c,danger);}
  }
  static final class SegmentedTrackDrawable extends ReferenceSurfaces.SegmentedTrackDrawable {
    SegmentedTrackDrawable(Context c){super(c);}
  }
  static final class SegmentedThumbDrawable extends ReferenceSurfaces.SegmentedThumbDrawable {
    SegmentedThumbDrawable(Context c){super(c);}
  }
  static final class HaloDotDrawable extends ReferenceSurfaces.HaloDotDrawable {
    HaloDotDrawable(Context c,int color){super(c,color);}
  }
  static final class AccentBannerDrawable extends ReferenceSurfaces.AccentBannerDrawable {
    AccentBannerDrawable(Context c,int level){super(c,level);}
  }
  static final class IconTileDrawable extends ReferenceSurfaces.IconTileDrawable {
    IconTileDrawable(Context c,String glyph,int sizeDp,boolean destructive,boolean accent){super(c,glyph,sizeDp,destructive,accent);}
  }
  static final class RouteBridgeView extends ReferenceSurfaces.RouteBridgeView {
    RouteBridgeView(Context c){super(c);}
    RouteBridgeView(Context c,int toneColor){super(c,toneColor);}
  }

  // --- Control factory & telemetry forwarders (implemented in ReferenceControls) ---
  static FrameLayout horologyHeader(Activity a,String title,String subtitle,Runnable back,ScrollView scroll){return ReferenceControls.horologyHeader(a,title,subtitle,back,scroll);}
  static void bindScrollHeader(ScrollView scroll,View frost,View seam,TextView title,TextView subtitle){ReferenceControls.bindScrollHeader(scroll,frost,seam,title,subtitle);}
  static String inferMenuGlyph(String label,boolean destructive){return ReferenceControls.inferMenuGlyph(label,destructive);}
  static LinearLayout modalGroup(Context c){return ReferenceControls.modalGroup(c);}
  static LinearLayout modalActionCard(Context c){return ReferenceControls.modalActionCard(c);}
  static View modalDivider(Context c,int startDp){return ReferenceControls.modalDivider(c,startDp);}
  static TextView modalSection(LinearLayout parent,String title){return ReferenceControls.modalSection(parent,title);}
  static TextView modalFooterNote(LinearLayout parent,String text){return ReferenceControls.modalFooterNote(parent,text);}
  static View monogramTile(Context c,String label,int sizeDp){return ReferenceControls.monogramTile(c,label,sizeDp);}
  static LinearLayout modalChoice(LinearLayout group,String title,String detail,boolean selected,Runnable click){return ReferenceControls.modalChoice(group,title,detail,"",false,selected,click);}
  static LinearLayout modalChoice(LinearLayout group,String title,String detail,String lead,boolean monogram,boolean selected,Runnable click){return ReferenceControls.modalChoice(group,title,detail,lead,monogram,selected,click);}
  static void setModalChoiceSelected(LinearLayout row,boolean selected,boolean animate){ReferenceControls.setModalChoiceSelected(row,selected,animate);}
  static LinearLayout modalFieldRow(LinearLayout group,String key,String value,boolean selectable){return ReferenceControls.modalFieldRow(group,key,value,selectable);}
  static EditText modalInput(LinearLayout group,String label,String value,String hint){return ReferenceControls.modalInput(group,label,value,hint,false);}
  static EditText modalInput(LinearLayout group,String label,String value,String hint,boolean required){return ReferenceControls.modalInput(group,label,value,hint,required);}
  static void styleSwitch(CompoundButton s){ReferenceControls.styleSwitch(s);}
  static void styleProgressBar(ProgressBar bar,int fillColor){ReferenceControls.styleProgressBar(bar,fillColor);}
  static CompoundButton modalSwitchRow(LinearLayout group,String label,boolean checked){return ReferenceControls.modalSwitchRow(group,null,label,checked);}
  static CompoundButton modalSwitchRow(LinearLayout group,String glyph,String label,boolean checked){return ReferenceControls.modalSwitchRow(group,glyph,label,checked);}
  static ReferenceControls.SelectorRow modalSelectorRow(LinearLayout group,String glyph,String label,String value,Runnable click){return ReferenceControls.modalSelectorRow(group,glyph,label,value,false,click);}
  static ReferenceControls.SelectorRow modalSelectorRow(LinearLayout group,String glyph,String label,String value,boolean accentValue,Runnable click){return ReferenceControls.modalSelectorRow(group,glyph,label,value,accentValue,click);}
  static LinearLayout quickActionTile(Context c,String glyph,String label,boolean active,Runnable click){return ReferenceControls.quickActionTile(c,glyph,label,active,click);}
  static Button modalRowAction(LinearLayout group,String glyph,String label,boolean destructive,Runnable click){return ReferenceControls.modalRowAction(group,glyph,label,destructive,click);}
  static LinearLayout modalBanner(Context c,String glyph,String title,String detail,boolean positive){return ReferenceControls.modalBanner(c,glyph,title,detail,positive);}
  static LinearLayout modalWarning(Context c,String glyph,String title,String detail){return ReferenceControls.modalWarning(c,glyph,title,detail);}
  static LinearLayout modalInfo(Context c,String glyph,String title,String detail){return ReferenceControls.modalInfo(c,glyph,title,detail);}
  static LinearLayout modalEmpty(Context c,String glyph,String title,String detail){return ReferenceControls.modalEmpty(c,glyph,title,detail);}
  static LinearLayout modalImpactPair(Context c,String warnTitle,String warnDetail,String keepTitle,String keepDetail){return ReferenceControls.modalImpactPair(c,warnTitle,warnDetail,keepTitle,keepDetail);}
  static LinearLayout modalTopicItem(LinearLayout group,String glyph,String title,String detail){return ReferenceControls.modalTopicItem(group,glyph,title,detail);}
  static void stylePill(Button b,boolean primary,boolean destructive){ReferenceControls.stylePill(b,primary,destructive);}
  static Button menuAction(ReferenceModal panel,String label,Runnable run){return ReferenceControls.menuAction(panel,label,run);}
  static TextView modalErrorBanner(LinearLayout parent){return ReferenceControls.modalErrorBanner(parent);}
  static void fieldError(EditText field,TextView banner,String message){ReferenceControls.fieldError(field,banner,message);}
  static LinearLayout stepRail(Context c,String[] steps,int current,java.util.function.IntConsumer jump){return ReferenceControls.stepRail(c,steps,current,jump);}
  static LinearLayout routeTopologyStrip(Context c,String entryName,String entryMeta,String exitName,String exitMeta,int statusTone){return ReferenceControls.routeTopologyStrip(c,entryName,entryMeta,exitName,exitMeta,statusTone);}
  static LinearLayout routeTopologyStrip(Context c,String entryName,String entryMeta,String exitTag,String exitName,String exitMeta,int statusTone){return ReferenceControls.routeTopologyStrip(c,entryName,entryMeta,exitTag,exitName,exitMeta,statusTone);}
  static LinearLayout specStrip(Context c,String[][] pairs){return ReferenceControls.specStrip(c,pairs);}
  static LinearLayout capacityBar(Context c,String label,int used,int max){return ReferenceControls.capacityBar(c,label,used,max);}
  static LinearLayout permissionPostureStrip(Context c,String[][] items){return ReferenceControls.permissionPostureStrip(c,items);}
  static TextView microTag(Context c,String text,int tone){return ReferenceControls.microTag(c,text,tone);}
  static LinearLayout latencyWaterfall(Context c,String rawDiagnostics){return ReferenceControls.latencyWaterfall(c,rawDiagnostics);}
  static CharSequence highlightMatch(String text,String query,int accentColor){return ReferenceControls.highlightMatch(text,query,accentColor);}
  static LinearLayout workspaceTabs(Context c,String[] labels,int selected,java.util.function.IntConsumer choose){return ReferenceControls.workspaceTabs(c,labels,selected,choose);}
  static LinearLayout tabs(Context c,String[] labels,int selected,java.util.function.IntConsumer click){return ReferenceControls.tabs(c,labels,selected,click);}
  static LinearLayout nav(Activity a,int selected,java.util.function.IntConsumer action,Button[] buttons){return ReferenceControls.nav(a,selected,action,buttons);}
  static LinearLayout workspaceNav(Activity a,int page,java.util.function.IntConsumer action,Button[] buttons){return ReferenceControls.workspaceNav(a,page,action,buttons);}
  static void markWorkspaceNav(Button[] tabs,int page){ReferenceControls.markWorkspaceNav(tabs,page);}
  static void markNav(Button[] tabs,int selected){ReferenceControls.markNav(tabs,selected);}

  /** Attaches a scroll-driven top hairline + 16dp canvas fade so scrolling cards softly melt under headers. */
  static void attachScrollTopEdge(FrameLayout viewport,ScrollView scroll){
    if(viewport==null||scroll==null)return;
    Context c=viewport.getContext();
    View edge=new View(c);
    edge.setBackground(new ReferenceSurfaces.TopScrollFadeDrawable(c));
    edge.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    edge.setAlpha(0f);
    viewport.addView(edge,new FrameLayout.LayoutParams(-1,dp(c,16),Gravity.TOP));
    final float dist=dpF(c,14f);
    scroll.getViewTreeObserver().addOnScrollChangedListener(()->{
      float a=Math.max(0f,Math.min(1f,scroll.getScrollY()/dist));
      if(Math.abs(edge.getAlpha()-a)>0.01f)edge.setAlpha(a);
    });
  }

  static final class PasswordMeter extends ReferenceControls.PasswordMeter { PasswordMeter(Context c){super(c);} }
  static final class MatchStatus extends ReferenceControls.MatchStatus { MatchStatus(Context c){super(c);} }
  static final class StatusStrip extends ReferenceControls.StatusStrip { StatusStrip(Context c,int initialTone,String initialText){super(c,initialTone,initialText);} }

  // --- Window insets & IME animation synchronization ---
  interface ImeAnimationListener {
    void onImeAnimationStart();
    void onImeAnimationEnd(boolean visible);
  }
  static void insets(Activity a,View root){insets(a,root,null,null);}
  static void insets(Activity a,View root,java.util.function.Consumer<Boolean> keyboard){insets(a,root,keyboard,null);}
  static void insets(Activity a,View root,java.util.function.Consumer<Boolean> keyboard,ImeAnimationListener imeAnimation){
    a.getWindow().setStatusBarColor(CHAT_BG);a.getWindow().setNavigationBarColor(WHITE);if(Build.VERSION.SDK_INT>=29)a.getWindow().setNavigationBarContrastEnforced(false);
    if(Build.VERSION.SDK_INT>=30){
      final boolean[] imeAnimating={false};
      final boolean[] lastImeVisible={false};
      final WindowInsets[] deferredFinal={null};
      final Runnable[] safetyTimeout={null};
      final java.util.function.Consumer<WindowInsets> applyPadding=ins->{
        Insets safe=ins.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
        if(root.getPaddingLeft()!=safe.left||root.getPaddingTop()!=safe.top||root.getPaddingRight()!=safe.right||root.getPaddingBottom()!=safe.bottom){
          root.setPadding(safe.left,safe.top,safe.right,safe.bottom);
        }
      };
      root.setOnApplyWindowInsetsListener((v,ins)->{
        boolean imeVisible=ins.isVisible(WindowInsets.Type.ime())&&ins.getInsets(WindowInsets.Type.ime()).bottom>0;
        lastImeVisible[0]=imeVisible;
        if(imeAnimating[0]){
          deferredFinal[0]=ins;
          Insets bars=ins.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
          int keepBottom=Math.max(bars.bottom,v.getPaddingBottom());
          if(v.getPaddingLeft()!=bars.left||v.getPaddingTop()!=bars.top||v.getPaddingRight()!=bars.right||v.getPaddingBottom()!=keepBottom){
            v.setPadding(bars.left,bars.top,bars.right,keepBottom);
          }
        }else{
          deferredFinal[0]=null;
          applyPadding.accept(ins);
        }
        if(keyboard!=null)keyboard.accept(imeVisible);
        return WindowInsets.CONSUMED;
      });
      root.setWindowInsetsAnimationCallback(new WindowInsetsAnimation.Callback(WindowInsetsAnimation.Callback.DISPATCH_MODE_STOP){
        @Override public void onPrepare(WindowInsetsAnimation animation){
          if((animation.getTypeMask()&WindowInsets.Type.ime())!=0){
            imeAnimating[0]=true;
            if(safetyTimeout[0]!=null)root.removeCallbacks(safetyTimeout[0]);
            safetyTimeout[0]=()->{
              safetyTimeout[0]=null;
              if(!imeAnimating[0])return;
              imeAnimating[0]=false;
              WindowInsets pending=deferredFinal[0];deferredFinal[0]=null;
              if(pending!=null)applyPadding.accept(pending);
              if(imeAnimation!=null)imeAnimation.onImeAnimationEnd(lastImeVisible[0]);
            };
            root.postDelayed(safetyTimeout[0],600);
            if(imeAnimation!=null)imeAnimation.onImeAnimationStart();
          }
        }
        @Override public WindowInsets onProgress(WindowInsets insets,java.util.List<WindowInsetsAnimation> runningAnimations){
          applyPadding.accept(insets);
          return insets;
        }
        @Override public void onEnd(WindowInsetsAnimation animation){
          if((animation.getTypeMask()&WindowInsets.Type.ime())!=0){
            if(safetyTimeout[0]!=null){root.removeCallbacks(safetyTimeout[0]);safetyTimeout[0]=null;}
            imeAnimating[0]=false;
            WindowInsets pending=deferredFinal[0];deferredFinal[0]=null;
            if(pending!=null)applyPadding.accept(pending);
            if(imeAnimation!=null)imeAnimation.onImeAnimationEnd(lastImeVisible[0]);
          }
        }
      });
    }else{root.setFitsSystemWindows(true);if(keyboard!=null)root.getViewTreeObserver().addOnGlobalLayoutListener(()->{
      Rect visible=new Rect();a.getWindow().getDecorView().getWindowVisibleDisplayFrame(visible);int missing=a.getWindow().getDecorView().getHeight()-visible.bottom;
      keyboard.accept(missing>dp(a,120));
    });}root.requestApplyInsets();
  }

  // --- Modal dialog alias (implemented in ReferenceModal) ---
  static final class Modal extends ReferenceModal {
    Modal(Activity a,String title){super(a,title);}
    @Override Modal hideClose(){super.hideClose();return this;}
    @Override Modal anchorTop(int topDp){super.anchorTop(topDp);return this;}
    @Override Modal asSheet(){super.asSheet();return this;}
    @Override Modal subtitle(String text){super.subtitle(text);return this;}
  }

  static Modal message(Activity a,String title,String value){
    Modal d=new Modal(a,title).asSheet();
    LinearLayout card=modalGroup(a);card.setPadding(dp(a,16),dp(a,14),dp(a,16),dp(a,14));
    TextView bodyText=prose(workspaceText(a,value,BODY_SIZE,inkPrimary(),false));bodyText.setTextIsSelectable(true);
    card.addView(bodyText,new LinearLayout.LayoutParams(-1,-2));
    d.body.addView(card,new LinearLayout.LayoutParams(-1,-2));
    d.show();return d;
  }
}
