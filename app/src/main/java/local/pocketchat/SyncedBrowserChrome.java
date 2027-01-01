package local.pocketchat;

import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

/** Native chrome and scoped inbox for the isolated PC session. */
final class SyncedBrowserChrome {
  private final SyncedBrowserActivity host;
  Button tabButton;
  FrameLayout webContainer;
  TextView titleView;
  TextView routePill;
  EditText addressInput;
  ProgressBar progressBar;
  private TextView statusBanner;
  private LinearLayout inboxCapsule;
  private TextView inboxLabel;
  private final List<Button> secondaryButtons = new ArrayList<>();
  private Button pushBtn;
  private Button openInboxBtn;
  private Button closeInboxBtn;
  private LumaLinkProtocol.InboxItem activeInboxItem;

  SyncedBrowserChrome(SyncedBrowserActivity host) { this.host = host; }

  void clearInbox() {
    activeInboxItem = null;
    if (inboxCapsule != null) inboxCapsule.setVisibility(View.GONE);
  }

  private int dp(int v) { return DesignUi.dp(host, v); }

  void buildChrome() {
    LinearLayout root = DesignUi.column(host);
    root.setBackgroundColor(DesignUi.BG);
    root.setFitsSystemWindows(true);

    // Compact top identity + route status header
    LinearLayout header = DesignUi.row(host);
    header.setGravity(Gravity.CENTER_VERTICAL);
    header.setPadding(dp(12), dp(8), dp(12), dp(8));

    Button backHome = compactActionButton("返回", false, host::persistAndFinish);
    header.addView(backHome, new LinearLayout.LayoutParams(-2, dp(36)));

    LinearLayout titleCol = DesignUi.column(host);
    titleCol.setPadding(dp(10), 0, dp(8), 0);
    titleView = ReferenceUi.crisp(ReferenceUi.workspaceText(host, "电脑互通浏览器", 15, DesignUi.TEXT, true));
    titleView.setTypeface(ReferenceUi.TYPE_SEMIBOLD);
    titleView.setSingleLine(true);
    titleView.setEllipsize(TextUtils.TruncateAt.END);
    titleCol.addView(titleView, new LinearLayout.LayoutParams(-1, -2));

    routePill = ReferenceUi.crisp(ReferenceUi.workspaceText(host, "正在连接线路…", 11, ReferenceUi.secondaryInk(), false));
    routePill.setSingleLine(true);
    routePill.setEllipsize(TextUtils.TruncateAt.END);
    titleCol.addView(routePill, new LinearLayout.LayoutParams(-1, -2));
    header.addView(titleCol, new LinearLayout.LayoutParams(0, -2, 1f));

    Button vaultBtn = compactActionButton("2FA", false, host::openSyncedVault);
    header.addView(vaultBtn, new LinearLayout.LayoutParams(-2, dp(36)));

    pushBtn = compactActionButton("回传", true, host::pushBackToPc);
    LinearLayout.LayoutParams pushLp = new LinearLayout.LayoutParams(-2, dp(36));
    pushLp.leftMargin = dp(6);
    header.addView(pushBtn, pushLp);

    root.addView(header, new LinearLayout.LayoutParams(-1, -2));
    LinearLayout actions = DesignUi.row(host);
    actions.setPadding(dp(10), 0, dp(10), dp(7));
    tabButton = compactActionButton("标签 1", false, () -> DeviceLinkComposeSheets.showTabs(host));
    actions.addView(tabButton, new LinearLayout.LayoutParams(0, dp(36), 1f));
    for (Button button : List.of(compactActionButton("新标签", false, host.tabs::newTab),
        compactActionButton("电脑打开", false, host::openOnPc))) {
      LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(36), 1f);
      lp.leftMargin = dp(6);
      actions.addView(button, lp);
    }
    root.addView(actions, new LinearLayout.LayoutParams(-1,-2));

    View topDivider = new View(host);
    topDivider.setBackgroundColor(ReferenceUi.dividerColor());
    root.addView(topDivider, new LinearLayout.LayoutParams(-1, Math.max(1, dp(1))));

    progressBar = new ProgressBar(host, null, android.R.attr.progressBarStyleHorizontal);
    progressBar.setMax(100);
    progressBar.setVisibility(View.GONE);
    root.addView(progressBar, new LinearLayout.LayoutParams(-1, dp(2)));

    statusBanner = ReferenceUi.prose(ReferenceUi.workspaceText(host, "", 12, ReferenceUi.secondaryInk(), false));
    statusBanner.setPadding(dp(14), dp(6), dp(14), dp(6));
    statusBanner.setVisibility(View.GONE);
    root.addView(statusBanner, new LinearLayout.LayoutParams(-1, -2));

