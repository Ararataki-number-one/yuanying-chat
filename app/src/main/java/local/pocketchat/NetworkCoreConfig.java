package local.pocketchat;

import static local.pocketchat.NativeNetwork.entryOnlyExit;
import static local.pocketchat.NativeNetwork.literalRegex;
import static local.pocketchat.NativeNetwork.subscribedExit;

import java.io.File;
import org.json.JSONArray;
import org.json.JSONObject;

/** Builds the isolated core configuration and exit groups from a network snapshot. */
final class NetworkCoreConfig {
  private NetworkCoreConfig() {}

  static void configuredExit(NativeNetwork n, String name, String entryGroup, String providerName,
      JSONObject providers, JSONArray proxies, JSONArray groups) {
    if (entryOnlyExit(n.settings)) {
      groups.put(J.obj("name", name, "type", "select", "proxies", J.arr(entryGroup), "disable-udp", true,
          "empty-fallback", "REJECT", "interval", 0, "hidden", true));
      return;
    }
    if (!subscribedExit(n.settings)) {
      proxies.put(n.exit(name, entryGroup));
      return;
    }
    JSONObject override = J.obj("pocket-config-fingerprint", n.settings.optString("exitNodeKey"),
        "dialer-proxy", entryGroup, "udp", false, "proxy-name", J.arr(J.obj("pattern", "^.*$", "target", name)),
        "pocket-preconnect", name.equals("FixedExit"));
    if (name.equals("FixedExit")) {
      NetworkCatalog.put(override, "pocket-preconnect-epoch-file",
          new File(n.root, ExitPreconnectEpoch.FILE).getAbsolutePath());
      NetworkCatalog.put(override, "pocket-preconnect-capacity", 4);
    }
    NetworkCatalog.put(providers, providerName,
        J.obj("type", "file", "path", "./exit-subscription.yaml", "filter",
            "^(?:" + literalRegex(n.settings.optString("exitNodeName").substring(5)) + ")$", "health-check",
            J.obj("enable", false), "override", override));
    groups.put(
        J.obj("name", name, "type", "select", "proxies", new JSONArray(), "use", J.arr(providerName), "filter",
            "^(?:" + literalRegex(name) + ")$", "empty-fallback", "REJECT", "interval", 0, "hidden", true));
  }

  static JSONObject config(NativeNetwork n, boolean bootstrap, boolean download) {
    if (download && n.settings.optString("subscriptionUrl").startsWith("pocketnet:"))
      throw new IllegalStateException("本地分享缓存不可用，请重新导入");
    JSONObject provider =
        J.obj("type", download ? "http" : "file", "path", "./subscription.yaml", "health-check",
            J.obj("enable", false), "override", J.obj("additional-prefix", "Entry|", "dialer-proxy", ""));
    if (download) try {
        provider.put("url", n.settings.optString("subscriptionUrl"));
        provider.put("interval", 0);
        provider.put("proxy", "DIRECT");
        provider.put("size-limit", 16 * 1024 * 1024);
        provider.put("header", J.obj("User-Agent", J.arr("mihomo")));
      } catch (Exception ignored) {
      }
    JSONObject providers = J.obj("Subscription", provider);
    JSONArray proxies = new JSONArray(),
              groups = J.arr(n.group("EntryChoice",
                  !bootstrap && !n.settings.optString("entryMode").isEmpty() ? EntrySelection.filter(n.names)
                                                                             : null));
    n.configuredExit("FixedExit", "EntryChoice", "ExitSource", providers, proxies, groups);
    if (!bootstrap) {
      groups.put(n.group("WebProbeEntry", EntrySelection.filter(n.names)));
      n.configuredExit("WebProbeExit", "WebProbeEntry", "WebExitSource", providers, proxies, groups);
    }
    if (!bootstrap)
      for (int i = 0; i < n.names.size(); i++) {
        groups.put(n.group("ProbeEntry" + i, "^(?:" + literalRegex(n.names.get(i)) + ")$"));
        n.configuredExit("ProbeExit" + i, "ProbeEntry" + i, "ProbeExitSource" + i, providers, proxies, groups);
      }
    NetworkDns.UserPolicy dnsPolicy = NetworkDns.loadPolicy(n.context, Profiles.slot(n.context));
    long nowMs = System.currentTimeMillis();
    JSONArray resolvedNameservers = new JSONArray();
    if (bootstrap) {
      resolvedNameservers.put(NetworkDns.SERVERS[0]);
      resolvedNameservers.put(NetworkDns.SERVERS[1]);
    } else {
      for (String ns : DnsProtectionPolicy.resolveMihomoNameservers(dnsPolicy.mode, dnsPolicy.customDoh,
               dnsPolicy.forceRemote, n.dns.primary(nowMs), n.dns.backup(nowMs))) {
        resolvedNameservers.put(ns);
      }
    }
    return J.obj("port", 0, "socks-port", 0, "mixed-port", 0, "redir-port", 0, "tproxy-port", 0, "allow-lan",
        false, "bind-address", "127.0.0.1", "mode", "rule", "unified-delay", true, "tcp-concurrent", true,
        "log-level", "silent", "ipv6", false, "external-controller", "127.0.0.1:" + n.controllerPort, "secret",
        n.token, "external-controller-cors",
        J.obj("allow-origins", new JSONArray(), "allow-private-network", false), "profile",
        J.obj("store-selected", false, "store-fake-ip", false), "tun", J.obj("enable", false), "sniffer",
        J.obj("enable", false), "geo-auto-update", false, "dns",
        J.obj("enable", true, "listen", "127.0.0.1:0", "ipv6", false, "enhanced-mode", "redir-host",
            "cache-algorithm", "arc", "default-nameserver",
            J.arr("https://223.5.5.5/dns-query", "https://1.1.1.1/dns-query"), "nameserver",
            resolvedNameservers, "proxy-server-nameserver",
            J.arr("https://dns.alidns.com/dns-query", "https://cloudflare-dns.com/dns-query")),
        "proxy-providers", providers, "proxies", proxies, "proxy-groups", groups, "rules",
        J.arr("MATCH,REJECT"), "listeners",
        bootstrap ? new JSONArray()
                  : J.arr(J.obj("name", "PocketOnly", "type", "mixed", "listen", "127.0.0.1", "port",
                              n.proxyPort, "udp", false, "proxy", "FixedExit"),
                        J.obj("name", "WebsiteCheck", "type", "mixed", "listen", "127.0.0.1", "port",
                            n.webProbePort, "udp", false, "proxy", "WebProbeExit")));
  }
}
