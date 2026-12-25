package local.pocketchat;

import android.content.Context;
import android.content.Intent;

/** Resolves the app's active UI language and derives the matching default browser locale (Chinese -> Chinese, otherwise en-US). */
final class AppLanguage {
  private AppLanguage() {}

  static final String SETTING="appLanguage";
  private static volatile String cachedTag;

  static void cacheFrom(String tag) {
    cachedTag = (tag != null && !tag.trim().isEmpty()) ? tag.trim() : null;
  }

  static void set(Context context, String code) {
    String normalized = (code != null && !code.trim().isEmpty()) ? code.trim() : FingerprintEnvironmentPolicy.DEFAULT_APP_LANGUAGE;
    cachedTag = normalized;
    AppSettings.put(context, SETTING, normalized);
    PocketThemeState.changed();
    if (context != null) {
      context.sendBroadcast(new Intent(context.getPackageName() + ".APPEARANCE_CHANGED").setPackage(context.getPackageName()));
    }
  }

  static boolean english(Context context){
    return "en-US".equals(currentUiLanguage(context));
  }

  static String currentUiLanguage(Context context) {
    if (context != null) {
      try {
        String tag = cachedTag;
        if (tag == null) {
          tag = AppSettings.get(context, SETTING, context.getString(R.string.app_ui_language));
          if (tag != null && !tag.trim().isEmpty()) cachedTag = tag.trim();
        }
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
