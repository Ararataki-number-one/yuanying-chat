package local.pocketchat;

import android.app.Activity;
import android.graphics.Color;
import android.os.Build;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Owns the Subscriptions and Fixed Exits catalog tabs, forms, detail/delete modals,
 * and subscription pool fetching for NetworkWorkspaceUi.
 */
final class NetworkCatalogUi {
  private final NetworkWorkspaceUi ui;
  private final Activity a;

  NetworkCatalogUi(NetworkWorkspaceUi ui){
    this.ui=ui;
    this.a=ui.a;
  }

  private int dp(int n){return ui.dp(n);}

  void listHeader(String name,Runnable add){
    LinearLayout head=DesignUi.row(a);head.setPadding(dp(2),0,0,0);
    TextView title=NetworkWorkspaceStyle.text(a,name,17,ReferenceUi.TEXT,true);
    if(Build.VERSION.SDK_INT>=28)title.setAccessibilityHeading(true);
    head.addView(title,new LinearLayout.LayoutParams(0,-2,1));
    Button create=NetworkWorkspaceStyle.smallAction(a,"＋ 添加",add);
    create.setContentDescription("添加"+name);
    head.addView(create,new LinearLayout.LayoutParams(-2,-2));
    LinearLayout.LayoutParams section=new LinearLayout.LayoutParams(-1,-2);
    section.topMargin=ui.box.getChildCount()==0?0:dp(8);section.bottomMargin=dp(6);
    ui.box.addView(head,section);
  }

  private LinearLayout libraryGrid(JSONArray items){
    LinearLayout grid=new WorkspaceGrid(a);
    if(items.length()>0)ui.box.addView(grid,new LinearLayout.LayoutParams(-1,-2));
    return grid;
  }

  void renderSubscriptions(){renderSources(NetworkCatalog.ENTRY);}

  void renderExits(){
    renderSources(NetworkCatalog.EXIT);
    listHeader("手动固定出口",()->exitForm(null,null));
    JSONArray all=ui.catalog.exits();LinearLayout grid=libraryGrid(all);
    for(int i=0;i<all.length();i++){
      JSONObject e=all.optJSONObject(i);LinearLayout row=NetworkWorkspaceStyle.sourceCard(a);
      String country=NetworkCountryHint.code(e.optString("name"),e.optString("region"));
      TextView name=NetworkWorkspaceStyle.text(a,e.optString("name"),ReferenceUi.CARD_TITLE_SIZE,ReferenceUi.TEXT,true);
      name.setMaxLines(2);name.setEllipsize(TextUtils.TruncateAt.END);
      LinearLayout head=DesignUi.row(a);NetworkWorkspaceStyle.sourceIdentity(a,head,name,country,"node");
      Button more=ReferenceUi.more(a,()->exitDetail(e));more.setContentDescription(e.optString("name")+"的固定出口详情");
      head.addView(more,new LinearLayout.LayoutParams(dp(48),dp(48)));row.addView(head);
      String ip=e.optString("verifiedIp");
      row.addView(NetworkWorkspaceStyle.secondary(a,NetworkWorkspaceStyle.countrySummary(ip.isEmpty()?"IP 待核验":ip,country)));
      row.addView(NetworkWorkspaceStyle.secondary(a,(ip.isEmpty()?"待核验":"上次已核验")+" · "+ui.uses(e.optString("id"))+" 个窗口使用"));
      libraryCard(row,()->exitDetail(e),e.optString("name")+"，查看固定出口详情");grid.addView(row);
    }
    if(all.length()==0)ui.empty("还没有手动出口","添加 SOCKS5 出口，按环境单独选择。");
  }

