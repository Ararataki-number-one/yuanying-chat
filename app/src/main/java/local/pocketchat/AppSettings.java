package local.pocketchat;
import android.content.*;import android.database.*;import android.database.sqlite.*;import java.util.*;

/** Global UI options in the shared catalog, never copied into account or network settings. */
final class AppSettings {
  static final String KEY_HOME_CARD_MODE="homeCardMode";
  static final String HOME_MODE_COMPACT="compact";
  static final String HOME_MODE_DETAILED="detailed";
  static final String KEY_STARTUP_LANDING="startupLanding";
  static final String LANDING_LIST="list";
  static final String LANDING_LAST_BROWSER="last_browser";
  static final String LANDING_DEFAULT_BROWSER="default_browser";
  static final String KEY_NETWORK_NODE_VIEW_MODE="networkNodeViewMode";
  static final String NODE_VIEW_GRID="grid";
  static final String NODE_VIEW_LIST="list";
  private static final String KEY_NODE_FAVORITES_PREFIX="networkNodeFav_";
  private static volatile String cachedHomeCardMode;

  static String networkNodeViewMode(Context c){
    try{
      String raw=get(c,KEY_NETWORK_NODE_VIEW_MODE,NODE_VIEW_GRID);
      return NODE_VIEW_LIST.equals(raw)?NODE_VIEW_LIST:NODE_VIEW_GRID;
    }catch(RuntimeException ignored){return NODE_VIEW_GRID;}
  }
  static void setNetworkNodeViewMode(Context c,String mode){
    String normalized=NODE_VIEW_LIST.equals(mode)?NODE_VIEW_LIST:NODE_VIEW_GRID;
    try{put(c,KEY_NETWORK_NODE_VIEW_MODE,normalized);}catch(RuntimeException ignored){}
  }
  static Set<String> favoriteNodes(Context c,String scopeKey){
    Set<String> out=new LinkedHashSet<>();
    if(scopeKey==null||scopeKey.trim().isEmpty())return out;
    try{
      String raw=get(c,KEY_NODE_FAVORITES_PREFIX+scopeKey.trim(),"");
      if(raw==null||raw.isEmpty())return out;
      org.json.JSONArray arr=new org.json.JSONArray(raw);
      for(int i=0;i<arr.length();i++){
        String item=arr.optString(i,"");
        if(!item.isEmpty())out.add(item);
      }
    }catch(Exception ignored){}
    return out;
  }
  static void saveFavoriteNodes(Context c,String scopeKey,Collection<String> names){
    if(scopeKey==null||scopeKey.trim().isEmpty())return;
    try{
      org.json.JSONArray arr=new org.json.JSONArray();
      if(names!=null){
        for(String n:names)if(n!=null&&!n.isEmpty())arr.put(n);
      }
      put(c,KEY_NODE_FAVORITES_PREFIX+scopeKey.trim(),arr.toString());
    }catch(RuntimeException ignored){}
  }

