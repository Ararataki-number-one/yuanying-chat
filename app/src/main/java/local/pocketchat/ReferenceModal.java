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
  final LinearLayout root,body,footer,head;
  final ScrollView scroll;
  final ColorDrawable footerBoundaryColor;
  final Drawable footerBoundary;
  final Button close;
  boolean sheet;
  Runnable cancel=this::dismiss;

  ReferenceModal(Activity a,String title){
    super(a);this.a=a;
    root=DesignUi.column(a);root.setClipChildren(false);root.setClipToPadding(false);
    root.setPadding(ReferenceUi.dp(a,18),ReferenceUi.dp(a,14),ReferenceUi.dp(a,18),ReferenceUi.dp(a,18));
    root.setBackground(new ReferenceSurfaces.CardSurfaceDrawable(a,24f,0xfff2f3f6,0xff121318));
    head=DesignUi.row(a);head.setClipChildren(false);head.setClipToPadding(false);
    head.setPadding(0,0,0,ReferenceUi.dp(a,4));
    TextView heading=ReferenceUi.heroTitle(a,title);heading.setMaxLines(3);heading.setGravity(Gravity.CENTER_VERTICAL);heading.setMinimumHeight(ReferenceUi.dp(a,48));heading.setContentDescription(title);
    if(Build.VERSION.SDK_INT>=28)heading.setAccessibilityHeading(true);
    head.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
    close=ReferenceUi.iconButton(a,"close","关闭"+title,()->{ReferenceUi.hapticTick(root);cancel.run();});
    int closeInset=ReferenceUi.dp(a,8);
    ReferenceSurfaces.AdaptiveSurface disc=new ReferenceSurfaces.AdaptiveSurface(a,999,0xffe8eaef,0xff252935,0x1c111827,0x1cffffff,Math.max(1,Math.round(ReferenceUi.dpF(a,0.75f))));
    close.setBackground(new RippleDrawable(ColorStateList.valueOf(ReferenceUi.tone(0x14111827,0x24ffffff)),
        new InsetDrawable(disc,closeInset,closeInset,closeInset,closeInset),
        new InsetDrawable(new ReferenceSurfaces.AdaptiveSurface(a,999,Color.WHITE,Color.WHITE),closeInset,closeInset,closeInset,closeInset)));
    head.addView(close,new LinearLayout.LayoutParams(ReferenceUi.dp(a,48),ReferenceUi.dp(a,48)));
    root.addView(head);
    body=DesignUi.column(a);scroll=new ScrollView(a);scroll.setFillViewport(false);
    // The panel permits decorative overflow, but a scrolled row must stay between the header and footer.
    scroll.addOnLayoutChangeListener((v,l,t,r,b,oldL,oldT,oldR,oldB)->{
      if(r-l!=oldR-oldL||b-t!=oldB-oldT)v.setClipBounds(new Rect(0,0,r-l,b-t));
    });
    scroll.addView(body);
    root.addView(scroll,new LinearLayout.LayoutParams(-1,-2));
    footer=DesignUi.row(a);footer.setPadding(0,ReferenceUi.dp(a,14),0,0);footer.setVisibility(View.GONE);
    footerBoundaryColor=new ColorDrawable(ReferenceUi.dividerColor());
    LayerDrawable edge=new LayerDrawable(new Drawable[]{footerBoundaryColor});edge.setLayerSize(0,-1,Math.max(1,ReferenceUi.dp(a,1)/2));edge.setLayerGravity(0,Gravity.TOP);footerBoundary=edge;
    root.addView(footer);
    setContentView(root);setCanceledOnTouchOutside(false);
    getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));getWindow().setDimAmount(AppAppearance.dark()?.58f:.32f);getWindow().addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
    AppAppearance.dialogBlur(getWindow(),a);
    getWindow().setGravity(Gravity.CENTER);getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
    if(Build.VERSION.SDK_INT>=30)root.setOnApplyWindowInsetsListener((v,in)->{v.post(this::resize);return in;});
  }

  ReferenceModal hideClose(){close.setVisibility(View.GONE);return this;}

  ReferenceModal anchorTop(int topDp){
    getWindow().setGravity(Gravity.TOP|Gravity.CENTER_HORIZONTAL);
    WindowManager.LayoutParams attrs=getWindow().getAttributes();
    attrs.y=ReferenceUi.dp(a,topDp);
    getWindow().setAttributes(attrs);
    return this;
  }

  ReferenceModal asSheet(){
    if(sheet)return this;sheet=true;
    root.setPadding(ReferenceUi.dp(a,18),ReferenceUi.dp(a,8),ReferenceUi.dp(a,18),ReferenceUi.dp(a,18));
    FrameLayout grip=new FrameLayout(a);View mark=new View(a);mark.setBackground(new ReferenceSurfaces.AdaptiveSurface(a,999,0x22111827,0x2effffff));
    FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(ReferenceUi.dp(a,36),ReferenceUi.dp(a,4),Gravity.TOP|Gravity.CENTER_HORIZONTAL);p.topMargin=ReferenceUi.dp(a,2);grip.addView(mark,p);
    grip.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);root.addView(grip,0,new LinearLayout.LayoutParams(-1,ReferenceUi.dp(a,12)));
    getWindow().setGravity(Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL);WindowManager.LayoutParams attrs=getWindow().getAttributes();attrs.y=ReferenceUi.dp(a,12);getWindow().setAttributes(attrs);
    getWindow().setWindowAnimations(R.style.FloatingPanelAnimation);return this;
  }

  void buttons(String secondary,Runnable back,String primary,Runnable save){
    footer.removeAllViews();
    boolean stacked=a.getResources().getConfiguration().fontScale>=1.4f
        ||(!secondary.isEmpty()&&!primary.isEmpty()&&(secondary.length()+primary.length()>14||secondary.length()>8||primary.length()>8));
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
    if(!isShowing())return;Rect visible=new Rect();getWindow().getDecorView().getWindowVisibleDisplayFrame(visible);
    int width=Math.min(ReferenceUi.dp(a,sheet?480:420),Math.max(ReferenceUi.dp(a,200),visible.width()-ReferenceUi.dp(a,sheet?20:32))),available=visible.height();
    if(available<=0)available=a.getResources().getDisplayMetrics().heightPixels;
    int max=Math.max(ReferenceUi.dp(a,160),(int)(available*.84)),inner=width-root.getPaddingLeft()-root.getPaddingRight();
    body.measure(View.MeasureSpec.makeMeasureSpec(inner,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
    footer.measure(View.MeasureSpec.makeMeasureSpec(inner,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
    head.measure(View.MeasureSpec.makeMeasureSpec(inner,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
    int footerH=footer.getVisibility()==View.VISIBLE?footer.getMeasuredHeight():0;
    int cap=Math.max(ReferenceUi.dp(a,48),max-root.getPaddingTop()-root.getPaddingBottom()-head.getMeasuredHeight()-footerH-(sheet?ReferenceUi.dp(a,12):0));
    int lineColor=ReferenceUi.dividerColor();if(footerBoundaryColor.getColor()!=lineColor)footerBoundaryColor.setColor(lineColor);
    Drawable edge=body.getMeasuredHeight()>cap&&footer.getChildCount()>0?footerBoundary:null;
    if(footer.getBackground()!=edge){footer.setBackground(edge);footer.setPadding(0,ReferenceUi.dp(a,14),0,0);}
    scroll.getLayoutParams().height=Math.min(cap,body.getMeasuredHeight());scroll.requestLayout();getWindow().setLayout(width,-2);
  }

  @Override public void show(){
    super.show();
    if(getWindow()!=null)getWindow().setDimAmount(AppAppearance.dark()?.58f:.32f);
    ReferenceControls.restyleModalControls(root);resize();
    if(!sheet&&(Build.VERSION.SDK_INT<26||ValueAnimator.areAnimatorsEnabled())){
      root.setAlpha(0f);root.setScaleX(0.965f);root.setScaleY(0.965f);
      root.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(190).setInterpolator(ReferenceUi.DAMPED).start();
    }
  }

  @Override public void onBackPressed(){cancel.run();}

  void note(String s){
    TextView t=ReferenceUi.workspaceText(a,"",13,ReferenceUi.secondaryInk(),false);DesignUi.readable(t,s,"重新加载","配色");
    ReferenceUi.balancedBreaks(t);
    t.setPadding(ReferenceUi.dp(a,4),ReferenceUi.dp(a,8),ReferenceUi.dp(a,4),ReferenceUi.dp(a,8));body.addView(t);
  }
}
