package local.pocketchat;

import android.content.Context;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Four compact readings, stacked in pairs when larger type needs more space. */
final class WorkbenchMetrics extends LinearLayout {
  private final TextView[] values=new TextView[4];

  WorkbenchMetrics(Context context){this(context,"运行中","核验线路","指纹防护");}

  WorkbenchMetrics(Context context,String first,String second,String third){
    super(context);
    setBackground(new ReferenceUi.CardSurfaceDrawable(context,18));
    int pad=ReferenceUi.dp(context,6);
    setPadding(pad,pad,pad,pad);
    String[] labels={first,second,third,"Rust 内核"};
    for(int index=0;index<4;index+=2){
      LinearLayout pair=DesignUi.row(context);
      addView(pair,new LayoutParams(0,-2,1));
      for(int i=index;i<index+2;i++){
        LinearLayout cell=DesignUi.column(context);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        cell.setPadding(0,pad,0,pad);
        TextView label=ReferenceUi.workspaceText(context,labels[i],11,ReferenceUi.secondaryInk(),false);
        cell.addView(label);
        TextView value=ReferenceUi.tabular(ReferenceUi.workspaceText(context,"—",16,ReferenceUi.inkPrimary(),true));
        value.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
        value.setPadding(0,ReferenceUi.dp(context,3),0,0);
        values[i]=value;
        cell.addView(value);
        pair.addView(cell,new LayoutParams(0,-2,1));
      }
    }
  }

  @Override protected void onMeasure(int width,int height){
    int minimum=ReferenceUi.dp(getContext(),Math.round(270*getResources().getConfiguration().fontScale));
    boolean stack=MeasureSpec.getSize(width)<minimum;
    if(stack!=(getOrientation()==VERTICAL)){
      setOrientation(stack?VERTICAL:HORIZONTAL);
      for(int i=0;i<getChildCount();i++){
        LayoutParams lp=(LayoutParams)getChildAt(i).getLayoutParams();
        lp.width=stack?LayoutParams.MATCH_PARENT:0;
        lp.weight=stack?0f:1f;
      }
    }
    super.onMeasure(width,height);
  }

  void update(String first,String second,String third){
    WindowHomeActivity.setText(values[0],first);
    WindowHomeActivity.setText(values[1],second);
    WindowHomeActivity.setText(values[2],third);
    boolean nativeActive=PocketRustCore.isNativeActive();
    WindowHomeActivity.setText(values[3],nativeActive?"已激活":"回退");
    tint(0,ReferenceUi.brandBlue());
    tint(3,nativeActive?ReferenceUi.greenInk():ReferenceUi.amberInk());
  }

  private void tint(int index,int color){
    if(values[index].getCurrentTextColor()!=color)values[index].setTextColor(color);
  }
}
