package local.pocketchat;

import java.util.Locale;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Storage-independent checks for source publication and safe failure labels. */
final class NetworkSubscriptionCatalogPolicy {
  private static final Pattern HTTP_STATUS_CODE = Pattern.compile("\\bhttp\\s+([45][0-9]{2})\\b");
  private static final String KEPT_SUFFIX = "，已保留上次可用节点";

  static void role(String role){if(!"entry".equals(role)&&!"exit".equals(role))throw new IllegalArgumentException("订阅类型无效");}
  static boolean current(String id,String role,String url,long addressRevision,String token,String nowId,String nowRole,String nowUrl,long nowAddressRevision,String nowToken,boolean updating){
    return updating&&token!=null&&!token.isEmpty()&&Objects.equals(id,nowId)&&Objects.equals(role,nowRole)&&Objects.equals(url,nowUrl)&&addressRevision==nowAddressRevision&&Objects.equals(token,nowToken);
  }
  static String error(String error){
    // Parser/HTTP exceptions can include private URLs and node credentials; only emit synthesized labels.
    return coreReason(error)+KEPT_SUFFIX;
  }
  static String displayError(String error,boolean hasPreviousNodes){
    if(hasPreviousNodes)return error(error);
    String base=error==null?"":error.trim();
    if(base.endsWith(KEPT_SUFFIX))return base.substring(0,base.length()-KEPT_SUFFIX.length());
    return coreReason(error);
  }
  private static String coreReason(String error){
    String lower=error==null?"":error.toLowerCase(Locale.ROOT);
    Matcher http=HTTP_STATUS_CODE.matcher(lower);
    if(http.find())return "订阅服务器返回 HTTP "+http.group(1)+"，请检查订阅链接是否有效";
    if(lower.contains("html")||lower.contains("网页"))return "订阅链接返回了网页（HTML）而非节点配置";
    if(lower.contains("重定向")||lower.contains("跳转"))return "订阅链接跳转异常，请检查订阅地址";
    if(lower.contains("timeout")||lower.contains("超时"))return "订阅连接超时，请检查网络或开启 VPN 后重试";
    if(lower.contains("域名无法解析")||lower.contains("unknownhost"))return "订阅地址域名无法解析，请检查网络或 DNS";
    if(lower.contains("证书")||lower.contains("ssl")||lower.contains("tls"))return "订阅 HTTPS 证书或安全连接失败";
    if(lower.contains("无法连接订阅服务器")||lower.contains("传输异常")||lower.contains("订阅下载失败"))return "无法连接订阅服务器，请检查网络或开启 VPN 后重试";
    if(lower.contains("返回内容为空")||lower.contains("超过 16 mb"))return "订阅内容为空或超过 16 MB 限制";
    if(lower.contains("同名节点"))return "订阅内存在同名节点，请先整理订阅";
    if(lower.contains("proxies")||lower.contains("节点列表"))return "订阅缺少 Clash / Mihomo 节点列表";
    if(lower.contains("reality"))return "订阅中 VLESS Reality 节点参数无效";
    if(lower.contains("暂不支持")||lower.contains("端口"))return "订阅包含当前内核暂不支持的节点或参数";
    if(lower.contains("没有可用节点")||lower.contains("没有可选入口")||lower.contains("没有可读取的出口"))return "订阅内没有可用节点";
    if(lower.contains("format")||lower.contains("parse")||lower.contains("解析")||lower.contains("格式")||lower.contains("yaml"))return "订阅格式或节点参数无法读取";
    return "订阅更新失败";
  }
}
