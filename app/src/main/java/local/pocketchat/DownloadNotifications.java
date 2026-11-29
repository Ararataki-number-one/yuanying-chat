package local.pocketchat;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import org.json.JSONObject;

/** Completion notices for files already committed to the shared download library. */
final class DownloadNotifications {
  private static final String FILES="chat-download-complete";

  static void channels(Context context){
    NotificationManager manager=context.getSystemService(NotificationManager.class);
    if(manager!=null)manager.createNotificationChannel(new NotificationChannel(FILES,"文件下载",NotificationManager.IMPORTANCE_DEFAULT));
  }

  static void completed(Context context,JSONObject row){
    if(QuietNotifications.actualForeground(context)||!QuietNotifications.backgroundCompletionAllowed(context))return;
    String name=row.optString("name"),id=row.optString("id");
    if(name.isEmpty()||id.isEmpty())return;
    try{
      channels(context);
      NotificationManager manager=context.getSystemService(NotificationManager.class);
      if(manager==null||manager.getNotificationChannel(FILES).getImportance()==NotificationManager.IMPORTANCE_NONE)return;
      Intent open=new Intent(context,DownloadCenterActivity.class)
          .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP)
          .setData(Uri.parse("pocketchat://download/"+Uri.encode(id)));
      PendingIntent action=PendingIntent.getActivity(context,0,open,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
      manager.notify(id,4104,new Notification.Builder(context,FILES)
          .setSmallIcon(android.R.drawable.stat_sys_download_done).setContentTitle("文件已下载")
          .setContentText(name).setContentIntent(action).setAutoCancel(true)
          .setVisibility(Notification.VISIBILITY_PRIVATE).build());
    }catch(RuntimeException ignored){/* The file was already saved. */}
  }
}
