package local.pocketchat;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.Gravity;
import android.widget.Button;

final class Ui {
  static int INK=0xff1e293b,MUTED=0xff64748b,PAPER=0xfff4f6fa,SOFT=0xffeaf1ff;
  static int dp(Context c,int n){return (int)(c.getResources().getDisplayMetrics().density*n+.5f);}
  static GradientDrawable shape(Context c,int color,int radius){GradientDrawable d=new AppAppearance.Surface(color);d.setCornerRadius(dp(c,radius));return d;}
  static RippleDrawable ripple(Context c,int color,int radius){return new RippleDrawable(ColorStateList.valueOf(AppAppearance.dark()?0x337faeff:0x180067d8),shape(c,color,radius),shape(c,Color.WHITE,radius));}

  static final class Icon extends Drawable {
    String name;final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    int color;boolean solid;boolean duotone;float strokeWeight=1.72f;
    private final Path outline=new Path(),ink=new Path(),tint=new Path(),solidShape=new Path(),solidOutline=new Path();
    private String builtName;private int alpha=255;

    Icon(String name,int color){this.name=name;this.color=color;geometry();}

    /** All 24-unit geometry is pre-cached once; drawing allocates zero Paths per frame. */
    private void geometry(){
      builtName=name;outline.reset();ink.reset();tint.reset();solidShape.reset();solidOutline.reset();
      solidShape.setFillType(Path.FillType.EVEN_ODD);
      if(!buildNavigation(name))WorkspaceGlyphs.build(name,outline,ink,tint);
    }

