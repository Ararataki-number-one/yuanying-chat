package local.pocketchat;

import android.content.SharedPreferences;

/** Interprets old bindings without changing the environment's stored identity. */
enum EnvironmentEngine {
  CHROMIUM("Chromium"), UNAVAILABLE("无法读取");
  static final String KEY="browserStartScreen", CHROMIUM_TOKEN="chromium";
  private static final String LEGACY_TOKEN="chatgpt-enhanced";
  final String label;
  EnvironmentEngine(String label){this.label=label;}

  static EnvironmentEngine read(SharedPreferences prefs){
    try{
      String token=prefs.getString(KEY,null);
      return fromStored(token);
    }catch(RuntimeException inaccessible){return UNAVAILABLE;}
  }

  static EnvironmentEngine fromStored(Object token){
    return token==null||LEGACY_TOKEN.equals(token)||CHROMIUM_TOKEN.equals(token)?CHROMIUM:UNAVAILABLE;
  }

  static SharedPreferences.Editor stageNew(SharedPreferences.Editor edit){
    return edit.putString(KEY,CHROMIUM_TOKEN);
  }
}
