package local.pocketchat;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;

/** Quiet native content surfaces; the shared navigation owns the glass material. */
final class EnvironmentWorkspaceStyle {
  private EnvironmentWorkspaceStyle() {}

  static Drawable card(Context context,boolean featured,boolean selected) {
    return card(context,featured,selected,22f);
  }

  static Drawable card(Context context,boolean featured,boolean selected,float radiusDp) {
    GradientDrawable mask=new GradientDrawable();
    mask.setColor(Color.WHITE);
    mask.setCornerRadius(radiusDp*context.getResources().getDisplayMetrics().density);
    // This wrapper also supplies a theme-aware native ripple for non-glass
    // content. It does not add an optical layer to this opaque card surface.
    return new AppAppearance.GlassRipple(new CardSurface(context,featured,selected,radiusDp),mask);
  }

  static Drawable scrollEdge(Context context) {
    return new ScrollEdge();
  }

  static Drawable statusDot(Context context,int color) {
    GradientDrawable dot=new AppAppearance.Surface(color);dot.setShape(GradientDrawable.OVAL);
    int size=Math.max(1,Math.round(3f*context.getResources().getDisplayMetrics().density));
    dot.setBounds(0,0,size,size);return dot;
  }

  /** Shared by the visible footer and its separately recorded native backdrop. */
  private static final class ScrollEdge extends Drawable {
    private final Paint paint=new Paint(Paint.DITHER_FLAG);
    private Shader gradient;
    private int background;
    private boolean dark;
    private int alpha=255;

    @Override protected void onBoundsChange(Rect bounds){prepare();}

    private void prepare() {
      Rect bounds=getBounds();background=DesignUi.BG;dark=AppAppearance.dark();
      if(bounds.isEmpty()){gradient=null;return;}
      int rgb=background&0x00ffffff;
      gradient=new LinearGradient(bounds.left,bounds.top,bounds.left,bounds.bottom,
          new int[]{rgb,0x72000000|rgb,0xf4000000|rgb,0xff000000|rgb},
          new float[]{0f,.36f,.72f,1f},Shader.TileMode.CLAMP);
    }

    @Override public void draw(Canvas canvas) {
      if(background!=DesignUi.BG||dark!=AppAppearance.dark())prepare();
      if(gradient==null||alpha==0)return;
      paint.setShader(gradient);paint.setAlpha(alpha);canvas.drawRect(getBounds(),paint);
    }

    @Override public void setAlpha(int value) {
      int next=Math.max(0,Math.min(255,value));
      if(alpha!=next){alpha=next;invalidateSelf();}
    }
    @Override public int getAlpha(){return alpha;}
    @Override public void setColorFilter(ColorFilter filter){paint.setColorFilter(filter);invalidateSelf();}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
  }

  static int emblemColor(int slot){
    int idx=Math.max(0,Math.min(Emblem.LIGHT.length-1,slot));
    if(AppAppearance.warm()&&idx==0)return 0xff8c4918;
    return (AppAppearance.dark()?Emblem.DARK:Emblem.LIGHT)[idx];
  }

  private static final class CardSurface extends Drawable {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.DITHER_FLAG);
    private final Paint spine=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF face=new RectF(),edge=new RectF();
    private final Path clip=new Path();
    private final float density,radiusDp;
    private final boolean featured,selected;
    private Shader blueWash,mintWash,darkTopSpine;
    private boolean dark;
    private int palette;
    private float radius;
    private int alpha=255;

    CardSurface(Context context,boolean featured,boolean selected,float radiusDp) {
      density=context.getResources().getDisplayMetrics().density;
      this.radiusDp=radiusDp;
      this.featured=featured;this.selected=selected;dark=AppAppearance.dark();
      spine.setStyle(Paint.Style.STROKE);
    }

    @Override protected void onBoundsChange(Rect bounds) {
      face.set(bounds);
      radius=Math.min(radiusDp*density,Math.min(face.width(),face.height())*.5f);
      edge.set(face);edge.inset(.45f*density,.45f*density);
      clip.rewind();
      if(!face.isEmpty())clip.addRoundRect(face,radius,radius,Path.Direction.CW);
      if(face.width()>radius*2f+2f){
        darkTopSpine=new LinearGradient(face.left+radius,face.top,face.right-radius,face.top,
            new int[]{0x00ffffff,0x34ffffff,0x00ffffff},new float[]{0f,.5f,1f},Shader.TileMode.CLAMP);
      }else darkTopSpine=null;
      prepareWashes();
    }

