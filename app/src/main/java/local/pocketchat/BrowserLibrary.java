package local.pocketchat;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/** Bounded, environment-local browser history & bookmarks with in-memory hot cache and async disk persistence. */
final class BrowserLibrary {
  private static final ExecutorService IO=Executors.newSingleThreadExecutor(task->{
    Thread t=new Thread(task,"browser-library-io");
    t.setDaemon(true);
    t.setPriority(Thread.MIN_PRIORITY);
    return t;
  });

  final SharedPreferences prefs;
  private final Context app;
  private final Object lock=new Object();
  private List<JSONObject> historyCache;
  private List<JSONObject> bookmarksCache;
  private Set<String> bookmarkUrls;
  private String lastHistoryUrl="",lastHistoryTitle="";
  private long lastHistoryTimeMs;

  BrowserLibrary(Context context){app=Profiles.global(context);prefs=context.getSharedPreferences("universal-browser",0);}

  void primeForOpening(){
    synchronized(lock){loadLocked("history");loadLocked("bookmarks");}
  }

  static int limit(String key){
    if("history".equals(key))return 200;
    if("bookmarks".equals(key))return 100;
    throw new IllegalArgumentException("Unknown browser collection");
  }

  static String title(String value,String url){
    String text=value==null||value.isEmpty()?url:value;
    int end=Math.min(text.length(),300);
    if(end<text.length()&&end>0&&Character.isHighSurrogate(text.charAt(end-1)))end--;
    return text.substring(0,end);
  }

  private List<JSONObject> loadLocked(String key){
    int cap=limit(key);
    boolean isHistory="history".equals(key);
    List<JSONObject> cached=isHistory?historyCache:bookmarksCache;
    if(cached!=null)return cached;
    List<JSONObject> loaded=new ArrayList<>();
    try{
      String raw=prefs.getString(key,"[]");
      if(raw.length()<=2*1024*1024){
        JSONArray stored=new JSONArray(raw);
        HashSet<String> seen=new HashSet<>();
        for(int i=0;i<stored.length()&&loaded.size()<cap;i++){
          JSONObject row=stored.optJSONObject(i);
          if(row==null)continue;
          String url=row.optString("url");
          if(BrowserAddressPolicy.allowedResourceFast(url)&&seen.add(url)){
            loaded.add(J.obj("url",url,"title",title(row.optString("title"),url),"time",row.optLong("time")));
          }
        }
      }
    }catch(JSONException invalid){}
    if(isHistory){
      historyCache=loaded;
    }else{
      bookmarksCache=loaded;
      bookmarkUrls=new HashSet<>(loaded.size()*2);
      for(JSONObject row:loaded)bookmarkUrls.add(row.optString("url"));
    }
    return loaded;
  }

  private void persistAsync(String key,List<JSONObject> snapshot){
    final List<JSONObject> copy=new ArrayList<>(snapshot);
    IO.execute(()->{
      try{
        JSONArray arr=new JSONArray();
        for(JSONObject row:copy)arr.put(row);
        prefs.edit().putString(key,arr.toString()).apply();
        PocketMemoryStore.refresh(app,null);
      }catch(RuntimeException ignored){}
    });
  }

  JSONArray list(String key){
    synchronized(lock){
      List<JSONObject> items=loadLocked(key);
      JSONArray out=new JSONArray();
      for(JSONObject row:items)out.put(J.obj("url",row.optString("url"),"title",row.optString("title"),"time",row.optLong("time")));
      return out;
    }
  }

  void remember(String key,String url,String rawTitle,int maxEntries){
    if(!BrowserAddressPolicy.allowedResourceFast(url))return;
    int cap=Math.max(1,Math.min(maxEntries,limit(key)));
    String cleanTitle=title(rawTitle,url);
    long now=System.currentTimeMillis();
    List<JSONObject> toPersist;
    synchronized(lock){
      if("history".equals(key)&&url.equals(lastHistoryUrl)&&cleanTitle.equals(lastHistoryTitle)&&now-lastHistoryTimeMs<5000L){
        return;
      }
      List<JSONObject> items=loadLocked(key);
      for(Iterator<JSONObject> it=items.iterator();it.hasNext();){
        JSONObject row=it.next();
        if(row!=null&&url.equals(row.optString("url"))){it.remove();break;}
      }
      items.add(0,J.obj("url",url,"title",cleanTitle,"time",now));
      while(items.size()>cap)items.remove(items.size()-1);
      if("history".equals(key)){
        lastHistoryUrl=url;lastHistoryTitle=cleanTitle;lastHistoryTimeMs=now;
      }else if(bookmarkUrls!=null){
        bookmarkUrls.add(url);
      }
      toPersist=new ArrayList<>(items);
    }
    persistAsync(key,toPersist);
  }

  void remove(String key,String url){
    List<JSONObject> toPersist;
    synchronized(lock){
      List<JSONObject> items=loadLocked(key);
      boolean removed=false;
      for(Iterator<JSONObject> it=items.iterator();it.hasNext();){
        JSONObject row=it.next();
        if(row!=null&&url.equals(row.optString("url"))){it.remove();removed=true;}
      }
      if(!removed)return;
      if("bookmarks".equals(key)&&bookmarkUrls!=null)bookmarkUrls.remove(url);
      if("history".equals(key)&&url.equals(lastHistoryUrl)){lastHistoryUrl="";lastHistoryTitle="";}
      toPersist=new ArrayList<>(items);
    }
    persistAsync(key,toPersist);
  }

