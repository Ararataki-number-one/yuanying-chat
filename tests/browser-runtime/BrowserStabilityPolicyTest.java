package local.pocketchat;

import java.util.List;

/** Boundary checks for renderer pressure, snapshot selection and IME scale stability. */
public final class BrowserStabilityPolicyTest {
  private static int passed;

  private static void check(boolean value, String name) {
    if (!value) throw new AssertionError(name);
    passed++;
  }

  public static void main(String[] args) {
    int[][] cases = {{0,3,2}, {5,3,2}, {10,2,1}, {15,1,1}, {20,2,1}, {40,1,1}, {80,1,1}};
    for (int[] row : cases) {
      check(SyncedBrowserSession.hotTabLimit(row[0], false) == row[1], "foreground " + row[0]);
      check(SyncedBrowserSession.hotTabLimit(row[0], true) == row[2], "paused " + row[0]);
    }
    var tabs = List.of(
        new TabHibernationPolicy.Entry(0, true, true, false, 1),
        new TabHibernationPolicy.Entry(1, false, true, false, 9),
        new TabHibernationPolicy.Entry(2, false, false, false, 2),
        new TabHibernationPolicy.Entry(3, false, true, false, 5));
    check(TabHibernationPolicy.selectForHibernation(tabs, 2).equals(List.of(3)), "coldest live tab");
    check(TabHibernationPolicy.selectForHibernation(tabs, 1).equals(List.of(3, 1)), "keep only selected");
    check(BrowserStabilityPolicy.shouldLockMobileImeScale(false, false, true, 1.25), "mobile input");
    check(!BrowserStabilityPolicy.shouldLockMobileImeScale(false, true, true, 1.25), "auth input");
    check(!BrowserStabilityPolicy.shouldLockMobileImeScale(false, false, false, 1.25), "keyboard hidden");
    check(!BrowserStabilityPolicy.shouldLockMobileImeScale(true, false, true, 1.25), "desktop input");
    check(!BrowserStabilityPolicy.shouldLockMobileImeScale(false, false, true, Double.NaN), "invalid scale");
    System.out.println("BrowserStabilityPolicyTest PASS " + passed + " checks");
  }
}
