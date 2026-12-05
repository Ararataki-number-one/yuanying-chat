package local.pocketchat;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.*;

/** Presentation only: network state and configuration stay in NetworkWorkspaceUi. */
final class NetworkWorkspaceStyle {
  private NetworkWorkspaceStyle(){}

  static TextView text(Context context,String value,int size,int color,boolean strong){
    return ReferenceUi.workspaceText(context,value,size,color,strong);
  }

  static void readable(TextView view){
    ReferenceUi.readable(view);
  }

  static Drawable card(Context context,boolean focused){
    // Keep network content on a quiet, theme-aware surface. Optical effects
    // belong to the floating controls, so these cards add no wash or shadow.
    return EnvironmentWorkspaceStyle.card(context,false,focused);
  }

  static Button glassAction(Context context,String glyph,String label,Runnable action){
    Button button=ReferenceUi.iconButton(context,glyph,label,()->{ReferenceUi.hapticTick(null);action.run();});
    button.setBackground(DesignUi.glass(context,25));GlassMotion.press(button,true);ReferenceUi.attachPressScale(button,0.92f);return button;
  }

  static LinearLayout tabs(Context context,int selected,java.util.function.IntConsumer choose){
    return ReferenceUi.workspaceTabs(context,new String[]{"环境网络","入口","出口"},selected,choose);
  }

  static TextView status(Context context,String label,int color){
    TextView view=text(context,label,ReferenceUi.STATUS_SIZE,color,false);view.setGravity(Gravity.CENTER_VERTICAL);
    view.setCompoundDrawablesRelative(EnvironmentWorkspaceStyle.statusDot(context,color),null,null,null);
    view.setCompoundDrawablePadding(DesignUi.dp(context,6));
    view.setPadding(0,DesignUi.dp(context,3),0,DesignUi.dp(context,3));
    // The visible label carries the state; the small dot is only an accent.
    view.setBackground(null);return view;
  }

  static Button smallAction(Context context,String label,Runnable action){
    Button button=ReferenceUi.link(context,label,()->{ReferenceUi.hapticTick(null);action.run();});button.setTextSize(ReferenceUi.ACTION_SIZE);readable(button);
    button.setTextColor(ReferenceUi.brandBlue());button.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
    button.setBackground(new RippleDrawable(ColorStateList.valueOf(ReferenceUi.tone(0x140067d8,0x246da4ff)),
        new InsetDrawable(new ReferenceUi.AdaptiveSurface(context,16,0x140067d8,0x246da4ff),0,DesignUi.dp(context,6),0,DesignUi.dp(context,6)),null));
    button.setPadding(DesignUi.dp(context,12),DesignUi.dp(context,8),DesignUi.dp(context,12),DesignUi.dp(context,8));
    ReferenceUi.attachPressScale(button,0.94f);return button;
  }

  static Button rowAction(Context context,String label,Runnable action){
    Button button=ReferenceUi.link(context,label,()->{ReferenceUi.hapticTick(null);action.run();});button.setTextSize(ReferenceUi.ACTION_SIZE);readable(button);
    button.setTextColor(ReferenceUi.inkPrimary());button.setTypeface(ReferenceUi.TYPE_SEMIBOLD);button.setContentDescription(label);
    button.setMinWidth(DesignUi.dp(context,56));button.setMinimumWidth(DesignUi.dp(context,56));
    button.setMinHeight(DesignUi.dp(context,48));button.setMinimumHeight(DesignUi.dp(context,48));
    int vIns=DesignUi.dp(context,7);
    ReferenceUi.AdaptiveSurface pill=new ReferenceUi.AdaptiveSurface(context,11,0xffeef1f6,0xff242834,0x140f172a,0x22ffffff);
    button.setBackground(new RippleDrawable(ColorStateList.valueOf(ReferenceUi.tone(0x14111827,0x24ffffff)),
        new InsetDrawable(pill,0,vIns,0,vIns),
        new InsetDrawable(new ReferenceUi.AdaptiveSurface(context,11,Color.WHITE,Color.WHITE),0,vIns,0,vIns)));
    Ui.Icon arrow=new Ui.Icon("chevron-right",ReferenceUi.chevronInk());
    arrow.setBounds(0,0,DesignUi.dp(context,12),DesignUi.dp(context,12));
    button.setCompoundDrawablesRelative(null,null,arrow,null);button.setCompoundDrawablePadding(DesignUi.dp(context,3));
    button.setPadding(DesignUi.dp(context,12),DesignUi.dp(context,8),DesignUi.dp(context,9),DesignUi.dp(context,8));
    ReferenceUi.attachPressScale(button,0.95f);return button;
  }

