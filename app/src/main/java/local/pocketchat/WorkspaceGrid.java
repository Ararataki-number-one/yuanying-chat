package local.pocketchat;

import android.content.Context;
import android.view.View;
import android.widget.LinearLayout;

/** Reflow existing card views on rotation, preserving listeners, order and focus. */
final class WorkspaceGrid extends LinearLayout {
  private final int gapX,gapY;
  private int columns,cellWidth;

  WorkspaceGrid(Context context){this(context,14,10);}

  WorkspaceGrid(Context context,int horizontalGapDp,int verticalGapDp){
    super(context);
    setOrientation(VERTICAL);
    setClipChildren(false);
    gapX=Ui.dp(context,horizontalGapDp);
    gapY=Ui.dp(context,verticalGapDp);
  }

  @Override protected void onMeasure(int widthSpec,int heightSpec){
    columns=ThemedActivity.isTabletWide(getContext())?2:1;
    int width=MeasureSpec.getSize(widthSpec);
    cellWidth=Math.max(0,width-getPaddingLeft()-getPaddingRight()-(columns-1)*gapX)/columns;
    int height=0,rowHeight=0,count=0;
    for(int i=0;i<getChildCount();i++){
      View child=getChildAt(i);
      if(child.getVisibility()==GONE)continue;
      LayoutParams p=(LayoutParams)child.getLayoutParams();
      int inner=Math.max(0,cellWidth-p.leftMargin-p.rightMargin);
      child.measure(MeasureSpec.makeMeasureSpec(inner,MeasureSpec.EXACTLY),
          p.height<0?MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED)
                    :MeasureSpec.makeMeasureSpec(p.height,MeasureSpec.EXACTLY));
      if(count%columns==0&&count>0){height+=rowHeight+gapY;rowHeight=0;}
      rowHeight=Math.max(rowHeight,p.topMargin+child.getMeasuredHeight()+p.bottomMargin);
      count++;
    }
    int desired=getPaddingTop()+height+rowHeight+getPaddingBottom();
    setMeasuredDimension(width,resolveSize(Math.max(getSuggestedMinimumHeight(),desired),heightSpec));
  }

  @Override protected void onLayout(boolean changed,int left,int top,int right,int bottom){
    int y=getPaddingTop(),rowHeight=0,count=0;
    for(int i=0;i<getChildCount();i++){
      View child=getChildAt(i);
      if(child.getVisibility()==GONE)continue;
      LayoutParams p=(LayoutParams)child.getLayoutParams();
      int col=count%columns;
      if(col==0&&count>0){y+=rowHeight+gapY;rowHeight=0;}
      if(getLayoutDirection()==LAYOUT_DIRECTION_RTL)col=columns-1-col;
      int x=getPaddingLeft()+col*(cellWidth+gapX)+p.leftMargin;
      child.layout(x,y+p.topMargin,x+child.getMeasuredWidth(),y+p.topMargin+child.getMeasuredHeight());
      rowHeight=Math.max(rowHeight,p.topMargin+child.getMeasuredHeight()+p.bottomMargin);
      count++;
    }
  }
}
