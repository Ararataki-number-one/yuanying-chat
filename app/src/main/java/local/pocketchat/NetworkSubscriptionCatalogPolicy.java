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
    return displayError(error,true);
  }
  static String displayError(String error,boolean hasPreviousNodes){
    String base=error==null?"":error.trim();
    String stage="";
    for(String known:new String[]{"[read]","[fetch]","[core]","[parse]","[save]"}){
      if(base.startsWith(known)){stage=known+" ";base=base.substring(known.length());break;}
    }
    // A suffix or stage tag is not proof that stored content was sanitized.
    return stage+coreReason(base,stage)+(hasPreviousNodes?KEPT_SUFFIX:"");
  }
  private static String coreReason(String error,String stage){
    String lower=error.toLowerCase(Locale.ROOT);
    if(lower.contains("内存不足"))return "内存不足，请关闭其他应用后重试";
    if(lower.contains("组件"))return "组件加载失败，请更新应用";
    if(lower.contains("任务繁忙"))return "任务繁忙，请稍后重试";
    if(lower.contains("压缩内容"))return "订阅压缩内容损坏，请检查订阅链接";
    if(lower.contains("总超时"))return "订阅下载总超时，请稍后重试";
    if(lower.contains("超时")&&!stage.isEmpty())return "操作超时，请检查后重试";
    if(stage.equals("[core] ")){
      if(lower.contains("退出"))return "订阅解析内核提前退出";
      if(lower.contains("缺少"))return "当前设备缺少可用的内置网络内核";
      if(lower.contains("目录"))return "无法访问订阅临时目录";
      return "订阅解析内核未就绪，请重试";
    }
    if(stage.equals("[save] "))return "订阅已变更或无法保存，请重新读取网络库";
    if(stage.equals("[read] "))return "当前订阅或缓存无法读取，请重新选择订阅";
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
    if(lower.contains("未读到可用节点")||lower.contains("没有可用节点")||lower.contains("没有可选入口")||lower.contains("没有可读取的出口"))return "订阅内没有可用节点";
    if(lower.contains("format")||lower.contains("parse")||lower.contains("解析")||lower.contains("格式")||lower.contains("yaml"))return "订阅格式或节点参数无法读取";
    return "订阅更新失败";
  }
}
