package local.pocketchat;

import android.app.Activity;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;

final class FeatureDialogs {
  static void backgroundSettings(Activity a){
    if(a==null||a.isFinishing()||a.isDestroyed())return;
    NotificationManager nm=a.getSystemService(NotificationManager.class);
    boolean allowed=nm!=null&&nm.areNotificationsEnabled();
    PowerManager pm=(PowerManager)a.getSystemService(Context.POWER_SERVICE);
    boolean unrestricted=pm!=null&&pm.isIgnoringBatteryOptimizations(a.getPackageName());

    SettingsComposeSheets.background(a,allowed,unrestricted,()->{
      if(Build.VERSION.SDK_INT>=33&&a.checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=PackageManager.PERMISSION_GRANTED){
        a.requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},91);
      }else{
        open(a,new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,a.getPackageName()));
      }
    },()->open(a,new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)));
  }

  private static void open(Activity a,Intent intent){
    try{a.startActivity(intent);}
    catch(RuntimeException unavailable){
      PocketGlasmioDialogs.info(a,"系统设置","无法打开此页面。请在系统设置中找到 PocketChat 并检查权限。");
    }
  }
}
