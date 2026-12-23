package local.pocketchat;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.View;

/** Custom machined surfaces, recessed wells, LED indicators, switch tracks, and vector gauges. */
final class ReferenceSurfaces {
  private ReferenceSurfaces() {}

  private static int blendArgb(int from,int to,float t){
    float r=Math.max(0f,Math.min(1f,t)),inv=1f-r;
    int a=Math.round(((from>>>24)&0xff)*inv+((to>>>24)&0xff)*r);
    int cr=Math.round(((from>>>16)&0xff)*inv+((to>>>16)&0xff)*r);
    int cg=Math.round(((from>>>8)&0xff)*inv+((to>>>8)&0xff)*r);
    int cb=Math.round((from&0xff)*inv+(to&0xff)*r);
    return (a<<24)|(cr<<16)|(cg<<8)|cb;
  }

  static class AdaptiveSurface extends GradientDrawable {
    final int lightFill,darkFill,lightStroke,darkStroke,strokePx;
    private int lastPalette;
    AdaptiveSurface(Context c,int radiusDp,int lightFill,int darkFill){this(c,radiusDp,lightFill,darkFill,0,0,0);}
    AdaptiveSurface(Context c,int radiusDp,int lightFill,int darkFill,int lightStroke,int darkStroke){
      this(c,radiusDp,lightFill,darkFill,lightStroke,darkStroke,Math.max(1,Math.round(ReferenceUi.dpF(c,0.55f))));
    }
    AdaptiveSurface(Context c,int radiusDp,int lightFill,int darkFill,int lightStroke,int darkStroke,int strokePx){
      this.lightFill=lightFill;this.darkFill=darkFill;this.lightStroke=lightStroke;this.darkStroke=darkStroke;this.strokePx=strokePx;
      setCornerRadius(ReferenceUi.dp(c,radiusDp));sync();
    }
    void sync(){
      if(lastPalette==AppAppearance.paletteId())return;
      lastPalette=AppAppearance.paletteId();
      setColor(lightFill==darkFill?lightFill:ReferenceUi.tone(lightFill,darkFill));
      int stroke=ReferenceUi.tone(lightStroke,darkStroke);
      setStroke(stroke==0?0:strokePx,stroke);
    }
    @Override public void draw(Canvas canvas){sync();super.draw(canvas);}
  }

