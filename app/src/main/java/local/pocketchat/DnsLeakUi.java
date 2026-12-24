package local.pocketchat;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.CompoundButton;
import android.widget.TextView;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.URL;
import java.net.URLConnection;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Per-environment DNS Leak Detector and encrypted DoH / Force-Remote-Proxy-DNS configuration sheet.
 * Runs live DNS leak probes strictly through the environment's active proxy/VPN route.
 */
final class DnsLeakUi {
  private DnsLeakUi() {}

  private static final ExecutorService WORKER = Executors.newFixedThreadPool(2, r -> {
    Thread t = new Thread(r, "pocketchat-dns-leak");
    t.setDaemon(true);
    t.setPriority(Thread.MIN_PRIORITY);
    return t;
  });
  private static final Handler MAIN = new Handler(Looper.getMainLooper());
  private static final SecureRandom RNG = new SecureRandom();

  private static final class ProbeRoute {
    final boolean ready;
    final boolean allowDirect;
    final boolean internalCore;
    final Proxy proxy;
    final Network vpnNet;
    final String routeLabel;
    final String blockReason;

    private ProbeRoute(boolean ready, boolean allowDirect, boolean internalCore,
                       Proxy proxy, Network vpnNet, String routeLabel, String blockReason) {
      this.ready = ready;
      this.allowDirect = allowDirect;
      this.internalCore = internalCore;
      this.proxy = proxy;
      this.vpnNet = vpnNet;
      this.routeLabel = routeLabel == null ? "" : routeLabel;
      this.blockReason = blockReason == null ? "" : blockReason;
    }

    static ProbeRoute viaProxy(Proxy proxy, Network vpnNet, boolean internalCore, String label) {
      return new ProbeRoute(true, false, internalCore, proxy, vpnNet, label, "");
    }

    static ProbeRoute viaVpn(Network vpnNet, String label) {
      return new ProbeRoute(true, false, false, Proxy.NO_PROXY, vpnNet, label, "");
    }

    static ProbeRoute confirmedDirect(String label) {
      return new ProbeRoute(true, true, false, Proxy.NO_PROXY, null, label, "");
    }

    static ProbeRoute blocked(boolean internalCore, String reason) {
      return new ProbeRoute(false, false, internalCore, null, null, "线路未就绪 · 已禁止直连探测", reason);
    }
  }

  static void showForBrowser(BrowserActivity a) {
    if (a == null || a.destroyed || a.isFinishing() || a.isDestroyed()) return;
    int slot = Profiles.slot(a);
    ChromiumRuntime rt = a.runtime;
    ChromiumRuntime.Route route = (rt != null && rt.allowed()) ? rt.route : null;
    ProbeRoute probeRoute = resolveBrowserRoute(a, slot, rt, route);
    String exitCountry = a.networkUi != null ? a.networkUi.currentExitCountryCode() : "";
    String exitIp = a.networkUi != null ? a.networkUi.currentExitIp() : "";
    show(a, slot, exitIp, exitCountry, probeRoute, () -> {
      if (!a.destroyed && !a.isFinishing() && !a.isDestroyed()) a.showGestureHud("DNS 防泄露配置已保存");
    });
  }

  static void showForWindow(Activity a, WindowNetworkState state) {
    if (a == null || a.isFinishing() || a.isDestroyed() || state == null) return;
    ProbeRoute probeRoute = resolveWindowRoute(a, state);
    String exitCountry = NetworkCountryHint.code(state.region, "");
    if (exitCountry.isEmpty() && !state.ip.isEmpty()) {
      exitCountry = NetworkRegion.countryCode(a, state.ip);
    }
    show(a, state.slot, state.ip, exitCountry, probeRoute, null);
  }

