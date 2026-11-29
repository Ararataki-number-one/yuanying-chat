package local.pocketchat;

import android.app.Activity;
import android.app.NotificationManager;
import android.os.Build;
import android.os.PowerManager;

final class FeatureDialogs {
  static void backgroundSettings(Activity a){boolean allowed=a.getSystemService(NotificationManager.class).areNotificationsEnabled();boolean unrestricted=((PowerManager)a.getSystemService(android.content.Context.POWER_SERVICE)).isIgnoringBatteryOptimizations(a.getPackageName());AppAppearance.dialog(a).setTitle("系统通知与电池权限").setMessage("系统通知："+(allowed?"已开启":"未开启")+"\n系统电池优化："+(unrestricted?"已忽略":"仍启用")+"\n\n下载完成提醒需主动开启；使用应用时保持安静。代理连接可独立运行，并显示静默服务提示。\n\n强制停止或省电策略可能中断下载或代理连接。网页内容和消息发送由原网页处理。").setPositiveButton("通知设置",(d,w)->{if(Build.VERSION.SDK_INT>=33&&a.checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=android.content.pm.PackageManager.PERMISSION_GRANTED)a.requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},91);else a.startActivity(new android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,a.getPackageName()));}).setNeutralButton("电池设置",(d,w)->a.startActivity(new android.content.Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))).setNegativeButton("关闭",null).show();}
}