  /** Zero-elevation Luminous Glass card: pure ceramic/obsidian fill, hairline rim, and crisp top specular light-catch. */
  static class CardSurfaceDrawable extends Drawable {
    private final Paint fill=new Paint(Paint.ANTI_ALIAS_FLAG),rim=new Paint(Paint.ANTI_ALIAS_FLAG),spine=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF face=new RectF(),edge=new RectF();
    private final float density,radiusDp;
    private final int lightBg,darkBg;
    private Shader darkTopSpine,lightTopSpine;
    CardSurfaceDrawable(Context c,float radiusDp){this(c,radiusDp,0xffffffff,0xff171a21);}
    CardSurfaceDrawable(Context c,float radiusDp,int lightBg,int darkBg){
      density=c.getResources().getDisplayMetrics().density;this.radiusDp=radiusDp;this.lightBg=lightBg;this.darkBg=darkBg;
      fill.setStyle(Paint.Style.FILL);rim.setStyle(Paint.Style.STROKE);spine.setStyle(Paint.Style.STROKE);
    }
    @Override protected void onBoundsChange(Rect b){
      face.set(b);edge.set(face);float inset=0.38f*density;edge.inset(inset,inset);
      float r=Math.min(radiusDp*density,Math.min(face.width(),face.height())*.5f);
      if(face.width()>r*2f+2f){
        darkTopSpine=new LinearGradient(face.left+r,face.top,face.right-r,face.top,
            new int[]{0x00ffffff,0x34ffffff,0x00ffffff},new float[]{0f,0.5f,1f},Shader.TileMode.CLAMP);
        lightTopSpine=new LinearGradient(face.left+r,face.top,face.right-r,face.top,
            new int[]{0x00ffffff,0xd8ffffff,0x00ffffff},new float[]{0f,0.5f,1f},Shader.TileMode.CLAMP);
      }else{darkTopSpine=null;lightTopSpine=null;}
    }
    @Override public void draw(Canvas canvas){
      if(face.isEmpty())return;
      boolean dark=AppAppearance.dark();
      float r=Math.min(radiusDp*density,Math.min(face.width(),face.height())*.5f);
      fill.setColor(ReferenceUi.tone(lightBg,darkBg));
      canvas.drawRoundRect(face,r,r,fill);
      rim.setStrokeWidth(Math.max(1f,(dark?0.58f:0.68f)*density));
      rim.setColor(AppAppearance.warm()?DesignUi.LINE:dark?0x1bffffff:0x150f172a);
      canvas.drawRoundRect(edge,Math.max(0f,r-0.38f*density),Math.max(0f,r-0.38f*density),rim);
      Shader sp=dark?darkTopSpine:lightTopSpine;
      if(sp!=null&&face.width()>r*2f+2f){
        spine.setShader(sp);spine.setStrokeWidth(Math.max(1f,0.7f*density));
        float y=face.top+0.55f*density;
        canvas.drawLine(face.left+r,y,face.right-r,y,spine);
        spine.setShader(null);
      }
      if(!dark&&face.width()>r*2f+2f){
        spine.setShader(null);
        spine.setColor(0x0c0f172a);spine.setStrokeWidth(Math.max(1f,0.75f*density));
        float y=face.bottom-0.45f*density;
        canvas.drawLine(face.left+r,y,face.right-r,y,spine);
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

  /** Clean frosted neutral glass card for contextual quick-add actions (new environment / new tab / import). */
  static class DashedGlassDrawable extends Drawable {
    private final Paint fill=new Paint(Paint.ANTI_ALIAS_FLAG),rim=new Paint(Paint.ANTI_ALIAS_FLAG),spine=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF face=new RectF(),edge=new RectF();
    private final float density,radiusDp;
    private Shader topSpine;
    DashedGlassDrawable(Context c,float radiusDp){
      this.density=c.getResources().getDisplayMetrics().density;
      this.radiusDp=radiusDp;
      fill.setStyle(Paint.Style.FILL);
      rim.setStyle(Paint.Style.STROKE);
      spine.setStyle(Paint.Style.STROKE);
    }
    @Override protected void onBoundsChange(Rect b){
      face.set(b);edge.set(face);float ins=0.5f*density;edge.inset(ins,ins);
      float r=Math.min(radiusDp*density,Math.min(face.width(),face.height())*.5f);
      if(face.width()>r*2f+2f){
        topSpine=new LinearGradient(face.left+r,face.top,face.right-r,face.top,
            new int[]{0x00ffffff,0x48ffffff,0x00ffffff},new float[]{0f,0.5f,1f},Shader.TileMode.CLAMP);
      }else topSpine=null;
    }
    @Override public void draw(Canvas canvas){
      if(face.isEmpty())return;
      boolean dark=AppAppearance.dark();
      float r=Math.min(radiusDp*density,Math.min(face.width(),face.height())*.5f);
      fill.setColor((ReferenceUi.cardBg()&0xffffff)|(dark?0xb8000000:0xcc000000));
      canvas.drawRoundRect(face,r,r,fill);
      rim.setStrokeWidth(Math.max(1f,0.75f*density));
      rim.setColor(dark?0x22ffffff:0x1a0f172a);
      canvas.drawRoundRect(edge,Math.max(0f,r-0.5f*density),Math.max(0f,r-0.5f*density),rim);
      if(topSpine!=null&&face.width()>r*2f+2f){
        spine.setShader(topSpine);spine.setStrokeWidth(Math.max(1f,0.68f*density));
        float y=face.top+0.55f*density;
        canvas.drawLine(face.left+r,y,face.right-r,y,spine);
        spine.setShader(null);
      }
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
      fill.setColor(ReferenceUi.recessedBg());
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
    private float focusProgress;
    private android.animation.ValueAnimator focusAnim;
    private final RectF focusRect=new RectF();
    FieldWell(Context c){this(c,false);}
    FieldWell(Context c,boolean danger){super(c,14f);this.danger=danger;}
    void setError(boolean error){if(danger==error)return;danger=error;invalidateSelf();}
    @Override public boolean isStateful(){return true;}
    @Override protected boolean onStateChange(int[] states){
      boolean nextFocus=false,nextEnabled=false;
      for(int s:states){if(s==android.R.attr.state_focused)nextFocus=true;if(s==android.R.attr.state_enabled)nextEnabled=true;}
      if(nextFocus==focused&&nextEnabled==enabled)return false;
      boolean focusChanged=nextFocus!=focused;
      focused=nextFocus;enabled=nextEnabled;
      if(focusChanged){
        if(focusAnim!=null){focusAnim.cancel();focusAnim=null;}
        float target=focused?1f:0f;
        if(!ReferenceUi.animationsEnabled()||!isVisible()||getCallback()==null){
          focusProgress=target;
        }else{
          focusAnim=android.animation.ValueAnimator.ofFloat(focusProgress,target);
          focusAnim.setDuration(focused?175:140);
          focusAnim.setInterpolator(ReferenceUi.SPRING_OUT);
          focusAnim.addUpdateListener(v->{focusProgress=(float)v.getAnimatedValue();invalidateSelf();});
          focusAnim.start();
        }
      }
      invalidateSelf();return true;
    }
    @Override public void jumpToCurrentState(){
      if(focusAnim!=null){focusAnim.cancel();focusAnim=null;}
      focusProgress=focused?1f:0f;
      invalidateSelf();
    }
    private static int blendColor(int from,int to,float t){
      float r=Math.max(0f,Math.min(1f,t)),inv=1f-r;
      int a=Math.round(((from>>>24)&0xff)*inv+((to>>>24)&0xff)*r);
      int cr=Math.round(((from>>>16)&0xff)*inv+((to>>>16)&0xff)*r);
      int cg=Math.round(((from>>>8)&0xff)*inv+((to>>>8)&0xff)*r);
      int cb=Math.round((from&0xff)*inv+(to&0xff)*r);
      return (a<<24)|(cr<<16)|(cg<<8)|cb;
    }
    @Override protected void drawBase(Canvas canvas,boolean dark,float r){
      fill.setColor(ReferenceUi.cardBg());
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
      int restColor=danger?ReferenceUi.redInk():(dark?0x42ffffff:0x42111827);
      int activeColor=danger?ReferenceUi.redInk():ReferenceUi.brandAccent();
      float fp=Math.max(0f,Math.min(1f,focusProgress));
      if(fp>0.01f){
        int haloAlpha=Math.round((dark?38f:26f)*fp*(enabled?1f:0.5f));
        rim.setStrokeWidth(Math.max(2f,2.6f*density));
        rim.setColor((activeColor&0x00ffffff)|(haloAlpha<<24));
        focusRect.set(face);float hIns=1.3f*density;focusRect.inset(hIns,hIns);
        canvas.drawRoundRect(focusRect,Math.max(0f,r-hIns),Math.max(0f,r-hIns),rim);
      }
      float sw=Math.max(1f,(1.0f+0.55f*fp)*density);
      rim.setStrokeWidth(sw);
      rim.setColor(blendColor(restColor,activeColor,fp));
      if(!enabled)rim.setAlpha(140);
      focusRect.set(face);float ins=sw*.5f;focusRect.inset(ins,ins);
      canvas.drawRoundRect(focusRect,Math.max(0f,r-ins),Math.max(0f,r-ins),rim);
    }
  }

  /** Frosted luminous segmented control track: soft #E8EBF1 light / #141720 dark with minimal optical edge. */
  static class SegmentedTrackDrawable extends RecessedBoxDrawable {
    SegmentedTrackDrawable(Context c){super(c,16f);}
    @Override protected void drawBase(Canvas canvas,boolean dark,float r){
      fill.setColor(ReferenceUi.recessedBg());
      canvas.drawRoundRect(face,r,r,fill);
      rim.setStrokeWidth(Math.max(1f,0.5f*density));
      rim.setColor(dark?0x14ffffff:0x0f0f172a);
      canvas.drawRoundRect(edge,Math.max(0f,r-0.35f*density),Math.max(0f,r-0.35f*density),rim);
    }
  }

  /** Floating luminous segmented thumb: crisp porcelain white light / specular glass slate dark. */
  static class SegmentedThumbDrawable extends Drawable {
    private final Paint fill=new Paint(Paint.ANTI_ALIAS_FLAG),rim=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF face=new RectF(),edge=new RectF();
    private final float density;
    SegmentedThumbDrawable(Context c){density=c.getResources().getDisplayMetrics().density;fill.setStyle(Paint.Style.FILL);rim.setStyle(Paint.Style.STROKE);}
    @Override protected void onBoundsChange(Rect b){face.set(b);edge.set(face);edge.inset(0.28f*density,0.28f*density);}
    @Override public void draw(Canvas canvas){
      if(face.isEmpty())return;
      boolean dark=AppAppearance.dark();float r=Math.min(12f*density,Math.min(face.width(),face.height())*.5f);
      fill.setColor(ReferenceUi.cardBg());canvas.drawRoundRect(face,r,r,fill);
      rim.setStrokeWidth(Math.max(1f,0.55f*density));rim.setColor(dark?0x22ffffff:0x100f172a);
      canvas.drawRoundRect(edge,Math.max(0f,r-0.28f*density),Math.max(0f,r-0.28f*density),rim);
      if(face.width()>r*2f+2f){
        if(dark){
          rim.setStrokeWidth(Math.max(1f,0.7f*density));rim.setColor(0x40ffffff);
          float y=face.top+0.5f*density;canvas.drawLine(face.left+r,y,face.right-r,y,rim);
        }else{
          rim.setStrokeWidth(Math.max(1f,0.85f*density));rim.setColor(0x100f172a);
          float y=face.bottom-0.45f*density;canvas.drawLine(face.left+r,y,face.right-r,y,rim);
        }
      }
    }
    @Override public void setAlpha(int a){fill.setAlpha(a);rim.setAlpha(a);invalidateSelf();}
    @Override public void setColorFilter(ColorFilter f){fill.setColorFilter(f);invalidateSelf();}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
  }

  /** Precision LED status indicator: 5.3dp solid core + 10dp 20% alpha outer halo. */
  static class HaloDotDrawable extends Drawable {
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
      int resolved=AppAppearance.color(color);
      paint.setColor((resolved&0x00ffffff)|0x33000000);canvas.drawCircle(cx,cy,haloR,paint);
      paint.setColor(resolved);canvas.drawCircle(cx,cy,coreR,paint);
    }
    @Override public void setAlpha(int a){paint.setAlpha(a);invalidateSelf();}
    @Override public void setColorFilter(ColorFilter f){paint.setColorFilter(f);invalidateSelf();}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
  }

  /** Semantic banner: 14dp radius + left 2.7dp solid vertical bar + 0.5dp semantically tinted outer border. */
  static class AccentBannerDrawable extends Drawable {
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
      int bar=level==2?ReferenceUi.brandAccent():level>0?ReferenceUi.greenInk():level==0?ReferenceUi.amberAccent():ReferenceUi.redInk();
      int bg=blendArgb(DesignUi.CARD,bar,dark?.11f:.065f);
      int border=(bar&0x00ffffff)|(dark?0x33000000:0x26000000);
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

  static class IconTileDrawable extends Drawable {
    final Context c;final String glyph;final Ui.Icon icon;final boolean destructive,accent,boxed;final int sizePx,radiusPx,insetPx;
    final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG),rim=new Paint(Paint.ANTI_ALIAS_FLAG),glint=new Paint(Paint.ANTI_ALIAS_FLAG);
    final RectF box=new RectF();final float strokePx,density;
    private Shader cachedFill;private int cachedPalette;private int cachedW,cachedH;
    IconTileDrawable(Context c,String glyph,int sizeDp,boolean destructive,boolean accent){
      this.c=c;this.glyph=glyph==null?"":glyph;this.destructive=destructive;this.accent=accent;
      this.density=c.getResources().getDisplayMetrics().density;
      this.boxed=sizeDp>=24||accent;
      this.sizePx=ReferenceUi.dp(c,sizeDp);
      this.radiusPx=ReferenceUi.dp(c,sizeDp>=48?16:sizeDp>=36?12:sizeDp>=30?10:sizeDp>=26?8:7);
      this.insetPx=boxed?ReferenceUi.dp(c,sizeDp>=48?11:sizeDp>=36?8:sizeDp>=30?6:sizeDp>=26?5:4):ReferenceUi.dp(c,Math.max(2,(sizeDp-19)/2));
      this.strokePx=Math.max(1f,density*.6f);
      rim.setStyle(Paint.Style.STROKE);rim.setStrokeWidth(strokePx);
      glint.setStyle(Paint.Style.STROKE);glint.setStrokeWidth(Math.max(1f,density*.6f));
      this.icon=new Ui.Icon(this.glyph,Color.GRAY);
      this.icon.duotone=boxed;
      this.icon.strokeWeight=sizeDp>=44?1.52f:sizeDp<=24?1.82f:1.68f;
      setBounds(0,0,sizePx,sizePx);
    }
    private int semanticFamily(){
      if(destructive)return -1;
      if(accent)return 1;
      switch(glyph){
        case "globe":case "browser":case "window":case "search":case "refresh":case "node":case "brand":
        case "ai-antigravity":case "desktop":case "network":case "scan":return 1; // Cobalt
        case "shield":case "activity":case "check":case "battery":case "ai-chatgpt":return 2; // Jade
        case "lock":case "star":case "backup":case "tag":case "ai-claude":case "cookie":case "torch":return 3; // Warm Amber
        case "appearance":case "book":case "grid":case "cpu":case "download":case "folder":case "zoom":
        case "filter":case "ai-gemini":case "phone":case "rotate":return 4; // Royal Indigo
        case "chat":case "feedback":case "info":case "file":case "file-pdf":case "new":case "bell":
        case "share":case "clipboard":case "language":case "shortcut":case "home":return 5; // Aqua Teal
        default:return 0; // Neutral Glass Slate
      }
    }
    @Override public int getIntrinsicWidth(){return sizePx;}
    @Override public int getIntrinsicHeight(){return sizePx;}
    @Override public void draw(Canvas canvas){
      Rect b=getBounds();box.set(b.left,b.top,b.right,b.bottom);
      boolean dark=AppAppearance.dark();
      int fam=semanticFamily();
      int fg,fillTop,fillBot,edge;
      if(AppAppearance.warm()){
        fg=fam<0?ReferenceUi.redInk():fam==2?ReferenceUi.greenInk():
            fam==3?ReferenceUi.amberInk():fam==0?ReferenceUi.secondaryInk():ReferenceUi.brandBlue();
        fillTop=DesignUi.CARD;
        fillBot=blendArgb(DesignUi.CARD,fg,.12f);
        edge=blendArgb(DesignUi.CARD,fg,.2f);
      }else if(fam==-1){
        fg=dark?0xffff858d:0xffd92332;
        fillTop=dark?0xff361920:0xfffff0f1;
        fillBot=dark?0xff261218:0xffffe1e4;
        edge=dark?0x48ff5c64:0x32dc2626;
      }else if(fam==1){
        fg=dark?0xff84bdff:0xff005ce0;
        fillTop=dark?0xff1a2e4d:0xffeef5ff;
        fillBot=dark?0xff122038:0xffdcebff;
        edge=dark?0x486da4ff:0x300067d8;
      }else if(fam==2){
        fg=dark?0xff4de3a4:0xff0b7c4e;
        fillTop=dark?0xff143328:0xffebfbf3;
        fillBot=dark?0xff0f241d:0xffd5f5e5;
        edge=dark?0x4434d38b:0x300f7344;
      }else if(fam==3){
        fg=dark?0xffffba66:0xffc25e04;
        fillTop=dark?0xff362815:0xfffff6e8;
        fillBot=dark?0xff261c0f:0xffffe9cc;
        edge=dark?0x46ffaa52:0x32d97706;
      }else if(fam==4){
        fg=dark?0xffb2a8ff:0xff4f43d4;
        fillTop=dark?0xff262245:0xfff3f0ff;
        fillBot=dark?0xff1b1833:0xffe4dfff;
        edge=dark?0x469a8fff:0x305349d6;
      }else if(fam==5){
        fg=dark?0xff63dbf2:0xff097691;
        fillTop=dark?0xff14313c:0xffebf9fc;
        fillBot=dark?0xff0f232c:0xffd4f1f8;
        edge=dark?0x4448c8e2:0x300b7a94;
      }else{
        fg=dark?0xffb8c0cf:0xff4c5361;
        fillTop=dark?0xff262b38:0xfff6f8fb;
        fillBot=dark?0xff1d212c:0xffe9edf5;
        edge=dark?0x26ffffff:0x1a0f172a;
      }
      if(boxed){
        if(cachedFill==null||cachedPalette!=AppAppearance.paletteId()||cachedW!=b.width()||cachedH!=b.height()){
          cachedPalette=AppAppearance.paletteId();cachedW=b.width();cachedH=b.height();
          cachedFill=new LinearGradient(box.left,box.top,box.left,box.bottom,fillTop,fillBot,Shader.TileMode.CLAMP);
        }
        paint.setShader(cachedFill);
        canvas.drawRoundRect(box,radiusPx,radiusPx,paint);
        paint.setShader(null);
        box.inset(strokePx*.5f,strokePx*.5f);rim.setColor(edge);canvas.drawRoundRect(box,radiusPx,radiusPx,rim);
        if(box.width()>radiusPx*2f){
          glint.setColor(dark?0x36ffffff:0xaaffffff);
          float y=box.top+0.55f*density;
          canvas.drawLine(box.left+radiusPx,y,box.right-radiusPx,y,glint);
        }
      }
      icon.color=fg;icon.setBounds(b.left+insetPx,b.top+insetPx,b.right-insetPx,b.bottom-insetPx);icon.draw(canvas);
    }
    @Override public void setAlpha(int a){paint.setAlpha(a);rim.setAlpha(a);glint.setAlpha(a);icon.setAlpha(a);}
    @Override public void setColorFilter(ColorFilter f){paint.setColorFilter(f);rim.setColorFilter(f);glint.setColorFilter(f);icon.setColorFilter(f);}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
  }

  /** Sleek luminous 44x25dp switch track with smooth 180ms stateful color cross-fade. */
  static final class SwitchTrackDrawable extends Drawable {
    private final Paint fill=new Paint(Paint.ANTI_ALIAS_FLAG),rim=new Paint(Paint.ANTI_ALIAS_FLAG),shade=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box=new RectF(),edge=new RectF();
    private final float density;
    private final int wPx,hPx;
    private boolean checked,initialized;
    private float checkedFraction;
    private android.animation.ValueAnimator anim;
    SwitchTrackDrawable(Context c,boolean initialChecked){
      this.density=c.getResources().getDisplayMetrics().density;
      this.wPx=ReferenceUi.dp(c,44);this.hPx=ReferenceUi.dp(c,25);
      this.checked=initialChecked;this.checkedFraction=initialChecked?1f:0f;
      fill.setStyle(Paint.Style.FILL);rim.setStyle(Paint.Style.STROKE);shade.setStyle(Paint.Style.STROKE);
    }
    @Override public boolean isStateful(){return true;}
    @Override protected boolean onStateChange(int[] states){
      boolean next=false;
      for(int s:states)if(s==android.R.attr.state_checked){next=true;break;}
      if(!initialized){
        initialized=true;checked=next;checkedFraction=next?1f:0f;invalidateSelf();return true;
      }
      if(next==checked)return false;
      checked=next;
      if(anim!=null){anim.cancel();anim=null;}
      float target=checked?1f:0f;
      if(!ReferenceUi.animationsEnabled()||!isVisible()||getCallback()==null){
        checkedFraction=target;invalidateSelf();return true;
      }
      anim=android.animation.ValueAnimator.ofFloat(checkedFraction,target);
      anim.setDuration(180);
      anim.setInterpolator(ReferenceUi.SPRING_OUT);
      anim.addUpdateListener(v->{checkedFraction=(float)v.getAnimatedValue();invalidateSelf();});
      anim.start();
      return true;
    }
    @Override public void jumpToCurrentState(){
      if(anim!=null){anim.cancel();anim=null;}
      checkedFraction=checked?1f:0f;
      invalidateSelf();
    }
    @Override public int getIntrinsicWidth(){return wPx;}
    @Override public int getIntrinsicHeight(){return hPx;}
    @Override public void draw(Canvas canvas){
      Rect b=getBounds();if(b.isEmpty())return;
      boolean dark=AppAppearance.dark();
      float top=b.centerY()-hPx*.5f,bottom=top+hPx;
      box.set(b.left,top,b.right,bottom);
      float r=hPx*.5f;
      fill.setColor(blendArgb(dark?0xff272b36:0xffd5d9e2,dark?0xff3b82f6:ReferenceUi.brandAccent(),checkedFraction));
      canvas.drawRoundRect(box,r,r,fill);
      edge.set(box);edge.inset(0.35f*density,0.35f*density);
      rim.setStrokeWidth(Math.max(1f,0.55f*density));
      rim.setColor(blendArgb(dark?0x1cffffff:0x120f172a,dark?0x3893c5fd:0x22003d82,checkedFraction));
      canvas.drawRoundRect(edge,r-0.35f*density,r-0.35f*density,rim);
      if(box.width()>hPx){
        shade.setStrokeWidth(Math.max(1f,0.75f*density));
        shade.setColor(blendArgb(dark?0x42000000:0x140f172a,dark?0x34ffffff:0x28ffffff,checkedFraction));
        float y=box.top+0.65f*density;
        canvas.drawLine(box.left+r,y,box.right-r,y,shade);
      }
    }
    @Override public void setAlpha(int a){fill.setAlpha(a);rim.setAlpha(a);shade.setAlpha(a);invalidateSelf();}
    @Override public void setColorFilter(ColorFilter f){fill.setColorFilter(f);invalidateSelf();}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
  }

  /** Precision 19dp white porcelain thumb that elastically stretches horizontally into a 22.5dp pill on press. */
  static final class SwitchThumbDrawable extends Drawable {
    private final Paint shadow=new Paint(Paint.ANTI_ALIAS_FLAG),disc=new Paint(Paint.ANTI_ALIAS_FLAG),rim=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF pill=new RectF(),shadowPill=new RectF();
    private final float density;
    private final int sizePx;
    private boolean pressed;
    private float pressMorph;
    private android.animation.ValueAnimator anim;
    SwitchThumbDrawable(Context c){
      density=c.getResources().getDisplayMetrics().density;
      sizePx=ReferenceUi.dp(c,25);
      shadow.setStyle(Paint.Style.FILL);shadow.setColor(0x26000000);
      disc.setStyle(Paint.Style.FILL);disc.setColor(Color.WHITE);
      rim.setStyle(Paint.Style.STROKE);rim.setStrokeWidth(Math.max(1f,0.5f*density));rim.setColor(0x14000000);
    }
    @Override public boolean isStateful(){return true;}
    @Override protected boolean onStateChange(int[] states){
      boolean down=false;
      for(int s:states)if(s==android.R.attr.state_pressed){down=true;break;}
      if(down==pressed)return false;
      pressed=down;
      if(anim!=null){anim.cancel();anim=null;}
      float target=pressed?1f:0f;
      if(!ReferenceUi.animationsEnabled()||!isVisible()||getCallback()==null){
        pressMorph=target;invalidateSelf();return true;
      }
      anim=android.animation.ValueAnimator.ofFloat(pressMorph,target);
      anim.setDuration(pressed?115:185);
      anim.setInterpolator(pressed?ReferenceUi.DAMPED:ReferenceUi.SPRING_BOUNCE);
      anim.addUpdateListener(v->{pressMorph=(float)v.getAnimatedValue();invalidateSelf();});
      anim.start();
      return true;
    }
    @Override public void jumpToCurrentState(){
      if(anim!=null){anim.cancel();anim=null;}
      pressMorph=pressed?1f:0f;
      invalidateSelf();
    }
    @Override public int getIntrinsicWidth(){return sizePx;}
    @Override public int getIntrinsicHeight(){return sizePx;}
    @Override public void draw(Canvas canvas){
      Rect b=getBounds();if(b.isEmpty())return;
      float cx=b.exactCenterX(),cy=b.exactCenterY(),r=9.5f*density;
      float halfW=r+Math.max(0f,pressMorph)*1.75f*density;
      shadow.setAlpha(Math.round(38+16*Math.max(0f,Math.min(1f,pressMorph))));
      shadowPill.set(cx-halfW,cy-r+0.85f*density,cx+halfW,cy+r+0.85f*density);
      canvas.drawRoundRect(shadowPill,r,r,shadow);
      pill.set(cx-halfW,cy-r,cx+halfW,cy+r);
      canvas.drawRoundRect(pill,r,r,disc);
      pill.inset(0.25f*density,0.25f*density);
      canvas.drawRoundRect(pill,Math.max(0f,r-0.25f*density),Math.max(0f,r-0.25f*density),rim);
    }
    @Override public void setAlpha(int a){shadow.setAlpha(a);disc.setAlpha(a);rim.setAlpha(a);invalidateSelf();}
    @Override public void setColorFilter(ColorFilter f){disc.setColorFilter(f);invalidateSelf();}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
  }

  /** Elastic vector signal bridge with calm live telemetry halo pulse when connected and visible. */
  static class RouteBridgeView extends View {
    private final Paint line=new Paint(Paint.ANTI_ALIAS_FLAG),halo=new Paint(Paint.ANTI_ALIAS_FLAG),core=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float d;private final int toneColor;
    private float pulsePhase;
    private android.animation.ValueAnimator pulseAnim;
    RouteBridgeView(Context c){this(c,ReferenceUi.secondaryInk());}
    RouteBridgeView(Context c,int toneColor){
      super(c);this.d=c.getResources().getDisplayMetrics().density;this.toneColor=toneColor;
      line.setStyle(Paint.Style.STROKE);line.setStrokeCap(Paint.Cap.ROUND);line.setStrokeJoin(Paint.Join.ROUND);
      halo.setStyle(Paint.Style.FILL);core.setStyle(Paint.Style.FILL);
      setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
    private boolean shouldPulse(){
      int g=ReferenceUi.greenInk();
      return AppAppearance.color(toneColor)==g
          &&isAttachedToWindow()&&isShown()&&getWindowVisibility()==VISIBLE&&ReferenceUi.animationsEnabled();
    }
    private void syncPulse(){
      if(shouldPulse()){
        if(pulseAnim!=null&&pulseAnim.isRunning())return;
        pulseAnim=android.animation.ValueAnimator.ofFloat(0f,1f);
        pulseAnim.setDuration(2200);
        pulseAnim.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        pulseAnim.setInterpolator(new android.view.animation.LinearInterpolator());
        pulseAnim.addUpdateListener(v->{pulsePhase=(float)v.getAnimatedValue();invalidate();});
        pulseAnim.start();
      }else if(pulseAnim!=null){
        pulseAnim.cancel();pulseAnim=null;pulsePhase=0f;invalidate();
      }
    }
    @Override protected void onAttachedToWindow(){super.onAttachedToWindow();syncPulse();}
    @Override protected void onDetachedFromWindow(){super.onDetachedFromWindow();syncPulse();}
    @Override public void onVisibilityAggregated(boolean isVisible){super.onVisibilityAggregated(isVisible);syncPulse();}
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
      float breath=pulseAnim!=null?(float)(0.5-0.5*Math.cos(pulsePhase*Math.PI*2d)):0f;
      int haloAlpha=Math.round(54-22*breath);
      halo.setColor((AppAppearance.color(toneColor)&0x00ffffff)|(Math.max(12,haloAlpha)<<24));
      core.setColor(AppAppearance.color(toneColor));
      canvas.drawCircle(cx,cy,(5.0f+1.55f*breath)*d,halo);
      canvas.drawCircle(cx,cy,2.65f*d,core);
    }
  }

  /** Proportional pill bar segment for Horology latency waterfall tracks with smooth 1-shot fill reveal. */
  static final class WaterfallTrackView extends View {
    private final Paint track=new Paint(Paint.ANTI_ALIAS_FLAG),fill=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box=new RectF(),seg=new RectF();
    private final float d,startFrac,spanFrac;private final int toneColor;
    private float reveal=1f;
    private boolean revealed;
    private android.animation.ValueAnimator anim;
    WaterfallTrackView(Context c){this(c,0f,1f,ReferenceUi.brandAccent());}
    WaterfallTrackView(Context c,float startFrac,float spanFrac,int toneColor){
      super(c);this.d=c.getResources().getDisplayMetrics().density;
      this.startFrac=Math.max(0f,Math.min(0.92f,startFrac));
      this.spanFrac=Math.max(0.06f,Math.min(1f-this.startFrac,spanFrac));
      this.toneColor=toneColor;
      track.setStyle(Paint.Style.FILL);fill.setStyle(Paint.Style.FILL);
      setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
    @Override protected void onAttachedToWindow(){
      super.onAttachedToWindow();
      if(!revealed&&ReferenceUi.animationsEnabled()){
        revealed=true;reveal=0f;
        anim=android.animation.ValueAnimator.ofFloat(0f,1f);
        anim.setDuration(320);anim.setInterpolator(ReferenceUi.SPRING_OUT);
        anim.addUpdateListener(v->{reveal=(float)v.getAnimatedValue();invalidate();});
        anim.start();
      }else{reveal=1f;revealed=true;}
    }
    @Override protected void onDetachedFromWindow(){
      super.onDetachedFromWindow();
      if(anim!=null){anim.cancel();anim=null;}
      reveal=1f;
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
      float x0=startFrac*w,targetX1=Math.max(x0+Math.max(h,5*d),Math.min(w,(startFrac+spanFrac)*w));
      if(targetX1>w){x0=Math.max(0,w-Math.max(h,5*d));targetX1=w;}
      float x1=x0+(targetX1-x0)*reveal;
      if(x1-x0<h*0.4f)x1=Math.min(targetX1,x0+h*0.4f);
      seg.set(x0,0,x1,h);
      fill.setColor(AppAppearance.color(toneColor));
      canvas.drawRoundRect(seg,r,r,fill);
    }
  }

  /** Adaptive top canvas-fade + hairline seam preventing hard-edge card slicing under workspace headers. */
  static final class TopScrollFadeDrawable extends Drawable {
    private final Paint fill=new Paint(Paint.DITHER_FLAG),line=new Paint(Paint.ANTI_ALIAS_FLAG);
    private Shader shader;
    private boolean lastDark;
    private int lastH,lastBg;
    private final float density;
    TopScrollFadeDrawable(Context c){
      density=c.getResources().getDisplayMetrics().density;
      line.setStyle(Paint.Style.FILL);
    }
    private void rebuild(Rect b){
      boolean dark=AppAppearance.dark();
      int bg=ReferenceUi.canvasBg();
      lastDark=dark;lastH=b.height();lastBg=bg;
      if(b.isEmpty()){shader=null;return;}
      int rgb=bg&0x00ffffff;
      shader=new LinearGradient(0f,b.top,0f,b.bottom,
          new int[]{0xff000000|rgb,0xd0000000|rgb,rgb},
          new float[]{0f,0.42f,1f},Shader.TileMode.CLAMP);
    }
    @Override protected void onBoundsChange(Rect b){rebuild(b);}
    @Override public void draw(Canvas canvas){
      Rect b=getBounds();if(b.isEmpty())return;
      if(shader==null||lastDark!=AppAppearance.dark()||lastH!=b.height()||lastBg!=ReferenceUi.canvasBg())rebuild(b);
      if(shader==null)return;
      fill.setShader(shader);canvas.drawRect(b,fill);
      line.setColor(ReferenceUi.dividerColor());
      canvas.drawRect(b.left,b.top,b.right,b.top+Math.max(1f,0.55f*density),line);
    }
    @Override public void setAlpha(int a){fill.setAlpha(a);line.setAlpha(a);invalidateSelf();}
    @Override public void setColorFilter(ColorFilter f){fill.setColorFilter(f);line.setColorFilter(f);invalidateSelf();}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
  }
}