    private void prepareWashes() {
      palette=AppAppearance.paletteId();
      blueWash=mintWash=null;
      if(!featured||face.isEmpty())return;
      // Whisper-light luminous pearl sheen anchored strictly at the top-left corner,
      // keeping both light ceramic and dark obsidian glass crisp and unified.
      float spread=Math.max(88f*density,face.width()*.58f);
      blueWash=new RadialGradient(face.left+face.width()*.10f,face.top-face.height()*.15f,
          spread,(DesignUi.BLUE&0xffffff)|(dark?0x16000000:0x0f000000),DesignUi.BLUE&0xffffff,Shader.TileMode.CLAMP);
      mintWash=new RadialGradient(face.right-face.width()*.05f,face.bottom+face.height()*.18f,
          spread*.70f,(DesignUi.GREEN&0xffffff)|(dark?0x0e000000:0x08000000),DesignUi.GREEN&0xffffff,Shader.TileMode.CLAMP);
    }

    @Override public void draw(Canvas canvas) {
      if(face.isEmpty()||alpha==0)return;
      boolean next=AppAppearance.dark();
      if(palette!=AppAppearance.paletteId()){dark=next;prepareWashes();}
      paint.setShader(null);paint.setStyle(Paint.Style.FILL);
      paint.setColor(withAlpha(selected?ReferenceUi.BLUE_SOFT:DesignUi.CARD,alpha));
      canvas.drawRoundRect(face,radius,radius,paint);
      if(featured&&!selected){
        int save=canvas.save();canvas.clipPath(clip);
        paint.setColor(Color.WHITE);paint.setAlpha(alpha);
        paint.setShader(blueWash);canvas.drawRect(face,paint);
        paint.setShader(mintWash);canvas.drawRect(face,paint);
        paint.setShader(null);canvas.restoreToCount(save);
      }
      paint.setStyle(Paint.Style.STROKE);
      paint.setStrokeWidth((selected?1.05f:dark?.58f:.68f)*density);
      int rim=selected?ReferenceUi.tone(0x520067d8,0x726da4ff)
          :AppAppearance.warm()?DesignUi.LINE:dark?0x1cffffff:0x150f172a;
      paint.setColor(withAlpha(rim,alpha));
      float edgeRadius=Math.max(0f,radius-.45f*density);
      canvas.drawRoundRect(edge,edgeRadius,edgeRadius,paint);
      if(dark&&darkTopSpine!=null&&face.width()>radius*2f+2f){
        spine.setShader(darkTopSpine);spine.setAlpha(alpha);
        spine.setStrokeWidth(Math.max(1f,.7f*density));
        float y=face.top+.5f*density;
        canvas.drawLine(face.left+radius,y,face.right-radius,y,spine);
        spine.setShader(null);
      }
      paint.setStyle(Paint.Style.FILL);
    }

    @Override public void getOutline(Outline outline) {
      if(getBounds().isEmpty()){outline.setEmpty();return;}
      outline.setRoundRect(getBounds(),radius);outline.setAlpha(alpha/255f);
    }

