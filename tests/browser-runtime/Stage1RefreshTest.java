package local.pocketchat;

import java.util.List;
import org.json.JSONObject;

/** Ordinary refresh admission and Android-free trim decisions. */
public final class Stage1RefreshTest {
  private static void check(boolean result, String message) {
    if (!result) throw new AssertionError(message);
  }

  private static JSONObject snapshot(long revision, long time) {
    return J.obj("syncUuid", "env", "revision", revision, "updatedAtMs", time);
  }

  public static void main(String[] args) throws Exception {
    JSONObject local = snapshot(9, 90);
    check(BrowserEpoch.needsPull(-1, 5, true), "legacy refresh must still fetch");
    for (String owner : List.of("", "pc")) {
      var grant = new PayloadRefresh("env", "pc", owner, "start", 5);
      check(!grant.accepts(owner, "start", 5, local, snapshot(5, 100)), "v9 restored vs PC v5");
      check(!grant.accepts(owner, "start", 5, local, snapshot(9, 90)), "ambiguous equal clock");
      check(!grant.accepts(owner, "start", 5, local, snapshot(10, 89)), "clock regression");
      check(!grant.accepts(owner, "start", 5, local, snapshot(10, 91).put("updatedAtMs", "95")), "invalid clock");
      check(!grant.accepts(owner, "start", 5, local, snapshot(10, 91).put("updatedAtMs", (Object)null)), "missing clock");
      check(!grant.accepts(owner, "changed", 5, local, snapshot(11, 120)), "concurrent handoff");
      check(!grant.accepts("other", "start", 5, local, snapshot(11, 120)), "rebound peer");
      check(!grant.accepts(owner, "start", 5, snapshot(12, 130), snapshot(11, 120)), "concurrent live save");
      check(!grant.accepts(owner, "start", 12, local, snapshot(11, 120)), "summary advanced");
      check(!grant.accepts(owner, "start", 5, local, snapshot(11, 120).put("syncUuid","wrong")), "wrong UUID");
      check(grant.accepts(owner, "start", 5, local, snapshot(9, 91)), "same revision, newer payload");
      check(grant.accepts(owner, "start", 5, local, snapshot(10, 91)), "newer payload");
      check(!grant.accepts(owner, "start", 0, null, snapshot(4, 90)), "older than request");
      check(grant.accepts(owner, "start", 5, null, snapshot(5, 50)), "first full payload");
    }
    check(!new PayloadRefresh("env", "pc", "other", "start", 5)
        .accepts("other", "start", 5, local, snapshot(12, 150)), "foreign owner");
    int hidden = BrowserStabilityPolicy.effectiveTrim(20, false);
    check(TabHibernationPolicy.maxHotTabsForTrimLevel(hidden) == 1
        && TabHibernationPolicy.shouldRecycleBackgroundThumbnails(hidden), "hidden cache");
    check(BrowserStabilityPolicy.effectiveTrim(10, true) == 10, "foreground budget");
    check(BrowserStabilityPolicy.effectiveTrim(5, false) == 5, "mild trim");
    var entries = List.of(new TabHibernationPolicy.Entry(0,true,true,false,0),
        new TabHibernationPolicy.Entry(1,false,true,true,1),
        new TabHibernationPolicy.Entry(2,false,true,false,2));
    check(TabHibernationPolicy.selectForHibernation(entries,1).equals(List.of(2)), "selected/busy protected");
    for (int mb : new int[]{64, 192, 512}) {
      int budget = BrowserStabilityPolicy.mapTileBudget((long)mb << 20);
      check(budget == (mb == 64 ? 4 : mb == 192 ? 8 : 12) * 1048576, "tile bytes");
      System.out.println("heap MiB=" + mb + " tile budget bytes=" + budget);
    }
    System.out.println("PASS Stage1RefreshTest W6-01, tab retention and tile budgets");
  }
}
