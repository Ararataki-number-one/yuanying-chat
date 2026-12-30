package local.pocketchat;

import android.content.Context;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Encrypted local persistence for Mobile evening roll-call check-in.
 *
 * <p>Sensitive credentials (password, token, cookie, push keys) are stored exclusively inside
 * {@link SecretStore} (Android Keystore AES-256-GCM). Runtime state and scrubbed run history
 * are written atomically to app-private storage.
 */
final class RollCallStore {
  private RollCallStore() {}

  private static final String SECRET_SLOT = "lumalink-rollcall-config";
  private static final String STATE_FILE = "rollcall_state.json";
  private static final String RUNS_FILE = "rollcall_runs.json";
  private static final int MAX_RUNS = 80;
  private static final Object LOCK = new Object();

  static RollCallModel.Config loadConfig(Context context) {
    synchronized (LOCK) {
      Context global = Profiles.global(context);
      byte[] data = null;
      try {
        data = new SecretStore(global).get(SECRET_SLOT);
        if (data == null || data.length == 0) return RollCallModel.Config.defaults();
        JSONObject o = new JSONObject(new String(data, StandardCharsets.UTF_8));
        return RollCallModel.Config.fromJson(o);
      } catch (Exception ignored) {
        return RollCallModel.Config.defaults();
      } finally {
        if (data != null) Arrays.fill(data, (byte) 0);
      }
    }
  }

  static void saveConfig(Context context, RollCallModel.Config cfg) throws Exception {
    synchronized (LOCK) {
      Context global = Profiles.global(context);
      byte[] raw = cfg.toJson().toString().getBytes(StandardCharsets.UTF_8);
      try {
        new SecretStore(global).put(SECRET_SLOT, raw);
      } finally {
        Arrays.fill(raw, (byte) 0);
      }
    }
  }

  static RollCallModel.RuntimeState loadState(Context context) {
    synchronized (LOCK) {
      try {
        File f = new File(Profiles.global(context).getFilesDir(), STATE_FILE);
        if (!f.isFile()) return RollCallModel.RuntimeState.empty();
        String txt = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        return RollCallModel.RuntimeState.fromJson(new JSONObject(txt));
      } catch (Exception ignored) {
        return RollCallModel.RuntimeState.empty();
      }
    }
  }

  static void saveState(Context context, RollCallModel.RuntimeState state) {
    synchronized (LOCK) {
      try {
        File f = new File(Profiles.global(context).getFilesDir(), STATE_FILE);
        atomicWrite(f, state.toJson().toString().getBytes(StandardCharsets.UTF_8));
      } catch (Exception ignored) {}
    }
  }

  static List<RollCallModel.RunRecord> loadRuns(Context context) {
    synchronized (LOCK) {
      try {
        File f = new File(Profiles.global(context).getFilesDir(), RUNS_FILE);
        if (!f.isFile()) return Collections.emptyList();
        String txt = new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        JSONArray arr = new JSONArray(txt);
        List<RollCallModel.RunRecord> out = new ArrayList<>(arr.length());
        for (int i = 0; i < arr.length(); i++) {
          JSONObject o = arr.optJSONObject(i);
          if (o != null) out.add(RollCallModel.RunRecord.fromJson(o));
        }
        return Collections.unmodifiableList(out);
      } catch (Exception ignored) {
        return Collections.emptyList();
      }
    }
  }

  static List<RollCallModel.RunRecord> appendRun(Context context, RollCallModel.RunRecord rec) {
    synchronized (LOCK) {
      List<RollCallModel.RunRecord> existing = new ArrayList<>(loadRuns(context));
      existing.add(0, rec);
      if (existing.size() > MAX_RUNS) {
        existing = new ArrayList<>(existing.subList(0, MAX_RUNS));
      }
      JSONArray arr = new JSONArray();
      for (RollCallModel.RunRecord r : existing) arr.put(r.toJson());
      try {
        File f = new File(Profiles.global(context).getFilesDir(), RUNS_FILE);
        atomicWrite(f, arr.toString().getBytes(StandardCharsets.UTF_8));
      } catch (Exception ignored) {}
      return Collections.unmodifiableList(existing);
    }
  }

  private static void atomicWrite(File target, byte[] bytes) throws Exception {
    File parent = target.getParentFile();
    if (parent != null && !parent.exists()) parent.mkdirs();
    File tmp = new File(parent, target.getName() + ".tmp");
    try (FileOutputStream fos = new FileOutputStream(tmp)) {
      fos.write(bytes);
      fos.getFD().sync();
    }
    if (!tmp.renameTo(target)) {
      try (FileOutputStream fos = new FileOutputStream(target)) {
        fos.write(bytes);
      }
      tmp.delete();
    }
  }
}
