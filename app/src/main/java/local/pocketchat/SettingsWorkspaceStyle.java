package local.pocketchat;

import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Presentation only; each settings row retains its existing action and summary. */
final class SettingsWorkspaceStyle {
  private SettingsWorkspaceStyle() {}

  static TextView text(Context context,String value,int size,int color,boolean strong){
    return ReferenceUi.workspaceText(context,value,size,color,strong);
  }

  static void section(LinearLayout parent,String title,String scope){
    Context context=parent.getContext();
    LinearLayout heading=DesignUi.row(context);
    heading.setGravity(Gravity.CENTER_VERTICAL);
    heading.setPadding(DesignUi.dp(context,6),DesignUi.dp(context,parent.getChildCount()==0?6:20),
        DesignUi.dp(context,6),DesignUi.dp(context,8));
    TextView name=ReferenceUi.crisp(text(context,title,12,ReferenceUi.tone(0xff4e535e,0xff949ba8),true));
    name.setTypeface(ReferenceUi.TYPE_SEMIBOLD);name.setLetterSpacing(0.045f);
    name.setPadding(0,0,DesignUi.dp(context,8),0);
    if(Build.VERSION.SDK_INT>=28)name.setAccessibilityHeading(true);
    heading.addView(name,new LinearLayout.LayoutParams(0,-2,1));
    if(!scope.isEmpty()){
      TextView hint=ReferenceUi.microTag(context,scope,2);
      heading.addView(hint,new LinearLayout.LayoutParams(-2,-2));
    }
    parent.addView(heading,new LinearLayout.LayoutParams(-1,-2));
  }

  static LinearLayout group(Context context){
    LinearLayout group=DesignUi.column(context);
    group.setElevation(0f);
    group.setBackground(new ReferenceUi.CardSurfaceDrawable(context,20f));
    group.setClipToOutline(true);
    return group;
  }

  // TextView accepts the balanced strategy since API 23. New SDKs annotate it
  // with the API 29 LineBreaker constant, the same compile-time integer.
  @android.annotation.SuppressLint("InlinedApi")
  private static void balanceLines(TextView view){
    view.setBreakStrategy(android.graphics.text.LineBreaker.BREAK_STRATEGY_BALANCED);
  }

  static void row(Context context,LinearLayout group,String title,String detail,String glyph,Runnable action){
    if(group.getChildCount()>0){
      group.addView(ReferenceUi.modalDivider(context,62));
    }

    LinearLayout row=DesignUi.row(context);row.setGravity(Gravity.CENTER_VERTICAL);
    row.setMinimumHeight(DesignUi.dp(context,64));
    row.setPadding(DesignUi.dp(context,16),DesignUi.dp(context,11),DesignUi.dp(context,14),DesignUi.dp(context,11));

    ImageView icon=new ImageView(context);
    icon.setImageDrawable(new ReferenceUi.IconTileDrawable(context,glyph,34,false,false));
    icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    row.addView(icon,new LinearLayout.LayoutParams(DesignUi.dp(context,34),DesignUi.dp(context,34)));

    LinearLayout labels=DesignUi.column(context);
    labels.setPadding(DesignUi.dp(context,14),0,DesignUi.dp(context,10),0);
    TextView name=ReferenceUi.crisp(text(context,title,15,ReferenceUi.inkPrimary(),true));
    name.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
    balanceLines(name);
    labels.addView(name);
    if(!detail.isEmpty()){
      String display=context.getResources().getConfiguration().fontScale>=1.4f?detail.replace(" · ","\n"):detail;
      TextView summary=ReferenceUi.tabular(text(context,display,ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false));
      summary.setContentDescription(detail);
      balanceLines(summary);
      summary.setPadding(0,DesignUi.dp(context,3),0,0);labels.addView(summary);
    }
    row.addView(labels,new LinearLayout.LayoutParams(0,-2,1));

    if(action!=null){
      ImageView arrow=new ImageView(context);arrow.setImageDrawable(new Ui.Icon("chevron-right",ReferenceUi.chevronInk()));
      arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      row.addView(arrow,new LinearLayout.LayoutParams(DesignUi.dp(context,14),DesignUi.dp(context,14)));
      row.setBackground(new android.graphics.drawable.RippleDrawable(
          android.content.res.ColorStateList.valueOf(ReferenceUi.tone(0x10111827,0x1cffffff)),
          new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT),
          new android.graphics.drawable.ColorDrawable(Color.WHITE)));
      row.setClickable(true);row.setFocusable(true);
      ReferenceUi.attachPressScale(row,0.988f);
      row.setOnClickListener(v->{ReferenceUi.hapticTick(v);action.run();});
    }
    group.addView(row,new LinearLayout.LayoutParams(-1,-2));
  }
}
