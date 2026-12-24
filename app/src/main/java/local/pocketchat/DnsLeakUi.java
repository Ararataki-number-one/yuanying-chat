package local.pocketchat;

import android.app.Activity;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.os.Handler;
import android.os.Looper;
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

  static final ExecutorService WORKER = Executors.newFixedThreadPool(2, r -> {
    Thread t = new Thread(r, "pocketchat-dns-leak");
    t.setDaemon(true);
    t.setPriority(Thread.MIN_PRIORITY);
    return t;
  });
  private static final Handler MAIN = new Handler(Looper.getMainLooper());
  private static final SecureRandom RNG = new SecureRandom();

  static final class ProbeRoute {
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
    DnsLeakComposeSheet.show(a, slot, exitIp, exitCountry, route, onSaved);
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

  static DnsProtectionPolicy.LeakReport runLiveLeakTest(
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