  void renderSources(String role){
    listHeader(NetworkWorkspaceUi.roleName(role)+"订阅",()->subscriptionForm(role,null,null));
    JSONArray all=ui.catalog.subscriptions(role);LinearLayout grid=libraryGrid(all);
    for(int i=0;i<all.length();i++){
      JSONObject source=all.optJSONObject(i);LinearLayout card=NetworkWorkspaceStyle.sourceCard(a);LinearLayout head=DesignUi.row(a);
      TextView name=NetworkWorkspaceStyle.text(a,source.optString("name"),ReferenceUi.CARD_TITLE_SIZE,ReferenceUi.TEXT,true);
      name.setMaxLines(2);name.setEllipsize(TextUtils.TruncateAt.END);
      String country=NetworkWorkspaceUi.sourceCountry(source);NetworkWorkspaceStyle.sourceIdentity(a,head,name,country,"source");
      Button more=ReferenceUi.more(a,()->subscriptionDetail(source));
      more.setContentDescription(source.optString("name")+"的"+NetworkWorkspaceUi.roleName(role)+"详情");
      head.addView(more,new LinearLayout.LayoutParams(dp(48),dp(48)));card.addView(head);
      card.addView(NetworkWorkspaceStyle.secondary(a,NetworkWorkspaceStyle.countrySummary(sourceSummary(source,role),country)));
      card.addView(NetworkWorkspaceStyle.secondary(a,"更新于 "+ui.updated(source.optLong("lastSuccessAt",source.optLong("updatedAt")))));
      libraryCard(card,()->subscriptionDetail(source),source.optString("name")+"，查看"+NetworkWorkspaceUi.roleName(role)+(NetworkCatalog.local(source)?"本地节点":"订阅详情"));
      grid.addView(card);
    }
    if(all.length()==0&&NetworkCatalog.ENTRY.equals(role))ui.empty("还没有订阅","添加 Clash / Mihomo 订阅地址。");
    if(all.length()==0&&NetworkCatalog.EXIT.equals(role))ui.empty("还没有订阅","添加 SOCKS5 节点订阅，为环境选择出口。");
  }

  void libraryCard(View card,Runnable open,String description){
    card.setBackground(NetworkWorkspaceStyle.card(a,false));
    ReferenceUi.attachPressScale(card,0.985f);
    card.setOnClickListener(v->{ReferenceUi.hapticTick(v);open.run();});
    card.setFocusable(true);
    card.setContentDescription(description);
  }

  int selectableExitNodes(JSONObject source){
    int count=0;Set<String> names=new HashSet<>(NetworkSourceSelection.names(source));JSONArray details=source.optJSONArray("nodeDetails");
    if(details!=null)for(int i=0;i<details.length();i++){JSONObject node=details.optJSONObject(i);if(node!=null&&names.contains(node.optString("name"))&&NetworkSourceSelection.socks5(node)&&!node.optString("configFingerprint").isEmpty())count++;}
    return count;
  }

  String sourceSummary(JSONObject source,String role){
    int n=NetworkSourceSelection.names(source).size(),usable=NetworkCatalog.EXIT.equals(role)?selectableExitNodes(source):n;
    String count=NetworkCatalog.EXIT.equals(role)?n+" 个节点 · "+usable+" 个 SOCKS5":n+" 个入口";
    if(NetworkCatalog.local(source))return "本地分享 · "+count;
    if(source.optBoolean("updating"))return (System.currentTimeMillis()-source.optLong("lastAttemptAt")<120000?"正在更新":"上次更新未完成")+" · "+count;
    if(source.optBoolean("stale"))return (source.optString("lastError").isEmpty()?"地址已修改":"更新失败 · 地址已修改")+" · 上次 "+count;
    if(!source.optString("lastError").isEmpty())return "更新失败 · "+(n>0?"保留 "+count:"尚无可用节点");
    return n==0?"尚未读取":usable==0?"暂不可作为出口 · "+n+" 个节点":"正常 · "+count;
  }

  boolean sourceNeedsRead(JSONObject source){
    if(source==null||source.optBoolean("stale"))return true;List<String> names=NetworkSourceSelection.names(source);if(names.isEmpty())return true;
    for(String name:names){JSONObject node=NetworkSourceSelection.byName(source,name);if(node==null||node.optInt("configFingerprintVersion")!=1||!node.optString("configFingerprint").matches("[0-9a-f]{64}")||node.optString("type").isEmpty())return true;}
    return !hasCurrentCacheMetadata(source);
  }

  static boolean hasCurrentCacheMetadata(JSONObject source){
    if(source==null||source.optBoolean("stale")||source.optLong("addressRevision")<=0||source.optLong("cacheAddressRevision")!=source.optLong("addressRevision"))return false;
    if(!source.optString("cacheSlot").isEmpty())return true;
    return NetworkCatalog.ENTRY.equals(source.optString("role",NetworkCatalog.ENTRY))&&source.optInt("owner",-1)>=0&&source.optString("url").equals(source.optString("cacheUrl",source.optString("url")));
  }