  boolean bookmarked(String url){
    if(url==null||url.isEmpty())return false;
    synchronized(lock){
      loadLocked("bookmarks");
      return bookmarkUrls!=null&&bookmarkUrls.contains(url);
    }
  }

  void clearHistory(){
    synchronized(lock){
      historyCache=new ArrayList<>();
      lastHistoryUrl="";lastHistoryTitle="";lastHistoryTimeMs=0L;
    }
    IO.execute(()->{prefs.edit().remove("history").apply();PocketMemoryStore.refresh(app,null);});
  }

  static final class SavedTabs {
    final java.util.List<String> urls;
    final java.util.List<String> tabIds;
    final java.util.List<String> titles;
    final int selected;
    SavedTabs(java.util.List<String> urls,int selected){
      this(urls,Collections.emptyList(),Collections.emptyList(),selected);
    }
    SavedTabs(java.util.List<String> urls,java.util.List<String> tabIds,java.util.List<String> titles,int selected){
      this.urls=urls;
      this.tabIds=tabIds==null?Collections.emptyList():tabIds;
      this.titles=titles==null?Collections.emptyList():titles;
      this.selected=selected;
    }
  }

  void saveTabs(EnvironmentSpec.Identity identity,java.util.List<String> urls,int selected){
    saveTabs(identity,urls,null,null,selected);
  }

  void saveTabs(EnvironmentSpec.Identity identity,java.util.List<String> urls,java.util.List<String> tabIds,java.util.List<String> titles,int selected){
    if(identity==null)return;
    final java.util.List<String> urlSnap=new ArrayList<>(urls);
    final java.util.List<String> idSnap=tabIds==null?Collections.emptyList():new ArrayList<>(tabIds);
    final java.util.List<String> titleSnap=titles==null?Collections.emptyList():new ArrayList<>(titles);
    IO.execute(()->{
      try{
        SavedTabsCodec.Result prepared=SavedTabsCodec.prepare(identity.environmentId,identity.generation,urlSnap,selected,BrowserActivity.MAX_TABS);
        if(prepared==null){prefs.edit().remove("savedTabs").apply();return;}
        JSONArray arr=new JSONArray();
        JSONArray idArr=new JSONArray();
        JSONArray titleArr=new JSONArray();
        int keep=0;
        for(int i=0;i<urlSnap.size()&&keep<BrowserActivity.MAX_TABS;i++){
          String u=urlSnap.get(i);
          if(u!=null&&BrowserAddressPolicy.allowed(u)){
            arr.put(u);
            idArr.put(i<idSnap.size()&&idSnap.get(i)!=null?idSnap.get(i):"");
            titleArr.put(i<titleSnap.size()&&titleSnap.get(i)!=null?titleSnap.get(i):"");
            keep++;
          }
        }
        JSONObject payload=J.obj("id",identity.environmentId,"gen",identity.generation,"selected",prepared.selected,"urls",arr,"tabIds",idArr,"titles",titleArr);
        prefs.edit().putString("savedTabs",payload.toString()).apply();
      }catch(RuntimeException ignored){}
    });
  }

  SavedTabs restoreTabs(EnvironmentSpec.Identity identity){
    if(identity==null||identity.environmentId==null||identity.environmentId.isEmpty())return null;
    try{
      String raw=prefs.getString("savedTabs","");
      if(raw.isEmpty()||raw.length()>65536)return null;
      JSONObject obj=new JSONObject(raw);
      JSONArray arr=obj.optJSONArray("urls");
      if(arr==null||arr.length()==0)return null;
      JSONArray idArr=obj.optJSONArray("tabIds");
      JSONArray titleArr=obj.optJSONArray("titles");
      java.util.ArrayList<String> stored=new java.util.ArrayList<>(arr.length());
      java.util.ArrayList<String> keptIds=new java.util.ArrayList<>(arr.length());
      java.util.ArrayList<String> keptTitles=new java.util.ArrayList<>(arr.length());
      for(int i=0;i<arr.length();i++){
        String u=arr.optString(i,"");
        stored.add(u);
        if(keptIds.size()<BrowserActivity.MAX_TABS&&BrowserAddressPolicy.allowed(u)){
          keptIds.add(idArr!=null&&i<idArr.length()?idArr.optString(i,""):"");
          keptTitles.add(titleArr!=null&&i<titleArr.length()?titleArr.optString(i,""):"");
        }
      }
      SavedTabsCodec.Result restored=SavedTabsCodec.restore(identity.environmentId,identity.generation,
          obj.optString("id"),obj.optInt("gen",-1),stored,obj.optInt("selected",0),BrowserActivity.MAX_TABS);
      return restored==null?null:new SavedTabs(new java.util.ArrayList<>(restored.urls),keptIds,keptTitles,restored.selected);
    }catch(Exception ignored){return null;}
  }

  void clearSavedTabs(){IO.execute(()->prefs.edit().remove("savedTabs").apply());}
}
