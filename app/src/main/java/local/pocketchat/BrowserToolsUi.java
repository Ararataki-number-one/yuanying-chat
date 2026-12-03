package local.pocketchat;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

/** Page actions share a native sheet with Horology icon wells and baseline-locked two-line typography. */
final class BrowserToolsUi {
  final Activity activity;
  final ReferenceUi.Modal panel;
  final ActionGrid navigation,tools;
  private Tile backTile,forwardTile,reloadTile;

  private static final class Tile {
    final LinearLayout view;
    final ImageView iconView;
    final TextView titleView;
    String glyph;
    Tile(LinearLayout view,ImageView iconView,TextView titleView,String glyph){
      this.view=view;this.iconView=iconView;this.titleView=titleView;this.glyph=glyph;
    }
  }

  BrowserToolsUi(Activity activity,String description){
    this.activity=activity;panel=new ReferenceUi.Modal(activity,"网页工具").asSheet();
    if(description!=null&&!description.isEmpty()){
      TextView caption=ReferenceUi.crisp(ReferenceUi.workspaceText(activity,description,ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false));
      caption.setMaxLines(2);caption.setPadding(ReferenceUi.dp(activity,2),0,ReferenceUi.dp(activity,2),ReferenceUi.dp(activity,10));
      panel.body.addView(caption,new LinearLayout.LayoutParams(-1,-2));
    }
    navigation=new ActionGrid(activity,3,68,ReferenceUi.dp(activity,8));
    tools=new ActionGrid(activity,4,74,ReferenceUi.dp(activity,8));
    navigation.setPadding(0,0,0,ReferenceUi.dp(activity,10));
    panel.body.addView(navigation,new LinearLayout.LayoutParams(-1,-2));
    View sep=ReferenceUi.modalDivider(activity,0);
    LinearLayout.LayoutParams sepLp=(LinearLayout.LayoutParams)sep.getLayoutParams();
    sepLp.setMarginStart(0);sepLp.setMarginEnd(0);sepLp.bottomMargin=ReferenceUi.dp(activity,10);
    panel.body.addView(sep,sepLp);
    panel.body.addView(tools,new LinearLayout.LayoutParams(-1,-2));
  }

  void navigation(boolean canBack,Runnable back,boolean canForward,Runnable forward,boolean loading,Runnable reload){
    backTile=addTile(navigation,"back","后退","",canBack,true,false,back);
    forwardTile=addTile(navigation,"chevron-right","前进","",canForward,true,false,forward);
    reloadTile=addTile(navigation,loading?"close":"refresh",loading?"停止加载":"刷新网页","",true,true,false,reload);
    navigationState(canBack,canForward,loading);
  }
  void navigationState(boolean canBack,boolean canForward,boolean loading){
    if(backTile==null)return;
    backTile.view.setEnabled(canBack);backTile.view.setAlpha(canBack?1f:.48f);
    forwardTile.view.setEnabled(canForward);forwardTile.view.setAlpha(canForward?1f:.48f);
    String label=loading?"停止加载":"刷新网页";
    if(!label.contentEquals(reloadTile.titleView.getText())){
      reloadTile.titleView.setText(label);
      reloadTile.view.setContentDescription(label);
    }
    String glyph=loading?"close":"refresh";
    if(!glyph.equals(reloadTile.glyph)){
      reloadTile.glyph=glyph;
      reloadTile.iconView.setImageDrawable(new ReferenceUi.IconTileDrawable(activity,glyph,28,false,false));
    }
  }

  View action(String glyph,String label,Runnable run){return action(glyph,label,"",false,run);}
  View action(String glyph,String label,String sub,boolean active,Runnable run){
    return addTile(tools,glyph,label,sub,true,false,active,run).view;
  }