    @Override public void setAlpha(int value) {
      int next=Math.max(0,Math.min(255,value));
      if(alpha!=next){alpha=next;invalidateSelf();}
    }
    @Override public int getAlpha(){return alpha;}
    @Override public void setColorFilter(ColorFilter filter){paint.setColorFilter(filter);invalidateSelf();}
    @Override public int getOpacity(){return PixelFormat.TRANSLUCENT;}
  }

  /** Decorative identity mark; quiet soft-tinted ceramic/obsidian glass tile with crisp glyph. */
  static final class Emblem extends View {
    private static final int[] LIGHT={0xff326ec9,0xff2e857d,0xff7865ad,0xffa77c3c,
        0xffa46180,0xff5a7d95,0xff62856e,0xff626eb0};
    private static final int[] DARK={0xff98b9ef,0xff8fc9bd,0xffc0abe3,0xffdec49c,
        0xffdfa8c0,0xffa4bfce,0xffaac8b1,0xffadb8ec};
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.DITHER_FLAG);
    private final RectF body=new RectF(),edge=new RectF();
    private Ui.Icon icon=new Ui.Icon(EnvironmentPresentation.glyph(0),LIGHT[0]);
    private final float density;
    private final boolean large;
    private int slot;
    private Shader cachedTileShader;
    private int cachedPalette;
    private int cachedSlot=-1;
    private float cachedW,cachedH;

    Emblem(Context context){this(context,false);}
    Emblem(Context context,boolean large) {
      super(context);this.large=large;
      density=context.getResources().getDisplayMetrics().density;
      icon.duotone=true;icon.strokeWeight=large?1.58f:1.72f;
      setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      setFocusable(false);setClickable(false);
    }

    void bind(int value) {
      int next=Math.max(0,Math.min(LIGHT.length-1,value));
      if(slot!=next){
        slot=next;Ui.Icon replacement=new Ui.Icon(EnvironmentPresentation.glyph(slot),LIGHT[slot]);
        replacement.duotone=true;replacement.strokeWeight=large?1.58f:1.72f;
        replacement.setBounds(icon.getBounds());icon=replacement;cachedTileShader=null;invalidate();
      }
    }

    @Override protected void onMeasure(int widthSpec,int heightSpec) {
      int desired=Math.round((large?58f:44f)*density);
      setMeasuredDimension(resolveSize(desired,widthSpec),resolveSize(desired,heightSpec));
    }

    @Override protected void onSizeChanged(int width,int height,int oldWidth,int oldHeight) {
      body.set(0,0,width,height);edge.set(body);edge.inset(.5f*density,.5f*density);
      int size=Math.round(Math.min(Math.min(width,height)*.55f,(large?30f:22f)*density));
      int left=(width-size)/2,top=Math.round((height-size)*.5f-.35f*density);
      icon.setBounds(left,top,left+size,top+size);
      cachedTileShader=null;
    }

    @Override protected void onDraw(Canvas canvas) {
      super.onDraw(canvas);
      boolean dark=AppAppearance.dark();int accent=(dark?DARK:LIGHT)[slot];
      float radius=Math.min((large?18f:14f)*density,Math.min(body.width(),body.height())*.5f);
      paint.setStyle(Paint.Style.FILL);
      paint.setColor(Color.WHITE);
      if(cachedTileShader==null||cachedPalette!=AppAppearance.paletteId()||cachedSlot!=slot||cachedW!=body.width()||cachedH!=body.height()){
        cachedPalette=AppAppearance.paletteId();cachedSlot=slot;cachedW=body.width();cachedH=body.height();
        int topTint=mix(dark?0xff212735:DesignUi.CARD,accent,dark?.22f:large?.14f:.11f);
        int botTint=mix(dark?0xff151822:DesignUi.BG,accent,dark?.10f:large?.06f:.04f);
        cachedTileShader=new LinearGradient(body.left,body.top,body.right,body.bottom,topTint,botTint,Shader.TileMode.CLAMP);
      }
      paint.setShader(cachedTileShader);
      canvas.drawRoundRect(body,radius,radius,paint);
      paint.setShader(null);
      paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(.75f*density);
      paint.setColor((accent&0x00ffffff)|(dark?0x3e000000:0x24000000));
      float edgeRadius=Math.max(0f,radius-.5f*density);
      canvas.drawRoundRect(edge,edgeRadius,edgeRadius,paint);
      if(body.width()>radius*2f){
        paint.setStrokeWidth(.7f*density);
        paint.setColor(dark?0x38ffffff:0xb4ffffff);
        float y=body.top+.65f*density;
        canvas.drawLine(body.left+radius,y,body.right-radius,y,paint);
      }
      paint.setStyle(Paint.Style.FILL);paint.setColor(Color.WHITE);icon.color=accent;icon.draw(canvas);
    }
  }

  private static int withAlpha(int color,int alpha) {
    return (color&0x00ffffff)|(((color>>>24)*alpha+127)/255<<24);
  }

  private static int mix(int background,int foreground,float amount) {
    float rest=1f-amount;
    return Color.rgb(Math.round(Color.red(background)*rest+Color.red(foreground)*amount),
        Math.round(Color.green(background)*rest+Color.green(foreground)*amount),
        Math.round(Color.blue(background)*rest+Color.blue(foreground)*amount));
  }
}
