package local.pocketchat;

import android.app.Application;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Process;
import android.util.Log;
import com.cefrium.Cefrium;

/** Initializes Chromium process plumbing in the main process without eager network traffic. */
public final class CefriumSetupProvider extends ContentProvider {
  private static volatile boolean ready;

  static boolean isReady() { return ready; }

  static boolean isMainProcess(Context context) {
    if (context == null) return false;
    if (Build.VERSION.SDK_INT >= 28) {
      return context.getPackageName().equals(Application.getProcessName());
    }
    return Profiles.processSlot() == 0;
  }

  @Override public boolean onCreate() {
    Context context = getContext();
    if (!isMainProcess(context)) return true;
    try {
      AppVersion.captureBeforeEngineInit(context);
      if (Process.myUid() == context.getApplicationInfo().uid) {
        Cefrium.setupProcess(context);
        ready = true;
      }
    } catch (RuntimeException | LinkageError | AssertionError unavailable) {
      Log.w("PocketChat", "Cefrium process setup failed", unavailable);
    }
    return true;
  }

  @Override public Cursor query(Uri uri, String[] projection, String selection,
      String[] selectionArgs, String sortOrder) { throw new UnsupportedOperationException(); }
  @Override public String getType(Uri uri) { throw new UnsupportedOperationException(); }
  @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
  @Override public int delete(Uri uri, String selection, String[] selectionArgs) {
    throw new UnsupportedOperationException();
  }
  @Override public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
    throw new UnsupportedOperationException();
  }
}
