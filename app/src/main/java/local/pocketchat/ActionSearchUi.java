package local.pocketchat;

import android.app.Activity;
import android.content.Intent;
import java.util.*;

/** A shared command surface for both account-free workspaces and the live chat. */
final class ActionSearchUi {
  static final String RECENTS="uxActionRecents";
  static final class Command {
    final ActionSearchPolicy.Item item;final Runnable run;
    Command(String id,String label,String detail,String aliases,Runnable run){item=new ActionSearchPolicy.Item(id,label,detail,aliases);this.run=run;}
  }
  static void add(List<Command> commands,String id,String label,String detail,String aliases,Runnable run){commands.add(new Command(id,label,detail,aliases,run));}
  static List<Command> commands(Activity a){
    List<Command> out=new ArrayList<>();
    if(a instanceof BrowserActivity){
      BrowserActivity browser=(BrowserActivity)a;
      add(out,"switch","快速切换环境","切换到其他隔离环境","切换 环境 窗口 switch",()->EnvironmentSwitcherUi.show(browser));
      add(out,"tabs","网页窗口与标签","查看、切换或批量管理标签页","标签 页 窗口 tabs",browser::showTabs);
      add(out,"vault","密码本与 2FA","本环境加密账号与动态验证码","密码 账号 2fa totp vault",()->EnvironmentVaultUi.showForBrowser(browser));
      add(out,"cookies","Cookie 导入与导出","管理当前环境的登录态 Cookie","cookie 登录 导入 导出",()->BrowserCookieUi.show(browser));
      add(out,"network","此环境的网络设置","管理当前环境的代理与线路","线路 代理 订阅 节点 network proxy",browser::openNetworkSettings);
      add(out,"dns","DNS 防泄露与 DoH","检测当前出口 DNS 与 DoH 配置","dns doh 泄露 隐私",()->DnsLeakUi.showForBrowser(browser));
      add(out,"fingerprint","Chromium 指纹与自测","查看或调整指纹策略与网页自检","指纹 伪装 自检 ua webgl",browser::showFingerprintSettings);
    }else if(a instanceof MainActivity){
      MainActivity workspace=(MainActivity)a;
      if(workspace.hub!=null){
        add(out,"chat","返回浏览器","继续当前环境网页","浏览器 网页 返回 browser",workspace::openBoundBrowser);
        add(out,"network","当前环境网络","打开当前环境的线路管理","线路 代理 订阅 节点 network proxy",workspace::networkSettings);
        add(out,"edit","编辑当前环境","名称、分组、浏览器与偏好","修改 设置 环境 edit",()->EnvironmentEditorUi.show(workspace));
      }
    }
    add(out,"environments","管理全部环境","切换环境、管理配置和独立账号","账号 窗口 工作台 environment",()->a.startActivity(new Intent(a,WindowHomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)));
    add(out,"downloads","下载中心","搜索文件、筛选环境和收集分享","文件 附件 保存 下载 download file",()->{if(a instanceof MainActivity&&((MainActivity)a).hub!=null)((MainActivity)a).hub.select(AppHub.DOWNLOADS);else a.startActivity(new Intent(a,DownloadCenterActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));});
    add(out,"settings","应用设置","启动、外观与通知","设置 主题 通知 黑夜 setting",()->{if(a instanceof MainActivity&&((MainActivity)a).hub!=null)((MainActivity)a).hub.select(AppHub.SETTINGS);else a.startActivity(new Intent(a,AppSettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));});
    add(out,"backup","环境配置备份","导出或恢复密码加密的环境配置","备份 迁移 导入 导出 backup",()->a.startActivity(new Intent(a,EnvironmentConfigBackupActivity.class)));
    add(out,"updates","检查应用更新","查看更新与版本通道","升级 版本 安装 update",()->AppUpdates.open(a));
    add(out,"feedback","问题与建议","提交反馈并查看处理进度","帮助 反馈 建议 bug help",()->FeedbackUi.open(a));
    return out;
  }
  static void show(Activity a) {
    if (a instanceof ThemedActivity) PocketSearchLauncher.show((ThemedActivity) a);
  }
}