  /** Decorative path only; the adjacent text supplies every route label. */
  static View routeMark(Context context,int index,boolean last){return new RouteMark(context,index,last);}

  private static final class RouteMark extends View {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;
    private final int index;
    private final boolean last;

    RouteMark(Context context,int index,boolean last){
      super(context);this.index=index;this.last=last;
      density=context.getResources().getDisplayMetrics().density;
      setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);setFocusable(false);setClickable(false);
    }

    @Override protected void onMeasure(int widthSpec,int heightSpec){
      setMeasuredDimension(resolveSize(Math.round(20f*density),widthSpec),resolveSize(Math.round(22f*density),heightSpec));
    }

    @Override protected void onDraw(Canvas canvas){
      super.onDraw(canvas);
      float x=getWidth()*.5f,y=Math.min(getHeight()*.5f,11f*density),gap=4f*density;
      paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(density);paint.setColor(DesignUi.LINE);
      if(index>0&&y>gap)canvas.drawLine(x,0,x,y-gap,paint);
      if(!last&&getHeight()>y+gap)canvas.drawLine(x,y+gap,x,getHeight(),paint);
      paint.setColor(index==0?DesignUi.BLUE:DesignUi.MUTED);
      if(index==0)canvas.drawCircle(x,y,2.3f*density,paint);
      else{paint.setStyle(Paint.Style.FILL);canvas.drawCircle(x,y,1.65f*density,paint);}
    }
  }

  static LinearLayout sourceCard(Context context){
    LinearLayout card=DesignUi.column(context);
    card.setPadding(DesignUi.dp(context,16),DesignUi.dp(context,8),DesignUi.dp(context,12),DesignUi.dp(context,14));
    card.setBackground(card(context,false));return card;
  }

  static void sourceIdentity(Context context,LinearLayout head,TextView name,String country,String fallback){
    name.setText(NetworkCountryIcon.displayLabel(name.getText().toString(),country));
    ImageView icon=new ImageView(context);icon.setImageDrawable(NetworkCountryIcon.drawable(context,country,fallback,22));
    icon.setScaleType(ImageView.ScaleType.CENTER);icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    icon.setBackground(new ReferenceUi.AdaptiveSurface(context,10,0xfff4f6fa,0xff232732,0x12111827,0x1cffffff));
    LinearLayout.LayoutParams tile=new LinearLayout.LayoutParams(DesignUi.dp(context,34),DesignUi.dp(context,34));
    tile.rightMargin=DesignUi.dp(context,10);head.addView(icon,tile);head.addView(name,new LinearLayout.LayoutParams(0,-2,1));
  }

  static String countrySummary(String summary,String country){
    String name=NetworkCountryHint.country(country);return name.isEmpty()?summary:name+" · "+summary;
  }

  static TextView secondary(Context context,String value){
    TextView view=ReferenceUi.tabular(text(context,value,ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false));
    view.setPadding(0,DesignUi.dp(context,3),DesignUi.dp(context,4),0);return view;
  }

  static void empty(LinearLayout box,String title,String detail){
    Context context=box.getContext();LinearLayout state=DesignUi.row(context);state.setGravity(Gravity.TOP);
    state.setPadding(DesignUi.dp(context,18),DesignUi.dp(context,20),DesignUi.dp(context,18),DesignUi.dp(context,20));
    state.setBackground(new ReferenceUi.CardSurfaceDrawable(context,20f));
    ImageView symbol=new ImageView(context);
    symbol.setImageDrawable(new ReferenceUi.IconTileDrawable(context,"globe",36,false,false));
    symbol.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    state.addView(symbol,new LinearLayout.LayoutParams(DesignUi.dp(context,36),DesignUi.dp(context,36)));
    LinearLayout copy=DesignUi.column(context);
    TextView heading=ReferenceUi.crisp(text(context,title,16,ReferenceUi.inkPrimary(),true));
    heading.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
    copy.addView(heading);
    TextView explanation=ReferenceUi.prose(secondary(context,detail));explanation.setPadding(0,DesignUi.dp(context,5),0,0);copy.addView(explanation);
    LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(0,-2,1);params.leftMargin=DesignUi.dp(context,12);state.addView(copy,params);
    ReferenceUi.add(box,state);
  }
}
