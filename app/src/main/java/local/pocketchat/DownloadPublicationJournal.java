package local.pocketchat;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.regex.Pattern;
import org.json.JSONObject;

/** Durable receipt bridging file publication and SQLite indexing. */
final class DownloadPublicationJournal {
  private static final Pattern TASK_ID = Pattern.compile(
      "(?:chromium-)?[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}");

  private static File directory(Context context) {
    return new File(Profiles.global(context).getNoBackupFilesDir(), "chromium-download-publications");
  }

  static File prepare(Context context, JSONObject row, byte[] digest) throws Exception {
    String id = row.optString("id");
    if (!TASK_ID.matcher(id).matches()) throw new IOException("下载任务编号无效");
    File directory = directory(context);
    if (!directory.isDirectory() && !directory.mkdirs() && !directory.isDirectory()) {
      throw new IOException("无法创建下载保存回执");
    }
    File receipt = new File(directory, id);
    byte[] contents = new JSONObject().put("digest", hex(digest)).put("row", row)
        .toString().getBytes(StandardCharsets.UTF_8);
    SealedFileIo.publish(receipt, contents);
    return receipt;
  }

  static boolean hasPrepared(Context context, String id) {
    return TASK_ID.matcher(id).matches() && new File(directory(context), id).isFile();
  }

  static void forget(File receipt) {
    if (receipt != null) {
      try {
        SealedFileIo.remove(receipt);
      } catch (Exception ignored) {
        // An indexed or removed publication can safely replay this receipt.
      }
    }
  }

  static void recover(Context context) {
    File[] receipts = directory(context).listFiles(
        (directory, name) -> TASK_ID.matcher(name).matches());
    if (receipts == null) return;
    for (File file : receipts) {
      try {
        Receipt first = read(file);
        if (first == null) continue;
        SavedFileDeletion.lease(context, first.uri, () -> {
          Receipt receipt = read(file);
          if (receipt != null && receipt.uri.equals(first.uri)) recoverOwned(context, receipt);
          return null;
        });
      } catch (Exception failure) {
        // Storage and the index can be temporarily unavailable. Keep the receipt for retry.
      }
    }
  }

  private static Receipt read(File file) throws Exception {
    byte[] contents = SealedFileIo.read(file);
    if (contents == null) return null;
    JSONObject receipt = new JSONObject(new String(contents, StandardCharsets.UTF_8));
    JSONObject row = receipt.getJSONObject("row");
    String digest = receipt.getString("digest");
    int slot = row.optInt("slot", -1);
    long bytes = DownloadMetadataValues.bytes(row);
    if (slot < 0 || slot >= Profiles.MAX || !file.getName().equals(row.optString("id"))
        || row.optLong("time") <= 0 || !"saved".equals(row.optString("state"))
        || bytes < 0 || bytes > BrowserDownloadTransfer.MAX_BYTES
        || !digest.matches("[a-f0-9]{64}")) {
      throw new IOException("下载保存回执无效");
    }
    return new Receipt(file, row, digest, slot, bytes, Uri.parse(row.getString("uri")));
  }

  private static void recoverOwned(Context context, Receipt receipt) throws Exception {
    DownloadLibrary library = DownloadLibrary.get(context);
    if (library.isRemoved(receipt.row) || library.indexed(receipt.uri)) {
      forget(receipt.file);
      return;
    }
    Context profile = Profiles.context(context, receipt.slot);
    if (matchesPublishedFile(profile, receipt)) {
      library.addBrowserPublication(profile, receipt.row);
      JSONObject saved = library.saved(receipt.row);
      if (saved == null || DownloadMetadataValues.bytes(saved) != receipt.bytes) {
        throw new IOException("恢复下载记录未完成");
      }
    }
    forget(receipt.file);
  }

  private static boolean matchesPublishedFile(Context profile, Receipt receipt) throws IOException {
    Uri uri = receipt.uri;
    if (!"content".equals(uri.getScheme())) return false;
    List<String> path = uri.getPathSegments();
    if ((profile.getPackageName() + ".saved-downloads").equals(uri.getAuthority())) {
      if (path.size() != 3 || !String.valueOf(receipt.slot).equals(path.get(0))
          || !receipt.row.optString("name").equals(path.get(2))) return false;
      File saved = SavedDownloadProvider.resolve(profile, uri);
      if (!saved.isFile()) {
        File part = new File(saved.getParentFile(), "payload.part");
        if (part.exists() && !part.delete()) throw new IOException("未发布的下载无法清理");
        return false;
      }
      try (InputStream input = new FileInputStream(saved)) {
        return matchesContents(input, receipt);
      }
    }
    if (Build.VERSION.SDK_INT < 29 || !"media".equals(uri.getAuthority()) || path.size() != 3
        || !"downloads".equals(path.get(1)) || !path.get(2).matches("[0-9]+")) return false;
    try (Cursor cursor = profile.getContentResolver().query(uri, new String[]{
        MediaStore.MediaColumns.IS_PENDING, MediaStore.MediaColumns.RELATIVE_PATH,
        MediaStore.MediaColumns.OWNER_PACKAGE_NAME, MediaStore.MediaColumns.DISPLAY_NAME
    }, null, null, null)) {
      if (cursor == null) throw new IOException("下载目录暂时无法读取");
      if (!cursor.moveToFirst()) return false;
      if (!profile.getPackageName().equals(cursor.getString(2))
          || !BrowserDownloadStore.directory(receipt.slot).equals(cursor.getString(1))
          || !receipt.row.optString("name").equals(cursor.getString(3))) return false;
      if (cursor.getInt(0) != 0) {
        if (profile.getContentResolver().delete(uri, null, null) != 1) {
          throw new IOException("未发布的下载无法清理");
        }
        return false;
      }
    }
    try (InputStream input = profile.getContentResolver().openInputStream(uri)) {
      if (input == null) throw new IOException("已保存的下载暂时无法读取");
      return matchesContents(input, receipt);
    }
  }

  private static boolean matchesContents(InputStream input, Receipt receipt) throws IOException {
    MessageDigest digest = sha256();
    long bytes = 0;
    byte[] buffer = new byte[65536];
    int count;
    while ((count = input.read(buffer)) != -1) {
      bytes += count;
      if (bytes > receipt.bytes) return false;
      digest.update(buffer, 0, count);
    }
    return bytes == receipt.bytes && receipt.digest.equals(hex(digest.digest()));
  }

  static MessageDigest sha256() {
    try {
      return MessageDigest.getInstance("SHA-256");
    } catch (NoSuchAlgorithmException impossible) {
      throw new AssertionError(impossible);
    }
  }

  private static String hex(byte[] digest) {
    char[] result = new char[digest.length * 2];
    String digits = "0123456789abcdef";
    for (int i = 0; i < digest.length; i++) {
      result[2 * i] = digits.charAt((digest[i] & 0xff) >>> 4);
      result[2 * i + 1] = digits.charAt(digest[i] & 0x0f);
    }
    return new String(result);
  }

  private static final class Receipt {
    final File file;
    final JSONObject row;
    final String digest;
    final int slot;
    final long bytes;
    final Uri uri;

    Receipt(File file, JSONObject row, String digest, int slot, long bytes, Uri uri) {
      this.file = file;
      this.row = row;
      this.digest = digest;
      this.slot = slot;
      this.bytes = bytes;
      this.uri = uri;
    }
  }
}
