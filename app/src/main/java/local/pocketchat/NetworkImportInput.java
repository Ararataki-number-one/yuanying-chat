package local.pocketchat;

import java.util.regex.Pattern;

/** Select a parser only. Mihomo owns local node parsing and fingerprint generation. */
final class NetworkImportInput {
  private static final Pattern YAML=Pattern.compile("(?m)^[ \\t]*[\"']?proxies[\"']?\\s*:");
  private static final Pattern URI=Pattern.compile("(?im)^[ \\t]*(?:ssr?|vmess|vless|trojan|hysteria2?|hy2|tuic|socks5?|wireguard|anytls|snell)://");
  private static final Pattern HTTP_PROXY=Pattern.compile("(?i)^https?://[^/\\s?#]+@[^/\\s?#]+");
  private static final Pattern BASE64=Pattern.compile("[a-zA-Z0-9+/=_\\s-]+");
  static boolean provider(String text){
    if(text.startsWith("{"))return text.contains("\"proxies\"")&&!text.contains("\"format\"");
    return YAML.matcher(text).find()||URI.matcher(text).find()||HTTP_PROXY.matcher(text).find()
        ||text.length()>=16&&BASE64.matcher(text).matches();
  }
}
