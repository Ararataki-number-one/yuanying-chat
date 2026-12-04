package local.pocketchat;

import android.app.Activity;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.PowerManager;
import android.provider.Settings;
import android.widget.LinearLayout;

final class FeatureDialogs {
  static void backgroundSettings(Activity a){
    if(a==null||a.isFinishing()||a.isDestroyed())return;
    NotificationManager nm=a.getSystemService(NotificationManager.class);
    boolean allowed=nm!=null&&nm.areNotificationsEnabled();
    PowerManager pm=(PowerManager)a.getSystemService(Context.POWER_SERVICE);
    boolean unrestricted=pm!=null&&pm.isIgnoringBatteryOptimizations(a.getPackageName());

    ReferenceUi.Modal d=new ReferenceUi.Modal(a,"通知与电池权限").asSheet();
    LinearLayout statusCard=ReferenceUi.modalGroup(a);
    LinearLayout strip=ReferenceUi.specStrip(a,new String[][]{
        {"系统通知",allowed?"已开启":"未开启"},
        {"电池优化",unrestricted?"已忽略":"仍启用"}
    });
    int pad=DesignUi.dp(a,12);
    LinearLayout.LayoutParams sp=new LinearLayout.LayoutParams(-1,-2);
    sp.setMargins(pad,pad,pad,pad);
    statusCard.addView(strip,sp);
    d.body.addView(statusCard,new LinearLayout.LayoutParams(-1,-2));

    LinearLayout info=ReferenceUi.modalInfo(a,"bell","后台提醒与连接说明",
        "下载完成提醒需主动开启；使用应用时保持安静。代理连接可独立运行并显示静默服务提示；系统省电策略或强制停止可能中断后台任务。");
    LinearLayout.LayoutParams ip=new LinearLayout.LayoutParams(-1,-2);
    ip.topMargin=DesignUi.dp(a,10);
    d.body.addView(info,ip);

    ReferenceUi.modalSection(d.body,"前往系统设置");
    LinearLayout actions=ReferenceUi.modalGroup(a);
    ReferenceUi.modalRowAction(actions,"bell","系统通知设置",false,()->{
      d.dismiss();
      if(Build.VERSION.SDK_INT>=33&&a.checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=PackageManager.PERMISSION_GRANTED){
        a.requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},91);
      }else{
        try{a.startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,a.getPackageName()));}
        catch(RuntimeException ignored){}
      }
    });
    ReferenceUi.modalRowAction(actions,"battery","系统电池优化设置",false,()->{
      d.dismiss();
      try{a.startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));}
      catch(RuntimeException ignored){}
    });
    d.body.addView(actions,new LinearLayout.LayoutParams(-1,-2));
    d.show();
  }
}
