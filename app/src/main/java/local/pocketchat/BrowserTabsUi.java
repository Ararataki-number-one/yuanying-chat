package local.pocketchat;

import android.app.Dialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Build;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Full-screen immersive 2-column portrait tab switcher ("网页窗口") matching PocketChat's
 * Swiss Industrial Horology design system, with zero-horizontal-crop top-aligned webpage previews,
 * in-place single-tab deletion, long-press / toolbar multi-select batch deletion, and 1-tap close others.
 */
final class BrowserTabsUi {
  private static final float PORTRAIT_PREVIEW_ASPECT = 1.46f;
  private static final float LANDSCAPE_PREVIEW_ASPECT = 0.80f;
  private static WeakReference<Dialog> activeDialogRef = new WeakReference<>(null);

  private BrowserTabsUi() {}

  private static String tabHost(String url) {
    if (url == null || url.isEmpty()) return "新标签页";
    try {
      String host = Uri.parse(url).getHost();
      if (host != null && !host.isEmpty()) return host.startsWith("www.") ? host.substring(4) : host;
    } catch (RuntimeException ignored) {}
    String clean = url.replaceFirst("(?i)^https?://", "");
    int slash = clean.indexOf('/');
    return slash > 0 ? clean.substring(0, slash) : clean;
  }

  static void show(BrowserActivity a) {
    if (a == null || a.destroyed || a.isFinishing()) return;
    Dialog existing = activeDialogRef.get();
    if (existing != null && existing.isShowing()) return;

    final boolean[] batchMode = {false};
    final Set<BrowserActivity.Tab> picked = Collections.newSetFromMap(new IdentityHashMap<>());
    final Map<BrowserActivity.Tab, ImageView> thumbViews = new IdentityHashMap<>();
    final Map<BrowserActivity.Tab, View> placeholderViews = new IdentityHashMap<>();
    final BrowserActivity.Tab[] lastCapturedActive = {null};
    final BrowserActivity.Tab[] justCheckedTab = {null};
    @SuppressWarnings("unchecked")
    final Consumer<Boolean>[] renderRef = new Consumer[1];

    final ThemedDialog dialog = new ThemedDialog(a, AppAppearance.theme()) {
      @Override public void onBackPressed() {
        if (batchMode[0]) {
          batchMode[0] = false;
          picked.clear();
          justCheckedTab[0] = null;
          if (renderRef[0] != null) renderRef[0].accept(false);
          return;
        }
        super.onBackPressed();
      }
    };
    dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
    activeDialogRef = new WeakReference<>(dialog);
    dialog.setOnDismissListener(ignored -> {
      if (activeDialogRef.get() == dialog) activeDialogRef.clear();
    });

    // Trigger live screenshot of the active tab only when its live surface is committed and matches tab.url.
    final BrowserActivity.Tab initialCurrent = a.selected;
    if (initialCurrent != null && initialCurrent.committedPage && !initialCurrent.failed) {
      lastCapturedActive[0] = initialCurrent;
      a.captureTabThumbnail(initialCurrent, true, () -> {
        if (!dialog.isShowing() || a.destroyed) return;
        ImageView tv = thumbViews.get(initialCurrent);
        if (tv != null) applyBitmapToCard(initialCurrent, tv, placeholderViews.get(initialCurrent), true);
      });
    }

    LinearLayout root = DesignUi.column(a);
    root.setBackgroundColor(ReferenceUi.canvasBg());
    root.setContentDescription("网页窗口");
    if (Build.VERSION.SDK_INT >= 30) {
      root.setOnApplyWindowInsetsListener((v, ins) -> {
        android.graphics.Insets safe = ins.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
        if (v.getPaddingLeft() != safe.left || v.getPaddingTop() != safe.top
            || v.getPaddingRight() != safe.right || v.getPaddingBottom() != safe.bottom) {
          v.setPadding(safe.left, safe.top, safe.right, safe.bottom);
        }
        return WindowInsets.CONSUMED;
      });
    } else {
      root.setFitsSystemWindows(true);
    }

    LinearLayout headerHost = DesignUi.column(a);
    headerHost.setBackgroundColor(ReferenceUi.canvasBg());
    root.addView(headerHost, new LinearLayout.LayoutParams(-1, -2));

    FrameLayout viewport = new FrameLayout(a);
    ScrollView scroll = new ScrollView(a);
    scroll.setFillViewport(false);
    scroll.setClipToPadding(false);
    scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
    NativeControls.prepare(scroll);

    LinearLayout gridWrap = new LinearLayout(a) {
      @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int maxW = a.dp(880);
        int avail = MeasureSpec.getSize(widthMeasureSpec);
        int clamped = Math.min(avail, maxW);
        super.onMeasure(MeasureSpec.makeMeasureSpec(clamped, MeasureSpec.EXACTLY), heightMeasureSpec);
      }
    };
    gridWrap.setOrientation(LinearLayout.VERTICAL);
    gridWrap.setClipChildren(false);
    gridWrap.setClipToPadding(false);
    gridWrap.setPadding(a.dp(12), a.dp(4), a.dp(12), a.dp(24));