  private static ProbeRoute resolveBrowserRoute(Context context, int slot, ChromiumRuntime rt, ChromiumRuntime.Route route) {
    if (rt == null || !rt.allowed() || route == null) {
      ProfileChatPrefs prefs = ProfileChatPrefs.read(context, slot);
      boolean isInternal = "internal".equals(prefs.networkMode);
      String status = rt != null ? rt.status() : "";
      String reason = (status != null && !status.trim().isEmpty())
          ? status + "（为防止暴露本机真实 DNS，已禁止回落直连探测）"
          : "当前环境线路尚未就绪，为防止暴露本机真实 DNS，已阻止直连探测。";
      return ProbeRoute.blocked(isInternal, reason);
    }
    if (route.hasInternal()) {
      int port = route.internalProxyPort();
      if (port <= 0 || port > 65535) {
        return ProbeRoute.blocked(true, "内置 Mihomo 本地代理端口未就绪，已阻止直连探测。");
      }
      Proxy p = route.javaProxy();
      if (p == null || p == Proxy.NO_PROXY) {
        return ProbeRoute.blocked(true, "内置代理通道未就绪，已阻止直连探测。");
      }
      return ProbeRoute.viaProxy(p, null, true, "内置 Mihomo 代理 (127.0.0.1:" + port + ")");
    }
    if (!route.proxyAddress.isEmpty()) {
      Proxy p = ChromiumRuntime.parseJavaProxy(route.proxyAddress);
      if (p == null || p == Proxy.NO_PROXY) {
        return ProbeRoute.blocked(false, "显式代理地址无效，已阻止直连探测。");
      }
      return ProbeRoute.viaProxy(p, route.vpn, false, "显式代理 (" + route.proxyAddress + ")");
    }
    if (route.vpn != null) {
      return ProbeRoute.viaVpn(route.vpn, "已确认系统 VPN 通道");
    }
    if (!route.requireVpn) {
      return ProbeRoute.confirmedDirect("外部直连（已显式确认）");
    }
    return ProbeRoute.blocked(false, "当前环境要求系统 VPN 覆盖，但 VPN 路由未就绪，已阻止直连探测。");
  }

  private static ProbeRoute resolveWindowRoute(Activity a, WindowNetworkState state) {
    if (state.internal) {
      int port = state.runtime != null ? state.runtime.optInt("proxyPort", 0) : 0;
      if ((port <= 0 || port > 65535) && CefriumSetupProvider.isMainProcess(a)) {
        ChromiumRuntime rt = ChromiumRuntime.owner(state.slot);
        if (rt != null && rt.allowed() && rt.route != null && rt.route.hasInternal()) {
          port = rt.route.internalProxyPort();
        }
      }
      if (!state.connected || port <= 0 || port > 65535) {
        return ProbeRoute.blocked(true, "内置代理尚未连接或本地代理端口未就绪，请先连接环境线路后再检测，防止探测泄露本机真实 DNS。");
      }
      Proxy p = new Proxy(Proxy.Type.HTTP, new InetSocketAddress("127.0.0.1", port));
      return ProbeRoute.viaProxy(p, null, true, "内置 Mihomo 代理 (127.0.0.1:" + port + ")");
    }

    ProfileChatPrefs prefs = ProfileChatPrefs.read(a, state.slot);
    if (!prefs.networkConfigured) {
      return ProbeRoute.blocked(false, "当前环境尚未完成网络配置，已阻止直连 DNS 探测。");
    }
    if (!prefs.proxy.isEmpty()) {
      Proxy p = ChromiumRuntime.parseJavaProxy(prefs.proxy);
      if (p == null) {
        return ProbeRoute.blocked(false, "环境显式代理地址无效，已阻止直连 DNS 探测。");
      }
      return ProbeRoute.viaProxy(p, null, false, "显式代理 (" + prefs.proxy + ")");
    }
    if (prefs.requireExternalVpn) {
      String vpnIssue = BrowserNetworkGuard.vpnDefaultRouteIssue(a);
      ConnectivityManager cm = (ConnectivityManager) a.getSystemService(Context.CONNECTIVITY_SERVICE);
      Network activeNet = (vpnIssue.isEmpty() && cm != null) ? cm.getActiveNetwork() : null;
      if (activeNet == null) {
        return ProbeRoute.blocked(false, "当前环境要求外部 VPN 完整覆盖，但尚未检测到有效 VPN 路由，已阻止直连探测。");
      }
      return ProbeRoute.viaVpn(activeNet, "已确认系统 VPN 通道");
    }
    if (prefs.hasProxy && prefs.hasNetworkMode) {
      return ProbeRoute.confirmedDirect("外部直连（已显式确认）");
    }
    return ProbeRoute.blocked(false, "请先在网络设置中确认此环境的外部直连或代理策略后再执行检测。");
  }

