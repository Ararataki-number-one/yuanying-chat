package local.pocketchat;

import android.app.Activity;
import android.widget.*;
import java.util.*;
import java.util.function.Consumer;

/** Quick-access per-environment webpage language & multi-language priority sheet (Accept-Language / navigator.languages / Intl). */
final class BrowserLanguageUi {
  private BrowserLanguageUi() {}

  private static final String[][] QUICK_MODES = {
      {FingerprintEnvironmentPolicy.MODE_APP, "跟随应用语言（默认）", "软件为中文时网页用中文，否则自动用英文"},
      {FingerprintEnvironmentPolicy.MODE_AUTO, "跟随出口 IP（防关联）", "自动对齐当前出口地区的语言与 Accept-Language"},
      {"zh-CN", "简体中文 · zh-CN", "优先显示中文网页，兼容英文回退"},
      {"zh-TW", "繁體中文 · zh-TW", "优先显示繁体中文网页"},
      {"en-US", "英语（美国）· en-US", "主流国际站默认英文界面"},
      {"ja-JP", "日语 · ja-JP", "日本站点原生日语界面"},
      {FingerprintEnvironmentPolicy.MODE_SYSTEM, "跟随手机系统", "使用当前设备系统语言"}
  };

  private static final String[][] APPEND_CHIPS = {
      {"zh-CN", "+ 简体中文"},
      {"en-US", "+ English"},
      {"ja-JP", "+ 日本語"},
      {"zh-TW", "+ 繁體中文"},
      {"ko-KR", "+ 한국어"},
      {"es-ES", "+ Español"},
      {"fr-FR", "+ Français"},
      {"de-DE", "+ Deutsch"}
  };

  static void show(Activity activity, String envName, String currentLocaleMode, String exitCountryCode,
      Consumer<String> onApply) {
    show(activity, envName, currentLocaleMode, exitCountryCode, AppLanguage.currentUiLanguage(activity), onApply);
  }

  static void show(Activity activity, String envName, String currentLocaleMode, String exitCountryCode,
      String appLanguageTag, Consumer<String> onApply) {
    if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
    final String initialMode = currentLocaleMode == null || currentLocaleMode.isEmpty()
        ? FingerprintEnvironmentPolicy.MODE_APP : currentLocaleMode;
    final String[] selectedMode = {initialMode};

    String exitHint = "";
    if (exitCountryCode != null && exitCountryCode.length() == 2) {
      FingerprintEnvironmentPolicy.LocaleProfile p = FingerprintEnvironmentPolicy.resolveForExit(exitCountryCode, "");
      if (p != null) exitHint = " · 当前出口 " + p.countryCode + "（建议 " + p.locale + "）";
    }
    String sub = (envName == null || envName.isEmpty() ? "当前环境" : envName)
        + " · 当前：" + FingerprintEnvironmentPolicy.formatLocaleModeLabel(initialMode, exitCountryCode, appLanguageTag) + exitHint;
    BrowserLibraryComposeSheets.language(activity,sub,initialMode,exitCountryCode,appLanguageTag,QUICK_MODES,APPEND_CHIPS,onApply);
  }
}
