package local.pocketchat;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.json.JSONArray;
import org.json.JSONObject;

/** Actual PocketMemoryStore executor and callbacks. Only Android and navigation boundaries are fakes. */
public final class MemoryHost {
  private static final WindowHomeActivity home = new WindowHomeActivity();
  private static final String URL = "https://example.org/privatepath?query=markeralpha#markerbeta";
  private static final String FIRST = "00000000-0000-0000-0000-000000000001";
  private static int checks;

  private static void check(boolean ok, String purpose) {
    if (!ok) throw new AssertionError(purpose);
    checks++;
  }

  private static Runnable next() throws Exception {
    Runnable task = Handler.callbacks.poll(10, TimeUnit.SECONDS);
    if (task == null) throw new AssertionError("missing UI callback");
    return task;
  }

  private static int refresh() throws Exception {
    AtomicReference<Integer> total = new AtomicReference<>();
    PocketMemoryStore.refresh(home, total::set);
    next().run();
    return total.get();
  }

  private static List<PocketMemoryStore.Hit> query(PocketMemoryStore.Search search,
      String text, String kind) throws Exception {
    AtomicReference<List<PocketMemoryStore.Hit>> result = new AtomicReference<>();
    search.query(text,kind,(rows,error)->{
      check(error==PocketRustCore.MemoryError.NONE,"successful search error="+error);
      result.set(rows);
    });
    next().run();
    return result.get();
  }

  private static JSONObject environment(int slot, String id, int generation, String name) {
    return J.obj("created", true, "environmentId", id, "slot", slot, "generation", generation,
        "opened", 5000, "name", name, "draft", "privateDraftMarker");
  }

  private static void assertPrivate(String text) {
    check(!text.contains("privatepath") && !text.contains("markeralpha") && !text.contains("markerbeta")
        && !text.contains("privateDraftMarker"), "index excludes URL path, query, fragment and draft");
  }

