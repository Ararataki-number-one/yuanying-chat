package local.pocketchat;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import androidx.core.content.ContextCompat;
import java.util.function.IntConsumer;
import org.json.JSONObject;

/** A command targets just one live Cefrium transfer, never the next download in its slot. */
final class DownloadTaskControls extends BroadcastReceiver {
  static final int PAUSE = 1, RESUME = 2, CANCEL = 3;
  private static final String ACTION = "local.pocketchat.DOWNLOAD_CONTROL";
  private final String id;
  private final IntConsumer apply;
  private Context registered;

  DownloadTaskControls(String id, IntConsumer apply) {
    this.id = id;
    this.apply = apply;
  }

  static boolean supported(JSONObject row) {
    return "downloading".equals(row.optString("state")) && ChromiumDownloadTasks.ownsId(row.optString("id"));
  }

  static void send(Context context, JSONObject row, int operation) {
    if (!supported(row)) return;
    context.sendBroadcast(new Intent(ACTION).setPackage(context.getPackageName())
        .putExtra("id", row.optString("id")).putExtra("operation", operation));
  }

  void attach(Context context) {
    try {
      ContextCompat.registerReceiver(context, this, new IntentFilter(ACTION), ContextCompat.RECEIVER_NOT_EXPORTED);
      registered = context;
    } catch (RuntimeException unavailable) {
      // The browser's own controls still work. Registration must not abort the transfer.
      android.util.Log.w("DownloadControls", "Unable to register download controls");
    }
  }

  void detach() {
    if (registered == null) return;
    registered.unregisterReceiver(this);
    registered = null;
  }

  @Override public void onReceive(Context context, Intent intent) {
    if (registered != null && ACTION.equals(intent.getAction()) && id.equals(intent.getStringExtra("id")))
      apply.accept(intent.getIntExtra("operation", 0));
  }
}
