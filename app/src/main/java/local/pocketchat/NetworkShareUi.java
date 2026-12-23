package local.pocketchat;

import android.app.Activity;import android.content.*;import android.net.Uri;import android.widget.*;
import org.json.*;

/** Scope is selected before storage; a partial route remains a route until explicit narrowing. */
final class NetworkShareUi {
  interface Load { NetworkShareCodec.Bundle run()throws Exception; }
  interface RouteLoad { Prepared run()throws Exception; }
  interface AddressLoad { String run()throws Exception; }
  static final String WARNING="配置包含代理连接凭据，请仅分享给信任的人。";
  static final class Prepared {
    final String name,scope;final JSONObject[] nodes=new JSONObject[2];final String[] keys={"",""};final boolean[] verified=new boolean[2];
    final NetworkSharePreparation.Failure[] problems=new NetworkSharePreparation.Failure[2];
    NetworkSharePreparation.Frozen frozen;String subscriptionUrl="";
    Prepared(String name){this(name,"route");}
    Prepared(String name,String scope){this.name=name;this.scope=scope;}
    Prepared(NetworkShareCodec.Bundle b){this(b.name,b.kind);nodes[0]=b.entry;nodes[1]=b.exit;subscriptionUrl=b.subscriptionUrl;}
    boolean wants(int i){return "route".equals(scope)||(i==0?"entry":"exit").equals(scope);}
    boolean complete(){for(int i=0;i<2;i++)if(wants(i)&&(!verified[i]||nodes[i]==null&&(i!=0||subscriptionUrl.isEmpty())))return false;return true;}
  }
  static String side(int i){return i==0?"入口":"出口";}
  static NetworkSharePreparation.Failure problem(String stage,String code,int i){return NetworkSharePreparation.fail(stage,code,i==0?"entry":"exit");}
  static String readFailure(int index,Exception error){return problem("SUBSCRIPTION_CACHE","UNREADABLE",index).shortReason();}
  static JSONObject selected(NetworkCatalog catalog,JSONObject source,byte[] bytes,String name,String role,String key)throws Exception {
    JSONObject cached=null;try{cached=catalog.shareCandidate(source,bytes,name,key);}catch(Exception optional){}
    return cached==null?NetworkShareCodec.extract(bytes,name,role):NetworkShareCodec.node(cached,NetworkCatalog.EXIT.equals(role));
  }
  static void manual(Activity a,JSONObject row){final JSONObject frozen;try{frozen=(JSONObject)NetworkShareJson.copy(row);}catch(Exception invalid){ReferenceUi.message(a,"分享出口",problem("PARAMETER_CHECK","UNSUPPORTED",1).shortReason());return;}
    prepare(a,()->{try{JSONObject n=NetworkShareCodec.manual(frozen);return new NetworkShareCodec.Bundle(n.getString("name"),null,n);}catch(Exception invalid){throw problem("PARAMETER_CHECK","UNSUPPORTED",1);}},"","");}
  static void node(Activity a,JSONObject source,String name){
    final JSONObject row;try{row=(JSONObject)NetworkShareJson.copy(source);}catch(Exception invalid){ReferenceUi.message(a,"分享节点","配置暂时无法读取。");return;}
    String role=row.optString("role"),key=NetworkSourceSelection.fingerprint(row,name);int i=NetworkCatalog.EXIT.equals(role)?1:0;
    prepare(a,()->{
      if(!key.matches("[0-9a-f]{64}")||row.optBoolean("stale")||row.optLong("cacheAddressRevision")!=row.optLong("addressRevision"))throw problem("CONFIG_READ","VERSION_CHANGED",i);
      // The selected UI row names immutable source generations. Opening the whole
      // catalogue here would decrypt the opposite role as well.
      SecretStore store=new SecretStore(Profiles.context(a,0));String slot=row.optString("cacheSlot");if(slot.isEmpty())slot=NetworkCatalog.cacheSlot(row.optString("cacheUrl",row.optString("url")));
      byte[] bytes;try{bytes=store.get(slot);}catch(Exception failed){throw problem("SUBSCRIPTION_CACHE","UNREADABLE",i);}if(bytes==null)throw problem("SUBSCRIPTION_CACHE","ABSENT",i);
      JSONObject n=null;String index=row.optString("shareCacheSlot");if(!index.isEmpty())try{n=NetworkShareSnapshot.select(store.get(index),bytes,name,key);}catch(Exception optional){}
      try{n=n==null?NetworkShareCodec.extract(bytes,name,role):NetworkShareCodec.node(n,i==1);}catch(Exception failed){throw problem("NODE_EXTRACT","UNSUPPORTED",i);}
      return new NetworkShareCodec.Bundle(n.optString("name"),i==0?n:null,i==1?n:null);
    },i==0?key:"",i==1?key:"");
  }
  static void nodeMenu(Activity a,JSONObject source,String name){
    ReferenceUi.Modal d=new ReferenceUi.Modal(a,NetworkWorkspaceUi.nodeName(name)).asSheet();boolean entry=!NetworkCatalog.EXIT.equals(source.optString("role"));String title=entry?"仅分享此节点":"分享出口";
    LinearLayout actions=ReferenceUi.modalGroup(a);
    if(entry){final String url=source.optString("url");ReferenceUi.modalRowAction(actions,"globe","分享入口订阅",false,()->{d.dismiss();subscription(a,()->NetworkShareSelection.subscriptionUrl(url));});}
    JSONObject detail=NetworkSourceSelection.byName(source,name);String available=detail==null?"":detail.optString("shareAvailability");
    if(available.equals("unsupported-format")){
      if(actions.getChildCount()>0)d.body.addView(actions,new LinearLayout.LayoutParams(-1,-2));
      LinearLayout info=ReferenceUi.modalInfo(a,"info","暂不支持独立分享","此来源可以连接，但暂不支持独立分享。分享支持 Clash / Mihomo YAML 单节点；URI 或 Base64 来源请使用提供方的单节点配置。");
      LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(-1,-2);if(actions.getChildCount()>0)ip.topMargin=DesignUi.dp(a,10);
      d.body.addView(info,ip);
    }else{
      ReferenceUi.modalRowAction(actions,"share",title,false,()->{d.dismiss();node(a,source,name);});
      d.body.addView(actions,new LinearLayout.LayoutParams(-1,-2));
      if(available.equals("unsupported-node"))ReferenceUi.modalFooterNote(d.body,"将重新提取并检查所选节点；原线路不会改变。");
      else if(available.equals("budget")||available.equals("unavailable"))ReferenceUi.modalFooterNote(d.body,"分享时会单独读取并核验所选节点。");
    }
    d.show();
  }
  static void route(Activity a,WindowNetworkState state){
    final EnvironmentSpec.Identity owner;try{owner=new EnvironmentSpec.Identity(state.slot,(int)state.environmentGeneration,state.environmentId);}catch(Exception invalid){ReferenceUi.message(a,"分享线路","环境已变化，请重新打开网络设置。");return;}
    ReferenceUi.Modal wait=new ReferenceUi.Modal(a,"分享线路");wait.body.addView(DesignUi.modalProgress(a,"正在读取可选配置…",""));wait.buttons("取消",wait::dismiss,"",()->{});wait.show();
    NetworkWorkspaceUi.libraryWork(()->{JSONArray sources=NetworkShareSelection.describe(Profiles.context(a,owner.slot),owner);a.runOnUiThread(()->{if(a.isDestroyed()||!wait.isShowing())return;wait.dismiss();choose(a,state,owner,sources);});});
  }
  static void choose(Activity a,WindowNetworkState state,EnvironmentSpec.Identity owner,JSONArray sources){
    ReferenceUi.Modal d=new ReferenceUi.Modal(a,"分享线路").asSheet();
    boolean entryOnly=NativeNetwork.entryOnlyExit(state.config);
    d.note(entryOnly?"当前为单入口线路，可直接分享入口订阅地址。":"入口订阅只分享地址；整条线路包含入口订阅地址与固定出口，无需选择入口节点。");
    final String[] scope={entryOnly?"entry":"route"};final int[] selected={0};
    final String[] scopeKeys=entryOnly?new String[]{"entry"}:new String[]{"entry","exit","route"};
    final String[] scopeLabels=entryOnly?new String[]{"入口订阅（推荐）"}:new String[]{"入口订阅","固定出口","整条线路（推荐）"};
    final String[] scopeHints=entryOnly?new String[]{"仅分享当前入口订阅地址"}:new String[]{"仅分享入口订阅地址","仅分享当前固定出口节点","同时分享入口订阅与固定出口"};
    ReferenceUi.modalSection(d.body,"分享范围");
    LinearLayout scopeGroup=ReferenceUi.modalGroup(a);
    final Runnable[] renderScopes={null};
    renderScopes[0]=()->{
      scopeGroup.removeAllViews();
      for(int i=0;i<scopeKeys.length;i++){
        final String key=scopeKeys[i];
        ReferenceUi.modalChoice(scopeGroup,scopeLabels[i],scopeHints[i],key.equals(scope[0]),()->{scope[0]=key;renderScopes[0].run();});
      }
    };
    renderScopes[0].run();
    d.body.addView(scopeGroup,new LinearLayout.LayoutParams(-1,-2));
    JSONArray usable=new JSONArray();JSONObject saved=null;for(int i=0;i<sources.length();i++){JSONObject s=sources.optJSONObject(i);if(s!=null&&"saved".equals(s.optString("source")))saved=s;}usable.put(saved==null?J.obj("source","saved","unavailable",true):saved);for(int i=0;i<sources.length();i++){JSONObject s=sources.optJSONObject(i);if(s!=null&&"running".equals(s.optString("source"))&&state.connected)usable.put(s);}
    if(usable.length()==0){d.body.addView(ReferenceUi.modalWarning(a,"info","配置暂不可读取","已保存的配置暂时无法读取，请刷新网络设置后重试。"),new LinearLayout.LayoutParams(-1,-2));d.show();return;}
    ReferenceUi.modalSection(d.body,"配置快照");
    LinearLayout versionGroup=ReferenceUi.modalGroup(a);
    final Runnable[] renderVersions={null};
    renderVersions[0]=()->{
      versionGroup.removeAllViews();
      for(int i=0;i<usable.length();i++){
        final int idx=i;JSONObject s=usable.optJSONObject(i);
        boolean unavail=s.optBoolean("unavailable");
        String title="saved".equals(s.optString("source"))?"已保存的配置（默认）":"正在运行的配置";
        String sub=unavail?"暂不可读取":"版本 v"+s.optLong("savedRevision");
        ReferenceUi.modalChoice(versionGroup,title,sub,selected[0]==idx,()->{
          selected[0]=idx;
          if(d.primary()!=null)d.primary().setEnabled(!unavail);
          renderVersions[0].run();
        });
      }
    };
    renderVersions[0].run();
    d.body.addView(versionGroup,new LinearLayout.LayoutParams(-1,-2));
    if(usable.length()>1&&!usable.optJSONObject(0).optString("configurationFingerprint").equals(usable.optJSONObject(1).optString("configurationFingerprint"))){
      ReferenceUi.modalFooterNote(d.body,"已保存的配置与正在运行的配置不同；本次只导出所选来源的同一版本。");
    }
    d.buttons("取消",d::dismiss,"准备分享",()->{JSONObject s=usable.optJSONObject(selected[0]);if(s==null||s.optBoolean("unavailable"))return;NetworkSharePreparation.Request request=new NetworkSharePreparation.Request(owner,s.optString("source"),scope[0],s.optString("version"),"");d.dismiss();chooseEntry(a,request);});d.show();d.primary().setEnabled(!usable.optJSONObject(0).optBoolean("unavailable"));
  }
  static void chooseEntry(Activity a,NetworkSharePreparation.Request request){
    if("entry".equals(request.scope)){subscription(a,()->subscriptionSnapshot(a,request));return;}
    if("route".equals(request.scope)&&(request.entry.isEmpty()||NetworkSharePreparation.ADDRESS_ONLY.equals(request.entry))){prepare(a,request.subscription());return;}
    chooseNodeEntry(a,request);
  }
  static void chooseNodeEntry(Activity a,NetworkSharePreparation.Request request){
    if(!request.wants(0)){prepare(a,request);return;}
    ReferenceUi.Modal wait=new ReferenceUi.Modal(a,"准备分享");wait.body.addView(DesignUi.modalProgress(a,"正在读取所选入口…",""));wait.buttons("取消",wait::dismiss,"",()->{});wait.show();
    NetworkWorkspaceUi.libraryWork(()->{try{JSONArray options=NetworkShareSelection.entryChoices(Profiles.context(a,request.owner.slot),request);a.runOnUiThread(()->{if(a.isDestroyed()||!wait.isShowing())return;wait.dismiss();if(options.length()<=1){prepare(a,options.length()==1?request.entry(options.optJSONObject(0).optString("name")):request);return;}
      ReferenceUi.Modal picker=new ReferenceUi.Modal(a,"选择本次分享的入口").asSheet();
      LinearLayout group=ReferenceUi.modalGroup(a);
      for(int i=0;i<options.length();i++){
        final String rawName=options.optJSONObject(i).optString("name");
        ReferenceUi.modalChoice(group,NetworkWorkspaceUi.nodeName(rawName),"",false,()->{picker.dismiss();prepare(a,request.entry(rawName));});
      }
      picker.body.addView(group,new LinearLayout.LayoutParams(-1,-2));
      picker.show();});}
      catch(Exception failed){a.runOnUiThread(()->{if(a.isDestroyed()||!wait.isShowing())return;if("route".equals(request.scope)){wait.dismiss();prepare(a,request);}else failure(a,wait,NetworkSharePreparation.fail("CONFIG_READ","UNREADABLE","entry"));});}});
  }
  static void subscription(Activity a,AddressLoad load){
    ReferenceUi.Modal wait=new ReferenceUi.Modal(a,"分享入口订阅");wait.body.addView(DesignUi.modalProgress(a,"正在读取订阅地址…",""));wait.buttons("取消",wait::dismiss,"",()->{});wait.show();
    NetworkWorkspaceUi.<Runnable>readSource(a,task->{
      try{
        String address=load.run();
        return ()->{wait.dismiss();shareAddress(a,address,load);};
      }catch(NetworkSharePreparation.Failure typed){return ()->failure(a,wait,typed);}
      catch(Exception unavailable){return ()->failure(a,wait,problem("CONFIG_READ","UNREADABLE",0));}
    },(present,reason)->{
      if(a.isDestroyed()||a.isFinishing()||!wait.isShowing())return;
      if(reason.isEmpty()){present.run();return;}
      wait.body.removeAllViews();wait.note(reason);
      wait.buttons("关闭",wait::dismiss,"",()->{});wait.resize();
    });
  }
  static String subscriptionSnapshot(Activity a,NetworkSharePreparation.Request request)throws Exception {
    java.util.concurrent.CompletableFuture<String> result=new java.util.concurrent.CompletableFuture<>();
    NetworkBridge.shareSnapshot(a,request.address(),(frozen,failed)->{try{if(failed!=null)throw failed;NetworkSharePreparation.Part part=frozen.parts[0];if(part==null||part.failure!=null)throw part==null?problem("CONFIG_READ","UNREADABLE",0):part.failure;result.complete(NetworkShareSelection.subscriptionUrl(part.selection.optString("subscriptionUrl")));}catch(Exception unavailable){result.completeExceptionally(unavailable);}});
    try{return result.get(15,java.util.concurrent.TimeUnit.SECONDS);}catch(java.util.concurrent.ExecutionException error){Throwable cause=error.getCause();if(cause instanceof NetworkSharePreparation.Failure){NetworkSharePreparation.Failure failure=(NetworkSharePreparation.Failure)cause;throw problem(failure.stage,failure.code,0);}throw problem("CONFIG_READ","UNREADABLE",0);}
  }
  static void shareAddress(Activity a,String address,AddressLoad load){
    ReferenceUi.Modal d=new ReferenceUi.Modal(a,"分享入口订阅").asSheet();
    d.body.addView(ReferenceUi.modalWarning(a,"shield","凭据安全提示","仅分享订阅地址，不包含单个节点配置。订阅链接可能包含访问凭据，请仅分享给信任的人。"),new LinearLayout.LayoutParams(-1,-2));
    LinearLayout wellCard=ReferenceUi.modalGroup(a);
    wellCard.setPadding(DesignUi.dp(a,14),DesignUi.dp(a,12),DesignUi.dp(a,14),DesignUi.dp(a,12));
    LinearLayout well=DesignUi.column(a);well.setBackground(new ReferenceUi.RecessedBoxDrawable(a,12f));
    well.setPadding(DesignUi.dp(a,12),DesignUi.dp(a,10),DesignUi.dp(a,12),DesignUi.dp(a,10));
    TextView value=ReferenceUi.mono(ReferenceUi.workspaceText(a,address,12,ReferenceUi.inkPrimary(),false));
    value.setTextIsSelectable(true);well.addView(value,new LinearLayout.LayoutParams(-1,-2));
    wellCard.addView(well,new LinearLayout.LayoutParams(-1,-2));
    LinearLayout.LayoutParams wp=new LinearLayout.LayoutParams(-1,-2);wp.topMargin=DesignUi.dp(a,10);
    d.body.addView(wellCard,wp);
    TextView error=ReferenceUi.modalErrorBanner(d.body);
    LinearLayout actions=ReferenceUi.modalActionCard(a);
    ReferenceUi.modalRowAction(actions,"clipboard","复制订阅地址",false,()->addressAction(a,d,address,load,error,()->{ReferenceUi.hapticConfirm(d.root);((ClipboardManager)a.getSystemService(Context.CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("入口订阅",address));d.dismiss();}));
    LinearLayout.LayoutParams ap=new LinearLayout.LayoutParams(-1,-2);ap.topMargin=DesignUi.dp(a,10);
    d.body.addView(actions,ap);
    d.buttons("取消",d::dismiss,"分享订阅地址",()->addressAction(a,d,address,load,error,()->{Intent send=new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,address);a.startActivity(Intent.createChooser(send,"分享入口订阅"));d.dismiss();}));d.show();
  }
  static void addressAction(Activity a,ReferenceUi.Modal d,String address,AddressLoad load,TextView error,Runnable action){
    if(!d.isShowing()||!d.primary().isEnabled())return;
    d.primary().setEnabled(false);error.setVisibility(TextView.GONE);
    NetworkWorkspaceUi.<String>readSource(a,task->{
      try{
        if(!address.equals(load.run()))throw problem("CONFIG_READ","VERSION_CHANGED",0);
        return "";
      }catch(NetworkSharePreparation.Failure typed){return "[read] "+typed.shortReason();}
      catch(Exception unavailable){return "[read] 订阅地址暂时无法读取，请重新打开分享。";}
    },(changed,reason)->{
      if(a.isDestroyed()||a.isFinishing()||!d.isShowing())return;
      d.primary().setEnabled(true);
      String message=reason.isEmpty()?changed:reason;
      if(message.isEmpty()){
        try{action.run();return;}catch(Throwable unavailable){message="无法复制或分享订阅地址，请重试。";}
      }
      error.setText(message);error.setVisibility(TextView.VISIBLE);d.resize();
    });
  }
  static void prepare(Activity a,NetworkSharePreparation.Request request){
    ReferenceUi.Modal wait=new ReferenceUi.Modal(a,"准备分享");wait.note("正在读取所选配置…");wait.buttons("取消",wait::dismiss,"",()->{});wait.show();
    NetworkBridge.shareSnapshot(a,request,(frozen,failed)->{if(a.isDestroyed()||!wait.isShowing())return;if(failed!=null){failure(a,wait,failed);return;}
      // Local imported nodes have no subscription address. Retain their explicit
      // node-based export without turning a real subscription into a single node.
      NetworkSharePreparation.Part entry=frozen.parts[0];if("route".equals(request.scope)&&NetworkSharePreparation.ADDRESS_ONLY.equals(request.entry)&&entry!=null&&entry.selection!=null&&entry.selection.optString("subscriptionUrl").startsWith("pocketnet:")&&entry.failure!=null&&"NO_SUBSCRIPTION_ADDRESS".equals(entry.failure.code)){wait.dismiss();chooseNodeEntry(a,request.entry(""));return;}
      Prepared p=new Prepared(frozen.name,request.scope);p.frozen=frozen;extract(a,wait,p,-1);
    });
  }
  static void extract(Activity a,ReferenceUi.Modal wait,Prepared p,int only){NetworkWorkspaceUi.libraryWork(()->{for(int i=0;i<2;i++)if(p.wants(i)&&(only<0||only==i)){
    NetworkSharePreparation.Part part=p.frozen.parts[i];p.nodes[i]=null;p.verified[i]=false;p.problems[i]=part==null?problem("CONFIG_READ","ABSENT",i):part.failure;if(p.problems[i]!=null)continue;
    try{if(i==0&&NetworkSharePreparation.ADDRESS_ONLY.equals(p.frozen.request.entry)){p.subscriptionUrl=NetworkShareSelection.subscriptionUrl(part.selection.optString("subscriptionUrl"));p.verified[i]=true;}
      else if(part.selection.optJSONObject("manual")!=null)p.nodes[i]=NetworkShareCodec.manual(part.selection.getJSONObject("manual"));else p.nodes[i]=NetworkShareCodec.extract(part.bytes,part.selection.getString("name"),i==0?"entry":"exit");p.keys[i]=part.selection.optString("key");}
    catch(Exception invalid){p.problems[i]=problem(part.selection.optJSONObject("manual")!=null?"PARAMETER_CHECK":"NODE_EXTRACT","UNSUPPORTED",i);}
    }a.runOnUiThread(()->verifyPrepared(a,wait,p,0,p.keys[0],p.keys[1]));});}
  static void prepare(Activity a,Load load,String entryKey,String exitKey){prepareRoute(a,()->new Prepared(load.run()),entryKey,exitKey);}
  static void prepareRoute(Activity a,RouteLoad load,String entryKey,String exitKey){
    ReferenceUi.Modal wait=new ReferenceUi.Modal(a,"准备分享");wait.note("正在读取所选节点…");wait.buttons("取消",wait::dismiss,"",()->{});wait.show();
    NetworkWorkspaceUi.libraryWork(()->{try{Prepared p=load.run();a.runOnUiThread(()->{if(!a.isDestroyed()&&wait.isShowing())verifyPrepared(a,wait,p,0,entryKey,exitKey);});}catch(Exception error){a.runOnUiThread(()->failure(a,wait,error instanceof NetworkSharePreparation.Failure?(NetworkSharePreparation.Failure)error:NetworkSharePreparation.fail("CONFIG_READ","UNREADABLE","")));}});
  }
  static void verify(Activity a,ReferenceUi.Modal wait,NetworkShareCodec.Bundle b,int index,String entryKey,String exitKey){verifyPrepared(a,wait,new Prepared(b),index,entryKey,exitKey);}
  static boolean alive(Activity a,Prepared p){if(a.isDestroyed())return false;try{return p.frozen==null||ProfileCatalog.get(a).identity(p.frozen.request.owner.slot).equals(p.frozen.request.owner);}catch(Exception changed){return false;}}
  static void verifyPrepared(Activity a,ReferenceUi.Modal wait,Prepared p,int index,String entryKey,String exitKey){
    if(!alive(a,p)||!wait.isShowing())return;
    if(index==2){wait.dismiss();show(a,p);return;}
    JSONObject node=p.nodes[index];String expected=index==0?entryKey:exitKey;p.keys[index]=expected;if(!p.wants(index)||node==null||p.verified[index]){verifyPrepared(a,wait,p,index+1,entryKey,exitKey);return;}
    byte[] provider;try{node=NetworkShareCodec.node(node,index==1);p.nodes[index]=node;provider=NetworkShareCodec.provider(node);}catch(Exception invalid){p.nodes[index]=null;p.problems[index]=problem("PARAMETER_CHECK","UNSUPPORTED",index);verifyPrepared(a,wait,p,index+1,entryKey,exitKey);return;}
    NativeNetwork.previewSubscription(a,index==0?NetworkCatalog.ENTRY:NetworkCatalog.EXIT,"",provider,(ok,msg,names,details,bytes)->{
      if(!alive(a,p)||!wait.isShowing())return;JSONObject detail=details==null?null:details.optJSONObject(0);
      if(!ok||names==null||names.length()!=1||details==null||details.length()!=1||detail==null||detail.optInt("configFingerprintVersion")!=1){p.nodes[index]=null;p.problems[index]=problem("PARAMETER_CHECK","NATIVE_REJECTED",index);}
      else if(!expected.isEmpty()&&!expected.equals(detail.optString("configFingerprint"))){p.nodes[index]=null;p.problems[index]=problem("PARAMETER_CHECK","IDENTITY_MISMATCH",index);}
      else{p.verified[index]=true;p.problems[index]=null;}
      verifyPrepared(a,wait,p,index+1,entryKey,exitKey);
    });
  }
  static void failure(Activity a,ReferenceUi.Modal wait,String ignored){failure(a,wait,NetworkSharePreparation.fail("CONFIG_READ","UNREADABLE",""));}
  static void failure(Activity a,ReferenceUi.Modal wait,NetworkSharePreparation.Failure f){if(a.isDestroyed()||!wait.isShowing())return;wait.body.removeAllViews();wait.note(f.shortReason());DesignUi.action(wait.body,"查看原因",false,()->ReferenceUi.message(a,"分享原因",f.diagnostic()));wait.buttons("关闭",wait::dismiss,"",()->{});wait.resize();}
  static void show(Activity a,Prepared p){
    if(!alive(a,p))return;if(p.complete()){try{NetworkShareCodec.Bundle bundle=p.subscriptionUrl.isEmpty()?new NetworkShareCodec.Bundle(p.name,p.nodes[0],p.nodes[1]):NetworkShareCodec.Bundle.subscription(p.name,p.subscriptionUrl,p.nodes[1]);show(a,bundle,"",p);}catch(Exception invalid){ReferenceUi.message(a,"分享线路","订阅地址暂时无法读取，请重新打开分享。");}return;}
    ReferenceUi.Modal d=new ReferenceUi.Modal(a,title(p.scope));if("route".equals(p.scope))d.note("整条线路暂未生成。");for(int i=0;i<2;i++)if(p.wants(i)){final int side=i;NetworkSharePreparation.Failure f=p.problems[i];if(p.verified[i]&&(p.nodes[i]!=null||i==0&&!p.subscriptionUrl.isEmpty())){d.note(NetworkShareUi.side(i)+"配置已准备好。");if(i==0&&!p.subscriptionUrl.isEmpty())DesignUi.action(d.body,"仅分享入口订阅",false,()->{d.dismiss();subscription(a,()->p.frozen==null?p.subscriptionUrl:subscriptionSnapshot(a,p.frozen.request));});else DesignUi.action(d.body,"仅分享"+NetworkShareUi.side(i),false,()->{d.dismiss();show(a,new NetworkShareCodec.Bundle(p.name,side==0?p.nodes[0]:null,side==1?p.nodes[1]:null),"",p);});}
      else{d.note(f==null?NetworkShareUi.side(i)+"暂时无法导出。":f.shortReason());if(f!=null)DesignUi.action(d.body,"查看"+NetworkShareUi.side(i)+"原因",false,()->ReferenceUi.message(a,"分享原因",f.diagnostic()));if(p.frozen!=null)DesignUi.action(d.body,"重试"+NetworkShareUi.side(i),false,()->{d.dismiss();retry(a,p,side);});}}
    d.buttons("关闭",d::dismiss,"",()->{});d.show();
  }
  static void retry(Activity a,Prepared p,int side){if(side==0&&p.frozen.request.entry.isEmpty()){chooseNodeEntry(a,p.frozen.request);return;}ReferenceUi.Modal wait=new ReferenceUi.Modal(a,"准备分享");wait.note("正在重试"+NetworkShareUi.side(side)+"…");wait.buttons("取消",wait::dismiss,"",()->{});wait.show();NetworkWorkspaceUi.libraryWork(()->{try{
      Context profile=Profiles.context(a,p.frozen.request.owner.slot);if(!NetworkShareSelection.current(profile,p.frozen.request))throw problem("CONFIG_READ","VERSION_CHANGED",side);NetworkSharePreparation.Part old=p.frozen.parts[side];if(old==null||old.failure!=null)p.frozen.parts[side]=NetworkShareSelection.retryPart(profile,p.frozen.request,side);a.runOnUiThread(()->{if(alive(a,p)&&wait.isShowing())extract(a,wait,p,side);});
    }catch(Exception changed){a.runOnUiThread(()->{if(alive(a,p)&&wait.isShowing()){p.problems[side]=problem("CONFIG_READ","VERSION_CHANGED",side);wait.dismiss();show(a,p);}});}});}
  static String title(String scope){return "route".equals(scope)?"分享整条线路":"entry".equals(scope)?"分享入口":"分享出口";}
  static void show(Activity a,NetworkShareCodec.Bundle bundle){show(a,bundle,"");}
  static void show(Activity a,NetworkShareCodec.Bundle bundle,String unavailable){show(a,bundle,unavailable,null);}
  static void show(Activity a,NetworkShareCodec.Bundle bundle,String unavailable,Prepared owner){
    NetworkWorkspaceUi.libraryWork(()->{try{String encoded=bundle.encode();a.runOnUiThread(()->export(a,bundle,encoded,owner));}catch(Exception invalid){a.runOnUiThread(()->ReferenceUi.message(a,title(bundle.kind),NetworkSharePreparation.fail("PARAMETER_CHECK","UNSUPPORTED","").shortReason()));}});
  }
  static void exportCurrent(Activity a,ReferenceUi.Modal dialog,NetworkShareCodec.Bundle bundle,Prepared owner,TextView error,Runnable action){
    if(a.isDestroyed()||!dialog.isShowing()||owner!=null&&!alive(a,owner)){error.setText("环境已变化，请重新打开分享。");return;}
    if(bundle.subscriptionUrl.isEmpty()||owner==null||owner.frozen==null){action.run();return;}
    dialog.primary().setEnabled(false);NetworkBridge.shareSnapshot(a,owner.frozen.request,(fresh,failure)->{
      if(a.isDestroyed()||!dialog.isShowing())return;dialog.primary().setEnabled(true);
      if(failure==null)for(int i=0;i<2;i++)if(owner.frozen.request.wants(i)&&(fresh==null||fresh.parts[i]==null||fresh.parts[i].selection==null||fresh.parts[i].failure!=null)){failure=fresh!=null&&fresh.parts[i]!=null&&fresh.parts[i].failure!=null?fresh.parts[i].failure:problem("CONFIG_READ","UNREADABLE",i);break;}
      if(failure!=null){error.setText(failure.shortReason());dialog.resize();return;}
      if(!bundle.subscriptionUrl.equals(fresh.parts[0].selection.optString("subscriptionUrl"))){error.setText("所选配置版本已变化，请重新打开分享。");dialog.resize();return;}
      action.run();
    });
  }
  static void export(Activity a,NetworkShareCodec.Bundle bundle,String encoded,Prepared owner){
    if(a.isDestroyed()||owner!=null&&!alive(a,owner))return;ReferenceUi.Modal d=new ReferenceUi.Modal(a,title(bundle.kind)).asSheet();
    d.body.addView(ReferenceUi.modalWarning(a,"shield","凭据安全提示",WARNING),new LinearLayout.LayoutParams(-1,-2));
    LinearLayout metaCard=ReferenceUi.modalGroup(a);
    ReferenceUi.modalFieldRow(metaCard,"分享内容",bundle.summary(),false);
    if(owner!=null&&owner.frozen!=null)ReferenceUi.modalFieldRow(metaCard,"配置来源",("saved".equals(owner.frozen.request.source)?"已保存的配置":"正在运行的配置")+" · 本次选定快照",false);
    LinearLayout.LayoutParams mp=new LinearLayout.LayoutParams(-1,-2);mp.topMargin=DesignUi.dp(a,10);
    d.body.addView(metaCard,mp);
    StringBuilder footerNote=new StringBuilder();
    if(!bundle.subscriptionUrl.isEmpty())footerNote.append("入口保留完整订阅地址，接收方导入后可更新订阅；复制和文件分享内容一致。");
    if(bundle.schemaVersion()==3)footerNote.append(footerNote.length()>0?"\n":"").append("请使用支持订阅线路分享的新版本导入此配置。");
    else if(bundle.schemaVersion()>1)footerNote.append(footerNote.length()>0?"\n":"").append("此配置需使用 2.0.17 或更新版本导入，以完整保留节点参数。");
    if(footerNote.length()>0)ReferenceUi.modalFooterNote(d.body,footerNote.toString());
    TextView error=ReferenceUi.modalErrorBanner(d.body);final NetworkSharePreparation.Failure[] latest={null};
    LinearLayout actions=ReferenceUi.modalGroup(a);
    ReferenceUi.modalRowAction(actions,"clipboard","复制配置文本",false,()->exportCurrent(a,d,bundle,owner,error,()->{if(owner!=null&&!alive(a,owner)){error.setText("环境已变化，请重新打开分享。");error.setVisibility(android.view.View.VISIBLE);return;}try{ReferenceUi.hapticConfirm(d.root);((ClipboardManager)a.getSystemService(Context.CLIPBOARD_SERVICE)).setPrimaryClip(ClipData.newPlainText("网络配置",encoded));d.dismiss();}catch(Exception failed){latest[0]=NetworkSharePreparation.fail("CLIPBOARD","UNREADABLE","");error.setText(latest[0].shortReason());error.setVisibility(android.view.View.VISIBLE);d.resize();}}));
    if("route".equals(bundle.kind)){
      if(!bundle.subscriptionUrl.isEmpty())ReferenceUi.modalRowAction(actions,"globe","仅分享入口订阅",false,()->{d.dismiss();subscription(a,()->owner!=null&&owner.frozen!=null?subscriptionSnapshot(a,owner.frozen.request):bundle.subscriptionUrl);});
      else ReferenceUi.modalRowAction(actions,"node","仅分享入口",false,()->{d.dismiss();show(a,new NetworkShareCodec.Bundle(bundle.name,bundle.entry,null),"",owner);});
      ReferenceUi.modalRowAction(actions,"node","仅分享出口",false,()->{d.dismiss();show(a,new NetworkShareCodec.Bundle(bundle.name,null,bundle.exit),"",owner);});
    }
    ReferenceUi.modalRowAction(actions,"info","查看失败诊断原因",false,()->{if(latest[0]!=null)ReferenceUi.message(a,"分享原因",latest[0].diagnostic());else ReferenceUi.message(a,"分享状态","当前未发生导出错误，可直接复制或分享文件。");});
    LinearLayout.LayoutParams ap=new LinearLayout.LayoutParams(-1,-2);ap.topMargin=DesignUi.dp(a,10);
    d.body.addView(actions,ap);
    d.buttons("取消",d::dismiss,"分享文件",()->exportCurrent(a,d,bundle,owner,error,()->{if(owner!=null&&!alive(a,owner)){error.setText("环境已变化，请重新打开分享。");error.setVisibility(android.view.View.VISIBLE);return;}d.primary().setEnabled(false);NetworkWorkspaceUi.libraryWork(()->{try{Uri uri=NetworkShareProvider.create(a,encoded);a.runOnUiThread(()->{if(a.isDestroyed()||!d.isShowing()||owner!=null&&!alive(a,owner))return;try{Intent send=new Intent(Intent.ACTION_SEND).setType(NetworkShareCodec.MIME).putExtra(Intent.EXTRA_STREAM,uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);send.setClipData(ClipData.newUri(a.getContentResolver(),"网络配置",uri));a.startActivity(Intent.createChooser(send,"分享网络配置"));d.dismiss();}catch(Exception failed){latest[0]=NetworkSharePreparation.fail("SYSTEM_SHARE","NO_TARGET","");error.setText(latest[0].shortReason());error.setVisibility(android.view.View.VISIBLE);d.primary().setEnabled(true);d.resize();}});}catch(Exception failed){a.runOnUiThread(()->{if(!a.isDestroyed()&&d.isShowing()){latest[0]=NetworkSharePreparation.fail("FILE_GENERATE","FILE_IO","");error.setText(latest[0].shortReason());error.setVisibility(android.view.View.VISIBLE);d.primary().setEnabled(true);d.resize();}});}});}));d.show();
  }
}
