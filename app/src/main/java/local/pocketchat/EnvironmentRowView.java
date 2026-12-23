package local.pocketchat;

import android.content.Context;
import android.graphics.Color;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.Locale;
import java.util.Set;
import org.json.JSONObject;

/** A keyed card. Reuses the same title, badge and actions when the window crosses the grid breakpoint. */
final class EnvironmentRowView {
  private final WindowHomeActivity a;
  final LinearLayout root,card,head,titles,topLine;
  final InlineTitleRow titleRow;
  private boolean grid;
  private final View badgeGap;
  final FrameLayout checkHost;
  final View checkRing;
  final ImageView checkMark;
  final EnvironmentWorkspaceStyle.Emblem emblem;
  final TextView name,meta,badge;
  JSONObject value;
  boolean wasChecked;
  final Button more;
  final EnvironmentPresentation.Binding binding=new EnvironmentPresentation.Binding();

  /** Measures trailing compact badges first so the primary title stays snug when short and ellipsizes cleanly when long. */
  static final class InlineTitleRow extends ViewGroup {
    private final int gapPx;
    InlineTitleRow(Context context){super(context);gapPx=ReferenceUi.dp(context,6);}
    @Override protected void onMeasure(int widthSpec,int heightSpec){
      int availW=MeasureSpec.getSize(widthSpec);
      int modeW=MeasureSpec.getMode(widthSpec);
      int count=getChildCount();
      if(count==0){setMeasuredDimension(0,0);return;}
      int trailingW=0,maxH=0,visibleTrailing=0;
      for(int i=1;i<count;i++){
        View child=getChildAt(i);
        if(child.getVisibility()==GONE)continue;
        measureChild(child,MeasureSpec.makeMeasureSpec(Math.max(0,availW-trailingW),MeasureSpec.AT_MOST),heightSpec);
        trailingW+=child.getMeasuredWidth();
        if(visibleTrailing>0)trailingW+=gapPx;
        visibleTrailing++;
        if(child.getMeasuredHeight()>maxH)maxH=child.getMeasuredHeight();
      }
      View title=getChildAt(0);
      int titleMaxW=modeW==MeasureSpec.UNSPECIFIED?availW:Math.max(0,availW-(visibleTrailing>0?trailingW+gapPx:0));
      measureChild(title,MeasureSpec.makeMeasureSpec(titleMaxW,MeasureSpec.AT_MOST),heightSpec);
      if(title.getMeasuredHeight()>maxH)maxH=title.getMeasuredHeight();
      int totalW=title.getMeasuredWidth()+(visibleTrailing>0?gapPx+trailingW:0);
      setMeasuredDimension(resolveSize(modeW==MeasureSpec.EXACTLY?availW:totalW,widthSpec),resolveSize(maxH,heightSpec));
    }
    @Override protected void onLayout(boolean changed,int l,int t,int r,int b){
      int h=b-t,x=0,count=getChildCount();
      for(int i=0;i<count;i++){
        View child=getChildAt(i);
        if(child.getVisibility()==GONE)continue;
        int cw=child.getMeasuredWidth(),ch=child.getMeasuredHeight();
        int top=(h-ch)/2;
        child.layout(x,top,x+cw,top+ch);
        x+=cw+gapPx;
      }
    }
  }

