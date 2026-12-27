package local.pocketchat;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import java.io.File;
import java.io.RandomAccessFile;
import java.nio.channels.FileLock;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import org.json.*;

/** A disposable, app-private search projection. Only the source catalog and library can open a result. */
final class PocketMemoryStore {
  private static final ExecutorService IO=Executors.newSingleThreadExecutor(r->new Thread(r,"pocket-memory"));
  private static final Handler MAIN=new Handler(Looper.getMainLooper());
  private static final int MAX_ROWS=Profiles.MAX*(2+BrowserLibrary.limit("bookmarks")+BrowserLibrary.limit("history"));
  private static String path(Context app){return new File(app.getFilesDir(),"pocket_memory.sqlite3").getAbsolutePath();}

  private static final class Entry {
    final JSONObject record,owner;
    final String id,url;
    Entry(JSONObject owner,String kind,String title,String body,String url,long time){
      this.owner=owner;
      this.url=url;
      String env=owner.optString("environmentId");
      id=Sha256.hash(EnvironmentPresentation.key(owner)+"|"+kind+"|"+url);
      // Index only the host. Never copy query strings, fragments or full links into FTS.
      String host=url.isEmpty()?"":android.net.Uri.parse(url).getHost();
      if(host==null)host="";
      if(!url.isEmpty()&&(title.equals(url)||title.contains("://")))title=host;
      record=J.obj("id",id,"env_id",env,"kind",kind,"title",title,"url",host,"body",body,
          "tags",owner.optString("group")+" "+owner.optString("name"),"updated_at",time/1000L,
          "pinned","env".equals(kind)&&owner.optBoolean("favorite"));
    }
    boolean matches(JSONObject stored){
      for(Iterator<String> keys=record.keys();keys.hasNext();){
        String key=keys.next();
        if(!record.optString(key).equals(stored.optString(key)))return false;
      }
      return true;
    }
  }

  private static Map<String,Entry> sources(Context app){
    Map<String,Entry> next=new LinkedHashMap<>();
    JSONArray rows=ProfileCatalog.get(app).list();
    for(int i=0;i<rows.length();i++){
      JSONObject row=rows.optJSONObject(i);
      if(!EnvironmentWorkspacePolicy.eligible(row)||row.optString("environmentId").isEmpty())continue;
      String name=row.optString("name"),notes=row.optString("notes").trim();
      Entry env=new Entry(row,"env",name,"","",row.optLong("opened"));
      next.put(env.id,env);
      if(!notes.isEmpty()){
        Entry note=new Entry(row,"note",name,notes,"",row.optLong("opened"));
        next.put(note.id,note);
      }
      BrowserLibrary library=new BrowserLibrary(Profiles.context(app,row.optInt("slot")));
      for(String key:new String[]{"bookmarks","history"}){
        JSONArray items=library.list(key);
        for(int n=0;n<items.length();n++){
          JSONObject source=items.optJSONObject(n);
          String url=source.optString("url");
          Entry item=new Entry(row,"history".equals(key)?key:"bookmark",source.optString("title"),
              "",url,source.optLong("time"));
          next.put(item.id,item);
        }
      }
    }
    return next;
  }

  // Serialize the read/diff/write cycle across all eight processes. SQLite itself owns WAL locking.
  private static int reconcile(Context app,boolean rebuild){
    return reconcile(app,rebuild,null);
  }
  private static int reconcile(Context app,boolean rebuild,Search session){
    String db=path(app);
    try(RandomAccessFile guard=new RandomAccessFile(db+".sync","rw");FileLock lock=guard.getChannel().lock()){
      Map<String,Entry> snapshot=sources(app);
      Map<String,Entry> pending=new HashMap<>(snapshot);
      if(rebuild)PocketRustCore.clearFallbackMemory(db);
      JSONArray old=PocketRustCore.memorySearch(db,null,null,"",MAX_ROWS);
      if(old==null)return -1;
      for(int i=0;i<old.length();i++){
        JSONObject saved=old.getJSONObject(i);
        String id=saved.getString("id");
        Entry item=pending.get(id);
        if(item==null){
          if(!PocketRustCore.memoryDelete(db,id))return -1;
        }else if(!rebuild&&item.matches(saved))pending.remove(id);
      }
      for(Entry item:pending.values()){
        if(!PocketRustCore.memoryUpsert(db,item.record.toString()))return -1;
      }
      int total=count(app);
      if(session!=null&&total>=0)session.current=snapshot;
      return total;
    }catch(Exception unavailable){return -1;}
  }

