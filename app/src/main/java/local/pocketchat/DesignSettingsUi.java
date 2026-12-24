package local.pocketchat;

import android.app.Activity;

/** App-wide settings actions shared by the independent and environment workspaces. */
final class DesignSettingsUi {
  static void about(Activity a){SettingsComposeSheets.about(a);}
  static void capabilities(Activity a){SettingsComposeSheets.capabilities(a);}
  static void defaultEntry(Activity a,Runnable refresh){SettingsComposeSheets.startup(a,refresh);}
  static void appearance(Activity a){AppearancePicker.show(a);}
  static void setCompletionReminders(Activity a,boolean enabled,Runnable refresh){
    AppSettings.put(a,"backgroundCompletionNotice",String.valueOf(enabled));
    if(enabled){
      DownloadNotifications.channels(a);
      if(android.os.Build.VERSION.SDK_INT>=33
          &&a.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED){
        a.requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},91);
      }
    }
    refresh.run();
  }
}