  private void launcherRow(LinearLayout group,String glyph,String name,String detail,Runnable run){
    if(group.getChildCount()>0)group.addView(ReferenceUi.modalDivider(a,58));
    LinearLayout row=DesignUi.row(a);row.setGravity(Gravity.CENTER_VERTICAL);
    row.setPadding(dp(16),dp(12),dp(14),dp(12));row.setMinimumHeight(dp(60));
    row.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(ReferenceUi.tone(0x140067d8,0x2682b3ff)),new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT),new android.graphics.drawable.ColorDrawable(Color.WHITE)));
    ImageView tile=new ImageView(a);tile.setImageDrawable(new ReferenceUi.IconTileDrawable(a,glyph,30,false,false));
    tile.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(dp(30),dp(30));ip.setMarginEnd(dp(12));row.addView(tile,ip);
    LinearLayout labels=DesignUi.column(a);
    TextView title=ReferenceUi.workspaceText(a,name,15,ReferenceUi.inkPrimary(),true);title.setMaxLines(2);labels.addView(title);
    if(detail!=null&&!detail.isEmpty()){
      TextView sub=ReferenceUi.workspaceText(a,detail,ReferenceUi.SECONDARY_SIZE,ReferenceUi.secondaryInk(),false);
      sub.setPadding(0,dp(3),0,0);labels.addView(sub);
    }
    row.addView(labels,new LinearLayout.LayoutParams(0,-2,1));
    ImageView arrow=new ImageView(a);arrow.setImageDrawable(new Ui.Icon("chevron-right",ReferenceUi.chevronInk()));
    arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    LinearLayout.LayoutParams ap=new LinearLayout.LayoutParams(dp(14),dp(14));ap.setMarginStart(dp(8));row.addView(arrow,ap);
    row.setClickable(true);row.setFocusable(true);ReferenceUi.attachPressScale(row,0.988f);
    row.setOnClickListener(v->{ReferenceUi.hapticClick(v);run.run();});
    row.setContentDescription(name+(detail==null||detail.isEmpty()?"":"，"+detail));
    group.addView(row,new LinearLayout.LayoutParams(-1,-2));
  }

  void addExitSource(Runnable next){
    ReferenceUi.Modal d=new ReferenceUi.Modal(a,"添加固定出口").asSheet();
    LinearLayout card=ReferenceUi.modalGroup(a);
    launcherRow(card,"source","出口订阅","从订阅里指定 SOCKS5 出口",()->{d.dismiss();subscriptionForm(NetworkCatalog.EXIT,null,next);});
    launcherRow(card,"node","手动 SOCKS5 出口","填写服务器和认证信息",()->{d.dismiss();exitForm(null,next);});
    d.body.addView(card,new LinearLayout.LayoutParams(-1,-2));
    d.show();
  }

  void loadPool(String role,JSONObject subscription,boolean update,Runnable next,boolean present,NetworkWorkspaceUi.PoolCompletion completion){
    ReferenceUi.Modal d=new ReferenceUi.Modal(a,update?"更新"+NetworkWorkspaceUi.roleName(role)+"订阅":"读取"+NetworkWorkspaceUi.roleName(role)+"节点");
    d.body.addView(DesignUi.modalProgress(a,"正在读取订阅节点","当前窗口继续使用原连接。"));
    d.buttons("收起",d::dismiss,"",()->{});if(present)d.show();
    String id=subscription.optString("id"),address=subscription.optString("url");
    long revision=subscription.optLong("addressRevision");
    AtomicReference<NetworkCatalog.RefreshToken> pending=new AtomicReference<>();
    SubscriptionTask.start("read",SubscriptionTask.REFRESH_MS,ui.main::post,task->{
      NetworkCatalog fresh=NetworkWorkspaceUi.openCatalog(a,task);
      JSONObject row=fresh.subscription(role,id);
      if(row==null)throw new SubscriptionTask.Failure("[read] 无法读取当前订阅，请重新打开网络库");
      if(NetworkCatalog.local(row))throw new SubscriptionTask.Failure("[read] 本地节点无需更新，缓存缺失时请重新导入");
      byte[] cached=update?null:fresh.cache(row);
      if(completion!=null&&(cached==null||!address.equals(row.optString("url"))||revision!=row.optLong("addressRevision")))
        throw new SubscriptionTask.Failure("[read] 订阅已变化或缓存不可用，请重新选择订阅");
      long stamp=row.optLong("lastSuccessAt",row.optLong("updatedAt"));
      task.check();
      NetworkCatalog.RefreshToken token=fresh.beginRefresh(role,id);
      pending.set(token);
      // A timeout can race beginRefresh itself, before the callback could see the token.
      if(task.cancelled())failRefresh(pending,"[read] 读取订阅超时");
      task.check();
      if(!token.url.equals(row.optString("url"))||token.addressRevision!=row.optLong("addressRevision"))
        throw new SubscriptionTask.Failure("[read] 订阅已修改，请重新读取");
      ui.main.post(()->{if(ui.active()&&pending.get()==token){ui.catalog=fresh;ui.render();}});
      NativeNetwork.Preview preview=NativeNetwork.preview(task,a,role,token.url,cached);
      task.stage("save");
      NetworkCatalog latest=NetworkWorkspaceUi.openCatalog(a,task);
      latest.parsed(token,preview.names,preview.details,preview.bytes,cached==null?System.currentTimeMillis():stamp);
      pending.set(null);
      return latest;
    },(latest,error)->{
      if(!error.isEmpty())failRefresh(pending,error);
      if(!ui.active())return;
      boolean ok=error.isEmpty(),advance=d.isShowing();
      if(ok)ui.catalog=latest;
      if(advance){
        if(ok)d.dismiss();
        else showSourceFailure(d,role,id,update,next,error);
      }
      if(completion!=null)completion.done(ok,error);
      else if(!advance&&!ok)Toast.makeText(a,error,Toast.LENGTH_LONG).show();
      if(ok){
        ui.reload();ui.render();
        if(next!=null&&advance)next.run();
      }
    });
  }

  // Never let a second, potentially blocked store write delay the terminal UI callback.
  // failed() validates the generation, so a retry or edit always wins over late cleanup.
  private void failRefresh(AtomicReference<NetworkCatalog.RefreshToken> pending,String error){
    NetworkCatalog.RefreshToken token=pending.getAndSet(null);
    if(token==null)return;
    SubscriptionTask.start("save",SubscriptionTask.LOCAL_MS,ui.main::post,task->{
      NetworkCatalog latest=NetworkWorkspaceUi.openCatalog(a,task);
      latest.failed(token,error,System.currentTimeMillis());
      return latest;
    },(latest,ignored)->{
      if(!ui.active())return;
      JSONObject shown=ui.catalog==null?null:ui.catalog.subscription(token.role,token.id);
      if(latest!=null&&shown!=null&&token.refreshToken.equals(shown.optString("refreshToken")))ui.catalog=latest;
      ui.reload();ui.render();
    });
  }

  void showSourceFailure(ReferenceUi.Modal d,String role,String id,boolean update,Runnable next,String message){
    JSONObject current=ui.catalog==null?null:ui.catalog.subscription(role,id);
    boolean hasPrior=current!=null&&!NetworkSourceSelection.names(current).isEmpty();
    String displayMessage=message+(hasPrior?"，已保留上次可用节点":"");
    d.body.removeAllViews();d.body.addView(ReferenceUi.modalBanner(a,"info","无法读取订阅节点",displayMessage,false),new LinearLayout.LayoutParams(-1,-2));
    d.buttons("关闭",d::dismiss,current==null?"":"重试",()->{d.dismiss();JSONObject row=ui.catalog.subscription(role,id);if(row!=null)loadPool(role,row,update,next,true,null);});d.resize();
  }

  private static final class SavedSource {
    final NetworkCatalog catalog;
    final JSONObject row;
    final boolean needsRead;
    SavedSource(NetworkCatalog catalog,JSONObject row,boolean needsRead){
      this.catalog=catalog;this.row=row;this.needsRead=needsRead;
    }
  }

  void subscriptionForm(String role,JSONObject existing,Runnable next){
    boolean editing=existing!=null;ReferenceUi.Modal d=new ReferenceUi.Modal(a,(editing?"编辑":"添加")+NetworkWorkspaceUi.roleName(role)+"订阅");
    LinearLayout form=ReferenceUi.modalGroup(a);
    EditText name=ReferenceUi.modalInput(form,"订阅名称",editing?existing.optString("name"):"","例如：工作"+NetworkWorkspaceUi.roleName(role),true);
    EditText url=ReferenceUi.mono(ReferenceUi.modalInput(form,"订阅地址",editing?existing.optString("url"):"","https:// 或 http:// 订阅地址",true));
    url.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
    url.setImeOptions(EditorInfo.IME_ACTION_DONE);
    d.body.addView(form,new LinearLayout.LayoutParams(-1,-2));
    ReferenceUi.modalFooterNote(d.body,NetworkCatalog.EXIT.equals(role)
        ?"支持 Clash / Mihomo 格式（HTTPS / HTTP）。可指定其中的 SOCKS5 节点作为固定出口，出口不会参与随机选择。"
        :"支持 Clash / Mihomo 订阅格式（HTTPS / HTTP）。");
    TextView error=ReferenceUi.modalErrorBanner(d.body);final boolean[] saving={false};
    d.buttons("取消",d::dismiss,"保存订阅",()->{
      if(saving[0])return;
      String rawAddress=url.getText().toString();
      String enteredTitle=name.getText().toString().trim();
      saving[0]=true;d.primary().setEnabled(false);d.primary().setText("正在保存…");
      ((Button)d.footer.getChildAt(0)).setText("收起");
      error.setVisibility(View.GONE);
      SubscriptionTask.start("parse",SubscriptionTask.LOCAL_MS,ui.main::post,task->{
        String address=NetworkRoutePolicy.extractSingleSubscriptionUrl(rawAddress);
        if(address.isEmpty())throw new SubscriptionTask.Failure("[parse] 请填写一个完整的 HTTP/HTTPS 订阅地址");
        String title=enteredTitle.isEmpty()?NetworkRoutePolicy.defaultSubscriptionName(address):enteredTitle;
        task.stage("save");
        NetworkCatalog fresh=NetworkWorkspaceUi.openCatalog(a,task);
        JSONObject source=editing?fresh.editSubscription(role,existing.optString("id"),title,address):fresh.addSubscription(role,title,address);
        boolean needsRead=!editing||!address.equals(existing.optString("url"))||sourceNeedsRead(source);
        return new SavedSource(fresh,source,needsRead);
      },(saved,reason)->{
        saving[0]=false;
        if(!ui.active())return;
        boolean advance=d.isShowing();
        if(advance){
          d.primary().setEnabled(true);d.primary().setText("保存订阅");
          ((Button)d.footer.getChildAt(0)).setText("取消");
        }
        if(!reason.isEmpty()){
          if(advance){error.setText(reason);error.setVisibility(View.VISIBLE);d.resize();}
          else Toast.makeText(a,reason,Toast.LENGTH_LONG).show();
          return;
        }
        ui.catalog=saved.catalog;d.dismiss();
        if(saved.needsRead)loadPool(role,saved.row,false,advance?next:null,advance,null);
        else if(next!=null&&advance)next.run();
        ui.reload();ui.render();
      });
    });d.show();
  }

  private interface CatalogEdit { void apply(NetworkCatalog catalog)throws Exception; }

  private void editCatalog(ReferenceUi.Modal d,TextView error,CatalogEdit edit,Runnable next){
    if(!d.primary().isEnabled())return;
    d.primary().setEnabled(false);error.setVisibility(View.GONE);
    ((Button)d.footer.getChildAt(0)).setText("收起");
    SubscriptionTask.start("save",SubscriptionTask.LOCAL_MS,ui.main::post,task->{
      NetworkCatalog fresh=NetworkWorkspaceUi.openCatalog(a,task);
      edit.apply(fresh);
      return fresh;
    },(fresh,reason)->{
      if(!ui.active())return;
      boolean advance=d.isShowing();
      if(reason.isEmpty()){
        ui.catalog=fresh;d.dismiss();ui.reload();ui.render();
        if(next!=null&&advance)next.run();
      }else if(advance){
        error.setText(reason);error.setVisibility(View.VISIBLE);
        d.primary().setEnabled(true);((Button)d.footer.getChildAt(0)).setText("取消");d.resize();
      }else Toast.makeText(a,reason,Toast.LENGTH_LONG).show();
    });
  }

  void exitForm(JSONObject existing,Runnable next){
    boolean editing=existing!=null;ReferenceUi.Modal d=new ReferenceUi.Modal(a,editing?"编辑固定出口":"添加固定出口");
    ReferenceUi.modalSection(d.body,"基本信息");
    LinearLayout basicCard=ReferenceUi.modalGroup(a);
    EditText name=ReferenceUi.modalInput(basicCard,"出口名称",editing?existing.optString("name"):"","例如：工作出口",true);
    EditText region=ReferenceUi.modalInput(basicCard,"地区",editing?existing.optString("region"):"","填写你已知的出口地区");
    d.body.addView(basicCard,new LinearLayout.LayoutParams(-1,-2));
    ReferenceUi.modalSection(d.body,"SOCKS5 连接");
    LinearLayout connCard=ReferenceUi.modalGroup(a);
    EditText server=ReferenceUi.mono(ReferenceUi.modalInput(connCard,"服务器地址",editing?existing.optString("host"):"","域名或 IP",true));
    EditText port=ReferenceUi.mono(ReferenceUi.modalInput(connCard,"端口",editing?Integer.toString(existing.optInt("port")):"","1–65535",true));
    port.setInputType(InputType.TYPE_CLASS_NUMBER);
    EditText user=ReferenceUi.modalInput(connCard,"用户名",editing?existing.optString("user"):"","留空表示无认证");
    EditText password=ReferenceUi.modalInput(connCard,"密码",editing?existing.optString("password"):"","留空表示无认证");
    password.setImeOptions(EditorInfo.IME_ACTION_DONE);
    DesignUi.visiblePassword(password);
    d.body.addView(connCard,new LinearLayout.LayoutParams(-1,-2));
    TextView error=ReferenceUi.modalErrorBanner(d.body);
    d.buttons("取消",d::dismiss,"保存出口",()->{
      String title=name.getText().toString().trim();if(title.isEmpty()){ReferenceUi.fieldError(name,error,"请填写出口名称后再保存。");d.resize();return;}
      final int number;try{number=Integer.parseInt(port.getText().toString());if(number<1||number>65535)throw new NumberFormatException();}catch(NumberFormatException invalid){ReferenceUi.fieldError(port,error,"端口应为 1–65535 之间的整数。");d.resize();return;}
      String regionValue=region.getText().toString().trim(),serverValue=server.getText().toString().trim(),userValue=user.getText().toString(),passwordValue=password.getText().toString();
      editCatalog(d,error,fresh->{
        if(editing)fresh.editExit(existing.optString("id"),title,regionValue,serverValue,number,userValue,passwordValue);
        else fresh.addExit(title,regionValue,serverValue,number,userValue,passwordValue);
      },next);
    });d.show();
  }

  void subscriptionDetail(JSONObject selected){
    String role=selected.optString("role",NetworkCatalog.ENTRY),id=selected.optString("id");JSONObject source=ui.catalog.subscription(role,id);if(source==null){ui.reload();return;}
    boolean isLocal=NetworkCatalog.local(source);
    int nodeCount=NetworkSourceSelection.names(source).size(),usesCount=ui.sourceUses(role,id);
    String summary=sourceSummary(source,role);
    String statusShort=summary.split(" · ",2)[0];
    ReferenceUi.Modal d=new ReferenceUi.Modal(a,NetworkWorkspaceUi.roleName(role)+(isLocal?"本地节点":"订阅详情"));
    LinearLayout kvCard=ui.windowDialogs.modalSectionGroup(d,"net.kv");
    LinearLayout strip=ReferenceUi.specStrip(a,new String[][]{{"节点数",nodeCount+" 个"},{"引用窗口",usesCount+" 个"},{"状态",statusShort}});
    LinearLayout.LayoutParams stp=new LinearLayout.LayoutParams(-1,-2);stp.setMargins(dp(12),dp(12),dp(12),dp(2));
    kvCard.addView(strip,stp);
    ui.windowDialogs.field(d,"名称",source.optString("name"));
    if(!statusShort.equals(summary))ui.windowDialogs.field(d,"状态",summary);
    ui.windowDialogs.field(d,"更新于",ui.updated(source.optLong("lastSuccessAt",source.optLong("updatedAt"))));
    if(!isLocal){
      String subUrl=source.optString("url");
      boolean secure=subUrl.regionMatches(true,0,"https://",0,8);
      kvCard.addView(ReferenceUi.modalDivider(a,16));
      LinearLayout urlBlock=DesignUi.column(a);urlBlock.setPadding(dp(12),dp(10),dp(12),dp(12));
      LinearLayout uHead=DesignUi.row(a);uHead.setGravity(Gravity.CENTER_VERTICAL);uHead.setPadding(dp(4),0,dp(4),dp(8));
      TextView uKey=ReferenceUi.crisp(ReferenceUi.workspaceText(a,"订阅地址",ReferenceUi.ACTION_SIZE,ReferenceUi.specKeyInk(),false));
      uKey.setTypeface(ReferenceUi.TYPE_REGULAR);
      uHead.addView(uKey,new LinearLayout.LayoutParams(0,-2,1));
      uHead.addView(ReferenceUi.microTag(a,secure?"HTTPS":"HTTP",secure?1:-1),new LinearLayout.LayoutParams(-2,-2));
      urlBlock.addView(uHead,new LinearLayout.LayoutParams(-1,-2));
      LinearLayout well=DesignUi.column(a);well.setBackground(new ReferenceUi.RecessedBoxDrawable(a,12f));
      well.setPadding(dp(12),dp(9),dp(12),dp(9));
      TextView uVal=ReferenceUi.mono(ReferenceUi.workspaceText(a,subUrl,ReferenceUi.SECONDARY_SIZE,ReferenceUi.inkPrimary(),false));
      uVal.setTextIsSelectable(true);
      well.addView(uVal,new LinearLayout.LayoutParams(-1,-2));
      urlBlock.addView(well,new LinearLayout.LayoutParams(-1,-2));
      kvCard.addView(urlBlock,new LinearLayout.LayoutParams(-1,-2));
    }
    if(!source.optString("lastError").isEmpty()){
      LinearLayout err=ReferenceUi.modalBanner(a,"info","更新异常",NetworkSubscriptionCatalogPolicy.displayError(source.optString("lastError"),nodeCount>0),false);
      LinearLayout.LayoutParams ep=new LinearLayout.LayoutParams(-1,-2);ep.topMargin=dp(10);d.body.addView(err,ep);
    }
    if(source.optBoolean("stale"))ReferenceUi.modalFooterNote(d.body,"以下是上次成功读取的节点。更新当前地址后，才能用于新的窗口配置。");
    ReferenceUi.modalSection(d.body,"操作");
    LinearLayout actions=ReferenceUi.modalGroup(a);
    ReferenceUi.modalRowAction(actions,"node","查看节点 · "+nodeCount+" 个",false,()->new ExitNodePickerUi(a,source,null,null).show());
    if(!isLocal)ReferenceUi.modalRowAction(actions,"new","编辑订阅",false,()->{d.dismiss();subscriptionForm(role,source,null);});
    if(NetworkCatalog.ENTRY.equals(role)&&!isLocal)ReferenceUi.modalRowAction(actions,"share","分享入口订阅",false,()->{d.dismiss();final String address=source.optString("url");NetworkShareUi.subscription(a,()->NetworkShareSelection.subscriptionUrl(address));});
    d.body.addView(actions,new LinearLayout.LayoutParams(-1,-2));
    LinearLayout dangerCard=ReferenceUi.modalActionCard(a);
    ReferenceUi.modalRowAction(dangerCard,"trash",isLocal?"删除本地节点":"删除订阅",true,()->{d.dismiss();deleteSource(role,source);});
    LinearLayout.LayoutParams dpCard=new LinearLayout.LayoutParams(-1,-2);dpCard.topMargin=dp(10);
    d.body.addView(dangerCard,dpCard);
    d.buttons("关闭",d::dismiss,isLocal?"":"更新订阅",()->{d.dismiss();loadPool(role,source,true,null,true,null);});d.show();
  }

  void deleteSource(String role,JSONObject source){
    String id=source.optString("id");ReferenceUi.Modal d=new ReferenceUi.Modal(a,"删除"+NetworkWorkspaceUi.roleName(role)+"订阅？").hideClose();
    d.body.addView(ReferenceUi.modalImpactPair(a,
        "将从资源库移除“"+source.optString("name")+"”","当前有 "+ui.sourceUses(role,id)+" 个窗口引用了此订阅；下次编辑网络时需要重新选择。",
        "当前运行线路不受影响","删除只移除资源库记录，正在运行的窗口会继续使用原线路。"),new LinearLayout.LayoutParams(-1,-2));
    TextView error=ReferenceUi.modalErrorBanner(d.body);
    d.buttons("取消",d::dismiss,"删除订阅",()->editCatalog(d,error,fresh->fresh.deleteSubscription(role,id),null));d.show();
  }

  void exitDetail(JSONObject selected){
    JSONObject e=ui.catalog.exit(selected.optString("id"));if(e==null){ui.reload();return;}ReferenceUi.Modal d=new ReferenceUi.Modal(a,"出口详情");
    String reg=e.optString("region").isEmpty()?"未标注":e.optString("region");
    String vip=e.optString("verifiedIp");
    int useCount=ui.uses(e.optString("id"));
    LinearLayout kvCard=ui.windowDialogs.modalSectionGroup(d,"net.kv");
    LinearLayout strip=ReferenceUi.specStrip(a,new String[][]{{"地区",reg},{"引用窗口",useCount+" 个"},{"核验状态",vip.isEmpty()?"待核验":"已核验"}});
    LinearLayout.LayoutParams stp=new LinearLayout.LayoutParams(-1,-2);stp.setMargins(dp(12),dp(12),dp(12),dp(2));
    kvCard.addView(strip,stp);
    ui.windowDialogs.field(d,"名称",e.optString("name"));
    ui.windowDialogs.field(d,"出口 IP",vip.isEmpty()?"待核验":vip);
    kvCard.addView(ReferenceUi.modalDivider(a,16));
    LinearLayout epBlock=DesignUi.column(a);epBlock.setPadding(dp(12),dp(10),dp(12),dp(12));
    LinearLayout epHead=DesignUi.row(a);epHead.setGravity(Gravity.CENTER_VERTICAL);epHead.setPadding(dp(4),0,dp(4),dp(8));
    TextView epKey=ReferenceUi.crisp(ReferenceUi.workspaceText(a,"服务器",ReferenceUi.ACTION_SIZE,ReferenceUi.specKeyInk(),false));
    epKey.setTypeface(ReferenceUi.TYPE_REGULAR);
    epHead.addView(epKey,new LinearLayout.LayoutParams(0,-2,1));
    epHead.addView(ReferenceUi.microTag(a,"SOCKS5",2),new LinearLayout.LayoutParams(-2,-2));
    epBlock.addView(epHead,new LinearLayout.LayoutParams(-1,-2));
    LinearLayout epWell=DesignUi.column(a);epWell.setBackground(new ReferenceUi.RecessedBoxDrawable(a,12f));
    epWell.setPadding(dp(12),dp(9),dp(12),dp(9));
    TextView epVal=ReferenceUi.mono(ReferenceUi.workspaceText(a,e.optString("host")+":"+e.optInt("port"),ReferenceUi.SECONDARY_SIZE,ReferenceUi.inkPrimary(),false));
    epVal.setTextIsSelectable(true);
    epWell.addView(epVal,new LinearLayout.LayoutParams(-1,-2));
    epBlock.addView(epWell,new LinearLayout.LayoutParams(-1,-2));
    kvCard.addView(epBlock,new LinearLayout.LayoutParams(-1,-2));
    LinearLayout verifyHint=ReferenceUi.modalWarning(a,"info","尚无已连接窗口","此出口尚无已连接窗口。保存窗口配置并连接后即可核验。");
    verifyHint.setVisibility(View.GONE);
    LinearLayout.LayoutParams vhParams=new LinearLayout.LayoutParams(-1,-2);vhParams.topMargin=dp(10);
    d.body.addView(verifyHint,vhParams);
    ReferenceUi.modalSection(d.body,"操作");
    LinearLayout actions=ReferenceUi.modalGroup(a);
    ReferenceUi.modalRowAction(actions,"share","分享出口",false,()->{d.dismiss();NetworkShareUi.manual(a,e);});
    ReferenceUi.modalRowAction(actions,"new","编辑出口",false,()->{d.dismiss();exitForm(e,null);});
    d.body.addView(actions,new LinearLayout.LayoutParams(-1,-2));
    LinearLayout dangerCard=ReferenceUi.modalActionCard(a);
    ReferenceUi.modalRowAction(dangerCard,"trash","删除出口",true,()->{d.dismiss();deleteExit(e);});
    LinearLayout.LayoutParams dpCard=new LinearLayout.LayoutParams(-1,-2);dpCard.topMargin=dp(10);
    d.body.addView(dangerCard,dpCard);
    d.buttons("关闭",d::dismiss,"核验出口",()->{
      List<Integer> owners=new ArrayList<>();for(int i=0;i<ui.windows.length();i++){WindowNetworkState s=ui.state(ui.windows.optJSONObject(i));if(s.internal&&s.connected&&ui.manualReference(s.config,e.optString("id")))owners.add(s.slot);}
      if(owners.isEmpty()){verifyHint.setVisibility(View.VISIBLE);ReferenceUi.hapticTick(d.root);d.resize();return;}d.dismiss();ui.operate(owners.get(0),"verify");
    });d.show();
  }

  void deleteExit(JSONObject exit){
    String id=exit.optString("id");ReferenceUi.Modal d=new ReferenceUi.Modal(a,"删除固定出口？").hideClose();
    d.body.addView(ReferenceUi.modalImpactPair(a,
        "将从资源库移除“"+exit.optString("name")+"”","当前有 "+ui.uses(id)+" 个窗口引用了此固定出口；下次编辑网络时需要重新选择出口。",
        "当前运行线路不受影响","正在运行的窗口继续沿用原线路，不会断开连接。"),new LinearLayout.LayoutParams(-1,-2));
    TextView error=ReferenceUi.modalErrorBanner(d.body);
    d.buttons("取消",d::dismiss,"删除出口",()->editCatalog(d,error,fresh->fresh.deleteExit(id),null));d.show();
  }
}