  EnvironmentRowView(WindowHomeActivity activity){
    this.a=activity;
    root=DesignUi.column(a);
    card=DesignUi.card(a);
    head=DesignUi.row(a);
    badgeGap=new android.widget.Space(a);
    titleRow=new InlineTitleRow(a);
    checkHost=new FrameLayout(a);
    checkRing=new View(a);
    checkMark=new ImageView(a);
    emblem=new EnvironmentWorkspaceStyle.Emblem(a,false);
    name=ReferenceUi.crisp(a.workspaceText("",15,ReferenceUi.inkPrimary(),true));
    meta=ReferenceUi.tabular(a.workspaceText("",12,ReferenceUi.secondaryInk(),false));
    badge=ReferenceUi.crisp(a.workspaceText("",ReferenceUi.STATUS_SIZE,DesignUi.MUTED,true));
    more=ReferenceUi.more(a,()->{ReferenceUi.hapticTick(card);if(value!=null)a.menu(value.optInt("slot"));});

    root.addView(card);
    card.setPadding(a.dp(13),a.dp(11),a.dp(6),a.dp(11));
    card.setClickable(true);card.setFocusable(true);
    ReferenceUi.attachPressScale(card,0.985f);
    card.setOnClickListener(v->{
      ReferenceUi.hapticTick(v);
      if(value==null)return;
      if(a.selecting)a.toggleSelection(value);
      else if(grid)a.workbench.inspect(value);
      else a.openExpected(value,"chat",true);
    });
    card.setOnLongClickListener(v->{ReferenceUi.hapticClick(v);if(value!=null)a.toggleSelection(value);return true;});
    checkHost.setClickable(true);checkHost.setFocusable(true);
    checkHost.setOnClickListener(v->{ReferenceUi.hapticTick(v);if(value!=null)a.toggleSelection(value);});
    FrameLayout checkCircle=new FrameLayout(a);
    checkCircle.addView(checkRing,new FrameLayout.LayoutParams(a.dp(22),a.dp(22),Gravity.CENTER));
    checkMark.setImageDrawable(new Ui.Icon("check",Color.WHITE));
    checkMark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    checkCircle.addView(checkMark,new FrameLayout.LayoutParams(a.dp(13),a.dp(13),Gravity.CENTER));
    checkHost.addView(checkCircle,new FrameLayout.LayoutParams(a.dp(22),a.dp(22),Gravity.CENTER_VERTICAL|Gravity.START));
    head.setGravity(Gravity.CENTER_VERTICAL);
    head.addView(checkHost,new LinearLayout.LayoutParams(a.dp(30),a.dp(42)));
    head.addView(emblem,new LinearLayout.LayoutParams(a.dp(40),a.dp(40)));
    titles=DesignUi.column(a);
    titles.setPadding(a.dp(12),0,a.dp(4),0);
    topLine=DesignUi.row(a);
    topLine.setGravity(Gravity.CENTER_VERTICAL);
    name.setTextSize(TypedValue.COMPLEX_UNIT_SP,15.5f);
    name.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
    name.setLetterSpacing(-0.015f);
    name.setSingleLine(true);name.setEllipsize(TextUtils.TruncateAt.END);
    titleRow.addView(name,new ViewGroup.LayoutParams(-2,-2));
    topLine.addView(titleRow,new LinearLayout.LayoutParams(0,-2,1));
    badge.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
    badge.setSingleLine(true);
    badge.setPadding(a.dp(7),a.dp(2),a.dp(7),a.dp(2));badge.setCompoundDrawablePadding(a.dp(4));badge.setGravity(Gravity.CENTER);
    LinearLayout.LayoutParams badgeLp=new LinearLayout.LayoutParams(-2,-2);badgeLp.setMarginStart(a.dp(6));
    topLine.addView(badge,badgeLp);
    titles.addView(topLine,new LinearLayout.LayoutParams(-1,-2));
    meta.setSingleLine(true);meta.setEllipsize(TextUtils.TruncateAt.END);
    LinearLayout.LayoutParams metaLp=new LinearLayout.LayoutParams(-1,-2);metaLp.topMargin=a.dp(3);
    titles.addView(meta,metaLp);
    head.addView(titles,new LinearLayout.LayoutParams(0,-2,1));
    head.addView(more,new LinearLayout.LayoutParams(a.dp(44),a.dp(44)));
    card.addView(head,new LinearLayout.LayoutParams(-1,-2));
  }

