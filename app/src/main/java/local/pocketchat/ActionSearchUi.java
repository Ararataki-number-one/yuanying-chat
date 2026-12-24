package local.pocketchat;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.*;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;
import java.util.*;

/** A shared command surface for both account-free workspaces and the live chat. */
final class ActionSearchUi {
  static final String RECENTS="uxActionRecents";
  static final class Command {
    final ActionSearchPolicy.Item item;final Runnable run;
    Command(String id,String label,String detail,String aliases,Runnable run){item=new ActionSearchPolicy.Item(id,label,detail,aliases);this.run=run;}
  }
  static void add(List<Command> commands,String id,String label,String detail,String aliases,Runnable run){commands.add(new Command(id,label,detail,aliases,run));}
  private static String glyphFor(String id){
    if(id==null)return "info";
    switch(id){
      case "chat":case "tabs":return "browser";
      case "switch":case "environments":return "window";
      case "vault":return "lock";
      case "cookies":return "tag";
      case "dns":case "fingerprint":case "permissions":return "shield";
      case "drafts":return "file";
      case "history":case "focus":return "book";
      case "connection":case "network":case "ip":return "globe";
      case "edit":return "new";
      case "zoom":return "search";
      case "reload":return "refresh";
      case "downloads":case "updates":return "download";
      case "settings":return "settings";
      case "backup":return "backup";
      case "feedback":return "feedback";
      default:return "info";
    }
  }
  private static String categoryFor(String id){
    if(id==null)return "系统";
    switch(id){
      case "chat":case "switch":case "tabs":case "vault":case "cookies":case "fingerprint":
      case "drafts":case "history":case "focus":case "edit":case "permissions":case "zoom":case "reload":return "会话";
      case "connection":case "network":case "ip":case "dns":return "网络";
      default:return "系统";
    }
  }
  private static LinearLayout commandRow(Activity a,ActionSearchPolicy.Item item,String query,boolean isRecent,Runnable run){
    boolean narrow=a.getResources().getConfiguration().screenWidthDp<360;
    LinearLayout row=DesignUi.row(a);row.setGravity(Gravity.CENTER_VERTICAL);
    row.setMinimumHeight(DesignUi.dp(a,56));
    row.setPadding(DesignUi.dp(a,narrow?12:16),DesignUi.dp(a,11),DesignUi.dp(a,narrow?10:14),DesignUi.dp(a,11));
    row.setBackground(new RippleDrawable(ColorStateList.valueOf(ReferenceUi.tone(0x140067d8,0x2682b3ff)),new ColorDrawable(Color.TRANSPARENT),new ColorDrawable(Color.WHITE)));
    ImageView icon=new ImageView(a);icon.setImageDrawable(new ReferenceUi.IconTileDrawable(a,glyphFor(item.id),30,false,false));
    icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(DesignUi.dp(a,30),DesignUi.dp(a,30));ip.setMarginEnd(DesignUi.dp(a,narrow?9:12));
    row.addView(icon,ip);
    LinearLayout copy=DesignUi.column(a);
    TextView title=ReferenceUi.crisp(ReferenceUi.workspaceText(a,"",15,ReferenceUi.inkPrimary(),true));
    title.setTypeface(ReferenceUi.TYPE_MEDIUM);
    title.setText(ReferenceUi.highlightMatch(item.label,query,ReferenceUi.brandBlue()));
    copy.addView(title);
    if(item.detail!=null&&!item.detail.isEmpty()){
      TextView sub=ReferenceUi.prose(ReferenceUi.workspaceText(a,"",ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false));
      sub.setText(ReferenceUi.highlightMatch(item.detail,query,ReferenceUi.brandBlue()));
      sub.setPadding(0,DesignUi.dp(a,3),0,0);copy.addView(sub);
    }
    row.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
    boolean recentBadge=isRecent&&(query==null||query.trim().isEmpty());
    String tagLabel=recentBadge?"最近":"memory".equals(item.id)?item.aliases:categoryFor(item.id);
    TextView tag=new TextView(a);tag.setText(tagLabel);
    tag.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP,10.5f);
    tag.setTypeface(ReferenceUi.TYPE_SEMIBOLD);tag.setLetterSpacing(0.02f);ReferenceUi.crisp(tag);
    tag.setTextColor(recentBadge?ReferenceUi.brandBlue():ReferenceUi.secondaryInk());
    tag.setBackground(recentBadge
        ?new ReferenceUi.AdaptiveSurface(a,6,0x160067d8,0x266da4ff)
        :new ReferenceUi.AdaptiveSurface(a,6,0x10111827,0x18ffffff));
    tag.setPadding(DesignUi.dp(a,6),DesignUi.dp(a,2),DesignUi.dp(a,6),DesignUi.dp(a,2));
    tag.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    LinearLayout.LayoutParams tp=new LinearLayout.LayoutParams(-2,-2);tp.setMarginStart(DesignUi.dp(a,8));
    row.addView(tag,tp);
    ImageView arrow=new ImageView(a);arrow.setImageDrawable(new Ui.Icon("chevron-right",ReferenceUi.chevronInk()));
    arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    LinearLayout.LayoutParams ap=new LinearLayout.LayoutParams(DesignUi.dp(a,14),DesignUi.dp(a,14));ap.setMarginStart(DesignUi.dp(a,6));
    row.addView(arrow,ap);
    row.setClickable(true);row.setFocusable(true);
    row.setContentDescription(item.label+(item.detail==null||item.detail.isEmpty()?"":"，"+item.detail));
    ReferenceUi.attachPressScale(row,0.988f);
    row.setOnClickListener(v->{ReferenceUi.hapticClick(v);run.run();});
    return row;
  }
  static List<Command> commands(Activity a){
    List<Command> out=new ArrayList<>();
    if(a instanceof BrowserActivity){
      BrowserActivity browser=(BrowserActivity)a;
      add(out,"switch","快速切换环境","切换到其他隔离环境","切换 环境 窗口 switch",()->EnvironmentSwitcherUi.show(browser));
      add(out,"tabs","网页窗口与标签","查看、切换或批量管理标签页","标签 页 窗口 tabs",browser::showTabs);
      add(out,"vault","密码本与 2FA","本环境加密账号与动态验证码","密码 账号 2fa totp vault",()->EnvironmentVaultUi.showForBrowser(browser));
      add(out,"cookies","Cookie 导入与导出","管理当前环境的登录态 Cookie","cookie 登录 导入 导出",()->BrowserCookieUi.show(browser));
      add(out,"network","此环境的网络设置","管理当前环境的代理与线路","线路 代理 订阅 节点 network proxy",browser::openNetworkSettings);
      add(out,"dns","DNS 防泄露与 DoH","检测当前出口 DNS 与 DoH 配置","dns doh 泄露 隐私",()->DnsLeakUi.showForBrowser(browser));
      add(out,"fingerprint","Chromium 指纹与自测","查看或调整指纹策略与网页自检","指纹 伪装 自检 ua webgl",browser::showFingerprintSettings);
    }else if(a instanceof MainActivity){
      MainActivity workspace=(MainActivity)a;
      if(workspace.hub!=null){
        add(out,"chat","返回浏览器","继续当前环境网页","浏览器 网页 返回 browser",workspace::openBoundBrowser);
        add(out,"network","当前环境网络","打开当前环境的线路管理","线路 代理 订阅 节点 network proxy",workspace::networkSettings);
        add(out,"edit","编辑当前环境","名称、分组、浏览器与偏好","修改 设置 环境 edit",()->EnvironmentEditorUi.show(workspace));
      }
    }
    add(out,"environments","管理全部环境","切换环境、管理配置和独立账号","账号 窗口 工作台 environment",()->a.startActivity(new Intent(a,WindowHomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)));
    add(out,"downloads","下载中心","搜索文件、筛选环境和收集分享","文件 附件 保存 下载 download file",()->{if(a instanceof MainActivity&&((MainActivity)a).hub!=null)((MainActivity)a).hub.select(AppHub.DOWNLOADS);else a.startActivity(new Intent(a,DownloadCenterActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));});
    add(out,"settings","应用设置","启动、外观与通知","设置 主题 通知 黑夜 setting",()->{if(a instanceof MainActivity&&((MainActivity)a).hub!=null)((MainActivity)a).hub.select(AppHub.SETTINGS);else a.startActivity(new Intent(a,AppSettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));});
    add(out,"backup","环境配置备份","导出或恢复密码加密的环境配置","备份 迁移 导入 导出 backup",()->a.startActivity(new Intent(a,EnvironmentConfigBackupActivity.class)));
    add(out,"updates","检查应用更新","查看更新与版本通道","升级 版本 安装 update",()->AppUpdates.open(a));
    add(out,"feedback","问题与建议","提交反馈并查看处理进度","帮助 反馈 建议 bug help",()->FeedbackUi.open(a));
    return out;
  }
  static void show(Activity a){
    if(a.isFinishing()||a.isDestroyed())return;
    List<Command> commands=commands(a);List<ActionSearchPolicy.Item> items=new ArrayList<>();Map<String,Command> byId=new HashMap<>();for(Command c:commands){items.add(c.item);byId.put(c.item.id,c);}
    List<String> recent=ActionSearchPolicy.recent(AppSettings.get(a,RECENTS,""),items);
    ReferenceUi.Modal dialog=new ReferenceUi.Modal(a,"搜索操作").anchorTop(52);
    LinearLayout heading=DesignUi.row(a);heading.setClipChildren(false);heading.setClipToPadding(false);
    while(dialog.head.getChildCount()>0){View child=dialog.head.getChildAt(0);android.view.ViewGroup.LayoutParams params=child.getLayoutParams();dialog.head.removeView(child);heading.addView(child,params);}
    dialog.head.setOrientation(LinearLayout.VERTICAL);dialog.head.addView(heading,new LinearLayout.LayoutParams(-1,-2));
    LinearLayout field=DesignUi.column(a);field.setPadding(0,DesignUi.dp(a,6),0,DesignUi.dp(a,8));
    LinearLayout searchRow=DesignUi.row(a);
    searchRow.setGravity(Gravity.CENTER_VERTICAL);
    searchRow.setAddStatesFromChildren(true);
    searchRow.setBackground(new ReferenceUi.FieldWell(a));
    searchRow.setPadding(DesignUi.dp(a,12),0,DesignUi.dp(a,6),0);
    searchRow.setMinimumHeight(DesignUi.dp(a,48));
    ImageView lensView=new ImageView(a);
    lensView.setImageDrawable(new Ui.Icon("search",ReferenceUi.secondaryInk()));
    lensView.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    LinearLayout.LayoutParams lensLp=new LinearLayout.LayoutParams(DesignUi.dp(a,16),DesignUi.dp(a,16));
    lensLp.setMarginEnd(DesignUi.dp(a,8));
    searchRow.addView(lensView,lensLp);
    EditText search=new EditText(a);search.setSingleLine(true);NativeControls.prepare(search,true);
    search.setBackground(null);
    search.setTextSize(15);search.setTextColor(ReferenceUi.inkPrimary());search.setHintTextColor(ReferenceUi.secondaryInk());
    search.setHint("搜索操作、环境、书签、历史、速记…");search.setContentDescription("搜索应用操作");
    search.setImeOptions(EditorInfo.IME_ACTION_GO);search.setMinHeight(DesignUi.dp(a,48));
    search.setPadding(0,DesignUi.dp(a,10),0,DesignUi.dp(a,10));
    searchRow.addView(search,new LinearLayout.LayoutParams(0,-2,1));
    Button clear=ReferenceUi.iconButton(a,"close","清除搜索内容",()->{ReferenceUi.hapticTick(search);search.setText("");});
    clear.setMinimumWidth(0);clear.setMinimumHeight(0);
    clear.setVisibility(View.GONE);
    searchRow.addView(clear,new LinearLayout.LayoutParams(DesignUi.dp(a,46),DesignUi.dp(a,46)));
    field.addView(searchRow,new LinearLayout.LayoutParams(-1,-2));
    TextView count=ReferenceUi.workspaceText(a,"",ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false);
    count.setFontFeatureSettings("tnum");count.setPadding(DesignUi.dp(a,4),DesignUi.dp(a,8),DesignUi.dp(a,4),0);
    count.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);field.addView(count);
    dialog.head.addView(field,new LinearLayout.LayoutParams(-1,-2));
    PocketMemoryStore.Search memory=new PocketMemoryStore.Search(a);
    final List<PocketMemoryStore.Hit> matches=new ArrayList<>();
    dialog.setOnDismissListener(ignored->memory.close());
    final List<ActionSearchPolicy.Item> shown=new ArrayList<>();
    java.util.function.Consumer<String> execute=id->{Command command=byId.get(id);if(command==null)return;dialog.dismiss();AppSettings.put(a,RECENTS,ActionSearchPolicy.remember(id,recent));command.run.run();};
    Runnable render=()->{String query=search.getText().toString();List<ActionSearchPolicy.Item> result=ActionSearchPolicy.search(items,query,recent);shown.clear();shown.addAll(result);dialog.body.removeAllViews();
      matches.clear();
      count.setText(a.getString(R.string.action_matches,result.size(),search.length()==0&&!recent.isEmpty()?" · 最近使用优先":""));
      memory.close();
      if(!query.trim().isEmpty())memory.query(query,null,hits->{
        if(!dialog.isShowing()||a.isDestroyed()||a.isFinishing()||hits.isEmpty())return;
        if(result.isEmpty())dialog.body.removeAllViews();
        LinearLayout found=ReferenceUi.modalGroup(a);
        matches.addAll(hits.subList(0,Math.min(hits.size(),12)));
        for(PocketMemoryStore.Hit hit:matches){
          ActionSearchPolicy.Item item=new ActionSearchPolicy.Item("memory",hit.title,hit.detail,hit.label());
          found.addView(commandRow(a,item,query,false,()->{dialog.dismiss();hit.open(a);}),new LinearLayout.LayoutParams(-1,-2));
        }
        dialog.body.addView(found,new LinearLayout.LayoutParams(-1,-2));
        count.setText(a.getString(R.string.memory_matches,matches.size(),result.size()));
        dialog.resize();
      });
      if(result.isEmpty()){
        LinearLayout emptyCard=ReferenceUi.modalEmpty(a,"search","没有匹配的操作","试试“环境”“网络”“下载”或“备份”。");
        if(search.length()>0){
          Button reset=DesignUi.button(a,"清空搜索条件",false,()->{ReferenceUi.hapticTick(search);search.setText("");});
          ReferenceUi.stylePill(reset,false,false);
          reset.setMinHeight(DesignUi.dp(a,40));reset.setMinimumHeight(DesignUi.dp(a,40));
          reset.setPadding(DesignUi.dp(a,16),DesignUi.dp(a,8),DesignUi.dp(a,16),DesignUi.dp(a,8));
          LinearLayout.LayoutParams rp=new LinearLayout.LayoutParams(-2,-2);rp.topMargin=DesignUi.dp(a,14);
          emptyCard.addView(reset,rp);
        }
        dialog.body.addView(emptyCard,new LinearLayout.LayoutParams(-1,-2));
      }else{
        LinearLayout group=ReferenceUi.modalGroup(a);
        group.setPadding(0,DesignUi.dp(a,2),0,DesignUi.dp(a,4));
        for(int i=0;i<result.size();i++){
          if(i>0)group.addView(ReferenceUi.modalDivider(a,58));
          ActionSearchPolicy.Item item=result.get(i);
          group.addView(commandRow(a,item,query,recent.contains(item.id),()->execute.accept(item.id)),new LinearLayout.LayoutParams(-1,-2));
        }
        dialog.body.addView(group,new LinearLayout.LayoutParams(-1,-2));
      }
      dialog.resize();};
    search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){clear.setVisibility(s.length()==0?View.GONE:View.VISIBLE);render.run();}public void afterTextChanged(Editable e){}});
    search.setOnEditorActionListener((view,action,event)->{boolean enter=event!=null&&event.getAction()==KeyEvent.ACTION_DOWN&&event.getKeyCode()==KeyEvent.KEYCODE_ENTER;if(action==EditorInfo.IME_ACTION_GO||enter){
        if(!shown.isEmpty()){execute.accept(shown.get(0).id);return true;}
        if(!matches.isEmpty()){dialog.dismiss();matches.get(0).open(a);return true;}
      }return false;});
    render.run();dialog.show();ReferenceUi.staggerReveal(dialog.body,18,120);search.requestFocus();
    if(dialog.getWindow()!=null)dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE|WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
  }
}
