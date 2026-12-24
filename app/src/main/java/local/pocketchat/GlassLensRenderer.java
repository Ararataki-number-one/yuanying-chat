package local.pocketchat;

import androidx.annotation.RequiresApi;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.RecordingCanvas;
import android.graphics.RenderEffect;
import android.graphics.RenderNode;
import android.graphics.RuntimeShader;
import android.graphics.Shader;
import android.util.Log;
import android.view.View;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;

/** API 33 isolation: only the material receives the effect; glyphs stay native. */
@RequiresApi(33)
final class GlassLensRenderer {
  private static final String TAG="GlassLens";
  private static String program;
  private final RuntimeShader shader;
  private final RenderNode content=new RenderNode("native-glass-content");
  private final float density;
  private final RenderEffect blur,darkBlur;
  private final int[] hostAt=new int[2],sourceAt=new int[2];
  private int width=-1,height=-1,lastX=Integer.MIN_VALUE,lastY=Integer.MIN_VALUE,lastColor;
  private long lastRevision=-1;
  private GlassBackdrop lastSource;
  private boolean hadBackdrop,reportedBackdrop;
  private boolean effectReady,lastDark,lastEffectBackdrop;
  private int lastEffectW=-1,lastEffectH=-1,lastAlpha=-1;
  private float lastRadius=Float.NaN,lastPressure=Float.NaN,lastBend=Float.NaN;
  private float lastLightX=Float.NaN,lastLightY=Float.NaN;
  private float lastBumpLocalX=Float.NaN,lastBumpLocalY=Float.NaN;
  private float lastTouchLocalX=Float.NaN,lastTouchLocalY=Float.NaN;

  GlassLensRenderer(Context context,float density) throws Exception {
    this.density=density;
    if(program==null){
      ByteArrayOutputStream bytes=new ByteArrayOutputStream();
      try(InputStream stream=context.getAssets().open("ui/liquid-glass.agsl")){
        byte[] block=new byte[4096];int count;
        while((count=stream.read(block))!=-1)bytes.write(block,0,count);
      }
      program=bytes.toString("UTF-8");
    }
    shader=new RuntimeShader(program);
    content.setClipToBounds(false);
    blur=RenderEffect.createBlurEffect(5f*density,5f*density,Shader.TileMode.CLAMP);
    darkBlur=RenderEffect.createBlurEffect(8f*density,8f*density,Shader.TileMode.CLAMP);
    Log.i(TAG,"AGSL material ready");
  }

  boolean draw(Canvas canvas,Rect bounds,float radius,float pressure,float bend,
      float lightX,float lightY,float bumpX,float bumpY,float touchX,float touchY,int alpha,boolean dark,
      GlassBackdrop source,View host){
    if(!canvas.isHardwareAccelerated()||bounds.isEmpty())return false;
    int margin=(int)Math.ceil(LiquidGlassDrawable.RENDER_MARGIN_DP*density),w=bounds.width(),h=bounds.height();
    int recordedWidth=w+2*margin,recordedHeight=h+2*margin;
    boolean backdrop=source!=null&&host!=null&&source.isGlassActive();
    int relativeX=0,relativeY=0;
    long revision=-1;
    if(backdrop){
      host.getLocationInWindow(hostAt);source.getLocationInWindow(sourceAt);
      relativeX=hostAt[0]-sourceAt[0]+bounds.left;
      relativeY=hostAt[1]-sourceAt[1]+bounds.top;
      revision=source.revision();
    }
    // Keep a nonempty display list even for the transparent, unsampled coating.
    // The shader ignores these input pixels when hasBackdrop is zero.
    int clear=backdrop?DesignUi.BG:Color.WHITE;
    content.setPosition(bounds.left-margin,bounds.top-margin,bounds.right+margin,bounds.bottom+margin);
    if(width!=w||height!=h||backdrop!=hadBackdrop||source!=lastSource
        ||revision!=lastRevision||relativeX!=lastX||relativeY!=lastY||clear!=lastColor
        ||!content.hasDisplayList()){
      RecordingCanvas recording=content.beginRecording(recordedWidth,recordedHeight);
      boolean recorded=false;
      try{
        recording.clipRect(0,0,recordedWidth,recordedHeight);
        recording.drawColor(clear);
        if(backdrop){
          recording.translate(-bounds.left,-bounds.top);
          recorded=source.drawBehind(recording,host,margin);
        }
      }finally{content.endRecording();}
      backdrop&=recorded;
      width=w;height=h;hadBackdrop=backdrop;lastSource=source;lastRevision=revision;
      lastX=relativeX;lastY=relativeY;lastColor=clear;
      if(backdrop&&!reportedBackdrop){reportedBackdrop=true;Log.i(TAG,"native backdrop recorded");}
    }
    float bumpLocalX=bumpX-bounds.left,bumpLocalY=bumpY-bounds.top;
    float touchLocalX=touchX-bounds.left,touchLocalY=touchY-bounds.top;
    boolean effectChanged=!effectReady||lastEffectW!=w||lastEffectH!=h||lastDark!=dark||lastEffectBackdrop!=backdrop
        ||lastAlpha!=alpha||lastRadius!=radius||lastPressure!=pressure||lastBend!=bend
        ||lastLightX!=lightX||lastLightY!=lightY
        ||lastBumpLocalX!=bumpLocalX||lastBumpLocalY!=bumpLocalY
        ||lastTouchLocalX!=touchLocalX||lastTouchLocalY!=touchLocalY;
    if(effectChanged){
      shader.setFloatUniform("size",w,h);
      shader.setFloatUniform("margin",margin);
      shader.setFloatUniform("density",density);
      shader.setFloatUniform("radius",radius);
      shader.setFloatUniform("press",pressure);
      shader.setFloatUniform("bend",bend);
      shader.setFloatUniform("light",lightX,lightY);
      shader.setFloatUniform("bump",bumpLocalX,bumpLocalY);
      shader.setFloatUniform("touch",touchLocalX,touchLocalY);
      shader.setFloatUniform("darkTheme",dark?1f:0f);
      shader.setFloatUniform("warmTheme",AppAppearance.warm()?1f:0f);
      shader.setFloatUniform("hasBackdrop",backdrop?1f:0f);
      shader.setFloatUniform("opacity",alpha/255f);
      // RenderEffect snapshots shader uniforms; rebuild only when optical state changes
      // so resting redraws reuse the cached RenderNode without re-running AGSL + blur.
      RenderEffect lens=RenderEffect.createRuntimeShaderEffect(shader,"content");
      content.setRenderEffect(backdrop?RenderEffect.createChainEffect(lens,dark?darkBlur:blur):lens);
      effectReady=true;lastEffectW=w;lastEffectH=h;lastDark=dark;lastEffectBackdrop=backdrop;lastAlpha=alpha;
      lastRadius=radius;lastPressure=pressure;lastBend=bend;lastLightX=lightX;lastLightY=lightY;
      lastBumpLocalX=bumpLocalX;lastBumpLocalY=bumpLocalY;lastTouchLocalX=touchLocalX;lastTouchLocalY=touchLocalY;
    }
    canvas.drawRenderNode(content);
    return true;
  }

  void discard(){content.discardDisplayList();lastRevision=-1;lastSource=null;hadBackdrop=false;effectReady=false;}
}
