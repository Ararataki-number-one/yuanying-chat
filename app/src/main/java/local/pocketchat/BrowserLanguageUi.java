package local.pocketchat;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.RippleDrawable;
import android.text.Editable;
import android.text.InputFilter;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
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
    ReferenceUi.Modal dialog = new ReferenceUi.Modal(activity, "网页语言设置").subtitle(sub).asSheet();
    LinearLayout body = dialog.body;
    int dp = DesignUi.dp(activity, 1);

    ReferenceUi.modalSection(body, "快捷切换");
    LinearLayout quickGroup = ReferenceUi.modalGroup(activity);
    final EditText[] customInputRef = {null};
    final Runnable[] refreshPreviewRef = {null};
    final LinearLayout[] quickRows = new LinearLayout[QUICK_MODES.length];
    final boolean[] initialized = {false};

    Runnable syncQuickChoices = () -> {
      String typed = customInputRef[0] == null ? "" : customInputRef[0].getText().toString().trim();
      String activeCode = typed.isEmpty() ? selectedMode[0] : typed;
      for (int i = 0; i < QUICK_MODES.length; i++) {
        boolean checked = QUICK_MODES[i][0].equalsIgnoreCase(activeCode);
        ReferenceUi.setModalChoiceSelected(quickRows[i], checked, initialized[0]);
      }
    };
    for (int i = 0; i < QUICK_MODES.length; i++) {
      final String code = QUICK_MODES[i][0];
      final String title = QUICK_MODES[i][1];
      final String subtitle = QUICK_MODES[i][2];
      boolean checked = code.equalsIgnoreCase(initialMode);
      quickRows[i] = ReferenceUi.modalChoice(quickGroup, title, subtitle, checked, () -> {
        selectedMode[0] = code;
        if (customInputRef[0] != null) {
          if (FingerprintEnvironmentPolicy.isCustomLocaleMode(code)) {
            customInputRef[0].setText(code);
            customInputRef[0].setSelection(code.length());
          } else {
            customInputRef[0].setText("");
          }
        }
        syncQuickChoices.run();
        if (refreshPreviewRef[0] != null) refreshPreviewRef[0].run();
      });
    }
    body.addView(quickGroup, new LinearLayout.LayoutParams(-1, -2));

    // All 28 country/region language presets button
    LinearLayout moreCard = ReferenceUi.modalActionCard(activity);
    ReferenceUi.modalRowAction(moreCard, "globe",
        "选择更多国家/地区语言（共 " + FingerprintEnvironmentPolicy.LANGUAGE_PRESETS.size() + " 种）", false, () ->
            showAllPresetsPicker(activity, selectedMode[0], picked -> {
              selectedMode[0] = picked;
              if (customInputRef[0] != null) customInputRef[0].setText(picked);
              if (refreshPreviewRef[0] != null) refreshPreviewRef[0].run();
            }));
    LinearLayout.LayoutParams mp = new LinearLayout.LayoutParams(-1, -2);
    mp.topMargin = dp * 10;
    body.addView(moreCard, mp);

    // Custom multi-language priority input card
    ReferenceUi.modalSection(body, "自定义语言或多语言顺序");
    LinearLayout customCard = ReferenceUi.modalGroup(activity);
    String initialCustom = FingerprintEnvironmentPolicy.isCustomLocaleMode(initialMode) ? initialMode : "";
    EditText customInput = ReferenceUi.mono(ReferenceUi.modalInput(
        customCard, "BCP-47 语言优先级（逗号分隔，最多 6 项）", initialCustom, "例如：zh-CN,en-US,ja-JP"));
    customInput.setSingleLine(true);
    customInput.setImeOptions(EditorInfo.IME_ACTION_DONE);
    customInput.setFilters(new InputFilter[]{new InputFilter.LengthFilter(160)});
    customInputRef[0] = customInput;

    // Quick-append language chips
    HorizontalScrollView chipScroll = new HorizontalScrollView(activity);
    chipScroll.setHorizontalScrollBarEnabled(false);
    LinearLayout chipRow = DesignUi.row(activity);
    chipRow.setPadding(dp * 14, dp * 2, dp * 14, dp * 10);
    for (int i = 0; i < APPEND_CHIPS.length; i++) {
      final String tag = APPEND_CHIPS[i][0];
      Button chip = new Button(activity);
      chip.setAllCaps(false);
      chip.setText(APPEND_CHIPS[i][1]);
      chip.setTextSize(12);
      chip.setTypeface(ReferenceUi.TYPE_MEDIUM);
      chip.setTextColor(ReferenceUi.brandBlue());
      chip.setMinHeight(dp * 32);
      chip.setMinimumHeight(dp * 32);
      chip.setMinWidth(0);
      chip.setMinimumWidth(0);
      chip.setPadding(dp * 10, dp * 4, dp * 10, dp * 4);
      chip.setBackground(new RippleDrawable(
          ColorStateList.valueOf(ReferenceUi.tone(0x1e0067d8, 0x3082b3ff)),
          new ReferenceUi.AdaptiveSurface(activity, 16, 0x140067d8, 0x246da4ff, 0x240067d8, 0x386da4ff),
          new ReferenceUi.AdaptiveSurface(activity, 16, Color.WHITE, Color.WHITE)));
      ReferenceUi.attachPressScale(chip, 0.94f);
      chip.setOnClickListener(v -> {
        ReferenceUi.hapticTick(v);
        String cur = customInput.getText().toString().trim();
        String combined = cur.isEmpty() ? tag : (cur + "," + tag);
        String norm = FingerprintEnvironmentPolicy.normalizeLocaleList(combined);
        String nextText = norm.isEmpty() ? combined : norm;
        customInput.setText(nextText);
        customInput.setSelection(nextText.length());
      });
      LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
      if (i > 0) clp.setMarginStart(dp * 6);
      chipRow.addView(chip, clp);
    }
    chipScroll.addView(chipRow);
    customCard.addView(chipScroll, new LinearLayout.LayoutParams(-1, -2));
    body.addView(customCard, new LinearLayout.LayoutParams(-1, -2));

    // Live effective preview panel
    LinearLayout previewWell = DesignUi.column(activity);
    previewWell.setBackground(new ReferenceUi.RecessedBoxDrawable(activity, 12f));
    previewWell.setPadding(dp * 12, dp * 10, dp * 12, dp * 10);
    TextView previewTitle = ReferenceUi.crisp(ReferenceUi.workspaceText(activity, "生效预览（同步网页与请求头）", 12, ReferenceUi.secondaryInk(), true));
    previewTitle.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
    previewWell.addView(previewTitle, new LinearLayout.LayoutParams(-1, -2));
    TextView previewBody = ReferenceUi.mono(ReferenceUi.workspaceText(activity, "", 12, ReferenceUi.inkPrimary(), false));
    previewBody.setPadding(0, dp * 4, 0, 0);
    previewWell.addView(previewBody, new LinearLayout.LayoutParams(-1, -2));
    LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(-1, -2);
    pLp.topMargin = dp * 10;
    body.addView(previewWell, pLp);

    TextView errBanner = ReferenceUi.modalErrorBanner(body);

    Runnable refreshPreview = () -> {
      String typed = customInput.getText().toString().trim();
      String modeToEval = typed.isEmpty() ? selectedMode[0] : typed;
      syncQuickChoices.run();
      String nextPreview;
      if (!typed.isEmpty() && FingerprintEnvironmentPolicy.normalizeLocaleList(typed).isEmpty()) {
        nextPreview = "格式无效，请输入如 zh-CN 或 zh-CN,en-US,ja-JP";
        errBanner.setText("请输入有效的 BCP-47 语言标签（如 zh-CN、en-US、es-ES），多个请用英文逗号分隔。");
        errBanner.setVisibility(View.VISIBLE);
      } else {
        errBanner.setVisibility(View.GONE);
        String resolved = FingerprintEnvironmentPolicy.resolveEffectiveLocale(modeToEval, exitCountryCode, appLanguageTag);
        if (FingerprintEnvironmentPolicy.MODE_SYSTEM.equals(modeToEval)) {
          String sys = Locale.getDefault().toLanguageTag();
          nextPreview = "模式：跟随手机系统\nnavigator.language：" + sys;
        } else if (resolved.isEmpty()) {
          nextPreview = "模式：自动跟随出口 IP（连网核验出口后自动生效）";
        } else {
          String primary = FingerprintEnvironmentPolicy.primaryLocale(resolved);
          String accept = FingerprintEnvironmentPolicy.acceptLanguagesForLocale(resolved);
          String navLangs = ChromiumFingerprintRuntime.cdpAcceptLanguage(accept).replace(",", ", ");
          nextPreview = "navigator.language / Intl：" + primary
              + "\nnavigator.languages：[" + navLangs + "]"
              + "\nHTTP Accept-Language：" + accept;
        }
      }
      boolean textChanged = initialized[0] && !nextPreview.contentEquals(previewBody.getText());
      previewBody.setText(nextPreview);
      if (textChanged) ReferenceUi.animateContentReveal(previewBody, 0);
    };
    refreshPreviewRef[0] = refreshPreview;

    customInput.addTextChangedListener(new TextWatcher() {
      @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
      @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
        String raw = s == null ? "" : s.toString().trim();
        if (!raw.isEmpty()) selectedMode[0] = raw;
        refreshPreview.run();
      }
      @Override public void afterTextChanged(Editable s) {}
    });

    ReferenceUi.modalFooterNote(body, "仅作用于当前环境，保存后会重新加载当前网页以立即同步 HTTP Accept-Language、navigator.languages 与 Intl。");
    refreshPreview.run();
    initialized[0] = true;

    dialog.buttons("取消", dialog::dismiss, "应用并重新加载", () -> {
      String typed = customInput.getText().toString().trim();
      String candidate = typed.isEmpty() ? selectedMode[0] : typed;
      if (FingerprintEnvironmentPolicy.isCustomLocaleMode(candidate)) {
        String norm = FingerprintEnvironmentPolicy.normalizeLocaleList(candidate);
        if (norm.isEmpty()) {
          ReferenceUi.fieldError(customInput, errBanner, "语言代码格式无效，请输入如 zh-CN 或 zh-CN,en-US,ja-JP。");
          dialog.resize();
          return;
        }
        candidate = norm;
      }
      if (!FingerprintEnvironmentPolicy.isValidLocaleMode(candidate)) {
        ReferenceUi.fieldError(customInput, errBanner, "请选择或输入有效的网页语言。");
        dialog.resize();
        return;
      }
      ReferenceUi.hapticConfirm(dialog.root);
      dialog.dismiss();
      if (onApply != null) onApply.accept(candidate);
    });
    dialog.show();
    ReferenceUi.staggerReveal(quickGroup, 20, 120);
  }

  private static void showAllPresetsPicker(Activity activity, String currentCode, Consumer<String> onPicked) {
    ReferenceUi.Modal picker = new ReferenceUi.Modal(activity, "选择国家/地区语言")
        .subtitle("共 " + FingerprintEnvironmentPolicy.LANGUAGE_PRESETS.size() + " 种语言预设")
        .asSheet();
    LinearLayout group = ReferenceUi.modalGroup(activity);
    for (FingerprintEnvironmentPolicy.LanguagePreset preset : FingerprintEnvironmentPolicy.LANGUAGE_PRESETS) {
      boolean checked = preset.code.equalsIgnoreCase(currentCode);
      ReferenceUi.modalChoice(group, preset.label, "", checked, () -> {
        ReferenceUi.hapticTick(picker.root);
        picker.dismiss();
        onPicked.accept(preset.code);
      });
    }
    picker.body.addView(group, new LinearLayout.LayoutParams(-1, -2));
    picker.show();
    ReferenceUi.staggerReveal(group, 14, 110);
  }
}
