package local.pocketchat;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Two compact rows, with fixed palette samples even when the containing sheet changes theme. */
final class AppearancePicker extends LinearLayout {
  private final LinearLayout[] choices=new LinearLayout[AppAppearance.MODES.length];
  private final TextView[] names=new TextView[choices.length];

  AppearancePicker(Context activity){this(activity,null);}

  AppearancePicker(Context activity,Runnable afterSelection){
    super(activity);
    setOrientation(VERTICAL);
    int gap=Ui.dp(activity,8),size=Ui.dp(activity,24);
    for(int i=0;i<choices.length;i++){
      if(i%2==0){
        LayoutParams row=new LayoutParams(-1,-2);
        if(i!=0)row.topMargin=gap;
        addView(DesignUi.row(activity),row);
      }
      LinearLayout item=choices[i]=DesignUi.row(activity);
      item.setGravity(Gravity.CENTER_VERTICAL);
      item.setMinimumHeight(Ui.dp(activity,50));
      item.setPadding(gap,gap,gap,gap);
      item.addView(new Sample(activity,i),new LayoutParams(size,size));
      TextView name=names[i]=ReferenceUi.workspaceText(activity,AppAppearance.LABELS[i],12,ReferenceUi.inkPrimary(),true);
      LayoutParams copy=new LayoutParams(0,-2,1);
      copy.setMarginStart(Ui.dp(activity,6));
      item.addView(name,copy);
      item.setFocusable(true);
      item.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
      String key=AppAppearance.MODES[i];
      item.setOnClickListener(v->{
        ReferenceUi.hapticTick(v);
        AppAppearance.choose(activity,key);
        if(afterSelection!=null)afterSelection.run();
      });
      ReferenceUi.attachPressScale(item,.97f);
      LayoutParams cell=new LayoutParams(0,-2,1);
      if(i%2!=0)cell.setMarginStart(gap);
      ((LinearLayout)getChildAt(i/2)).addView(item,cell);
    }
    sync();
  }

  void sync(){
    for(int i=0;i<choices.length;i++){
      boolean selected=AppAppearance.MODES[i].equals(AppAppearance.mode());
      LinearLayout choice=choices[i];
      choice.setSelected(selected);
      choice.setContentDescription(AppAppearance.LABELS[i]+(selected?"，当前已选":""));
      choice.setBackground(DesignUi.surface(getContext(),selected?ReferenceUi.BLUE_SOFT:DesignUi.FIELD,
          15,selected?ReferenceUi.brandAccent():DesignUi.LINE));
      names[i].setTextColor(selected?ReferenceUi.brandBlue():ReferenceUi.inkPrimary());
    }
  }

  private static final class Sample extends View {
    private final int paper,ink,accent;
    private final Paint brush=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF disc=new RectF();

    Sample(Context c){this(c,0);}
    Sample(Context c,int index){
      super(c);
      int palette=AppearanceColors.palette(AppAppearance.MODES[index],false);
      paper=AppearanceColors.color(0xffffffff,palette);
      ink=AppearanceColors.color(0xff172033,palette);
      accent=index==0?AppearanceColors.color(0xfff4f7fb,AppearanceColors.NIGHT)
          :AppearanceColors.color(0xff2468f2,palette);
      setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
    @Override protected void onDraw(Canvas canvas){
      float d=Math.min(getWidth(),getHeight());
      disc.set(1,1,d-1,d-1);
      brush.setStyle(Paint.Style.FILL);
      brush.setColor(paper);
      canvas.drawOval(disc,brush);
      brush.setColor(accent);
      canvas.drawArc(disc,-45,180,true,brush);
      brush.setColor(ink);
      canvas.drawCircle(d*.36f,d*.36f,d*.11f,brush);
      brush.setColor(0x40787880);
      brush.setStrokeWidth(2f);
      brush.setStyle(Paint.Style.STROKE);
      canvas.drawOval(disc,brush);
    }
  }
}
