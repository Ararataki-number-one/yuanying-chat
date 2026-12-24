package local.pocketchat;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.TextUtils;
import android.view.View;
import android.view.ViewGroup;
import android.view.Gravity;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.TextView;

/** Native browser actions share the existing glass material and press feedback. */
final class BrowserToolbarUi {
  private BrowserToolbarUi() {}

  static Button action(Context context,String glyph,String label,Runnable run){
    Button button=ReferenceUi.iconButton(context,glyph,label,run);
    button.setBackground(DesignUi.glass(context,24));
    GlassMotion.press(button,false);
    ReferenceUi.attachPressScale(button,0.92f);
    return button;
  }

  /** Precision liquid-glass tab switcher button displaying a live rounded-square tab counter badge. */
  static Button tabCountAction(Context context,String label,Runnable run){
    TabCountButton button=new TabCountButton(context);
    button.setAllCaps(false);button.setText("");button.setPadding(0,0,0,0);
    button.setMinWidth(0);button.setMinimumWidth(0);button.setMinHeight(0);button.setMinimumHeight(0);
    button.setStateListAnimator(null);button.setElevation(0);
    NativeControls.markPrepared(button);
    button.setBackground(DesignUi.glass(context,24));
    button.setContentDescription(label);button.setTooltipText(label);
    GlassMotion.press(button,false);
    ReferenceUi.attachPressScale(button,0.92f);
    button.setOnClickListener(v->{ReferenceUi.hapticTick(v);run.run();});
    return button;
  }

  static void setTabCount(Button button,int count,boolean animate){
    if(button instanceof TabCountButton)((TabCountButton)button).setCount(count,animate);
  }

  @android.annotation.SuppressLint("AppCompatCustomView")
  private static final class TabCountButton extends Button {
    private final Paint fillPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint boxPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF frame=new RectF();
    private final float density;
    private int count=1;
    TabCountButton(Context c){
      super(c);
      density=c.getResources().getDisplayMetrics().density;
      fillPaint.setStyle(Paint.Style.FILL);
      boxPaint.setStyle(Paint.Style.STROKE);
      boxPaint.setStrokeCap(Paint.Cap.ROUND);
      boxPaint.setStrokeJoin(Paint.Join.ROUND);
      textPaint.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
      textPaint.setTextAlign(Paint.Align.CENTER);
      textPaint.setFontFeatureSettings("tnum");
    }
    void setCount(int next,boolean animate){
      int clamped=Math.max(1,next);
      if(count==clamped)return;
      count=clamped;
      invalidate();
      if(animate&&isLaidOut()&&ReferenceUi.animationsEnabled()){
        animate().cancel();
        setScaleX(1.18f);setScaleY(1.18f);
        animate().scaleX(1f).scaleY(1f).setDuration(240).setInterpolator(ReferenceUi.SPRING_BOUNCE).start();
      }
    }
    @Override protected void onDraw(Canvas canvas){
      super.onDraw(canvas);
      int w=getWidth(),h=getHeight();
      if(w<=0||h<=0)return;
      float size=18.2f*density;
      float cx=w*.5f,cy=h*.5f;
      frame.set(cx-size*.5f,cy-size*.5f,cx+size*.5f,cy+size*.5f);
      int ink=DesignUi.GLASS_INK;
      float r=5.0f*density;
      fillPaint.setColor((ink&0x00ffffff)|(AppAppearance.dark()?0x16000000:0x0c000000));
      canvas.drawRoundRect(frame,r,r,fillPaint);
      boxPaint.setColor(ink);
      boxPaint.setStrokeWidth(Math.max(1.5f,1.68f*density));
      canvas.drawRoundRect(frame,r,r,boxPaint);
      String label=count>9?"9+":String.valueOf(count);
      textPaint.setColor(ink);
      textPaint.setTextSize((label.length()>1?9.2f:10.6f)*density);
      Paint.FontMetrics fm=textPaint.getFontMetrics();
      float baseline=cy-(fm.ascent+fm.descent)*.5f;
      canvas.drawText(label,cx,baseline,textPaint);
    }
  }

  static void action(Button button,String glyph,String label){
    if(button instanceof Ui.IconButton){
      Ui.Icon icon=((Ui.IconButton)button).icon;
      if(!glyph.equals(icon.name)){icon.name=glyph;button.invalidate();}
    }
    if(!TextUtils.equals(button.getContentDescription(),label)){
      button.setContentDescription(label);button.setTooltipText(label);
    }
  }

  static void enabled(Button button,boolean enabled){
    if(button.isEnabled()!=enabled)button.setEnabled(enabled);
  }

