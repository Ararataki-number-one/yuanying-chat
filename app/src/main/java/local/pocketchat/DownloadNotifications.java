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
  private static final String SLOT="downloadNoticeSlot",URI="downloadNoticeUri",TIME="downloadNoticeTime";

  static void channels(Context context){
    NotificationManager manager=context.getSystemService(NotificationManager.class);
    if(manager!=null)manager.createNotificationChannel(new NotificationChannel(FILES,"文件下载",NotificationManager.IMPORTANCE_DEFAULT));
  }

  static void completed(Context context,JSONObject row){
    try{
      if(QuietNotifications.actualForeground(context)||!QuietNotifications.backgroundCompletionAllowed(context))return;
      String name=row.optString("name"),id=row.optString("id");
      if(name.isEmpty()||id.isEmpty())return;
      channels(context);
      NotificationManager manager=context.getSystemService(NotificationManager.class);
      if(manager==null||manager.getNotificationChannel(FILES).getImportance()==NotificationManager.IMPORTANCE_NONE)return;
      Intent open=openIntent(context,row);
      PendingIntent action=PendingIntent.getActivity(context,0,open,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
      long size=DownloadMetadataValues.bytes(row);
      int slot=row.optInt("slot",-1);
      String env=slot>=0&&slot<Profiles.MAX?Profiles.display(context,slot):"";
      StringBuilder detail=new StringBuilder();
      if(!env.isEmpty())detail.append(env).append(" · ");
      if(size>=0)detail.append(DownloadTasks.amount(size)).append(" · ");
      detail.append(name);
      manager.notify(id,4104,new Notification.Builder(context,FILES)
          .setSmallIcon(android.R.drawable.stat_sys_download_done).setContentTitle("文件已下载")
          .setContentText(detail.toString()).setContentIntent(action).setAutoCancel(true)
          .setVisibility(Notification.VISIBILITY_PRIVATE).build());
    }catch(RuntimeException ignored){/* The file was already saved. */}
  }

  static Intent openIntent(Context context,JSONObject row){
    return new Intent(context,DownloadCenterActivity.class)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK|Intent.FLAG_ACTIVITY_CLEAR_TOP|Intent.FLAG_ACTIVITY_SINGLE_TOP)
        .setData(Uri.parse("pocketchat://download/"+Uri.encode(row.optString("id"))))
        .putExtra(SLOT,row.optInt("slot",Profiles.slot(context)))
        .putExtra(URI,row.optString("uri")).putExtra(TIME,row.optLong("time"));
  }

  static JSONObject receipt(Intent intent){
    Uri route=intent.getData();
    if(route==null||!"pocketchat".equals(route.getScheme())||!"download".equals(route.getAuthority())
        ||route.getPathSegments().size()!=1)return null;
    int slot=intent.getIntExtra(SLOT,-1);
    long time=intent.getLongExtra(TIME,0);
    String id=route.getLastPathSegment(),uri=intent.getStringExtra(URI);
    if(uri==null||uri.isEmpty()||id==null||id.isEmpty()||slot<0||slot>=Profiles.MAX||time<=0)return null;
    Uri file=Uri.parse(uri);
    if(!"content".equals(file.getScheme())||file.getAuthority()==null)return null;
    return J.obj("slot",slot,"id",id,"uri",uri,"time",time);
  }
}