  static int count(Context app){
    JSONObject stats=PocketRustCore.memoryStats(path(app),null);
    return stats==null?-1:stats.optInt("total",-1);
  }
  // Bursts of page title changes and bookmark imports need just one queued diff.
  private static final java.util.concurrent.atomic.AtomicBoolean scheduled=new java.util.concurrent.atomic.AtomicBoolean();
  static void refresh(Context context,Consumer<Integer> callback){
    Context app=Profiles.global(context);
    if(callback==null&&scheduled.getAndSet(true))return;
    IO.execute(()->{
      if(callback==null)scheduled.set(false);
      int total=reconcile(app,false);
      if(callback!=null)MAIN.post(()->callback.accept(total));
    });
  }
  static void rebuild(Context context,Runnable done){
    Context app=Profiles.global(context);
    IO.execute(()->{
      int total=reconcile(app,true);
      MAIN.post(()->{
        Toast.makeText(app,total<0?"索引重建失败，请重试":"已重建 "+total+" 条索引",Toast.LENGTH_SHORT).show();
        done.run();
      });
    });
  }
  static String summary(int total){
    return PocketRustCore.statusSummary()+"\n"+(PocketRustCore.isNativeActive()?"SQLite FTS5":"Java 搜索")
        +(total<0?" 暂不可用":" · 已索引 "+total+" 条");
  }
  static void status(Context context,Consumer<String> callback){refresh(context,n->callback.accept(summary(n)));}

  static final class Hit {
    final String id,kind,title,detail;
    final JSONObject owner;
    Hit(Entry entry){
      id=entry.id;
      owner=entry.owner;
      kind=entry.record.optString("kind");
      String name=owner.optString("name");
      title="note".equals(kind)?entry.record.optString("body"):entry.record.optString("title");
      detail=entry.url.isEmpty()?("env".equals(kind)?owner.optString("group"):name):
          name+" · "+entry.record.optString("url");
    }
    String label(){
      switch(kind){case "note":return "速记";case "history":return "历史";case "bookmark":return "书签";default:return "环境";}
    }
    void open(Activity activity){
      Context app=Profiles.global(activity);
      IO.execute(()->{
        Entry source=lookup(app,id);
        MAIN.post(()->{
          if(activity.isDestroyed()||activity.isFinishing())return;
          int slot=owner.optInt("slot");
          if(source!=null&&EnvironmentWorkspacePolicy.sameIdentity(owner,ProfileCatalog.get(app).item(slot))){
            if("note".equals(kind)&&activity instanceof WindowHomeActivity){
              ((WindowHomeActivity)activity).metadata(source.owner);
              return;
            }
            Intent target=EnvironmentOverviewUi.browserOpening(activity,slot);
            if(!source.url.isEmpty()&&BrowserAddressPolicy.allowed(source.url))target.putExtra("url",source.url);
            if(EnvironmentOverviewUi.matchesBrowserRequest(target,WindowHomeActivity.selectionIdentity(owner))){
              ProfileCatalog.get(app).opened(slot);
              activity.startActivity(target);
              return;
            }
          }
          Toast.makeText(activity,"记录已变化，请重新搜索",Toast.LENGTH_SHORT).show();
        });
      });
    }
  }
  private static Entry lookup(Context app,String id){
    try{return sources(app).get(id);}catch(RuntimeException unavailable){return null;}
  }

  /** A session lives only as long as the search UI. Discard superseded work and stale callbacks. */
  static final class Search {
    private final Context app;
    private volatile int generation;
    private Map<String,Entry> current;
    Search(Context context){
      app=Profiles.global(context);
      IO.execute(()->{
        reconcile(app,false,this);
      });
    }
    void close(){generation++;}
    void query(String query,String kind,java.util.function.BiConsumer<List<Hit>,PocketRustCore.MemoryError> callback){
      int token=++generation;
      IO.execute(()->{
        if(token!=generation)return;
        PocketRustCore.MemoryResult<JSONArray> result=PocketRustCore.searchResult(path(app),null,kind,query.trim(),60);
        if (current == null && result.value != null && reconcile(app,false,this) >= 0) {
          result=PocketRustCore.searchResult(path(app),null,kind,query.trim(),60);
        }
        PocketRustCore.MemoryError error = current == null && result.value != null
            ? PocketRustCore.MemoryError.STORAGE_FAILURE : result.error;
        JSONArray found=current == null ? null : result.value;
        List<Hit> hits=new ArrayList<>();
        if(found!=null)for(int i=0;i<found.length();i++){
          JSONObject row=found.optJSONObject(i);
          Entry item=current.get(row.optString("id"));
          if(item!=null&&item.matches(row))hits.add(new Hit(item));
        }
        MAIN.post(()->{if(token==generation)callback.accept(hits,error);});
      });
    }
  }
}