  /** The compact glass face and its native hit region share one slim row: tap returns to environments, long-press switches environment. */
  @android.annotation.SuppressLint("ViewConstructor") // Always built with a live label and explicit actions.
  static final class EnvironmentButton extends FrameLayout {
    final TextView label;
    EnvironmentButton(Context context,TextView label,Runnable openHome,Runnable switchEnvironment){
      super(context);this.label=label;setMinimumHeight(ReferenceUi.dp(context,42));
      setPadding(0,ReferenceUi.dp(context,2),0,ReferenceUi.dp(context,2));
      setClipChildren(false);setClipToPadding(false);setFocusable(true);setLongClickable(true);
      label.setDuplicateParentStateEnabled(true);label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      addView(label,new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER_VERTICAL|Gravity.START));
      ReferenceUi.attachPressScale(this,0.94f);
      setOnClickListener(view->{ReferenceUi.hapticTick(view);openHome.run();});
      setOnLongClickListener(view->{ReferenceUi.hapticClick(view);switchEnvironment.run();return true;});
    }
    @Override public void drawableHotspotChanged(float x,float y){super.drawableHotspotChanged(x,y);if(label!=null&&label.getBackground()!=null)label.getBackground().setHotspot(x-label.getLeft(),y-label.getTop());}
    @Override public CharSequence getAccessibilityClassName(){return Button.class.getName();}
    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info){
      super.onInitializeAccessibilityNodeInfo(info);
      info.setText(label.getText());
      info.addAction(new AccessibilityNodeInfo.AccessibilityAction(AccessibilityNodeInfo.ACTION_CLICK,"回到环境页"));
      info.addAction(new AccessibilityNodeInfo.AccessibilityAction(AccessibilityNodeInfo.ACTION_LONG_CLICK,"切换环境"));
    }
  }

  /** Independent floating liquid-glass address capsule with clean tactile separation. */
  static void address(TextView view){
    Context context=view.getContext();
    view.setTextSize(14);view.setSingleLine(true);view.setEllipsize(TextUtils.TruncateAt.END);
    view.setTypeface(ReferenceUi.TYPE_MEDIUM);
    view.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);view.setIncludeFontPadding(true);
    if(android.os.Build.VERSION.SDK_INT>=28)view.setFallbackLineSpacing(true);
    view.setTextColor(DesignUi.GLASS_INK);view.setHintTextColor(DesignUi.GLASS_MUTED);
    view.setMinWidth(0);view.setMinimumWidth(0);view.setMinHeight(ReferenceUi.dp(context,48));view.setMinimumHeight(ReferenceUi.dp(context,48));
    view.setPadding(ReferenceUi.dp(context,14),ReferenceUi.dp(context,8),ReferenceUi.dp(context,14),ReferenceUi.dp(context,8));
    view.setBackground(DesignUi.glass(context,24));
  }

  /** One-handed address pill gestures: swipe left/right to switch tabs, swipe up for tabs sheet, long-press for paste-and-go. */
  @android.annotation.SuppressLint("ClickableViewAccessibility") // Only swipes consume events. Taps use the view's click listener.
  static void attachAddressGestures(View view,Runnable onSwipePrevTab,Runnable onSwipeNextTab,Runnable onSwipeUpTabs,Runnable onLongPress){
    final float horizThreshold=ReferenceUi.dp(view.getContext(),44);
    final float upThreshold=ReferenceUi.dp(view.getContext(),34);
    final float maxDragX=ReferenceUi.dp(view.getContext(),16);
    final float maxDragY=ReferenceUi.dp(view.getContext(),11);
    final float dragCurveX=ReferenceUi.dp(view.getContext(),52);
    final float dragCurveY=ReferenceUi.dp(view.getContext(),42);
    final float[] down={0f,0f};
    final boolean[] gestured={false};
    final boolean[] claimedParent={false};
    final Runnable settle=()->{
      if(Math.abs(view.getTranslationX())>0.5f||Math.abs(view.getTranslationY())>0.5f||Math.abs(view.getScaleX()-1f)>0.002f){
        view.animate().translationX(0f).translationY(0f).scaleX(1f).scaleY(1f)
            .setDuration(235).setInterpolator(ReferenceUi.SPRING_BOUNCE).start();
      }
    };
    view.setLongClickable(true);
    view.setOnLongClickListener(v->{
      if(gestured[0])return true;
      settle.run();
      ReferenceUi.hapticClick(v);
      onLongPress.run();
      return true;
    });
    view.setOnTouchListener((v,event)->{
      switch(event.getActionMasked()){
        case android.view.MotionEvent.ACTION_DOWN:
          v.animate().cancel();
          down[0]=event.getRawX();down[1]=event.getRawY();gestured[0]=false;claimedParent[0]=false;
          return false;
        case android.view.MotionEvent.ACTION_MOVE:
          if(gestured[0])return true;
          float dx=event.getRawX()-down[0],dy=event.getRawY()-down[1];
          if(Math.abs(dx)>Math.abs(dy)*1.2f&&Math.abs(dx)>6f){
            if(!claimedParent[0]){
              claimedParent[0]=true;
              v.cancelLongPress();
              android.view.ViewParent parent=v.getParent();
              if(parent!=null)parent.requestDisallowInterceptTouchEvent(true);
            }
            float dampedX=(float)(Math.signum(dx)*maxDragX*(1.0-Math.exp(-Math.abs(dx)/dragCurveX)));
            float pullRatio=Math.min(1f,Math.abs(dx)/horizThreshold);
            float sc=1f-0.018f*pullRatio;
            v.setTranslationX(dampedX);
            v.setTranslationY(0f);
            v.setScaleX(sc);v.setScaleY(sc);
          }else if(dy<-6f&&Math.abs(dy)>Math.abs(dx)*1.2f){
            if(!claimedParent[0]){
              claimedParent[0]=true;
              v.cancelLongPress();
              android.view.ViewParent parent=v.getParent();
              if(parent!=null)parent.requestDisallowInterceptTouchEvent(true);
            }
            float dampedY=(float)(-maxDragY*(1.0-Math.exp(-Math.abs(dy)/dragCurveY)));
            float pullRatio=Math.min(1f,Math.abs(dy)/upThreshold);
            float sc=1f-0.018f*pullRatio;
            v.setTranslationY(dampedY);
            v.setTranslationX(0f);
            v.setScaleX(sc);v.setScaleY(sc);
          }
          if(Math.abs(dx)>=horizThreshold&&Math.abs(dx)>Math.abs(dy)*1.35f){
            gestured[0]=true;
            v.setPressed(false);
            v.cancelLongPress();
            settle.run();
            ReferenceUi.hapticTick(v);
            if(dx<0)onSwipeNextTab.run();else onSwipePrevTab.run();
            return true;
          }
          if(dy<=-upThreshold&&Math.abs(dy)>Math.abs(dx)*1.35f){
            gestured[0]=true;
            v.setPressed(false);
            v.cancelLongPress();
            settle.run();
            ReferenceUi.hapticClick(v);
            onSwipeUpTabs.run();
            return true;
          }
          return false;
        case android.view.MotionEvent.ACTION_UP:
        case android.view.MotionEvent.ACTION_CANCEL:
          if(claimedParent[0]){
            claimedParent[0]=false;
            android.view.ViewParent parent=v.getParent();
            if(parent!=null)parent.requestDisallowInterceptTouchEvent(false);
          }
          settle.run();
          if(gestured[0]){
            gestured[0]=false;
            v.setPressed(false);
            return true;
          }
          return false;
      }
      return false;
    });
  }

  /**
   * Five genuine browser controls, with the address receiving all spare width.
   * Long URLs and larger text use the address editor instead of forcing a second
   * toolbar row. Only an exceptionally narrow window stacks the address, so no
   * action loses its 48 dp target. Measuring never replaces or reparents views.
   */
  @android.annotation.SuppressLint("ViewConstructor") // The host supplies the five already-bound controls.
  static final class NavigationBar extends ViewGroup {
    final TextView address;final Button[] actions;boolean stacked;
    private Runnable onSwipePrev,onSwipeNext;
    private float downX,downY;
    private boolean interceptingSwipe,swipeFired;
    private final int touchSlop;
    private int extraSidePad;
    NavigationBar(Context context,TextView address,Button home,Button windows,Button tools,Button menu){
      super(context);this.address=address;actions=new Button[]{home,windows,tools,menu};
      touchSlop=android.view.ViewConfiguration.get(context).getScaledTouchSlop();
      addView(home);addView(windows);addView(address);addView(tools);addView(menu);
      setPadding(dp(6),dp(3),dp(6),dp(4));setClipChildren(false);setClipToPadding(false);
      setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
    void attachBarSwipeGestures(Runnable prevTab,Runnable nextTab){
      this.onSwipePrev=prevTab;this.onSwipeNext=nextTab;
    }
    private void settleAddress(){
      if(Math.abs(address.getTranslationX())>0.5f||Math.abs(address.getScaleX()-1f)>0.002f){
        address.animate().translationX(0f).scaleX(1f).scaleY(1f)
            .setDuration(235).setInterpolator(ReferenceUi.SPRING_BOUNCE).start();
      }
    }
    @Override public boolean onInterceptTouchEvent(android.view.MotionEvent ev){
      if(onSwipePrev==null||onSwipeNext==null)return super.onInterceptTouchEvent(ev);
      switch(ev.getActionMasked()){
        case android.view.MotionEvent.ACTION_DOWN:
          downX=ev.getRawX();downY=ev.getRawY();
          interceptingSwipe=false;swipeFired=false;
          return false;
        case android.view.MotionEvent.ACTION_MOVE:
          float dx=ev.getRawX()-downX,dy=ev.getRawY()-downY;
          float minDrag=Math.max(touchSlop*1.35f,dp(14));
          if(Math.abs(dx)>=minDrag&&Math.abs(dx)>Math.abs(dy)*1.5f){
            interceptingSwipe=true;
            address.animate().cancel();
            return true;
          }
          return false;
        case android.view.MotionEvent.ACTION_UP:
        case android.view.MotionEvent.ACTION_CANCEL:
          interceptingSwipe=false;swipeFired=false;
          return false;
      }
      return super.onInterceptTouchEvent(ev);
    }
    @android.annotation.SuppressLint("ClickableViewAccessibility") // Horizontal swipes only. Children handle taps.
    @Override public boolean onTouchEvent(android.view.MotionEvent ev){
      if(!interceptingSwipe||onSwipePrev==null||onSwipeNext==null)return super.onTouchEvent(ev);
      float maxDrag=dp(18),threshold=dp(42);
      switch(ev.getActionMasked()){
        case android.view.MotionEvent.ACTION_MOVE:
          if(swipeFired)return true;
          address.animate().cancel();
          float dx=ev.getRawX()-downX;
          float damped=(float)(Math.signum(dx)*maxDrag*(1.0-Math.exp(-Math.abs(dx)/dp(50))));
          float sc=1f-0.018f*Math.min(1f,Math.abs(dx)/threshold);
          address.setTranslationX(damped);
          address.setScaleX(sc);address.setScaleY(sc);
          if(Math.abs(dx)>=threshold){
            swipeFired=true;
            settleAddress();
            ReferenceUi.hapticTick(this);
            if(dx<0)onSwipeNext.run();else onSwipePrev.run();
          }
          return true;
        case android.view.MotionEvent.ACTION_UP:
        case android.view.MotionEvent.ACTION_CANCEL:
          settleAddress();
          interceptingSwipe=false;swipeFired=false;
          return true;
      }
      return true;
    }
    private int dp(int value){return Math.round(value*getResources().getDisplayMetrics().density);}
    @Override protected void onMeasure(int widthSpec,int heightSpec){
      int action=dp(48),gap=dp(4),minimum=dp(88);
      int width=resolveSize(getPaddingLeft()+getPaddingRight()+4*action+2*gap+minimum,widthSpec);
      extraSidePad=width>=dp(600)?dp(10):0;
      int available=Math.max(0,width-getPaddingLeft()-getPaddingRight()-extraSidePad*2);
      stacked=available<4*action+2*gap+minimum;
      int addressWidth=stacked?available:available-4*action-2*gap;
      address.measure(MeasureSpec.makeMeasureSpec(addressWidth,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED));
      int actionSpec=MeasureSpec.makeMeasureSpec(action,MeasureSpec.EXACTLY);
      for(Button button:actions)button.measure(actionSpec,actionSpec);
      int content=stacked?address.getMeasuredHeight()+gap+action:Math.max(address.getMeasuredHeight(),action);
      setMeasuredDimension(width,resolveSize(getPaddingTop()+content+getPaddingBottom(),heightSpec));
    }
    @Override protected void onLayout(boolean changed,int left,int top,int right,int bottom){
      int start=getPaddingLeft()+extraSidePad,end=right-left-getPaddingRight()-extraSidePad,y=getPaddingTop();
      int action=actions[0].getMeasuredWidth(),gap=dp(4),addressHeight=address.getMeasuredHeight();
      int content=stacked?addressHeight:Math.max(addressHeight,action);
      int addressTop=y+(content-addressHeight)/2;
      int addressLeft=stacked?start:start+2*action+gap;
      place(address,addressLeft,addressTop,stacked?end:end-2*action-gap,addressTop+addressHeight,right-left);
      int actionTop=stacked?y+addressHeight+gap:y+(content-action)/2;
      for(int i=0;i<actions.length;i++){
        int x=stacked?start+(end-start-action)*i/3:i<2?start+i*action:end-(4-i)*action;
        place(actions[i],x,actionTop,x+action,actionTop+action,right-left);
      }
    }
    private void place(View view,int left,int top,int right,int bottom,int width){
      if(getLayoutDirection()==View.LAYOUT_DIRECTION_RTL)view.layout(width-right,top,width-left,bottom);
      else view.layout(left,top,right,bottom);
    }
  }
}