  private static void show(Activity a, int slot, String exitIp, String exitCountry,
                           ProbeRoute probeRoute, Runnable onSaved) {
    if (a == null || a.isFinishing() || a.isDestroyed()) return;
    final ProbeRoute route = probeRoute != null ? probeRoute : ProbeRoute.blocked(false, "当前环境线路未就绪");
    final boolean internalCore = route.internalCore;
    final String envName = Profiles.display(a, slot);
    NetworkDns.UserPolicy initial = NetworkDns.loadPolicy(a, slot);

    final String[] draftMode = {initial.mode};
    final String[] draftCustom = {initial.customDoh};
    final boolean[] draftForceRemote = {initial.forceRemote};
    final DnsProtectionPolicy.LeakReport[] lastReport = {null};
    final boolean[] testing = {false};
    final boolean[] saving = {false};
    final AtomicBoolean cancelled = new AtomicBoolean(false);
    final AtomicReference<HttpURLConnection> activeConn = new AtomicReference<>();

    ReferenceUi.Modal dialog = new ReferenceUi.Modal(a, "DNS 防泄露与 DoH 设置")
        .subtitle(envName + " · 独立线路 DNS 防泄露")
        .asSheet();
    dialog.setOnDismissListener(ignored -> {
      cancelled.set(true);
      HttpURLConnection conn = activeConn.getAndSet(null);
      if (conn != null) {
        Thread killer = new Thread(() -> {
          try { conn.disconnect(); } catch (RuntimeException ignored2) {}
        }, "pocketchat-dns-cancel");
        killer.setDaemon(true);
        killer.start();
      }
    });
    LinearLayout body = dialog.body;

    LinearLayout summaryCard = ReferenceUi.modalGroup(a);
    LinearLayout stripHost = DesignUi.column(a);
    summaryCard.addView(stripHost, new LinearLayout.LayoutParams(-1, -2));
    body.addView(summaryCard, new LinearLayout.LayoutParams(-1, -2));

    // Live DNS Leak Test section
    ReferenceUi.modalSection(body, "出口 DNS 泄露实时检测");
    LinearLayout probeCard = ReferenceUi.modalGroup(a);
    LinearLayout probeInner = DesignUi.column(a);
    probeInner.setPadding(DesignUi.dp(a, 14), DesignUi.dp(a, 14), DesignUi.dp(a, 14), DesignUi.dp(a, 14));
    probeCard.addView(probeInner, new LinearLayout.LayoutParams(-1, -2));
    body.addView(probeCard, new LinearLayout.LayoutParams(-1, -2));

    // Static policy configuration section (kept in place so switches & choice rows animate without rebuilding)
    LinearLayout configHost = DesignUi.column(a);
    body.addView(configHost, new LinearLayout.LayoutParams(-1, -2));

    Runnable syncStrip = () -> {
      stripHost.removeAllViews();
      String checkBadge = !route.ready ? "未连线"
          : testing[0] ? "检测中…"
          : lastReport[0] == null ? "待检测"
          : DnsProtectionPolicy.VERDICT_SAFE.equals(lastReport[0].verdict) ? "无泄露"
          : DnsProtectionPolicy.VERDICT_LEAK.equals(lastReport[0].verdict) ? "有风险"
          : DnsProtectionPolicy.VERDICT_WARN.equals(lastReport[0].verdict) ? "跨区注意"
          : "探针超时";
      LinearLayout strip = ReferenceUi.specStrip(a, new String[][]{
          {"DNS 模式", DnsProtectionPolicy.modeLabel(draftMode[0])},
          {"远端解析", draftForceRemote[0] ? "强制代理" : "常规模式"},
          {"泄露体检", checkBadge}
      });
      LinearLayout.LayoutParams stp = new LinearLayout.LayoutParams(-1, -2);
      stp.setMargins(DesignUi.dp(a, 12), DesignUi.dp(a, 12), DesignUi.dp(a, 12), DesignUi.dp(a, 12));
      stripHost.addView(strip, stp);
    };

    final Runnable[] startProbeRef = {null};
    java.util.function.Consumer<Boolean> renderProbe = revealResult -> {
      syncStrip.run();
      probeInner.removeAllViews();

      TextView channelTag = ReferenceUi.mono(ReferenceUi.workspaceText(a,
          "探测通道：" + route.routeLabel,
          12, route.ready ? ReferenceUi.greenInk() : ReferenceUi.amberInk(), true));
      channelTag.setPadding(0, 0, 0, DesignUi.dp(a, 6));
      probeInner.addView(channelTag, new LinearLayout.LayoutParams(-1, -2));

      DnsProtectionPolicy.LeakReport rep = lastReport[0];
      if (!route.ready) {
        TextView blockedHint = ReferenceUi.workspaceText(a,
            route.blockReason,
            ReferenceUi.SECONDARY_SIZE, ReferenceUi.amberInk(), false);
        probeInner.addView(blockedHint, new LinearLayout.LayoutParams(-1, -2));
      } else if (rep == null) {
        TextView hint = ReferenceUi.workspaceText(a,
            testing[0]
                ? "正在经由「" + envName + "」当前线路探测出口 DNS 解析器与加密 DoH 延迟…"
                : "通过当前环境线路发送随机子域探针，验证真实解析器是否泄露本地运营商 DNS，并实测加密 DoH 连通延迟。",
            ReferenceUi.SECONDARY_SIZE,
            testing[0] ? ReferenceUi.brandBlue() : ReferenceUi.secondaryInk(), false);
        probeInner.addView(hint, new LinearLayout.LayoutParams(-1, -2));
      } else {
        int toneColor = DnsProtectionPolicy.VERDICT_SAFE.equals(rep.verdict) ? ReferenceUi.greenInk()
            : DnsProtectionPolicy.VERDICT_LEAK.equals(rep.verdict) ? DesignUi.RED
            : ReferenceUi.amberAccent();
        TextView head = ReferenceUi.workspaceText(a, rep.headline, 14, toneColor, true);
        probeInner.addView(head, new LinearLayout.LayoutParams(-1, -2));

        TextView det = ReferenceUi.workspaceText(a, rep.detail, ReferenceUi.SECONDARY_SIZE, ReferenceUi.secondaryInk(), false);
        det.setPadding(0, DesignUi.dp(a, 4), 0, DesignUi.dp(a, 8));
        probeInner.addView(det, new LinearLayout.LayoutParams(-1, -2));

        if (!rep.resolvers.isEmpty()) {
          LinearLayout listBox = DesignUi.column(a);
          listBox.setBackground(new ReferenceUi.RecessedBoxDrawable(a, 12f));
          listBox.setPadding(DesignUi.dp(a, 12), DesignUi.dp(a, 8), DesignUi.dp(a, 12), DesignUi.dp(a, 8));
          int shown = Math.min(rep.resolvers.size(), 6);
          for (int i = 0; i < shown; i++) {
            DnsProtectionPolicy.Resolver r = rep.resolvers.get(i);
            String geo = r.countryName.isEmpty() ? (r.countryCode.isEmpty() ? "未知地区" : r.countryCode) : r.countryName;
            String line = (i + 1) + ". " + r.ip + "  ·  " + geo + (r.asn.isEmpty() ? "" : (" (" + r.asn + ")"));
            TextView tv = ReferenceUi.mono(ReferenceUi.workspaceText(a, line, 12, ReferenceUi.inkPrimary(), false));
            tv.setPadding(0, DesignUi.dp(a, 3), 0, DesignUi.dp(a, 3));
            listBox.addView(tv, new LinearLayout.LayoutParams(-1, -2));
          }
          probeInner.addView(listBox, new LinearLayout.LayoutParams(-1, -2));
        }
      }

      LinearLayout btnRow = DesignUi.row(a);
      btnRow.setGravity(Gravity.CENTER_VERTICAL);
      LinearLayout.LayoutParams brp = new LinearLayout.LayoutParams(-1, -2);
      brp.topMargin = DesignUi.dp(a, 12);
      String btnLabel = !route.ready ? "线路未就绪 · 已暂停探测"
          : testing[0] ? "正在探测解析器…"
          : (rep == null ? "立即检测出口 DNS 泄露" : "重新检测 DNS 泄露");
      Button runBtn = ReferenceUi.button(a, btnLabel, false,
          () -> { if (route.ready && startProbeRef[0] != null) startProbeRef[0].run(); });
      runBtn.setEnabled(route.ready && !testing[0]);
      runBtn.setAlpha(route.ready ? 1f : 0.55f);
      ReferenceControls.stylePill(runBtn, false, false);
      btnRow.addView(runBtn, new LinearLayout.LayoutParams(0, -2, 1));
      if (rep != null) {
        Button copyBtn = ReferenceUi.button(a, "复制脱敏报告", false, () -> {
          ReferenceUi.hapticConfirm(dialog.root);
          try {
            ClipboardManager cm = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("DNS Leak Report", rep.toSanitizedText()));
            if (a instanceof BrowserActivity && !((BrowserActivity) a).destroyed) {
              ((BrowserActivity) a).showGestureHud("已复制脱敏 DNS 检测报告");
            }
          } catch (RuntimeException ignored) {}
        });
        ReferenceControls.stylePill(copyBtn, false, false);
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-2, -2);
        cp.setMarginStart(DesignUi.dp(a, 8));
        btnRow.addView(copyBtn, cp);
      }
      probeInner.addView(btnRow, brp);
      if (revealResult) ReferenceUi.animateContentReveal(probeInner, 0);
      if (dialog.isShowing()) dialog.resize();
    };

    Runnable startProbe = () -> {
      if (!route.ready || testing[0] || cancelled.get()) return;
      testing[0] = true;
      renderProbe.accept(false);
      final String dohToCheck = DnsProtectionPolicy.primaryDohUrl(draftMode[0], draftCustom[0]);
      final boolean forceRem = draftForceRemote[0];
      WORKER.execute(() -> {
        if (cancelled.get()) return;
        DnsProtectionPolicy.LeakReport report = runLiveLeakTest(
            exitIp, exitCountry, route, dohToCheck, forceRem, cancelled, activeConn);
        if (report == null || cancelled.get()) return;
        MAIN.post(() -> {
          testing[0] = false;
          if (cancelled.get() || a.isFinishing() || a.isDestroyed() || !dialog.isShowing()) return;
          lastReport[0] = report;
          renderProbe.accept(true);
        });
      });
    };
    startProbeRef[0] = startProbe;

    // Build static policy controls once
    ReferenceUi.modalSection(configHost, "远端代理解析保护（" + envName + "）");
    LinearLayout switchCard = ReferenceUi.modalGroup(a);
    CompoundButton remoteSw = ReferenceUi.modalSwitchRow(switchCard, "强制经由代理远端解析 DNS", draftForceRemote[0]);
    remoteSw.setOnCheckedChangeListener((btn, checked) -> {
      draftForceRemote[0] = checked;
      syncStrip.run();
    });
    configHost.addView(switchCard, new LinearLayout.LayoutParams(-1, -2));

    ReferenceUi.modalSection(configHost, "加密 DoH 上游服务器");
    LinearLayout modeCard = ReferenceUi.modalGroup(a);
    final String[] modeKeys = {
        DnsProtectionPolicy.MODE_AUTO,
        DnsProtectionPolicy.MODE_CLOUDFLARE,
        DnsProtectionPolicy.MODE_GOOGLE,
        DnsProtectionPolicy.MODE_QUAD9,
        DnsProtectionPolicy.MODE_CUSTOM
    };
    final String[][] modeMeta = {
        {"自动优选国际加密 DoH（推荐）", "优先使用 Cloudflare / Google 加密 DoH，避免默认路由到国内公共 DNS"},
        {"Cloudflare 加密 DoH（1.1.1.1）", "https://cloudflare-dns.com/dns-query · 全球 Anycast 低延迟"},
        {"Google 加密 DoH（8.8.8.8）", "https://dns.google/dns-query · EDNS 地域兼容性高"},
        {"Quad9 隐私安全 DoH（9.9.9.9）", "https://dns.quad9.net/dns-query · 瑞士隐私管辖与恶意域名拦截"},
        {"自定义 DoH 服务器（HTTPS）", draftCustom[0].isEmpty() ? "支持填写自建或第三方 RFC-8484 HTTPS DoH 地址" : draftCustom[0]}
    };
    final LinearLayout[] modeRows = new LinearLayout[modeKeys.length];

    LinearLayout customCard = ReferenceUi.modalGroup(a);
    customCard.setPadding(DesignUi.dp(a, 14), DesignUi.dp(a, 12), DesignUi.dp(a, 14), DesignUi.dp(a, 12));
    LinearLayout.LayoutParams ccp = new LinearLayout.LayoutParams(-1, -2);
    ccp.topMargin = DesignUi.dp(a, 10);

    EditText urlInput = new EditText(a);
    urlInput.setHint("https://dns.example.com/dns-query");
    urlInput.setText(draftCustom[0]);
    urlInput.setSingleLine(true);
    urlInput.setTextSize(13f);
    ReferenceUi.mono(urlInput);
    urlInput.setTextColor(ReferenceUi.inkPrimary());
    urlInput.setHintTextColor(ReferenceUi.secondaryInk());
    urlInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
    urlInput.setBackground(new ReferenceUi.FieldWell(a));
    urlInput.setPadding(DesignUi.dp(a, 12), DesignUi.dp(a, 10), DesignUi.dp(a, 12), DesignUi.dp(a, 10));
    customCard.addView(urlInput, new LinearLayout.LayoutParams(-1, -2));

    TextView validHint = ReferenceUi.workspaceText(a,
        DnsProtectionPolicy.isValidCustomDohUrl(draftCustom[0]) ? "HTTPS DoH 地址格式有效" : "仅支持公网 HTTPS DoH 地址（禁止内网/凭据）",
        ReferenceUi.SECONDARY_SIZE,
        DnsProtectionPolicy.isValidCustomDohUrl(draftCustom[0]) ? ReferenceUi.greenInk() : ReferenceUi.secondaryInk(),
        false);
    validHint.setPadding(DesignUi.dp(a, 2), DesignUi.dp(a, 6), 0, 0);
    customCard.addView(validHint, new LinearLayout.LayoutParams(-1, -2));

    urlInput.addTextChangedListener(new TextWatcher() {
      @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
      @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
        String raw = s == null ? "" : s.toString().trim();
        draftCustom[0] = raw;
        boolean ok = DnsProtectionPolicy.isValidCustomDohUrl(raw);
        validHint.setText(raw.isEmpty() ? "请输入公网 HTTPS DoH 地址" : ok ? "HTTPS DoH 地址格式有效" : "格式无效：需以 https:// 开头且为公网域名");
        validHint.setTextColor(ok ? ReferenceUi.greenInk() : DesignUi.RED);
      }
      @Override public void afterTextChanged(Editable s) {}
    });

    java.util.function.Consumer<Boolean> syncPolicy = animate -> {
      for (int i = 0; i < modeKeys.length; i++) {
        ReferenceUi.setModalChoiceSelected(modeRows[i], modeKeys[i].equals(draftMode[0]), animate);
      }
      boolean isCustom = DnsProtectionPolicy.MODE_CUSTOM.equals(draftMode[0]);
      if (animate) ReferenceUi.animateSlideVisibility(customCard, isCustom, -8f);
      else customCard.setVisibility(isCustom ? View.VISIBLE : View.GONE);
      syncStrip.run();
      if (animate && dialog.isShowing()) {
        dialog.resize();
        customCard.post(dialog::resize);
      }
    };

    for (int i = 0; i < modeKeys.length; i++) {
      final String modeKey = modeKeys[i];
      modeRows[i] = ReferenceUi.modalChoice(modeCard, modeMeta[i][0], modeMeta[i][1],
          modeKey.equals(draftMode[0]), () -> {
            draftMode[0] = modeKey;
            syncPolicy.accept(true);
          });
    }
    configHost.addView(modeCard, new LinearLayout.LayoutParams(-1, -2));
    configHost.addView(customCard, ccp);

    syncPolicy.accept(false);
    renderProbe.accept(false);

    String note = internalCore
        ? "内置 Mihomo 代理模式会将全部目标域名经由所选加密 DoH + #FixedExit 远端解析；保存后重新连接内置网络即刻生效。"
        : "当前为外部网络/直连模式：实时检测可核验本机 VPN 或代理的 DNS 解析节点；切换内置代理模式后自动接管自定义 DoH。";
    ReferenceUi.modalFooterNote(body, note);
    body.setPadding(body.getPaddingLeft(), body.getPaddingTop(), body.getPaddingRight(), body.getPaddingBottom() + DesignUi.dp(a, 8));

    dialog.buttons("取消", dialog::dismiss, "保存 DNS 设置", () -> {
      if (saving[0]) return;
      if (DnsProtectionPolicy.MODE_CUSTOM.equals(draftMode[0]) && !DnsProtectionPolicy.isValidCustomDohUrl(draftCustom[0])) {
        ReferenceUi.hapticReject(dialog.root);
        if (a instanceof BrowserActivity && !((BrowserActivity) a).destroyed) {
          ((BrowserActivity) a).message("请输入有效的公网 HTTPS DoH 服务器地址");
        } else {
          ReferenceUi.message(a, "DNS 设置", "请输入有效的公网 HTTPS DoH 服务器地址");
        }
        return;
      }
      saving[0] = true;
      final String saveMode = draftMode[0];
      final String saveCustom = draftCustom[0];
      final boolean saveForceRemote = draftForceRemote[0];
      final Context appCtx = a.getApplicationContext();
      WORKER.execute(() -> {
        boolean ok = NetworkDns.savePolicy(appCtx, slot, saveMode, saveCustom, saveForceRemote);
        MAIN.post(() -> {
          saving[0] = false;
          if (a.isFinishing() || a.isDestroyed()) return;
          if (!ok) {
            ReferenceUi.hapticReject(dialog.root);
            if (a instanceof BrowserActivity && !((BrowserActivity) a).destroyed) {
              ((BrowserActivity) a).message("DNS 配置保存失败，请检查存储空间后重试");
            } else {
              ReferenceUi.message(a, "DNS 设置", "DNS 配置保存失败，请检查存储空间后重试");
            }
            return;
          }
          ReferenceUi.hapticConfirm(dialog.root);
          if (dialog.isShowing()) dialog.dismiss();
          if (onSaved != null) onSaved.run();
        });
      });
    });
    dialog.show();
    ReferenceUi.staggerReveal(configHost, 24, 120);
  }

  private static String randomHex(int bytes) {
    byte[] buf = new byte[bytes];
    RNG.nextBytes(buf);
    StringBuilder sb = new StringBuilder(bytes * 2);
    for (byte b : buf) sb.append(String.format(Locale.ROOT, "%02x", b & 0xff));
    return sb.toString();
  }

  private static HttpURLConnection openConn(String url, ProbeRoute route) throws Exception {
    if (route == null || !route.ready) {
      throw new IOException("当前环境线路未就绪，已阻止直连探测");
    }
    URL u = new URL(url);
    boolean hasProxy = route.proxy != null && route.proxy != Proxy.NO_PROXY;
    URLConnection raw;
    if (hasProxy) {
      raw = route.vpnNet != null ? route.vpnNet.openConnection(u, route.proxy) : u.openConnection(route.proxy);
    } else if (route.vpnNet != null) {
      raw = route.vpnNet.openConnection(u);
    } else if (route.allowDirect) {
      raw = u.openConnection(Proxy.NO_PROXY);
    } else {
      throw new IOException("缺少有效代理或 VPN 通道，已拒绝回落直连探测");
    }
    if (!(raw instanceof HttpURLConnection)) {
      throw new IOException("探测连接类型无效");
    }
    return (HttpURLConnection) raw;
  }

  private static String fetchSmallText(String url, ProbeRoute route, int timeoutMs,
                                       AtomicBoolean cancelled, AtomicReference<HttpURLConnection> activeConn) {
    if (cancelled != null && cancelled.get()) return "";
    HttpURLConnection c = null;
    try {
      c = openConn(url, route);
      if (activeConn != null) activeConn.set(c);
      if (cancelled != null && cancelled.get()) return "";
      c.setConnectTimeout(timeoutMs);
      c.setReadTimeout(timeoutMs);
      c.setUseCaches(false);
      c.setInstanceFollowRedirects(true);
      c.setRequestProperty("Accept", "application/json");
      int code = c.getResponseCode();
      if (code < 200 || code >= 300 || (cancelled != null && cancelled.get())) return "";
      try (InputStream in = c.getInputStream()) {
        return new String(J.read(in, 65536), StandardCharsets.UTF_8);
      }
    } catch (Exception ignored) {
      return "";
    } finally {
      if (activeConn != null) activeConn.compareAndSet(c, null);
      if (c != null) try { c.disconnect(); } catch (RuntimeException ignored) {}
    }
  }

  private static DnsProtectionPolicy.LeakReport runLiveLeakTest(
      String exitIp, String exitCountry, ProbeRoute route, String activeDohUrl, boolean forceRemote,
      AtomicBoolean cancelled, AtomicReference<HttpURLConnection> activeConn) {
    if (cancelled != null && cancelled.get()) return null;
    if (route == null || !route.ready) return null;
    // 1. Measure real RFC-8484 encrypted DoH round-trip latency strictly through the environment route
    int dohMs = NetworkDns.measureDohUrl(activeDohUrl, route.proxy, route.vpnNet, route.allowDirect);
    if (cancelled != null && cancelled.get()) return null;

    // 2. Primary live DNS leak test via bash.ws random-subdomain authoritative probes
    List<DnsProtectionPolicy.Resolver> resolvers = Collections.emptyList();
    String id = randomHex(6);
    for (int seq = 1; seq <= 3; seq++) {
      if (cancelled != null && cancelled.get()) return null;
      // Trigger DNS resolution for <seq>.<id>.bash.ws through the exact same proxy/network
      fetchSmallText("https://" + seq + "." + id + ".bash.ws/", route, 1800, cancelled, activeConn);
    }
    if (cancelled != null && cancelled.get()) return null;
    String bashJson = fetchSmallText("https://bash.ws/dnsleak/test/" + id + "?json", route, 4500, cancelled, activeConn);
    if (cancelled != null && cancelled.get()) return null;
    resolvers = DnsProtectionPolicy.parseBashWsJson(bashJson);

    // 3. Resilient fallback via edns.ip-api.com/json if bash.ws returned empty
    if (resolvers.isEmpty()) {
      if (cancelled != null && cancelled.get()) return null;
      String ednsJson = fetchSmallText("https://edns.ip-api.com/json", route, 4000, cancelled, activeConn);
      if (cancelled != null && cancelled.get()) return null;
      resolvers = DnsProtectionPolicy.parseEdnsIpApiJson(ednsJson);
    }

    // A successful test query to a selected DoH endpoint does not prove that an external
    // VPN or system resolver uses DoH. The internal route configures encrypted resolvers.
    return DnsProtectionPolicy.evaluateLeak(resolvers, exitIp, exitCountry, dohMs, activeDohUrl,
        forceRemote, !route.allowDirect, route.internalCore);
  }
}
