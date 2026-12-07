package local.pocketchat;

import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/** Batch grouping, configuration copy, and metadata editing dialogs owned by WindowHomeActivity. */
final class EnvironmentDialogsUi {
  private EnvironmentDialogsUi(){}

  static AlertDialog showBatchGroup(WindowHomeActivity a){
    if(a.selectedIds.isEmpty())return null;
    // Capture the selection when opening the form; later refreshes cannot widen its scope.
    List<EnvironmentSpec.Identity> selection=new ArrayList<>(a.selectedEnvironments.values());ProfileCatalog catalog=ProfileCatalog.get(a);
    String common=catalog.item(selection.get(0).slot).optString("group");boolean mixed=false;
    for(EnvironmentSpec.Identity identity:selection)if(!common.equals(catalog.item(identity.slot).optString("group")))mixed=true;
    LinearLayout box=DesignUi.column(a);box.setPadding(a.dp(20),a.dp(8),a.dp(20),a.dp(12));
    LinearLayout card=ReferenceUi.modalGroup(a);
    EditText group=ReferenceUi.modalInput(card,"目标分组",mixed?"":common,"最多 12 字，留空为未分组");
    group.setFilters(new InputFilter[]{new InputFilter.LengthFilter(12)});
    group.setImeOptions(EditorInfo.IME_ACTION_DONE);
    box.addView(card,new LinearLayout.LayoutParams(-1,-2));
    int hidden=0;for(EnvironmentSpec.Identity identity:selection)if(!a.visibleIds.contains(identity.slot))hidden++;
    ReferenceUi.modalFooterNote(box,"修改已选 "+selection.size()+" 个环境"+(hidden>0?"（含筛选外 "+hidden+" 个）":"")+"。备注和配置草稿保留。");
    List<String> groups=new ArrayList<>();JSONArray rows=catalog.list();
    for(int i=0;i<rows.length();i++){
      JSONObject row=rows.optJSONObject(i);String value=row.optString("group");
      if(row.optBoolean("created")&&!value.isEmpty()&&!groups.contains(value))groups.add(value);
    }
    if(!groups.isEmpty()){
      HorizontalScrollView chipScroll=new HorizontalScrollView(a);chipScroll.setHorizontalScrollBarEnabled(false);
      LinearLayout chips=DesignUi.row(a);chips.setPadding(a.dp(16),0,a.dp(16),a.dp(8));
      int limit=Math.min(groups.size(),5);
      List<Button> chipButtons=new ArrayList<>();
      List<String> chipValues=new ArrayList<>();
      int vInset=a.dp(6);
      Runnable syncChips=()->{
        String active=group.getText().toString().trim();
        for(int j=0;j<chipButtons.size();j++){
          Button b=chipButtons.get(j);String val=chipValues.get(j);
          boolean on=!val.isEmpty()&&val.equals(active);
          b.setSelected(on);
          b.setTextColor(on?ReferenceUi.brandBlue():ReferenceUi.inkPrimary());
          b.setTypeface(on?ReferenceUi.TYPE_SEMIBOLD:ReferenceUi.TYPE_MEDIUM);
          ReferenceUi.crisp(b);
          ReferenceUi.AdaptiveSurface pill=on
              ?new ReferenceUi.AdaptiveSurface(a,7,0xffeef4ff,0xff1b2638,0x280067d8,0x3d6da4ff)
              :new ReferenceUi.AdaptiveSurface(a,7,0xfff6f7f9,0xff232732,0x12111827,0x18ffffff);
          b.setBackground(new RippleDrawable(
              ColorStateList.valueOf(ReferenceUi.tone(0x140067d8,0x246da4ff)),
              new InsetDrawable(pill,0,vInset,0,vInset),
              new InsetDrawable(new ReferenceUi.AdaptiveSurface(a,7,Color.WHITE,Color.WHITE),0,vInset,0,vInset)));
          b.setPadding(a.dp(13),0,a.dp(13),0);
        }
      };
      for(int i=0;i<limit;i++){
        final String value=groups.get(i);
        Button chip=ReferenceUi.link(a,value,()->{ReferenceUi.hapticTick(group);group.setText(value);group.setSelection(value.length());});
        chip.setTextSize(ReferenceUi.ACTION_SIZE);chip.setMinHeight(a.dp(44));chip.setMinimumHeight(a.dp(44));
        chip.setPadding(a.dp(13),a.dp(8),a.dp(13),a.dp(8));
        LinearLayout.LayoutParams cp=new LinearLayout.LayoutParams(-2,-2);if(i>0)cp.setMarginStart(a.dp(6));
        chips.addView(chip,cp);chipButtons.add(chip);chipValues.add(value);
      }
      Button clearChip=ReferenceUi.link(a,"清空分组",()->{ReferenceUi.hapticTick(group);group.setText("");});
      clearChip.setTextSize(ReferenceUi.SECONDARY_SIZE);clearChip.setTextColor(ReferenceUi.secondaryInk());
      clearChip.setMinHeight(a.dp(44));clearChip.setMinimumHeight(a.dp(44));
      clearChip.setPadding(a.dp(10),a.dp(8),a.dp(10),a.dp(8));
      LinearLayout.LayoutParams clearP=new LinearLayout.LayoutParams(-2,-2);clearP.setMarginStart(a.dp(6));
      chips.addView(clearChip,clearP);
      Runnable syncAll=()->{syncChips.run();clearChip.setVisibility(group.getText().toString().trim().isEmpty()?View.GONE:View.VISIBLE);};
      group.addTextChangedListener(new TextWatcher(){
        public void beforeTextChanged(CharSequence s,int st,int c,int f){}
        public void onTextChanged(CharSequence s,int st,int b,int c){syncAll.run();}
        public void afterTextChanged(Editable e){}
      });
      syncAll.run();
      chipScroll.addView(chips);card.addView(chipScroll,new LinearLayout.LayoutParams(-1,-2));
      if(groups.size()>5){
        LinearLayout pickCard=ReferenceUi.modalActionCard(a);
        ReferenceUi.modalRowAction(pickCard,"window","查看全部已有分组（"+groups.size()+"）",false,()->{
          ReferenceUi.Modal picker=new ReferenceUi.Modal(a,"已有分组").asSheet();
          LinearLayout list=ReferenceUi.modalGroup(a);
          String active=group.getText().toString().trim();
          for(String value:groups)ReferenceUi.modalChoice(list,value,"",value.equals(active),()->{group.setText(value);picker.dismiss();});
          picker.body.addView(list,new LinearLayout.LayoutParams(-1,-2));
          picker.show();
        });
        LinearLayout.LayoutParams pp=new LinearLayout.LayoutParams(-1,-2);pp.topMargin=a.dp(10);
        box.addView(pickCard,pp);
      }
    }
    AlertDialog dialog=AppAppearance.dialog(a).setTitle("批量分组").setView(box)
      .setPositiveButton("保存分组",null).setNegativeButton("取消",null).create();
    dialog.show();
    dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
      ReferenceUi.hapticConfirm(v);
      int changed=catalog.group(selection,group.getText().toString());
      dialog.dismiss();a.finishSelectionUpdate(changed,selection.size());
    });
    return dialog;
  }

  static void showCopyEnvironment(WindowHomeActivity a,JSONObject source){
    if(a.preparing)return;
    ProfileCatalog catalog=ProfileCatalog.get(a);
    EnvironmentSpec.Identity expected=WindowHomeActivity.selectionIdentity(source);
    if(expected==null||!expected.equals(WindowHomeActivity.selectionIdentity(catalog.item(expected.slot)))){
      a.showProblem("源环境已变化，请重试");return;
    }
    JSONObject target=WindowHomeActivity.firstEmptySlot(catalog.list());
    if(target==null){a.showProblem("环境已满，请先删除不再使用的环境");return;}
    int destination=target.optInt("slot",-1),generation=target.optInt("generation",-1);

    ReferenceUi.Modal dialog=new ReferenceUi.Modal(a,"复制环境配置");
    LinearLayout card=ReferenceUi.modalGroup(a);
    String label=source.optString("name");
    if(label.length()>20)label=label.substring(0,20);
    EditText name=ReferenceUi.modalInput(card,"新环境名称",label+" 副本","请输入 1–24 字名称",true);
    name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(24)});
    name.setImeOptions(EditorInfo.IME_ACTION_DONE);
    dialog.body.addView(card,new LinearLayout.LayoutParams(-1,-2));
    ReferenceUi.modalFooterNote(dialog.body,"将复制网络线路、DoH 策略、拦截白名单、书签收藏、浏览器首页/缩放与 Chromium 指纹策略，并自动生成全新独立保护种子（不复制登录 Cookie、密码本与浏览历史）。");
    TextView copyErr=ReferenceUi.modalErrorBanner(dialog.body);
    dialog.buttons("取消",dialog::dismiss,"创建副本",()->{
      String title=name.getText().toString().trim();
      if(title.isEmpty()){ReferenceUi.fieldError(name,copyErr,"请输入 1–24 字的新环境名称。");dialog.resize();return;}
      if(a.preparing)return;
      ReferenceUi.hapticConfirm(dialog.root);
      a.preparing=true;
      dialog.dismiss();
      a.createButton.setEnabled(false);
      a.preparation.setVisibility(View.VISIBLE);
      new Thread(()->{
        String error="";
        try{
          Profiles.copyConfiguration(Profiles.context(a,expected.slot),destination,generation,expected,title);
        }catch(Exception failure){
          error=failure.getMessage()==null?"复制未完成，请重试":failure.getMessage();
        }
        String issue=error;
        a.handler.post(()->{
          a.preparing=false;
          if(a.isFinishing()||a.isDestroyed())return;
          a.createButton.setEnabled(true);
          a.preparation.setVisibility(View.GONE);
          a.refresh();
          if(!issue.isEmpty())a.showProblem(issue);
        });
      },"environment-copy").start();
    });
    dialog.show();
  }

  static void showMetadata(WindowHomeActivity a,JSONObject row){
    EnvironmentSpec.Identity expected=WindowHomeActivity.selectionIdentity(row);
    if(expected==null){a.showProblem("环境已变化，请刷新后重新选择");return;}
    ReferenceUi.Modal dialog=new ReferenceUi.Modal(a,"分组与备注 · "+row.optString("name"));
    LinearLayout card=ReferenceUi.modalGroup(a);
    EditText group=ReferenceUi.modalInput(card,"分组",row.optString("group"),"留空为未分组");
    EditText notes=ReferenceUi.modalInput(card,"备注",row.optString("notes"),"环境用途说明");
    group.setFilters(new InputFilter[]{new InputFilter.LengthFilter(12)});
    notes.setFilters(new InputFilter[]{new InputFilter.LengthFilter(120)});
    notes.setSingleLine(false);notes.setMinLines(2);notes.setMaxLines(4);notes.setGravity(Gravity.TOP|Gravity.START);
    dialog.body.addView(card,new LinearLayout.LayoutParams(-1,-2));
    TextView metaErr=ReferenceUi.modalErrorBanner(dialog.body);
    Runnable close=()->{
      boolean dirty=!group.getText().toString().equals(row.optString("group"))||!notes.getText().toString().equals(row.optString("notes"));
      if(!dirty){dialog.dismiss();return;}
      ReferenceUi.Modal confirm=new ReferenceUi.Modal(a,"保留正在填写的内容？").hideClose();
      confirm.body.addView(ReferenceUi.modalWarning(a,"file","当前修改尚未保存","继续编辑可保留本次填写；放弃修改后会退出此表单。"),new LinearLayout.LayoutParams(-1,-2));
      confirm.buttons("放弃修改",()->{confirm.dismiss();dialog.dismiss();},"继续编辑",confirm::dismiss);
      confirm.show();
    };
    dialog.cancel=close;
    dialog.buttons("取消",close,"保存",()->{
      ProfileCatalog catalog=ProfileCatalog.get(a);
      try{
        boolean saved=catalog.withIdentity(expected,()->catalog.details(expected.slot,group.getText().toString(),notes.getText().toString()));
        if(saved){ReferenceUi.hapticConfirm(dialog.root);dialog.dismiss();a.refresh();return;}
      }catch(Exception unavailable){}
      ReferenceUi.fieldError(notes,metaErr,"环境已变化或暂时无法保存，请重新选择。");
      dialog.resize();
    });
    dialog.show();
  }
}
