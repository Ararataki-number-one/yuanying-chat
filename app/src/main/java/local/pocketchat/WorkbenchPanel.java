package local.pocketchat;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.text.TextUtils;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Inspector chrome shared by the environment workbench and the live browser drawer. */
final class WorkbenchPanel extends ScrollView {
  private final LinearLayout card;
  final TextView title;

  WorkbenchPanel(Context context){this(context,"实时检查器");}

  WorkbenchPanel(Context context,String caption){
    super(context);
    setClipToPadding(false);
    setPadding(0,dp(14),dp(14),dp(16));
    card=DesignUi.column(context);
    card.setBackground(new ReferenceUi.CardSurfaceDrawable(context,20));
    card.setPadding(dp(16),dp(18),dp(16),dp(16));
    addView(card,new ScrollView.LayoutParams(-1,-2));
    TextView heading=ReferenceUi.workspaceText(context,caption,12,ReferenceUi.brandBlue(),true);
    card.addView(heading);
    title=ReferenceUi.cardTitle(context,"");
    title.setMaxLines(2);
    title.setEllipsize(TextUtils.TruncateAt.END);
    title.setPadding(0,dp(4),0,dp(10));
    card.addView(title);
  }

  TextView reading(String glyph,String label){
    Context c=getContext();
    card.addView(ReferenceUi.modalDivider(c,0));
    TextView caption=ReferenceUi.workspaceText(c,label,12,ReferenceUi.secondaryInk(),false);
    Drawable icon=new Ui.Icon(glyph,ReferenceUi.secondaryInk());
    icon.setBounds(0,0,dp(16),dp(16));
    caption.setCompoundDrawablesRelative(icon,null,null,null);
    caption.setCompoundDrawablePadding(dp(6));
    caption.setPadding(0,dp(13),0,dp(4));
    card.addView(caption);
    TextView value=ReferenceUi.tabular(ReferenceUi.workspaceText(c,"—",14,ReferenceUi.inkPrimary(),true));
    value.setPadding(0,0,0,dp(12));
    card.addView(value);
    return value;
  }

  Button action(String label,boolean primary,Runnable action){
    Button button=DesignUi.button(getContext(),label,primary,action);
    ReferenceUi.stylePill(button,primary,false);
    LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
    lp.topMargin=dp(8);
    card.addView(button,lp);
    return button;
  }

  private int dp(int value){return ReferenceUi.dp(getContext(),value);}
}