  private Tile addTile(ActionGrid parent,String glyph,String label,String sub,boolean enabled,boolean navStyle,boolean active,Runnable run){
    int dp=ReferenceUi.dp(activity,1);
    LinearLayout tile=DesignUi.column(activity);
    // Top-aligned gravity keeps icon wells on one identical horizontal baseline across 1-line & 2-line tiles.
    tile.setGravity(Gravity.TOP|Gravity.CENTER_HORIZONTAL);
    tile.setMinimumWidth(dp*48);
    tile.setMinimumHeight(dp*(navStyle?68:82));
    tile.setPadding(dp*4,dp*(navStyle?10:11),dp*4,dp*9);
    ReferenceUi.AdaptiveSurface face=active
        ?new ReferenceUi.AdaptiveSurface(activity,15,0xffeef4ff,0xff1b273c,0x2e0067d8,0x446da4ff)
        :navStyle
            ?new ReferenceUi.AdaptiveSurface(activity,15,0xffffffff,0xff1b1e26,0x1a111827,0x1effffff)
            :new ReferenceUi.AdaptiveSurface(activity,15,0xffffffff,0xff1b1e26,0x1a111827,0x1effffff);
    tile.setBackground(new RippleDrawable(
        ColorStateList.valueOf(ReferenceUi.tone(0x140067d8,0x246da4ff)),
        face,new ReferenceUi.AdaptiveSurface(activity,15,Color.WHITE,Color.WHITE)));

    int iconDp=navStyle?28:32;
    ImageView icon=new ImageView(activity);
    icon.setImageDrawable(new ReferenceUi.IconTileDrawable(activity,glyph,iconDp,false,active));
    icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    tile.addView(icon,new LinearLayout.LayoutParams(dp*iconDp,dp*iconDp));

    TextView title=ReferenceUi.crisp(ReferenceUi.workspaceText(activity,label,navStyle?12:11,active?ReferenceUi.brandBlue():ReferenceUi.inkPrimary(),active));
    title.setTypeface(active?ReferenceUi.TYPE_SEMIBOLD:ReferenceUi.TYPE_MEDIUM);
    title.setGravity(Gravity.CENTER);
    title.setMaxLines(1);title.setEllipsize(TextUtils.TruncateAt.END);
    title.setPadding(0,dp*6,0,0);
    tile.addView(title,new LinearLayout.LayoutParams(-1,-2));

    if(sub!=null&&!sub.isEmpty()){
      TextView status=ReferenceUi.crisp(ReferenceUi.workspaceText(activity,sub,10,active?ReferenceUi.brandBlue():ReferenceUi.secondaryInk(),false));
      status.setTypeface(ReferenceUi.TYPE_REGULAR);
      if(active)status.setAlpha(0.84f);
      status.setGravity(Gravity.CENTER);
      status.setMaxLines(1);status.setEllipsize(TextUtils.TruncateAt.END);
      status.setPadding(0,dp*2,0,0);
      tile.addView(status,new LinearLayout.LayoutParams(-1,-2));
    }

    tile.setClickable(true);tile.setFocusable(true);tile.setEnabled(enabled);tile.setSelected(active);
    tile.setContentDescription(sub==null||sub.isEmpty()?label:(label+" · "+sub));
    ReferenceUi.attachPressScale(tile,0.945f);
    tile.setOnClickListener(v->{ReferenceUi.hapticTick(parent);panel.dismiss();if(!activity.isFinishing()&&!activity.isDestroyed())run.run();});
    parent.addView(tile);
    return new Tile(tile,icon,title,glyph);
  }
  void show(){panel.show();ReferenceUi.staggerReveal(tools,22,150);}

  /** Text can grow or wrap; cell height follows native measurement, not a fixed grid. */
  static final class ActionGrid extends ViewGroup {
    final int maximumColumns,minimumWidth,gap;int columns=1;final List<Integer> rowHeights=new ArrayList<>();
    ActionGrid(Context context,int maximumColumns,int minimumWidth){this(context,maximumColumns,minimumWidth,0);}
    ActionGrid(Context context,int maximumColumns,int minimumWidth,int gap){super(context);this.maximumColumns=maximumColumns;this.minimumWidth=minimumWidth;this.gap=gap;setClipChildren(false);setClipToPadding(false);setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);}
    private int dp(int value){return ReferenceUi.dp(getContext(),value);}
    @Override protected void onMeasure(int widthSpec,int heightSpec){
      int width=resolveSize(dp(maximumColumns*minimumWidth),widthSpec),available=Math.max(0,width-getPaddingLeft()-getPaddingRight());
      float font=getResources().getConfiguration().fontScale;
      int minimum=dp(Math.round(minimumWidth*Math.max(1f,Math.min(1.6f,font))));
      columns=Math.min(maximumColumns,Math.max(1,available/Math.max(dp(48),minimum)));
      int cell=Math.max(1,(available-gap*(columns-1))/columns),total=getPaddingTop()+getPaddingBottom();rowHeights.clear();
      for(int start=0;start<getChildCount();start+=columns){
        if(start>0)total+=gap;
        int height=0;
        for(int i=start;i<Math.min(getChildCount(),start+columns);i++){
          View child=getChildAt(i);child.measure(MeasureSpec.makeMeasureSpec(cell,MeasureSpec.EXACTLY),MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED));height=Math.max(height,child.getMeasuredHeight());
        }
        rowHeights.add(height);total+=height;
      }
      setMeasuredDimension(width,resolveSize(total,heightSpec));
    }
    @Override protected void onLayout(boolean changed,int left,int top,int right,int bottom){
      int width=right-left,available=width-getPaddingLeft()-getPaddingRight(),y=getPaddingTop(),index=0;
      int cell=Math.max(1,(available-gap*(columns-1))/columns);
      for(int r=0;r<rowHeights.size();r++){
        if(r>0)y+=gap;
        int height=rowHeights.get(r);
        for(int column=0;column<columns&&index<getChildCount();column++){
          int x=getPaddingLeft()+column*(cell+gap),end=column==columns-1?getPaddingLeft()+available:x+cell;
          if(getLayoutDirection()==View.LAYOUT_DIRECTION_RTL)getChildAt(index++).layout(width-end,y,width-x,y+height);
          else getChildAt(index++).layout(x,y,end,y+height);
        }
        y+=height;
      }
    }
  }
}
