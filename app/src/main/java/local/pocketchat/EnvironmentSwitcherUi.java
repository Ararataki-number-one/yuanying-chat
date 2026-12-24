package local.pocketchat;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.*;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.util.*;
import org.json.*;

/** Fast navigation reorders the owned activity; it never reloads or replaces its document. */
final class EnvironmentSwitcherUi {
  static Set<Integer> live(Activity activity){
    Set<Integer> ids=new HashSet<>();try{ActivityManager manager=activity.getSystemService(ActivityManager.class);List<ActivityManager.RunningAppProcessInfo> rows=manager==null?null:manager.getRunningAppProcesses();if(rows!=null)for(ActivityManager.RunningAppProcessInfo row:rows)ids.add(row.pid);}catch(RuntimeException unavailable){}return ids;
  }
  static void show(Activity activity){
    if(activity.isFinishing()||activity.isDestroyed())return;
    ReferenceUi.Modal panel=new ReferenceUi.Modal(activity,"快速切换环境").asSheet();

    // Put the editable focus state on the whole search field.
    LinearLayout searchRow=DesignUi.row(activity);
    searchRow.setGravity(Gravity.CENTER_VERTICAL);
    searchRow.setAddStatesFromChildren(true);
    searchRow.setBackground(new ReferenceUi.FieldWell(activity));
    searchRow.setPadding(DesignUi.dp(activity,12),0,DesignUi.dp(activity,6),0);
    searchRow.setMinimumHeight(DesignUi.dp(activity,48));
    ImageView lens=new ImageView(activity);
    lens.setImageDrawable(new Ui.Icon("search",ReferenceUi.secondaryInk()));
    lens.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    LinearLayout.LayoutParams lpLens=new LinearLayout.LayoutParams(DesignUi.dp(activity,16),DesignUi.dp(activity,16));
    lpLens.setMarginEnd(DesignUi.dp(activity,8));
    searchRow.addView(lens,lpLens);
    EditText search=new EditText(activity);
    NativeControls.prepare(search,true);
    search.setHint("搜索名称、分组、备注或编号");
    search.setContentDescription("搜索要切换的环境");
    search.setSingleLine(true);
    search.setBackground(null);
    search.setTextSize(14.5f);
    search.setTextColor(ReferenceUi.inkPrimary());
    search.setHintTextColor(ReferenceUi.secondaryInk());
    search.setPadding(0,DesignUi.dp(activity,10),0,DesignUi.dp(activity,10));
    search.setMinHeight(DesignUi.dp(activity,48));
    searchRow.addView(search,new LinearLayout.LayoutParams(0,-2,1));
    Runnable clearSearch=()->{ReferenceUi.hapticTick(search);search.setText("");};
    Button clearBtn=ReferenceUi.iconButton(activity,"close","清除搜索框",clearSearch);
    clearBtn.setMinimumWidth(0);clearBtn.setMinimumHeight(0);
    clearBtn.setVisibility(View.GONE);
    searchRow.addView(clearBtn,new LinearLayout.LayoutParams(DesignUi.dp(activity,48),DesignUi.dp(activity,48)));
    panel.body.addView(searchRow,new LinearLayout.LayoutParams(-1,-2));

    TextView message=ReferenceUi.tabular(ReferenceUi.crisp(ReferenceUi.workspaceText(activity,"",12,ReferenceUi.secondaryInk(),true)));
    message.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
    message.setLetterSpacing(0.03f);
    message.setPadding(DesignUi.dp(activity,4),DesignUi.dp(activity,12),DesignUi.dp(activity,4),DesignUi.dp(activity,6));
    message.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
    panel.body.addView(message,new LinearLayout.LayoutParams(-1,-2));

    LinearLayout list=DesignUi.column(activity);
    panel.body.addView(list,new LinearLayout.LayoutParams(-1,-2));
    if(!(activity instanceof WindowHomeActivity)){
      LinearLayout manageCard=ReferenceUi.modalActionCard(activity);
      ReferenceUi.modalRowAction(manageCard,"window","管理或新建环境",false,()->{
        panel.dismiss();
        activity.startActivity(new Intent(activity,WindowHomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
      });
      LinearLayout.LayoutParams mlp=new LinearLayout.LayoutParams(-1,-2);
      mlp.topMargin=DesignUi.dp(activity,10);
      panel.body.addView(manageCard,mlp);
    }
    ReferenceUi.modalFooterNote(panel.body,"切换后使用所选环境的网页与线路设置。");

    Runnable render=()->{
      list.removeAllViews();
      String q=search.getText().toString();
      clearBtn.setVisibility(q.isEmpty()?View.GONE:View.VISIBLE);
      JSONArray source=ProfileCatalog.get(activity).list();
      int eligibleTotal=0;
      List<JSONObject> rows=new ArrayList<>();
      for(int i=0;i<source.length();i++){
        JSONObject row=source.optJSONObject(i);
        if(!EnvironmentWorkspacePolicy.eligible(row))continue;
        eligibleTotal++;
        if(EnvironmentWorkspacePolicy.matches(row,q))rows.add(row);
      }
      boolean showSearch=eligibleTotal>=4||!q.isEmpty();
      searchRow.setVisibility(showSearch?View.VISIBLE:View.GONE);
      message.setPadding(DesignUi.dp(activity,4),DesignUi.dp(activity,showSearch?12:2),DesignUi.dp(activity,4),DesignUi.dp(activity,6));
      rows.sort((left,right)->{int recent=Long.compare(right.optLong("opened"),left.optLong("opened"));return recent!=0?recent:Integer.compare(left.optInt("slot"),right.optInt("slot"));});
      message.setText(activity.getString(q.isEmpty()?R.string.environments_recent:R.string.environments_found,rows.size()));
      if(rows.isEmpty()){
        LinearLayout empty=ReferenceUi.modalEmpty(activity,"search","没有匹配的环境","可按名称、分组、备注或编号重新筛选。");
        if(!q.isEmpty()){
          Button clearAction=DesignUi.button(activity,"清空搜索",false,clearSearch);
          ReferenceUi.stylePill(clearAction,false,false);
          LinearLayout.LayoutParams clearParams=new LinearLayout.LayoutParams(-2,-2);
          clearParams.topMargin=DesignUi.dp(activity,12);
          empty.addView(clearAction,clearParams);
        }
        list.addView(empty,new LinearLayout.LayoutParams(-1,-2));
        return;
      }
      Set<Integer> running=live(activity);long now=System.currentTimeMillis();
      List<BrowserHomePresets.CustomSite> customHomes=BrowserPreferences.customHomeSites(activity);
      LinearLayout card=ReferenceUi.modalGroup(activity);
      boolean prevCurrent=false;
      for(int i=0;i<rows.size();i++){
        JSONObject row=rows.get(i);
        int slot=row.optInt("slot");
        String group=row.optString("group").trim();
        String homeLabel=BrowserHomePresets.label(BrowserPreferences.home(Profiles.context(activity,slot)),customHomes);
        String modeLabel=row.optBoolean("desktopSite")?"电脑版":"手机版";
        boolean isRunning=EnvironmentPresentation.active(row,running);
        String task=EnvironmentWorkspacePolicy.task(row,running,now);
        StringBuilder detailBuf=new StringBuilder(homeLabel).append(" · ").append(modeLabel);
        if(!group.isEmpty())detailBuf.append(" · ").append(group);
        if(!isRunning&&!task.isEmpty())detailBuf.append(" · ").append(task);
        String detail=detailBuf.toString();
        boolean current=(activity instanceof MainActivity||activity instanceof BrowserActivity)&&Profiles.slot(activity)==slot;
        if(i>0&&!current&&!prevCurrent)card.addView(ReferenceUi.modalDivider(activity,64));
        prevCurrent=current;
        String slotCode=String.format(Locale.ROOT,"%02d",slot+1);
        String name=row.optString("name");

        LinearLayout item=DesignUi.row(activity);
        item.setGravity(Gravity.CENTER_VERTICAL);
        item.setPadding(DesignUi.dp(activity,14),DesignUi.dp(activity,11),DesignUi.dp(activity,14),DesignUi.dp(activity,11));
        item.setMinimumHeight(DesignUi.dp(activity,60));
        item.setSelected(current);
        item.setClickable(true);item.setFocusable(true);
        item.setContentDescription("切换到 "+name+"，"+detail+(isRunning?"，运行中":""));
        item.setAccessibilityDelegate(new View.AccessibilityDelegate(){
          @Override public void onInitializeAccessibilityNodeInfo(View host,android.view.accessibility.AccessibilityNodeInfo info){
            super.onInitializeAccessibilityNodeInfo(host,info);
            info.setClassName(Button.class.getName());
          }
        });
        Drawable baseBg=current
          ?new ReferenceUi.AdaptiveSurface(activity,0,0x100067d8,0x1c6da4ff)
          :new ColorDrawable(Color.TRANSPARENT);
        item.setBackground(new RippleDrawable(ColorStateList.valueOf(AppAppearance.dark()?0x1cffffff:0x10111827),baseBg,new ColorDrawable(Color.WHITE)));

        EnvironmentWorkspaceStyle.Emblem emblem=new EnvironmentWorkspaceStyle.Emblem(activity,false);
        emblem.bind(slot);
        LinearLayout.LayoutParams embLp=new LinearLayout.LayoutParams(DesignUi.dp(activity,38),DesignUi.dp(activity,38));
        embLp.setMarginEnd(DesignUi.dp(activity,12));
        item.addView(emblem,embLp);

        LinearLayout copy=DesignUi.column(activity);
        LinearLayout titleLine=DesignUi.row(activity);
        titleLine.setGravity(Gravity.CENTER_VERTICAL);
        TextView codeView=ReferenceUi.mono(ReferenceUi.crisp(ReferenceUi.workspaceText(activity,slotCode,12,current?ReferenceUi.brandBlue():ReferenceUi.secondaryInk(),true)));
        codeView.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,11.5f);
        LinearLayout.LayoutParams codeLp=new LinearLayout.LayoutParams(-2,-2);codeLp.setMarginEnd(DesignUi.dp(activity,7));
        titleLine.addView(codeView,codeLp);

        TextView nameView=ReferenceUi.crisp(ReferenceUi.workspaceText(activity,name,15,current?ReferenceUi.brandBlue():ReferenceUi.inkPrimary(),true));
        nameView.setTypeface(current?ReferenceUi.TYPE_SEMIBOLD:ReferenceUi.TYPE_MEDIUM);
        nameView.setSingleLine(true);nameView.setEllipsize(TextUtils.TruncateAt.END);
        titleLine.addView(nameView,new LinearLayout.LayoutParams(0,-2,1));

        if(row.optBoolean("favorite")){
          ImageView star=new ImageView(activity);
          Ui.Icon starIcon=new Ui.Icon("star",ReferenceUi.amberAccent());
          starIcon.solid=true;
          star.setImageDrawable(starIcon);
          star.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
          LinearLayout.LayoutParams stLp=new LinearLayout.LayoutParams(DesignUi.dp(activity,12),DesignUi.dp(activity,12));
          stLp.setMarginStart(DesignUi.dp(activity,5));
          titleLine.addView(star,stLp);
        }
        if(current){
          TextView curTag=ReferenceUi.microTag(activity,"当前",1);
          LinearLayout.LayoutParams tagLp=new LinearLayout.LayoutParams(-2,-2);tagLp.setMarginStart(DesignUi.dp(activity,6));
          titleLine.addView(curTag,tagLp);
        }else if(isRunning){
          TextView runBadge=ReferenceUi.crisp(ReferenceUi.workspaceText(activity,"运行中",ReferenceUi.STATUS_SIZE,ReferenceUi.greenInk(),true));
          runBadge.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
          runBadge.setPadding(DesignUi.dp(activity,6),DesignUi.dp(activity,2),DesignUi.dp(activity,6),DesignUi.dp(activity,2));
          runBadge.setCompoundDrawablePadding(DesignUi.dp(activity,4));
          runBadge.setCompoundDrawables(new ReferenceSurfaces.HaloDotDrawable(activity,ReferenceUi.greenInk()),null,null,null);
          runBadge.setBackground(new ReferenceSurfaces.AdaptiveSurface(activity,9,0x180f7344,0x2834d38b));
          LinearLayout.LayoutParams runLp=new LinearLayout.LayoutParams(-2,-2);runLp.setMarginStart(DesignUi.dp(activity,6));
          titleLine.addView(runBadge,runLp);
        }
        copy.addView(titleLine,new LinearLayout.LayoutParams(-1,-2));

        TextView detailView=ReferenceUi.tabular(ReferenceUi.crisp(ReferenceUi.workspaceText(activity,detail,12,ReferenceUi.secondaryInk(),false)));
        detailView.setSingleLine(true);detailView.setEllipsize(TextUtils.TruncateAt.END);
        detailView.setPadding(0,DesignUi.dp(activity,4),0,0);
        copy.addView(detailView,new LinearLayout.LayoutParams(-1,-2));
        item.addView(copy,new LinearLayout.LayoutParams(0,-2,1));

        ImageView trail=new ImageView(activity);
        trail.setImageDrawable(new Ui.Icon(current?"check":"chevron-right",current?ReferenceUi.brandBlue():ReferenceUi.chevronInk()));
        trail.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        int tsz=DesignUi.dp(activity,current?16:14);
        LinearLayout.LayoutParams trLp=new LinearLayout.LayoutParams(tsz,tsz);trLp.setMarginStart(DesignUi.dp(activity,8));
        item.addView(trail,trLp);

        ReferenceUi.attachPressScale(item,0.988f);
        item.setOnClickListener(v->{
          ReferenceUi.hapticClick(card);
          if(current||open(activity,row,"chat",true))panel.dismiss();
          else message.setText("环境已变化或当前系统不支持，请关闭后重新选择。");
        });
        card.addView(item,new LinearLayout.LayoutParams(-1,-2));
      }
      list.addView(card,new LinearLayout.LayoutParams(-1,-2));
    };
    search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){render.run();}public void afterTextChanged(Editable value){}});
    render.run();panel.show();ReferenceUi.staggerReveal(list,18,120);
  }
  // The environment-workspace host suite exercises opening legacy API 26 catalogs.
  @SuppressWarnings("ObsoleteSdkInt")
  static boolean open(Activity activity,JSONObject expected,String action,boolean overview){
    if(activity.isFinishing()||activity.isDestroyed()||!EnvironmentWorkspacePolicy.eligible(expected))return false;
    int slot=expected.optInt("slot",-1);if(slot<0||slot>=Profiles.MAX||slot>0&&Build.VERSION.SDK_INT<28)return false;
    ProfileCatalog catalog=ProfileCatalog.get(activity);if(!EnvironmentWorkspacePolicy.sameIdentity(expected,catalog.item(slot)))return false;
    // A toolbar/tab jump only focuses the window. Explicit row actions open the route editor.
    boolean networkPage="networkPage".equals(action);
    // The receiving profile process reads its own engine binding.
    Intent target=overview&&"chat".equals(action)?EnvironmentOverviewUi.opening(activity,slot):overview&&"overview".equals(action)?EnvironmentOverviewUi.detailsOpening(activity,slot):new Intent(activity,Profiles.activity(slot)).putExtra("openWindowAction",networkPage?"network":action)
      .putExtra("openNetworkEditor","network".equals(action))
      .putExtra("returnToEnvironmentList","edit".equals(action)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
    // The catalog row may have changed while preparing the overview intent.
    if(!EnvironmentWorkspacePolicy.sameIdentity(expected,catalog.item(slot)))return false;
    catalog.opened(slot);activity.startActivity(target);return true;
  }
}
