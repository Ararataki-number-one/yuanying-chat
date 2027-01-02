package local.pocketchat;

import android.app.Activity;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONArray;
import org.json.JSONObject;

/** Preserves the original deadline, cache guards and generation-bound catalog publication. */
final class NetworkCatalogUi {
  private final NetworkWorkspaceUi ui;
  private final Activity a;

  NetworkCatalogUi(NetworkWorkspaceUi ui){
    this.ui=ui;
    this.a=ui.a;
  }

  int selectableExitNodes(JSONObject source){return selectableExitNodesCount(source);}
  static int selectableExitNodesCount(JSONObject source){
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

  void loadPool(String role,JSONObject subscription,boolean update,boolean requireCached,NetworkWorkspaceUi.PoolCompletion completion){
    String id=subscription.optString("id"),address=subscription.optString("url");
    long revision=subscription.optLong("addressRevision");
    AtomicReference<NetworkCatalog.RefreshToken> pending=new AtomicReference<>();
    SubscriptionTask.start("read",SubscriptionTask.REFRESH_MS,ui.main::post,task->{
      NetworkCatalog fresh=NetworkWorkspaceUi.openCatalog(a,task);
      JSONObject row=fresh.subscription(role,id);
      if(row==null)throw new SubscriptionTask.Failure("[read] 无法读取当前订阅，请重新打开网络库");
      if(NetworkCatalog.local(row))throw new SubscriptionTask.Failure("[read] 本地节点无需更新，缓存缺失时请重新导入");
      byte[] cached=update?null:fresh.cache(row);
      if(requireCached&&(cached==null||!address.equals(row.optString("url"))||revision!=row.optLong("addressRevision")))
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
      boolean ok=error.isEmpty();
      if(ok){ui.catalog=latest;ui.reload();ui.render();}
      completion.done(ok,error);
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

}
