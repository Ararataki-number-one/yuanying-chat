package local.pocketchat;

import android.content.Context;

/** Resolves the app's active UI language and derives the matching default browser locale (Chinese -> Chinese, otherwise en-US). */
final class AppLanguage {
  private AppLanguage() {}

  static final String SETTING="appLanguage";

  static boolean english(Context context){
    return "en-US".equals(currentUiLanguage(context));
  }

  static String currentUiLanguage(Context context) {
    if (context != null) {
      try {
        String tag = AppSettings.get(context,SETTING,context.getString(R.string.app_ui_language));
        if ("system".equals(tag)) {
          String lang=context.getResources().getConfiguration().getLocales().get(0).getLanguage();
          return "zh".equals(lang)?"zh-CN":"en-US";
        }
        if (tag != null && !tag.trim().isEmpty()) return tag.trim();
      } catch (RuntimeException ignored) {}
    }
    return FingerprintEnvironmentPolicy.DEFAULT_APP_LANGUAGE;
  }

  static String browserLocale(Context context) {
    return FingerprintEnvironmentPolicy.resolveAppBrowserLocale(currentUiLanguage(context));
  }
}
