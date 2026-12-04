package local.pocketchat;

import android.content.Context;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.View;

/** Custom machined surfaces, recessed wells, LED indicators, switch tracks, and vector gauges. */
final class ReferenceSurfaces {
  private ReferenceSurfaces() {}

  static class AdaptiveSurface extends GradientDrawable {
    final int lightFill,darkFill,lightStroke,darkStroke,strokePx;
    private boolean synced,lastDark;
    AdaptiveSurface(Context c,int radiusDp,int lightFill,int darkFill){this(c,radiusDp,lightFill,darkFill,0,0,0);}
    AdaptiveSurface(Context c,int radiusDp,int lightFill,int darkFill,int lightStroke,int darkStroke){
      this(c,radiusDp,lightFill,darkFill,lightStroke,darkStroke,Math.max(1,Math.round(ReferenceUi.dpF(c,0.55f))));
    }
    AdaptiveSurface(Context c,int radiusDp,int lightFill,int darkFill,int lightStroke,int darkStroke,int strokePx){
      this.lightFill=lightFill;this.darkFill=darkFill;this.lightStroke=lightStroke;this.darkStroke=darkStroke;this.strokePx=strokePx;
      setCornerRadius(ReferenceUi.dp(c,radiusDp));sync();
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
  static class CardSurfaceDrawable extends Drawable {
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

  /** Carved segmented control track: #E6E8EE light / #111319 dark. */
  static class SegmentedTrackDrawable extends RecessedBoxDrawable {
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

  /** Active segmented thumb: #FFFFFF light / #313644 + top highlight dark. */
  static class SegmentedThumbDrawable extends Drawable {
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
      paint.setColor((color&0x00ffffff)|0x33000000);canvas.drawCircle(cx,cy,haloR,paint);
      paint.setColor(color);canvas.drawCircle(cx,cy,coreR,paint);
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
      int bg=level==2?(dark?0xff141e2e:0xfff0f6ff):level>0?(dark?0xff13221c:0xfff1fbf5):level==0?(dark?0xff211a12:0xfffff8f0):(dark?0xff241518:0xfffff3f4);
      int bar=level==2?(dark?0xff6da4ff:0xff0067d8):level>0?(dark?0xff34d38b:0xff0f7344):level==0?(dark?0xffff852e:0xffd97706):(dark?0xffff7a82:0xffdc2626);
      int border=level==2?(dark?0x366da4ff:0x240067d8):level>0?(dark?0x3334d38b:0x240f7344):level==0?(dark?0x33ff852e:0x28d97706):(dark?0x33ff7a82:0x26dc2626);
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
    final Context c;final Ui.Icon icon;final boolean destructive,accent,boxed;final int sizePx,radiusPx,insetPx;
    final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG),rim=new Paint(Paint.ANTI_ALIAS_FLAG);final RectF box=new RectF();final float strokePx;
    IconTileDrawable(Context c,String glyph,int sizeDp,boolean destructive,boolean accent){
      this.c=c;this.destructive=destructive;this.accent=accent;
      this.boxed=sizeDp>=32||accent;
      this.sizePx=ReferenceUi.dp(c,sizeDp);this.radiusPx=ReferenceUi.dp(c,sizeDp>=36?11:9);
      this.insetPx=boxed?ReferenceUi.dp(c,sizeDp>=36?8:6):ReferenceUi.dp(c,Math.max(2,(sizeDp-19)/2));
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

  /** Machined recessed 46x26dp switch track: carved inner-top shade when off, crisp emerald when on. */
  static final class SwitchTrackDrawable extends Drawable {
    private final Paint fill=new Paint(Paint.ANTI_ALIAS_FLAG),rim=new Paint(Paint.ANTI_ALIAS_FLAG),shade=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box=new RectF(),edge=new RectF();
    private final float density;
    private final int wPx,hPx;
    private final boolean checked;
    SwitchTrackDrawable(Context c,boolean checked){
      this.density=c.getResources().getDisplayMetrics().density;
      this.wPx=ReferenceUi.dp(c,46);this.hPx=ReferenceUi.dp(c,26);this.checked=checked;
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
      fill.setColor(checked?(dark?0xff2bb673:0xff0f7344):(dark?0xff2b2f3b:0xffd6d9e0));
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
  static final class SwitchThumbDrawable extends Drawable {
    private final Paint shadow=new Paint(Paint.ANTI_ALIAS_FLAG),disc=new Paint(Paint.ANTI_ALIAS_FLAG),rim=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;
    private final int sizePx;
    SwitchThumbDrawable(Context c){
      density=c.getResources().getDisplayMetrics().density;
      sizePx=ReferenceUi.dp(c,26);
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

  /** Elastic vector signal bridge (left trace + centered halo LED + symmetrical right trace + vector arrowhead). */
  static class RouteBridgeView extends View {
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

  /** Proportional pill bar segment for Horology latency waterfall tracks. */
  static final class WaterfallTrackView extends View {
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
