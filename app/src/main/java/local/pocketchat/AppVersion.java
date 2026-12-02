package local.pocketchat;

import android.content.Context;

/** Display the installed package version, immune to Cefrium's in-place PackageInfo.versionName mutation on Android 15. */
final class AppVersion {
  private static volatile String capturedVersionName;

  /** Must be called in ContentProvider.onCreate BEFORE Cefrium.setupProcess() mutates the cached PackageInfo. */
  static void captureBeforeEngineInit(Context context) {
    if (context == null) return;
    try {
      String value = context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionName;
      if (value != null && !value.trim().isEmpty()) capturedVersionName = value.trim();
    } catch (Exception ignored) {}
  }

  static String name(Context context) {
    String snap = capturedVersionName;
    if (snap != null && !snap.isEmpty()) return snap;
    try {
      // GET_META_DATA uses a separate cache entry from flags=0, avoiding Cefrium's mutated PackageInfo reference.
      String value = context.getPackageManager().getPackageInfo(
          context.getPackageName(), android.content.pm.PackageManager.GET_META_DATA).versionName;
      if (value != null && !value.trim().isEmpty()) {
        capturedVersionName = value.trim();
        return capturedVersionName;
      }
      return "未知";
    } catch (Exception error) {
      return "未知";
    }
  }
  static android.os.Bundle metadata(Context context){try{return context.getPackageManager().getApplicationInfo(context.getPackageName(),android.content.pm.PackageManager.GET_META_DATA).metaData;}catch(Exception unavailable){return null;}}
  static String channel(Context context){android.os.Bundle metadata=metadata(context);String value=metadata==null?"":metadata.getString("local.pocketchat.UPDATE_CHANNEL","");return AppUpdatePolicy.channel(value)?value:AppUpdatePolicy.versionChannel(name(context));}
  static int candidateNumber(Context context){android.os.Bundle metadata=metadata(context);return metadata==null?0:metadata.getInt("local.pocketchat.CANDIDATE_NUMBER",0);}
  static String display(Context context){return AppUpdatePolicy.display(name(context),channel(context),candidateNumber(context));}
}