    private boolean buildNavigation(String glyph){
      if(glyph==null)return false;
      switch(glyph){
        case "browser":{
          RectF box=new RectF(3,4,21,20);
          outline.addRoundRect(box,3,3,Path.Direction.CW);
          outline.moveTo(3,9);outline.lineTo(21,9);
          tint.addRoundRect(new RectF(3,4,21,9),3,3,Path.Direction.CW);
          ink.addCircle(6.5f,6.5f,.68f,Path.Direction.CW);
          ink.addCircle(9.5f,6.5f,.68f,Path.Direction.CW);
          solidShape.addRoundRect(box,3,3,Path.Direction.CW);
          solidShape.addRoundRect(new RectF(5.5f,6,18.5f,8),1,1,Path.Direction.CW);
          return true;
        }
        case "chat":{
          outline.moveTo(7,3.8f);outline.lineTo(17,3.8f);
          outline.cubicTo(19.6f,3.8f,21,5.3f,21,7.8f);outline.lineTo(21,14.8f);
          outline.cubicTo(21,17.4f,19.6f,18.8f,17,18.8f);outline.lineTo(10.4f,18.8f);
          outline.lineTo(5.1f,21.5f);outline.lineTo(5.8f,18.4f);
          outline.cubicTo(3.8f,17.9f,3,16.6f,3,14.8f);outline.lineTo(3,7.8f);
          outline.cubicTo(3,5.3f,4.4f,3.8f,7,3.8f);outline.close();
          tint.addPath(outline);
          solidShape.addPath(outline);
          for(float x:new float[]{7.7f,12f,16.3f}){
            ink.addCircle(x,11.3f,.92f,Path.Direction.CW);
            solidShape.addCircle(x,11.3f,1.05f,Path.Direction.CW);
          }
          return true;
        }
        case "window":{
          Path back=new Path();back.moveTo(7.3f,3.2f);back.lineTo(17.5f,3.2f);
          back.quadTo(20.8f,3.2f,20.8f,6.5f);back.lineTo(20.8f,16.5f);
          outline.addPath(back);solidOutline.addPath(back);
          Path front=new Path();front.addRoundRect(new RectF(3.2f,6.6f,17.6f,21),3.1f,3.1f,Path.Direction.CW);
          outline.addPath(front);tint.addPath(front);
          outline.moveTo(3.5f,11.2f);outline.lineTo(17.3f,11.2f);
          ink.addCircle(6.3f,8.9f,.6f,Path.Direction.CW);
          solidShape.addPath(front);solidShape.addRoundRect(new RectF(5.4f,9.5f,15.4f,11),.7f,.7f,Path.Direction.CW);
          return true;
        }
        case "download":{
          outline.moveTo(12,3.2f);outline.lineTo(12,15.3f);
          outline.moveTo(7.5f,10.8f);outline.lineTo(12,15.3f);outline.lineTo(16.5f,10.8f);
          outline.moveTo(3.4f,15);outline.lineTo(3.4f,18.6f);outline.quadTo(3.4f,21,5.8f,21);
          outline.lineTo(18.2f,21);outline.quadTo(20.6f,21,20.6f,18.6f);outline.lineTo(20.6f,15);
          tint.addRoundRect(new RectF(4.2f,15.4f,19.8f,20.6f),2.0f,2.0f,Path.Direction.CW);
          solidShape.moveTo(10.5f,3.9f);solidShape.quadTo(10.5f,3,11.4f,3);solidShape.lineTo(12.6f,3);
          solidShape.quadTo(13.5f,3,13.5f,3.9f);solidShape.lineTo(13.5f,10.9f);solidShape.lineTo(16,10.9f);
          solidShape.quadTo(17,10.9f,16.3f,11.7f);solidShape.lineTo(12.7f,15.5f);
          solidShape.quadTo(12,16.2f,11.3f,15.5f);solidShape.lineTo(7.7f,11.7f);
          solidShape.quadTo(7,10.9f,8,10.9f);solidShape.lineTo(10.5f,10.9f);solidShape.close();
          solidShape.moveTo(3.8f,14.4f);solidShape.quadTo(2.8f,14.4f,2.8f,15.4f);solidShape.lineTo(2.8f,18.7f);
          solidShape.quadTo(2.8f,21.4f,5.5f,21.4f);solidShape.lineTo(18.5f,21.4f);
          solidShape.quadTo(21.2f,21.4f,21.2f,18.7f);solidShape.lineTo(21.2f,15.4f);
          solidShape.quadTo(21.2f,14.4f,20.2f,14.4f);solidShape.lineTo(18.6f,14.4f);solidShape.lineTo(18.6f,17.5f);
          solidShape.quadTo(18.6f,18.5f,17.6f,18.5f);solidShape.lineTo(6.4f,18.5f);
          solidShape.quadTo(5.4f,18.5f,5.4f,17.5f);solidShape.lineTo(5.4f,14.4f);solidShape.close();
          return true;
        }
        case "globe":{
          outline.addCircle(12,12,9.2f,Path.Direction.CW);
          outline.addOval(new RectF(8,2.8f,16,21.2f),Path.Direction.CW);
          outline.moveTo(2.8f,12);outline.lineTo(21.2f,12);
          tint.addCircle(12,12,9.2f,Path.Direction.CW);
          solidShape.addCircle(12,12,9.4f,Path.Direction.CW);
          Path meridian=new Path(),cut=new Path(),equator=new Path();
          meridian.addOval(new RectF(8,4,16,20),Path.Direction.CW);
          Paint stroke=new Paint(Paint.ANTI_ALIAS_FLAG);stroke.setStyle(Paint.Style.STROKE);stroke.setStrokeWidth(1.4f);
          stroke.getFillPath(meridian,cut);
          equator.addRoundRect(new RectF(3.5f,11.25f,20.5f,12.75f),.7f,.7f,Path.Direction.CW);
          cut.op(equator,Path.Op.UNION);solidShape.op(cut,Path.Op.DIFFERENCE);
          return true;
        }
        case "settings":{
          float[] points=new float[64];int n=0;int[] offsets={-18,-11,11,18};
          for(int tooth=0;tooth<8;tooth++)for(int corner=0;corner<4;corner++){
            double angle=Math.toRadians(tooth*45+offsets[corner]);
            float radius=corner==0||corner==3?8:10.2f;
            points[n++]=12+(float)Math.cos(angle)*radius;points[n++]=12+(float)Math.sin(angle)*radius;
          }
          WorkspaceGlyphs.roundedPolygon(outline,points);
          tint.addPath(outline);
          solidShape.addPath(outline);
          outline.addCircle(12,12,3.2f,Path.Direction.CW);
          solidShape.addCircle(12,12,3.2f,Path.Direction.CW);
          return true;
        }
        case "book":{
          outline.moveTo(12,5.6f);outline.cubicTo(9,3.8f,5.5f,3.5f,2.6f,4.2f);
          outline.lineTo(2.6f,20);outline.cubicTo(6,19.2f,9.2f,19.6f,12,21.2f);
          outline.cubicTo(14.8f,19.6f,18,19.2f,21.4f,20);outline.lineTo(21.4f,4.2f);
          outline.cubicTo(18.5f,3.5f,15,3.8f,12,5.6f);outline.lineTo(12,21.2f);
          solidShape.moveTo(11.2f,5.5f);solidShape.cubicTo(8.7f,4,5.8f,3.6f,2.7f,4.2f);
          solidShape.lineTo(2.7f,20);solidShape.cubicTo(5.8f,19.3f,8.6f,19.6f,11.2f,20.8f);solidShape.close();
          solidShape.moveTo(12.8f,5.5f);solidShape.cubicTo(15.3f,4,18.2f,3.6f,21.3f,4.2f);
          solidShape.lineTo(21.3f,20);solidShape.cubicTo(18.2f,19.3f,15.4f,19.6f,12.8f,20.8f);solidShape.close();
          tint.addPath(solidShape);
          return true;
        }
        case "tray":{
          outline.moveTo(6.7f,4.2f);outline.lineTo(17.3f,4.2f);outline.quadTo(18.6f,4.2f,19,5.5f);
          outline.lineTo(21,13.4f);outline.lineTo(21,18.4f);outline.quadTo(21,20.5f,18.9f,20.5f);
          outline.lineTo(5.1f,20.5f);outline.quadTo(3,20.5f,3,18.4f);outline.lineTo(3,13.4f);
          outline.lineTo(5,5.5f);outline.quadTo(5.4f,4.2f,6.7f,4.2f);outline.close();
          tint.addPath(outline);
          outline.moveTo(3.4f,13.3f);outline.lineTo(7.8f,13.3f);outline.lineTo(9.6f,16.1f);
          outline.lineTo(14.4f,16.1f);outline.lineTo(16.2f,13.3f);outline.lineTo(20.6f,13.3f);
          return true;
        }
        case "filter":{
          outline.moveTo(4.3f,4);outline.lineTo(19.7f,4);outline.quadTo(20.8f,4,20.1f,4.9f);
          outline.lineTo(14,12.2f);outline.lineTo(14,18.6f);outline.quadTo(14,19.2f,13.5f,19.5f);
          outline.lineTo(10,21.2f);outline.lineTo(10,12.2f);outline.lineTo(3.9f,4.9f);
          outline.quadTo(3.2f,4,4.3f,4);outline.close();
          tint.addPath(outline);
          return true;
        }
        default:return false;
      }
    }