  private void setGrid(boolean useGrid){
    if(grid==useGrid)return;
    grid=useGrid;
    ((ViewGroup)titles.getParent()).removeView(titles);
    ((ViewGroup)badge.getParent()).removeView(badge);
    if(grid){
      titles.setPadding(0,a.dp(6),a.dp(8),a.dp(3));
      head.addView(badge,2,new LinearLayout.LayoutParams(-2,-2));
      head.addView(badgeGap,2,new LinearLayout.LayoutParams(0,0,1));
      card.addView(titles,new LinearLayout.LayoutParams(-1,-2));
    }else{
      head.removeView(badgeGap);
      titles.setPadding(a.dp(12),0,a.dp(4),0);
      LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,-2);
      lp.setMarginStart(a.dp(6));
      topLine.addView(badge,lp);
      head.addView(titles,2,new LinearLayout.LayoutParams(0,-2,1));
    }
  }

  void bind(JSONObject row,Set<Integer> running,long now,int defaultSlot){
    setGrid(ThemedActivity.isTabletWide(a));
    boolean inspecting=grid&&!a.selecting&&a.workbench.isInspected(row);
    int id=row.optInt("slot");
    String homeUrl=BrowserPreferences.home(Profiles.context(a,id));
    String homeLabel=BrowserHomePresets.label(homeUrl,a.cachedCustomHomes);
    String stamp=AppAppearance.paletteId()+"|"+grid+"|"+inspecting+"|"+homeLabel+"|"+EnvironmentPresentation.stamp(row,running,now,defaultSlot,a.selecting,a.selectedIds.contains(id));
    if(!binding.changed(stamp))return;
    boolean active=EnvironmentPresentation.active(row,running),fresh=EnvironmentPresentation.fresh(row,now),problem=!row.optString("problem").isEmpty();
    boolean isChecked=a.selectedIds.contains(id);
    card.setSelected(inspecting||a.selecting&&isChecked);
    card.setBackground(EnvironmentWorkspaceStyle.card(a,active||id==defaultSlot,card.isSelected(),16f));
    checkHost.setVisibility(a.selecting?View.VISIBLE:View.GONE);
    emblem.setVisibility(a.selecting?View.GONE:View.VISIBLE);emblem.bind(id);
    checkRing.setBackground(isChecked
        ?new ReferenceUi.AdaptiveSurface(a,999,ReferenceUi.ACTIVE_CHIP_LIGHT,ReferenceUi.ACTIVE_CHIP_DARK)
        :new ReferenceUi.AdaptiveSurface(a,999,0x00000000,0x00000000,0x44111827,0x48ffffff,Math.max(1,Math.round(ReferenceUi.dpF(a,1.5f)))));
    checkMark.setVisibility(isChecked?View.VISIBLE:View.GONE);
    if(a.selecting&&isChecked&&!wasChecked)ReferenceUi.popCheck(checkMark);
    wasChecked=a.selecting&&isChecked;
    checkHost.setSelected(isChecked);
    checkHost.setContentDescription((isChecked?"已选择环境 ":"选择环境 ")+String.format(Locale.ROOT,"%02d",id+1)+" "+row.optString("name"));
    WindowHomeActivity.setText(name,row.optString("name"));name.setTextColor(ReferenceUi.inkPrimary());
    while(titleRow.getChildCount()>1)titleRow.removeViewAt(1);
    if(row.optBoolean("favorite")){
      ImageView star=new ImageView(a);
      Ui.Icon starIcon=new Ui.Icon("star",ReferenceUi.amberAccent());
      starIcon.solid=true;
      star.setImageDrawable(starIcon);
      star.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      titleRow.addView(star,new ViewGroup.LayoutParams(a.dp(12),a.dp(12)));
    }
    if(id==defaultSlot&&!grid){
      titleRow.addView(ReferenceUi.microTag(a,"默认",2),new ViewGroup.LayoutParams(-2,-2));
    }
    if(!row.optString("draft").isEmpty()&&!grid){
      titleRow.addView(ReferenceUi.microTag(a,"草稿",-1),new ViewGroup.LayoutParams(-2,-2));
    }
    String group=row.optString("group");
    String modeLabel=row.optBoolean("desktopSite")?"电脑版":"手机版";
    String netLabel=WindowHomeActivity.networkStatus(row,active,fresh);
    StringBuilder metaText=new StringBuilder(homeLabel).append(" · ").append(modeLabel);
    if(!group.isEmpty())metaText.append(" · ").append(group);
    if(!netLabel.isEmpty()&&!"暂无网络记录".equals(netLabel)){
      metaText.append(" · ").append(netLabel);
    }else{
      metaText.append(" · 未配置线路");
    }
    WindowHomeActivity.setText(meta,metaText.toString());
    meta.setTextColor(problem?ReferenceUi.redInk():ReferenceUi.secondaryInk());
    String statusText=EnvironmentPresentation.status(row,active,fresh);
    boolean showBadge=!a.selecting&&(active||problem);
    badge.setVisibility(showBadge?View.VISIBLE:View.GONE);
    if(showBadge){
      int color=problem?ReferenceUi.redInk():ReferenceUi.greenInk();
      WindowHomeActivity.setText(badge,statusText);badge.setTextColor(color);
      badge.setCompoundDrawables(new ReferenceSurfaces.HaloDotDrawable(a,color),null,null,null);
      badge.setBackground(new ReferenceSurfaces.AdaptiveSurface(a,9,
          problem?0x18dc2626:0x180f7344,
          problem?0x28ff7a82:0x2834d38b));
    }
    more.setVisibility(a.selecting?View.GONE:View.VISIBLE);more.setContentDescription("更多操作 "+row.optString("name"));
    String metaDesc=String.format(Locale.ROOT,"%02d",id+1)+(group.isEmpty()?"":"，"+group)+(id==defaultSlot?"，默认":"")+"，主页 "+homeLabel+"，"+modeLabel;
    card.setContentDescription((a.selecting?"选择环境：":grid?"查看环境：":"打开环境：")+row.optString("name")+(row.optBoolean("favorite")?"，已收藏":"")+"，"+metaDesc+"，"+netLabel+"，"+statusText);
  }
}
