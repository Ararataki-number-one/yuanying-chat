package local.pocketchat;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import com.cefrium.CefriumBrowser;
import java.nio.charset.StandardCharsets;

/**
 * Owns browser user-action dialogs and workflows (address bar modal, tools sheet,
 * QR scanning, bundle export, desktop shortcut pinning, default browser prompt, and close confirmation).
 */
@SuppressWarnings("deprecation")
final class BrowserActionsUi {
  private final BrowserActivity a;
  private Runnable addressDialog;

  BrowserActionsUi(BrowserActivity activity){
    this.a=activity;
  }

  boolean isAddressDialogShowing(){return addressDialog!=null;}
  void dismissAddressDialog(){if(addressDialog!=null)addressDialog.run();}

  void toolsSheet(){
    if(a.selected==null||a.destroyed||a.isFinishing()||a.toolsPanel!=null)return;
    a.toolsPanel=new BrowserToolsUi(a);
    a.toolsPanel.panel.show(this);
  }

  void exportPagePdf(){
    BrowserActivity.Tab tab=a.selected;CefriumBrowser view=a.web();
    if(tab==null||view==null||view.isClosed()||a.files==null){a.message("请先打开网页后再导出 PDF");return;}
    String title=tab.title!=null&&!tab.title.isEmpty()?tab.title:BrowserActivity.safeTitle(view);
    a.files.exportPagePdf(view,title,tab.url,a.openedEnvironment);
  }

  void showBundleExport(){
    if(a.openedEnvironment==null)return;
    CefriumBrowser view=a.web();
    if(view==null||view.isClosed()){
      a.startActivity(EnvironmentConfigBackupActivity.exportIntent(a,a.openedEnvironment,false));
      return;
    }
    a.showGestureHud("正在准备此环境 Cookie 与迁移包…");
    BrowserCookieUi.fetchAllCookies(a,view,entries->{
      if(a.destroyed)return;
      new Thread(()->{
        boolean hasCookies=false;
        if(entries!=null&&!entries.isEmpty()){
          try{
            new SecretStore(a).put(EnvironmentConfigBackupActivity.EXPORT_COOKIES_SLOT,
                BrowserCookieCodec.toJson(entries).getBytes(StandardCharsets.UTF_8));
            hasCookies=true;
          }catch(Exception ignored){}
        }
        final boolean staged=hasCookies;
        a.fingerprintMain.post(()->{
          if(a.destroyed)return;
          a.startActivity(EnvironmentConfigBackupActivity.exportIntent(a,a.openedEnvironment,staged));
        });
      },"pcenv-stage-cookies").start();
    });
  }

  void pinCurrentEnvironmentShortcut(){
    int slot=Profiles.slot(a);
    if(!EnvironmentShortcutHelper.isPinSupported(a)){
      a.message("当前系统桌面暂不支持固定快捷方式");
      return;
    }
    boolean ok=EnvironmentShortcutHelper.pinEnvironmentShortcut(a,slot);
    a.showGestureHud(ok?"已向系统桌面请求添加「"+Profiles.display(a,slot)+"」快捷方式":"请检查系统桌面快捷方式权限");
  }

  void defaultBrowser(){
    try{
      android.app.role.RoleManager roles=a.getSystemService(android.app.role.RoleManager.class);
      if(roles!=null&&roles.isRoleAvailable(android.app.role.RoleManager.ROLE_BROWSER)){
        if(roles.isRoleHeld(android.app.role.RoleManager.ROLE_BROWSER)){a.message("当前已是系统默认浏览器");return;}
        a.startActivityForResult(roles.createRequestRoleIntent(android.app.role.RoleManager.ROLE_BROWSER),0x2800);
        return;
      }
      a.startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS));
    }catch(ActivityNotFoundException unavailable){a.message("请在系统设置中选择默认浏览器");}
  }

  void openAddressDialog(){
    if(!a.destroyed&&!a.isFinishing()&&addressDialog==null)
      addressDialog=BrowserLibraryComposeSheets.address(a,this,()->addressDialog=null);
  }

  void share(){
    String url=a.selected!=null?a.selected.url:null;
    if(a.destroyed||a.isFinishing()||url==null||url.isEmpty())return;
    try{a.startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,url),"分享网址"));}
    catch(ActivityNotFoundException|SecurityException missing){a.message("暂无可用的分享应用");}
  }

  void openQrScanner(){
    if(a.destroyed||a.isFinishing())return;
    dismissAddressDialog();
    try{a.startActivityForResult(new Intent(a,QrScanActivity.class),QrScanActivity.REQUEST_CODE);}
    catch(RuntimeException unavailable){a.message("扫一扫界面暂时无法打开");}
  }

  void handleQrScanResult(String raw){
    if(a.destroyed||a.isFinishing())return;
    QrScanPolicy.Result parsed=QrScanPolicy.classify(raw);
    if(parsed.kind==QrScanPolicy.Kind.EMPTY)return;
    if(parsed.kind==QrScanPolicy.Kind.URL){
      ReferenceUi.hapticConfirm(a.root);
      a.showGestureHud("已识别网址，正在打开");
      a.go(parsed.normalizedUrl);
      return;
    }
    if(parsed.kind==QrScanPolicy.Kind.LUMA_PAIR){
      ReferenceUi.hapticConfirm(a.root);
      DeviceLinkComposeSheets.showPastePairUriSheet(a,parsed.rawText);
      return;
    }
    ReferenceUi.hapticConfirm(a.root);
    BrowserSheetsUi.showQrResultSheet(a,parsed);
  }

  void confirmCloseBrowser(){
    if(a.destroyed||a.isFinishing())return;
    boolean downloading=a.files!=null&&a.files.hasActiveDownload();
    PocketGlasmioDialogs.alert(a,"关闭浏览器？","将关闭全部标签页，未保存的网页输入可能丢失。"
        +(downloading?"正在进行的下载会取消。":"")+"关闭后等待中的网络设置可以应用。",
        downloading?"关闭并取消下载":"关闭浏览器",true,a::leaveBrowser);
  }
}
