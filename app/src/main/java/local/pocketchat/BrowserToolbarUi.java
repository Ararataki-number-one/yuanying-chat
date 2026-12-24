package local.pocketchat;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.TextUtils;
import android.view.View;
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
    view.setFallbackLineSpacing(true);
    view.setTextColor(DesignUi.GLASS_INK);view.setHintTextColor(DesignUi.GLASS_MUTED);
    view.setMinWidth(0);view.setMinimumWidth(0);view.setMinHeight(ReferenceUi.dp(context,48));view.setMinimumHeight(ReferenceUi.dp(context,48));
    view.setPadding(ReferenceUi.dp(context,14),ReferenceUi.dp(context,8),ReferenceUi.dp(context,14),ReferenceUi.dp(context,8));
    view.setBackground(DesignUi.glass(context,24));
  }

  /** Native progress and Compose controls share a fixed slot outside Chromium. */
  @android.annotation.SuppressLint("ViewConstructor")
  static final class NavigationBar extends FrameLayout {
    NavigationBar(BrowserActivity activity){
      super(activity);
      addView(activity.chrome.footer(),new FrameLayout.LayoutParams(-1,activity.dp(52)));
      setClipChildren(false);setClipToPadding(false);
      setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
  }
}
