package local.pocketchat;

import android.content.Context;

final class Profiles {
  static final int MAX = 8;
  static int processSlot() { return 0; }
  static Context global(Context c) { throw new AssertionError("unexpected global context"); }
  static Context context(Context c, int slot) { throw new AssertionError("unexpected remote context"); }
}