    FrameLayout centeredScrollHost = new FrameLayout(a);
    centeredScrollHost.addView(gridWrap, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL));
    scroll.addView(centeredScrollHost, new FrameLayout.LayoutParams(-1, -2));
    viewport.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
    ReferenceUi.attachScrollTopEdge(viewport, scroll);

    View bottomFade = new View(a);
    bottomFade.setBackground(EnvironmentWorkspaceStyle.scrollEdge(a));
    bottomFade.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    viewport.addView(bottomFade, new FrameLayout.LayoutParams(-1, a.dp(22), Gravity.BOTTOM));

    root.addView(viewport, new LinearLayout.LayoutParams(-1, 0, 1));

    LinearLayout dockHost = DesignUi.column(a);
    dockHost.setBackgroundColor(ReferenceUi.canvasBg());
    root.addView(dockHost, new LinearLayout.LayoutParams(-1, -2));

    final int[] layoutState = {0, 0}; // [0]=columns, [1]=landscapeFlag (0/1)
    Runnable syncLayoutMetrics = () -> {
      int w = root.getWidth() > 0 ? root.getWidth() : a.getResources().getDisplayMetrics().widthPixels;
      int h = root.getHeight() > 0 ? root.getHeight() : a.getResources().getDisplayMetrics().heightPixels;
      boolean wide = w > h && w >= a.dp(560);
      layoutState[0] = wide ? (w >= a.dp(860) ? 4 : 3) : 2;
      layoutState[1] = wide ? 1 : 0;
    };
    syncLayoutMetrics.run();

    final Consumer<BrowserActivity.Tab> applyThumb = target -> {
      if (!dialog.isShowing() || a.destroyed || target == null) return;
      ImageView tv = thumbViews.get(target);
      if (tv == null) return;
      applyBitmapToCard(target, tv, placeholderViews.get(target), true);
    };

    final Runnable refreshPreviews = () -> {
      if (!dialog.isShowing() || a.destroyed) return;
      BrowserActivity.Tab current = a.selected;
      List<BrowserActivity.Tab> snapshot = new ArrayList<>(a.tabs);
      for (BrowserActivity.Tab tab : snapshot) {
        if (tab == current) {
          if (!hasValidThumbnail(tab) && a.tabController != null) {
            a.tabController.loadCachedThumbnailAsync(tab, () -> applyThumb.accept(tab));
          }
          if (tab.committedPage && !tab.failed
              && (lastCapturedActive[0] != current || !hasValidThumbnail(tab))) {
            lastCapturedActive[0] = current;
            a.captureTabThumbnail(tab, true, () -> applyThumb.accept(tab));
          }
        } else if (!hasValidThumbnail(tab)) {
          if (a.tabController != null) {
            a.tabController.loadCachedThumbnailAsync(tab, () -> {
              applyThumb.accept(tab);
              if (!dialog.isShowing() || a.destroyed) return;
              if (!hasValidThumbnail(tab) && tab.committedPage && !tab.failed && !tab.loading
                  && tab.web != null && !tab.web.isClosed()) {
                a.captureTabThumbnail(tab, false, () -> applyThumb.accept(tab));
              }
            });
          } else if (tab.committedPage && !tab.failed && !tab.loading && tab.web != null && !tab.web.isClosed()) {
            a.captureTabThumbnail(tab, false, () -> applyThumb.accept(tab));
          }
        }
      }
    };

    renderRef[0] = animateGrid -> {
      if (a.destroyed) return;
      final int savedScrollY = scroll.getScrollY();
      List<BrowserActivity.Tab> currentTabs = new ArrayList<>(a.tabs);
      picked.retainAll(currentTabs);
      if (currentTabs.size() < 2 && batchMode[0]) {
        batchMode[0] = false;
        picked.clear();
      }
      int cols = Math.max(2, layoutState[0]);
      float previewAspect = layoutState[1] == 1 ? LANDSCAPE_PREVIEW_ASPECT : PORTRAIT_PREVIEW_ASPECT;

      // 1. Header + compact action bar
      headerHost.removeAllViews();
      int slot = Profiles.slot(a);
      String envDisplay = Profiles.display(a, slot);
      LinearLayout topRow = DesignUi.row(a);
      topRow.setGravity(Gravity.CENTER_VERTICAL);
      topRow.setPadding(a.dp(14), a.dp(10), a.dp(12), a.dp(8));

      if (batchMode[0]) {
        LinearLayout selCol = DesignUi.column(a);
        TextView selTitle = ReferenceUi.tabular(ReferenceUi.crisp(ReferenceUi.workspaceText(
            a, "已选 " + picked.size() + " / " + currentTabs.size(), 18,
            picked.isEmpty() ? ReferenceUi.inkPrimary() : ReferenceUi.brandBlue(), true)));
        selTitle.setTypeface(ReferenceUi.TYPE_TITLE);
        selCol.addView(selTitle, new LinearLayout.LayoutParams(-1, -2));

        TextView selSub = ReferenceUi.crisp(ReferenceUi.workspaceText(
            a, "点选标签页即可批量删除", 12, ReferenceUi.secondaryInk(), false));
        selSub.setPadding(0, a.dp(2), 0, 0);
        selCol.addView(selSub, new LinearLayout.LayoutParams(-1, -2));
        topRow.addView(selCol, new LinearLayout.LayoutParams(0, -2, 1));

        boolean allPicked = !currentTabs.isEmpty() && picked.size() == currentTabs.size();
        Button selectAllBtn = ReferenceUi.link(a, allPicked ? "取消全选" : "全选", () -> {
          ReferenceUi.hapticTick(root);
          justCheckedTab[0] = null;
          if (allPicked) picked.clear();
          else picked.addAll(currentTabs);
          renderRef[0].accept(false);
        });
        selectAllBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        selectAllBtn.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
        selectAllBtn.setTextColor(ReferenceUi.brandBlue());
        selectAllBtn.setMinHeight(a.dp(38));
        selectAllBtn.setMinimumHeight(a.dp(38));
        selectAllBtn.setPadding(a.dp(10), 0, a.dp(10), 0);
        topRow.addView(selectAllBtn, new LinearLayout.LayoutParams(-2, a.dp(38)));

        Button doneBtn = ReferenceUi.link(a, "完成", () -> {
          ReferenceUi.hapticTick(root);
          batchMode[0] = false;
          picked.clear();
          justCheckedTab[0] = null;
          renderRef[0].accept(false);
        });
        doneBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        doneBtn.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
        doneBtn.setTextColor(ReferenceUi.inkPrimary());
        doneBtn.setMinHeight(a.dp(34));
        doneBtn.setMinimumHeight(a.dp(34));
        doneBtn.setPadding(a.dp(12), 0, a.dp(12), 0);
        doneBtn.setBackground(new RippleDrawable(
            ColorStateList.valueOf(ReferenceUi.tone(0x14111827, 0x24ffffff)),
            new ReferenceSurfaces.AdaptiveSurface(a, 999, 0xffe8eaef, 0xff252935, 0x18111827, 0x20ffffff, Math.max(1, Math.round(ReferenceUi.dpF(a, 0.75f)))),
            new ReferenceSurfaces.AdaptiveSurface(a, 999, Color.WHITE, Color.WHITE)));
        ReferenceUi.attachPressScale(doneBtn, 0.94f);
        LinearLayout.LayoutParams doneLp = new LinearLayout.LayoutParams(-2, a.dp(34));
        doneLp.setMarginStart(a.dp(6));
        topRow.addView(doneBtn, doneLp);
      } else {
        EnvironmentWorkspaceStyle.Emblem emblem = new EnvironmentWorkspaceStyle.Emblem(a, false);
        emblem.bind(slot);
        LinearLayout.LayoutParams embLp = new LinearLayout.LayoutParams(a.dp(32), a.dp(32));
        embLp.setMarginEnd(a.dp(10));
        topRow.addView(emblem, embLp);

        TextView envTitle = ReferenceUi.heroTitle(a, envDisplay);
        envTitle.setMaxLines(1);
        envTitle.setEllipsize(TextUtils.TruncateAt.END);
        topRow.addView(envTitle, new LinearLayout.LayoutParams(0, -2, 1));

        boolean atLimit = currentTabs.size() >= BrowserActivity.MAX_TABS;
        TextView countPill = ReferenceUi.tabular(ReferenceUi.crisp(ReferenceUi.workspaceText(
            a, currentTabs.size() + " / " + BrowserActivity.MAX_TABS, 12,
            atLimit ? ReferenceUi.amberInk() : ReferenceUi.brandBlue(), true)));
        countPill.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
        countPill.setPadding(a.dp(8), a.dp(4), a.dp(8), a.dp(4));
        countPill.setBackground(atLimit
            ? new ReferenceSurfaces.AdaptiveSurface(a, 999, 0xfffff2e5, 0xff2f2214, 0x26b54200, 0x38ffaa66)
            : new ReferenceSurfaces.AdaptiveSurface(a, 999, 0xffeef4ff, 0xff19263a, 0x220067d8, 0x346da4ff));
        LinearLayout.LayoutParams cpLp = new LinearLayout.LayoutParams(-2, -2);
        cpLp.setMarginStart(a.dp(8));
        topRow.addView(countPill, cpLp);

        Button closeSwitcherBtn = ReferenceUi.iconButton(a, "close", "返回当前网页", () -> {
          ReferenceUi.hapticTick(root);
          dialog.dismiss();
        });
        closeSwitcherBtn.setMinWidth(0);
        closeSwitcherBtn.setMinimumWidth(0);
        closeSwitcherBtn.setMinHeight(0);
        closeSwitcherBtn.setMinimumHeight(0);
        int closeInset = a.dp(3);
        Drawable closeDisc = new ReferenceSurfaces.AdaptiveSurface(
            a, 999, 0xffe8eaef, 0xff252935, 0x1c111827, 0x1cffffff, Math.max(1, Math.round(ReferenceUi.dpF(a, 0.75f))));
        closeSwitcherBtn.setBackground(new RippleDrawable(
            ColorStateList.valueOf(ReferenceUi.tone(0x14111827, 0x24ffffff)),
            new InsetDrawable(closeDisc, closeInset, closeInset, closeInset, closeInset),
            new InsetDrawable(new ReferenceSurfaces.AdaptiveSurface(a, 999, Color.WHITE, Color.WHITE), closeInset, closeInset, closeInset, closeInset)));
        ReferenceUi.attachPressScale(closeSwitcherBtn, 0.92f);
        LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(a.dp(42), a.dp(42));
        cbLp.setMarginStart(a.dp(8));
        topRow.addView(closeSwitcherBtn, cbLp);
      }
      headerHost.addView(topRow, new LinearLayout.LayoutParams(-1, -2));

      if (!batchMode[0] && currentTabs.size() >= 2) {
        LinearLayout actionRow = DesignUi.row(a);
        actionRow.setGravity(Gravity.CENTER_VERTICAL);
        actionRow.setPadding(a.dp(14), 0, a.dp(14), a.dp(8));

        Button batchBtn = ReferenceUi.link(a, "批量删除", () -> {
          ReferenceUi.hapticTick(root);
          batchMode[0] = true;
          picked.clear();
          justCheckedTab[0] = null;
          renderRef[0].accept(false);
        });
        batchBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        batchBtn.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
        batchBtn.setTextColor(ReferenceUi.brandBlue());
        batchBtn.setMinHeight(a.dp(32));
        batchBtn.setMinimumHeight(a.dp(32));
        batchBtn.setPadding(a.dp(12), 0, a.dp(12), 0);
        batchBtn.setBackground(new RippleDrawable(
            ColorStateList.valueOf(ReferenceUi.tone(0x180067d8, 0x286da4ff)),
            new ReferenceSurfaces.AdaptiveSurface(a, 999, 0xffeef4ff, 0xff1b2638, 0x240067d8, 0x366da4ff),
            new ReferenceSurfaces.AdaptiveSurface(a, 999, Color.WHITE, Color.WHITE)));
        ReferenceUi.attachPressScale(batchBtn, 0.95f);
        actionRow.addView(batchBtn, new LinearLayout.LayoutParams(-2, a.dp(32)));

        actionRow.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1));

        Button closeOthersBtn = ReferenceUi.link(a, "关闭其他", () -> {
          List<BrowserActivity.Tab> others = new ArrayList<>();
          for (BrowserActivity.Tab t : a.tabs) if (t != a.selected) others.add(t);
          if (others.isEmpty()) return;
          ReferenceUi.hapticTick(root);
          int closed = a.closeTabs(others);
          renderRef[0].accept(false);
          if (closed > 0) a.showGestureHud("已关闭 " + closed + " 个其他标签页");
        });
        closeOthersBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        closeOthersBtn.setTypeface(ReferenceUi.TYPE_MEDIUM);
        closeOthersBtn.setTextColor(ReferenceUi.redInk());
        closeOthersBtn.setMinHeight(a.dp(32));
        closeOthersBtn.setMinimumHeight(a.dp(32));
        closeOthersBtn.setPadding(a.dp(10), 0, a.dp(4), 0);
        actionRow.addView(closeOthersBtn, new LinearLayout.LayoutParams(-2, a.dp(32)));

        headerHost.addView(actionRow, new LinearLayout.LayoutParams(-1, -2));
      }

      // 2. Portrait / Adaptive Tab Card Grid
      thumbViews.clear();
      placeholderViews.clear();
      gridWrap.removeAllViews();

      int gap = a.dp(10);
      for (int i = 0; i < currentTabs.size(); i += cols) {
        LinearLayout row = DesignUi.row(a);
        row.setClipChildren(false);
        row.setClipToPadding(false);
        LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(-1, -2);
        if (i > 0) rowLp.topMargin = gap;

        for (int col = 0; col < cols; col++) {
          int idx = i + col;
          LinearLayout.LayoutParams cellLp = new LinearLayout.LayoutParams(0, -2, 1f);
          if (col > 0) cellLp.setMarginStart(gap);

          if (idx < currentTabs.size()) {
            BrowserActivity.Tab tab = currentTabs.get(idx);
            boolean active = tab == a.selected;
            boolean checked = batchMode[0] && picked.contains(tab);
            boolean popThisCheck = checked && justCheckedTab[0] == tab;
            ImageView[] tOut = {null};
            View[] pOut = {null};

            View card = buildTabCard(a, dialog, tab, active, batchMode[0], checked, popThisCheck, previewAspect,
                () -> {
                  ReferenceUi.hapticTick(root);
                  a.closeTab(tab);
                  renderRef[0].accept(false);
                },
                () -> {
                  ReferenceUi.hapticTick(root);
                  if (picked.contains(tab)) {
                    picked.remove(tab);
                    justCheckedTab[0] = null;
                  } else {
                    picked.add(tab);
                    justCheckedTab[0] = tab;
                  }
                  renderRef[0].accept(false);
                },
                () -> {
                  if (a.tabs.size() < 2) return;
                  ReferenceUi.hapticTick(root);
                  batchMode[0] = true;
                  picked.clear();
                  picked.add(tab);
                  justCheckedTab[0] = tab;
                  renderRef[0].accept(false);
                },
                tOut, pOut);

            if (tOut[0] != null) thumbViews.put(tab, tOut[0]);
            if (pOut[0] != null) placeholderViews.put(tab, pOut[0]);
            row.addView(card, cellLp);
          } else {
            row.addView(new View(a), cellLp);
          }
        }
        gridWrap.addView(row, rowLp);
      }
      justCheckedTab[0] = null;

      // 3. Pinned Bottom Dock Bar
      dockHost.removeAllViews();
      View dockSeam = new View(a);
      dockSeam.setBackgroundColor(ReferenceUi.dividerColor());
      dockSeam.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      dockHost.addView(dockSeam, new LinearLayout.LayoutParams(-1, Math.max(1, Math.round(ReferenceUi.dpF(a, 0.5f)))));

      LinearLayout dockBar = DesignUi.row(a);
      dockBar.setGravity(Gravity.CENTER_VERTICAL);
      dockBar.setPadding(a.dp(14), a.dp(10), a.dp(14), a.dp(12));

      if (batchMode[0]) {
        int count = picked.size();
        Button cancelBtn = ReferenceUi.button(a, "取消", false, () -> {
          ReferenceUi.hapticClick(dockBar);
          batchMode[0] = false;
          picked.clear();
          justCheckedTab[0] = null;
          renderRef[0].accept(false);
        });
        ReferenceUi.stylePill(cancelBtn, false, false);
        ReferenceUi.styleDualButton(cancelBtn);
        dockBar.addView(cancelBtn, new LinearLayout.LayoutParams(0, -2, 1f));

        String delLabel = count > 0 ? ("删除所选 (" + count + ")") : "删除所选";
        Button delBtn = ReferenceUi.button(a, delLabel, true, () -> {
          if (picked.isEmpty()) return;
          ReferenceUi.hapticConfirm(dockBar);
          int closed = a.closeTabs(new ArrayList<>(picked));
          picked.clear();
          batchMode[0] = false;
          justCheckedTab[0] = null;
          renderRef[0].accept(false);
          if (closed > 0) a.showGestureHud("已关闭 " + closed + " 个标签页");
        });
        ReferenceUi.stylePill(delBtn, true, true);
        ReferenceUi.styleDualButton(delBtn);
        delBtn.setEnabled(count > 0);
        delBtn.setAlpha(count > 0 ? 1f : 0.45f);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(0, -2, 1.35f);
        dlp.setMarginStart(a.dp(10));
        dockBar.addView(delBtn, dlp);
      } else if (currentTabs.size() < BrowserActivity.MAX_TABS) {
        Button newTabBtn = ReferenceUi.button(a, "+ 新建标签页", true, () -> {
          ReferenceUi.hapticClick(dockBar);
          dialog.dismiss();
          a.newTab(BrowserPreferences.home(a));
          a.focusAddress();
        });
        ReferenceUi.stylePill(newTabBtn, true, false);
        dockBar.addView(newTabBtn, new LinearLayout.LayoutParams(-1, -2));
      } else {
        Button returnBtn = ReferenceUi.button(a, "已达 " + BrowserActivity.MAX_TABS + " 个上限 · 返回浏览", false, () -> {
          ReferenceUi.hapticClick(dockBar);
          dialog.dismiss();
        });
        ReferenceUi.stylePill(returnBtn, false, false);
        dockBar.addView(returnBtn, new LinearLayout.LayoutParams(-1, -2));
      }
      dockHost.addView(dockBar, new LinearLayout.LayoutParams(-1, -2));

      if (!animateGrid && savedScrollY > 0) {
        scroll.post(() -> {
          if (dialog.isShowing() && !a.destroyed) scroll.scrollTo(0, savedScrollY);
        });
      }
      if (dialog.isShowing()) refreshPreviews.run();
      if (animateGrid) ReferenceUi.staggerReveal(gridWrap, 28, 140);
    };

    root.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> {
      if (r - l == oldR - oldL && b - t == oldB - oldT) return;
      int prevCols = layoutState[0];
      int prevWide = layoutState[1];
      syncLayoutMetrics.run();
      if (dialog.isShowing() && (prevCols != layoutState[0] || prevWide != layoutState[1])) {
        v.post(() -> {
          if (dialog.isShowing() && !a.destroyed) renderRef[0].accept(false);
        });
      }
    });

    dialog.setContentView(root);
    renderRef[0].accept(false);
    try {
      dialog.show();
    } catch (WindowManager.BadTokenException | IllegalStateException | IllegalArgumentException ignored) {
      return;
    }

    Window window = dialog.getWindow();
    if (window != null) {
      window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
      window.setDimAmount(0f);
      if (Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false);
      window.setLayout(-1, -1);
      AppAppearance.window(window);
      window.setBackgroundDrawable(new ColorDrawable(ReferenceUi.canvasBg()));
      window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
      window.setStatusBarColor(Color.TRANSPARENT);
      window.setNavigationBarColor(Color.TRANSPARENT);
    }

    if (ReferenceUi.animationsEnabled()) {
      root.setAlpha(0f);
      root.setScaleX(0.975f);
      root.setScaleY(0.975f);
      root.animate().alpha(1f).scaleX(1f).scaleY(1f)
          .setDuration(195).setInterpolator(ReferenceUi.SPRING_OUT).start();
    }
    ReferenceUi.staggerReveal(gridWrap, 28, 140);
    refreshPreviews.run();
  }

  private static boolean hasValidThumbnail(BrowserActivity.Tab tab) {
    if (tab == null) return false;
    Bitmap bm = tab.thumbnail;
    return bm != null && !bm.isRecycled()
        && TabThumbnailPolicy.matchesTabThumbnailUrl(tab.url, tab.thumbnailUrl);
  }

  private static void applyBitmapToCard(BrowserActivity.Tab tab, ImageView tv, View ph, boolean allowFade) {
    if (tab == null || tv == null) return;
    if (hasValidThumbnail(tab)) {
      Bitmap bm = tab.thumbnail;
      boolean wasHidden = tv.getVisibility() != View.VISIBLE;
      tv.setImageBitmap(bm);
      tv.setVisibility(View.VISIBLE);
      if (allowFade && wasHidden && ReferenceUi.animationsEnabled()) {
        tv.setAlpha(0f);
        tv.animate().alpha(1f).setDuration(170).setInterpolator(ReferenceUi.DAMPED).start();
      } else {
        tv.setAlpha(1f);
      }
      if (ph != null) ph.setVisibility(View.GONE);
    } else {
      tv.setImageDrawable(null);
      tv.setVisibility(View.GONE);
      if (ph != null) ph.setVisibility(View.VISIBLE);
    }
  }

  private static View buildTabCard(
      BrowserActivity a,
      Dialog dialog,
      BrowserActivity.Tab tab,
      boolean active,
      boolean batchMode,
      boolean checked,
      boolean popCheckNow,
      float previewAspect,
      Runnable onCloseInPlace,
      Runnable onTogglePick,
      Runnable onLongEnterBatch,
      ImageView[] thumbOut,
      View[] placeholderOut) {
    String host = tabHost(tab.url);
    String titleText = tab.title == null || tab.title.trim().isEmpty() ? host : tab.title.trim();
    boolean highlighted = batchMode ? checked : active;
    final float radiusPx = ReferenceUi.dpF(a, 16f);

    FrameLayout cardShell = new FrameLayout(a);
    cardShell.setClipToOutline(true);
    cardShell.setOutlineProvider(new ViewOutlineProvider() {
      @Override public void getOutline(View v, Outline outline) {
        outline.setRoundRect(0, 0, v.getWidth(), v.getHeight(), radiusPx);
      }
    });
    cardShell.setBackground(new ReferenceSurfaces.AdaptiveSurface(a, 16, Color.WHITE, 0xff1b1e26));
    cardShell.setForeground(new RippleDrawable(
        ColorStateList.valueOf(ReferenceUi.tone(0x140067d8, 0x2682b3ff)),
        null,
        new ReferenceSurfaces.AdaptiveSurface(a, 16, Color.WHITE, Color.WHITE)));
    GlassMotion.press(cardShell, false);

    LinearLayout inner = DesignUi.column(a);

    // 1. Compact card top header bar (flush inside rounded frame; scales cleanly with fontScale)
    LinearLayout head = DesignUi.row(a);
    head.setGravity(Gravity.CENTER_VERTICAL);
    head.setMinimumHeight(a.dp(36));
    head.setPadding(a.dp(10), a.dp(2), a.dp(4), a.dp(2));
    head.setBackground(highlighted
        ? new ReferenceSurfaces.AdaptiveSurface(a, 0, 0xffedf4ff, 0xff18253a)
        : new ReferenceSurfaces.AdaptiveSurface(a, 0, 0xfff7f8fb, 0xff20242e));

    if (active) {
      ImageView dot = new ImageView(a);
      dot.setImageDrawable(new ReferenceUi.HaloDotDrawable(a, ReferenceUi.brandAccent()));
      dot.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(a.dp(8), a.dp(8));
      dlp.setMarginEnd(a.dp(6));
      head.addView(dot, dlp);
    } else {
      ImageView glyph = new ImageView(a);
      glyph.setImageDrawable(new Ui.Icon("browser", ReferenceUi.secondaryInk()));
      glyph.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(a.dp(13), a.dp(13));
      glp.setMarginEnd(a.dp(5));
      head.addView(glyph, glp);
    }

    TextView title = ReferenceUi.crisp(ReferenceUi.workspaceText(
        a, titleText, 13, highlighted ? ReferenceUi.brandBlue() : ReferenceUi.inkPrimary(), true));
    title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
    title.setTypeface(highlighted ? ReferenceUi.TYPE_SEMIBOLD : ReferenceUi.TYPE_MEDIUM);
    title.setMaxLines(1);
    title.setEllipsize(TextUtils.TruncateAt.END);
    head.addView(title, new LinearLayout.LayoutParams(0, -2, 1));

    if (batchMode) {
      FrameLayout checkWrap = new FrameLayout(a);
      checkWrap.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      int badgeSz = a.dp(22);
      FrameLayout badge = new FrameLayout(a);
      badge.setBackground(checked
          ? new ReferenceSurfaces.AdaptiveSurface(a, 999, ReferenceUi.ACTIVE_CHIP_LIGHT, ReferenceUi.ACTIVE_CHIP_DARK)
          : new ReferenceSurfaces.AdaptiveSurface(a, 999, 0x00000000, 0x00000000, 0x48111827, 0x58ffffff,
              Math.max(1, Math.round(ReferenceUi.dpF(a, 1.4f)))));
      if (checked) {
        ImageView tick = new ImageView(a);
        tick.setImageDrawable(new Ui.Icon("check", Color.WHITE));
        int tickSz = a.dp(13);
        badge.addView(tick, new FrameLayout.LayoutParams(tickSz, tickSz, Gravity.CENTER));
        if (popCheckNow) ReferenceUi.popCheck(badge);
      }
      checkWrap.addView(badge, new FrameLayout.LayoutParams(badgeSz, badgeSz, Gravity.CENTER));
      head.addView(checkWrap, new LinearLayout.LayoutParams(a.dp(32), a.dp(32)));
    } else {
      Button closeBtn = ReferenceUi.iconButton(a, "close", "关闭标签页 " + tab.url, onCloseInPlace);
      closeBtn.setMinWidth(0);
      closeBtn.setMinimumWidth(0);
      closeBtn.setMinHeight(0);
      closeBtn.setMinimumHeight(0);
      int closeInset = a.dp(4);
      closeBtn.setBackground(new RippleDrawable(
          ColorStateList.valueOf(ReferenceUi.tone(0x16111827, 0x26ffffff)),
          new InsetDrawable(new ReferenceSurfaces.AdaptiveSurface(a, 999, 0x10111827, 0x1affffff), closeInset, closeInset, closeInset, closeInset),
          new InsetDrawable(new ReferenceSurfaces.AdaptiveSurface(a, 999, Color.WHITE, Color.WHITE), closeInset, closeInset, closeInset, closeInset)));
      ReferenceUi.attachPressScale(closeBtn, 0.90f);
      head.addView(closeBtn, new LinearLayout.LayoutParams(a.dp(32), a.dp(32)));
    }
    inner.addView(head, new LinearLayout.LayoutParams(-1, -2));

    View headLine = new View(a);
    headLine.setBackgroundColor(ReferenceUi.dividerColor());
    headLine.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    inner.addView(headLine, new LinearLayout.LayoutParams(-1, Math.max(1, Math.round(ReferenceUi.dpF(a, 0.5f)))));

    // 2. Full-width, top-aligned portrait webpage preview (ZERO horizontal cropping)
    AspectFrameLayout preview = new AspectFrameLayout(a, previewAspect);
    preview.setBackground(new ReferenceSurfaces.AdaptiveSurface(a, 0, 0xfff3f4f8, 0xff111319));

    boolean hasBitmap = hasValidThumbnail(tab);
    Bitmap cached = hasBitmap ? tab.thumbnail : null;
    TopWidthCropImageView thumb = new TopWidthCropImageView(a);
    thumb.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    if (hasBitmap) {
      thumb.setImageBitmap(cached);
      thumb.setVisibility(View.VISIBLE);
    } else {
      thumb.setVisibility(View.GONE);
    }
    preview.addView(thumb, new FrameLayout.LayoutParams(-1, -1));

    LinearLayout placeholder = DesignUi.column(a);
    placeholder.setGravity(Gravity.CENTER);
    placeholder.setPadding(a.dp(12), a.dp(12), a.dp(12), a.dp(12));
    ImageView phIcon = new ImageView(a);
    phIcon.setImageDrawable(new ReferenceUi.IconTileDrawable(a, "browser", 40, false, active));
    phIcon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    placeholder.addView(phIcon, new LinearLayout.LayoutParams(a.dp(40), a.dp(40)));
    TextView phHint = ReferenceUi.crisp(ReferenceUi.workspaceText(
        a, tab.loading ? "正在加载页面…" : host, 12, ReferenceUi.secondaryInk(), false));
    phHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
    phHint.setMaxLines(1);
    phHint.setEllipsize(TextUtils.TruncateAt.END);
    phHint.setGravity(Gravity.CENTER);
    LinearLayout.LayoutParams phLp = new LinearLayout.LayoutParams(-2, -2);
    phLp.topMargin = a.dp(8);
    placeholder.addView(phHint, phLp);
    placeholder.setVisibility(hasBitmap ? View.GONE : View.VISIBLE);
    preview.addView(placeholder, new FrameLayout.LayoutParams(-1, -1));

    if (batchMode && checked) {
      View batchWash = new View(a);
      batchWash.setBackground(new ReferenceSurfaces.AdaptiveSurface(a, 0, 0x180067d8, 0x246da4ff));
      batchWash.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
      preview.addView(batchWash, new FrameLayout.LayoutParams(-1, -1));
    }

    if (thumbOut != null) thumbOut[0] = thumb;
    if (placeholderOut != null) placeholderOut[0] = placeholder;
    inner.addView(preview, new LinearLayout.LayoutParams(-1, -2));

    // 3. Slim domain footer strip
    View footLine = new View(a);
    footLine.setBackgroundColor(ReferenceUi.dividerColor());
    footLine.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    inner.addView(footLine, new LinearLayout.LayoutParams(-1, Math.max(1, Math.round(ReferenceUi.dpF(a, 0.5f)))));

    LinearLayout foot = DesignUi.row(a);
    foot.setGravity(Gravity.CENTER_VERTICAL);
    foot.setMinimumHeight(a.dp(26));
    foot.setPadding(a.dp(9), a.dp(4), a.dp(9), a.dp(4));
    foot.setBackground(highlighted
        ? new ReferenceSurfaces.AdaptiveSurface(a, 0, 0xfff5f9ff, 0xff172133)
        : new ReferenceSurfaces.AdaptiveSurface(a, 0, Color.WHITE, 0xff1b1e26));
    TextView hostLine = ReferenceUi.tabular(ReferenceUi.crisp(ReferenceUi.workspaceText(
        a, host, 11, ReferenceUi.secondaryInk(), false)));
    hostLine.setMaxLines(1);
    hostLine.setEllipsize(TextUtils.TruncateAt.END);
    foot.addView(hostLine, new LinearLayout.LayoutParams(0, -2, 1));

    if (tab.desktop) {
      TextView modeTag = ReferenceUi.crisp(ReferenceUi.workspaceText(a, "电脑版", 10, ReferenceUi.secondaryInk(), false));
      modeTag.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9.5f);
      modeTag.setPadding(a.dp(5), a.dp(1), a.dp(5), a.dp(1));
      modeTag.setBackground(new ReferenceSurfaces.AdaptiveSurface(a, 5, 0x10111827, 0x1affffff));
      LinearLayout.LayoutParams mtLp = new LinearLayout.LayoutParams(-2, -2);
      mtLp.setMarginStart(a.dp(5));
      foot.addView(modeTag, mtLp);
    }
    inner.addView(foot, new LinearLayout.LayoutParams(-1, -2));

    cardShell.addView(inner, new FrameLayout.LayoutParams(-1, -2));

    // 4. Crisp outer border drawn ABOVE the edge-to-edge preview so active/selected cobalt strokes are never obscured.
    View rimOverlay = new View(a);
    rimOverlay.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    rimOverlay.setBackground(highlighted
        ? new ReferenceSurfaces.AdaptiveSurface(a, 16, 0x00000000, 0x00000000,
            batchMode ? 0xd80067d8 : 0xb80067d8, batchMode ? 0xe06da4ff : 0xc46da4ff,
            Math.max(2, Math.round(ReferenceUi.dpF(a, batchMode ? 1.85f : 1.65f))))
        : new ReferenceSurfaces.AdaptiveSurface(a, 16, 0x00000000, 0x00000000,
            0x20111827, 0x22ffffff, Math.max(1, Math.round(ReferenceUi.dpF(a, 0.85f)))));
    cardShell.addView(rimOverlay, new FrameLayout.LayoutParams(-1, -1));

    cardShell.setClickable(true);
    cardShell.setFocusable(true);
    cardShell.setSelected(highlighted);
    cardShell.setContentDescription(batchMode
        ? ((checked ? "已选中标签页：" : "选择标签页：") + titleText + "，" + host)
        : ((active ? "当前标签页：" : "切换标签页：") + titleText + "，" + host));
    ReferenceUi.attachPressScale(cardShell, 0.968f);
    if (batchMode) {
      cardShell.setOnClickListener(v -> onTogglePick.run());
    } else {
      cardShell.setOnClickListener(v -> {
        ReferenceUi.hapticClick(v);
        dialog.dismiss();
        if (a.tabs.contains(tab)) a.select(tab);
      });
      cardShell.setOnLongClickListener(v -> {
        onLongEnterBatch.run();
        return true;
      });
    }
    return cardShell;
  }

  /** FrameLayout whose height tracks {@code round(width * aspectRatio)} so cards stay proportional on every screen width. */
  private static final class AspectFrameLayout extends FrameLayout {
    private final float heightPerWidth;

    AspectFrameLayout(Context c, float heightPerWidth) {
      super(c);
      this.heightPerWidth = heightPerWidth;
    }

    @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
      int w = MeasureSpec.getSize(widthMeasureSpec);
      if (w > 0) {
        int h = Math.max(1, Math.round(w * heightPerWidth));
        super.onMeasure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY));
      } else {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
      }
    }
  }

  /**
   * Scales webpage thumbnails to 100% of the view's width anchored at the top edge (dx=0, dy=0),
   * eliminating the left/right cropping of ImageView.ScaleType.CENTER_CROP.
   */
  @android.annotation.SuppressLint("AppCompatCustomView")
  private static final class TopWidthCropImageView extends ImageView {
    private final Matrix matrix = new Matrix();

    TopWidthCropImageView(Context c) {
      super(c);
      setScaleType(ScaleType.MATRIX);
    }

    private void updateTopWidthMatrix() {
      Drawable d = getDrawable();
      int vw = getWidth() - getPaddingLeft() - getPaddingRight();
      if (d == null || vw <= 0) return;
      int dw = d.getIntrinsicWidth();
      if (dw <= 0) return;
      float scale = TabThumbnailPolicy.computeTopWidthFitScale(vw, dw);
      matrix.reset();
      matrix.setScale(scale, scale);
      setImageMatrix(matrix);
    }

    @Override public void setImageBitmap(Bitmap bm) {
      super.setImageBitmap(bm);
      updateTopWidthMatrix();
    }

    @Override public void setImageDrawable(Drawable drawable) {
      super.setImageDrawable(drawable);
      updateTopWidthMatrix();
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
      super.onSizeChanged(w, h, oldw, oldh);
      updateTopWidthMatrix();
    }

    @Override protected boolean setFrame(int l, int t, int r, int b) {
      boolean changed = super.setFrame(l, t, r, b);
      updateTopWidthMatrix();
      return changed;
    }
  }
}