  private static void run(boolean live, Path files) throws Exception {
    var busy=PocketRustCore.decodeMemory("{\"ok\":false,\"error\":\"storage_unavailable\",\"retryable\":true}",JSONArray.class);
    var failed=PocketRustCore.decodeMemory("{\"ok\":false,\"error\":\"storage_failure\"}",JSONArray.class);
    check(busy.retryable()&&busy.value==null,"busy");
    check(!failed.retryable()&&failed.value==null&&failed.error==PocketRustCore.MemoryError.STORAGE_FAILURE,"storage failure");
    home.files = files.toFile();
    Profiles.root = home;
    Path db = files.resolve("pocket_memory.sqlite3");
    check(PocketRustCore.isNativeActive() == live, "requested backend");
    ProfileCatalog.rows = J.arr(
        environment(0, FIRST, 1, "设计工作台").put("notes", "指纹浏览器 Pocket").put("favorite", true),
        environment(1, "00000000-0000-0000-0000-000000000002", 1, "Studio"),
        environment(2, "retired", 1, "Hidden").put("deleting", true),
        environment(3, "reset", 1, "Hidden").put("resetting", true));
    Profiles.slots[0].prefs.put("bookmarks", J.arr(J.obj("url", URL, "title", URL)).toString());
    Profiles.slots[1].prefs.put("history", J.arr(J.obj("url", URL, "title", "浏览 History")).toString());
    check(refresh() == 5 && refresh() == 5, "idempotent reconciliation across four kinds");
    check(Files.isRegularFile(db) == live, "only Rust writes SQLite");
    JSONArray stored = PocketRustCore.memorySearch(db.toString(), null, null, "", 20);
    assertPrivate(stored.toString());
    check(PocketRustCore.memorySearch(db.toString(), FIRST, null, "", 20).length() == 3,
        "environment isolation");
    if (live) {
      try (var entries = Files.list(files)) {
        for (Path entry : entries.toList()) {
          if (entry.getFileName().toString().endsWith(".sync")) continue;
          assertPrivate(new String(Files.readAllBytes(entry), StandardCharsets.ISO_8859_1));
        }
      }
    }
    PocketMemoryStore.Search search = new PocketMemoryStore.Search(home);
    check(query(search, "设计", "env").size() == 1, "Chinese environment");
    check(query(search, " 浏览 ", null).size() == 2, "all kinds");
    check(query(search, "history", "history").size() == 1, "English case-insensitive history");
    check(query(search, "浏览", "bookmark").isEmpty(), "kind filter");
    List<PocketMemoryStore.Hit> notes = query(search, "纹浏览 pocket", "note");
    check(notes.size() == 1 && notes.get(0).title.contains("指纹"), "CJK phrase plus Latin term");
    notes.get(0).open(home);
    next().run();
    check(home.note != null && home.launched == null, "note opens its environment editor");
    PocketMemoryStore.Hit saved = query(search, "example", "bookmark").get(0);
    check(saved.title.equals("example.org") && !saved.detail.contains("markeralpha"), "host-only preview");
    saved.open(home);
    next().run();
    check(home.launched.slot == 0 && URL.equals(home.launched.url), "URL resolved from source at open");
    home.launched = null;
    // Hold posted callbacks until the generation is superseded or the sheet is dismissed.
    search.query("history", null, (hits,error) -> { throw new AssertionError("superseded result"); });
    Runnable obsolete = next();
    search.query("example", null, (hits,error) -> { throw new AssertionError("closed result"); });
    Runnable closed = next();
    obsolete.run();
    search.close();
    closed.run();
    check(Handler.callbacks.isEmpty(), "superseded and dismissed callbacks discarded");

    ProfileCatalog.rows.put(0, environment(0, FIRST, 2, "Replacement"));
    saved.open(home);
    next().run();
    check(home.launched == null, "obsolete hit cannot open after slot generation change");
    check(refresh() == 4, "removed notes pruned");
    PocketMemoryStore.Search current = new PocketMemoryStore.Search(home);
    check(query(current, "指纹", null).isEmpty(), "deleted note no longer searchable");
    PocketMemoryStore.Hit replacement = query(current, "example", "bookmark").get(0);
    check(!saved.id.equals(replacement.id), "entry ID incorporates generation");
    Profiles.slots[0].prefs.remove("bookmarks");
    replacement.open(home);
    next().run();
    check(home.launched == null && refresh() == 3, "deleted bookmark rejected and pruned");
    ProfileCatalog.rows.getJSONObject(1).put("created", false);
    check(refresh() == 1, "retired environment and its history pruned");
    String remaining = PocketRustCore.memorySearch(db.toString(), null, null, "", 10).getJSONObject(0).getString("id");
    check(PocketRustCore.memoryDelete(db.toString(), remaining) && PocketMemoryStore.count(home) == 0,
        "remove index row without changing its source");
    PocketMemoryStore.rebuild(home, () -> check(PocketMemoryStore.count(home) == 1, "rebuild restores index"));
    next().run();
    check(query(new PocketMemoryStore.Search(home), "replacement", "env").size() == 1, "rebuilt record searchable");
  }

  public static void main(String[] args) {
    try {
      run(args[0].equals("live"), Path.of(args[1]));
      System.out.println("PocketMemoryStore " + args[0] + " " + checks + " checks passed");
    } catch (Throwable failure) {
      failure.printStackTrace();
      System.exit(1);
    }
    System.exit(0); // The production process-wide writer is a non-daemon executor.
  }
}

final class BrowserActivity { static final int MAX_TABS = 8; }
final class Profiles {
  static final int MAX = 8;
  static Context root;
  static final Context[] slots = { new Context(), new Context() };
  static Context global(Context context) { return root; }
  static Context context(Context app, int slot) { return slots[slot]; }
}
final class ProfileCatalog {
  static JSONArray rows;
  static ProfileCatalog get(Context app) { return new ProfileCatalog(); }
  JSONArray list() { return rows; }
  JSONObject item(int slot) { return rows.optJSONObject(slot); }
  void opened(int slot) {}
}
final class WindowHomeActivity extends Activity {
  JSONObject note;
  void metadata(JSONObject row) { note = row; }
  static JSONObject selectionIdentity(JSONObject row) { return row; }
}
final class EnvironmentOverviewUi {
  static Intent browserOpening(Activity activity, int slot) {
    Intent target = new Intent();
    target.slot = slot;
    return target;
  }
  static boolean matchesBrowserRequest(Intent target, JSONObject row) { return target.slot == row.optInt("slot"); }
}
