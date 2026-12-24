package local.pocketchat;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.graphics.*;
import android.graphics.drawable.Icon;

/** Creates Android Pinned Home Screen Shortcuts & Dynamic Shortcuts for isolated environments (API 26+). */
final class EnvironmentShortcutHelper {
  private EnvironmentShortcutHelper() {}

  static final String EXTRA_SHORTCUT_SLOT = "pocketchat_shortcut_slot";

  private static final int[] SLOT_ACCENTS = {
      0xFF0067D8, // 0: Horology Cobalt
      0xFF15804E, // 1: Emerald
      0xFF7C3AED, // 2: Violet
      0xFFC2410C, // 3: Amber Rust
      0xFF0F766E, // 4: Teal
      0xFFBE185D, // 5: Crimson Rose
      0xFF1D4ED8, // 6: Royal Indigo
      0xFF374151  // 7: Titanium Slate
  };

  static boolean isPinSupported(Context c) {
    if (c == null) return false;
    try {
      ShortcutManager sm = c.getSystemService(ShortcutManager.class);
      return sm != null && sm.isRequestPinShortcutSupported();
    } catch (RuntimeException ignored) {
      return false;
    }
  }

  static void reportUsed(Context context, int slot) {
    try {
      ShortcutManager manager = context.getSystemService(ShortcutManager.class);
      if (manager != null) manager.reportShortcutUsed(shortcutId(slot));
    } catch (RuntimeException unavailable) {
      // A launcher without shortcut tracking must still be able to start the browser.
    }
  }

  static String shortcutId(int slot) {
    return "pocketchat_env_slot_" + slot;
  }

  static Intent launchIntent(Context c, int slot) {
    return new Intent(c.getApplicationContext(), BrandLaunchActivity.class)
        .setAction(Intent.ACTION_VIEW)
        .putExtra(EXTRA_SHORTCUT_SLOT, slot)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
  }

  static boolean pinEnvironmentShortcut(Activity activity, int slot) {
    if (activity == null || slot < 0 || slot >= Profiles.MAX) return false;
    ShortcutManager sm = activity.getSystemService(ShortcutManager.class);
    if (sm == null || !sm.isRequestPinShortcutSupported()) return false;
    String label = Profiles.display(activity, slot);
    if (label == null || label.trim().isEmpty()) label = "环境 " + (slot + 1);
    label = label.trim();
    if (label.length() > 16) label = label.substring(0, 16);

    Bitmap bmp = renderMonogramIcon(label, slot);
    Icon icon = Icon.createWithAdaptiveBitmap(bmp);
    ShortcutInfo info = new ShortcutInfo.Builder(activity, shortcutId(slot))
        .setShortLabel(label)
        .setLongLabel(label + " · 独立环境")
        .setIcon(icon)
        .setIntent(launchIntent(activity, slot))
        .build();
    try {
      return sm.requestPinShortcut(info, null);
    } catch (RuntimeException ignored) {
      return false;
    }
  }

  static void refreshDynamicShortcuts(Context context) {
    if (context == null) return;
    try {
      ShortcutManager sm = context.getSystemService(ShortcutManager.class);
      if (sm == null) return;
      org.json.JSONArray rows = ProfileCatalog.get(context).list();
      java.util.List<ShortcutInfo> list = new java.util.ArrayList<>();
      for (int i = 0; i < rows.length() && list.size() < 4; i++) {
        org.json.JSONObject row = rows.optJSONObject(i);
        if (row == null || !EnvironmentWorkspacePolicy.eligible(row)) continue;
        int slot = row.optInt("slot", -1);
        if (slot < 0 || slot >= Profiles.MAX) continue;
        String label = row.optString("name", "环境 " + (slot + 1)).trim();
        if (label.isEmpty()) label = "环境 " + (slot + 1);
        if (label.length() > 16) label = label.substring(0, 16);
        Bitmap bmp = renderMonogramIcon(label, slot);
        list.add(new ShortcutInfo.Builder(context, shortcutId(slot))
            .setShortLabel(label)
            .setLongLabel(label + " · 独立环境")
            .setIcon(Icon.createWithAdaptiveBitmap(bmp))
            .setIntent(launchIntent(context, slot))
            .build());
      }
      sm.setDynamicShortcuts(list);
    } catch (RuntimeException ignored) {}
  }

  private static Bitmap renderMonogramIcon(String label, int slot) {
    int size = 192;
    Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
    Canvas canvas = new Canvas(bmp);
    int accent = SLOT_ACCENTS[Math.abs(slot) % SLOT_ACCENTS.length];
    Paint bg = new Paint(Paint.ANTI_ALIAS_FLAG);
    bg.setShader(new LinearGradient(0, 0, size, size, accent, darken(accent, 0.72f), Shader.TileMode.CLAMP));
    canvas.drawRect(0, 0, size, size, bg);

    // Subtle Horology dial ring inside adaptive safe zone (center 108px)
    Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    ring.setStyle(Paint.Style.STROKE);
    ring.setStrokeWidth(3.5f);
    ring.setColor(0x44FFFFFF);
    canvas.drawCircle(size * 0.5f, size * 0.5f, 44f, ring);

    String glyph = label.isEmpty() ? "环" : label.substring(0, label.offsetByCodePoints(0, 1)).toUpperCase(java.util.Locale.ROOT);
    Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    text.setColor(Color.WHITE);
    text.setTextAlign(Paint.Align.CENTER);
    text.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD));
    text.setTextSize(54f);
    Paint.FontMetrics fm = text.getFontMetrics();
    float ty = size * 0.5f - (fm.ascent + fm.descent) * 0.5f;
    canvas.drawText(glyph, size * 0.5f, ty, text);

    // Small slot index pill at bottom-right of safe zone
    Paint pipBg = new Paint(Paint.ANTI_ALIAS_FLAG);
    pipBg.setColor(0xDD111827);
    canvas.drawCircle(size * 0.67f, size * 0.67f, 15f, pipBg);
    Paint pipText = new Paint(Paint.ANTI_ALIAS_FLAG);
    pipText.setColor(Color.WHITE);
    pipText.setTextAlign(Paint.Align.CENTER);
    pipText.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
    pipText.setTextSize(17f);
    Paint.FontMetrics pfm = pipText.getFontMetrics();
    canvas.drawText(String.valueOf(slot + 1), size * 0.67f, size * 0.67f - (pfm.ascent + pfm.descent) * 0.5f, pipText);
    return bmp;
  }

  private static int darken(int color, float factor) {
    int r = Math.max(0, Math.round(Color.red(color) * factor));
    int g = Math.max(0, Math.round(Color.green(color) * factor));
    int b = Math.max(0, Math.round(Color.blue(color) * factor));
    return Color.rgb(r, g, b);
  }
}
