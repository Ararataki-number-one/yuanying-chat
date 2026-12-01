package local.pocketchat;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.*;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.graphics.text.LineBreaker;
import android.os.Build;
import android.text.Layout;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.*;
import android.view.animation.PathInterpolator;
import android.widget.*;

/** Shared native controls: grouped surfaces, compact navigation and floating panels. */
final class ReferenceUi {
  static int BG=DesignUi.BG,CHAT_BG=0xfff9fbfe,WHITE=0xffffffff,TEXT=DesignUi.TEXT,
    MUTED=DesignUi.MUTED,LINE=DesignUi.LINE,BLUE=DesignUi.BLUE,BLUE_SOFT=0xffedf4ff,
    GREEN=DesignUi.GREEN,ORANGE=0xffa96c0a,RED=DesignUi.RED;
  // Page identities deliberately differ from visual positions in this bar.
  private static final int[] WORKSPACE_PAGES={AppHub.CHAT,AppHub.ENVIRONMENTS,AppHub.DOWNLOADS,AppHub.NETWORK,AppHub.SETTINGS};
  private static final String[] WORKSPACE_LABELS={"浏览器","环境","下载","网络","设置"},WORKSPACE_GLYPHS={"browser","window","download","globe","settings"};
  // Shared roles keep the four native surfaces in step without changing the
  // conversation's compact controls into a management-page header.
  static final int PAGE_TITLE_SIZE=30,CARD_TITLE_SIZE=16,EMPTY_TITLE_SIZE=18,
    BODY_SIZE=14,SECONDARY_SIZE=12,STATUS_SIZE=11,ACTION_SIZE=13,TAB_SIZE=14;
  static int dp(Context c,int n){return Ui.dp(c,n);}
  static TextView text(Context c,String value,int size,int color,boolean strong){TextView v=DesignUi.text(c,value,size,color);if(strong)v.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));return v;}
  static TextView workspaceText(Context c,String value,int size,int color,boolean strong){
    TextView view=text(c,value,size,color,strong);readable(view);return view;
  }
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
  private static final String MENU_GROUP_TAG="pocketchat.modal.menuGroup",MENU_DANGER_TAG="pocketchat.modal.menuDanger";
  static final PathInterpolator DAMPED=new PathInterpolator(0.2f,0f,0f,1f);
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
  static float dpF(Context c,float n){return n*c.getResources().getDisplayMetrics().density;}
  /** Single-line titles, buttons, chips and labels: remove extra font padding for optical centering. */
  static <T extends TextView> T crisp(T view){
    view.setIncludeFontPadding(false);
    if(Build.VERSION.SDK_INT>=28)view.setFallbackLineSpacing(true);
    view.setLineSpacing(0f,1f);
    return view;
  }
  @android.annotation.SuppressLint("InlinedApi")
  static void balancedBreaks(TextView view){
    // TextView supports this strategy since API 23; javac inlines the SDK's int constant.
    view.setBreakStrategy(android.graphics.text.LineBreaker.BREAK_STRATEGY_BALANCED);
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
  static void hapticClick(View v){if(v!=null)v.performHapticFeedback(Build.VERSION.SDK_INT>=23?HapticFeedbackConstants.CONTEXT_CLICK:HapticFeedbackConstants.VIRTUAL_KEY);}
  static void hapticConfirm(View v){if(v!=null)v.performHapticFeedback(Build.VERSION.SDK_INT>=30?HapticFeedbackConstants.CONFIRM:HapticFeedbackConstants.VIRTUAL_KEY);}
  static void hapticReject(View v){
    if(v==null)return;
    v.performHapticFeedback(Build.VERSION.SDK_INT>=30?HapticFeedbackConstants.REJECT:HapticFeedbackConstants.LONG_PRESS);
    if(Build.VERSION.SDK_INT>=26&&!ValueAnimator.areAnimatorsEnabled())return;
    float d=dpF(v.getContext(),5f);
    ObjectAnimator a=ObjectAnimator.ofFloat(v,View.TRANSLATION_X,0f,-d,d,-d*.6f,d*.6f,0f);
    a.setDuration(260);a.setInterpolator(DAMPED);a.start();
  }
  /** Side-by-side dual buttons in cards: tight 10dp horizontal padding + auto-size 12..14sp single line. */
  static void styleDualButton(Button b){
    if(b==null)return;Context c=b.getContext();
    b.setPadding(dp(c,10),b.getPaddingTop(),dp(c,10),b.getPaddingBottom());
    b.setSingleLine(true);crisp(b);
    if(Build.VERSION.SDK_INT>=26)b.setAutoSizeTextTypeUniformWithConfiguration(12,14,1,TypedValue.COMPLEX_UNIT_SP);
  }
  static int tone(int light,int dark){return AppAppearance.dark()?dark:light;}
  static int canvasBg(){return tone(0xfff2f3f6,0xff0d0e12);}
  static int cardBg(){return tone(0xffffffff,0xff1b1e26);}
  static int recessedBg(){return tone(0xfff3f4f8,0xff111319);}
  static int frostBg(){return tone(0xfff7f8fa,0xff13151c);}
  static int inkPrimary(){return tone(0xff141518,0xfff3f4f7);}
  static int secondaryInk(){return tone(0xff565b66,0xffa4aab6);}
  static int specKeyInk(){return tone(0xff565b66,0xffa4aab6);}
  static int brandAccent(){return tone(0xff0067d8,0xff6da4ff);}
  static int brandBlue(){return tone(0xff0052b4,0xff8cbaff);}
  static int brandBlueSolid(){return tone(0xff16171a,0xfff6f7f9);}
  static int primaryOnSolid(){return tone(0xffffffff,0xff111216);}
  static int greenInk(){return tone(0xff15804e,0xff34d38b);}
  static int amberAccent(){return tone(0xffd97706,0xffff852e);}
  static int amberInk(){return tone(0xffb54200,0xffffaa66);}
  static int redInk(){return tone(0xffc41c24,0xffff7a82);}
  static int redSolid(){return tone(0xffdc2626,0xffd42a36);}
  static int chevronInk(){return tone(0xff8c919c,0xff787f8d);}
  static int dividerColor(){return tone(0x1a0f172a,0x1effffff);}
  static boolean isDestructiveLabel(String label){
    if(label==null||label.isEmpty())return false;
    return label.startsWith("删除")||label.startsWith("清空")||label.startsWith("放弃")||label.startsWith("重置")
        ||label.startsWith("立即切换")||label.startsWith("关闭浏览器")||label.startsWith("关闭并取消")
        ||label.startsWith("结束网页")||label.equals("取消下载")||label.equals("取消待应用设置");
  }
  static final class AdaptiveSurface extends GradientDrawable {
    final int lightFill,darkFill,lightStroke,darkStroke,strokePx;
    private boolean synced,lastDark;
    AdaptiveSurface(Context c,int radiusDp,int lightFill,int darkFill){this(c,radiusDp,lightFill,darkFill,0,0,0);}
    AdaptiveSurface(Context c,int radiusDp,int lightFill,int darkFill,int lightStroke,int darkStroke){
      this(c,radiusDp,lightFill,darkFill,lightStroke,darkStroke,Math.max(1,Math.round(dpF(c,0.55f))));
    }
    AdaptiveSurface(Context c,int radiusDp,int lightFill,int darkFill,int lightStroke,int darkStroke,int strokePx){
      this.lightFill=lightFill;this.darkFill=darkFill;this.lightStroke=lightStroke;this.darkStroke=darkStroke;this.strokePx=strokePx;
      setCornerRadius(dp(c,radiusDp));sync();
    }
    void sync(){
      boolean dark=AppAppearance.dark();
      if(synced&&lastDark==dark)return;
      synced=true;lastDark=dark;
      setColor(dark?darkFill:lightFill);
      int stroke=dark?darkStroke:lightStroke;
      setStroke(stroke==0?0:strokePx,stroke);
    }
    @Override public void draw(Canvas canvas){sync();super.draw(canvas);}
  }
  /** Zero-elevation Horology card: continuous 360° hairline + dark 0.65dp CNC top-spine highlight. */
  static final class CardSurfaceDrawable extends Drawable {
    private final Paint fill=new Paint(Paint.ANTI_ALIAS_FLAG),rim=new Paint(Paint.ANTI_ALIAS_FLAG),spine=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF face=new RectF(),edge=new RectF();
    private final float density,radiusDp;
    private final int lightBg,darkBg;
    private Shader darkTopSpine;
    CardSurfaceDrawable(Context c,float radiusDp){this(c,radiusDp,0xffffffff,0xff1b1e26);}
    CardSurfaceDrawable(Context c,float radiusDp,int lightBg,int darkBg){
      density=c.getResources().getDisplayMetrics().density;this.radiusDp=radiusDp;this.lightBg=lightBg;this.darkBg=darkBg;
      fill.setStyle(Paint.Style.FILL);rim.setStyle(Paint.Style.STROKE);spine.setStyle(Paint.Style.STROKE);
    }
    @Override protected void onBoundsChange(Rect b){
      face.set(b);edge.set(face);float inset=0.38f*density;edge.inset(inset,inset);
      float r=Math.min(radiusDp*density,Math.min(face.width(),face.height())*.5f);
      if(face.width()>r*2f+2f){
        darkTopSpine=new LinearGradient(face.left+r,face.top,face.right-r,face.top,
            new int[]{0x00ffffff,0x24ffffff,0x00ffffff},new float[]{0f,0.5f,1f},Shader.TileMode.CLAMP);
      }else darkTopSpine=null;
    }
    @Override public void draw(Canvas canvas){
      if(face.isEmpty())return;
      boolean dark=AppAppearance.dark();
      float r=Math.min(radiusDp*density,Math.min(face.width(),face.height())*.5f);
      fill.setColor(dark?darkBg:lightBg);
      canvas.drawRoundRect(face,r,r,fill);
      rim.setStrokeWidth(Math.max(1f,(dark?0.55f:0.75f)*density));
      rim.setColor(dark?0x1affffff:0x1e111827);
      canvas.drawRoundRect(edge,Math.max(0f,r-0.38f*density),Math.max(0f,r-0.38f*density),rim);
      if(dark&&darkTopSpine!=null&&face.width()>r*2f+2f){
        spine.setShader(darkTopSpine);spine.setStrokeWidth(Math.max(1f,0.65f*density));
        float y=face.top+0.45f*density;
        canvas.drawLine(face.left+r,y,face.right-r,y,spine);
        spine.setShader(null);
      }
    }
    @Override public void getOutline(Outline outline){
      if(getBounds().isEmpty()){outline.setEmpty();return;}
      float r=Math.min(radiusDp*density,Math.min(getBounds().width(),getBounds().height())*.5f);
      outline.setRoundRect(getBounds(),r);
    }
    @Override public void setAlpha(int a){fill.setAlpha(a);rim.setAlpha(a);spine.setAlpha(a);invalidateSelf();}
    @Override public void setColorFilter(ColorFilter f){fill.setColorFilter(f);invalidateSelf();}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
  }
  /** Subtle carved 14dp recessed box: solid matte slot + 0.6dp inner-top shadow line only. */
  static class RecessedBoxDrawable extends Drawable {
    protected final Paint fill=new Paint(Paint.ANTI_ALIAS_FLAG),rim=new Paint(Paint.ANTI_ALIAS_FLAG);
    protected final RectF face=new RectF(),edge=new RectF();
    protected final float density,radiusDp;
    RecessedBoxDrawable(Context c,float radiusDp){
      density=c.getResources().getDisplayMetrics().density;this.radiusDp=radiusDp;
      fill.setStyle(Paint.Style.FILL);rim.setStyle(Paint.Style.STROKE);
    }
    @Override protected void onBoundsChange(Rect b){face.set(b);edge.set(face);edge.inset(0.35f*density,0.35f*density);}
    protected void drawBase(Canvas canvas,boolean dark,float r){
      fill.setColor(dark?0xff111319:0xfff3f4f8);
      canvas.drawRoundRect(face,r,r,fill);
      rim.setStrokeWidth(Math.max(1f,0.55f*density));
      rim.setColor(dark?0x18ffffff:0x16111827);
      canvas.drawRoundRect(edge,Math.max(0f,r-0.35f*density),Math.max(0f,r-0.35f*density),rim);
      if(face.width()>r*2f+2f){
        rim.setStrokeWidth(Math.max(1f,0.65f*density));
        rim.setColor(dark?0x48000000:0x0e111827);
        float y=face.top+0.6f*density;
        canvas.drawLine(face.left+r,y,face.right-r,y,rim);
      }
    }
    @Override public void draw(Canvas canvas){
      if(face.isEmpty())return;
      float r=Math.min(radiusDp*density,Math.min(face.width(),face.height())*.5f);
      drawBase(canvas,AppAppearance.dark(),r);
    }
    @Override public void setAlpha(int a){fill.setAlpha(a);rim.setAlpha(a);invalidateSelf();}
    @Override public void setColorFilter(ColorFilter f){fill.setColorFilter(f);invalidateSelf();}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
  }
  static class FieldWell extends RecessedBoxDrawable {
    private boolean danger,focused,enabled=true;
    FieldWell(Context c){this(c,false);}
    FieldWell(Context c,boolean danger){super(c,14f);this.danger=danger;}
    void setError(boolean error){if(danger==error)return;danger=error;invalidateSelf();}
    @Override public boolean isStateful(){return true;}
    @Override protected boolean onStateChange(int[] states){
      boolean nextFocus=false,nextEnabled=false;
      for(int s:states){if(s==android.R.attr.state_focused)nextFocus=true;if(s==android.R.attr.state_enabled)nextEnabled=true;}
      if(nextFocus==focused&&nextEnabled==enabled)return false;
      focused=nextFocus;enabled=nextEnabled;invalidateSelf();return true;
    }
    @Override protected void drawBase(Canvas canvas,boolean dark,float r){
      fill.setColor(dark?0xff232734:0xffffffff);
      canvas.drawRoundRect(face,r,r,fill);
      if(face.width()>r*2f+2f){
        rim.setStrokeWidth(Math.max(1f,0.65f*density));
        rim.setColor(dark?0x10ffffff:0x0f111827);
        float y=face.top+0.6f*density;
        canvas.drawLine(face.left+r,y,face.right-r,y,rim);
      }
    }
    @Override public void draw(Canvas canvas){
      if(face.isEmpty())return;
      boolean dark=AppAppearance.dark();
      float r=Math.min(radiusDp*density,Math.min(face.width(),face.height())*.5f);
      int alpha=enabled?255:140;fill.setAlpha(alpha);rim.setAlpha(alpha);
      drawBase(canvas,dark,r);
      if(focused){
        rim.setStrokeWidth(Math.max(2f,1.5f*density));
        rim.setColor(danger?(dark?0xffff5c64:0xffdc2626):(dark?0xff6da4ff:0xff0067d8));
        RectF focusRect=new RectF(face);float ins=0.75f*density;focusRect.inset(ins,ins);
        canvas.drawRoundRect(focusRect,Math.max(0f,r-ins),Math.max(0f,r-ins),rim);
      }else{
        rim.setStrokeWidth(Math.max(1f,1.0f*density));
        rim.setColor(danger?(dark?0xffff5c64:0xffdc2626):(dark?0x42ffffff:0x42111827));
        canvas.drawRoundRect(edge,Math.max(0f,r-0.35f*density),Math.max(0f,r-0.35f*density),rim);
      }
    }
  }
  /** Carved segmented control track: #E6E8EE light (deeper than #F2F3F6 canvas) / #111319 dark. */
  static final class SegmentedTrackDrawable extends RecessedBoxDrawable {
    SegmentedTrackDrawable(Context c){super(c,14f);}
    @Override protected void drawBase(Canvas canvas,boolean dark,float r){
      fill.setColor(dark?0xff111319:0xffe6e8ee);
      canvas.drawRoundRect(face,r,r,fill);
      rim.setStrokeWidth(Math.max(1f,0.55f*density));
      rim.setColor(dark?0x16ffffff:0x14111827);
      canvas.drawRoundRect(edge,Math.max(0f,r-0.35f*density),Math.max(0f,r-0.35f*density),rim);
      if(face.width()>r*2f+2f){
        rim.setStrokeWidth(Math.max(1f,0.75f*density));
        rim.setColor(dark?0x48000000:0x12111827);
        float y=face.top+0.6f*density;
        canvas.drawLine(face.left+r,y,face.right-r,y,rim);
      }
    }
  }
  /** Active segmented thumb: #FFFFFF light + subtle contact edge / #313644 + 0x3CFFFFFF top highlight dark. */
  static final class SegmentedThumbDrawable extends Drawable {
    private final Paint fill=new Paint(Paint.ANTI_ALIAS_FLAG),rim=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF face=new RectF(),edge=new RectF();
    private final float density;
    SegmentedThumbDrawable(Context c){density=c.getResources().getDisplayMetrics().density;fill.setStyle(Paint.Style.FILL);rim.setStyle(Paint.Style.STROKE);}
    @Override protected void onBoundsChange(Rect b){face.set(b);edge.set(face);edge.inset(0.28f*density,0.28f*density);}
    @Override public void draw(Canvas canvas){
      if(face.isEmpty())return;
      boolean dark=AppAppearance.dark();float r=Math.min(10f*density,Math.min(face.width(),face.height())*.5f);
      fill.setColor(dark?0xff313644:0xffffffff);canvas.drawRoundRect(face,r,r,fill);
      rim.setStrokeWidth(Math.max(1f,0.55f*density));rim.setColor(dark?0x1cffffff:0x14111827);
      canvas.drawRoundRect(edge,Math.max(0f,r-0.28f*density),Math.max(0f,r-0.28f*density),rim);
      if(face.width()>r*2f+2f){
        if(dark){
          rim.setStrokeWidth(Math.max(1f,0.65f*density));rim.setColor(0x3cffffff);
          float y=face.top+0.45f*density;canvas.drawLine(face.left+r,y,face.right-r,y,rim);
        }else{
          rim.setStrokeWidth(Math.max(1f,0.8f*density));rim.setColor(0x14111827);
          float y=face.bottom-0.45f*density;canvas.drawLine(face.left+r,y,face.right-r,y,rim);
        }
      }
    }
    @Override public void setAlpha(int a){fill.setAlpha(a);rim.setAlpha(a);invalidateSelf();}
    @Override public void setColorFilter(ColorFilter f){fill.setColorFilter(f);invalidateSelf();}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
  }
  /** Precision LED status indicator: 5.3dp solid core + 10dp 20% alpha outer halo. */
  static final class HaloDotDrawable extends Drawable {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int color,sizePx;private final float coreR,haloR;
    HaloDotDrawable(Context c,int color){
      this.color=color;float d=c.getResources().getDisplayMetrics().density;
      sizePx=Math.round(10f*d);coreR=2.65f*d;haloR=5f*d;
      setBounds(0,0,sizePx,sizePx);
    }
    @Override public int getIntrinsicWidth(){return sizePx;}
    @Override public int getIntrinsicHeight(){return sizePx;}
    @Override public void draw(Canvas canvas){
      Rect b=getBounds();float cx=b.exactCenterX(),cy=b.exactCenterY();
      paint.setColor((color&0x00ffffff)|0x33000000);canvas.drawCircle(cx,cy,haloR,paint);
      paint.setColor(color);canvas.drawCircle(cx,cy,coreR,paint);
    }
    @Override public void setAlpha(int a){paint.setAlpha(a);invalidateSelf();}
    @Override public void setColorFilter(ColorFilter f){paint.setColorFilter(f);invalidateSelf();}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
  }
  /** Semantic banner: 14dp radius + left 2.7dp solid vertical bar + 0.5dp semantically tinted outer border. */
  static final class AccentBannerDrawable extends Drawable {
    private final Paint fill=new Paint(Paint.ANTI_ALIAS_FLAG),rim=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF face=new RectF(),edge=new RectF();
    private final Path clip=new Path();
    private final float density;private final int level;
    AccentBannerDrawable(Context c,int level){
      density=c.getResources().getDisplayMetrics().density;this.level=level;
      fill.setStyle(Paint.Style.FILL);rim.setStyle(Paint.Style.STROKE);
    }
    @Override protected void onBoundsChange(Rect b){
      face.set(b);edge.set(face);edge.inset(0.28f*density,0.28f*density);
      clip.rewind();float r=Math.min(14f*density,Math.min(face.width(),face.height())*.5f);
      if(!face.isEmpty())clip.addRoundRect(face,r,r,Path.Direction.CW);
    }
    @Override public void draw(Canvas canvas){
      if(face.isEmpty())return;
      boolean dark=AppAppearance.dark();
      float r=Math.min(14f*density,Math.min(face.width(),face.height())*.5f);
      int bg=level==2?(dark?0xff141e2e:0xfff0f6ff):level>0?(dark?0xff13221c:0xfff1fbf5):level==0?(dark?0xff211a12:0xfffff8f0):(dark?0xff241518:0xfffff3f4);
      int bar=level==2?(dark?0xff6da4ff:0xff0067d8):level>0?(dark?0xff34d38b:0xff15804e):level==0?(dark?0xffff852e:0xffd97706):(dark?0xffff7a82:0xffdc2626);
      int border=level==2?(dark?0x366da4ff:0x240067d8):level>0?(dark?0x3334d38b:0x2415804e):level==0?(dark?0x33ff852e:0x28d97706):(dark?0x33ff7a82:0x26dc2626);
      fill.setColor(bg);canvas.drawRoundRect(face,r,r,fill);
      float barInsetV=Math.min(11f*density,face.height()*0.22f);
      float barL=face.left+5f*density,barR=barL+3f*density;
      RectF barRect=new RectF(barL,face.top+barInsetV,barR,face.bottom-barInsetV);
      fill.setColor(bar);canvas.drawRoundRect(barRect,1.5f*density,1.5f*density,fill);
      rim.setStrokeWidth(Math.max(1f,0.5f*density));rim.setColor(border);
      canvas.drawRoundRect(edge,Math.max(0f,r-0.28f*density),Math.max(0f,r-0.28f*density),rim);
    }
    @Override public void setAlpha(int a){fill.setAlpha(a);rim.setAlpha(a);invalidateSelf();}
    @Override public void setColorFilter(ColorFilter f){fill.setColorFilter(f);invalidateSelf();}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
  }
  /** Scroll-linked subpage header: content row determines header height; frost fills only that area. */
  static FrameLayout horologyHeader(Activity a,String title,String subtitle,Runnable back,ScrollView scroll){
    LinearLayout row=DesignUi.row(a);
    FrameLayout header=new FrameLayout(a){
      @Override protected void onMeasure(int widthSpec,int heightSpec){
        measureChildWithMargins(row,widthSpec,0,heightSpec,0);
        int height=resolveSize(row.getMeasuredHeight(),heightSpec);
        super.onMeasure(widthSpec,View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));
      }
    };
    header.setClipChildren(false);header.setClipToPadding(false);
    View frost=new View(a);frost.setBackground(new AdaptiveSurface(a,0,0xccf7f8fa,0xc413151c));frost.setAlpha(0f);
    frost.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    header.addView(frost,new FrameLayout.LayoutParams(-1,-1));
    View seam=new View(a);seam.setBackground(new AdaptiveSurface(a,0,0x14111827,0x1affffff));seam.setAlpha(0f);
    seam.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    header.addView(seam,new FrameLayout.LayoutParams(-1,Math.max(1,Math.round(dpF(a,0.5f))),Gravity.BOTTOM));
    row.setClipChildren(false);row.setClipToPadding(false);
    row.setGravity(Gravity.CENTER_VERTICAL);
    row.setPadding(dp(a,14),dp(a,8),dp(a,16),dp(a,10));
    if(back!=null){
      Button backBtn=iconButton(a,"back","返回",()->{hapticClick(row);back.run();});
      backBtn.setPadding(0,0,0,0);backBtn.setElevation(0f);
      backBtn.setBackground(new AdaptiveSurface(a,22,0xfffbfcfe,0xff1c1f27,0x21111827,0x22ffffff,Math.max(1,Math.round(dpF(a,0.75f)))));
      GlassMotion.press(backBtn,true);
      LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(dp(a,44),dp(a,44));bp.setMarginEnd(dp(a,10));
      row.addView(backBtn,bp);
    }
    LinearLayout titles=DesignUi.column(a);titles.setClipChildren(false);
    TextView h=displayTitle(a,title,true);single(h);
    LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(-1,-2);
    titles.addView(h,hp);
    TextView sub=null;
    if(subtitle!=null&&!subtitle.isEmpty()){
      sub=subTitle(a,subtitle,true);
      LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(-1,-2);sp.topMargin=dp(a,2);
      titles.addView(sub,sp);
    }
    row.addView(titles,new LinearLayout.LayoutParams(0,-2,1));
    header.addView(row,new FrameLayout.LayoutParams(-1,-2));
    if(scroll!=null)bindScrollHeader(scroll,frost,seam,h,sub);
    return header;
  }
  static void bindScrollHeader(ScrollView scroll,View frost,View seam,TextView title,TextView subtitle){
    if(scroll==null)return;
    Context c=scroll.getContext();
    float frostDist=dpF(c,18f),subFadeDist=dpF(c,34f),scaleDist=dpF(c,56f),subShift=dpF(c,4f),titleCenterShift=dpF(c,7f);
    scroll.setOnScrollChangeListener((v,sx,sy,osx,osy)->{
      float f=Math.max(0f,Math.min(1f,sy/frostDist));
      if(frost!=null)frost.setAlpha(f);
      if(seam!=null)seam.setAlpha(f);
      float t=Math.max(0f,Math.min(1f,sy/scaleDist));
      float smooth=t*t*(3f-2f*t);
      if(title!=null){
        title.setPivotX(0f);title.setPivotY(title.getHeight()*0.5f);
        float s=1f-0.11f*smooth;title.setScaleX(s);title.setScaleY(s);
        if(subtitle!=null)title.setTranslationY(titleCenterShift*smooth);
      }
      if(subtitle!=null){
        float sf=Math.max(0f,Math.min(1f,sy/subFadeDist));
        subtitle.setAlpha(1f-sf);
        subtitle.setTranslationY(-subShift*sf);
      }
    });
  }
  static final class IconTileDrawable extends Drawable {
    final Context c;final Ui.Icon icon;final boolean destructive,accent,boxed;final int sizePx,radiusPx,insetPx;
    final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG),rim=new Paint(Paint.ANTI_ALIAS_FLAG);final RectF box=new RectF();final float strokePx;
    IconTileDrawable(Context c,String glyph,int sizeDp,boolean destructive,boolean accent){
      this.c=c;this.destructive=destructive;this.accent=accent;
      this.boxed=sizeDp>=32||accent;
      this.sizePx=dp(c,sizeDp);this.radiusPx=dp(c,sizeDp>=36?11:9);
      this.insetPx=boxed?dp(c,sizeDp>=36?8:6):dp(c,Math.max(2,(sizeDp-19)/2));
      this.strokePx=Math.max(1f,c.getResources().getDisplayMetrics().density*.6f);
      rim.setStyle(Paint.Style.STROKE);rim.setStrokeWidth(strokePx);
      this.icon=new Ui.Icon(glyph,Color.GRAY);
      setBounds(0,0,sizePx,sizePx);
    }
    @Override public int getIntrinsicWidth(){return sizePx;}
    @Override public int getIntrinsicHeight(){return sizePx;}
    @Override public void draw(Canvas canvas){
      Rect b=getBounds();box.set(b.left,b.top,b.right,b.bottom);
      boolean dark=AppAppearance.dark();
      int fg=destructive?(dark?0xffff7a82:0xffdc2626):accent?(dark?0xff8cbaff:0xff0052b4):(dark?0xffa4aab6:0xff565b66);
      if(boxed){
        int fill=destructive?(dark?0x22ff5c64:0x10dc2626):accent?(dark?0xff1b2638:0xffeef4ff):(dark?0xff232732:0xfff6f7f9);
        int edge=destructive?(dark?0x33ff5c64:0x22dc2626):accent?(dark?0x336da4ff:0x200067d8):(dark?0x1affffff:0x12111827);
        paint.setColor(fill);canvas.drawRoundRect(box,radiusPx,radiusPx,paint);
        box.inset(strokePx*.5f,strokePx*.5f);rim.setColor(edge);canvas.drawRoundRect(box,radiusPx,radiusPx,rim);
      }
      icon.color=fg;icon.setBounds(b.left+insetPx,b.top+insetPx,b.right-insetPx,b.bottom-insetPx);icon.draw(canvas);
    }
    @Override public void setAlpha(int a){paint.setAlpha(a);rim.setAlpha(a);icon.setAlpha(a);}
    @Override public void setColorFilter(ColorFilter f){paint.setColorFilter(f);rim.setColorFilter(f);icon.setColorFilter(f);}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
  }
  static String inferMenuGlyph(String label,boolean destructive){
    if(destructive)return label.contains("关闭")?"close":label.contains("重置")?"refresh":"trash";
    if(label.contains("分享"))return "share";
    if(label.contains("复制"))return "clipboard";
    if(label.contains("另存")||label.contains("保存位置")||label.contains("下载"))return "download";
    if(label.contains("新标签"))return "plus";
    if(label.contains("内核")||label.contains("浏览器")||label.contains("继续浏览")||label.contains("当前标签"))return "browser";
    if(label.contains("会话")||label.contains("离线"))return "chat";
    if(label.equals("打开")||label.contains("草稿")||label.contains("文档"))return "file";
    if(label.contains("编辑")||label.contains("分组与备注"))return "new";
    if(label.contains("网络")||label.contains("IP")||label.contains("线路")||label.contains("测速"))return "globe";
    if(label.contains("环境")||label.contains("窗口"))return "window";
    if(label.contains("刷新")||label.contains("重新连接"))return "refresh";
    if(label.contains("搜索")||label.contains("检索"))return "search";
    if(label.contains("指纹")||label.contains("权限")||label.contains("隐私"))return "shield";
    if(label.contains("收藏"))return "star";
    if(label.contains("设置"))return "settings";
    if(label.contains("备份"))return "backup";
    if(label.contains("历史"))return "book";
    return "info";
  }
  static LinearLayout modalGroup(Context c){
    LinearLayout group=DesignUi.column(c);
    group.setElevation(0f);
    group.setBackground(new CardSurfaceDrawable(c,20f));
    group.setClipToOutline(true);
    return group;
  }
  static LinearLayout modalActionCard(Context c){
    LinearLayout group=DesignUi.column(c);
    group.setElevation(0f);
    group.setBackground(new CardSurfaceDrawable(c,15f));
    group.setClipToOutline(true);
    return group;
  }
  static View modalDivider(Context c,int startDp){
    View line=new View(c);
    line.setBackground(new AdaptiveSurface(c,0,0x1d111827,0x18ffffff));
    line.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,Math.max(1,Math.round(dpF(c,0.5f))));
    p.setMarginStart(dp(c,startDp));
    p.setMarginEnd(dp(c,16));
    line.setLayoutParams(p);
    return line;
  }
  static TextView modalSection(LinearLayout parent,String title){
    Context c=parent.getContext();
    TextView h=new TextView(c);h.setText(title);h.setTextSize(TypedValue.COMPLEX_UNIT_SP,12f);
    h.setTypeface(TYPE_SEMIBOLD);h.setLetterSpacing(0.045f);h.setTextColor(tone(0xff4e535e,0xff949ba8));crisp(h);
    h.setPadding(dp(c,16),dp(c,parent.getChildCount()==0?4:18),dp(c,16),dp(c,6));
    if(Build.VERSION.SDK_INT>=28)h.setAccessibilityHeading(true);
    parent.addView(h,new LinearLayout.LayoutParams(-1,-2));
    return h;
  }
  static TextView modalFooterNote(LinearLayout parent,String text){
    Context c=parent.getContext();
    TextView note=prose(workspaceText(c,text,SECONDARY_SIZE,secondaryInk(),false));
    note.setTypeface(TYPE_REGULAR);
    note.setPadding(dp(c,16),dp(c,8),dp(c,16),dp(c,4));
    parent.addView(note,new LinearLayout.LayoutParams(-1,-2));
    return note;
  }
  static View monogramTile(Context c,String label,int sizeDp){
    String ch="环";
    if(label!=null){String t=label.trim();if(!t.isEmpty())ch=new String(Character.toChars(t.codePointAt(0)));}
    TextView tile=new TextView(c);tile.setText(ch);tile.setTextSize(sizeDp>=32?14:13);
    tile.setTypeface(TYPE_SEMIBOLD);crisp(tile);
    tile.setTextColor(tone(0xff565b66,0xffd0d4de));tile.setGravity(Gravity.CENTER);
    tile.setBackground(new AdaptiveSurface(c,sizeDp>=32?9:8,0xfff6f7f9,0xff232732,0x12111827,0x1affffff));
    tile.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(dp(c,sizeDp),dp(c,sizeDp));
    p.setMarginEnd(dp(c,12));tile.setLayoutParams(p);
    return tile;
  }
  static LinearLayout modalChoice(LinearLayout group,String title,String detail,boolean selected,Runnable click){
    return modalChoice(group,title,detail,"",false,selected,click);
  }
  static LinearLayout modalChoice(LinearLayout group,String title,String detail,String lead,boolean monogram,boolean selected,Runnable click){
    Context c=group.getContext();
    boolean hasLead=lead!=null&&!lead.isEmpty();
    if(group.getChildCount()>0)group.addView(modalDivider(c,hasLead?58:16));
    LinearLayout row=DesignUi.row(c);row.setGravity(Gravity.CENTER_VERTICAL);
    row.setMinimumHeight(dp(c,detail==null||detail.isEmpty()?52:60));
    row.setPadding(dp(c,16),dp(c,11),dp(c,16),dp(c,11));
    row.setBackground(new RippleDrawable(ColorStateList.valueOf(tone(0x140067d8,0x2682b3ff)),new ColorDrawable(Color.TRANSPARENT),new ColorDrawable(Color.WHITE)));
    if(hasLead){
      if(monogram)row.addView(monogramTile(c,lead,30));
      else{
        ImageView icon=new ImageView(c);icon.setImageDrawable(new IconTileDrawable(c,lead,30,false,false));
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(dp(c,30),dp(c,30));ip.setMarginEnd(dp(c,12));row.addView(icon,ip);
      }
    }
    LinearLayout copy=DesignUi.column(c);
    TextView name=workspaceText(c,title,15,TEXT,selected);name.setMaxLines(3);copy.addView(name);
    if(detail!=null&&!detail.isEmpty()){
      TextView sub=workspaceText(c,detail,SECONDARY_SIZE,secondaryInk(),false);
      sub.setPadding(0,dp(c,3),0,0);sub.setFontFeatureSettings("tnum");copy.addView(sub);
    }
    row.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
    ImageView check=new ImageView(c);check.setImageDrawable(new Ui.Icon("check",brandBlue()));
    check.setVisibility(selected?View.VISIBLE:View.INVISIBLE);
    check.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(dp(c,18),dp(c,18));cp.setMarginStart(dp(c,10));
    row.addView(check,cp);
    row.setClickable(true);row.setFocusable(true);row.setSelected(selected);
    row.setContentDescription(title+(detail==null||detail.isEmpty()?"":"，"+detail)+(selected?"，已选择":""));
    row.setOnClickListener(v->{hapticTick(v);click.run();});
    group.addView(row,new LinearLayout.LayoutParams(-1,-2));
    return row;
  }
  static LinearLayout modalFieldRow(LinearLayout group,String key,String value,boolean selectable){
    Context c=group.getContext();
    Object prevTag=group.getChildCount()>0?group.getChildAt(group.getChildCount()-1).getTag():null;
    if(group.getChildCount()>0&&!"horology.topo".equals(prevTag)&&!"horology.spec".equals(prevTag))group.addView(modalDivider(c,16));
    boolean urlStack=value!=null&&(value.startsWith("http://")||value.startsWith("https://"))&&value.length()>24;
    boolean proseStack=value!=null&&value.length()>=28;
    boolean large=urlStack||proseStack||c.getResources().getConfiguration().fontScale>=1.4f;
    LinearLayout row=DesignUi.row(c);row.setOrientation(large?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);
    row.setGravity(Gravity.TOP);row.setBaselineAligned(!large);
    row.setPadding(dp(c,16),dp(c,11),dp(c,16),dp(c,11));
    TextView k=workspaceText(c,key,ACTION_SIZE,specKeyInk(),false);k.setTypeface(TYPE_REGULAR);
    if(!large)k.setPaddingRelative(0,0,dp(c,12),0);
    row.addView(k,new LinearLayout.LayoutParams(large?-1:dp(c,96),-2));
    TextView v=workspaceText(c,value,BODY_SIZE,inkPrimary(),false);
    boolean technical=value!=null&&(value.contains(":")||value.startsWith("http://")||value.startsWith("https://")||value.startsWith("SHA"));
    if(technical)mono(v);else{v.setTypeface(TYPE_MEDIUM);tabular(v);}
    v.setTextIsSelectable(selectable);
    if(large)v.setPadding(0,dp(c,4),0,0);
    row.addView(v,new LinearLayout.LayoutParams(large?-1:0,-2,large?0:1));
    group.addView(row,new LinearLayout.LayoutParams(-1,-2));
    return row;
  }
  static EditText modalInput(LinearLayout group,String label,String value,String hint){
    return modalInput(group,label,value,hint,false);
  }
  static EditText modalInput(LinearLayout group,String label,String value,String hint,boolean required){
    Context c=group.getContext();
    boolean first=group.getChildCount()==0;
    LinearLayout block=DesignUi.column(c);
    block.setPadding(dp(c,16),dp(c,first?14:8),dp(c,16),dp(c,12));
    EditText e=new EditText(c);e.setSingleLine(true);NativeControls.prepare(e);
    e.setText(value);e.setHint(hint);e.setTextSize(15);e.setTextColor(inkPrimary());e.setHintTextColor(secondaryInk());
    e.setPadding(dp(c,14),dp(c,11),dp(c,14),dp(c,11));e.setMinHeight(dp(c,46));
    e.setBackground(new FieldWell(c));e.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_NEXT);
    if(label!=null&&!label.isEmpty()){
      LinearLayout head=DesignUi.row(c);head.setPadding(dp(c,2),0,dp(c,2),dp(c,6));
      TextView heading=new TextView(c);heading.setText(label);heading.setTextSize(TypedValue.COMPLEX_UNIT_SP,13f);
      heading.setTypeface(TYPE_SEMIBOLD);heading.setLetterSpacing(0.015f);heading.setTextColor(secondaryInk());crisp(heading);
      heading.setLabelFor(e.getId());e.setContentDescription(label+(required?"，必填":""));
      head.addView(heading,new LinearLayout.LayoutParams(-2,-2));
      if(required){
        TextView req=new TextView(c);req.setText("必填");req.setTextSize(TypedValue.COMPLEX_UNIT_SP,11f);
        req.setTypeface(TYPE_SEMIBOLD);req.setLetterSpacing(0.025f);req.setTextColor(brandBlue());crisp(req);
        req.setPadding(dp(c,6),dp(c,2),dp(c,6),dp(c,2));
        req.setBackground(new AdaptiveSurface(c,5,0x140067d8,0x246da4ff));
        LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-2,-2);rp.setMarginStart(dp(c,6));
        head.addView(req,rp);
      }
      block.addView(head,new LinearLayout.LayoutParams(-1,-2));
    }
    block.addView(e,new LinearLayout.LayoutParams(-1,-2));
    group.addView(block,new LinearLayout.LayoutParams(-1,-2));
    return e;
  }
  /** Machined recessed 46x26dp switch track: carved inner-top shade when off, crisp emerald when on. */
  private static final class SwitchTrackDrawable extends Drawable {
    private final Paint fill=new Paint(Paint.ANTI_ALIAS_FLAG),rim=new Paint(Paint.ANTI_ALIAS_FLAG),shade=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box=new RectF(),edge=new RectF();
    private final float density;
    private final int wPx,hPx;
    private final boolean checked;
    SwitchTrackDrawable(Context c,boolean checked){
      this.density=c.getResources().getDisplayMetrics().density;
      this.wPx=dp(c,46);this.hPx=dp(c,26);this.checked=checked;
      fill.setStyle(Paint.Style.FILL);rim.setStyle(Paint.Style.STROKE);shade.setStyle(Paint.Style.STROKE);
    }
    @Override public int getIntrinsicWidth(){return wPx;}
    @Override public int getIntrinsicHeight(){return hPx;}
    @Override public void draw(Canvas canvas){
      Rect b=getBounds();if(b.isEmpty())return;
      boolean dark=AppAppearance.dark();
      float top=b.centerY()-hPx*.5f,bottom=top+hPx;
      box.set(b.left,top,b.right,bottom);
      float r=hPx*.5f;
      fill.setColor(checked?(dark?0xff2bb673:0xff15804e):(dark?0xff2b2f3b:0xffd6d9e0));
      canvas.drawRoundRect(box,r,r,fill);
      if(!checked){
        edge.set(box);edge.inset(0.3f*density,0.3f*density);
        rim.setStrokeWidth(Math.max(1f,0.55f*density));
        rim.setColor(dark?0x1affffff:0x14111827);
        canvas.drawRoundRect(edge,r-0.3f*density,r-0.3f*density,rim);
      }
      if(box.width()>hPx){
        shade.setStrokeWidth(Math.max(1f,0.9f*density));
        shade.setColor(checked?0x22000000:(dark?0x50000000:0x1e111827));
        float y=box.top+0.7f*density;
        canvas.drawLine(box.left+r,y,box.right-r,y,shade);
      }
    }
    @Override public void setAlpha(int a){fill.setAlpha(a);rim.setAlpha(a);shade.setAlpha(a);invalidateSelf();}
    @Override public void setColorFilter(ColorFilter f){fill.setColorFilter(f);invalidateSelf();}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
  }
  /** Precision 20dp white thumb optically inset 3dp inside 26dp switch track with subtle contact shadow. */
  private static final class SwitchThumbDrawable extends Drawable {
    private final Paint shadow=new Paint(Paint.ANTI_ALIAS_FLAG),disc=new Paint(Paint.ANTI_ALIAS_FLAG),rim=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;
    private final int sizePx;
    SwitchThumbDrawable(Context c){
      density=c.getResources().getDisplayMetrics().density;
      sizePx=dp(c,26);
      shadow.setStyle(Paint.Style.FILL);shadow.setColor(0x28000000);
      disc.setStyle(Paint.Style.FILL);disc.setColor(Color.WHITE);
      rim.setStyle(Paint.Style.STROKE);rim.setStrokeWidth(Math.max(1f,0.5f*density));rim.setColor(0x14000000);
    }
    @Override public int getIntrinsicWidth(){return sizePx;}
    @Override public int getIntrinsicHeight(){return sizePx;}
    @Override public void draw(Canvas canvas){
      Rect b=getBounds();if(b.isEmpty())return;
      float cx=b.exactCenterX(),cy=b.exactCenterY(),r=10f*density;
      canvas.drawCircle(cx,cy+0.9f*density,r,shadow);
      canvas.drawCircle(cx,cy,r,disc);
      canvas.drawCircle(cx,cy,r-0.25f*density,rim);
    }
    @Override public void setAlpha(int a){shadow.setAlpha(a);disc.setAlpha(a);rim.setAlpha(a);invalidateSelf();}
    @Override public void setColorFilter(ColorFilter f){disc.setColorFilter(f);invalidateSelf();}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
  }
  static void styleSwitch(Switch s){
    if(s==null)return;
    Context c=s.getContext();
    StateListDrawable tracks=new StateListDrawable();
    tracks.addState(new int[]{android.R.attr.state_checked},new SwitchTrackDrawable(c,true));
    tracks.addState(new int[]{},new SwitchTrackDrawable(c,false));
    s.setShowText(false);
    s.setSwitchMinWidth(dp(c,46));
    s.setTrackTintList(null);
    s.setThumbTintList(null);
    s.setTrackDrawable(tracks);
    s.setThumbDrawable(new SwitchThumbDrawable(c));
  }
  static final int HOROLOGY_PROGRESS_TAG=0x50435042;
  /** Pill-capped machined horizontal progress track (zero sharp Material corners). */
  static void styleProgressBar(ProgressBar bar,int fillColor){
    if(bar==null)return;
    Context c=bar.getContext();
    AdaptiveSurface track=new AdaptiveSurface(c,999,0x17111827,0x1fffffff);
    GradientDrawable fill=new GradientDrawable();
    fill.setCornerRadius(dp(c,999));
    fill.setColor(fillColor);
    ClipDrawable progress=new ClipDrawable(fill,Gravity.START,ClipDrawable.HORIZONTAL);
    LayerDrawable layers=new LayerDrawable(new Drawable[]{track,progress});
    layers.setId(0,android.R.id.background);
    layers.setId(1,android.R.id.progress);
    bar.setTag(HOROLOGY_PROGRESS_TAG);
    bar.setProgressTintList(null);
    bar.setProgressBackgroundTintList(null);
    bar.setProgressDrawable(layers);
  }
  static Switch modalSwitchRow(LinearLayout group,String label,boolean checked){
    Context c=group.getContext();
    if(group.getChildCount()>0)group.addView(modalDivider(c,16));
    Switch s=new Switch(c);s.setText(label);s.setTextSize(14.5f);s.setTypeface(TYPE_MEDIUM);s.setTextColor(inkPrimary());
    s.setChecked(checked);NativeControls.prepare(s);styleSwitch(s);
    s.setPadding(dp(c,16),dp(c,12),dp(c,16),dp(c,12));s.setMinHeight(dp(c,52));
    group.addView(s,new LinearLayout.LayoutParams(-1,-2));
    return s;
  }
  static Button modalRowAction(LinearLayout group,String glyph,String label,boolean destructive,Runnable click){
    Context c=group.getContext();
    if(group.getChildCount()>0)group.addView(modalDivider(c,54));
    Button b=link(c,label,()->{hapticTick(group);click.run();});
    b.setTextSize(14.5f);b.setTextColor(destructive?redInk():inkPrimary());
    b.setTypeface(TYPE_MEDIUM);b.setLetterSpacing(0.005f);crisp(b);
    b.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
    b.setPadding(dp(c,16),dp(c,13),dp(c,14),dp(c,13));
    b.setMinHeight(dp(c,52));b.setMinimumHeight(dp(c,52));
    b.setBackground(new RippleDrawable(ColorStateList.valueOf(tone(0x10111827,0x1cffffff)),new ColorDrawable(Color.TRANSPARENT),new ColorDrawable(Color.WHITE)));
    IconTileDrawable tile=new IconTileDrawable(c,glyph,26,destructive,false);
    Drawable chevron=null;
    boolean immediateAction=label!=null&&(label.startsWith("复制")||label.startsWith("重新同步")||label.startsWith("加入本页")
        ||label.startsWith("收藏")||label.startsWith("取消收藏")||label.startsWith("设为默认")||label.startsWith("当前默认")
        ||label.startsWith("选择此环境")||label.startsWith("取消选择")||label.startsWith("测速")||label.startsWith("重新连接")
        ||label.startsWith("恢复默认"));
    if(!destructive&&!immediateAction){Ui.Icon arrow=new Ui.Icon("chevron-right",chevronInk());arrow.setBounds(0,0,dp(c,14),dp(c,14));chevron=arrow;}
    b.setCompoundDrawables(tile,null,chevron,null);b.setCompoundDrawablePadding(dp(c,12));
    group.addView(b,new LinearLayout.LayoutParams(-1,-2));
    return b;
  }
  static LinearLayout modalBanner(Context c,String glyph,String title,String detail,boolean positive){
    return modalBannerTone(c,glyph,title,detail,positive?1:-1);
  }
  static LinearLayout modalWarning(Context c,String glyph,String title,String detail){
    return modalBannerTone(c,glyph,title,detail,0);
  }
  static LinearLayout modalInfo(Context c,String glyph,String title,String detail){
    return modalBannerTone(c,glyph,title,detail,2);
  }
  private static LinearLayout modalBannerTone(Context c,String glyph,String title,String detail,int level){
    LinearLayout banner=DesignUi.row(c);banner.setGravity(Gravity.TOP);
    banner.setBackground(new AccentBannerDrawable(c,level));
    banner.setPadding(dp(c,15),dp(c,11),dp(c,13),dp(c,11));
    int ink=level==2?brandAccent():level>0?greenInk():level==0?amberInk():redInk();
    ImageView icon=new ImageView(c);icon.setImageDrawable(new Ui.Icon(glyph,ink));
    icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(dp(c,16),dp(c,16));ip.topMargin=dp(c,2);ip.setMarginEnd(dp(c,9));
    banner.addView(icon,ip);
    LinearLayout copy=DesignUi.column(c);
    if(title!=null&&!title.isEmpty()){
      TextView h=new TextView(c);h.setText(title);h.setTextSize(TypedValue.COMPLEX_UNIT_SP,13.5f);
      h.setTypeface(TYPE_SEMIBOLD);h.setTextColor(level==2?inkPrimary():ink);crisp(h);
      copy.addView(h,new LinearLayout.LayoutParams(-1,-2));
    }
    if(detail!=null&&!detail.isEmpty()){
      TextView sub=prose(workspaceText(c,detail,SECONDARY_SIZE,title==null||title.isEmpty()?inkPrimary():secondaryInk(),false));
      sub.setTypeface(TYPE_REGULAR);
      if(title!=null&&!title.isEmpty())sub.setPadding(0,dp(c,4),0,0);
      copy.addView(sub,new LinearLayout.LayoutParams(-1,-2));
    }
    banner.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
    return banner;
  }
  static LinearLayout modalEmpty(Context c,String glyph,String title,String detail){
    LinearLayout card=modalGroup(c);card.setGravity(Gravity.CENTER_HORIZONTAL);
    card.setPadding(dp(c,16),dp(c,22),dp(c,16),dp(c,22));
    ImageView icon=new ImageView(c);icon.setImageDrawable(new IconTileDrawable(c,glyph,36,false,false));
    icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    card.addView(icon,new LinearLayout.LayoutParams(dp(c,36),dp(c,36)));
    TextView h=crisp(workspaceText(c,title,15,inkPrimary(),true));h.setTypeface(TYPE_SEMIBOLD);h.setGravity(Gravity.CENTER);h.setPadding(0,dp(c,12),0,0);
    card.addView(h,new LinearLayout.LayoutParams(-1,-2));
    if(detail!=null&&!detail.isEmpty()){
      TextView sub=prose(workspaceText(c,detail,SECONDARY_SIZE,secondaryInk(),false));
      sub.setGravity(Gravity.CENTER);
      sub.setPadding(0,dp(c,5),0,0);card.addView(sub,new LinearLayout.LayoutParams(-1,-2));
    }
    return card;
  }
  static LinearLayout modalImpactPair(Context c,String warnTitle,String warnDetail,String keepTitle,String keepDetail){
    LinearLayout pair=DesignUi.column(c);
    pair.addView(modalBanner(c,"info",warnTitle,warnDetail,false),new LinearLayout.LayoutParams(-1,-2));
    LinearLayout keep=modalBanner(c,"shield",keepTitle,keepDetail,true);
    LinearLayout.LayoutParams kp=new LinearLayout.LayoutParams(-1,-2);kp.topMargin=dp(c,10);
    pair.addView(keep,kp);
    return pair;
  }
  static LinearLayout modalTopicItem(LinearLayout group,String glyph,String title,String detail){
    Context c=group.getContext();
    int itemIndex=1;
    for(int i=0;i<group.getChildCount();i++)if(group.getChildAt(i) instanceof LinearLayout)itemIndex++;
    if(group.getChildCount()>0)group.addView(modalDivider(c,56));
    LinearLayout row=DesignUi.row(c);row.setGravity(Gravity.TOP);
    row.setPadding(dp(c,16),dp(c,13),dp(c,16),dp(c,13));
    ImageView tile=new ImageView(c);tile.setImageDrawable(new IconTileDrawable(c,glyph,28,false,false));
    tile.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(dp(c,28),dp(c,28));tp.topMargin=0;tp.setMarginEnd(dp(c,12));
    row.addView(tile,tp);
    LinearLayout copy=DesignUi.column(c);
    if(title!=null&&!title.isEmpty()){
      LinearLayout head=DesignUi.row(c);head.setGravity(Gravity.CENTER_VERTICAL);
      TextView h=crisp(workspaceText(c,title,ACTION_SIZE,inkPrimary(),true));
      h.setTextSize(TypedValue.COMPLEX_UNIT_SP,14.5f);h.setTypeface(TYPE_SEMIBOLD);
      head.addView(h,new LinearLayout.LayoutParams(0,-2,1));
      TextView idx=mono(crisp(workspaceText(c,(itemIndex<10?"0":"")+itemIndex,11,secondaryInk(),false)));
      idx.setBackground(new AdaptiveSurface(c,5,0x10111827,0x18ffffff));
      idx.setPadding(dp(c,5),dp(c,1),dp(c,5),dp(c,1));
      idx.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      LinearLayout.LayoutParams ixp=new LinearLayout.LayoutParams(-2,-2);ixp.setMarginStart(dp(c,8));
      head.addView(idx,ixp);
      copy.addView(head,new LinearLayout.LayoutParams(-1,-2));
    }
    if(detail!=null&&!detail.isEmpty()){
      TextView sub=prose(workspaceText(c,detail,SECONDARY_SIZE,secondaryInk(),false));
      sub.setTextIsSelectable(true);sub.setFontFeatureSettings("tnum");
      if(title!=null&&!title.isEmpty())sub.setPadding(0,dp(c,4),0,0);
      copy.addView(sub,new LinearLayout.LayoutParams(-1,-2));
    }
    row.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
    group.addView(row,new LinearLayout.LayoutParams(-1,-2));
    return row;
  }
  static void stylePill(Button b,boolean primary,boolean destructive){
    if(b==null)return;Context c=b.getContext();
    b.setAllCaps(false);b.setTextSize(TypedValue.COMPLEX_UNIT_SP,14.5f);
    b.setTypeface(primary?TYPE_SEMIBOLD:TYPE_MEDIUM);
    b.setLetterSpacing(primary?0.015f:0.005f);crisp(b);
    b.setMinHeight(dp(c,48));b.setMinimumHeight(dp(c,48));
    b.setPadding(dp(c,16),dp(c,11),dp(c,16),dp(c,11));b.setStateListAnimator(null);
    if(primary){
      b.setTextColor(destructive?Color.WHITE:primaryOnSolid());
      AdaptiveSurface face=destructive
          ?new AdaptiveSurface(c,12,0xffdc2626,0xffd42a36,0x18ffffff,0x18ffffff)
          :new AdaptiveSurface(c,12,0xff16171a,0xfff6f7f9,0x16ffffff,0x18000000);
      b.setBackground(new RippleDrawable(ColorStateList.valueOf(destructive?0x33ffffff:tone(0x24ffffff,0x1a000000)),face,new AdaptiveSurface(c,12,Color.WHITE,Color.WHITE)));
    }else{
      b.setTextColor(destructive?redInk():inkPrimary());
      AdaptiveSurface face=new AdaptiveSurface(c,12,0xffeef0f4,0xff272c37,0x18111827,0x26ffffff);
      b.setBackground(new RippleDrawable(ColorStateList.valueOf(tone(0x12111827,0x20ffffff)),face,new AdaptiveSurface(c,12,Color.WHITE,Color.WHITE)));
    }
  }
  private static void restyleModalControls(View view){
    if(view instanceof Switch)styleSwitch((Switch)view);
    else if(view instanceof ViewGroup){
      ViewGroup group=(ViewGroup)view;
      Object tag=group.getTag();
      if((MENU_DANGER_TAG.equals(tag)||MENU_GROUP_TAG.equals(tag))&&group.getChildCount()==1){
        group.setBackground(new CardSurfaceDrawable(group.getContext(),15f));
      }
      for(int i=0;i<group.getChildCount();i++)restyleModalControls(group.getChildAt(i));
    }
  }
  static Button menuAction(Modal panel,String label,Runnable run){
    Context c=panel.a;
    boolean destructive=isDestructiveLabel(label);
    String tag=destructive?MENU_DANGER_TAG:MENU_GROUP_TAG;
    LinearLayout group=null;
    int count=panel.body.getChildCount();
    if(count>0){
      View last=panel.body.getChildAt(count-1);
      if(last instanceof LinearLayout&&tag.equals(last.getTag()))group=(LinearLayout)last;
    }
    if(group==null){
      group=modalGroup(c);group.setTag(tag);
      LinearLayout.LayoutParams gp=new LinearLayout.LayoutParams(-1,-2);
      if(count>0)gp.topMargin=dp(c,destructive?10:8);
      panel.body.addView(group,gp);
    }
    String glyph=inferMenuGlyph(label,destructive);
    return modalRowAction(group,glyph,label,destructive,run);
  }
  private static final int FIELD_ERR_WATCH_TAG=0x50434645;
  /** Inset 3dp vertical red pill-bar error banner replacing legacy Android EditText.setError() popups. */
  static TextView modalErrorBanner(LinearLayout parent){
    Context c=parent.getContext();
    TextView err=prose(workspaceText(c,"",ACTION_SIZE,redInk(),false));
    err.setTypeface(TYPE_MEDIUM);
    err.setPadding(dp(c,18),dp(c,9),dp(c,14),dp(c,9));
    err.setBackground(new AccentBannerDrawable(c,-1));
    err.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    err.setVisibility(View.GONE);
    LinearLayout.LayoutParams ep=new LinearLayout.LayoutParams(-1,-2);
    ep.topMargin=dp(c,10);
    parent.addView(err,ep);
    return err;
  }
  static void fieldError(EditText field,TextView banner,String message){
    if(field!=null){
      if(field.getBackground() instanceof FieldWell)((FieldWell)field.getBackground()).setError(true);
      field.requestFocus();
      hapticReject(field);
      if(!Boolean.TRUE.equals(field.getTag(FIELD_ERR_WATCH_TAG))){
        field.setTag(FIELD_ERR_WATCH_TAG,Boolean.TRUE);
        field.addTextChangedListener(new android.text.TextWatcher(){
          @Override public void beforeTextChanged(CharSequence s,int st,int c,int a){}
          @Override public void onTextChanged(CharSequence s,int st,int b,int c){}
          @Override public void afterTextChanged(android.text.Editable s){
            if(field.getBackground() instanceof FieldWell)((FieldWell)field.getBackground()).setError(false);
            if(banner!=null&&banner.getVisibility()==View.VISIBLE)banner.setVisibility(View.GONE);
          }
        });
      }
    }
    if(banner!=null){banner.setText(message);banner.setTextColor(redInk());banner.setVisibility(View.VISIBLE);}
  }
  /** Swiss 3-segment instrument progress rail: unidirectional hierarchy (pending < done < sole cobalt active). */
  static LinearLayout stepRail(Context c,String[] steps,int current,java.util.function.IntConsumer jump){
    LinearLayout wrap=DesignUi.column(c);
    LinearLayout bars=DesignUi.row(c);
    for(int i=0;i<steps.length;i++){
      View seg=new View(c);
      boolean done=i<current,active=i==current;
      seg.setBackground(active
          ?new AdaptiveSurface(c,999,0xff0067d8,0xff6da4ff)
          :done
              ?new AdaptiveSurface(c,999,0x55111827,0x52ffffff)
              :new AdaptiveSurface(c,999,0x1a111827,0x1cffffff));
      seg.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(0,dp(c,active?4:3),1);
      if(i>0)bp.setMarginStart(dp(c,6));
      bars.addView(seg,bp);
    }
    bars.setGravity(Gravity.CENTER_VERTICAL);
    wrap.addView(bars,new LinearLayout.LayoutParams(-1,-2));
    LinearLayout labels=DesignUi.row(c);
    labels.setPadding(0,dp(c,7),0,0);
    for(int i=0;i<steps.length;i++){
      final int idx=i;boolean done=i<current,active=i==current;
      LinearLayout cell=DesignUi.row(c);cell.setGravity(Gravity.CENTER_VERTICAL);
      int numInk=active?brandBlue():done?tone(0xff374151,0xffc2c7d4):tone(0xff5f6673,0xff8d94a3);
      int txtInk=active?inkPrimary():done?tone(0xff374151,0xffc2c7d4):tone(0xff5f6673,0xff8d94a3);
      TextView num=mono(crisp(workspaceText(c,"0"+(i+1),11,numInk,active)));
      num.setPaddingRelative(0,0,dp(c,4),0);
      cell.addView(num,new LinearLayout.LayoutParams(-2,-2));
      TextView txt=crisp(workspaceText(c,steps[i],12,txtInk,active));
      txt.setTypeface(active?TYPE_SEMIBOLD:done?TYPE_MEDIUM:TYPE_REGULAR);single(txt);
      cell.addView(txt,new LinearLayout.LayoutParams(0,-2,1));
      if(done&&jump!=null){
        cell.setClickable(true);cell.setFocusable(true);
        cell.setContentDescription("返回步骤 "+(i+1)+"："+steps[i]);
        cell.setOnClickListener(v->{hapticTick(v);jump.accept(idx);});
      }
      LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);
      if(i>0)lp.setMarginStart(dp(c,6));
      labels.addView(cell,lp);
    }
    wrap.addView(labels,new LinearLayout.LayoutParams(-1,-2));
    return wrap;
  }
  /** Elastic vector signal bridge (left trace + centered halo LED + symmetrical right trace + vector arrowhead). */
  static final class RouteBridgeView extends View {
    private final Paint line=new Paint(Paint.ANTI_ALIAS_FLAG),halo=new Paint(Paint.ANTI_ALIAS_FLAG),core=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float d;private final int toneColor;
    RouteBridgeView(Context c,int toneColor){
      super(c);this.d=c.getResources().getDisplayMetrics().density;this.toneColor=toneColor;
      line.setStyle(Paint.Style.STROKE);line.setStrokeCap(Paint.Cap.ROUND);line.setStrokeJoin(Paint.Join.ROUND);
      halo.setStyle(Paint.Style.FILL);core.setStyle(Paint.Style.FILL);
      setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
    @Override protected void onMeasure(int ws,int hs){
      setMeasuredDimension(resolveSize(Math.round(44*d),ws),resolveSize(Math.round(18*d),hs));
    }
    @Override protected void onDraw(Canvas canvas){
      float w=getWidth(),cy=getHeight()*.5f,cx=w*.5f;
      if(w<20*d)return;
      boolean dark=AppAppearance.dark();
      float sw=Math.max(1.25f,1.2f*d),pad=4*d,gap=7.5f*d,tip=3.5f*d;
      line.setStrokeWidth(sw);
      line.setColor(dark?0x48ffffff:0x38111827);
      if(cx-gap>pad)canvas.drawLine(pad,cy,cx-gap,cy,line);
      float rightEnd=w-pad-1f*d;
      if(rightEnd>cx+gap){
        canvas.drawLine(cx+gap,cy,rightEnd,cy,line);
        canvas.drawLine(rightEnd-tip,cy-tip,rightEnd,cy,line);
        canvas.drawLine(rightEnd-tip,cy+tip,rightEnd,cy,line);
      }
      halo.setColor((toneColor&0x00ffffff)|0x36000000);
      core.setColor(toneColor);
      canvas.drawCircle(cx,cy,5.2f*d,halo);
      canvas.drawCircle(cx,cy,2.65f*d,core);
    }
  }
  /** Recessed 14dp machined 2-node route topology schematic strip (Entry -- Halo LED --> Exit). */
  static LinearLayout routeTopologyStrip(Context c,String entryName,String entryMeta,String exitName,String exitMeta,int statusTone){
    LinearLayout strip=DesignUi.row(c);
    strip.setTag("horology.topo");
    strip.setGravity(Gravity.CENTER_VERTICAL);
    strip.setBackground(new RecessedBoxDrawable(c,14f));
    strip.setPadding(dp(c,12),dp(c,10),dp(c,12),dp(c,10));
    LinearLayout left=DesignUi.column(c);
    TextView lTag=crisp(workspaceText(c,"入口节点",11,secondaryInk(),false));lTag.setTypeface(TYPE_SEMIBOLD);lTag.setLetterSpacing(0.03f);
    left.addView(lTag);
    TextView lName=mono(crisp(workspaceText(c,entryName,12,inkPrimary(),true)));single(lName);lName.setPadding(0,dp(c,3),0,0);
    left.addView(lName);
    if(entryMeta!=null&&!entryMeta.isEmpty()){
      TextView lSub=tabular(crisp(workspaceText(c,entryMeta,11,secondaryInk(),false)));single(lSub);lSub.setPadding(0,dp(c,3),0,dp(c,2));
      left.addView(lSub);
    }
    strip.addView(left,new LinearLayout.LayoutParams(0,-2,1f));
    RouteBridgeView bridge=new RouteBridgeView(c,statusTone);
    float bridgeWeight=c.getResources().getConfiguration().screenWidthDp<360?0.65f:1.22f;
    LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(0,dp(c,18),bridgeWeight);
    bp.setMarginStart(dp(c,4));bp.setMarginEnd(dp(c,4));
    strip.addView(bridge,bp);
    LinearLayout right=DesignUi.column(c);right.setGravity(Gravity.END);
    TextView rTag=crisp(workspaceText(c,"固定出口",11,secondaryInk(),false));rTag.setTypeface(TYPE_SEMIBOLD);rTag.setLetterSpacing(0.03f);rTag.setGravity(Gravity.END);
    right.addView(rTag,new LinearLayout.LayoutParams(-2,-2));
    TextView rName=mono(crisp(workspaceText(c,exitName,12,inkPrimary(),true)));single(rName);rName.setGravity(Gravity.END);rName.setPadding(0,dp(c,3),0,0);
    right.addView(rName,new LinearLayout.LayoutParams(-2,-2));
    if(exitMeta!=null&&!exitMeta.isEmpty()){
      TextView rSub=crisp(workspaceText(c,exitMeta,11,secondaryInk(),false));
      if(exitMeta.matches("[0-9a-zA-Z.:\\- ]+"))mono(rSub);else tabular(rSub);
      single(rSub);rSub.setGravity(Gravity.END);rSub.setPadding(0,dp(c,3),0,dp(c,2));
      right.addView(rSub,new LinearLayout.LayoutParams(-2,-2));
    }
    strip.addView(right,new LinearLayout.LayoutParams(0,-2,1f));
    return strip;
  }
  /** Machined recessed horizontal telemetry spec strip separated by 0.5dp vertical hairlines. */
  static LinearLayout specStrip(Context c,String[][] pairs){
    LinearLayout strip=DesignUi.row(c);
    strip.setTag("horology.spec");
    strip.setGravity(Gravity.CENTER_VERTICAL);
    strip.setBackground(new RecessedBoxDrawable(c,14f));
    strip.setPadding(dp(c,6),dp(c,10),dp(c,6),dp(c,10));
    for(int i=0;i<pairs.length;i++){
      if(i>0){
        View vDiv=new View(c);vDiv.setBackground(new AdaptiveSurface(c,0,0x24111827,0x29ffffff));
        vDiv.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        strip.addView(vDiv,new LinearLayout.LayoutParams(Math.max(1,Math.round(dpF(c,0.5f))),dp(c,24)));
      }
      LinearLayout cell=DesignUi.column(c);cell.setGravity(Gravity.CENTER_HORIZONTAL);cell.setPadding(dp(c,6),0,dp(c,6),0);
      TextView k=crisp(workspaceText(c,pairs[i][0],11,secondaryInk(),false));k.setTypeface(TYPE_SEMIBOLD);k.setLetterSpacing(0.03f);k.setGravity(Gravity.CENTER);
      cell.addView(k,new LinearLayout.LayoutParams(-1,-2));
      TextView v=crisp(workspaceText(c,pairs[i][1],12,inkPrimary(),true));
      if(pairs[i][1].matches("[0-9a-zA-Z._\\-/: ]+"))mono(v);else{v.setTypeface(TYPE_SEMIBOLD);tabular(v);}
      single(v);v.setGravity(Gravity.CENTER);v.setPadding(0,dp(c,3),0,0);
      cell.addView(v,new LinearLayout.LayoutParams(-1,-2));
      strip.addView(cell,new LinearLayout.LayoutParams(0,-2,1));
    }
    return strip;
  }
  /** Precision segmented capacity gauge for bounded queues (tabs 3/8, basket 3/10). */
  static LinearLayout capacityBar(Context c,String label,int used,int max){
    int safeMax=Math.max(1,max),clamped=Math.max(0,Math.min(safeMax,used));
    boolean nearFull=clamped>=Math.max(1,safeMax-1);
    LinearLayout plate=DesignUi.column(c);
    plate.setBackground(new RecessedBoxDrawable(c,14f));
    plate.setPadding(dp(c,12),dp(c,10),dp(c,12),dp(c,11));
    LinearLayout head=DesignUi.row(c);head.setGravity(Gravity.CENTER_VERTICAL);
    TextView lbl=crisp(workspaceText(c,label,12,secondaryInk(),false));
    lbl.setTypeface(TYPE_MEDIUM);single(lbl);
    head.addView(lbl,new LinearLayout.LayoutParams(0,-2,1));
    TextView ratio=mono(crisp(workspaceText(c,clamped+" / "+safeMax,12,nearFull?amberInk():inkPrimary(),true)));
    ratio.setPaddingRelative(dp(c,8),0,0,0);
    head.addView(ratio,new LinearLayout.LayoutParams(-2,-2));
    plate.addView(head,new LinearLayout.LayoutParams(-1,-2));
    LinearLayout rail=DesignUi.row(c);rail.setGravity(Gravity.CENTER_VERTICAL);rail.setPadding(0,dp(c,8),0,0);
    int segLight=nearFull?0xffd97706:0xff0067d8,segDark=nearFull?0xffff9248:0xff6da4ff;
    for(int i=0;i<safeMax;i++){
      View seg=new View(c);
      seg.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      seg.setBackground(i<clamped
          ?new AdaptiveSurface(c,999,segLight,segDark)
          :new AdaptiveSurface(c,999,0x28111827,0x1cffffff));
      LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(0,dp(c,4),1);
      if(i>0)sp.setMarginStart(dp(c,3));
      rail.addView(seg,sp);
    }
    plate.addView(rail,new LinearLayout.LayoutParams(-1,-2));
    plate.setContentDescription(label+"，已用 "+clamped+" / "+safeMax);
    return plate;
  }
  /** Compact 3-column recessed site permission posture plate with status Halo LEDs. */
  static LinearLayout permissionPostureStrip(Context c,String[][] items){
    LinearLayout strip=DesignUi.row(c);
    strip.setTag("horology.spec");
    strip.setGravity(Gravity.CENTER_VERTICAL);
    strip.setBackground(new RecessedBoxDrawable(c,14f));
    strip.setPadding(dp(c,6),dp(c,10),dp(c,6),dp(c,10));
    for(int i=0;i<items.length;i++){
      if(i>0){
        View vDiv=new View(c);vDiv.setBackground(new AdaptiveSurface(c,0,0x24111827,0x29ffffff));
        vDiv.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        strip.addView(vDiv,new LinearLayout.LayoutParams(Math.max(1,Math.round(dpF(c,0.5f))),dp(c,24)));
      }
      LinearLayout cell=DesignUi.column(c);cell.setGravity(Gravity.CENTER_HORIZONTAL);cell.setPadding(dp(c,4),0,dp(c,4),0);
      TextView k=crisp(workspaceText(c,items[i][0],11,secondaryInk(),false));
      k.setTypeface(TYPE_SEMIBOLD);k.setLetterSpacing(0.03f);k.setGravity(Gravity.CENTER);single(k);
      cell.addView(k,new LinearLayout.LayoutParams(-1,-2));
      LinearLayout valRow=DesignUi.row(c);valRow.setGravity(Gravity.CENTER);valRow.setPadding(0,dp(c,4),0,0);
      ImageView dot=new ImageView(c);dot.setImageDrawable(new HaloDotDrawable(c,brandAccent()));
      dot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      LinearLayout.LayoutParams dpLed=new LinearLayout.LayoutParams(dp(c,8),dp(c,8));dpLed.setMarginEnd(dp(c,4));
      valRow.addView(dot,dpLed);
      TextView v=crisp(workspaceText(c,items[i][1],11,inkPrimary(),true));
      v.setTypeface(TYPE_SEMIBOLD);single(v);
      valRow.addView(v,new LinearLayout.LayoutParams(-2,-2));
      cell.addView(valRow,new LinearLayout.LayoutParams(-2,-2));
      strip.addView(cell,new LinearLayout.LayoutParams(0,-2,1));
    }
    return strip;
  }
  /** Compact uppercase protocol or file-extension micro-badge (ASCII mono or CJK tabular). */
  static TextView microTag(Context c,String text,int tone){
    int ink=tone==1?greenInk():tone==-1?amberInk():tone==2?brandBlue():secondaryInk();
    int bgL=tone==1?0x1615804e:tone==-1?0x18d97706:tone==2?0x140067d8:0x10111827;
    int bgD=tone==1?0x2634d38b:tone==-1?0x26ff9248:tone==2?0x246da4ff:0x1affffff;
    TextView tag=crisp(workspaceText(c,text,11,ink,true));
    if(text!=null&&text.matches("[0-9a-zA-Z._\\-/: ]+"))mono(tag);else{tag.setTypeface(TYPE_SEMIBOLD);tabular(tag);}
    tag.setPadding(dp(c,6),dp(c,2),dp(c,6),dp(c,2));
    tag.setBackground(new AdaptiveSurface(c,5,bgL,bgD));
    single(tag);
    return tag;
  }
  /** Proportional pill bar segment for Horology latency waterfall tracks. */
  private static final class WaterfallTrackView extends View {
    private final Paint track=new Paint(Paint.ANTI_ALIAS_FLAG),fill=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box=new RectF(),seg=new RectF();
    private final float d,startFrac,spanFrac;private final int toneColor;
    WaterfallTrackView(Context c,float startFrac,float spanFrac,int toneColor){
      super(c);this.d=c.getResources().getDisplayMetrics().density;
      this.startFrac=Math.max(0f,Math.min(0.92f,startFrac));
      this.spanFrac=Math.max(0.06f,Math.min(1f-this.startFrac,spanFrac));
      this.toneColor=toneColor;
      track.setStyle(Paint.Style.FILL);fill.setStyle(Paint.Style.FILL);
      setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
    @Override protected void onMeasure(int ws,int hs){
      setMeasuredDimension(resolveSize(Math.round(80*d),ws),resolveSize(Math.round(6*d),hs));
    }
    @Override protected void onDraw(Canvas canvas){
      float w=getWidth(),h=getHeight();if(w<=0||h<=0)return;
      boolean dark=AppAppearance.dark();
      float r=h*.5f;
      box.set(0,0,w,h);
      track.setColor(dark?0x1effffff:0x14111827);
      canvas.drawRoundRect(box,r,r,track);
      float x0=startFrac*w,x1=Math.max(x0+Math.max(h,5*d),Math.min(w,(startFrac+spanFrac)*w));
      if(x1>w){x0=Math.max(0,w-Math.max(h,5*d));x1=w;}
      seg.set(x0,0,x1,h);
      fill.setColor(toneColor);
      canvas.drawRoundRect(seg,r,r,fill);
    }
  }
  private static int parseDiagMs(String raw,String[] keys){
    if(raw==null||raw.isEmpty())return -1;
    String[] lines=raw.split("\n");
    for(String line:lines){
      String low=line.trim().toLowerCase(java.util.Locale.ROOT);
      for(String key:keys){
        if(low.startsWith(key+":")||low.startsWith(key+" ")||low.startsWith(key+"=")){
          int i=key.length();
          while(i<low.length()&&(low.charAt(i)<'0'||low.charAt(i)>'9'))i++;
          if(i>=low.length())continue;
          int j=i;while(j<low.length()&&low.charAt(j)>='0'&&low.charAt(j)<='9')j++;
          String tail=low.substring(j).trim();
          if(tail.isEmpty()||tail.startsWith("ms")){
            try{return Integer.parseInt(low.substring(i,j));}catch(NumberFormatException ignored){}
          }
        }
      }
    }
    return -1;
  }
  private static CharSequence formatMs(int value){
    String num=Integer.toString(value);
    android.text.SpannableString s=new android.text.SpannableString(num+"\u2009ms");
    int uStart=num.length()+1;
    s.setSpan(new android.text.style.RelativeSizeSpan(0.86f),uStart,s.length(),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    s.setSpan(new android.text.style.ForegroundColorSpan(secondaryInk()),uStart,s.length(),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    return s;
  }
  /** Precision Horology latency waterfall built directly from numeric diagnostic telemetry lines. */
  static LinearLayout latencyWaterfall(Context c,String rawDiagnostics){
    if(rawDiagnostics==null||rawDiagnostics.isEmpty())return null;
    int dns=parseDiagMs(rawDiagnostics,new String[]{"dns"});
    int tcp=parseDiagMs(rawDiagnostics,new String[]{"connect","tcp"});
    int tls=parseDiagMs(rawDiagnostics,new String[]{"tls","handshake"});
    int ttfb=parseDiagMs(rawDiagnostics,new String[]{"ttfb","first-byte"});
    int total=parseDiagMs(rawDiagnostics,new String[]{"total","elapsed"});
    java.util.List<String> labels=new java.util.ArrayList<>();
    java.util.List<Integer> values=new java.util.ArrayList<>();
    if(dns>=0){labels.add("DNS");values.add(dns);}
    if(tcp>=0){labels.add("TCP");values.add(tcp);}
    if(tls>=0){labels.add("TLS");values.add(tls);}
    if(ttfb>=0){labels.add("TTFB");values.add(ttfb);}
    if(labels.size()<2)return null;
    int sum=0;for(int v:values)sum+=v;
    int scale=Math.max(1,Math.max(total,sum));
    String low=rawDiagnostics.toLowerCase(java.util.Locale.ROOT);
    boolean verifyOk=low.contains("verify")&&(low.contains("ok")||low.contains("pass")||low.contains("通过"));
    boolean verifyFail=low.contains("verify")&&!verifyOk&&(low.contains("fail")||low.contains("err")||low.contains("失败"));
    LinearLayout plate=DesignUi.column(c);
    plate.setBackground(new RecessedBoxDrawable(c,14f));
    plate.setPadding(dp(c,12),dp(c,11),dp(c,12),dp(c,11));
    LinearLayout head=DesignUi.row(c);head.setGravity(Gravity.CENTER_VERTICAL);
    int headTone=verifyOk?greenInk():verifyFail?redInk():brandAccent();
    ImageView dot=new ImageView(c);dot.setImageDrawable(new HaloDotDrawable(c,headTone));
    dot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    LinearLayout.LayoutParams dpLed=new LinearLayout.LayoutParams(dp(c,10),dp(c,10));dpLed.setMarginEnd(dp(c,6));
    head.addView(dot,dpLed);
    TextView hTitle=crisp(workspaceText(c,verifyOk?"链路核验通过":verifyFail?"链路核验异常":"连接阶段耗时",12,verifyOk?greenInk():verifyFail?redInk():inkPrimary(),true));
    hTitle.setTypeface(TYPE_SEMIBOLD);
    head.addView(hTitle,new LinearLayout.LayoutParams(0,-2,1));
    TextView hTotal=mono(crisp(workspaceText(c,"",13,inkPrimary(),true)));
    hTotal.setText(formatMs(total>0?total:sum));
    head.addView(hTotal,new LinearLayout.LayoutParams(-2,-2));
    plate.addView(head,new LinearLayout.LayoutParams(-1,-2));
    View rule=new View(c);rule.setBackground(new AdaptiveSurface(c,0,0x14111827,0x1cffffff));
    rule.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-1,Math.max(1,Math.round(dpF(c,0.5f))));
    rp.topMargin=dp(c,9);rp.bottomMargin=dp(c,8);
    plate.addView(rule,rp);
    int offset=0;
    for(int i=0;i<labels.size();i++){
      int val=values.get(i);
      LinearLayout row=DesignUi.row(c);row.setGravity(Gravity.CENTER_VERTICAL);
      if(i>0)row.setPadding(0,dp(c,7),0,0);
      TextView k=mono(crisp(workspaceText(c,labels.get(i),11,secondaryInk(),false)));
      row.addView(k,new LinearLayout.LayoutParams(dp(c,40),-2));
      int barColor=val>=150?amberAccent():brandAccent();
      WaterfallTrackView bar=new WaterfallTrackView(c,offset/(float)scale,val/(float)scale,barColor);
      LinearLayout.LayoutParams bp=new LinearLayout.LayoutParams(0,dp(c,6),1);
      bp.setMarginStart(dp(c,4));bp.setMarginEnd(dp(c,8));
      row.addView(bar,bp);
      TextView ms=mono(crisp(workspaceText(c,"",11,inkPrimary(),false)));
      ms.setText(formatMs(val));
      ms.setGravity(Gravity.END);
      row.addView(ms,new LinearLayout.LayoutParams(dp(c,46),-2));
      plate.addView(row,new LinearLayout.LayoutParams(-1,-2));
      offset+=val;
    }
    return plate;
  }
  /** Live 4-segment Swiss encryption password strength meter anchored directly to primary password field. */
  static final class PasswordMeter {
    final LinearLayout view;
    private final Context c;
    private final View[] bars=new View[4];
    private final ImageView dot;
    private final TextView status,counter;
    PasswordMeter(Context c){
      this.c=c;
      view=DesignUi.column(c);
      view.setPadding(dp(c,16),0,dp(c,16),dp(c,8));
      LinearLayout rail=DesignUi.row(c);rail.setGravity(Gravity.CENTER_VERTICAL);
      for(int i=0;i<4;i++){
        View seg=new View(c);
        seg.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(c,3),1);
        if(i>0)lp.setMarginStart(dp(c,5));
        rail.addView(seg,lp);bars[i]=seg;
      }
      view.addView(rail,new LinearLayout.LayoutParams(-1,-2));
      LinearLayout meta=DesignUi.row(c);meta.setGravity(Gravity.CENTER_VERTICAL);meta.setPadding(0,dp(c,6),0,0);
      dot=new ImageView(c);dot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      LinearLayout.LayoutParams dpLed=new LinearLayout.LayoutParams(dp(c,10),dp(c,10));dpLed.setMarginEnd(dp(c,6));
      meta.addView(dot,dpLed);
      status=crisp(workspaceText(c,"",12,secondaryInk(),false));
      status.setTypeface(TYPE_MEDIUM);status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
      meta.addView(status,new LinearLayout.LayoutParams(0,-2,1));
      counter=mono(crisp(workspaceText(c,"",11,secondaryInk(),false)));
      counter.setPaddingRelative(dp(c,8),0,0,0);
      meta.addView(counter,new LinearLayout.LayoutParams(-2,-2));
      view.addView(meta,new LinearLayout.LayoutParams(-1,-2));
      update("");
    }
    void update(CharSequence pwd){
      int len=pwd==null?0:pwd.length();
      boolean hasLow=false,hasUp=false,hasDig=false,hasSym=false;
      for(int i=0;i<len;i++){
        char ch=pwd.charAt(i);
        if(ch>='a'&&ch<='z')hasLow=true;
        else if(ch>='A'&&ch<='Z')hasUp=true;
        else if(ch>='0'&&ch<='9')hasDig=true;
        else hasSym=true;
      }
      int classes=(hasLow?1:0)+(hasUp?1:0)+(hasDig?1:0)+(hasSym?1:0);
      int level=len==0?0:len<10?1:(classes<=1&&len<14)?2:((classes>=3&&len>=12)||(classes>=2&&len>=16))?4:3;
      int barLight=level==1?0xffdc2626:level==2?0xffd97706:level==3?0xff0067d8:0xff15804e;
      int barDark=level==1?0xffff7a82:level==2?0xffff9248:level==3?0xff6da4ff:0xff34d38b;
      for(int i=0;i<4;i++){
        bars[i].setBackground(i<level
            ?new AdaptiveSurface(c,999,barLight,barDark)
            :new AdaptiveSurface(c,999,0x18111827,0x1cffffff));
      }
      String msg;int ink;
      if(len==0){msg="需 10–256 位密码，本地 AES 加密";ink=secondaryInk();}
      else if(len<10){msg="密码过短 · 还差 "+(10-len)+" 位";ink=redInk();}
      else if(level==2){msg="强度一般 · 建议混合数字或符号";ink=amberInk();}
      else if(level==3){msg="强度良好";ink=brandBlue();}
      else{msg="高强度密码";ink=greenInk();}
      dot.setImageDrawable(new HaloDotDrawable(c,ink));
      status.setText(msg);status.setTextColor(ink);
      counter.setText(len<10?(len+"/10+"):(len+"位"));
      counter.setTextColor(len>=10?inkPrimary():secondaryInk());
    }
  }
  /** Inline confirmation match row anchored directly beneath confirm-password field (zero green/red clash). */
  static final class MatchStatus {
    final LinearLayout view;private final Context c;private final ImageView dot;private final TextView label;
    MatchStatus(Context c){
      this.c=c;
      view=DesignUi.row(c);view.setGravity(Gravity.CENTER_VERTICAL);
      view.setPadding(dp(c,16),0,dp(c,16),dp(c,12));
      dot=new ImageView(c);dot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(c,10),dp(c,10));lp.setMarginEnd(dp(c,6));
      view.addView(dot,lp);
      label=crisp(workspaceText(c,"",12,secondaryInk(),false));
      label.setTypeface(TYPE_MEDIUM);label.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
      view.addView(label,new LinearLayout.LayoutParams(0,-2,1));
      view.setVisibility(View.GONE);
    }
    void update(CharSequence pwd,CharSequence repeat,boolean forceError){
      int len=pwd==null?0:pwd.length(),rlen=repeat==null?0:repeat.length();
      if(rlen==0&&!forceError){view.setVisibility(View.GONE);return;}
      boolean match=len>0&&rlen==len;
      for(int i=0;match&&i<len;i++)if(pwd.charAt(i)!=repeat.charAt(i))match=false;
      if(match&&len>=10){
        dot.setImageDrawable(new HaloDotDrawable(c,greenInk()));
        label.setText("两次输入一致");label.setTextColor(greenInk());
        view.setVisibility(View.VISIBLE);
      }else if(!match||forceError){
        dot.setImageDrawable(new HaloDotDrawable(c,redInk()));
        label.setText(forceError?"两次输入的密码不一致，请重新核对":"两次输入不一致");label.setTextColor(redInk());
        view.setVisibility(View.VISIBLE);
      }else{
        view.setVisibility(View.GONE);
      }
    }
  }
  /** Highlight case-insensitive query tokens in Mineral Cobalt + Bold for command search rows. */
  static CharSequence highlightMatch(String text,String query,int accentColor){
    if(text==null||text.isEmpty()||query==null)return text==null?"":text;
    String trimmed=query.trim();
    if(trimmed.isEmpty())return text;
    String lowText=text.toLowerCase(java.util.Locale.ROOT);
    android.text.SpannableString span=new android.text.SpannableString(text);
    boolean hit=false;
    for(String token:trimmed.toLowerCase(java.util.Locale.ROOT).split("\\s+")){
      if(token.isEmpty())continue;
      int from=0;
      while(from<lowText.length()){
        int at=lowText.indexOf(token,from);
        if(at<0)break;
        span.setSpan(new android.text.style.ForegroundColorSpan(accentColor),at,at+token.length(),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        span.setSpan(new android.text.style.StyleSpan(Typeface.BOLD),at,at+token.length(),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        hit=true;from=at+token.length();
      }
    }
    return hit?span:text;
  }
  /** Compact recessed live status strip with Halo LED for real-time telemetry readouts. */
  static final class StatusStrip {
    final LinearLayout view;private final Context c;private final ImageView dot;final TextView label;
    StatusStrip(Context c,int initialTone,String initialText){
      this.c=c;
      view=DesignUi.row(c);view.setGravity(Gravity.CENTER_VERTICAL);
      view.setBackground(new RecessedBoxDrawable(c,12f));
      view.setPadding(dp(c,16),dp(c,11),dp(c,16),dp(c,11));
      dot=new ImageView(c);dot.setImageDrawable(new HaloDotDrawable(c,initialTone));
      dot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(c,10),dp(c,10));lp.setMarginEnd(dp(c,8));
      view.addView(dot,lp);
      label=prose(workspaceText(c,initialText,ACTION_SIZE,inkPrimary(),false));
      label.setTypeface(TYPE_MEDIUM);
      label.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
      view.addView(label,new LinearLayout.LayoutParams(0,-2,1));
    }
    void update(int toneColor,String text){
      dot.setImageDrawable(new HaloDotDrawable(c,toneColor));
      if(!text.contentEquals(label.getText()))label.setText(text);
    }
  }
  static LinearLayout card(Context c){return DesignUi.card(c);}
  static void add(LinearLayout box,View card){LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.bottomMargin=dp(box.getContext(),10);box.addView(card,p);}
  static TextView secondary(Context c,String value){TextView t=text(c,value,13,MUTED,false);t.setMaxLines(3);t.setEllipsize(TextUtils.TruncateAt.END);t.setPadding(0,dp(c,5),0,0);return t;}
  /** Downloads and network use the same type, selection surface and touch area. */
  static LinearLayout workspaceTabs(Context c,String[] labels,int selected,java.util.function.IntConsumer choose){
    LinearLayout bar=DesignUi.row(c);bar.setBackgroundColor(Color.TRANSPARENT);
    boolean overflow=c.getResources().getConfiguration().fontScale>=1.4f
        ||c.getResources().getConfiguration().screenWidthDp<360;
    for(int i=0;i<labels.length;i++){
      final int index=i;boolean active=i==selected;
      Button tab=link(c,labels[i],()->choose.accept(index));
      tab.setTextSize(TAB_SIZE);tab.setTextColor(active?BLUE:MUTED);
      tab.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
      tab.setSelected(active);tab.setContentDescription(labels[i]);readable(tab);
      tab.setSingleLine(false);tab.setMaxLines(1);tab.setHorizontallyScrolling(false);tab.setEllipsize(null);
      tab.setMinWidth(0);tab.setMinimumWidth(0);tab.setMinHeight(dp(c,48));tab.setMinimumHeight(dp(c,48));
      Drawable face=surface(c,active?BLUE_SOFT:Color.TRANSPARENT,18,Color.TRANSPARENT);
      if(active)face.setAlpha(150);
      tab.setBackground(new RippleDrawable(ColorStateList.valueOf(AppAppearance.dark()?0x227faeff:0x140067d8),
          new InsetDrawable(face,dp(c,2),dp(c,6),dp(c,2),dp(c,6)),null));
      tab.setPadding(dp(c,overflow?18:4),dp(c,8),dp(c,overflow?18:4),dp(c,8));
      LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(overflow?-2:0,-2,overflow?0:1);
      if(i>0)p.leftMargin=dp(c,4);bar.addView(tab,p);
    }
    if(!overflow)return bar;
    HorizontalScrollView scroll=new HorizontalScrollView(c);scroll.setHorizontalScrollBarEnabled(false);scroll.addView(bar);
    scroll.post(()->scroll.smoothScrollTo(Math.max(0,bar.getChildAt(selected).getLeft()-dp(c,12)),0));
    LinearLayout host=DesignUi.column(c);host.addView(scroll,new LinearLayout.LayoutParams(-1,-2));return host;
  }
  static LinearLayout tabs(Context c,String[] labels,int selected,java.util.function.IntConsumer click){
    LinearLayout bar=DesignUi.row(c);bar.setPadding(dp(c,3),dp(c,3),dp(c,3),dp(c,3));
    bar.setBackground(new SegmentedTrackDrawable(c));
    boolean large=c.getResources().getConfiguration().fontScale>=1.4f;
    for(int i=0;i<labels.length;i++){
      final int n=i;boolean active=i==selected;Button b=button(c,labels[i],false,()->{hapticTick(bar);click.accept(n);});
      b.setTextSize(TypedValue.COMPLEX_UNIT_SP,13f);b.setTextColor(active?inkPrimary():secondaryInk());b.setSelected(active);b.setSingleLine(true);
      b.setTypeface(active?TYPE_SEMIBOLD:TYPE_MEDIUM);b.setLetterSpacing(0.005f);crisp(b);
      Drawable pill=active?new SegmentedThumbDrawable(c):new ColorDrawable(Color.TRANSPARENT);
      b.setBackground(new RippleDrawable(ColorStateList.valueOf(tone(0x10111827,0x1effffff)),pill,new AdaptiveSurface(c,10,Color.WHITE,Color.WHITE)));
      b.setPadding(dp(c,large?14:6),dp(c,8),dp(c,large?14:6),dp(c,8));b.setMinHeight(dp(c,40));b.setMinimumHeight(dp(c,40));
      LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(large?-2:0,-2,large?0:1);if(i>0)p.setMarginStart(dp(c,2));bar.addView(b,p);
    }
    if(!large)return bar;
    HorizontalScrollView scroll=new HorizontalScrollView(c);scroll.setHorizontalScrollBarEnabled(false);scroll.addView(bar);scroll.post(()->scroll.smoothScrollTo(Math.max(0,bar.getChildAt(selected).getLeft()-dp(c,12)),0));
    LinearLayout host=DesignUi.column(c);host.addView(scroll,new LinearLayout.LayoutParams(-1,-2));return host;
  }
  static LinearLayout nav(Activity a,int selected,java.util.function.IntConsumer action,Button[] buttons){
    if(buttons==null)buttons=new Button[DesignUi.NAV.length];
    LinearLayout bar=DesignUi.column(a);bar.setPadding(dp(a,12),dp(a,10),dp(a,12),dp(a,12));bar.setGravity(Gravity.CENTER_HORIZONTAL);
    bar.setClipChildren(false);bar.setClipToPadding(false);
    int heightDp=navHeightDp(a),height=dp(a,heightDp),radius=(heightDp+1)/2;
    GlassDock dock=new GlassDock(a);dock.setPadding(dp(a,5),dp(a,2),dp(a,5),dp(a,2));
    dock.setBackground(DesignUi.glass(a,radius));GlassMotion.press(dock,false);
    // Destinations share one pill; reading stays an independent mode control.
    FrameLayout reading=new FrameLayout(a){
      @Override protected int[] onCreateDrawableState(int extraSpace){return GlassMotion.childState(this,super.onCreateDrawableState(extraSpace+1));}
      @Override public void onVisibilityAggregated(boolean visible){super.onVisibilityAggregated(visible);if(!visible)GlassMotion.reset(this);}
    };
    reading.setBackground(DesignUi.glass(a,radius));GlassMotion.press(reading,true);
    for(int i=0;i<DesignUi.NAV.length;i++){
      final int n=i;Button b=link(a,DesignUi.NAV[i],()->action.accept(n));b.setTextSize(12);b.setGravity(Gravity.CENTER);
      // Fixed labels use their real content width, not TextView's VERY_WIDE
      // single-line scrolling layout and its compensating horizontal offset.
      b.setSingleLine(false);b.setMaxLines(1);b.setHorizontallyScrolling(false);b.setEllipsize(null);
      // Short Chinese labels still need their fallback font's full vertical metrics.
      b.setIncludeFontPadding(true);if(Build.VERSION.SDK_INT>=28)b.setFallbackLineSpacing(true);
      b.setTypeface(Typeface.create("sans-serif",Typeface.NORMAL));
      b.setMinWidth(dp(a,48));b.setMinimumWidth(dp(a,48));
      b.setPadding(dp(a,2),dp(a,8),dp(a,2),dp(a,8));
      b.setContentDescription(i==WorkspaceNavigation.READING?"进入专注阅读模式":DesignUi.NAV[i]);
      int iconDp=i==0?20:22,iconSize=dp(a,iconDp);
      Ui.Icon icon=new Ui.Icon(DesignUi.GLYPHS[i],DesignUi.GLASS_MUTED);icon.setBounds(0,0,iconSize,iconSize);
      // Equal icon-plus-gap slots align every label while preserving optical icon sizes.
      b.setCompoundDrawables(null,icon,null,null);b.setCompoundDrawablePadding(dp(a,24-iconDp));
      b.addOnLayoutChangeListener((v,l,t,r,bottom,ol,ot,or,ob)->centerDockContents((Button)v));
      b.setBackground(navFeedback(a,i==WorkspaceNavigation.READING,radius));
      if(i==WorkspaceNavigation.READING){
        reading.addView(b,new FrameLayout.LayoutParams(-1,-1));
        ((DesignUi.ActionButton)b).pressedSurface(reading);
      }else{
        dock.addView(b,new LinearLayout.LayoutParams(0,-1,1));
        ((DesignUi.ActionButton)b).pressedSurface(dock);
      }
      buttons[i]=b;
    }
    GlassNavigationRow row=new GlassNavigationRow(a,dock,reading,height);
    bar.addView(row,new LinearLayout.LayoutParams(-1,-2));markNav(buttons,selected);return bar;
  }
  /** Native workspaces use all five destinations; callbacks carry AppHub page IDs. */
  static LinearLayout workspaceNav(Activity a,int page,java.util.function.IntConsumer action,Button[] buttons){
    if(buttons==null)buttons=new Button[WORKSPACE_PAGES.length];
    if(buttons.length!=WORKSPACE_PAGES.length)throw new IllegalArgumentException("Five workspace buttons required");
    int heightDp=navHeightDp(a),radius=(heightDp+1)/2;
    GlassDock dock=new GlassDock(a,true);dock.setPadding(dp(a,5),dp(a,2),dp(a,5),dp(a,2));
    LinearLayout bar=new WorkspaceNavBar(a,dock,dp(a,heightDp));bar.setPadding(dp(a,12),dp(a,10),dp(a,12),dp(a,12));
    bar.setClipChildren(false);bar.setClipToPadding(false);
    dock.setBackground(DesignUi.glass(a,radius));GlassMotion.press(dock,false);
    for(int i=0;i<WORKSPACE_PAGES.length;i++){
      final int destination=WORKSPACE_PAGES[i];
      Button b=link(a,WORKSPACE_LABELS[i],()->action.accept(destination));b.setTextSize(12);b.setGravity(Gravity.CENTER);
      b.setSingleLine(false);b.setMaxLines(2);b.setHorizontallyScrolling(false);b.setEllipsize(null);
      b.setIncludeFontPadding(true);if(Build.VERSION.SDK_INT>=28)b.setFallbackLineSpacing(true);
      b.setTypeface(Typeface.create("sans-serif",Typeface.NORMAL));
      b.setMinWidth(dp(a,48));b.setMinimumWidth(dp(a,48));b.setContentDescription(WORKSPACE_LABELS[i]);
      int iconDp=destination==AppHub.CHAT?20:22,iconSize=dp(a,iconDp);
      Ui.Icon icon=new Ui.Icon(WORKSPACE_GLYPHS[i],DesignUi.GLASS_MUTED);icon.setBounds(0,0,iconSize,iconSize);
      b.setCompoundDrawables(null,icon,null,null);b.setCompoundDrawablePadding(dp(a,24-iconDp));
      b.addOnLayoutChangeListener((v,l,t,r,bottom,ol,ot,or,ob)->centerDockContents((Button)v));
      b.setBackground(navFeedback(a,false,radius));b.setPadding(dp(a,2),dp(a,8),dp(a,2),dp(a,8));
      dock.addView(b,new LinearLayout.LayoutParams(0,-1,1));
      ((DesignUi.ActionButton)b).pressedSurface(dock);buttons[i]=b;
    }
    markWorkspaceNav(buttons,page);return bar;
  }
  /** Equal destinations keep the system text size and grow for wrapped labels. */
  private static final class WorkspaceNavBar extends LinearLayout {
    private final GlassDock dock;private final int minimumHeight,verticalPadding;
    WorkspaceNavBar(Context c,GlassDock dock,int minimumHeight){
      super(c);this.dock=dock;this.minimumHeight=minimumHeight;verticalPadding=dp(c,16);
      setOrientation(VERTICAL);addView(dock,new LinearLayout.LayoutParams(-1,minimumHeight));
    }
    @Override protected void onMeasure(int widthSpec,int heightSpec){
      super.onMeasure(widthSpec,heightSpec);
      int count=dock.getChildCount();if(count==0)return;
      int columnWidth=Math.max(0,(dock.getMeasuredWidth()-dock.getPaddingLeft()-dock.getPaddingRight())/count);
      int height=minimumHeight;
      for(int i=0;i<count;i++){
        View button=dock.getChildAt(i);
        button.measure(MeasureSpec.makeMeasureSpec(columnWidth,MeasureSpec.EXACTLY),
          MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED));
        // Centering changes padding after layout. Measure the native content
        // with its original breathing room, without accumulating that padding.
        int content=button.getMeasuredHeight()-button.getPaddingTop()-button.getPaddingBottom();
        height=Math.max(height,content+verticalPadding+dock.getPaddingTop()+dock.getPaddingBottom());
      }
      dock.getLayoutParams().height=height;
      super.onMeasure(widthSpec,heightSpec);
    }
  }
  static void markWorkspaceNav(Button[] tabs,int page){
    int position=-1;
    for(int i=0;i<WORKSPACE_PAGES.length;i++)if(WORKSPACE_PAGES[i]==page){position=i;break;}
    markNav(tabs,position);
  }
  private static int navHeightDp(Context c){return Math.max(72,(int)Math.ceil(50+22*c.getResources().getConfiguration().fontScale));}
  private static Drawable navFeedback(Context context,boolean reading,int readingRadius){
    int radius=reading?readingRadius:23;
    Drawable content;
    if(reading){
      GradientDrawable wash=new GradientDrawable();wash.setCornerRadius(dp(context,radius));
      int selectedWash=(DesignUi.BLUE&0x00ffffff)|(AppAppearance.dark()?0x16000000:0x0e000000);
      wash.setColor(new ColorStateList(new int[][]{{android.R.attr.state_selected},{}},new int[]{selectedWash,Color.TRANSPARENT}));
      // Reading shares the requested light-blue selected wash with the dock.
      content=wash;
    }else content=new ColorDrawable(Color.TRANSPARENT);
    return new InsetDrawable(content,dp(context,LiquidGlassDrawable.INSET_DP+1)){
      @Override public boolean getPadding(Rect padding){padding.setEmpty();return false;}
    };
  }
  private static void centerDockContents(Button b){
    Drawable icon=b.getCompoundDrawables()[1];Layout label=b.getLayout();
    if(icon==null||label==null||b.getHeight()==0)return;
    // TextView pins a top compound drawable to its padding. Center the complete
    // icon/label block using the laid-out fallback glyphs and font padding.
    // getLineHeight() is only standard line spacing and can truncate this Layout.
    int block=icon.getBounds().height()+b.getCompoundDrawablePadding()+label.getHeight();
    int spare=Math.max(0,b.getHeight()-block),top=spare/2,bottom=spare-top;
    if(b.getPaddingTop()!=top||b.getPaddingBottom()!=bottom)b.setPadding(dp(b.getContext(),2),top,dp(b.getContext(),2),bottom);
  }
  static void markNav(Button[] tabs,int selected){
    if(tabs==null)return;
    GlassDock dock=null;
    for(int i=0;i<tabs.length;i++){
      Button b=tabs[i];if(b==null)continue;boolean active=i==selected;
      int ink=active?DesignUi.GLASS_INK:DesignUi.GLASS_MUTED;
      b.setSelected(active);b.setTextColor(ink);
      b.setTypeface(Typeface.create(active?"sans-serif-medium":"sans-serif",Typeface.NORMAL));
      Drawable icon=b.getCompoundDrawables()[1];if(icon instanceof Ui.Icon){((Ui.Icon)icon).color=active?DesignUi.BLUE:DesignUi.GLASS_MUTED;((Ui.Icon)icon).solid=active;}b.invalidate();
      if(b.getParent() instanceof GlassDock)dock=(GlassDock)b.getParent();
    }
    if(dock!=null)dock.selectionChanged();
  }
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
          // Apply non-IME horizontal/top safe insets immediately; let WindowInsetsAnimation drive bottom smoothly.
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

  static final class Modal extends ThemedDialog {
    final Activity a;final LinearLayout root,body,footer,head;final ScrollView scroll;final ColorDrawable footerBoundaryColor;final Drawable footerBoundary;final Button close;boolean sheet;Runnable cancel=this::dismiss;
    Modal(Activity a,String title){
      super(a);this.a=a;
      root=DesignUi.column(a);root.setClipChildren(false);root.setClipToPadding(false);
      root.setPadding(dp(a,18),dp(a,14),dp(a,18),dp(a,18));
      root.setBackground(new CardSurfaceDrawable(a,24f,0xfff2f3f6,0xff121318));
      head=DesignUi.row(a);head.setClipChildren(false);head.setClipToPadding(false);
      head.setPadding(0,0,0,dp(a,4));
      TextView heading=heroTitle(a,title);heading.setMaxLines(3);heading.setGravity(Gravity.CENTER_VERTICAL);heading.setMinimumHeight(dp(a,48));heading.setContentDescription(title);
      if(Build.VERSION.SDK_INT>=28)heading.setAccessibilityHeading(true);
      head.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
      close=iconButton(a,"close","关闭"+title,()->{hapticTick(root);cancel.run();});
      int closeInset=dp(a,8);
      AdaptiveSurface disc=new AdaptiveSurface(a,999,0xffe8eaef,0xff252935,0x1c111827,0x1cffffff,Math.max(1,Math.round(dpF(a,0.75f))));
      close.setBackground(new RippleDrawable(ColorStateList.valueOf(tone(0x14111827,0x24ffffff)),
          new InsetDrawable(disc,closeInset,closeInset,closeInset,closeInset),
          new InsetDrawable(new AdaptiveSurface(a,999,Color.WHITE,Color.WHITE),closeInset,closeInset,closeInset,closeInset)));
      head.addView(close,new LinearLayout.LayoutParams(dp(a,48),dp(a,48)));
      root.addView(head);
      body=DesignUi.column(a);scroll=new ScrollView(a);scroll.setFillViewport(false);
      // The panel permits decorative overflow, but a scrolled row must stay between the header and footer.
      scroll.addOnLayoutChangeListener((v,l,t,r,b,oldL,oldT,oldR,oldB)->{
        if(r-l!=oldR-oldL||b-t!=oldB-oldT)v.setClipBounds(new Rect(0,0,r-l,b-t));
      });
      scroll.addView(body);
      root.addView(scroll,new LinearLayout.LayoutParams(-1,-2));
      footer=DesignUi.row(a);footer.setPadding(0,dp(a,14),0,0);footer.setVisibility(View.GONE);
      footerBoundaryColor=new ColorDrawable(dividerColor());
      LayerDrawable edge=new LayerDrawable(new Drawable[]{footerBoundaryColor});edge.setLayerSize(0,-1,Math.max(1,dp(a,1)/2));edge.setLayerGravity(0,Gravity.TOP);footerBoundary=edge;
      root.addView(footer);
      setContentView(root);setCanceledOnTouchOutside(false);
      getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));getWindow().setDimAmount(AppAppearance.dark()?.58f:.32f);getWindow().addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
      AppAppearance.dialogBlur(getWindow(),a);
      getWindow().setGravity(Gravity.CENTER);getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
      if(Build.VERSION.SDK_INT>=30)root.setOnApplyWindowInsetsListener((v,in)->{v.post(this::resize);return in;});
    }
    Modal hideClose(){close.setVisibility(View.GONE);return this;}
    Modal anchorTop(int topDp){
      getWindow().setGravity(Gravity.TOP|Gravity.CENTER_HORIZONTAL);
      WindowManager.LayoutParams attrs=getWindow().getAttributes();
      attrs.y=dp(a,topDp);
      getWindow().setAttributes(attrs);
      return this;
    }
    Modal asSheet(){
      if(sheet)return this;sheet=true;
      root.setPadding(dp(a,18),dp(a,8),dp(a,18),dp(a,18));
      FrameLayout grip=new FrameLayout(a);View mark=new View(a);mark.setBackground(new AdaptiveSurface(a,999,0x22111827,0x2effffff));
      FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(dp(a,36),dp(a,4),Gravity.TOP|Gravity.CENTER_HORIZONTAL);p.topMargin=dp(a,2);grip.addView(mark,p);
      grip.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);root.addView(grip,0,new LinearLayout.LayoutParams(-1,dp(a,12)));
      getWindow().setGravity(Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);WindowManager.LayoutParams attrs=getWindow().getAttributes();attrs.y=dp(a,12);getWindow().setAttributes(attrs);
      getWindow().setWindowAnimations(R.style.FloatingPanelAnimation);return this;
    }
    void buttons(String secondary,Runnable back,String primary,Runnable save){
      footer.removeAllViews();
      boolean stacked=a.getResources().getConfiguration().fontScale>=1.4f
          ||(!secondary.isEmpty()&&!primary.isEmpty()&&(secondary.length()+primary.length()>14||secondary.length()>8||primary.length()>8));
      footer.setOrientation(stacked?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);
      if(!secondary.isEmpty()){
        Button s=button(a,secondary,false,()->{hapticClick(footer);back.run();});stylePill(s,false,isDestructiveLabel(secondary));
        if(!stacked&&!primary.isEmpty())styleDualButton(s);
        footer.addView(s,new LinearLayout.LayoutParams(stacked?-1:0,-2,stacked?0:1));
      }
      if(!primary.isEmpty()){
        Button b=button(a,primary,true,()->{hapticClick(footer);save.run();});stylePill(b,true,isDestructiveLabel(primary));
        if(!stacked&&!secondary.isEmpty())styleDualButton(b);
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(stacked?-1:0,-2,stacked?0:1.25f);
        if(footer.getChildCount()>0){if(stacked)p.topMargin=dp(a,10);else p.setMarginStart(dp(a,10));}
        footer.addView(b,p);
      }
      footer.setVisibility(footer.getChildCount()==0?View.GONE:View.VISIBLE);
    }
    Button primary(){return footer.getChildCount()==0?null:(Button)footer.getChildAt(footer.getChildCount()-1);}
    void resize(){
      if(!isShowing())return;Rect visible=new Rect();getWindow().getDecorView().getWindowVisibleDisplayFrame(visible);
      int width=Math.min(dp(a,sheet?480:420),Math.max(dp(a,200),visible.width()-dp(a,sheet?20:32))),available=visible.height();
      if(available<=0)available=a.getResources().getDisplayMetrics().heightPixels;
      int max=Math.max(dp(a,160),(int)(available*.84)),inner=width-root.getPaddingLeft()-root.getPaddingRight();
      body.measure(View.MeasureSpec.makeMeasureSpec(inner,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
      footer.measure(View.MeasureSpec.makeMeasureSpec(inner,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
      head.measure(View.MeasureSpec.makeMeasureSpec(inner,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
      int footerH=footer.getVisibility()==View.VISIBLE?footer.getMeasuredHeight():0;
      int cap=Math.max(dp(a,48),max-root.getPaddingTop()-root.getPaddingBottom()-head.getMeasuredHeight()-footerH-(sheet?dp(a,12):0));
      int lineColor=dividerColor();if(footerBoundaryColor.getColor()!=lineColor)footerBoundaryColor.setColor(lineColor);
      Drawable edge=body.getMeasuredHeight()>cap&&footer.getChildCount()>0?footerBoundary:null;
      if(footer.getBackground()!=edge){footer.setBackground(edge);footer.setPadding(0,dp(a,14),0,0);}
      scroll.getLayoutParams().height=Math.min(cap,body.getMeasuredHeight());scroll.requestLayout();getWindow().setLayout(width,-2);
    }
    @Override public void show(){
      super.show();
      if(getWindow()!=null)getWindow().setDimAmount(AppAppearance.dark()?.58f:.32f);
      restyleModalControls(root);resize();
      if(!sheet&&(Build.VERSION.SDK_INT<26||ValueAnimator.areAnimatorsEnabled())){
        root.setAlpha(0f);root.setScaleX(0.965f);root.setScaleY(0.965f);
        root.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(190).setInterpolator(DAMPED).start();
      }
    }
    @Override public void onBackPressed(){cancel.run();}
    void note(String s){
      TextView t=workspaceText(a,"",13,secondaryInk(),false);DesignUi.readable(t,s,"重新加载","配色");
      balancedBreaks(t);
      t.setPadding(dp(a,4),dp(a,8),dp(a,4),dp(a,8));body.addView(t);
    }
  }
  static Modal message(Activity a,String title,String value){
    Modal d=new Modal(a,title);
    LinearLayout card=modalGroup(a);card.setPadding(dp(a,16),dp(a,14),dp(a,16),dp(a,14));
    TextView bodyText=workspaceText(a,value,BODY_SIZE,TEXT,false);bodyText.setTextIsSelectable(true);
    balancedBreaks(bodyText);
    card.addView(bodyText,new LinearLayout.LayoutParams(-1,-2));
    d.body.addView(card,new LinearLayout.LayoutParams(-1,-2));
    d.buttons("关闭",d::dismiss,"",()->{});d.show();return d;
  }
}
