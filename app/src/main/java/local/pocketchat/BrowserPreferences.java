package local.pocketchat;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;

/** Entry preferences remain scoped to the environment across upgrades. */
final class BrowserPreferences {
  /** Workers revalidate storage. The UI reads the opened generation's settings. */
  interface SnapshotOwner {
    Boolean openedRestoreTabs();
    String openedHome();
  }
  static final String DEFAULT_URL="https://chatgpt.com/";
  static final String KEY_HOME="browserHomeUrl";
  static final String KEY_PAGE_ZOOM="browserPageZoom";
  static final String KEY_RESTORE_TABS="browserRestoreTabs";
  static final String DEFAULT_AD_BLOCK="defaultAdBlock";
  static final String KEY_AD_BLOCK_ENABLED="browserAdBlockEnabled";
  static final String KEY_AD_BLOCK_WHITELIST="browserAdBlockWhitelist";
  static final String KEY_ORIENTATION_MODE="browserOrientationMode";
  static final String KEY_PULL_TO_REFRESH="browserPullToRefresh";
  static final String KEY_AUTO_HIDE_TOP_BAR="browserAutoHideTopBar";
  static final String KEY_TOOLS_PINNED="browserToolsPinned";
  static final String KEY_TOOLS_SECONDARY="browserToolsSecondary";
  static final String KEY_TABS_VIEW_MODE="browserTabsViewMode";
  static final String TABS_MODE_GRID="grid";
  static final String TABS_MODE_LIST="list";
  static final float ZOOM_MIN=0.50f,ZOOM_MAX=2.50f,ZOOM_DEFAULT=1.00f;
  private BrowserPreferences() {}
  private static SharedPreferences preferences(Context context){return context.getSharedPreferences("chat",Context.MODE_PRIVATE);}
  static float clampZoom(float value){
    if(!Float.isFinite(value))return ZOOM_DEFAULT;
    float snapped=Math.round(value*20f)/20f;
    return Math.max(ZOOM_MIN,Math.min(ZOOM_MAX,snapped));
  }
  static float pageZoom(Context context){
    try{
      int slot=Profiles.slot(context);
      if(slot==Profiles.processSlot())return clampZoom(preferences(context).getFloat(KEY_PAGE_ZOOM,ZOOM_DEFAULT));
      return clampZoom(ProfileChatPrefs.read(context,slot).floatValue(KEY_PAGE_ZOOM,ZOOM_DEFAULT));
    }catch(RuntimeException ignored){return ZOOM_DEFAULT;}
  }
  static boolean savePageZoom(Context context,float value){
    float clamped=clampZoom(value);
    try{return preferences(context).edit().putFloat(KEY_PAGE_ZOOM,clamped).commit();}
    catch(RuntimeException unavailable){return false;}
  }
  static boolean adBlockEnabled(Context context){
    try{
      SharedPreferences settings=preferences(context);
      if(settings.contains(KEY_AD_BLOCK_ENABLED))return settings.getBoolean(KEY_AD_BLOCK_ENABLED,false);
      return AppSettings.bool(context,DEFAULT_AD_BLOCK,false);
    }
    catch(RuntimeException ignored){return false;}
  }
  static boolean saveAdBlock(Context context,boolean enabled,java.util.Set<String> hosts){
    return preferences(context).edit().putBoolean(KEY_AD_BLOCK_ENABLED,enabled)
        .putString(KEY_AD_BLOCK_WHITELIST,BrowserTrackerBlocker.serializeWhitelist(hosts)).commit();
  }
  static boolean saveAdBlockEnabled(Context context,boolean enabled){
    try{return preferences(context).edit().putBoolean(KEY_AD_BLOCK_ENABLED,enabled).commit();}
    catch(RuntimeException unavailable){return false;}
  }
  static java.util.Set<String> adBlockWhitelist(Context context){
    try{return BrowserTrackerBlocker.parseWhitelist(preferences(context).getString(KEY_AD_BLOCK_WHITELIST,""));}
    catch(RuntimeException ignored){return java.util.Collections.emptySet();}
  }
  static boolean saveAdBlockWhitelist(Context context,java.util.Set<String> hosts){
    try{return preferences(context).edit().putString(KEY_AD_BLOCK_WHITELIST,BrowserTrackerBlocker.serializeWhitelist(hosts)).commit();}
    catch(RuntimeException unavailable){return false;}
  }
  static String orientationMode(Context context){
    try{return BrowserOrientationPolicy.normalize(preferences(context).getString(KEY_ORIENTATION_MODE,BrowserOrientationPolicy.MODE_AUTO));}
    catch(RuntimeException ignored){return BrowserOrientationPolicy.MODE_AUTO;}
  }
  static boolean saveOrientationMode(Context context,String mode){
    try{return preferences(context).edit().putString(KEY_ORIENTATION_MODE,BrowserOrientationPolicy.normalize(mode)).commit();}
    catch(RuntimeException unavailable){return false;}
  }
  static boolean pullToRefresh(Context context){
    try{return preferences(context).getBoolean(KEY_PULL_TO_REFRESH,true);}
    catch(RuntimeException ignored){return true;}
  }
  static boolean savePullToRefresh(Context context,boolean enabled){
    try{return preferences(context).edit().putBoolean(KEY_PULL_TO_REFRESH,enabled).commit();}
    catch(RuntimeException unavailable){return false;}
  }
  static boolean autoHideTopBar(Context context){
    try{return AppSettings.bool(context,KEY_AUTO_HIDE_TOP_BAR,true);}
    catch(RuntimeException ignored){return true;}
  }
  static void saveAutoHideTopBar(Context context,boolean enabled){
    try{AppSettings.put(context,KEY_AUTO_HIDE_TOP_BAR,String.valueOf(enabled));}
    catch(RuntimeException ignored){}
  }
  static String toolsPinnedRaw(Context context){
    try{return AppSettings.get(context,KEY_TOOLS_PINNED,"");}
    catch(RuntimeException ignored){return "";}
  }
  static String toolsSecondaryRaw(Context context){
    try{return AppSettings.get(context,KEY_TOOLS_SECONDARY,"");}
    catch(RuntimeException ignored){return "";}
  }
  static void saveToolsOrder(Context context,String pinnedCsv,String secondaryCsv){
    try{
      AppSettings.put(context,KEY_TOOLS_PINNED,pinnedCsv==null?"":pinnedCsv);
      AppSettings.put(context,KEY_TOOLS_SECONDARY,secondaryCsv==null?"":secondaryCsv);
    }catch(RuntimeException ignored){}
  }
  static void resetToolsOrder(Context context){
    saveToolsOrder(context,"","");
  }
  static String tabsViewMode(Context context){
    try{
      String raw=AppSettings.get(context,KEY_TABS_VIEW_MODE,TABS_MODE_GRID);
      return TABS_MODE_LIST.equals(raw)?TABS_MODE_LIST:TABS_MODE_GRID;
    }catch(RuntimeException ignored){return TABS_MODE_GRID;}
  }
  static void saveTabsViewMode(Context context,String mode){
    String normalized=TABS_MODE_LIST.equals(mode)?TABS_MODE_LIST:TABS_MODE_GRID;
    try{AppSettings.put(context,KEY_TABS_VIEW_MODE,normalized);}
    catch(RuntimeException ignored){}
  }
  static boolean restoreTabs(Context context){
    if (context instanceof SnapshotOwner) {
      Boolean cached = ((SnapshotOwner) context).openedRestoreTabs();
      if (cached != null) return cached;
    }
    try{
      int slot=Profiles.slot(context);
      if(slot==Profiles.processSlot())return preferences(context).getBoolean(KEY_RESTORE_TABS,true);
      return ProfileChatPrefs.read(context,slot).flag(KEY_RESTORE_TABS,true);
    }catch(RuntimeException ignored){return true;}
  }
  static boolean saveRestoreTabs(Context context,boolean value){
    int slot=Profiles.slot(context);
    if(slot!=Profiles.processSlot()){
      try{
        android.os.Bundle args=new android.os.Bundle();args.putBoolean("value",value);
        android.os.Bundle reply=Profiles.global(context).getContentResolver()
            .call(NetworkBridge.uri(context,slot),"saveBrowserRestoreTabs",null,args);
        ProfileChatPrefs.invalidate(slot);
        return reply!=null&&reply.getBoolean("ok");
      }catch(RuntimeException unavailable){return false;}
    }
    boolean ok=preferences(context).edit().putBoolean(KEY_RESTORE_TABS,value).commit();
    ProfileChatPrefs.invalidate(slot);
    return ok;
  }
  static EnvironmentEngine engine(Context context){
    try{
      int slot=Profiles.slot(context);
      if(slot==Profiles.processSlot())return EnvironmentEngine.read(preferences(context));
      return EnvironmentEngine.fromStored(ProfileChatPrefs.read(context,slot).browserStartScreen);
    }catch(RuntimeException inaccessible){return EnvironmentEngine.UNAVAILABLE;}
  }
  static boolean startBrowser(Context context){return engine(context)==EnvironmentEngine.CHROMIUM;}
  static String home(Context context){
    if (context instanceof SnapshotOwner) {
      String cached = ((SnapshotOwner) context).openedHome();
      if (cached != null) return cached;
    }
    try{return normalizeHome(ProfileChatPrefs.read(context,Profiles.slot(context)).browserHomeUrl);}
    catch(IllegalArgumentException invalid){return DEFAULT_URL;}
  }
  static String normalizeHome(String input){
    String value=input==null?"":input.trim();if(value.isEmpty())return DEFAULT_URL;
    // The address bar also accepts searches. A saved homepage is an explicit
    // website address; a pasted search-results URL remains a valid website.
    for(int i=0;i<value.length();i++)if(Character.isWhitespace(value.charAt(i))||Character.isSpaceChar(value.charAt(i)))throw new IllegalArgumentException("默认网站请填写网址，不接受搜索词");
    boolean explicit=value.matches("(?i)^https?://.*")||value.startsWith("//");
    if(!explicit&&value.indexOf('.')<0&&!value.startsWith("["))throw new IllegalArgumentException("默认网站请填写完整网址或域名");
    String candidate=value.startsWith("//")?"https:"+value:explicit?value:"https://"+value;
    if(!BrowserAddressPolicy.allowed(candidate))throw new IllegalArgumentException("请输入有效的公共 HTTP 或 HTTPS 网站地址");
    return BrowserAddressPolicy.normalizeInput(candidate);
  }
  static boolean saveHome(Context context,String address){
    String normalized=normalizeHome(address);
    int slot=Profiles.slot(context);
    if(slot!=Profiles.processSlot()){
      try{
        android.os.Bundle reply=Profiles.global(context).getContentResolver()
            .call(NetworkBridge.uri(context,slot),"saveBrowserHome",normalized,null);
        ProfileChatPrefs.invalidate(slot);
        return reply!=null&&reply.getBoolean("ok");
      }catch(RuntimeException unavailable){return false;}
    }
    boolean ok=preferences(context).edit().putString(KEY_HOME,normalized).commit();
    ProfileChatPrefs.invalidate(slot);
    return ok;
  }
  static java.util.List<BrowserHomePresets.CustomSite> customHomeSites(Context context){
    try{return BrowserHomePresets.parseCustomSites(AppSettings.get(context,BrowserHomePresets.SETTING_CUSTOM_SITES,""));}
    catch(RuntimeException ignored){return new java.util.ArrayList<>();}
  }
  static void saveCustomHomeSites(Context context,java.util.List<BrowserHomePresets.CustomSite> sites){
    AppSettings.put(context,BrowserHomePresets.SETTING_CUSTOM_SITES,BrowserHomePresets.serializeCustomSites(sites));
  }
  static String homeLabel(Context context){
    return BrowserHomePresets.label(home(context),customHomeSites(context));
  }
  static boolean nativeOpening(Intent intent){
    if(intent==null||Intent.ACTION_VIEW.equals(intent.getAction()))return false;
    if(intent.hasExtra("openDownload")||intent.getBooleanExtra("openEnvironmentEditor",false)||intent.getBooleanExtra("returnToEnvironmentList",false))return true;
    String action=intent.getStringExtra("openWindowAction");
    if("network".equals(action)||"settings".equals(action)||"edit".equals(action)||"overview".equals(action))return true;
    Uri data=intent.getData();
    return data!=null&&"pocketchat".equals(data.getScheme())&&"download".equals(data.getHost());
  }
  static boolean shouldOpenBrowser(Context context,Intent intent){return startBrowser(context)&&!nativeOpening(intent);}
  static String openingAddress(Intent intent){
    if(intent==null||nativeOpening(intent))return null;
    String url;
    if(Intent.ACTION_VIEW.equals(intent.getAction())){
      Uri data=intent.getData();url=data==null?null:data.toString();
    }else{
      url=intent.getStringExtra("url");
      if(url==null){
        String conversation=intent.getStringExtra("openConversation");
        if(MainActivity.chatUrl(conversation))url=conversation;
      }
    }
    return BrowserAddressPolicy.allowed(url)?BrowserAddressPolicy.normalizeInput(url):null;
  }
}
