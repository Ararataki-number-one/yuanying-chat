package local.pocketchat;

import android.content.Context;

/** Resolves the app's active UI language and derives the matching default browser locale (Chinese -> Chinese, otherwise en-US). */
final class AppLanguage {
  private AppLanguage() {}

  static String currentUiLanguage(Context context) {
    if (context != null) {
      try {
        String tag = context.getString(R.string.app_ui_language);
        if (tag != null && !tag.trim().isEmpty()) return tag.trim();
      } catch (RuntimeException ignored) {}
    }
    return FingerprintEnvironmentPolicy.DEFAULT_APP_LANGUAGE;
  }

  static String browserLocale(Context context) {
    return FingerprintEnvironmentPolicy.resolveAppBrowserLocale(currentUiLanguage(context));
  }
}
