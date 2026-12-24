package local.pocketchat;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicIntegerArray;
import java.util.regex.Pattern;
import org.json.JSONObject;

/** Persistent status for an in-process transfer. Request URLs and credentials are never stored. */
final class ChromiumDownloadTasks {
  private static final String KEY = "slot=? AND id=?";
  private static final String ACTIVE = "id GLOB 'chromium-*' AND (row LIKE '%\"state\":\"preparing\"%'"
      + " OR row LIKE '%\"state\":\"downloading\"%' OR row LIKE '%\"state\":\"saving\"%')";
  private static final Pattern ID = Pattern.compile("chromium-[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}");
  private static final Pattern HTTP_FAILURE = Pattern.compile("网页未提供完整文件（HTTP [1-5][0-9]{2}）");
  private static final long PROGRESS_INTERVAL_MS = 750;
  private static final AtomicIntegerArray LOCAL_LEASES = new AtomicIntegerArray(Profiles.MAX);

  private ChromiumDownloadTasks() {}

  static boolean ownsId(String id) {
    return id != null && ID.matcher(id).matches();
  }

  static final class Lease implements AutoCloseable {
    private final RandomAccessFile file;
    private final FileLock lock;
    private final int slot;
    private boolean closed;

    Lease(RandomAccessFile file, FileLock lock, int slot) {
      this.file = file;
      this.lock = lock;
      this.slot = slot;
    }

    @Override public synchronized void close() {
      if (closed) return;
      closed = true;
      try { lock.release(); } catch (IOException ignored) {}
      try { file.close(); } catch (IOException ignored) {}
      LOCAL_LEASES.set(slot, 0);
    }
  }

  /** The OS releases this lease on process death. Keep the same lock file across slot resets. */
  static Lease tryLease(Context context, int slot) throws IOException {
    if (!LOCAL_LEASES.compareAndSet(slot, 0, 1)) return null;
    RandomAccessFile file = null;
    boolean acquired = false;
    try {
      File path = new File(Profiles.global(context).getNoBackupFilesDir(), "chromium-task-" + slot + ".lock");
      file = new RandomAccessFile(path, "rw");
      FileLock lock = file.getChannel().tryLock();
      if (lock == null) return null;
      acquired = true;
      return new Lease(file, lock, slot);
    } catch (OverlappingFileLockException busy) {
      return null;
    } finally {
      if (!acquired) {
        try { if (file != null) file.close(); }
        finally { LOCAL_LEASES.set(slot, 0); }
      }
    }
  }

  static final class Task {
    final String id = "chromium-" + UUID.randomUUID();
    private final Context context;
    private final DatabaseRow record;
    private long lastProgress;

    Task(Context context, EnvironmentSpec.Identity owner, String name, String mime, long total) {
      this.context = context;
      long now = System.currentTimeMillis();
      record = new DatabaseRow(owner.slot, id, J.obj("slot", owner.slot, "id", id,
          "environmentId", owner.environmentId, "environmentGeneration", owner.generation,
          "name", name, "mime", mime, "state", "preparing", "time", now, "updated", now,
          "received", 0, "total", Math.max(-1, total)));
    }

    void progress(long received, long total, long speed, boolean paused) {
      long now = android.os.SystemClock.elapsedRealtime();
      // A paused transfer remains active and holds its existing recovery lease.
      if (lastProgress != 0 && now - lastProgress < PROGRESS_INTERVAL_MS
          && paused == record.row.optBoolean("paused")) return;
      lastProgress = now;
      put(record.row, "received", received);
      put(record.row, "total", total);
      put(record.row, "paused", paused);
      put(record.row, "speed", paused ? 0L : Math.max(speed, 0L));
      change("downloading");
    }

    void saving(String name, String mime, long bytes) {
      put(record.row, "name", name);
      put(record.row, "mime", mime);
      put(record.row, "received", bytes);
      put(record.row, "total", bytes);
      change("saving");
    }

    void fail(String reason) {
      put(record.row, "reason", reason);
      change("failed");
    }

    private void change(String state) {
      put(record.row, "state", state);
      put(record.row, "updated", System.currentTimeMillis());
      // A progress write failure should not stop a transfer whose final file can still be saved.
      try {
        if (database(context).update("tasks", record.values(), KEY, record.key()) > 0)
          DownloadLibrary.changed(context);
      } catch (RuntimeException unavailable) {
        android.util.Log.w("ChromiumDownloadTasks", "Unable to update download status");
      }
    }
  }