    // Scoped anti-collision PC inbox floating capsule (NEVER writes Android global clipboard!)
    inboxCapsule = DesignUi.row(host);
    inboxCapsule.setGravity(Gravity.CENTER_VERTICAL);
    inboxCapsule.setBaselineAligned(false);
    inboxCapsule.setPadding(dp(12), dp(8), dp(10), dp(8));
    inboxLabel = ReferenceUi.crisp(ReferenceUi.workspaceText(host, "", 13, DesignUi.TEXT, true));
    inboxLabel.setSingleLine(true);
    inboxLabel.setEllipsize(TextUtils.TruncateAt.END);
    inboxCapsule.addView(inboxLabel, new LinearLayout.LayoutParams(0, -2, 1f));

    openInboxBtn = compactActionButton("一键打开", true, this::openActiveInboxItem);
    openInboxBtn.setMinHeight(dp(32));
    LinearLayout.LayoutParams openLp = new LinearLayout.LayoutParams(-2, -2);
    openLp.leftMargin = dp(8);
    inboxCapsule.addView(openInboxBtn, openLp);

    closeInboxBtn = compactActionButton("×", false, this::dismissActiveInboxItem);
    closeInboxBtn.setContentDescription("关闭来自电脑的消息");
    closeInboxBtn.setPadding(0, 0, 0, 0);
    closeInboxBtn.setMinHeight(dp(32));
    closeInboxBtn.setMinWidth(dp(32));
    LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(-2, -2);
    closeLp.leftMargin = dp(6);
    inboxCapsule.addView(closeInboxBtn, closeLp);

    LinearLayout.LayoutParams capLp = new LinearLayout.LayoutParams(-1, -2);
    capLp.leftMargin = dp(12);
    capLp.rightMargin = dp(12);
    capLp.topMargin = dp(6);
    capLp.bottomMargin = dp(4);
    inboxCapsule.setVisibility(View.GONE);
    root.addView(inboxCapsule, capLp);

    webContainer = new FrameLayout(host);
    webContainer.setBackgroundColor(DesignUi.BG);
    root.addView(webContainer, new LinearLayout.LayoutParams(-1, 0, 1f));

    View bottomDivider = new View(host);
    bottomDivider.setBackgroundColor(ReferenceUi.dividerColor());
    root.addView(bottomDivider, new LinearLayout.LayoutParams(-1, Math.max(1, dp(1))));

    // Bottom Quark-style floating address + nav bar
    LinearLayout bottomBar = DesignUi.row(host);
    bottomBar.setGravity(Gravity.CENTER_VERTICAL);
    bottomBar.setPadding(dp(10), dp(8), dp(10), dp(10));

    Button navBack = compactActionButton("‹", false, () -> {
      if (host.tabs.browser != null && host.tabs.browser.canGoBack()) { host.resetPageBanner(); host.tabs.browser.goBack(); }
    });
    bottomBar.addView(navBack, new LinearLayout.LayoutParams(dp(40), dp(40)));

    Button navFwd = compactActionButton("›", false, () -> {
      if (host.tabs.browser != null && host.tabs.browser.canGoForward()) { host.resetPageBanner(); host.tabs.browser.goForward(); }
    });
    LinearLayout.LayoutParams fwdLp = new LinearLayout.LayoutParams(dp(40), dp(40));
    fwdLp.leftMargin = dp(6);
    bottomBar.addView(navFwd, fwdLp);

    addressInput = new EditText(host);
    addressInput.setSingleLine(true);
    addressInput.setHint("输入网址或搜索…");
    addressInput.setTextSize(14f);
    addressInput.setTextColor(DesignUi.TEXT);
    addressInput.setHintTextColor(ReferenceUi.secondaryInk());
    addressInput.setImeOptions(EditorInfo.IME_ACTION_GO);
    addressInput.setPadding(dp(14), dp(6), dp(14), dp(6));
    addressInput.setBackground(new ReferenceSurfaces.AdaptiveSurface(host, 18, 0xfff2f3f7, 0xff22252e, 0x33000000, 0x55ffffff));
    addressInput.setOnEditorActionListener((v, actionId, ev) -> {
      if (actionId == EditorInfo.IME_ACTION_GO || actionId == EditorInfo.IME_ACTION_DONE) {
        host.tabs.navigateUserInput(addressInput.getText().toString());
        return true;
      }
      return false;
    });
    LinearLayout.LayoutParams addrLp = new LinearLayout.LayoutParams(0, dp(40), 1f);
    addrLp.leftMargin = dp(8);
    addrLp.rightMargin = dp(8);
    bottomBar.addView(addressInput, addrLp);

    Button reloadBtn = compactActionButton("刷新", false, () -> {
      if (host.tabs.browser != null) { host.resetPageBanner(); host.tabs.browser.reload(); }
    });
    bottomBar.addView(reloadBtn, new LinearLayout.LayoutParams(-2, dp(40)));

