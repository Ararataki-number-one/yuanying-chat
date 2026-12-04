package local.pocketchat;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.*;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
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
    ReferenceUi.modalFooterNote(panel.body,"切换后使用所选环境的网页与线路设置。");

    Runnable render=()->{
      list.removeAllViews();
      String q=search.getText().toString();
      clearBtn.setVisibility(q.isEmpty()?View.GONE:View.VISIBLE);
      JSONArray source=ProfileCatalog.get(activity).list();List<JSONObject> rows=new ArrayList<>();
      for(int i=0;i<source.length();i++){JSONObject row=source.optJSONObject(i);if(EnvironmentWorkspacePolicy.eligible(row)&&EnvironmentWorkspacePolicy.matches(row,q))rows.add(row);}
      rows.sort((left,right)->{int recent=Long.compare(right.optLong("opened"),left.optLong("opened"));return recent!=0?recent:Integer.compare(left.optInt("slot"),right.optInt("slot"));});
      message.setText((q.isEmpty()?"最近使用优先":"搜索结果")+" · "+rows.size()+" 个环境");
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
      LinearLayout card=ReferenceUi.modalGroup(activity);
      boolean prevCurrent=false;
      for(int i=0;i<rows.size();i++){
        JSONObject row=rows.get(i);
        int slot=row.optInt("slot");String group=row.optString("group");String detail=(group.isEmpty()?"未分组":group)+" · "+EnvironmentWorkspacePolicy.task(row,running,now);
        boolean current=(activity instanceof MainActivity||activity instanceof BrowserActivity)&&Profiles.slot(activity)==slot;
        if(i>0&&!current&&!prevCurrent)card.addView(ReferenceUi.modalDivider(activity,54));
        prevCurrent=current;
        String slotCode=String.format(Locale.ROOT,"%02d",slot+1);
        String name=row.optString("name");
        String tag=current?" · 当前":"";
        String label=slotCode+"  "+name+tag+"\n"+detail;
        SpannableStringBuilder sb=new SpannableStringBuilder(label);
        int slotEnd=slotCode.length();
        int nameStart=slotEnd+2,nameEnd=nameStart+name.length();
        int tagStart=nameEnd,tagEnd=tagStart+tag.length();
        int detailStart=tagEnd+1;
        sb.setSpan(new TypefaceSpan("monospace"),0,slotEnd,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new StyleSpan(Typeface.BOLD),0,slotEnd,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new RelativeSizeSpan(0.86f),0,slotEnd,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new ForegroundColorSpan(current?ReferenceUi.brandBlue():ReferenceUi.secondaryInk()),0,slotEnd,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new StyleSpan(current?Typeface.BOLD:Typeface.NORMAL),nameStart,nameEnd,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new ForegroundColorSpan(current?ReferenceUi.brandBlue():ReferenceUi.inkPrimary()),nameStart,nameEnd,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if(current){
          sb.setSpan(new RelativeSizeSpan(0.84f),tagStart,tagEnd,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
          sb.setSpan(new StyleSpan(Typeface.BOLD),tagStart,tagEnd,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
          sb.setSpan(new ForegroundColorSpan(ReferenceUi.greenInk()),tagStart,tagEnd,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        sb.setSpan(new RelativeSizeSpan(0.82f),detailStart,label.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new ForegroundColorSpan(ReferenceUi.secondaryInk()),detailStart,label.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);

        Button action=ReferenceUi.link(activity,"",()->{
          ReferenceUi.hapticClick(card);
          if(current||open(activity,row,"chat",true))panel.dismiss();
          else message.setText("环境已变化或当前系统不支持，请关闭后重新选择。");
        });
        action.setText(sb);
        action.setSelected(current);
        action.setTextSize(14.5f);
        action.setTypeface(ReferenceUi.TYPE_MEDIUM);
        action.setLineSpacing(DesignUi.dp(activity,3),1f);
        action.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        action.setPadding(DesignUi.dp(activity,14),DesignUi.dp(activity,11),DesignUi.dp(activity,14),DesignUi.dp(activity,11));
        action.setMinHeight(DesignUi.dp(activity,58));action.setMinimumHeight(DesignUi.dp(activity,58));
        action.setContentDescription("切换到 "+name+"，"+detail);
        Drawable baseBg=current
          ?new ReferenceUi.AdaptiveSurface(activity,0,0x100067d8,0x1c6da4ff)
          :new ColorDrawable(Color.TRANSPARENT);
        action.setBackground(new RippleDrawable(ColorStateList.valueOf(AppAppearance.dark()?0x1cffffff:0x10111827),baseBg,new ColorDrawable(Color.WHITE)));
        ReferenceUi.IconTileDrawable lead=new ReferenceUi.IconTileDrawable(activity,"window",28,false,current);
        Ui.Icon trail=new Ui.Icon(current?"check":"chevron-right",current?ReferenceUi.brandBlue():ReferenceUi.chevronInk());
        int tsz=DesignUi.dp(activity,current?16:14);trail.setBounds(0,0,tsz,tsz);
        action.setCompoundDrawables(lead,null,trail,null);
        action.setCompoundDrawablePadding(DesignUi.dp(activity,12));
        ReferenceUi.attachPressScale(action,0.988f);
        card.addView(action,new LinearLayout.LayoutParams(-1,-2));
      }
      list.addView(card,new LinearLayout.LayoutParams(-1,-2));
    };
    search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){render.run();}public void afterTextChanged(Editable value){}});
    render.run();panel.show();
  }
  static boolean open(Activity activity,JSONObject expected,String action,boolean overview){
    if(activity.isFinishing()||activity.isDestroyed()||!EnvironmentWorkspacePolicy.eligible(expected))return false;
    int slot=expected.optInt("slot",-1);if(slot<0||slot>=Profiles.MAX||slot>0&&Build.VERSION.SDK_INT<28)return false;
    ProfileCatalog catalog=ProfileCatalog.get(activity);if(!EnvironmentWorkspacePolicy.sameIdentity(expected,catalog.item(slot)))return false;
    // The receiving profile process reads its own engine binding.
    Intent target=overview&&"chat".equals(action)?EnvironmentOverviewUi.opening(activity,slot):overview&&"overview".equals(action)?EnvironmentOverviewUi.detailsOpening(activity,slot):new Intent(activity,Profiles.activity(slot)).putExtra("openWindowAction",action).putExtra("returnToEnvironmentList","edit".equals(action)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
    // The catalog row may have changed while preparing the overview intent.
    if(!EnvironmentWorkspacePolicy.sameIdentity(expected,catalog.item(slot)))return false;
    catalog.opened(slot);activity.startActivity(target);return true;
  }
}
