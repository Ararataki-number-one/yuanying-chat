package local.pocketchat;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.*;
import android.os.Build;
import android.view.*;
import android.widget.*;

/** Floating modal dialog and bottom-sheet host with blur-behind, keyboard-safe resize, and pill footer actions. */
class ReferenceModal extends ThemedDialog {
  final Activity a;
  final LinearLayout root,body,footer,head,titleBox;
  final TextView heading,subtitleView;
  final ScrollView scroll;
  final FrameLayout scrollFrame;
  final View headSeam,topScrim,bottomScrim;
  final ColorDrawable footerBoundaryColor;
  final Drawable footerBoundary;
  final Button close;
  boolean sheet;
  Runnable cancel=this::dismiss;
  private OnDismissListener trackedDismissListener;
  private final Runnable pendingResizeTask=this::resize;
  private final Runnable pendingScrimsTask=this::updateScrollScrims;

  ReferenceModal(Activity a,String title){
    super(a);this.a=a;
    root=DesignUi.column(a);root.setClipChildren(false);root.setClipToPadding(false);
    root.setPadding(ReferenceUi.dp(a,18),ReferenceUi.dp(a,14),ReferenceUi.dp(a,18),ReferenceUi.dp(a,18));
    root.setBackground(new ReferenceSurfaces.CardSurfaceDrawable(a,24f,0xfff2f3f6,0xff121318));
    head=DesignUi.row(a);head.setClipChildren(false);head.setClipToPadding(false);
    head.setGravity(Gravity.CENTER_VERTICAL);
    head.setPadding(0,0,0,ReferenceUi.dp(a,6));
    titleBox=DesignUi.column(a);titleBox.setGravity(Gravity.CENTER_VERTICAL);titleBox.setMinimumHeight(ReferenceUi.dp(a,48));
    heading=ReferenceUi.heroTitle(a,title);heading.setMaxLines(3);heading.setContentDescription(title);
    if(Build.VERSION.SDK_INT>=28)heading.setAccessibilityHeading(true);
    titleBox.addView(heading,new LinearLayout.LayoutParams(-1,-2));
    subtitleView=ReferenceUi.tabular(ReferenceUi.crisp(ReferenceUi.workspaceText(a,"",ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false)));
    subtitleView.setMaxLines(2);subtitleView.setEllipsize(android.text.TextUtils.TruncateAt.END);
    subtitleView.setPadding(0,ReferenceUi.dp(a,4),ReferenceUi.dp(a,4),0);
    subtitleView.setVisibility(View.GONE);
    titleBox.addView(subtitleView,new LinearLayout.LayoutParams(-1,-2));
    head.addView(titleBox,new LinearLayout.LayoutParams(0,-2,1));
    close=ReferenceUi.iconButton(a,"close","关闭"+title,()->{ReferenceUi.hapticTick(root);cancel.run();});
    int closeInset=ReferenceUi.dp(a,8);
    ReferenceSurfaces.AdaptiveSurface disc=new ReferenceSurfaces.AdaptiveSurface(a,999,0xffe8eaef,0xff252935,0x1c111827,0x1cffffff,Math.max(1,Math.round(ReferenceUi.dpF(a,0.75f))));
    close.setBackground(new RippleDrawable(ColorStateList.valueOf(ReferenceUi.tone(0x14111827,0x24ffffff)),
        new InsetDrawable(disc,closeInset,closeInset,closeInset,closeInset),
        new InsetDrawable(new ReferenceSurfaces.AdaptiveSurface(a,999,Color.WHITE,Color.WHITE),closeInset,closeInset,closeInset,closeInset)));
    ReferenceUi.attachPressScale(close,0.92f);
    head.addView(close,new LinearLayout.LayoutParams(ReferenceUi.dp(a,48),ReferenceUi.dp(a,48)));
    root.addView(head);
    headSeam=new View(a);
    headSeam.setBackground(new ReferenceSurfaces.AdaptiveSurface(a,0,0x1a111827,0x1effffff));
    headSeam.setAlpha(0f);
    headSeam.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    root.addView(headSeam,new LinearLayout.LayoutParams(-1,Math.max(1,Math.round(ReferenceUi.dpF(a,0.5f)))));
    body=DesignUi.column(a);
    body.setPadding(0,ReferenceUi.dp(a,6),0,ReferenceUi.dp(a,14));
    scroll=new ScrollView(a);scroll.setFillViewport(false);
    scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
    // The panel permits decorative overflow, but a scrolled row must stay between the header and footer.
    scroll.addOnLayoutChangeListener((v,l,t,r,b,oldL,oldT,oldR,oldB)->{
      if(r-l!=oldR-oldL||b-t!=oldB-oldT)v.setClipBounds(new Rect(0,0,r-l,b-t));
    });
    scroll.addView(body);
    scrollFrame=new FrameLayout(a);
    scrollFrame.addView(scroll,new FrameLayout.LayoutParams(-1,-1));
    topScrim=new View(a);topScrim.setBackground(new SheetFadeScrim(true));topScrim.setAlpha(0f);
    topScrim.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    scrollFrame.addView(topScrim,new FrameLayout.LayoutParams(-1,ReferenceUi.dp(a,28),Gravity.TOP));
    bottomScrim=new View(a);bottomScrim.setBackground(new SheetFadeScrim(false));bottomScrim.setAlpha(0f);
    bottomScrim.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    scrollFrame.addView(bottomScrim,new FrameLayout.LayoutParams(-1,ReferenceUi.dp(a,22),Gravity.BOTTOM));
    scroll.setOnScrollChangeListener((v,sx,sy,osx,osy)->updateScrollScrims());
    root.addView(scrollFrame,new LinearLayout.LayoutParams(-1,-2));
    footer=DesignUi.row(a);footer.setPadding(0,ReferenceUi.dp(a,14),0,0);footer.setVisibility(View.GONE);
    footerBoundaryColor=new ColorDrawable(ReferenceUi.dividerColor());
    LayerDrawable edge=new LayerDrawable(new Drawable[]{footerBoundaryColor});edge.setLayerSize(0,-1,Math.max(1,ReferenceUi.dp(a,1)/2));edge.setLayerGravity(0,Gravity.TOP);footerBoundary=edge;
    root.addView(footer);
    setContentView(root);setCanceledOnTouchOutside(false);
    getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));getWindow().setDimAmount(AppAppearance.dark()?.64f:.56f);getWindow().addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
    AppAppearance.dialogBlur(getWindow(),a);
    getWindow().setGravity(Gravity.CENTER);getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
    if(Build.VERSION.SDK_INT>=30)root.setOnApplyWindowInsetsListener((v,in)->{
      v.removeCallbacks(pendingResizeTask);
      v.post(pendingResizeTask);
      return in;
    });
  }

  ReferenceModal hideClose(){close.setVisibility(View.GONE);return this;}

  ReferenceModal subtitle(String text){
    boolean show=text!=null&&!text.trim().isEmpty();
    subtitleView.setText(show?text.trim():"");
    subtitleView.setVisibility(show?View.VISIBLE:View.GONE);
    head.setPadding(0,0,0,ReferenceUi.dp(a,show?8:6));
    return this;
  }

  ReferenceModal anchorTop(int topDp){
    getWindow().setGravity(Gravity.TOP|Gravity.CENTER_HORIZONTAL);
    WindowManager.LayoutParams attrs=getWindow().getAttributes();
    attrs.y=ReferenceUi.dp(a,topDp);
    getWindow().setAttributes(attrs);
    return this;
  }

  ReferenceModal asSheet(){
    if(sheet)return this;sheet=true;
    root.setPadding(ReferenceUi.dp(a,18),ReferenceUi.dp(a,6),ReferenceUi.dp(a,18),ReferenceUi.dp(a,18));
    FrameLayout grip=new FrameLayout(a);View mark=new View(a);mark.setBackground(new ReferenceSurfaces.AdaptiveSurface(a,999,0x26111827,0x34ffffff));
    FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(ReferenceUi.dp(a,38),ReferenceUi.dp(a,4),Gravity.CENTER);grip.addView(mark,p);
    grip.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);root.addView(grip,0,new LinearLayout.LayoutParams(-1,ReferenceUi.dp(a,16)));
    bindSheetSwipeToDismiss(grip,mark);
    bindSheetSwipeToDismiss(titleBox,mark);
    getWindow().setGravity(Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);WindowManager.LayoutParams attrs=getWindow().getAttributes();attrs.y=ReferenceUi.dp(a,12);getWindow().setAttributes(attrs);
    getWindow().setWindowAnimations(R.style.FloatingPanelAnimation);return this;
  }

  @android.annotation.SuppressLint("ClickableViewAccessibility") // Drag-only handle. The sheet exposes a separate close action.
  private void bindSheetSwipeToDismiss(View handle,View pill){
    if(handle==null)return;
    final float dismissDist=ReferenceUi.dpF(a,72f);
    final float slop=ViewConfiguration.get(a).getScaledTouchSlop();
    final float maxUp=ReferenceUi.dpF(a,10f);
    final float rubberScale=ReferenceUi.dpF(a,48f);
    final float[] state={0f,0f,0f}; // downRawY, lastRawY, lastTimeMs
    final boolean[] dragging={false};
    handle.setOnTouchListener((v,ev)->{
      float baseDim=AppAppearance.dark()?.64f:.56f;
      switch(ev.getActionMasked()){
        case MotionEvent.ACTION_DOWN:
          root.animate().cancel();
          state[0]=ev.getRawY();state[1]=ev.getRawY();state[2]=ev.getEventTime();
          dragging[0]=false;
          return true;
        case MotionEvent.ACTION_MOVE:
          float rawY=ev.getRawY();
          float dy=rawY-state[0];
          if(!dragging[0]&&Math.abs(dy)>=slop*0.65f){
            dragging[0]=true;
            if(pill!=null&&ReferenceUi.animationsEnabled())pill.animate().scaleX(1.22f).setDuration(110).setInterpolator(ReferenceUi.SPRING_OUT).start();
          }
          if(dragging[0]){
            float offset=dy>=0f?dy:(float)(-maxUp*(1.0-Math.exp(-Math.abs(dy)/rubberScale)));
            root.setTranslationY(offset);
            float scale=dy>0f?Math.max(0.98f,1f-dy/ReferenceUi.dpF(a,2400f)):1f;
            root.setScaleX(scale);root.setScaleY(scale);
            float fade=dy>0f?Math.max(0.72f,1f-dy/ReferenceUi.dpF(a,480f)):1f;
            root.setAlpha(fade);
            if(getWindow()!=null&&dy>=0f){
              getWindow().setDimAmount(baseDim*Math.max(0.32f,1f-dy/ReferenceUi.dpF(a,540f)));
            }
            state[1]=rawY;state[2]=ev.getEventTime();
            return true;
          }
          return true;
        case MotionEvent.ACTION_UP:
        case MotionEvent.ACTION_CANCEL:
          if(pill!=null&&ReferenceUi.animationsEnabled())pill.animate().scaleX(1f).setDuration(170).setInterpolator(ReferenceUi.SPRING_BOUNCE).start();
          float totalDy=ev.getRawY()-state[0];
          long dt=Math.max(1L,ev.getEventTime()-(long)state[2]);
          float vel=(ev.getRawY()-state[1])/dt*1000f;
          boolean shouldDismiss=ev.getActionMasked()==MotionEvent.ACTION_UP&&dragging[0]
              &&(totalDy>=dismissDist||(totalDy>=ReferenceUi.dpF(a,28f)&&vel>=ReferenceUi.dpF(a,650f)));
          dragging[0]=false;
          if(shouldDismiss){
            ReferenceUi.hapticTick(root);
            if(ReferenceUi.animationsEnabled()){
              float drop=Math.max(root.getHeight()*0.35f,ReferenceUi.dpF(a,150f));
              root.animate().translationY(drop).scaleX(0.975f).scaleY(0.975f).alpha(0f).setDuration(145).setInterpolator(ReferenceUi.DAMPED).withEndAction(()->{
                root.setTranslationY(0f);root.setScaleX(1f);root.setScaleY(1f);root.setAlpha(1f);
                if(getWindow()!=null)getWindow().setDimAmount(baseDim);
                if(a==null||a.isFinishing()||a.isDestroyed())return;
                cancel.run();
              }).start();
            }else{
              root.setTranslationY(0f);root.setScaleX(1f);root.setScaleY(1f);root.setAlpha(1f);
              if(getWindow()!=null)getWindow().setDimAmount(baseDim);
              cancel.run();
            }
          }else{
            if(getWindow()!=null)getWindow().setDimAmount(baseDim);
            if(ReferenceUi.animationsEnabled()){
              root.animate().translationY(0f).scaleX(1f).scaleY(1f).alpha(1f).setDuration(240).setInterpolator(ReferenceUi.SPRING_BOUNCE).start();
            }else{
              root.setTranslationY(0f);root.setScaleX(1f);root.setScaleY(1f);root.setAlpha(1f);
            }
          }
          return true;
      }
      return false;
    });
  }

  void buttons(String secondary,Runnable back,String primary,Runnable save){
    footer.removeAllViews();
    boolean stacked=a.getResources().getConfiguration().fontScale>=1.4f
        ||(!secondary.isEmpty()&&!primary.isEmpty()&&(secondary.length()+primary.length()>16||secondary.length()>9||primary.length()>10));
    footer.setOrientation(stacked?LinearLayout.VERTICAL:LinearLayout.HORIZONTAL);
    if(!secondary.isEmpty()){
      Button s=ReferenceUi.button(a,secondary,false,()->{ReferenceUi.hapticClick(footer);back.run();});ReferenceControls.stylePill(s,false,ReferenceUi.isDestructiveLabel(secondary));
      if(!stacked&&!primary.isEmpty())ReferenceUi.styleDualButton(s);
      footer.addView(s,new LinearLayout.LayoutParams(stacked?-1:0,-2,stacked?0:1));
    }
    if(!primary.isEmpty()){
      Button b=ReferenceUi.button(a,primary,true,()->{ReferenceUi.hapticClick(footer);save.run();});ReferenceControls.stylePill(b,true,ReferenceUi.isDestructiveLabel(primary));
      if(!stacked&&!secondary.isEmpty())ReferenceUi.styleDualButton(b);
      LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(stacked?-1:0,-2,stacked?0:1.25f);
      if(footer.getChildCount()>0){if(stacked)p.topMargin=ReferenceUi.dp(a,10);else p.setMarginStart(ReferenceUi.dp(a,10));}
      footer.addView(b,p);
    }
    footer.setVisibility(footer.getChildCount()==0?View.GONE:View.VISIBLE);
  }

  Button primary(){return footer.getChildCount()==0?null:(Button)footer.getChildAt(footer.getChildCount()-1);}

  void resize(){
    if(!isShowing()||a==null||a.isFinishing()||a.isDestroyed()||getWindow()==null)return;
    Rect visible=new Rect();getWindow().getDecorView().getWindowVisibleDisplayFrame(visible);
    int width=Math.min(ReferenceUi.dp(a,sheet?480:420),Math.max(ReferenceUi.dp(a,200),visible.width()-ReferenceUi.dp(a,sheet?20:32))),available=visible.height();
    if(available<=0)available=a.getResources().getDisplayMetrics().heightPixels;
    int max=Math.max(ReferenceUi.dp(a,160),(int)(available*(sheet?.88:.84))),inner=width-root.getPaddingLeft()-root.getPaddingRight();
    footer.setVisibility(footer.getChildCount()==0?View.GONE:View.VISIBLE);
    body.measure(View.MeasureSpec.makeMeasureSpec(inner,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
    footer.measure(View.MeasureSpec.makeMeasureSpec(inner,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
    head.measure(View.MeasureSpec.makeMeasureSpec(inner,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
    int footerH=footer.getVisibility()==View.VISIBLE?footer.getMeasuredHeight():0;
    int cap=Math.max(ReferenceUi.dp(a,48),max-root.getPaddingTop()-root.getPaddingBottom()-head.getMeasuredHeight()-footerH-(sheet?ReferenceUi.dp(a,12):0));
    int lineColor=ReferenceUi.dividerColor();if(footerBoundaryColor.getColor()!=lineColor)footerBoundaryColor.setColor(lineColor);
    Drawable edge=body.getMeasuredHeight()>cap&&footer.getChildCount()>0?footerBoundary:null;
    if(footer.getBackground()!=edge){footer.setBackground(edge);footer.setPadding(0,ReferenceUi.dp(a,14),0,0);}
    int scrollH=Math.min(cap,body.getMeasuredHeight());
    scrollFrame.getLayoutParams().height=scrollH;scrollFrame.requestLayout();
    getWindow().setLayout(width,-2);
    scroll.removeCallbacks(pendingScrimsTask);
    scroll.post(pendingScrimsTask);
  }

  private void updateScrollScrims(){
    float fadeDist=ReferenceUi.dpF(a,16f);
    int sy=scroll.getScrollY();
    float topAlpha=Math.max(0f,Math.min(1f,sy/fadeDist));
    headSeam.setAlpha(topAlpha);
    topScrim.setAlpha(topAlpha);
    int maxScroll=Math.max(0,body.getMeasuredHeight()-scroll.getHeight());
    int rem=Math.max(0,maxScroll-sy);
    bottomScrim.setAlpha(maxScroll<=0?0f:Math.max(0f,Math.min(1f,rem/fadeDist)));
  }

  /** Adaptive sheet-surface gradient scrim eliminating hard-edge glyph/card slicing during scroll. */
  private static final class SheetFadeScrim extends Drawable {
    private final boolean topEdge;
    private final android.graphics.Paint paint=new android.graphics.Paint(android.graphics.Paint.DITHER_FLAG);
    private android.graphics.Shader shader;
    private int lastCanvas;
    private int lastH;
    SheetFadeScrim(boolean topEdge){this.topEdge=topEdge;}
    private void rebuild(Rect b){
      lastCanvas=ReferenceUi.canvasBg();lastH=b.height();
      if(b.isEmpty()){shader=null;return;}
      int solid=lastCanvas;
      int high=(solid&0x00ffffff)|0xf0000000;
      int mid=(solid&0x00ffffff)|0x88000000;
      int clear=solid&0x00ffffff;
      shader=new android.graphics.LinearGradient(0,b.top,0,b.bottom,
          topEdge?new int[]{solid,high,mid,clear}:new int[]{clear,mid,high,solid},
          topEdge?new float[]{0f,0.24f,0.62f,1f}:new float[]{0f,0.38f,0.76f,1f},
          android.graphics.Shader.TileMode.CLAMP);
    }
    @Override protected void onBoundsChange(Rect bounds){rebuild(bounds);}
    @Override public void draw(android.graphics.Canvas canvas){
      Rect b=getBounds();if(b.isEmpty())return;
      if(shader==null||lastCanvas!=ReferenceUi.canvasBg()||lastH!=b.height())rebuild(b);
      if(shader==null)return;
      paint.setShader(shader);canvas.drawRect(b,paint);
    }
    @Override public void setAlpha(int alpha){paint.setAlpha(alpha);invalidateSelf();}
    @Override public void setColorFilter(android.graphics.ColorFilter filter){paint.setColorFilter(filter);invalidateSelf();}
    @Override public int getOpacity(){return android.graphics.PixelFormat.TRANSLUCENT;}
  }

  @Override public void setOnDismissListener(OnDismissListener listener){
    trackedDismissListener=listener;
    super.setOnDismissListener(listener);
  }

  @Override public void show(){
    if(a==null||a.isFinishing()||a.isDestroyed()){
      notifyAbortedDismiss();
      return;
    }
    root.animate().cancel();
    root.setTranslationY(0f);root.setAlpha(1f);root.setScaleX(1f);root.setScaleY(1f);
    try{
      super.show();
    }catch(WindowManager.BadTokenException|IllegalStateException|IllegalArgumentException unavailable){
      notifyAbortedDismiss();
      return;
    }
    if(getWindow()!=null)getWindow().setDimAmount(AppAppearance.dark()?.64f:.56f);
    ReferenceControls.restyleModalControls(root);resize();
    if(!sheet&&ReferenceUi.animationsEnabled()){
      root.setAlpha(0f);root.setScaleX(0.955f);root.setScaleY(0.955f);root.setTranslationY(ReferenceUi.dpF(a,9f));
      root.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f).setDuration(220).setInterpolator(ReferenceUi.SPRING_OUT).start();
    }
  }

  private void notifyAbortedDismiss(){
    OnDismissListener listener=trackedDismissListener;
    if(listener!=null)try{listener.onDismiss(this);}catch(RuntimeException ignored){}
  }

  @Override public void dismiss(){
    root.removeCallbacks(pendingResizeTask);
    scroll.removeCallbacks(pendingScrimsTask);
    root.animate().cancel();
    try{
      if(isShowing())super.dismiss();
    }catch(IllegalArgumentException|IllegalStateException ignored){}
  }

  @Override public void onBackPressed(){cancel.run();}

  void note(String s){
    TextView t=ReferenceUi.workspaceText(a,"",13,ReferenceUi.secondaryInk(),false);DesignUi.readable(t,s,"重新加载","配色");
    ReferenceUi.balancedBreaks(t);
    t.setPadding(ReferenceUi.dp(a,4),ReferenceUi.dp(a,8),ReferenceUi.dp(a,4),ReferenceUi.dp(a,8));body.addView(t);
  }
}