    root.addView(bottomBar, new LinearLayout.LayoutParams(-1, -2));
    host.setContentView(root);
  }

  private Button compactActionButton(String text, boolean primary, Runnable action) {
    Button btn = DesignUi.button(host, text, primary, action);
    btn.setMinWidth(0);
    btn.setMinimumWidth(0);
    btn.setMinHeight(0);
    btn.setMinimumHeight(0);
    btn.setPadding(dp(12), 0, dp(12), 0);
    btn.setTextSize(13f);
    btn.setAllCaps(false);
    if (primary) {
      int fill = AppAppearance.warm() ? 0xff8c4918 : 0xff0068d9;
      btn.setTextColor(AppAppearance.warm() ? 0xfffffdf9 : 0xffffffff);
      btn.setBackground(new ReferenceSurfaces.AdaptiveSurface(host, 18, fill, fill, 0, 0));
    } else {
      secondaryButtons.add(btn);
      btn.setTextColor(DesignUi.TEXT);
      int lightFill = AppAppearance.warm() ? 0xfff3ece1 : 0xfff2f3f7;
      int lightStroke = AppAppearance.warm() ? 0xff9b8470 : 0xff8a8a94;
      btn.setBackground(new ReferenceSurfaces.AdaptiveSurface(host, 18, lightFill, 0xff2a2a2f, lightStroke, 0xff70707b));
    }
    return btn;
  }

  void styleInboxCapsule() {
    if (inboxCapsule == null) return;
    // Keep literal surface/ink pairs together. tone() maps #1e293b to the primary text role.
    boolean dark = AppAppearance.dark();
    boolean warm = AppAppearance.warm();
    int fill = dark ? 0xff1e2430 : warm ? 0xfff5ece0 : 0xffeaf3ff;
    int stroke = dark ? 0xff80808c : warm ? 0xff89715b : 0xff797984;
    int ink = dark ? 0xfff5f7fa : warm ? 0xff1c1712 : 0xff111827;
    GradientDrawable card = new GradientDrawable();
    card.setCornerRadius(dp(16));
    card.setColor(fill);
    card.setStroke(dp(1), stroke);
    inboxCapsule.setBackground(card);
    inboxLabel.setTextColor(ink);
    int action = warm ? 0xff8c4918 : 0xff0068d9;
    for (Button button : new Button[]{pushBtn, openInboxBtn}) {
      GradientDrawable surface = new GradientDrawable();
      surface.setCornerRadius(dp(18));
      surface.setColor(action);
      button.setBackgroundTintList(null);
      button.setBackground(surface);
      button.setTextColor(0xffffffff);
    }
    for (Button button : secondaryButtons) {
      GradientDrawable surface = new GradientDrawable();
      surface.setCornerRadius(dp(18));
      surface.setStroke(dp(1), stroke);
      surface.setColor(button == closeInboxBtn ? fill : dark ? 0xff2a2a2f : warm ? 0xfff3ece1 : 0xfff2f3f7);
      button.setBackgroundTintList(null);
      button.setBackground(surface);
      button.setTextColor(ink);
    }
  }

  void refreshScopedInboxCapsule() {
    if (host.destroyed || host.syncUuid.isEmpty() || inboxCapsule == null) return;
    LumaLinkProtocol.InboxItem item = SyncedWorkbenchStore.latestForEnv(host.syncUuid);
    activeInboxItem = item;
    if (item == null) {
      inboxCapsule.setVisibility(View.GONE);
      return;
    }
    styleInboxCapsule();
    String display = item.title.isEmpty() ? item.content : item.title;
    if (display.length() > 38) display = display.substring(0, 38) + "…";
    String labelText = "来自电脑 · " + display;
    inboxLabel.setText(labelText);
    inboxCapsule.setVisibility(View.VISIBLE);
  }

  private void openActiveInboxItem() {
    LumaLinkProtocol.InboxItem item = activeInboxItem;
    if (item == null) return;
    if ("url".equals(item.kind) || BrowserAddressPolicy.allowed(item.content)) {
      host.tabs.navigateUserInput(item.content);
    } else {
      showBanner("来自电脑的定向文本：" + item.content);
    }
    dismissActiveInboxItem();
  }

  private void dismissActiveInboxItem() {
    LumaLinkProtocol.InboxItem item = activeInboxItem;
    clearInbox();
    if (item != null && !host.syncUuid.isEmpty()) {
      SyncedWorkbenchStore.dismissForEnv(host.syncUuid, item.id);
    }
  }

  void showBanner(String msg) {
    if (msg == null || msg.trim().isEmpty()) {
      statusBanner.setVisibility(View.GONE);
    } else {
      statusBanner.setText(msg.trim());
      statusBanner.setVisibility(View.VISIBLE);
    }
  }

}