  /** Caller holds the slot lease until the transfer and publication have finished. */
  static Task begin(Context context, EnvironmentSpec.Identity owner, String name, String mime, long total)
      throws Exception {
    Context app = Profiles.global(context);
    Task task = new Task(app, owner, name, mime, total);
    ProfileCatalog.get(app).withIdentity(owner, () -> {
      ContentValues values = task.record.values();
      values.put("slot", owner.slot);
      values.put("id", task.id);
      values.put("time", task.record.row.optLong("time"));
      database(app).insertOrThrow("tasks", null, values);
      return null;
    });
    DownloadLibrary.changed(app);
    return task;
  }

  static JSONObject find(Context context, int slot, String id) {
    if (!ownsId(id)) return null;
    SQLiteDatabase db = DownloadLibrary.get(context).getReadableDatabase();
    try (Cursor cursor = db.query("tasks", new String[]{"row"}, KEY,
        new String[]{String.valueOf(slot), id}, null, null, null)) {
      return cursor.moveToFirst() ? J.parse(cursor.getString(0)) : null;
    }
  }

  /** Recover only orphaned active rows, without replaying session requests or affecting legacy rows. */
  static void recoverAbandoned(Context context) {
    SQLiteDatabase db = database(context);
    List<Integer> slots = new ArrayList<>();
    try (Cursor cursor = db.query(true, "tasks", new String[]{"slot"}, ACTIVE,
        null, null, null, null, null)) {
      while (cursor.moveToNext()) {
        int slot = cursor.getInt(0);
        if (slot >= 0 && slot < Profiles.MAX) slots.add(slot);
      }
    }
    boolean changed = false;
    for (int slot : slots) {
      try (Lease lease = tryLease(context, slot)) {
        if (lease == null) continue;
        List<String> snapshots = new ArrayList<>();
        try (Cursor cursor = db.query("tasks", new String[]{"row"}, "slot=? AND " + ACTIVE,
            new String[]{String.valueOf(slot)}, null, null, null)) {
          while (cursor.moveToNext()) snapshots.add(cursor.getString(0));
        }
        for (String snapshot : snapshots) {
          JSONObject row = J.parse(snapshot);
          String id = row.optString("id");
          if (!ownsId(id) || DownloadPublicationJournal.hasPrepared(context, id)) continue;
          put(row, "state", "failed");
          put(row, "reason", "应用退出后下载未完成，请返回原网页重试");
          put(row, "updated", System.currentTimeMillis());
          changed |= db.update("tasks", new DatabaseRow(slot, id, row).values(), KEY + " AND row=?",
              new String[]{String.valueOf(slot), id, snapshot}) > 0;
        }
      } catch (IOException unavailable) {
        // Keep the row if the OS lease could not establish that the transfer ended.
      }
    }
    if (changed) DownloadLibrary.changed(Profiles.global(context));
  }

  static String failure(Exception error, boolean cancelled) {
    if (cancelled) return "下载已取消";
    String message = error.getMessage();
    if (message == null) return "下载失败，请返回原网页重试";
    // Persist only app-generated explanations. Library errors can contain private URLs or paths.
    if (HTTP_FAILURE.matcher(message).matches()) return message;
    switch (message) {
      case "正在应用环境线路，下载尚未开始":
      case "下载连接已变化，文件未保存，请恢复连接后重新下载":
      case "下载环境已变化，文件未保存":
      case "该文件的传输编码暂不支持，请使用外部浏览器下载":
      case "文件超过 512 MB 下载限额":
      case "可用存储空间不足":
      case "下载已取消":
      case "文件未下载完整，未保存":
      case "文件未下载完整，未保存，请重试":
      case "网页返回了网页内容，未保存为下载文件":
        return message;
      default:
        return "下载失败，请返回原网页重试";
    }
  }

  private static SQLiteDatabase database(Context context) {
    return DownloadLibrary.get(context).getWritableDatabase();
  }

  private static void put(JSONObject row, String field, Object value) {
    try { row.put(field, value); }
    catch (org.json.JSONException impossible) { throw new IllegalArgumentException(impossible); }
  }

  private static final class DatabaseRow {
    final int slot;
    final String id;
    final JSONObject row;

    DatabaseRow(int slot, String id, JSONObject row) {
      this.slot = slot;
      this.id = id;
      this.row = row;
    }

    String[] key() { return new String[]{String.valueOf(slot), id}; }

    ContentValues values() {
      ContentValues values = new ContentValues();
      values.put("row", row.toString());
      return values;
    }
  }
}