  static String get(Context c,String key,String fallback){UiPerfStats.catalogRead();try(Cursor row=ProfileCatalog.get(c).getReadableDatabase().query("app_settings",new String[]{"value"},"name=?",new String[]{key},null,null,null)){return row.moveToFirst()?row.getString(0):fallback;}}
  static String homeCardMode(Map<String,String> map){
    String raw=str(map,KEY_HOME_CARD_MODE,HOME_MODE_COMPACT);
    return HOME_MODE_DETAILED.equals(raw)?HOME_MODE_DETAILED:HOME_MODE_COMPACT;
  }
  static String homeCardMode(Context c){
    String cached=cachedHomeCardMode;
    if(cached!=null)return cached;
    String raw=get(c,KEY_HOME_CARD_MODE,HOME_MODE_COMPACT);
    String normalized=HOME_MODE_DETAILED.equals(raw)?HOME_MODE_DETAILED:HOME_MODE_COMPACT;
    cachedHomeCardMode=normalized;
    return normalized;
  }
  static void setHomeCardMode(Context c,String mode){
    String normalized=HOME_MODE_DETAILED.equals(mode)?HOME_MODE_DETAILED:HOME_MODE_COMPACT;
    cachedHomeCardMode=normalized;
    put(c,KEY_HOME_CARD_MODE,normalized);
    PocketThemeState.changed();
  }
  static String normalizeStartupLanding(String value,boolean fallbackDirect){
    if(LANDING_LIST.equals(value)||LANDING_LAST_BROWSER.equals(value)||LANDING_DEFAULT_BROWSER.equals(value))return value;
    return fallbackDirect?LANDING_DEFAULT_BROWSER:LANDING_LIST;
  }
  static String startupLanding(Map<String,String> map){
    return normalizeStartupLanding(str(map,KEY_STARTUP_LANDING,""),bool(map,"startupDirect",true));
  }
  static String startupLanding(Context c){
    return startupLanding(all(c));
  }
  static Map<String,String> all(Context c){return read(c);}
  /** Avoid materializing unrelated settings such as per-subscription favorites on every resume. */
  static Map<String,String> read(Context c,String... keys){
    UiPerfStats.catalogRead();
    Map<String,String> out=new HashMap<>(16);
    String selection=keys.length==0?null:"name IN ("+String.join(",",Collections.nCopies(keys.length,"?"))+")";
    try(Cursor rows=ProfileCatalog.get(c).getReadableDatabase().query("app_settings",new String[]{"name","value"},
        selection,keys.length==0?null:keys,null,null,null)){
      while(rows.moveToNext())out.put(rows.getString(0),rows.getString(1));
    }
    return out;
  }
  static String str(Map<String,String> map,String key,String fallback){
    if(map==null)return fallback;
    String value=map.get(key);
    return value!=null?value:fallback;
  }
  static boolean bool(Map<String,String> map,String key,boolean fallback){
    return Boolean.parseBoolean(str(map,key,String.valueOf(fallback)));
  }
  static void put(Context c,String key,String value){ContentValues row=new ContentValues();row.put("name",key);row.put("value",value);ProfileCatalog.get(c).getWritableDatabase().insertWithOnConflict("app_settings",null,row,SQLiteDatabase.CONFLICT_REPLACE);if("starBackground".equals(key))DesignUi.Stars.setting(Boolean.parseBoolean(value));if("backgroundCompletionNotice".equals(key)&&!Boolean.parseBoolean(value))QuietNotifications.clearCompletions(c);}
  static boolean bool(Context c,String key,boolean fallback){return Boolean.parseBoolean(get(c,key,String.valueOf(fallback)));}
  static boolean backgroundCompletionNotice(Context c){return bool(c,"backgroundCompletionNotice",false);}
  static int requestedDefault(Context c){try{return Integer.parseInt(get(c,"defaultSlot","0"));}catch(Exception invalid){return -1;}}
  // The default-environment host suite also validates legacy slot eligibility on API 27.
  @SuppressWarnings("ObsoleteSdkInt")
  static boolean eligibleDefault(org.json.JSONObject row){int slot=row.optInt("slot",-1);return slot>=0&&slot<Profiles.MAX&&(android.os.Build.VERSION.SDK_INT>=28||slot==0)&&row.optBoolean("created")&&!row.optBoolean("deleting");}
  static boolean selectable(org.json.JSONObject row){return eligibleDefault(row)&&!row.optBoolean("resetting");}
  static int firstAvailable(org.json.JSONArray rows,int excluded){for(int i=0;i<rows.length();i++){org.json.JSONObject row=rows.optJSONObject(i);if(row!=null&&row.optInt("slot",-1)!=excluded&&selectable(row))return row.optInt("slot");}return -1;}
  private static boolean writeSetting(SQLiteDatabase db,String key,String value){
    ContentValues row=new ContentValues();row.put("name",key);row.put("value",value);
    return db.insertWithOnConflict("app_settings",null,row,SQLiteDatabase.CONFLICT_REPLACE)>=0;
  }
  static boolean writeDefault(SQLiteDatabase db,int id){return writeSetting(db,"defaultSlot",String.valueOf(id));}
  /** Invalid legacy selections are repaired once, before a deleted slot can be reused. */
  static int defaultSlot(Context c){
    ProfileCatalog catalog=ProfileCatalog.get(c);int requested=requestedDefault(c);
    if(selectable(catalog.item(requested)))return requested;
    SQLiteDatabase db=catalog.getWritableDatabase();db.beginTransaction();try{
      requested=requestedDefault(c);org.json.JSONObject row=catalog.item(requested);int selected=selectable(row)?requested:firstAvailable(catalog.list(),-1);
      boolean transientReset=eligibleDefault(row)&&row.optBoolean("resetting");
      if(selected!=requested&&!transientReset&&!writeDefault(db,selected))return -1;
      db.setTransactionSuccessful();return selected;
    }finally{db.endTransaction();}
  }
  static boolean defaultSlot(Context c,int id){
    ProfileCatalog catalog=ProfileCatalog.get(c);SQLiteDatabase db=catalog.getWritableDatabase();db.beginTransaction();try{
      if(!selectable(catalog.item(id))||!writeDefault(db,id))return false;
      db.setTransactionSuccessful();return true;
    }finally{db.endTransaction();}
  }
  static boolean saveStartup(Context c,int slot,int generation,String environmentId,boolean direct){
    return saveStartup(c,slot,generation,environmentId,direct?LANDING_DEFAULT_BROWSER:LANDING_LIST);
  }
  static boolean saveStartup(Context c,int slot,int generation,String environmentId,String landing){
    String normalized=normalizeStartupLanding(landing,true);
    boolean direct=!LANDING_LIST.equals(normalized);
    ProfileCatalog catalog=ProfileCatalog.get(c);SQLiteDatabase db=catalog.getWritableDatabase();
    db.beginTransaction();
    try{
      org.json.JSONObject row=catalog.item(slot);
      if(!selectable(row)||generation<0||row.optInt("generation",-1)!=generation
          ||environmentId==null||environmentId.isEmpty()||!environmentId.equals(row.optString("environmentId")))return false;
      if(!writeDefault(db,slot)||!writeSetting(db,"startupDirect",String.valueOf(direct))
          ||!writeSetting(db,KEY_STARTUP_LANDING,normalized))return false;
      db.setTransactionSuccessful();return true;
    }finally{db.endTransaction();}
  }
  static int recentSlot(Context c){int selected=defaultSlot(c);long latest=0;org.json.JSONArray rows=ProfileCatalog.get(c).list();for(int i=0;i<rows.length();i++){org.json.JSONObject row=rows.optJSONObject(i);if(selectable(row)&&row.optLong("opened")>latest){selected=row.optInt("slot");latest=row.optLong("opened");}}return selected;}


}
