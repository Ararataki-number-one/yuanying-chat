package local.pocketchat;

import android.app.Activity;

/** One appearance and web-color sheet for Settings, search and browser entry points. */
final class AppearancePicker {
  private AppearancePicker(){}
  static void show(Activity activity){SettingsComposeSheets.appearance(activity);}
}