    public void draw(Canvas canvas){
      if(builtName==null?name!=null:!builtName.equals(name))geometry();
      Rect b=getBounds();if(b.isEmpty())return;
      int baseAlpha=Math.round(Color.alpha(color)*alpha/255f);
      if(baseAlpha<=0)return;
      canvas.save();canvas.translate(b.left,b.top);canvas.scale(b.width()/24f,b.height()/24f);
      p.setColor(color);p.setStrokeWidth(strokeWeight);p.setStrokeCap(Paint.Cap.ROUND);p.setStrokeJoin(Paint.Join.ROUND);
      if(solid&&!solidShape.isEmpty()){
        p.setAlpha(baseAlpha);
        p.setStyle(Paint.Style.FILL);canvas.drawPath(solidShape,p);
        if(!solidOutline.isEmpty()){p.setStyle(Paint.Style.STROKE);canvas.drawPath(solidOutline,p);}
      }else if(solid&&!tint.isEmpty()){
        p.setAlpha(baseAlpha);
        p.setStyle(Paint.Style.FILL);canvas.drawPath(tint,p);
        if(!outline.isEmpty()){p.setStyle(Paint.Style.STROKE);canvas.drawPath(outline,p);}
      }else{
        if(duotone&&!tint.isEmpty()){
          p.setStyle(Paint.Style.FILL);
          p.setAlpha(Math.round(baseAlpha*(AppAppearance.dark()?0.20f:0.13f)));
          canvas.drawPath(tint,p);
        }
        p.setAlpha(baseAlpha);
        if(!outline.isEmpty()){p.setStyle(Paint.Style.STROKE);canvas.drawPath(outline,p);}
        if(!ink.isEmpty()){p.setStyle(Paint.Style.FILL);canvas.drawPath(ink,p);}
      }
      canvas.restore();
    }

    public void setAlpha(int a){alpha=Math.max(0,Math.min(255,a));invalidateSelf();}
    public void setColorFilter(ColorFilter f){p.setColorFilter(f);invalidateSelf();}
    public int getOpacity(){return PixelFormat.TRANSLUCENT;}
  }

  // Programmatic control requiring a glyph, accessible label and fill mode.
  @android.annotation.SuppressLint({"AppCompatCustomView","ViewConstructor"})
  static final class IconButton extends Button {
    final Icon icon;final boolean filled;
    IconButton(Context c,String glyph,String label,boolean filled){super(c);this.filled=filled;icon=new Icon(glyph,filled?Color.WHITE:INK);setText("");setContentDescription(label);setPadding(0,0,0,0);setMinWidth(0);setMinHeight(0);setMinimumWidth(0);setMinimumHeight(0);setGravity(Gravity.CENTER);setStateListAnimator(null);setElevation(0);setBackground(ripple(c,filled?0xff1268ff:Color.TRANSPARENT,14));setTooltipText(label);}
    @Override protected void onDraw(Canvas c){super.onDraw(c);int size=dp(getContext(),21);icon.setBounds((getWidth()-size)/2,(getHeight()-size)/2,(getWidth()+size)/2,(getHeight()+size)/2);
      // Read the current glass role on every draw, including appearance changes.
      icon.color=filled?Color.WHITE:isSelected()?ReferenceUi.brandBlue():getBackground() instanceof AppAppearance.GlassRipple?DesignUi.GLASS_INK:MUTED;icon.draw(c);}
    @Override public void setEnabled(boolean enabled){super.setEnabled(enabled);setAlpha(enabled?1f:.35f);}
  }
}
